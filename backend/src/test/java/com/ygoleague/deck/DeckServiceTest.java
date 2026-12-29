package com.ygoleague.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.api.explore.ExploreController;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.OfficialBanListImporter;
import com.ygoleague.deck.DeckService.Ace;
import com.ygoleague.deck.DeckService.CardList;
import com.ygoleague.deck.DeckService.Cover;
import com.ygoleague.deck.DeckService.Created;
import com.ygoleague.deck.DeckService.DeckView;
import com.ygoleague.deck.DeckService.Entry;
import com.ygoleague.deck.DeckService.Folder;
import com.ygoleague.deck.DeckService.ImportPreview;
import com.ygoleague.deck.DeckService.Library;
import com.ygoleague.deck.DeckService.ListEntry;
import com.ygoleague.deck.DeckService.Saved;
import com.ygoleague.gauntlet.GauntletService;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletSettings;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Decks and deck folders (YGO-128) against Postgres: importing, exporting, organizing, deleting, privacy. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.banlists.location=classpath*:fixtures/banlists/**/*.yaml",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class DeckServiceTest {

    static final String FROG_LIST = """
            Main Deck:
            3x Des Frog
            1x Sangan
            2x Shrink
            Polymerization
            3x Sakuretsu Armor
            1x D.3.S. Frog
            ---------
            Side Deck:
            1x Slime Toad
            Dark Magicain
            ---------
            """;

    @Autowired DeckService decks;
    @Autowired GauntletService gauntlets;
    @Autowired OfficialBanListImporter importer;
    @Autowired ExploreController explore;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    Map<String, Long> cardIds = new HashMap<>();
    CurrentUser alice, bob;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate deck_entry, deck_variant, deck, deck_folder, gauntlet_offer, gauntlet_player, gauntlet, "
                + "ban_list_entry, ban_list_revision, ban_list, card_print, card_text_version, card, card_set, catalog_sync, "
                + "league_invite, league_member, league, user_identity, app_user restart identity cascade");
        card("Sakuretsu Armor", 56120475, "Trap Card");
        card("Des Frog", 84451804, "Effect Monster");
        card("Shrink", 55713623, "Spell Card");
        card("Sangan", 26202165, "Effect Monster");
        card("Polymerization", 24094653, "Spell Card", 27847700L);
        card("D.3.S. Frog", 9910360, "Fusion Monster");
        card("Slime Toad", 31600845, "Effect Monster");
        card("Dark Magician", 46986414, "Normal Monster", 46986420L);
        card("7 Colored Fish", 23771716, "Normal Monster");
        alice = user("Alice");
        bob = user("Bob");
    }

    @Test
    void importsATextListSortedAndWithTheExtraDeckMoved() {
        Created c = decks.importDeck("Frogs", null, FROG_LIST, alice);
        DeckView d = decks.deck(c.id(), alice);
        assertEquals(List.of("Des Frog", "Sangan", "Shrink", "Polymerization", "Sakuretsu Armor"), names(d.main()),
                "monsters, spells, traps, in the list's order within each");
        assertEquals(List.of(3, 1, 2, 1, 3), d.main().stream().map(Entry::copies).toList());
        assertEquals(List.of("D.3.S. Frog"), names(d.extra()), "a Fusion listed in the Main Deck goes to the Extra Deck");
        assertEquals(List.of("Slime Toad"), names(d.side()));
        assertEquals(1, c.problems().size());
        assertEquals("Dark Magicain", c.problems().getFirst().text());
        assertTrue(c.problems().getFirst().suggestions().contains("Dark Magician"));
        assertEquals(84451804L, d.coverPasscode(), "the default cover is the first Main Deck card");
    }

    @Test
    void theTextExportIsTheListAgain() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        assertEquals("""
                Main Deck:
                3x Des Frog
                1x Sangan
                2x Shrink
                1x Polymerization
                3x Sakuretsu Armor
                ---------
                Extra Deck:
                1x D.3.S. Frog
                ---------
                Side Deck:
                1x Slime Toad
                ---------
                """, decks.text(id, null, alice));
        String ydk = decks.ydk(id, null, alice);
        assertTrue(ydk.contains("#main\n84451804\n84451804\n84451804\n26202165\n"));
        assertTrue(ydk.contains("#extra\n9910360\n!side\n31600845\n"));
    }

    @Test
    void aYdkKeepsItsArtworksAndRoundTrips() {
        String id = decks.importDeck("DM", null, "#main\n46986420\n46986420\n46986414\n24094653\n#extra\n!side\n", alice).id();
        DeckView d = decks.deck(id, alice);
        assertEquals(List.of(46986420L, 46986414L, 24094653L), d.main().stream().map(Entry::passcode).toList(),
                "two artworks of one card are two rows");
        assertTrue(decks.text(id, null, alice).startsWith("Main Deck:\n3x Dark Magician\n1x Polymerization\n"), "the text counts the card once");
        String again = decks.importDeck("DM 2", null, decks.ydk(id, null, alice), alice).id();
        assertEquals(d.main(), decks.deck(again, alice).main());
    }

    @Test
    void aWholeLineNameWinsOverACount() {
        ImportPreview p = decks.preview("7 Colored Fish\n2 Sangan");
        assertEquals("text", p.format());
        assertEquals(List.of("7 Colored Fish", "Sangan"), names(p.main()));
        assertEquals(List.of(1, 2), p.main().stream().map(Entry::copies).toList());
        assertEquals(0, jdbc.queryForObject("select count(*) from deck", Integer.class), "a preview saves nothing");
    }

    @Test
    void anImportIsBoundedInLinesLengthAndSuggestions() {
        // YGO-289: a list of junk lines tied up the server, each checked against every card's name for suggestions.
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.preview("Sangan\n".repeat(501))), "too many lines");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.preview("Sangan\n" + "a".repeat(201))), "a line too long");
        ImportPreview p = decks.preview("Sangan\n".repeat(3) + "Dark Magican\n".repeat(60));
        assertEquals(60, p.problems().size(), "every unmatched line is still listed");
        assertEquals(50, p.problems().stream().filter(x -> !x.suggestions().isEmpty()).count(), "the first 50 come with suggestions");
        assertEquals(List.of("Dark Magician"), p.problems().getFirst().suggestions());
    }

    @Test
    void anImportWithNoCardsIsRefused() {
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.importDeck("X", null, "Nothing here\nat all", alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.importDeck("X", null, "  ", alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.importDeck("a/b", null, "Sangan", alice)), "not a file name");
    }

    @Test
    void decksArePrivate() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.deck(id, bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.rename(id, "Mine", bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.delete(List.of(id), bob)));
        Folder f = decks.createFolder("Alice's", null, alice);
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.create("B", f.id(), bob)), "nor can Bob use her folder");
        assertTrue(decks.library(bob).decks().isEmpty());
        assertTrue(decks.withCard("frog", bob).isEmpty());
    }

    @Test
    void renamingDuplicatingAndTheCover() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        decks.rename(id, "  Frog Monarchs ", alice);
        assertEquals("Frog Monarchs", decks.deck(id, alice).name());

        decks.cover(id, new Cover(cardIds.get("Dark Magician"), 46986420L), alice);
        assertEquals(46986420L, decks.deck(id, alice).coverPasscode());
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.cover(id, new Cover(cardIds.get("Sangan"), 46986420L), alice)),
                "the artwork must be the card's");

        DeckView copy = decks.deck(decks.duplicate(id, alice).id(), alice);
        assertEquals("Frog Monarchs (copy)", copy.name());
        assertEquals(decks.deck(id, alice).main(), copy.main());
        assertEquals(46986420L, copy.coverPasscode(), "the cover comes along");
        assertEquals("Frog Monarchs (copy 2)", decks.deck(decks.duplicate(id, alice).id(), alice).name());

        decks.cover(id, null, alice);
        assertNull(decks.deck(id, alice).cover());
        assertEquals(84451804L, decks.deck(id, alice).coverPasscode(), "back to the first Main Deck card");
    }

    /**
     * YGO-243: a deck from before aces (no ace columns set) has an ace only where its chosen cover is a monster; once
     * the player chooses, the ace is its own.
     */
    @Test
    void theAceFollowsTheChosenCoverUntilThePlayerChooses() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        assertNull(decks.deck(id, alice).ace(), "no chosen cover, no ace: the first Main Deck card isn't one");
        assertFalse(decks.deck(id, alice).aceChosen());
        assertNull(duelList(id).aceCardId());

        decks.cover(id, new Cover(cardIds.get("Shrink"), 55713623L), alice);
        assertNull(decks.deck(id, alice).ace(), "a Spell on the cover is no ace");
        decks.cover(id, new Cover(cardIds.get("Dark Magician"), 46986420L), alice);
        assertEquals(new Ace(cardIds.get("Dark Magician"), 46986420L), decks.deck(id, alice).ace());
        assertFalse(decks.deck(id, alice).aceChosen());
        assertEquals(cardIds.get("Dark Magician"), duelList(id).aceCardId());
        assertEquals(decks.deck(id, alice).ace(), decks.deck(decks.duplicate(id, alice).id(), alice).ace(), "a copy's follows its cover too");

        // Chosen: whatever the cover does next.
        decks.ace(id, new Ace(cardIds.get("Des Frog"), 84451804L), alice);
        decks.cover(id, new Cover(cardIds.get("Sangan"), 26202165L), alice);
        DeckView chosen = decks.deck(id, alice);
        assertEquals(new Ace(cardIds.get("Des Frog"), 84451804L), chosen.ace());
        assertTrue(chosen.aceChosen());
        assertEquals(cardIds.get("Des Frog"), duelList(id).aceCardId());
        DeckView copy = decks.deck(decks.duplicate(id, alice).id(), alice);
        assertEquals(chosen.ace(), copy.ace(), "the ace comes along");
        assertTrue(copy.aceChosen());

        // Only a monster, in one of its own artworks, on your own deck.
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.ace(id, new Ace(cardIds.get("Shrink"), 55713623L), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.ace(id, new Ace(cardIds.get("Sangan"), 46986420L), alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.ace(id, new Ace(cardIds.get("Sangan"), 26202165L), bob)));
        assertEquals(chosen.ace(), decks.deck(id, alice).ace());

        // No ace, chosen: the monster on the cover doesn't bring one back.
        decks.ace(id, null, alice);
        assertNull(decks.deck(id, alice).ace());
        assertTrue(decks.deck(id, alice).aceChosen());
        assertNull(duelList(id).aceCardId());
    }

    private DeckService.DuelList duelList(String deckId) {
        return decks.duelList(alice.userId(), decks.deck(deckId, alice).variants().getFirst().id()).orElseThrow();
    }

    @Test
    void foldersNestAndDeletingOneMovesItsContentsUp() {
        Folder league = decks.createFolder("League", null, alice);
        Folder season = decks.createFolder("Season 3", league.id(), alice);
        Folder sides = decks.createFolder("Side ideas", season.id(), alice);
        String frogs = decks.importDeck("Frogs", season.id(), FROG_LIST, alice).id();

        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.moveFolder(league.id(), sides.id(), alice)), "not inside itself");
        decks.deleteFolder(season.id(), alice);
        Library lib = decks.library(alice);
        assertEquals(league.id(), lib.decks().getFirst().folderId(), "the deck moved up to League");
        assertEquals(league.id(), lib.folders().stream().filter(f -> f.name().equals("Side ideas")).findFirst().orElseThrow().parentId());
        assertEquals(2, lib.folders().size());

        decks.move(List.of(frogs), null, alice);
        assertNull(decks.library(alice).decks().getFirst().folderId());
        decks.moveFolder(sides.id(), null, alice);
        assertNull(decks.library(alice).folders().stream().filter(f -> f.name().equals("Side ideas")).findFirst().orElseThrow().parentId());
    }

    @Test
    void deletedDecksCanBeRestoredForThirtyDays() {
        String a = decks.importDeck("A", null, FROG_LIST, alice).id();
        String b = decks.importDeck("B", null, FROG_LIST, alice).id();
        decks.delete(List.of(a, b), alice);
        Library lib = decks.library(alice);
        assertTrue(lib.decks().isEmpty());
        assertEquals(2, lib.deleted().size());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.deck(a, alice)), "a deleted deck doesn't open");

        decks.restore(List.of(a), alice);
        assertEquals(1, decks.library(alice).decks().size());

        jdbc.update("update deck set deleted_at = now() - interval '31 days'");
        assertTrue(decks.library(alice).deleted().isEmpty(), "past 30 days it's purged");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.restore(List.of(b), alice)));
    }

    @Test
    void findsDecksByCard() {
        String frogs = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        decks.importDeck("Fish", null, "7 Colored Fish", alice);
        var hits = decks.withCard("FROG", alice);
        assertEquals(1, hits.size());
        assertEquals(frogs, hits.getFirst().deckId());
        assertEquals(List.of("D.3.S. Frog", "Des Frog"), hits.getFirst().cards());
        assertTrue(decks.withCard("f", alice).isEmpty(), "two letters at least");
    }

    @Test
    void copiesAGauntletDeck() {
        card("Pot of Greed", 55144522, "Spell Card");   // the fixture list names these two
        card("Future Card", 11111111, "Effect Monster");
        for (int i = 1; i <= 11; i++) card("Monster " + i, 1000 + i, "Effect Monster");
        for (int i = 1; i <= 5; i++) card("Spell " + i, 2000 + i, "Spell Card");
        for (int i = 1; i <= 4; i++) card("Trap " + i, 3000 + i, "Trap Card");
        importer.importAll();
        long goat = explore.summary().banLists().getFirst().id();
        String g = gauntlets.create(new CreateRequest("G", LocalDate.of(2005, 4, 1), goat,
                new GauntletSettings(20, null, null, null, null, null)), alice);
        Optional<OfferView> offer = gauntlets.offer(g, alice);
        while (offer.isPresent()) offer = gauntlets.pick(g, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), alice);
        String player = gauntlets.view(g, alice).you().playerId();

        DeckView d = decks.deck(decks.fromGauntlet(g, player, null, alice).id(), alice);
        assertEquals(20, d.main().stream().mapToInt(Entry::copies).sum());
        assertEquals(gauntlets.deck(g, player, alice).deckName(), d.name());
        assertEquals(d.main(), decks.deck(decks.fromGauntlet(null, player, null, alice).id(), alice).main(),
                "the deck's id is enough");
        assertFalse(d.main().isEmpty());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.fromGauntlet(g, player, null, bob)), "Bob isn't in the Gauntlet");
    }

    @Test
    void theEditorSavesTheWholeListAndBumpsTheVersion() {
        String id = decks.create("Blank", null, alice).id();
        DeckView blank = decks.deck(id, alice);
        assertEquals(0, blank.version(), "a new deck starts at 0");
        assertTrue(blank.main().isEmpty());

        Saved s = decks.saveCards(id, 0, new CardList(
                List.of(row("Sangan", null, 2), row("Dark Magician", 46986420L, 1), row("Sangan", null, 1), row("Shrink", null, null)),
                List.of(row("D.3.S. Frog", null, 1)),
                null), alice);
        assertEquals(1, s.version());
        DeckView d = decks.deck(id, alice);
        assertEquals(1, d.version());
        assertEquals(List.of("Sangan", "Dark Magician", "Shrink"), names(d.main()), "the editor's order is kept");
        assertEquals(List.of(3, 1, 1), d.main().stream().map(Entry::copies).toList(), "repeats add up; no copies means 1");
        assertEquals(46986420L, d.main().get(1).passcode(), "the chosen artwork is kept");
        assertEquals(26202165L, d.main().getFirst().passcode(), "no artwork means the card's first");
        assertEquals(List.of("D.3.S. Frog"), names(d.extra()));
        assertTrue(d.side().isEmpty());

        decks.saveCards(id, 1, new CardList(List.of(row("Des Frog", null, 3)), List.of(), List.of(row("Sangan", null, 1))), alice);
        d = decks.deck(id, alice);
        assertEquals(List.of("Des Frog"), names(d.main()), "the list is replaced, not merged");
        assertTrue(d.extra().isEmpty());
        assertEquals(List.of("Sangan"), names(d.side()));
        assertEquals(2, d.version());
    }

    @Test
    void aSaveFromAnOlderCopyIsAConflict() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        CardList list = new CardList(List.of(row("Sangan", null, 1)), null, null);
        decks.saveCards(id, 0, list, alice);
        assertEquals(HttpStatus.CONFLICT, status(() -> decks.saveCards(id, 0, list, alice)), "the other tab still has version 0");
        assertEquals(1, decks.deck(id, alice).version(), "and nothing changed");
    }

    @Test
    void aSavedListMustBeRealCards() {
        String id = decks.create("X", null, alice).id();
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.saveCards(id, 0,
                new CardList(List.of(new ListEntry(999_999L, null, 1)), null, null), alice)), "no such card");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.saveCards(id, 0,
                new CardList(List.of(row("Sangan", 46986420L, 1)), null, null), alice)), "another card's artwork");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.saveCards(id, 0,
                new CardList(List.of(row("Sangan", null, 0)), null, null), alice)), "no copies");
        assertEquals(0, decks.deck(id, alice).version(), "refused saves change nothing");

        decks.saveCards(id, 0, new CardList(List.of(row("Sangan", null, 4)), List.of(row("Des Frog", null, 1)), null), alice);
        assertEquals(4, decks.deck(id, alice).main().getFirst().copies(),
                "a deck that breaks the game's rules is still saved (the editor shows the problems)");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.saveCards(id, 1, new CardList(null, null, null), bob)), "Bob's not");
    }

    // ---- Formats and checks (YGO-130) ----

    /** The fixture's "Test Goat List" (2005-04-01): Pot of Greed Forbidden, Sangan and Dark Magician Limited. */
    private long goatList() {
        card("Pot of Greed", 55144522, "Spell Card");
        card("Future Card", 11111111, "Effect Monster");
        jdbc.update("update card set tcg_date = '2006-01-01' where name = 'Future Card'");
        importer.importAll();
        return explore.summary().banLists().getFirst().id();
    }

    /** A league's own list, with Des Frog Forbidden, in a league Alice is in and Bob isn't. */
    private long aliceLeagueList() {
        Long league = jdbc.queryForObject("insert into league (name, created_by) values ('Frog League', ?) returning id", Long.class,
                alice.userId());
        jdbc.update("insert into league_member (league_id, user_id, display_name, role) values (?, ?, 'Alice', 'OWNER')", league,
                alice.userId());
        Long list = jdbc.queryForObject("insert into ban_list (league_id, name) values (?, 'House list') returning id", Long.class, league);
        Long rev = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'h') returning id",
                Long.class, list);
        jdbc.update("insert into ban_list_entry (revision_id, card_id, status) values (?, ?, 'FORBIDDEN')", rev, cardIds.get("Des Frog"));
        return list;
    }

    @Test
    void aDeckWithoutAFormatReadsAsNone() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        assertNull(decks.deck(id, alice).format(), "decks from before YGO-130 have no format");
        assertEquals(List.of("The Main Deck has 10 cards; it needs at least 40"),
                decks.check(id, null, null, null, true, alice).stream().map(DeckCheck.Problem::message).toList());
    }

    @Test
    void aFormatSetsTheCheck() {
        long goat = goatList();
        String id = decks.importDeck("Frogs", null, FROG_LIST + "Main Deck:\n2 Sangan\nFuture Card\n", alice).id();
        decks.setFormat(id, goat, null, alice);
        DeckService.Format f = decks.deck(id, alice).format();
        assertEquals("Test Goat List", f.banList());
        assertEquals(LocalDate.of(2005, 4, 1), f.cutoff(), "no cutoff of its own: the list's date");
        assertTrue(f.official());

        List<DeckCheck.Problem> p = decks.check(id, null, null, null, true, alice);
        assertTrue(p.stream().anyMatch(x -> x.message().equals("3 copies of Sangan; it's Limited (1)")), p.toString());
        assertTrue(p.stream().anyMatch(x -> x.message().equals("Future Card wasn't released in the TCG by 2005-04-01")), p.toString());
        assertTrue(decks.check(id, null, null, null, false, alice).stream().noneMatch(x -> x.kind() == DeckCheck.Kind.BAN_LIST),
                "without the format, no list");

        decks.setFormat(id, goat, LocalDate.of(2006, 6, 1), alice);
        assertEquals(LocalDate.of(2006, 6, 1), decks.deck(id, alice).format().cutoff(), "its own cutoff wins");
        assertTrue(decks.check(id, null, null, null, true, alice).stream().noneMatch(x -> x.kind() == DeckCheck.Kind.RELEASE));

        assertEquals(goat, decks.deck(decks.duplicate(id, alice).id(), alice).format().banListId(), "a copy keeps the format");
        decks.setFormat(id, null, null, alice);
        assertNull(decks.deck(id, alice).format());
    }

    @Test
    void leagueListsAreForTheirMembers() {
        long house = aliceLeagueList();
        String a = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        String b = decks.importDeck("Frogs", null, FROG_LIST, bob).id();
        assertTrue(decks.banLists(alice).stream().anyMatch(l -> l.id() == house && "Frog League".equals(l.league())));
        assertTrue(decks.banLists(bob).stream().noneMatch(l -> l.id() == house));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.banListRules(house, bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.setFormat(b, house, null, bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.check(b, null, house, null, true, bob)));

        assertEquals(DeckCheck.Kind.BAN_LIST, decks.check(a, null, house, null, true, alice).stream()
                .filter(x -> x.message().equals("Des Frog is Forbidden")).findFirst().orElseThrow().kind());
        assertEquals(java.util.Map.of(cardIds.get("Des Frog"), com.ygoleague.banlist.BanStatus.FORBIDDEN),
                decks.banListRules(house, alice).statuses());

        decks.setFormat(a, house, null, alice);
        jdbc.update("delete from league_member");
        DeckService.Format gone = decks.deck(a, alice).format();
        assertTrue(gone.unavailable(), "she left the league: the list is hidden, not shown");
        assertNull(gone.banList());

        jdbc.update("delete from ban_list_entry");
        jdbc.update("delete from ban_list_revision where ban_list_id = ?", house);
        jdbc.update("delete from ban_list where id = ?", house);   // the league was deleted, its lists with it
        assertNull(decks.deck(a, alice).format(), "the deck stays, without its format");
    }

    @Test
    void legalInListsEachOfficialList() {
        long goat = goatList();
        String clean = decks.importDeck("Clean", null, "3 Des Frog\n1 Sangan", alice).id();
        String limited = decks.importDeck("Two Sangan", null, "2 Sangan", alice).id();
        String late = decks.importDeck("Late", null, "Future Card", alice).id();
        assertEquals(List.of(new DeckService.LegalIn(goat, "Test Goat List", LocalDate.of(2005, 4, 1), true)), decks.legalIn(clean, null, alice));
        assertFalse(decks.legalIn(limited, null, alice).getFirst().legal());
        assertFalse(decks.legalIn(late, null, alice).getFirst().legal(), "released after the list's date");
        assertTrue(decks.legalIn(decks.create("Empty", null, alice).id(), null, alice).getFirst().legal());
    }

    // ---- Variants (YGO-131) ----

    private DeckService.ChangeEntry change(String section, String name, int copies) {
        return new DeckService.ChangeEntry(section, cardIds.get(name), null, copies);
    }

    private DeckService.VariantView variantNamed(String deck, String name) {
        return decks.deck(deck, alice).variants().stream().filter(v -> v.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void aVariantIsTheBaseWithItsChanges() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        DeckView d = decks.deck(id, alice);
        assertEquals(1, d.variants().size(), "a deck starts with its base only");
        assertTrue(d.variants().getFirst().base());

        DeckService.CreatedVariant chaos = decks.createVariant(id, "vs Chaos", null, alice);
        assertEquals(1, chaos.version(), "making a variant moves the version on");
        decks.saveCards(id, chaos.version(), listOf(decks.deck(id, alice)), List.of(new DeckService.VariantChanges(chaos.id(), List.of(
                change("MAIN", "Sakuretsu Armor", -2), change("SIDE", "Sakuretsu Armor", 2), change("MAIN", "Sangan", 1),
                change("MAIN", "Dark Magician", 1)))), alice);

        assertEquals("""
                Main Deck:
                3x Des Frog
                2x Sangan
                1x Dark Magician
                2x Shrink
                1x Polymerization
                1x Sakuretsu Armor
                ---------
                Extra Deck:
                1x D.3.S. Frog
                ---------
                Side Deck:
                1x Slime Toad
                2x Sakuretsu Armor
                ---------
                """, decks.text(id, chaos.id(), alice), "base order, a new monster after the monsters");
        assertTrue(decks.text(id, null, alice).contains("3x Sakuretsu Armor"), "the base is as it was");
        assertEquals("Frogs - vs Chaos", decks.exportName(id, chaos.id(), alice));
        assertTrue(decks.check(id, chaos.id(), null, null, false, alice).stream()
                .noneMatch(p -> p.kind() == DeckCheck.Kind.COPIES), "2 + 1 Sakuretsu is 3");

        // A base edit flows into the variant.
        DeckView now = decks.deck(id, alice);
        CardList base = listOf(now);
        List<ListEntry> main = new java.util.ArrayList<>(base.main());
        main.removeIf(e -> e.cardId().equals(cardIds.get("Shrink")));
        decks.saveCards(id, now.version(), new CardList(main, base.extra(), base.side()), alice);
        assertFalse(decks.text(id, chaos.id(), alice).contains("Shrink"));
        assertEquals(4, variantNamed(id, "vs Chaos").changes().size(), "saving the base alone leaves the variants' changes");
    }

    @Test
    void aChangeTheBaseNoLongerAllowsIsKeptAndFlagged() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        DeckService.CreatedVariant v = decks.createVariant(id, "No Sakuretsu", null, alice);
        decks.saveCards(id, v.version(), listOf(decks.deck(id, alice)),
                List.of(new DeckService.VariantChanges(v.id(), List.of(change("MAIN", "Sakuretsu Armor", -3)))), alice);
        assertFalse(variantNamed(id, "No Sakuretsu").changes().getFirst().stale());

        DeckView now = decks.deck(id, alice);
        CardList base = listOf(now);
        List<ListEntry> main = new java.util.ArrayList<>(base.main());
        main.removeIf(e -> e.cardId().equals(cardIds.get("Sakuretsu Armor")));
        decks.saveCards(id, now.version(), new CardList(main, base.extra(), base.side()), alice);
        DeckService.Change c = variantNamed(id, "No Sakuretsu").changes().getFirst();
        assertTrue(c.stale(), "the base has none left to take out");
        assertEquals(-3, c.copies(), "kept, not dropped");
        assertFalse(decks.text(id, v.id(), alice).contains("Sakuretsu"));
    }

    @Test
    void variantsAreNamedOrderedDeletedAndCopiedOut() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        DeckService.CreatedVariant a = decks.createVariant(id, "A", null, alice);
        decks.saveCards(id, a.version(), listOf(decks.deck(id, alice)),
                List.of(new DeckService.VariantChanges(a.id(), List.of(change("MAIN", "Sangan", 2)))), alice);
        DeckService.CreatedVariant b = decks.createVariant(id, "B", a.id(), alice);
        assertEquals(1, variantNamed(id, "B").changes().size(), "made from A: A's changes come along");

        decks.renameVariant(id, b.id(), "  vs Frogs ", alice);
        decks.orderVariants(id, List.of(b.id(), a.id()), alice);
        assertEquals(List.of("Base", "vs Frogs", "A"), decks.deck(id, alice).variants().stream().map(DeckService.VariantView::name).toList());
        String baseId = decks.deck(id, alice).variants().getFirst().id();
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.deleteVariant(id, baseId, alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.renameVariant(id, baseId, "X", alice)));

        DeckView copy = decks.deck(decks.copyOut(id, a.id(), alice).id(), alice);
        assertEquals("Frogs - A", copy.name());
        assertEquals(3, copy.main().stream().filter(e -> e.card().name().equals("Sangan")).findFirst().orElseThrow().copies());
        assertEquals(1, copy.variants().size(), "its own deck, with its own base");

        DeckView dup = decks.deck(decks.duplicate(id, alice).id(), alice);
        assertEquals(List.of("Base", "vs Frogs", "A"), dup.variants().stream().map(DeckService.VariantView::name).toList(),
                "a duplicate keeps its variants");
        assertEquals(1, dup.variants().get(2).changes().size());

        int before = decks.deck(id, alice).version();
        assertEquals(before + 1, decks.deleteVariant(id, a.id(), alice));
        assertEquals(2, decks.deck(id, alice).variants().size());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.text(id, a.id(), alice)), "gone");
    }

    // ---- A variant's own ban list (YGO-222) ----

    @Test
    void aVariantBuiltForItsOwnListIsCheckedAndDuelledUnderIt() {
        long goat = goatList();
        long house = aliceLeagueList();
        String id = decks.importDeck("Frogs", null, FROG_LIST + "Main Deck:\n2 Sangan\n", alice).id();
        decks.setFormat(id, house, null, alice);
        DeckService.CreatedVariant v = decks.createVariant(id, "Goat", null, alice);
        assertNull(variantNamed(id, "Goat").format(), "a new variant follows the deck's format");
        assertNull(decks.deck(id, alice).variants().getFirst().format(), "the base always does");

        decks.setVariantFormat(id, v.id(), goat, alice);
        DeckService.Format own = variantNamed(id, "Goat").format();
        assertEquals("Test Goat List", own.banList());
        assertEquals(LocalDate.of(2005, 4, 1), own.cutoff(), "the list's date");
        assertEquals(house, decks.deck(id, alice).format().banListId(), "the deck keeps its own");

        List<DeckCheck.Problem> variant = decks.check(id, v.id(), null, null, true, alice);
        assertTrue(variant.stream().anyMatch(x -> x.message().equals("3 copies of Sangan; it's Limited (1)")), variant.toString());
        assertTrue(variant.stream().noneMatch(x -> x.message().equals("Des Frog is Forbidden")), "not the deck's list");
        List<DeckCheck.Problem> base = decks.check(id, null, null, null, true, alice);
        assertTrue(base.stream().anyMatch(x -> x.message().equals("Des Frog is Forbidden")), base.toString());

        DeckService.DuelDeck duel = decks.duelDecks(alice.userId()).stream().filter(x -> v.id().equals(x.variantId())).findFirst().orElseThrow();
        assertEquals(goat, duel.officialList(), "a duel defaults to the variant's list");
        assertEquals(LocalDate.of(2005, 4, 1), duel.cutoff());

        assertEquals(goat, decks.deck(decks.copyOut(id, v.id(), alice).id(), alice).format().banListId(),
                "its own deck is built for its list");
        DeckService.CreatedVariant again = decks.createVariant(id, "Goat 2", v.id(), alice);
        assertEquals(goat, variantNamed(id, "Goat 2").format().banListId(), "a copy of it keeps the list");
        DeckView dup = decks.deck(decks.duplicate(id, alice).id(), alice);
        assertEquals(goat, dup.variants().get(1).format().banListId(), "so does a duplicate deck");

        String baseId = decks.deck(id, alice).variants().getFirst().id();
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.setVariantFormat(id, baseId, goat, alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.setVariantFormat(id, again.id(), house, bob)));
        decks.setVariantFormat(id, again.id(), null, alice);
        assertNull(variantNamed(id, "Goat 2").format(), "back to the deck's format");
    }

    @Test
    void theLibraryPlacesEachDeckUnderItsListAndEachVariantUnderItsOwn() {
        long goat = goatList();
        long house = aliceLeagueList();
        String frogs = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        decks.setFormat(frogs, house, null, alice);
        DeckService.CreatedVariant v = decks.createVariant(frogs, "Goat", null, alice);
        decks.setVariantFormat(frogs, v.id(), goat, alice);
        decks.createVariant(frogs, "Side plan", null, alice);   // follows the deck: no placement of its own
        String plain = decks.importDeck("Plain", null, FROG_LIST, alice).id();

        DeckService.Library lib = decks.library(alice);
        assertEquals(List.of("list:" + goat, "list:" + house, "none"), lib.formats().stream().map(DeckService.FormatGroup::key).toList(),
                "dated lists newest first, then undated, then no list");
        assertEquals("House list", lib.formats().get(1).name());
        assertEquals("Frog League", lib.formats().get(1).league());
        DeckService.DeckSummary f = lib.decks().stream().filter(d -> d.id().equals(frogs)).findFirst().orElseThrow();
        assertEquals(List.of(new DeckService.Placement("list:" + house, null, null), new DeckService.Placement("list:" + goat, v.id(), "Goat")),
                f.formats());
        DeckService.DeckSummary p = lib.decks().stream().filter(d -> d.id().equals(plain)).findFirst().orElseThrow();
        assertEquals(List.of(new DeckService.Placement("none", null, null)), p.formats());

        // A variant on the deck's own list adds nothing.
        decks.setVariantFormat(frogs, v.id(), house, alice);
        assertEquals(1, decks.library(alice).decks().stream().filter(d -> d.id().equals(frogs)).findFirst().orElseThrow().formats().size());
    }

    @Test
    void variantsAreTheDeckOwnersAndChangesAreChecked() {
        String id = decks.importDeck("Frogs", null, FROG_LIST, alice).id();
        DeckService.CreatedVariant v = decks.createVariant(id, "V", null, alice);
        String other = decks.importDeck("Other", null, FROG_LIST, alice).id();
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.text(other, v.id(), alice)), "another deck's variant");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> decks.renameVariant(id, v.id(), "Mine", bob)));
        CardList list = listOf(decks.deck(id, alice));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.saveCards(id, v.version(), list,
                List.of(new DeckService.VariantChanges(v.id(), List.of(change("MAIN", "Sangan", 0)))), alice)), "a change of nothing");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.saveCards(id, v.version(), list,
                List.of(new DeckService.VariantChanges(v.id(), List.of(change("TOP", "Sangan", 1)))), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> decks.createVariant(id, " ", null, alice)));
    }

    private static CardList listOf(DeckView d) {
        java.util.function.Function<List<Entry>, List<ListEntry>> rows = l -> l.stream()
                .map(e -> new ListEntry(e.card().cardId(), e.passcode(), e.copies())).toList();
        return new CardList(rows.apply(d.main()), rows.apply(d.extra()), rows.apply(d.side()));
    }

    private ListEntry row(String name, Long passcode, Integer copies) {
        return new ListEntry(cardIds.get(name), passcode, copies);
    }

    private static List<String> names(List<Entry> entries) {
        return entries.stream().map(e -> e.card().name()).toList();
    }

    private void card(String name, long passcode, String type, Long... more) {
        String frame = type.startsWith("Spell") ? "spell" : type.startsWith("Trap") ? "trap"
                : type.startsWith("Fusion") ? "fusion" : type.startsWith("Normal") ? "normal" : "effect";
        Long[] passcodes = new Long[more.length + 1];
        passcodes[0] = passcode;
        System.arraycopy(more, 0, passcodes, 1, more.length);
        java.util.Arrays.sort(passcodes);
        Long id = jdbc.queryForObject("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, ?::bigint[], ?, ?, ?, 'Fiend', 'text', '2002-06-01'::date, '{}', 'h') returning id""", Long.class,
                "{" + String.join(",", java.util.Arrays.stream(passcodes).map(String::valueOf).toList()) + "}", name, type, frame);
        cardIds.put(name, id);
    }

    private static HttpStatus status(Runnable call) {
        var e = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(e.getStatusCode().value());
    }

    private CurrentUser user(String name) {
        AppUser u = users.save(new AppUser(name));
        return new CurrentUser(u.getId(), name, null, "dev", "u" + u.getId(), false);
    }
}
