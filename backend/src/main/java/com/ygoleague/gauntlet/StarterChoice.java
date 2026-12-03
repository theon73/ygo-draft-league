package com.ygoleague.gauntlet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.Collectors;

/**
 * Which three starter bundles a player chooses between at the start of a Gauntlet (YGO-44, fair starters YGO-72).
 * Free of Spring: {@link GauntletService} hands it the starters that fit the Gauntlet, each with its tier.
 *
 * <p><b>Per player</b> (Gauntlets without {@code starterFairness}, and all of them before YGO-72): one starter at
 * random from the player's seed, then the closest in tier among different strategies. Each player's three are close
 * to each other, but two players can start at very different strengths.
 *
 * <p><b>Fair</b> (YGO-72, Theo 2026-12-03): the Gauntlet draws one tier group for everyone from its own seed, by fixed
 * odds ({@link GauntletSettings.StarterOdds}, standard {@link #FAIR_ODDS}, or the creator's own), so adding starters
 * doesn't shift them; tiers 5 and 6 are one group. Each player then gets
 * at least one starter of that group, and the rest from it, or the nearest groups when it lacks enough different
 * strategies (one either side first). Players get different starters, of about the same strength.
 *
 * <p>Either way an optional tier range ({@code starterTierMin} / {@code starterTierMax}) leaves out starters outside
 * it before anything is drawn.
 */
public final class StarterChoice {

    public static final int MIN_TIER = 1;
    public static final int MAX_TIER = 6;
    /** How many starters a player chooses between. */
    public static final int OFFERED = 3;
    /** The standard odds, in percent, of each tier group: 1, 2, 3, 4, and 5-6 (Theo, 2026-12-03). */
    static final int[] FAIR_ODDS = {5, 25, 40, 20, 10};

    /** A starter that fits the Gauntlet: its name, strategy (null for none) and tier (its rating, or its cards' average). */
    public record Starter(String name, String strategy, double tier) {
        int group() { return group(tier); }

        static int group(double tier) {
            long t = Math.max(MIN_TIER, Math.min(MAX_TIER, Math.round(tier)));
            return (int) Math.min(t, FAIR_ODDS.length);
        }
    }

    private StarterChoice() {}

    /** The starters inside the range (by tier rounded to a whole one); null bounds are open. */
    public static List<Starter> inRange(List<Starter> starters, Integer min, Integer max) {
        return starters.stream().filter(s -> {
            long t = Math.round(s.tier());
            return (min == null || t >= min) && (max == null || t <= max);
        }).toList();
    }

    /** Why a Gauntlet with these starters (already in its range) can't offer a full choice, or null when it can. */
    public static String problem(List<Starter> starters, Integer min, Integer max) {
        if (starters.size() >= OFFERED) return null;
        String range = min == null && max == null ? "" : " within " + rangeText(min, max);
        return "Only " + starters.size() + (starters.size() == 1 ? " starter fits" : " starters fit") + range
                + " for this card pool and deck; widen the starter tiers so there are at least " + OFFERED + ".";
    }

    /** Why a fair Gauntlet with these starters can't draw a tier (every group that has one is at 0%), or null when it can. */
    public static String oddsProblem(List<Starter> starters, int[] odds) {
        if (starters.isEmpty()) return null;
        boolean any = starters.stream().map(Starter::group).distinct().anyMatch(g -> odds[g - 1] > 0);
        return any ? null : "The starter tier odds are 0% for every tier that has a starter here; give one of them some odds.";
    }

    static String rangeText(Integer min, Integer max) {
        if (min != null && max != null) return min.equals(max) ? "tier " + min : "tiers " + min + " to " + max;
        return min != null ? "tier " + min + " and up" : "tier " + max + " and below";
    }

    /** {@link #anchorGroup(List, long, int[])} with the standard odds. */
    public static int anchorGroup(List<Starter> starters, long gauntletSeed) {
        return anchorGroup(starters, gauntletSeed, FAIR_ODDS);
    }

    /**
     * A fair Gauntlet's tier group (1 to 5, 5 being tiers 5-6), drawn from the Gauntlet's seed by {@code odds} among groups
     * that have a starter. {@link #oddsProblem} says beforehand when none of those has odds above 0.
     */
    public static int anchorGroup(List<Starter> starters, long gauntletSeed, int[] odds) {
        if (starters.isEmpty()) throw new IllegalArgumentException("No starters to choose a tier from");
        Set<Integer> present = starters.stream().map(Starter::group).collect(Collectors.toSet());
        int total = present.stream().mapToInt(g -> odds[g - 1]).sum();
        if (total == 0) throw new IllegalArgumentException("No starter tier with a starter has odds above 0");
        SplittableRandom rng = new SplittableRandom(OfferGenerator.mix(gauntletSeed, 1));
        int roll = rng.nextInt(total);
        for (int g = 1; g <= FAIR_ODDS.length; g++) {
            if (!present.contains(g)) continue;
            roll -= odds[g - 1];
            if (roll < 0) return g;
        }
        throw new IllegalStateException("unreachable");
    }

    /** A fair Gauntlet's three: one of {@code anchorGroup} first, then different strategies, nearest group first. */
    public static List<Starter> fair(List<Starter> starters, long playerSeed, int anchorGroup) {
        if (starters.isEmpty()) return List.of();
        SplittableRandom rng = new SplittableRandom(OfferGenerator.mix(playerSeed, 0));
        List<Starter> left = new ArrayList<>(starters);
        Comparator<Starter> byDistance = Comparator.comparingInt(s -> Math.abs(s.group() - anchorGroup));
        int nearest = left.stream().mapToInt(s -> Math.abs(s.group() - anchorGroup)).min().orElseThrow();
        List<Starter> level = left.stream().filter(s -> Math.abs(s.group() - anchorGroup) == nearest).toList();
        List<Starter> picked = new ArrayList<>(List.of(level.get(rng.nextInt(level.size()))));
        left.remove(picked.getFirst());
        while (picked.size() < OFFERED && !left.isEmpty()) {
            List<Starter> candidates = differentPlans(picked, left);
            int best = candidates.stream().mapToInt(s -> Math.abs(s.group() - anchorGroup)).min().orElseThrow();
            List<Starter> closest = candidates.stream().filter(s -> Math.abs(s.group() - anchorGroup) == best).sorted(byDistance).toList();
            Starter next = closest.get(rng.nextInt(closest.size()));
            picked.add(next);
            left.remove(next);
        }
        return picked;
    }

    /** Per player, as before YGO-72: one at random, then among different strategies one of the 3 closest in tier to it. */
    public static List<Starter> perPlayer(List<Starter> starters, long playerSeed) {
        if (starters.isEmpty()) return List.of();
        SplittableRandom rng = new SplittableRandom(OfferGenerator.mix(playerSeed, 0));
        List<Starter> left = new ArrayList<>(starters);
        List<Starter> picked = new ArrayList<>(List.of(left.remove(rng.nextInt(left.size()))));
        double anchor = picked.getFirst().tier();
        while (picked.size() < OFFERED && !left.isEmpty()) {
            // Among the 3 closest in tier, pick one at random, so offers vary.
            List<Starter> closest = differentPlans(picked, left).stream()
                    .sorted(Comparator.comparingDouble(s -> Math.abs(s.tier() - anchor))).limit(3).toList();
            Starter next = closest.get(rng.nextInt(closest.size()));
            picked.add(next);
            left.remove(next);
        }
        return picked;
    }

    /** The starters left whose strategy none picked has; "Other" isn't a plan, so two can come together (YGO-67). All left if none differ. */
    private static List<Starter> differentPlans(List<Starter> picked, List<Starter> left) {
        Set<String> strategies = picked.stream().map(Starter::strategy)
                .filter(s -> s != null && !s.equalsIgnoreCase(GauntletBundles.OTHER_STRATEGY)).collect(Collectors.toSet());
        List<Starter> candidates = left.stream().filter(s -> !strategies.contains(s.strategy())).toList();
        return candidates.isEmpty() ? left : candidates;
    }
}
