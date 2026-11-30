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
        assertEquals(List.of("Fine / One"), defs.stream().map(GauntletBundles.Definition::name).toList(), "a duplicate variant is dropped too");
    }
}
