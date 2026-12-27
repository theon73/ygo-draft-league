package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.DuelEngine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The headless runner: many bot-vs-bot duels between two decks, summed up. For balance data ("how often does this
 * Gauntlet deck beat that one?") and for measuring bots ("does the new rule win more?").
 * <p>
 * Duel {@code i} uses seed {@code seed + i}, and the decks take turns going first, so a run is reproducible and fair
 * to both decks. Duels run in parallel; the results don't depend on how many threads.
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:duelSim --args="a.ydk b.ydk duels=200 botA=generic botB=random"}.
 */
public final class Simulation {

    /**
     * One side of the run: a deck, a name for the report, the bot that plays it, its game plan (YGO-152; null: none) and
     * its personality preset (YGO-186; null: balanced).
     */
    public record Side(String name, Deck deck, String bot, String plan, String personality) {

        public Side(String name, Deck deck, String bot, String plan) {
            this(name, deck, bot, plan, null);
        }

        public Side(String name, Deck deck, String bot) {
            this(name, deck, bot, null, null);
        }

        String label() {
            return bot + (plan == null ? "" : "+" + plan) + (personality == null ? "" : " " + personality);
        }
    }

    /**
     * @param paired duplicate duels (YGO-166): duels {@code 2k} and {@code 2k+1} share a seed and swap who goes first.
     *               The shuffles are dealt by seat, so in a mirror match each side gets exactly the draws the other had,
     *               and a pair's result is about the bots, not the luck. Off: every duel its own seed.
     */
    public record Config(Side a, Side b, int duels, long seed, int threads, DuelSpec.Rules rules, boolean paired) {

        public Config(Side a, Side b, int duels, long seed, int threads, DuelSpec.Rules rules) {
            this(a, b, duels, seed, threads, rules, false);
        }
    }

    /** Every duel's outcome, with A as player 0 and B as player 1. */
    public record Report(Config config, List<BotDuel.Outcome> outcomes, long millis) {

        public long winsA() {
            return outcomes.stream().filter(o -> o.winner() == 0).count();
        }

        public long winsB() {
            return outcomes.stream().filter(o -> o.winner() == 1).count();
        }

        public long draws() {
            return outcomes.stream().filter(o -> o.finished() && o.winner() < 0).count();
        }

        public long unfinished() {
            return outcomes.stream().filter(o -> !o.finished()).count();
        }

        public long refused() {
            return outcomes.stream().mapToLong(BotDuel.Outcome::refused).sum();
        }

        /** Paired runs: pairs where A won both duels, split them, B won both (draws and unfinished count as half). */
        public int[] sweeps() {
            int[] out = new int[3];
            for (double score : pairScores()) out[score == 1 ? 0 : score == 0 ? 2 : 1]++;
            return out;
        }

        /**
         * Paired runs: A's share, from each pair's score (1, 0.5 or 0), with a 95% interval from the pairs' own spread.
         * Luck shared within a pair cancels, so this interval is narrower than {@link #winRateA()}'s on the same duels.
         */
        public double[] pairedRateA() {
            List<Double> scores = pairScores();
            int n = scores.size();
            if (n == 0) return new double[]{0, 0, 1};
            double mean = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            double var = n < 2 ? 0 : scores.stream().mapToDouble(x -> (x - mean) * (x - mean)).sum() / (n - 1);
            double half = 1.96 * Math.sqrt(var / n);
            return new double[]{mean, Math.max(0, mean - half), Math.min(1, mean + half)};
        }

        private List<Double> pairScores() {
            List<Double> out = new ArrayList<>();
            for (int i = 0; i + 1 < outcomes.size(); i += 2)
                out.add((score(outcomes.get(i)) + score(outcomes.get(i + 1))) / 2);
            return out;
        }

        private static double score(BotDuel.Outcome o) {
            return o.winner() == 0 ? 1 : o.winner() == 1 ? 0 : 0.5;
        }

        /** A's share of the duels, with a 95% Wilson interval: {rate, low, high}. */
        public double[] winRateA() {
            return wilson(winsA(), outcomes.size());
        }

        public String format() {
            int n = outcomes.size();
            StringBuilder s = new StringBuilder();
            Side a = config.a(), b = config.b();
            s.append(String.format(Locale.ROOT, "A: %s (%s) vs B: %s (%s), %d duels, seeds %d..%d%s, %.1f s%n",
                    a.name(), a.label(), b.name(), b.label(), n, config.seed(),
                    config.seed() + (config.paired() ? (n - 1) / 2 : n - 1), config.paired() ? " (paired)" : "", millis / 1000.0));
            double[] w = winRateA();
            s.append(String.format(Locale.ROOT, "  A wins %d (%s, 95%% CI %s-%s), B wins %d, draws %d, unfinished %d%n",
                    winsA(), pct(w[0]), pct(w[1]), pct(w[2]), winsB(), draws(), unfinished()));
            if (config.paired()) {
                double[] p = pairedRateA();
                int[] sweeps = sweeps();
                s.append(String.format(Locale.ROOT, "  pairs: A won both %d, split %d, B won both %d; A's rate %s, 95%% CI %s-%s%n",
                        sweeps[0], sweeps[1], sweeps[2], pct(p[0]), pct(p[1]), pct(p[2])));
            }
            long aFirst = outcomes.stream().filter(o -> o.firstPlayer() == 0).count();
            long aFirstWins = outcomes.stream().filter(o -> o.firstPlayer() == 0 && o.winner() == 0).count();
            long bFirstWins = outcomes.stream().filter(o -> o.firstPlayer() == 1 && o.winner() == 1).count();
            long firstWins = aFirstWins + bFirstWins;
            s.append(String.format(Locale.ROOT, "  A going first wins %s, going second %s; whoever goes first wins %s%n",
                    pct(ratio(aFirstWins, aFirst)),
                    pct(ratio(outcomes.stream().filter(o -> o.firstPlayer() == 1 && o.winner() == 0).count(), n - aFirst)),
                    pct(ratio(firstWins, n))));
            int[] turns = outcomes.stream().mapToInt(BotDuel.Outcome::turns).sorted().toArray();
            s.append(String.format(Locale.ROOT, "  turns: average %.1f, median %d%n",
                    outcomes.stream().mapToInt(BotDuel.Outcome::turns).average().orElse(0), n == 0 ? 0 : turns[n / 2]));
            Map<String, Long> reasons = new TreeMap<>();
            for (BotDuel.Outcome o : outcomes) reasons.merge(reason(o), 1L, Long::sum);
            List<String> parts = new ArrayList<>();
            reasons.forEach((r, c) -> parts.add(r + " " + pct(ratio(c, n))));
            s.append("  ended by: ").append(String.join(", ", parts)).append('\n');
            long errors = outcomes.stream().flatMap(o -> o.scriptErrors().stream()).distinct().count();
            s.append(String.format(Locale.ROOT, "  refused answers: %d; distinct script errors: %d%n", refused(), errors));
            return s.toString();
        }
    }

    private Simulation() {}

    public static Report run(DuelEngine engine, Config c) throws Exception {
        return run(engine, c, null);
    }

    /**
     * {@link #run(DuelEngine, Config)}, writing positions for the learned bot's model to {@code positions} (YGO-232;
     * null: none).
     */
    public static Report run(DuelEngine engine, Config c, PositionWriter positions) throws Exception {
        long start = System.currentTimeMillis();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, c.threads()));
        Cards cards = positions == null ? null : Cards.of(engine);
        try {
            List<Future<BotDuel.Outcome>> futures = new ArrayList<>();
            for (int i = 0; i < c.duels(); i++) {
                DuelSpec spec = spec(c, i);
                int index = i;
                futures.add(pool.submit(() -> {
                    if (positions == null) return BotDuel.play(engine, spec);
                    PositionWriter.Duel d = positions.duel(index, spec, cards);
                    BotDuel.Outcome o = BotDuel.play(engine, spec, null, d);
                    positions.write(d, o);
                    return o;
                }));
            }
            List<BotDuel.Outcome> outcomes = new ArrayList<>();
            for (Future<BotDuel.Outcome> f : futures) outcomes.add(f.get());
            return new Report(c, List.copyOf(outcomes), System.currentTimeMillis() - start);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Duel {@code i}: seed {@code seed + i} ({@code seed + i/2} paired); A goes first in even duels, B in odd ones. */
    static DuelSpec spec(Config c, int i) {
        Player a = new Player(DuelSpec.Controller.BOT, c.a().bot(), c.a().deck(), null, null, null, null, null, c.a().plan(),
                c.a().personality());
        Player b = new Player(DuelSpec.Controller.BOT, c.b().bot(), c.b().deck(), null, null, null, null, null, c.b().plan(),
                c.b().personality());
        return new DuelSpec(c.seed() + (c.paired() ? i / 2 : i), c.rules(), List.of(a, b), i % 2);
    }

    static String reason(BotDuel.Outcome o) {
        if (!o.finished()) return "unfinished";
        return switch (o.reason()) {
            case 1 -> "LP";
            case 2 -> "deck-out";
            case 0x10 -> "Exodia";
            default -> String.format("card effect 0x%x", o.reason());
        };
    }

    static double ratio(long k, long n) {
        return n == 0 ? 0 : (double) k / n;
    }

    static String pct(double r) {
        return String.format(Locale.ROOT, "%.1f%%", 100 * r);
    }

    /** Wilson score interval at 95%: honest for small runs and rates near 0 or 1. */
    static double[] wilson(long k, long n) {
        if (n == 0) return new double[]{0, 0, 1};
        double z = 1.96, p = (double) k / n, z2 = z * z;
        double centre = (p + z2 / (2 * n)) / (1 + z2 / n);
        double half = z * Math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / (1 + z2 / n);
        return new double[]{p, Math.max(0, centre - half), Math.min(1, centre + half)};
    }

    /**
     * {@code <deckA.ydk> <deckB.ydk> [duels=200] [botA=generic] [botB=generic] [planA=<id>] [planB=<id>] [personalityA=<preset>] [personalityB=<preset>] [seed=1]
     * [threads=<cores>] [ruleset=MR5] [paired=false]}. Needs system properties {@code duel.engine.library} and {@code duel.engine.vendor} (the Gradle
     * task sets them).
     */
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: <deckA.ydk> <deckB.ydk> [duels=200] [botA=generic] [botB=generic] [planA=id] [planB=id] [personalityA=preset] [personalityB=preset] [seed=1] [threads=N] [ruleset=MR5] [paired=false] [positions=<file, no extension>] [sample=5]");
            System.exit(2);
        }
        Map<String, String> opts = new TreeMap<>();
        for (int i = 2; i < args.length; i++) {
            String[] kv = args[i].split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + args[i]);
            opts.put(kv[0], kv[1]);
        }
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        Path deckA = Path.of(args[0]), deckB = Path.of(args[1]);
        Config c = new Config(
                new Side(name(deckA), Ydk.read(deckA), opts.getOrDefault("botA", Bots.GENERIC), opts.get("planA"),
                        opts.get("personalityA")),
                new Side(name(deckB), Ydk.read(deckB), opts.getOrDefault("botB", Bots.GENERIC), opts.get("planB"),
                        opts.get("personalityB")),
                Integer.parseInt(opts.getOrDefault("duels", "200")),
                Long.parseLong(opts.getOrDefault("seed", "1")),
                Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors()))),
                new DuelSpec.Rules(DuelSpec.Ruleset.valueOf(opts.getOrDefault("ruleset", "MR5")), null, null, null),
                Boolean.parseBoolean(opts.getOrDefault("paired", "false")));
        PositionWriter positions = opts.containsKey("positions")
                ? new PositionWriter(Path.of(opts.get("positions")), Integer.parseInt(opts.getOrDefault("sample", "5"))) : null;
        System.out.print(run(engine, c, positions).format());
        if (positions != null) {   // training data for the learned bot (YGO-232)
            positions.close();
            System.out.printf(Locale.ROOT, "  positions: %d rows of %d numbers -> %s.f32 (+ .json)%n", positions.written(),
                    PositionWriter.columns().size(), opts.get("positions"));
        }
        long searches = SearchBot.SEARCHES.get();
        if (searches > 0)   // the search spike's numbers (YGO-165)
            System.out.printf(Locale.ROOT, "  search: %d Main Phase decisions, %.1f tries each, %.1f ms each, %d changed (%.1f%%), %d copies that didn't match%n",
                    searches, (double) SearchBot.TRIES.get() / searches, SearchBot.NANOS.get() / 1e6 / searches,
                    SearchBot.OVERRIDES.get(), 100.0 * SearchBot.OVERRIDES.get() / searches, SearchBot.MISMATCHES.get());
        long hard = HardBot.DECISIONS.get();
        if (hard > 0) {   // the hard bot's numbers (YGO-263; confirmations YGO-264)
            int[] ms = HardBot.MILLIS.stream().mapToInt(Integer::intValue).sorted().toArray();
            java.util.function.IntUnaryOperator pct = q -> ms.length == 0 ? 0 : ms[Math.min(ms.length - 1, ms.length * q / 100)];
            System.out.printf(Locale.ROOT, "  hard bot: %d decisions, %d changed (%.1f%%; %d more not confirmed), %d playouts; decision median %d ms, 95th %d ms, max %d ms; %d out of time, %d copies out of step%n",
                    hard, HardBot.OVERRIDES.get(), 100.0 * HardBot.OVERRIDES.get() / hard, HardBot.UNCONFIRMED.get(), HardBot.PLAYOUTS_RUN.get(),
                    pct.applyAsInt(50), pct.applyAsInt(95), ms.length == 0 ? 0 : ms[ms.length - 1], HardBot.OUT_OF_TIME.get(),
                    HardBot.OUT_OF_STEP.get());
        }
    }

    private static String name(Path deck) {
        return deck.getFileName().toString().replaceFirst("\\.ydk$", "");
    }
}
