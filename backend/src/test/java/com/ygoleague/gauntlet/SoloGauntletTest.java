package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletResults.MatchView;
import com.ygoleague.gauntlet.GauntletResults.ReportRequest;
import com.ygoleague.gauntlet.GauntletResults.ResultsView;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.GauntletView;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletService.PlayerView;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Solo Gauntlet (YGO-212) against Postgres: a bot drafts its whole deck when the Gauntlet is created, its picks private
 * like anyone's; games against it are listed in the results but never count for standings or the ladder.
 */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.results.auto-confirm.enabled=false",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class SoloGauntletTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    static final GauntletSettings SMALL = new GauntletSettings(20, null, null, null, null, null);

    @Autowired GauntletService gauntlets;
    @Autowired GauntletResults results;
    @Autowired GauntletLadder ladder;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.ygoleague.duels.GauntletBotDuels botDuels;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.ygoleague.duels.DuelServiceClient service;

    CurrentUser alice, bob;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate player_duel, gauntlet_bot_duel, gauntlet_match_report, gauntlet_match, gauntlet_offer, gauntlet_player, gauntlet, "
                + "card_print, card_text_version, card, card_set, catalog_sync, user_identity, app_user restart identity cascade");
        for (int i = 1; i <= 12; i++) card("Monster " + i, 1000 + i, "Effect Monster");
        for (int i = 1; i <= 6; i++) card("Spell " + i, 2000 + i, "Spell Card");
        for (int i = 1; i <= 6; i++) card("Trap " + i, 3000 + i, "Trap Card");
        alice = user("Alice");
        bob = user("Bob");
    }

    @Test
    void theBotDraftsItsWholeDeckWhenTheGauntletIsCreated() {
        String id = gauntlets.create(new CreateRequest("Solo", CUTOFF, null, SMALL, true), alice);
        GauntletView v = gauntlets.view(id, alice);
        assertEquals(2, v.players().size());
        PlayerView bot = v.players().stream().filter(PlayerView::bot).findFirst().orElseThrow();
        assertEquals("Bot", bot.name());
        assertTrue(bot.finished());
        assertEquals(20, bot.picks());
        assertFalse(v.you().bot());
        assertEquals(GauntletService.Status.OPEN, v.status(), "Alice is still drafting");
        // Its picks follow the Gauntlet's setting: private until the drafting ends.
        assertEquals(HttpStatus.FORBIDDEN, status(() -> gauntlets.deck(id, bot.playerId(), alice)));

        draftAll(id, alice);
        assertEquals(GauntletService.Status.ENDED, gauntlets.view(id, alice).status(), "everyone's done");
        assertEquals(20, gauntlets.deck(id, bot.playerId(), alice).picks().size());
    }

    @Test
    void withoutTheOptionThereIsNoBot() {
        String id = gauntlets.create(new CreateRequest("Plain", CUTOFF, null, SMALL), alice);
        assertEquals(1, gauntlets.view(id, alice).players().size());
        assertTrue(results.results(id, alice).bots().isEmpty());
        assertNull(results.results(id, alice).cantDuelBot());
    }

    @Test
    void gamesAgainstTheBotAreListedButNeverCounted() {
        String id = gauntlets.create(new CreateRequest("Solo", CUTOFF, null, SMALL, true), alice);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        ResultsView before = results.results(id, alice);
        assertEquals(1, before.bots().size());
        assertEquals("Finish your deck to duel a bot.", before.cantDuelBot());
        draftAll(id, alice);

        ResultsView v = results.results(id, alice);
        assertNull(v.cantDuelBot());
        assertTrue(v.opponents().isEmpty(), "the bot isn't someone to report a match against");
        assertEquals("No other player's deck is done yet.", v.cantReport(), "the bots aren't players to report against");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> results.report(id, new ReportRequest(v.bots().getFirst().playerId(), 2, 0), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> results.pairing(id, v.bots().getFirst().playerId(), alice)));

        long g = jdbc.queryForObject("select id from gauntlet where name = 'Solo'", Long.class);
        long me = jdbc.queryForObject("select p.id from gauntlet_player p join app_user u on u.id = p.user_id where u.display_name = 'Alice'", Long.class);
        long bot = jdbc.queryForObject("select p.id from gauntlet_player p join app_user u on u.id = p.user_id where u.system_key = 'gauntlet-bot'", Long.class);
        UUID duel = UUID.randomUUID();
        results.recordBotGame(g, me, bot, true, duel, alice.userId());
        results.recordBotGame(g, me, bot, true, duel, alice.userId());   // once per duel

        ResultsView after = results.results(id, alice);
        assertEquals(1, after.matches().size());
        MatchView m = after.matches().getFirst();
        assertTrue(m.againstBot());
        assertEquals("CONFIRMED", m.status());
        assertEquals(1, m.gamesA());
        assertNull(m.changeA(), "no ladder change");
        assertTrue(after.standings().stream().noneMatch(s -> s.player().playerId().equals(v.bots().getFirst().playerId())), "the bot has no standing");
        assertTrue(after.standings().stream().allMatch(s -> s.sittings() == 0), "and the game is in nobody's");
        assertTrue(ladder.replay().ratings().isEmpty(), "nor on the ladder");

        // Bot games don't keep a Gauntlet: deleting it deletes it.
        gauntlets.delete(id, alice);
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_match", Integer.class));
    }

    /** YGO-292 (Theo): deleting a bot duel before it's over is a loss, as conceding is; once recorded, a delete changes nothing. */
    @Test
    void deletingAnUnfinishedBotDuelIsALoss() {
        String id = gauntlets.create(new CreateRequest("Solo", CUTOFF, null, SMALL, true), alice);
        draftAll(id, alice);
        long g = jdbc.queryForObject("select id from gauntlet where name = 'Solo'", Long.class);
        long me = jdbc.queryForObject("select p.id from gauntlet_player p join app_user u on u.id = p.user_id where u.display_name = 'Alice'", Long.class);
        long bot = jdbc.queryForObject("select p.id from gauntlet_player p join app_user u on u.id = p.user_id where u.system_key = 'gauntlet-bot'", Long.class);
        UUID playing = botDuel(g, me, bot), won = botDuel(g, me, bot);
        org.mockito.Mockito.when(service.get(playing)).thenReturn(new com.ygoleague.duels.DuelServiceClient.Summary(playing, "ACTIVE", null, 4));
        org.mockito.Mockito.when(service.get(won)).thenReturn(new com.ygoleague.duels.DuelServiceClient.Summary(won, "FINISHED",
                new com.ygoleague.duel.api.DuelResult(0, com.ygoleague.duel.api.DuelResult.Reason.LP, 1, 5, List.of(8000, 0)), 40));

        assertEquals(HttpStatus.NOT_FOUND, status(() -> botDuels.delete(playing, bob.userId())), "only hers");
        botDuels.delete(playing, alice.userId());
        botDuels.delete(won, alice.userId());   // finished but not yet recorded: recorded as it ended
        List<MatchView> ms = results.results(id, alice).matches();
        assertEquals(2, ms.size());
        assertEquals(1, ms.stream().filter(m -> m.gamesA() == 0 && m.gamesB() == 1).count(), "the deleted one lost");
        assertEquals(1, ms.stream().filter(m -> m.gamesA() == 1 && m.gamesB() == 0).count(), "the finished one won");
        assertEquals(0, jdbc.queryForObject("select count(*) from player_duel", Integer.class));
        org.mockito.Mockito.verify(service).delete(playing);
    }

    UUID botDuel(long g, long me, long bot) {
        UUID duel = UUID.randomUUID();
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose) values (?, 0, ?, 'PRACTICE')", duel, alice.userId());
        jdbc.update("insert into gauntlet_bot_duel (duel_id, gauntlet_id, player_id, bot_player_id, user_id) values (?, ?, ?, ?, ?)",
                duel, g, me, bot, alice.userId());
        return duel;
    }

    @Test
    void anyPlayerAddsMoreBotsEvenAfterTheDraftingEnds() {
        String id = gauntlets.create(new CreateRequest("Plain", CUTOFF, null, SMALL), alice);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        GauntletView v = gauntlets.addBot(id, bob);
        assertEquals(List.of("Alice", "Bob", "Bot"), v.players().stream().map(PlayerView::name).toList());
        assertEquals(GauntletService.Status.OPEN, v.status(), "a bot doesn't end the drafting");

        draftAll(id, alice);
        draftAll(id, bob);
        assertEquals(GauntletService.Status.ENDED, gauntlets.view(id, alice).status());
        v = gauntlets.addBot(id, alice);
        PlayerView bot2 = v.players().getLast();
        assertEquals("Bot 2", bot2.name());
        assertTrue(bot2.bot() && bot2.finished());
        assertEquals(20, gauntlets.deck(id, bot2.playerId(), alice).picks().size(), "it drafted at once, and the drafting has ended");
        assertEquals(List.of("Bot", "Bot 2"), results.results(id, alice).bots().stream().map(GauntletResults.PlayerRef::name).toList());

        for (int i = 3; i <= GauntletService.MAX_BOTS; i++) gauntlets.addBot(id, alice);
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> gauntlets.addBot(id, alice)));
        CurrentUser carol = user("Carol");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.addBot(id, carol)), "only its players");
    }

    // ---- helpers ----

    private void draftAll(String id, CurrentUser who) {
        Optional<OfferView> offer = gauntlets.offer(id, who);
        while (offer.isPresent()) offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), who);
    }

    private static HttpStatus status(Runnable call) {
        var e = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(e.getStatusCode().value());
    }

    private CurrentUser user(String name) {
        AppUser u = users.save(new AppUser(name));
        return new CurrentUser(u.getId(), name, null, "dev", "u" + u.getId(), false);
    }

    private void card(String name, long passcode, String type) {
        String frame = type.startsWith("Spell") ? "spell" : type.startsWith("Trap") ? "trap" : "effect";
        jdbc.update("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, array[?]::bigint[], ?, ?, ?, 'Fiend', 'text', '2002-06-01'::date, '{}', 'h')""",
                passcode, name, type, frame);
    }
}
