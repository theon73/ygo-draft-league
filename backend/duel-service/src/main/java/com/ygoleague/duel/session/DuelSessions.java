package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.session.DuelStore.Status;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The duels being played, and the players connected to them. A duel lives in memory while someone is connected
 * (and {@code app.sessions.idle} after); otherwise it exists only as its spec and answer log, and the next player to
 * connect replays it. So a duel survives closed tabs, other devices and deploys.
 * <p>
 * Each answer is checked ({@link AnswerCodec}), applied, then saved with the bots' answers that follow it, in one
 * transaction, before anyone is told. If saving fails, the duel is dropped from memory: the players reconnect to the
 * last saved state.
 * <p>
 * One instance of the service: duels in memory aren't shared between instances (the answer log's primary key at
 * least stops two instances writing one duel).
 */
@Service
public class DuelSessions {

    private static final Logger log = LoggerFactory.getLogger(DuelSessions.class);

    /**
     * A player's open socket, or a spectator's ({@link #watching}, YGO-193). {@code send} must be safe to call from any
     * thread.
     */
    public interface Connection {
        /** 0 or 1; {@link DuelTokens#SPECTATOR} for a spectator. */
        int player();

        void send(JsonNode message);

        void close(String reason);

        /** How this player is asked "respond?" (YGO-148, YGO-235), as they connected. */
        default LiveDuel.Respond respond() {
            return LiveDuel.Respond.AUTOMATIC;
        }
    }

    /** Whether the connection is a spectator's (YGO-193): sent every state from a neutral seat, and never answers. */
    static boolean watching(Connection c) {
        return c.player() == DuelTokens.SPECTATOR;
    }

    /** The duel isn't there (or the player isn't in it). */
    public static final class NotFound extends RuntimeException {
        NotFound(String message) {
            super(message);
        }
    }

    /** One duel in memory. Everything on it is done holding its {@link #lock}. */
    private static final class Live {
        final UUID id;
        final LiveDuel duel;   // null when VOID
        Status status;
        DuelResult result;
        boolean closed;
        Instant lastActive;
        final Set<Connection> connections = ConcurrentHashMap.newKeySet();
        /**
         * Held for everything done on the duel. A lock rather than the monitor (YGO-293), so the sweeps can pass a duel
         * that's busy rather than wait: an engine call that hangs stopped every duel's clock.
         */
        final java.util.concurrent.locks.ReentrantLock lock = new java.util.concurrent.locks.ReentrantLock();
        /** The turn clock, if the duel has one (YGO-148). */
        final TurnClock turnClock;
        /** By player: since when a human has had no socket open (null while connected, and for a bot). */
        final Instant[] awaySince = new Instant[2];

        Live(UUID id, LiveDuel duel, Status status, DuelResult result, Instant now) {
            this.id = id;
            this.duel = duel;
            this.status = status;
            this.result = result;
            this.lastActive = now;
            Integer seconds = duel == null ? null : duel.spec().rules().turnSeconds();
            this.turnClock = seconds == null ? null : new TurnClock(Duration.ofSeconds(seconds));
            for (int p = 0; p < 2; p++) if (duel != null && !duel.isBot(p)) awaySince[p] = now;
        }

        boolean watched() {
            return connections.stream().anyMatch(DuelSessions::watching);
        }

        boolean connected(int player) {
            return connections.stream().anyMatch(c -> c.player() == player);
        }
    }

    private final Map<UUID, Live> live = new ConcurrentHashMap<>();
    private final DuelStore store;
    private final EngineHolder engine;
    private final JsonMapper json;
    private final Clock clock;
    private final Duration idle;
    private final Duration claimAfter;

    public DuelSessions(DuelStore store, EngineHolder engine, JsonMapper json, Clock clock,
                        @Value("${app.sessions.idle}") Duration idle,
                        @Value("${app.sessions.claim-after:5m}") Duration claimAfter) {
        this.store = store;
        this.engine = engine;
        this.json = json;
        this.clock = clock;
        this.idle = idle;
        this.claimAfter = claimAfter;
    }

    // ---- the league app's calls (internal API)

    /**
     * Starts a duel from a spec. If a bot goes first, it plays when a player connects, so they see its moves. Bot-only
     * duels are refused: the headless runner plays those, unsaved.
     *
     * @throws IllegalArgumentException if the spec can't be played
     */
    public UUID create(DuelSpec spec) {
        if (spec.players().stream().noneMatch(p -> p.controller() == DuelSpec.Controller.HUMAN))
            throw new IllegalArgumentException("a saved duel needs a human player; bot-only duels belong to the headless runner");
        for (DuelSpec.Player p : spec.players()) {   // YGO-293
            if (p.deck() == null) continue;
            if (p.deck().main().size() > DuelSpec.MAX_MAIN) throw new IllegalArgumentException("a Main Deck takes at most " + DuelSpec.MAX_MAIN + " cards");
            if (p.deck().extra().size() > DuelSpec.MAX_EXTRA) throw new IllegalArgumentException("an Extra Deck takes at most " + DuelSpec.MAX_EXTRA + " cards");
        }
        UUID id = UUID.randomUUID();
        LiveDuel duel = LiveDuel.start(spec, engine.get());   // a bot going first plays when its opponent connects
        try {
            store.create(id, spec, List.of());
        } catch (RuntimeException e) {
            duel.close();
            throw e;
        }
        Live l = new Live(id, duel, Status.ACTIVE, null, clock.instant());
        l.lock.lock();
        try {
            live.put(id, l);
            finishIfOver(l);
        } finally {
            l.lock.unlock();
        }
        return id;
    }

    /** The duel as the league app sees it: status and result, from the database. */
    public Optional<DuelStore.Row> find(UUID id) {
        return store.find(id);
    }

    /**
     * A duel's whole record (YGO-228, the admin export): its spec, status, result and every answer saved so far, in
     * order. With the spec, the answers replay the duel exactly. {@code answer} bytes come out as base64 in JSON.
     */
    public record Log(UUID id, DuelStore.Status status, DuelResult result, DuelSpec spec, java.util.List<LiveDuel.Logged> answers) {}

    /** @throws NotFound if there's no such duel */
    public Log log(UUID id) {
        DuelStore.Row r = store.find(id).orElseThrow(() -> new NotFound("no duel " + id));
        return new Log(r.id(), r.status(), r.result(), r.spec(), store.answers(id));
    }

    /** Checks {@code player} is a human in the duel (so a token for them makes sense). */
    public void requireHuman(UUID id, int player) {
        DuelStore.Row row = store.find(id).orElseThrow(() -> new NotFound("no duel " + id));
        if (player != 0 && player != 1) throw new NotFound("no player " + player);
        if (row.spec().players().get(player).controller() != DuelSpec.Controller.HUMAN)
            throw new NotFound("player " + player + " is a bot");
    }

    /** Checks the duel exists (so a spectator's token for it makes sense, YGO-193). */
    public void requireDuel(UUID id) {
        if (store.find(id).isEmpty()) throw new NotFound("no duel " + id);
    }

    /**
     * Erases a duel: out of memory (anyone connected is told and disconnected), then its spec and every answer.
     *
     * @throws NotFound if there's no such duel
     */
    public void delete(UUID id) {
        Live l = live.get(id);
        if (l != null) {
            l.lock.lock();
            try {
                for (Connection c : l.connections) {
                    c.send(Views.error(json, "this duel was deleted"));
                    c.close("deleted");
                }
                drop(l);
            } finally {
                l.lock.unlock();
            }
        }
        if (!store.delete(id)) throw new NotFound("no duel " + id);
    }

    // ---- players' sockets

    /** YGO-293: sockets one duel takes, spectators' and each player's (their tabs); past that a new one is refused. */
    static final int MAX_SPECTATORS = 20, MAX_PER_PLAYER = 4;

    public void connect(UUID id, Connection c) {
        withLive(id, l -> {
            long same = l.connections.stream().filter(o -> o.player() == c.player()).count();
            if (same >= (watching(c) ? MAX_SPECTATORS : MAX_PER_PLAYER)) {
                c.send(Views.error(json, watching(c) ? "too many people are watching this duel" : "this duel is open in too many tabs"));
                c.close("too many sockets");
                return;
            }
            l.connections.add(c);
            l.lastActive = clock.instant();
            if (l.status == Status.VOID) {
                c.send(Views.error(json, "this duel can't be resumed: the engine changed under it"));
                c.close("void");
                return;
            }
            if (watching(c)) {   // a spectator (YGO-193): the duel as it stands, and every change after it
                tick(l);
                c.send(state(l, c.player()));
                return;
            }
            boolean wasAway = l.awaySince[c.player()] != null;
            l.awaySince[c.player()] = null;
            if (l.duel != null) l.duel.respond(c.player(), c.respond());
            tick(l);
            c.send(state(l, c.player()));
            // Not your move (a bot goes first, or the log stopped before a bot's or a passed prompt): play on now,
            // with someone watching. runBots stops at once if it's another human's move.
            if (l.status == Status.ACTIVE && l.duel.waitingFor().isPresent() && l.duel.promptFor(c.player()).isEmpty()) {
                if (playOn(l, false)) return;
            }
            if (l.status == Status.ACTIVE && l.duel.answersFor(c.player()) && playOn(l, false)) return;
            if (wasAway) tellOthers(l, c.player());   // their opponent sees they're back (YGO-148)
        });
    }

    /**
     * Lets the bots (and passes not worth asking) run from where the duel stands, then tells everyone; true if anything
     * was played. On failure the duel drops back to its log, closing the sockets when {@code reconnect}.
     */
    private boolean playOn(Live l, boolean reconnect) {
        try {
            Steps steps = new Steps(l);
            List<LiveDuel.Logged> logged = l.duel.runBots(steps);
            if (logged.isEmpty()) return false;
            if (!save(l, logged)) return true;
            finishIfOver(l);
            steps.send();
            broadcast(l);
            return true;
        } catch (RuntimeException | LinkageError e) {
            // Not closed when connecting: the reconnect would only meet the same failure. A reload tries again.
            failed(l, "the bots' moves", e, reconnect);
            return true;
        }
    }

    public void disconnect(UUID id, Connection c) {
        Live l = live.get(id);
        if (l == null) return;
        l.lock.lock();
        try {
            if (!l.connections.remove(c)) return;   // told already
            l.lastActive = clock.instant();
            if (watching(c)) return;   // a spectator leaving changes nothing for the players
            if (l.duel != null && !l.duel.isBot(c.player()) && !l.connected(c.player())) {
                l.awaySince[c.player()] = clock.instant();
                tick(l);   // the last person gone pauses the turn clock
                if (!l.closed) tellOthers(l, c.player());   // their opponent sees they've gone (YGO-148)
            }
        } finally {
            l.lock.unlock();
        }
    }

    /** Sends the current state to everyone but {@code player}: something about them changed (here or away). */
    private void tellOthers(Live l, int player) {
        for (Connection o : l.connections) if (o.player() != player) o.send(state(l, o.player()));
    }

    /**
     * A player's "respond?" setting changed (YGO-148, YGO-235). A waiting "respond?" the new setting passes is passed
     * now.
     */
    public void respondMode(UUID id, Connection c, LiveDuel.Respond mode) {
        withLive(id, l -> {
            if (l.duel == null) return;
            l.duel.respond(c.player(), mode);
            if (l.status == Status.ACTIVE && l.duel.answersFor(c.player())) playOn(l, true);
        });
    }

    /**
     * Claims the win over an opponent who left (YGO-148): a human with no socket open for {@code app.sessions.claim-after}.
     */
    public void claim(UUID id, Connection c) {
        withLive(id, l -> {
            if (l.status != Status.ACTIVE) {
                c.send(Views.error(json, "the duel is over"));
                return;
            }
            int other = 1 - c.player();
            Instant away = l.awaySince[other];
            if (l.duel.isBot(other) || away == null) {
                c.send(Views.error(json, "your opponent is still here"));
                return;
            }
            if (Duration.between(away, clock.instant()).compareTo(claimAfter) < 0) {
                c.send(Views.error(json, "you can claim the win once your opponent has been away for "
                        + claimAfter.toMinutes() + " minutes"));
                return;
            }
            end(l, l.duel.lose(other, DuelResult.Reason.ABANDONED));
        });
    }

    /** A player's answer to their prompt; {@code seq} must be the state's, so a stale or repeated answer is refused. */
    public void answer(UUID id, Connection c, int seq, JsonNode answer) {
        withLive(id, l -> {
            l.lastActive = clock.instant();
            if (l.status != Status.ACTIVE) {
                c.send(Views.error(json, "the duel is over"));
                return;
            }
            if (seq != l.duel.answers()) {
                c.send(Views.error(json, "that answer is out of date"));
                c.send(state(l, c.player()));
                return;
            }
            Optional<Prompt> prompt = l.duel.promptFor(c.player());
            if (prompt.isEmpty()) {
                c.send(Views.error(json, "nothing is waiting for your answer"));
                return;
            }
            byte[] bytes;
            try {
                bytes = AnswerCodec.encode(prompt.get(), answer, Cards.of(engine.get()));
            } catch (AnswerCodec.InvalidAnswer e) {
                c.send(Views.error(json, e.getMessage()));
                return;
            }
            try {
                Steps steps = new Steps(l);
                List<LiveDuel.Logged> logged = l.duel.answer(c.player(), bytes, steps);
                if (logged.isEmpty()) {
                    c.send(Views.error(json, "the rules don't allow that answer"));
                    c.send(state(l, c.player()));
                    return;
                }
                if (!save(l, logged)) return;
                finishIfOver(l);
                steps.send();
                broadcast(l);
            } catch (RuntimeException | LinkageError e) {
                failed(l, "an answer", e, true);
            }
        });
    }

    /**
     * For a "declare a card name" prompt: the cards it allows whose name contains {@code query}, at most 20, as
     * {@code {"type": "declarable", "query", "cards": [{"code", "name"}]}} (catalog numbering).
     */
    public void searchDeclarable(UUID id, Connection c, String query) {
        withLive(id, l -> {
            Optional<Prompt> prompt = l.duel == null ? Optional.empty() : l.duel.promptFor(c.player());
            tools.jackson.databind.node.ObjectNode m = json.createObjectNode();
            m.put("type", "declarable");
            m.put("query", query);
            var cards = m.putArray("cards");
            if (prompt.orElse(null) instanceof com.ygoleague.duel.engine.Message.AnnounceCard a && query != null && query.strip().length() >= 2) {
                String q = query.strip().toLowerCase(java.util.Locale.ROOT);
                var e = engine.get();
                e.declarable(a.opcodes()).stream()
                        .map(code -> java.util.Map.entry(code, e.name(code).orElse("")))
                        .filter(x -> x.getValue().toLowerCase(java.util.Locale.ROOT).contains(q))
                        .sorted(java.util.Map.Entry.comparingByValue())
                        .limit(20)
                        .forEach(x -> cards.addObject().put("code", e.catalogCode(x.getKey())).put("name", x.getValue()));
            }
            c.send(m);
        });
    }

    public void concede(UUID id, Connection c) {
        withLive(id, l -> {
            if (l.status != Status.ACTIVE) {
                c.send(Views.error(json, "the duel is over"));
                return;
            }
            end(l, l.duel.concede(c.player()));
        });
    }

    /** A duel ended without the core: saved, then everyone told. */
    private void end(Live l, DuelResult result) {
        store.finish(l.id, result);
        l.status = Status.FINISHED;
        l.result = result;
        broadcast(l);
    }

    // ---- the turn clock (YGO-148)

    /** Ends the duels whose waiting player has run out of time: they lose. */
    @Scheduled(fixedDelayString = "${app.sessions.clock-check:1s}")
    public void checkClocks() {
        for (Live l : live.values()) {
            if (l.turnClock == null) continue;
            if (!l.lock.tryLock()) continue;   // busy (a slow engine call): next time
            try {
                if (l.closed || l.status != Status.ACTIVE) continue;
                tick(l);
                Integer out = l.turnClock.expired(clock.instant());
                if (out != null) end(l, l.duel.lose(out, DuelResult.Reason.TIMEOUT));
            } finally {
                l.lock.unlock();
            }
        }
    }

    /**
     * Brings the turn clock up to now: the time so far to whoever was deciding, then it runs for whoever is now. It's
     * paused while every person in the duel is away (Theo, 2026-12-15): with nobody there, no one can lose on time, and
     * it goes on from where it stopped when one comes back. Spectators don't count. One player away doesn't pause it:
     * their opponent can claim the win, and their own time runs.
     */
    private void tick(Live l) {
        if (l.turnClock == null || l.duel == null) return;
        boolean someoneHere = false;
        for (int p = 0; p < 2; p++) someoneHere |= !l.duel.isBot(p) && l.awaySince[p] == null;
        Integer waiting = l.status == Status.ACTIVE && someoneHere
                ? l.duel.waitingFor().filter(p -> !l.duel.isBot(p)).orElse(null) : null;
        l.turnClock.update(l.duel.turn(), waiting, clock.instant());
    }

    // ---- memory

    /** Closes duels no one has been connected to for {@code app.sessions.idle}; they replay when someone returns. */
    @Scheduled(fixedDelayString = "${app.sessions.sweep:60s}")
    public void closeIdle() {
        Instant cutoff = clock.instant().minus(idle);
        for (Live l : live.values()) {
            if (!l.lock.tryLock()) continue;   // busy (a slow engine call): next time
            try {
                if (l.connections.isEmpty() && l.lastActive.isBefore(cutoff)) drop(l);
            } finally {
                l.lock.unlock();
            }
        }
    }

    /** How many duels are in memory. */
    public int inMemory() {
        return live.size();
    }

    @PreDestroy
    void closeAll() {
        for (Live l : live.values()) {
            l.lock.lock();
            try {
                drop(l);
            } finally {
                l.lock.unlock();
            }
        }
    }

    // ---- replays (YGO-125)

    /** A replay was asked of a duel that isn't over. */
    public static final class NotOver extends RuntimeException {
        NotOver(String message) {
            super(message);
        }
    }

    /**
     * One turn of a finished duel from {@code player}'s side (YGO-125), rebuilt from its log, showing the opponent's hand,
     * face-down cards and Extra Deck too (YGO-151, Theo: replays show everything), and the decks' order (YGO-154): {@code {"turns": the duel's
     * turns, "turn", "steps": [state...]}}, each step a state like the live ones (a view after each answer that changed
     * something the player can see, by the live steps' rule), never with a prompt. The last turn ends on the finished
     * state with its result. Each call replays from the start up to that turn, so nothing is kept in memory.
     * <p>
     * YGO-154 (replay deck tools): each step's {@code board.me.deck} and {@code board.opponent.deck} are the Main Decks'
     * cards in order (catalog passcodes, bottom first: the last is drawn next), and {@code "decks"} has both players'
     * lists as they brought them ({@code {"me"|"opponent": {"main", "extra"}}}, passcodes), with {@code "names"} naming
     * every passcode in either.
     *
     * <p>
     * YGO-291, {@code sealed} (Theo): a game whose match, or whose Gauntlet, isn't over yet. Each step is what the player
     * saw live (the opponent's hand, face-down cards and Extra Deck hidden, as in {@link Views#state}), and only the
     * player's own deck is listed: the opponent's whole list, before game 2 of a best-of-3, was more than side-decking
     * would ever show.
     *
     * @throws NotFound for an unknown duel
     * @throws NotOver  for a duel still being played
     */
    public tools.jackson.databind.node.ObjectNode replay(UUID id, int player, int turn) {
        return replay(id, player, turn, false);
    }

    /** {@link #replay(UUID, int, int)}, sealed or not. */
    public tools.jackson.databind.node.ObjectNode replay(UUID id, int player, int turn, boolean sealed) {
        // YGO-293: each replays the duel from its start in an engine of its own, so only a few at once.
        if (!replaying.tryAcquire()) throw new Busy("replays are busy");
        try {
            return replayed(id, player, turn, sealed);
        } finally {
            replaying.release();
        }
    }

    /** Replays at once (YGO-293); past that, {@link Busy}. */
    static final int MAX_REPLAYS = 2;
    private final java.util.concurrent.Semaphore replaying = new java.util.concurrent.Semaphore(MAX_REPLAYS);

    /** Too much is being done already: try again in a moment (YGO-293). */
    public static final class Busy extends RuntimeException {
        Busy(String message) {
            super(message);
        }
    }

    private tools.jackson.databind.node.ObjectNode replayed(UUID id, int player, int turn, boolean sealed) {
        DuelStore.Row row = store.find(id).orElseThrow(() -> new NotFound("no duel " + id));
        if (row.status() != Status.FINISHED || row.result() == null) throw new NotOver("duel " + id + " isn't over");
        if (player < 0 || player > 1) throw new IllegalArgumentException("no player " + player);
        int turns = Math.max(1, row.result().turns());
        int wanted = Math.max(1, Math.min(turn, turns));
        Views.Texts texts = Views.Texts.of(engine.get());
        List<JsonNode> steps = new ArrayList<>();
        String[] last = {null};
        class Past extends RuntimeException {
            Past() {
                super(null, null, false, false);
            }
        }
        java.util.function.Consumer<LiveDuel> take = d -> {
            int t = d.board(player).turn();
            if (t > wanted) throw new Past();
            if (t < wanted) return;
            tools.jackson.databind.node.ObjectNode s = Views.state(json, texts, id, d, player, Status.ACTIVE.name(), null, !sealed);
            s.putNull("prompt");
            s.putNull("waitingFor");
            String sig = Steps.signature(s);
            if (sig.equals(last[0])) return;
            last[0] = sig;
            withDecks(s, d, player, texts, sealed);
            steps.add(s);
        };
        LiveDuel duel = null;
        try {
            duel = LiveDuel.replay(row.spec(), store.answers(id), engine.get(), take);
            if (wanted == turns) {   // the end: the finished state, with its result (a concession included)
                tools.jackson.databind.node.ObjectNode end = Views.state(json, texts, id, duel, player, Status.FINISHED.name(), row.result(), !sealed);
                end.putNull("waitingFor");
                withDecks(end, duel, player, texts, sealed);
                if (!steps.isEmpty() && Steps.signature(steps.getLast()).equals(Steps.signature(end))) steps.removeLast();
                steps.add(end);
            }
        } catch (Past stop) {
            // the turn is over: the rest isn't needed
        } catch (LiveDuel.ReplayFailed e) {
            throw new NotOver("duel " + id + " can't be replayed: " + e.getMessage());
        } finally {
            if (duel != null) duel.close();
        }
        tools.jackson.databind.node.ObjectNode out = json.createObjectNode();
        out.put("turns", turns);
        out.put("turn", wanted);
        out.putArray("steps").addAll(steps);
        DuelSpec spec = row.spec();
        com.ygoleague.duel.engine.DuelEngine eng = engine.get();
        tools.jackson.databind.node.ObjectNode decks = out.putObject("decks");
        tools.jackson.databind.node.ObjectNode names = out.putObject("names");
        if (sealed) out.put("sealed", true);
        for (int p : sealed ? new int[] {player} : new int[] {player, 1 - player}) {
            DuelSpec.Deck deck = spec.players().get(p).deck();
            tools.jackson.databind.node.ObjectNode d = decks.putObject(p == player ? "me" : "opponent");
            deck.main().forEach(d.putArray("main")::add);
            deck.extra().forEach(d.putArray("extra")::add);
        }
        for (JsonNode step : steps) {
            for (String side : new String[] {"me", "opponent"}) {
                for (JsonNode c : step.path("board").path(side).path("deck")) named(names, c.intValue(), eng);
            }
        }
        for (JsonNode side : decks) {
            for (JsonNode c : side.get("main")) named(names, c.intValue(), eng);
            for (JsonNode c : side.get("extra")) named(names, c.intValue(), eng);
        }
        return out;
    }

    /** Adds the Main Decks' order to a replay step (YGO-154): catalog passcodes, bottom first. Sealed: the player's own only. */
    private static void withDecks(tools.jackson.databind.node.ObjectNode step, LiveDuel duel, int player, Views.Texts texts, boolean sealed) {
        JsonNode board = step.get("board");
        for (int p : sealed ? new int[] {player} : new int[] {player, 1 - player}) {
            if (!(board.get(p == player ? "me" : "opponent") instanceof tools.jackson.databind.node.ObjectNode side)) continue;
            var order = side.putArray("deck");
            for (int code : duel.deckOrder(p)) order.add(texts.catalogCode(code));
        }
    }

    /** Names a catalog passcode in a replay's {@code names}, once. */
    private static void named(tools.jackson.databind.node.ObjectNode names, int passcode, com.ygoleague.duel.engine.DuelEngine eng) {
        String key = Integer.toString(passcode);
        if (names.has(key)) return;
        eng.name(eng.engineCode(passcode)).ifPresent(n -> names.put(key, n));
    }

    // ---- internals

    /** Runs {@code action} on the duel in memory, replaying it first if needed, holding its lock. */
    private void withLive(UUID id, Consumer<Live> action) {
        while (true) {
            Live l = live.computeIfAbsent(id, this::load);
            l.lock.lock();
            try {
                if (l.closed) continue;   // dropped while we waited for the lock: load it again
                action.accept(l);
                return;
            } finally {
                l.lock.unlock();
            }
        }
    }

    /**
     * A round failed part-way (YGO-118): a bot that couldn't answer, or any other error. The duel in memory has moved
     * past its saved log, so it's dropped: the next connection replays it from the log, back to the last saved move.
     * Logged with the duel and the prompt it stopped at; its players are told, and with {@code reconnect} their
     * sockets close so their screens reconnect and show that move again (a failure while connecting doesn't: it
     * would meet the same failure at once). A {@link LinkageError} counts too: Theo's Soul Exchange round died of a
     * {@code NoClassDefFoundError} when the service's classes were rebuilt under it (a dev's {@code bootRun}).
     */
    private void failed(Live l, String what, Throwable e, boolean reconnect) {
        String waiting;
        try {
            waiting = l.duel.waiting();
        } catch (RuntimeException ignored) {
            waiting = "unknown";
        }
        log.error("Duel {} failed during {} at answer {}, waiting for {}; dropped back to its saved log",
                l.id, what, l.duel.answers(), waiting, e);
        List<Connection> players = List.copyOf(l.connections);
        drop(l);
        String message = e instanceof LiveDuel.BotStuck
                ? "Your opponent couldn't find a move the rules allow here. The duel went back to its last saved move; the problem is logged."
                : "Something went wrong on the duel server. The duel went back to its last saved move; the problem is logged.";
        for (Connection c : players) {
            c.send(Views.error(json, message));
            if (reconnect) c.close("back to the last saved move");
        }
    }

    /** For tests: something done to a duel in memory, under its lock (its bots swapped for failing ones, say). */
    void inMemory(UUID id, Consumer<LiveDuel> f) {
        withLive(id, l -> f.accept(l.duel));
    }

        /** Rebuilds a duel from the database: spec plus answers. */
    private Live load(UUID id) {
        DuelStore.Row row = store.find(id).orElseThrow(() -> new NotFound("no duel " + id));
        if (row.status() == Status.VOID) return new Live(id, null, Status.VOID, null, clock.instant());
        LiveDuel duel;
        try {
            duel = LiveDuel.replay(row.spec(), store.answers(id), engine.get());
        } catch (LiveDuel.ReplayFailed e) {
            log.error("Duel {} can't be replayed, now void: {}", id, e.getMessage());
            store.voidDuel(id);
            return new Live(id, null, Status.VOID, null, clock.instant());
        }
        // If the log stops where a bot was to answer, the bot plays when a player connects (connect).
        return new Live(id, duel, row.status(), row.result(), clock.instant());
    }

    /** Saves answers; on failure drops the duel (it's ahead of its log) and tells its players. */
    private boolean save(Live l, List<LiveDuel.Logged> logged) {
        try {
            store.append(l.id, logged);
            return true;
        } catch (RuntimeException e) {
            log.error("Saving duel {}'s answers failed; dropping it from memory", l.id, e);
            for (Connection c : l.connections) {
                c.send(Views.error(json, "the duel couldn't be saved; reconnect to carry on"));
                c.close("save failed");
            }
            drop(l);
            return false;
        }
    }

    private void finishIfOver(Live l) {
        if (l.status != Status.ACTIVE || l.duel == null) return;
        Optional<DuelResult> result = l.duel.result();
        if (result.isEmpty()) return;
        store.finish(l.id, result.get());
        l.status = Status.FINISHED;
        l.result = result.get();
    }

    private void broadcast(Live l) {
        tick(l);
        for (Connection c : l.connections) c.send(state(l, c.player()));
    }

    /**
     * A player's state ({@link Views#state}), plus what a duel against a person needs (YGO-148): whether the opponent is
     * a person ({@code opponentHuman}); the turn clock ({@code clock}: the limit in seconds, the time left this turn in
     * ms for {@code me} and {@code opponent}, whose is {@code running}: you, opponent or null); how long a human opponent
     * has been away ({@code opponentAway}, ms, null while connected) and when the win may be claimed ({@code
     * claimAfter}, seconds); and {@code passable}, the waiting prompt is a "respond?" Automatic would pass (a Bluff
     * screen passes it after a pause).
     */
    private JsonNode state(Live l, int player) {
        if (player == DuelTokens.SPECTATOR) return spectatorState(l);
        tools.jackson.databind.node.ObjectNode s = Views.state(json, Views.Texts.of(engine.get()), l.id, l.duel, player, l.status.name(), l.result);
        int other = 1 - player;
        boolean human = !l.duel.isBot(other);
        boolean active = l.status == Status.ACTIVE;
        s.put("opponentHuman", human);
        Instant now = clock.instant();
        if (l.turnClock != null) {
            tools.jackson.databind.node.ObjectNode c = s.putObject("clock");
            c.put("limit", l.turnClock.limitMs() / 1000);
            c.put("me", l.turnClock.remainingMs(player, now));
            c.put("opponent", l.turnClock.remainingMs(other, now));
            Integer running = active ? l.turnClock.running() : null;
            if (running == null) c.putNull("running");
            else c.put("running", running == player ? "you" : "opponent");
        }
        if (human) {
            Instant away = l.awaySince[other];
            if (away == null || !active) s.putNull("opponentAway");
            else s.put("opponentAway", Duration.between(away, now).toMillis());
            s.put("claimAfter", claimAfter.toSeconds());
        }
        s.put("passable", active && l.duel.passable(player));
        return s;
    }

    /**
     * A spectator's state (YGO-193, {@link Views#spectatorState}), with the turn clock from player 0's side as a player's
     * {@code clock} (me: player 0, opponent: player 1) and {@code away}: by player, how long a human has been away (ms,
     * null while connected or once the duel is over).
     */
    private JsonNode spectatorState(Live l) {
        tools.jackson.databind.node.ObjectNode s = Views.spectatorState(json, Views.Texts.of(engine.get()), l.id, l.duel,
                l.status.name(), l.result);
        boolean active = l.status == Status.ACTIVE;
        s.put("opponentHuman", !l.duel.isBot(1));
        Instant now = clock.instant();
        if (l.turnClock != null) {
            tools.jackson.databind.node.ObjectNode c = s.putObject("clock");
            c.put("limit", l.turnClock.limitMs() / 1000);
            c.put("me", l.turnClock.remainingMs(0, now));
            c.put("opponent", l.turnClock.remainingMs(1, now));
            Integer running = active ? l.turnClock.running() : null;
            if (running == null) c.putNull("running");
            else c.put("running", running == 0 ? "you" : "opponent");
        }
        var away = s.putArray("away");
        for (int p = 0; p < 2; p++) {
            Instant since = l.awaySince[p];
            if (since == null || !active) away.addNull();
            else away.add(Duration.between(since, now).toMillis());
        }
        s.put("passable", false);
        return s;
    }

    /**
     * The bots' moves, one view per change (YGO-112): after each answer, each human player's view of the duel (and a
     * spectator's, YGO-193, when one is watching), kept when
     * something they can see changed (a card, LP, the phase, the chain, a new event such as an attack). Sent as one
     * {@code steps} message before the final state, so the screen plays the opponent's turn back instead of jumping to
     * its end. At most {@value #MAX_STEPS}, the latest.
     */
    private final class Steps implements Runnable {
        private final Live live;
        private final Map<Integer, List<JsonNode>> byPlayer = new java.util.HashMap<>();
        private final Map<Integer, String> last = new java.util.HashMap<>();

        Steps(Live live) {
            this.live = live;
            for (int p = 0; p < 2; p++) {
                if (live.duel.isBot(p)) continue;
                byPlayer.put(p, new ArrayList<>());
                last.put(p, signature(state(live, p)));
            }
            // Spectators (YGO-193) see every move played back too, from their neutral seat.
            if (live.watched()) {
                byPlayer.put(DuelTokens.SPECTATOR, new ArrayList<>());
                last.put(DuelTokens.SPECTATOR, signature(state(live, DuelTokens.SPECTATOR)));
            }
        }

        @Override
        public void run() {
            for (int p : byPlayer.keySet()) {
                tools.jackson.databind.node.ObjectNode s = (tools.jackson.databind.node.ObjectNode) state(live, p);
                s.putNull("prompt");   // a step is to watch, never to answer (a "respond?" passed for you may be open)
                if (p != DuelTokens.SPECTATOR) s.put("waitingFor", "opponent");
                // What's left of your Deck (YGO-305) comes with the state that follows: a step needn't carry it.
                if (s.get("board").get("me") instanceof tools.jackson.databind.node.ObjectNode me) me.remove("deckCards");
                String sig = signature(s);
                if (sig.equals(last.get(p))) continue;
                last.put(p, sig);
                List<JsonNode> steps = byPlayer.get(p);
                steps.add(s);
                if (steps.size() > MAX_STEPS) steps.removeFirst();
            }
        }

        /** Sends each connection its player's steps, without the last if it's the same as the final state. */
        void send() {
            for (Connection c : live.connections) {
                List<JsonNode> steps = new ArrayList<>(byPlayer.getOrDefault(c.player(), List.of()));
                if (!steps.isEmpty() && signature(steps.getLast()).equals(signature(state(live, c.player())))) steps.removeLast();
                if (steps.isEmpty()) continue;
                tools.jackson.databind.node.ObjectNode m = json.createObjectNode();
                m.put("type", "steps");
                m.putArray("steps").addAll(steps);
                c.send(m);
            }
        }

        /**
         * What a player sees, for "did anything change": the board without the phase, plus how many events (other than
         * phase changes) happened. A phase change alone isn't worth a step: during your Draw and Standby Phase the bot
         * passes on responding at each, and those would play back as a second of nothing. The chain's end (YGO-115)
         * isn't either: it changes nothing on the board by itself.
         */
        private static String signature(JsonNode state) {
            tools.jackson.databind.node.ObjectNode board = (tools.jackson.databind.node.ObjectNode) state.get("board").deepCopy();
            int events = 0;
            for (JsonNode e : board.get("recent")) {
                String kind = e.path("kind").asString("");
                if (!"NewPhase".equals(kind) && !"ChainEnd".equals(kind)) events++;
            }
            board.remove("recent");
            board.remove("phase");
            for (String side : new String[] {"me", "opponent"}) {   // a Deck's order (YGO-154) or contents (YGO-305) aren't a change to show
                if (board.get(side) instanceof tools.jackson.databind.node.ObjectNode o) {
                    o.remove("deck");
                    o.remove("deckCards");
                }
            }
            return board + "#" + events + "#" + state.get("status").asString();
        }
    }

    private static final int MAX_STEPS = 80;

    private void drop(Live l) {
        if (l.closed) return;
        l.closed = true;
        live.remove(l.id, l);
        if (l.duel != null) l.duel.close();
    }
}
