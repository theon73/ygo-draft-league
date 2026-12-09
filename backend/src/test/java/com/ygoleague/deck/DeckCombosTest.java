package com.ygoleague.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.deck.DeckCombos.Combo;
import com.ygoleague.deck.DeckCombos.CombosView;
import com.ygoleague.deck.DeckCombos.DrawCard;
import com.ygoleague.deck.DeckCombos.Group;
import com.ygoleague.deck.DeckCombos.LevelCost;
import com.ygoleague.deck.DeckCombos.Setup;
import com.ygoleague.deck.DeckCombos.Slot;
import com.ygoleague.deck.DeckService.DeckCard;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** A deck's combos and draw cards (YGO-135): saved whole, read back with their cards, private, copied with the deck. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.banlists.location=classpath*:fixtures/banlists/**/*.yaml",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class DeckCombosTest {

    static final String DEMISE = """
            3x Demise, King of Armageddon
            3x Advanced Ritual Art
            2x Manju of the Ten Thousand Hands
            1x Pot of Greed
            1x Graceful Charity
            """;

    @Autowired DeckService decks;
    @Autowired DeckCombos combos;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    Map<String, Long> cardIds = new HashMap<>();
    CurrentUser alice, bob;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate deck_entry, deck_variant, deck, deck_folder, card_print, card_text_version, card, card_set, "
                + "catalog_sync, user_identity, app_user restart identity cascade");
        card("Demise, King of Armageddon", 72426662, "Ritual Effect Monster");
        card("Advanced Ritual Art", 46052429, "Spell Card");
        card("Manju of the Ten Thousand Hands", 95492061, "Effect Monster");
        card("Pot of Greed", 55144522, "Spell Card");
        card("Graceful Charity", 79571449, "Spell Card");
        card("Senju of the Thousand Hands", 23401839, "Effect Monster");
        alice = user("Alice");
        bob = user("Bob");
    }

    @Test
    void aNewDeckHasNone() {
        String id = decks.importDeck("Demise", null, DEMISE, alice).id();
        CombosView v = combos.combos(id, alice);
        assertEquals(List.of(), v.combos());
        assertEquals(List.of(), v.draws());
        assertEquals(List.of(), v.cards());
    }

    @Test
    void savesAndReadsBackWithEveryCardItNames() {
        String id = decks.importDeck("Demise", null, DEMISE, alice).id();
        Setup setup = new Setup(List.of(new Combo("c1", " Demise ", List.of(
                        new Slot(List.of(id("Demise, King of Armageddon"), id("Manju of the Ten Thousand Hands")), false),
                        new Slot(List.of(id("Advanced Ritual Art"), id("Manju of the Ten Thousand Hands")), null),
                        new Slot(List.of(id("Senju of the Thousand Hands")), true)))),
                List.of(new DrawCard(id("Pot of Greed"), 2, 0, null, null), new DrawCard(id("Graceful Charity"), 3, 2,
                        List.of(id("Manju of the Ten Thousand Hands")), true)),
                List.of(id("Senju of the Thousand Hands"), id("Manju of the Ten Thousand Hands")),
                List.of(new LevelCost(id("Advanced Ritual Art"), 8)),
                List.of(new Group(" Any Demise ", List.of("c1"))));
        combos.save(id, setup, alice);

        CombosView v = combos.combos(id, alice);
        assertEquals("Demise", v.combos().getFirst().name(), "names are trimmed");
        assertEquals(List.of(false, false, true), v.combos().getFirst().slots().stream().map(Slot::extra).toList(),
                "a missing extra is a required slot");
        assertEquals(setup.draws(), v.draws());
        assertEquals(setup.normalSummons(), v.normalSummons());
        assertEquals(setup.levelCosts(), v.levelCosts());
        assertEquals(List.of(new Group("Any Demise", List.of("c1"))), v.groups(), "groups keep their combos, names trimmed");
        assertEquals("c1", v.combos().getFirst().id());
        assertTrue(v.cards().stream().map(DeckCard::name).toList().contains("Senju of the Thousand Hands"),
                "a card that isn't in the deck still comes with its details");
        assertEquals(6, v.cards().size());

        combos.save(id, new Setup(List.of(), List.of(), List.of(), List.of(), List.of()), alice);
        assertNull(jdbc.queryForObject("select combo_odds from deck", String.class), "clearing everything stores nothing");
    }

    @Test
    void readsOlderOrPartialDocuments() {
        String id = decks.importDeck("Demise", null, DEMISE, alice).id();
        jdbc.update("update deck set combo_odds = cast(? as jsonb)",
                "{\"combos\": [{\"slots\": [{\"cardIds\": [" + id("Pot of Greed") + ", 999999]}]}]}");
        CombosView v = combos.combos(id, alice);
        assertEquals("", v.combos().getFirst().name());
        assertEquals(List.of(id("Pot of Greed")), v.combos().getFirst().slots().getFirst().cardIds(),
                "an unknown card drops out");
        assertEquals(false, v.combos().getFirst().slots().getFirst().extra());
        assertEquals(List.of(), v.draws(), "no draws key reads as none");
        assertEquals(List.of(), v.normalSummons(), "nor does a missing normalSummons");
        assertEquals(List.of(), v.levelCosts(), "or levelCosts");
        assertEquals(List.of(), v.groups(), "or groups");
        assertNull(v.combos().getFirst().id(), "a combo saved before ids has none (the editor gives it one)");

        jdbc.update("update deck set combo_odds = cast(? as jsonb)",
                "{\"draws\": [{\"cardId\": " + id("Pot of Greed") + ", \"draws\": 2, \"discards\": 0}]}");
        assertEquals(List.of(), combos.combos(id, alice).draws().getFirst().needs(), "a draw card saved before needs needs nothing");
        assertEquals(false, combos.combos(id, alice).draws().getFirst().needsAfterDraw(), "and pays before drawing");
    }

    @Test
    void refusesWhatsOutOfBounds() {
        String id = decks.importDeck("Demise", null, DEMISE, alice).id();
        long pot = id("Pot of Greed");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id, new Setup(null, List.of(new DrawCard(pot, 0, 0, null, null)), null, null, null), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id, new Setup(null, List.of(new DrawCard(pot, 6, 0, null, null)), null, null, null), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(null, List.of(new DrawCard(pot, 2, 0, null, null), new DrawCard(pot, 2, 0, null, null)), null, null, null), alice)), "one mark per card");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(List.of(new Combo(null, "x", List.of(new Slot(List.of(123456789L), false)))), null, null, null, null), alice)), "no such card");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(null, null, List.of(123456789L), null, null), alice)), "no such Normal Summon card");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(null, null, null, List.of(new LevelCost(pot, 0)), null), alice)), "a Level cost is at least 1");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(null, null, null, List.of(new LevelCost(pot, 8), new LevelCost(pot, 4)), null), alice)), "one per card");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(null, null, null, null, List.of(new Group("g", List.of("nope")))), alice)), "a group of combos that don't exist");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(List.of(new Combo("a", "x", List.of()), new Combo("a", "y", List.of())), null, null, null, null), alice)), "ids are unique");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(List.of(new Combo(null, "x".repeat(61), List.of())), null, null, null, null), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> combos.save(id,
                new Setup(Collections.nCopies(21, new Combo(null, "x", List.of())), null, null, null, null), alice)));
    }

    @Test
    void privateToTheOwnerAndCopiedWithTheDeck() {
        String id = decks.importDeck("Demise", null, DEMISE, alice).id();
        Setup setup = new Setup(List.of(new Combo("c1", "Demise", List.of(new Slot(List.of(id("Demise, King of Armageddon")), false)))),
                List.of(new DrawCard(id("Pot of Greed"), 2, 0, null, null)), List.of(id("Senju of the Thousand Hands")), null, null);
        combos.save(id, setup, alice);
        assertEquals(HttpStatus.NOT_FOUND, status(() -> combos.combos(id, bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> combos.save(id, setup, bob)));

        String copy = decks.duplicate(id, alice).id();
        assertEquals(setup.combos(), combos.combos(copy, alice).combos(), "a duplicate keeps the combos");
        String variant = decks.createVariant(id, "Tech", null, alice).id();
        assertEquals(setup.draws(), combos.combos(decks.copyOut(id, variant, alice).id(), alice).draws(),
                "so does a variant made its own deck");
    }

    private long id(String name) {
        return cardIds.get(name);
    }

    private void card(String name, long passcode, String type) {
        String frame = type.startsWith("Spell") ? "spell" : type.startsWith("Ritual") ? "ritual" : "effect";
        Long id = jdbc.queryForObject("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, ?::bigint[], ?, ?, ?, 'Fiend', 'text', '2002-06-01'::date, '{}', 'h') returning id""", Long.class,
                "{" + passcode + "}", name, type, frame);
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
