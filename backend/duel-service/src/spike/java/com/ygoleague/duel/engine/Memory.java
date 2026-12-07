package com.ygoleague.duel.engine;

import com.ygoleague.duel.bot.RandomBot;

import com.ygoleague.duel.api.DuelSpec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Memory per open duel (YGO-108): opens duels between the Gauntlet decks, plays each a few turns with random answers,
 * keeps them all open, and compares the process's resident memory (native and Java together) before and after.
 * Usage: {@code ./gradlew :duel-service:engineMemory --args="[duels] [turns] [leak-check rounds]"} (defaults: 500, 6, 4).
 */
public final class Memory {

    public static void main(String[] args) throws Exception {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 500, turns = args.length > 1 ? Integer.parseInt(args[1]) : 6;
        boolean mac = System.getProperty("os.name").toLowerCase().contains("mac");
        Path lib = Path.of(System.getProperty("ocg.lib", "build/native/" + (mac ? "libocgcore.dylib" : "libocgcore.so")));
        DuelEngine engine = DuelEngine.load(lib, Path.of("vendor/BabelCDB"), Path.of("vendor/CardScripts"));
        CardDb db = new CardDb(CardDb.standard(Path.of("vendor/BabelCDB")));
        List<Spike.Deck> decks = new ArrayList<>();
        try (var files = Files.list(Path.of("src/spike/decks"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".ydk")).sorted().toList()) decks.add(Spike.Deck.read(f));
        }
        // Warm up (class loading, the JIT, the script cache), so the baseline holds everything but the duels.
        for (int i = 0; i < 20; i++) try (EngineDuel d = open(engine, db, decks, 1_000_000 + i, turns)) { d.turn(); }

        long before = settle();
        long heapBefore = heapUsed();
        List<EngineDuel> open = new ArrayList<>();
        int playedTurns = 0;
        for (int i = 0; i < n; i++) {
            EngineDuel d = open(engine, db, decks, i, turns);
            playedTurns += d.turn();
            open.add(d);
        }
        long after = settle();
        long heapAfter = heapUsed();
        System.out.printf("%d open duels, %.1f turns in on average: resident memory %d MB -> %d MB, %d KB per duel "
                        + "(Java heap in use %d MB -> %d MB, %d KB per duel)%n", n, (double) playedTurns / n, before / 1024,
                after / 1024, (after - before) / n, heapBefore / 1024, heapAfter / 1024, (heapAfter - heapBefore) / n);
        open.forEach(EngineDuel::close);
        open.clear();
        long closed = settle();
        System.out.printf("after closing them: resident %d MB, Java heap in use %d MB%n", closed / 1024, heapUsed() / 1024);

        // A leak check: open and close duels one at a time; resident memory should level off, not keep climbing.
        int rounds = args.length > 2 ? Integer.parseInt(args[2]) : 4;
        for (int round = 1; round <= rounds; round++) {
            for (int i = 0; i < n; i++) try (EngineDuel d = open(engine, db, decks, 2_000_000 + round * n + i, turns)) { d.turn(); }
            System.out.printf("after %d more duels opened and closed: resident %d MB%n", round * n, settle() / 1024);
        }
    }

    /** Java heap in use, in KB. */
    private static long heapUsed() {
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) / 1024;
    }

    private static EngineDuel open(DuelEngine engine, CardDb db, List<Spike.Deck> decks, long seed, int turns) {
        Spike.Deck a = decks.get((int) (seed % decks.size())), b = decks.get((int) ((seed + 1) % decks.size()));
        DuelSpec spec = new DuelSpec(seed, null, List.of(player(a), player(b)), null);
        EngineDuel d = engine.start(spec);
        RandomBot bot = new RandomBot(seed, SpikeCards.of(db));
        d.advance();
        while (!d.finished() && d.turn() <= turns) d.answer(bot.answer(d.prompt().orElseThrow(), null));
        return d;
    }

    private static DuelSpec.Player player(Spike.Deck d) {
        return new DuelSpec.Player(null, null, new DuelSpec.Deck(d.main(), d.extra()), null, null, null, null, null);
    }

    /** Resident set size in KB, after a full GC so Java garbage doesn't count. */
    private static long settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(200);
        }
        Path status = Path.of("/proc/self/status");   // Linux, as on Railway: exact
        if (Files.exists(status)) {
            for (String line : Files.readAllLines(status))
                if (line.startsWith("VmRSS:")) return Long.parseLong(line.replaceAll("\\D", ""));
        }
        // macOS: rough, since it compresses idle memory out of the resident set
        Process ps = new ProcessBuilder("ps", "-o", "rss=", "-p", String.valueOf(ProcessHandle.current().pid())).start();
        return Long.parseLong(new String(ps.getInputStream().readAllBytes()).strip());
    }
}
