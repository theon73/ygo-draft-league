package com.ygoleague.friend;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.inbox.Inbox;
import com.ygoleague.inbox.Inbox.Kind;
import com.ygoleague.inbox.Inbox.Note;
import com.ygoleague.league.InviteCodes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Friends (YGO-81, PLANNING: docs/hosting-readiness.md item 8a). There's no search by name (Theo, 2026-12-03: display
 * names aren't unique, and it would let strangers send requests). Two ways to add someone:
 * <ul>
 *   <li><b>Their friend link</b> ({@code /friend/<code>}): opening it makes you friends at once, since they shared it.
 *   <li><b>A request</b> to someone you've shared a Gauntlet or league with: they accept or decline.
 * </ul>
 * A request to someone who has already asked you accepts theirs. Declining, cancelling and removing delete the pair's row.
 */
@Service
public class Friends {

    /** The viewer's relation to someone: NONE, FRIENDS, OUTGOING (you asked them), INCOMING (they asked you), or YOU. */
    public enum Relation { NONE, FRIENDS, OUTGOING, INCOMING, YOU }

    /** Someone on the Friends page. {@code since}: when you became friends, or when the request was made. */
    public record Person(String userId, String name, Long avatarPasscode, Instant since) {}

    /**
     * Someone you've played with and could add (a suggestion): how many Gauntlets and leagues you share.
     */
    public record Suggestion(String userId, String name, Long avatarPasscode, int gauntlets, int leagues) {}

    /** The Friends page. {@code linkCode} is your friend link's code (made the first time). */
    public record FriendsView(String linkCode, List<Person> friends, List<Person> incoming, List<Person> outgoing,
                              List<Suggestion> suggestions) {}

    /**
     * What a friend link leads to; works signed out. {@code relation} is the viewer's relation to its owner (NONE when
     * signed out).
     */
    public record LinkPreview(String userId, String name, Long avatarPasscode, Relation relation) {}

    /** A person's relation to the viewer, for their history page: and whether the viewer may send a request. */
    public record Status(Relation relation, boolean canRequest) {}

    /** Suggestions shown at most. */
    static final int MAX_SUGGESTIONS = 50;

    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final Inbox inbox;

    public Friends(JdbcClient jdbc, PublicIds ids, Inbox inbox) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.inbox = inbox;
    }

    // ---- Reading --------------------------------------------------------------------------------

    @Transactional
    public FriendsView view(CurrentUser user) {
        long me = user.userId();
        List<Person> friends = new ArrayList<>();
        List<Person> incoming = new ArrayList<>();
        List<Person> outgoing = new ArrayList<>();
        record Line(long other, String name, Long avatar, String status, boolean iAsked, Instant created, Instant accepted) {}
        jdbc.sql("""
                        select case when f.requester_id = :me then f.addressee_id else f.requester_id end as other,
                               u.display_name, u.avatar_passcode, f.status, f.requester_id = :me, f.created_at, f.accepted_at
                        from friendship f
                        join app_user u on u.id = case when f.requester_id = :me then f.addressee_id else f.requester_id end
                        where :me in (f.requester_id, f.addressee_id)""")
                .param("me", me)
                .query((rs, n) -> new Line(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), rs.getString(4), rs.getBoolean(5),
                        rs.getTimestamp(6).toInstant(), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant()))
                .list()
                .forEach(r -> {
                    String uid = ids.encode(PublicIdType.USER, r.other());
                    if (r.status().equals("ACCEPTED")) friends.add(new Person(uid, r.name(), r.avatar(), r.accepted()));
                    else if (r.iAsked()) outgoing.add(new Person(uid, r.name(), r.avatar(), r.created()));
                    else incoming.add(new Person(uid, r.name(), r.avatar(), r.created()));
                });
        friends.sort(java.util.Comparator.comparing(Person::name, String.CASE_INSENSITIVE_ORDER));
        incoming.sort(java.util.Comparator.comparing(Person::since).reversed());
        outgoing.sort(java.util.Comparator.comparing(Person::since).reversed());
        return new FriendsView(linkCode(me), friends, incoming, outgoing, suggestions(me));
    }

    /** People you share a Gauntlet or league with and have no friendship or request with yet, most shared first. */
    private List<Suggestion> suggestions(long me) {
        return jdbc.sql("""
                        with shared as (
                            select o.user_id, 1 as g, 0 as l from gauntlet_player mine
                            join gauntlet_player o on o.gauntlet_id = mine.gauntlet_id and o.user_id <> mine.user_id
                            where mine.user_id = :me
                            union all
                            select o.user_id, 0, 1 from league_member mine
                            join league_member o on o.league_id = mine.league_id and o.user_id <> mine.user_id
                            where mine.user_id = :me and o.user_id is not null
                        )
                        select s.user_id, u.display_name, u.avatar_passcode, sum(s.g) as gauntlets, sum(s.l) as leagues
                        from shared s join app_user u on u.id = s.user_id
                        where not exists (select 1 from friendship f
                                          where least(f.requester_id, f.addressee_id) = least(:me, s.user_id)
                                            and greatest(f.requester_id, f.addressee_id) = greatest(:me, s.user_id))
                        group by s.user_id, u.display_name, u.avatar_passcode
                        order by sum(s.g) + sum(s.l) desc, u.display_name
                        limit :max""")
                .param("me", me).param("max", MAX_SUGGESTIONS)
                .query((rs, n) -> new Suggestion(ids.encode(PublicIdType.USER, rs.getLong(1)), rs.getString(2), (Long) rs.getObject(3),
                        rs.getInt(4), rs.getInt(5)))
                .list();
    }

    /** The user ids of your friends (accepted only), for the ladder's friends-only view. */
    @Transactional(readOnly = true)
    public Set<Long> friendIds(long userId) {
        return new HashSet<>(jdbc.sql("""
                        select case when requester_id = :me then addressee_id else requester_id end from friendship
                        where status = 'ACCEPTED' and :me in (requester_id, addressee_id)""")
                .param("me", userId).query(Long.class).list());
    }

    /** Your relation to someone, and whether you may send them a request (you share a Gauntlet or league). */
    @Transactional(readOnly = true)
    public Status status(long viewer, long other) {
        Relation r = relation(viewer, other);
        return new Status(r, r == Relation.NONE && shared(viewer, other));
    }

    Relation relation(long viewer, long other) {
        if (viewer == other) return Relation.YOU;
        return row(viewer, other).map(f -> f.status().equals("ACCEPTED") ? Relation.FRIENDS
                : f.requester() == viewer ? Relation.OUTGOING : Relation.INCOMING).orElse(Relation.NONE);
    }

    /** Whether two users share a Gauntlet or a league (so one may send the other a request). */
    boolean shared(long a, long b) {
        return jdbc.sql("""
                        select exists (select 1 from gauntlet_player x join gauntlet_player y on y.gauntlet_id = x.gauntlet_id
                                       where x.user_id = :a and y.user_id = :b)
                            or exists (select 1 from league_member x join league_member y on y.league_id = x.league_id
                                       where x.user_id = :a and y.user_id = :b)""")
                .param("a", a).param("b", b).query(Boolean.class).single();
    }

    // ---- Friend links ---------------------------------------------------------------------------

    /** Your friend link's code, made the first time it's needed. */
    private String linkCode(long userId) {
        String code = jdbc.sql("select friend_code from app_user where id = :u").param("u", userId).query(String.class).optional().orElse(null);
        return code != null ? code : newLink(userId);
    }

    /** A new friend link: the old one stops working. Friends already made through it stay friends. */
    @Transactional
    public String newLink(CurrentUser user) {
        return newLink(user.userId());
    }

    private String newLink(long userId) {
        String code = InviteCodes.next();
        jdbc.sql("update app_user set friend_code = :c where id = :u").param("c", code).param("u", userId).update();
        return code;
    }

    @Transactional(readOnly = true)
    public LinkPreview preview(String code, CurrentUser viewer) {
        long owner = byCode(code);
        record U(String name, Long avatar) {}
        U u = jdbc.sql("select display_name, avatar_passcode from app_user where id = :u").param("u", owner)
                .query((rs, n) -> new U(rs.getString(1), (Long) rs.getObject(2))).single();
        Relation r = viewer == null ? Relation.NONE : relation(viewer.userId(), owner);
        return new LinkPreview(ids.encode(PublicIdType.USER, owner), u.name(), u.avatar(), r);
    }

    /** Opening someone's friend link: you're friends now (a request either way is accepted). */
    @Transactional
    public Relation acceptLink(String code, CurrentUser user) {
        long owner = byCode(code);
        if (owner == user.userId()) throw bad("That's your own friend link");
        lockPair(owner, user.userId());
        Optional<Row> row = row(user.userId(), owner);
        if (row.isEmpty()) {
            jdbc.sql("insert into friendship (requester_id, addressee_id, status, accepted_at) values (:a, :b, 'ACCEPTED', now())")
                    .param("a", user.userId()).param("b", owner).update();
            inbox.send(owner, Note.of(Kind.FRIEND_ACCEPTED, user.userId(), user.displayName() + " added you as a friend",
                    "They opened your friend link.", profile(user.userId())));
        } else if (row.get().status().equals("PENDING")) {
            accept(row.get().id());
            accepted(row.get().requester(), user);
        }
        return Relation.FRIENDS;
    }

    private long byCode(String code) {
        return jdbc.sql("select id from app_user where friend_code = :c").param("c", code).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This friend link isn't valid"));
    }

    // ---- Requests -------------------------------------------------------------------------------

    /**
     * Asks someone to be friends: only someone you share a Gauntlet or league with (others need your link). If they've
     * already asked you, this accepts theirs. Asking twice is fine.
     */
    @Transactional
    public Relation request(String userId, CurrentUser user) {
        long other = decode(userId);
        long me = user.userId();
        if (other == me) throw bad("You can't add yourself");
        lockPair(me, other);
        Optional<Row> row = row(me, other);
        if (row.isPresent()) {
            Row f = row.get();
            if (f.status().equals("PENDING") && f.requester() == other) {
                accept(f.id());
                accepted(other, user);
                return Relation.FRIENDS;
            }
            return relation(me, other);
        }
        if (!shared(me, other)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only ask someone you've played with; ask them for their friend link");
        }
        jdbc.sql("insert into friendship (requester_id, addressee_id, status) values (:a, :b, 'PENDING')")
                .param("a", me).param("b", other).update();
        // YGO-295: asking, taking it back and asking again rang their bell each time. Once a day is enough; the
        // request itself is on their Friends page either way.
        boolean toldToday = jdbc.sql("""
                        select exists (select 1 from notification where user_id = :b and actor_id = :a and kind = :k
                                       and created_at > now() - interval '1 day')""")
                .param("a", me).param("b", other).param("k", Kind.FRIEND_REQUEST.name()).query(Boolean.class).single();
        if (!toldToday) inbox.send(other, Note.of(Kind.FRIEND_REQUEST, me, user.displayName() + " wants to be friends",
                "Accept or decline on your Friends page.", "/friends"));
        return Relation.OUTGOING;
    }

    /** Accepts their request. */
    @Transactional
    public void accept(String userId, CurrentUser user) {
        long other = decode(userId);
        Row f = row(user.userId(), other).filter(r -> r.status().equals("PENDING") && r.requester() == other)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There's no request from them"));
        accept(f.id());
        accepted(other, user);
    }

    /** Tells whoever asked that {@code by} accepted (YGO-82). */
    private void accepted(long requester, CurrentUser by) {
        inbox.send(requester, Note.of(Kind.FRIEND_ACCEPTED, by.userId(), by.displayName() + " accepted your friend request",
                "You're friends now.", profile(by.userId())));
    }

    /** A player's page: their ladder history (a profile page later, plan item 12). */
    private String profile(long userId) {
        return "/gauntlets/players/" + ids.encode(PublicIdType.USER, userId);
    }

    /** Declines their request, cancels yours, or removes a friend: either way the pair has nothing between them after. */
    @Transactional
    public void remove(String userId, CurrentUser user) {
        long other = decode(userId);
        jdbc.sql("""
                        delete from friendship where least(requester_id, addressee_id) = least(:a, :b)
                          and greatest(requester_id, addressee_id) = greatest(:a, :b)""")
                .param("a", user.userId()).param("b", other).update();
    }

    /** Requests waiting for you, newest first: for Home's "Needs you". */
    @Transactional(readOnly = true)
    public List<Person> incoming(CurrentUser user) {
        return jdbc.sql("""
                        select f.requester_id, u.display_name, u.avatar_passcode, f.created_at from friendship f
                        join app_user u on u.id = f.requester_id
                        where f.addressee_id = :me and f.status = 'PENDING' order by f.created_at desc""")
                .param("me", user.userId())
                .query((rs, n) -> new Person(ids.encode(PublicIdType.USER, rs.getLong(1)), rs.getString(2), (Long) rs.getObject(3),
                        rs.getTimestamp(4).toInstant()))
                .list();
    }

    // ---- Rows -----------------------------------------------------------------------------------

    private record Row(long id, long requester, String status) {}

    private Optional<Row> row(long a, long b) {
        return jdbc.sql("""
                        select id, requester_id, status from friendship
                        where least(requester_id, addressee_id) = least(:a, :b) and greatest(requester_id, addressee_id) = greatest(:a, :b)""")
                .param("a", a).param("b", b)
                .query((rs, n) -> new Row(rs.getLong(1), rs.getLong(2), rs.getString(3))).optional();
    }

    private void accept(long friendshipId) {
        jdbc.sql("update friendship set status = 'ACCEPTED', accepted_at = now() where id = :id and status = 'PENDING'")
                .param("id", friendshipId).update();
    }

    /**
     * Serialises changes to one pair (two people adding each other at once would otherwise both insert): a transaction
     * advisory lock on the pair, released at commit.
     */
    private void lockPair(long a, long b) {
        jdbc.sql("select pg_advisory_xact_lock(cast(:k1 as int), cast(:k2 as int))")
                .param("k1", (int) Math.min(a, b)).param("k2", (int) Math.max(a, b)).query((rs, n) -> 1).single();
    }

    private long decode(String userId) {
        long id = ids.decode(PublicIdType.USER, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such player"));
        if (jdbc.sql("select exists (select 1 from app_user where id = :u)").param("u", id).query(Boolean.class).single()) return id;
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such player");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
