package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.HardBot;
import com.ygoleague.duel.bot.RandomBot;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.Win;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A duel in memory, with bots on its bot seats: what a session drives. Free of Spring and the database: it reports
 * each answer it accepts ({@link Logged}) and the caller saves them.
 * <p>
 * Every answer is logged, bots' too, so a replay never runs a bot: a duel resumes exactly even after the bots'
 * code changes. On replay the bots still see their prompts (their answers are thrown away for the logged ones), so
 * they pick up with the state they'd have had.
 * <p>
 * Not thread-safe: the caller holds a lock per duel.
 */
public final class LiveDuel implements AutoCloseable {

    /** Bot answers in a row before the duel counts as stuck (two bots that never end it, a loop). */
    static final int MAX_BOT_ANSWERS = 20_000;

    /**
     * Answers the random fallback tries for one prompt after the bot's was refused (YGO-118). It draws a new answer
     * each time, so a prompt with any legal answer gets one long before this.
     */
    static final int MAX_FALLBACK_TRIES = 500;

    private static final Logger LOG = LoggerFactory.getLogger(LiveDuel.class);

    /**
     * No bot could answer a prompt: every answer was refused or the bots failed (YGO-118). The duel can't go on from
     * here; the answers accepted before it are still good.
     */
    public static final class BotStuck extends RuntimeException {
        BotStuck(String message) {
            super(message);
        }
    }

    /** An accepted answer: the {@code seq}-th of the duel, by the spec's {@code player}. */
    public record Logged(int seq, int player, byte[] answer) {}

    /** The log can't be replayed: the engine or its data changed under it, or the log is damaged. */
    public static final class ReplayFailed extends Exception {
        ReplayFailed(String message) {
            super(message);
        }
    }

    private final DuelSpec spec;
    private final EngineDuel duel;
    private final Bot[] bots = new Bot[2], fallbacks = new Bot[2];   // by player; null for a human
    /** Every answer the core took, in order (YGO-263: the hard bot replays them into its copies of the duel). */
    private final List<byte[]> taken = new java.util.concurrent.CopyOnWriteArrayList<>();
    private int answers;
    private DuelResult conceded;   // or timed out, or abandoned: an end the core didn't decide
    /** By player: how a person is asked "respond?" (YGO-148, YGO-235). */
    private final Respond[] respond = {Respond.AUTOMATIC, Respond.AUTOMATIC};

    /**
     * How a person is asked "respond?" (YGO-148, YGO-235). {@code AUTOMATIC}: only when a card fits the moment
     * ({@link #notWorthAsking}); {@code EVERY}: every time (their Always or Bluff setting; Bluff's pause is the screen's);
     * {@code NEVER}: never, only to pick between mandatory effects that differ.
     */
    public enum Respond {
        AUTOMATIC, EVERY, NEVER;

        /** From the socket: {@code every}, {@code never}, anything else Automatic. */
        public static Respond of(String s) {
            return "every".equalsIgnoreCase(s) ? EVERY : "never".equalsIgnoreCase(s) ? NEVER : AUTOMATIC;
        }
    }

    private LiveDuel(DuelSpec spec, DuelEngine engine) {
        this.spec = spec;
        this.duel = engine.start(spec);
        Cards cards = Cards.of(engine);
        for (int p = 0; p < 2; p++) {
            DuelSpec.Player player = spec.players().get(p);
            if (player.controller() == DuelSpec.Controller.BOT) {
                bots[p] = Bots.create(player.bot(), player.plan(), player.personality(), Bots.seed(spec, p), cards);
                com.ygoleague.duel.bot.Bot.knowDeck(bots[p], spec, p);
                if (bots[p] instanceof HardBot h) {
                    h.attach(engine, spec, taken);
                    h.searching(false);   // until the duel is live: a replay's answers are thrown away
                }
                fallbacks[p] = new RandomBot(Bots.seed(spec, p) ^ 0x5DEECE66DL, cards);
            }
        }
        duel.advance();
    }

    /** The bots' answers count from here on: a hard bot searches again (YGO-263). */
    private LiveDuel live() {
        for (Bot b : bots) if (b instanceof HardBot h) h.searching(true);
        return this;
    }

    /** {@link EngineDuel#answer}, the answer kept in {@link #taken} when the core takes it. */
    private List<Message> send(byte[] answer, boolean onTheirBehalf) {
        List<Message> messages = duel.answer(answer, onTheirBehalf);
        if (!refused(messages)) taken.add(answer);
        return messages;
    }

    private List<Message> send(byte[] answer) {
        List<Message> messages = duel.answer(answer);
        if (!refused(messages)) taken.add(answer);
        return messages;
    }

    /**
     * Starts a new duel. Bots don't play yet: {@link #runBots} does that when a player is watching, so they see the
     * bot's moves (a bot that goes first plays its turn when its opponent connects).
     *
     * @throws IllegalArgumentException if the spec can't be played
     */
    public static LiveDuel start(DuelSpec spec, DuelEngine engine) {
        return new LiveDuel(spec, engine).live();
    }

    /** Rebuilds a duel from its spec and every answer given, in order. Bots don't play past the log. */
    public static LiveDuel replay(DuelSpec spec, List<Logged> log, DuelEngine engine) throws ReplayFailed {
        return replay(spec, log, engine, d -> {});
    }

    /**
     * {@link #replay(DuelSpec, List, DuelEngine)}, calling {@code afterEach} at the start and after each answer (YGO-125:
     * a replay's steps). A {@link RuntimeException} it throws stops the replay there and comes out of this call.
     */
    public static LiveDuel replay(DuelSpec spec, List<Logged> log, DuelEngine engine,
                                  java.util.function.Consumer<LiveDuel> afterEach) throws ReplayFailed {
        LiveDuel d = new LiveDuel(spec, engine);
        try {
            afterEach.accept(d);
            for (Logged l : log) {
                if (l.seq() != d.answers) throw new ReplayFailed("answer " + l.seq() + " where " + d.answers + " was expected");
                Prompt p = d.duel.prompt().orElseThrow(() -> new ReplayFailed("answer " + l.seq() + " after the duel ended"));
                int player = d.duel.playerAt(p.player());
                if (player != l.player())
                    throw new ReplayFailed("answer " + l.seq() + " by player " + l.player() + ", but player " + player + " was asked");
                if (d.bots[player] != null) {
                    try {
                        d.bots[player].answer(p, d.duel.board(p.player()));   // keeps the bot's state
                    } catch (RuntimeException e) {
                        // As it did live (YGO-118): its answer is thrown away anyway, so a failing bot can't stop a replay.
                        LOG.warn("Bot for player {} failed on replay at {}: {}", player, p, e.toString());
                    }
                }
                // A pass the service gave for a human keeps what they haven't seen, as it did live.
                byte[] given = d.bots[player] == null ? forThem(p, Respond.AUTOMATIC) : null;
                boolean onTheirBehalf = given != null && java.util.Arrays.equals(l.answer(), given);
                if (refused(d.send(l.answer(), onTheirBehalf)))
                    throw new ReplayFailed("answer " + l.seq() + " was refused on replay");
                d.answers++;
                afterEach.accept(d);
            }
            return d.live();
        } catch (ReplayFailed | RuntimeException e) {
            d.close();
            throw e;
        }
    }

    /**
     * A human's answer to the prompt waiting for {@code player}. Returns the answers to log, the human's first, then
     * the bots' that followed; empty if the core refused it (the prompt still waits).
     *
     * @throws IllegalStateException if no prompt waits for that player
     */
    public List<Logged> answer(int player, byte[] answer) {
        return answer(player, answer, () -> {});
    }

    /** {@link #answer(int, byte[])}, calling {@code afterEach} after the human's answer and after each bot answer. */
    public List<Logged> answer(int player, byte[] answer, Runnable afterEach) {
        Prompt p = promptFor(player).orElseThrow(() -> new IllegalStateException("nothing is waiting for player " + player));
        if (bots[player] != null) throw new IllegalStateException("player " + player + " is a bot");
        if (refused(send(answer))) return List.of();
        List<Logged> out = new ArrayList<>();
        out.add(new Logged(answers++, player, answer));
        afterEach.run();
        out.addAll(runBots(afterEach));
        return out;
    }

    /**
     * Lets bots answer until a human must, or the duel ends; the answers to log. A human's "respond?" that isn't worth
     * asking ({@link #notWorthAsking}) is passed for them on the way. After a start, or a replay that stopped on a bot's
     * prompt.
     */
    public List<Logged> runBots() {
        return runBots(() -> {});
    }

    /** {@link #runBots()}, calling {@code afterEach} after each bot answer (to show the bot's moves one by one). */
    public List<Logged> runBots(Runnable afterEach) {
        List<Logged> out = new ArrayList<>();
        while (!finished()) {
            Prompt p = duel.prompt().orElseThrow();
            int player = duel.playerAt(p.player());
            if (bots[player] == null) {
                // A "respond?" not worth asking: pass for them, as EDOPro's client does, so the opponent's turn isn't
                // split into a round trip per moment; and a mandatory effect with no choice to make (YGO-235, YGO-303). Logged
                // like any answer, so replays don't depend on this rule.
                byte[] given = forThem(p, respond[player]);
                if (given == null) break;
                // Their "what happened" keeps growing: they haven't seen this moment (the start of their turn, say).
                if (refused(send(given, true))) break;
                out.add(new Logged(answers++, player, given));
                continue;
            }
            if (out.size() >= MAX_BOT_ANSWERS) throw new BotStuck("bots answered " + MAX_BOT_ANSWERS + " prompts in a row");
            byte[] a = botAnswer(player, p);
            out.add(new Logged(answers++, player, a));
            afterEach.run();
        }
        return out;
    }

    /**
     * A bot's answer to its prompt, given to the core and accepted (YGO-118). The bot first; if it fails or the core
     * refuses its answer, the random fallback, up to {@link #MAX_FALLBACK_TRIES} times; then no answer (cancel, pass),
     * which some prompts take. Failures are logged with the prompt, so a card the bots can't handle can be found.
     *
     * @throws BotStuck if nothing was accepted
     */
    private byte[] botAnswer(int player, Prompt p) {
        byte[] a = attempt(bots[player], player, p);
        if (a != null) return a;
        for (int i = 0; i < MAX_FALLBACK_TRIES; i++) {
            a = attempt(fallbacks[player], player, p);
            if (a != null) {
                if (i > 0) LOG.warn("Bot for player {} needed {} random answers for {}", player, i + 1, p);
                return a;
            }
        }
        byte[] none = Answers.none();
        if (!refused(send(none))) {
            LOG.warn("Bot for player {} found no answer for {}; cancelled it", player, p);
            return none;
        }
        throw new BotStuck("no answer the rules accept for player " + player + "'s " + p);
    }

    /** One bot's answer, if the bot gave one and the core accepted it; null otherwise (and the prompt waits again). */
    private byte[] attempt(Bot bot, int player, Prompt p) {
        byte[] a;
        try {
            a = bot.answer(p, duel.board(p.player()));
        } catch (RuntimeException e) {
            LOG.warn("{} for player {} failed on {}", bot.getClass().getSimpleName(), player, p, e);
            return null;
        }
        return a != null && !refused(send(a)) ? a : null;
    }

    /** For tests: a bot of the test's in a seat (a bot that fails, say). */
    void useBots(int player, Bot bot, Bot fallback) {
        bots[player] = bot;
        fallbacks[player] = fallback;
    }

    /** What's waiting to be answered, for an error report. */
    public String waiting() {
        return duel.prompt().map(Object::toString).orElse(finished() ? "nothing: the duel is over" : "nothing");
    }

    /**
     * Whether a "respond?" is passed without asking (YGO-114): nothing can respond, or nothing's timing hints say now is
     * the moment. The core counts those in {@code specialCount}: optional triggers, effects whose hint timing matches
     * (a Trap that answers attacks, at an attack), and every effect during a chain or at an attack declaration. EDOPro's
     * client passes the same ones by default; otherwise a card that could be activated at any moment (a free-chain Trap)
     * asks at every step of every phase. A forced chain (mandatory effects) isn't a "respond?": see {@link #noChoice}.
     */
    static boolean notWorthAsking(SelectChain c) {
        return !c.forced() && (c.chains().isEmpty() || c.specialCount() == 0);
    }

    /**
     * What the service answers for a person at {@code p}, or null to ask them: a "respond?" their setting passes, or a
     * mandatory effect when there's no choice to make: the only one (YGO-303: Venom Swamp's End Phase counters waited
     * for a click), or the next of several that are all the same card's same effect (YGO-235: three Robbin' Goblins
     * asked twice which to chain first, though the order can't matter). Different mandatory effects at once are still
     * asked: their order is the player's.
     */
    static byte[] forThem(Prompt p, Respond respond) {
        if (!(p instanceof SelectChain c)) return null;
        if (c.forced()) return noChoice(c) ? Answers.index(0) : null;
        return switch (respond) {
            case NEVER -> Answers.none();
            case EVERY -> null;
            case AUTOMATIC -> notWorthAsking(c) ? Answers.none() : null;
        };
    }

    /** Whether a mandatory chain leaves nothing to choose: one effect, or copies of one card's one effect. */
    static boolean noChoice(SelectChain c) {
        return c.chains().size() == 1 || sameEffects(c);
    }

    /** Whether a chain's options are all one card's one effect (copies of it): which goes first can't matter. */
    static boolean sameEffects(SelectChain c) {
        if (c.chains().size() < 2) return false;
        var first = c.chains().getFirst();
        return c.chains().stream().allMatch(a -> a.card().code() == first.card().code() && a.description() == first.description());
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Retry;
    }

    /** A player gives up; the other wins. */
    public DuelResult concede(int player) {
        return lose(player, DuelResult.Reason.CONCEDED);
    }

    /** A player loses without the core deciding it (YGO-148: out of time, or gone and the opponent claimed the win). */
    public DuelResult lose(int player, DuelResult.Reason reason) {
        if (finished()) throw new IllegalStateException("the duel is over");
        conceded = new DuelResult(1 - player, reason, null, duel.turn(), lp());
        return conceded;
    }

    /**
     * How a human is asked "respond?" ({@link Respond}; Automatic by default). Not saved: the player's screen sends it
     * on connecting.
     */
    public void respond(int player, Respond mode) {
        respond[player] = mode;
    }

    /** Whether the prompt waiting for {@code player} is a "respond?" Automatic would pass (a Bluff screen passes it). */
    public boolean passable(int player) {
        return promptFor(player).orElse(null) instanceof SelectChain c && !c.forced() && notWorthAsking(c);
    }

    /** Whether the service would answer the prompt waiting for {@code player} itself, with their current setting. */
    public boolean answersFor(int player) {
        return bots[player] == null && promptFor(player).map(p -> forThem(p, respond[player]) != null).orElse(false);
    }

    /** The turn being played, from 1. */
    public int turn() {
        return duel.turn();
    }

    public boolean finished() {
        return conceded != null || duel.finished();
    }

    /** How it ended, once it has. */
    public Optional<DuelResult> result() {
        if (conceded != null) return Optional.of(conceded);
        return duel.result().map(this::result);
    }

    private DuelResult result(Win w) {
        Integer winner = w.draw() ? null : duel.playerAt(w.player());
        return new DuelResult(winner, DuelResult.reasonOf(w.draw(), w.reason()), w.reason(), duel.turn(), lp());
    }

    private List<Integer> lp() {
        int[] bySeat = duel.board(0).lp();
        Integer[] byPlayer = new Integer[2];
        for (int seat = 0; seat < 2; seat++) byPlayer[duel.playerAt(seat)] = bySeat[seat];
        return List.of(byPlayer);
    }

    /** The player (the spec's) whose answer the duel waits for, if any. */
    public Optional<Integer> waitingFor() {
        if (finished()) return Optional.empty();
        return duel.prompt().map(p -> duel.playerAt(p.player()));
    }

    /** The prompt waiting for {@code player}, if it's theirs. */
    public Optional<Prompt> promptFor(int player) {
        if (finished()) return Optional.empty();
        return duel.prompt().filter(p -> duel.playerAt(p.player()) == player);
    }

    /** What the card pick waiting for {@code player} is for ({@link EngineDuel#promptHint()}), if it's theirs. */
    public java.util.OptionalLong promptHintFor(int player) {
        return promptFor(player).isPresent() ? duel.promptHint() : java.util.OptionalLong.empty();
    }

    /** What {@code player} may see. */
    public Board board(int player) {
        return duel.board(duel.seatOf(player));
    }

    /**
     * Whether {@code player} sees what their opponent knows as it happens (YGO-151): a human facing a bot, in a duel
     * started with {@link DuelSpec#reveal()}. Never between two people.
     */
    public boolean revealed(int player) {
        return spec.reveal() && spec.players().get(player).controller() == DuelSpec.Controller.HUMAN
                && spec.players().get(1 - player).controller() == DuelSpec.Controller.BOT;
    }

    /**
     * What {@code player} is shown: {@link #board}, or with the opponent's hand, face-down cards and Extra Deck too
     * ({@link EngineDuel#revealedBoard}) when {@link #revealed} or in a replay (Theo: replays show everything).
     */
    public Board view(int player, boolean replay) {
        int seat = duel.seatOf(player);
        return replay || revealed(player) ? duel.revealedBoard(seat) : duel.board(seat);
    }

    /**
     * What a spectator is shown (YGO-193): the duel from player 0's side of the table (a match's host, so the view doesn't
     * flip between games), knowing only what's public ({@link EngineDuel#neutralBoard}).
     */
    public Board spectatorView() {
        return duel.neutralBoard(duel.seatOf(0));
    }

    /** What's left of {@code player}'s Main Deck, sorted, not in order ({@link EngineDuel#deckContents}, YGO-305). */
    public List<Board.Card> deckContents(int player) {
        return duel.deckContents(duel.seatOf(player));
    }

    /** {@code player}'s Main Deck in order, bottom first ({@link EngineDuel#deckOrder}): replays only (YGO-154). */
    public List<Integer> deckOrder(int player) {
        return duel.deckOrder(duel.seatOf(player));
    }

    public int seatOf(int player) {
        return duel.seatOf(player);
    }

    /** Answers accepted so far: the next one's {@code seq}. */
    public int answers() {
        return answers;
    }

    public DuelSpec spec() {
        return spec;
    }

    public boolean isBot(int player) {
        return bots[player] != null;
    }

    @Override
    public void close() {
        duel.close();
    }
}
