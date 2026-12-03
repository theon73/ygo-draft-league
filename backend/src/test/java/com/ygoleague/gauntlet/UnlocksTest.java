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
        assertEquals(List.of("It needs a condition: a card, a bundle, an archetype or a kind of monster"), byCards("A", 3).problems());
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

    // ---- Kinds of monster (YGO-62) ---------------------------------------------------------------

    static Unlocks.Rule byMonsters(String card, Integer tier, String monsters, Integer atLeast) {
        return new Unlocks.Rule(card, tier, null, null, null, null, monsters, atLeast);
    }

    @Test
    void aTypeCountsMainDeckMonstersOfThatType() {
        Unlocks.Rule pill = byMonsters("Big Evolution Pill", 2, "dinosaur", 2);
        Unlocks.Held held = new Unlocks.Held().add("Babycerasaurus", true, false, "Dinosaur", Set.of("Effect"));
        assertNull(Unlocks.reason(pill, held), "one Dinosaur isn't enough");
        held.add("Gilasaurus", true, false, "Dinosaur", Set.of("Effect"));
        assertEquals("2 Dinosaur monsters", Unlocks.reason(pill, held), "the Type is matched ignoring case, and named properly");
        Unlocks.Held extraOnly = new Unlocks.Held().add("Dino Fusion", false, true, "Dinosaur", Set.of("Fusion")).add("Dino Fusion", false, true, "Dinosaur", Set.of("Fusion"));
        assertEquals(0, extraOnly.monsters("Dinosaur"), "a free Extra Deck fusion doesn't count towards a Type");
    }

    @Test
    void aKindCountsMonstersOfThatKindInEitherDeck() {
        Unlocks.Rule doubleSummon = byMonsters("Super Double Summon", 2, "Gemini", null);
        assertEquals(1, doubleSummon.monstersAtLeast(), "one monster of a kind unless it says");
        Unlocks.Held held = new Unlocks.Held().add("Elemental HERO Neos Alius", true, false, "Warrior", Set.of("Gemini", "Effect"));
        assertEquals("a Gemini monster", Unlocks.reason(doubleSummon, held));
        Unlocks.Held fusion = new Unlocks.Held().add("Elemental HERO Flame Wingman", false, true, "Warrior", Set.of("Fusion", "Effect"));
        assertEquals("a Fusion monster", Unlocks.reason(byMonsters("Future Fusion", null, "Fusion", null), fusion), "Fusion counts the Extra Deck");
        assertEquals("a Union monster", Unlocks.monstersText("Union", 1));
        assertEquals("an Insect monster", Unlocks.monstersText("Insect", 1));
    }

    @Test
    void lvCountsMonstersWithALevelInTheirName() {
        Unlocks.Held held = new Unlocks.Held().add("Silver Fang", true, false, "Beast", Set.of("Normal"))
                .add("Armed Dragon LV3", true, false, "Dragon", Set.of("Effect"));
        assertEquals(1, held.monsters("LV"), "Silver Fang has no level in its name");
        held.add("Horus the Black Flame Dragon LV6", true, false, "Dragon", Set.of("Effect"));
        assertEquals("2 LV monsters", Unlocks.reason(byMonsters("Level Up!", 2, "LV", 2), held));
        assertEquals("an LV monster", Unlocks.monstersText("lv", 1));
    }

    @Test
    void anUnknownKindIsAProblem() {
        assertEquals(List.of("\"Dinosaurs\" isn't a monster Type, a kind of monster (Gemini, Spirit, Union, Toon, Flip, Tuner, Ritual, Fusion) or LV"),
                byMonsters("A", null, "Dinosaurs", null).problems());
        assertEquals(List.of("A kind of monster needs 1 to 10 of them"), byMonsters("A", null, "Rock", 0).problems());
        assertTrue(byMonsters("A", null, "Sea Serpent", 3).problems().isEmpty());
    }

    @Test
    void monstersConditionsRoundTripThroughTheFileAndOldRulesReadAsBefore() {
        String yaml = """
                unlocks:
                  - card: "Megarock Dragon"
                    tier: 3
                    monsters: "Rock"
                    monstersAtLeast: 2
                  - card: "Thousand Knives"
                    tier: 3
                    cards: ["Dark Magician"]

                dismissed: []
                """;
        var file = UnlockRules.parse(yaml, "test");
        assertEquals(List.of(byMonsters("Megarock Dragon", 3, "Rock", 2), byCards("Thousand Knives", 3, "Dark Magician")), file.rules());
        assertNull(file.rules().get(1).monsters(), "a rule written before YGO-62 has no monsters condition");
        String written = UnlockRules.write(file.header(), file.rules(), file.dismissed());
        assertTrue(written.contains("    monsters: \"Rock\"\n    monstersAtLeast: 2\n"), written);
        assertEquals(file.rules(), UnlockRules.parse(written, "test").rules());
    }

    @Test
    void aRuleStoredAsJsonBeforeYgo62ReadsWithoutAMonstersCondition() {
        var mapper = JsonMapper.builder().build();
        var old = mapper.readValue("{\"card\":\"Thousand Knives\",\"tier\":3,\"cards\":[\"Dark Magician\"],\"bundles\":[],\"archetype\":null,\"atLeast\":null}",
                Unlocks.Rule.class);
        assertEquals(byCards("Thousand Knives", 3, "Dark Magician"), old);
        var back = mapper.readValue(mapper.writeValueAsString(byMonsters("Roll Out!", 2, "Union", null)), Unlocks.Rule.class);
        assertEquals(byMonsters("Roll Out!", 2, "Union", 1), back);
    }

    // ---- Different names and guaranteed rules (YGO-63) -------------------------------------------

    static final Unlocks.Rule RAINBOW = new Unlocks.Rule("Rainbow Dragon", null, null, null, "Crystal Beast", 7, null, null, true, true);

    @Test
    void differentNamesCountsEachArchetypeMonsterOnce() {
        Unlocks.Held held = new Unlocks.Held();
        for (int i = 0; i < 7; i++) held.add("Crystal Beast Topaz Tiger", true);
        assertNull(Unlocks.reason(RAINBOW, held), "7 copies of one Crystal Beast aren't 7 different ones");
        for (String n : List.of("Amber Mammoth", "Amethyst Cat", "Cobalt Eagle", "Emerald Tortoise", "Ruby Carbuncle")) held.add("Crystal Beast " + n, true);
        assertEquals(6, held.archetypeNames("Crystal Beast"));
        assertNull(Unlocks.reason(RAINBOW, held));
        held.add("Crystal Beast Sapphire Pegasus", true);
        assertEquals("7 different Crystal Beast monsters", Unlocks.reason(RAINBOW, held));
    }

    @Test
    void theOptionsAreFalseWhenMissingAndDifferentNamesNeedsAnArchetype() {
        var plain = byCards("Thousand Knives", 3, "Dark Magician");
        assertEquals(false, plain.differentNames());
        assertEquals(false, plain.guaranteed());
        assertEquals(false, new Unlocks.Rule("A", null, List.of("B"), null, null, null, null, null, true, null).differentNames(),
                "different names only means something with an archetype");
    }

    @Test
    void metFromIsTheFirstPickMadeOnceTheRuleIsMet() {
        // Before pick p the player holds p - 1 Crystal Beasts with different names.
        List<String> beasts = List.of("Amber Mammoth", "Amethyst Cat", "Cobalt Eagle", "Emerald Tortoise", "Ruby Carbuncle", "Sapphire Pegasus", "Topaz Tiger");
        java.util.function.IntFunction<Unlocks.Held> before = p -> {
            Unlocks.Held h = new Unlocks.Held();
            beasts.stream().limit(Math.max(0, p - 1)).forEach(n -> h.add("Crystal Beast " + n, true));
            return h;
        };
        assertNull(Unlocks.metFrom(RAINBOW, before, 7), "6 Crystal Beasts before pick 7: not yet");
        assertEquals(8, Unlocks.metFrom(RAINBOW, before, 8));
        assertEquals(8, Unlocks.metFrom(RAINBOW, before, 20), "the first such pick, not the latest");
    }

    @Test
    void differentNamesAndGuaranteedRoundTripThroughTheFile() {
        String written = UnlockRules.write("", List.of(RAINBOW), List.of());
        assertTrue(written.contains("    archetype: \"Crystal Beast\"\n    atLeast: 7\n    differentNames: true\n    guaranteed: true\n"), written);
        assertEquals(List.of(RAINBOW), UnlockRules.parse(written, "test").rules());
        var mapper = JsonMapper.builder().build();
        assertEquals(RAINBOW, mapper.readValue(mapper.writeValueAsString(RAINBOW), Unlocks.Rule.class), "stored drafts keep both options");
    }

    // ---- Custom archetypes (YGO-66) ------------------------------------------------------------

    @Test
    void aCustomArchetypeCountsTheMonstersOnItsList() {
        var coin = java.util.Map.of("Coin toss", Set.of("Time Wizard", "Barrel Dragon", "Second Coin Toss"));
        Unlocks.Held held = new Unlocks.Held().archetypes(coin).add("Time Wizard", true).add("Coin Collector", true).add("Second Coin Toss", false);
        assertEquals(1, held.archetype("coin toss"), "Time Wizard: on the list and a monster; Coin Collector's name isn't enough, the spell isn't a monster");
        held.add("Barrel Dragon", true).add("Barrel Dragon", true);
        assertEquals(3, held.archetype("Coin toss"), "copies count");
        assertEquals(2, held.archetypeNames("Coin toss"));
        assertEquals("2 Coin toss monsters", Unlocks.reason(new Unlocks.Rule("Second Coin Toss", 3, null, null, "Coin toss", 2), held));
        assertEquals(1, new Unlocks.Held().add("Coin Collector", true).archetype("Coin"), "other archetypes still match by name");
        assertEquals(3, held.copy().archetype("Coin toss"), "a copy keeps the lists");
    }
}
