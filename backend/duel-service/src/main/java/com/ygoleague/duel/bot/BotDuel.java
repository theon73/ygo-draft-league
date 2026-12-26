package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.Win;

import java.util.List;

/**
 * One duel between two bots, start to finish, with no one watching: the headless runner's unit ({@link Simulation}).
 * <p>
 * A bot whose answer the core refuses (a bug in the bot) gets a level-0 answer for that prompt instead, so the duel
 * goes on; {@link Outcome#refused()} counts them, and should stay 0.
 */
public final class BotDuel {

    /** Duels that run longer are stopped and count as unfinished (a loop, or two bots that can't hurt each other). */
    public static final int MAX_TURNS = 300, MAX_ANSWERS = 100_000;

    private BotDuel() {}

    /**
     * How a duel went. Players are the spec's (0 and 1), not seats.
     *
     * @param winner      0 or 1; -1 for a draw or an unfinished duel
     * @param reason      the core's {@code WIN_REASON_*} (1 LP, 2 deck-out, 0x10 and up a card's own win), -1 if unfinished
     * @param lp          Life Points left, by player
     * @param firstPlayer who took the first turn
     * @param refusedPrompts the prompts whose bot answer was refused, each as the prompt reads (YGO-187: the pool check
     *                       groups them)
     * @param specialSummons the Special Summons by the summoned monster's kind (fusion, synchro, xyz, link, ritual,
     *                       pendulum, other): which mechanics a run exercised (YGO-187)
     */
    public record Outcome(int winner, boolean finished, int reason, int turns, int[] lp, int firstPlayer, int answers,
                          int refused, List<String> scriptErrors, List<String> refusedPrompts,
                          java.util.Map<String, Integer> specialSummons) {

        public Outcome(int winner, boolean finished, int reason, int turns, int[] lp, int firstPlayer, int answers,
                       int refused, List<String> scriptErrors) {
            this(winner, finished, reason, turns, lp, firstPlayer, answers, refused, scriptErrors, List.of(), java.util.Map.of());
        }
    }

    /** A Special Summoned monster's kind, by its card type: the most specific of the Extra Deck kinds, Ritual, Pendulum. */
    static String summonKind(int type) {
        if ((type & 0x4000000) != 0) return "link";
        if ((type & 0x800000) != 0) return "xyz";
        if ((type & 0x2000) != 0) return "synchro";
        if ((type & 0x40) != 0) return "fusion";
        if ((type & 0x80) != 0) return "ritual";
        if ((type & 0x1000000) != 0) return "pendulum";
        return "other";
    }

    /**
     * Sees every message of a duel as it happens, with the duel to map seats to players (YGO-207: the card-power run
     * records which cards each player drew and played).
     */
    public interface Watcher {
        void seen(List<Message> messages, EngineDuel duel);
    }

    /**
     * Sees every board a bot is shown, just before it answers (YGO-232: the training-data writer describes the board for
     * the learned bot's model). {@code player} is the spec's player.
     */
    public interface Recorder {
        void asked(int player, Prompt prompt, Board board);
    }

    /** Plays {@code spec} with the bots its players name ({@link Bots}). */
    public static Outcome play(DuelEngine engine, DuelSpec spec) {
        return play(engine, spec, (Watcher) null);
    }

    /** {@link #play(DuelEngine, DuelSpec)}, every message shown to {@code watcher} (null for none). */
    public static Outcome play(DuelEngine engine, DuelSpec spec, Watcher watcher) {
        return play(engine, spec, watcher, null);
    }

    /** {@link #play(DuelEngine, DuelSpec, Watcher)}, every board a bot is shown seen by {@code recorder} (null for none). */
    public static Outcome play(DuelEngine engine, DuelSpec spec, Watcher watcher, Recorder recorder) {
        Cards cards = Cards.of(engine);
        Bot[] bots = new Bot[2];
        for (int p = 0; p < 2; p++) bots[p] = Bots.create(spec.players().get(p).bot(), spec.players().get(p).plan(), spec.players().get(p).personality(),
                Bots.seed(spec, p), cards);
        return play(engine, spec, bots[0], bots[1], watcher, recorder);
    }

    /** Plays {@code spec} with {@code bot0} for its player 0 and {@code bot1} for player 1. */
    public static Outcome play(DuelEngine engine, DuelSpec spec, Bot bot0, Bot bot1) {
        return play(engine, spec, bot0, bot1, null);
    }

    /** {@link #play(DuelEngine, DuelSpec, Bot, Bot)}, every message shown to {@code watcher} (null for none). */
    public static Outcome play(DuelEngine engine, DuelSpec spec, Bot bot0, Bot bot1, Watcher watcher) {
        return play(engine, spec, bot0, bot1, watcher, null);
    }

    /** {@link #play(DuelEngine, DuelSpec, Bot, Bot, Watcher)}, every board a bot is shown seen by {@code recorder}. */
    public static Outcome play(DuelEngine engine, DuelSpec spec, Bot bot0, Bot bot1, Watcher watcher, Recorder recorder) {
        Bot.knowDeck(bot0, spec, 0);
        Bot.knowDeck(bot1, spec, 1);
        Cards cards = Cards.of(engine);
        try (EngineDuel duel = engine.start(spec)) {
            Bot[] bySeat = new Bot[2];
            Bot[] fallback = new Bot[2];
            for (int seat = 0; seat < 2; seat++) {
                int player = duel.playerAt(seat);
                bySeat[seat] = player == 0 ? bot0 : bot1;
                fallback[seat] = new RandomBot(Bots.seed(spec, player) ^ 0x5DEECE66DL, cards);
            }
            List<byte[]> history = new java.util.ArrayList<>();   // every answer sent: a SearchBot replays them (YGO-165)
            for (Bot b : bySeat) {
                if (b instanceof SearchBot s) s.attach(engine, spec, history);
                if (b instanceof HardBot h) h.attach(engine, spec, history);
            }
            List<Message> messages = duel.advance();
            if (watcher != null) watcher.seen(messages, duel);
            int answers = 0, refused = 0;
            List<String> refusedPrompts = new java.util.ArrayList<>();
            java.util.Map<String, Integer> summons = new java.util.TreeMap<>();
            countSummons(messages, cards, summons);
            while (!duel.finished() && duel.turn() <= MAX_TURNS && answers < MAX_ANSWERS) {
                Prompt p = duel.prompt().orElseThrow();
                boolean wasRefused = !messages.isEmpty() && messages.getLast() instanceof Retry;
                if (wasRefused) {
                    refused++;
                    String text = p.toString();
                    refusedPrompts.add(text.length() > 400 ? text.substring(0, 400) + "..." : text);
                }
                Bot bot = wasRefused ? fallback[p.player()] : bySeat[p.player()];
                Board board = duel.board(p.player());
                if (recorder != null) recorder.asked(duel.playerAt(p.player()), p, board);
                byte[] answer = bot.answer(p, board);
                history.add(answer);
                messages = duel.answer(answer);
                if (watcher != null) watcher.seen(messages, duel);
                countSummons(messages, cards, summons);
                answers++;
            }
            int[] lp = new int[2];
            int[] bySeatLp = duel.board(0).lp();
            for (int seat = 0; seat < 2; seat++) lp[duel.playerAt(seat)] = bySeatLp[seat];
            Win win = duel.result().orElse(null);
            int winner = win == null || win.draw() ? -1 : duel.playerAt(win.player());
            return new Outcome(winner, win != null, win == null ? -1 : win.reason(), duel.turn(), lp, duel.playerAt(0),
                    answers, refused, duel.scriptErrors(), List.copyOf(refusedPrompts), java.util.Map.copyOf(summons));
        }
    }

    private static void countSummons(List<Message> messages, Cards cards, java.util.Map<String, Integer> into) {
        for (Message m : messages) {
            if (!(m instanceof Message.Summoning s) || s.type() != Message.MSG_SPSUMMONING) continue;
            int type = cards == null ? 0 : cards.card(s.card().code()).map(c -> c.type()).orElse(0);
            into.merge(summonKind(type), 1, Integer::sum);
        }
    }
}
