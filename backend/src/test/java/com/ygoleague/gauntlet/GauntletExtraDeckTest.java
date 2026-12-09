package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.api.explore.CatalogController.CatalogCard;
import com.ygoleague.api.explore.ExploreController;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.OfficialBanListImporter;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.DeckView;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** Extra Deck cards in Gauntlet bundles (YGO-52): free, into a separate Extra Deck, in the .ydk. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.banlists.location=classpath*:fixtures/banlists/**/*.yaml",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-extra-deck/*.yaml"})
@Import(PostgresTestConfig.class)
class GauntletExtraDeckTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    /** 20 cards (11 / 5 / 4), bundles in about 1 offer in 2. */
    static final GauntletSettings WITH_BUNDLES = new GauntletSettings(20, null, null, null, null, null, null, null, null, true, 2);
    static final GauntletSettings WITH_PACKAGES = new GauntletSettings(20, null, null, null, null, null, null, null, true);

    @Autowired GauntletService gauntlets;
    @Autowired GauntletBundles bundles;
    @Autowired CardRatings cardRatings;
    @Autowired OfficialBanListImporter importer;
    @Autowired ExploreController explore;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice;
    long goat;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate gauntlet_card_undraftable");
        cardRatings.reload();
        jdbc.execute("truncate gauntlet_offer, gauntlet_player, gauntlet, ban_list_entry, ban_list_revision, ban_list, "
                + "card_print, card_text_version, card, card_set, catalog_sync, season_rules, season_player, season, "
                + "league_invite, league_member, league, user_identity, app_user restart identity cascade");
        // The fixture ban list's cards (Pot of Greed Forbidden, Sangan and Dark Magician Limited).
        card("Pot of Greed", 55144522L, "spell", "Spell Card");
        card("Sangan", 26202165L, "effect", "Effect Monster");
        card("Dark Magician", 46986414L, "normal", "Normal Monster");
        card("Future Card", 11111111L, "effect", "Effect Monster");
        jdbc.update("update card set tcg_date = '2010-01-01' where name = 'Future Card'");
        card("Thousand-Eyes Restrict", 63519819L, "fusion", "Fusion Monster");
        card("Instant Fusion", 1845204L, "spell", "Spell Card");
        for (int i = 1; i <= 12; i++) card("Monster " + i, 1000 + i, "effect", "Effect Monster");
        for (int i = 1; i <= 6; i++) card("Spell " + i, 2000 + i, "spell", "Spell Card");
        for (int i = 1; i <= 6; i++) card("Trap " + i, 3000 + i, "trap", "Trap Card");
        importer.importAll();
        goat = explore.summary().banLists().getFirst().id();
        alice = new CurrentUser(users.save(new AppUser("Alice")).getId(), "Alice", null, "dev", "alice", false);
    }

    @Test
    void aBundlesExtraDeckCardComesFreeIntoTheExtraDeckAndTheYdk() {
        String id = takeEveryBundle();
        String player = gauntlets.view(id, alice).you().playerId();
        DeckView deck = gauntlets.deck(id, player, alice);
        assertEquals(20, deck.picks().size(), "the fusion used no pick");
        assertTrue(deck.picks().stream().noneMatch(p -> p.card().name().equals("Thousand-Eyes Restrict")), "not in the Main Deck");
        assertEquals(List.of("Thousand-Eyes Restrict"), deck.extraDeck().stream().map(e -> e.card().name()).toList());
        assertEquals("Instant Fusion", deck.extraDeck().getFirst().bundle());

        List<String> lines = gauntlets.ydk(id, player, alice).lines().toList();
        int extra = lines.indexOf("#extra");
        assertEquals(List.of("63519819", "!side"), lines.subList(extra + 1, lines.size()));
        assertEquals(20, extra - 2, "20 Main Deck lines");
    }

    @Test
    void theBundleOfferShowsItsExtraDeckCardsApartAndUsesOnePickPerMainDeckCard() {
        // The bundle fits only a Spell offer (5 of 20), at 1 in 2: one Gauntlet misses it about 1 time in 32, so draft
        // fresh ones until one shows it (all 10 missing: about 1 in 10^15). Picks avoid Instant Fusion itself, whose
        // copies would crowd the bundle out.
        for (int attempt = 0; attempt < 10; attempt++) {
            String id = gauntlets.create(new CreateRequest("Extra " + attempt, CUTOFF, goat, WITH_BUNDLES), alice);
            Optional<OfferView> offer = gauntlets.offer(id, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                if (o.bundle() != null) {
                    assertNotEquals("Only fusions", o.bundle().name(), "a bundle needs a Main Deck card");
                    assertEquals(List.of("Instant Fusion"), o.bundle().cards().stream().map(CatalogCard::name).toList());
                    assertEquals(List.of("Thousand-Eyes Restrict"), o.bundle().extraDeck().stream().map(CatalogCard::name).toList());
                    assertEquals(1, o.bundle().picks());
                    Optional<OfferView> next = gauntlets.pickBundle(id, o.pickNumber(), o.bundle().name(), alice);
                    next.ifPresent(n -> assertEquals(o.pickNumber() + 1, n.pickNumber()));
                    return;
                }
                CatalogCard pick = o.cards().stream().filter(c -> !c.name().equals("Instant Fusion")).findFirst().orElse(o.cards().getFirst());
                offer = gauntlets.pick(id, o.pickNumber(), pick.cardId(), alice);
            }
        }
        throw new AssertionError("at 1 in 2, some offer in 10 Gauntlets held the Instant Fusion bundle");
    }

    @Test
    void aFullExtraDeckGetsNoMoreExtraDeckBundles() {
        String id = gauntlets.create(new CreateRequest("Full", CUTOFF, goat, WITH_BUNDLES), alice);
        long player = jdbc.queryForObject("select id from gauntlet_player", Long.class);
        long fusion = jdbc.queryForObject("select id from card where name = 'Monster 12'", Long.class);
        // 15 Extra Deck cards already (any card id will do for the count).
        for (int i = 0; i < OfferGenerator.EXTRA_DECK_MAX; i++) {
            jdbc.update("insert into gauntlet_extra_card (player_id, card_id, bundle_name, pick_number) values (?, ?, 'Earlier', 1)", player, fusion);
        }
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            assertNull(o.bundle(), "the Extra Deck is full");
            offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
        }
    }

    @Test
    void aStarterBundleIsFiveMainDeckPicksWithItsFusionFree() {
        String id = gauntlets.create(new CreateRequest("Starter", CUTOFF, goat, WITH_PACKAGES), alice);
        OfferView opening = gauntlets.offer(id, alice).orElseThrow();
        var option = opening.packages().stream().filter(p -> p.name().equals("Fusion start")).findFirst().orElseThrow();
        assertEquals(5, option.cards().size());
        assertEquals(List.of("Thousand-Eyes Restrict"), option.extraDeck().stream().map(CatalogCard::name).toList());
        OfferView next = gauntlets.choosePackage(id, "Fusion start", alice).orElseThrow();
        assertEquals(6, next.pickNumber());
        DeckView deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
        assertEquals(5, deck.picks().size());
        assertEquals(List.of("Thousand-Eyes Restrict"), deck.extraDeck().stream().map(e -> e.card().name()).toList());
    }

    @Test
    void starterValidationCountsMainDeckCards() {
        var family = new GauntletBundles.Family("Fusion start", "", List.of(),
                List.of(new GauntletBundles.Variant("Fusion start", null,
                        List.of("Instant Fusion", "Monster 1", "Monster 2", "Monster 3", "Spell 1", "Thousand-Eyes Restrict"), List.of())),
                true, true, "Fusion");
        assertEquals(List.of(), family.problems("Thousand-Eyes Restrict"::equals));
        assertEquals(List.of("A starter bundle has exactly 5 Main Deck cards"), family.problems(n -> false));
        assertEquals(List.of(), family.problems(), "unchecked until the catalog says which cards are Extra Deck");
        var onlyFusions = new GauntletBundles.Family("Only", "", List.of(),
                List.of(new GauntletBundles.Variant("Only", null, List.of("Thousand-Eyes Restrict", "Thousand-Eyes Restrict"), List.of())), true);
        assertEquals(List.of("It needs a Main Deck card"), onlyFusions.problems("Thousand-Eyes Restrict"::equals));
        assertTrue(bundles.all().stream().noneMatch(b -> b.name().equals("Only fusions")), "left out of the draft");
    }

    /** Drafts a whole deck, taking every bundle offered; retries until one was. */
    private String takeEveryBundle() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String id = gauntlets.create(new CreateRequest("Extra", CUTOFF, goat, WITH_BUNDLES), alice);
            boolean took = false;
            Optional<OfferView> offer = gauntlets.offer(id, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                if (o.bundle() != null) {
                    took = true;
                    offer = gauntlets.pickBundle(id, o.pickNumber(), o.bundle().name(), alice);
                } else {
                    offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
                }
            }
            if (took) return id;
        }
        throw new AssertionError("at 1 in 2, some offer held a bundle");
    }

    private void card(String name, long passcode, String frame, String type) {
        jdbc.update("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, array[?]::bigint[], ?, ?, ?, 'Fiend', 'text', '2002-06-01'::date, '{}', 'h')""",
                passcode, name, type, frame);
    }
}
