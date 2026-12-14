package com.ygoleague.api.season;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.calendar.SeasonCalendar;
import com.ygoleague.calendar.WeekBoundary;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class SeasonRulesApiTest {

    static final ZoneId CHICAGO = ZoneId.of("America/Chicago");
    static final WeekBoundary MONDAY = new WeekBoundary(CHICAGO, DayOfWeek.MONDAY, LocalTime.MIDNIGHT);

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    AppUser yugi, kaiba, outsider;
    String league, season;
    long officialRevision, otherLeaguesRevision;

    @BeforeEach
    void reset() throws Exception {
        jdbc.execute("truncate season_seat_draw, season_commissioner, season_rules, season_player, season, league_invite, "
                + "league_member, ban_list_entry, ban_list_revision, ban_list, league, user_identity, app_user restart identity cascade");
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        outsider = users.save(new AppUser("Outsider"));
        league = read(send(post("/api/leagues"), yugi, "{\"name\":\"Battle City\",\"timeZone\":\"America/Chicago\"}"), "$.id");
        String code = read(send(post(l("/invites")), yugi, "{}"), "$.code");
        mvc.perform(post("/api/invites/" + code + "/accept").with(csrf()).with(as(kaiba))).andExpect(status().isOk());
        season = read(send(post(l("/seasons")), yugi, "{\"name\":\"S1\"}"), "$.id");

        long official = jdbc.queryForObject("insert into ban_list (official_key, name, effective_date) values ('tcg/2008-03-01', 'TCG March 2008', '2008-03-01') returning id", Long.class);
        jdbc.update("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'a')", official);
        officialRevision = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 2, 'b') returning id", Long.class, official);
        String other = read(send(post("/api/leagues"), outsider, "{\"name\":\"Elsewhere\"}"), "$.id");
        long otherLeagueId = jdbc.queryForObject("select id from league where name = 'Elsewhere'", Long.class);
        long custom = jdbc.queryForObject("insert into ban_list (league_id, name) values (?, 'Their house list') returning id", Long.class, otherLeagueId);
        otherLeaguesRevision = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'c') returning id", Long.class, custom);
    }

    @Test
    void rulesSavedBeforeAFieldExistedStillRead() throws Exception {
        // As YGO-23 stored them: a transactions section without the trade settings (and earlier, none at all).
        long seasonId = jdbc.queryForObject("select id from season", Long.class);
        jdbc.update("insert into season_rules (season_id, version, effective_from_week, schema_version, rules) values (?, 1, 0, 1, ?::jsonb)",
                seasonId, "{\"calendar\":{\"startDate\":\"2030-01-07\",\"weeks\":[]},\"transactions\":{\"freeAgencyPerWeek\":1}}");
        mvc.perform(get(rules()).with(as(kaiba))).andExpect(status().isOk())
                .andExpect(jsonPath("$.transactions.freeAgencyPerWeek").value(1))
                .andExpect(jsonPath("$.transactions.tradesPerWeek").doesNotExist())
                .andExpect(jsonPath("$.transactions.commissionerApproval").value(false));
        jdbc.update("insert into season_rules (season_id, version, effective_from_week, schema_version, rules) values (?, 2, 0, 1, ?::jsonb)",
                seasonId, "{\"calendar\":{\"startDate\":\"2030-01-07\",\"weeks\":[]}}");
        mvc.perform(get(rules()).with(as(kaiba))).andExpect(status().isOk())
                .andExpect(jsonPath("$.transactions.commissionerApproval").value(false));
    }

    @Test
    void newSeasonHasNoRulesYetAndFollowsTheLeaguesWeekStart() throws Exception {
        mvc.perform(get(rules()).with(as(kaiba)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").doesNotExist())
                .andExpect(jsonPath("$.canManage").value(false))
                .andExpect(jsonPath("$.calendar.timeZone").value("America/Chicago"))
                .andExpect(jsonPath("$.calendar.weekStartsOn").value("MONDAY"))
                .andExpect(jsonPath("$.calendar.weekStartLocked").value(false))
                .andExpect(jsonPath("$.weeks.length()").value(0));
        mvc.perform(get(rules()).with(as(yugi))).andExpect(jsonPath("$.canManage").value(true));
        mvc.perform(get(rules()).with(as(outsider))).andExpect(status().isNotFound());
    }

    @Test
    void savingDuringSetupLaysOutTheWeeksAndVersionsEveryChange() throws Exception {
        save(yugi, "{\"startDate\":\"2030-01-02\",\"regularWeeks\":3,\"tcgCutoff\":\"2008-03-01\",\"banListRevisionId\":" + officialRevision + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.effectiveFromWeek").value(0))
                .andExpect(jsonPath("$.calendar.regularWeeks").value(3))
                .andExpect(jsonPath("$.format.tcgCutoff").value("2008-03-01"))
                .andExpect(jsonPath("$.format.banList.name").value("TCG March 2008"))
                .andExpect(jsonPath("$.format.banList.revision").value(2))
                .andExpect(jsonPath("$.currentWeek").value(0))
                // 2030-01-02 is a Wednesday, so week 1 starts the next Monday (league weeks start Monday 00:00).
                .andExpect(listAt("$.weeks[*].start", List.of("2030-01-07T00:00:00-06:00", "2030-01-14T00:00:00-06:00", "2030-01-21T00:00:00-06:00")));

        // Saving the same rules again is a no-op; a real change is a new version, both from week 0.
        save(yugi, "{\"startDate\":\"2030-01-02\",\"regularWeeks\":3,\"tcgCutoff\":\"2008-03-01\",\"banListRevisionId\":" + officialRevision + "}")
                .andExpect(jsonPath("$.version").value(1));
        save(yugi, "{\"startDate\":\"2030-01-02\",\"regularWeeks\":9,\"tcgCutoff\":\"2008-03-01\"}")
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.format.banList").doesNotExist())
                .andExpect(listAt("$.history[*].version", List.of(2, 1)))
                .andExpect(listAt("$.history[*].by", List.of("Yugi", "Yugi")));

        // Until the season begins, its weeks follow the league's week start.
        send(patch("/api/leagues/" + league), yugi, "{\"weekStartsOn\":\"WEDNESDAY\",\"weekStartsAt\":\"20:00\"}").andExpect(status().isOk());
        mvc.perform(get(rules()).with(as(kaiba)))
                .andExpect(jsonPath("$.calendar.weekStartsOn").value("WEDNESDAY"))
                .andExpect(jsonPath("$.weeks[0].start").value("2030-01-02T20:00:00-06:00"));
    }

    @Test
    void invalidRulesAreRejected() throws Exception {
        save(yugi, "{\"regularWeeks\":0}").andExpect(status().isBadRequest());
        save(yugi, "{\"regularWeeks\":53}").andExpect(status().isBadRequest());
        save(yugi, "{\"tcgCutoff\":\"1999-12-31\"}").andExpect(status().isBadRequest());
        save(yugi, "{\"banListRevisionId\":999999}").andExpect(status().isBadRequest());
        save(yugi, "{\"banListRevisionId\":" + otherLeaguesRevision + "}").andExpect(status().isBadRequest());   // another league's list
        save(kaiba, "{\"regularWeeks\":5}").andExpect(status().isForbidden());
        save(outsider, "{\"regularWeeks\":5}").andExpect(status().isNotFound());
        // Partial rules are fine while setting up.
        save(yugi, "{\"tcgCutoff\":\"2008-03-01\"}").andExpect(status().isOk()).andExpect(jsonPath("$.weeks.length()").value(0));
    }

    @Test
    void leaguesChooseFromOfficialListsAndTheirOwn() throws Exception {
        long ownLeagueId = jdbc.queryForObject("select id from league where name = 'Battle City'", Long.class);
        long own = jdbc.queryForObject("insert into ban_list (league_id, name) values (?, 'House rules') returning id", Long.class, ownLeagueId);
        long ownRevision = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'd') returning id", Long.class, own);

        mvc.perform(get(l("/ban-lists")).with(as(kaiba)))
                .andExpect(listAt("$[*].name", List.of("TCG March 2008", "House rules")))
                .andExpect(jsonPath("$[0].latestRevision").value(2))
                .andExpect(jsonPath("$[0].latestRevisionId").value(officialRevision));
        save(yugi, "{\"banListRevisionId\":" + ownRevision + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format.banList.official").value(false));
    }

    @Test
    void aRoundRobinsWeeksFollowHowOftenPairsMeetAndThePlayerCount() throws Exception {
        players(4);
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.competition.format").value("ROUND_ROBIN"))
                .andExpect(jsonPath("$.competition.players").value(4))
                .andExpect(jsonPath("$.competition.rounds").value(3))
                .andExpect(jsonPath("$.competition.matchesPerPlayer").value(3))
                .andExpect(jsonPath("$.competition.byes").value(false))
                .andExpect(jsonPath("$.calendar.regularWeeks").value(3))
                .andExpect(jsonPath("$.calendar.weeksDerived").value(true))
                .andExpect(jsonPath("$.weeks.length()").value(3));

        // A fifth player: 5 rounds, each with a bye. Nothing to re-save, the weeks just follow.
        players(1);
        mvc.perform(get(rules()).with(as(kaiba)))
                .andExpect(jsonPath("$.competition.rounds").value(5))
                .andExpect(jsonPath("$.competition.matchesPerPlayer").value(4))
                .andExpect(jsonPath("$.competition.byes").value(true))
                .andExpect(jsonPath("$.weeks.length()").value(5));

        // Double round-robin.
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":2}")
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.weeks.length()").value(10));

        save(yugi, "{\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,\"regularWeeks\":9}").andExpect(status().isBadRequest());
        save(yugi, "{\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":0}").andExpect(status().isBadRequest());
        save(yugi, "{\"roundRobinCycles\":2}").andExpect(status().isBadRequest());           // cycles without the format
        // Chosen but not filled in yet is fine during setup: no weeks until the cycles are set.
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.weeks.length()").value(0));
    }

    @Test
    void onceStartedTheCompetitionFormatIsFixedButItsLengthCanChange() throws Exception {
        players(4);
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1}").andExpect(status().isOk());
        jdbc.update("update season set status = 'DRAFTING'");
        save(yugi, "{\"startDate\":\"2030-01-07\",\"regularWeeks\":3,\"effectiveFromWeek\":0}").andExpect(status().isConflict());   // no format
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"effectiveFromWeek\":0}").andExpect(status().isBadRequest());
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":0}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        // YGO-180: each pair meeting twice makes it 6 weeks.
        save(yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":2,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":0}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.weeks.length()").value(6)).andExpect(jsonPath("$.calendar.regularWeeks").value(6));
    }

    @Test
    void offWeeksArePlannedInSetupAndSitBetweenWeeksOfMatches() throws Exception {
        save(yugi, "{\"startDate\":\"2030-01-07\",\"regularWeeks\":4,\"offWeeks\":[3]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calendar.offWeeks[0]").value(3))
                .andExpect(listAt("$.weeks[*].start", List.of("2030-01-07T00:00:00-06:00", "2030-01-14T00:00:00-06:00",
                        "2030-01-28T00:00:00-06:00", "2030-02-04T00:00:00-06:00")))
                .andExpect(jsonPath("$.offWeeks[0].beforeWeek").value(3))
                .andExpect(jsonPath("$.offWeeks[0].start").value("2030-01-21T00:00:00-06:00"))
                .andExpect(jsonPath("$.offWeekNow").value(false));
        // Leaving the field out keeps them; an empty list removes them.
        save(yugi, "{\"startDate\":\"2030-01-07\",\"regularWeeks\":4,\"tcgCutoff\":\"2008-03-01\"}").andExpect(jsonPath("$.offWeeks.length()").value(1));
        save(yugi, "{\"startDate\":\"2030-01-07\",\"regularWeeks\":4,\"offWeeks\":[]}").andExpect(jsonPath("$.offWeeks.length()").value(0));
        // Between two weeks of matches only.
        save(yugi, "{\"startDate\":\"2030-01-07\",\"regularWeeks\":4,\"offWeeks\":[1]}").andExpect(status().isBadRequest());
        save(yugi, "{\"startDate\":\"2030-01-07\",\"regularWeeks\":4,\"offWeeks\":[5]}").andExpect(status().isBadRequest());
    }

    @Test
    void midLeagueOffWeeksCanBeAddedFromThisWeekOnButNotInThePast() throws Exception {
        // A 10-week league that began about four weeks ago, with an off week before week 2 (so week 2 is already past).
        LocalDate start = LocalDate.now(CHICAGO).minusWeeks(5);
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":10,\"offWeeks\":[2]}").andExpect(status().isOk());
        jdbc.update("update season set status = 'ACTIVE'");
        int now = SeasonCalendar.of(MONDAY, start, 10, List.of(2)).weekNumberAt(Instant.now());
        Assertions.assertTrue(now >= 3, "week " + now);
        String base = "\"startDate\":\"" + start + "\",\"regularWeeks\":10,\"effectiveFromWeek\":" + now + ",\"offWeeks\":";

        // An off week before next week: later weeks move back a week; nothing else does.
        String before = mvc.perform(get(rules()).with(as(yugi))).andReturn().getResponse().getContentAsString();
        save(yugi, "{" + base + "[2," + (now + 1) + "]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.currentWeek").value(now))
                .andExpect(jsonPath("$.offWeeks[1].beforeWeek").value(now + 1))
                .andExpect(jsonPath("$.weeks[" + (now - 1) + "].start").value(JsonPath.<String>read(before, "$.weeks[" + (now - 1) + "].start")))
                .andExpect(jsonPath("$.weeks[" + now + "].start").value(JsonPath.<String>read(before, "$.weeks[" + (now + 1) + "].start")));
        // This week can become an off week too: its matches move to next week, and it's an off week now.
        save(yugi, "{" + base + "[2," + now + "]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.offWeekNow").value(true))
                .andExpect(jsonPath("$.currentWeek").value(now));
        // ...and back.
        save(yugi, "{" + base + "[2]}").andExpect(status().isOk()).andExpect(jsonPath("$.offWeekNow").value(false));
        // The past is fixed: neither a new off week back there nor removing the one before week 2.
        save(yugi, "{" + base + "[2," + (now - 1) + "]}").andExpect(status().isConflict());
        save(yugi, "{" + base + "[]}").andExpect(status().isConflict());
        // Nor the start date, now that week 1 has begun.
        save(yugi, "{\"startDate\":\"" + start.plusWeeks(1) + "\",\"regularWeeks\":10,\"effectiveFromWeek\":" + now + "}").andExpect(status().isConflict());
    }

    @Test
    void theStartDateMovesUntilWeek1Begins() throws Exception {
        LocalDate start = LocalDate.now(CHICAGO).plusWeeks(2);
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":4}").andExpect(status().isOk());
        jdbc.update("update season set status = 'ACTIVE'");
        mvc.perform(get(rules()).with(as(yugi))).andExpect(jsonPath("$.calendar.startDateFixed").value(false));
        save(yugi, "{\"startDate\":\"" + start.plusWeeks(1) + "\",\"regularWeeks\":4,\"effectiveFromWeek\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.calendar.startDate").value(start.plusWeeks(1).toString()));
        // Not to a date that would have begun week 1 already.
        save(yugi, "{\"startDate\":\"" + LocalDate.now(CHICAGO).minusWeeks(1) + "\",\"regularWeeks\":4,\"effectiveFromWeek\":0}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void theLeagueGetsLongerOrShorterButNotShorterThanWhatsBegunOrPlanned() throws Exception {
        LocalDate start = LocalDate.now(CHICAGO).minusWeeks(3);
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":10}").andExpect(status().isOk());
        jdbc.update("update season set status = 'ACTIVE'");
        int now = new SeasonCalendar(MONDAY, start, 10).weekNumberAt(Instant.now());
        String from = ",\"effectiveFromWeek\":" + now;
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":12" + from + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.weeks.length()").value(12));
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":" + (now - 1) + from + "}").andExpect(status().isConflict());   // week now has begun
        // A trade deadline or a rule change after the new end stops it.
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":9,\"tradeDeadlineWeek\":11" + from + "}").andExpect(status().isBadRequest());
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":12,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":11}").andExpect(status().isOk());
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":10,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":11}").andExpect(status().isConflict());
        // Off weeks have to fit too.
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":12,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":11,\"offWeeks\":[12]}")
                .andExpect(status().isOk());
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":11,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":11}").andExpect(status().isBadRequest());
    }

    @Test
    void rulesFromBeforeOffWeeksReadWithNone() throws Exception {
        long seasonId = jdbc.queryForObject("select id from season", Long.class);
        jdbc.update("insert into season_rules (season_id, version, effective_from_week, schema_version, rules) values (?, 1, 0, 1, ?::jsonb)",
                seasonId, "{\"calendar\":{\"startDate\":\"2030-01-07\",\"weeks\":[{\"kind\":\"REGULAR\"},{\"kind\":\"REGULAR\"}],\"weekStart\":null}}");
        mvc.perform(get(rules()).with(as(kaiba))).andExpect(status().isOk())
                .andExpect(jsonPath("$.calendar.offWeeks.length()").value(0))
                .andExpect(jsonPath("$.offWeeks.length()").value(0))
                .andExpect(jsonPath("$.weeks.length()").value(2));
    }

    @Test
    void onceStartedChangesTakeEffectFromNowOnAndTheCalendarIsFixed() throws Exception {
        // A 10-week season that started about four weeks ago.
        LocalDate start = LocalDate.now(CHICAGO).minusWeeks(4);
        save(yugi, "{\"startDate\":\"" + start + "\",\"regularWeeks\":10,\"tcgCutoff\":\"2008-03-01\"}").andExpect(status().isOk());
        jdbc.update("update season set status = 'ACTIVE'");
        int now = new SeasonCalendar(new WeekBoundary(CHICAGO, DayOfWeek.MONDAY, LocalTime.MIDNIGHT), start, 10).weekNumberAt(Instant.now());

        mvc.perform(get(rules()).with(as(yugi)))
                .andExpect(jsonPath("$.started").value(true))
                .andExpect(jsonPath("$.currentWeek").value(now))
                .andExpect(jsonPath("$.minEffectiveWeek").value(now));

        String banListChange = "\"startDate\":\"" + start + "\",\"regularWeeks\":10,\"tcgCutoff\":\"2008-03-01\",\"banListRevisionId\":" + officialRevision;
        save(yugi, "{" + banListChange + "}").andExpect(status().isBadRequest());                                  // must say from when
        save(yugi, "{" + banListChange + ",\"effectiveFromWeek\":" + (now - 1) + "}").andExpect(status().isBadRequest());   // no retroactive changes
        save(yugi, "{\"startDate\":\"" + start.plusWeeks(1) + "\",\"regularWeeks\":10,\"tcgCutoff\":\"2008-03-01\",\"effectiveFromWeek\":" + now + "}")
                .andExpect(status().isConflict());                                                                  // week 1 has begun
        save(yugi, "{" + banListChange + ",\"effectiveFromWeek\":" + (now + 1) + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.effectiveFromWeek").value(now + 1));
        // The next change can't take effect before that one.
        mvc.perform(get(rules()).with(as(yugi))).andExpect(jsonPath("$.minEffectiveWeek").value(now + 1));
        Assertions.assertEquals(2, jdbc.queryForObject("select count(*) from season_rules", Long.class));
    }

    // ---- helpers ----

    /** Adds n placeholder members to the league and seats them in the season, after anyone already seated. */
    private void players(int n) {
        long leagueId = jdbc.queryForObject("select id from league where name = 'Battle City'", Long.class);
        long seasonId = jdbc.queryForObject("select id from season where league_id = ?", Long.class, leagueId);
        int seated = jdbc.queryForObject("select count(*) from season_player where season_id = ?", Integer.class, seasonId);
        for (int i = 1; i <= n; i++) {
            long member = jdbc.queryForObject("insert into league_member (league_id, display_name, role) values (?, ?, 'MEMBER') returning id",
                    Long.class, leagueId, "Seat " + (seated + i));
            jdbc.update("insert into season_player (season_id, league_id, league_member_id, seat) values (?, ?, ?, ?)",
                    seasonId, leagueId, member, seated + i);
        }
    }

    private String l(String path) {
        return "/api/leagues/" + league + path;
    }

    private String rules() {
        return l("/seasons/" + season + "/rules");
    }

    private ResultActions save(AppUser by, String body) throws Exception {
        return send(put(rules()), by, body);
    }

    private static ResultMatcher listAt(String path, List<?> expected) {
        return result -> Assertions.assertEquals(expected, JsonPath.read(result.getResponse().getContentAsString(), path), path);
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private ResultActions send(MockHttpServletRequestBuilder req, AppUser user, String body) throws Exception {
        req.with(csrf()).with(as(user));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    private static RequestPostProcessor as(AppUser user) {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), false);
        return authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev"));
    }
}
