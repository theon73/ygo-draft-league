package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.DuelEngine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * The personality bench (YGO-186, docs/bot-personality.md): how each personality preset does against the balanced bot.
 * <p>
 * Every preset plays every deck against every deck (the mirror included), the opponent always balanced, in paired duels
 * (each seed twice, first player swapped). The balanced preset plays the same duels, so each preset's pairs line up
 * with balanced's on the same seeds and the difference between them is about the personality, not the draws: the
 * report gives it with a 95% interval from those paired differences. With {@code pool=}, a second part does the same
 * with two random pool decks per pair, the stand-ins for drafted decks. A deck whose file name is a game plan's id plays
 * with that plan on both sides (personality tunes only the general rules below the plan).
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:personalityBench --args="duels=40 pool=pools/tcg-2008-03-01.tsv
 * poolPairs=300 out=report.md"}.
 */
public final class PersonalityBench {

    /** Every pair's score for A (1, 0.5, 0) by preset, keyed by "deckA|deckB|pair" so presets line up. */
    record Results(Map<String, Map<String, Double>> byPreset, Map<String, long[]> stats) {

        Results() {
            this(new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        void add(String preset, String key, double score, BotDuel.Outcome a, BotDuel.Outcome b) {
            byPreset.computeIfAbsent(preset, p -> new LinkedHashMap<>()).put(key, score);
            long[] s = stats.computeIfAbsent(preset, p -> new long[3]);   // turns, duels, refused
            s[0] += a.turns() + b.turns();
            s[1] += 2;
            s[2] += a.refused() + b.refused();
        }
    }

    private PersonalityBench() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        int pairs = Integer.parseInt(opts.getOrDefault("duels", "40")) / 2;
        long seed = Long.parseLong(opts.getOrDefault("seed", "1"));
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        // Presets by id, separated by ";" (a custom one has commas of its own).
        List<String> presets = opts.containsKey("presets")
                ? List.of(opts.get("presets").split(";")) : List.copyOf(Personality.PRESETS.keySet());
        if (!presets.contains(Personality.BALANCED.id())) {
            List<String> withBalanced = new ArrayList<>(presets);
            withBalanced.addFirst(Personality.BALANCED.id());
            presets = withBalanced;
        }
        for (String p : presets)
            if (!Personality.PRESETS.containsKey(p) && !p.startsWith(Personality.CUSTOM)) throw new IllegalArgumentException("unknown preset " + p + "; known: " + Personality.PRESETS.keySet());
        boolean plans = Boolean.parseBoolean(opts.getOrDefault("plans", "true"));
        Map<String, Deck> decks = decks(Path.of(opts.getOrDefault("decks", "src/spike/decks")));

        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        long start = System.currentTimeMillis();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads));
        Results named = new Results(), random = new Results();
        try {
            List<Runnable> collect = new ArrayList<>();
            for (String preset : presets) {
                for (var a : decks.entrySet()) {
                    for (var b : decks.entrySet()) {
                        String planA = plans && hasPlan(a.getKey()) ? a.getKey() : null;
                        String planB = plans && hasPlan(b.getKey()) ? b.getKey() : null;
                        for (int k = 0; k < pairs; k++) {
                            long s = seed + k;
                            String key = a.getKey() + "|" + b.getKey() + "|" + k;
                            collect.add(submit(pool, engine, preset, a.getValue(), planA, b.getValue(), planB, s, named, key));
                        }
                    }
                }
            }
            if (opts.containsKey("pool")) {
                PoolDecks poolDecks = PoolDecks.read(Path.of(opts.get("pool")));
                int poolPairs = Integer.parseInt(opts.getOrDefault("poolPairs", "300"));
                for (String preset : presets) {
                    for (int k = 0; k < poolPairs; k++) {
                        Random rng = new Random(seed * 1_000_003L + k);
                        Deck a = poolDecks.random(rng), b = poolDecks.random(rng);
                        collect.add(submit(pool, engine, preset, a, null, b, null, seed + k, random, "pool|" + k));
                    }
                }
            }
            for (Runnable r : collect) r.run();
        } finally {
            pool.shutdownNow();
        }
        String report = report(presets, decks.keySet(), named, random, pairs, opts, System.currentTimeMillis() - start);
        System.out.print(report);
        if (opts.containsKey("out")) Files.writeString(Path.of(opts.get("out")), report);
    }

    /** One pair (both first-player orders) submitted; the returned step waits for it and records the score. */
    private static Runnable submit(ExecutorService pool, DuelEngine engine, String preset, Deck a, String planA, Deck b,
                                   String planB, long seed, Results into, String key) {
        Future<BotDuel.Outcome> first = pool.submit(() -> BotDuel.play(engine, spec(preset, a, planA, b, planB, seed, 0)));
        Future<BotDuel.Outcome> second = pool.submit(() -> BotDuel.play(engine, spec(preset, a, planA, b, planB, seed, 1)));
        return () -> {
            try {
                BotDuel.Outcome x = first.get(), y = second.get();
                synchronized (into) {
                    into.add(preset, key, (score(x) + score(y)) / 2, x, y);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
    }

    static DuelSpec spec(String preset, Deck a, String planA, Deck b, String planB, long seed, int first) {
        Player pa = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, a, null, null, null, null, null, planA, preset);
        Player pb = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, b, null, null, null, null, null, planB, null);
        return new DuelSpec(seed, new DuelSpec.Rules(DuelSpec.Ruleset.MR5, null, null, null), List.of(pa, pb), first);
    }

    private static double score(BotDuel.Outcome o) {
        return o.winner() == 0 ? 1 : o.winner() == 1 ? 0 : 0.5;
    }

    private static boolean hasPlan(String deck) {
        return com.ygoleague.duel.bot.plans.Plans.all().stream().anyMatch(i -> i.id().equals(deck));
    }

    private static Map<String, Deck> decks(Path dir) throws IOException {
        Map<String, Deck> out = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".ydk")).sorted().toList())
                out.put(p.getFileName().toString().replaceFirst("\\.ydk$", ""), Ydk.read(p));
        }
        return out;
    }

    // ---- the report

    /** Mean with a 95% interval: {mean, low, high}. */
    static double[] mean(List<Double> xs) {
        int n = xs.size();
        if (n == 0) return new double[]{0, 0, 0};
        double m = xs.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double var = n < 2 ? 0 : xs.stream().mapToDouble(x -> (x - m) * (x - m)).sum() / (n - 1);
        double half = 1.96 * Math.sqrt(var / n);
        return new double[]{m, m - half, m + half};
    }

    /** The preset's pair scores whose key matches, and their differences from balanced's on the same keys. */
    static List<double[]> lined(Results r, String preset, java.util.function.Predicate<String> keys) {
        Map<String, Double> mine = r.byPreset().getOrDefault(preset, Map.of());
        Map<String, Double> base = r.byPreset().getOrDefault(Personality.BALANCED.id(), Map.of());
        List<double[]> out = new ArrayList<>();
        mine.forEach((k, v) -> {
            if (keys.test(k) && base.containsKey(k)) out.add(new double[]{v, v - base.get(k)});
        });
        return out;
    }

    static String report(List<String> presets, java.util.Set<String> decks, Results named, Results random, int pairs,
                         Map<String, String> opts, long millis) {
        StringBuilder s = new StringBuilder();
        s.append("# Personality bench (YGO-186)\n\n");
        s.append(String.format(Locale.ROOT, "Each preset plays every deck (A) against every deck (B, balanced), %d pairs per matchup "
                + "(each seed twice, first player swapped)%s; seed %s; %.0f s. Win rate is A's share; Δ is the difference from "
                + "balanced on the same seeds, with its 95%% interval. Decks with a game plan play it on both sides.%n%n",
                pairs, random.byPreset().isEmpty() ? "" : ", and " + opts.getOrDefault("poolPairs", "300")
                        + " pairs of random decks from " + opts.get("pool"),
                opts.getOrDefault("seed", "1"), millis / 1000.0));

        s.append("## Summary\n\n| Preset | Named decks | Δ vs balanced | ");
        boolean pool = !random.byPreset().isEmpty();
        if (pool) s.append("Pool decks | Δ vs balanced | ");
        s.append("Turns | Refused |\n|---|---|---|").append(pool ? "---|---|" : "").append("---|---|\n");
        for (String p : presets) {
            s.append("| ").append(p).append(" | ").append(cells(lined(named, p, k -> true), p));
            if (pool) s.append(cells(lined(random, p, k -> true), p));
            long[] st = named.stats().getOrDefault(p, new long[3]);
            long[] rt = random.stats().getOrDefault(p, new long[3]);
            long duels = st[1] + rt[1];
            s.append(String.format(Locale.ROOT, "%.1f | %d |%n", duels == 0 ? 0 : (double) (st[0] + rt[0]) / duels, st[2] + rt[2]));
        }

        s.append("\n## By deck (A's win rate against all decks; Δ vs balanced, * where its interval excludes 0)\n\n| Deck |");
        for (String p : presets) s.append(' ').append(p).append(" |");
        s.append("\n|---|").append("---|".repeat(presets.size())).append('\n');
        for (String d : decks) {
            s.append("| ").append(d).append(" |");
            for (String p : presets) s.append(' ').append(short_(lined(named, p, k -> k.startsWith(d + "|")), p)).append(" |");
            s.append('\n');
        }

        s.append("\n## Mirror matches (same deck both sides, A with the preset)\n\n| Deck |");
        for (String p : presets) s.append(' ').append(p).append(" |");
        s.append("\n|---|").append("---|".repeat(presets.size())).append('\n');
        for (String d : decks) {
            s.append("| ").append(d).append(" |");
            for (String p : presets) s.append(' ').append(short_(lined(named, p, k -> k.startsWith(d + "|" + d + "|")), p)).append(" |");
            s.append('\n');
        }
        return s.toString();
    }

    private static String cells(List<double[]> xs, String preset) {
        double[] rate = mean(xs.stream().map(x -> x[0]).toList());
        double[] diff = mean(xs.stream().map(x -> x[1]).toList());
        String delta = preset.equals(Personality.BALANCED.id()) ? "" : String.format(Locale.ROOT, "%+.1f (%+.1f to %+.1f)",
                100 * diff[0], 100 * diff[1], 100 * diff[2]);
        return String.format(Locale.ROOT, "%.1f%% | %s | ", 100 * rate[0], delta);
    }

    private static String short_(List<double[]> xs, String preset) {
        double[] rate = mean(xs.stream().map(x -> x[0]).toList());
        if (preset.equals(Personality.BALANCED.id())) return String.format(Locale.ROOT, "%.0f%%", 100 * rate[0]);
        double[] diff = mean(xs.stream().map(x -> x[1]).toList());
        boolean sure = diff[1] > 0 || diff[2] < 0;
        return String.format(Locale.ROOT, "%.0f%% (%+.0f%s)", 100 * rate[0], 100 * diff[0], sure ? "*" : "");
    }
}
