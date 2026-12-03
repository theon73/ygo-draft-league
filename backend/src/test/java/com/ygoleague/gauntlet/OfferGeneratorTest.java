package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class OfferGeneratorTest {

    static final List<Long> POOL = LongStream.rangeClosed(1, 500).boxed().toList();

    @Test
    void aBalancedScheduleHasTheProportionsInASeededOrder() {
        GauntletSettings s = GauntletSettings.defaults();
        List<CardKind> kinds = OfferGenerator.schedule(s, 42);
        Map<CardKind, Long> counts = kinds.stream().collect(Collectors.groupingBy(k -> k, Collectors.counting()));
        assertEquals(40, kinds.size());
        assertEquals(Map.of(CardKind.MONSTER, 22L, CardKind.SPELL, 10L, CardKind.TRAP, 8L), counts);
        assertEquals(kinds, OfferGenerator.schedule(s, 42), "same seed, same schedule");
        assertNotEquals(kinds, OfferGenerator.schedule(s, 43), "another seed shuffles differently");
    }

    @Test
    void aPackageTakesTheFirstPicksAndTheRestOfTheProportionsFollow() {
        GauntletSettings s = GauntletSettings.defaults();
        var pkg = List.of(CardKind.MONSTER, CardKind.MONSTER, CardKind.SPELL, CardKind.TRAP, CardKind.TRAP);
        List<CardKind> kinds = OfferGenerator.schedule(s, 42, pkg);
        assertEquals(40, kinds.size());
        assertEquals(pkg, kinds.subList(0, 5));
        Map<CardKind, Long> counts = kinds.stream().collect(Collectors.groupingBy(k -> k, Collectors.counting()));
        assertEquals(Map.of(CardKind.MONSTER, 22L, CardKind.SPELL, 10L, CardKind.TRAP, 8L), counts, "the whole deck still fits");
        assertEquals(OfferGenerator.schedule(s, 42), OfferGenerator.schedule(s, 42, List.of()), "no package: unchanged");
        GauntletSettings small = new GauntletSettings(20, null, null, null, null, null);   // 11 / 5 / 4
        assertTrue(OfferGenerator.fits(small, List.of(CardKind.TRAP, CardKind.TRAP, CardKind.TRAP, CardKind.TRAP, CardKind.SPELL)));
        assertFalse(OfferGenerator.fits(small, List.of(CardKind.TRAP, CardKind.TRAP, CardKind.TRAP, CardKind.TRAP, CardKind.TRAP)));
    }

    @Test
    void anEntirelyRandomScheduleHasNoKinds() {
        GauntletSettings s = new GauntletSettings(40, null, false, null, null, null);
        List<CardKind> kinds = OfferGenerator.schedule(s, 42);
        assertEquals(40, kinds.size());
        assertTrue(kinds.stream().allMatch(k -> k == null));
    }

    @Test
    void anOfferIsDistinctCardsFromThePoolAndReproducible() {
        List<Long> offer = OfferGenerator.offer(7, 1, 3, POOL, Map.of(), 3, Map.of());
        assertEquals(3, offer.size());
        assertEquals(3, new HashSet<>(offer).size());
        assertTrue(POOL.containsAll(offer));
        assertEquals(offer, OfferGenerator.offer(7, 1, 3, POOL, Map.of(), 3, Map.of()), "same seed and pick");
        assertNotEquals(offer, OfferGenerator.offer(7, 2, 3, POOL, Map.of(), 3, Map.of()), "next pick differs");
    }

    @Test
    void cardsAtTheirCopyLimitAreNotOffered() {
        // A pool of five: one forbidden (0), one limited and already picked, one at the default 3.
        List<Long> pool = List.of(1L, 2L, 3L, 4L, 5L);
        Map<Long, Integer> max = Map.of(1L, 0, 2L, 1);
        Map<Long, Integer> picked = Map.of(2L, 1, 3L, 3);
        for (int pick = 1; pick <= 50; pick++) {
            List<Long> offer = OfferGenerator.offer(99, pick, 3, pool, max, 3, picked);
            assertEquals(List.of(4L, 5L), offer.stream().sorted().toList(), "only 4 and 5 are left");
        }
    }

    @Test
    void duplicatesCanBeOfferedAgainUpToTheLimit() {
        List<Long> pool = List.of(1L, 2L, 3L);
        Map<Long, Integer> picked = new HashMap<>(Map.of(1L, 2));
        assertTrue(OfferGenerator.offer(5, 3, 3, pool, Map.of(), 3, picked).contains(1L), "2 of 3 copies held");
        picked.put(1L, 3);
        assertEquals(List.of(2L, 3L), OfferGenerator.offer(5, 4, 3, pool, Map.of(), 3, picked).stream().sorted().toList());
    }

    @Test
    void anExhaustedPoolGivesAnEmptyOffer() {
        assertEquals(List.of(), OfferGenerator.offer(1, 1, 3, List.of(1L), Map.of(), 3, Map.of(1L, 3)));
        assertEquals(List.of(), OfferGenerator.offer(1, 1, 3, List.of(), Map.of(), 3, Map.of()));
    }

    @Test
    void offersSpreadAcrossThePool() {
        // Over many picks every card should come up; a biased draw would starve some.
        var seen = new HashSet<Long>();
        for (int pick = 1; pick <= 2000; pick++) seen.addAll(OfferGenerator.offer(11, pick, 3, POOL, Map.of(), 3, Map.of()));
        assertEquals(POOL.size(), seen.size());
    }

    @Test
    void cardKindsComeFromTheFrameType() {
        assertEquals(CardKind.MONSTER, CardKind.ofFrame("effect"));
        assertEquals(CardKind.MONSTER, CardKind.ofFrame("ritual_pendulum"));
        assertEquals(CardKind.SPELL, CardKind.ofFrame("spell"));
        assertEquals(CardKind.TRAP, CardKind.ofFrame("trap"));
        assertEquals(null, CardKind.ofFrame("fusion"));
        assertEquals(null, CardKind.ofFrame("token"));
        assertEquals(null, CardKind.ofFrame("skill"));
    }

    // ---- Bundles (YGO-47) -----------------------------------------------------------------------

    static final CardKind M = CardKind.MONSTER, S = CardKind.SPELL, T = CardKind.TRAP;

    static OfferGenerator.Step pick(CardKind k) { return new OfferGenerator.Step(k, false); }

    static OfferGenerator.Step part(CardKind k) { return new OfferGenerator.Step(k, true); }

    @Test
    void withoutBundlesTheKindsLeftAreTheRestOfTheSchedule() {
        List<CardKind> schedule = OfferGenerator.schedule(GauntletSettings.defaults(), 42);
        List<OfferGenerator.Step> steps = schedule.subList(0, 7).stream().map(OfferGeneratorTest::pick).toList();
        assertEquals(schedule.subList(7, 40), OfferGenerator.remaining(schedule, steps));
    }

    @Test
    void aBundlesExtraCardsTakeTheNextSlotsOfTheirKind() {
        List<CardKind> schedule = List.of(S, T, M, T, M, S);
        // Pick 1 (a spell offer) was a bundle of a Ritual Spell and its monster: the monster takes the first monster slot left.
        assertEquals(List.of(T, T, M, S), OfferGenerator.remaining(schedule, List.of(pick(S), part(M))));
        // In an entirely random Gauntlet the extra cards simply take the next slots.
        List<CardKind> random = java.util.Collections.nCopies(6, (CardKind) null);
        assertEquals(3, OfferGenerator.remaining(random, List.of(pick(null), part(M), part(M))).size());
    }

    @Test
    void aBundleFitsOnlyWhenItsKindsAreStillToCome() {
        assertTrue(OfferGenerator.bundleFits(List.of(S, T, M), List.of(M, S)), "a spell offer, a monster still to come");
        assertFalse(OfferGenerator.bundleFits(List.of(S, T, T), List.of(M, S)), "no monster slot left");
        assertFalse(OfferGenerator.bundleFits(List.of(T, M, S), List.of(M, S)), "a trap offer can't hold it");
        assertTrue(OfferGenerator.bundleFits(List.of(M, M, M), List.of(M, M, M)), "three copies, three monster picks");
        assertFalse(OfferGenerator.bundleFits(List.of(M, M), List.of(M, M, M)), "never when too few picks are left");
        assertFalse(OfferGenerator.bundleFits(List.of(M), List.of(M, S)), "not on the last pick");
        assertTrue(OfferGenerator.bundleFits(java.util.Arrays.asList(null, null), List.of(M, S)), "random: two picks are enough");
        assertFalse(OfferGenerator.bundleFits(java.util.Arrays.asList((CardKind) null), List.of(M, S)));
    }

    @Test
    void aboutOneInOddsOffersHoldABundleReproducibly() {
        int hits = 0;
        for (int pick = 1; pick <= 4000; pick++) {
            int i = OfferGenerator.bundleIndex(7, pick, 8, 5);
            assertEquals(i, OfferGenerator.bundleIndex(7, pick, 8, 5), "same seed and pick, same answer");
            assertTrue(i >= -1 && i < 5);
            if (i >= 0) hits++;
        }
        assertTrue(hits > 400 && hits < 600, "about 1 in 8: " + hits);
        assertEquals(-1, OfferGenerator.bundleIndex(7, 1, 8, 0), "none fit");
    }

    @Test
    void theLeadCardIsTheOneOfTheOffersKind() {
        assertEquals(1, OfferGenerator.leadCard(List.of(M, S), S));
        assertEquals(0, OfferGenerator.leadCard(List.of(M, S), null));
    }
    // ---- power-tier offers (YGO-49) ----

    @Test
    void tiersFallIntoFourGroups() {
        assertEquals(OfferGenerator.FILLER, OfferGenerator.group(1));
        assertEquals(OfferGenerator.PLAYABLE, OfferGenerator.group(2));
        assertEquals(OfferGenerator.STRONG, OfferGenerator.group(3));
        for (int t = 4; t <= 6; t++) assertEquals(OfferGenerator.PREMIUM, OfferGenerator.group(t));
        assertEquals(OfferGenerator.PLAYABLE, OfferGenerator.group(null), "unrated counts as playable");
    }

    @Test
    void premiumIsDueAtEveryTenthPick() {
        List<OfferGenerator.Step> steps = new java.util.ArrayList<>();
        List<Integer> due = new java.util.ArrayList<>();
        for (int pick = 1; pick <= 40; pick++) {
            if (OfferGenerator.premiumDue(10, null, steps, pick)) due.add(pick);
            steps.add(new OfferGenerator.Step(CardKind.MONSTER, false));
        }
        assertEquals(List.of(10, 20, 30, 40), due, "no limit, as mixes stored before YGO-58 read");
        assertFalse(OfferGenerator.premiumDue(0, null, List.of(), 10), "0: never");
    }

    @Test
    void threeGuaranteedTopOffersComeAtPicks10_20And30() {
        List<OfferGenerator.Step> steps = new java.util.ArrayList<>();
        List<Integer> due = new java.util.ArrayList<>();
        for (int pick = 1; pick <= 40; pick++) {
            if (OfferGenerator.premiumDue(10, 3, steps, pick)) due.add(pick);
            steps.add(new OfferGenerator.Step(CardKind.MONSTER, false));
        }
        assertEquals(List.of(10, 20, 30), due);
    }

    @Test
    void aBundleTakenAcrossPick30StillGetsTheThirdButNotAFourth() {
        // Offers to 28, then a 4-card bundle at 29 takes 29-32: the offer at 33 is the third guaranteed one.
        List<OfferGenerator.Step> steps = new java.util.ArrayList<>();
        for (int i = 0; i < 29; i++) steps.add(new OfferGenerator.Step(CardKind.MONSTER, false));
        for (int i = 0; i < 3; i++) steps.add(new OfferGenerator.Step(CardKind.SPELL, true));
        assertTrue(OfferGenerator.premiumDue(10, 3, steps, 33));
        // Pick 40 would be a fourth, so it isn't one.
        List<OfferGenerator.Step> late = new java.util.ArrayList<>();
        for (int i = 0; i < 39; i++) late.add(new OfferGenerator.Step(CardKind.MONSTER, false));
        assertFalse(OfferGenerator.premiumDue(10, 3, late, 40));
    }

    @Test
    void aBundleTakenAcrossTheTenthPickMakesTheNextOfferPremium() {
        // Picks 1-8 as offers, then a 3-card bundle offered at pick 9 takes picks 9, 10 and 11.
        List<OfferGenerator.Step> steps = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) steps.add(new OfferGenerator.Step(CardKind.MONSTER, false));
        steps.add(new OfferGenerator.Step(CardKind.SPELL, true));
        steps.add(new OfferGenerator.Step(CardKind.TRAP, true));
        assertTrue(OfferGenerator.premiumDue(10, 3, steps, 12));
        steps.add(new OfferGenerator.Step(CardKind.MONSTER, false));
        assertFalse(OfferGenerator.premiumDue(10, 3, steps, 13));
    }

    @Test
    void groupsAreDrawnByTheirOdds() {
        int[] weights = {15, 45, 30, 10};
        int[] counts = new int[4];
        for (int pick = 1; pick <= 10_000; pick++) counts[OfferGenerator.chooseGroup(7, pick, weights, false)]++;
        for (int g = 0; g < 4; g++) assertEquals(weights[g] * 100, counts[g], 250, "group " + g + ": " + counts[g]);
        assertEquals(OfferGenerator.PREMIUM, OfferGenerator.chooseGroup(7, 1, new int[] {100, 0, 0, 0}, true), "due beats the odds");
        assertEquals(OfferGenerator.chooseGroup(7, 5, weights, false), OfferGenerator.chooseGroup(7, 5, weights, false), "reproducible");
    }

    @Test
    void anOfferComesFromItsGroupAndAShortGroupIsFilledFromBelow() {
        // Cards 1-100: 1-40 filler, 41-80 playable, 81-98 strong, 99-100 premium.
        Map<Long, Integer> tiers = new HashMap<>();
        for (long id = 1; id <= 100; id++) tiers.put(id, id <= 40 ? 1 : id <= 80 ? 2 : id <= 98 ? 3 : 5);
        List<Long> pool = LongStream.rangeClosed(1, 100).boxed().toList();

        List<Long> strong = OfferGenerator.groupCandidates(1, 1, OfferGenerator.STRONG, 3, pool, tiers, Map.of(), 3, Map.of());
        assertEquals(18, strong.size());
        assertTrue(strong.stream().allMatch(id -> tiers.get(id) == 3));

        List<Long> premium = OfferGenerator.groupCandidates(1, 1, OfferGenerator.PREMIUM, 3, pool, tiers, Map.of(), 3, Map.of());
        assertEquals(3, premium.size(), "both premium cards plus one to fill");
        assertTrue(premium.containsAll(List.of(99L, 100L)));
        assertEquals(3, tiers.get(premium.stream().filter(id -> id < 99).findFirst().orElseThrow()), "filled from the next group down");

        // A premium card at its copy limit isn't a candidate.
        List<Long> limited = OfferGenerator.groupCandidates(1, 1, OfferGenerator.PREMIUM, 3, pool, tiers, Map.of(99L, 1), 3, Map.of(99L, 1));
        assertFalse(limited.contains(99L));
        assertTrue(limited.contains(100L));
        List<Long> offer = OfferGenerator.offer(1, 1, 3, premium, Map.of(), 3, Map.of());
        assertEquals(new HashSet<>(premium), new HashSet<>(offer), "the offer is exactly the filled group");
    }

    @Test
    void aBundleDropsCopiesPastTheLimit() {
        // Toon World (1) x2 and a Toon (2); the player already has 2 Toon World, the limit is 3.
        List<Long> bundle = List.of(1L, 1L, 2L);
        assertEquals(List.of(0, 1, 2), OfferGenerator.trim(bundle, Map.of(), 3, Map.of()));
        assertEquals(List.of(0, 2), OfferGenerator.trim(bundle, Map.of(), 3, Map.of(1L, 2)), "one Toon World left to take");
        assertEquals(List.of(2), OfferGenerator.trim(bundle, Map.of(), 3, Map.of(1L, 3)), "only the Toon");
        assertEquals(List.of(), OfferGenerator.trim(bundle, Map.of(2L, 1), 3, Map.of(1L, 3, 2L, 1)), "nothing left");
        assertEquals(List.of(2), OfferGenerator.trim(bundle, Map.of(1L, 0), 3, Map.of()), "a Forbidden card never comes");
    }

    // ---- Premium tier odds (YGO-53; kept for Gauntlets that stored a split) ----

    @Test
    void premiumOffersShowMoreElitesThanPremiumsThanBrokenCards() {
        // 20 cards of each premium tier, so the odds alone decide: 50 / 35 / 15 by default.
        Map<Long, Integer> tiers = new HashMap<>();
        for (long id = 1; id <= 60; id++) tiers.put(id, 4 + (int) ((id - 1) / 20));
        List<Long> pool = LongStream.rangeClosed(1, 60).boxed().toList();
        int[] seen = new int[3];
        for (int pick = 1; pick <= 2000; pick++) {
            List<Long> offer = OfferGenerator.premiumOffer(7, pick, 3, pool, tiers, new int[] {50, 35, 15});
            assertEquals(3, offer.size());
            assertEquals(3, new HashSet<>(offer).size(), "never the same card twice");
            offer.forEach(id -> seen[tiers.get(id) - 4]++);
        }
        double total = seen[0] + seen[1] + seen[2];
        assertEquals(0.50, seen[0] / total, 0.03, "Elite");
        assertEquals(0.35, seen[1] / total, 0.03, "Premium");
        assertEquals(0.15, seen[2] / total, 0.03, "Broken");
        assertEquals(OfferGenerator.premiumOffer(7, 5, 3, pool, tiers, new int[] {50, 35, 15}),
                OfferGenerator.premiumOffer(7, 5, 3, pool, tiers, new int[] {50, 35, 15}), "reproducible");
    }

    @Test
    void aPremiumTierThatRunsOutPassesItsOddsOn() {
        // One Elite (Royal Decree), many Broken: the Elite can come once, the other slots go to the rest.
        Map<Long, Integer> tiers = Map.of(1L, 4, 2L, 5, 3L, 6, 4L, 6, 5L, 6);
        List<Long> pool = List.of(1L, 2L, 3L, 4L, 5L);
        for (int pick = 1; pick <= 200; pick++) {
            List<Long> offer = OfferGenerator.premiumOffer(3, pick, 3, pool, tiers, new int[] {100, 0, 0});
            assertEquals(3, offer.size(), "filled from the tiers left, even at 0%");
            assertTrue(offer.contains(1L), "the only Elite is always in at 100%");
        }
        assertEquals(List.of(), OfferGenerator.premiumOffer(3, 1, 3, List.of(), tiers, new int[] {50, 35, 15}));
    }

    @Test
    void premiumBundlesFollowTheSameOdds() {
        List<Integer> bundleTiers = List.of(4, 5, 6, 6, 6, 6);
        int[] seen = new int[3];
        for (int pick = 1; pick <= 3000; pick++) seen[bundleTiers.get(OfferGenerator.premiumPick(11, pick, bundleTiers, new int[] {50, 35, 15})) - 4]++;
        assertEquals(0.50, seen[0] / 3000.0, 0.03);
        assertEquals(0.15, seen[2] / 3000.0, 0.03, "four Broken bundles share the Broken odds");
        assertEquals(-1, OfferGenerator.premiumPick(11, 1, List.of(), new int[] {50, 35, 15}));
    }

    @Test
    void premiumSplitMustAddUp() {
        var split = GauntletSettings.TierMix.withSplit(15, 45, 30, 10, 10, 50, 35, 15);
        assertEquals(List.of(50, 35, 15), java.util.Arrays.stream(split.premiumShares()).boxed().toList());
        assertFalse(split.weighted());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> GauntletSettings.TierMix.withSplit(15, 45, 30, 10, 10, 50, 50, 10));
    }

    // ---- Per-card top weights (YGO-56) ----

    @Test
    void topOffersDrawEachCardByItsTiersWeightWhateverTheTierSizes() {
        // Like the monsters: many Elites, few Broken. With 6 / 3 / 2 a Broken card is a third as likely as an Elite one.
        Map<Long, Integer> tiers = new HashMap<>();
        for (long id = 1; id <= 80; id++) tiers.put(id, 4);
        for (long id = 81; id <= 100; id++) tiers.put(id, 5);
        for (long id = 101; id <= 106; id++) tiers.put(id, 6);
        List<Long> pool = LongStream.rangeClosed(1, 106).boxed().toList();
        int[] weights = GauntletSettings.TierMix.BALANCED.topWeights();
        int[] seen = new int[3];
        int draws = 30000;
        for (int pick = 1; pick <= draws; pick++) {
            List<Long> offer = OfferGenerator.weightedTopOffer(7, pick, 1, pool, tiers, weights);
            seen[tiers.get(offer.getFirst()) - 4]++;
        }
        double elite = seen[0] / 80.0, premium = seen[1] / 20.0, broken = seen[2] / 6.0;
        assertEquals(0.5, premium / elite, 0.06, "a Premium card is half as likely as an Elite one");
        assertEquals(1 / 3.0, broken / elite, 0.06, "a Broken card a third as likely");
        List<Long> three = OfferGenerator.weightedTopOffer(7, 5, 3, pool, tiers, weights);
        assertEquals(3, new HashSet<>(three).size(), "never the same card twice");
        assertEquals(three, OfferGenerator.weightedTopOffer(7, 5, 3, pool, tiers, weights), "reproducible");
    }

    @Test
    void weightZeroCardsOnlyFillAnOfferWhenNothingElseIsLeft() {
        Map<Long, Integer> tiers = Map.of(1L, 4, 2L, 6, 3L, 6, 4L, 6);
        List<Long> pool = List.of(1L, 2L, 3L, 4L);
        for (int pick = 1; pick <= 200; pick++) {
            List<Long> offer = OfferGenerator.weightedTopOffer(3, pick, 3, pool, tiers, new int[] {1, 1, 0});
            assertEquals(3, offer.size(), "filled from the weight-0 cards");
            assertEquals(1L, offer.getFirst(), "the only weighted card comes first");
        }
        assertEquals(List.of(), OfferGenerator.weightedTopOffer(3, 1, 3, List.of(), tiers, new int[] {6, 3, 2}));
    }

    @Test
    void topBundlesFollowTheSameWeights() {
        List<Integer> bundleTiers = List.of(4, 5, 6, 6, 6, 6);
        int[] seen = new int[6];
        for (int pick = 1; pick <= 6000; pick++) seen[OfferGenerator.weightedTopPick(11, pick, bundleTiers, new int[] {6, 3, 2})]++;
        // Weights 6, 3, 2, 2, 2, 2 out of 17.
        assertEquals(6 / 17.0, seen[0] / 6000.0, 0.03);
        assertEquals(2 / 17.0, seen[2] / 6000.0, 0.03, "each Broken bundle keeps its own weight");
        assertEquals(-1, OfferGenerator.weightedTopPick(11, 1, List.of(), new int[] {6, 3, 2}));
    }

    // ---- Guaranteed cards (YGO-63) ----------------------------------------------------------------

    @Test
    void aGuaranteedCardTakesAnotherUnlockedCardsPlaceElseTheLast() {
        assertEquals(List.of(1L, 99L, 3L), OfferGenerator.withGuaranteed(List.of(1L, 2L, 3L), 99L, java.util.Set.of(2L), 3),
                "replaces the unlocked card, so the offer still has at most one");
        assertEquals(List.of(1L, 2L, 99L), OfferGenerator.withGuaranteed(List.of(1L, 2L, 3L), 99L, java.util.Set.of(), 3), "else the last card");
        assertEquals(List.of(1L, 99L), OfferGenerator.withGuaranteed(List.of(1L), 99L, java.util.Set.of(), 2), "fills a short offer");
        assertEquals(List.of(1L, 99L, 3L), OfferGenerator.withGuaranteed(List.of(1L, 99L, 3L), 99L, java.util.Set.of(), 3), "already there");
        assertEquals(List.of(), OfferGenerator.withGuaranteed(List.of(), 99L, java.util.Set.of(), 0), "no room");
    }
}
