package com.ygoleague.gauntlet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cards whose pick rate disagrees with their tier (YGO-219), free of Spring: input to re-rating.
 *
 * <p>A card's raw pick rate depends on what it was offered beside: a Strong card next to two Fillers is taken more
 * often than next to a Broken one. So the expectation is worked out offer by offer. Each tier (and a bundle, as one more
 * choice) gets a strength, fitted from every answered offer so that a choice is taken in proportion to its strength
 * among the choices shown (the Bradley-Terry / Plackett-Luce first-choice model, fitted with Hunter's MM steps). A
 * card's expected picks are the sum, over its offers, of its tier's share of that offer; its pick rate is compared with
 * that.
 *
 * <ul>
 *   <li><b>Share:</b> its picks over its expected picks (2.0: taken twice as often as its tier would be there).
 *   <li><b>Flag:</b> once it has {@value StatsTally#MIN_OFFERS} offers, a card taken more or fewer times than expected
 *       by {@value #Z} standard deviations or more ({@code above} or {@code below} its tier).
 * </ul>
 * Tiers are the ones each card had when offered (stored with the offer), so a re-rated card is judged by what players
 * saw.
 *
 * <p>Most offers show one tier ({@link OfferGenerator} draws an offer from one tier group), so in practice a card is
 * measured against its tier-mates: the picks say a card is wanted more or less than the others of its tier, not which
 * other tier it belongs in. The few mixed offers (a guaranteed card, a bundle beside cards) are weighed by the fitted
 * strengths.
 */
public final class PickRateModel {

    /** Standard deviations off its expected picks for a card to be flagged. */
    public static final double Z = 2.0;
    /** The key a bundle option is fitted under. */
    public static final String BUNDLE = "bundle";
    /** The key an unrated card is fitted under. */
    public static final String UNRATED = "unrated";

    private static final int ITERATIONS = 200;
    private static final double FLOOR = 1e-6;

    /**
     * One answered offer: each choice's key (a card id, or anything unique for a bundle), its tier key
     * ({@link #tierKey}, {@link #BUNDLE}), and the index taken.
     */
    public record Offer(List<Object> choices, List<String> groups, int taken) {}

    /**
     * A card's verdict.
     *
     * @param expectedPickRate the pick rate its tier would have had in its offers
     * @param share            its picks over its expected picks
     * @param flag             {@code above} or {@code below} its tier when far off, else null
     */
    public record Verdict(double expectedPickRate, double share, String flag) {}

    public static String tierKey(Integer tier) {
        return tier == null ? UNRATED : "t" + tier;
    }

    private final Map<String, Double> strength;
    private final Map<Object, Verdict> verdicts = new HashMap<>();

    /** Fits the strengths from {@code offers} and judges every card offered {@code minOffers} times or more. */
    public PickRateModel(List<Offer> offers, int minOffers) {
        strength = fit(offers);
        Map<Object, double[]> byCard = new HashMap<>();   // offered, picked, expected, variance
        for (Offer o : offers) {
            double total = 0;
            for (String g : o.groups()) total += strength.get(g);
            for (int i = 0; i < o.choices().size(); i++) {
                if (BUNDLE.equals(o.groups().get(i))) continue;
                double own = strength.get(o.groups().get(i));
                double p = own / total;
                double[] t = byCard.computeIfAbsent(o.choices().get(i), k -> new double[4]);
                t[0]++;
                if (i == o.taken()) t[1]++;
                t[2] += p;
                t[3] += p * (1 - p);
            }
        }
        byCard.forEach((card, t) -> {
            if (t[0] < minOffers) return;
            double sd = Math.sqrt(t[3]);
            double z = sd == 0 ? 0 : (t[1] - t[2]) / sd;
            String flag = z >= Z ? "above" : z <= -Z ? "below" : null;
            verdicts.put(card, new Verdict(t[2] / t[0], t[2] == 0 ? 0 : t[1] / t[2], flag));
        });
    }

    /** The verdict for a card (by the key its offers used), or null below the sample. */
    public Verdict of(Object card) {
        return verdicts.get(card);
    }

    /** The fitted strength of a tier key (tests, and to explain). */
    double strength(String group) {
        return strength.getOrDefault(group, 0.0);
    }

    /**
     * Each group's strength: Hunter's MM update for the first-choice model, {@code w_g = picks_g / Σ_offers (n_g / W)},
     * with {@code n_g} the group's choices in the offer and {@code W} the offer's total strength. A group never taken
     * gets a floor, so it stays comparable. Scaled so the strengths sum to the number of groups.
     */
    static Map<String, Double> fit(List<Offer> offers) {
        Map<String, Double> w = new HashMap<>();
        Map<String, Integer> wins = new HashMap<>();
        for (Offer o : offers) {
            for (String g : o.groups()) w.put(g, 1.0);
            wins.merge(o.groups().get(o.taken()), 1, Integer::sum);
        }
        for (int it = 0; it < ITERATIONS; it++) {
            Map<String, Double> denominator = new HashMap<>();
            for (Offer o : offers) {
                double total = 0;
                for (String g : o.groups()) total += w.get(g);
                for (String g : o.groups()) denominator.merge(g, 1 / total, Double::sum);
            }
            Map<String, Double> next = new HashMap<>();
            for (String g : w.keySet()) next.put(g, Math.max(FLOOR, wins.getOrDefault(g, 0) / denominator.get(g)));
            double sum = next.values().stream().mapToDouble(Double::doubleValue).sum();
            next.replaceAll((g, v) -> v * next.size() / sum);
            w.putAll(next);
        }
        return w;
    }
}
