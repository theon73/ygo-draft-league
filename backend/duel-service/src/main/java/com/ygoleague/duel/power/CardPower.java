package com.ygoleague.duel.power;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.bot.BotDuel;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.power.CardPowerStats.Analysis;
import com.ygoleague.duel.power.CardPowerStats.Game;
import com.ygoleague.duel.power.CardPowerStats.Judged;
import com.ygoleague.duel.power.CardPowerStats.Row;
import com.ygoleague.duel.power.CardPowerStats.Side;
import com.ygoleague.duel.power.CardPowerStats.TierAverage;
import com.ygoleague.duel.power.GauntletDecks.Kind;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The card-power run (YGO-207): many duels between generic bots with Gauntlet-style decks ({@link GauntletDecks}),
 * recording which cards each player drew and played, then a report of every card's power against its tier
 * ({@link CardPowerStats}).
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:cardPower --args="duels=20000 games=build/card-power/games.tsv
 * out=pools/card-power-2008.md csv=pools/card-power-2008.csv"}. Each duel is appended to {@code games} as it ends, so a
 * run can be stopped and started again: duels already in the file are skipped (same seeds). {@code duels=0} only
 * writes the report from the file. Options: {@code ratings} (default the 2008 file), {@code seed} (first seed, 1),
 * {@code threads}; {@code replay=<seed>} plays that one duel again and prints it (or how it failed).
 */
public final class CardPower {

    private CardPower() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        Path ratings = Path.of(opts.getOrDefault("ratings", "../src/main/resources/gauntlet/ratings/tcg-2008-03.csv"));
        Path gamesFile = Path.of(opts.getOrDefault("games", "build/card-power/games.tsv"));
        int duels = Integer.parseInt(opts.getOrDefault("duels", "1000"));
        long firstSeed = Long.parseLong(opts.getOrDefault("seed", "1"));
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        GauntletDecks decks = GauntletDecks.read(ratings);
        if (opts.containsKey("replay")) {   // one duel again, by its seed, to see how it failed
            Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
            DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                    vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
            System.out.println(duel(engine, decks, Long.parseLong(opts.get("replay"))).line());
            return;
        }

        if (duels > 0) play(decks, gamesFile, firstSeed, duels, threads);
        List<Game> games = read(gamesFile);
        Analysis a = CardPowerStats.analyze(games, decks.cards());
        String report = report(a, ratings);
        if (opts.containsKey("out")) Files.writeString(Path.of(opts.get("out")), report);
        else System.out.print(report);
        if (opts.containsKey("csv")) Files.writeString(Path.of(opts.get("csv")), csv(a));
    }

    static void play(GauntletDecks decks, Path gamesFile, long firstSeed, int duels, int threads) throws Exception {
        Files.createDirectories(gamesFile.toAbsolutePath().getParent());
        Set<Long> done = new HashSet<>();
        for (Game g : read(gamesFile)) done.add(g.seed());
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        long start = System.currentTimeMillis();
        AtomicInteger finished = new AtomicInteger(), failed = new AtomicInteger();
        int todo = 0;
        ExecutorService exec = Executors.newFixedThreadPool(Math.max(1, threads));
        try (BufferedWriter out = Files.newBufferedWriter(gamesFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            for (int i = 0; i < duels; i++) {
                long seed = firstSeed + i;
                if (done.contains(seed)) continue;
                todo++;
                exec.submit(() -> {
                    try {
                        String line = duel(engine, decks, seed).line();
                        synchronized (out) {
                            out.write(line);
                            out.newLine();
                            out.flush();
                        }
                    } catch (Throwable t) {
                        failed.incrementAndGet();
                        System.err.println("seed " + seed + " failed: " + t);
                    }
                    int n = finished.incrementAndGet();
                    if (n % 250 == 0) System.out.printf(Locale.ROOT, "%d duels, %.0f s%n", n, (System.currentTimeMillis() - start) / 1000.0);
                });
            }
            System.out.printf(Locale.ROOT, "%d duels to play (%d already in %s)%n", todo, done.size(), gamesFile);
            exec.shutdown();
            exec.awaitTermination(30, TimeUnit.DAYS);
        }
        System.out.printf(Locale.ROOT, "played %d duels in %.0f s, %d failed%n", finished.get(),
                (System.currentTimeMillis() - start) / 1000.0, failed.get());
    }

    /** One duel: two Gauntlet-style decks, generic bots, the first player alternating by seed. */
    static Game duel(DuelEngine engine, GauntletDecks decks, long seed) {
        Random rng = new Random(seed * 1_000_003L);
        DuelSpec.Deck a = decks.random(rng), b = decks.random(rng);
        DuelSpec spec = new DuelSpec(seed, DuelSpec.Rules.DEFAULT,
                List.of(new Player(DuelSpec.Controller.BOT, Bots.GENERIC, a, null, null, null, null, null),
                        new Player(DuelSpec.Controller.BOT, Bots.GENERIC, b, null, null, null, null, null)), (int) (seed % 2));
        List<Set<Integer>> deck = List.of(new LinkedHashSet<>(a.main()), new LinkedHashSet<>(b.main()));
        Seen seen = new Seen(deck);
        BotDuel.Outcome o = BotDuel.play(engine, spec, seen);
        List<Side> sides = new ArrayList<>();
        for (int p = 0; p < 2; p++) sides.add(new Side(deck.get(p), seen.drawn.get(p), seen.played.get(p)));
        return new Game(seed, o.finished() ? o.winner() : -1, o.turns(), sides);
    }

    /**
     * Which of its own deck's cards each player had in hand (drawn, or added there by an effect) and played (summoned,
     * set, or activated), by player.
     */
    static final class Seen implements BotDuel.Watcher {
        final List<Set<Integer>> deck;
        final List<Set<Integer>> drawn = List.of(new LinkedHashSet<>(), new LinkedHashSet<>());
        final List<Set<Integer>> played = List.of(new LinkedHashSet<>(), new LinkedHashSet<>());

        Seen(List<Set<Integer>> deck) {
            this.deck = deck;
        }

        @Override
        public void seen(List<Message> messages, EngineDuel duel) {
            for (Message m : messages) {
                switch (m) {
                    case Message.Draw d -> { for (Message.CardRef c : d.cards()) add(drawn, duel.playerAt(d.player()), c.code()); }
                    case Message.Move mv -> {
                        int code = mv.to().code() != 0 ? mv.to().code() : mv.from().code();
                        if (mv.to().location() == Board.LOCATION_HAND) add(drawn, duel.playerAt(mv.to().controller()), code);
                        if (mv.from().location() == Board.LOCATION_HAND
                                && (mv.to().location() == Board.LOCATION_MZONE || mv.to().location() == Board.LOCATION_SZONE))
                            add(played, duel.playerAt(mv.from().controller()), code);
                    }
                    case Message.Summoning s -> add(played, duel.playerAt(s.card().controller()), s.card().code());
                    case Message.Chaining c -> add(played, duel.playerAt(c.card().controller()), c.card().code());
                    default -> {}
                }
            }
        }

        private void add(List<Set<Integer>> into, int player, int code) {
            if (code != 0 && deck.get(player).contains(code)) into.get(player).add(code);
        }
    }

    static List<Game> read(Path gamesFile) throws IOException {
        if (!Files.exists(gamesFile)) return List.of();
        List<Game> out = new ArrayList<>();
        for (String line : Files.readAllLines(gamesFile)) if (!line.isBlank()) out.add(Game.parse(line));
        return out;
    }

    // ---- the report

    static String report(Analysis a, Path ratings) {
        StringBuilder s = new StringBuilder();
        long measured = a.rows().stream().filter(Row::measured).count();
        s.append("# Card power: ").append(ratings.getFileName()).append("\n\n");
        s.append(String.format(Locale.ROOT, """
                %d duels between generic bots with Gauntlet-style decks (%d decided; the rest drawn or unfinished). %d of \
                %d draftable Main Deck cards were drawn in at least %d duels and measured. Written by `cardPower` (YGO-207); \
                how it works and how to read it: `docs/card-power.md`.

                **IWD** (improvement when drawn): the win rate in duels the card reached its player's hand, minus the win \
                rate in duels its deck held it but it never did. **Shrunk**: the IWD pulled toward its tier's average as \
                far as its sample leaves room for chance. **Suggested**: the tier from 1 to 3 of its kind whose average is \
                nearest the shrunk IWD (tiers 4 to 6 came from the ban list, so cards aren't moved into or out of them). **Played**: how often a drawn card was played (summoned, set or activated); a low number can \
                mean the bots don't know how to use it, rather than that it's weak.

                """, a.games(), a.decided(), measured, a.rows().size(), CardPowerStats.MIN_DRAWN));

        s.append("## Tier averages\n\nIWD by tier within each kind (cards measured). If the tiers are right, it rises with the tier.\n\n");
        s.append("| Kind | 1 | 2 | 3 | 4 | 5 | 6 |\n|---|---|---|---|---|---|---|\n");
        for (Kind k : Kind.values()) {
            s.append("| ").append(name(k));
            for (int tier = 1; tier <= 6; tier++) {
                int t = tier;
                TierAverage avg = a.tiers().stream().filter(x -> x.kind() == k && x.tier() == t).findFirst().orElse(null);
                s.append(" | ").append(avg == null ? "–" : String.format(Locale.ROOT, "%s ± %.1f (%d)",
                        CardPowerStats.percent(avg.iwd()), avg.se() * 196, avg.cards()));
            }
            s.append(" |\n");
        }
        s.append(String.format(Locale.ROOT, "%nSpread of true IWDs within a tier (what the shrinking assumes): %s.%n%n",
                String.join(", ", a.spread().entrySet().stream()
                        .map(e -> name(e.getKey()) + " " + String.format(Locale.ROOT, "%.1f", e.getValue() * 100)).toList())));

        List<Judged> up = a.judged().stream().filter(j -> j.flagged() && j.suggestedTier() > j.row().card().tier())
                .sorted(Comparator.comparingDouble((Judged j) -> j.tierIwd() - j.shrunk())).toList();
        List<Judged> down = a.judged().stream().filter(j -> j.flagged() && j.suggestedTier() < j.row().card().tier())
                .sorted(Comparator.comparingDouble((Judged j) -> j.shrunk() - j.tierIwd())).toList();
        s.append("## Tiers 1 to 3: maybe underrated (").append(up.size()).append(")\n\n")
                .append("Unlimited cards whose shrunk IWD reaches a higher tier's average, by more than ")
                .append(String.format(Locale.ROOT, "%.0f", CardPowerStats.FLAG_Z)).append(" standard errors. Biggest gap first; ")
                .append("at most ").append(SHOWN).append(" per kind here, all of them in the CSV (`flagged`).\n\n");
        byKind(s, up);
        s.append("\n## Tiers 1 to 3: maybe overrated (").append(down.size()).append(")\n\n")
                .append("Unlimited cards whose shrunk IWD falls to a lower tier's average. Check **Played** first: a card the ")
                .append("bots rarely play measures the bots, not the card.\n\n");
        s.append("### Played often (in a quarter or more of the duels drawn)\n\n");
        byKind(s, down.stream().filter(j -> j.row().playRate() >= 0.25).toList());
        s.append("### Rarely played: the bots can't use them, or a random deck can't support them\n\n");
        byKind(s, down.stream().filter(j -> j.row().playRate() < 0.25).toList());

        List<Judged> premium = a.judged().stream().filter(Judged::belowPlayable)
                .sorted(Comparator.comparing((Judged j) -> j.row().card().kind()).thenComparingDouble(Judged::shrunk)).toList();
        s.append("\n## Tiers 4 to 6 that measure below playable (").append(premium.size()).append(")\n\n")
                .append("Tiers 4 to 6 came from the ban list, so no tier is suggested for them. These measure below their kind's ")
                .append("tier-2 average. Played rarely: the bots can't use them, or a random deck can't support them (tribute ")
                .append("fodder, Fusion Monsters, a ritual's pieces). Played often: worth a look.\n\n");
        s.append("| Card | Kind | Tier | IWD | Shrunk | Tier 2's IWD | Drawn | Played |\n|---|---|---|---|---|---|---|---|\n");
        for (Judged j : premium) {
            Row r = j.row();
            double playable = a.tiers().stream().filter(t -> t.kind() == r.card().kind() && t.tier() == 2).findFirst().map(TierAverage::iwd).orElse(0.0);
            s.append(String.format(Locale.ROOT, "| %s | %s | %d | %s ± %.1f | %s | %s | %d | %.0f%% |%n", r.card().name(), name(r.card().kind()),
                    r.card().tier(), CardPowerStats.percent(r.iwd()), r.se() * 196, CardPowerStats.percent(j.shrunk()),
                    CardPowerStats.percent(playable), r.drawn(), r.playRate() * 100));
        }

        List<Row> leads = a.rows().stream().filter(r -> r.card().tier() >= 2 && r.drawn() >= 200 && r.playRate() < 0.10)
                .sorted(Comparator.comparingDouble(Row::playRate)).toList();
        s.append("\n## For the bots: drawn, hardly ever played (").append(leads.size()).append(")\n\n")
                .append("Tier 2 and up, drawn in 200 duels or more and played in under a tenth of them. Some can't be played ")
                .append("from a random deck (no Fusion Monster for Instant Fusion); the rest are leads for the bots' card rules.\n\n");
        s.append("| Card | Kind | Tier | Played | Drawn | IWD |\n|---|---|---|---|---|---|\n");
        for (Row r : leads)
            s.append(String.format(Locale.ROOT, "| %s | %s | %d | %.1f%% | %d | %s |%n", r.card().name(), name(r.card().kind()),
                    r.card().tier(), r.playRate() * 100, r.drawn(), CardPowerStats.percent(r.iwd())));
        s.append("\nEvery card's numbers are in the CSV beside this report.\n");
        return s.toString();
    }

    /** How many flagged cards of each kind the report lists (the CSV has them all). */
    static final int SHOWN = 25;

    private static void byKind(StringBuilder s, List<Judged> list) {
        for (Kind k : Kind.values()) {
            List<Judged> of = list.stream().filter(j -> j.row().card().kind() == k).toList();
            s.append("**").append(name(k)).append("s (").append(of.size()).append(")**\n\n");
            table(s, of.stream().limit(SHOWN).toList());
            s.append('\n');
        }
    }

    private static void table(StringBuilder s, List<Judged> list) {
        if (list.isEmpty()) {
            s.append("None.\n");
            return;
        }
        s.append("| Card | Kind | Tier | Suggested | IWD | Tier's IWD | Shrunk | z | Win drawn | Drawn | Played |\n");
        s.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (Judged j : list) {
            Row r = j.row();
            s.append(String.format(Locale.ROOT, "| %s | %s | %d | %d | %s ± %.1f | %s | %s | %+.1f | %.1f%% | %d | %.0f%% |%n",
                    r.card().name(), name(r.card().kind()), r.card().tier(), j.suggestedTier(), CardPowerStats.percent(r.iwd()),
                    r.se() * 196, CardPowerStats.percent(j.tierIwd()), CardPowerStats.percent(j.shrunk()), j.z(),
                    r.winWhenDrawn() * 100, r.drawn(), r.playRate() * 100));
        }
    }

    static String csv(Analysis a) {
        Map<Integer, Judged> judged = new TreeMap<>();
        for (Judged j : a.judged()) judged.put(j.row().card().code(), j);
        StringBuilder s = new StringBuilder("passcode,name,kind,tier,suggested,flagged,decks,drawn,win_drawn,win_not_drawn,iwd,iwd_se,shrunk,z,played\n");
        List<Row> rows = new ArrayList<>(a.rows());
        rows.sort(Comparator.comparing((Row r) -> r.card().kind()).thenComparing(r -> -r.card().tier()).thenComparing(r -> r.card().name()));
        for (Row r : rows) {
            Judged j = judged.get(r.card().code());
            s.append(r.card().code()).append(',').append(quote(r.card().name())).append(',').append(name(r.card().kind()))
                    .append(',').append(r.card().tier()).append(',').append(j == null ? "" : j.suggestedTier())
                    .append(',').append(j != null && j.flagged() ? "yes" : "").append(',').append(r.decks()).append(',').append(r.drawn())
                    .append(String.format(Locale.ROOT, ",%.4f,%.4f,%.4f,%.4f,", r.winWhenDrawn(), r.winNotDrawn(), r.iwd(), r.se()))
                    .append(j == null ? "," : String.format(Locale.ROOT, "%.4f,%.2f", j.shrunk(), j.z()))
                    .append(String.format(Locale.ROOT, ",%.3f%n", r.playRate()));
        }
        return s.toString();
    }

    private static String quote(String v) {
        return v.contains(",") || v.contains("\"") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private static String name(Kind k) {
        return switch (k) {
            case MONSTER -> "Monster";
            case SPELL -> "Spell";
            case TRAP -> "Trap";
        };
    }
}
