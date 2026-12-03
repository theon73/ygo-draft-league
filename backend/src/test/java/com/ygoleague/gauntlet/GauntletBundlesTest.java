package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Reading the bundle files (YGO-47), with families of variants (YGO-50). */
class GauntletBundlesTest {

    static List<GauntletBundles.Definition> parse(String yaml) {
        return GauntletBundles.parse(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)), "test");
    }

    @Test
    void aBundleWithoutVariantsIsAFamilyOfOne() {
        // The shape every file had before variants.
        var d = parse("""
                bundles:
                  - name: "Black Luster Soldier"
                    why: "The pair."
                    cards: ["Black Luster Soldier", "Black Luster Ritual"]
                """).getFirst();
        assertEquals("Black Luster Soldier", d.name());
        assertEquals("Black Luster Soldier", d.family());
        assertEquals("The pair.", d.why());
    }

    @Test
    void eachVariantIsABundleNamedAfterItsFamily() {
        var defs = parse("""
                bundles:
                  - name: "Instant Fusion"
                    why: "Instant Fusion and a fusion to summon."
                    exclusive: ["Instant Fusion"]
                    variants:
                      - name: "Flame Ghost"
                        cards: ["Instant Fusion", "Flame Ghost"]
                      - name: "Strong"
                        why: "A better target."
                        cards: ["Instant Fusion", "Thousand-Eyes Restrict", "Relinquished"]
                        exclusive: ["Relinquished"]
                """);
        assertEquals(List.of("Instant Fusion / Flame Ghost", "Instant Fusion / Strong"), defs.stream().map(GauntletBundles.Definition::name).toList());
        assertTrue(defs.stream().allMatch(d -> d.family().equals("Instant Fusion")));
        assertEquals("Instant Fusion and a fusion to summon.", defs.get(0).why(), "the family's why by default");
        assertEquals("A better target.", defs.get(1).why());
        assertEquals(Set.of("Instant Fusion"), defs.get(0).exclusive());
        assertEquals(Set.of("Instant Fusion", "Relinquished"), defs.get(1).exclusive(), "the family's and the variant's own");
    }

    @Test
    void aBundleHoldsUpToSevenCards() {
        // Exodia Necross, the five pieces and Contract with Exodia (YGO-51).
        var defs = parse("""
                bundles:
                  - name: "Exodia Necross"
                    why: "Necross with the pieces it needs in the Graveyard."
                    cards: ["Exodia Necross", "Exodia the Forbidden One", "Left Arm of the Forbidden One", "Right Arm of the Forbidden One",
                            "Left Leg of the Forbidden One", "Right Leg of the Forbidden One", "Contract with Exodia"]
                  - name: "Eight"
                    cards: ["A", "B", "C", "D", "E", "F", "G", "H"]
                """);
        // The file on its own can't tell Extra Deck cards apart (YGO-65: they don't count towards the 7), so "Eight" parses;
        // knowing all 8 are Main Deck cards, it's a problem, and the catalog check leaves it out when bundles are resolved.
        assertEquals(List.of("Exodia Necross", "Eight"), defs.stream().map(GauntletBundles.Definition::name).toList());
        assertEquals(7, defs.getFirst().cards().size());
        var eight = new GauntletBundles.Family("Eight", "", List.of(),
                List.of(new GauntletBundles.Variant("Eight", null, defs.get(1).cards(), List.of())), true);
        assertEquals(List.of("It needs 2 to 7 cards (Extra Deck cards don't count towards the 7)"), eight.problems(n -> false));
    }

    @Test
    void malformedFamiliesAreSkipped() {
        var defs = parse("""
                bundles:
                  - name: "Both"
                    cards: ["A", "B"]
                    variants:
                      - name: "X"
                        cards: ["A", "B"]
                  - name: "Exclusive nowhere"
                    exclusive: ["Z"]
                    variants:
                      - name: "X"
                        cards: ["A", "B"]
                  - name: "Too small"
                    variants:
                      - name: "X"
                        cards: ["A"]
                  - name: "Fine"
                    variants:
                      - name: "One"
                        cards: ["A", "B"]
                      - name: "One"
                        cards: ["A", "C"]
                """);
        assertEquals(List.of(), defs.stream().map(GauntletBundles.Definition::name).toList(), "two variants with one name: the family is left out");
    }
}
