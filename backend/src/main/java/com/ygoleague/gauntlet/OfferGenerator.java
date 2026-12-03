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
        return schedule(settings, seed, List.of());
    }

    /**
     * The schedule after an opening package (YGO-44): the package's cards take the first picks, in
     * their own kinds, and the rest of the proportions are shuffled after them. For an entirely
     * random Gauntlet the picks after the package have no kind. Use {@link #fits} first: a package
     * with more of a kind than the proportions allow has no schedule.
     */
    public static List<CardKind> schedule(GauntletSettings settings, long seed, List<CardKind> packageKinds) {
        List<CardKind> kinds = new ArrayList<>(packageKinds);
        List<CardKind> rest = new ArrayList<>();
        if (!settings.balanced()) {
            for (int i = packageKinds.size(); i < settings.deckSize(); i++) rest.add(null);
        } else {
            GauntletSettings.Proportions p = settings.proportions();
            int[] left = {p.monsters(), p.spells(), p.traps()};
            for (CardKind k : packageKinds) left[k.ordinal()]--;
            if (left[0] < 0 || left[1] < 0 || left[2] < 0) throw new IllegalArgumentException("The package doesn't fit the proportions");
            for (int i = 0; i < left[0]; i++) rest.add(CardKind.MONSTER);
            for (int i = 0; i < left[1]; i++) rest.add(CardKind.SPELL);
            for (int i = 0; i < left[2]; i++) rest.add(CardKind.TRAP);
            Collections.shuffle(rest, new java.util.Random(seed));
        }
        kinds.addAll(rest);
        return kinds;
    }

    /** Whether a package's kinds fit within the proportions (always, for an entirely random Gauntlet). */
    public static boolean fits(GauntletSettings settings, List<CardKind> packageKinds) {
        if (packageKinds.size() > settings.deckSize()) return false;
        if (!settings.balanced()) return true;
        GauntletSettings.Proportions p = settings.proportions();
        int[] left = {p.monsters(), p.spells(), p.traps()};
        for (CardKind k : packageKinds) if (--left[k.ordinal()] < 0) return false;
        return true;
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

    // ---- Bundles (YGO-47) -----------------------------------------------------------------------

    /**
     * A pick so far, for working out the kinds still to come: its kind, and whether it's one of a
     * taken bundle's extra cards (the bundle's other cards beyond the one that filled the offer).
     */
    public record Step(CardKind kind, boolean bundlePart) {}

    /**
     * The kinds of the picks still to come, in order. Every offer uses the next entry of the
     * schedule; each extra card of a taken bundle uses the first entry of its own kind still to come
     * (any entry in an entirely random Gauntlet), so the deck still ends at the proportions. Without
     * bundles this is simply the schedule after the picks made.
     */
    public static List<CardKind> remaining(List<CardKind> schedule, List<Step> steps) {
        List<CardKind> left = new ArrayList<>(schedule);
        for (Step s : steps) {
            if (left.isEmpty()) break;
            if (s.bundlePart() && left.contains(s.kind())) left.remove(s.kind());
            else left.removeFirst();
        }
        return left;
    }

    /**
     * Whether a bundle fits the next offer: it must include a card of that offer's kind, and the
     * picks after it must still hold its other cards' kinds (just enough picks, in an entirely random
     * Gauntlet). So a bundle never turns up when too few picks are left.
     *
     * @param remaining   the kinds still to come, the next offer's first ({@link #remaining})
     * @param bundleKinds the bundle's cards' kinds
     */
    public static boolean bundleFits(List<CardKind> remaining, List<CardKind> bundleKinds) {
        if (remaining.isEmpty() || bundleKinds.isEmpty() || bundleKinds.size() > remaining.size()) return false;
        CardKind next = remaining.getFirst();
        if (next == null) return true;   // entirely random: any picks will do
        List<CardKind> extras = new ArrayList<>(bundleKinds);
        if (!extras.remove(next)) return false;
        List<CardKind> later = new ArrayList<>(remaining.subList(1, remaining.size()));
        for (CardKind k : extras) if (!later.remove(k)) return false;
        return true;
    }

    /**
     * Whether this offer holds a bundle, and which: about 1 in {@code odds} offers do, when any fit.
     * Reproducible from the seed and pick number, like the cards.
     *
     * @return the index of the bundle among {@code fitting} candidates, or -1 for none
     */
    public static int bundleIndex(long seed, int pickNumber, int odds, int fitting) {
        if (fitting <= 0 || odds < 1) return -1;
        SplittableRandom rng = new SplittableRandom(mix(seed ^ 0x5DEECE66DL, pickNumber));
        if (rng.nextInt(odds) != 0) return -1;
        return rng.nextInt(fitting);
    }

    /**
     * Which of a bundle's cards (by position) it can still offer: copies past a card's limit, counting
     * what the player holds, are dropped (Theo, 2026-11-30: with 3 Toon World already, a Toon World
     * bundle comes without it). Empty when none are left.
     *
     * @param cardIds   the bundle's cards in order, repeats for copies
     * @param maxCopies per-card copy limits; cards not in it allow {@code defaultMax}
     * @param picked    copies the player already holds, by card id
     */
    public static List<Integer> trim(List<Long> cardIds, Map<Long, Integer> maxCopies, int defaultMax, Map<Long, Integer> picked) {
        Map<Long, Integer> held = new java.util.HashMap<>(picked);
        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < cardIds.size(); i++) {
            Long id = cardIds.get(i);
            if (held.getOrDefault(id, 0) < maxCopies.getOrDefault(id, defaultMax)) {
                keep.add(i);
                held.merge(id, 1, Integer::sum);
            }
        }
        return keep;
    }

    /**
     * The bundle card that fills the offer itself: the first of the offer's kind (the first Main Deck
     * card, when offers have no kind). A null kind is an Extra Deck card, which never fills a pick.
     */
    public static int leadCard(List<CardKind> bundleKinds, CardKind offerKind) {
        int i = offerKind == null ? -1 : bundleKinds.indexOf(offerKind);
        if (i >= 0) return i;
        for (int j = 0; j < bundleKinds.size(); j++) if (bundleKinds.get(j) != null) return j;
        return 0;
    }

    /** The most Extra Deck cards a deck holds (the Fusion Deck limit of the era; Theo, 2026-11-30). */
    public static final int EXTRA_DECK_MAX = 15;

    // ---- Power-tier offers (YGO-49) -------------------------------------------------------------

    /** Tier groups for offers: filler (tier 1), playable (2), strong (3), premium (4 to 6). */
    public static final int FILLER = 0, PLAYABLE = 1, STRONG = 2, PREMIUM = 3;

    /** A card's tier group; an unrated card counts as playable. */
    public static int group(Integer tier) {
        if (tier == null) return PLAYABLE;
        return tier >= 4 ? PREMIUM : Math.max(FILLER, tier - 1);
    }

    /**
     * Whether this offer is a guaranteed premium one: it's the first offer to reach a multiple of
     * {@code every} (picks 10, 20, 30, 40 for every 10). An offer reaches the picks since the one
     * before it, so a bundle taken across pick 10 makes the next offer premium instead.
     *
     * At most {@code times} of them a draft (YGO-58): with every 10 and 3 times, picks 10, 20 and 30 (or the
     * offers just after them), not 40.
     *
     * @param times the most guaranteed offers a draft, null for no limit
     * @param steps the picks so far, in order ({@link #remaining}); bundle parts aren't offers
     */
    public static boolean premiumDue(int every, Integer times, List<Step> steps, int pickNumber) {
        if (every <= 0) return false;
        int previousOffer = 0;
        for (int i = 0; i < steps.size(); i++) if (!steps.get(i).bundlePart()) previousOffer = i + 1;
        int reached = pickNumber / every;
        return reached > previousOffer / every && (times == null || reached <= times);
    }

    /** The tier group for this offer: premium when due, otherwise drawn by the odds. Reproducible from the seed. */
    public static int chooseGroup(long seed, int pickNumber, int[] weights, boolean premiumDue) {
        if (premiumDue) return PREMIUM;
        int total = 0;
        for (int w : weights) total += w;
        if (total <= 0) return PLAYABLE;
        int r = new SplittableRandom(mix(seed ^ 0x2545F4914F6CDD1DL, pickNumber)).nextInt(total);
        for (int g = 0; g < weights.length; g++) {
            r -= weights[g];
            if (r < 0) return g;
        }
        return PLAYABLE;
    }

    /**
     * The candidates for an offer from one tier group: every card of the group that can still be
     * offered, when there are at least {@code size} of them. When the group runs short, all of its
     * cards plus enough from the next group down (then up) to fill the offer, so the group's cards
     * are always in it.
     *
     * @param tiers card tiers by card id; cards missing from it count as playable
     */
    public static List<Long> groupCandidates(long seed, int pickNumber, int group, int size, List<Long> candidates,
                                             Map<Long, Integer> tiers, Map<Long, Integer> maxCopies, int defaultMax,
                                             Map<Long, Integer> picked) {
        List<List<Long>> byGroup = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (Long id : candidates) {
            if (allowed(id, maxCopies, defaultMax, picked)) byGroup.get(group(tiers.get(id))).add(id);
        }
        if (byGroup.get(group).size() >= size) return byGroup.get(group);
        List<Integer> order = new ArrayList<>();
        for (int g = group; g >= FILLER; g--) order.add(g);
        for (int g = group + 1; g <= PREMIUM; g++) order.add(g);
        SplittableRandom rng = new SplittableRandom(mix(seed ^ 0x6A09E667F3BCC909L, pickNumber));
        List<Long> out = new ArrayList<>();
        for (int g : order) {
            List<Long> cards = new ArrayList<>(byGroup.get(g));
            while (out.size() < size && !cards.isEmpty()) out.add(cards.remove(rng.nextInt(cards.size())));
            if (out.size() >= size) break;
        }
        return out;
    }

    /**
     * A premium offer's cards (YGO-53): each card's tier is drawn by {@code shares} (tier 4, 5, 6, in
     * percent), then a card of that tier at random, so offers show more Elites than Broken cards (Theo,
     * 2026-11-30). A tier with no card left is skipped and the rest share its odds. Tiers above 6 count
     * as 6. Reproducible from the seed and pick number.
     *
     * @param candidates the premium group's cards that can still be offered
     * @param tiers      card tiers by card id
     */
    public static List<Long> premiumOffer(long seed, int pickNumber, int size, List<Long> candidates, Map<Long, Integer> tiers,
                                          int[] shares) {
        List<List<Long>> byTier = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (Long id : candidates) {
            Integer t = tiers.get(id);
            if (t != null && t >= 4) byTier.get(Math.min(t, 6) - 4).add(id);
        }
        SplittableRandom rng = new SplittableRandom(mix(seed ^ 0x3C6EF372FE94F82BL, pickNumber));
        List<Long> out = new ArrayList<>();
        while (out.size() < size) {
            int tier = drawTier(rng, shares, byTier.stream().map(List::size).toList());
            if (tier < 0) break;
            List<Long> cards = byTier.get(tier);
            out.add(cards.remove(rng.nextInt(cards.size())));
        }
        return List.copyOf(out);
    }

    /**
     * Which of several premium items (bundles) to offer, by the same tier odds: a tier by
     * {@code shares} among the tiers present, then an item of it at random. -1 when there are none.
     *
     * @param itemTiers each item's tier (4 to 6; higher counts as 6)
     */
    public static int premiumPick(long seed, int pickNumber, List<Integer> itemTiers, int[] shares) {
        List<List<Integer>> byTier = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (int i = 0; i < itemTiers.size(); i++) byTier.get(Math.clamp(itemTiers.get(i), 4, 6) - 4).add(i);
        SplittableRandom rng = new SplittableRandom(mix(seed ^ 0x510E527FADE682D1L, pickNumber));
        int tier = drawTier(rng, shares, byTier.stream().map(List::size).toList());
        if (tier < 0) return -1;
        List<Integer> items = byTier.get(tier);
        return items.get(rng.nextInt(items.size()));
    }

    /**
     * A top offer's cards by per-card weight (YGO-56): tiers 4 to 6 are one pool and each card is drawn
     * with its tier's weight ({@code weights}, tier 4 first), without repeats, so how often one card
     * comes doesn't depend on how many cards share its tier (Theo, 2026-12-01). When only weight-0 cards
     * are left they fill the offer evenly. Tiers above 6 count as 6. Reproducible from the seed.
     *
     * @param candidates the top group's cards that can still be offered
     */
    public static List<Long> weightedTopOffer(long seed, int pickNumber, int size, List<Long> candidates, Map<Long, Integer> tiers,
                                              int[] weights) {
        List<Long> left = new ArrayList<>();
        List<Integer> w = new ArrayList<>();
        for (Long id : candidates) {
            Integer t = tiers.get(id);
            if (t != null && t >= 4) {
                left.add(id);
                w.add(weights[Math.min(t, 6) - 4]);
            }
        }
        SplittableRandom rng = new SplittableRandom(mix(seed ^ 0x3C6EF372FE94F82BL, pickNumber));
        List<Long> out = new ArrayList<>();
        while (out.size() < size && !left.isEmpty()) {
            int i = drawWeighted(rng, w);
            out.add(left.remove(i));
            w.remove(i);
        }
        return List.copyOf(out);
    }

    /** Which of several top bundles to offer, each by its tier's weight (YGO-56), as {@link #weightedTopOffer}. -1 when there are none. */
    public static int weightedTopPick(long seed, int pickNumber, List<Integer> itemTiers, int[] weights) {
        if (itemTiers.isEmpty()) return -1;
        List<Integer> w = itemTiers.stream().map(t -> weights[Math.clamp(t, 4, 6) - 4]).toList();
        return drawWeighted(new SplittableRandom(mix(seed ^ 0x510E527FADE682D1L, pickNumber)), w);
    }

    /** An index drawn by weight; evenly when the weights are all 0. The list must not be empty. */
    private static int drawWeighted(SplittableRandom rng, List<Integer> weights) {
        int total = 0;
        for (int x : weights) total += x;
        if (total <= 0) return rng.nextInt(weights.size());
        int r = rng.nextInt(total);
        for (int i = 0; i < weights.size(); i++) {
            r -= weights.get(i);
            if (r < 0) return i;
        }
        return weights.size() - 1;
    }

    /** A tier index (0 for tier 4) drawn by {@code shares} among those with something left; any left if their shares are all 0; -1 if none. */
    private static int drawTier(SplittableRandom rng, int[] shares, List<Integer> left) {
        int total = 0;
        for (int i = 0; i < 3; i++) if (left.get(i) > 0) total += shares[i];
        if (total <= 0) {
            List<Integer> any = new ArrayList<>();
            for (int i = 0; i < 3; i++) if (left.get(i) > 0) any.add(i);
            return any.isEmpty() ? -1 : any.get(rng.nextInt(any.size()));
        }
        int r = rng.nextInt(total);
        for (int i = 0; i < 3; i++) {
            if (left.get(i) == 0) continue;
            r -= shares[i];
            if (r < 0) return i;
        }
        return -1;
    }

    // ---- Unlocked cards (YGO-54) ----------------------------------------------------------------

    /**
     * Draws an offer with at most one unlocked card in it (Theo, 2026-11-30), so a player who isn't
     * pivoting into an archetype isn't crowded out by its support. Draws from the whole pool; when more
     * than one unlocked card comes up, the first stays eligible, the others are taken out of the pool,
     * and the offer is drawn again (same seed), so the first unlocked card drawn keeps its usual odds.
     *
     * @param draw     makes an offer from a pool (the usual tier group, premium and synergy draws)
     * @param unlocked the pool's cards that are in it, or in a better tier, only because a rule was met
     */
    public static List<Long> capUnlocked(java.util.function.Function<List<Long>, List<Long>> draw, List<Long> pool, Set<Long> unlocked) {
        Set<Long> out = new java.util.HashSet<>();
        List<Long> available = pool;
        while (true) {
            List<Long> offer = draw.apply(available);
            List<Long> in = offer.stream().filter(unlocked::contains).toList();
            if (in.size() <= 1) return offer;
            out.addAll(in.subList(1, in.size()));
            available = pool.stream().filter(id -> !out.contains(id)).toList();
        }
    }

    /**
     * Puts a guaranteed card (YGO-63) into a drawn offer, whatever the offer's tier group: it takes the place of
     * another unlocked card if there is one (so the offer still has at most one), else of the last card, or fills a
     * short offer. Unchanged when it's already there or the offer has no room ({@code size} 0).
     */
    public static List<Long> withGuaranteed(List<Long> offer, long guaranteed, Set<Long> unlocked, int size) {
        if (offer.contains(guaranteed) || size <= 0) return offer;
        List<Long> out = new ArrayList<>(offer);
        if (out.size() < size) {
            out.add(guaranteed);
            return out;
        }
        int at = out.size() - 1;
        for (int i = out.size() - 1; i >= 0; i--) {
            if (unlocked.contains(out.get(i))) { at = i; break; }
        }
        out.set(at, guaranteed);
        return out;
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
