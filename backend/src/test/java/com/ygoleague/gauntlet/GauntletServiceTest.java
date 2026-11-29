package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.Map;
import java.util.Optional;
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
        "app.banlists.location=classpath*:fixtures/banlists/**/*.yaml"})
@Import(PostgresTestConfig.class)
class GauntletServiceTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    /** 20 cards: 11 monsters, 5 spells, 4 traps (the default proportions for 20). */
    static final GauntletSettings SMALL = new GauntletSettings(20, null, null, null, null, null);

    @Autowired GauntletService gauntlets;
    @Autowired OfficialBanListImporter importer;
    @Autowired ExploreController explore;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    Map<String, Long> cardIds = new HashMap<>();
    CurrentUser alice, bob, carol;
    long goat;

    @BeforeEach
    void seed() {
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
        assertEquals("Test Goat List", v.format().banList());
        assertNotNull(v.joinCode());

        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        assertEquals(1, first.pickNumber());
        assertEquals(20, first.deckSize());
        assertEquals(3, first.cards().size());
        assertEquals(first, gauntlets.offer(id, alice).orElseThrow(), "reloading shows the same offer");
    }

    @Test
    void aFullDraftFollowsTheProportionsAndTheBanList() {
        String id = create(alice, SMALL);
        Map<CardKind, Integer> kinds = new HashMap<>();
        Optional<OfferView> offer = gauntlets.offer(id, alice);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            assertEquals(3, o.cards().stream().map(CatalogCard::cardId).distinct().count(), "three different cards");
            for (CatalogCard c : o.cards()) {
                assertEquals(o.kind(), kindOf(c.name()), c.name() + " in a " + o.kind() + " offer");
                assertFalse(List.of("Pot of Greed", "Future Card", "Thousand-Eyes Restrict").contains(c.name()));
            }
            kinds.merge(o.kind(), 1, Integer::sum);
            // Prefer the limited cards, to test that a second copy is never offered.
            CatalogCard take = o.cards().stream().filter(c -> c.name().equals("Sangan") || c.name().equals("Dark Magician"))
                    .findFirst().orElse(o.cards().getFirst());
            offer = gauntlets.pick(id, o.pickNumber(), take.cardId(), alice);
        }
        assertEquals(Map.of(CardKind.MONSTER, 11, CardKind.SPELL, 5, CardKind.TRAP, 4), kinds);

        var deck = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice);
        assertEquals(20, deck.picks().size());
        assertTrue(deck.finished());
        Map<String, Long> copies = deck.picks().stream().collect(Collectors.groupingBy(p -> p.card().name(), Collectors.counting()));
        assertTrue(copies.getOrDefault("Sangan", 0L) <= 1, "Limited: at most one copy");
        assertTrue(copies.getOrDefault("Dark Magician", 0L) <= 1, "Limited: at most one copy");
        assertTrue(copies.values().stream().allMatch(n -> n <= 3), "never more than 3 copies: " + copies);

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
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.create(new CreateRequest("G", CUTOFF, 999L, null), alice)));
        assertEquals(List.of(), gauntlets.mine(alice), "nothing was created");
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
    void takingHalfARitualPairBringsTheOtherHalfInItsNextOffer() {
        String id = create(alice, new GauntletSettings(20, null, null, null, null, null, true, null));
        OfferView first = gauntlets.offer(id, alice).orElseThrow();
        // Put the half of the pair that fits this offer's kind on the table, and take it.
        boolean spell = first.kind() == CardKind.SPELL;
        long taken = cardIds.get(spell ? "Knight Ritual" : "Ritual Knight");
        long partner = cardIds.get(spell ? "Ritual Knight" : "Knight Ritual");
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
        assertEquals("Goes with " + (spell ? "Knight Ritual" : "Ritual Knight"), chips.getFirst().label());
    }

    @Test
    void synergyIsOffUnlessChosen() {
        assertFalse(gauntlets.view(create(alice, SMALL), alice).settings().synergy());
        String id = create(alice, new GauntletSettings(20, null, null, null, null, null, false, null));
        assertFalse(gauntlets.view(id, alice).settings().synergy());
        assertThrows(IllegalArgumentException.class, () -> new GauntletSettings(20, null, null, null, null, null, true, 11),
                "rejected while reading the request, so the API answers 400");
    }

    // ---- helpers ----

    private String create(CurrentUser who, GauntletSettings settings) {
        return gauntlets.create(new CreateRequest("Test Gauntlet", CUTOFF, goat, settings), who);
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
