package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Cards;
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
    private int answers;
    private DuelResult conceded;

    private LiveDuel(DuelSpec spec, DuelEngine engine) {
        this.spec = spec;
        this.duel = engine.start(spec);
        Cards cards = Cards.of(engine);
        for (int p = 0; p < 2; p++) {
            DuelSpec.Player player = spec.players().get(p);
            if (player.controller() == DuelSpec.Controller.BOT) {
                bots[p] = Bots.create(player.bot(), Bots.seed(spec, p), cards);
                fallbacks[p] = new RandomBot(Bots.seed(spec, p) ^ 0x5DEECE66DL, cards);
            }
        }
        duel.advance();
    }

    /**
     * Starts a new duel. Bots don't play yet: {@link #runBots} does that when a player is watching, so they see the
     * bot's moves (a bot that goes first plays its turn when its opponent connects).
     *
     * @throws IllegalArgumentException if the spec can't be played
     */
    public static LiveDuel start(DuelSpec spec, DuelEngine engine) {
        return new LiveDuel(spec, engine);
    }

    /** Rebuilds a duel from its spec and every answer given, in order. Bots don't play past the log. */
    public static LiveDuel replay(DuelSpec spec, List<Logged> log, DuelEngine engine) throws ReplayFailed {
        LiveDuel d = new LiveDuel(spec, engine);
        try {
            for (Logged l : log) {
                if (l.seq() != d.answers) throw new ReplayFailed("answer " + l.seq() + " where " + d.answers + " was expected");
                Prompt p = d.duel.prompt().orElseThrow(() -> new ReplayFailed("answer " + l.seq() + " after the duel ended"));
                int player = d.duel.playerAt(p.player());
                if (player != l.player())
                    throw new ReplayFailed("answer " + l.seq() + " by player " + l.player() + ", but player " + player + " was asked");
                if (d.bots[player] != null) d.bots[player].answer(p, d.duel.board(p.player()));   // keeps the bot's state
                // A pass the service gave for a human keeps what they haven't seen, as it did live.
                boolean onTheirBehalf = d.bots[player] == null && p instanceof SelectChain c && notWorthAsking(c)
                        && java.util.Arrays.equals(l.answer(), Answers.none());
                if (refused(d.duel.answer(l.answer(), onTheirBehalf)))
                    throw new ReplayFailed("answer " + l.seq() + " was refused on replay");
                d.answers++;
            }
            return d;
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
        if (refused(duel.answer(answer))) return List.of();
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
        boolean lastRefused = false;
        while (!finished()) {
            Prompt p = duel.prompt().orElseThrow();
            int player = duel.playerAt(p.player());
            if (bots[player] == null) {
                // A "respond?" not worth asking: pass for them, as EDOPro's client does, so the opponent's turn isn't
                // split into a round trip per moment. Logged like any answer, so replays don't depend on this rule.
                if (!(p instanceof SelectChain c) || !notWorthAsking(c)) break;
                // Their "what happened" keeps growing: they haven't seen this moment (the start of their turn, say).
                if (refused(duel.answer(Answers.none(), true))) break;
                out.add(new Logged(answers++, player, Answers.none()));
                continue;
            }
            if (out.size() >= MAX_BOT_ANSWERS) throw new IllegalStateException("bots answered " + MAX_BOT_ANSWERS + " prompts in a row");
            Bot bot = lastRefused ? fallbacks[player] : bots[player];
            byte[] a = bot.answer(p, duel.board(p.player()));
            lastRefused = refused(duel.answer(a));
            if (!lastRefused) {
                out.add(new Logged(answers++, player, a));
                afterEach.run();
            }
        }
        return out;
    }

    /**
     * Whether a "respond?" is passed without asking (YGO-114): nothing can respond, or nothing's timing hints say now is
     * the moment. The core counts those in {@code specialCount}: optional triggers, effects whose hint timing matches
     * (a Trap that answers attacks, at an attack), and every effect during a chain or at an attack declaration. EDOPro's
     * client passes the same ones by default; otherwise a card that could be activated at any moment (a free-chain Trap)
     * asks at every step of every phase. A forced chain (mandatory effects) is always asked.
     */
    static boolean notWorthAsking(SelectChain c) {
        return !c.forced() && (c.chains().isEmpty() || c.specialCount() == 0);
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Retry;
    }

    /** A player gives up; the other wins. */
    public DuelResult concede(int player) {
        if (finished()) throw new IllegalStateException("the duel is over");
        conceded = new DuelResult(1 - player, DuelResult.Reason.CONCEDED, null, duel.turn(), lp());
        return conceded;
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

    /** What {@code player} may see. */
    public Board board(int player) {
        return duel.board(duel.seatOf(player));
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
