package com.ygoleague.season.rules;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.BanList;
import com.ygoleague.banlist.BanListRevision;
import com.ygoleague.banlist.BanListRevisionRepository;
import com.ygoleague.calendar.SeasonCalendar;
import com.ygoleague.calendar.WeekBoundary;
import com.ygoleague.league.League;
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonAccess;
import com.ygoleague.season.SeasonRules;
import com.ygoleague.season.SeasonRulesRepository;
import com.ygoleague.season.SeasonPlayerRepository;
import com.ygoleague.season.SeasonStatus;
import com.ygoleague.competition.RoundRobin;
import com.ygoleague.season.rules.SeasonRulesDocument.CompetitionFormat;
import com.ygoleague.season.rules.SeasonRulesDocument.CompetitionRules;
import com.ygoleague.season.schedule.ScheduleLength;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Reading and changing a season's rules. Rules are versioned and append-only
 * ({@link SeasonRules}): every save is a new version, so the history of changes is kept.
 *
 * <ul>
 *   <li>During setup, versions take effect from week 0, so the latest one is what applies.
 *   <li>Once the season has started, a change takes effect from a given week, no earlier than the
 *       current week or the latest change, so the past is always judged by the rules of the time.
 *   <li>The calendar (YGO-180) can change after the start too, but never in the past: off weeks can be
 *       added or removed from the current week on, the start date can move until week 1 begins, and the
 *       league can get longer or shorter (a round-robin's cycles) as long as the weeks it loses are
 *       untouched. The calendar always applies as last saved: it has no "from week".
 *   <li>Saving rules identical to the latest version does nothing.
 *   <li>Any member can read the rules; a season's commissioners change them.
 * </ul>
 */
@Service
public class SeasonRulesService {

    public static final int MAX_WEEKS = 52;
    static final LocalDate EARLIEST_TCG = LocalDate.of(2002, 1, 1);

    public static final int MAX_ROUND_ROBIN_CYCLES = 10;

    /**
     * What the commissioner sets. Omitted (null) fields are cleared, except {@code effectiveFromWeek}.
     *
     * @param regularWeeks     only for formats with an explicit week count (none yet); a round-robin's
     *                         weeks come from its cycles and the player count
     * @param roundRobinCycles how many times each pair of players meets
     * @param offWeeks         YGO-180: the off weeks, each as the week it comes just before; null keeps them as they are
     * @param masterRule       YGO-192: the Master Rule of the league's matches on the site; null for the current one
     */
    public record RulesUpdate(LocalDate startDate, Integer regularWeeks, LocalDate tcgCutoff, Long banListRevisionId,
                              CompetitionFormat competitionFormat, Integer roundRobinCycles, Integer matchBestOf, Integer effectiveFromWeek,
                              Integer freeAgencyPerWeek, Integer tradesPerWeek, Integer tradeDeadlineWeek,
                              Boolean commissionerApproval, Integer autoConfirmHours,
                              List<com.ygoleague.competition.Standings.Tiebreaker> tiebreakers,
                              Boolean playoffsEnabled, Integer playoffDirectQualifiers, Integer playInTeams, Integer playoffBestOf,
                              Integer playInBestOf, Boolean playAllGames, List<Integer> offWeeks, Integer masterRule) {}

    public static final int MAX_PER_WEEK = 50;
    public static final int MAX_OFF_WEEKS = 26;

    /**
     * @param version           the rules version shown (null if none has been saved yet)
     * @param started           the season has left setup: changes need {@code effectiveFromWeek}
     * @param currentWeek       0 = pre-season; null until the calendar is set
     * @param minEffectiveWeek  the earliest week a change can take effect from now
     * @param offWeeks          YGO-180: the off weeks with their dates (once the calendar is complete)
     * @param offWeekNow        it's an off week now ({@code currentWeek} is then the week after it)
     */
    public record RulesView(Integer version, int effectiveFromWeek, boolean canManage, boolean started,
                            CalendarView calendar, FormatView format, CompetitionView competition,
                            SeasonRulesDocument.TransactionRules transactions, ResultsView results,
                            SeasonRulesDocument.PlayoffRules playoffs, boolean playoffsStarted, List<WeekView> weeks,
                            Integer currentWeek, int minEffectiveWeek, List<VersionView> history, List<OffWeekView> offWeeks,
                            boolean offWeekNow) {}

    /**
     * @param players          the season's current player count (what a round-robin's weeks follow)
     * @param rounds           round-robin: total rounds = weeks (one round a week); null otherwise
     * @param matchesPerPlayer round-robin: regular-season matches each player plays
     * @param byes             round-robin with an odd player count: one player sits out each round
     * @param matchBestOf      as set (null = the default); {@code bestOf}: what applies
     * @param playAllGames     regular-season matches play every game (YGO-175)
     */
    public record CompetitionView(CompetitionFormat format, Integer roundRobinCycles, int players, Integer rounds,
                                  Integer matchesPerPlayer, boolean byes, Integer matchBestOf, int bestOf, boolean playAllGames) {}

    /**
     * @param regularWeeks    the season's week count, whether set explicitly or derived from the format
     * @param weeksDerived    the count comes from the competition format (a round-robin), not a setting
     * @param weekStartLocked the week start was copied in when the season began (else it follows the league)
     * @param offWeeks        YGO-180: the off weeks as saved, each the week it comes before
     * @param startDateFixed  week 1 has begun (or the playoffs), so the start date can't change any more
     * @param lengthFixed     the playoffs have started (or the league is over), so the weeks can't change
     */
    public record CalendarView(LocalDate startDate, Integer regularWeeks, boolean weeksDerived, String timeZone,
                               DayOfWeek weekStartsOn, String weekStartsAt, boolean weekStartLocked, List<Integer> offWeeks,
                               boolean startDateFixed, boolean lengthFixed) {}

    /** @param masterRule YGO-192: the Master Rule the league's matches play on the site */
    public record FormatView(LocalDate tcgCutoff, BanListChoice banList, int masterRule) {}

    /** @param latestRevision the list's newest revision; if it's higher, a newer version of the list exists */
    public record BanListChoice(long revisionId, long listId, String name, int revision, boolean official,
                                int latestRevision, long latestRevisionId) {}

    public record WeekView(int number, OffsetDateTime start, OffsetDateTime end) {}

    /** An off week (YGO-180): no matches; it comes just before week {@code beforeWeek}. */
    public record OffWeekView(int beforeWeek, OffsetDateTime start, OffsetDateTime end) {}

    /** @param autoConfirmHours as set (null = the default); confirmHours and tiebreakers: what applies */
    public record ResultsView(Integer autoConfirmHours, int confirmHours, List<com.ygoleague.competition.Standings.Tiebreaker> tiebreakers) {}

    public record VersionView(int version, int effectiveFromWeek, String by, Instant at) {}

    private final SeasonAccess access;
    private final SeasonRulesRepository rules;
    private final BanListRevisionRepository revisions;
    private final AppUserRepository users;
    private final ObjectMapper json;
    private final JdbcClient jdbc;
    private final SeasonPlayerRepository players;
    private final ScheduleLength scheduleLength;

    public SeasonRulesService(SeasonAccess access, SeasonRulesRepository rules, BanListRevisionRepository revisions,
                              AppUserRepository users, ObjectMapper json, JdbcClient jdbc, SeasonPlayerRepository players,
                              ScheduleLength scheduleLength) {
        this.access = access;
        this.rules = rules;
        this.revisions = revisions;
        this.users = users;
        this.json = json;
        this.jdbc = jdbc;
        this.players = players;
        this.scheduleLength = scheduleLength;
    }

    @Transactional(readOnly = true)
    public RulesView get(String publicLeagueId, String publicSeasonId, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.member(publicLeagueId, publicSeasonId, caller);
        return view(ref.season(), ref.commissioner());
    }

    @Transactional
    public RulesView save(String publicLeagueId, String publicSeasonId, RulesUpdate update, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.commissioner(publicLeagueId, publicSeasonId, caller);
        Season season = ref.season();
        League league = season.getLeague();
        SeasonRules latest = rules.findFirstBySeasonIdOrderByVersionDesc(season.getId()).orElse(null);
        SeasonRulesDocument current = latest == null ? SeasonRulesDocument.EMPTY : parse(latest);

        CompetitionRules competition = competition(update);
        SeasonRulesDocument proposed = new SeasonRulesDocument(
                calendar(update, competition, current.calendar()),
                new SeasonRulesDocument.FormatRules(validCutoff(update.tcgCutoff()), validBanList(update.banListRevisionId(), league),
                        validMasterRule(update.masterRule())),
                competition, current.draft(),   // the draft section is edited on the Draft tab
                new SeasonRulesDocument.TransactionRules(perWeek(update.freeAgencyPerWeek(), "Free-agent claims"),
                        perWeek(update.tradesPerWeek(), "Trades"), deadline(update.tradeDeadlineWeek()),
                        Boolean.TRUE.equals(update.commissionerApproval())),
                results(update), playoffs(update));

        int effectiveFrom = 0;
        boolean resize = false;
        if (season.getStatus() != SeasonStatus.SETUP) {
            if (!Objects.equals(proposed.competition().format(), current.competition().format())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The competition format can't change once the draft has started");
            }
            // The weeks stay written out (locked at the start) with the week start copied then; their count follows a
            // round-robin's cycles, or the count sent for other formats.
            if (proposed.competition().derivesWeeks() && proposed.competition().roundRobinCycles() == null) {
                throw bad("Set how many times each pair meets");
            }
            // A form that leaves the start date or week count out keeps them.
            int weeks = proposed.competition().derivesWeeks() && proposed.competition().roundRobinCycles() != null
                    ? RoundRobin.rounds((int) players.countBySeasonId(season.getId()), proposed.competition().roundRobinCycles())
                    : !proposed.calendar().weeks().isEmpty() ? proposed.calendar().weeks().size() : current.calendar().weeks().size();
            LocalDate start = proposed.calendar().startDate() != null ? proposed.calendar().startDate() : current.calendar().startDate();
            proposed = proposed.withCalendar(SeasonRulesDocument.CalendarRules.of(start, weeks,
                    current.calendar().weekStart(), proposed.calendar().offWeeks()));
            if (!proposed.calendar().equals(current.calendar())) {
                checkCalendarChange(season, current, proposed);
                resize = proposed.competition().derivesWeeks() && !proposed.competition().sameFormat(current.competition());
            }
            if (playoffsStarted(season) && !proposed.playoffs().equals(current.playoffs())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The playoffs have started, so their settings are fixed");
            }
            int min = minEffectiveWeek(season, latest, current);
            if (update.effectiveFromWeek() == null) throw bad("Choose the week this change takes effect from");
            int max = Math.max(min, weekCount(season, current));
            if (update.effectiveFromWeek() < min || update.effectiveFromWeek() > max) {
                throw bad("This change can take effect from week " + min + " to week " + max + " (rules never change retroactively)");
            }
            effectiveFrom = update.effectiveFromWeek();
        }

        if (proposed.equals(current) && latest != null) return view(season, true);   // nothing changed
        checkOffWeeks(proposed.calendar().offWeeks(), weekCount(season, proposed));
        AppUser by = users.getReferenceById(caller.userId());
        rules.save(new SeasonRules(season, latest == null ? 1 : latest.getVersion() + 1, effectiveFrom,
                SeasonRulesDocument.SCHEMA_VERSION, json.writeValueAsString(proposed), by));
        rules.flush();
        if (resize) scheduleLength.resize(season.getId(), proposed.competition().roundRobinCycles());
        return view(season, true);
    }

    /**
     * Saves the draft section as a new rules version (setup only; the rest of the rules are kept).
     * The caller has checked the commissioner and locked the league.
     */
    @Transactional
    public void saveDraft(Season season, SeasonRulesDocument.DraftRules draft, CurrentUser caller) {
        if (season.getStatus() != SeasonStatus.SETUP) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The draft has started; its settings are fixed");
        }
        append(season, latest(season).withDraft(draft), 0, caller.userId());
    }

    /**
     * When the draft starts the season: copies the league's week start into the calendar (so later
     * league changes don't move this season's weeks) and writes out derived weeks (a round-robin's)
     * as an explicit list, now that the player count is fixed.
     */
    @Transactional
    public void lockCalendarForStart(Season season, CurrentUser caller) {
        SeasonRulesDocument doc = latest(season);
        var league = season.getLeague();
        int weeks = weekCount(season, doc);
        var snapshot = new SeasonRulesDocument.WeekStartSnapshot(league.getTimeZone(), league.getWeekStartsOn(), league.getWeekStartsAt());
        var calendar = SeasonRulesDocument.CalendarRules.of(doc.calendar().startDate(), weeks, snapshot,
                doc.calendar().offWeeks().stream().filter(w -> w <= weeks).toList());
        append(season, doc.withCalendar(calendar), 0, caller.userId());
    }

    /**
     * Undoing a draft start (YGO-19): the calendar goes back to what it was before the start (the
     * week start follows the league again; derived weeks are derived again), as a new version.
     */
    @Transactional
    public void unlockCalendarAfterUnstart(Season season, SeasonRulesDocument.CalendarRules before, java.time.Instant draftStartedAt,
                                           CurrentUser caller) {
        if (before == null) {
            // Drafts started before YGO-19 didn't record it: take the last version saved before the start.
            before = rules.findFirstBySeasonIdAndCreatedAtBeforeOrderByVersionDesc(season.getId(), draftStartedAt)
                    .map(this::parse).orElse(SeasonRulesDocument.EMPTY).calendar();
        }
        // Changes made since the start (YGO-180: the start date, off weeks) stay; the weeks are derived again.
        SeasonRulesDocument now = latest(season);
        append(season, now.withCalendar(new SeasonRulesDocument.CalendarRules(now.calendar().startDate(), before.weeks(), before.weekStart(),
                now.calendar().offWeeks())), 0, caller.userId());
    }

    /**
     * A new season's first rules, copied from another season (YGO-32). The caller has checked the
     * owner; nothing is validated again because it came from a saved season.
     */
    @Transactional
    public void seed(Season season, SeasonRulesDocument doc, long userId) {
        append(season, doc, 0, userId);
    }

    /** Writes a new version unless it would be identical to the latest. */
    private void append(Season season, SeasonRulesDocument doc, int effectiveFrom, long userId) {
        SeasonRules latestRow = rules.findFirstBySeasonIdOrderByVersionDesc(season.getId()).orElse(null);
        if (latestRow != null && parse(latestRow).equals(doc)) return;
        rules.save(new SeasonRules(season, latestRow == null ? 1 : latestRow.getVersion() + 1, effectiveFrom,
                SeasonRulesDocument.SCHEMA_VERSION, json.writeValueAsString(doc), users.getReferenceById(userId)));
        rules.flush();
    }

    /** The regular season's week count (explicit, or derived from the competition format); 0 if unknown. */
    public int weekCount(Season season) {
        return weekCount(season, latest(season));
    }

    /** The latest rules (what applies during setup), or the empty document if none were saved. */
    @Transactional(readOnly = true)
    public SeasonRulesDocument latest(Season season) {
        return rules.findFirstBySeasonIdOrderByVersionDesc(season.getId()).map(this::parse).orElse(SeasonRulesDocument.EMPTY);
    }

    /**
     * The rules in effect in a given week: the latest version that takes effect from that week or
     * earlier. Mid-season changes are saved ahead of time, so the latest version may not apply yet.
     */
    @Transactional(readOnly = true)
    public SeasonRulesDocument inEffect(Season season, int week) {
        return rules.findFirstBySeasonIdAndEffectiveFromWeekLessThanEqualOrderByVersionDesc(season.getId(), week)
                .map(this::parse).orElse(SeasonRulesDocument.EMPTY);
    }

    private boolean playoffsStarted(Season season) {
        return jdbc.sql("select exists (select 1 from stage where season_id = :s and kind = 'PLAYOFFS')")
                .param("s", season.getId()).query(Boolean.class).single();
    }

    /** The season's weeks with their start and end (empty until the calendar is complete). */
    @Transactional(readOnly = true)
    public List<WeekView> weeks(Season season) {
        SeasonCalendar cal = seasonCalendar(season, latest(season));
        return cal == null ? List.of() : weekViews(cal);
    }

    /** The season's off weeks with their dates (YGO-180; empty until the calendar is complete). */
    @Transactional(readOnly = true)
    public List<OffWeekView> offWeeks(Season season) {
        SeasonCalendar cal = seasonCalendar(season, latest(season));
        return cal == null ? List.of() : offWeekViews(cal);
    }

    /**
     * The current week of the season (0 = pre-season, or no calendar yet). In an off week (YGO-180), the week after
     * it: what's done then counts towards that week, as week 0's does towards week 1.
     */
    @Transactional(readOnly = true)
    public int currentWeek(Season season) {
        SeasonCalendar cal = seasonCalendar(season, latest(season));
        return cal == null ? 0 : cal.weekNumberAt(Instant.now());
    }

    /** Whether it's an off week now (YGO-180). */
    @Transactional(readOnly = true)
    public boolean offWeekNow(Season season) {
        SeasonCalendar cal = seasonCalendar(season, latest(season));
        return cal != null && cal.offAt(Instant.now());
    }

    /** The season's calendar with its off weeks, or null until it has a start date and weeks. */
    private SeasonCalendar seasonCalendar(Season season, SeasonRulesDocument doc) {
        int weeks = weekCount(season, doc);
        if (doc.calendar().startDate() == null || weeks == 0) return null;
        return SeasonCalendar.of(boundary(doc, season.getLeague()), doc.calendar().startDate(), weeks, doc.calendar().offWeeks());
    }

    private static List<WeekView> weekViews(SeasonCalendar cal) {
        return cal.weeks().stream().map(w -> new WeekView(w.number(), w.start().toOffsetDateTime(), w.end().toOffsetDateTime())).toList();
    }

    private static List<OffWeekView> offWeekViews(SeasonCalendar cal) {
        return cal.offWeeks().stream().map(w -> new OffWeekView(w.beforeWeek(), w.start().toOffsetDateTime(), w.end().toOffsetDateTime())).toList();
    }

    // ---- Reading ------------------------------------------------------------------------------

    private RulesView view(Season season, boolean canManage) {
        SeasonRules latest = rules.findFirstBySeasonIdOrderByVersionDesc(season.getId()).orElse(null);
        SeasonRulesDocument doc = latest == null ? SeasonRulesDocument.EMPTY : parse(latest);
        League league = season.getLeague();
        WeekBoundary boundary = boundary(doc, league);

        SeasonRulesDocument.CalendarRules cal = doc.calendar();
        int weekCount = weekCount(season, doc);
        boolean derived = cal.weeks().isEmpty() && doc.competition().derivesWeeks();
        SeasonCalendar seasonCalendar = seasonCalendar(season, doc);
        boolean playoffs = playoffsStarted(season);
        boolean lengthFixed = playoffs || season.getStatus() == SeasonStatus.COMPLETE;
        boolean startFixed = lengthFixed || (season.getStatus() != SeasonStatus.SETUP && seasonCalendar != null
                && seasonCalendar.slotAt(Instant.now()) >= 1);
        CalendarView calendar = new CalendarView(cal.startDate(), weekCount == 0 ? null : weekCount, derived,
                boundary.zone().getId(), boundary.startDay(), boundary.startTime().toString(), cal.weekStart() != null, cal.offWeeks(),
                startFixed, lengthFixed);

        int playerCount = (int) players.countBySeasonId(season.getId());
        CompetitionRules comp = doc.competition();
        boolean rr = comp.format() == CompetitionFormat.ROUND_ROBIN && comp.roundRobinCycles() != null;
        CompetitionView competition = new CompetitionView(comp.format(), comp.roundRobinCycles(), playerCount,
                rr ? RoundRobin.rounds(playerCount, comp.roundRobinCycles()) : null,
                rr ? RoundRobin.matchesPerPlayer(playerCount, comp.roundRobinCycles()) : null,
                rr && RoundRobin.hasByes(playerCount), comp.matchBestOf(), comp.bestOf(), comp.playAllGames());

        List<WeekView> weeks = seasonCalendar == null ? List.of() : weekViews(seasonCalendar);
        List<OffWeekView> offWeeks = seasonCalendar == null ? List.of() : offWeekViews(seasonCalendar);
        Integer currentWeek = seasonCalendar == null ? null : seasonCalendar.weekNumberAt(Instant.now());

        List<VersionView> history = jdbc.sql("""
                        select r.version, r.effective_from_week, u.display_name, r.created_at
                        from season_rules r left join app_user u on u.id = r.created_by
                        where r.season_id = :s order by r.version desc
                        """)
                .param("s", season.getId())
                .query((rs, n) -> new VersionView(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getTimestamp(4).toInstant()))
                .list();

        return new RulesView(latest == null ? null : latest.getVersion(), latest == null ? 0 : latest.getEffectiveFromWeek(),
                canManage, season.getStatus() != SeasonStatus.SETUP, calendar,
                new FormatView(doc.format().tcgCutoff(), banListChoice(doc.format().banListRevisionId()), doc.format().masterRule()),
                competition, doc.transactions(), new ResultsView(doc.results().autoConfirmHours(), doc.results().confirmHours(),
                        doc.results().order()), doc.playoffs(), playoffs, weeks, currentWeek, minEffectiveWeek(season, latest, doc), history,
                offWeeks, seasonCalendar != null && seasonCalendar.offAt(Instant.now()));
    }

    /**
     * How many regular-season weeks there are: the calendar's explicit list if it has one, otherwise
     * what the format derives (a round-robin: its rounds for the current player count). 0 if unknown.
     */
    private int weekCount(Season season, SeasonRulesDocument doc) {
        if (!doc.calendar().weeks().isEmpty()) return doc.calendar().weeks().size();
        CompetitionRules comp = doc.competition();
        if (comp.derivesWeeks() && comp.roundRobinCycles() != null) {
            return RoundRobin.rounds((int) players.countBySeasonId(season.getId()), comp.roundRobinCycles());
        }
        return 0;
    }

    private BanListChoice banListChoice(Long revisionId) {
        if (revisionId == null) return null;
        return revisions.findById(revisionId).map(r -> {
            BanList list = r.getBanList();
            BanListRevision newest = revisions.findFirstByBanListIdOrderByRevisionDesc(list.getId()).orElse(r);
            return new BanListChoice(r.getId(), list.getId(), list.getName(), r.getRevision(), list.isOfficial(),
                    newest.getRevision(), newest.getId());
        }).orElse(null);
    }

    /** The season's own (copied) week start once it has begun; until then, the league's current one. */
    private static WeekBoundary boundary(SeasonRulesDocument doc, League league) {
        SeasonRulesDocument.WeekStartSnapshot snap = doc.calendar().weekStart();
        return snap == null ? league.weekBoundary() : new WeekBoundary(ZoneId.of(snap.timeZone()), snap.day(), snap.time());
    }

    private int minEffectiveWeek(Season season, SeasonRules latest, SeasonRulesDocument doc) {
        if (season.getStatus() == SeasonStatus.SETUP) return 0;
        SeasonCalendar cal = seasonCalendar(season, doc);
        int current = cal == null ? 0 : cal.weekNumberAt(Instant.now());
        return Math.max(current, latest == null ? 0 : latest.getEffectiveFromWeek());
    }

    private SeasonRulesDocument parse(SeasonRules row) {
        return json.readValue(row.getRules(), SeasonRulesDocument.class);
    }

    // ---- Validation ---------------------------------------------------------------------------

    private static CompetitionRules competition(RulesUpdate update) {
        Integer cycles = update.roundRobinCycles();
        if (update.competitionFormat() == CompetitionFormat.ROUND_ROBIN) {
            if (cycles != null && (cycles < 1 || cycles > MAX_ROUND_ROBIN_CYCLES)) {
                throw bad("Each pair can meet 1 to " + MAX_ROUND_ROBIN_CYCLES + " times");
            }
        } else if (cycles != null) {
            throw bad("Cycles only apply to a round-robin");
        }
        Integer bestOf = update.matchBestOf();
        if (bestOf != null && (bestOf < 1 || bestOf > 9 || bestOf % 2 == 0)) throw bad("A match is best of 1, 3, 5, 7 or 9");
        return new CompetitionRules(update.competitionFormat(), update.competitionFormat() == null ? null : cycles, bestOf,
                update.playAllGames());
    }

    private static SeasonRulesDocument.CalendarRules calendar(RulesUpdate update, CompetitionRules competition,
                                                              SeasonRulesDocument.CalendarRules current) {
        SeasonRulesDocument.WeekStartSnapshot weekStart = current.weekStart();
        List<Integer> off = update.offWeeks() == null ? current.offWeeks() : update.offWeeks();
        if (off.size() > MAX_OFF_WEEKS) throw bad("A league can have up to " + MAX_OFF_WEEKS + " off weeks");
        Integer weeks = update.regularWeeks();
        if (weeks != null && competition.derivesWeeks()) {
            throw bad("A round-robin's weeks follow from how many times each pair meets; don't set a week count");
        }
        if (weeks != null && (weeks < 1 || weeks > MAX_WEEKS)) throw bad("A league runs 1 to " + MAX_WEEKS + " weeks");
        LocalDate start = update.startDate();
        if (start != null && (start.getYear() < 2000 || start.getYear() > 2100)) throw bad("That start date doesn't look right");
        return weeks == null
                ? new SeasonRulesDocument.CalendarRules(start, List.of(), weekStart, off)
                : SeasonRulesDocument.CalendarRules.of(start, weeks, weekStart, off);
    }

    /** Each off week comes before a week of matches after the first: 2 to the last week (when the count is known). */
    private static void checkOffWeeks(List<Integer> off, int weekCount) {
        for (int w : off) {
            if (w < 2) throw bad("An off week goes between two weeks of matches, so before week 2 at the earliest (move the start date instead)");
            if (weekCount > 0 && w > weekCount) {
                throw bad("There's an off week before week " + w + ", but the league has " + weekCount + " week" + (weekCount == 1 ? "" : "s"));
            }
        }
    }

    /**
     * A calendar change after the draft has started (YGO-180): nothing in the past may change. Off weeks can be added
     * or removed from the current week on (making this week an off week moves its matches to the next one); the start
     * date can move until week 1 begins, but not to a date that would have begun it already; and weeks can come off
     * the end only while untouched: not begun, no result, and no rule change or traded allowance pointing at them.
     */
    private void checkCalendarChange(Season season, SeasonRulesDocument current, SeasonRulesDocument proposed) {
        if (season.getStatus() == SeasonStatus.COMPLETE) throw conflict("The league is over, so its calendar is fixed");
        if (playoffsStarted(season)) throw conflict("The playoffs have started, so the calendar is fixed");
        SeasonCalendar before = seasonCalendar(season, current);
        SeasonCalendar after = seasonCalendar(season, proposed);
        if (after == null) throw bad("Once the draft has started the league needs a start date and at least one week");
        Instant now = Instant.now();
        int currentWeek = 0;
        if (before != null) {
            currentWeek = before.weekNumberAt(now);
            int slot = before.slotAt(now);
            if (!Objects.equals(current.calendar().startDate(), proposed.calendar().startDate())) {
                if (slot >= 1) throw conflict("Week 1 has begun, so the start date is fixed");
                if (after.slotAt(now) >= 1) throw bad("With that start date week 1 would already have begun; pick a later date");
            }
            // Every week before this one stays as it was: an off week or a week of matches, in the same place.
            for (int s = 1; s < slot; s++) {
                Boolean was = s <= before.slots().size() ? before.slots().get(s - 1) : null;
                Boolean is = s <= after.slots().size() ? after.slots().get(s - 1) : null;
                if (!Objects.equals(was, is)) {
                    throw conflict("Weeks that have passed can't change: add or remove off weeks from this week on");
                }
            }
        }
        int from = weekCount(season, current);
        int to = weekCount(season, proposed);
        if (to >= from) return;
        if (currentWeek > to) throw conflict("Week " + Math.min(currentWeek, from) + " has begun, so the league can't end before it");
        Integer reported = jdbc.sql("""
                        select min(m.week) from season_match m join stage st on st.id = m.stage_id and st.kind = 'REGULAR'
                        where m.season_id = :s and m.week > :w and exists (select 1 from match_report r where r.match_id = m.id)""")
                .param("s", season.getId()).param("w", to).query(Integer.class).optional().orElse(null);
        if (reported != null) throw conflict("Week " + reported + " already has a result, so the league can't end before it");
        Integer ruleWeek = jdbc.sql("select max(effective_from_week) from season_rules where season_id = :s").param("s", season.getId())
                .query(Integer.class).optional().orElse(null);
        if (ruleWeek != null && ruleWeek > to) {
            throw conflict("A rule change takes effect from week " + ruleWeek + ", so the league can't end before it");
        }
        Integer traded = jdbc.sql("""
                        select max(a.week) from season_transaction_allowance a join season_transaction t on t.id = a.transaction_id
                        where t.season_id = :s""")
                .param("s", season.getId()).query(Integer.class).optional().orElse(null);
        if (traded != null && traded > to) {
            throw conflict("Week " + traded + "'s claims or trades have been traded, so the league can't end before it");
        }
        Integer deadline = proposed.transactions().tradeDeadlineWeek();
        if (deadline != null && deadline > to) {
            throw bad("The trade deadline is week " + deadline + ", after the league's last week (" + to + "); move it first");
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static Integer perWeek(Integer value, String what) {
        if (value != null && (value < 0 || value > MAX_PER_WEEK)) throw bad(what + " per week: 0 to " + MAX_PER_WEEK + ", or blank for unlimited");
        return value;
    }

    private static SeasonRulesDocument.ResultRules results(RulesUpdate update) {
        Integer hours = update.autoConfirmHours();
        if (hours != null && (hours < 1 || hours > 14 * 24)) throw bad("Results auto-confirm after 1 hour to 14 days");
        var order = update.tiebreakers();
        if (order != null && (order.contains(null) || new java.util.HashSet<>(order).size() != order.size())) {
            throw bad("List each tiebreaker at most once");
        }
        return new SeasonRulesDocument.ResultRules(hours, order);
    }

    private static SeasonRulesDocument.PlayoffRules playoffs(RulesUpdate u) {
        boolean on = Boolean.TRUE.equals(u.playoffsEnabled());
        Integer direct = u.playoffDirectQualifiers();
        Integer playIn = u.playInTeams() == null ? 0 : u.playInTeams();
        if (on && direct == null) throw bad("Set how many teams qualify for the playoffs directly");
        if (direct != null && (direct < 1 || direct > 64)) throw bad("1 to 64 teams can qualify directly");
        if (!List.of(0, 2, 4).contains(playIn)) throw bad("A play-in has 2 teams (one match for one spot) or 4 (two spots), or none");
        if (on && direct + playIn / 2 < 2) throw bad("The playoffs need at least two teams in the bracket");
        for (Integer b : java.util.Arrays.asList(u.playoffBestOf(), u.playInBestOf())) {
            if (b != null && (b < 1 || b > 9 || b % 2 == 0)) throw bad("A match is best of 1, 3, 5, 7 or 9");
        }
        return new SeasonRulesDocument.PlayoffRules(on, direct, playIn == 0 ? null : playIn, u.playoffBestOf(), u.playInBestOf());
    }

    private static Integer deadline(Integer week) {
        if (week != null && (week < 0 || week > MAX_WEEKS)) throw bad("The trade deadline is a week from 0 to " + MAX_WEEKS + ", or blank for none");
        return week;
    }

    /** 1 to the current Master Rule; null is the current one. */
    private static Integer validMasterRule(Integer masterRule) {
        int max = com.ygoleague.duel.api.DuelSpec.Ruleset.CURRENT_MASTER_RULE;
        if (masterRule != null && (masterRule < 1 || masterRule > max)) throw bad("The Master Rule is 1 to " + max);
        return masterRule;
    }

    private static LocalDate validCutoff(LocalDate cutoff) {
        if (cutoff == null) return null;
        if (cutoff.isBefore(EARLIEST_TCG)) throw bad("The TCG started in 2002, so the cutoff can't be earlier");
        if (cutoff.isAfter(LocalDate.now().plusYears(2))) throw bad("That cutoff is too far in the future");
        return cutoff;
    }

    /** The revision must exist and belong to a list the league can see (official, or its own). */
    private Long validBanList(Long revisionId, League league) {
        if (revisionId == null) return null;
        BanListRevision revision = revisions.findById(revisionId)
                .filter(r -> r.getBanList().isVisibleTo(league.getId()))
                .orElseThrow(() -> bad("Unknown ban list"));
        return revision.getId();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
