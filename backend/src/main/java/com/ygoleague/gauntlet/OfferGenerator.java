package com.ygoleague.gauntlet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Pure domain logic for a Gauntlet draft (YGO-43): which kind each offer is, and which cards it
 * holds. No Spring, no database: callers pass the format's candidate cards and the player's picks.
 *
 * <p>Everything is reproducible from the player's seed: the schedule from the seed alone, and each
 * offer from the seed and its pick number (plus the picks before it, since a card at its copy limit
 * can't be offered). Offers are still stored when made, so a later catalog change can't rewrite one.
 */
public final class OfferGenerator {

    private OfferGenerator() {}

    /**
     * The kind of each offer, in order: for a balanced Gauntlet, the proportions shuffled by the
     * seed; otherwise null for every pick (any Main Deck card).
     */
    public static List<CardKind> schedule(GauntletSettings settings, long seed) {
        List<CardKind> kinds = new ArrayList<>(settings.deckSize());
        if (!settings.balanced()) {
            for (int i = 0; i < settings.deckSize(); i++) kinds.add(null);
            return kinds;
        }
        GauntletSettings.Proportions p = settings.proportions();
        for (int i = 0; i < p.monsters(); i++) kinds.add(CardKind.MONSTER);
        for (int i = 0; i < p.spells(); i++) kinds.add(CardKind.SPELL);
        for (int i = 0; i < p.traps(); i++) kinds.add(CardKind.TRAP);
        Collections.shuffle(kinds, new java.util.Random(seed));
        return kinds;
    }

    /**
     * One offer: up to {@code size} different cards from {@code candidates}, skipping any the player
     * already holds as many copies of as allowed. Fewer than {@code size} only when the pool is that
     * small; empty when nothing can be offered.
     *
     * @param candidates card ids that can be offered for this pick (one kind, or all Main Deck)
     * @param maxCopies  per-card copy limit from the ban list; cards not in it allow {@code defaultMax}
     * @param picked     copies the player already holds, by card id
     */
    public static List<Long> offer(long seed, int pickNumber, int size, List<Long> candidates,
                                   Map<Long, Integer> maxCopies, int defaultMax, Map<Long, Integer> picked) {
        return offer(seed, pickNumber, size, candidates, maxCopies, defaultMax, picked, Synergy.NONE);
    }

    /**
     * Card synergy for one offer (see {@link SynergyIndex}): follow-ups owed, oldest first, and the
     * cards made {@code weight} times as likely. At most one card per offer comes from synergy: the
     * first follow-up that fits, or else one weighted draw; the rest are drawn as usual.
     */
    public record Synergy(List<Long> due, Set<Long> boosted, int weight) {
        public static final Synergy NONE = new Synergy(List.of(), Set.of(), 1);
    }

    public static List<Long> offer(long seed, int pickNumber, int size, List<Long> candidates,
                                   Map<Long, Integer> maxCopies, int defaultMax, Map<Long, Integer> picked, Synergy synergy) {
        SplittableRandom rng = new SplittableRandom(mix(seed, pickNumber));
        Set<Long> chosen = new LinkedHashSet<>();
        Set<Long> pool = new java.util.HashSet<>(candidates);
        for (Long id : synergy.due()) {
            if (pool.contains(id) && allowed(id, maxCopies, defaultMax, picked)) {
                chosen.add(id);
                break;
            }
        }
        boolean weighted = synergy.weight() > 1 && !synergy.boosted().isEmpty();
        if (!chosen.isEmpty() || weighted) {
            // Every slot is a weighted draw (boosted cards count `weight` times, so a rare boosted card
            // is about that many times as likely to appear) until one boosted card or a follow-up is in;
            // then the rest come only from cards synergy didn't single out.
            List<Long> boosted = new ArrayList<>(), others = new ArrayList<>();
            for (Long id : candidates) {
                if (chosen.contains(id) || !allowed(id, maxCopies, defaultMax, picked)) continue;
                (synergy.boosted().contains(id) ? boosted : others).add(id);
            }
            boolean capped = !chosen.isEmpty();
            while (chosen.size() < size && !(others.isEmpty() && boosted.isEmpty())) {
                // Capped, boosted cards only fill in once nothing else is left (a tiny pool).
                double wb = capped && !others.isEmpty() ? 0 : (double) Math.max(1, synergy.weight()) * boosted.size();
                if (rng.nextDouble() * (wb + others.size()) < wb) {
                    chosen.add(boosted.remove(rng.nextInt(boosted.size())));
                    capped = true;
                } else {
                    chosen.add(others.remove(rng.nextInt(others.size())));
                }
            }
            return List.copyOf(chosen);
        }
        // Random draws first: the pool is thousands of cards and few are at their limit, so this
        // almost always finishes quickly. Fall back to an exact pass if draws keep missing.
        int attempts = size * 20;
        while (chosen.size() < size && attempts-- > 0 && !candidates.isEmpty()) {
            Long id = candidates.get(rng.nextInt(candidates.size()));
            if (allowed(id, maxCopies, defaultMax, picked)) chosen.add(id);
        }
        if (chosen.size() < size) {
            List<Long> rest = new ArrayList<>();
            for (Long id : candidates) {
                if (!chosen.contains(id) && allowed(id, maxCopies, defaultMax, picked)) rest.add(id);
            }
            while (chosen.size() < size && !rest.isEmpty()) {
                chosen.add(rest.remove(rng.nextInt(rest.size())));
            }
        }
        return List.copyOf(chosen);
    }

    private static boolean allowed(Long id, Map<Long, Integer> maxCopies, int defaultMax, Map<Long, Integer> picked) {
        return picked.getOrDefault(id, 0) < maxCopies.getOrDefault(id, defaultMax);
    }

    /** A well-spread seed for one pick, so neighbouring picks don't get related offers. */
    static long mix(long seed, int pickNumber) {
        long z = seed + 0x9E3779B97F4A7C15L * (pickNumber + 1);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
