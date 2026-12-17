package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.gauntlet.PickRateModel.Offer;
import com.ygoleague.gauntlet.PickRateModel.Verdict;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PickRateModelTest {

    /** How strongly players really want each tier, for the simulated drafts: each tier twice the one below. */
    static final double[] TRUE = {0, 1, 2, 4, 8, 16, 32};

    /**
     * Simulated drafts: offers of three cards from a pool of ten cards a tier, each taken in proportion to how much
     * players want it. {@code feels} overrides that for some cards (a card rated one tier, picked like another).
     */
    static List<Offer> drafts(int offers, Map<String, Integer> rated, Map<String, Double> feels, long seed) {
        Random rng = new Random(seed);
        List<String> pool = new ArrayList<>(rated.keySet());
        List<Offer> out = new ArrayList<>();
        for (int n = 0; n < offers; n++) {
            List<Object> choices = new ArrayList<>();
            List<String> groups = new ArrayList<>();
            while (choices.size() < 3) {
                String c = pool.get(rng.nextInt(pool.size()));
                if (choices.contains(c)) continue;
                choices.add(c);
                groups.add(PickRateModel.tierKey(rated.get(c)));
            }
            double[] want = new double[3];
            double total = 0;
            for (int i = 0; i < 3; i++) {
                String c = (String) choices.get(i);
                want[i] = feels.getOrDefault(c, TRUE[rated.get(c)]);
                total += want[i];
            }
            double r = rng.nextDouble() * total;
            int taken = 0;
            while (r > want[taken]) r -= want[taken++];
            out.add(new Offer(choices, groups, taken));
        }
        return out;
    }

    static Map<String, Integer> pool() {
        Map<String, Integer> rated = new HashMap<>();
        for (int t = 1; t <= 6; t++) for (int i = 0; i < 10; i++) rated.put("t" + t + "-" + i, t);
        rated.put("sleeper", 2);   // rated Playable, wanted like an Elite
        rated.put("dud", 4);       // rated Elite, never wanted
        return rated;
    }

    @Test
    void fitsTheTiersStrengthsFromThePicks() {
        PickRateModel m = new PickRateModel(drafts(20_000, pool(), Map.of(), 1), 20);
        // Each tier wanted twice as much as the one below: the fitted ratios come out near 2.
        for (int t = 2; t <= 6; t++) {
            double ratio = m.strength("t" + t) / m.strength("t" + (t - 1));
            assertTrue(ratio > 1.6 && ratio < 2.5, "tier " + t + " over " + (t - 1) + ": " + ratio);
        }
    }

    @Test
    void flagsACardTakenFarMoreOrLessThanItsTier() {
        PickRateModel m = new PickRateModel(drafts(20_000, pool(), Map.of("sleeper", TRUE[4], "dud", 0.0), 2), 20);

        Verdict sleeper = m.of("sleeper");
        assertEquals("above", sleeper.flag());
        assertTrue(sleeper.share() > 2, "share " + sleeper.share());

        Verdict dud = m.of("dud");
        assertEquals("below", dud.flag());
        assertEquals(0, dud.share(), "never taken");
    }

    @Test
    void aCardPickedAsItsTierIsntFlagged() {
        PickRateModel m = new PickRateModel(drafts(20_000, pool(), Map.of(), 3), 20);
        int flagged = 0, judged = 0;
        for (int t = 1; t <= 6; t++) {
            for (int i = 0; i < 10; i++) {
                Verdict v = m.of("t" + t + "-" + i);
                assertNotNull(v);
                judged++;
                if (v.flag() != null) flagged++;
                assertTrue(v.share() > 0.6 && v.share() < 1.5, "t" + t + "-" + i + " share " + v.share());
            }
        }
        // Two standard deviations: about 1 card in 20 by chance alone.
        assertTrue(flagged <= judged / 8, flagged + " of " + judged + " flagged");
    }

    @Test
    void judgesACardByWhatItWasOfferedBeside() {
        // A Strong card always shown beside two Elites is rarely taken, but no less than a Strong card should be there.
        Random rng = new Random(4);
        List<Offer> offers = new ArrayList<>();
        for (int n = 0; n < 400; n++) {
            // "strong" beside two Elites (wanted 4, 8, 8); "beside" beside two Fillers (4, 1, 1).
            offers.add(new Offer(List.of("strong", "e1", "e2"), List.of("t3", "t4", "t4"), pick(rng, 4, 8, 8)));
            offers.add(new Offer(List.of("beside", "f1", "f2"), List.of("t3", "t1", "t1"), pick(rng, 4, 1, 1)));
        }
        PickRateModel m = new PickRateModel(offers, 20);
        Verdict strong = m.of("strong"), beside = m.of("beside");
        assertTrue(strong.expectedPickRate() < 0.3, "expected " + strong.expectedPickRate());
        assertTrue(beside.expectedPickRate() > 0.55, "expected " + beside.expectedPickRate());
        assertNull(strong.flag());
        assertNull(beside.flag());
    }

    @Test
    void offersOfOneTierCompareACardWithItsTierMates() {
        // As the offer generator makes them: three cards of one tier. "liked" is taken half the time, the rest a third.
        Random rng = new Random(5);
        List<Offer> offers = new ArrayList<>();
        for (int n = 0; n < 600; n++) {
            String other1 = "p" + rng.nextInt(20), other2 = "q" + rng.nextInt(20);
            offers.add(new Offer(List.of("liked", other1, other2), List.of("t2", "t2", "t2"), pick(rng, 2, 1, 1)));
            offers.add(new Offer(List.of("plain", other1, other2), List.of("t2", "t2", "t2"), pick(rng, 1, 1, 1)));
        }
        PickRateModel m = new PickRateModel(offers, 20);
        assertEquals(1 / 3.0, m.of("liked").expectedPickRate(), 1e-9);
        assertEquals("above", m.of("liked").flag());
        assertEquals(1.5, m.of("liked").share(), 0.2);
        assertNull(m.of("plain").flag());
    }

    @Test
    void waitsForTheSample() {
        List<Offer> offers = new ArrayList<>();
        for (int n = 0; n < 19; n++) offers.add(new Offer(List.of("a", "b"), List.of("t1", "t2"), 1));
        offers.add(new Offer(List.of("c", "b"), List.of("t1", "t2"), 0));
        PickRateModel m = new PickRateModel(offers, 20);
        assertNull(m.of("a"), "19 offers: not yet");
        assertNotNull(m.of("b"));
    }

    @Test
    void aBundleIsOneMoreChoiceButNeverJudged() {
        List<Offer> offers = new ArrayList<>();
        for (int n = 0; n < 30; n++) offers.add(new Offer(List.of("a", PickRateModel.BUNDLE), List.of("t2", PickRateModel.BUNDLE), n % 3 == 0 ? 0 : 1));
        PickRateModel m = new PickRateModel(offers, 20);
        assertNull(m.of(PickRateModel.BUNDLE));
        assertEquals(1 / 3.0, m.of("a").expectedPickRate(), 0.02);
    }

    private static int pick(Random rng, double... want) {
        double total = 0;
        for (double w : want) total += w;
        double r = rng.nextDouble() * total;
        int i = 0;
        while (r > want[i]) r -= want[i++];
        return i;
    }
}
