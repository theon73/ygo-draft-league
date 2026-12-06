package com.ygoleague.league;

import com.ygoleague.auth.CurrentUser;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Deleting a league (YGO-103), the owner's call. Like Gauntlets (YGO-80/96), decided with Theo 2026-12-05:
 *
 * <ul>
 *   <li><b>No match result ever reported</b> in any of its seasons: it is deleted outright, with everything under it
 *       (seasons, drafts, pools, trades, ban lists, invites). Nobody loses a record that counted.
 *   <li><b>Otherwise it is archived</b> ({@code league.archived_at}): kept, read-only, for its members, who find it
 *       under Past leagues. Its invite links stop working, pending site invites close, its draft clock stops, and
 *       {@link ArchivedLeagueGuard} refuses every change.
 * </ul>
 */
@Service
public class LeagueDeletion {

    public enum Outcome { DELETED, ARCHIVED }

    private final LeagueAccess access;
    private final LeagueRepository leagues;
    private final JdbcClient jdbc;

    public LeagueDeletion(LeagueAccess access, LeagueRepository leagues, JdbcClient jdbc) {
        this.access = access;
        this.leagues = leagues;
        this.jdbc = jdbc;
    }

    /** Whether deleting the league would archive it rather than delete it: a result was reported in one of its seasons. */
    @Transactional(readOnly = true)
    public boolean keptOnDelete(long leagueId) {
        return jdbc.sql("""
                        select exists (select 1 from match_report r join season s on s.id = r.season_id
                                       where s.league_id = :l)""")
                .param("l", leagueId).query(Boolean.class).single();
    }

    @Transactional
    public Outcome delete(String publicLeagueId, CurrentUser caller) {
        long leagueId = access.require(publicLeagueId, caller, LeagueRole.OWNER).getLeague().getId();
        League league = leagues.lockById(leagueId).orElseThrow();
        if (league.isArchived()) throw new ResponseStatusException(HttpStatus.CONFLICT, "This league is already deleted");
        if (keptOnDelete(leagueId)) {
            archive(leagueId);
            return Outcome.ARCHIVED;
        }
        purge(leagueId);
        return Outcome.DELETED;
    }

    private void archive(long leagueId) {
        jdbc.sql("update league set archived_at = now() where id = :l").param("l", leagueId).update();
        jdbc.sql("update league_invite set revoked_at = now() where league_id = :l and revoked_at is null")
                .param("l", leagueId).update();
        jdbc.sql("update site_invite set status = 'CLOSED', answered_at = now() where league_id = :l and status = 'PENDING'")
                .param("l", leagueId).update();
    }

    /**
     * Everything under the league, children first (most foreign keys don't cascade). A new table that hangs off a
     * league or season must be added here; {@code LeagueDeletionTest} deletes a league with every kind of row.
     */
    static final List<String> PURGE = List.of(
            // Self-references first, so seasons and players can go in any order below.
            "update season set champion_player_id = null, copied_from_season_id = null where league_id = :l",
            // Trades and messages
            "delete from trade_thread_read where thread_id in (select t.id from trade_thread t join season s on s.id = t.season_id where s.league_id = :l)",
            "delete from trade_message where thread_id in (select t.id from trade_thread t join season s on s.id = t.season_id where s.league_id = :l)",
            "delete from trade_offer_asset where offer_id in (select o.id from trade_offer o join season s on s.id = o.season_id where s.league_id = :l)",
            "delete from trade_offer where season_id in (select id from season where league_id = :l)",
            "delete from trade_thread where season_id in (select id from season where league_id = :l)",
            // Transactions (picks into rosters, free agency, trades)
            "delete from season_transaction_allowance where transaction_id in (select x.id from season_transaction x join season s on s.id = x.season_id where s.league_id = :l)",
            "delete from season_transaction_line where transaction_id in (select x.id from season_transaction x join season s on s.id = x.season_id where s.league_id = :l)",
            "delete from season_transaction where season_id in (select id from season where league_id = :l)",
            // Schedule, results and playoffs
            "delete from match_report where season_id in (select id from season where league_id = :l)",
            "delete from playoff_seed where stage_id in (select st.id from stage st join season s on s.id = st.season_id where s.league_id = :l)",
            "delete from schedule_draw where stage_id in (select st.id from stage st join season s on s.id = st.season_id where s.league_id = :l)",
            "delete from season_match where season_id in (select id from season where league_id = :l)",
            "delete from stage where season_id in (select id from season where league_id = :l)",
            // The draft
            "delete from draft_queue where season_player_id in (select p.id from season_player p join season s on s.id = p.season_id where s.league_id = :l)",
            "delete from draft_pick where season_id in (select id from season where league_id = :l)",
            "delete from draft_pause where season_id in (select id from season where league_id = :l)",
            "delete from draft_timer_change where season_id in (select id from season where league_id = :l)",
            "delete from draft where season_id in (select id from season where league_id = :l)",
            // The seasons themselves
            "delete from pool_card where league_id = :l",
            "delete from pool_change where season_id in (select id from season where league_id = :l)",
            "delete from season_rules where season_id in (select id from season where league_id = :l)",
            "delete from season_seat_draw where season_id in (select id from season where league_id = :l)",
            "delete from season_commissioner where league_id = :l",
            "delete from season_player where league_id = :l",
            "delete from season where league_id = :l",
            // The league
            "delete from league_invite where league_id = :l",
            "delete from league_notification where league_id = :l",
            "delete from ban_list_entry where revision_id in (select r.id from ban_list_revision r join ban_list b on b.id = r.ban_list_id where b.league_id = :l)",
            "delete from ban_list_revision where ban_list_id in (select id from ban_list where league_id = :l)",
            "delete from ban_list where league_id = :l",
            "delete from league_member where league_id = :l",
            "delete from league where id = :l");   // site_invite cascades

    private void purge(long leagueId) {
        for (String sql : PURGE) jdbc.sql(sql).param("l", leagueId).update();
    }
}
