package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.gauntlet.SynergyIndex.CardInfo;
import com.ygoleague.gauntlet.SynergyIndex.ChipKind;
import com.ygoleague.gauntlet.SynergyIndex.PastOffer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/** Card synergy read from real card texts (as worded in the catalog). */
class SynergyIndexTest {

    static final long BLS = 1, RITUAL = 2, EXODIA = 3, LEFT_ARM = 4, THUNDER = 5, DOZER = 6, INSECT = 7, SPY = 8, GK = 9,
            DM = 10, KNIVES = 11, DMA = 12, DMG = 13, SALVAGE = 14, WATER_FISH = 15, PLAIN = 16, THUNDER_MONSTER = 17,
            RIGHT_LEG = 20, HEAD2 = 21, CONTRACT = 22, NECROSS = 23;

    static final SynergyIndex INDEX = new SynergyIndex(List.of(
            m(BLS, "Black Luster Soldier", "Black Luster Soldier", "Warrior", "EARTH", "You can Ritual Summon this card with \"Black Luster Ritual\"."),
            s(RITUAL, "Black Luster Ritual", "Black Luster Soldier", "This card is used to Ritual Summon \"Black Luster Soldier\". You must also Tribute monsters from your hand or field whose total Levels equal 8 or more."),
            m(EXODIA, "Exodia the Forbidden One", "Exodia", "Spellcaster", "DARK", "If you have \"Left Arm of the Forbidden One\" in addition to this card in your hand, you win the Duel."),
            m(LEFT_ARM, "Left Arm of the Forbidden One", "Exodia", "Spellcaster", "DARK", "A forbidden left arm sealed by magic."),
            m(THUNDER, "Thunder Dragon", "Thunder Dragon", "Thunder", "LIGHT", "You can discard this card; add up to 2 \"Thunder Dragon\" from your Deck to your hand."),
            m(DOZER, "Doom Dozer", null, "Insect", "EARTH", "Must be Special Summoned (from your hand) by banishing 2 Insect-Type monsters from your Graveyard."),
            m(INSECT, "Insect Soldiers of the Sky", null, "Insect", "WIND", "Gains 1000 ATK when attacking a WIND monster."),
            m(SPY, "Gravekeeper's Spy", "Gravekeeper's", "Spellcaster", "DARK", "FLIP: Special Summon 1 \"Gravekeeper's\" monster with 1500 or less ATK from your Deck."),
            m(GK, "Gravekeeper's Guard", "Gravekeeper's", "Spellcaster", "EARTH", "FLIP: Return 1 monster your opponent controls to the hand."),
            m(DM, "Dark Magician", "Dark Magician", "Spellcaster", "DARK", "''The ultimate wizard in terms of attack and defense.''"),
            s(KNIVES, "Thousand Knives", "Dark Magician", "If you control \"Dark Magician\": Target 1 monster your opponent controls; destroy that target."),
            s(DMA, "Dark Magic Attack", "Dark Magician", "If you control \"Dark Magician\": Destroy all Spells and Traps your opponent controls."),
            m(DMG, "Dark Magician Girl", "Dark Magician", "Spellcaster", "DARK", "Gains 300 ATK for every \"Dark Magician\" in the GYs."),
            s(SALVAGE, "Salvage", null, "Target 2 WATER monsters with 1500 or less ATK in your Graveyard; add those targets to your hand."),
            m(WATER_FISH, "Fish", null, "Fish", "WATER", "Swims."),
            m(PLAIN, "Plain Monster", null, "Warrior", "EARTH", "Nothing special."),
            m(THUNDER_MONSTER, "Kaminari Attack", null, "Thunder", "WIND", "Crackles."),
            // The Right Leg is named by three cards; the head came out first.
            new CardInfo(RIGHT_LEG, "Right Leg of the Forbidden One", "Exodia", "Spellcaster", "DARK", "A forbidden right leg.", true, java.time.LocalDate.of(2002, 3, 8)),
            new CardInfo(HEAD2, "Exodia Head", "Exodia", "Spellcaster", "DARK", "Win with \"Right Leg of the Forbidden One\".", true, java.time.LocalDate.of(2002, 3, 8)),
            new CardInfo(CONTRACT, "Contract with Exodia", "Exodia", "Normal", null, "If \"Right Leg of the Forbidden One\" is in your GY...", false, java.time.LocalDate.of(2003, 12, 1)),
            new CardInfo(NECROSS, "Exodia Necross", "Exodia", "Spellcaster", "DARK", "While \"Right Leg of the Forbidden One\" is in your GY...", true, java.time.LocalDate.of(2003, 12, 1))));


    @Test
    void aCardNamedByManyBringsBackTheFirstReleasedOneAndMakesTheRestLikelier() {
        assertEquals(List.of(HEAD2), INDEX.followUps(RIGHT_LEG));
        assertTrue(INDEX.boosted(List.of(RIGHT_LEG)).containsAll(Set.of(CONTRACT, NECROSS)));
        // In a format before Contract and Necross, only the head names it: still the head.
        assertEquals(List.of(HEAD2), INDEX.followUps(RIGHT_LEG, java.time.LocalDate.of(2003, 1, 1)));
    }

    @Test
    void aPartnerYouAlreadyHaveIsNotOwedAgain() {
        // Ritual at 1; the Soldier came back at 2 and was taken: the Ritual isn't owed back.
        var history = List.of(new PastOffer(1, List.of(RITUAL, 98L, 99L), RITUAL), new PastOffer(2, List.of(BLS, 97L, 96L), BLS));
        assertEquals(List.of(), INDEX.due(history));
    }

    @Test
    void ritualsAndTheirMonstersFollowUpEachOther() {
        assertEquals(List.of(RITUAL), INDEX.followUps(BLS));
        assertEquals(List.of(BLS), INDEX.followUps(RITUAL));
    }

    @Test
    void exodiasLimbsBringBackTheHeadAndTheHeadItsLimbs() {
        assertEquals(List.of(LEFT_ARM), INDEX.followUps(EXODIA));
        assertEquals(List.of(EXODIA), INDEX.followUps(LEFT_ARM), "one card names the arm, so it comes back");
    }

    @Test
    void aCardNamedByManyMakesThemLikelyNotGuaranteed() {
        // Three cards name Dark Magician: only one (no release dates here: the lowest id) is guaranteed.
        assertEquals(List.of(KNIVES), INDEX.followUps(DM));
        assertTrue(INDEX.boosted(List.of(DM)).containsAll(Set.of(KNIVES, DMA, DMG)));
        assertEquals(List.of(DM), INDEX.followUps(KNIVES), "the support still brings back what it names");
    }

    @Test
    void selfReferenceBringsBackCopies() {
        assertEquals(List.of(THUNDER), INDEX.followUps(THUNDER));
        assertEquals(ChipKind.COPY, INDEX.chips(THUNDER, List.of(THUNDER)).getFirst().kind());
    }

    @Test
    void namesInQuotesArentTypeMentions() {
        // "Thunder Dragon" in quotes isn't a mention of Thunder monsters.
        assertFalse(INDEX.boosted(List.of(THUNDER)).contains(THUNDER_MONSTER));
    }

    @Test
    void typeSupportWorksBothWaysButSharingATypeAloneDoesnt() {
        assertTrue(INDEX.boosted(List.of(DOZER)).contains(INSECT), "Doom Dozer wants Insects");
        assertTrue(INDEX.boosted(List.of(INSECT)).contains(DOZER), "an Insect makes Insect support likelier");
        assertFalse(INDEX.boosted(List.of(BLS)).contains(PLAIN), "two Warriors aren't a link by themselves");
        var chip = INDEX.chips(DOZER, List.of(INSECT)).getFirst();
        assertEquals(ChipKind.TYPE, chip.kind());
        assertEquals("Insect support", chip.label());
    }

    @Test
    void attributeSupportAndArchetypes() {
        assertTrue(INDEX.boosted(List.of(WATER_FISH)).contains(SALVAGE));
        assertTrue(INDEX.boosted(List.of(SALVAGE)).contains(WATER_FISH));
        assertTrue(INDEX.boosted(List.of(SPY)).contains(GK), "Spy names the archetype");
        assertEquals("Gravekeeper's", INDEX.chips(GK, List.of(SPY)).getFirst().label());
    }

    @Test
    void attributeLinksCanBeLeftOut() {
        // YGO-59: new Gauntlets don't count Attribute links; Type and archetype links still do.
        assertFalse(INDEX.boosted(List.of(WATER_FISH), false).contains(SALVAGE));
        assertFalse(INDEX.boosted(List.of(SALVAGE), false).contains(WATER_FISH));
        assertTrue(INDEX.chips(SALVAGE, List.of(WATER_FISH), false).isEmpty(), "no WATER chip");
        assertFalse(INDEX.chips(SALVAGE, List.of(WATER_FISH)).isEmpty(), "older Gauntlets keep it");
        assertTrue(INDEX.boosted(List.of(INSECT), false).contains(DOZER), "Type support still counts");
        assertTrue(INDEX.boosted(List.of(SPY), false).contains(GK), "archetypes still count");
    }

    @Test
    void followUpsAreDueUntilOfferedAfterTheirTrigger() {
        // Took the Ritual at pick 1; offers 2 and 3 didn't show the Soldier: still due.
        var history = List.of(new PastOffer(1, List.of(RITUAL, 98L, 99L), RITUAL), new PastOffer(2, List.of(97L, 96L, 95L), 97L));
        assertEquals(List.of(BLS), INDEX.due(history));
        // Pick 3 showed it (not taken): delivered.
        var later = new java.util.ArrayList<>(history);
        later.add(new PastOffer(3, List.of(BLS, 94L, 93L), 94L));
        assertEquals(List.of(), INDEX.due(later));
    }

    @Test
    void onlyTheFirstCopyBringsPartnersButEveryCopyBringsAnotherCopy() {
        // Ritual taken at 1, Soldier shown at 2; a second Ritual at 3 doesn't owe the Soldier again.
        var history = List.of(new PastOffer(1, List.of(RITUAL, 98L, 99L), RITUAL), new PastOffer(2, List.of(BLS, 97L, 96L), 97L),
                new PastOffer(3, List.of(RITUAL, 95L, 94L), RITUAL));
        assertEquals(List.of(), INDEX.due(history));
        // Thunder Dragon at 1, shown again at 2 and taken: a third copy is owed.
        var thunder = List.of(new PastOffer(1, List.of(THUNDER, 98L, 99L), THUNDER), new PastOffer(2, List.of(THUNDER, 97L, 96L), THUNDER));
        assertEquals(List.of(THUNDER), INDEX.due(thunder));
    }

    @Test
    void chipsSayWhatTheCardGoesWith() {
        var chips = INDEX.chips(RITUAL, List.of(BLS));
        assertEquals(ChipKind.PARTNER, chips.getFirst().kind());
        assertEquals("Goes with Black Luster Soldier", chips.getFirst().label());
        assertEquals(List.of(), INDEX.chips(PLAIN, List.of(BLS)));
    }

    // ---- the generator's synergy slot ----

    static final List<Long> POOL = LongStream.rangeClosed(100, 400).boxed().toList();

    @Test
    void aDueFollowUpIsAlwaysInTheOfferWhenItFits() {
        var synergy = new OfferGenerator.Synergy(List.of(250L), Set.of(), 3);
        for (int pick = 2; pick < 60; pick++) {
            assertTrue(OfferGenerator.offer(5, pick, 3, POOL, Map.of(), 3, Map.of(), synergy).contains(250L));
        }
        var other = new OfferGenerator.Synergy(List.of(999L), Set.of(), 3);   // not this kind's pool: waits
        assertEquals(3, OfferGenerator.offer(5, 2, 3, POOL, Map.of(), 3, Map.of(), other).size());
    }

    @Test
    void weightingMakesBoostedCardsAboutThatMuchLikelierAndAtMostOnePerOffer() {
        Set<Long> boosted = new HashSet<>(List.of(100L, 101L, 102L));   // 3 of 301 cards
        int seenWeighted = 0, seenPlain = 0, picks = 4000;
        for (int pick = 1; pick <= picks; pick++) {
            List<Long> o = OfferGenerator.offer(9, pick, 3, POOL, Map.of(), 3, Map.of(), new OfferGenerator.Synergy(List.of(), boosted, 3));
            long n = o.stream().filter(boosted::contains).count();
            assertTrue(n <= 1, "at most one boosted card per offer");
            seenWeighted += n;
            seenPlain += OfferGenerator.offer(9, pick, 3, POOL, Map.of(), 3, Map.of()).stream().filter(boosted::contains).count();
        }
        // Plain: 3 slots × 3/301 per offer. Weighted: each slot 9/307 until one lands, so about 3x.
        double ratio = (double) seenWeighted / seenPlain;
        assertTrue(ratio > 2.4 && ratio < 3.4, "weighted / plain = " + ratio);
        Map<Long, Integer> none = new HashMap<>();
        assertEquals(3, OfferGenerator.offer(9, 1, 3, POOL, Map.of(), 3, none, new OfferGenerator.Synergy(List.of(), boosted, 1)).size());
    }

    // ---- helpers ----

    private static CardInfo m(long id, String name, String archetype, String race, String attribute, String text) {
        return new CardInfo(id, name, archetype, race, attribute, text, true);
    }

    @Test
    void aCustomArchetypeLinksItsCardsLikeARealOne() {
        // YGO-66: "Coin toss" isn't a catalog archetype; its cards come from a list.
        var index = new SynergyIndex(List.of(
                m(101, "Time Wizard", null, "Spellcaster", "LIGHT", "Once per turn: You can toss a coin and call it."),
                m(102, "Barrel Dragon", null, "Machine", "DARK", "Once per turn: You can target 1 monster; toss a coin 3 times."),
                s(103, "Second Coin Toss", null, "Once per turn, you can toss the coin(s) again."),
                m(104, "Plain", null, "Warrior", "EARTH", "Nothing.")), Map.of("Coin toss", Set.of("Time Wizard", "Barrel Dragon", "Second Coin Toss")));
        assertEquals(Set.of(101L, 102L, 103L), index.boosted(List.of(101L)), "the other coin-toss cards, and not Plain");
        var chips = index.chips(103, List.of(101L, 102L));
        assertTrue(chips.stream().anyMatch(c -> c.kind() == ChipKind.ARCHETYPE && c.label().equals("Coin toss") && c.detail().contains("2")), chips.toString());
        assertTrue(new SynergyIndex(List.of(m(101, "Time Wizard", null, "Spellcaster", "LIGHT", "x"), m(102, "Barrel Dragon", null, "Machine", "DARK", "x")))
                .boosted(List.of(101L)).isEmpty(), "without the list, nothing links them");
    }

    private static CardInfo s(long id, String name, String archetype, String text) {
        return new CardInfo(id, name, archetype, "Normal", null, text, false);
    }
}
