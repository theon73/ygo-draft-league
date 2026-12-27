package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * The hard bot (YGO-263; people opt in to it): today's bot, except that in its own Main Phase it tries its options by
 * playing each one out to the end of the duel a few times, and plays the one that wins most. The ceiling experiment
 * (YGO-262, docs/learned-bot/phase3b-ceiling.md) measured this way of choosing: 56% against today's bot on random decks
 * once it can't see the opponent's cards, 89% for Monarchs against Zombies with 4 playouts (today's bot: 70.5%).
 * <p>
 * <b>A decision.</b> At its Main Phase prompt, no chain going, with two or more options: the rules' own pick and the
 * best others by a quick score ({@link #prior}), up to {@link #CANDIDATES}, going to battle and ending the turn
 * included; options a decided card rule forbids ({@link CardRules#hardRule}) are left out, and so is going to battle
 * with nothing that can attack ({@link #canAttack}). Each is played out {@link #PLAYOUTS} times by today's bots on both
 * sides, in copies of the duel. An option replaces the rules' pick only when its share of playouts won is more than
 * {@link #MARGIN} higher; going to battle or ending the turn instead of the rules' pick must be higher again in
 * {@link #CONFIRM_PLAYOUTS} fresh playouts each (YGO-264, {@link #passes}). Every other prompt
 * is the rules' own answer.
 * <p>
 * <b>Fair information</b> (docs/bot-card-rules.md; Theo, 2026-12-17 and 2026-12-26): a copy is the real duel replayed
 * from its spec and every answer so far, then changed so it holds nothing the bot can't know. Both decks are reshuffled
 * (playout {@code r} shuffles {@code r} times, so every option of one playout meets the same draws), and the
 * opponent's hand and face-down cards are dealt anew from their own deck ({@link EngineDuel#redealHand},
 * {@link EngineDuel#redealSetCards}). What the bot does know stays: the opponent's decklist, as every bot now does, the
 * hand cards it knows are there (searched, shown: {@link Memory#opponentHand}) and the face-down cards it was shown or
 * saw face-up before ({@link Memory#recall}); only the rest are dealt anew.
 * <p>
 * <b>Cost</b> (YGO-262's measure, one core): a decision took a median 1.6 s, 95th percentile 3 s. The playouts run on
 * a shared pool of threads ({@code hardbot.threads}, default up to 4), and a decision has {@link #BUDGET_MILLIS}: what
 * hasn't finished by then doesn't count, and with too little played the rules' pick stands. While a duel's log is
 * replayed into it ({@link #searching}) it doesn't search: its answers are thrown away then.
 */
public final class HardBot implements Bot {

    /** Most options tried per decision (K), the rules' pick included. */
    static final int CANDIDATES = 6;
    /** Playouts per option. */
    static final int PLAYOUTS = 4;
    /** How much higher an option's share of playouts won must be to replace the rules' pick: more than one playout in four. */
    static final double MARGIN = 0.25;
    /** A decision's time; playouts still running then are dropped. */
    static final long BUDGET_MILLIS = Long.getLong("hardbot.budgetMillis", 4000);
    /**
     * Fresh playouts each for the rules' pick and an option that {@link #passes}, before the option replaces it
     * (YGO-264): in Khuf's duels of 2026-12-26, 4 a side often measured luck. The Harpies on turn 3 went to battle with
     * no monster and summoned in Main Phase 2, instead of summoning Harpie Lady 1 and attacking an empty field (over 300
     * playouts a side: 0.60 against 0.56, too close to tell). Of the 17 changes in those duels, 7 fail this check.
     */
    static final int CONFIRM_PLAYOUTS = 16;
    /** How much higher the option's share of the fresh playouts must be: more than three in sixteen. */
    static final double CONFIRM_MARGIN = 3.0 / 16;
    /** Fewest playouts an option needs, the rules' pick included, to be compared. */
    static final int MIN_PLAYOUTS = 2;
    /** A playout longer than this many answers is dropped (a loop). */
    static final int MAX_PLAYOUT_ANSWERS = 5000;

    /** Numbers over every HardBot in the JVM: for simulations' reports and the service's logs. */
    public static final AtomicLong DECISIONS = new AtomicLong(), OVERRIDES = new AtomicLong(), UNCONFIRMED = new AtomicLong(),
            PLAYOUTS_RUN = new AtomicLong(),
            OUT_OF_TIME = new AtomicLong(), NANOS = new AtomicLong(), OUT_OF_STEP = new AtomicLong();
    /** Each decision's time in milliseconds, for a simulation's percentiles (simulations only read it). */
    public static final java.util.Queue<Integer> MILLIS = new java.util.concurrent.ConcurrentLinkedQueue<>();

    private static final ExecutorService POOL = Executors.newFixedThreadPool(threads(), new java.util.concurrent.ThreadFactory() {
        private final AtomicInteger n = new AtomicInteger();

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "hard-bot-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    });

    private static int threads() {
        int cores = Runtime.getRuntime().availableProcessors();
        return Math.max(1, Integer.getInteger("hardbot.threads", Math.min(4, Math.max(1, cores - 1))));
    }

    private final Bot fallback;
    private final Cards cards;
    private final CardRules rules;
    private final long seed;
    /** What it has seen of the opponent's cards, kept as its fallback keeps its own: what a re-deal leaves alone. */
    private final Memory memory = new Memory();

    private DuelEngine engine;
    private DuelSpec spec;
    private List<byte[]> history;
    private volatile boolean searching = true;

    /** @param fallback the bot it plays as everywhere it doesn't search: today's bot, with the deck's game plan if any */
    public HardBot(Bot fallback, Cards cards, long seed) {
        this.fallback = fallback;
        this.cards = cards;
        this.rules = new CardRules(new Values(CardTags.shipped()), cards);
        this.seed = seed;
    }

    /** The duel it plays in: its spec and every answer the duel has taken so far (a live list, appended to as it goes). */
    public void attach(DuelEngine engine, DuelSpec spec, List<byte[]> history) {
        this.engine = engine;
        this.spec = spec;
        this.history = history;
    }

    /** Whether it searches: off while a duel's log is replayed into it, so a reload doesn't redo every decision. */
    public void searching(boolean on) {
        searching = on;
    }

    @Override
    public void knowDeck(List<Integer> main) {
        fallback.knowDeck(main);
    }

    @Override
    public void knowOpponentDeck(List<Integer> main) {
        fallback.knowOpponentDeck(main);
    }

    @Override
    public byte[] answer(Prompt prompt, Board board) {
        byte[] own = fallback.answer(prompt, board);   // always asked, so its own bookkeeping stays as if it played
        memory.update(board, CardTags.shipped(), cards);
        if (!searching || engine == null || !(prompt instanceof SelectIdleCmd m) || !searchable(board)) return own;
        List<byte[]> tried = candidates(m, own, board);
        if (tried.size() < 2) return own;
        long start = System.nanoTime();
        DECISIONS.incrementAndGet();
        try {
            return decide(tried, prompt.player(), own, memory.opponentHand(), shownSetCards(board));
        } finally {
            long nanos = System.nanoTime() - start;
            NANOS.addAndGet(nanos);
            if (MILLIS.size() < 1_000_000) MILLIS.add((int) (nanos / 1_000_000));
        }
    }

    /** The bot's own Main Phase 1 or 2, no chain going. */
    private static boolean searchable(Board board) {
        return board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2) && board.chain().isEmpty();
    }

    /** The options to try: the rules' pick first, then the others by {@link #prior}, up to {@link #CANDIDATES}. */
    List<byte[]> candidates(SelectIdleCmd m, byte[] own, Board board) {
        List<byte[]> others = new ArrayList<>();
        boolean ownListed = false;
        for (byte[] o : SearchBot.options(m)) {
            if (Arrays.equals(o, own)) {
                ownListed = true;
                continue;
            }
            int[] ti = kind(o);
            if (ti[0] == SearchBot.ACTIVATE && rules.hardRule(m.activatable().get(ti[1]), board) != null) continue;
            if (ti[0] == SearchBot.TO_BATTLE && !canAttack(board)) continue;   // YGO-264: Main Phase 1 given away for nothing
            others.add(o);
        }
        if (!ownListed) return List.of(own);   // a pick no option names (a shuffle): nothing to compare it with
        others.sort(Comparator.comparingInt((byte[] o) -> prior(m, o, board)).reversed());
        List<byte[]> out = new ArrayList<>();
        out.add(own);
        for (byte[] o : others) if (out.size() < CANDIDATES) out.add(o);
        return out;
    }

    /**
     * Whether going to battle now can do anything: a monster of the bot's in face-up Attack Position. Without one, the
     * Battle Phase is the rules' pick put off to Main Phase 2 less its attacks (YGO-264: the Harpies went to battle
     * with an empty field and summoned two monsters after it).
     */
    static boolean canAttack(Board board) {
        return board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
    }

    /**
     * The opponent's face-down cards the bot knows (shown to it, or seen face-up before they were turned face-down), as
     * {@link EngineDuel#redealSetCards(int, java.util.Set)} takes their zones.
     */
    private java.util.Set<Integer> shownSetCards(Board board) {
        java.util.Set<Integer> zones = new java.util.HashSet<>();
        java.util.stream.Stream.concat(board.opponent().fieldMonsters(), board.opponent().fieldSpells())
                .filter(c -> !c.faceUp() && memory.recall(c) != null)
                .forEach(c -> zones.add((c.location() & 0x7f) * 100 + c.sequence()));
        return zones;
    }

    /**
     * The rules' pick ({@code tried}'s first) unless another option's playouts beat it by the margin; an option that
     * {@link #passes} must then beat it again by {@link #CONFIRM_MARGIN} in {@link #CONFIRM_PLAYOUTS} fresh ones each
     * (YGO-264), all in the one budget.
     * {@code knownHand} and {@code shownSet}: what each playout's re-deal leaves in place.
     */
    private byte[] decide(List<byte[]> tried, int seat, byte[] own, java.util.Map<Integer, Integer> knownHand,
                          java.util.Set<Integer> shownSet) {
        List<byte[]> history = List.copyOf(this.history);
        long base = seed + 31L * history.size();
        long deadline = System.nanoTime() + BUDGET_MILLIS * 1_000_000;
        Tally screen = play(tried, 1, PLAYOUTS, deadline, history, seat, base, knownHand, shownSet);
        if (screen == null) return own;
        int best = screen.best(MARGIN);
        if (best < 0) return own;
        if (!passes(tried.get(best))) {
            OVERRIDES.incrementAndGet();
            return tried.get(best);
        }
        // The screen's best of five was picked for beating the rules' pick, luck included: only fresh playouts can
        // say whether it really does (playout r+PLAYOUTS reshuffles differently from every screen playout).
        Tally fresh = play(List.of(own, tried.get(best)), PLAYOUTS + 1, PLAYOUTS + CONFIRM_PLAYOUTS, deadline, history,
                seat, base, knownHand, shownSet);
        if (fresh == null || fresh.best(CONFIRM_MARGIN, CONFIRM_PLAYOUTS / 2) < 0) {
            UNCONFIRMED.incrementAndGet();
            return own;
        }
        OVERRIDES.incrementAndGet();
        return tried.get(best);
    }

    /**
     * Whether an option gives something up: going to battle or ending the turn, where the rules' pick would summon,
     * activate or attack. Only these are confirmed (YGO-264): they're the changes people see as the bot forgetting to
     * play (Khuf's duels: no attack with Hydrogeddon into 50 LP, Crystal Release and Advanced Ritual Art left in
     * hand), and in a measure of every change confirmed the hard bot lost its whole lead (Monarchs against Zombies,
     * 100 paired duels: 70%, today's bot's own rate, against 80% unconfirmed), as most changes are small gains
     * 16 playouts can't tell from luck one at a time.
     */
    static boolean passes(byte[] option) {
        int t = kind(option)[0];
        return t == SearchBot.TO_BATTLE || t == SearchBot.TO_END;
    }

    /** Each option's playouts won and played, the first option being the rules' pick. */
    private record Tally(double[] sum, int[] n) {
        /** The option beating the rules' pick by more than {@code margin}, the best such, or -1. */
        int best(double margin) {
            return best(margin, MIN_PLAYOUTS);
        }

        int best(double margin, int fewest) {
            if (n[0] < fewest) return -1;
            int best = -1;
            double bestShare = sum[0] / n[0] + margin;
            for (int i = 1; i < n.length; i++) {
                if (n[i] < fewest) continue;
                double share = sum[i] / n[i];
                if (share > bestShare) {
                    best = i;
                    bestShare = share;
                }
            }
            return best;
        }
    }

    /**
     * Playouts {@code from} to {@code to} (each one's number of reshuffles) of every option, those done by the deadline
     * counted; null if the thread was interrupted.
     */
    private Tally play(List<byte[]> options, int from, int to, long deadline, List<byte[]> history, int seat, long base,
                       java.util.Map<Integer, Integer> knownHand, java.util.Set<Integer> shownSet) {
        AtomicBoolean stop = new AtomicBoolean();
        @SuppressWarnings("unchecked")
        List<Future<Float>>[] runs = new List[options.size()];
        for (int i = 0; i < options.size(); i++) runs[i] = new ArrayList<>();
        for (int r = from; r <= to; r++) {   // playout r of every option before r+1, so a short budget still compares them
            for (int i = 0; i < options.size(); i++) {
                byte[] option = options.get(i);
                int shuffles = r;
                runs[i].add(POOL.submit(() -> playOut(history, option, seat, shuffles, base, stop, knownHand, shownSet)));
            }
        }
        double[] sum = new double[options.size()];
        int[] n = new int[options.size()];
        boolean late = false;
        try {
            for (int r = 0; r <= to - from; r++) {
                for (int i = 0; i < options.size(); i++) {
                    Future<Float> f = runs[i].get(r);
                    long left = deadline - System.nanoTime();
                    try {
                        Float won = left > 0 ? f.get(left, TimeUnit.NANOSECONDS) : f.isDone() ? f.get() : null;
                        if (won == null) {
                            if (!f.isDone()) late = true;
                            continue;
                        }
                        sum[i] += won;
                        n[i]++;
                    } catch (TimeoutException e) {
                        late = true;
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return null;
                    } catch (java.util.concurrent.ExecutionException e) {
                        // a playout that failed is just not counted
                    }
                }
            }
        } finally {
            stop.set(true);   // what's still running ends at its next answer; what hasn't started returns at once
            for (List<Future<Float>> l : runs) for (Future<Float> f : l) f.cancel(false);
            if (late) OUT_OF_TIME.incrementAndGet();
        }
        return new Tally(sum, n);
    }

    /**
     * One playout: the duel replayed to this prompt, made fair (decks reshuffled {@code shuffles} times, the opponent's
     * hand and face-down cards dealt anew, but for those the bot knows), {@code option} answered, then today's bots
     * playing both sides to the end.
     * The seat's share of it won (a draw a half), or null when it didn't finish or the copy went wrong.
     */
    private Float playOut(List<byte[]> history, byte[] option, int seat, int shuffles, long base, AtomicBoolean stop,
                          java.util.Map<Integer, Integer> knownHand, java.util.Set<Integer> shownSet) {
        if (stop.get()) return null;
        PLAYOUTS_RUN.incrementAndGet();
        try (EngineDuel duel = engine.start(spec)) {
            Bot[] bySeat = new Bot[2], forced = new Bot[2];
            for (int s = 0; s < 2; s++) {
                int p = duel.playerAt(s);
                DuelSpec.Player player = spec.players().get(p);
                long botSeed = Bots.seed(spec, p) ^ (base + shuffles);
                bySeat[s] = Bots.create(Bots.GENERIC, player.plan(), player.personality(), botSeed, cards);
                Bot.knowDeck(bySeat[s], spec, p);
                forced[s] = new RandomBot(botSeed ^ 0x5DEECE66DL, cards);
            }
            // The bots play the duel so far, so their memories are as they would be (their answers aren't used).
            List<Message> messages = duel.advance();
            for (byte[] logged : history) {
                if (stop.get()) return null;
                Prompt p = duel.prompt().orElse(null);
                if (p == null) {
                    OUT_OF_STEP.incrementAndGet();
                    return null;
                }
                if (!refused(messages)) bySeat[p.player()].answer(p, duel.board(p.player()));
                messages = duel.answer(logged);
            }
            Prompt here = duel.prompt().orElse(null);
            if (!(here instanceof SelectIdleCmd) || here.player() != seat) {   // out of step: don't trust it
                OUT_OF_STEP.incrementAndGet();
                return null;
            }
            bySeat[seat].answer(here, duel.board(seat));
            duel.reshuffleDecks(shuffles);
            duel.redealHand(1 - seat, knownHand);
            duel.redealSetCards(1 - seat, shownSet);
            messages = duel.answer(option);
            if (refused(messages)) return null;
            for (int answers = 0; !duel.finished(); answers++) {
                if (stop.get() || answers > MAX_PLAYOUT_ANSWERS || duel.turn() > BotDuel.MAX_TURNS) return null;
                Prompt p = duel.prompt().orElseThrow();
                Bot bot = refused(messages) ? forced[p.player()] : bySeat[p.player()];
                messages = duel.answer(bot.answer(p, duel.board(p.player())));
            }
            Message.Win win = duel.result().orElseThrow();
            return win.draw() ? 0.5f : win.player() == seat ? 1f : 0f;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Retry;
    }

    static int[] kind(byte[] option) {
        int v = ByteBuffer.wrap(option).order(ByteOrder.LITTLE_ENDIAN).getInt();
        return new int[]{v & 0xffff, v >>> 16};
    }

    /**
     * The quick score that picks which options are tried when there are more than K (YGO-234's): going to battle, or
     * ending the turn when there's no battle to go to, first, then the card actions by what they put on the board: a
     * Special Summon by its ATK plus 1500, a Normal Summon by its ATK plus 1000, an activation 2000, a Set monster by
     * half its DEF plus 500, a position change 400, a Set Spell or Trap 300; ending Main Phase 1 with a battle on offer
     * last.
     */
    static int prior(SelectIdleCmd m, byte[] option, Board board) {
        int[] ti = kind(option);
        java.util.function.ToIntFunction<Message.CardRef> atk = r -> {
            Card c = board.find(r);
            return c == null ? 0 : Math.max(0, c.attack());
        };
        java.util.function.ToIntFunction<Message.CardRef> def = r -> {
            Card c = board.find(r);
            return c == null ? 0 : Math.max(0, c.defense());
        };
        return switch (ti[0]) {
            case SearchBot.TO_BATTLE -> 10_000;
            case SearchBot.TO_END -> m.canBattle() ? -1000 : 10_000;
            case SearchBot.SPECIAL_SUMMON -> atk.applyAsInt(m.specialSummonable().get(ti[1])) + 1500;
            case SearchBot.SUMMON -> atk.applyAsInt(m.summonable().get(ti[1])) + 1000;
            case SearchBot.ACTIVATE -> 2000;
            case SearchBot.SET_MONSTER -> def.applyAsInt(m.monsterSettable().get(ti[1])) / 2 + 500;
            case SearchBot.REPOSITION -> 400;
            case SearchBot.SET_SPELL -> 300;
            default -> 0;
        };
    }
}
