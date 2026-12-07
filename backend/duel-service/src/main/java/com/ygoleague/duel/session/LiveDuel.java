package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.RandomBot;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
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
     * Starts a new duel and lets bots play until a human must answer. The bots' answers are in {@code log}.
     *
     * @throws IllegalArgumentException if the spec can't be played
     */
    public static LiveDuel start(DuelSpec spec, DuelEngine engine, List<Logged> log) {
        LiveDuel d = new LiveDuel(spec, engine);
        try {
            log.addAll(d.runBots());
            return d;
        } catch (RuntimeException e) {
            d.close();
            throw e;
        }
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
                if (refused(d.duel.answer(l.answer())))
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
        Prompt p = promptFor(player).orElseThrow(() -> new IllegalStateException("nothing is waiting for player " + player));
        if (bots[player] != null) throw new IllegalStateException("player " + player + " is a bot");
        if (refused(duel.answer(answer))) return List.of();
        List<Logged> out = new ArrayList<>();
        out.add(new Logged(answers++, player, answer));
        out.addAll(runBots());
        return out;
    }

    /**
     * Lets bots answer until a human must, or the duel ends; the answers to log. After a replay, in case the log
     * stopped on a bot's prompt.
     */
    public List<Logged> runBots() {
        List<Logged> out = new ArrayList<>();
        boolean lastRefused = false;
        while (!finished()) {
            Prompt p = duel.prompt().orElseThrow();
            int player = duel.playerAt(p.player());
            if (bots[player] == null) break;
            if (out.size() >= MAX_BOT_ANSWERS) throw new IllegalStateException("bots answered " + MAX_BOT_ANSWERS + " prompts in a row");
            Bot bot = lastRefused ? fallbacks[player] : bots[player];
            byte[] a = bot.answer(p, duel.board(p.player()));
            lastRefused = refused(duel.answer(a));
            if (!lastRefused) out.add(new Logged(answers++, player, a));
        }
        return out;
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
