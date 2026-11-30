package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GauntletSettingsTest {

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void anEmptyDocumentReadsAsTheDefaults() {
        // The oldest possible stored shape: every field missing.
        GauntletSettings s = MAPPER.readValue("{}", GauntletSettings.class);
        assertEquals(40, s.deckSize());
        assertEquals(3, s.offerSize());
        assertTrue(s.balanced());
        assertEquals(new GauntletSettings.Proportions(22, 10, 8), s.proportions());
        assertEquals(0, s.extraDeckPicks());
        assertFalse(s.picksPublic());
        assertFalse(s.synergy(), "synergy is opt-in");
        assertFalse(s.packages(), "Gauntlets from before packages draft as they did");
        assertEquals(3, s.synergyWeight());
        assertFalse(s.bundles(), "Gauntlets from before bundles draft as they did");
        assertEquals(8, s.bundleOdds());
    }

    @Test
    void aStoredShapeFromBeforeBundlesStillReads() {
        // What YGO-44 wrote: packages on, no bundle fields.
        GauntletSettings s = MAPPER.readValue("{\"deckSize\":40,\"packages\":true,\"synergy\":false}", GauntletSettings.class);
        assertTrue(s.packages());
        assertFalse(s.bundles());
    }

    @Test
    void bundleOddsHaveARange() {
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(null, null, null, null, null, null, null, null, null, true, 1));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(null, null, null, null, null, null, null, null, null, true, 21));
        assertEquals(4, new GauntletSettings(null, null, null, null, null, null, null, null, null, true, 4).bundleOdds());
    }

    @Test
    void storedSettingsRoundTrip() {
        GauntletSettings s = new GauntletSettings(30, 3, true, new GauntletSettings.Proportions(18, 7, 5), 0, true);
        assertEquals(s, MAPPER.readValue(MAPPER.writeValueAsString(s), GauntletSettings.class));
    }

    @Test
    void defaultProportionsFollowTheDeckSize() {
        assertEquals(new GauntletSettings.Proportions(22, 10, 8), GauntletSettings.Proportions.defaultFor(40));
        assertEquals(new GauntletSettings.Proportions(11, 5, 4), GauntletSettings.Proportions.defaultFor(20));
        assertEquals(new GauntletSettings.Proportions(33, 15, 12), GauntletSettings.Proportions.defaultFor(60));
        assertEquals(new GauntletSettings(45, null, null, null, null, null).proportions().total(), 45);
    }

    @Test
    void balancedProportionsMustAddUpToTheDeckSize() {
        assertThrows(IllegalArgumentException.class,
                () -> new GauntletSettings(40, null, true, new GauntletSettings.Proportions(20, 10, 8), null, null));
        // Entirely random ignores them.
        new GauntletSettings(40, null, false, new GauntletSettings.Proportions(20, 10, 8), null, null);
    }

    @Test
    void rejectsSizesOutOfRangeAndExtraDeckPicksForNow() {
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(10, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(61, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(null, 1, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(null, null, null, null, 15, null));
    }
}
