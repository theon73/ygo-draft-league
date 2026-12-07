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

    /** A player's open socket. {@code send} must be safe to call from any thread. */
    public interface Connection {
        int player();

        void send(JsonNode message);

        void close(String reason);
    }

    /** The duel isn't there (or the player isn't in it). */
    public static final class NotFound extends RuntimeException {
        NotFound(String message) {
            super(message);
        }
    }

    /** One duel in memory. Everything on it is done holding its lock. */
    private static final class Live {
        final UUID id;
        final LiveDuel duel;   // null when VOID
        Status status;
        DuelResult result;
        boolean closed;
        Instant lastActive;
        final Set<Connection> connections = ConcurrentHashMap.newKeySet();

        Live(UUID id, LiveDuel duel, Status status, DuelResult result, Instant now) {
            this.id = id;
            this.duel = duel;
            this.status = status;
            this.result = result;
            this.lastActive = now;
        }
    }

    private final Map<UUID, Live> live = new ConcurrentHashMap<>();
    private final DuelStore store;
    private final EngineHolder engine;
    private final JsonMapper json;
    private final Clock clock;
    private final Duration idle;

    public DuelSessions(DuelStore store, EngineHolder engine, JsonMapper json, Clock clock,
                        @Value("${app.sessions.idle}") Duration idle) {
        this.store = store;
        this.engine = engine;
        this.json = json;
        this.clock = clock;
        this.idle = idle;
    }

    // ---- the league app's calls (internal API)

    /**
     * Starts a duel from a spec; bots play until a human must answer. Bot-only duels are refused: the headless runner
     * plays those, unsaved.
     *
     * @throws IllegalArgumentException if the spec can't be played
     */
    public UUID create(DuelSpec spec) {
        if (spec.players().stream().noneMatch(p -> p.controller() == DuelSpec.Controller.HUMAN))
            throw new IllegalArgumentException("a saved duel needs a human player; bot-only duels belong to the headless runner");
        UUID id = UUID.randomUUID();
        List<LiveDuel.Logged> answers = new ArrayList<>();
        LiveDuel duel = LiveDuel.start(spec, engine.get(), answers);
        try {
            store.create(id, spec, answers);
        } catch (RuntimeException e) {
            duel.close();
            throw e;
        }
        Live l = new Live(id, duel, Status.ACTIVE, null, clock.instant());
        synchronized (l) {
            live.put(id, l);
            finishIfOver(l);
        }
        return id;
    }

    /** The duel as the league app sees it: status and result, from the database. */
    public Optional<DuelStore.Row> find(UUID id) {
        return store.find(id);
    }

    /** Checks {@code player} is a human in the duel (so a token for them makes sense). */
    public void requireHuman(UUID id, int player) {
        DuelStore.Row row = store.find(id).orElseThrow(() -> new NotFound("no duel " + id));
        if (player != 0 && player != 1) throw new NotFound("no player " + player);
        if (row.spec().players().get(player).controller() != DuelSpec.Controller.HUMAN)
            throw new NotFound("player " + player + " is a bot");
    }

    // ---- players' sockets

    public void connect(UUID id, Connection c) {
        withLive(id, l -> {
            l.connections.add(c);
            l.lastActive = clock.instant();
            if (l.status == Status.VOID) {
                c.send(Views.error(json, "this duel can't be resumed: the engine changed under it"));
                c.close("void");
                return;
            }
            c.send(state(l, c.player()));
        });
    }

    public void disconnect(UUID id, Connection c) {
        Live l = live.get(id);
        if (l == null) return;
        synchronized (l) {
            l.connections.remove(c);
            l.lastActive = clock.instant();
        }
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
            List<LiveDuel.Logged> logged = l.duel.answer(c.player(), bytes);
            if (logged.isEmpty()) {
                c.send(Views.error(json, "the rules don't allow that answer"));
                c.send(state(l, c.player()));
                return;
            }
            if (!save(l, logged)) return;
            finishIfOver(l);
            broadcast(l);
        });
    }

    public void concede(UUID id, Connection c) {
        withLive(id, l -> {
            if (l.status != Status.ACTIVE) {
                c.send(Views.error(json, "the duel is over"));
                return;
            }
            DuelResult result = l.duel.concede(c.player());
            store.finish(id, result);
            l.status = Status.FINISHED;
            l.result = result;
            broadcast(l);
        });
    }

    // ---- memory

    /** Closes duels no one has been connected to for {@code app.sessions.idle}; they replay when someone returns. */
    @Scheduled(fixedDelayString = "${app.sessions.sweep:60s}")
    public void closeIdle() {
        Instant cutoff = clock.instant().minus(idle);
        for (Live l : live.values()) {
            synchronized (l) {
                if (l.connections.isEmpty() && l.lastActive.isBefore(cutoff)) drop(l);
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
            synchronized (l) {
                drop(l);
            }
        }
    }

    // ---- internals

    /** Runs {@code action} on the duel in memory, replaying it first if needed, holding its lock. */
    private void withLive(UUID id, Consumer<Live> action) {
        while (true) {
            Live l = live.computeIfAbsent(id, this::load);
            synchronized (l) {
                if (l.closed) continue;   // dropped while we waited for the lock: load it again
                action.accept(l);
                return;
            }
        }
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
        Live l = new Live(id, duel, row.status(), row.result(), clock.instant());
        if (row.status() == Status.ACTIVE) {
            List<LiveDuel.Logged> more = duel.runBots();   // the log may stop where a bot was to answer
            try {
                store.append(id, more);
            } catch (RuntimeException e) {
                duel.close();
                throw e;
            }
            finishIfOver(l);
        }
        return l;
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
        for (Connection c : l.connections) c.send(state(l, c.player()));
    }

    private JsonNode state(Live l, int player) {
        return Views.state(json, l.id, l.duel, player, l.status.name(), l.result);
    }

    private void drop(Live l) {
        if (l.closed) return;
        l.closed = true;
        live.remove(l.id, l);
        if (l.duel != null) l.duel.close();
    }
}
