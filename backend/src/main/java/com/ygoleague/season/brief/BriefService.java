package com.ygoleague.season.brief;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonAccess;
import com.ygoleague.season.pool.PoolService;
import com.ygoleague.season.pool.PoolService.PoolCardView;
import com.ygoleague.season.roster.RosterService;
import com.ygoleague.season.roster.RosterService.Group;
import com.ygoleague.season.roster.RosterService.Roster;
import com.ygoleague.season.roster.RosterService.RosterCard;
import com.ygoleague.season.roster.RosterService.Rosters;
import com.ygoleague.season.rules.SeasonRulesService;
import com.ygoleague.season.rules.SeasonRulesService.RulesView;
import com.ygoleague.season.schedule.ScheduleService;
import com.ygoleague.season.schedule.ScheduleService.MatchView;
import com.ygoleague.season.schedule.ScheduleService.ScheduleView;
import com.ygoleague.season.schedule.ScheduleService.WeekView;
import com.ygoleague.season.schedule.StandingsService;
import com.ygoleague.season.schedule.StandingsService.StandingsView;
import com.ygoleague.season.transaction.FreeAgencyService;
import com.ygoleague.season.transaction.TransactionFeed;
import com.ygoleague.season.transaction.WeeklyLimits;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Files for AI tools outside the app (YGO-173): a member downloads them and adds them to a Claude project (or any
 * assistant) to plan drafts, free agency and matches. Everything comes from the views the app's own pages use, so a
 * member gets exactly what they can see in the app: every roster, the schedule and results, the rules and the pool;
 * never anyone's draft queue, trade offers or decks.
 *
 * <ul>
 *   <li>{@link #brief}: Markdown. The rules, your match this week, the standings, the schedule with results and game
 *       notes, and every roster by card name.
 *   <li>{@link #poolCsv}: every card in the pool, one row each, with its text, copy limit, flags and holder. It's the
 *       free-agent list and the card text for the rosters in one file, searchable by the assistant (too big to paste).
 *   <li>{@link #ydk}: a player's roster as a Dueling Nexus deck file, one line per copy held.
 * </ul>
 */
@Service
public class BriefService {

    /** A file to download: its name, media type and content. */
    public record Download(String filename, String contentType, String content) {}

    /** Bumped when a file's shape changes (columns, sections), so an assistant reading an old file can tell. */
    static final int FORMAT = 2;   // 2 (YGO-179): the pool file's `shared` column, shared cards in the brief and .ydk

    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;

    private final SeasonAccess access;
    private final SeasonRulesService rules;
    private final RosterService rosters;
    private final ScheduleService schedule;
    private final StandingsService standings;
    private final PoolService pool;
    private final FreeAgencyService freeAgency;
    private final WeeklyLimits limits;
    private final JdbcClient jdbc;

    public BriefService(SeasonAccess access, SeasonRulesService rules, RosterService rosters, ScheduleService schedule,
                        StandingsService standings, PoolService pool, FreeAgencyService freeAgency, WeeklyLimits limits,
                        JdbcClient jdbc) {
        this.access = access;
        this.rules = rules;
        this.rosters = rosters;
        this.schedule = schedule;
        this.standings = standings;
        this.pool = pool;
        this.freeAgency = freeAgency;
        this.limits = limits;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Download brief(String leagueId, String seasonId, CurrentUser caller) {
        SeasonAccess.SeasonRef ref = access.member(leagueId, seasonId, caller);
        Season season = ref.season();
        String league = season.getLeague().getName();
        RulesView rulesView = rules.get(leagueId, seasonId, caller);
        Rosters all = rosters.rosters(leagueId, seasonId, caller);
        ScheduleView sched = schedule.view(leagueId, seasonId, caller);
        StandingsView table = sched.generated() ? standings.standings(leagueId, seasonId, caller) : null;
        String me = ref.me().getDisplayName();
        boolean iPlay = all.players().stream().anyMatch(Roster::you);

        StringBuilder md = new StringBuilder();
        md.append("# ").append(league).append(": league brief\n\n");
        md.append("- Generated: ").append(Instant.now().truncatedTo(ChronoUnit.SECONDS)).append(" (UTC), as ").append(me)
                .append(" sees the league. Download it again for the latest.\n");
        md.append("- Brief format: ").append(FORMAT).append("\n");
        md.append("- League time zone: ").append(season.getLeague().getTimeZone()).append(". Dates are YYYY-MM-DD.\n\n");
        md.append("""
                For an AI assistant reading this: every player drafts cards from a shared pool and builds decks from the
                cards they hold. Each card has one holder, who may play it up to its copy limit (`max_copies`), except
                shared cards (`shared` = yes), which nobody holds and everyone may play. The
                other file, `%s` (download both together), lists every card in the pool by passcode with its text,
                release date, copy limit, the league's flags and who holds it (`free_agent` = yes: anyone can claim it).
                Search it for card text, free agents and opponents' cards; this file has the rosters by name only.
                "You" below is %s.

                """.formatted(poolFilename(league), me));

        rules(md, season, rulesView);
        if (iPlay && sched.generated()) thisWeek(md, sched, season, ref.me().getId(), rulesView);
        if (table != null && !table.rows().isEmpty()) standings(md, table);
        if (sched.generated()) schedule(md, sched);
        long sharedCount = jdbc.sql("select count(*) from pool_card where season_id = :s and removed_in_week is null and shared")
                .param("s", season.getId()).query(Long.class).single();
        rosters(md, all, sharedCount);
        transactions(md, freeAgency.transactions(leagueId, seasonId, caller), java.time.ZoneId.of(season.getLeague().getTimeZone()));
        return new Download(slug(league) + "-brief.md", "text/markdown; charset=utf-8", md.toString());
    }

    @Transactional(readOnly = true)
    public Download poolCsv(String leagueId, String seasonId, CurrentUser caller) {
        Season season = access.member(leagueId, seasonId, caller).season();
        Long rev = pool.banListRevision(season);
        StringBuilder csv = new StringBuilder();
        csv.append("passcode,name,card_type,attribute,type,level_rank_link,atk,def,archetype,tcg_release,added_by_league,max_copies,ban_list,"
                + "soft_banned,must_own,shared,held_by,free_agent,text\n");
        // The pool list's own select, with the card text and "free agent" (the Free agents page's rule) after its columns.
        String select = PoolService.CARD_SELECT.replace(" as owned_by\n",
                " as owned_by, c.description, (" + pool.availableCondition(season) + ") as free_agent\n");
        if (select.equals(PoolService.CARD_SELECT)) throw new IllegalStateException("CARD_SELECT changed shape");
        jdbc.sql(select + " where p.season_id = :s and p.removed_in_week is null order by c.name")
                .param("rev", rev, java.sql.Types.BIGINT).param("s", season.getId())
                .query((rs, n) -> {
                    PoolCardView c = PoolService.cardRow(rs);
                    Integer lvl = c.level() != null ? c.level() : c.rank() != null ? c.rank() : c.linkRating();
                    row(csv, c.passcode(), c.name(), c.cardType(), c.attribute(), c.race(), lvl, c.atk(), c.def(), c.archetype(), c.tcgDate(),
                            "EXCEPTION".equals(c.source()) ? "yes" : "", playable(c),
                            c.banStatus() == null ? "" : c.banStatus(), c.softBanned() ? "yes" : "", c.requiresOwnership() ? "yes" : "", c.shared() ? "yes" : "",
                            c.ownedBy(), rs.getBoolean("free_agent") ? "yes" : "", rs.getString("description"));
                    return null;
                }).list();
        return new Download(poolFilename(season.getLeague().getName()), "text/csv; charset=utf-8", csv.toString());
    }

    /**
     * One player's roster as a .ydk (Dueling Nexus imports it): every card they may play, at the copies they may play
     * (YGO-179): their held cards, then the shared cards under a {@code #shared cards} comment, Main Deck then Extra
     * Deck. Cards they can't play (soft-banned, Forbidden, a 0 limit, removed from the pool) are left out.
     */
    @Transactional(readOnly = true)
    public Download ydk(String leagueId, String seasonId, String memberId, CurrentUser caller) {
        Season season = access.member(leagueId, seasonId, caller).season();
        Rosters all = rosters.rosters(leagueId, seasonId, caller);
        Roster r = all.players().stream().filter(p -> p.memberId().equals(memberId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such player in this league"));
        List<SharedCard> shared = sharedCards(season);
        StringBuilder out = new StringBuilder("#created by YGO Draft Duel: ").append(r.displayName())
                .append("'s roster, every card at the copies they may play").append(shared.isEmpty() ? "" : ", then the shared cards").append("\n");
        for (boolean extra : new boolean[] {false, true}) {
            out.append(extra ? "#extra\n" : "#main\n");
            for (RosterCard c : r.cards()) if ((c.group() == Group.EXTRA) == extra) copies(out, c.card());
            if (shared.stream().anyMatch(c -> (c.group() == Group.EXTRA) == extra)) {
                out.append("#shared cards\n");
                for (SharedCard c : shared) if ((c.group() == Group.EXTRA) == extra) copies(out, c.card());
            }
        }
        out.append("!side\n");
        return new Download(slug(season.getLeague().getName()) + "-" + slug(r.displayName()) + ".ydk", "text/plain; charset=utf-8", out.toString());
    }

    private record SharedCard(PoolCardView card, Group group) {}

    /** The season's shared cards (YGO-174), with their Main/Extra group; nobody holds them. */
    private List<SharedCard> sharedCards(Season season) {
        String select = PoolService.CARD_SELECT.replace(" as owned_by\n", " as owned_by, " + RosterService.GROUP_SQL + " as card_group\n");
        if (select.equals(PoolService.CARD_SELECT)) throw new IllegalStateException("CARD_SELECT changed shape");
        return jdbc.sql(select + " where p.season_id = :s and p.removed_in_week is null and p.shared order by lower(c.name), c.id")
                .param("rev", pool.banListRevision(season), java.sql.Types.BIGINT).param("s", season.getId())
                .query((rs, n) -> new SharedCard(PoolService.cardRow(rs), Group.valueOf(rs.getString("card_group"))))
                .list();
    }

    // ---- sections ----------------------------------------------------------------------------------

    private void rules(StringBuilder md, Season season, RulesView r) {
        md.append("## Rules\n\n");
        md.append("- Status: ").append(switch (season.getStatus()) {
            case SETUP -> "setting up (the draft hasn't started)";
            case DRAFTING -> "drafting";
            case ACTIVE -> "in play";
            default -> season.getStatus().name().toLowerCase(Locale.ROOT);
        });
        if (r.currentWeek() != null && r.currentWeek() > 0) {
            md.append(r.offWeekNow() ? ", an off week before week " : ", week ").append(r.currentWeek());
        }
        md.append("\n");
        if (!r.offWeeks().isEmpty()) {
            md.append("- Off weeks (no matches; claims and trades made in one count towards the week after it): ")
                    .append(String.join("; ", r.offWeeks().stream().map(o -> DAY.format(o.start()) + " to " + DAY.format(o.end().minusSeconds(1))
                            + ", before week " + o.beforeWeek()).toList())).append("\n");
        }
        if (r.format().tcgCutoff() != null) {
            md.append("- Card pool: TCG cards released on or before ").append(r.format().tcgCutoff())
                    .append(" (`tcg_release`), plus any the league added (`added_by_league` = yes)\n");
        }
        if (r.format().banList() != null) {
            md.append("- Ban list: ").append(r.format().banList().name()).append(". Copy limits follow it (Forbidden 0, Limited 1, ")
                    .append("Semi-Limited 2, otherwise 3) unless the league set its own for a card. `max_copies` has the limit that applies.\n");
        } else {
            md.append("- Ban list: **none**. This league hasn't chosen one, so no card is Forbidden, Limited or Semi-Limited: every card ")
                    .append("may be played 3 times unless the league set its own limit or soft-banned it. `max_copies` has the limit that applies.\n");
        }
        md.append("- Soft-banned cards can't be drafted or played (`max_copies` 0). \"Must own\" cards can only be played by whoever holds them.\n");
        md.append("- Shared cards (`shared` = yes) are never drafted or claimed: every player may play them, up to `max_copies`.\n");
        md.append(r.competition().playAllGames() ? "- Matches: " + r.competition().bestOf() + " games, all played (2-1 and 3-0 are different results; game difference counts every game)" : "- Matches: best of " + r.competition().bestOf())
                .append(r.competition().format() == null ? "" : ", round-robin").append("\n");
        var t = r.transactions();
        if (t != null) {
            if (t.freeAgencyPerWeek() != null) md.append("- Free agency: up to ").append(t.freeAgencyPerWeek()).append(" claims a week; each claim drops a card\n");
            if (t.tradesPerWeek() != null) md.append("- Trades: up to ").append(t.tradesPerWeek()).append(" a week\n");
            if (t.tradeDeadlineWeek() != null) md.append("- Trade deadline: week ").append(t.tradeDeadlineWeek()).append("\n");
            if (t.freeAgencyPerWeek() != null || t.tradesPerWeek() != null) {
                md.append("- Week 0 (between the draft and week 1) shares week 1's allowance: a claim or trade made then counts as week 1's\n");
            }
        }
        if (r.results() != null && r.results().tiebreakers() != null) {
            md.append("- Standings tiebreakers: ").append(String.join(", ", r.results().tiebreakers().stream()
                    .map(x -> x.name().toLowerCase(Locale.ROOT).replace('_', ' ')).toList())).append("\n");
        }
        md.append("\n");
    }

    private void thisWeek(StringBuilder md, ScheduleView s, Season season, long myMemberId, RulesView rulesView) {
        md.append("## Your week\n\n");
        // Before week 1 there's no "this week" (the schedule marks week 1 current then, as "first up").
        WeekView week = s.currentWeek() == 0 ? null : s.weeks().stream().filter(WeekView::current).findFirst().orElse(null);
        MatchView mine = week == null ? null : week.matches().stream().filter(MatchView::mine).findFirst().orElse(null);
        if (s.currentWeek() == 0) md.append("The league is before week 1.\n");
        else if (s.offWeekNow()) {
            // An off week (YGO-180): no matches; the week after it is "current" (as week 1 is in week 0), not this week's.
            Instant now = Instant.now();
            s.offWeeks().stream().filter(o -> !o.start().toInstant().isAfter(now) && o.end().toInstant().isAfter(now)).findFirst()
                    .ifPresent(o -> md.append("It's an off week (").append(DAY.format(o.start())).append(" to ").append(DAY.format(o.end().minusSeconds(1)))
                            .append("): no matches. Week ").append(s.currentWeek()).append(" comes next.\n"));
            week = null;
            mine = null;
        }
        else if (week == null) md.append("The regular season is over.\n");
        else if (mine == null) md.append("Week ").append(week.week()).append(": no match for you.\n");
        else if (mine.b() == null) md.append("Week ").append(week.week()).append(": a bye.\n");
        else md.append("This week's match, week ").append(week.week()).append(" (").append(dates(week)).append(", ").append(length(week))
                .append("): against **").append(name(opponent(mine))).append("**")
                .append(mine.result() == null ? ", not played yet.\n" : ", already played: " + result(mine) + ".\n");

        // The next match still to play, when this week's is done (or there's none this week): results can come in early.
        if (mine == null || mine.b() == null || mine.result() != null) {
            s.weeks().stream().filter(w -> w.week() >= Math.max(s.currentWeek(), 1))
                    .flatMap(w -> w.matches().stream().filter(m -> m.mine() && m.b() != null && m.result() == null).map(m -> java.util.Map.entry(w, m)))
                    .findFirst()
                    .ifPresent(e -> md.append("Your next match to play: week ").append(e.getKey().week()).append(" (").append(dates(e.getKey()))
                            .append("), against **").append(name(opponent(e.getValue()))).append("**.\n"));
        }
        if (mine != null && mine.b() != null) {
            var opponent = opponent(mine);
            List<String> others = new ArrayList<>();
            for (WeekView w : s.weeks()) {
                for (MatchView m : w.matches()) {
                    if (!m.mine() || m.b() == null || m == mine || m.result() == null) continue;
                    if (opponent(m).memberId().equals(opponent.memberId())) others.add("week " + w.week() + ", " + result(m));
                }
            }
            if (!others.isEmpty()) md.append("Your other results against ").append(opponent.name()).append(" this season: ").append(String.join("; ", others)).append(".\n");
        }

        // What you can still do this week.
        Long player = jdbc.sql("select id from season_player where season_id = :s and league_member_id = :m")
                .param("s", season.getId()).param("m", myMemberId).query(Long.class).optional().orElse(null);
        if (player != null && season.getStatus() == com.ygoleague.season.SeasonStatus.ACTIVE) {
            int allowanceWeek = limits.currentAllowanceWeek(season);
            md.append("Moves left this week: ").append(left(limits.allowance(season, player, WeeklyLimits.Kind.FREE_AGENCY, allowanceWeek), "free-agency claim"))
                    .append(", ").append(left(limits.allowance(season, player, WeeklyLimits.Kind.TRADE, allowanceWeek), "trade")).append(".\n");
        }
        md.append("\n");
    }

    private static String left(WeeklyLimits.Allowance a, String what) {
        if (a.unlimited()) return "unlimited " + what + "s";
        int limit = a.base() + a.received() - a.given();
        return a.left() + " of " + limit + " " + what + (limit == 1 ? "" : "s") + " (" + a.used() + " used)";
    }

    private static String length(WeekView w) {
        return w.playAllGames() ? w.bestOf() + " games, all played" : "best of " + w.bestOf();
    }

    private static ScheduleService.PlayerRef opponent(MatchView m) {
        return m.a().you() ? m.b() : m.a();
    }

    private static String dates(WeekView w) {
        // The week's last day: its end is the next week's start.
        return DAY.format(w.start()) + " to " + DAY.format(w.end().minusSeconds(1));
    }

    private void standings(StringBuilder md, StandingsView t) {
        md.append("## Standings\n\n| # | Player | W | L |").append(t.showDraws() ? " D |" : "").append(" Games | Diff |\n");
        md.append("|---|---|---|---|").append(t.showDraws() ? "---|" : "").append("---|---|\n");
        for (var r : t.rows()) {
            md.append("| ").append(r.rank()).append(" | ").append(r.name()).append(r.teamName() == null ? "" : " (" + r.teamName() + ")")
                    .append(r.you() ? " (you)" : "").append(" | ").append(r.wins()).append(" | ").append(r.losses()).append(" |")
                    .append(t.showDraws() ? " " + r.draws() + " |" : "").append(" ").append(r.gamesWon()).append("-").append(r.gamesLost())
                    .append(" | ").append(r.gameDiff()).append(" |\n");
        }
        md.append("\n");
    }

    private void schedule(StringBuilder md, ScheduleView s) {
        md.append("## Schedule and results\n\n");
        for (WeekView w : s.weeks()) {
            for (var o : s.offWeeks()) {
                if (o.beforeWeek() != w.week()) continue;
                md.append("**Off week** (").append(DAY.format(o.start())).append(" to ").append(DAY.format(o.end().minusSeconds(1)))
                        .append(", no matches)").append(s.offWeekNow() && o.start().toInstant().isBefore(Instant.now())
                                && o.end().toInstant().isAfter(Instant.now()) ? ", this week" : "").append("\n\n");
            }
            md.append("**Week ").append(w.week()).append("** (").append(dates(w))
                    .append(", ").append(length(w)).append(")").append(w.current() && s.currentWeek() > 0 ? ", this week" : "").append("\n");
            for (MatchView m : w.matches()) {
                md.append("- ");
                if (m.b() == null) md.append(name(m.a())).append(": bye");
                else md.append(name(m.a())).append(" vs ").append(name(m.b()))
                        .append(m.result() != null ? ": " + result(m) : m.overdue() ? ": no result yet" : "");
                md.append("\n");
                if (m.result() != null) {
                    for (var g : m.result().games()) {
                        if (g.note() != null && !g.note().isBlank()) md.append("  - Game ").append(g.game()).append(": ").append(g.note().strip()).append("\n");
                    }
                }
            }
            md.append("\n");
        }
    }

    private void rosters(StringBuilder md, Rosters all, long sharedCount) {
        md.append("## Rosters\n\nCard names only; their text is in the pool file.\n\n");
        if (all.players().isEmpty()) md.append("No players yet.\n\n");
        for (Roster r : all.players()) {
            md.append("### ").append(r.displayName()).append(r.teamName() == null ? "" : " (" + r.teamName() + ")").append(r.you() ? ", you" : "")
                    .append("\n\n");
            if (r.cards().isEmpty()) {
                md.append("No cards yet.\n\n");
                continue;
            }
            for (Group g : Group.values()) {
                List<String> names = r.cards().stream().filter(c -> c.group() == g)
                        .map(c -> c.card().name() + (c.quantity() > 1 ? " ×" + c.quantity() : "")).toList();
                if (names.isEmpty()) continue;
                md.append("- ").append(switch (g) {
                    case MONSTER -> "Main Deck monsters";
                    case EXTRA -> "Extra Deck";
                    case SPELL -> "Spells";
                    case TRAP -> "Traps";
                }).append(" (").append(names.size()).append("): ").append(String.join(", ", names)).append("\n");
            }
            md.append("\n");
        }
        md.append("Free agents: ").append(all.freeAgents()).append(" cards (`free_agent` = yes in the pool file).\n");
        if (sharedCount > 0) md.append("Shared cards: ").append(sharedCount).append(", every player may play them (`shared` = yes in the pool file).\n");
    }

    private void transactions(StringBuilder md, List<TransactionFeed.TransactionView> feed, java.time.ZoneId zone) {
        md.append("\n## Transactions\n\nEvery free-agency claim and trade this season, newest first.\n\n");
        if (feed.isEmpty()) {
            md.append("None yet.\n");
            return;
        }
        for (var t : feed) {
            md.append("- Week ").append(t.week()).append(", ").append(t.at().atZone(zone).toLocalDate()).append(": ");
            if ("FREE_AGENCY".equals(t.kind())) {
                md.append(t.player()).append(" claimed ").append(names(t.added()));
                if (!t.dropped().isEmpty()) md.append(", dropping ").append(names(t.dropped()));
            } else {
                md.append(t.player()).append(" and ").append(t.counterparty()).append(" traded: ").append(t.player()).append(" got ")
                        .append(t.added().isEmpty() ? "no cards" : names(t.added())).append("; ").append(t.counterparty()).append(" got ")
                        .append(t.dropped().isEmpty() ? "no cards" : names(t.dropped()));
                for (var a : t.allowances()) {
                    md.append("; ").append(a.to()).append(" got ").append(a.quantity()).append(" of ").append(a.from()).append("'s week ")
                            .append(a.week()).append(" ").append("TRADE".equals(a.kind()) ? "trade" : "claim").append(a.quantity() == 1 ? "" : "s");
                }
            }
            if (t.onBehalfBy() != null) md.append(" (by commissioner ").append(t.onBehalfBy()).append(")");
            md.append("\n");
        }
    }

    private static String names(List<TransactionFeed.CardRef> cards) {
        return String.join(", ", cards.stream().map(TransactionFeed.CardRef::name).toList());
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static String name(ScheduleService.PlayerRef p) {
        return p.name() + (p.you() ? " (you)" : "");
    }

    /** "2-1 to Alice", "a draw, 1-1", "Bob forfeited"; "(waiting for confirmation)" until it's final. */
    private static String result(MatchView m) {
        var r = m.result();
        String text;
        if (r.forfeit() != null) {
            text = switch (r.forfeit()) {
                case "A" -> m.a().name() + " forfeited";
                case "B" -> m.b().name() + " forfeited";
                default -> "both forfeited";
            };
        } else if (r.gamesA() == r.gamesB()) {
            text = "a draw, " + r.gamesA() + "-" + r.gamesB();
        } else {
            boolean aWon = r.gamesA() > r.gamesB();
            text = Math.max(r.gamesA(), r.gamesB()) + "-" + Math.min(r.gamesA(), r.gamesB()) + " to " + (aWon ? m.a() : m.b()).name();
        }
        return "CONFIRMED".equals(r.status()) ? text : text + " (" + ("DISPUTED".equals(r.status()) ? "disputed" : "waiting for confirmation") + ")";
    }

    /** One line per copy the card may be played. */
    private static void copies(StringBuilder out, PoolCardView c) {
        for (int i = 0; i < playable(c); i++) out.append(c.passcode()).append("\n");
    }

    /** Copies a player may play of a pool card they may use: 0 when it's soft-banned or out of the pool, else its limit. */
    static int playable(PoolCardView c) {
        return c.softBanned() || c.removedInWeek() != null ? 0 : c.effectiveMax();
    }

    private static void row(StringBuilder csv, Object... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) csv.append(',');
            csv.append(csvField(fields[i]));
        }
        csv.append('\n');
    }

    static String csvField(Object value) {
        if (value == null) return "";
        String s = value.toString();
        if (s.isEmpty()) return "";
        if (s.chars().anyMatch(ch -> ch == ',' || ch == '"' || ch == '\n' || ch == '\r')) return '"' + s.replace("\"", "\"\"") + '"';
        return s;
    }

    static String poolFilename(String league) {
        return slug(league) + "-pool.csv";
    }

    /** A file-name-safe form of a name: "Bob's Edison League" becomes "bobs-edison-league". */
    static String slug(String name) {
        String s = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace("'", "").replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return s.isEmpty() ? "league" : s;
    }
}
