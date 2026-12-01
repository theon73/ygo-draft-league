package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Unlock rules (YGO-54): conditions, what a met rule does, the one-per-offer cap and the rules file. */
class UnlocksTest {

    static Unlocks.Rule byCards(String card, Integer tier, String... cards) {
        return new Unlocks.Rule(card, tier, List.of(cards), List.of(), null, null);
    }

    @Test
    void aRuleIsMetByAnyOfItsConditions() {
        Unlocks.Rule rule = new Unlocks.Rule("Defensive Tactics", null, List.of("Gladiator Beast War Chariot"), List.of("Gladiator Beasts"),
                "Gladiator Beast", null);
        assertEquals(2, rule.atLeast(), "an archetype needs 2 monsters unless it says");
        Unlocks.Held held = new Unlocks.Held();
        assertNull(Unlocks.reason(rule, held));
        held.add("Gladiator Beast Bestiari", true);
        assertNull(Unlocks.reason(rule, held), "one monster isn't enough");
        held.add("Gladiator Beast Bestiari", true);
        assertEquals("2 Gladiator Beast monsters", Unlocks.reason(rule, held), "copies count");

        assertEquals("Gladiator Beast War Chariot", Unlocks.reason(rule, new Unlocks.Held().add("Gladiator Beast War Chariot", false)));
        assertEquals("the Gladiator Beasts bundle", Unlocks.reason(rule, new Unlocks.Held().bundle("Gladiator Beasts")));
    }

    @Test
    void onlyMainDeckMonstersWithTheArchetypeInTheirNameCount() {
        Unlocks.Held held = new Unlocks.Held()
                .add("Gladiator Beast Bestiari", true)
                .add("Defensive Tactics", false)          // tagged Gladiator Beast in the catalog, but support
                .add("Gladiator Beast Gyzarus", false)    // an Extra Deck monster
                .add("GLADIATOR BEAST Laquari", true);    // case doesn't matter
        assertEquals(2, held.archetype("Gladiator Beast"));
    }

    @Test
    void aMetRuleLetsALockedCardInOrMovesACardUpNeverDown() {
        assertEquals(new Unlocks.Effect(4), Unlocks.effect(Unlocks.Start.LOCKED, 4, null), "at its own rating");
        assertEquals(new Unlocks.Effect(2), Unlocks.effect(Unlocks.Start.LOCKED, 4, 2), "or the rule's tier");
        assertEquals(new Unlocks.Effect(null), Unlocks.effect(Unlocks.Start.BUNDLES_ONLY, null, null), "unrated stays unrated");
        assertEquals(new Unlocks.Effect(3), Unlocks.effect(Unlocks.Start.TIER, 1, 3), "Thousand Knives 1 -> 3");
        assertNull(Unlocks.effect(Unlocks.Start.TIER, 3, 2), "no downgrades");
        assertNull(Unlocks.effect(Unlocks.Start.TIER, 3, null), "nothing to change");
    }

    @Test
    void ruleProblems() {
        assertEquals(List.of("It needs a condition: a card, a bundle or an archetype"), byCards("A", 3).problems());
        assertEquals(List.of("A tier is 1 to 6"), byCards("A", 7, "B").problems());
        assertEquals(List.of("It can't be unlocked by itself"), byCards("A", 3, "A").problems());
        assertEquals(List.of("An archetype needs 1 to 10 monsters"), new Unlocks.Rule("A", null, null, null, "X", 0).problems());
        assertEquals(List.of("B"), byCards("A", 3, " B ", "B", "").cards(), "names trimmed, blanks and repeats dropped");
    }

    @Test
    void storedRulesWithoutNewerFieldsStillRead() {
        var json = JsonMapper.builder().build();
        Unlocks.Rule r = json.readValue("{\"card\":\"A\",\"archetype\":\"X\"}", Unlocks.Rule.class);
        assertEquals(new Unlocks.Rule("A", null, List.of(), List.of(), "X", 2), r);
        assertEquals(r, json.readValue(json.writeValueAsString(r), Unlocks.Rule.class));
    }

    @Test
    void atMostOneUnlockedCardPerOffer() {
        List<Long> pool = List.of(1L, 2L, 3L, 4L, 5L, 6L);
        Set<Long> unlocked = Set.of(1L, 2L, 3L);
        List<List<Long>> draws = new ArrayList<>();
        // A draw that always takes the first three of what it's given.
        List<Long> offer = OfferGenerator.capUnlocked(p -> { draws.add(p); return p.subList(0, 3); }, pool, unlocked);
        assertEquals(List.of(1L, 4L, 5L), offer, "the first unlocked card stays; the others leave the pool");
        assertEquals(List.of(1L, 4L, 5L, 6L), draws.getLast());

        List<Long> once = new ArrayList<>();
        assertEquals(List.of(4L, 5L, 1L), OfferGenerator.capUnlocked(p -> { once.add(0L); return List.of(4L, 5L, 1L); }, pool, unlocked));
        assertEquals(1, once.size(), "one unlocked card or none: drawn once, as before");
    }

    @Test
    void theRulesFileReadsAndWritesBack() {
        String yaml = """
                # A header
                # kept on export

                unlocks:
                  - card: "Thousand Knives"
                    tier: 3
                    cards: ["Dark Magician"]
                  - card: "Defensive Tactics"
                    archetype: "Gladiator Beast"
                  - card: "Bad"
                    tier: 9
                    cards: ["X"]
                  - card: "Thousand Knives"
                    tier: 4
                    cards: ["Y"]
                  - card: "Contract with Exodia"
                    bundles: ["Exodia Necross"]

                dismissed: ["Sangan"]
                """;
        var file = UnlockRules.parse(yaml, "test");
        assertEquals(List.of(byCards("Thousand Knives", 3, "Dark Magician"),
                new Unlocks.Rule("Defensive Tactics", null, null, null, "Gladiator Beast", 2),
                new Unlocks.Rule("Contract with Exodia", null, null, List.of("Exodia Necross"), null, null)), file.rules(),
                "a bad rule and a second rule for a card are left out");
        assertEquals(Set.of("Sangan"), file.dismissed());

        String written = UnlockRules.write(file.header(), file.rules(), file.dismissed());
        assertTrue(written.startsWith("# A header\n# kept on export\n\nunlocks:\n"), written);
        var back = UnlockRules.parse(written, "test");
        assertEquals(file.rules(), back.rules());
        assertEquals(file.dismissed(), back.dismissed());
        assertEquals(written, UnlockRules.write(back.header(), back.rules(), back.dismissed()), "stable");
        assertTrue(UnlockRules.parse("unlocks: []\n", "test").rules().isEmpty());
    }
}
