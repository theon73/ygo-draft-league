package com.ygoleague.duel.power;

import com.ygoleague.duel.power.GauntletDecks.Kind;
import com.ygoleague.duel.power.GauntletDecks.Rated;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Card power from bot duels (YGO-207): for each card, how its player did in the duels it was drawn, against the duels
 * its deck held it but it wasn't drawn, compared with the other cards of its tier.
 * <p>
 * The measures, after 17lands' for Magic drafts:
 * <ul>
 *   <li><b>Win rate when drawn</b>: the player's win rate over the duels the card reached their hand (drawn, or added
 *       by a search) at least once.</li>
 *   <li><b>Win rate not drawn</b>: over the duels its deck held it and it never reached the hand.</li>
 *   <li><b>Improvement when drawn</b> (IWD): the first minus the second. The deck is the same kind of deck either way,
 *       so its strength mostly cancels out; what's left is what drawing the card was worth. The headline number.</li>
 * </ul>
 * A card's IWD is noisy, so it is also <b>shrunk</b> toward its tier's average (empirical Bayes: the further its sample
 * leaves room for chance, the closer to its tier it stays), and its <b>suggested tier</b> is the tier of its kind whose
 * average IWD is nearest the shrunk value. Suggestions stay within tiers 1 to 3 (4 to 6 come from the ban list). A
 * card is <b>flagged</b> when the suggestion differs from its tier, its shrunk IWD reaches the next tier's average, and
 * its own IWD is more than {@link #FLAG_Z} standard errors from its tier's average.
 * <p>
 * Drawn duels are longer on average (more cards are seen), which flatters cards that win long games; IWD doesn't
 * remove that. And it measures a card as the bots play it: a card the bots misuse looks weak. {@link Row#playRate}
 * (how often a drawn card was played) helps tell the two apart.
 */
public final class CardPowerStats {

    /** Duels a card must have been drawn in to be measured at all. */
    public static final int MIN_DRAWN = 50;
    /**
     * How many standard errors from its tier's average a card's IWD must be to be flagged. Three, not two: with
     * thousands of cards, two would flag a hundred by chance alone, and the large samples make small gaps significant.
     */
    public static final double FLAG_Z = 3.0;
    /**
     * The tiers suggestions move between: 1 to 3 rate the unlimited cards by strength; 4 to 6 were seeded from the ban
     * list (Semi-Limited, Limited, Forbidden; docs/gauntlet-design.md), so they're a different scale.
     */
    public static final int TOP_STRENGTH_TIER = 3;

    private CardPowerStats() {}

    /** One player's side of a duel: their deck's cards (each once), those that reached their hand, those they played. */
    public record Side(Set<Integer> deck, Set<Integer> drawn, Set<Integer> played) {}

    /** One duel: its winner (0 or 1; -1 a draw or unfinished) and both sides, by player. */
    public record Game(long seed, int winner, int turns, List<Side> sides) {

        /** A tab-separated line: seed, winner, turns, then each side's deck, drawn and played codes (comma-separated). */
        public String line() {
            StringBuilder s = new StringBuilder().append(seed).append('\t').append(winner).append('\t').append(turns);
            for (Side side : sides) for (Set<Integer> codes : List.of(side.deck(), side.drawn(), side.played()))
                s.append('\t').append(codes.stream().map(String::valueOf).collect(Collectors.joining(",")));
            return s.toString();
        }

        public static Game parse(String line) {
            String[] f = line.split("\t", -1);
            List<Side> sides = new ArrayList<>();
            for (int p = 0; p < 2; p++) sides.add(new Side(codes(f[3 + 3 * p]), codes(f[4 + 3 * p]), codes(f[5 + 3 * p])));
            return new Game(Long.parseLong(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]), sides);
        }

        private static Set<Integer> codes(String field) {
            Set<Integer> out = new LinkedHashSet<>();
            if (!field.isEmpty()) for (String c : field.split(",")) out.add(Integer.parseInt(c));
            return out;
        }
    }

    /** One card's numbers. */
    public record Row(Rated card, int decks, int drawn, int drawnWins, int notDrawn, int notDrawnWins, int played) {

        public double winWhenDrawn() { return rate(drawnWins, drawn); }

        public double winNotDrawn() { return rate(notDrawnWins, notDrawn); }

        public double iwd() { return winWhenDrawn() - winNotDrawn(); }

        /** The standard error of {@link #iwd()}. */
        public double se() {
            double a = winWhenDrawn(), b = winNotDrawn();
            return Math.sqrt(a * (1 - a) / Math.max(1, drawn) + b * (1 - b) / Math.max(1, notDrawn));
        }

        /** How often the card was played (summoned, set, activated) in the duels it was drawn. */
        public double playRate() { return rate(played, drawn); }

        public boolean measured() { return drawn >= MIN_DRAWN && notDrawn >= MIN_DRAWN; }

        private static double rate(int part, int whole) { return whole == 0 ? 0 : (double) part / whole; }
    }

    /** A tier's average within a kind: the precision-weighted mean IWD of its measured cards. */
    public record TierAverage(Kind kind, int tier, int cards, double iwd, double se) {}

    /**
     * A measured card with its tier's average, its shrunk IWD and the tier that suggests (its own for tiers 4 to 6).
     * {@code beyond}: the shrunk IWD reaches the average of the next tier toward the suggestion, not just past the
     * midpoint. {@code belowPlayable}: a tier 4 to 6 card whose shrunk IWD is below its kind's tier-2 average.
     */
    public record Judged(Row row, double tierIwd, double shrunk, int suggestedTier, double z, boolean beyond,
                         boolean belowPlayable) {

        /** A tier 1 to 3 card that measures at another tier's level, with strong evidence. */
        public boolean flagged() {
            return row.card().tier() != suggestedTier && Math.abs(z) > FLAG_Z && beyond;
        }
    }

    /** The whole analysis. {@code spread}: by kind, the spread of true IWDs within a tier (tau) the shrinking used. */
    public record Analysis(List<Row> rows, List<TierAverage> tiers, List<Judged> judged, Map<Kind, Double> spread,
                           int games, int decided) {}

    /** Counts every card of {@code cards} over the decided duels of {@code games}. */
    public static List<Row> rows(Collection<Game> games, Map<Integer, Rated> cards) {
        Map<Integer, int[]> n = new HashMap<>();   // decks, drawn, drawnWins, notDrawn, notDrawnWins, played
        for (Game g : games) {
            if (g.winner() < 0) continue;
            for (int p = 0; p < 2; p++) {
                Side side = g.sides().get(p);
                boolean won = g.winner() == p;
                for (int code : side.deck()) {
                    if (!cards.containsKey(code)) continue;
                    int[] c = n.computeIfAbsent(code, k -> new int[6]);
                    c[0]++;
                    if (side.drawn().contains(code)) {
                        c[1]++;
                        if (won) c[2]++;
                        if (side.played().contains(code)) c[5]++;
                    } else {
                        c[3]++;
                        if (won) c[4]++;
                    }
                }
            }
        }
        List<Row> out = new ArrayList<>();
        for (Rated r : cards.values()) {
            int[] c = n.getOrDefault(r.code(), new int[6]);
            out.add(new Row(r, c[0], c[1], c[2], c[3], c[4], c[5]));
        }
        return out;
    }

    public static Analysis analyze(Collection<Game> games, Map<Integer, Rated> cards) {
        List<Row> rows = rows(games, cards);
        List<Row> measured = rows.stream().filter(Row::measured).toList();
        List<TierAverage> tiers = new ArrayList<>();
        Map<Kind, Map<Integer, TierAverage>> byKind = new EnumMap<>(Kind.class);
        Map<Kind, Double> spread = new EnumMap<>(Kind.class);
        for (Kind k : Kind.values()) {
            Map<Integer, List<Row>> byTier = new TreeMap<>();
            for (Row r : measured) if (r.card().kind() == k) byTier.computeIfAbsent(r.card().tier(), t -> new ArrayList<>()).add(r);
            Map<Integer, TierAverage> averages = new TreeMap<>();
            double between = 0;
            int betweenN = 0;
            for (var e : byTier.entrySet()) {
                TierAverage a = average(k, e.getKey(), e.getValue());
                averages.put(e.getKey(), a);
                tiers.add(a);
                // Method of moments: the variance of the cards' IWDs around their tier's, less what their noise explains.
                for (Row r : e.getValue()) {
                    between += Math.pow(r.iwd() - a.iwd(), 2) - r.se() * r.se();
                    betweenN++;
                }
            }
            byKind.put(k, averages);
            spread.put(k, Math.sqrt(Math.max(1e-6, betweenN == 0 ? 0 : between / betweenN)));
        }
        List<Judged> judged = new ArrayList<>();
        for (Row r : measured) {
            Map<Integer, TierAverage> averages = byKind.get(r.card().kind());
            TierAverage own = averages.get(r.card().tier());
            double tau2 = Math.pow(spread.get(r.card().kind()), 2), se2 = r.se() * r.se();
            double shrunk = own.iwd() + tau2 / (tau2 + se2) * (r.iwd() - own.iwd());
            int tier = r.card().tier();
            int suggested = tier > TOP_STRENGTH_TIER ? tier : nearest(averages, shrunk, tier);
            double z = (r.iwd() - own.iwd()) / Math.max(1e-9, r.se());
            TierAverage next = suggested > tier ? averages.get(tier + 1) : suggested < tier ? averages.get(tier - 1) : null;
            boolean beyond = next != null && (suggested > tier ? shrunk >= next.iwd() : shrunk <= next.iwd());
            TierAverage playable = averages.get(2);
            boolean belowPlayable = tier > TOP_STRENGTH_TIER && playable != null && shrunk < playable.iwd();
            judged.add(new Judged(r, own.iwd(), shrunk, suggested, z, beyond, belowPlayable));
        }
        judged.sort(Comparator.comparingDouble((Judged j) -> -Math.abs(j.z())));
        int decided = (int) games.stream().filter(g -> g.winner() >= 0).count();
        return new Analysis(rows, tiers, judged, spread, games.size(), decided);
    }

    private static TierAverage average(Kind k, int tier, List<Row> rows) {
        double weights = 0, sum = 0;
        for (Row r : rows) {
            double w = 1 / Math.max(1e-6, r.se() * r.se());
            weights += w;
            sum += w * r.iwd();
        }
        return new TierAverage(k, tier, rows.size(), sum / weights, Math.sqrt(1 / weights));
    }

    /**
     * The tier from 1 to 3 whose average is nearest {@code value}, among those with at least 5 measured cards (and the
     * card's own); a tie keeps the card's tier.
     */
    private static int nearest(Map<Integer, TierAverage> averages, double value, int own) {
        int best = own;
        double bestDistance = Math.abs(averages.get(own).iwd() - value);
        for (TierAverage a : averages.values()) {
            if (a.cards() < 5 || a.tier() > TOP_STRENGTH_TIER) continue;
            double d = Math.abs(a.iwd() - value);
            if (d < bestDistance) {
                best = a.tier();
                bestDistance = d;
            }
        }
        return best;
    }

    /** Every tier average of a kind, low tier first, as numbers (for checks that the tiers order the cards). */
    public static double[] tierLine(Analysis a, Kind k) {
        return a.tiers().stream().filter(t -> t.kind() == k).sorted(Comparator.comparingInt(TierAverage::tier))
                .mapToDouble(TierAverage::iwd).toArray();
    }

    static String percent(double v) {
        return String.format(java.util.Locale.ROOT, "%+.1f", v * 100);
    }

    static String describe(double[] line) {
        return Arrays.toString(line);
    }
}
