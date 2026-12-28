package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.session.ScreenCheck;
import com.ygoleague.duel.session.Views;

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

/**
 * The pool check (YGO-187): many duels between generic bots with random decks from one card pool, to find what a pool
 * breaks before players do. Reports duels that crashed (with the seed to replay), answers the core refused (grouped by
 * prompt), script errors, unfinished duels, and the Special Summons by kind, so a run shows which mechanics it reached
 * (a Synchro pool that never Synchro Summons tested nothing about it).
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:poolCheck --args="pool=pools/tcg-2017-03-31.tsv duels=2000
 * ruleset=MR5 out=report.md"}. With {@code screen=true} (YGO-266), every answer also goes the screen's way
 * ({@link ScreenCheck}): the report adds what a player couldn't see or say.
 */
public final class PoolCheck {

    /** One duel's result, or the exception it ended with. */
    record Played(long seed, BotDuel.Outcome outcome, Throwable error) {}

    private PoolCheck() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        Path poolFile = Path.of(opts.getOrDefault("pool", "pools/tcg-2008-03-01.tsv"));
        int duels = Integer.parseInt(opts.getOrDefault("duels", "1000"));
        long seed = Long.parseLong(opts.getOrDefault("seed", "1"));
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        DuelSpec.Ruleset ruleset = DuelSpec.Ruleset.valueOf(opts.getOrDefault("ruleset", "MR5"));
        PoolDecks pool = PoolDecks.read(poolFile);
        boolean screen = Boolean.parseBoolean(opts.getOrDefault("screen", "false"));

        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        Cards cards = Cards.of(engine);
        ScreenCheck check = screen ? new ScreenCheck(Views.Texts.of(engine), cards) : null;
        long start = System.currentTimeMillis();
        ExecutorService exec = Executors.newFixedThreadPool(Math.max(1, threads));
        List<Played> played = new ArrayList<>();
        try {
            List<Future<Played>> futures = new ArrayList<>();
            for (int i = 0; i < duels; i++) {
                long s = seed + i;
                Random rng = new Random(s * 1_000_003L);
                Deck a = pool.random(rng), b = pool.random(rng);
                DuelSpec spec = new DuelSpec(s, new DuelSpec.Rules(ruleset, null, null, null),
                        List.of(new Player(DuelSpec.Controller.BOT, Bots.GENERIC, a, null, null, null, null, null),
                                new Player(DuelSpec.Controller.BOT, Bots.GENERIC, b, null, null, null, null, null)), i % 2);
                futures.add(exec.submit(() -> {
                    try {
                        if (check == null) return new Played(s, BotDuel.play(engine, spec), null);
                        Bot b0 = check.wrap(Bots.create(Bots.GENERIC, null, null, Bots.seed(spec, 0), cards));
                        Bot b1 = check.wrap(Bots.create(Bots.GENERIC, null, null, Bots.seed(spec, 1), cards));
                        return new Played(s, BotDuel.play(engine, spec, b0, b1), null);
                    } catch (Throwable t) {
                        return new Played(s, null, t);
                    }
                }));
            }
            for (Future<Played> f : futures) played.add(f.get());
        } finally {
            exec.shutdownNow();
        }
        String report = report(poolFile, ruleset, played, System.currentTimeMillis() - start)
                + (check == null ? "" : "\n" + check.report());
        System.out.print(report);
        if (opts.containsKey("out")) Files.writeString(Path.of(opts.get("out")), report);
    }

    static String report(Path pool, DuelSpec.Ruleset ruleset, List<Played> played, long millis) {
        StringBuilder s = new StringBuilder();
        List<Played> ok = played.stream().filter(p -> p.outcome() != null).toList();
        List<Played> crashed = played.stream().filter(p -> p.error() != null).toList();
        long unfinished = ok.stream().filter(p -> !p.outcome().finished()).count();
        long refused = ok.stream().mapToLong(p -> p.outcome().refused()).sum();
        double turns = ok.stream().mapToInt(p -> p.outcome().turns()).average().orElse(0);
        s.append(String.format(Locale.ROOT, "# Pool check: %s, %s%n%n%d duels of random decks, generic bots, %.0f s: "
                        + "%d crashed, %d unfinished, %d refused answers, %.1f turns on average.%n%n",
                pool.getFileName(), ruleset, played.size(), millis / 1000.0, crashed.size(), unfinished, refused, turns));

        Map<String, Integer> summons = new TreeMap<>();
        for (Played p : ok) p.outcome().specialSummons().forEach((k, v) -> summons.merge(k, v, Integer::sum));
        s.append("## Special Summons by kind\n\n");
        summons.forEach((k, v) -> s.append(String.format(Locale.ROOT, "- %s: %d (%.2f per duel)%n", k, v, (double) v / Math.max(1, ok.size()))));

        // YGO-277: the cards the fallback used most (no rule judged them), the order for the card-rule work.
        s.append("\n## Used by the fallback, most first\n\n");
        Map<Integer, String> names = new java.util.HashMap<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(pool)) {
                String[] f = line.split("\t");
                if (f.length >= 3 && f[0].matches("\\d+")) names.put(Integer.parseInt(f[0]), f[2]);
            }
        } catch (java.io.IOException e) {
            // names only label the list
        }
        int fallbackTop = 60;
        java.util.function.IntFunction<String> cardName = code -> names.getOrDefault(code, String.valueOf(code));
        List<Map.Entry<Integer, Long>> fallback = GenericBot.FALLBACK_USES.entrySet().stream()
                .map(e -> Map.entry(e.getKey(), e.getValue().sum()))
                .sorted(Map.Entry.<Integer, Long>comparingByValue().reversed()).toList();
        if (fallback.isEmpty()) s.append("None.\n");
        fallback.stream().limit(fallbackTop).forEach(e -> s.append(String.format(Locale.ROOT, "- %s (%d): %d (%.2f per duel)%n",
                cardName.apply(e.getKey()), e.getKey(), e.getValue(), (double) e.getValue() / Math.max(1, ok.size()))));

        s.append("\n## Crashes\n\n");
        if (crashed.isEmpty()) s.append("None.\n");
        Map<String, List<Long>> byCause = new LinkedHashMap<>();
        for (Played p : crashed) byCause.computeIfAbsent(cause(p.error()), k -> new ArrayList<>()).add(p.seed());
        byCause.forEach((cause, seeds) -> s.append("- ").append(seeds.size()).append("× ").append(cause)
                .append(" (seeds ").append(seeds.stream().limit(5).map(String::valueOf).toList()).append(")\n"));

        s.append("\n## Refused answers, by prompt\n\n");
        Map<String, List<String>> byPrompt = new TreeMap<>();
        for (Played p : ok)
            for (String r : p.outcome().refusedPrompts())
                byPrompt.computeIfAbsent(r.replaceFirst("\\[.*", ""), k -> new ArrayList<>()).add("seed " + p.seed() + ": " + r);
        if (byPrompt.isEmpty()) s.append("None.\n");
        byPrompt.forEach((kind, list) -> {
            s.append("- **").append(kind).append("**: ").append(list.size()).append('\n');
            list.stream().limit(3).forEach(e -> s.append("  - `").append(e).append("`\n"));
        });

        s.append("\n## Script errors\n\n");
        Map<String, Integer> errors = new TreeMap<>();
        for (Played p : ok) for (String e : p.outcome().scriptErrors()) errors.merge(e, 1, Integer::sum);
        if (errors.isEmpty()) s.append("None.\n");
        errors.forEach((e, n) -> s.append("- ").append(n).append("× `").append(e.replace('\n', ' ')).append("`\n"));
        return s.toString();
    }

    /** The exception and where in our code it came from (the first com.ygoleague frame). */
    private static String cause(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String where = "";
        for (StackTraceElement e : root.getStackTrace()) {
            if (e.getClassName().startsWith("com.ygoleague")) {
                where = " at " + e.getClassName().replace("com.ygoleague.duel.", "") + "." + e.getMethodName() + ":" + e.getLineNumber();
                break;
            }
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage() + where;
    }
}
