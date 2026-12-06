package com.ygoleague.duel.engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * The coverage gate (YGO-107): every card of every duel pool in {@code pools/} must have engine data, a script (or be
 * a Normal Monster) and load with no Lua error. Exits 1 otherwise, like {@code importBanLists} for ban lists, so CI
 * fails before a duel can meet a card the engine doesn't know. Run with {@code ./gradlew :duel-service:checkEngineCoverage}.
 */
public final class PoolCoverage {

    /** One pool file's result; the lists hold "name (catalog passcode)" labels. */
    record Report(Path pool, int cards, List<String> noData, List<String> noScript, List<String> loadErrors) {
        boolean ok() {
            return noData.isEmpty() && noScript.isEmpty() && loadErrors.isEmpty();
        }
    }

    /** A pool file: {@code catalog passcode <TAB> frame type <TAB> name} per card, from the league's catalog (README.md). */
    record PoolCard(int passcode, String frame, String name) {
        static List<PoolCard> read(Path file) throws Exception {
            List<PoolCard> cards = new ArrayList<>();
            for (String line : Files.readAllLines(file)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] f = line.split("\t", 3);
                cards.add(new PoolCard(Integer.parseInt(f[0]), f[1], f[2]));
            }
            return cards;
        }
    }

    static Report check(Ocg ocg, CardDb db, Scripts scripts, Passcodes passcodes, Path pool) throws Exception {
        List<PoolCard> cards = PoolCard.read(pool);
        List<String> noData = new ArrayList<>(), noScript = new ArrayList<>(), loadErrors = new ArrayList<>();
        for (PoolCard card : cards) {
            String label = card.name() + " (" + card.passcode() + ")";
            CardDb.Card c = db.get(passcodes.engineCode(card.passcode()));
            if (c == null) {
                noData.add(label);
                continue;
            }
            boolean normal = (c.type() & 0x10) != 0 && (c.type() & 0x20) == 0;   // TYPE_NORMAL without TYPE_EFFECT
            if (!normal && !scripts.hasCardScript(c.code())) {
                noScript.add(label);
                continue;
            }
            // Load the card into a duel: its script's initial_effect runs, and a Lua error shows up in the log.
            List<Integer> one = List.of(c.code()), none = List.of();
            try (Duel d = c.isExtra()
                    ? new Duel(ocg, db, scripts, 1, Ocg.DUEL_MODE_MR5, 8000, none, one, none, none)
                    : new Duel(ocg, db, scripts, 1, Ocg.DUEL_MODE_MR5, 8000, one, none, none, none)) {
                if (!d.errors.isEmpty()) loadErrors.add(label + ": " + d.errors.getFirst().lines().findFirst().orElse(""));
            }
        }
        return new Report(pool, cards.size(), noData, noScript, loadErrors);
    }

    /** Args: the native library, the BabelCDB and CardScripts checkouts, the pools folder. */
    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("usage: PoolCoverage <libocgcore> <BabelCDB dir> <CardScripts dir> <pools dir>");
            System.exit(2);
        }
        Ocg ocg = new Ocg(Path.of(args[0]).toAbsolutePath());
        CardDb db = new CardDb(CardDb.standard(Path.of(args[1])));
        Scripts scripts = new Scripts(Path.of(args[2]));
        Passcodes passcodes = Passcodes.load();
        List<Path> pools;
        try (Stream<Path> files = Files.list(Path.of(args[3]))) {
            pools = files.filter(p -> p.toString().endsWith(".tsv")).sorted().toList();
        }
        if (pools.isEmpty()) throw new IllegalStateException("no pool files in " + args[3]);

        boolean ok = true;
        for (Path pool : pools) {
            Report r = check(ocg, db, scripts, passcodes, pool);
            ok &= r.ok();
            System.out.printf("%s: %d cards, %s%n", pool.getFileName(), r.cards(), r.ok() ? "all playable" : "NOT all playable");
            print("no engine data (map the passcode in engine/passcodes.tsv?)", r.noData());
            print("no script", r.noScript());
            print("script error on load", r.loadErrors());
        }
        System.exit(ok ? 0 : 1);
    }

    private static void print(String title, List<String> items) {
        if (items.isEmpty()) return;
        System.out.printf("  %s: %d%n", title, items.size());
        items.forEach(s -> System.out.println("    " + s));
    }
}
