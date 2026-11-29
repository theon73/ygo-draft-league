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
}
