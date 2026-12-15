package com.ygoleague.season.schedule;

import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * League matches played on the site (YGO-192), as the schedule and the bracket show them: for each league match, the
 * site match under way for it, or the one its result was recorded from. No Spring here beyond the query.
 */
public final class SiteMatches {

    /**
     * A league match's site match: its code (the match page is {@code /duels/match/<code>}), its status (OPEN while the
     * opponent hasn't joined, DECIDING or PLAYING, FINISHED once it recorded the result).
     */
    public record SiteRef(String code, String status) {}

    private SiteMatches() {}

    /** Per league match of the season: its site match, if any (an unfinished one first, else the result's). */
    static Map<Long, SiteRef> of(JdbcClient jdbc, long seasonId) {
        Map<Long, SiteRef> out = new HashMap<>();
        jdbc.sql("""
                        select d.season_match_id, d.code, d.status from duel_match d join season_match m on m.id = d.season_match_id
                        where m.season_id = :s and (d.status in ('OPEN', 'DECIDING', 'PLAYING')
                              or d.id in (select r.duel_match_id from match_report r where r.match_id = m.id and r.status = 'CONFIRMED'))""")
                .param("s", seasonId)
                .query(rs -> {
                    SiteRef ref = new SiteRef(rs.getString(2), rs.getString(3));
                    // An unfinished one wins over a finished one (a replayed result's match is reopened, never both).
                    out.merge(rs.getLong(1), ref, (old, neu) -> "FINISHED".equals(old.status()) ? neu : old);
                });
        return out;
    }

    /** The league matches of the season whose two players both have an account on the site. */
    static java.util.Set<Long> withAccounts(JdbcClient jdbc, long seasonId) {
        return java.util.Set.copyOf(jdbc.sql("""
                        select m.id from season_match m
                        join season_player ap on ap.id = m.player_a_id join league_member am on am.id = ap.league_member_id
                        join season_player bp on bp.id = m.player_b_id join league_member bm on bm.id = bp.league_member_id
                        where m.season_id = :s and am.user_id is not null and bm.user_id is not null""")
                .param("s", seasonId).query(Long.class).list());
    }

    /** Whether the viewer may start or open the match on the site: theirs, both players known with accounts, not final. */
    static boolean canPlay(boolean active, boolean mine, boolean ready, boolean accounts, String resultStatus) {
        return active && mine && ready && accounts && !"CONFIRMED".equals(resultStatus);
    }

    /** Reporting by hand isn't offered while a site match is past its lobby (it records the result itself). */
    static boolean underWay(SiteRef ref) {
        return ref != null && ("DECIDING".equals(ref.status()) || "PLAYING".equals(ref.status()));
    }
}
