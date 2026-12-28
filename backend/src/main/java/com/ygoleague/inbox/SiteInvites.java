package com.ygoleague.inbox;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.friend.Friends;
import com.ygoleague.gauntlet.GauntletService;
import com.ygoleague.inbox.Inbox.Kind;
import com.ygoleague.inbox.Inbox.Note;
import com.ygoleague.league.LeagueAccess;
import com.ygoleague.league.LeagueMembership;
import com.ygoleague.league.LeagueRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Invites sent from the site (YGO-82): to a Gauntlet (by any of its players, while joining is open) or a league (by its
 * owner), and only to friends (Theo, 2026-12-03); anyone else still gets the invite link. Each lands in the invitee's
 * bell and Home's Needs you, with Join and Decline. Joining tells whoever invited them.
 */
@Service
public class SiteInvites {

    /** A friend as the invite picker shows them: CAN_INVITE, INVITED (waiting on them) or IN (already playing / a member). */
    public record Invitable(String userId, String name, Long avatarPasscode, String state) {}

    public record SendRequest(List<String> userIds) {}

    public record Sent(int sent) {}

    /** Where accepting took you: one of the two is set. */
    public record Joined(String gauntletId, String leagueId) {}

    /** A pending invite to you, for Home's Needs you: what to, its name, and who sent it. */
    public record Pending(String id, String kind, String name, String from, Instant at) {}

    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final Friends friends;
    private final Inbox inbox;
    private final GauntletService gauntlets;
    private final LeagueMembership membership;
    private final LeagueAccess leagueAccess;

    public SiteInvites(JdbcClient jdbc, PublicIds ids, Friends friends, Inbox inbox, GauntletService gauntlets,
                       LeagueMembership membership, LeagueAccess leagueAccess) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.friends = friends;
        this.inbox = inbox;
        this.gauntlets = gauntlets;
        this.membership = membership;
        this.leagueAccess = leagueAccess;
    }

    // ---- Gauntlets ------------------------------------------------------------------------------

    /** Your friends, and whether each can be invited to this Gauntlet. */
    @Transactional(readOnly = true)
    public List<Invitable> gauntletInvitable(String gauntletId, CurrentUser user) {
        Target t = gauntlet(gauntletId, user);
        return invitable(user, t);
    }

    @Transactional
    public Sent inviteToGauntlet(String gauntletId, SendRequest req, CurrentUser user) {
        Target t = gauntlet(gauntletId, user);
        if (!t.open()) throw new ResponseStatusException(HttpStatus.CONFLICT, "The drafting has ended, so nobody else can join");
        return send(t, req, user);
    }

    private Target gauntlet(String gauntletId, CurrentUser user) {
        long id = ids.decode(PublicIdType.GAUNTLET, gauntletId).orElseThrow(SiteInvites::notFound);
        record G(String name, boolean open) {}
        G g = jdbc.sql("""
                        select g.name, g.status = 'OPEN' from gauntlet g
                        where g.id = :g and g.archived_at is null
                          and exists (select 1 from gauntlet_player p where p.gauntlet_id = g.id and p.user_id = :u)""")
                .param("g", id).param("u", user.userId())
                .query((rs, n) -> new G(rs.getString(1), rs.getBoolean(2))).optional().orElseThrow(SiteInvites::notFound);
        return new Target(id, null, g.name(), g.open(), "/gauntlets/" + gauntletId);
    }

    // ---- Leagues --------------------------------------------------------------------------------

    /** Your friends, and whether each can be invited to this league (its owner only). */
    @Transactional(readOnly = true)
    public List<Invitable> leagueInvitable(String leagueId, CurrentUser user) {
        return invitable(user, league(leagueId, user));
    }

    @Transactional
    public Sent inviteToLeague(String leagueId, SendRequest req, CurrentUser user) {
        return send(league(leagueId, user), req, user);
    }

    private Target league(String leagueId, CurrentUser user) {
        var owner = leagueAccess.require(leagueId, user, LeagueRole.OWNER);
        return new Target(null, owner.getLeague().getId(), owner.getLeague().getName(), true, "/leagues/" + leagueId);
    }

    // ---- Shared ---------------------------------------------------------------------------------

    /** What an invite is to: a Gauntlet ({@code gauntletId}) or a league ({@code leagueId}). */
    private record Target(Long gauntletId, Long leagueId, String name, boolean open, String link) {
        boolean isGauntlet() { return gauntletId != null; }
    }

    private List<Invitable> invitable(CurrentUser user, Target t) {
        Set<Long> mine = friends.friendIds(user.userId());
        if (mine.isEmpty()) return List.of();
        Set<Long> in = new java.util.HashSet<>(t.isGauntlet()
                ? jdbc.sql("select user_id from gauntlet_player where gauntlet_id = :g").param("g", t.gauntletId()).query(Long.class).list()
                : jdbc.sql("select user_id from league_member where league_id = :l and user_id is not null").param("l", t.leagueId())
                        .query(Long.class).list());
        Set<Long> invited = new java.util.HashSet<>(jdbc.sql("""
                        select invitee_id from site_invite where status = 'PENDING'
                          and (gauntlet_id = :g or league_id = :l)""")
                .param("g", t.gauntletId(), java.sql.Types.BIGINT).param("l", t.leagueId(), java.sql.Types.BIGINT)
                .query(Long.class).list());
        List<Invitable> out = new ArrayList<>();
        jdbc.sql("select id, display_name, avatar_passcode from app_user where id in (:ids)").param("ids", mine)
                .query((rs, n) -> {
                    long id = rs.getLong(1);
                    String state = in.contains(id) ? "IN" : invited.contains(id) ? "INVITED" : "CAN_INVITE";
                    return new Invitable(ids.encode(PublicIdType.USER, id), rs.getString(2), (Long) rs.getObject(3), state);
                })
                .list().forEach(out::add);
        out.sort(Comparator.comparing(Invitable::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Sends to each friend not already in it or invited; anyone else in the list is refused. */
    private Sent send(Target t, SendRequest req, CurrentUser user) {
        if (req == null || req.userIds() == null || req.userIds().isEmpty()) throw bad("Choose who to invite");
        Set<Long> mine = friends.friendIds(user.userId());
        Set<Long> targets = new LinkedHashSet<>();
        for (String uid : req.userIds()) {
            long id = ids.decode(PublicIdType.USER, uid).orElseThrow(() -> bad("No such player"));
            if (!mine.contains(id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only invite friends; send anyone else the invite link");
            targets.add(id);
        }
        int sent = 0;
        String what = t.isGauntlet() ? "the Gauntlet " + t.name() : "the league " + t.name();
        for (long invitee : targets) {
            boolean in = t.isGauntlet()
                    ? jdbc.sql("select exists (select 1 from gauntlet_player where gauntlet_id = :g and user_id = :u)")
                            .param("g", t.gauntletId()).param("u", invitee).query(Boolean.class).single()
                    : jdbc.sql("select exists (select 1 from league_member where league_id = :l and user_id = :u)")
                            .param("l", t.leagueId()).param("u", invitee).query(Boolean.class).single();
            if (in) continue;
            Long invite = jdbc.sql("""
                            insert into site_invite (gauntlet_id, league_id, inviter_id, invitee_id) values (:g, :l, :by, :to)
                            on conflict do nothing returning id""")
                    .param("g", t.gauntletId(), java.sql.Types.BIGINT).param("l", t.leagueId(), java.sql.Types.BIGINT)
                    .param("by", user.userId()).param("to", invitee).query(Long.class).optional().orElse(null);
            if (invite == null) continue;   // already invited and waiting
            inbox.send(invitee, Note.of(t.isGauntlet() ? Kind.GAUNTLET_INVITE : Kind.LEAGUE_INVITE, user.userId(),
                    user.displayName() + " invited you to " + what,
                    t.isGauntlet() ? "A deck draft: join and draft at your own pace." : "Join to draft a team and play.", t.link()).invite(invite));
            sent++;
        }
        return new Sent(sent);
    }

    // ---- Answering ------------------------------------------------------------------------------

    private record Invite(long id, Long gauntletId, Long leagueId, long inviter, String status, String name) {}

    private Invite mine(String inviteId, CurrentUser user) {
        long id = ids.decode(PublicIdType.SITE_INVITE, inviteId).orElseThrow(SiteInvites::notFound);
        return jdbc.sql("""
                        select i.id, i.gauntlet_id, i.league_id, i.inviter_id, i.status, coalesce(g.name, l.name)
                        from site_invite i left join gauntlet g on g.id = i.gauntlet_id left join league l on l.id = i.league_id
                        where i.id = :i and i.invitee_id = :u for update of i""")
                .param("i", id).param("u", user.userId())
                .query((rs, n) -> new Invite(rs.getLong(1), (Long) rs.getObject(2), (Long) rs.getObject(3), rs.getLong(4),
                        rs.getString(5), rs.getString(6)))
                .optional().orElseThrow(SiteInvites::notFound);
    }

    /** Joins the Gauntlet or league; tells whoever invited you. */
    @Transactional
    public Joined accept(String inviteId, CurrentUser user) {
        Invite i = mine(inviteId, user);
        if (i.status().equals("DECLINED")) throw new ResponseStatusException(HttpStatus.CONFLICT, "You declined this invite");
        if (!i.status().equals("PENDING")) {
            // YGO-292: an invite joins once. Used before, it ran the join again, so a removed member was back in with a
            // click; closed ones (an archived league, a removal) worked too. Accepting again while still in is fine.
            if (i.status().equals("ACCEPTED")) {
                Joined still = stillIn(i, user.userId());
                if (still != null) return still;
            }
            throw new ResponseStatusException(HttpStatus.GONE, "This invite can't be used any more: ask for a new one");
        }
        if (i.gauntletId() != null && !jdbc.sql("""
                        select status = 'OPEN' and archived_at is null from gauntlet where id = :g""")
                .param("g", i.gauntletId()).query(Boolean.class).single()
                && !jdbc.sql("select exists (select 1 from gauntlet_player where gauntlet_id = :g and user_id = :u)")
                        .param("g", i.gauntletId()).param("u", user.userId()).query(Boolean.class).single()) {
            // Checked here rather than caught from the join, which would leave the transaction marked for rollback.
            throw new ResponseStatusException(HttpStatus.GONE, "This Gauntlet's drafting has ended, so it can't be joined");
        }
        Joined joined = i.gauntletId() != null
                ? new Joined(gauntlets.joinByInvite(i.gauntletId(), user.userId()), null)
                : new Joined(null, membership.joinByInvite(i.leagueId(), user.userId()));
        close(i.id(), "ACCEPTED");
        String link = joined.gauntletId() != null ? "/gauntlets/" + joined.gauntletId() : "/leagues/" + joined.leagueId();
        inbox.send(i.inviter(), Note.of(Kind.INVITE_ACCEPTED, user.userId(), user.displayName() + " joined " + i.name(),
                i.gauntletId() != null ? "They accepted your invite to the Gauntlet." : "They accepted your invite to the league.", link));
        return joined;
    }

    /** Where an accepted invite took you, if you're still there; else null. */
    private Joined stillIn(Invite i, long userId) {
        if (i.gauntletId() != null) {
            boolean in = jdbc.sql("select exists (select 1 from gauntlet_player where gauntlet_id = :g and user_id = :u)")
                    .param("g", i.gauntletId()).param("u", userId).query(Boolean.class).single();
            return in ? new Joined(ids.encode(PublicIdType.GAUNTLET, i.gauntletId()), null) : null;
        }
        boolean in = jdbc.sql("select exists (select 1 from league_member where league_id = :l and user_id = :u)")
                .param("l", i.leagueId()).param("u", userId).query(Boolean.class).single();
        return in ? new Joined(null, ids.encode(PublicIdType.LEAGUE, i.leagueId())) : null;
    }

    @Transactional
    public void decline(String inviteId, CurrentUser user) {
        Invite i = mine(inviteId, user);
        if (i.status().equals("PENDING")) close(i.id(), "DECLINED");
    }

    private void close(long inviteId, String status) {
        jdbc.sql("update site_invite set status = :s, answered_at = now() where id = :i").param("s", status).param("i", inviteId).update();
        inbox.readInvite(inviteId);
    }

    /** Invites waiting for you that can still be taken up (the Gauntlet still open; not already in it). */
    @Transactional(readOnly = true)
    public List<Pending> pending(CurrentUser user) {
        return jdbc.sql("""
                        select i.id, case when i.gauntlet_id is not null then 'GAUNTLET' else 'LEAGUE' end, coalesce(g.name, l.name),
                               u.display_name, i.created_at
                        from site_invite i join app_user u on u.id = i.inviter_id
                        left join gauntlet g on g.id = i.gauntlet_id left join league l on l.id = i.league_id
                        where i.invitee_id = :u and i.status = 'PENDING'
                          and (i.league_id is not null or (g.status = 'OPEN' and g.archived_at is null))
                          and not exists (select 1 from gauntlet_player p where p.gauntlet_id = i.gauntlet_id and p.user_id = :u)
                          and not exists (select 1 from league_member m where m.league_id = i.league_id and m.user_id = :u)
                        order by i.created_at desc""")
                .param("u", user.userId())
                .query((rs, n) -> new Pending(ids.encode(PublicIdType.SITE_INVITE, rs.getLong(1)), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getTimestamp(5).toInstant()))
                .list();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such invite");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
