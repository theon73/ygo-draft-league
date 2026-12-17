package com.ygoleague.gauntlet;

import com.ygoleague.api.explore.CatalogController.CatalogCard;
import com.ygoleague.gauntlet.GauntletService.BundleOption;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletService.PackageOption;
import com.ygoleague.gauntlet.MeasuredPower.Power;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * How the Gauntlet bot drafts (YGO-212, Theo: "tier, then synergy, but measured power within the bot decks is an
 * important variable"): the card's tier, or the card-power sim's suggested tier when it flagged the card; ties by
 * synergy, then measured power; a bundle when its tier beats the best card; the best opening package.
 */
class GauntletBotTest {

    static final MeasuredPower NONE = new MeasuredPower(Map.of());

    @Test
    void theHigherTierWins() {
        OfferView o = offer(Map.of(1L, 2, 2L, 3, 3L, 1), Map.of(), null);
        assertEquals(2L, GauntletBot.choose(o, NONE, 7).cardId());
    }

    @Test
    void aCardTheSimFlaggedCountsAtItsSuggestedTier() {
        OfferView o = offer(Map.of(1L, 2, 2L, 3), Map.of(), null);
        MeasuredPower power = new MeasuredPower(Map.of(101L, new Power(3, true, 0.05), 102L, new Power(1, true, -0.04)));
        // Card 1 (tier 2) measures a tier up and card 2 (tier 3) two down: 3 against 1.
        assertEquals(1L, GauntletBot.choose(o, power, 7).cardId());
        // Not flagged: the evidence isn't strong enough, the tiers stand.
        MeasuredPower weak = new MeasuredPower(Map.of(101L, new Power(3, false, 0.05)));
        assertEquals(2L, GauntletBot.choose(o, weak, 7).cardId());
    }

    @Test
    void theBanListTiersAreNeverMovedByTheSim() {
        // Tiers 4 to 6 come from the ban list; the sim's suggestions only move tiers 1 to 3.
        OfferView o = offer(Map.of(1L, 5, 2L, 3), Map.of(), null);
        MeasuredPower power = new MeasuredPower(Map.of(101L, new Power(1, true, -0.05)));
        assertEquals(1L, GauntletBot.choose(o, power, 7).cardId());
    }

    @Test
    void tiesGoToSynergyThenToMeasuredPower() {
        OfferView linked = offer(Map.of(1L, 2, 2L, 2, 3L, 2), Map.of(3L, 2), null);
        assertEquals(3L, GauntletBot.choose(linked, NONE, 7).cardId(), "two links to the bot's picks");
        OfferView plain = offer(Map.of(1L, 2, 2L, 2, 3L, 2), Map.of(), null);
        MeasuredPower power = new MeasuredPower(Map.of(101L, new Power(2, false, -0.01), 102L, new Power(2, false, 0.03),
                103L, new Power(2, false, 0.01)));
        assertEquals(2L, GauntletBot.choose(plain, power, 7).cardId(), "the best measured improvement when drawn");
    }

    @Test
    void aFullTieIsASeededCoinFlip() {
        OfferView o = offer(Map.of(1L, 2, 2L, 2, 3L, 2), Map.of(), null);
        Map<Long, Integer> seen = new HashMap<>();
        for (long seed = 0; seed < 60; seed++) seen.merge(GauntletBot.choose(o, NONE, seed).cardId(), 1, Integer::sum);
        assertEquals(3, seen.size(), "every tied card comes up: " + seen);
        assertEquals(GauntletBot.choose(o, NONE, 5).cardId(), GauntletBot.choose(o, NONE, 5).cardId(), "the same seed, the same pick");
    }

    @Test
    void aBundleIsTakenWhenItsTierBeatsTheBestCard() {
        BundleOption better = bundle("Rituals", 3);
        assertEquals("Rituals", GauntletBot.choose(offer(Map.of(1L, 2, 2L, 1), Map.of(), better), NONE, 7).bundle());
        BundleOption same = bundle("Rituals", 2);
        OfferView o = offer(Map.of(1L, 2, 2L, 1), Map.of(), same);
        assertNull(GauntletBot.choose(o, NONE, 7).bundle(), "a tie keeps the single card");
        assertEquals(1L, GauntletBot.choose(o, NONE, 7).cardId());
    }

    @Test
    void theOpeningPackageWithTheBestAverageTier() {
        List<PackageOption> packages = List.of(pkg("Zombies", 2.2), pkg("Warriors", 2.8), pkg("Spellcasters", 2.4));
        OfferView o = new OfferView(1, 40, null, List.of(), Map.of(), Map.of(), Map.of(), packages, null, Map.of(), Map.of(), List.of());
        assertEquals("Warriors", GauntletBot.choose(o, NONE, 7).pkg());
    }

    // ---- helpers: card id n has passcode 100 + n

    private static OfferView offer(Map<Long, Integer> tiers, Map<Long, Integer> links, BundleOption bundle) {
        List<CatalogCard> cards = tiers.keySet().stream().sorted().map(GauntletBotTest::card).toList();
        Map<Long, List<SynergyIndex.Chip>> synergy = new HashMap<>();
        links.forEach((id, n) -> synergy.put(id, java.util.Collections.nCopies(n,
                new SynergyIndex.Chip(SynergyIndex.ChipKind.ARCHETYPE, "Zombie", "links"))));
        return new OfferView(5, 40, CardKind.MONSTER, cards, Map.of(), synergy, tiers, null, bundle, Map.of(), Map.of(), List.of());
    }

    private static CatalogCard card(long id) {
        return new CatalogCard(id, "Card " + id, "Effect Monster", null, null, 100 + id, null, null, null, 4, null, null, 1000, 1000);
    }

    private static BundleOption bundle(String name, int tier) {
        return new BundleOption(name, "why", List.of(card(9)), Map.of(9L, tier), tier, 1, List.of(), List.of(), null);
    }

    private static PackageOption pkg(String name, double score) {
        return new PackageOption(name, "strategy", "why", List.of(card(9)), Map.of(), score, List.of());
    }
}
