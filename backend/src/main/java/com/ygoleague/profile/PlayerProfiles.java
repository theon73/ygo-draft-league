package com.ygoleague.profile;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.competition.Standings;
import com.ygoleague.friend.Friends;
import com.ygoleague.gauntlet.Elo;
import com.ygoleague.gauntlet.GauntletLadder;
import com.ygoleague.gauntlet.GauntletLadder.HistoryView;
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonRepository;
import com.ygoleague.season.schedule.StandingsService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * A player's profile (YGO-84, docs/hosting-readiness.md item 12): widgets for their Gauntlet stats, their most-picked
 * cards, the leagues you share with them, and your head to head. Everyone signed in sees a profile (Theo, 2026-12-03);
 * their first and last name only their friends (and they) see, and their leagues only where you're in them too (all of
 * them on your own profile), since leagues are private.
 */
@Service
public class PlayerProfiles {

    /** W–D–L, from one side; {@code gamesWon}/{@code gamesLost} where games are known. */
    public record Record(int wins, int draws, int losses, int gamesWon, int gamesLost) {
        static Record empty() {
            return new Record(0, 0, 0, 0, 0);
        }
    }

    /** Who they are. {@code realName} is set only for their friends and themselves. */
    public record Header(String userId, String username, Long avatarPasscode, Instant memberSince, String realName, boolean you,
                         Friends.Status friend) {}

    /**
     * Gauntlet stats: the ladder history (rating, rank, chart, results) plus their drafts, counted once the drafting has
     * concluded (YGO-80): Gauntlets with a pick, decks finished, and those decks' average score.
     */
    public record GauntletStats(HistoryView ladder, int gauntlets, int decks, Double averageScore) {}

    /** A card they picked most, as their own choice in concluded drafts (not inside a bundle or starter). */
    public record TopCard(long cardId, String name, Long passcode, int picks) {}

    /**
     * A league you share, as it stands for them: their record and place in its latest season they played, their form
     * there (latest five final results, newest first: W, D or L), and your head to head in this league across seasons
     * (null on your own profile).
     */
    public record LeagueCard(String leagueId, String league, String nameThere, String seasonId, String season, String seasonStatus,
                             Integer rank, int players, Record record, List<String> form, Record headToHead) {}

    /** Your record against them overall: Gauntlet games and league matches. Null on your own profile. */
    public record HeadToHead(int gauntletGamesWon, int gauntletGamesLost, Record leagues) {}

    /**
     * @param leagues     the most recent {@value #SHOWN_LEAGUES} (YGO-144); the rest are on the Leagues page
     * @param leagueCount how many leagues there are in all (shared ones, on someone else's profile)
     */
    public record ProfileView(Header header, GauntletStats gauntlet, List<TopCard> topCards, List<LeagueCard> leagues,
                              int leagueCount, HeadToHead headToHead) {}

    static final int TOP_CARDS = 3;
    static final int SHOWN_LEAGUES = 3;
    static final int FORM = 5;

    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final GauntletLadder ladder;
    private final Friends friends;
    private final StandingsService standings;
    private final SeasonRepository seasons;
    private final com.ygoleague.gauntlet.GauntletService gauntlets;

    public PlayerProfiles(JdbcClient jdbc, PublicIds ids, GauntletLadder ladder, Friends friends, StandingsService standings,
                          SeasonRepository seasons, com.ygoleague.gauntlet.GauntletService gauntlets) {
        this.gauntlets = gauntlets;
        this.jdbc = jdbc;
        this.ids = ids;
        this.ladder = ladder;
        this.friends = friends;
        this.standings = standings;
        this.seasons = seasons;
    }

    @Transactional(readOnly = true)
    public ProfileView view(String userPublicId, CurrentUser viewer) {
        long userId = ids.decode(PublicIdType.USER, userPublicId).orElseThrow(PlayerProfiles::notFound);
        record U(String name, Long avatar, Instant since, String first, String last) {}
        U u = jdbc.sql("select display_name, avatar_passcode, created_at, first_name, last_name from app_user where id = :u")
                .param("u", userId)
                .query((rs, n) -> new U(rs.getString(1), (Long) rs.getObject(2), rs.getTimestamp(3).toInstant(), rs.getString(4), rs.getString(5)))
                .optional().orElseThrow(PlayerProfiles::notFound);
        boolean you = userId == viewer.userId();
        Friends.Status friend = friends.status(viewer.userId(), userId);
        String realName = you || friend.relation() == Friends.Relation.FRIENDS ? realName(u.first(), u.last()) : null;
        Header header = new Header(userPublicId, u.name(), u.avatar(), u.since(), realName, you, friend);

        List<LeagueCard> leagues = leagues(userId, viewer.userId(), you);
        HeadToHead h2h = you ? null : headToHead(userId, viewer.userId(), leagues);   // every shared league counts
        return new ProfileView(header, gauntlet(userPublicId, userId, viewer), topCards(userId),
                leagues.subList(0, Math.min(SHOWN_LEAGUES, leagues.size())), leagues.size(), h2h);
    }

    private static String realName(String first, String last) {
        String s = ((first == null ? "" : first) + " " + (last == null ? "" : last)).strip();
        return s.isEmpty() ? null : s;
    }

    // ---- Gauntlet -------------------------------------------------------------------------------

    private GauntletStats gauntlet(String userPublicId, long userId, CurrentUser viewer) {
        HistoryView history = ladder.history(userPublicId, viewer);
        record Deck(long gauntletId, long playerId, boolean picked, boolean finished, Double score) {}
        List<Deck> decks = jdbc.sql("""
                        select g.id, p.id, exists (select 1 from gauntlet_offer f where f.player_id = p.id and f.chosen_card_id is not null),
                               p.finished_at is not null, p.final_score::float8
                        from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                        where p.user_id = :u and g.status = 'ENDED'""")
                .param("u", userId)
                .query((rs, n) -> new Deck(rs.getLong(1), rs.getLong(2), rs.getBoolean(3), rs.getBoolean(4), (Double) rs.getObject(5)))
                .list();
        // Decks finished before scores were stored (YGO-77) count with their score now, as on the Stats page.
        List<Double> scores = decks.stream().filter(Deck::finished)
                .map(d -> d.score() != null ? d.score() : gauntlets.deckScore(d.gauntletId(), d.playerId()))
                .filter(java.util.Objects::nonNull).toList();
        Double average = scores.isEmpty() ? null
                : Math.round(scores.stream().mapToDouble(Double::doubleValue).average().orElseThrow() * 100) / 100.0;
        return new GauntletStats(history, (int) decks.stream().filter(Deck::picked).count(),
                (int) decks.stream().filter(Deck::finished).count(), average);
    }

    /** Their most-picked cards: single-card choices in concluded drafts, most first, ties by name. */
    private List<TopCard> topCards(long userId) {
        return jdbc.sql("""
                        select c.id, c.name, c.passcodes[1], count(*) as picks
                        from gauntlet_offer o join gauntlet_player p on p.id = o.player_id join gauntlet g on g.id = p.gauntlet_id
                        join card c on c.id = o.chosen_card_id
                        where p.user_id = :u and g.status = 'ENDED' and o.chosen_bundle is null and not o.bundle_part
                          and o.package_name is null
                        group by c.id, c.name, c.passcodes[1]
                        order by count(*) desc, c.name limit :n""")
                .param("u", userId).param("n", TOP_CARDS)
                .query((rs, n) -> new TopCard(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), rs.getInt(4)))
                .list();
    }

    // ---- Leagues --------------------------------------------------------------------------------

    /**
     * The leagues they're in that the viewer is in too (all of theirs on their own profile), most recent first: by the
     * league's newest season, else when the league was made.
     */
    private List<LeagueCard> leagues(long userId, long viewerId, boolean you) {
        record L(long leagueId, String name, long memberId, String nameThere, Long viewerMemberId) {}
        List<L> shared = jdbc.sql("""
                        select l.id, l.name, m.id, m.display_name, v.id
                        from league_member m join league l on l.id = m.league_id
                        join league_member v on v.league_id = l.id and v.user_id = :viewer
                        where m.user_id = :u
                        order by coalesce((select max(se.created_at) from season se where se.league_id = l.id), l.created_at) desc, l.id desc""")
                .param("u", userId).param("viewer", viewerId)
                .query((rs, n) -> new L(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4), (Long) rs.getObject(5)))
                .list();
        List<LeagueCard> out = new ArrayList<>();
        for (L l : shared) {
            // Their latest season in this league with a final result of theirs, else simply their latest (a season still
            // being set up after a finished one would show nothing).
            record S(long seasonId, long playerId) {}
            S s = jdbc.sql("""
                            select se.id, sp.id from season_player sp join season se on se.id = sp.season_id
                            where sp.league_member_id = :m
                            order by exists (select 1 from match_report r join season_match x on x.id = r.match_id
                                             where r.status = 'CONFIRMED' and sp.id in (x.player_a_id, x.player_b_id)) desc,
                                     se.created_at desc, se.id desc limit 1""")
                    .param("m", l.memberId())
                    .query((rs, n) -> new S(rs.getLong(1), rs.getLong(2))).optional().orElse(null);
            String leagueId = ids.encode(PublicIdType.LEAGUE, l.leagueId());
            Record h2h = you || l.viewerMemberId() == null ? null : leagueHeadToHead(l.viewerMemberId(), l.memberId());
            if (s == null) {
                out.add(new LeagueCard(leagueId, l.name(), l.nameThere(), null, null, null, null, 0, Record.empty(), List.of(), h2h));
                continue;
            }
            Season season = seasons.findById(s.seasonId()).orElseThrow();
            var table = standings.standings(season, 0);
            String memberPublic = ids.encode(PublicIdType.LEAGUE_MEMBER, l.memberId());
            var row = table.rows().stream().filter(r -> r.memberId().equals(memberPublic)).findFirst().orElse(null);
            Record rec = row == null ? Record.empty() : new Record(row.wins(), row.draws(), row.losses(), row.gamesWon(), row.gamesLost());
            out.add(new LeagueCard(leagueId, l.name(), l.nameThere(), ids.encode(PublicIdType.SEASON, s.seasonId()), season.getName(),
                    season.getStatus().name(), row == null || row.played() == 0 ? null : row.rank(), table.rows().size(), rec,
                    form(s.playerId()), h2h));
        }
        return out;
    }

    /** A season player's latest final results, newest first: W, D or L (regular season and playoffs). */
    private List<String> form(long playerId) {
        return jdbc.sql("""
                        select m.player_a_id, m.player_b_id, r.games_a, r.games_b, r.forfeit
                        from match_report r join season_match m on m.id = r.match_id
                        where r.status = 'CONFIRMED' and m.player_b_id is not null and :p in (m.player_a_id, m.player_b_id)
                        order by r.confirmed_at desc, r.id desc limit :n""")
                .param("p", playerId).param("n", FORM)
                .query((rs, n) -> outcome(result(rs), playerId))
                .list();
    }

    /** The viewer's record against them in one league, every season: matches between their two seats, final ones. */
    private Record leagueHeadToHead(long viewerMemberId, long memberId) {
        List<Object[]> rows = jdbc.sql("""
                        select m.player_a_id, m.player_b_id, r.games_a, r.games_b, r.forfeit, va.league_member_id = :v
                        from match_report r join season_match m on m.id = r.match_id
                        join season_player va on va.id = m.player_a_id join season_player vb on vb.id = m.player_b_id
                        where r.status = 'CONFIRMED'
                          and ((va.league_member_id = :v and vb.league_member_id = :t) or (va.league_member_id = :t and vb.league_member_id = :v))""")
                .param("v", viewerMemberId).param("t", memberId)
                .query((rs, n) -> new Object[] {result(rs), rs.getBoolean(6)})
                .list();
        int w = 0, d = 0, l = 0, gw = 0, gl = 0;
        for (Object[] row : rows) {
            @SuppressWarnings("unchecked")
            Standings.Result<Long> r = (Standings.Result<Long>) row[0];
            long viewerSeat = (Boolean) row[1] ? r.a() : r.b();
            switch (outcome(r, viewerSeat)) {
                case "W" -> w++;
                case "D" -> d++;
                default -> l++;
            }
            if (r.forfeit() == null) {
                gw += viewerSeat == r.a() ? r.gamesA() : r.gamesB();
                gl += viewerSeat == r.a() ? r.gamesB() : r.gamesA();
            }
        }
        return new Record(w, d, l, gw, gl);
    }

    private static Standings.Result<Long> result(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Standings.Result<>(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getInt(4),
                rs.getString(5) == null ? null : Standings.Forfeit.valueOf(rs.getString(5)));
    }

    /** W, D or L for one seat; a double forfeit is a loss for both. */
    static String outcome(Standings.Result<Long> r, long seat) {
        Long winner = r.winner();
        if (winner == null) return r.draw() ? "D" : "L";
        return winner == seat ? "W" : "L";
    }

    // ---- Head to head ---------------------------------------------------------------------------

    /** The viewer's record against them: Gauntlet games (every confirmed sitting) and league matches (shared leagues). */
    private HeadToHead headToHead(long userId, long viewerId, List<LeagueCard> leagues) {
        int won = 0, lost = 0;
        for (Elo.Sitting s : ladder.replay().order()) {
            if (s.userA() == viewerId && s.userB() == userId) {
                won += s.gamesA();
                lost += s.gamesB();
            } else if (s.userA() == userId && s.userB() == viewerId) {
                won += s.gamesB();
                lost += s.gamesA();
            }
        }
        int w = 0, d = 0, l = 0, gw = 0, gl = 0;
        for (LeagueCard c : leagues) {
            Record r = c.headToHead();
            if (r == null) continue;
            w += r.wins();
            d += r.draws();
            l += r.losses();
            gw += r.gamesWon();
            gl += r.gamesLost();
        }
        return new HeadToHead(won, lost, new Record(w, d, l, gw, gl));
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such player");
    }
}
