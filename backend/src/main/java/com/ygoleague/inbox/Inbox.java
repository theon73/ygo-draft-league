package com.ygoleague.inbox;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The bell in the header (YGO-82): a record of what happened that concerns you, newest first, with an unread count.
 * Home's Needs you is the to-do list; this is the history. Senders call {@link #send} inside their own transaction, so a
 * notification exists exactly when the change it describes does.
 *
 * <p>Theo, 2026-12-03: friend requests and acceptances, invites, Gauntlet and league results (reported against you,
 * disputed, confirmed), and trade offers, answers and messages. Not league draft turns.
 */
@Service
public class Inbox {

    /** What a notification is about; stored by name, so adding one needs no schema change. */
    public enum Kind {
        FRIEND_REQUEST, FRIEND_ACCEPTED,
        GAUNTLET_INVITE, LEAGUE_INVITE, INVITE_ACCEPTED,
        GAUNTLET_RESULT_REPORTED, GAUNTLET_RESULT_DISPUTED, GAUNTLET_RESULT_CONFIRMED,
        RESULT_REPORTED, RESULT_DISPUTED, RESULT_CONFIRMED,
        TRADE_OFFER, TRADE_ANSWERED, TRADE_MESSAGE,
        DUEL_INVITE, DUEL_JOINED
    }

    /** A site invite on a notification, as it stands now: {@code status} PENDING, ACCEPTED, DECLINED or CLOSED. */
    public record InviteState(String id, String status) {}

    /**
     * One notification. {@code count}: how many folded into it (messages in one conversation); {@code invite}: Join /
     * Decline, for an invite.
     */
    public record Item(String id, Kind kind, String title, String detail, String link, String actor, Long actorAvatar, String actorId, int count,
                       Instant at, boolean read, InviteState invite) {}

    public record InboxView(int unread, List<Item> items) {}

    /** How many the bell lists. */
    static final int LIMIT = 40;

    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final InboxEvents events;

    public Inbox(JdbcClient jdbc, PublicIds ids, InboxEvents events) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.events = events;
    }

    // ---- Sending --------------------------------------------------------------------------------

    /** What to send; {@link #to} fills in who. */
    public record Note(Kind kind, Long actorId, String title, String detail, String link, Long inviteId, String groupKey) {

        public static Note of(Kind kind, Long actorId, String title, String detail, String link) {
            return new Note(kind, actorId, title, detail, link, null, null);
        }

        public Note invite(long inviteId) {
            return new Note(kind, actorId, title, detail, link, inviteId, groupKey);
        }

        /** Folds into an unread notification with the same key: its title and detail are replaced and its count goes up. */
        public Note grouped(String key) {
            return new Note(kind, actorId, title, detail, link, inviteId, key);
        }
    }

    /**
     * Sends a notification to a user; nothing when {@code userId} is null (a placeholder league member) or is the actor
     * (nobody is told about their own doing).
     */
    public void send(Long userId, Note n) {
        if (userId == null || (n.actorId() != null && n.actorId().longValue() == userId)) return;
        if (n.groupKey() != null) {
            int folded = jdbc.sql("""
                            update notification set title = :t, detail = :d, link = :l, actor_id = :a, count = count + 1, created_at = now()
                            where id = (select id from notification where user_id = :u and group_key = :g and read_at is null
                                        order by created_at desc limit 1)""")
                    .param("t", n.title()).param("d", n.detail()).param("l", n.link()).param("a", n.actorId(), java.sql.Types.BIGINT)
                    .param("u", userId).param("g", n.groupKey()).update();
            if (folded > 0) { events.changed(userId); return; }
        }
        jdbc.sql("""
                        insert into notification (user_id, kind, actor_id, title, detail, link, invite_id, group_key)
                        values (:u, :k, :a, :t, :d, :l, :i, :g)""")
                .param("u", userId).param("k", n.kind().name()).param("a", n.actorId(), java.sql.Types.BIGINT)
                .param("t", n.title()).param("d", n.detail()).param("l", n.link())
                .param("i", n.inviteId(), java.sql.Types.BIGINT).param("g", n.groupKey()).update();
        events.changed(userId);
    }

    // ---- Reading --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public InboxView view(CurrentUser user) {
        List<Item> items = jdbc.sql("""
                        select n.id, n.kind, n.title, n.detail, n.link, a.display_name, a.avatar_passcode, n.count, n.created_at, n.actor_id,
                               n.read_at is not null, i.id as invite,
                               -- as it stands now: a pending invite to a Gauntlet that can't be joined any more is closed,
                               -- and one to something they've joined some other way counts as accepted
                               case when i.status <> 'PENDING' then i.status
                                    when exists (select 1 from gauntlet_player p where p.gauntlet_id = i.gauntlet_id and p.user_id = n.user_id)
                                      or exists (select 1 from league_member m where m.league_id = i.league_id and m.user_id = n.user_id)
                                      then 'ACCEPTED'
                                    when g.id is not null and (g.status <> 'OPEN' or g.archived_at is not null) then 'CLOSED'
                                    else 'PENDING' end as invite_status
                        from notification n
                        left join app_user a on a.id = n.actor_id
                        left join site_invite i on i.id = n.invite_id
                        left join gauntlet g on g.id = i.gauntlet_id
                        where n.user_id = :u order by n.created_at desc, n.id desc limit :max""")
                .param("u", user.userId()).param("max", LIMIT)
                .query((rs, row) -> {
                    Kind kind;
                    try {
                        kind = Kind.valueOf(rs.getString(2));
                    } catch (IllegalArgumentException e) {
                        return null;   // a kind this version no longer knows: leave it out
                    }
                    Long invite = (Long) rs.getObject("invite");
                    return new Item(ids.encode(PublicIdType.NOTIFICATION, rs.getLong(1)), kind, rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), (Long) rs.getObject(7),
                            rs.getObject("actor_id") == null ? null : ids.encode(PublicIdType.USER, rs.getLong("actor_id")),
                            rs.getInt(8), rs.getTimestamp(9).toInstant(),
                            rs.getBoolean(11), invite == null ? null
                                    : new InviteState(ids.encode(PublicIdType.SITE_INVITE, invite), rs.getString("invite_status")));
                })
                .list().stream().filter(java.util.Objects::nonNull).toList();
        return new InboxView(unread(user.userId()), items);
    }

    @Transactional(readOnly = true)
    public int unread(CurrentUser user) {
        return unread(user.userId());
    }

    private int unread(long userId) {
        return jdbc.sql("select count(*) from notification where user_id = :u and read_at is null").param("u", userId)
                .query(Integer.class).single();
    }

    /** Marks one as read (opening it). */
    @Transactional
    public void read(String id, CurrentUser user) {
        long n = ids.decode(PublicIdType.NOTIFICATION, id).orElseThrow(Inbox::notFound);
        int changed = jdbc.sql("update notification set read_at = coalesce(read_at, now()) where id = :n and user_id = :u")
                .param("n", n).param("u", user.userId()).update();
        if (changed == 0) throw notFound();
    }

    /** Marks everything read. */
    @Transactional
    public void readAll(CurrentUser user) {
        jdbc.sql("update notification set read_at = now() where user_id = :u and read_at is null").param("u", user.userId()).update();
    }

    /** Marks read whatever points at an invite once it's answered, so the count doesn't keep asking. */
    void readInvite(long inviteId) {
        jdbc.sql("update notification set read_at = coalesce(read_at, now()) where invite_id = :i").param("i", inviteId).update();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such notification");
    }
}
