package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Writing the bundles file back from the workshop (YGO-51), without Spring. */
class BundleFileTest {

    static final GauntletBundles.Family FUSION = new GauntletBundles.Family("Instant Fusion family", "Summon a fusion.", List.of("Instant Fusion"),
            List.of(new GauntletBundles.Variant("Weak", null, List.of("Instant Fusion", "Flame Ghost"), List.of()),
                    new GauntletBundles.Variant("Strong", "With \"Relinquished\".", List.of("Instant Fusion", "Thousand-Eyes Restrict", "Relinquished"),
                            List.of("Relinquished"))), false);

    static String committed() throws IOException {
        try (InputStream in = new ClassPathResource("gauntlet/bundles/tcg-2008-03.yaml").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void withoutChangesTheCommittedFileComesBackByteForByte() throws IOException {
        String text = committed();
        assertEquals(text, GauntletBundles.rewrite(text, Map.of()));
    }

    @Test
    void aFamilyWritesAndReadsBackTheSame() {
        String yaml = "bundles:\n" + GauntletBundles.yaml(FUSION);
        assertEquals(List.of(FUSION), GauntletBundles.parseFamilies(yaml, "t"));
        var single = new GauntletBundles.Family("Pair", "Two \\ cards.", List.of("B"),
                List.of(new GauntletBundles.Variant("Pair", null, List.of("A", "B"), List.of())), true);
        assertEquals(List.of(single), GauntletBundles.parseFamilies("bundles:\n" + GauntletBundles.yaml(single), "t"));
    }

    @Test
    void aLockedBundleWritesAndReadsBackAndOldStoredBundlesAreUnlocked() {
        var locked = new GauntletBundles.Family("Necross", "Contract and Necross.", List.of(),
                List.of(new GauntletBundles.Variant("Necross", null, List.of("Exodia Necross", "Contract with Exodia"), List.of())), true, false, null,
                new Unlocks.Condition(List.of("Left Arm of the Forbidden One"), List.of(), "Exodia", null));
        assertEquals(2, locked.lockedUntil().atLeast());
        String yaml = "bundles:\n" + GauntletBundles.yaml(locked);
        assertTrue(yaml.contains("    lockedUntil:\n      cards: [\"Left Arm of the Forbidden One\"]\n"), yaml);
        assertEquals(List.of(locked), GauntletBundles.parseFamilies(yaml, "t"));
        assertEquals(locked.lockedUntil(), locked.definitions("t").getFirst().lockedUntil());

        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        assertEquals(locked, json.readValue(json.writeValueAsString(locked), GauntletBundles.Family.class));
        // A bundle stored by the workshop before YGO-54 has no lockedUntil: it reads as not locked.
        var old = json.readValue("{\"name\":\"Pair\",\"why\":\"\",\"exclusive\":[],\"variants\":[{\"name\":\"Pair\",\"cards\":[\"A\",\"B\"]}],"
                + "\"single\":true,\"starter\":false}", GauntletBundles.Family.class);
        assertEquals(null, old.lockedUntil());
        var empty = new GauntletBundles.Family("P", "", List.of(), old.variants(), true, false, null, new Unlocks.Condition(null, null, " ", null));
        assertEquals(null, empty.lockedUntil(), "a lock with no conditions is no lock");

        var starter = new GauntletBundles.Family("S", "", List.of(), old.variants(), true, true, "Plan", locked.lockedUntil());
        assertTrue(starter.problems().contains("A starter bundle can't be locked: nothing is held yet when it's offered"));
    }

    @Test
    void editsReplaceInPlaceDeletionsGoAndNewFamiliesAreAddedAtTheEnd() throws IOException {
        String text = committed();
        List<GauntletBundles.Family> before = GauntletBundles.parseFamilies(text, "t");
        GauntletBundles.Family first = before.get(0), second = before.get(1), third = before.get(2);
        var edited = new GauntletBundles.Family(second.name(), "Edited why.", second.exclusive(), second.variants(), second.single());
        Map<String, GauntletBundles.Family> edits = new HashMap<>();
        edits.put(second.name(), edited);
        edits.put(third.name(), null);
        edits.put(FUSION.name(), FUSION);

        String out = GauntletBundles.rewrite(text, edits);
        List<GauntletBundles.Family> after = GauntletBundles.parseFamilies(out, "t");
        assertEquals(first, after.get(0));
        assertEquals(edited, after.get(1), "edited where it was");
        assertFalse(after.contains(third), "deleted");
        assertEquals(FUSION, after.getLast(), "new at the end");
        assertEquals(before.size(), after.size(), "one deleted, one added");
        assertTrue(out.startsWith(text.substring(0, text.indexOf("  - name:"))), "the header comments are kept");
        assertTrue(out.contains("# ---- Added in the bundle workshop"));
    }

    // ---- Extra Deck cards are extras (YGO-65) -------------------------------------------------

    static GauntletBundles.Family bundle(boolean starter, List<String> cards) {
        return new GauntletBundles.Family("B", "Why.", List.of(), List.of(new GauntletBundles.Variant("B", null, cards, List.of())), true,
                starter, starter ? "Archetype" : null);
    }

    static List<String> cards(int main, int extra) {
        List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < main; i++) out.add("Main " + i);
        for (int i = 0; i < extra; i++) out.add("Fusion " + i);
        return out;
    }

    static final java.util.function.Predicate<String> FUSIONS = n -> n.startsWith("Fusion");

    @Test
    void extraDeckCardsDontCountTowardsTheSevenCardLimit() {
        assertEquals(List.of(), bundle(false, cards(7, 2)).problems(FUSIONS), "7 Main Deck cards and 2 fusions");
        assertEquals(List.of("It needs 2 to 7 cards (Extra Deck cards don't count towards the 7)"), bundle(false, cards(8, 0)).problems(FUSIONS));
        assertEquals(List.of(), bundle(true, cards(5, 3)).problems(FUSIONS), "a starter: 5 Main Deck cards and 3 fusions as extras");
        assertEquals(List.of("A starter bundle has exactly 5 Main Deck cards"), bundle(true, cards(4, 3)).problems(FUSIONS));
        assertEquals(List.of("It has more than 15 Extra Deck cards"), bundle(false, cards(1, 16)).problems(FUSIONS));
    }

    @Test
    void withoutTheCatalogOnlyTheOuterBoundIsChecked() {
        assertEquals(List.of(), bundle(false, cards(7, 2)).problems(), "the file on its own can't tell the 2 fusions apart");
        assertEquals(List.of("It has more than 22 cards"), bundle(false, cards(23, 0)).problems());
    }

    @Test
    void replacingAnEntrySplitByACommentLeavesNothingBehind() {
        // The Toons starter's exclusive list sat after a section heading; replacing the starter left that list
        // behind, attached to the new starter as a second exclusive key (YGO-67).
        String text = """
                bundles:
                  - name: "Toons"
                    cards:
                      - "Toon World"
                      - "Toon Gemini Elf"

                  # ---- Named support ----
                    exclusive:
                      - "Toon Gemini Elf"

                  - name: "Next"
                    cards: ["A", "B"]
                """;
        var edited = new GauntletBundles.Family("Toons", "", List.of("Toon Goblin Attack Force"),
                List.of(new GauntletBundles.Variant("Toons", null, List.of("Toon World", "Toon Goblin Attack Force"), List.of())), true);
        String out = GauntletBundles.rewrite(text, Map.of("Toons", edited));
        assertFalse(out.contains("- \"Toon Gemini Elf\""), out);
        assertEquals(1, out.split("exclusive:", -1).length - 1, "one exclusive list: " + out);
        assertTrue(out.contains("# ---- Named support ----"), "the heading is kept");
        assertTrue(out.contains("- name: \"Next\""));
        var parsed = GauntletBundles.parseFamilies(out, "test");
        assertEquals(List.of("Toons", "Next"), parsed.stream().map(GauntletBundles.Family::name).toList(), "both still parse: " + out);
    }
}
