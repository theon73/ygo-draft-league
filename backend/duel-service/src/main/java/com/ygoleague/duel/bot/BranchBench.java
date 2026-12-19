package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The branch-point test (YGO-166): where does the search bot's pick actually win games, and where does it lose them?
 * <p>
 * Both sides play as the generic bot (with their deck's game plan), while a {@link SearchBot} in shadow mode watches
 * each one: every Main Phase where the search would have picked differently is a branch point. Each branch point is
 * then played out twice from the same spot, once with each pick, and both continuations run to the end with the generic
 * bots. They share the seed, so the draws after the branch are the same: the only difference is that one decision.
 * <p>
 * The continuation bots are rebuilt by replaying the duel to them prompt by prompt (they answer and the logged answer
 * is sent), so they hold the same memory and bookkeeping as the bots that played it. {@link Report#warmMismatches()}
 * counts prompts where a rebuilt bot answered differently from the log, and should stay 0.
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:branchBench --args="deck.ydk duels=100 plan=<id>"}.
 */
public final class BranchBench {

    /** One side: its deck and game plan (null: none). */
    public record Side(String name, DuelSpec.Deck deck, String plan) {}

    /**
     * @param show print the board of every decisive branch point whose pattern contains this, or any of several
     *             separated by {@code |} (YGO-171: {@code show=Heavy|Lei}); null: none
     * @param pool random decks from this pool for every duel instead of the sides' decks (YGO-167; null: the sides')
     * @param learned the learned search (YGO-234, gate G3) watches instead of the spike's
     */
    public record Config(Side a, Side b, int duels, long seed, int threads, String show, PoolDecks pool, boolean learned) {

        public Config(Side a, Side b, int duels, long seed, int threads) {
            this(a, b, duels, seed, threads, null, null, false);
        }

        public Config(Side a, Side b, int duels, long seed, int threads, String show, PoolDecks pool) {
            this(a, b, duels, seed, threads, show, pool, false);
        }
    }

    /**
     * A branch point played out both ways, for the player who was asked.
     *
     * @param result +1 the search's pick won and the generic bot's lost, -1 the other way, 0 the same result both ways
     * @param chance either pick plays a card that rolls a die, tosses a coin, draws or picks at random (YGO-167): the
     *               copy rolls as the real duel does, so the search saw the outcome; these are reported apart
     */
    public record Branch(SearchBot.Divergence point, String deck, int searchWinner, int ownWinner, int result, boolean chance) {

        /** The two picks, with the phase: "M1: set Gravekeeper's Spy -> summon Gravekeeper's Spy". */
        public String pattern() {
            return (point.phase() == com.ygoleague.duel.engine.Board.MAIN1 ? "M1" : "M2") + ": " + point.ownLabel()
                    + " -> " + point.searchLabel();
        }

        /** The same without card names: "M1: set -> summon". */
        public String kind() {
            return (point.phase() == com.ygoleague.duel.engine.Board.MAIN1 ? "M1" : "M2") + ": " + verb(point.ownLabel())
                    + " -> " + verb(point.searchLabel());
        }

        private static String verb(String label) {
            int space = label.indexOf(' ');
            return space < 0 ? label : label.substring(0, space);
        }
    }

    /**
     * @param warmMismatches   prompts where a rebuilt bot answered differently from the log (should be 0)
     * @param replayMismatches branch points whose play-out with the generic bot's own pick didn't end as the real duel
     *                         did (should be 0: that play-out is the real duel again)
     */
    public record Report(Config config, int duels, List<Branch> branches, long warmMismatches, long replayMismatches,
                         long millis) {

        public long searchBetter() {
            return branches.stream().filter(b -> b.result() > 0).count();
        }

        public long ownBetter() {
            return branches.stream().filter(b -> b.result() < 0).count();
        }

        /** Markdown: the totals, then the patterns by net result, with card names and without. */
        public String format() {
            StringBuilder s = new StringBuilder();
            long decisive = searchBetter() + ownBetter();
            double[] w = Simulation.wilson(searchBetter(), decisive);
            s.append(String.format(Locale.ROOT, "## %s vs %s: %d duels, %d branch points, %.0f s%s%n%n", config.a().name(),
                    config.b().name(), duels, branches.size(), millis / 1000.0, config.learned() ? " (the learned search)" : ""));
            s.append(String.format(Locale.ROOT, "Search's pick won where the generic bot's lost: %d. The reverse: %d. Same result: %d.%n",
                    searchBetter(), ownBetter(), branches.size() - decisive));
            s.append(String.format(Locale.ROOT, "Of the decisive ones, the search's pick was right %s (95%% CI %s-%s).%n",
                    Simulation.pct(w[0]), Simulation.pct(w[1]), Simulation.pct(w[2])));
            long fairRight = branches.stream().filter(b -> !b.chance() && b.result() > 0).count();
            long fairWrong = branches.stream().filter(b -> !b.chance() && b.result() < 0).count();
            double[] f = Simulation.wilson(fairRight, fairRight + fairWrong);
            s.append(String.format(Locale.ROOT, "Leaving out chance: %d right, %d wrong, %s (95%% CI %s-%s).%n",
                    fairRight, fairWrong, Simulation.pct(f[0]), Simulation.pct(f[1]), Simulation.pct(f[2])));
            if (warmMismatches > 0) s.append("Rebuilt bots answered differently from the log ").append(warmMismatches).append(" times.\n");
            if (replayMismatches > 0) s.append("Play-outs of the generic bot's own pick that ended differently from the real duel: ")
                    .append(replayMismatches).append(".\n");
            s.append('\n');
            long chance = branches.stream().filter(b -> b.chance() && b.result() != 0).count();
            if (chance > 0) s.append(String.format(Locale.ROOT, "%d of the decisive ones involve chance (a die, a coin, a draw, a "
                    + "random pick): the search saw the outcome, so they're in their own table at the end and left out of the rest.%n%n", chance));
            table(s, "By kind of change", Branch::kind, 0, false);
            table(s, "By card (two or more decisive)", Branch::pattern, 2, false);
            if (chance > 0) table(s, "Involving chance (not evidence)", Branch::pattern, 1, true);
            if (config.show() != null) {
                s.append("### Decisive branch points matching \"").append(config.show()).append("\"\n\n");
                for (Branch b : branches)
                    if (b.result() != 0 && java.util.Arrays.stream(config.show().split("\\|")).anyMatch(b.pattern()::contains))
                        s.append(String.format(Locale.ROOT, "- %s, turn %d, %s: %s%n", b.result() > 0 ? "search right" : "generic right",
                                b.point().turn(), b.pattern(), b.point().board()));
                s.append('\n');
            }
            return s.toString();
        }

        private void table(StringBuilder s, String title, java.util.function.Function<Branch, String> key, int minDecisive,
                           boolean chance) {
            Map<String, int[]> by = new LinkedHashMap<>();   // n, search better, own better
            for (Branch b : branches) {
                if (b.chance() != chance) continue;
                int[] t = by.computeIfAbsent(key.apply(b), k -> new int[3]);
                t[0]++;
                if (b.result() > 0) t[1]++;
                if (b.result() < 0) t[2]++;
            }
            List<Map.Entry<String, int[]>> rows = new ArrayList<>(by.entrySet());
            rows.removeIf(e -> e.getValue()[1] + e.getValue()[2] < minDecisive);
            rows.sort(Comparator.comparingInt((Map.Entry<String, int[]> e) -> e.getValue()[1] - e.getValue()[2]).reversed()
                    .thenComparing(Map.Entry::getKey));
            s.append("### ").append(title).append("\n\n| Change (generic's pick -> search's) | Times | Search right | Generic right | Net |\n|---|---|---|---|---|\n");
            for (Map.Entry<String, int[]> e : rows) {
                int[] t = e.getValue();
                s.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %+d |%n", e.getKey(), t[0], t[1], t[2], t[1] - t[2]));
            }
            s.append('\n');
        }
    }

    private BranchBench() {}

    public static Report run(DuelEngine engine, Config c) throws Exception {
        long start = System.currentTimeMillis();
        AtomicLong mismatches = new AtomicLong(), replays = new AtomicLong();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, c.threads()));
        try {
            List<Future<List<Branch>>> futures = new ArrayList<>();
            for (int i = 0; i < c.duels(); i++) {
                DuelSpec spec = spec(c, i);
                futures.add(pool.submit(() -> duel(engine, c, spec, mismatches, replays)));
            }
            List<Branch> all = new ArrayList<>();
            for (Future<List<Branch>> f : futures) all.addAll(f.get());
            return new Report(c, c.duels(), List.copyOf(all), mismatches.get(), replays.get(), System.currentTimeMillis() - start);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Duel {@code i}: seed {@code seed + i}, A first in even duels; with a pool, two random decks of its own. */
    static DuelSpec spec(Config c, int i) {
        DuelSpec.Deck deckA = c.a().deck(), deckB = c.b().deck();
        if (c.pool() != null) {
            java.util.Random rng = new java.util.Random((c.seed() + i) * 1_000_003L);
            deckA = c.pool().random(rng);
            deckB = c.pool().random(rng);
        }
        Player a = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, deckA, null, null, null, null, null, c.a().plan());
        Player b = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, deckB, null, null, null, null, null, c.b().plan());
        return new DuelSpec(c.seed() + i, null, List.of(a, b), i % 2);
    }

    /** One duel with the search watching both sides, then each of its branch points played out both ways. */
    private static List<Branch> duel(DuelEngine engine, Config c, DuelSpec spec, AtomicLong mismatches, AtomicLong replays) {
        Cards cards = Cards.of(engine);
        List<SearchBot.Divergence> points = Collections.synchronizedList(new ArrayList<>());
        Bot[] bots = new Bot[2];
        for (int p = 0; p < 2; p++) {
            String plan = spec.players().get(p).plan();
            long seed = Bots.seed(spec, p);
            SearchBot search = c.learned()
                    ? (SearchBot) Bots.learned(plan, null, seed, cards, LearnedSearch.defaults)
                    : new SearchBot(Bots.create(Bots.GENERIC, plan, seed, cards), s -> Bots.create(Bots.GENERIC, plan, s, cards), cards, seed);
            bots[p] = search.shadow(points::add);
        }
        int realWinner = BotDuel.play(engine, spec, bots[0], bots[1]).winner();
        List<Branch> out = new ArrayList<>();
        for (SearchBot.Divergence d : points) {
            int searchWinner = playOut(engine, d, d.search(), cards, mismatches);
            int ownWinner = playOut(engine, d, d.own(), cards, mismatches);
            if (ownWinner != realWinner) replays.incrementAndGet();
            int player = playerOf(spec, d.seat());
            int result = searchWinner == ownWinner ? 0 : searchWinner == player ? 1 : ownWinner == player ? -1 : 0;
            out.add(new Branch(d, c.a().name(), searchWinner, ownWinner, result, chance(cards, d.ownCode()) || chance(cards, d.searchCode())));
        }
        return out;
    }

    private static final java.util.regex.Pattern CHANCE =
            java.util.regex.Pattern.compile("Duel\\.(TossDice|TossCoin|Draw)\\(|:RandomSelect\\(");

    /** Whether a card's script rolls a die, tosses a coin, draws or picks at random. */
    static boolean chance(Cards cards, int code) {
        return code != 0 && cards.script(code).map(s -> CHANCE.matcher(s).find()).orElse(false);
    }

    /** The spec's player in a seat: seat 0 goes first. */
    private static int playerOf(DuelSpec spec, int seat) {
        return seat == 0 ? spec.firstPlayer() : 1 - spec.firstPlayer();
    }

    /**
     * The duel replayed to the branch point with freshly built generic bots (each answers every prompt it's given, the
     * logged answer is sent), then {@code pick}, then played to the end. The winner as the spec's player, -1 for none.
     */
    static int playOut(DuelEngine engine, SearchBot.Divergence d, byte[] pick, Cards cards, AtomicLong mismatches) {
        DuelSpec spec = d.spec();
        try (EngineDuel duel = engine.start(spec)) {
            Bot[] bySeat = new Bot[2], fallback = new Bot[2];
            for (int seat = 0; seat < 2; seat++) {
                int player = duel.playerAt(seat);
                bySeat[seat] = Bots.create(Bots.GENERIC, spec.players().get(player).plan(), spec.players().get(player).personality(),
                        Bots.seed(spec, player), cards);
                Bot.knowDeck(bySeat[seat], spec, player);
                fallback[seat] = new RandomBot(Bots.seed(spec, player) ^ 0x5DEECE66DL, cards);
            }
            List<Message> messages = duel.advance();
            for (byte[] logged : d.history()) {
                Prompt p = duel.prompt().orElseThrow();
                if (!refused(messages) && !Arrays.equals(bySeat[p.player()].answer(p, duel.board(p.player())), logged))
                    mismatches.incrementAndGet();
                messages = duel.answer(logged);
            }
            Prompt here = duel.prompt().orElseThrow();
            bySeat[here.player()].answer(here, duel.board(here.player()));   // its bookkeeping as in the real duel
            messages = duel.answer(pick);
            int answers = d.history().size() + 1;
            while (!duel.finished() && duel.turn() <= BotDuel.MAX_TURNS && answers < BotDuel.MAX_ANSWERS) {
                Prompt p = duel.prompt().orElseThrow();
                Bot bot = refused(messages) ? fallback[p.player()] : bySeat[p.player()];
                messages = duel.answer(bot.answer(p, duel.board(p.player())));
                answers++;
            }
            Message.Win win = duel.result().orElse(null);
            return win == null || win.draw() ? -1 : duel.playerAt(win.player());
        }
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Retry;
    }

    /**
     * {@code <deckA.ydk> [deckB.ydk] [duels=100] [plan=<id>] [planB=<id>] [seed=1] [threads=<cores>] [out=<file.md>] [bot=learned]
     * [show=<pattern text>[|<more>]]}, or {@code pool=<pools/x.tsv>} in place of the decks: two random decks per duel (YGO-167).
     * Deck B defaults to deck A (a mirror) and planB to plan. Needs the engine's system properties (the Gradle task sets
     * them).
     */
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: <deckA.ydk> [deckB.ydk] | pool=<pools/x.tsv>  [duels=100] [plan=id] [planB=id] [seed=1] [threads=N] [out=file.md] [show=text] [bot=learned [k=6] [margin=0.03] [planMargin=0.10] [budget=1000]]");
            System.exit(2);
        }
        List<String> decks = new ArrayList<>();
        Map<String, String> opts = new TreeMap<>();
        for (String a : args) {
            String[] kv = a.split("=", 2);
            if (kv.length == 2) opts.put(kv[0], kv[1]);
            else decks.add(a);
        }
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        String plan = opts.get("plan");
        PoolDecks pool = opts.containsKey("pool") ? PoolDecks.read(Path.of(opts.get("pool"))) : null;
        Side a, b;
        if (pool != null) {
            a = new Side("random", DuelSpec.Deck.EMPTY, null);
            b = a;
        } else {
            Path deckA = Path.of(decks.get(0)), deckB = Path.of(decks.size() > 1 ? decks.get(1) : decks.get(0));
            a = new Side(name(deckA), Ydk.read(deckA), plan);
            b = new Side(name(deckB), Ydk.read(deckB), opts.getOrDefault("planB", plan));
        }
        Config c = new Config(a, b,
                Integer.parseInt(opts.getOrDefault("duels", "100")), Long.parseLong(opts.getOrDefault("seed", "1")),
                Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors()))),
                opts.get("show"), pool, Bots.LEARNED.equals(opts.get("bot")));
        LearnedSearch.defaults = LearnedSearch.defaults.with(opts);
        String report = run(engine, c).format();
        System.out.print(report);
        if (opts.containsKey("out")) Files.writeString(Path.of(opts.get("out")), report);
    }

    private static String name(Path deck) {
        return deck.getFileName().toString().replaceFirst("\\.ydk$", "");
    }
}
