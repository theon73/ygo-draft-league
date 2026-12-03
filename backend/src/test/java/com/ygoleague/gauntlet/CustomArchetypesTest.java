package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Custom archetypes (YGO-66): the file and the lookups. */
class CustomArchetypesTest {

    @Test
    void parsesArchetypesAndSkipsMalformedOnes() {
        var parsed = CustomArchetypes.parse("""
                archetypes:
                  - name: "Coin toss"
                    why: "Cards that toss a coin."
                    cards: ["Time Wizard", "Barrel Dragon", "Time Wizard", " "]
                  - name: "No cards"
                  - cards: ["Orphan"]
                """, "test.yaml");
        assertEquals(List.of(new CustomArchetypes.Archetype("Coin toss", "Cards that toss a coin.", List.of("Time Wizard", "Barrel Dragon"))), parsed);
        assertEquals(List.of(), CustomArchetypes.parse("nothing: here\n", "test.yaml"));
    }

    @Test
    void namesAreMatchedIgnoringCase() {
        var archetypes = new CustomArchetypes(List.of(new CustomArchetypes.Archetype("Coin toss", "", List.of("Time Wizard"))));
        assertEquals("Coin toss", archetypes.get(" COIN TOSS ").name());
        assertNull(archetypes.get("Dice"));
        assertEquals(java.util.Set.of("Time Wizard"), archetypes.members().get("Coin toss"));
    }
}
