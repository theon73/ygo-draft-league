package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Tribute marks (YGO-69), on real card texts from the March 2008 pool. */
class TributesTest {

    @Test
    void levelSetsTheCount() {
        assertNull(Tributes.of("Effect Monster", 4, "Sangan text"));
        assertEquals(1, Tributes.of("Effect Monster", 5, "If only your opponent controls a monster, you can Special Summon this card (from your hand)."));
        assertEquals(1, Tributes.of("Normal Monster", 6, ""));
        assertEquals(2, Tributes.of("Effect Monster", 7, "This card can be Normal Summoned or Set with 1 Tribute."));
        assertEquals(2, Tributes.of("Normal Monster", 8, ""));
        assertEquals(2, Tributes.of("Effect Monster", 10, "This card cannot be destroyed by battle."), "Level 9+ still takes 2 (Yubel)");
        assertEquals(2, Tributes.of("Normal Monster", 9, ""));
    }

    @Test
    void mandatoryThreeTributes() {
        assertEquals(3, Tributes.of("Effect Monster", 10,
                "This card cannot be Special Summoned. This card cannot be Normal Summoned or Set except by Tributing 3 monsters."));
        assertEquals(3, Tributes.of("Effect Monster", 10,
                "Cannot be Normal Summoned/Set. Must be Special Summoned (from your hand) by Tributing 3 Fiend-Type monsters, and cannot be Special Summoned by other ways."));
        assertEquals(3, Tributes.of("Effect Monster", 8, "This card must be Tribute Summoned by Tributing 3 Fairy-Type monsters on your side of the field."));
        assertEquals(3, Tributes.of("Effect Monster", 10, "Requires 3 Tributes to Normal Summon (cannot be Normal Set)."));
    }

    @Test
    void optionalThreeKeepsTheBaseCount() {
        assertEquals(2, Tributes.of("Effect Monster", 8, "You can Tribute 3 monsters to Tribute Summon (but not Set) this card."));
        assertEquals(2, Tributes.of("Effect Monster", 9,
                "If you Tribute Summon this monster by Tributing 3 monsters on the field, destroy all Spell and Trap Cards on your opponent's side of the field."));
    }

    @Test
    void neverTributeSummoned() {
        assertNull(Tributes.of("Effect Monster", 11, "Cannot be Normal Summoned/Set. Must first be Special Summoned (from your hand) by Tributing 1 \"Sanga of the Thunder\", \"Kazejin\", and \"Suijin\"."));
        assertNull(Tributes.of("Effect Monster", 8, "This monster cannot be Normal Summoned or Set. It can only be Special Summoned by ..."));
        assertNull(Tributes.of("Ritual Effect Monster", 8, "You can Ritual Summon this card with \"Shinato's Ark\"."));
        assertNull(Tributes.of("Fusion Monster", 8, ""));
        assertNull(Tributes.of("Spell Card", null, ""));
    }
}
