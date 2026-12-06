package com.ygoleague.duel.engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * YGO-105 engine spike. Loads the native core through FFM, plays Gauntlet decks against each other with random answers,
 * checks that a seed replays the same duel, and reports engine coverage of a card pool.
 * <p>
 * Usage: {@code ./gradlew :duel-service:engineSpike --args="[duels] [pool.tsv] [pool duels]"} (defaults: 200,
 * src/spike/decks/pool-tcg-2008-03-01.tsv, 500).
 */
public final class Spike {

    static final int MSG_RETRY = 1, MSG_WIN = 5, MSG_NEW_TURN = 40;
    static final int TURN_LIMIT = 200;
    /** How often each prompt type came up across all duels, to show which answer paths were exercised. */
    static final Map<Integer, Integer> PROMPTS = new TreeMap<>();

    record Result(long seed, String decks, int winner, int reason, int turns, int answers, int retries, long micros,
                  List<String> errors, String digest) {}

    public static void main(String[] args) throws Exception {
        int duels = args.length > 0 ? Integer.parseInt(args[0]) : 200;
        Path poolFile = Path.of(args.length > 1 ? args[1] : "src/spike/decks/pool-tcg-2008-03-01.tsv");
        boolean mac = System.getProperty("os.name").toLowerCase().contains("mac");
        Path lib = Path.of(System.getProperty("ocg.lib", "build/native/" + (mac ? "libocgcore.dylib" : "libocgcore.so"))).toAbsolutePath();

        long t0 = System.nanoTime();
        Ocg ocg = new Ocg(lib);
        int[] v = ocg.version();
        CardDb db = new CardDb(List.of(Path.of("vendor/BabelCDB/cards.cdb")));
        Scripts scripts = new Scripts(Path.of("vendor/CardScripts"));
        System.out.printf("core API %d.%d, %d cards in cards.cdb, loaded in %d ms%n", v[0], v[1], db.all().size(),
                (System.nanoTime() - t0) / 1_000_000);

        Map<String, Deck> decks = new LinkedHashMap<>();
        try (var files = Files.list(Path.of("src/spike/decks"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".ydk")).sorted().toList())
                decks.put(f.getFileName().toString().replace(".ydk", ""), Deck.read(f));
        }
        decks.forEach((name, d) -> System.out.printf("deck %s: %d main, %d extra%n", name, d.main.size(), d.extra.size()));

        coverage(ocg, db, scripts, poolFile, decks);
        determinism(ocg, db, scripts, decks);
        duels(ocg, db, scripts, decks, duels);
        int poolDuels = args.length > 2 ? Integer.parseInt(args[2]) : 500;
        if (poolDuels > 0) poolDuels(ocg, db, scripts, poolFile, poolDuels);
    }

    // ---- 4. random decks from the whole pool: every card's script in real play, not just loaded

    static void poolDuels(Ocg ocg, CardDb db, Scripts scripts, Path poolFile, int n) throws Exception {
        List<Integer> main = new ArrayList<>(), extra = new ArrayList<>();
        for (String l : Files.readAllLines(poolFile)) {
            if (l.isBlank()) continue;
            CardDb.Card c = db.get(Integer.parseInt(l.split("\t")[0]));
            if (c == null) continue;
            (c.isExtra() ? extra : main).add(c.code());
        }
        PROMPTS.clear();
        java.util.Random rng = new java.util.Random(42);
        Map<String, Integer> errors = new TreeMap<>();
        Map<String, List<Long>> errorSeeds = new TreeMap<>();
        java.util.Set<Integer> played = new java.util.HashSet<>();
        int retries = 0, unfinished = 0;
        long micros = 0;
        for (int i = 0; i < n; i++) {
            Deck a = randomDeck(rng, main, extra), b = randomDeck(rng, main, extra);
            played.addAll(a.all());
            played.addAll(b.all());
            Result r = play(ocg, db, scripts, 900_000 + i, "pool", a, "pool", b);
            retries += r.retries;
            micros += r.micros;
            if (r.winner < 0) unfinished++;
            for (String e : r.errors) {
                errors.merge(firstLine(e), 1, Integer::sum);
                errorSeeds.computeIfAbsent(firstLine(e), k -> new ArrayList<>()).add(r.seed);
            }
        }
        System.out.printf("%n== %d random duels with random decks from %s ==%n", n, poolFile.getFileName());
        System.out.printf("  %d of %d pool cards appeared in a deck; %d unfinished; %d answers rejected; %.1f ms per duel%n",
                played.size(), main.size() + extra.size(), unfinished, retries, micros / 1000.0 / n);
        System.out.printf("  prompts answered, by message type: %s%n", PROMPTS);
        System.out.printf("  script errors: %d distinct%n", errors.size());
        errors.forEach((e, c) -> System.out.printf("    %4dx %s (first seed %d)%n", c, e, errorSeeds.get(e).getFirst()));
    }

    /** 40 cards, at most 3 of each, from the pool's Main Deck cards; up to 5 Fusion Monsters. */
    static Deck randomDeck(java.util.Random rng, List<Integer> main, List<Integer> extra) {
        Map<Integer, Integer> copies = new java.util.HashMap<>();
        List<Integer> deck = new ArrayList<>();
        while (deck.size() < 40) {
            int code = main.get(rng.nextInt(main.size()));
            if (copies.merge(code, 1, Integer::sum) <= 3) deck.add(code);
        }
        List<Integer> ex = new ArrayList<>();
        for (int i = 0; i < 5; i++) ex.add(extra.get(rng.nextInt(extra.size())));
        return new Deck(deck, ex);
    }

    // ---- 1. random duels

    static void duels(Ocg ocg, CardDb db, Scripts scripts, Map<String, Deck> decks, int n) {
        if (n == 0) return;
        List<String> names = new ArrayList<>(decks.keySet());
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String a = names.get(i % names.size()), b = names.get((i / names.size() + 1 + i) % names.size());
            if (a.equals(b)) b = names.get((names.indexOf(a) + 1) % names.size());
            results.add(play(ocg, db, scripts, 1000 + i, a, decks.get(a), b, decks.get(b)));
        }
        Map<String, Integer> outcomes = new TreeMap<>();
        int retries = 0, turns = 0, answers = 0;
        long micros = 0, slowest = 0;
        Map<String, Integer> errors = new TreeMap<>();
        for (Result r : results) {
            String o = r.winner < 0 ? "unfinished (turn limit)" : r.winner == 2 ? "draw" : "won, reason " + reason(r.reason);
            outcomes.merge(o, 1, Integer::sum);
            retries += r.retries;
            turns += r.turns;
            answers += r.answers;
            micros += r.micros;
            slowest = Math.max(slowest, r.micros);
            r.errors.forEach(e -> errors.merge(firstLine(e), 1, Integer::sum));
        }
        System.out.printf("%n== %d random duels ==%n", n);
        outcomes.forEach((k, c) -> System.out.printf("  %-36s %d%n", k, c));
        System.out.printf("  answers rejected by the core (MSG_RETRY): %d%n", retries);
        System.out.printf("  average %.1f turns, %.0f answers, %.1f ms per duel (slowest %.1f ms)%n",
                turns / (double) n, answers / (double) n, micros / 1000.0 / n, slowest / 1000.0);
        System.out.printf("  prompts answered, by message type: %s%n", PROMPTS);
        MessageDigest all = sha256();
        results.forEach(r -> all.update(r.digest.getBytes()));
        System.out.printf("  digest of every duel's message stream: %s%n", HexFormat.of().formatHex(all.digest()));
        System.out.printf("  script errors during duels: %d distinct%n", errors.size());
        errors.entrySet().stream().limit(25).forEach(e -> System.out.printf("    %4dx %s%n", e.getValue(), e.getKey()));
    }

    static Result play(Ocg ocg, CardDb db, Scripts scripts, long seed, String nameA, Deck a, String nameB, Deck b) {
        long start = System.nanoTime();
        RandomPlayer bot = new RandomPlayer(seed, db);
        int winner = -1, reason = -1, turns = 0, answers = 0, retries = 0;
        MessageDigest digest = sha256();
        try (Duel duel = new Duel(ocg, db, scripts, seed, Ocg.DUEL_MODE_MR5, 8000, a.main, a.extra, b.main, b.extra)) {
            duel.start();
            loop:
            while (true) {
                int status = duel.process();
                List<Duel.Message> msgs = duel.messages();
                Duel.Message prompt = null;
                for (Duel.Message m : msgs) {
                    digest.update((byte) m.type());
                    digest.update(m.body().duplicate());
                    switch (m.type()) {
                        case MSG_RETRY -> retries++;
                        case MSG_NEW_TURN -> turns++;
                        case MSG_WIN -> {
                            winner = Byte.toUnsignedInt(m.body().get(0));
                            reason = Byte.toUnsignedInt(m.body().get(1));
                        }
                        default -> {
                            if (RandomPlayer.isPrompt(m.type())) prompt = m;
                        }
                    }
                }
                if (winner >= 0 || status == Ocg.STATUS_END) break;
                if (turns > TURN_LIMIT || retries > 50) break;
                if (status == Ocg.STATUS_AWAITING) {
                    if (prompt == null) throw new IllegalStateException("awaiting an answer but no prompt");
                    PROMPTS.merge(prompt.type(), 1, Integer::sum);
                    byte[] answer = bot.answer(prompt);
                    digest.update(answer);
                    duel.respond(answer);
                    answers++;
                    if (answers > 200_000) break loop;
                }
            }
            List<String> errors = new ArrayList<>(duel.errors);
            return new Result(seed, nameA + " vs " + nameB, winner, reason, turns, answers, retries,
                    (System.nanoTime() - start) / 1000, errors, HexFormat.of().formatHex(digest.digest()));
        }
    }

    // ---- 2. determinism: the same seed and answers give the same duel (resume = replay depends on it)

    static void determinism(Ocg ocg, CardDb db, Scripts scripts, Map<String, Deck> decks) {
        List<String> names = new ArrayList<>(decks.keySet());
        int same = 0, runs = 20;
        for (int i = 0; i < runs; i++) {
            String a = names.get(i % names.size()), b = names.get((i + 1) % names.size());
            Result r1 = play(ocg, db, scripts, 50_000 + i, a, decks.get(a), b, decks.get(b));
            Result r2 = play(ocg, db, scripts, 50_000 + i, a, decks.get(a), b, decks.get(b));
            if (r1.digest.equals(r2.digest)) same++;
            else System.out.printf("  seed %d differs: %s / %s%n", r1.seed, r1.digest, r2.digest);
        }
        System.out.printf("%n== determinism ==%n  %d of %d seeds replayed to the identical message stream%n", same, runs);
    }

    // ---- 3. coverage of a card pool

    static void coverage(Ocg ocg, CardDb db, Scripts scripts, Path poolFile, Map<String, Deck> decks) throws Exception {
        List<String[]> pool = Files.readAllLines(poolFile).stream().filter(l -> !l.isBlank()).map(l -> l.split("\t", 3)).toList();
        List<String> noData = new ArrayList<>(), noScript = new ArrayList<>(), loadErrors = new ArrayList<>();
        List<Integer> loadable = new ArrayList<>();
        for (String[] row : pool) {
            int code = Integer.parseInt(row[0]);
            CardDb.Card c = db.get(code);
            String label = row[2] + " (" + code + ", " + row[1] + ")";
            if (c == null) {
                noData.add(label);
                continue;
            }
            boolean normal = (c.type() & 0x10) != 0 && (c.type() & 0x20) == 0;   // TYPE_NORMAL without TYPE_EFFECT
            if (!normal && !scripts.hasCardScript(code)) noScript.add(label);
            else loadable.add(code);
        }
        // Load every card's script in a duel and catch Lua errors at load time (initial_effect).
        for (int code : loadable) {
            CardDb.Card c = db.get(code);
            List<Integer> one = List.of(code);
            try (Duel d = c.isExtra()
                    ? new Duel(ocg, db, scripts, 1, Ocg.DUEL_MODE_MR5, 8000, List.of(), one, List.of(), List.of())
                    : new Duel(ocg, db, scripts, 1, Ocg.DUEL_MODE_MR5, 8000, one, List.of(), List.of(), List.of())) {
                if (!d.errors.isEmpty()) loadErrors.add(c.name() + " (" + code + "): " + firstLine(d.errors.getFirst()));
            }
        }
        System.out.printf("%n== coverage: %s ==%n", poolFile.getFileName());
        System.out.printf("  %d cards; %d with engine data, %d with a script or a Normal Monster, %d load with no Lua error%n",
                pool.size(), pool.size() - noData.size(), loadable.size(), loadable.size() - loadErrors.size());
        print("no data in cards.cdb", noData);
        print("no script", noScript);
        print("script error on load", loadErrors);

        for (var e : decks.entrySet()) {
            List<String> missing = new ArrayList<>();
            for (int code : e.getValue().all()) {
                CardDb.Card c = db.get(code);
                if (c == null) missing.add(code + " (no data)");
            }
            System.out.printf("  deck %s: %s%n", e.getKey(), missing.isEmpty() ? "all cards have data" : missing);
        }
    }

    private static void print(String title, List<String> items) {
        System.out.printf("  %s: %d%n", title, items.size());
        items.stream().limit(40).forEach(s -> System.out.println("    " + s));
        if (items.size() > 40) System.out.println("    …");
    }

    // ---- helpers

    record Deck(List<Integer> main, List<Integer> extra) {
        static Deck read(Path f) throws Exception {
            List<Integer> main = new ArrayList<>(), extra = new ArrayList<>();
            List<Integer> into = main;
            for (String l : Files.readAllLines(f)) {
                l = l.strip();
                if (l.equals("#extra")) into = extra;
                else if (l.startsWith("!")) into = null;
                else if (!l.isEmpty() && !l.startsWith("#") && into != null) into.add(Integer.parseInt(l));
            }
            return new Deck(main, extra);
        }

        List<Integer> all() {
            List<Integer> out = new ArrayList<>(main);
            out.addAll(extra);
            return out;
        }
    }

    static String reason(int r) {
        return switch (r) {
            case 0x1 -> "LP 0";
            case 0x2 -> "deck out";
            default -> "card effect (0x" + Integer.toHexString(r) + ")";
        };
    }

    static String firstLine(String s) {
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

}
