package com.ygoleague.friend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.friend.Friends.FriendsView;
import com.ygoleague.friend.Friends.Relation;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Friends (YGO-81) against Postgres: requests between people who've played together, friend links, removing. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.results.auto-confirm.enabled=false"})
@Import(PostgresTestConfig.class)
class FriendsTest {

    @Autowired Friends friends;
    @Autowired AppUserRepository users;
    @Autowired PublicIds ids;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice, bob, carol, dave;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate notification, friendship, league_member, league, user_identity, app_user restart identity cascade");
        alice = user("Alice");
        bob = user("Bob");
        carol = user("Carol");
        dave = user("Dave");
        long league = jdbc.queryForObject("insert into league (name, created_by) values ('L', ?) returning id", Long.class,
                alice.userId());
        for (CurrentUser u : new CurrentUser[] {alice, bob, carol}) {
            jdbc.update("insert into league_member (league_id, user_id, display_name, role) values (?, ?, ?, 'MEMBER')",
                    league, u.userId(), u.displayName());
        }
    }

    @Test
    void aRequestWaitsForTheOtherToAccept() {
        FriendsView v = friends.view(alice);
        assertEquals(2, v.suggestions().size(), "Bob and Carol share her league; Dave doesn't");
        assertEquals(1, v.suggestions().getFirst().leagues());

        assertEquals(Relation.OUTGOING, friends.request(id(bob), alice));
        assertEquals(Relation.OUTGOING, friends.request(id(bob), alice), "asking twice is fine");
        assertEquals(1, friends.view(alice).outgoing().size());
        assertEquals(1, friends.view(alice).suggestions().size(), "Bob left the suggestions");
        assertEquals("Alice", friends.incoming(bob).getFirst().name(), "Bob's Needs you");
        assertEquals(Relation.INCOMING, friends.status(bob.userId(), alice.userId()).relation());
        assertTrue(friends.friendIds(alice.userId()).isEmpty(), "not friends until accepted");

        friends.accept(id(alice), bob);
        assertEquals(Set.of(bob.userId()), friends.friendIds(alice.userId()));
        assertEquals(Set.of(alice.userId()), friends.friendIds(bob.userId()));
        assertEquals("Bob", friends.view(alice).friends().getFirst().name());
        assertTrue(friends.incoming(bob).isEmpty());
    }

    @Test
    void askingSomeoneWhoAskedYouAcceptsTheirs() {
        friends.request(id(bob), alice);
        assertEquals(Relation.FRIENDS, friends.request(id(alice), bob));
        assertEquals(1, jdbc.queryForObject("select count(*) from friendship", Integer.class));
    }

    @Test
    void strangersNeedTheLink() {
        assertEquals(HttpStatus.FORBIDDEN, status(() -> friends.request(id(dave), alice)), "Dave never played with her");
        assertFalse(friends.status(alice.userId(), dave.userId()).canRequest());
        assertTrue(friends.status(alice.userId(), bob.userId()).canRequest());
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> friends.request(id(alice), alice)));

        String code = friends.view(alice).linkCode();
        assertEquals(code, friends.view(alice).linkCode(), "made once, then kept");
        assertEquals("Alice", friends.preview(code, null).name(), "the preview works signed out");
        assertEquals(Relation.NONE, friends.preview(code, dave).relation());
        assertEquals(Relation.FRIENDS, friends.acceptLink(code, dave), "her link counts as her acceptance");
        assertEquals(Relation.FRIENDS, friends.preview(code, dave).relation());
        assertEquals(Relation.FRIENDS, friends.acceptLink(code, dave), "opening it again changes nothing");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> friends.acceptLink(code, alice)), "not your own");

        friends.request(id(alice), bob);
        friends.acceptLink(code, bob);
        assertEquals(Set.of(bob.userId(), dave.userId()), friends.friendIds(alice.userId()), "a pending request is accepted by the link");

        String fresh = friends.newLink(alice);
        assertNotEquals(code, fresh);
        assertEquals(HttpStatus.NOT_FOUND, status(() -> friends.preview(code, carol)), "the old link stops working");
        assertEquals(2, friends.friendIds(alice.userId()).size(), "friends made through it stay");
    }

    @Test
    void decliningCancellingAndRemovingLeaveNothing() {
        friends.request(id(bob), alice);
        friends.remove(id(alice), bob);   // Bob declines
        assertEquals(Relation.NONE, friends.status(alice.userId(), bob.userId()).relation());
        assertTrue(friends.status(alice.userId(), bob.userId()).canRequest(), "she may ask again");

        friends.request(id(carol), alice);
        friends.remove(id(carol), alice);   // Alice cancels
        assertTrue(friends.incoming(carol).isEmpty());
        // YGO-295: asking again and again rings Carol's bell once a day, not every time.
        friends.request(id(carol), alice);
        friends.remove(id(carol), alice);
        friends.request(id(carol), alice);
        assertEquals(1, jdbc.queryForObject("select count(*) from notification where user_id = ? and kind = 'FRIEND_REQUEST'",
                Integer.class, carol.userId()));
        assertEquals(1, friends.incoming(carol).size(), "the request itself stands");
        friends.remove(id(carol), alice);

        friends.request(id(bob), alice);
        friends.accept(id(alice), bob);
        friends.remove(id(alice), bob);   // either side removes a friend
        assertTrue(friends.friendIds(alice.userId()).isEmpty());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> friends.accept(id(bob), alice)), "nothing to accept");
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
}
