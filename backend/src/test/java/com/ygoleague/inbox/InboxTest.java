package com.ygoleague.inbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.friend.Friends;
import com.ygoleague.gauntlet.GauntletResults;
import com.ygoleague.gauntlet.GauntletService;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletSettings;
import com.ygoleague.inbox.Inbox.Item;
import com.ygoleague.inbox.Inbox.Kind;
import com.ygoleague.inbox.Inbox.Note;
import com.ygoleague.inbox.SiteInvites.SendRequest;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** The bell and site invites (YGO-82) against Postgres. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.results.auto-confirm.enabled=false",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class InboxTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    static final GauntletSettings SMALL = new GauntletSettings(20, null, null, null, null, null);

    @Autowired Inbox inbox;
    @Autowired SiteInvites invites;
    @Autowired com.ygoleague.league.LeagueMembership membership;
    @Autowired Friends friends;
    @Autowired GauntletService gauntlets;
    @Autowired GauntletResults results;
    @Autowired AppUserRepository users;
    @Autowired PublicIds ids;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice, bob, carol, dave;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate notification, site_invite, friendship, gauntlet_match_report, gauntlet_match, gauntlet_offer, gauntlet_player, "
                + "gauntlet, league_member, league, card_print, card_text_version, card, card_set, catalog_sync, user_identity, app_user "
                + "restart identity cascade");
        for (int i = 1; i <= 12; i++) card("Monster " + i, 1000 + i, "Effect Monster");
        for (int i = 1; i <= 6; i++) card("Spell " + i, 2000 + i, "Spell Card");
        for (int i = 1; i <= 6; i++) card("Trap " + i, 3000 + i, "Trap Card");
        alice = user("Alice");
        bob = user("Bob");
        carol = user("Carol");
        dave = user("Dave");
    }

    @Test
    void unreadCountsReadingAndFolding() {
        inbox.send(bob.userId(), Note.of(Kind.TRADE_MESSAGE, alice.userId(), "Message from Alice", "hi", "/x").grouped("msg:1"));
        inbox.send(bob.userId(), Note.of(Kind.TRADE_MESSAGE, alice.userId(), "Message from Alice", "there", "/x").grouped("msg:1"));
        inbox.send(bob.userId(), Note.of(Kind.FRIEND_REQUEST, alice.userId(), "Alice wants to be friends", null, "/friends"));
        inbox.send(alice.userId(), Note.of(Kind.FRIEND_REQUEST, alice.userId(), "nobody hears of their own doing", null, null));
        assertEquals(0, inbox.unread(alice));

        var v = inbox.view(bob);
        assertEquals(2, v.unread(), "two messages in one conversation fold into one");
        Item msg = v.items().stream().filter(i -> i.kind() == Kind.TRADE_MESSAGE).findFirst().orElseThrow();
        assertEquals(2, msg.count());
        assertEquals("there", msg.detail(), "showing the latest");
        assertEquals("Alice", msg.actor());

        inbox.read(msg.id(), bob);
        inbox.send(bob.userId(), Note.of(Kind.TRADE_MESSAGE, alice.userId(), "Message from Alice", "again", "/x").grouped("msg:1"));
        assertEquals(3, inbox.view(bob).items().size(), "once read, a new message starts a new entry");
        assertEquals(HttpStatus.NOT_FOUND, status(() -> inbox.read(msg.id(), carol)), "only your own");
        inbox.readAll(bob);
        assertEquals(0, inbox.unread(bob));
    }

    @Test
    void friendRequestsAndAcceptancesRingTheBell() {
        String g = gauntlet(bob);   // so they've played together
        assertNotNull(g);
        friends.request(id(bob), alice);
        assertEquals(Kind.FRIEND_REQUEST, inbox.view(bob).items().getFirst().kind());
        friends.accept(id(alice), bob);
        Item accepted = inbox.view(alice).items().getFirst();
        assertEquals(Kind.FRIEND_ACCEPTED, accepted.kind());
        assertEquals("Bob accepted your friend request", accepted.title());

        String code = friends.view(alice).linkCode();
        friends.acceptLink(code, dave);
        assertEquals("Dave added you as a friend", inbox.view(alice).items().getFirst().title());
    }

    @Test
    void invitesGoToFriendsAndJoiningTellsTheInviter() {
        String g = gauntlet(bob);
        befriend(alice, bob);
        befriend(bob, carol);   // Bob's friend, not Alice's

        // Any player invites their own friends.
        var invitable = invites.gauntletInvitable(g, bob);
        assertEquals(List.of("Alice", "Carol"), invitable.stream().map(SiteInvites.Invitable::name).toList());
        assertEquals("IN", invitable.getFirst().state(), "Alice already plays");
        assertEquals(HttpStatus.FORBIDDEN, status(() -> invites.inviteToGauntlet(g, new SendRequest(List.of(id(dave))), bob)), "friends only");
        assertEquals(1, invites.inviteToGauntlet(g, new SendRequest(List.of(id(carol), id(alice))), bob).sent(), "Alice is in already");
        assertEquals(0, invites.inviteToGauntlet(g, new SendRequest(List.of(id(carol))), bob).sent(), "once is enough");
        assertEquals("INVITED", invites.gauntletInvitable(g, bob).get(1).state());

        Item invite = inbox.view(carol).items().getFirst();
        assertEquals(Kind.GAUNTLET_INVITE, invite.kind());
        assertEquals("PENDING", invite.invite().status());
        assertEquals(1, invites.pending(carol).size(), "and on Home's Needs you");

        assertEquals(g, invites.accept(invite.invite().id(), carol).gauntletId());
        assertNotNull(gauntlets.view(g, carol).you(), "she's in");
        assertEquals("ACCEPTED", inbox.view(carol).items().getFirst().invite().status());
        assertEquals(0, inbox.unread(carol), "answering reads it");
        assertTrue(invites.pending(carol).isEmpty());
        assertEquals("Carol joined Test Gauntlet", inbox.view(bob).items().getFirst().title());
    }

    @Test
    void anInviteClosesWhenTheDraftingEndsAndCanBeDeclined() {
        String g = gauntlet(bob);
        befriend(alice, carol);
        befriend(alice, dave);
        invites.inviteToGauntlet(g, new SendRequest(List.of(id(carol), id(dave))), alice);

        Item toDave = inbox.view(dave).items().getFirst();
        invites.decline(toDave.invite().id(), dave);
        assertEquals("DECLINED", inbox.view(dave).items().getFirst().invite().status());
        assertTrue(inbox.view(alice).items().isEmpty(), "declining doesn't tell anyone");

        gauntlets.end(g, alice);
        Item toCarol = inbox.view(carol).items().getFirst();
        assertEquals("CLOSED", toCarol.invite().status());
        assertTrue(invites.pending(carol).isEmpty());
        assertEquals(HttpStatus.GONE, status(() -> invites.accept(toCarol.invite().id(), carol)));
        assertEquals(HttpStatus.CONFLICT, status(() -> invites.inviteToGauntlet(g, new SendRequest(List.of(id(carol))), alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> invites.accept(toCarol.invite().id(), dave)), "only the invitee");
    }

    @Test
    void leagueInvitesAreTheOwnersAndMakeAMember() {
        long league = jdbc.queryForObject("insert into league (name, created_by) values ('Classic', ?) returning id", Long.class, alice.userId());
        jdbc.update("insert into league_member (league_id, user_id, display_name, role) values (?, ?, 'Alice', 'OWNER')", league, alice.userId());
        jdbc.update("insert into league_member (league_id, user_id, display_name, role) values (?, ?, 'Bob', 'MEMBER')", league, bob.userId());
        String lid = ids.encode(PublicIdType.LEAGUE, league);
        befriend(alice, carol);
        befriend(bob, dave);
        assertEquals(HttpStatus.FORBIDDEN, status(() -> invites.inviteToLeague(lid, new SendRequest(List.of(id(dave))), bob)), "members don't invite");
        invites.inviteToLeague(lid, new SendRequest(List.of(id(carol))), alice);
        Item invite = inbox.view(carol).items().getFirst();
        assertEquals(Kind.LEAGUE_INVITE, invite.kind());
        assertEquals(lid, invites.accept(invite.invite().id(), carol).leagueId());
        assertEquals(1, jdbc.queryForObject("select count(*) from league_member where league_id = ? and user_id = ?", Integer.class,
                league, carol.userId()));
        // YGO-292: accepting again while in is fine, and joins nobody twice.
        assertEquals(lid, invites.accept(invite.invite().id(), carol).leagueId());
        assertEquals(1, jdbc.queryForObject("select count(*) from notification where user_id = ? and kind = 'INVITE_ACCEPTED'",
                Integer.class, alice.userId()), "told once");

        // Removed, the old invite doesn't bring her back.
        membership.removeMember(lid, memberId(league, carol), alice);
        assertEquals(HttpStatus.GONE, status(() -> invites.accept(invite.invite().id(), carol)));
        assertEquals(0, jdbc.queryForObject("select count(*) from league_member where league_id = ? and user_id = ?", Integer.class,
                league, carol.userId()));

        // Nor does one still waiting when she's removed (Dave joined by a link meanwhile): removing closes it.
        befriend(alice, dave);
        invites.inviteToLeague(lid, new SendRequest(List.of(id(dave))), alice);
        jdbc.update("insert into league_member (league_id, user_id, display_name, role) values (?, ?, 'Dave', 'MEMBER')", league, dave.userId());
        Item toDave = inbox.view(dave).items().stream().filter(i -> i.kind() == Kind.LEAGUE_INVITE).findFirst().orElseThrow();
        membership.removeMember(lid, memberId(league, dave), alice);
        assertEquals(HttpStatus.GONE, status(() -> invites.accept(toDave.invite().id(), dave)));
        assertTrue(invites.pending(dave).isEmpty());
    }

    String memberId(long league, CurrentUser user) {
        return ids.encode(PublicIdType.LEAGUE_MEMBER, jdbc.queryForObject("select id from league_member where league_id = ? and user_id = ?",
                Long.class, league, user.userId()));
    }

    @Test
    void gauntletResultsRingTheBell() {
        String g = gauntlet(bob);
        draftAll(g, alice);
        draftAll(g, bob);
        String bobPlayer = gauntlets.view(g, bob).you().playerId();
        String m = results.report(g, new GauntletResults.ReportRequest(bobPlayer, 2, 1), alice).matches().getFirst().id();
        Item reported = inbox.view(bob).items().getFirst();
        assertEquals(Kind.GAUNTLET_RESULT_REPORTED, reported.kind());
        assertEquals("Test Gauntlet: You 1–2 Alice. Confirm it, or dispute it if it's wrong.", reported.detail());

        results.dispute(g, m, new GauntletResults.DisputeRequest("it was 2-2"), bob);
        assertEquals(Kind.GAUNTLET_RESULT_DISPUTED, inbox.view(alice).items().getFirst().kind());

        results.reportAgain(g, m, new GauntletResults.ScoreRequest(1, 2), alice);
        results.confirm(g, m, bob);
        Item confirmed = inbox.view(alice).items().getFirst();
        assertEquals("Bob confirmed your result", confirmed.title());
        assertTrue(confirmed.detail().contains("You 1–2 Bob"), confirmed.detail());

        // Auto-confirm tells both.
        String m2 = results.report(g, new GauntletResults.ReportRequest(bobPlayer, 1, 0), alice).matches().getFirst().id();
        assertNotNull(m2);
        assertEquals(1, results.autoConfirmDue(Instant.now().plus(4, ChronoUnit.DAYS)));
        assertEquals(Kind.GAUNTLET_RESULT_CONFIRMED, inbox.view(alice).items().getFirst().kind());
        assertEquals(Kind.GAUNTLET_RESULT_CONFIRMED, inbox.view(bob).items().getFirst().kind());
    }

    // ---- helpers ----

    private void befriend(CurrentUser a, CurrentUser b) {
        jdbc.update("insert into friendship (requester_id, addressee_id, status, accepted_at) values (?, ?, 'ACCEPTED', now())",
                a.userId(), b.userId());
    }

    /** A Gauntlet created by Alice that {@code others} have joined. */
    private String gauntlet(CurrentUser... others) {
        String id = gauntlets.create(new CreateRequest("Test Gauntlet", CUTOFF, null, SMALL), alice);
        String code = gauntlets.view(id, alice).joinCode();
        for (CurrentUser u : others) gauntlets.join(code, u);
        return id;
    }

    private void draftAll(String id, CurrentUser who) {
        Optional<OfferView> offer = gauntlets.offer(id, who);
        while (offer.isPresent()) offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), who);
    }

    private String id(CurrentUser u) {
        return ids.encode(PublicIdType.USER, u.userId());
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
