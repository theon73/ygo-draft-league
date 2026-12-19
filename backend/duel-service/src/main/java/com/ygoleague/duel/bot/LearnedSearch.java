package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Reveals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.LongFunction;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The learned search (YGO-234, Phase 3; design doc "How the bot decides one move"): at the bot's own Main Phase prompts
 * with two or more options and no chain going, try the best few options in a copy of the duel and keep the one the
 * learned model ({@link LearnedModel}) gives the best chance of winning, if it beats the rules' own pick by a margin.
 * The copy-and-try machinery is the search spike's ({@link SearchBot}); this class is its learned judge and its rules for
 * what a try may see. One per seat of one duel.
 * <p>
 * <b>One decision.</b> The rules answer first (SearchBot asks them), and their pick is the default. Candidates: every
 * legal option, less those a hard card rule forbids ({@link GenericBot#hardRule}); past {@link Settings#candidates} the
 * rules' pick plus the best by a quick score ({@link #prior}). Each is tried in a copy; the best replaces the rules'
 * pick only if its chance is more than {@link Settings#margin} higher, or {@link Settings#planMargin} when it breaks a
 * deck-plan rule ({@link PlanWatch}). When the time budget runs out, the rules' pick stands.
 * <p>
 * <b>A try</b> is the candidate, then a fresh rules bot (with the deck plan) playing on to the start of the Battle
 * Phase or the end of the turn. The opponent answers only with face-up cards and the triggers of cards leaving the
 * field ({@link FaceUpOnly}). A try stops just before anything that would show the bot something hidden: a draw, a
 * coin, a die, a hidden card shown ({@link Reveals}).
 * <p>
 * <b>Where a try is scored.</b> The model's chance for a board is the chance of winning as the rules play on from it
 * (it learned from the rules bot's duels, at its own quiet Main Phase prompts). So a try is scored at the quiet board
 * where the rules chose to go to battle or end the turn: there the rules' "play on" is exactly what happened. Two
 * consequences, measured in YGO-234:
 * <ul>
 *   <li>going to battle or ending the turn are judged only as the rules' own pick: the board as it stands is valued
 *       with the rules' next play in it, so as "stop now" they beat every summon and the bot stopped playing cards;</li>
 *   <li>a try cut short (by a reveal: a Monarch's effect about to destroy a Set card) is scored at its last quiet board,
 *       mid-line, which can't be compared: a cut-short candidate never replaces the rules' pick, and when the rules' own
 *       try is cut short their pick stands.</li>
 * </ul>
 * A candidate that shows something hidden before any quiet board can't be scored at all.
 * <p>
 * <b>Fair information.</b> Each board is described from the bot's seat with the real duel's memory ({@link
 * BoardFeatures}, shown only the real duel's boards), so nothing a try shows counts as known.
 * {@code LearnedNoPeekingEngineTest}: the same visible position with different hidden cards gives every candidate the
 * same chance.
 */
public final class LearnedSearch {

    /**
     * How the learned search plays. Margins are chances (0.03 = 3 percentage points).
     *
     * @param candidates   most options tried per decision (K)
     * @param margin       how much better than the rules' pick a candidate must be to replace it
     * @param planMargin   the same for a candidate that breaks a deck-plan rule (live duels: wider; training duels: the
     *                     same as {@code margin}, so the model learns where leaving a plan leads)
     * @param budgetMillis time for one decision; when it runs out the rules' pick stands (0: no limit)
     * @param model        the shipped model's name ({@code /bot/learned/<model>.json})
     */
    public record Settings(int candidates, double margin, double planMargin, long budgetMillis, String model) {

        /** Live duels (design doc): K 6, 3 points, 10 to override a plan rule, 1 second. */
        public static final Settings LIVE = new Settings(6, 0.03, 0.10, 1000, "tcg-2008-03");

        /** Training duels (Theo, 2026-12-18): plan rules at the usual margin, so the plans don't hold back the model. */
        public Settings training() {
            return new Settings(candidates, margin, margin, budgetMillis, model);
        }

        /** The settings with any of {@code k}, {@code margin}, {@code planMargin}, {@code budget} (ms), {@code model} replaced. */
        public Settings with(Map<String, String> opts) {
            return new Settings(Integer.parseInt(opts.getOrDefault("k", String.valueOf(candidates))),
                    Double.parseDouble(opts.getOrDefault("margin", String.valueOf(margin))),
                    Double.parseDouble(opts.getOrDefault("planMargin", String.valueOf(planMargin))),
                    Long.parseLong(opts.getOrDefault("budget", String.valueOf(budgetMillis))),
                    opts.getOrDefault("model", model));
        }
    }

    /** The settings {@link Bots} makes learned bots with; simulations may change them for a run. */
    public static volatile Settings defaults = Settings.LIVE;

    private static final Map<String, LearnedModel> MODELS = new ConcurrentHashMap<>();

    /** A shipped model, read once per JVM; null when there's none by that name. */
    static LearnedModel model(String name) {
        return MODELS.computeIfAbsent(name, n -> LearnedModel.shipped(n).orElse(null));
    }

    // ---- what a decision leaves for the replays and the reports

    /**
     * One searched decision (design doc "Explaining an override"): its candidates and their chances, the rules' pick
     * among them. {@code answer} is the decision's place in the duel's answers (the replay's log), so a replay can show
     * it beside the move. {@code outcome}: {@code override} (a candidate replaced the rules' pick), {@code kept},
     * {@code timeout} (the budget ran out: the rules' pick stood), {@code unscored} (the rules' pick couldn't be scored).
     */
    public record Decision(long seed, int player, int answer, int turn, int phase, String outcome, String chosen, long micros,
                           List<Choice> choices) {

        public boolean override() {
            return "override".equals(outcome);
        }

        /** "summon Sangan 61%, set Sangan 54% (rules)". */
        public String summary() {
            List<String> parts = new ArrayList<>();
            for (Choice c : choices) {
                if (c.hardRule() != null) continue;
                parts.add(c.option() + " " + (c.chance() == null ? "-" : Math.round(c.chance() * 100) + "%")
                        + (c.rules() ? " (rules)" : "") + (c.breaksPlan() ? " (breaks the plan)" : ""));
            }
            return String.join(", ", parts);
        }
    }

    /**
     * A candidate. {@code chance}: the model's, or null when it wasn't scored ({@code stop} says why: what the try would
     * have shown, "not tried" past K or the budget). {@code hardRule}: the hard card rule that dropped it, if any.
     */
    public record Choice(String option, Double chance, boolean rules, boolean breaksPlan, String hardRule, String stop) {}

    /** Every learned decision in the JVM, for a simulation's report or log (null: none). */
    public static volatile Consumer<Decision> sink;

    /** Numbers summed over every learned search in the JVM, for {@link Simulation}'s report (gate G4). */
    static final class Stats {
        static final AtomicLong DECISIONS = new AtomicLong(), OVERRIDES = new AtomicLong(), PLAN_OVERRIDES = new AtomicLong(),
                TIMEOUTS = new AtomicLong(), UNSCORED = new AtomicLong(), TRIES = new AtomicLong(), CUT = new AtomicLong(),
                HARD_DROPS = new AtomicLong(), MISMATCHES = new AtomicLong();
        /** Microseconds per decision, and per whole turn of one bot (its searched decisions summed). */
        static final ConcurrentLinkedQueue<Long> DECISION_MICROS = new ConcurrentLinkedQueue<>(), TURN_MICROS = new ConcurrentLinkedQueue<>();
        /** Why tries stopped early, by reason. */
        static final Map<String, AtomicLong> STOPS = new ConcurrentHashMap<>();

        static void reset() {
            for (AtomicLong a : List.of(DECISIONS, OVERRIDES, PLAN_OVERRIDES, TIMEOUTS, UNSCORED, TRIES, CUT, HARD_DROPS, MISMATCHES)) a.set(0);
            DECISION_MICROS.clear();
            TURN_MICROS.clear();
            STOPS.clear();
        }

        /** The report's lines, or "" when no learned bot played. */
        static String format() {
            long n = DECISIONS.get();
            if (n == 0) return "";
            long[] d = DECISION_MICROS.stream().mapToLong(Long::longValue).sorted().toArray();
            long[] t = TURN_MICROS.stream().mapToLong(Long::longValue).sorted().toArray();
            StringBuilder s = new StringBuilder();
            s.append(String.format(java.util.Locale.ROOT, "  learned: %d decisions, %.1f tries each, %d changed (%.1f%%, %d of them breaking a plan rule), "
                            + "%d out of time, %d rules' picks unscorable, %d cut to K, %d candidates dropped by a hard rule, %d copies that didn't match%n",
                    n, (double) TRIES.get() / n, OVERRIDES.get(), 100.0 * OVERRIDES.get() / n, PLAN_OVERRIDES.get(), TIMEOUTS.get(),
                    UNSCORED.get(), CUT.get(), HARD_DROPS.get(), MISMATCHES.get()));
            s.append(String.format(java.util.Locale.ROOT, "  learned time: decision median %s, 95th %s, 99th %s, max %s; under 1 s %.1f%%; "
                            + "a turn's decisions: median %s, 95th %s, max %s; turns under 5 s %.1f%%%n",
                    ms(pct(d, 0.5)), ms(pct(d, 0.95)), ms(pct(d, 0.99)), ms(d.length == 0 ? 0 : d[d.length - 1]),
                    100.0 * Arrays.stream(d).filter(x -> x < 1_000_000).count() / Math.max(1, d.length),
                    ms(pct(t, 0.5)), ms(pct(t, 0.95)), ms(t.length == 0 ? 0 : t[t.length - 1]),
                    100.0 * Arrays.stream(t).filter(x -> x < 5_000_000).count() / Math.max(1, t.length)));
            if (!STOPS.isEmpty()) {
                List<String> parts = new ArrayList<>();
                STOPS.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> parts.add(e.getKey() + " " + e.getValue().get()));
                s.append("  learned tries stopped early by: ").append(String.join(", ", parts)).append('\n');
            }
            return s.toString();
        }

        static long pct(long[] sorted, double q) {
            return sorted.length == 0 ? 0 : sorted[Math.min(sorted.length - 1, (int) Math.floor(q * sorted.length))];
        }

        private static String ms(long micros) {
            return String.format(java.util.Locale.ROOT, "%.0f ms", micros / 1000.0);
        }
    }

    // ---- one seat's search

    private final Settings settings;
    private final LearnedModel model;
    private final Cards cards;
    private final LongFunction<Bot> fresh;
    /** The hard card rule forbidding an activation now, or null ({@link GenericBot#hardRule}). */
    private final BiFunction<Activatable, Board, String> hard;
    /** The deck's plan, watched; null without one. */
    private final PlanWatch plan;

    private DuelSpec spec;
    private int player = -1;
    private BoardFeatures features;
    private List<Integer> ownDeck;
    private Consumer<Decision> listener;
    private int turn = -1;
    private long turnNanos;

    LearnedSearch(Settings settings, LearnedModel model, Cards cards, LongFunction<Bot> fresh,
                  BiFunction<Activatable, Board, String> hard, PlanWatch plan) {
        this.settings = settings;
        this.model = model;
        this.cards = cards;
        this.fresh = fresh;
        this.hard = hard;
        this.plan = plan;
    }

    void knowDeck(List<Integer> main) {
        ownDeck = main;
    }

    /** Hears every decision this search makes (as well as {@link #sink}). */
    void listen(Consumer<Decision> listener) {
        this.listener = listener;
    }

    private Consumer<List<SearchBot.Divergence>> collect;
    private int collectEvery = 1;

    /**
     * Training-data mode (YGO-234, {@link BranchData}): nothing is tried; about one decision in {@code every} hands its
     * candidates (the rules' pick first, each as a {@link SearchBot.Divergence} from the rules' pick) to {@code into},
     * and the rules' pick is played.
     */
    void collect(int every, Consumer<List<SearchBot.Divergence>> into) {
        this.collectEvery = Math.max(1, every);
        this.collect = into;
    }

    /** The duel and the spec's player this seat plays: what the bot may know of both decklists comes from it. */
    void attach(DuelSpec spec, int player) {
        this.spec = spec;
        this.player = player;
        this.features = BoardFeatures.forSeat(spec, player, CardTags.shipped(), cards);
    }

    boolean attached() {
        return features != null;
    }

    /** Every board the seat is shown, in order: the features' memory of the duel comes from these alone. */
    void see(Board board) {
        if (features != null) features.see(board);
        if (board.turn() != turn) {
            if (turnNanos > 0) Stats.TURN_MICROS.add(turnNanos / 1000);
            turn = board.turn();
            turnNanos = 0;
        }
    }

    /**
     * The answer to a searched prompt: {@code own} (the rules' pick) unless a candidate beats it by the margin.
     *
     * @param search the search bot: its copy of the duel ({@link SearchBot#replay})
     * @param answer this decision's place in the duel's answers
     * @param shadow when not null, the rules' pick is played and a change the search would make is reported to it
     */
    byte[] decide(SelectIdleCmd m, Board board, byte[] own, SearchBot search, int answer,
                  Consumer<SearchBot.Divergence> shadow) {
        long start = System.nanoTime();
        long deadline = settings.budgetMillis() <= 0 ? Long.MAX_VALUE : start + settings.budgetMillis() * 1_000_000;
        Stats.DECISIONS.incrementAndGet();
        int seat = m.player();

        // The candidates: the rules' pick first, hard rules out, then the quick score's order.
        List<byte[]> options = SearchBot.options(m);
        List<Cand> all = new ArrayList<>();
        for (byte[] o : options) {
            Cand c = new Cand(o, Arrays.equals(o, own), plan != null && plan.breaks(m, o), hardRule(m, o, board), prior(m, o, board));
            all.add(c);
            if (c.hard != null) Stats.HARD_DROPS.incrementAndGet();
        }
        if (all.stream().noneMatch(c -> c.rules)) all.add(new Cand(own, true, false, null, 0));   // a pick no list names
        List<Cand> tried = new ArrayList<>(all.stream().filter(c -> c.rules).toList());
        List<Cand> others = new ArrayList<>();
        for (Cand c : all) {
            if (c.rules || c.hard != null) continue;
            if (stopsHere(c.option)) c.stop = "not judged: the board as it stands is valued as the rules would play on";
            else others.add(c);
        }
        others.sort(Comparator.comparingInt((Cand c) -> c.prior).reversed());
        for (Cand c : others) {
            if (tried.size() < settings.candidates()) tried.add(c);
            else c.stop = "not tried (past K)";
        }
        if (tried.size() < others.size() + 1) Stats.CUT.incrementAndGet();

        if (collect != null) {   // training data (BranchData): hand over the candidates, play the rules' pick
            if (tried.size() >= 2 && Math.floorMod(Long.hashCode(spec.seed() * 1_000_003L + answer) * 0x9E3779B9, collectEvery) == 0)
                collect.accept(tried.stream().map(c -> search.divergence(m, board, own, c.option, 0, 0)).toList());
            return own;
        }

        // Try them, the rules' pick first.
        String outcome = null;
        for (Cand c : tried) {
            if (System.nanoTime() > deadline) {
                outcome = "timeout";
                break;
            }
            judge(c, m, board, seat, search);
            if (c.rules && (c.chance == null || c.cut)) {
                outcome = "unscored";
                break;
            }
        }
        String untried = "timeout".equals(outcome) ? "not tried (out of time)" : "not tried (the rules' pick can't be scored)";
        for (Cand c : tried) if (c.chance == null && c.stop == null) c.stop = untried;

        Cand rules = tried.getFirst(), best = null;
        if (outcome == null) {
            for (Cand c : tried) {
                if (c.rules || c.chance == null || c.cut) continue;
                double need = c.breaksPlan ? settings.planMargin() : settings.margin();
                if (c.chance - rules.chance > need && (best == null || c.chance > best.chance)) best = c;
            }
            outcome = best == null ? "kept" : "override";
        }
        long nanos = System.nanoTime() - start;
        turnNanos += nanos;
        Stats.DECISION_MICROS.add(nanos / 1000);
        switch (outcome) {
            case "timeout" -> Stats.TIMEOUTS.incrementAndGet();
            case "unscored" -> Stats.UNSCORED.incrementAndGet();
            case "override" -> {
                Stats.OVERRIDES.incrementAndGet();
                if (best.breaksPlan) Stats.PLAN_OVERRIDES.incrementAndGet();
            }
            default -> {}
        }
        Cand chosen = best == null ? rules : best;
        List<Choice> choices = all.stream().map(c -> new Choice(search.describe(m, c.option, board), c.chance, c.rules, c.breaksPlan,
                c.hard, c.stop)).toList();
        Decision d = new Decision(spec.seed(), player, answer, board.turn(), board.phase(), outcome,
                search.describe(m, chosen.option, board), nanos / 1000, choices);
        if (TRACE) System.out.printf("learned T%d %s: %s -> %s: %s%n", d.turn(), d.phase() == MAIN1 ? "M1" : "M2", outcome,
                d.chosen(), d.summary());
        if (listener != null) listener.accept(d);
        Consumer<Decision> s = sink;
        if (s != null) s.accept(d);
        if (best == null) return own;
        if (shadow != null) {
            shadow.accept(search.divergence(m, board, own, best.option, (int) Math.round(rules.chance * 1000),
                    (int) Math.round(best.chance * 1000)));
            return own;
        }
        return best.option;
    }

    /** A candidate and what the search found about it. */
    private static final class Cand {
        final byte[] option;
        final boolean rules, breaksPlan;
        final String hard;
        final int prior;
        Double chance;
        String stop;
        /** Scored where a try was cut short (a reveal, a loop) rather than where the rules chose to stop: not comparable. */
        boolean cut;

        Cand(byte[] option, boolean rules, boolean breaksPlan, String hard, int prior) {
            this.option = option;
            this.rules = rules;
            this.breaksPlan = breaksPlan;
            this.hard = rules ? null : hard;   // the rules' own pick is never dropped
            this.prior = prior;
        }
    }

    private String hardRule(SelectIdleCmd m, byte[] option, Board board) {
        int[] ti = kind(option);
        return ti[0] == SearchBot.ACTIVATE && hard != null ? hard.apply(m.activatable().get(ti[1]), board) : null;
    }

    /** Going to battle or ending the turn: judged only as the rules' own pick ({@link #judge}). */
    static boolean stopsHere(byte[] option) {
        int t = kind(option)[0];
        return t == SearchBot.TO_BATTLE || t == SearchBot.TO_END;
    }

    static int[] kind(byte[] option) {
        int v = ByteBuffer.wrap(option).order(ByteOrder.LITTLE_ENDIAN).getInt();
        return new int[]{v & 0xffff, v >>> 16};
    }

    /**
     * The quick score that picks which candidates are tried when there are more than K (a technical call, YGO-234):
     * going to battle, or ending the turn when there's no battle to go to, first (free to judge: no copy), then the
     * card actions by what they put on the board: a Special Summon by its ATK plus 1500, a Normal Summon by its ATK
     * plus 1000, an activation 2000, a Set monster by half its DEF plus 500, a position change 400, a Set Spell or Trap
     * 300; ending Main Phase 1 with a battle on offer last.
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

    /** Scores a candidate into {@code c.chance}, or leaves it null with {@code c.stop} saying why. */
    private void judge(Cand c, SelectIdleCmd m, Board board, int seat, SearchBot search) {
        int t = kind(c.option)[0];
        // Going to battle or ending the turn changes nothing yet. The model's chance for a board is the chance of winning
        // as the rules play on from it, so the board as it stands is the rules' own pick's value: it judges going to
        // battle or ending the turn only when that is the rules' pick (measured, YGO-234: scored as stopping now, they
        // beat every summon by about 10 points and the bot stopped playing its cards).
        if (stopsHere(c.option)) {
            c.chance = chance(board, features.normalSummonUsed());
            return;
        }
        Stats.TRIES.incrementAndGet();
        try (EngineDuel copy = search.replay(seat)) {
            if (copy == null) {
                Stats.MISMATCHES.incrementAndGet();
                c.stop = "copy out of step";
                return;
            }
            tryIt(c, copy, seat, search.trySeed(c.option));
        } catch (RuntimeException e) {
            c.stop = "copy failed: " + e.getClass().getSimpleName();
        }
    }

    private void tryIt(Cand c, EngineDuel copy, int seat, long trySeed) {
        int turn = copy.turn();
        boolean summoned = features.normalSummonUsed();
        List<Message> messages = copy.answer(c.option);
        if (refused(messages)) {
            c.stop = "refused";
            return;
        }
        Set<String> leftField = new HashSet<>();
        String shown = Reveals.first(messages, seat, false);
        summoned |= normalSummon(messages, seat);
        leftField(messages, seat, leftField);
        if (shown != null) {
            trace(shown, messages, seat);
            stop(c, shown);
            return;
        }
        Bot mine = fresh.apply(trySeed);
        if (ownDeck != null) mine.knowDeck(ownDeck);
        Bot theirs = new FaceUpOnly(opponent(trySeed), leftField);
        Bot forced = new RandomBot(trySeed ^ 0x5DEECE66DL, cards);
        Board quiet = null;
        boolean quietSummoned = summoned;
        for (int n = 0; n < SearchBot.MAX_TRY_ANSWERS; n++) {
            if (copy.finished()) {
                Message.Win w = copy.result().orElseThrow();
                c.chance = w.draw() ? 0.5 : w.player() == seat ? 1.0 : 0.0;
                return;
            }
            if (copy.turn() != turn) break;
            Prompt p = copy.prompt().orElseThrow();
            Board pb = copy.board(p.player());
            boolean ownQuiet = p.player() == seat && p instanceof SelectIdleCmd && pb.chain().isEmpty()
                    && (pb.phase() == MAIN1 || pb.phase() == MAIN2);
            if (ownQuiet) {
                quiet = pb;
                quietSummoned = summoned;
            }
            if (p.player() == seat && p instanceof SelectBattleCmd) break;   // into battle by another way
            Bot bot = refused(messages) ? forced : p.player() == seat ? mine : theirs;
            byte[] a = bot.answer(p, pb);
            if (ownQuiet) {
                int t = kind(a)[0];
                if (t == SearchBot.TO_BATTLE || t == SearchBot.TO_END) {
                    c.chance = chance(quiet, quietSummoned);
                    return;
                }
            }
            boolean chose = Reveals.picksFromOwnDeck(p, seat);
            messages = copy.answer(a);
            summoned |= normalSummon(messages, seat);
            leftField(messages, seat, leftField);
            shown = Reveals.first(messages, seat, chose);
            if (shown != null) {
                trace(shown + " (after " + p.getClass().getSimpleName() + ")", messages, seat);
                if (quiet == null) {
                    stop(c, shown);
                    return;
                }
                Stats.STOPS.computeIfAbsent(shown, k -> new AtomicLong()).incrementAndGet();
                c.chance = chance(quiet, quietSummoned);
                c.cut = true;
                c.stop = "cut short before " + shown;
                return;
            }
        }
        if (quiet == null) {
            stop(c, "no quiet board");
            return;
        }
        c.chance = chance(quiet, quietSummoned);
        c.cut = true;
        c.stop = "cut short (the turn moved on, or a loop)";
    }

    /** -Dlearned.trace=true prints each decision and what stopped each try (debugging). */
    static final boolean TRACE = Boolean.getBoolean("learned.trace");

    private static void trace(String why, List<Message> messages, int seat) {
        if (!TRACE) return;
        for (Message m : messages) if (Reveals.first(List.of(m), seat, false) != null) System.out.println("    stop: " + why + " <- " + m);
    }

    private static void stop(Cand c, String why) {
        c.stop = "shows " + why + " at once";
        Stats.STOPS.computeIfAbsent(why + " (unscored)", k -> new AtomicLong()).incrementAndGet();
    }

    /** The opponent inside a try: their rules bot, with their plan, knowing their decklist. */
    private Bot opponent(long seed) {
        DuelSpec.Player them = spec.players().get(1 - player);
        Bot b = Bots.create(Bots.GENERIC, them.plan(), them.personality(), seed ^ 0x9E3779B97F4A7C15L, cards);
        Bot.knowDeck(b, spec, 1 - player);
        return b;
    }

    private double chance(Board b, boolean normalSummonUsed) {
        return model.chance(features.describeTry(b, normalSummonUsed));
    }

    /** Whether the messages hold the seat's Normal Summon or Set (the turn's one). */
    static boolean normalSummon(List<Message> messages, int seat) {
        for (Message e : messages) {
            if (e instanceof Message.Summoning s && s.type() == Message.MSG_SUMMONING && s.card().controller() == seat) return true;
            if (e instanceof Message.Move mv && mv.from().location() == LOCATION_HAND && mv.to().location() == LOCATION_MZONE
                    && mv.to().controller() == seat && mv.from().controller() == seat && (mv.to().position() & POS_FACEDOWN) != 0)
                return true;
        }
        return false;
    }

    /** Where the opponent's cards that left the field went: their triggers may answer in the try ({@link FaceUpOnly}). */
    private static void leftField(List<Message> messages, int seat, Set<String> into) {
        for (Message e : messages) {
            if (e instanceof Message.Move mv && mv.from().controller() != seat
                    && (mv.from().location() & (LOCATION_MZONE | LOCATION_SZONE)) != 0
                    && (mv.to().location() & (LOCATION_GRAVE | LOCATION_REMOVED)) != 0)
                into.add(FaceUpOnly.place(mv.to()));
        }
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Message.Retry;
    }
}
