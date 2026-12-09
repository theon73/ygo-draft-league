package com.ygoleague.auth;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.draft.DraftService;
import com.ygoleague.league.League;
import com.ygoleague.league.LeagueMember;
import com.ygoleague.league.LeagueMemberRepository;
import com.ygoleague.league.LeagueRepository;
import com.ygoleague.league.LeagueRole;
import com.ygoleague.league.LeagueService;
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonRepository;
import com.ygoleague.season.SeasonService;
import com.ygoleague.season.SeasonStatus;
import com.ygoleague.season.pool.PoolService;
import com.ygoleague.season.rules.SeasonRulesDocument;
import com.ygoleague.season.rules.SeasonRulesService;
import com.ygoleague.season.schedule.PlayoffService;
import com.ygoleague.season.schedule.ResultService;
import com.ygoleague.season.schedule.ScheduleService;
import com.ygoleague.season.transaction.FreeAgencyService;
import com.ygoleague.season.transaction.TradeService;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import com.ygoleague.user.UserIdentity;
import com.ygoleague.user.UserIdentityRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Dev-profile demo leagues (YGO-45), one per stage of a season, for showing the app to people and
 * reviewing layouts. Their names all start with {@link #PREFIX}, so they're easy to tell apart from
 * real leagues:
 * <ul>
 *   <li><b>Season setup</b>: 8 players, Season 1 half set up (calendar, players, pool done; the
 *       wizard resumes at the draft step).</li>
 *   <li><b>Draft in progress</b>: 8 players, a 15-round snake draft a few rounds in, alice on the clock.</li>
 *   <li><b>Mid-season</b> (YGO-37): 10 players, the draft done, three weeks of results, a report
 *       waiting for confirmation, trades, offers, messages and a free-agent claim.</li>
 *   <li><b>Playoffs</b>: 6 players, the round robin done, the semifinals half played.</li>
 *   <li><b>Season complete</b> (YGO-39): 6 players, Season 1 over with a champion, ready for
 *       "Start the next season".</li>
 *   <li><b>Second season</b>: Season 1 complete, Season 2 (seated by reverse standings) in week 2.</li>
 * </ul>
 *
 * <p>Everything goes through the real services, as alice (the owner and commissioner) or, for their
 * own picks, the other dev users, so the data is what the app itself would have written. Each league
 * is created once, when no league of that name exists, in its own transaction (one failing doesn't
 * stop the others or the app). They're dated from their first startup and age after that: delete a
 * league's rows to seed it fresh. They need the card catalog and the ban lists; without a catalog
 * they log and skip.
 *
 * <p>The values here (player counts, rounds, March 2008) are example data, as the conventions allow
 * for dev seeds.
 */
@Component
@Profile(DevLoginController.PROFILE)
@Order(2)   // after DevSeed, which creates the users
class DevDemoLeagues implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDemoLeagues.class);

    static final String PREFIX = "[Demo] ";
    static final String SETUP = PREFIX + "Season setup";
    static final String DRAFTING = PREFIX + "Draft in progress";
    static final String MID_SEASON = PREFIX + "Mid-season";
    static final String PLAYOFFS = PREFIX + "Playoffs";
    static final String COMPLETE = PREFIX + "Season complete";
    static final String SECOND_SEASON = PREFIX + "Second season";

    /** Names the demos had before YGO-45: renamed in place, so existing local databases keep them. */
    private static final Map<String, String> FORMER_NAMES = Map.of("Ten Player Demo", MID_SEASON, "Next Season Demo", COMPLETE);

    private static final String ZONE = "America/Chicago";
    private static final List<String> OTHER_DEV_USERS = List.of("bob", "carol", "dave");

    private final AppUserRepository users;
    private final UserIdentityRepository identities;
    private final LeagueRepository leagues;
    private final LeagueMemberRepository members;
    private final SeasonRepository seasons;
    private final PublicIds publicIds;
    private final LeagueService leagueService;
    private final SeasonService seasonService;
    private final SeasonRulesService rules;
    private final PoolService pool;
    private final DraftService draft;
    private final ScheduleService schedule;
    private final ResultService results;
    private final PlayoffService playoffs;
    private final TradeService trades;
    private final FreeAgencyService freeAgency;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    DevDemoLeagues(AppUserRepository users, UserIdentityRepository identities, LeagueRepository leagues, LeagueMemberRepository members,
                   SeasonRepository seasons, PublicIds publicIds, LeagueService leagueService, SeasonService seasonService,
                   SeasonRulesService rules, PoolService pool, DraftService draft, ScheduleService schedule, ResultService results,
                   PlayoffService playoffs, TradeService trades, FreeAgencyService freeAgency, JdbcClient jdbc, TransactionTemplate tx) {
        this.users = users;
        this.identities = identities;
        this.leagues = leagues;
        this.members = members;
        this.seasons = seasons;
        this.publicIds = publicIds;
        this.leagueService = leagueService;
        this.seasonService = seasonService;
        this.rules = rules;
        this.pool = pool;
        this.draft = draft;
        this.schedule = schedule;
        this.results = results;
        this.playoffs = playoffs;
        this.trades = trades;
        this.freeAgency = freeAgency;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    private record Scenario(String name, String state, Runnable seed) {}

    private List<Scenario> scenarios() {
        return List.of(
                new Scenario(SETUP, "Season 1 in setup, the wizard at the draft step", this::seedSetup),
                new Scenario(DRAFTING, "draft in progress, alice on the clock", this::seedDrafting),
                new Scenario(MID_SEASON, "10 players, week 4 current", this::seedMidSeason),
                new Scenario(PLAYOFFS, "semifinals half played", this::seedPlayoffs),
                new Scenario(COMPLETE, "Season 1 complete, ready for the next season", this::seedComplete),
                new Scenario(SECOND_SEASON, "Season 1 complete, Season 2 in week 2", this::seedSecondSeason));
    }

    @Override
    public void run(ApplicationArguments args) {
        FORMER_NAMES.forEach((former, now) -> {
            if (!exists(now) && jdbc.sql("update league set name = :now where name = :former")
                    .param("now", now).param("former", former).update() > 0) {
                log.info("Dev seed: renamed {} to {}", former, now);
            }
        });
        List<Scenario> missing = scenarios().stream().filter(s -> !exists(s.name())).toList();
        if (missing.isEmpty()) return;
        if (jdbc.sql("select count(*) from card").query(Long.class).single() == 0) {
            log.info("Dev seed: skipped {} demo leagues (no card catalog yet; run ./gradlew syncCatalog and importBanLists, then restart)",
                    missing.size());
            return;
        }
        for (Scenario s : missing) {
            try {
                tx.executeWithoutResult(status -> s.seed().run());
                log.info("Dev seed: created {} ({})", s.name(), s.state());
            } catch (RuntimeException e) {
                // A dev convenience must never stop the app from starting; this league was rolled back.
                log.warn("Dev seed: couldn't create {}: {}", s.name(), e.getMessage(), e);
            }
        }
    }

    private boolean exists(String leagueName) {
        return jdbc.sql("select count(*) from league where name = :n").param("n", leagueName).query(Long.class).single() > 0;
    }

    // ---- The scenarios ------------------------------------------------------------------------

    /** Calendar, players and pool done; the draft and season settings left for the wizard. */
    private void seedSetup() {
        Demo demo = league(SETUP, List.of("Erin", "Frank", "Grace", "Heidi"));
        String seasonId = seasonService.create(demo.leagueId(), new SeasonService.CreateRequest("Season 1", null, null, null, null, null, true),
                demo.alice()).id();
        Run run = seated(demo, seasonId, demo.members());
        saveRules(run, monday(2), null, 4, 0);
        pool.generate(demo.leagueId(), seasonId, demo.alice());
        seasonService.setSetupStep(demo.leagueId(), seasonId, 4, demo.alice());
    }

    /** The draft a few rounds in, stopped where alice is on the clock, so whoever demos it can pick. */
    private void seedDrafting() {
        Demo demo = league(DRAFTING, List.of("Erin", "Frank", "Grace", "Heidi"));
        Run run = season(demo, "Season 1", 45);
        seasonService.setTeamName(demo.leagueId(), run.seasonId(), demo.members().get(1), "Bob's Burners", demo.alice());
        saveRules(run, monday(1), null, 4, 0);
        DraftService.DraftView view = startDraft(run, 15);
        int players = demo.members().size();
        while (view.picksMade() < 3 * players || view.onTheClock().seat() != aliceSeat(run)) {
            view = pick(run, view);
        }
    }

    /** YGO-37's ten-player league, for layouts with many players and every kind of transaction. */
    private void seedMidSeason() {
        int weeksPlayed = 3;
        Demo demo = league(MID_SEASON, List.of("Erin", "Frank", "Grace", "Heidi", "Ivan", "Judy"));
        Run run = season(demo, "Spring Demo", 37);
        String aliceId = demo.members().get(0), bob = demo.members().get(1), carol = demo.members().get(2), dave = demo.members().get(3);
        seasonService.setTeamName(demo.leagueId(), run.seasonId(), bob, "Bob's Burners", demo.alice());
        seasonService.setTeamName(demo.leagueId(), run.seasonId(), carol, "Carol's Chain Burn", demo.alice());

        // Started three weeks ago, so week 4 is current: a round robin, best of 3, with playoffs and a play-in.
        saveRules(run, monday(-weeksPlayed), 7, 6, 4);
        draftAll(run, 20);
        playWeeks(run, weeksPlayed);

        // One report this week, by a dev user against a placeholder, waiting for confirmation.
        schedule.view(demo.leagueId(), run.seasonId(), demo.alice()).weeks().stream()
                .filter(w -> w.week() == weeksPlayed + 1).flatMap(w -> w.matches().stream())
                .filter(m -> m.b() != null && demo.devByMember().containsKey(m.a().memberId())
                        && !demo.devByMember().containsKey(m.b().memberId()))
                .findFirst()
                .ifPresent(m -> results.report(demo.leagueId(), run.seasonId(), m.id(), new ResultService.ReportRequest(2, 1, null, null),
                        demo.devByMember().get(m.a().memberId())));

        // Transactions: bob and carol trade, dave claims a free agent, and carol has an offer out to alice.
        String lid = demo.leagueId(), sid = run.seasonId();
        trades.message(lid, sid, carol, new TradeService.MessageRequest(null,
                "Any interest in moving one of your spells? I'm short on removal."), demo.user("bob"));
        trades.message(lid, sid, bob, new TradeService.MessageRequest(null,
                "Maybe. I'd want a monster back, let me look at your roster."), demo.user("carol"));
        TradeService.OfferView deal = trades.propose(lid, sid, new TradeService.OfferRequest(null, carol,
                List.of(card(firstOwned(run, bob))), List.of(card(firstOwned(run, carol))), null, "Straight swap?"), demo.user("bob"));
        trades.accept(lid, sid, deal.id(), new TradeService.ActRequest(null), demo.user("carol"));
        trades.message(lid, sid, bob, new TradeService.MessageRequest(null, "Done, good luck this week."), demo.user("carol"));

        trades.propose(lid, sid, new TradeService.OfferRequest(null, aliceId,
                List.of(card(firstOwned(run, carol))), List.of(card(firstOwned(run, aliceId))), null,
                "Would you take this for one of yours?"), demo.user("carol"));
        trades.message(lid, sid, aliceId, new TradeService.MessageRequest(null,
                "GG last week! Rematch in the playoffs?"), demo.user("dave"));

        long freeAgent = run.board().stream().filter(id -> pool.isAvailable(run.season(), id)).findFirst().orElseThrow();
        freeAgency.claim(lid, sid, new FreeAgencyService.ClaimRequest(dave, freeAgent, lastOwned(run, dave)), demo.user("dave"));
    }

    /** The round robin finished last week; this week's semifinals have one result in. */
    private void seedPlayoffs() {
        Demo demo = league(PLAYOFFS, List.of("Erin", "Frank"));
        Run run = season(demo, "Season 1", 46);
        seasonService.setTeamName(demo.leagueId(), run.seasonId(), demo.members().get(1), "Bob's Burners", demo.alice());
        saveRules(run, monday(-(demo.members().size() - 1)), null, 4, 0);
        draftAll(run, 5);
        playWeeks(run, Integer.MAX_VALUE);
        playoffs.start(demo.leagueId(), run.seasonId(), demo.alice());
        playoffs.view(demo.leagueId(), run.seasonId(), demo.alice()).matches().stream()
                .filter(m -> m.a() != null && m.b() != null && m.result() == null)
                .findFirst()
                .ifPresent(m -> results.enter(demo.leagueId(), run.seasonId(), m.id(),
                        new ResultService.EnterRequest(2, 1, null, null, null), demo.alice()));
    }

    /** YGO-39's league: Season 1 over, for trying "Start the next season" and the reverse-standings order. */
    private void seedComplete() {
        Demo demo = league(COMPLETE, List.of("Erin", "Frank"));
        completeSeason(demo, "Season 1", 39, monday(-demo.members().size()));
    }

    /** Season 1 finished a few weeks ago; Season 2 was seated by reverse standings, drafted, and is in week 2. */
    private void seedSecondSeason() {
        Demo demo = league(SECOND_SEASON, List.of("Erin", "Frank"));
        Run first = completeSeason(demo, "Season 1", 47, monday(-10));
        String seasonId = seasonService.create(demo.leagueId(),
                new SeasonService.CreateRequest("Season 2", first.seasonId(), true, false, false, false, null), demo.alice()).id();
        seasonService.reverseStandingsSeats(demo.leagueId(), seasonId, demo.alice());
        Run run = run(demo, seasonId, 48);
        seasonService.setTeamName(demo.leagueId(), seasonId, demo.members().get(1), "Bob's Burners II", demo.alice());
        saveRules(run, monday(-1), null, 4, 0);
        draftAll(run, 5);
        playWeeks(run, 1);
    }

    // ---- Building blocks ----------------------------------------------------------------------

    /**
     * A league owned by alice, with the other dev users and some placeholders as members.
     *
     * @param members     member public ids, alice first, then bob, carol, dave, then the placeholders
     * @param devByMember the dev users' member ids, to act as them
     */
    private record Demo(String leagueId, Map<String, CurrentUser> users, List<String> members, Map<String, CurrentUser> devByMember) {
        CurrentUser alice() { return users.get("alice"); }
        CurrentUser user(String subject) { return users.get(subject); }
    }

    /** A season being seeded, with the draft board: the pool's cards, most-reprinted first (a rough stand-in for staples). */
    private record Run(Demo demo, String seasonId, Season season, List<Long> board, Random random) {}

    private Demo league(String name, List<String> placeholders) {
        Map<String, CurrentUser> as = new LinkedHashMap<>();
        as.put("alice", devUser("alice"));
        OTHER_DEV_USERS.forEach(s -> as.put(s, devUser(s)));
        CurrentUser alice = as.get("alice");

        String leagueId = leagueService.create(name, ZONE, alice).id();
        League league = leagues.findById(publicIds.decode(PublicIdType.LEAGUE, leagueId).orElseThrow()).orElseThrow();
        List<String> ids = new ArrayList<>();
        Map<String, CurrentUser> devByMember = new LinkedHashMap<>();
        String aliceId = memberId(members.findByLeagueIdAndUserId(league.getId(), alice.userId()).orElseThrow());
        ids.add(aliceId);
        devByMember.put(aliceId, alice);
        for (String subject : OTHER_DEV_USERS) {
            CurrentUser u = as.get(subject);
            String id = memberId(members.save(LeagueMember.forUser(league, users.getReferenceById(u.userId()), u.displayName(), LeagueRole.MEMBER)));
            ids.add(id);
            devByMember.put(id, u);
        }
        for (String p : placeholders) ids.add(memberId(members.save(LeagueMember.placeholder(league, p, LeagueRole.MEMBER))));
        members.flush();
        return new Demo(leagueId, as, List.copyOf(ids), devByMember);
    }

    /** A new season with every member playing, seats drawn at random. */
    private Run season(Demo demo, String name, long seed) {
        String seasonId = seasonService.create(demo.leagueId(), name, demo.alice()).id();
        return seated(demo, seasonId, demo.members(), seed);
    }

    private Run seated(Demo demo, String seasonId, List<String> players) {
        return seated(demo, seasonId, players, 0);
    }

    private Run seated(Demo demo, String seasonId, List<String> players, long seed) {
        seasonService.setParticipants(demo.leagueId(), seasonId, players, demo.alice());
        seasonService.randomizeSeats(demo.leagueId(), seasonId, demo.alice());
        return run(demo, seasonId, seed);
    }

    private Run run(Demo demo, String seasonId, long seed) {
        Season season = seasons.findById(publicIds.decode(PublicIdType.SEASON, seasonId).orElseThrow()).orElseThrow();
        return new Run(demo, seasonId, season, new ArrayList<>(), new Random(seed));
    }

    /** A Monday in the league's zone, {@code weeks} from this week's (negative for the past). */
    private static LocalDate monday(int weeks) {
        return LocalDate.now(ZoneId.of(ZONE)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(weeks);
    }

    /** A single round robin, best of 3, March 2008 cards and list, with playoffs (best of 3). */
    private void saveRules(Run run, LocalDate start, Integer tradeDeadlineWeek, int directQualifiers, int playIn) {
        Long banList = jdbc.sql("""
                        select r.id from ban_list_revision r join ban_list l on l.id = r.ban_list_id
                        where l.name = 'TCG March 2008' and l.league_id is null order by r.id desc limit 1""")
                .query(Long.class).optional().orElse(null);
        rules.save(run.demo().leagueId(), run.seasonId(), new SeasonRulesService.RulesUpdate(start, null, LocalDate.of(2008, 3, 1), banList,
                SeasonRulesDocument.CompetitionFormat.ROUND_ROBIN, 1, 3, null,
                2, 2, tradeDeadlineWeek, false, 48, null,
                true, directQualifiers, playIn, 3, playIn > 0 ? 1 : null), run.demo().alice());
    }

    /** Generates the pool, saves a snake draft of {@code rounds} and starts it. */
    private DraftService.DraftView startDraft(Run run, int rounds) {
        String lid = run.demo().leagueId(), sid = run.seasonId();
        pool.generate(lid, sid, run.demo().alice());
        draft.saveSettings(lid, sid, new DraftService.DraftUpdate(SeasonRulesDocument.DraftOrder.SNAKE,
                List.of(new SeasonRulesDocument.RoundBlock(1, rounds, 1)), null, false, null, null, null, null), run.demo().alice());
        run.board().addAll(jdbc.sql("""
                        select p.card_id from pool_card p left join card_print cp on cp.card_id = p.card_id
                        where p.season_id = :s group by p.card_id order by count(cp.*) desc, p.card_id""")
                .param("s", run.season().getId()).query(Long.class).list());
        run.board().removeIf(id -> !pool.isAvailable(run.season(), id));
        if (run.board().size() < rounds * run.demo().members().size() + 10) {
            throw new IllegalStateException("The pool has only " + run.board().size() + " draftable cards");
        }
        return draft.start(lid, sid, run.demo().alice());
    }

    /**
     * The pick on the clock: one of the top few cards left, made by the dev user whose seat it is, or
     * by alice for a placeholder (as a commissioner would).
     */
    private DraftService.DraftView pick(Run run, DraftService.DraftView view) {
        DraftService.ClockView clock = view.onTheClock();
        CurrentUser picker = run.demo().users().values().stream()
                .filter(u -> u.displayName().equals(clock.displayName())).findFirst().orElse(run.demo().alice());
        long card = run.board().remove(run.random().nextInt(Math.min(5, run.board().size())));
        return draft.pickWithoutReveal(run.demo().leagueId(), run.seasonId(), new DraftService.PickRequest(card, clock.overallPick()), picker);
    }

    private void draftAll(Run run, int rounds) {
        DraftService.DraftView view = startDraft(run, rounds);
        while (view.onTheClock() != null) view = pick(run, view);
        if (status(run) != SeasonStatus.ACTIVE) throw new IllegalStateException("The draft didn't finish");
    }

    private int aliceSeat(Run run) {
        return draft.get(run.demo().leagueId(), run.seasonId(), run.demo().alice()).mySeat();
    }

    /** Regular-season results through {@code lastWeek}, entered by the commissioner, with varied scores so the table spreads out. */
    private void playWeeks(Run run, int lastWeek) {
        int[][] scores = {{2, 0}, {2, 1}, {1, 2}, {0, 2}, {2, 1}};
        for (ScheduleService.WeekView week : schedule.view(run.demo().leagueId(), run.seasonId(), run.demo().alice()).weeks()) {
            if (week.week() > lastWeek) break;
            for (ScheduleService.MatchView m : week.matches()) {
                if (m.b() == null) continue;
                int[] s = scores[run.random().nextInt(scores.length)];
                results.enter(run.demo().leagueId(), run.seasonId(), m.id(), new ResultService.EnterRequest(s[0], s[1], null, null, null),
                        run.demo().alice());
            }
        }
    }

    /** A season played to the end: a 5-round draft, every regular-season result, then the playoffs (top four). */
    private Run completeSeason(Demo demo, String name, long seed, LocalDate start) {
        Run run = season(demo, name, seed);
        seasonService.setTeamName(demo.leagueId(), run.seasonId(), demo.members().get(1), "Bob's Burners", demo.alice());
        saveRules(run, start, null, 4, 0);
        draftAll(run, 5);
        playWeeks(run, Integer.MAX_VALUE);
        playoffs.start(demo.leagueId(), run.seasonId(), demo.alice());
        for (int round = 0; round < 2; round++) {
            for (var m : playoffs.view(demo.leagueId(), run.seasonId(), demo.alice()).matches()) {
                if (m.a() == null || m.b() == null || m.result() != null) continue;
                // The higher seed wins the semifinals and loses the final, so the table-topper isn't simply the champion.
                results.enter(demo.leagueId(), run.seasonId(), m.id(),
                        new ResultService.EnterRequest(round == 0 ? 2 : 1, round == 0 ? 1 : 2, null, null, null), demo.alice());
            }
        }
        if (status(run) != SeasonStatus.COMPLETE) throw new IllegalStateException("The playoffs didn't complete " + name);
        return run;
    }

    private SeasonStatus status(Run run) {
        seasons.flush();
        return SeasonStatus.valueOf(jdbc.sql("select status from season where id = :s")
                .param("s", run.season().getId()).query(String.class).single());
    }

    private CurrentUser devUser(String subject) {
        AppUser u = identities.findByProviderAndSubject(DevLoginController.PROVIDER, subject).map(UserIdentity::getUser)
                .orElseThrow(() -> new IllegalStateException("Dev user " + subject + " is missing"));
        return new CurrentUser(u.getId(), u.getDisplayName(), null, DevLoginController.PROVIDER, subject, false);
    }

    private String memberId(LeagueMember m) {
        return publicIds.encode(PublicIdType.LEAGUE_MEMBER, m.getId());
    }

    private static TradeService.AssetIn card(long cardId) {
        return new TradeService.AssetIn("CARD", cardId, 1);
    }

    /** A player's earliest-drafted card they still hold. */
    private long firstOwned(Run run, String memberId) {
        return owned(run, memberId, "asc");
    }

    private long lastOwned(Run run, String memberId) {
        return owned(run, memberId, "desc");
    }

    private long owned(Run run, String memberId, String direction) {
        long member = publicIds.decode(PublicIdType.LEAGUE_MEMBER, memberId).orElseThrow();
        // Draft picks not since traded away (the demo's trades move first-round cards, so later picks are safe).
        return jdbc.sql("""
                        select d.card_id from draft_pick d join season_player sp on sp.id = d.season_player_id
                        where d.season_id = :s and sp.league_member_id = :m and d.card_id is not null
                          and not exists (select 1 from trade_offer_asset a join trade_offer o on o.id = a.offer_id
                                          where o.season_id = :s and o.status = 'EXECUTED' and a.card_id = d.card_id)
                        order by d.overall_pick""" + " " + direction + " limit 1")
                .param("s", run.season().getId()).param("m", member).query(Long.class).single();
    }
}
