package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletResults.CorrectRequest;
import com.ygoleague.gauntlet.GauntletResults.DisputeRequest;
import com.ygoleague.gauntlet.GauntletResults.MatchView;
import com.ygoleague.gauntlet.GauntletResults.ReportRequest;
import com.ygoleague.gauntlet.GauntletResults.ResultsView;
import com.ygoleague.gauntlet.GauntletResults.ScoreRequest;
import com.ygoleague.gauntlet.GauntletResults.Standing;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Gauntlet results (YGO-76) against Postgres: reporting, confirming, disputes, the creator's corrections, archiving. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.results.auto-confirm.enabled=false",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class GauntletResultsTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    static final GauntletSettings SMALL = new GauntletSettings(20, null, null, null, null, null);

    @Autowired GauntletService gauntlets;
    @Autowired GauntletResults results;
    @Autowired GauntletLadder ladder;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice, bob, carol, dave;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate gauntlet_match_report, gauntlet_match, gauntlet_offer, gauntlet_player, gauntlet, card_print, "
                + "card_text_version, card, card_set, catalog_sync, user_identity, app_user restart identity cascade");
        for (int i = 1; i <= 12; i++) card("Monster " + i, 1000 + i, "Effect Monster");
        for (int i = 1; i <= 6; i++) card("Spell " + i, 2000 + i, "Spell Card");
        for (int i = 1; i <= 6; i++) card("Trap " + i, 3000 + i, "Trap Card");
        alice = user("Alice");
        bob = user("Bob");
        carol = user("Carol");
        dave = user("Dave");
    }

    @Test
    void oneReportsTheOtherConfirmsAndTheRecordsFollow() {
        String id = gauntlet(SMALL, bob, carol);
        draftAll(id, alice);
        ResultsView before = results.results(id, alice);
        assertEquals("Nobody else's deck is done yet.", before.cantReport());
        assertEquals("Finish your deck to record games.", results.results(id, bob).cantReport());
        draftAll(id, bob);   // Carol is still drafting: Alice and Bob can play already

        ResultsView v = results.results(id, alice);
        assertNull(v.cantReport());
        assertEquals(20, v.maxGames());
        assertEquals(1, v.opponents().size(), "Carol's deck isn't done");
        assertEquals(HttpStatus.CONFLICT, status(() -> results.report(id, new ReportRequest(player(id, carol), 2, 0), alice)));

        v = results.report(id, new ReportRequest(player(id, bob), 2, 1), alice);
        MatchView m = v.matches().getFirst();
        assertEquals("PENDING", m.status());
        assertEquals(2, m.gamesA());
        assertTrue(m.a().you());
        assertTrue(m.canWithdraw());
        assertFalse(m.canConfirm(), "you don't confirm your own report");
        assertEquals(gauntlets.deck(id, m.a().playerId(), alice).score(), m.scoreA(), "the decks' scores are kept with the match");
        assertNotNull(m.autoConfirmAt());
        assertEquals(1, gauntlets.mine(bob).getFirst().toConfirm(), "Bob's list says a result is waiting for him");
        assertEquals(0, gauntlets.mine(alice).getFirst().toConfirm());
        assertEquals(0, results.results(id, alice).standings().getFirst().sittings(), "pending results don't count");
        assertNull(results.results(id, alice).ratings().get(m.a().playerId()), "no rating before a confirmed game");

        assertEquals(HttpStatus.FORBIDDEN, status(() -> results.confirm(id, m.id(), alice)));
        assertEquals(HttpStatus.FORBIDDEN, status(() -> results.confirm(id, m.id(), carol)), "not in the match");
        MatchView seenByBob = results.results(id, bob).matches().getFirst();
        assertTrue(seenByBob.canConfirm() && seenByBob.canDispute());

        v = results.confirm(id, m.id(), bob);
        assertEquals("CONFIRMED", v.matches().getFirst().status());
        Standing first = v.standings().getFirst();
        assertEquals("Alice", first.player().name());
        assertEquals(1, first.sittings());
        assertEquals(1510, first.rating().rating(), "2-1 between equals: +10 (K 20 per game)");
        assertEquals(10, v.matches().getFirst().changeA());
        assertEquals(1490, v.ratings().get(v.matches().getFirst().b().playerId()).rating());
        assertEquals(2, first.gamesWon());
        assertEquals(1, first.gamesLost());
        assertEquals(2, v.standings().get(1).gamesLost());
        assertEquals(HttpStatus.CONFLICT, status(() -> results.reportAgain(id, m.id(), new ScoreRequest(2, 0), bob)), "final: the creator corrects");
        assertEquals(0, gauntlets.mine(bob).getFirst().toConfirm());
    }

    @Test
    void aPlayersHistoryListsEveryConfirmedResultNewestFirstAndHidesOtherPeoplesGauntlets() {
        // YGO-79: Alice beats Bob 2-0, then Bob beats Alice 3-1; a pending one doesn't show.
        String id = gauntlet(SMALL, bob);
        draftAll(id, alice);
        draftAll(id, bob);
        String b = player(id, bob);
        String a = player(id, alice);
        results.confirm(id, results.report(id, new ReportRequest(b, 2, 0), alice).matches().getFirst().id(), bob);
        results.confirm(id, results.report(id, new ReportRequest(a, 3, 1), bob).matches().getFirst().id(), alice);
        results.report(id, new ReportRequest(b, 1, 0), alice);

        String aliceId = ladder.ladder(alice).rows().stream().filter(r -> r.name().equals("Alice")).findFirst().orElseThrow().userId();
        var h = ladder.history(aliceId, alice);
        assertTrue(h.you());
        assertEquals(2, h.entries().size());
        var latest = h.entries().getFirst();
        assertEquals("Bob", latest.opponent());
        assertEquals(1, latest.won());
        assertEquals(3, latest.lost());
        var first = h.entries().get(1);
        assertEquals(20, first.change(), "2-0 between equals");
        assertEquals(1520, first.ratingAfter());
        assertEquals(1480, first.opponentRatingAfter());
        assertEquals(h.rating(), latest.ratingAfter(), "the latest entry ends on the rating now");
        assertEquals(first.ratingAfter() + latest.change(), latest.ratingAfter(), 1, "changes add up (rounding aside)");
        assertEquals(1520, h.peak());
        assertEquals("Test Gauntlet", latest.gauntlet(), "her own Gauntlet is named and linked");
        assertNotNull(latest.gauntletId());

        var seenByDave = ladder.history(aliceId, dave);
        assertFalse(seenByDave.you());
        assertNull(seenByDave.entries().getFirst().gauntlet(), "Dave isn't in it: no name, no link");
        assertNull(seenByDave.entries().getFirst().gauntletId());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> ladder.history("nonsense", alice)));
    }

    @Test
    void rematchesAreFineButYouAnswerAReportWaitingForYouFirst() {
        String id = gauntlet(SMALL, bob);
        draftAll(id, alice);
        draftAll(id, bob);
        String b = player(id, bob);
        String a = player(id, alice);
        assertEquals(1, results.results(id, alice).notPlayed().size(), "Alice and Bob haven't played");
        results.report(id, new ReportRequest(b, 2, 0), alice);
        assertTrue(results.results(id, alice).notPlayed().isEmpty());
        assertEquals(HttpStatus.CONFLICT, status(() -> results.report(id, new ReportRequest(a, 2, 0), bob)),
                "Bob reporting the same match again would count it twice");
        results.confirm(id, results.results(id, bob).matches().getFirst().id(), bob);
        results.report(id, new ReportRequest(a, 1, 1), bob);   // another sitting, a game each
        ResultsView v = results.results(id, alice);
        assertEquals(2, v.matches().size());
        assertEquals("Bob", v.matches().getFirst().a().name(), "newest first");
    }

    @Test
    void aSittingIsAnyNumberOfGamesUpToTwenty() {
        // YGO-78: no best-of, even in a Gauntlet made with one (YGO-76's setting, now ignored).
        String id = gauntlet(new GauntletSettings(20, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, 1), bob);
        draftAll(id, alice);
        draftAll(id, bob);
        String b = player(id, bob);
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> results.report(id, new ReportRequest(b, 0, 0), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> results.report(id, new ReportRequest(b, 11, 10), alice)), "21 games");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> results.report(id, new ReportRequest(player(id, alice), 1, 0), alice)), "yourself");
        var v = results.report(id, new ReportRequest(b, 6, 4), alice);
        assertNull(v.matches().getFirst().bestOf());
        assertEquals(6, v.matches().getFirst().gamesA());

        assertThrows(ResponseStatusException.class, () -> GauntletResults.games(-1, 2));
        assertThrows(ResponseStatusException.class, () -> GauntletResults.games(null, 2));
        GauntletResults.games(0, 1);
        GauntletResults.games(20, 0);
    }

    @Test
    void aDisputeDoesntCountUntilReportedAgainOrSettledByTheCreator() {
        String id = gauntlet(SMALL, bob, carol);
        draftAll(id, alice);
        draftAll(id, bob);
        draftAll(id, carol);
        String matchId = results.report(id, new ReportRequest(player(id, carol), 2, 0), bob).matches().getFirst().id();
        results.dispute(id, matchId, new DisputeRequest("I won game 2"), carol);
        MatchView m = results.results(id, carol).matches().getFirst();
        assertEquals("DISPUTED", m.status());
        assertEquals("I won game 2", m.disputeNote());
        assertTrue(m.canReport(), "either player reports again");
        assertTrue(results.results(id, alice).matches().getFirst().canCorrect(), "the creator can settle it");
        assertEquals("SETTLE", results.waiting(alice).getFirst().kind());
        var told = results.waiting(bob);
        assertEquals(1, told.size(), "the reporter hears about the dispute");
        assertEquals("DISPUTED", told.getFirst().kind());
        assertEquals("Carol disputed your result", told.getFirst().title());
        assertEquals("You 2–0 Carol: “I won game 2”. Report it again once you agree", told.getFirst().detail());
        assertTrue(results.waiting(carol).isEmpty(), "the one who disputed waits");

        // Carol reports her version; now Bob confirms or disputes.
        results.reportAgain(id, matchId, new ScoreRequest(1, 2), carol);
        m = results.results(id, bob).matches().getFirst();
        assertEquals("PENDING", m.status());
        assertEquals(2, m.gamesA(), "games stay on the match's sides: Bob is A");
        assertEquals(1, m.gamesB());
        assertTrue(m.canConfirm());
        assertEquals("CONFIRM", results.waiting(bob).getFirst().kind());
        assertEquals("You 2–1 Carol", results.waiting(bob).getFirst().detail());
        assertEquals(1, results.waiting(bob).size(), "reported again: no longer disputed");

        // The creator corrects it instead: final at once.
        assertEquals(HttpStatus.FORBIDDEN, status(() -> results.correct(id, matchId, new CorrectRequest(0, 2), bob)));
        results.correct(id, matchId, new CorrectRequest(0, 2), alice);
        m = results.results(id, bob).matches().getFirst();
        assertEquals("CONFIRMED", m.status());
        assertTrue(m.byOwner());
        assertEquals(0, m.gamesA());
        assertEquals(3, jdbc.queryForObject("select count(*) from gauntlet_match_report", Integer.class), "every report is kept");
    }

    @Test
    void theReporterCanWithdrawAndTheCreatorCanRemoveAMatch() {
        String id = gauntlet(SMALL, bob);
        draftAll(id, alice);
        draftAll(id, bob);
        String matchId = results.report(id, new ReportRequest(player(id, alice), 2, 0), bob).matches().getFirst().id();
        assertEquals(HttpStatus.CONFLICT, status(() -> results.withdraw(id, matchId, alice)), "only the reporter");
        assertTrue(results.withdraw(id, matchId, bob).matches().isEmpty());
        assertEquals(1, results.results(id, bob).notPlayed().size(), "a withdrawn match wasn't played");

        String second = results.report(id, new ReportRequest(player(id, bob), 2, 0), alice).matches().getFirst().id();
        results.confirm(id, second, bob);
        assertEquals(HttpStatus.FORBIDDEN, status(() -> results.remove(id, second, bob)));
        ResultsView v = results.remove(id, second, alice);
        assertTrue(v.matches().isEmpty());
        assertEquals(0, v.standings().getFirst().sittings());
    }

    @Test
    void anUnansweredReportConfirmsItselfAfterThreeDays() {
        String id = gauntlet(SMALL, bob);
        draftAll(id, alice);
        draftAll(id, bob);
        results.report(id, new ReportRequest(player(id, bob), 2, 1), alice);
        assertEquals(0, results.autoConfirmDue(Instant.now().plus(71, ChronoUnit.HOURS)));
        assertEquals(1, results.autoConfirmDue(Instant.now().plus(73, ChronoUnit.HOURS)));
        MatchView m = results.results(id, bob).matches().getFirst();
        assertEquals("CONFIRMED", m.status());
        assertTrue(m.autoConfirmed());
    }

    @Test
    void onceTheDraftingEndsAnyDeckWithPicksCanPlay() {
        String id = gauntlet(SMALL, bob, carol);
        draftAll(id, alice);
        pickOnce(id, bob);   // Carol made no picks
        gauntlets.end(id, alice);
        ResultsView v = results.results(id, alice);
        assertEquals(1, v.opponents().size());
        assertEquals("Bob", v.opponents().getFirst().name());
        assertEquals("You made no picks, so you have no deck to play with.", results.results(id, carol).cantReport());
    }

    @Test
    void outsidersSeeNothing() {
        String id = gauntlet(SMALL, bob);
        assertEquals(HttpStatus.NOT_FOUND, status(() -> results.results(id, dave)));
    }

    @Test
    void deletingAGauntletWithResultsArchivesIt() {
        String id = gauntlet(SMALL, bob);
        draftAll(id, alice);
        draftAll(id, bob);
        String code = gauntlets.view(id, alice).joinCode();
        assertFalse(gauntlets.view(id, alice).hasResults());
        results.report(id, new ReportRequest(player(id, bob), 2, 0), alice);
        assertTrue(gauntlets.view(id, alice).hasResults());
        assertTrue(gauntlets.mine(alice).getFirst().hasResults(), "the list's Delete says it archives");

        gauntlets.delete(id, alice);
        // YGO-80: its players still find it under Past, read-only.
        assertEquals(GauntletService.ListTab.PAST, gauntlets.mine(alice).getFirst().tab());
        assertTrue(gauntlets.mine(bob).getFirst().archived());
        assertNotNull(gauntlets.view(id, bob).archivedAt());
        assertNull(gauntlets.view(id, bob).joinCode(), "no invite link");
        ResultsView r = results.results(id, bob);
        assertFalse(r.matches().getFirst().canConfirm(), "nothing to press");
        assertFalse(r.matches().getFirst().canCorrect());
        assertTrue(r.opponents().isEmpty());
        assertNotNull(r.cantReport());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> results.confirm(id, r.matches().getFirst().id(), bob)), "nor change anything");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.rename(id, "New", alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.delete(id, alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.view(id, carol)), "outsiders see nothing");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> gauntlets.preview(code, carol)), "and its invite link is dead");
        assertTrue(results.waiting(bob).isEmpty(), "nothing waits on you in an archived Gauntlet");
        assertEquals(1, jdbc.queryForObject("select count(*) from gauntlet where archived_at is not null", Integer.class));
        assertEquals(40, jdbc.queryForObject("select count(*) from gauntlet_offer where chosen_card_id is not null", Integer.class),
                "decks are kept for stats");
        assertEquals(1, jdbc.queryForObject("select count(*) from gauntlet_match", Integer.class));
    }

    // ---- helpers ----

    /** A Gauntlet created by Alice that {@code others} have joined. */
    private String gauntlet(GauntletSettings settings, CurrentUser... others) {
        String id = gauntlets.create(new CreateRequest("Test Gauntlet", CUTOFF, null, settings), alice);
        String code = gauntlets.view(id, alice).joinCode();
        for (CurrentUser u : others) gauntlets.join(code, u);
        return id;
    }

    private String player(String id, CurrentUser who) {
        return gauntlets.view(id, who).you().playerId();
    }

    private void pickOnce(String id, CurrentUser who) {
        OfferView o = gauntlets.offer(id, who).orElseThrow();
        gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), who);
    }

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
