package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.api.explore.CatalogController.CatalogCard;
import com.ygoleague.api.explore.ExploreController;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.OfficialBanListImporter;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.GauntletView;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletService.Status;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Gauntlet (YGO-43) end to end against Postgres: creating, joining, drafting, visibility, ending. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.banlists.location=classpath*:fixtures/banlists/**/*.yaml",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class GauntletServiceTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    /** 20 cards: 11 monsters, 5 spells, 4 traps (the default proportions for 20). */
    static final GauntletSettings SMALL = new GauntletSettings(20, null, null, null, null, null);

    @Autowired GauntletService gauntlets;
    @Autowired GauntletResults results;
    @Autowired BundleRatings bundleRatings;
    @Autowired CardRatings cardRatings;
    @Autowired OfficialBanListImporter importer;
    @Autowired ExploreController explore;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    Map<String, Long> cardIds = new HashMap<>();
    CurrentUser alice, bob, carol;
    long goat;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate gauntlet_card_undraftable, gauntlet_card_locked");
        cardRatings.reload();
        jdbc.execute("truncate gauntlet_offer, gauntlet_player, gauntlet, ban_list_entry, ban_list_revision, ban_list, "
                + "card_print, card_text_version, card, card_set, catalog_sync, season_rules, season_player, season, "
                + "league_invite, league_member, league, user_identity, app_user restart identity cascade");
        // The fixture list: Pot of Greed Forbidden, Sangan and Dark Magician Limited.
        card("Pot of Greed", 55144522L, "spell");
        card("Sangan", 26202165L, "effect");
        card("Dark Magician", 46986414L, "normal");
        card("Future Card", 11111111L, "effect", "2010-01-01");   // after the cutoff: never offered
        card("Thousand-Eyes Restrict", 63519819L, "fusion");       // Extra Deck: never offered
        for (int i = 1; i <= 8; i++) card("Monster " + i, 1000 + i, "effect");
        for (int i = 1; i <= 6; i++) card("Spell " + i, 2000 + i, "spell");
        for (int i = 1; i <= 6; i++) card("Trap " + i, 3000 + i, "trap");
        card("Ritual Knight", 4001, "ritual", "2002-06-01", "You can Ritual Summon this card with \"Knight Ritual\".");
        card("Knight Ritual", 4002, "spell", "2002-06-01", "This card is used to Ritual Summon \"Ritual Knight\".");
        importer.importAll();
        goat = explore.summary().banLists().getFirst().id();
        alice = user("Alice");
        bob = user("Bob");
        carol = user("Carol");
    }

    @Test
    void theCreatorPlaysAndAnOfferStaysPutUntilPicked() {
        String id = create(alice, SMALL);
        GauntletView v = gauntlets.view(id, alice);
        assertEquals(1, v.players().size());
        assertTrue(v.youOwn());
        assertNull(v.format().banList(), "no ban list in a Gauntlet (YGO-53), even when the request names one");
        assertNotNull(v.joinCode());

        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertEquals(1, first.pickNumber());
        assertEquals(20, first.deckSize());
        assertEquals(3, first.cards().size());
        assertEquals(first, gauntlets.offer(id, alice).orElseThrow(), "reloading shows the same offer");
    }

    @Test
    void aFullDraftFollowsTheProportionsWithNoBanList() {
        // No ban list (YGO-53): Forbidden and Limited cards come like any other, up to 3 copies.
        // Drafts until Pot of Greed (Forbidden on the fixture list) is offered and Sangan (Limited) taken twice.
        boolean potOffered = false;
        long sangans = 0;
        String id = null;
        for (int attempt = 0; attempt < 6 && !(potOffered && sangans >= 2); attempt++) {
            id = create(alice, SMALL);
            Map<CardKind, Integer> kinds = new HashMap<>();
            Optional<OfferView> offer = gauntlets.offer(id, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                assertEquals(3, o.cards().stream().map(CatalogCard::cardId).distinct().count(), "three different cards");
                for (CatalogCard c : o.cards()) {
                    assertEquals(o.kind(), kindOf(c.name()), c.name() + " in a " + o.kind() + " offer");
                    assertFalse(List.of("Future Card", "Thousand-Eyes Restrict").contains(c.name()));
                    assertNull(c.banStatus(), "no ban status shown");
                    if (c.name().equals("Pot of Greed")) potOffered = true;
                }
                kinds.merge(o.kind(), 1, Integer::sum);
                CatalogCard take = o.cards().stream().filter(c -> c.name().equals("Sangan")).findFirst().orElse(o.cards().getFirst());
                offer = gauntlets.pick(id, o.pickNumber(), take.cardId(), alice);
            }
            assertEquals(Map.of(CardKind.MONSTER, 11, CardKind.SPELL, 5, CardKind.TRAP, 4), kinds);
            var deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
            assertEquals(20, deck.picks().size());
            assertTrue(deck.finished());
            Map<String, Long> copies = deck.picks().stream().collect(Collectors.groupingBy(p -> p.card().name(), Collectors.counting()));
            assertTrue(copies.values().stream().allMatch(n -> n <= 3), "never more than 3 copies: " + copies);
            sangans = Math.max(sangans, copies.getOrDefault("Sangan", 0L));
        }
        // Tribute marks (YGO-69): fixture cards have no Level, so none; give Sangan Level 6 and it needs 1.
        String alicePlayer = gauntlets.view(id, alice).you().playerId();
        assertTrue(gauntlets.deck(id, alicePlayer, alice).picks().stream().allMatch(p -> p.tributes() == null));
        jdbc.update("update card set level = 6 where id = ?", cardIds.get("Sangan"));
        gauntlets.deck(id, alicePlayer, alice).picks()
                .forEach(p -> assertEquals(p.card().name().equals("Sangan") ? 1 : null, p.tributes(), p.card().name()));
        assertTrue(potOffered, "a Forbidden card is offered");
        assertTrue(sangans >= 2, "a Limited card can be taken more than once");

        // The only player finished, so the Gauntlet ended by itself.
        assertEquals(Status.ENDED, gauntlets.view(id, alice).status());
        assertTrue(gauntlets.offer(id, alice).isEmpty());
    }

    @Test
    void entirelyRandomOffersMixKinds() {
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null));
        OfferView o = gauntlets.offer(id, alice).orElseThrow();
        assertNull(o.kind());
        assertEquals(3, o.cards().size());
    }

    @Test
    void joiningByLinkAndWhoCanSeeIt() {
        String id = create(alice, SMALL);
        String code = gauntlets.view(id, alice).joinCode();

        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.view(id, bob)), "not a player yet");
        var preview = gauntlets.preview(code, null);   // signed out
        assertEquals("Test Gauntlet", preview.name());
        assertEquals(1, preview.players());
        assertNull(preview.gauntletId());

        assertEquals(id, gauntlets.join(code, bob));
        assertEquals(id, gauntlets.join(code, bob), "joining twice is fine");
        assertEquals(2, gauntlets.view(id, bob).players().size());
        assertEquals(id, gauntlets.preview(code, bob).gauntletId());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.preview("nope", null)));
    }

    @Test
    void privatePicksAreHiddenUntilTheDraftingEnds() {
        String id = create(alice, SMALL);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        String alicePlayer = gauntlets.view(id, alice).you().playerId();
        pickOnce(id, alice);

        assertEquals(1, gauntlets.deck(id, alicePlayer, alice).picks().size(), "your own picks are always yours to see");
        assertFalse(gauntlets.view(id, bob).picksVisible());
        assertEquals(HttpStatus.FORBIDDEN, status(() -> gauntlets.deck(id, alicePlayer, bob)));
        assertEquals(1, gauntlets.view(id, bob).players().getFirst().picks(), "progress is visible, the cards aren't");

        gauntlets.end(id, alice);
        assertTrue(gauntlets.view(id, bob).picksVisible());
        assertEquals(1, gauntlets.deck(id, alicePlayer, bob).picks().size());
    }

    @Test
    void publicPicksCanBeSeenRightAway() {
        String id = create(alice, new GauntletSettings(20, null, null, null, null, true));
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        pickOnce(id, alice);
        assertTrue(gauntlets.view(id, bob).picksVisible());
        assertEquals(1, gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), bob).picks().size());
    }

    @Test
    void itEndsWhenEveryoneHasFinishedOrTheCreatorEndsIt() {
        String id = create(alice, SMALL);
        String code = gauntlets.view(id, alice).joinCode();
        gauntlets.join(code, bob);
        draftAll(id, alice);
        assertEquals(Status.OPEN, gauntlets.view(id, alice).status(), "Bob is still drafting");
        draftAll(id, bob);
        assertEquals(Status.ENDED, gauntlets.view(id, alice).status());
        assertNull(gauntlets.view(id, alice).joinCode(), "the link stops working once it ends");
        assertEquals(HttpStatus.GONE, status(() -> gauntlets.join(code, carol)));

        String early = create(alice, SMALL);
        gauntlets.join(gauntlets.view(early, alice).joinCode(), bob);
        assertEquals(HttpStatus.FORBIDDEN, status(() -> gauntlets.end(early, bob)), "only the creator ends it");
        pickOnce(early, bob);
        gauntlets.end(early, alice);
        assertEquals(Status.ENDED, gauntlets.view(early, bob).status());
        assertTrue(gauntlets.offer(early, bob).isEmpty());
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.pick(early, 2, cardIds.get("Monster 1"), bob)));
        assertEquals(1, gauntlets.deck(early, gauntlets.view(early, bob).you().playerId(), bob).picks().size(),
                "an unfinished deck stays as it was");
    }

    @Test
    void picksMustMatchTheOfferOnTheTable() {
        String id = create(alice, SMALL);
        OfferView o = gauntlets.offer(id, alice).orElseThrow();
        long notOffered = cardIds.values().stream().filter(c -> o.cards().stream().noneMatch(x -> x.cardId() == c)).findFirst().orElseThrow();
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.pick(id, 1, notOffered, alice)));
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.pick(id, 2, o.cards().getFirst().cardId(), alice)));
        gauntlets.pick(id, 1, o.cards().getFirst().cardId(), alice);
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.pick(id, 1, o.cards().getFirst().cardId(), alice)),
                "a second tab can't pick from the same offer again");
    }

    @Test
    void exportsAYdkOfTheMainDeck() {
        String id = create(alice, SMALL);
        draftAll(id, alice);
        String player = gauntlets.view(id, alice).you().playerId();
        String ydk = gauntlets.ydk(id, player, alice);
        List<String> lines = ydk.lines().toList();
        assertEquals("#main", lines.get(1));
        assertEquals(List.of("#extra", "!side"), lines.subList(lines.size() - 2, lines.size()));
        assertEquals(gauntlets.deck(id, player, alice).picks().stream().map(p -> String.valueOf(p.card().passcode())).toList(),
                lines.subList(2, lines.size() - 2));
    }

    @Test
    void everyDeckHasItsOwnDefaultName() {
        String one = create(alice, SMALL), two = create(alice, SMALL);
        gauntlets.join(gauntlets.view(one, alice).joinCode(), bob);
        var a1 = gauntlets.view(one, alice).you();
        var a2 = gauntlets.view(two, alice).you();
        assertEquals("Alice - Gauntlet " + a1.playerId(), a1.deckName(), "no name chosen (as for every deck before YGO-100)");
        assertFalse(a1.deckNameSet());
        assertNotEquals(a1.deckName(), a2.deckName(), "two Gauntlets, two names");
        var b1 = gauntlets.view(one, bob).you();
        assertNotEquals(a1.deckName(), b1.deckName());
        assertEquals(a1.deckName(), gauntlets.deck(one, a1.playerId(), alice).deckName());
    }

    @Test
    void aPlayerNamesTheirOwnDeck() {
        String id = create(alice, SMALL);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        String player = gauntlets.view(id, alice).you().playerId();
        gauntlets.renameDeck(id, "  Frog Stall v2 ", alice);
        var you = gauntlets.view(id, alice).you();
        assertEquals("Frog Stall v2", you.deckName());
        assertTrue(you.deckNameSet());
        assertEquals("Frog Stall v2", gauntlets.deck(id, player, alice).deckName());
        assertTrue(gauntlets.view(id, bob).you().deckName().startsWith("Bob - Gauntlet "), "only your own deck");

        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.renameDeck(id, "a/b", alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.renameDeck(id, "x".repeat(61), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.renameDeck(id, ".hidden", alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.renameDeck(id, "Mine", carol)), "not a player");

        gauntlets.renameDeck(id, " ", alice);
        assertEquals("Alice - Gauntlet " + player, gauntlets.view(id, alice).you().deckName(), "blank: back to the default");

        jdbc.update("update gauntlet set archived_at = now()");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.renameDeck(id, "Late", alice)), "a deleted Gauntlet is read-only");
    }

    @Test
    void settingsStoredBeforeAFieldExistedReadAsDefaults() {
        String id = create(alice, SMALL);
        jdbc.update("update gauntlet set settings = '{}'::jsonb");
        assertEquals(GauntletSettings.defaults(), gauntlets.view(id, alice).settings());
    }

    @Test
    void creatingChecksTheFormatAndSettings() {
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.create(new CreateRequest("", CUTOFF, goat, null), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.create(new CreateRequest("G", null, goat, null), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.create(new CreateRequest("G", LocalDate.of(2001, 1, 1), null, null), alice)),
                "no cards released by then");
        assertEquals(List.of(), gauntlets.mine(alice), "nothing was created");
        String id = gauntlets.create(new CreateRequest("G", CUTOFF, 999L, null), alice);
        assertNull(gauntlets.view(id, alice).format().banList(), "a ban list in the request is ignored (YGO-53)");
    }

    @Test
    void onlyTheCreatorRenamesAGauntlet() {
        String id = create(alice, SMALL);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        gauntlets.rename(id, "  Friday draft ", alice);
        assertEquals("Friday draft", gauntlets.view(id, bob).name());
        assertEquals(HttpStatus.FORBIDDEN, status(() -> gauntlets.rename(id, "Mine now", bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.rename(id, "Not a player", carol)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.rename(id, " ", alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.rename(id, "x".repeat(81), alice)));
    }

    @Test
    void myGauntletsListsTheOnesIPlayIn() {
        String id = create(alice, null);   // all defaults
        pickOnce(id, alice);
        var mine = gauntlets.mine(alice);
        assertEquals(1, mine.size());
        assertEquals(id, mine.getFirst().id());
        assertEquals(40, mine.getFirst().deckSize());
        assertEquals(1, mine.getFirst().yourPicks());
        assertEquals(List.of(), gauntlets.mine(bob));
    }

    @Test
    void takingHalfAPairBringsTheOtherHalfInItsNextOffer() {
        // A pair that names each other but isn't bundle-only: since YGO-73 a Ritual pair never comes loose at all.
        card("Oath Knight", 4101, "effect", "2002-06-01", "If you control \"Knight's Oath\", this card gains 1000 ATK.");
        card("Knight's Oath", 4102, "spell", "2002-06-01", "Equip only to \"Oath Knight\". It cannot be destroyed by battle.");
        String id = create(alice, new GauntletSettings(20, null, null, null, null, null, true, null));
        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        // Put the half of the pair that fits this offer's kind on the table, and take it.
        boolean spell = first.kind() == CardKind.SPELL;
        long taken = cardIds.get(spell ? "Knight's Oath" : "Oath Knight");
        long partner = cardIds.get(spell ? "Oath Knight" : "Knight's Oath");
        CardKind partnerKind = spell ? CardKind.MONSTER : CardKind.SPELL;
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1",
                taken, cardIds.get("Monster 1"), cardIds.get("Spell 1"));
        Optional<OfferView> offer = gauntlets.pick(id, 1, taken, alice);
        while (offer.orElseThrow().kind() != partnerKind) {
            assertFalse(offer.get().cards().stream().anyMatch(c -> c.cardId() == partner), "not in another kind's offer");
            offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), alice);
        }
        OfferView next = offer.get();
        assertTrue(next.cards().stream().anyMatch(c -> c.cardId() == partner), "the partner is in the next " + partnerKind + " offer");
        var chips = next.synergy().get(partner);
        assertEquals(SynergyIndex.ChipKind.PARTNER, chips.getFirst().kind());
        assertEquals("Goes with " + (spell ? "Knight's Oath" : "Oath Knight"), chips.getFirst().label());
    }

    @Test
    void offersAndDecksCarryTiersAndTheDeckScoreIsTheirAverage() {
        // Sangan (passcode 26202165) is tier 5 in the real ratings file; the test-only cards are unrated.
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null));
        gauntlets.offer(id, alice).orElseThrow();
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1",
                cardIds.get("Sangan"), cardIds.get("Monster 1"), cardIds.get("Spell 1"));
        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertEquals(Map.of(cardIds.get("Sangan"), 5), first.tiers());
        gauntlets.pick(id, 1, cardIds.get("Sangan"), alice);
        var deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
        assertEquals(5, deck.picks().getFirst().tier());
        assertEquals(5.0, deck.score());
        String empty = create(bob, SMALL);
        assertNull(gauntlets.deck(empty, gauntlets.view(empty, bob).you().playerId(), bob).score(), "no picks, no score");
    }

    // ---- packages (YGO-44) ----

    static final GauntletSettings SMALL_WITH_PACKAGES = new GauntletSettings(20, null, null, null, null, null, null, null, true);

    @Test
    void theDraftOpensWithThreePackagesThatFitTheFormat() {
        String id = create(alice, SMALL_WITH_PACKAGES);
        OfferView opening = gauntlets.offer(id, alice).orElseThrow();
        assertNotNull(opening.packages());
        // Left out: 5 traps don't fit a 20-card deck's 4 trap picks; a card after the cutoff. With no ban
        // list (YGO-53), the Forbidden card and two copies of a Limited one fit.
        Set<String> offered = opening.packages().stream().map(GauntletService.PackageOption::name).collect(Collectors.toSet());
        assertEquals(3, offered.size());
        assertTrue(Set.of("Knight Ritual", "Beatdown", "Spells", "Forbidden", "Too many Sangans").containsAll(offered), offered.toString());
        assertEquals(3, opening.packages().stream().map(GauntletService.PackageOption::strategy).distinct().count());
        assertEquals(opening, gauntlets.offer(id, alice).orElseThrow(), "reloading shows the same packages");
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.pick(id, 1, cardIds.get("Monster 1"), alice)), "choose a package first");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.choosePackage(id, "All traps", alice)));
    }

    @Test
    void thePackageIsTheFirstPicksAndTheRestFillTheProportions() {
        // Five starters fit (YGO-53: no ban list), three are offered: start Gauntlets until Knight Ritual is one.
        String found = null;
        for (int attempt = 0; attempt < 30 && found == null; attempt++) {
            String candidate = create(alice, SMALL_WITH_PACKAGES);
            if (gauntlets.offer(candidate, alice).orElseThrow().packages().stream().anyMatch(p -> p.name().equals("Knight Ritual"))) found = candidate;
        }
        assertNotNull(found, "Knight Ritual is offered in some opening");
        String id = found;
        OfferView next = gauntlets.choosePackage(id, "Knight Ritual", alice).orElseThrow();
        assertNull(next.packages());
        assertEquals(6, next.pickNumber());
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.choosePackage(id, "Beatdown", alice)), "only once");

        Map<CardKind, Integer> kinds = new HashMap<>();
        Optional<OfferView> offer = Optional.of(next);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            kinds.merge(o.kind(), 1, Integer::sum);
            assertTrue(o.cards().stream().noneMatch(c -> c.name().equals("Ritual Knight") || c.name().equals("Knight Ritual")),
                    "exclusive cards only come in packages");
            offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
        }
        // The package had 3 monsters (Ritual Knight, Monster 1 and 2) and 2 spells: 11 / 5 / 4 minus those.
        assertEquals(Map.of(CardKind.MONSTER, 8, CardKind.SPELL, 3, CardKind.TRAP, 4), kinds);
        var deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
        assertEquals(20, deck.picks().size());
        assertEquals("Knight Ritual", deck.packageName());
        assertEquals(List.of("Ritual Knight", "Knight Ritual", "Monster 1", "Monster 2", "Spell 1"),
                deck.picks().subList(0, 5).stream().map(p -> p.card().name()).toList());
    }

    // ---- fair starters and a tier range (YGO-72) ----

    static GauntletSettings startersWith(Boolean fair, Integer min, Integer max) {
        return new GauntletSettings(20, null, null, null, null, null, null, null, true, null, null, null, null, fair, min, max);
    }

    @Test
    void inAFairGauntletEveryPlayerHasAStarterAtTheSameTier() {
        String id = create(alice, startersWith(true, null, null));
        String code = gauntlets.view(id, alice).joinCode();
        gauntlets.join(code, bob);
        gauntlets.join(code, carol);
        List<Set<Integer>> groups = new ArrayList<>();
        for (CurrentUser u : List.of(alice, bob, carol)) {
            List<GauntletService.PackageOption> opening = gauntlets.offer(id, u).orElseThrow().packages();
            assertEquals(3, opening.size());
            groups.add(opening.stream().map(p -> StarterChoice.Starter.group(p.score() == null ? 2.0 : p.score())).collect(Collectors.toSet()));
        }
        Set<Integer> shared = new java.util.HashSet<>(groups.getFirst());
        groups.forEach(shared::retainAll);
        assertFalse(shared.isEmpty(), "a tier every player has a starter of: " + groups);
    }

    @Test
    void aStarterRangeLimitsTheChoiceAndOneTooNarrowIsRefused() {
        // Find the fixture starters' tiers from an unlimited opening, then ask for only the highest of them.
        List<GauntletService.PackageOption> any = gauntlets.offer(create(alice, startersWith(false, null, null)), alice).orElseThrow().packages();
        int top = any.stream().mapToInt(p -> (int) Math.round(p.score() == null ? 2.0 : p.score())).max().orElseThrow();
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> create(alice, startersWith(true, 6, 6))), "no fixture starter is tier 6");
        // Odds only on tier 1, with tier 1 out of range: nothing can be drawn, so it's refused (the message is StarterChoiceTest's).
        GauntletSettings zero = new GauntletSettings(20, null, null, null, null, null, null, null, true, null, null, null, null, true, 2, null,
                new GauntletSettings.StarterOdds(100, 0, 0, 0, 0));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> create(alice, zero)));
        String all = create(alice, startersWith(true, 1, 6));
        assertEquals(3, gauntlets.offer(all, alice).orElseThrow().packages().size(), "the whole range is no limit");
        try {
            String high = create(alice, startersWith(false, top, null));
            assertTrue(gauntlets.offer(high, alice).orElseThrow().packages().stream()
                    .allMatch(p -> Math.round(p.score() == null ? 2.0 : p.score()) >= top));
        } catch (org.springframework.web.server.ResponseStatusException e) {
            assertTrue(e.getReason().startsWith("Only "), e.getReason());
        }
    }

    @Test
    void bundleOnlyCardsNeverComeLooseEvenWithPackagesAndBundlesOff() {
        // Ritual Knight and Knight Ritual only work together: without packages or bundles they'd be dead (YGO-73).
        String id = create(alice, SMALL);
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            assertTrue(o.cards().stream().noneMatch(c -> c.name().equals("Ritual Knight") || c.name().equals("Knight Ritual")), o.cards().toString());
            offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
        }
    }

    @Test
    void gauntletsWithoutPackagesStartWithCards() {
        String id = create(alice, SMALL);
        assertNull(gauntlets.offer(id, alice).orElseThrow().packages());
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.choosePackage(id, "Beatdown", alice)));
    }

    @Test
    void synergyIsOffUnlessChosen() {
        assertFalse(gauntlets.view(create(alice, SMALL), alice).settings().synergy());
        String id = create(alice, new GauntletSettings(20, null, null, null, null, null, false, null));
        assertFalse(gauntlets.view(id, alice).settings().synergy());
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(20, null, null, null, null, null, true, 11),
                "rejected while reading the request, so the API answers 400");
    }

    // ---- bundles (YGO-47) ----

    /** 20 cards, bundles in about 1 in 2 offers (so a draft is all but certain to see some). */
    static final GauntletSettings SMALL_WITH_BUNDLES = new GauntletSettings(20, null, null, null, null, null, null, null, null, true, 2);

    @Test
    void aBundleCountsAsOnePickPerCardAndTheDeckStillEndsAtTheProportions() {
        int bundlesTaken = 0;
        for (int attempt = 0; attempt < 5 && bundlesTaken == 0; attempt++) {
            String id = create(alice, SMALL_WITH_BUNDLES);
            Optional<OfferView> offer = gauntlets.offer(id, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                assertEquals(SMALL_WITH_BUNDLES.offerSize(), o.cards().size() + (o.bundle() == null ? 0 : 1), "a bundle takes one of the 3 places");
                for (CatalogCard c : o.cards()) {
                    assertFalse(List.of("Ritual Knight", "Knight Ritual", "Trap 6").contains(c.name()), c.name() + " only comes in bundles");
                }
                if (o.bundle() != null) {
                    GauntletService.BundleOption b = o.bundle();
                    assertNotEquals("From the future", b.name());
                    assertTrue(b.cards().stream().anyMatch(c -> kindOf(c.name()) == o.kind()), b.name() + " fits a " + o.kind() + " offer");
                    assertTrue(o.pickNumber() + b.picks() - 1 <= 20, "never more picks than are left");
                    assertEquals(b.cards().size(), b.picks());
                    offer = gauntlets.pickBundle(id, o.pickNumber(), b.name(), alice);
                    offer.ifPresent(next -> assertEquals(o.pickNumber() + b.picks(), next.pickNumber(), "the bundle used " + b.picks() + " picks"));
                    bundlesTaken++;
                } else {
                    offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
                }
            }
            var deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
            assertEquals(20, deck.picks().size());
            assertTrue(deck.finished());
            assertEquals(Map.of(CardKind.MONSTER, 11L, CardKind.SPELL, 5L, CardKind.TRAP, 4L),
                    deck.picks().stream().collect(Collectors.groupingBy(p -> kindOf(p.card().name()), Collectors.counting())),
                    "bundle cards use slots of their own kinds");
            assertTrue(deck.picks().stream().filter(p -> p.bundle() != null).allMatch(p -> p.tier() != null), "bundle cards carry the bundle's tier");
            Map<String, Long> copies = deck.picks().stream().collect(Collectors.groupingBy(p -> p.card().name(), Collectors.counting()));
            assertTrue(copies.values().stream().allMatch(n -> n <= 3), "copy limits hold with bundles: " + copies);
        }
        assertTrue(bundlesTaken > 0, "at 1 in 2, some offer held a bundle");
    }

    // ---- bundle families (YGO-50) ----

    @Test
    void eachBundleComesAtMostOncePerDeck() {
        // Take every bundle offered: none comes twice, though bundles sharing cards ("Spell combo / Pair" and "/ Double") can both come.
        for (int attempt = 0; attempt < 8; attempt++) {
            String id = create(alice, SMALL_WITH_BUNDLES);
            List<String> taken = new ArrayList<>();
            Optional<OfferView> offer = gauntlets.offer(id, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                if (o.bundle() != null) {
                    taken.add(o.bundle().name());
                    offer = gauntlets.pickBundle(id, o.pickNumber(), o.bundle().name(), alice);
                } else {
                    offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
                }
            }
            assertEquals(taken.stream().distinct().count(), taken.size(), "once per deck: " + taken);
            var deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
            Map<String, Long> copies = deck.picks().stream().collect(Collectors.groupingBy(p -> p.card().name(), Collectors.counting()));
            assertTrue(copies.values().stream().allMatch(n -> n <= 3), "a bundle never takes a card past 3: " + copies);
            assertEquals(20, deck.picks().size(), "trimmed bundles still end the deck at its size");
        }
    }

    @Test
    void withPowerTiersABundleOnlyComesInOffersOfItsGroup() {
        jdbc.execute("truncate gauntlet_bundle_rating");
        // "Spell combo / Double" is premium; every other bundle is unrated, which seeds at playable here.
        jdbc.update("insert into gauntlet_bundle_rating (rating_set, bundle_name, tier) values ('test', 'Spell combo / Double', 5)");
        bundleRatings.reload();
        try {
            var playableOnly = new GauntletSettings.TierMix(0, 100, 0, 0, 0);
            var premiumOnly = new GauntletSettings.TierMix(0, 0, 0, 100, 0);
            Set<String> inPlayable = new HashSet<>(), inPremium = new HashSet<>();
            for (int attempt = 0; attempt < 6; attempt++) {
                inPlayable.addAll(bundlesOffered(new GauntletSettings(20, null, null, null, null, null, null, null, null, true, 2, playableOnly)));
                inPremium.addAll(bundlesOffered(new GauntletSettings(20, null, null, null, null, null, null, null, null, true, 2, premiumOnly)));
            }
            assertFalse(inPlayable.contains("Spell combo / Double"), "a premium variant never comes in a playable offer: " + inPlayable);
            assertTrue(inPlayable.contains("Spell combo / Pair"), "its playable sibling does: " + inPlayable);
            assertEquals(Set.of("Spell combo / Double"), inPremium, "only the premium bundle comes in premium offers");
        } finally {
            jdbc.execute("truncate gauntlet_bundle_rating");
            bundleRatings.reload();
        }
    }

    /** Bundles offered in a whole draft that never takes one. */
    private Set<String> bundlesOffered(GauntletSettings settings) {
        String id = create(alice, settings);
        Set<String> seen = new HashSet<>();
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            if (o.bundle() != null) seen.add(o.bundle().name());
            if (o.cards().isEmpty()) {
                offer = gauntlets.pickBundle(id, o.pickNumber(), o.bundle().name(), alice);
            } else {
                offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
            }
        }
        return seen;
    }

    @Test
    void onlyTheOffersBundleCanBeTaken() {
        String id = create(alice, SMALL_WITH_BUNDLES);
        OfferView o = gauntlets.offer(id, alice).orElseThrow();
        String wrong = o.bundle() != null && o.bundle().name().equals("Trap pair") ? "Knight Ritual pair" : "Trap pair";
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.pickBundle(id, o.pickNumber(), wrong, alice)));
        assertEquals(HttpStatus.CONFLICT, status(() -> gauntlets.pickBundle(id, o.pickNumber() + 1, "Trap pair", alice)), "a stale offer");
    }

    @Test
    void gauntletsWithoutBundlesNeverOfferThem() {
        String id = create(alice, SMALL);
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        while (offer.isPresent()) {
            assertNull(offer.get().bundle());
            offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), alice);
        }
    }

    // ---- helpers ----

    @Test
    void anUndraftableCardIsNeverOffered() {
        // Sangan is in the real ratings file; marked undraftable, a whole entirely-random draft never shows it.
        cardRatings.markUndraftable("tcg-2008-03", 26202165L, true, alice);
        try {
            for (int attempt = 0; attempt < 3; attempt++) {
                String id = create(alice, new GauntletSettings(20, null, false, null, null, null));
                Optional<OfferView> offer = gauntlets.offer(id, alice);
                while (offer.isPresent()) {
                    OfferView o = offer.get();
                    assertTrue(o.cards().stream().noneMatch(c -> c.name().equals("Sangan")), "pick " + o.pickNumber());
                    offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
                }
            }
        } finally {
            jdbc.execute("truncate gauntlet_card_undraftable");
            cardRatings.reload();
        }
    }

    // ---- unlock rules (YGO-54): the fixture rules unlock Sangan and Thousand Knives with Dark Magician ----

    @Test
    void aLockedCardComesOnlyOnceItsRuleIsMetAndAtMostOneUnlockedCardPerOffer() {
        // Every offer is a top one (tiers 4-6). Top cards in this pool: Sangan (5) and Pot of Greed (6), and
        // Thousand Knives (1) once Dark Magician moves it to 6. The group is short, so all its cards are offered.
        card("Thousand Knives", 63391643L, "spell", "2002-06-01", "If you control \"Dark Magician\": destroy 1 monster.");
        cardRatings.markLocked("tcg-2008-03", 26202165L, true, alice);
        var mix = new GauntletSettings.TierMix(0, 0, 0, 100, 0);
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null, null, null, null, null, null, mix));
        long sangan = cardIds.get("Sangan"), knives = cardIds.get("Thousand Knives"), dm = cardIds.get("Dark Magician");

        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertTrue(first.cards().stream().anyMatch(c -> c.name().equals("Pot of Greed")), "the top card is offered");
        assertFalse(first.cards().stream().anyMatch(c -> c.cardId() == sangan), "Sangan is locked");
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1", dm, cardIds.get("Monster 1"), knives);
        OfferView withDm = gauntlets.offer(id, alice).orElseThrow();
        assertEquals(List.of("Sangan", "Thousand Knives"), withDm.unlocks().get(dm), "what taking it would unlock");
        assertEquals(1, withDm.tiers().get(knives), "still filler");

        OfferView next = gauntlets.pick(id, 1, dm, alice).orElseThrow();
        List<Long> unlocked = next.cards().stream().map(CatalogCard::cardId).filter(c -> c == sangan || c == knives).toList();
        assertEquals(1, unlocked.size(), "exactly one unlocked card: " + next.cards());
        long card = unlocked.getFirst();
        assertEquals("Dark Magician", next.unlockedBy().get(card));
        assertEquals(card == sangan ? 5 : 6, next.tiers().get(card), "at its unlocked tier");
        assertTrue(next.cards().stream().anyMatch(c -> c.name().equals("Pot of Greed")));
    }

    @Test
    void withUnlockRulesOffNothingUnlocksAndNoChipSaysSo() {
        // As aLockedCardComes…, but with unlock rules off (YGO-73, Pure random): Dark Magician unlocks nothing.
        card("Thousand Knives", 63391643L, "spell", "2002-06-01", "If you control \"Dark Magician\": destroy 1 monster.");
        cardRatings.markLocked("tcg-2008-03", 26202165L, true, alice);
        var mix = new GauntletSettings.TierMix(0, 0, 0, 100, 0);
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null, null, null, null, null, null, mix).withoutUnlocks());
        long sangan = cardIds.get("Sangan"), knives = cardIds.get("Thousand Knives"), dm = cardIds.get("Dark Magician");
        gauntlets.offer(id, alice).orElseThrow();   // makes the first offer, to put Dark Magician in
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1", dm, cardIds.get("Monster 1"), knives);
        OfferView withDm = gauntlets.offer(id, alice).orElseThrow();
        assertTrue(withDm.unlocks().isEmpty(), "no unlock chips: " + withDm.unlocks());
        assertTrue(withDm.locks().isEmpty());
        Optional<OfferView> offer = gauntlets.pick(id, 1, dm, alice);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            assertTrue(o.unlockedBy().isEmpty() && o.unlocks().isEmpty());
            assertFalse(o.cards().stream().anyMatch(c -> c.cardId() == sangan), "Sangan stays locked");
            offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
        }
    }

    @Test
    void aGuaranteedCardComesInTheNextOfferOfItsKindOnceItsRuleIsMet() {
        // The fixture: Rainbow Dragon (locked here) is guaranteed once Dark Magician is held (YGO-63).
        card("Rainbow Dragon", 79856792L, "effect");
        cardRatings.markUndraftable("tcg-2008-03", 79856792L, false, alice);
        cardRatings.markLocked("tcg-2008-03", 79856792L, true, alice);
        String id = create(alice, SMALL);   // balanced: offers have a kind, and Rainbow Dragon is a Monster
        long rainbow = cardIds.get("Rainbow Dragon"), dm = cardIds.get("Dark Magician");

        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertFalse(first.cards().stream().anyMatch(c -> c.cardId() == rainbow), "locked until its rule is met");
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1", dm, cardIds.get("Monster 1"), cardIds.get("Monster 2"));
        OfferView next = gauntlets.pick(id, 1, dm, alice).orElseThrow();
        while (next.kind() != CardKind.MONSTER) {
            assertFalse(next.cards().stream().anyMatch(c -> c.cardId() == rainbow), "only offers of its kind");
            next = gauntlets.pick(id, next.pickNumber(), next.cards().getFirst().cardId(), alice).orElseThrow();
        }
        OfferView monsters = next;
        assertTrue(monsters.cards().stream().anyMatch(c -> c.cardId() == rainbow), "guaranteed in the next Monster offer: " + monsters.cards());
        assertEquals("Dark Magician", monsters.unlockedBy().get(rainbow));
    }

    @Test
    void aPickCountsAtItsTierWhenTakenAndTheDeckIsRescoredAtTheEnd() {
        card("Thousand Knives", 63391643L, "spell", "2002-06-01", "If you control \"Dark Magician\": destroy 1 monster.");
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null));
        long knives = cardIds.get("Thousand Knives"), dm = cardIds.get("Dark Magician");
        gauntlets.offer(id, alice).orElseThrow();
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1", knives, cardIds.get("Monster 1"), dm);
        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertEquals(List.of("Thousand Knives"), first.unlocks().get(dm), "Sangan isn't locked, so its rule changes nothing");
        assertNull(first.unlocks().get(knives));
        gauntlets.pick(id, 1, knives, alice);
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 2", dm, cardIds.get("Monster 1"), knives);
        OfferView third = gauntlets.pick(id, 2, dm, alice).orElseThrow();
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 3", knives, cardIds.get("Monster 1"), cardIds.get("Spell 1"));
        third = gauntlets.offer(id, alice).orElseThrow();
        assertEquals(6, third.tiers().get(knives), "unlocked: tier 6 from now on");
        assertEquals("Dark Magician", third.unlockedBy().get(knives));

        String me = gauntlets.view(id, alice).you().playerId();
        var during = gauntlets.deck(id, me, alice).picks().getFirst();
        assertEquals(1, during.tier(), "taken before Dark Magician: filler while drafting");
        assertNull(during.unlockedBy());
        gauntlets.end(id, alice);
        var after = gauntlets.deck(id, me, alice);
        assertEquals(6, after.picks().getFirst().tier(), "rescored from the whole deck at the end");
        assertEquals("Dark Magician", after.picks().getFirst().unlockedBy());
    }

    @Test
    void lockedArchetypeCardsShowOnceThePlayerHasOneOfItsMonsters() {
        // The fixture: Pot of Greed unlocks with 2 monsters named "Monster ...".
        cardRatings.markLocked("tcg-2008-03", 55144522L, true, alice);
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null));
        gauntlets.offer(id, alice).orElseThrow();
        jdbc.update("update gauntlet_offer set card_ids = array[?, ?, ?]::bigint[] where pick_number = 1",
                cardIds.get("Monster 1"), cardIds.get("Monster 2"), cardIds.get("Spell 1"));
        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertTrue(first.locks().isEmpty(), "nothing shown before the player has one");
        OfferView next = gauntlets.pick(id, 1, cardIds.get("Monster 1"), alice).orElseThrow();
        assertEquals(List.of(new GauntletService.LockProgress("Monster", 1, 2, List.of("Pot of Greed"))), next.locks());
    }

    @Test
    void aLockedBundleComesOnlyOnceTheDeckHoldsWhatItNeeds() {
        // The fixture's "Locked pair" waits for Dark Magician.
        for (int attempt = 0; attempt < 3; attempt++) {
            String id = create(alice, SMALL_WITH_BUNDLES);
            Optional<OfferView> offer = gauntlets.offer(id, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                assertTrue(o.bundle() == null || !o.bundle().name().equals("Locked pair"), "not before Dark Magician");
                long take = o.cards().stream().map(CatalogCard::cardId).filter(c -> c != cardIds.get("Dark Magician")).findFirst()
                        .orElse(o.cards().getFirst().cardId());
                offer = gauntlets.pick(id, o.pickNumber(), take, alice);
            }
        }
        boolean seen = false;
        for (int attempt = 0; attempt < 8 && !seen; attempt++) {
            String id = create(alice, SMALL_WITH_BUNDLES);
            gauntlets.offer(id, alice).orElseThrow();
            long dm = cardIds.get("Dark Magician");
            jdbc.update("update gauntlet_offer set card_ids = array[?, ?]::bigint[] where pick_number = 1 and player_id = "
                    + "(select max(id) from gauntlet_player)", dm, cardIds.get("Monster 1"));
            OfferView first = gauntlets.offer(id, alice).orElseThrow();
            assertTrue(first.unlocks().get(dm).contains("the Locked pair bundle"), "taking it would unlock the bundle");
            Optional<OfferView> offer = gauntlets.pick(id, 1, dm, alice);
            while (offer.isPresent()) {
                OfferView o = offer.get();
                if (o.bundle() != null && o.bundle().name().equals("Locked pair")) {
                    assertEquals("Dark Magician", o.bundle().unlockedBy());
                    seen = true;
                    break;
                }
                offer = gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), alice);
            }
        }
        assertTrue(seen, "with Dark Magician, the locked bundle comes");
    }

    @Test
    void withoutRulesForItsCardsADraftIsUnchanged() {
        // No locks and no Thousand Knives in the catalog: the fixture rules change nothing, and offers carry no unlock data.
        String id = create(alice, SMALL);
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        while (offer.isPresent()) {
            assertTrue(offer.get().unlockedBy().isEmpty());
            assertTrue(offer.get().locks().isEmpty());
            offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), alice);
        }
    }

    // ---- deleting (YGO-49) ----

    @Test
    void onlyTheCreatorCanDeleteAndItTakesEveryDeckWithIt() {
        String id = create(alice, SMALL);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        pickOnce(id, alice);
        pickOnce(id, bob);
        assertTrue(gauntlets.mine(alice).getFirst().youOwn(), "the list offers the creator a Delete button");
        assertFalse(gauntlets.mine(bob).getFirst().youOwn());
        assertEquals(HttpStatus.FORBIDDEN, status(() -> gauntlets.delete(id, bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.delete(id, carol)), "not a player: as if it didn't exist");

        gauntlets.delete(id, alice);
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.view(id, alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.view(id, bob)));
        assertTrue(gauntlets.mine(bob).isEmpty());
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_offer", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_player", Integer.class));
    }

    @Test
    void onceAResultIsRecordedDeletingKeepsItForItsPlayersUnderPast() {
        String id = create(alice, SMALL);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        draftAll(id, alice);
        assertFalse(gauntlets.view(id, alice).keptOnDelete(), "still drafting: deleted outright");
        draftAll(id, bob);
        assertFalse(gauntlets.view(id, alice).keptOnDelete(), "drafting ended, no results: still deleted outright (YGO-96)");
        results.report(id, new GauntletResults.ReportRequest(gauntlets.view(id, bob).you().playerId(), 2, 1), alice);
        assertTrue(gauntlets.view(id, alice).keptOnDelete(), "a result is recorded: kept");
        assertTrue(gauntlets.mine(alice).getFirst().keptOnDelete());

        gauntlets.delete(id, alice);
        var row = gauntlets.mine(bob).getFirst();
        assertTrue(row.archived());
        assertEquals(GauntletService.ListTab.PAST, row.tab());
        GauntletView v = gauntlets.view(id, bob);
        assertNotNull(v.archivedAt());
        assertEquals(20, gauntlets.deck(id, v.you().playerId(), bob).picks().size(), "decks can still be read");
        assertTrue(gauntlets.offer(id, bob).isEmpty());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.view(id, carol)));
        assertEquals(40, jdbc.queryForObject("select count(*) from gauntlet_offer where chosen_card_id is not null", Integer.class),
                "picks are kept for stats");
    }

    /** YGO-96: a test draft nobody plays can be removed completely, even after its drafting has ended. */
    @Test
    void anEndedGauntletWithNoResultsIsDeletedOutright() {
        String id = create(alice, SMALL);
        draftAll(id, alice);   // alone, so finishing ends the drafting
        assertEquals(GauntletService.Status.ENDED, gauntlets.view(id, alice).status());
        gauntlets.delete(id, alice);
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_offer", Integer.class), "its picks go with it");
    }

    @Test
    void yourGauntletsAreSortedIntoTabs() {
        String drafting = create(alice, SMALL);
        String done = create(alice, SMALL);
        draftAll(done, alice);   // alone, so finishing ends the drafting
        var tabs = gauntlets.mine(alice).stream().collect(Collectors.toMap(GauntletService.GauntletSummary::id,
                GauntletService.GauntletSummary::tab));
        assertEquals(GauntletService.ListTab.ACTIVE, tabs.get(drafting));
        assertEquals(GauntletService.ListTab.DRAFTED, tabs.get(done), "just ended: still Drafted");

        jdbc.update("update gauntlet set ended_at = now() - interval '4 days' where status = 'ENDED'");
        assertEquals(GauntletService.ListTab.PAST, gauntlets.mine(alice).stream().filter(g -> g.id().equals(done)).findFirst()
                .orElseThrow().tab(), "quiet for 3 days: Past");
    }

    @Test
    void theTabRule() {
        java.time.Instant now = java.time.Instant.parse("2026-12-03T12:00:00Z");
        java.time.Duration three = java.time.Duration.ofDays(3);
        java.time.Instant fourAgo = now.minus(java.time.Duration.ofDays(4));
        java.time.Instant dayAgo = now.minus(java.time.Duration.ofDays(1));
        assertEquals(GauntletService.ListTab.ACTIVE, GauntletService.tab(Status.OPEN, false, false, 0, null, null, now, three));
        assertEquals(GauntletService.ListTab.DRAFTED, GauntletService.tab(Status.OPEN, true, false, 0, null, null, now, three),
                "your deck is done, others still drafting");
        assertEquals(GauntletService.ListTab.TO_CONFIRM, GauntletService.tab(Status.ENDED, true, false, 1, fourAgo, null, now, three));
        assertEquals(GauntletService.ListTab.PAST, GauntletService.tab(Status.ENDED, true, false, 0, fourAgo, null, now, three));
        assertEquals(GauntletService.ListTab.DRAFTED, GauntletService.tab(Status.ENDED, true, false, 0, fourAgo, dayAgo, now, three),
                "a recent result keeps it in Drafted");
        assertEquals(GauntletService.ListTab.PAST, GauntletService.tab(Status.ENDED, false, false, 0, fourAgo, null, now, three),
                "ended early with your deck unfinished");
        assertEquals(GauntletService.ListTab.PAST, GauntletService.tab(Status.OPEN, false, true, 2, null, null, now, three),
                "archived is always Past");
    }

    // ---- power-tier offers (YGO-49) ----

    @Test
    void aGuaranteedPremiumOfferHoldsThePremiumCards() {
        // Sangan is tier 5 (premium) in the real ratings file, and the only premium card in this pool that the
        // ban list allows; the test-only cards are unrated, which counts as playable.
        var mix = new GauntletSettings.TierMix(0, 100, 0, 0, 2);
        String id = create(alice, new GauntletSettings(20, null, false, null, null, null, null, null, null, null, null, mix));
        long sangan = cardIds.get("Sangan");
        for (int pick = 1; pick <= 6; pick++) {
            OfferView o = gauntlets.offer(id, alice).orElseThrow();
            List<Long> offered = o.cards().stream().map(CatalogCard::cardId).toList();
            assertEquals(3, offered.size());
            assertEquals(pick % 2 == 0, offered.contains(sangan), "pick " + pick + ": " + offered);
            gauntlets.pick(id, pick, offered.stream().filter(c -> c != sangan).findFirst().orElseThrow(), alice);
        }
    }

    @Test
    void gauntletsWithoutATierMixDraftFromTheWholePool() {
        assertNull(gauntlets.view(create(alice, SMALL), alice).settings().tierMix());
        String id = create(alice, new GauntletSettings(20, null, null, null, null, null, null, null, null, null, null,
                GauntletSettings.TierMix.BALANCED));
        draftAll(id, alice);
        assertEquals(20, gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice).picks().size());
    }

    private String create(CurrentUser who, GauntletSettings settings) {
        return gauntlets.create(new CreateRequest("Test Gauntlet", CUTOFF, goat, settings), who);
    }

    /**
     * YGO-95: rehearsing every choice predicts exactly the next offer whichever is taken, and keeps nothing: the offer
     * on the table, the picks and the saved offers are as before. Through a whole draft with bundles, taking the bundle
     * when there is one and otherwise rotating through the cards, so every kind of choice is checked.
     */
    @Test
    void upcomingPredictsTheNextOfferForEveryChoiceAndSavesNothing() {
        String id = create(alice, SMALL_WITH_BUNDLES);
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        int turn = 0;
        while (offer.isPresent()) {
            OfferView o = offer.get();
            int savedBefore = jdbc.queryForObject("select count(*) from gauntlet_offer", Integer.class);
            GauntletService.Upcoming upcoming = gauntlets.upcoming(id, alice);
            assertEquals(savedBefore, jdbc.queryForObject("select count(*) from gauntlet_offer", Integer.class), "nothing saved");
            assertEquals(o, gauntlets.offer(id, alice).orElseThrow(), "the offer on the table is unchanged");
            o.cards().forEach(c -> assertTrue(upcoming.small().contains(c.passcode()), "the choices' thumbnails, for the deck list"));

            if (o.bundle() != null) offer = gauntlets.pickBundle(id, o.pickNumber(), o.bundle().name(), alice);
            else offer = gauntlets.pick(id, o.pickNumber(), o.cards().get(turn++ % o.cards().size()).cardId(), alice);
            offer.ifPresent(next -> {
                next.cards().forEach(c -> assertTrue(upcoming.full().contains(c.passcode()), c.name() + " was predicted"));
                if (next.bundle() != null) next.bundle().cards().forEach(c -> assertTrue(
                        upcoming.small().contains(c.passcode()) || upcoming.full().contains(c.passcode()), c.name() + " (bundle) was predicted"));
            });
        }
        assertTrue(gauntlets.upcoming(id, alice).full().isEmpty(), "nothing after the deck is complete");
    }

    @Test
    void upcomingCoversThePackagesAtTheStart() {
        String id = create(alice, SMALL_WITH_PACKAGES);
        OfferView opening = gauntlets.offer(id, alice).orElseThrow();
        assertNotNull(opening.packages());
        GauntletService.Upcoming upcoming = gauntlets.upcoming(id, alice);
        OfferView next = gauntlets.choosePackage(id, opening.packages().getFirst().name(), alice).orElseThrow();
        next.cards().forEach(c -> assertTrue(upcoming.full().contains(c.passcode()), c.name() + " was predicted"));
    }

    private void pickOnce(String id, CurrentUser who) {
        OfferView o = gauntlets.offer(id, who).orElseThrow();
        gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), who);
    }

    private void draftAll(String id, CurrentUser who) {
        Optional<OfferView> offer = gauntlets.offer(id, who);
        while (offer.isPresent()) offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), who);
    }

    private static CardKind kindOf(String name) {
        if (name.startsWith("Spell") || name.equals("Pot of Greed") || name.equals("Knight Ritual")) return CardKind.SPELL;
        if (name.startsWith("Trap")) return CardKind.TRAP;
        return CardKind.MONSTER;
    }

    private static HttpStatus status(Runnable call) {
        var e = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(e.getStatusCode().value());
    }

    private CurrentUser user(String name) {
        AppUser u = users.save(new AppUser(name));
        return new CurrentUser(u.getId(), name, null, "dev", "u" + u.getId(), false);
    }

    private void card(String name, long passcode, String frame) {
        card(name, passcode, frame, "2002-06-01");
    }

    private void card(String name, long passcode, String frame, String tcgDate) {
        card(name, passcode, frame, tcgDate, "text");
    }

    private void card(String name, long passcode, String frame, String tcgDate, String text) {
        String type = switch (frame) {
            case "ritual" -> "Ritual Monster";
            case "spell" -> "Spell Card";
            case "trap" -> "Trap Card";
            case "fusion" -> "Fusion Monster";
            case "normal" -> "Normal Monster";
            default -> "Effect Monster";
        };
        Long id = jdbc.queryForObject("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, array[?]::bigint[], ?, ?, ?, 'Fiend', ?, ?::date, '{}', 'h')
                returning id""", Long.class, passcode, name, type, frame, text, tcgDate);
        cardIds.put(name, id);
    }
}
