package com.ygoleague.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.gauntlet.GauntletResults;
import com.ygoleague.gauntlet.GauntletService;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletSettings;
import com.ygoleague.profile.PlayerProfiles.ProfileView;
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
import org.springframework.web.server.ResponseStatusException;

/** Profiles (YGO-84): Gauntlet stats and top cards, who sees a real name, shared leagues only, head to head. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.results.auto-confirm.enabled=false",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class PlayerProfilesTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    static final GauntletSettings SMALL = new GauntletSettings(20, null, null, null, null, null);

    @Autowired PlayerProfiles profiles;
    @Autowired GauntletService gauntlets;
    @Autowired GauntletResults results;
    @Autowired AppUserRepository users;
    @Autowired PublicIds ids;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice, bob, carol;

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
        jdbc.update("update app_user set first_name = 'Alice', last_name = 'Liddell' where id = ?", alice.userId());
    }

    @Test
    void gauntletStatsTopCardsAndHeadToHead() {
        String g = gauntlets.create(new CreateRequest("G", CUTOFF, null, SMALL), alice);
        gauntlets.join(gauntlets.view(g, alice).joinCode(), bob);
        draftAll(g, alice);
        assertEquals(0, profiles.view(id(alice), bob).gauntlet().gauntlets(), "a draft counts once it has concluded");
        assertTrue(profiles.view(id(alice), bob).topCards().isEmpty());
        draftAll(g, bob);
        String m = results.report(g, new GauntletResults.ReportRequest(gauntlets.view(g, bob).you().playerId(), 2, 1), alice)
                .matches().getFirst().id();
        results.confirm(g, m, bob);

        ProfileView v = profiles.view(id(alice), bob);
        assertEquals("Alice", v.header().username());
        assertNull(v.header().realName(), "not friends: no real name");
        assertEquals(1, v.gauntlet().gauntlets());
        assertEquals(1, v.gauntlet().decks());
        assertEquals(1, v.gauntlet().ladder().entries().size());
        assertEquals(3, v.topCards().size());
        assertTrue(v.topCards().getFirst().picks() >= v.topCards().get(2).picks(), "most first");
        assertEquals(1, v.headToHead().gauntletGamesWon(), "Bob's side: he won 1");
        assertEquals(2, v.headToHead().gauntletGamesLost());

        ProfileView own = profiles.view(id(alice), alice);
        assertTrue(own.header().you());
        assertEquals("Alice Liddell", own.header().realName(), "you see your own");
        assertNull(own.headToHead());

        jdbc.update("insert into friendship (requester_id, addressee_id, status, accepted_at) values (?, ?, 'ACCEPTED', now())",
                alice.userId(), bob.userId());
        assertEquals("Alice Liddell", profiles.view(id(alice), bob).header().realName(), "friends see it");
        assertNull(profiles.view(id(alice), carol).header().realName());
    }

    @Test
    void onlySharedLeaguesShow() {
        long shared = league("Shared", alice, bob);
        league("Private", alice);
        assertEquals(List.of("Shared"), profiles.view(id(alice), bob).leagues().stream().map(PlayerProfiles.LeagueCard::league).toList());
        assertEquals(2, profiles.view(id(alice), alice).leagues().size(), "all of your own");
        assertTrue(profiles.view(id(alice), carol).leagues().isEmpty());
        assertNull(profiles.view(id(alice), bob).leagues().getFirst().season(), "no season yet");
        assertEquals(ids.encode(PublicIdType.LEAGUE, shared), profiles.view(id(alice), bob).leagues().getFirst().leagueId());
        assertThrows(ResponseStatusException.class, () -> profiles.view("nope", bob));
    }

    @Test
    void onlyTheThreeMostRecentLeaguesShowWithTheCount() {
        // YGO-144: by the newest season, else when the league was made; the Leagues page has the rest.
        for (int i = 1; i <= 5; i++) {
            long l = league("L" + i, alice);
            jdbc.update("update league set created_at = now() - make_interval(days => ?) where id = ?", 10 - i, l);
        }
        long old = jdbc.queryForObject("select id from league where name = 'L1'", Long.class);
        jdbc.update("insert into season (league_id, name, created_at) values (?, 'Fresh', now())", old);   // a new season lifts L1
        PlayerProfiles.ProfileView mine = profiles.view(id(alice), alice);
        assertEquals(List.of("L1", "L5", "L4"), mine.leagues().stream().map(PlayerProfiles.LeagueCard::league).toList());
        assertEquals(5, mine.leagueCount());
    }

    @Test
    void outcomesFromOneSeat() {
        var win = new com.ygoleague.competition.Standings.Result<>(1L, 2L, 2, 1, null);
        assertEquals("W", PlayerProfiles.outcome(win, 1L));
        assertEquals("L", PlayerProfiles.outcome(win, 2L));
        assertEquals("D", PlayerProfiles.outcome(new com.ygoleague.competition.Standings.Result<>(1L, 2L, 1, 1, null), 2L));
        assertEquals("L", PlayerProfiles.outcome(new com.ygoleague.competition.Standings.Result<>(1L, 2L, 0, 0,
                com.ygoleague.competition.Standings.Forfeit.BOTH), 1L), "a double forfeit loses");
    }

    // ---- helpers ----

    private long league(String name, CurrentUser... members) {
        long id = jdbc.queryForObject("insert into league (name, created_by) values (?, ?) returning id", Long.class, name, members[0].userId());
        for (CurrentUser u : members) {
            jdbc.update("insert into league_member (league_id, user_id, display_name, role) values (?, ?, ?, 'MEMBER')", id, u.userId(), u.displayName());
        }
        return id;
    }

    private void draftAll(String id, CurrentUser who) {
        Optional<OfferView> offer = gauntlets.offer(id, who);
        while (offer.isPresent()) offer = gauntlets.pick(id, offer.get().pickNumber(), offer.get().cards().getFirst().cardId(), who);
    }

    private String id(CurrentUser u) {
        return ids.encode(PublicIdType.USER, u.userId());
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
