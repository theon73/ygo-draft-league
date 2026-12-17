package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.gauntlet.GauntletService.Row;
import com.ygoleague.gauntlet.GauntletService.Status;
import com.ygoleague.inbox.Inbox;
import com.ygoleague.inbox.Inbox.Kind;
import com.ygoleague.inbox.Inbox.Note;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Gauntlet results (YGO-76), modelled on league results ({@code ResultService}, YGO-26). Decided with Theo, 2026-12-03:
 *
 * <ul>
 *   <li><b>Any two players whose decks are done</b> can record a match, even while others are still drafting (once the
 *       drafting has ended, any deck with picks counts as done). <b>Free-form:</b> any pair, any number of times.
 *   <li>A result is a <b>sitting</b> (YGO-78; Theo, 2026-12-03): the games two players played, won by each, any number from
 *       1 to {@value #MAX_GAMES} (no drawn games, no best-of). Play as many as you like and report each sitting. Results
 *       recorded as best-of matches in YGO-76 read the same way: games won by each.
 *   <li><b>One player reports, the other confirms or disputes.</b> A report nobody answers confirms itself after
 *       {@code app.gauntlet.results.confirm-hours} (72). A disputed result doesn't count until either player reports
 *       again or the Gauntlet's creator settles it. The reporter can withdraw a report while it's pending.
 *   <li><b>The creator</b> can correct any result (final at once) or remove a match.
 *   <li>Reports are append-only history: a new report or a correction supersedes the live one, and each match keeps both
 *       decks' scores from when it was first reported, for stats (YGO-77) and ratings (YGO-78).
 *   <li><b>Games played in the app</b> (YGO-149; Theo, 2026-12-10) are recorded by {@link #recordGame} as each ends: a
 *       one-game sitting, confirmed at once. A game won because the opponent left, or given up by forfeiting a match,
 *       is a <b>walkover</b>: it counts for standings and the ladder (nobody dodges a loss) but not for card stats.
 *       Reporting by hand stays for games played elsewhere.
 * </ul>
 */
@Service
public class GauntletResults {

    public static final int MAX_NOTE_LENGTH = 500;
    /** The most games one report can hold (YGO-78). */
    public static final int MAX_GAMES = 20;

    /** {@code userId}: their public user id, for their profile (YGO-84). */
    public record PlayerRef(String playerId, String name, Long avatarPasscode, boolean you, String userId) {}

    /**
     * One match and its live result. {@code gamesA} / {@code gamesB} follow {@code a} / {@code b}; {@code scoreA} /
     * {@code scoreB} are the decks' scores when it was reported. {@code status} is PENDING, CONFIRMED or DISPUTED.
     * The {@code can…} flags say which buttons the viewer gets.
     *
     * @param canReport     a player of the match may report it again (it's disputed, or it's their own pending report)
     * @param autoConfirmAt when a pending report confirms itself
     * @param bestOf        a YGO-76 best-of match's length; null for a sitting (YGO-78)
     * @param changeA       how much a confirmed result moved A's ladder rating, rounded (B's moved the opposite); null otherwise
     * @param inApp         played in the app (YGO-149): recorded by itself, nobody reported it
     * @param walkover      won without being played out (the opponent left, or forfeited the match)
     * @param replay        the game's duel, for its replay: only for its two players (the replay is theirs)
     * @param againstBot    a game against the Gauntlet's bot (YGO-212): listed, but never in standings, the ladder or
     *                      card stats
     */
    public record MatchView(String id, PlayerRef a, PlayerRef b, Integer bestOf, Double scoreA, Double scoreB, int gamesA, int gamesB,
                            String status, boolean autoConfirmed, boolean byOwner, String reportedBy, Instant reportedAt,
                            Instant confirmedAt, Instant autoConfirmAt, String disputeNote, String disputedBy,
                            boolean canConfirm, boolean canDispute, boolean canWithdraw, boolean canReport, boolean canCorrect,
                            Integer changeA, boolean inApp, boolean walkover, java.util.UUID replay, boolean againstBot) {}

    /**
     * Two players of a Gauntlet who may play each other in the app (YGO-149): ids are the Gauntlet's and its players' row
     * ids, {@code opponentUserId} the opponent's user.
     */
    public record Pairing(long gauntletId, String gauntletName, long me, long opponent, long opponentUserId, String opponentName) {}

    /** A player's confirmed games in this Gauntlet (YGO-78: by games), with their ladder rating. */
    public record Standing(PlayerRef player, int sittings, int gamesWon, int gamesLost, LadderRating rating) {}

    /** A player's ladder rating across every Gauntlet (YGO-78), rounded; null before their first game. */
    public record LadderRating(int rating, int games, boolean provisional) {}

    /**
     * Everything the Results section shows.
     *
     * @param opponents  who you can record a match against now
     * @param cantReport why you can't record one, when you can't (null when you can)
     * @param notPlayed  pairs of players whose decks are done and who haven't played each other yet (a hint)
     * @param bots       the Gauntlet's bots (YGO-212), in the order they were added; empty when it has none
     * @param cantDuelBot why you can't duel a bot now, when it has some and you can't (null when you can)
     */
    public record ResultsView(int maxGames, int confirmHours, List<PlayerRef> opponents, String cantReport, List<MatchView> matches,
                              List<Standing> standings, List<List<PlayerRef>> notPlayed, Map<String, LadderRating> ratings,
                              List<PlayerRef> bots, String cantDuelBot) {}

    /** A new match, from the reporter's side. */
    public record ReportRequest(String opponentId, Integer yourGames, Integer theirGames) {}

    /** Reporting an existing match again, from the reporter's side. */
    public record ScoreRequest(Integer yourGames, Integer theirGames) {}

    /** The creator's correction: games by the match's player A and B. */
    public record CorrectRequest(Integer gamesA, Integer gamesB) {}

    public record DisputeRequest(String note) {}

    /**
     * Something waiting on the viewer, for Home's "Needs you" (YGO-76): CONFIRM (a result reported against you), DISPUTED
     * (your report was disputed: report it again) or SETTLE (a disputed result in a Gauntlet you created; a creator whose own
     * report was disputed gets this one only).
     */
    public record Waiting(String kind, String gauntletId, String gauntlet, String matchId, String title, String detail, Instant due) {}

    private final GauntletService gauntlets;
    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final int confirmHours;
    private final GauntletLadder ladder;
    private final Inbox inbox;

    public GauntletResults(GauntletService gauntlets, JdbcClient jdbc, PublicIds ids, GauntletLadder ladder, Inbox inbox,
                           @Value("${app.gauntlet.results.confirm-hours:72}") int confirmHours) {
        this.gauntlets = gauntlets;
        this.inbox = inbox;
        this.ladder = ladder;
        this.jdbc = jdbc;
        this.ids = ids;
        this.confirmHours = confirmHours;
    }

    // ---- Reading --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public ResultsView results(String gauntletId, CurrentUser user) {
        Row g = gauntlets.requireReadable(gauntletId, user);
        return view(g, user);
    }

    private ResultsView view(Row g, CurrentUser user) {
        Map<Long, P> players = players(g);
        P me = players.values().stream().filter(p -> p.userId == user.userId()).findFirst().orElseThrow();
        List<M> matches = matches(g.id());
        Elo.Ladder elo = ladder.replay();
        Map<String, LadderRating> ratings = new LinkedHashMap<>();
        for (P p : players.values()) {
            Elo.Rating r = elo.ratings().get(p.userId);
            if (r != null) ratings.put(ids.encode(PublicIdType.GAUNTLET_PLAYER, p.id), new LadderRating((int) Math.round(r.rating()), r.games(), r.provisional()));
        }
        // A deleted Gauntlet kept for its results (YGO-80) is read-only: no buttons.
        boolean archived = g.archivedAt() != null;
        boolean owner = g.ownerId() == user.userId() && !archived;

        List<MatchView> views = matches.stream().filter(m -> !m.status.equals("VOIDED")).map(m -> {
            boolean mine = (m.a == me.id || m.b == me.id) && !archived;
            boolean pending = m.status.equals("PENDING");
            boolean byOpponent = pending && m.reportedPlayer != null && m.reportedPlayer != me.id;
            boolean byMe = pending && m.reportedPlayer != null && m.reportedPlayer == me.id;
            return new MatchView(ids.encode(PublicIdType.GAUNTLET_MATCH, m.id), ref(players.get(m.a), user), ref(players.get(m.b), user),
                    m.bestOf, m.scoreA, m.scoreB, m.gamesA, m.gamesB, m.status, m.autoConfirmed, m.byOwner, m.reportedByName, m.reportedAt,
                    m.confirmedAt, pending ? m.reportedAt.plus(confirmHours, ChronoUnit.HOURS) : null, m.disputeNote, m.disputedByName,
                    mine && byOpponent, mine && byOpponent, mine && byMe, mine && (byMe || m.status.equals("DISPUTED")), owner,
                    m.status.equals("CONFIRMED") && elo.changeA().containsKey(m.id) ? (int) Math.round(elo.changeA().get(m.id)) : null,
                    m.duelMatchId != null || m.againstBot, m.walkover, m.a == me.id || m.b == me.id ? m.duelId : null, m.againstBot);
        }).toList();

        // Games from confirmed results, for every player whose deck is done (or who has a result).
        Map<Long, int[]> rec = new LinkedHashMap<>();   // sittings, games won, games lost
        players.values().stream().filter(p -> ready(g, p) && !p.bot).forEach(p -> rec.put(p.id, new int[3]));
        Set<String> played = new HashSet<>();
        for (M m : matches) {
            if (m.againstBot) continue;   // YGO-212: never in standings
            if (!m.status.equals("VOIDED")) played.add(pair(m.a, m.b));
            if (!m.status.equals("CONFIRMED")) continue;
            int[] a = rec.computeIfAbsent(m.a, k -> new int[3]);
            int[] b = rec.computeIfAbsent(m.b, k -> new int[3]);
            a[0]++;
            b[0]++;
            a[1] += m.gamesA;
            a[2] += m.gamesB;
            b[1] += m.gamesB;
            b[2] += m.gamesA;
        }
        List<Standing> standings = rec.entrySet().stream()
                .map(e -> {
                    int[] r = e.getValue();
                    PlayerRef ref = ref(players.get(e.getKey()), user);
                    return new Standing(ref, r[0], r[1], r[2], ratings.get(ref.playerId()));
                })
                .sorted(Comparator.comparingInt((Standing s) -> -(s.gamesWon() - s.gamesLost()))
                        .thenComparingInt(s -> -s.gamesWon()))
                .toList();

        List<P> ready = players.values().stream().filter(p -> ready(g, p) && !p.bot).toList();
        List<P> bots = players.values().stream().filter(p -> p.bot).toList();
        List<List<PlayerRef>> notPlayed = new ArrayList<>();
        for (int i = 0; !archived && i < ready.size(); i++) {
            for (int j = i + 1; j < ready.size(); j++) {
                if (!played.contains(pair(ready.get(i).id, ready.get(j).id))) {
                    notPlayed.add(List.of(ref(ready.get(i), user), ref(ready.get(j), user)));
                }
            }
        }

        String cantReport = archived ? "This Gauntlet was deleted, so no more games can be recorded."
                : !ready(g, me)
                ? (g.status() == Status.ENDED ? "You made no picks, so you have no deck to play with." : "Finish your deck to record games.")
                : ready.size() < 2 ? (bots.isEmpty() ? "Nobody else's deck is done yet." : "No other player's deck is done yet.") : null;
        List<PlayerRef> opponents = cantReport != null ? List.of()
                : ready.stream().filter(p -> p.id != me.id).map(p -> ref(p, user)).toList();
        // A bot drafts its whole deck as it's added, so its deck is always done.
        String cantDuelBot = bots.isEmpty() ? null
                : archived ? "This Gauntlet was deleted, so no more games can be recorded."
                : !ready(g, me) ? "Finish your deck to duel a bot." : null;
        return new ResultsView(MAX_GAMES, confirmHours, opponents, cantReport, views, standings, notPlayed, ratings,
                bots.stream().map(b -> ref(b, user)).toList(), cantDuelBot);
    }

    /** What's waiting on the user across their Gauntlets: results to confirm, and disputes to settle as a creator. */
    @Transactional(readOnly = true)
    public List<Waiting> waiting(CurrentUser user) {
        record Row2(long gauntletId, String gauntlet, long ownerId, long matchId, long a, long b, String aName, String bName,
                    int gamesA, int gamesB, String status, Long reportedPlayer, Instant reportedAt, long meId, String disputedBy,
                    String note) {}
        List<Row2> rows = jdbc.sql("""
                        select g.id, g.name, g.owner_user_id, m.id, m.player_a_id, m.player_b_id, ua.display_name, ub.display_name,
                               r.games_a, r.games_b, r.status, r.reported_player, r.reported_at, me.id, du.display_name, r.dispute_note
                        from gauntlet_player me
                        join gauntlet g on g.id = me.gauntlet_id and g.archived_at is null
                        join gauntlet_match m on m.gauntlet_id = g.id
                        join gauntlet_match_report r on r.match_id = m.id and r.status in ('PENDING', 'DISPUTED')
                        join gauntlet_player pa on pa.id = m.player_a_id join app_user ua on ua.id = pa.user_id
                        join gauntlet_player pb on pb.id = m.player_b_id join app_user ub on ub.id = pb.user_id
                        left join app_user du on du.id = r.disputed_by
                        where me.user_id = :u
                        order by r.reported_at""")
                .param("u", user.userId())
                .query((rs, n) -> new Row2(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                        rs.getString(7), rs.getString(8), rs.getInt(9), rs.getInt(10), rs.getString(11), (Long) rs.getObject(12),
                        rs.getTimestamp(13).toInstant(), rs.getLong(14), rs.getString(15), rs.getString(16)))
                .list();
        List<Waiting> out = new ArrayList<>();
        for (Row2 r : rows) {
            String gid = ids.encode(PublicIdType.GAUNTLET, r.gauntletId());
            String mid = ids.encode(PublicIdType.GAUNTLET_MATCH, r.matchId());
            boolean mine = r.meId() == r.a() || r.meId() == r.b();
            if (r.status().equals("PENDING") && mine && r.reportedPlayer() != null && r.reportedPlayer() != r.meId()) {
                boolean iAmA = r.meId() == r.a();
                String them = iAmA ? r.bName() : r.aName();
                int mineG = iAmA ? r.gamesA() : r.gamesB();
                int theirs = iAmA ? r.gamesB() : r.gamesA();
                out.add(new Waiting("CONFIRM", gid, r.gauntlet(), mid, "Confirm " + them + "'s result",
                        "You " + mineG + "–" + theirs + " " + them, r.reportedAt().plus(confirmHours, ChronoUnit.HOURS)));
            } else if (r.status().equals("DISPUTED") && r.ownerId() == user.userId()) {
                out.add(new Waiting("SETTLE", gid, r.gauntlet(), mid, "Settle a disputed result",
                        r.aName() + " " + r.gamesA() + "–" + r.gamesB() + " " + r.bName(), null));
            } else if (r.status().equals("DISPUTED") && mine && r.reportedPlayer() != null && r.reportedPlayer() == r.meId()) {
                boolean iAmA = r.meId() == r.a();
                String them = iAmA ? r.bName() : r.aName();
                String score = "You " + (iAmA ? r.gamesA() : r.gamesB()) + "–" + (iAmA ? r.gamesB() : r.gamesA()) + " " + them;
                out.add(new Waiting("DISPUTED", gid, r.gauntlet(), mid, (r.disputedBy() != null ? r.disputedBy() : them) + " disputed your result",
                        score + (r.note() != null ? ": “" + r.note() + "”" : "") + ". Report it again once you agree", null));
            }
        }
        return out;
    }

    // ---- Games played in the app (YGO-149) --------------------------------------------------------

    /**
     * The caller and {@code opponentPlayerId} as two players of the Gauntlet who may play each other: both decks done, the
     * Gauntlet not deleted. 404 for a Gauntlet the caller isn't in; 400 / 409 as {@link #report} says.
     */
    @Transactional(readOnly = true)
    public Pairing pairing(String gauntletId, String opponentPlayerId, CurrentUser user) {
        Row g = gauntlets.require(gauntletId, user);
        Map<Long, P> players = players(g);
        P me = me(players, user);
        long oppId = opponentPlayerId == null ? -1
                : ids.decode(PublicIdType.GAUNTLET_PLAYER, opponentPlayerId).orElseThrow(() -> bad("Choose your opponent"));
        P opp = players.get(oppId);
        if (opp == null) throw bad("Your opponent isn't in this Gauntlet");
        if (opp.id == me.id) throw bad("Choose someone else: you can't play yourself");
        if (opp.bot) throw bad("Duel a bot with its Duel button under Results");
        if (!ready(g, me)) throw conflict("Finish your deck before you duel");
        if (!ready(g, opp)) throw conflict(opp.name + "'s deck isn't done yet");
        return new Pairing(g.id(), g.name(), me.id, opp.id, opp.userId, opp.name);
    }

    /**
     * Records a game played in the app as a confirmed one-game sitting between Gauntlet players {@code a} and {@code b}
     * ({@code aWon}: who won). {@code duelId}: the game's duel, recorded once however often this is called; null for a
     * game given up by forfeiting the match. {@code walkover}: won without being played out (not in card stats).
     * {@code by}: the user it's recorded as (the match's host).
     */
    @Transactional
    public void recordGame(long gauntletId, long a, long b, boolean aWon, long duelMatchId, java.util.UUID duelId,
                           boolean walkover, long by) {
        if (duelId != null && jdbc.sql("select exists (select 1 from gauntlet_match where duel_id = :d)").param("d", duelId)
                .query(Boolean.class).single()) return;
        long matchId = jdbc.sql("""
                        insert into gauntlet_match (gauntlet_id, player_a_id, player_b_id, best_of, score_a, score_b, created_by,
                                                    duel_match_id, duel_id, walkover)
                        values (:g, :a, :b, null, :sa, :sb, :u, :dm, :d, :w) returning id""")
                .param("g", gauntletId).param("a", a).param("b", b)
                .param("sa", gauntlets.deckScore(gauntletId, a)).param("sb", gauntlets.deckScore(gauntletId, b))
                .param("u", by).param("dm", duelMatchId).param("d", duelId).param("w", walkover)
                .query(Long.class).single();
        jdbc.sql("""
                        insert into gauntlet_match_report (match_id, games_a, games_b, status, reported_by, confirmed_at)
                        values (:m, :ga, :gb, 'CONFIRMED', :u, now())""")
                .param("m", matchId).param("ga", aWon ? 1 : 0).param("gb", aWon ? 0 : 1).param("u", by).update();
    }

    /**
     * Records a game against the Gauntlet's bot (YGO-212) as a confirmed one-game sitting: player {@code player} against
     * the bot's seat {@code bot}, {@code playerWon} who won. Listed in the results, but never counted for standings, the
     * ladder or card stats ({@code against_bot}). Once per duel {@code duelId}.
     */
    @Transactional
    public void recordBotGame(long gauntletId, long player, long bot, boolean playerWon, java.util.UUID duelId, long by) {
        if (jdbc.sql("select exists (select 1 from gauntlet_match where duel_id = :d)").param("d", duelId)
                .query(Boolean.class).single()) return;
        long matchId = jdbc.sql("""
                        insert into gauntlet_match (gauntlet_id, player_a_id, player_b_id, best_of, score_a, score_b, created_by,
                                                    duel_id, against_bot)
                        values (:g, :a, :b, null, :sa, :sb, :u, :d, true) returning id""")
                .param("g", gauntletId).param("a", player).param("b", bot)
                .param("sa", gauntlets.deckScore(gauntletId, player)).param("sb", gauntlets.deckScore(gauntletId, bot))
                .param("u", by).param("d", duelId).query(Long.class).single();
        jdbc.sql("""
                        insert into gauntlet_match_report (match_id, games_a, games_b, status, reported_by, confirmed_at)
                        values (:m, :ga, :gb, 'CONFIRMED', :u, now())""")
                .param("m", matchId).param("ga", playerWon ? 1 : 0).param("gb", playerWon ? 0 : 1).param("u", by).update();
    }

    // ---- Players --------------------------------------------------------------------------------

    /** Records a new match against {@code opponentId}, waiting for them to confirm. */
    @Transactional
    public ResultsView report(String gauntletId, ReportRequest req, CurrentUser user) {
        Row g = lock(gauntletId, user);
        Map<Long, P> players = players(g);
        P me = me(players, user);
        if (req == null || req.opponentId() == null) throw bad("Choose your opponent");
        long oppId = ids.decode(PublicIdType.GAUNTLET_PLAYER, req.opponentId()).orElseThrow(() -> bad("Choose your opponent"));
        P opp = players.get(oppId);
        if (opp == null) throw bad("Your opponent isn't in this Gauntlet");
        if (opp.id == me.id) throw bad("Choose someone else: you can't play yourself");
        if (opp.bot) throw bad("Games against a bot are recorded when you duel it here");
        if (!ready(g, me)) throw conflict("Finish your deck before recording matches");
        if (!ready(g, opp)) throw conflict(opp.name + "'s deck isn't done yet");
        int[] games = games(req.yourGames(), req.theirGames());
        // Their report of the same match is most likely waiting for you already: answer it rather than add a second one.
        boolean theirsWaiting = jdbc.sql("""
                        select exists (select 1 from gauntlet_match m join gauntlet_match_report r on r.match_id = m.id
                                       where m.gauntlet_id = :g and r.status = 'PENDING' and r.reported_player = :opp
                                         and :me in (m.player_a_id, m.player_b_id) and :opp in (m.player_a_id, m.player_b_id))""")
                .param("g", g.id()).param("opp", opp.id).param("me", me.id).query(Boolean.class).single();
        if (theirsWaiting) throw conflict(opp.name + " already reported a match against you: confirm it, or dispute it if it's wrong, before recording another");

        Double scoreA = gauntlets.deckScore(g, me.id);
        Double scoreB = gauntlets.deckScore(g, opp.id);
        long matchId = jdbc.sql("""
                        insert into gauntlet_match (gauntlet_id, player_a_id, player_b_id, best_of, score_a, score_b, created_by)
                        values (:g, :a, :b, :bo, :sa, :sb, :u) returning id""")
                .param("g", g.id()).param("a", me.id).param("b", opp.id).param("bo", null, java.sql.Types.INTEGER)
                .param("sa", scoreA).param("sb", scoreB).param("u", user.userId()).query(Long.class).single();
        insertPending(matchId, games[0], games[1], user, me.id);
        tell(g, opp.userId, Kind.GAUNTLET_RESULT_REPORTED, user, user.displayName() + " reported a result",
                score(games[1], games[0], user.displayName()) + ". Confirm it, or dispute it if it's wrong.");
        return view(g, user);
    }

    /** Reports a match again: after a dispute (either player), or to change your own pending report. */
    @Transactional
    public ResultsView reportAgain(String gauntletId, String matchId, ScoreRequest req, CurrentUser user) {
        Row g = lock(gauntletId, user);
        P me = me(players(g), user);
        M m = match(g, matchId);
        if (m.a != me.id && m.b != me.id) throw forbidden("Only the two players report a match; the creator can correct it");
        switch (m.status) {
            case "CONFIRMED" -> throw conflict("This result is final; ask the Gauntlet's creator to correct it");
            case "VOIDED" -> throw conflict("This match was removed");
            case "PENDING" -> {
                if (m.reportedPlayer == null || m.reportedPlayer != me.id) {
                    throw conflict("Your opponent reported it: confirm it, or dispute it if it's wrong");
                }
            }
            default -> { /* DISPUTED: either player reports again */ }
        }
        if (req == null) throw bad("Enter the games each player won");
        int[] games = games(req.yourGames(), req.theirGames());
        boolean iAmA = m.a == me.id;
        supersede(m.reportId);
        insertPending(m.id, iAmA ? games[0] : games[1], iAmA ? games[1] : games[0], user, me.id);
        Map<Long, P> ps = players(g);
        tell(g, ps.get(iAmA ? m.b : m.a).userId, Kind.GAUNTLET_RESULT_REPORTED, user, user.displayName() + " reported a result again",
                score(games[1], games[0], user.displayName()) + ". Confirm it, or dispute it if it's wrong.");
        return view(g, user);
    }

    @Transactional
    public ResultsView confirm(String gauntletId, String matchId, CurrentUser user) {
        Row g = lock(gauntletId, user);
        M m = pendingForOpponent(g, matchId, user, "confirm");
        jdbc.sql("update gauntlet_match_report set status = 'CONFIRMED', confirmed_by = :u, confirmed_at = now() where id = :r and status = 'PENDING'")
                .param("u", user.userId()).param("r", m.reportId).update();
        P reporter = players(g).get(m.reportedPlayer);
        tell(g, reporter.userId, Kind.GAUNTLET_RESULT_CONFIRMED, user, user.displayName() + " confirmed your result",
                scoreFor(m, reporter.id, user.displayName()) + ". It counts on the ladder now.");
        return view(g, user);
    }

    @Transactional
    public ResultsView dispute(String gauntletId, String matchId, DisputeRequest req, CurrentUser user) {
        Row g = lock(gauntletId, user);
        M m = pendingForOpponent(g, matchId, user, "dispute");
        String note = req == null || req.note() == null || req.note().isBlank() ? null : req.note().strip();
        if (note != null && note.length() > MAX_NOTE_LENGTH) throw bad("Keep the note to " + MAX_NOTE_LENGTH + " characters");
        jdbc.sql("update gauntlet_match_report set status = 'DISPUTED', dispute_note = :n, disputed_by = :u, disputed_at = now() where id = :r")
                .param("n", note).param("u", user.userId()).param("r", m.reportId).update();
        P reporter = players(g).get(m.reportedPlayer);
        tell(g, reporter.userId, Kind.GAUNTLET_RESULT_DISPUTED, user, user.displayName() + " disputed your result",
                (note != null ? "\u201c" + note + "\u201d " : "") + "Report it again, or ask the creator to settle it.");
        return view(g, user);
    }

    /** The reporter takes back a pending report (a mistake, or the wrong opponent): the match no longer counts. */
    @Transactional
    public ResultsView withdraw(String gauntletId, String matchId, CurrentUser user) {
        Row g = lock(gauntletId, user);
        P me = me(players(g), user);
        M m = match(g, matchId);
        if (!m.status.equals("PENDING") || m.reportedPlayer == null || m.reportedPlayer != me.id) {
            throw conflict("Only a report of yours that's still waiting for your opponent can be withdrawn");
        }
        void_(m, user);
        return view(g, user);
    }

    // ---- The creator ------------------------------------------------------------------------------

    /** The creator enters the result of a match (settling a dispute, or correcting one): final at once. */
    @Transactional
    public ResultsView correct(String gauntletId, String matchId, CorrectRequest req, CurrentUser user) {
        Row g = lock(gauntletId, user);
        requireOwner(g, user, "correct results");
        M m = match(g, matchId);
        if (req == null) throw bad("Enter the games each player won");
        int[] games = games(req.gamesA(), req.gamesB());
        supersede(m.reportId);
        jdbc.sql("""
                        insert into gauntlet_match_report (match_id, games_a, games_b, status, by_owner, reported_by, confirmed_by, confirmed_at)
                        values (:m, :a, :b, 'CONFIRMED', true, :u, :u, now())""")
                .param("m", m.id).param("a", games[0]).param("b", games[1]).param("u", user.userId()).update();
        Map<Long, P> ps = players(g);
        for (long[] side : new long[][] {{m.a, games[0], games[1], m.b}, {m.b, games[1], games[0], m.a}}) {
            P who = ps.get(side[0]);
            tell(g, who.userId, Kind.GAUNTLET_RESULT_CONFIRMED, user, user.displayName() + " set a result",
                    score((int) side[1], (int) side[2], ps.get(side[3]).name) + ", entered by the Gauntlet's creator. It's final.");
        }
        return view(g, user);
    }

    /** The creator removes a match (played by mistake, entered twice, …): it no longer counts. */
    @Transactional
    public ResultsView remove(String gauntletId, String matchId, CurrentUser user) {
        Row g = lock(gauntletId, user);
        requireOwner(g, user, "remove matches");
        M m = match(g, matchId);
        if (!m.status.equals("VOIDED")) void_(m, user);
        return view(g, user);
    }

    // ---- Auto-confirm -----------------------------------------------------------------------------

    /** Confirms reports nobody answered within the delay ({@link GauntletResultConfirmer}). Returns how many. */
    @Transactional
    public int autoConfirmDue(Instant now) {
        List<Long> done = jdbc.sql("""
                        update gauntlet_match_report set status = 'CONFIRMED', confirmed_at = :now, auto_confirmed = true
                        where status = 'PENDING' and reported_at <= :due returning id""")
                .param("now", Timestamp.from(now)).param("due", Timestamp.from(now.minus(confirmHours, ChronoUnit.HOURS)))
                .query(Long.class).list();
        if (!done.isEmpty()) {
            // Both players hear of it (YGO-82); nobody acted, so nobody is left out.
            record Auto(long gauntletId, String gauntlet, long userA, long userB, String nameA, String nameB, int a, int b) {}
            jdbc.sql("""
                            select g.id, g.name, pa.user_id, pb.user_id, ua.display_name, ub.display_name, r.games_a, r.games_b
                            from gauntlet_match_report r join gauntlet_match m on m.id = r.match_id join gauntlet g on g.id = m.gauntlet_id
                            join gauntlet_player pa on pa.id = m.player_a_id join gauntlet_player pb on pb.id = m.player_b_id
                            join app_user ua on ua.id = pa.user_id join app_user ub on ub.id = pb.user_id
                            where r.id in (:ids)""")
                    .param("ids", done)
                    .query((rs, n) -> new Auto(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getString(5), rs.getString(6),
                            rs.getInt(7), rs.getInt(8)))
                    .list()
                    .forEach(x -> {
                        String link = "/gauntlets/" + ids.encode(PublicIdType.GAUNTLET, x.gauntletId());
                        inbox.send(x.userA(), Note.of(Kind.GAUNTLET_RESULT_CONFIRMED, null, "A result in " + x.gauntlet() + " counts now",
                                score(x.a(), x.b(), x.nameB()) + ", confirmed after " + confirmHours + " hours with no answer.", link));
                        inbox.send(x.userB(), Note.of(Kind.GAUNTLET_RESULT_CONFIRMED, null, "A result in " + x.gauntlet() + " counts now",
                                score(x.b(), x.a(), x.nameA()) + ", confirmed after " + confirmHours + " hours with no answer.", link));
                    });
        }
        return done.size();
    }

    // ---- Notifications (YGO-82) -------------------------------------------------------------------

    /** A notification about this Gauntlet's results, linking to it; the Gauntlet's name goes in the detail. */
    private void tell(Row g, long userId, Kind kind, CurrentUser actor, String title, String detail) {
        inbox.send(userId, Note.of(kind, actor.userId(), title, g.name() + ": " + detail,
                "/gauntlets/" + ids.encode(PublicIdType.GAUNTLET, g.id())));
    }

    /** "You 2–1 Bob", from the reader's side. */
    static String score(int yours, int theirs, String opponent) {
        return "You " + yours + "\u2013" + theirs + " " + opponent;
    }

    /** A match's score from one player's side. */
    private static String scoreFor(M m, long playerId, String opponent) {
        return playerId == m.a ? score(m.gamesA, m.gamesB, opponent) : score(m.gamesB, m.gamesA, opponent);
    }

    // ---- Helpers ----------------------------------------------------------------------------------

    /** A player: their row id, user, name, and whether their deck is done. */
    private record P(long id, long userId, String name, Long avatar, boolean finished, int picks, boolean bot) {}

    /** A match with its live report (the latest that isn't superseded). */
    private record M(long id, long a, long b, Integer bestOf, Double scoreA, Double scoreB, long reportId, int gamesA, int gamesB, String status,
                     boolean byOwner, Long reportedPlayer, String reportedByName, Instant reportedAt, Instant confirmedAt, boolean autoConfirmed,
                     String disputeNote, String disputedByName, Long duelMatchId, java.util.UUID duelId, boolean walkover,
                     boolean againstBot) {}

    private Map<Long, P> players(Row g) {
        Map<Long, P> out = new LinkedHashMap<>();
        jdbc.sql("""
                        select p.id, p.user_id, u.display_name, u.avatar_passcode, p.finished_at is not null,
                               (select count(*) from gauntlet_offer f where f.player_id = p.id and f.chosen_card_id is not null),
                               coalesce(u.system_key like 'gauntlet-bot%', false)
                        from gauntlet_player p join app_user u on u.id = p.user_id
                        where p.gauntlet_id = :g order by p.joined_at, p.id""")
                .param("g", g.id())
                .query((rs, n) -> new P(rs.getLong(1), rs.getLong(2), rs.getString(3), (Long) rs.getObject(4), rs.getBoolean(5), rs.getInt(6),
                        rs.getBoolean(7)))
                .list().forEach(p -> out.put(p.id, p));
        return out;
    }

    /** A deck that can be played: finished, or (once the drafting has ended) any deck with picks. */
    private static boolean ready(Row g, P p) {
        return p.finished || (g.status() == Status.ENDED && p.picks > 0);
    }

    private static P me(Map<Long, P> players, CurrentUser user) {
        return players.values().stream().filter(p -> p.userId == user.userId()).findFirst().orElseThrow();
    }

    private PlayerRef ref(P p, CurrentUser user) {
        return new PlayerRef(ids.encode(PublicIdType.GAUNTLET_PLAYER, p.id), p.name, p.avatar, p.userId == user.userId(),
                ids.encode(PublicIdType.USER, p.userId));
    }

    private static String pair(long x, long y) {
        return Math.min(x, y) + "-" + Math.max(x, y);
    }

    private List<M> matches(long gauntletId) {
        return jdbc.sql(SELECT_MATCH + " where m.gauntlet_id = :g order by m.created_at desc, m.id desc")
                .param("g", gauntletId).query((rs, n) -> toMatch(rs)).list();
    }

    private M match(Row g, String publicId) {
        long id = ids.decode(PublicIdType.GAUNTLET_MATCH, publicId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such match"));
        return jdbc.sql(SELECT_MATCH + " where m.gauntlet_id = :g and m.id = :m")
                .param("g", g.id()).param("m", id).query((rs, n) -> toMatch(rs)).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such match"));
    }

    private static final String SELECT_MATCH = """
            select m.id, m.player_a_id, m.player_b_id, m.best_of, m.score_a, m.score_b, m.duel_match_id, m.duel_id, m.walkover, m.against_bot,
                   r.id as report_id, r.games_a, r.games_b, r.status, r.by_owner, r.reported_player, ru.display_name as reported_by,
                   r.reported_at, r.confirmed_at, r.auto_confirmed, r.dispute_note, du.display_name as disputed_by
            from gauntlet_match m
            join gauntlet_match_report r on r.match_id = m.id and r.status <> 'SUPERSEDED'
            join app_user ru on ru.id = r.reported_by
            left join app_user du on du.id = r.disputed_by""";

    private static M toMatch(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new M(rs.getLong("id"), rs.getLong("player_a_id"), rs.getLong("player_b_id"), (Integer) rs.getObject("best_of"),
                dbl(rs.getBigDecimal("score_a")), dbl(rs.getBigDecimal("score_b")), rs.getLong("report_id"), rs.getInt("games_a"),
                rs.getInt("games_b"), rs.getString("status"), rs.getBoolean("by_owner"), (Long) rs.getObject("reported_player"),
                rs.getString("reported_by"), rs.getTimestamp("reported_at").toInstant(),
                rs.getTimestamp("confirmed_at") == null ? null : rs.getTimestamp("confirmed_at").toInstant(), rs.getBoolean("auto_confirmed"),
                rs.getString("dispute_note"), rs.getString("disputed_by"), (Long) rs.getObject("duel_match_id"),
                rs.getObject("duel_id", java.util.UUID.class), rs.getBoolean("walkover"), rs.getBoolean("against_bot"));
    }

    private static Double dbl(BigDecimal d) {
        return d == null ? null : d.doubleValue();
    }

    private M pendingForOpponent(Row g, String matchId, CurrentUser user, String what) {
        P me = me(players(g), user);
        M m = match(g, matchId);
        if (!m.status.equals("PENDING")) throw conflict("There's no reported result waiting to " + what);
        boolean mine = m.a == me.id || m.b == me.id;
        if (!mine || m.reportedPlayer == null || m.reportedPlayer == me.id) {
            throw forbidden("Only the opponent of whoever reported it can " + what + " it");
        }
        return m;
    }

    private void insertPending(long matchId, int gamesA, int gamesB, CurrentUser user, long reportedPlayer) {
        jdbc.sql("""
                        insert into gauntlet_match_report (match_id, games_a, games_b, status, reported_by, reported_player)
                        values (:m, :a, :b, 'PENDING', :u, :p)""")
                .param("m", matchId).param("a", gamesA).param("b", gamesB).param("u", user.userId()).param("p", reportedPlayer).update();
    }

    private void supersede(long reportId) {
        jdbc.sql("update gauntlet_match_report set status = 'SUPERSEDED' where id = :r").param("r", reportId).update();
    }

    private void void_(M m, CurrentUser user) {
        jdbc.sql("update gauntlet_match_report set status = 'VOIDED', voided_by = :u, voided_at = now() where id = :r")
                .param("u", user.userId()).param("r", m.reportId).update();
    }

    /** {yourGames, theirGames} for a sitting (YGO-78): 1 to {@value #MAX_GAMES} games in all, each won by one of you. */
    static int[] games(Integer yours, Integer theirs) {
        if (yours == null || theirs == null) throw bad("Enter the games each player won");
        if (yours < 0 || theirs < 0) throw bad("Games can't be negative");
        if (yours + theirs == 0) throw bad("Enter the games each player won");
        if (yours + theirs > MAX_GAMES) throw bad("Report at most " + MAX_GAMES + " games at a time");
        return new int[] {yours, theirs};
    }

    /** The Gauntlet, locked so results are recorded one at a time. */
    private Row lock(String gauntletId, CurrentUser user) {
        Row g = gauntlets.require(gauntletId, user);
        jdbc.sql("select id from gauntlet where id = :g for update").param("g", g.id()).query(Long.class).single();
        return g;
    }

    private static void requireOwner(Row g, CurrentUser user, String what) {
        if (g.ownerId() != user.userId()) throw forbidden("Only the Gauntlet's creator can " + what);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
