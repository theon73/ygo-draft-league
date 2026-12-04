package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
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
    void aStoredShapeFromBeforeFairStartersStillReads() {
        // What YGO-71 wrote: no starter fields, so each player's starters follow their own first one, from any tier.
        GauntletSettings s = MAPPER.readValue("{\"deckSize\":40,\"packages\":true,\"bundles\":true,\"synergyAttributes\":false}",
                GauntletSettings.class);
        assertFalse(s.starterFairness());
        assertEquals(null, s.starterTierMin());
        assertEquals(null, s.starterTierMax());
        assertFalse(s.starterRange());
    }

    @Test
    void starterTiersAreOneToSixAndInOrder() {
        GauntletSettings s = MAPPER.readValue("{\"starterFairness\":true,\"starterTierMin\":2,\"starterTierMax\":4}", GauntletSettings.class);
        assertTrue(s.starterFairness());
        assertTrue(s.starterRange());
        assertEquals(2, s.starterTierMin());
        assertTrue(MAPPER.readValue("{\"starterTierMax\":3}", GauntletSettings.class).starterRange(), "one bound is a range");
        assertThrows(Exception.class, () -> MAPPER.readValue("{\"starterTierMin\":0}", GauntletSettings.class));
        assertThrows(Exception.class, () -> MAPPER.readValue("{\"starterTierMax\":7}", GauntletSettings.class));
        assertThrows(Exception.class, () -> MAPPER.readValue("{\"starterTierMin\":4,\"starterTierMax\":3}", GauntletSettings.class));
    }

    @Test
    void starterOddsDefaultToTheStandardOnesAndMustAddUpTo100() {
        assertNull(MAPPER.readValue("{}", GauntletSettings.class).starterOdds(), "missing: the standard odds");
        assertEquals(List.of(5, 25, 40, 20, 10), java.util.Arrays.stream(MAPPER.readValue("{}", GauntletSettings.class).starterWeights()).boxed().toList());
        GauntletSettings custom = MAPPER.readValue("{\"starterOdds\":{\"tier1\":0,\"tier2\":30,\"tier3\":40,\"tier4\":30,\"top\":0}}", GauntletSettings.class);
        assertEquals(List.of(0, 30, 40, 30, 0), java.util.Arrays.stream(custom.starterWeights()).boxed().toList());
        assertThrows(Exception.class, () -> MAPPER.readValue("{\"starterOdds\":{\"tier1\":50}}", GauntletSettings.class), "5 + 25 + 40 + 20 + 50");
        assertThrows(Exception.class, () -> MAPPER.readValue("{\"starterOdds\":{\"tier1\":-5,\"tier2\":35}}", GauntletSettings.class));
    }

    @Test
    void unlockRulesAreOnUnlessTurnedOff() {
        // Every Gauntlet before YGO-73 has no "unlocks" field: its unlock rules stay on.
        assertTrue(MAPPER.readValue("{\"deckSize\":40,\"packages\":true}", GauntletSettings.class).unlocks());
        assertFalse(MAPPER.readValue("{\"unlocks\":false}", GauntletSettings.class).unlocks());
        assertFalse(GauntletSettings.defaults().withoutUnlocks().unlocks());
    }

    @Test
    void matchesAreBestOfThreeUnlessSetAndOlderGauntletsReadThatWay() {
        // Stored before YGO-76: no bestOf.
        assertEquals(3, MAPPER.readValue("{\"deckSize\":40,\"packages\":true,\"unlocks\":true}", GauntletSettings.class).bestOf());
        assertEquals(1, MAPPER.readValue("{\"bestOf\":1}", GauntletSettings.class).bestOf());
        assertEquals(5, MAPPER.readValue("{\"bestOf\":5}", GauntletSettings.class).bestOf());
        assertThrows(Exception.class, () -> MAPPER.readValue("{\"bestOf\":2}", GauntletSettings.class));
        assertEquals(5, MAPPER.readValue("{\"bestOf\":5}", GauntletSettings.class).withoutUnlocks().bestOf(), "kept when unlocks go off");
    }

    @Test
    void bundleOddsHaveARange() {
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(null, null, null, null, null, null, null, null, null, true, 1));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(null, null, null, null, null, null, null, null, null, true, 21));
        assertEquals(4, new GauntletSettings(null, null, null, null, null, null, null, null, null, true, 4).bundleOdds());
    }

    @Test
    void aStoredShapeFromBeforeTierMixesStillReads() {
        // What YGO-47 wrote: no tierMix, so offers come from the whole pool as before.
        GauntletSettings s = MAPPER.readValue("{\"deckSize\":40,\"packages\":true,\"bundles\":true,\"bundleOdds\":8}", GauntletSettings.class);
        assertEquals(null, s.tierMix());
    }

    @Test
    void aTierMixFillsMissingFieldsAndChecksItsOdds() {
        GauntletSettings s = MAPPER.readValue("{\"tierMix\":{\"filler\":5,\"playable\":35,\"strong\":40,\"premium\":20}}", GauntletSettings.class);
        assertEquals(new GauntletSettings.TierMix(5, 35, 40, 20, 10), s.tierMix());
        GauntletSettings.TierMix empty = MAPPER.readValue("{\"tierMix\":{}}", GauntletSettings.class).tierMix();
        assertEquals(List.of(5, 45, 40, 10), java.util.Arrays.stream(empty.weights()).boxed().toList(), "the Balanced odds (YGO-58)");
        assertEquals(null, empty.premiumTimes(), "no limit when missing, as mixes stored before YGO-58 read");
        assertEquals(3, GauntletSettings.TierMix.BALANCED.premiumTimes());
        // What YGO-49 to YGO-57 stored: every field but premiumTimes. Its draft keeps the guaranteed offer at pick 40.
        GauntletSettings.TierMix stored = MAPPER.readValue("""
                {"tierMix":{"filler":15,"playable":45,"strong":30,"premium":10,"premiumEvery":10,"weight4":6,"weight5":3,"weight6":2}}""",
                GauntletSettings.class).tierMix();
        assertEquals(List.of(15, 45, 30, 10), java.util.Arrays.stream(stored.weights()).boxed().toList());
        assertEquals(null, stored.premiumTimes());
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings.TierMix(5, 45, 40, 10, 10, null, null, null, null, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings.TierMix(10, 45, 30, 10, 10), "must add up to 100");
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings.TierMix(-5, 60, 35, 10, 10));
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings.TierMix(15, 45, 30, 10, 1));
        assertEquals(0, new GauntletSettings.TierMix(15, 45, 30, 10, 0).premiumEvery(), "0: no guaranteed premium offers");
        GauntletSettings withMix = new GauntletSettings(40, null, null, null, null, null, null, null, true, true, 8, GauntletSettings.TierMix.BALANCED);
        assertEquals(withMix, MAPPER.readValue(MAPPER.writeValueAsString(withMix), GauntletSettings.class));
    }

    @Test
    void topOffersAreWeightedByDefaultButAStoredSplitIsKept() {
        // New mixes, and ones stored before YGO-53 with no split, draw by per-card weight (YGO-56): 6 / 3 / 2.
        assertTrue(GauntletSettings.TierMix.BALANCED.weighted());
        assertEquals(List.of(6, 3, 2), java.util.Arrays.stream(GauntletSettings.TierMix.BALANCED.topWeights()).boxed().toList());
        assertTrue(MAPPER.readValue("{\"tierMix\":{\"filler\":15,\"playable\":45,\"strong\":30,\"premium\":10}}", GauntletSettings.class).tierMix().weighted());
        // What YGO-53 to YGO-55 stored: the split, and no weights. Those Gauntlets keep drawing by the split.
        GauntletSettings.TierMix old = MAPPER.readValue("""
                {"tierMix":{"filler":15,"playable":45,"strong":30,"premium":10,"premiumEvery":10,"tier4":50,"tier5":35,"tier6":15}}""",
                GauntletSettings.class).tierMix();
        assertFalse(old.weighted());
        assertEquals(List.of(50, 35, 15), java.util.Arrays.stream(old.premiumShares()).boxed().toList());
        assertEquals(null, old.topWeights());
        // Both round-trip as they are.
        for (var mix : List.of(old, GauntletSettings.TierMix.withWeights(15, 45, 30, 10, 10, 4, 2, 1))) {
            GauntletSettings s = new GauntletSettings(40, null, null, null, null, null, null, null, true, true, 8, mix);
            assertEquals(s, MAPPER.readValue(MAPPER.writeValueAsString(s), GauntletSettings.class));
        }
        assertThrows(IllegalArgumentException.class, () -> GauntletSettings.TierMix.withWeights(15, 45, 30, 10, 10, 0, 0, 0), "one above 0");
        assertThrows(IllegalArgumentException.class, () -> GauntletSettings.TierMix.withWeights(15, 45, 30, 10, 10, -1, 3, 2));
    }

    @Test
    void attributeLinksStayOnForGauntletsStoredBeforeYgo59() {
        GauntletSettings old = MAPPER.readValue("{\"deckSize\":40,\"synergy\":true,\"synergyWeight\":3}", GauntletSettings.class);
        assertTrue(old.synergy());
        assertTrue(old.synergyAttributes(), "missing: Attribute links count, as before");
        GauntletSettings now = MAPPER.readValue("{\"synergy\":true,\"synergyAttributes\":false}", GauntletSettings.class);
        assertFalse(now.synergyAttributes());
        assertEquals(now, MAPPER.readValue(MAPPER.writeValueAsString(now), GauntletSettings.class));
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
