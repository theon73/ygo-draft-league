package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.power.GauntletDecks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * A generation's training duels for the learned bot (YGO-233, Phase 2; design doc "One generation"): today's bots play
 * a fixed mix of decks, and every duel's sampled positions go to a {@link PositionWriter}.
 * <p>
 * <b>The mix</b>, by duel number, in tens: four Gauntlet-style decks against each other ({@link GauntletDecks}: the
 * card-power run's dealing), two random pool decks against each other ({@link PoolDecks}: every kind of card, no
 * synergy), and four with a bot deck (every {@code .ydk} in {@code decks}, in turn, with its game plan when one has
 * its name) against a Gauntlet deck, a random pool deck, another bot deck and a Gauntlet deck again. Each row says
 * which kind of duel it comes from ({@link PositionWriter#GROUPS}), so gate G1 can be judged on each.
 * <p>
 * Duel {@code i} uses seed {@code seed + i} for its decks, its first player and the engine, so a run writes the same
 * rows every time, whatever the threads. A duel stuck in the engine (it happens: the native core's open hang) is left
 * out after two minutes and named, so the run still finishes.
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:learnData --args="duels=200000 out=<dir>/gen0"}. Options:
 * {@code sample} (5), {@code seed} (1), {@code first} (0: the first duel's number, to replay part of a run), {@code threads}, {@code ratings} (the 2008 Gauntlet ratings), {@code pool}
 * ({@code pools/tcg-2008-03-01.tsv}), {@code decks} ({@code src/spike/decks}).
 */
public final class TrainingDuels {

    /** A bot deck: its name, cards and game plan (null: none). */
    record BotDeck(String name, Deck deck, String plan) {}

    private TrainingDuels() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        int duels = Integer.parseInt(opts.getOrDefault("duels", "1000"));
        int first = Integer.parseInt(opts.getOrDefault("first", "0"));   // the first duel's number: replays part of a run
        long seed = Long.parseLong(opts.getOrDefault("seed", "1"));
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        Path out = Path.of(opts.getOrDefault("out", "build/learned-bot/gen0"));
        GauntletDecks gauntlet = GauntletDecks.read(Path.of(opts.getOrDefault("ratings",
                "../src/main/resources/gauntlet/ratings/tcg-2008-03.csv")));
        PoolDecks pool = PoolDecks.read(Path.of(opts.getOrDefault("pool", "pools/tcg-2008-03-01.tsv")));
        List<BotDeck> bots = botDecks(Path.of(opts.getOrDefault("decks", "src/spike/decks")));
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));

        long start = System.currentTimeMillis();
        AtomicLong done = new AtomicLong(), unfinished = new AtomicLong(), refused = new AtomicLong();
        try (PositionWriter writer = new PositionWriter(out, Integer.parseInt(opts.getOrDefault("sample", "5")),
                bots.stream().map(BotDeck::name).toList())) {
            Cards cards = Cards.of(engine);
            ExecutorService workers = Executors.newFixedThreadPool(Math.max(1, threads));
            try {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < duels; i++) {
                    int n = first + i;
                    futures.add(workers.submit(() -> {
                        Match m = match(n, seed, gauntlet, pool, bots);
                        PositionWriter.Duel d = writer.duel(n, m.spec(), cards, m.group(), m.decks());
                        BotDuel.Outcome o = BotDuel.play(engine, m.spec(), null, d);
                        writer.write(d, o);
                        if (!o.finished()) unfinished.incrementAndGet();
                        refused.addAndGet(o.refused());
                        long k = done.incrementAndGet();
                        if (k % 10_000 == 0) System.out.printf(Locale.ROOT, "%d duels, %d rows, %.0f s%n", k, writer.written(),
                                (System.currentTimeMillis() - start) / 1000.0);
                    }));
                }
                List<Integer> stuck = waitOrLeaveStuck(futures, done, threads, first, STUCK_MILLIS);
                if (!stuck.isEmpty()) System.out.println("Left out " + stuck.size() + " duels stuck in the engine (duel numbers "
                        + stuck + "; replay one with first=<number> duels=1)");
            } finally {
                workers.shutdownNow();
            }
            System.out.printf(Locale.ROOT, "%d duels (%d unfinished, %d refused answers) in %.0f s: %d rows of %d numbers -> %s.f32 (+ .json)%n",
                    duels, unfinished.get(), refused.get(), (System.currentTimeMillis() - start) / 1000.0, writer.written(),
                    PositionWriter.columns().size(), out);
        }
        System.exit(0);   // a duel stuck in the engine keeps its thread: the native core can't be interrupted
    }

    /** How long without a finished duel, all the rest running, before they count as stuck. */
    static final long STUCK_MILLIS = 120_000;

    /**
     * Waits for every duel, except ones stuck in the engine (YGO-233: generation 0's seed 177554 never returned from the
     * native core, the open hang from YGO-211): when no duel has finished for {@link #STUCK_MILLIS} and only as many
     * are left as there are threads, those are left out: their duel numbers are returned, to replay.
     */
    static List<Integer> waitOrLeaveStuck(List<Future<?>> futures, AtomicLong done, int threads, int first, long stuckMillis)
            throws Exception {
        List<Integer> stuck = new ArrayList<>();
        long last = done.get(), since = System.currentTimeMillis();
        while (true) {
            long left = futures.stream().filter(f -> !f.isDone()).count();
            if (left == 0) break;
            Thread.sleep(Math.min(1000, stuckMillis / 4 + 1));
            long now = done.get();
            if (now != last) {
                last = now;
                since = System.currentTimeMillis();
            } else if (left <= threads && System.currentTimeMillis() - since > stuckMillis) {
                for (int i = 0; i < futures.size(); i++) if (!futures.get(i).isDone()) stuck.add(first + i);
                break;
            }
        }
        for (Future<?> f : futures) if (f.isDone()) f.get();   // a duel that threw fails the run
        return stuck;
    }

    /** One training duel: its spec, its kind ({@link PositionWriter#GROUPS}) and each player's bot deck (-1: none). */
    record Match(DuelSpec spec, int group, int[] decks) {}

    static Match match(int i, long seed, GauntletDecks gauntlet, PoolDecks pool, List<BotDeck> bots) {
        Random rng = new Random(seed * 1_000_003L + i);
        int slot = i % 10;
        BotDeck a = null, b = null;
        Deck da, db;
        int group;
        if (slot < 4) {
            group = PositionWriter.GROUPS.indexOf("gauntlet");
            da = gauntlet.random(rng);
            db = gauntlet.random(rng);
        } else if (slot < 6 || bots.isEmpty()) {
            group = PositionWriter.GROUPS.indexOf("random-pool");
            da = pool.random(rng);
            db = pool.random(rng);
        } else {
            group = PositionWriter.GROUPS.indexOf("bot-deck");
            a = bots.get((i / 10) % bots.size());
            da = a.deck();
            switch (slot) {
                case 7 -> db = pool.random(rng);
                case 8 -> {
                    b = bots.get((i / 10 + 1 + rng.nextInt(Math.max(1, bots.size() - 1))) % bots.size());
                    db = b.deck();
                }
                default -> db = gauntlet.random(rng);
            }
        }
        boolean swap = rng.nextBoolean();   // the bot deck sits in either seat
        Player pa = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, da, null, null, null, null, null, a == null ? null : a.plan(), null);
        Player pb = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, db, null, null, null, null, null, b == null ? null : b.plan(), null);
        int ia = a == null ? -1 : bots.indexOf(a), ib = b == null ? -1 : bots.indexOf(b);
        List<Player> players = swap ? List.of(pb, pa) : List.of(pa, pb);
        int[] decks = swap ? new int[]{ib, ia} : new int[]{ia, ib};
        DuelSpec spec = new DuelSpec(seed + i, DuelSpec.Rules.DEFAULT, players, rng.nextInt(2));
        return new Match(spec, group, decks);
    }

    /** Every {@code .ydk} in {@code dir}, by name, with the game plan of the same name when there is one. */
    static List<BotDeck> botDecks(Path dir) throws Exception {
        List<BotDeck> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".ydk")).sorted().toList()) {
                String name = f.getFileName().toString().replaceFirst("\\.ydk$", "");
                String plan = com.ygoleague.duel.bot.plans.Plans.all().stream().anyMatch(p -> p.id().equals(name)) ? name : null;
                out.add(new BotDeck(name, Ydk.read(f), plan));
            }
        }
        return out;
    }
}
