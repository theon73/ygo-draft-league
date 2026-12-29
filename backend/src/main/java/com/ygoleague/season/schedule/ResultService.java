package com.ygoleague.season.schedule;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.competition.Standings;
import com.ygoleague.inbox.Inbox;
import com.ygoleague.inbox.Inbox.Kind;
import com.ygoleague.inbox.Inbox.Note;
import com.ygoleague.notify.DiscordText;
import com.ygoleague.notify.NotificationEvent;
import com.ygoleague.notify.TransactionAnnouncer;
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonAccess;
import com.ygoleague.season.SeasonRepository;
import com.ygoleague.season.SeasonStatus;
import com.ygoleague.season.rules.SeasonRulesService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Match results (YGO-26).
 *
 * <ul>
 *   <li><b>Either player reports</b> the games each won (tied games left out: level games, e.g. 1-1,
 *       is a draw), with optional replay links. The <b>opponent confirms or disputes</b>; a report
 *       nobody answers <b>auto-confirms</b> after the season's delay ({@link ResultConfirmer}).
 *   <li>A score must fit the best-of in effect for the match's week: nobody past a majority, no more
 *       games than the best-of, not 0-0.
 *   <li><b>Commissioners</b> can enter or correct any result, including a <b>forfeit</b> for either
 *       or both players; theirs are final at once. Disputes are settled that way.
 *   <li><b>Late results</b> are fine: a match stays open after its week (shown as overdue) and counts
 *       for its own week whenever it's reported.
 *   <li>Reports are append-only history: a new report or a correction supersedes the live one.
 *   <li>Final results post to Discord under the {@link NotificationEvent#RESULTS} event.
 *   <li><b>Played on the site</b> (YGO-192): a match played as a duel match ({@code duels.Matches}) records its own
 *       result, final at once (the site saw every game), unless a final one is there already. While one is under way,
 *       the players can't report by hand. If both agree to replay the game that decided it, the result is withdrawn
 *       and the match plays on (regular season only: a playoff result has moved the bracket on).
 * </ul>
 */
@Service
public class ResultService {

    public static final int MAX_REPLAYS_LENGTH = 300;
    public static final int MAX_NOTE_LENGTH = 200;

    /**
     * @param replays optional replay links by game: element 0 is game 1; blank for none
     * @param notes   optional notes by game, the same way
     */
    public record ReportRequest(Integer gamesA, Integer gamesB, List<String> replays, List<String> notes) {}

    /** A commissioner's entry: games (as a report), or a forfeit (A, B or BOTH). */
    public record EnterRequest(Integer gamesA, Integer gamesB, String forfeit, List<String> replays, List<String> notes) {}

    public record DisputeRequest(String note) {}

    private final SeasonAccess access;
    private final SeasonRulesService rules;
    private final SeasonRepository seasons;
    private final PublicIds publicIds;
    private final TransactionAnnouncer announcer;
    private final PlayoffService playoffs;
    private final JdbcClient jdbc;
    private final Inbox inbox;

    public ResultService(SeasonAccess access, SeasonRulesService rules, SeasonRepository seasons, PublicIds publicIds, Inbox inbox,
                         TransactionAnnouncer announcer, PlayoffService playoffs, JdbcClient jdbc) {
        this.playoffs = playoffs;
        this.inbox = inbox;
        this.access = access;
        this.rules = rules;
        this.seasons = seasons;
        this.publicIds = publicIds;
        this.announcer = announcer;
        this.jdbc = jdbc;
    }

    /** A match and its two players (null b = a bye). */
    /**
     * @param week    the regular season's league week (null for the play-in and playoffs)
     * @param stage   REGULAR, PLAY_IN or PLAYOFFS
     * @param bestOf  fixed for play-in and playoff matches when the bracket is made (null: from the week's rules)
     * @param label   "Play-in: 5 v 6", "Final", … (null for regular matches)
     */
    record Match(long id, long seasonId, Integer week, Long a, Long b, String aName, String bName, Long aUser, Long bUser, String stage,
                 Integer bestOf, String label) {
        boolean bracket() { return !"REGULAR".equals(stage); }

        String where() { return label != null ? label : "Week " + week; }
    }

    /** The live (not superseded) report of a match. */
    record Report(long id, int gamesA, int gamesB, String forfeit, String status, Long reportedPlayer, long reportedBy) {}

    // ---- Players ------------------------------------------------------------------------------

    @Transactional
    public void report(String leagueId, String seasonId, String matchId, ReportRequest req, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.member(leagueId, seasonId, caller);
        Season season = ref.season();
        lock(season);
        Match m = match(season, matchId);
        Long me = playerOf(m, caller);
        if (me == null) throw forbidden("Only the two players report a match; a commissioner can enter it for them");
        if (playingOnSite(m.id())) throw conflict("This match is being played on the site, which records the result itself");
        open(season);
        checkStage(season, m);
        if (req == null || req.gamesA() == null || req.gamesB() == null) throw bad("Enter the games each player won");
        int bestOf = bestOf(season, m);
        checkScore(req.gamesA(), req.gamesB(), bestOf, playAll(season, m));
        if (m.bracket() && req.gamesA().equals(req.gamesB())) throw bad("A playoff match needs a winner; play another game");
        List<String> replays = replays(req.replays(), bestOf);
        List<String> notes = notes(req.notes(), bestOf);

        Optional<Report> live = live(m);
        if (live.isPresent()) {
            Report r = live.get();
            switch (r.status()) {
                case "CONFIRMED" -> throw conflict("This result is final; ask a commissioner to correct it");
                case "PENDING" -> {
                    if (!me.equals(r.reportedPlayer())) {
                        throw conflict(nameOf(m, r.reportedPlayer()) + " already reported it: confirm it, or dispute it if it's wrong");
                    }
                }
                default -> { /* DISPUTED: either player can report again */ }
            }
            supersede(r.id());
        }
        jdbc.sql("""
                        insert into match_report (match_id, season_id, games_a, games_b, replays, game_notes, status, reported_by, reported_player)
                        values (:m, :s, :a, :b, cast(:r as text[]), cast(:n as text[]), 'PENDING', :u, :p)""")
                .param("m", m.id()).param("s", season.getId()).param("a", req.gamesA()).param("b", req.gamesB())
                .param("r", textArray(replays)).param("n", textArray(notes)).param("u", caller.userId()).param("p", me).update();
        boolean iAmA = me.equals(m.a());
        tell(season, iAmA ? m.bUser() : m.aUser(), Kind.RESULT_REPORTED, caller, (iAmA ? m.aName() : m.bName()) + " reported your match",
                m.where() + ": " + score(iAmA ? req.gamesB() : req.gamesA(), iAmA ? req.gamesA() : req.gamesB(), iAmA ? m.aName() : m.bName())
                        + ". Confirm it, or dispute it if it's wrong.");
    }

    @Transactional
    public void confirm(String leagueId, String seasonId, String matchId, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.member(leagueId, seasonId, caller);
        Season season = ref.season();
        lock(season);
        Match m = match(season, matchId);
        Report r = pendingForOpponent(m, caller, "confirm");
        jdbc.sql("update match_report set status = 'CONFIRMED', confirmed_by = :u, confirmed_at = now() where id = :r")
                .param("u", caller.userId()).param("r", r.id()).update();
        announceFinal(season, m, r.gamesA(), r.gamesB(), null, "");
        if (m.bracket()) playoffs.advance(season);
        boolean reporterA = m.a().equals(r.reportedPlayer());
        tell(season, reporterA ? m.aUser() : m.bUser(), Kind.RESULT_CONFIRMED, caller, (reporterA ? m.bName() : m.aName()) + " confirmed your result",
                m.where() + ": " + score(reporterA ? r.gamesA() : r.gamesB(), reporterA ? r.gamesB() : r.gamesA(), reporterA ? m.bName() : m.aName())
                        + ". It's final.");
    }

    @Transactional
    public void dispute(String leagueId, String seasonId, String matchId, DisputeRequest req, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.member(leagueId, seasonId, caller);
        Season season = ref.season();
        lock(season);
        Match m = match(season, matchId);
        Report r = pendingForOpponent(m, caller, "dispute");
        String note = req == null || req.note() == null || req.note().isBlank() ? null : req.note().strip();
        if (note != null && note.length() > 500) throw bad("Keep the note to 500 characters");
        jdbc.sql("update match_report set status = 'DISPUTED', dispute_note = :n, disputed_by = :u, disputed_at = now() where id = :r")
                .param("n", note).param("u", caller.userId()).param("r", r.id()).update();
        boolean reporterA = m.a().equals(r.reportedPlayer());
        tell(season, reporterA ? m.aUser() : m.bUser(), Kind.RESULT_DISPUTED, caller, (reporterA ? m.bName() : m.aName()) + " disputed your result",
                m.where() + ": " + (note != null ? "\u201c" + note + "\u201d " : "") + "A commissioner will settle it.");
        announcer.announce(season, NotificationEvent.RESULTS, "results", "⚠️ " + m.where() + ": **" + DiscordText.escape(m.aName()) + "** vs **"
                + DiscordText.escape(m.bName()) + "**: the reported result is disputed; a commissioner will settle it.");
    }

    // ---- Commissioners ------------------------------------------------------------------------

    /** Enters (or corrects) a result: games or a forfeit. Final at once. */
    @Transactional
    public void enter(String leagueId, String seasonId, String matchId, EnterRequest req, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.commissioner(leagueId, seasonId, caller);
        Season season = ref.season();
        lock(season);
        Match m = match(season, matchId);
        if (m.b() == null) throw bad(m.bracket() ? "Both players aren't known yet" : "A bye has no result");
        open(season);
        checkStage(season, m);
        if (req == null) throw bad("Enter the games or a forfeit");
        String forfeit = req.forfeit() == null || req.forfeit().isBlank() ? null : req.forfeit().strip().toUpperCase();
        int a = 0;
        int b = 0;
        int bestOf = bestOf(season, m);
        if (forfeit != null) {
            if (!List.of("A", "B", "BOTH").contains(forfeit)) throw bad("A forfeit is by player A, player B, or both");
            if (m.bracket() && forfeit.equals("BOTH")) throw bad("Someone has to go through in the playoffs: one player forfeits, not both");
        } else {
            if (req.gamesA() == null || req.gamesB() == null) throw bad("Enter the games each player won, or a forfeit");
            a = req.gamesA();
            b = req.gamesB();
            checkScore(a, b, bestOf, playAll(season, m));
            if (m.bracket() && a == b) throw bad("A playoff match needs a winner");
        }
        live(m).ifPresent(r -> supersede(r.id()));
        jdbc.sql("""
                        insert into match_report (match_id, season_id, games_a, games_b, forfeit, replays, game_notes, status, by_commissioner,
                                                  reported_by, confirmed_by, confirmed_at)
                        values (:m, :s, :a, :b, :f, cast(:r as text[]), cast(:n as text[]), 'CONFIRMED', true, :u, :u, now())""")
                .param("m", m.id()).param("s", season.getId()).param("a", a).param("b", b).param("f", forfeit)
                .param("r", textArray(replays(req.replays(), bestOf))).param("n", textArray(notes(req.notes(), bestOf)))
                .param("u", caller.userId()).update();
        announceFinal(season, m, a, b, forfeit, " (entered by " + DiscordText.escape(caller.displayName()) + ")");
        if (m.bracket()) playoffs.advance(season);
        String how = forfeit == null ? null : forfeit.equals("BOTH") ? "both forfeited" : null;
        tell(season, m.aUser(), Kind.RESULT_CONFIRMED, caller, "A commissioner entered your result",
                m.where() + ": " + (forfeit != null ? (how != null ? "Both of you forfeited" : (forfeit.equals("A") ? "You" : m.bName()) + " forfeited")
                        : score(a, b, m.bName())) + ". It's final.");
        tell(season, m.bUser(), Kind.RESULT_CONFIRMED, caller, "A commissioner entered your result",
                m.where() + ": " + (forfeit != null ? (how != null ? "Both of you forfeited" : (forfeit.equals("B") ? "You" : m.aName()) + " forfeited")
                        : score(b, a, m.aName())) + ". It's final.");
    }

    // ---- Auto-confirm -------------------------------------------------------------------------

    /**
     * Confirms reports nobody answered within their season's delay (the rules in effect for the
     * match's week). Called by {@link ResultConfirmer}, in one transaction.
     *
     * @return how many were confirmed
     */
    @Transactional
    public int autoConfirmDue(Instant now) {
        record Due(long reportId, long seasonId, long matchId, Instant reportedAt, Integer week, int a, int b) {}
        List<Due> pending = jdbc.sql("""
                        select r.id, r.season_id, r.match_id, r.reported_at, m.week, r.games_a, r.games_b
                        from match_report r join season_match m on m.id = r.match_id
                          join season s on s.id = r.season_id join league l on l.id = s.league_id
                        where r.status = 'PENDING' and l.archived_at is null   -- YGO-292: an archived league stays as it was
                        order by r.reported_at""")
                .query((rs, n) -> new Due(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getTimestamp(4).toInstant(), (Integer) rs.getObject(5),
                        rs.getInt(6), rs.getInt(7)))
                .list();
        int done = 0;
        for (Due d : pending) {
            Season season = seasons.findById(d.seasonId()).orElseThrow();
            int hours = (d.week() == null ? rules.latest(season) : rules.inEffect(season, d.week())).results().confirmHours();
            if (d.reportedAt().plus(hours, ChronoUnit.HOURS).isAfter(now)) continue;
            int changed = jdbc.sql("""
                            update match_report set status = 'CONFIRMED', confirmed_at = :now, auto_confirmed = true
                            where id = :r and status = 'PENDING'""")
                    .param("now", java.sql.Timestamp.from(now)).param("r", d.reportId()).update();
            if (changed == 0) continue;
            done++;
            Match m = matchById(season, d.matchId());
            announceFinal(season, m, d.a(), d.b(), null, " (auto-confirmed)");
            if (m.bracket()) playoffs.advance(season);
            tell(season, m.aUser(), Kind.RESULT_CONFIRMED, null, "Your result counts now",
                    m.where() + ": " + score(d.a(), d.b(), m.bName()) + ", confirmed with no answer in time.");
            tell(season, m.bUser(), Kind.RESULT_CONFIRMED, null, "Your result counts now",
                    m.where() + ": " + score(d.b(), d.a(), m.aName()) + ", confirmed with no answer in time.");
        }
        return done;
    }

    // ---- Played on the site (YGO-192) ---------------------------------------------------------

    /**
     * A league match as a site match plays it: its two players (users), and its length and Master Rule as the league's
     * rules set them for its week. {@code you}: the caller's side, "A" or "B" (null when read without a caller).
     */
    public record SiteMatch(long id, long seasonId, String leagueId, String seasonPublicId, String matchPublicId, String where,
                            String league, long aUser, long bUser, String aName, String bName, String you, int bestOf,
                            boolean playAll, int masterRule) {
        public long opponentOf(long userId) { return userId == aUser ? bUser : aUser; }

        SiteMatch withYou(String side) {
            return new SiteMatch(id, seasonId, leagueId, seasonPublicId, matchPublicId, where, league, aUser, bUser, aName, bName,
                    side, bestOf, playAll, masterRule);
        }
    }

    /**
     * A league match the caller can play on the site now: they're one of its two players, the league is under way, the
     * match has both players (with accounts), and it has no final result. 403 / 409 otherwise.
     */
    @Transactional(readOnly = true)
    public SiteMatch playable(String leagueId, String seasonId, String matchId, CurrentUser caller) {
        Season season = access.member(leagueId, seasonId, caller).season();
        Match m = match(season, matchId);
        if (playerOf(m, caller) == null) throw forbidden("Only the two players can play this match");
        SiteMatch site = siteMatch(season, m);
        if (live(m).filter(r -> r.status().equals("CONFIRMED")).isPresent()) throw conflict("This match's result is final");
        return site.withYou(caller.userId() == site.aUser() ? "A" : "B");
    }

    /** A league match by its internal id, for a site match linked to it; empty if it can't be played now. */
    @Transactional(readOnly = true)
    public Optional<SiteMatch> siteMatch(long matchId) {
        Long seasonId = jdbc.sql("select season_id from season_match where id = :m").param("m", matchId).query(Long.class).optional().orElse(null);
        if (seasonId == null) return Optional.empty();
        Season season = seasons.findById(seasonId).orElseThrow();
        Match m = matchById(season, matchId);
        if (!takesResults(season, m)) return Optional.empty();
        if (!m.bracket() && playoffsStarted(season)) return Optional.empty();
        return Optional.of(siteMatch(season, m));
    }

    private SiteMatch siteMatch(Season season, Match m) {
        open(season);
        checkStage(season, m);
        if (m.b() == null) throw bad(m.bracket() ? "Both players aren't known yet" : "A bye isn't played");
        if (m.aUser() == null || m.bUser() == null) throw conflict("Both players need an account on the site to play here");
        var inEffect = m.week() == null ? rules.latest(season) : rules.inEffect(season, m.week());
        return new SiteMatch(m.id(), season.getId(), publicIds.encode(PublicIdType.LEAGUE, season.getLeague().getId()),
                publicIds.encode(PublicIdType.SEASON, season.getId()), publicIds.encode(PublicIdType.MATCH, m.id()), m.where(),
                season.title(), m.aUser(), m.bUser(), m.aName(), m.bName(), null, bestOf(season, m), playAll(season, m),
                inEffect.format().masterRule());
    }

    /**
     * Records the result of a league match played on the site ({@code duelMatchId}), final at once, from the games each
     * user won. Skipped (false) when the match has a final result already (reported by hand, or entered by a
     * commissioner, while it was being played) or can't take one any more (the league ended, the playoffs started).
     */
    @Transactional
    public boolean recordPlayed(long matchId, long duelMatchId, long reportingUser, java.util.Map<Long, Integer> gamesByUser) {
        Long seasonId = jdbc.sql("select season_id from season_match where id = :m").param("m", matchId).query(Long.class).optional().orElse(null);
        if (seasonId == null) return false;
        Season season = seasons.findById(seasonId).orElseThrow();
        lock(season);
        Match m = matchById(season, matchId);
        if (!takesResults(season, m)) return false;
        if (!m.bracket() && playoffsStarted(season)) return false;
        Optional<Report> live = live(m);
        if (live.filter(r -> r.status().equals("CONFIRMED")).isPresent()) return false;
        live.ifPresent(r -> supersede(r.id()));
        int a = gamesByUser.getOrDefault(m.aUser(), 0), b = gamesByUser.getOrDefault(m.bUser(), 0);
        long reporter = reportingUser == m.aUser() ? m.a() : m.b();
        jdbc.sql("""
                        insert into match_report (match_id, season_id, games_a, games_b, status, reported_by, reported_player,
                                                  confirmed_at, duel_match_id)
                        values (:m, :s, :a, :b, 'CONFIRMED', :u, :p, now(), :d)""")
                .param("m", m.id()).param("s", season.getId()).param("a", a).param("b", b).param("u", reportingUser)
                .param("p", reporter).param("d", duelMatchId).update();
        announceFinal(season, m, a, b, null, " (played on the site)");
        if (m.bracket()) playoffs.advance(season);
        tell(season, m.aUser(), Kind.RESULT_CONFIRMED, null, "Your match result is in", m.where() + ": " + score(a, b, m.bName()) + ". It's final.");
        tell(season, m.bUser(), Kind.RESULT_CONFIRMED, null, "Your match result is in", m.where() + ": " + score(b, a, m.aName()) + ". It's final.");
        return true;
    }

    /**
     * Withdraws the result {@link #recordPlayed} recorded from {@code duelMatchId}, so its last game can be replayed. 409
     * when that result isn't the match's live one any more (a commissioner corrected it), for a playoff match (the
     * bracket has moved on: a commissioner corrects it), or once the league can't take results.
     */
    @Transactional
    public void withdrawPlayed(long matchId, long duelMatchId) {
        long seasonId = jdbc.sql("select season_id from season_match where id = :m").param("m", matchId).query(Long.class).single();
        Season season = seasons.findById(seasonId).orElseThrow();
        lock(season);
        Match m = matchById(season, matchId);
        open(season);
        if (m.bracket()) throw conflict("A playoff result has moved the bracket on: ask a commissioner to correct it");
        checkStage(season, m);
        Long report = jdbc.sql("select id from match_report where match_id = :m and status = 'CONFIRMED' and duel_match_id = :d")
                .param("m", matchId).param("d", duelMatchId).query(Long.class).optional()
                .orElseThrow(() -> conflict("This match's result was changed since: ask a commissioner"));
        supersede(report);
        announcer.announce(season, NotificationEvent.RESULTS, "results", m.where() + ": **" + DiscordText.escape(m.aName()) + "** vs **"
                + DiscordText.escape(m.bName()) + "**: the result is withdrawn while a game is replayed.");
    }

    /** A site match for this league match is past its lobby: both players are in it. */
    private boolean playingOnSite(long matchId) {
        return jdbc.sql("select exists (select 1 from duel_match where season_match_id = :m and status in ('DECIDING', 'PLAYING'))")
                .param("m", matchId).query(Boolean.class).single();
    }

    private boolean playoffsStarted(Season season) {
        return jdbc.sql("select exists (select 1 from stage where season_id = :s and kind = 'PLAYOFFS')")
                .param("s", season.getId()).query(Boolean.class).single();
    }

    // ---- Notifications (YGO-82) ---------------------------------------------------------------

    /** A notification about a result, linking to the season's schedule; the league and season lead the detail. */
    private void tell(Season season, Long userId, Kind kind, CurrentUser actor, String title, String detail) {
        if (userId == null) return;
        String league = publicIds.encode(PublicIdType.LEAGUE, season.getLeague().getId());
        String seasonId = publicIds.encode(PublicIdType.SEASON, season.getId());
        inbox.send(userId, Note.of(kind, actor == null ? null : actor.userId(), title,
                season.title() + ". " + detail, "/leagues/" + league + "/seasons/" + seasonId + "/schedule"));
    }

    /** "You 2–1 Bob", from the reader's side. */
    private static String score(int yours, int theirs, String opponent) {
        return "You " + yours + "\u2013" + theirs + " " + opponent;
    }

    // ---- Helpers ------------------------------------------------------------------------------

    /**
     * Not 0-0 (forfeits are separate), no more games than the match has; in a best-of, nobody past a majority. With
     * every game played (YGO-175), any split of the games: 3-0, 2-1, or fewer when a game was a draw.
     */
    static void checkScore(int a, int b, int bestOf, boolean playAll) {
        int majority = bestOf / 2 + 1;
        if (a < 0 || b < 0) throw bad("Games can't be negative");
        if (a == 0 && b == 0) throw bad("Enter the games each player won (a match nobody played is a forfeit, for a commissioner)");
        if (playAll) {
            if (a + b > bestOf) throw bad("A match of " + bestOf + " games has at most " + bestOf + " wins between the two players");
            return;
        }
        if (a > majority || b > majority) throw bad("In a best of " + bestOf + ", the first to " + majority + " wins, so nobody wins more than " + majority);
        if (a == majority && b == majority) throw bad("Only one player can reach " + majority);
        if (a + b > bestOf) throw bad("A best of " + bestOf + " has at most " + bestOf + " games");
    }

    /** Replay links by game (blank = none), trimmed to the last game that has one. */
    static List<String> replays(List<String> in, int bestOf) {
        return byGame(in, bestOf, "replay link", url -> {
            if (url.length() > MAX_REPLAYS_LENGTH || !(url.startsWith("https://") || url.startsWith("http://"))) {
                throw bad("Replay links are web addresses (https://…), up to " + MAX_REPLAYS_LENGTH + " characters");
            }
        });
    }

    /** Notes by game (blank = none), trimmed to the last game that has one. */
    static List<String> notes(List<String> in, int bestOf) {
        return byGame(in, bestOf, "note", note -> {
            if (note.length() > MAX_NOTE_LENGTH) throw bad("Game notes are at most " + MAX_NOTE_LENGTH + " characters");
        });
    }

    private static List<String> byGame(List<String> in, int bestOf, String what, java.util.function.Consumer<String> check) {
        if (in == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String s : in) {
            String v = s == null ? "" : s.strip().replaceAll("\\s+", " ");
            if (!v.isEmpty()) check.accept(v);
            out.add(v);
        }
        while (!out.isEmpty() && out.getLast().isEmpty()) out.removeLast();
        if (out.size() > bestOf) throw bad("A best of " + bestOf + " has " + bestOf + " games, so at most " + bestOf + " of each " + what);
        return out;
    }

    private static String textArray(List<String> values) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(values.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return sb.append('}').toString();
    }

    private void announceFinal(Season season, Match m, int a, int b, String forfeit, String suffix) {
        String an = "**" + DiscordText.escape(m.aName()) + "**";
        String bn = "**" + DiscordText.escape(m.bName()) + "**";
        String line;
        if (forfeit == null) {
            line = a == b ? an + " and " + bn + " drew " + a + "-" + b
                    : (a > b ? an + " beat " + bn + " " + a + "-" + b : bn + " beat " + an + " " + b + "-" + a);
        } else {
            line = switch (forfeit) {
                case "A" -> bn + " wins by forfeit against " + an;
                case "B" -> an + " wins by forfeit against " + bn;
                default -> an + " and " + bn + " both forfeit";
            };
        }
        announcer.announce(season, NotificationEvent.RESULTS, "results", m.where() + ": " + line + suffix);
    }

    private Report pendingForOpponent(Match m, CurrentUser caller, String what) {
        Long me = playerOf(m, caller);
        Report r = live(m).filter(x -> x.status().equals("PENDING"))
                .orElseThrow(() -> conflict("There's no reported result waiting to " + what));
        if (me == null || me.equals(r.reportedPlayer())) throw forbidden("Only the opponent of whoever reported it can " + what + " it");
        return r;
    }

    private Optional<Report> live(Match m) {
        return jdbc.sql("""
                        select id, games_a, games_b, forfeit, status, reported_player, reported_by from match_report
                        where match_id = :m and status <> 'SUPERSEDED'""")
                .param("m", m.id())
                .query((rs, n) -> new Report(rs.getLong(1), rs.getInt(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                        (Long) rs.getObject(6), rs.getLong(7)))
                .optional();
    }

    private void supersede(long reportId) {
        jdbc.sql("update match_report set status = 'SUPERSEDED' where id = :r").param("r", reportId).update();
    }

    private Long playerOf(Match m, CurrentUser caller) {
        if (m.aUser() != null && m.aUser() == caller.userId()) return m.a();
        if (m.bUser() != null && m.bUser() == caller.userId()) return m.b();
        return null;
    }

    private static String nameOf(Match m, Long player) {
        return player != null && player.equals(m.a()) ? m.aName() : m.bName();
    }

    /** Regular-season results can't change once the playoffs have started (seeding is frozen from them). */
    private void checkStage(Season season, Match m) {
        if (!m.bracket() && jdbc.sql("select exists (select 1 from stage where season_id = :s and kind = 'PLAYOFFS')")
                .param("s", season.getId()).query(Boolean.class).single()) {
            throw conflict("The playoffs have started, so regular-season results are final");
        }
    }

    /** Regular-season matches only: a playoff match is first-to, so it always has a winner (YGO-175, Claude's call). */
    private boolean playAll(Season season, Match m) {
        return m.bestOf() == null && !m.bracket() && rules.inEffect(season, m.week()).competition().playAllGames();
    }

    private int bestOf(Season season, Match m) {
        if (m.bestOf() != null) return m.bestOf();
        return rules.inEffect(season, m.week()).competition().bestOf();
    }

    private void open(Season season) {
        if (season.getStatus() != SeasonStatus.ACTIVE) throw conflict("Results are reported once the draft is done, until the league is over");
        if (season.getLeague().isArchived()) throw conflict("This league is archived: it's read-only");   // YGO-292
    }

    /**
     * Whether a league match can take a result from a site match now. YGO-292: not in an archived league, which the
     * archive guard (on /api/leagues/** only) didn't cover here: a site match played on and recorded a confirmed result.
     */
    private static boolean takesResults(Season season, Match m) {
        return season.getStatus() == SeasonStatus.ACTIVE && !season.getLeague().isArchived()
                && m.b() != null && m.aUser() != null && m.bUser() != null;
    }

    private void lock(Season season) {
        jdbc.sql("select id from season where id = :s for update").param("s", season.getId()).query(Long.class).single();
    }

    private Match match(Season season, String publicId) {
        long id = publicIds.decode(PublicIdType.MATCH, publicId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such match"));
        return matchById(season, id);
    }

    private Match matchById(Season season, long id) {
        return jdbc.sql("""
                        select m.id, m.season_id, m.week, m.player_a_id, m.player_b_id, am.display_name, bm.display_name, am.user_id, bm.user_id,
                               st.kind, m.best_of, m.label
                        from season_match m join stage st on st.id = m.stage_id
                        left join season_player ap on ap.id = m.player_a_id left join league_member am on am.id = ap.league_member_id
                        left join season_player bp on bp.id = m.player_b_id left join league_member bm on bm.id = bp.league_member_id
                        where m.id = :m and m.season_id = :s""")
                .param("m", id).param("s", season.getId())
                .query((rs, n) -> new Match(rs.getLong(1), rs.getLong(2), (Integer) rs.getObject(3), (Long) rs.getObject(4), (Long) rs.getObject(5),
                        rs.getString(6), rs.getString(7), (Long) rs.getObject(8), (Long) rs.getObject(9), rs.getString(10),
                        (Integer) rs.getObject(11), rs.getString(12)))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such match"));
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
