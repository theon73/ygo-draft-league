package com.ygoleague.season.rules;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.List;

/**
 * A season's rules, as stored (JSON) in one {@code season_rules} version. Spring-free.
 *
 * <p>Design wide, build narrow: the settings catalog in PLANNING.md has a section per group
 * (pool, ownership, draft, transactions, matches, playoffs). Only the sections Phase 2 uses exist
 * so far; the others are added as their features are built, under a new {@link #SCHEMA_VERSION}
 * if the shape of existing sections changes.
 */
public record SeasonRulesDocument(CalendarRules calendar, FormatRules format, CompetitionRules competition, DraftRules draft,
                                  TransactionRules transactions, ResultRules results, PlayoffRules playoffs) {

    /** Shape of the JSON. Bump when an existing section changes shape (new sections don't need it). */
    public static final int SCHEMA_VERSION = 1;

    public SeasonRulesDocument {
        calendar = calendar == null ? CalendarRules.EMPTY : calendar;
        format = format == null ? FormatRules.EMPTY : format;
        competition = competition == null ? CompetitionRules.EMPTY : competition;
        draft = draft == null ? DraftRules.EMPTY : draft;
        transactions = transactions == null ? TransactionRules.EMPTY : transactions;
        results = results == null ? ResultRules.EMPTY : results;
        playoffs = playoffs == null ? PlayoffRules.EMPTY : playoffs;
    }

    public static final SeasonRulesDocument EMPTY = new SeasonRulesDocument(null, null, null, null, null, null, null);

    public SeasonRulesDocument withCalendar(CalendarRules c) { return new SeasonRulesDocument(c, format, competition, draft, transactions, results, playoffs); }

    public SeasonRulesDocument withDraft(DraftRules d) { return new SeasonRulesDocument(calendar, format, competition, d, transactions, results, playoffs); }

    public SeasonRulesDocument withCompetition(CompetitionRules c) { return new SeasonRulesDocument(calendar, format, c, draft, transactions, results, playoffs); }

    /**
     * When the season's weeks fall.
     *
     * @param startDate week 1 begins at the league's first week start on or after this date
     * @param weeks     the season's weeks in order. A list rather than a count so off weeks (Phase 4)
     *                  can sit between regular ones without changing the shape. Empty when the
     *                  competition format derives the weeks (a round-robin: from the player count,
     *                  until the season begins and the list is written out).
     * @param weekStart the league's week start, copied in when the season begins so later league
     *                  changes don't move a running season's weeks; null until then (the league's
     *                  current setting applies)
     * @param offWeeks  YGO-180: off weeks (no matches, e.g. holidays), each given as the week it comes just
     *                  before (2 to the last week; listed twice for two off weeks in a row), in order. Kept
     *                  apart from {@code weeks} so week numbers keep counting rounds of matches, and so they
     *                  can be planned while a round-robin's weeks are still derived. Missing (rules from
     *                  before) reads as none.
     */
    public record CalendarRules(LocalDate startDate, List<WeekPlan> weeks, WeekStartSnapshot weekStart, List<Integer> offWeeks) {
        public static final CalendarRules EMPTY = new CalendarRules(null, List.of(), null, List.of());

        public CalendarRules {
            weeks = weeks == null ? List.of() : List.copyOf(weeks);
            offWeeks = offWeeks == null ? List.of() : offWeeks.stream().filter(java.util.Objects::nonNull).sorted().toList();
        }

        public static CalendarRules of(LocalDate startDate, int regularWeeks, WeekStartSnapshot weekStart, List<Integer> offWeeks) {
            return new CalendarRules(startDate, Collections.nCopies(regularWeeks, new WeekPlan(WeekKind.REGULAR)), weekStart, offWeeks);
        }

        public CalendarRules withOffWeeks(List<Integer> off) {
            return new CalendarRules(startDate, weeks, weekStart, off);
        }

        public int regularWeeks() {
            return (int) weeks.stream().filter(w -> w.kind() == WeekKind.REGULAR).count();
        }

        /** Both a start date and at least one week: the calendar can be laid out. */
        public boolean isComplete() {
            return startDate != null && !weeks.isEmpty();
        }
    }

    public record WeekPlan(WeekKind kind) {}

    /** Every entry of {@code weeks} is a week of matches; off weeks are listed apart ({@code offWeeks}, YGO-180). */
    public enum WeekKind { REGULAR }

    public record WeekStartSnapshot(String timeZone, DayOfWeek day, LocalTime time) {}

    /**
     * The format the season is played in.
     *
     * @param tcgCutoff         cards released in the TCG on or before this date make up the dated pool
     * @param banListRevisionId the exact ban list revision in force (a list's later revisions don't
     *                          change it); null for no ban list
     * @param masterRule        YGO-192: the Master Rule the league's matches are played under on the site, 1 to 5;
     *                          missing (rules from before) reads as the current one
     */
    public record FormatRules(LocalDate tcgCutoff, Long banListRevisionId, Integer masterRule) {
        public static final FormatRules EMPTY = new FormatRules(null, null, null);

        public FormatRules {
            masterRule = masterRule == null ? com.ygoleague.duel.api.DuelSpec.Ruleset.CURRENT_MASTER_RULE : masterRule;
        }
    }

    /**
     * How the regular season's matches are scheduled.
     *
     * @param format           null until chosen
     * @param roundRobinCycles round-robin only: how many times each pair of players meets
     *                         (1 = single round-robin, 2 = double)
     * @param matchBestOf      games per regular-season match (1, 3, 5, …); null = the default,
     *                         {@link #DEFAULT_BEST_OF} (also how seasons from before YGO-25 read).
     *                         Unlike the format, it can change mid-season from a given week.
     * @param playAllGames     YGO-175: regular-season matches play every game (all 3 of a best of 3, so 3-0 counts)
     *                         instead of stopping at a majority; game difference counts them all. Missing (rules
     *                         from before) reads as false. Changes mid-season like {@code matchBestOf}.
     */
    public record CompetitionRules(CompetitionFormat format, Integer roundRobinCycles, Integer matchBestOf, Boolean playAllGames) {
        public static final int DEFAULT_BEST_OF = 3;
        public static final CompetitionRules EMPTY = new CompetitionRules(null, null, null, false);

        public CompetitionRules {
            playAllGames = Boolean.TRUE.equals(playAllGames);
        }

        public int bestOf() {
            return matchBestOf == null ? DEFAULT_BEST_OF : matchBestOf;
        }

        /** The format and cycles, which fix the schedule; best-of isn't part of it. */
        public boolean sameFormat(CompetitionRules other) {
            return java.util.Objects.equals(format, other.format) && java.util.Objects.equals(roundRobinCycles, other.roundRobinCycles);
        }

        /** The weeks come from the format (and player count) rather than an explicit week count. */
        public boolean derivesWeeks() {
            return format == CompetitionFormat.ROUND_ROBIN;
        }
    }

    /**
     * Only round-robin so far. Swiss, weekly head-to-head and ladder come later (§0 scope
     * decisions); they'll use an explicit week count in the calendar.
     */
    public enum CompetitionFormat { ROUND_ROBIN }

    /**
     * How the draft runs. Only snake drafts so far (auction and pack drafts later, §0).
     *
     * @param order              snake (direction alternates each round) or linear (seat order every round)
     * @param rounds             contiguous blocks of rounds from round 1, each with its picks per turn
     *                           (e.g. rounds 1-10 one pick, 11-25 two picks)
     * @param scheduledStart     when the draft is planned to start; informational (a commissioner starts it)
     * @param forbiddenDraftable whether cards Forbidden on the season's ban list can be drafted; off by
     *                           default, since in exclusive ownership they'd be a wasted pick
     * @param pickTimer          the pick timer, or null for none
     */
    public record DraftRules(DraftType type, DraftOrder order, List<RoundBlock> rounds, java.time.Instant scheduledStart,
                             boolean forbiddenDraftable, PickTimer pickTimer) {
        public static final DraftRules EMPTY = new DraftRules(DraftType.SNAKE, DraftOrder.SNAKE, List.of(), null, false, null);

        public DraftRules {
            type = type == null ? DraftType.SNAKE : type;
            order = order == null ? DraftOrder.SNAKE : order;
            rounds = rounds == null ? List.of() : List.copyOf(rounds);
        }

        public int roundCount() {
            return rounds.isEmpty() ? 0 : rounds.getLast().toRound();
        }

        /** Picks each player makes over the whole draft. */
        public int picksPerPlayer() {
            return rounds.stream().mapToInt(r -> (r.toRound() - r.fromRound() + 1) * r.picksPerTurn()).sum();
        }
    }

    /**
     * The pick timer (YGO-18); null in {@link DraftRules} means no timer. Each pick gets the full
     * time, counted from when it comes on the clock.
     *
     * @param seconds   time per pick
     * @param onExpiry  what happens when it runs out
     * @param pauseFrom optional overnight pause in the league's time zone, e.g. 23:00 to 08:00 (may
     *                  wrap midnight; both or neither): the clock doesn't run inside it
     */
    public record PickTimer(int seconds, TimerExpiry onExpiry, java.time.LocalTime pauseFrom, java.time.LocalTime pauseTo) {
        public PickTimer {
            onExpiry = onExpiry == null ? TimerExpiry.WAIT : onExpiry;
        }
    }

    /**
     * WAIT: the pick stays open (shown as overdue). SKIP: the draft moves on and the player makes the
     * pick up later. AUTO_PICK: the first available card in the player's queue, or a skip if none.
     */
    public enum TimerExpiry { WAIT, SKIP, AUTO_PICK }

    public enum DraftType { SNAKE }

    public enum DraftOrder { SNAKE, LINEAR }

    public record RoundBlock(int fromRound, int toRound, int picksPerTurn) {}

    /**
     * Trades and free agency (YGO-23). Limits count per league week, and week 0 (between the draft
     * and week 1) shares week 1's allowance: capacity resets when each week of matches ends.
     *
     * @param freeAgencyPerWeek    free-agent claims (each a pick-up with its matching drop) a player may
     *                             make per week; null = unlimited, 0 = none
     * @param tradesPerWeek        trades a player may make per week (each counts for both sides); null = unlimited
     * @param tradeDeadlineWeek    the last week trades can be made in; null = no deadline
     * @param commissionerApproval accepted trades wait for a commissioner's approval before they execute
     */
    public record TransactionRules(Integer freeAgencyPerWeek, Integer tradesPerWeek, Integer tradeDeadlineWeek,
                                   Boolean commissionerApproval) {
        public static final TransactionRules EMPTY = new TransactionRules(null, null, null, false);

        /** Rules saved before a field existed read it as missing (null): approval is then off. */
        public TransactionRules {
            commissionerApproval = Boolean.TRUE.equals(commissionerApproval);
        }
    }

    /**
     * Match results and standings (YGO-26). Unset fields (and seasons from before) read as the defaults.
     *
     * @param autoConfirmHours a reported result the opponent hasn't answered becomes final after this
     *                         many hours; null = {@link #DEFAULT_AUTO_CONFIRM_HOURS}
     * @param tiebreakers      after wins, in order; null or empty = {@link com.ygoleague.competition.Standings#DEFAULT_TIEBREAKERS}
     */
    public record ResultRules(Integer autoConfirmHours, List<com.ygoleague.competition.Standings.Tiebreaker> tiebreakers) {
        public static final int DEFAULT_AUTO_CONFIRM_HOURS = 48;
        public static final ResultRules EMPTY = new ResultRules(null, null);

        public ResultRules {
            tiebreakers = tiebreakers == null || tiebreakers.isEmpty() ? null : List.copyOf(tiebreakers);
        }

        public int confirmHours() {
            return autoConfirmHours == null ? DEFAULT_AUTO_CONFIRM_HOURS : autoConfirmHours;
        }

        public List<com.ygoleague.competition.Standings.Tiebreaker> order() {
            return tiebreakers == null ? com.ygoleague.competition.Standings.DEFAULT_TIEBREAKERS : tiebreakers;
        }
    }

    /**
     * Playoffs (YGO-27). Off unless set (also how seasons from before read): the regular season's
     * standings then decide the champion.
     *
     * @param enabled          there are playoffs
     * @param directQualifiers the top N in the standings go straight into the bracket
     * @param playInTeams      the next 0, 2 or 4 play in: 2 = one match for one spot; 4 = NBA style,
     *                         two spots (see {@code competition.Bracket})
     * @param bestOf           playoff matches; null = the regular season's
     * @param playInBestOf     play-in matches; null = the playoffs'
     */
    public record PlayoffRules(Boolean enabled, Integer directQualifiers, Integer playInTeams, Integer bestOf, Integer playInBestOf) {
        public static final PlayoffRules EMPTY = new PlayoffRules(false, null, null, null, null);

        public PlayoffRules {
            enabled = Boolean.TRUE.equals(enabled);
        }

        public boolean on() {
            return Boolean.TRUE.equals(enabled) && directQualifiers != null;
        }

        public int playIn() {
            return playInTeams == null ? 0 : playInTeams;
        }

        /** Best-of for playoff matches, given the regular season's. */
        public int playoffBestOf(int regular) {
            return bestOf == null ? regular : bestOf;
        }

        public int playInBestOf(int regular) {
            return playInBestOf == null ? playoffBestOf(regular) : playInBestOf;
        }
    }
}
