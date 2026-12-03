package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.gauntlet.StarterChoice.Starter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Fair starters and the starter tier range (YGO-72). */
class StarterChoiceTest {

    /** Shaped like the March 2008 starters: few at the ends, many in the middle, a few strategies repeated. */
    static final List<Starter> POOL = List.of(
            new Starter("Messages", "Alternate win", 1), new Starter("Reverse Burn", "Burn", 1),
            new Starter("Destiny", "Archetype", 2), new Starter("Toons", "Archetype", 2), new Starter("Coin", "Gimmick", 2),
            new Starter("Flips", "Flip", 2), new Starter("Fodder", "Other", 2),
            new Starter("Harpies", "Archetype", 3), new Starter("Volcanic", "Burn", 3), new Starter("Dark Magician", "Named support", 3),
            new Starter("Insects", "Type support", 3), new Starter("Sphinx", "Flip", 3),
            new Starter("Samurai", "Archetype", 4), new Starter("Umi", "Named support", 4), new Starter("Zombies", "Type support", 4),
            new Starter("Exodia", "Alternate win", 5), new Starter("Relinquished", "Ritual", 5), new Starter("Shinato", "Ritual", 5),
            new Starter("Monarchs", "Archetype", 6));

    @Test
    void tiersFiveAndSixAreOneGroup() {
        assertEquals(5, Starter.group(5));
        assertEquals(5, Starter.group(6));
        assertEquals(3, Starter.group(2.6), "an unrated starter's average rounds");
        assertEquals(1, Starter.group(0.2));
    }

    @Test
    void theSharedTierFollowsTheFixedOddsNotHowManyStartersEachTierHas() {
        Map<Integer, Integer> counts = new HashMap<>();
        int n = 20_000;
        for (long seed = 0; seed < n; seed++) counts.merge(StarterChoice.anchorGroup(POOL, seed), 1, Integer::sum);
        int[] odds = StarterChoice.FAIR_ODDS;
        for (int g = 1; g <= 5; g++) {
            double share = counts.getOrDefault(g, 0) * 100.0 / n;
            assertEquals(odds[g - 1], share, 1.5, "group " + g);
        }
        // Adding starters to one tier doesn't change the odds: a pool with one starter per group draws the same.
        List<Starter> thin = List.of(new Starter("a", "A", 1), new Starter("b", "B", 2), new Starter("c", "C", 3),
                new Starter("d", "D", 4), new Starter("e", "E", 6));
        for (long seed = 0; seed < 200; seed++) assertEquals(StarterChoice.anchorGroup(POOL, seed), StarterChoice.anchorGroup(thin, seed));
    }

    @Test
    void aGauntletCanSetItsOwnOdds() {
        int[] onlyTwoAndFour = {0, 50, 0, 50, 0};
        Map<Integer, Integer> counts = new HashMap<>();
        for (long seed = 0; seed < 4000; seed++) counts.merge(StarterChoice.anchorGroup(POOL, seed, onlyTwoAndFour), 1, Integer::sum);
        assertEquals(java.util.Set.of(2, 4), counts.keySet());
        assertEquals(50, counts.get(2) * 100.0 / 4000, 3);
        assertNull(StarterChoice.oddsProblem(POOL, onlyTwoAndFour));
        // A range of tier 3 only, with tier 3 at 0%: nothing to draw, so it's refused before the Gauntlet is created.
        assertEquals("The starter tier odds are 0% for every tier that has a starter here; give one of them some odds.",
                StarterChoice.oddsProblem(StarterChoice.inRange(POOL, 3, 3), onlyTwoAndFour));
    }

    @Test
    void groupsWithNoStarterAreLeftOutOfTheDraw() {
        List<Starter> mid = StarterChoice.inRange(POOL, 2, 4);
        for (long seed = 0; seed < 500; seed++) {
            int g = StarterChoice.anchorGroup(mid, seed);
            assertTrue(g >= 2 && g <= 4, "drawn " + g);
        }
    }

    @Test
    void everyPlayerGetsOneAtTheSharedTierAndTheRestNearItWithDifferentPlans() {
        for (int anchor = 1; anchor <= 5; anchor++) {
            for (long player = 0; player < 300; player++) {
                List<Starter> three = StarterChoice.fair(POOL, player, anchor);
                assertEquals(3, three.size());
                assertEquals(anchor, three.getFirst().group(), "the first is at the shared tier");
                long plans = three.stream().map(Starter::strategy).distinct().count();
                assertEquals(3, plans, three.toString());
                for (Starter s : three) {
                    // Only a group without enough different plans reaches further than one either side.
                    assertTrue(Math.abs(s.group() - anchor) <= 1, "anchor " + anchor + ": " + three);
                }
            }
        }
    }

    @Test
    void aWellStockedTierKeepsAllThreeAtLevel() {
        // Tier 3 has five starters with five plans: everyone's three are tier 3.
        for (long player = 0; player < 300; player++) {
            assertTrue(StarterChoice.fair(POOL, player, 3).stream().allMatch(s -> s.group() == 3));
        }
    }

    @Test
    void playersGetDifferentStartersOfTheSameStrength() {
        List<List<String>> seen = new ArrayList<>();
        for (long player = 0; player < 20; player++) seen.add(StarterChoice.fair(POOL, player, 3).stream().map(Starter::name).sorted().toList());
        assertTrue(seen.stream().distinct().count() > 1, "not everyone gets the same three");
    }

    @Test
    void perPlayerStartersAreAsBefore() {
        // The pre-YGO-72 rule: one at random, then one of the 3 closest in tier among different plans.
        for (long player = 0; player < 300; player++) {
            List<Starter> three = StarterChoice.perPlayer(POOL, player);
            assertEquals(3, three.size());
            assertEquals(3, three.stream().map(Starter::strategy).distinct().count());
        }
        Map<Integer, Long> firstGroups = new HashMap<>();
        for (long player = 0; player < 2000; player++) firstGroups.merge(StarterChoice.perPlayer(POOL, player).getFirst().group(), 1L, Long::sum);
        assertEquals(5, firstGroups.size(), "per player, the first can be of any tier");
    }

    @Test
    void theRangeLeavesOutStartersOutsideIt() {
        assertEquals(java.util.Set.of("Samurai", "Umi", "Zombies", "Exodia", "Relinquished", "Shinato", "Monarchs"),
                StarterChoice.inRange(POOL, 4, null).stream().map(Starter::name).collect(Collectors.toSet()));
        assertEquals(2, StarterChoice.inRange(POOL, null, 1).size());
        assertEquals(POOL, StarterChoice.inRange(POOL, null, null));
        assertEquals(List.of(), StarterChoice.inRange(List.of(new Starter("x", "X", 2.4)), 3, 3), "2.4 rounds to 2");
    }

    @Test
    void tooFewStartersInTheRangeIsAProblemToShowBeforeCreating() {
        assertNull(StarterChoice.problem(StarterChoice.inRange(POOL, 2, 4), 2, 4));
        assertEquals("Only 1 starter fits within tier 6 for this card pool and deck; widen the starter tiers so there are at least 3.",
                StarterChoice.problem(StarterChoice.inRange(POOL, 6, 6), 6, 6));
        assertEquals("Only 2 starters fit within tier 1 and below for this card pool and deck; widen the starter tiers so there are at least 3.",
                StarterChoice.problem(StarterChoice.inRange(POOL, null, 1), null, 1));
    }
}
