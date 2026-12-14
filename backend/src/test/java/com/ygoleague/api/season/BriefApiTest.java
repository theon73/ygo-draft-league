package com.ygoleague.api.season;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.image.CardImageService;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** The downloads for AI tools and Dueling Nexus (YGO-173): the brief, the pool file and a roster's .ydk. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class BriefApiTest {

    static final String RULES = "\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,\"tcgCutoff\":\"2008-03-01\"";

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CardImageService images;

    AppUser yugi, kaiba;
    String league, season;

    @BeforeEach
    void reset() throws Exception {
        jdbc.execute("truncate season_transaction_line, season_transaction, league_notification, draft_timer_change, draft_pause, draft_queue, draft_pick, draft, pool_change, pool_card, season_seat_draw, season_commissioner, season_rules, season_player, season, "
                + "league_invite, league_member, ban_list_entry, ban_list_revision, ban_list, card_print, card_text_version, card, "
                + "league, user_identity, app_user restart identity cascade");
        for (int i = 1; i <= 20; i++) card("Card " + i);
        jdbc.update("update card set description = ? where name = 'Card 7'", "Draw 2, then \"discard\" 1.\nOnce per turn.");
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        league = read(send(post("/api/leagues"), yugi, "{\"name\":\"Battle City's League\",\"timeZone\":\"America/Chicago\"}"), "$.id");
        String code = read(send(post(l("/invites")), yugi, "{}"), "$.code");
        mvc.perform(post("/api/invites/" + code + "/accept").with(csrf()).with(as(kaiba))).andExpect(status().isOk());
        season = read(send(post(l("/seasons")), yugi, "{\"name\":\"S1\"}"), "$.id");

        // Seats: P1 (placeholder), Kaiba, P3 (placeholder); 2 rounds of 1 pick = 6 picks.
        long seasonId = jdbc.queryForObject("select id from season", Long.class);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P1', 'MEMBER' from season returning id", Long.class), 1, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Kaiba'", Long.class), 2, seasonId);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P3', 'MEMBER' from season returning id", Long.class), 3, seasonId);
        send(put(s("/draft/settings")), yugi, "{\"order\":\"SNAKE\",\"rounds\":[{\"fromRound\":1,\"toRound\":2,\"picksPerTurn\":1}]}").andExpect(status().isOk());
        send(put(s("/rules")), yugi, "{" + RULES + ",\"freeAgencyPerWeek\":1}").andExpect(status().isOk());
        send(post(s("/pool/generate")), yugi, null).andExpect(status().isOk());
    }

    /** Runs the whole draft: P1 gets Cards 1 and 6, Kaiba 2 and 5, P3 3 and 4. */
    private void draft() throws Exception {
        send(post(s("/draft/start")), yugi, null).andExpect(status().isOk());
        for (int i = 1; i <= 6; i++) pick(i == 2 || i == 5 ? kaiba : yugi, "Card " + i, i);
    }

    @Test
    void theBriefWorksBeforeTheDraftAndListsTheRostersAfterIt() throws Exception {
        String before = mvc.perform(get(s("/brief")).with(as(kaiba))).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"battle-citys-league-brief.md\""))
                .andExpect(content().contentTypeCompatibleWith("text/markdown"))
                .andReturn().getResponse().getContentAsString();
        assertThat(before).startsWith("# Battle City's League: league brief").contains("## Rules", "Free agency: up to 1 claims a week",
                "battle-citys-league-pool.csv", "### Kaiba, you", "No cards yet.");

        draft();
        String after = mvc.perform(get(s("/brief")).with(as(kaiba))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(after).contains("- Brief format: 1", "## Your week", "The league is before week 1.", "Your next match to play: week ",
                "Moves left this week: 1 of 1 free-agency claim (0 used), unlimited trades.", "## Standings", "## Schedule and results",
                "**Week 1** (2030-01-07 to 2030-01-13", "### Kaiba, you", "Card 2", "Card 5", "### P1", "Card 6", "Free agents: 14 cards",
                "## Transactions", "None yet.");
        assertThat(after).containsPattern("Your next match to play: week [12] \\(2030-01-(07 to 2030-01-13|14 to 2030-01-20)\\), against \\*\\*P[13]\\*\\*\\.");   // the draw is random
        // No ban list chosen: the brief says so rather than "as the ban list says".
        assertThat(after).contains("- Ban list: **none**.").doesNotContain("×");
    }

    @Test
    void thePoolFileHasEveryCardWithItsTextHolderAndFreeAgency() throws Exception {
        draft();
        String csv = mvc.perform(get(s("/brief/pool")).with(as(kaiba))).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).startsWith("passcode,name,card_type,attribute,type,level_rank_link,atk,def,archetype,tcg_release,added_by_league,max_copies,"
                + "ban_list,soft_banned,must_own,shared,held_by,free_agent,text\n");
        assertThat(csv.lines().filter(x -> x.startsWith("1001,Card 2,")).findFirst().orElseThrow()).contains(",,Kaiba,,text");
        assertThat(csv).contains("1006,Card 7,Effect Monster,,Fiend,,,,,2002-03-08,,3,,,,,,yes,\"Draw 2, then \"\"discard\"\" 1.\nOnce per turn.\"\n");
    }

    @Test
    void aBanListAndAClaimShowInBothFiles() throws Exception {
        long list = jdbc.queryForObject("insert into ban_list (official_key, name, effective_date) values ('tcg/x', 'TCG March 2008', '2008-03-01') returning id", Long.class);
        long rev = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'x') returning id", Long.class, list);
        jdbc.update("insert into ban_list_entry (revision_id, card_id, status) values (?, ?, 'FORBIDDEN')", rev, cardId("Card 12"));
        jdbc.update("insert into ban_list_entry (revision_id, card_id, status) values (?, ?, 'LIMITED')", rev, cardId("Card 11"));
        send(put(s("/rules")), yugi, "{" + RULES + ",\"freeAgencyPerWeek\":1,\"banListRevisionId\":" + rev + "}").andExpect(status().isOk());
        jdbc.update("update pool_card set soft_banned = true where card_id = ?", cardId("Card 13"));
        draft();
        send(post(s("/free-agency/claims")), kaiba, "{\"claimCardId\":" + cardId("Card 10") + ",\"dropCardId\":" + cardId("Card 2") + "}")
                .andExpect(status().isCreated());

        String brief = mvc.perform(get(s("/brief")).with(as(kaiba))).andReturn().getResponse().getContentAsString();
        assertThat(brief).contains("- Ban list: TCG March 2008. Copy limits follow it", "Kaiba claimed Card 10, dropping Card 2",
                "Moves left this week: 0 of 1 free-agency claim (1 used)");
        String csv = mvc.perform(get(s("/brief/pool")).with(as(kaiba))).andReturn().getResponse().getContentAsString();
        assertThat(line(csv, "Card 12")).contains(",0,FORBIDDEN,,,,,,text");
        assertThat(line(csv, "Card 11")).contains(",1,LIMITED,,,,,yes,text");
        assertThat(line(csv, "Card 13")).contains(",0,,yes,,,,,text");   // soft-banned: 0, not a free agent
        assertThat(line(csv, "Card 10")).contains(",3,,,,,Kaiba,,text");
        assertThat(line(csv, "Card 2")).contains(",3,,,,,,yes,text");
    }

    private static String line(String csv, String card) {
        return csv.lines().filter(x -> x.contains("," + card + ",")).findFirst().orElseThrow();
    }

    @Test
    void aRosterDownloadsAsAYdkAndOutsidersGetNothing() throws Exception {
        draft();
        String rosters = mvc.perform(get(s("/rosters")).with(as(kaiba))).andReturn().getResponse().getContentAsString();
        String kaibaId = JsonPath.<java.util.List<String>>read(rosters, "$.players[?(@.displayName == 'Kaiba')].memberId").getFirst();
        String ydk = mvc.perform(get(s("/rosters/" + kaibaId + "/ydk")).with(as(yugi))).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"battle-citys-league-kaiba.ydk\""))
                .andReturn().getResponse().getContentAsString();
        // Card n's passcode is 999 + n here.
        assertThat(ydk.lines().toList()).containsSubsequence("#main", "#extra", "!side").contains("1001", "1004").doesNotContain("1000");
        mvc.perform(get(s("/rosters/nobody/ydk")).with(as(yugi))).andExpect(status().isNotFound());

        AppUser mai = users.save(new AppUser("Mai"));
        mvc.perform(get(s("/brief")).with(as(mai))).andExpect(status().isNotFound());
        mvc.perform(get(s("/brief/pool")).with(as(mai))).andExpect(status().isNotFound());
        mvc.perform(get(s("/rosters/" + kaibaId + "/ydk")).with(as(mai))).andExpect(status().isNotFound());
    }

    private void seat(long memberId, int seat, long seasonId) {
        jdbc.update("insert into season_player (season_id, league_id, league_member_id, seat) select ?, league_id, ?, ? from league_member where id = ?",
                seasonId, memberId, seat, memberId);
    }

    private void pick(AppUser user, String card, int overallPick) throws Exception {
        send(post(s("/draft/picks")), user, "{\"cardId\":" + cardId(card) + ",\"overallPick\":" + overallPick + "}").andExpect(status().isOk());
    }

    private long cardId(String name) {
        return jdbc.queryForObject("select id from card where name = ?", Long.class, name);
    }

    private void card(String name) {
        jdbc.update("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (array[(select coalesce(max(id), 0) + 1000 from card)]::bigint[], ?, 'Effect Monster', 'effect', 'Fiend', 'text', '2002-03-08', '{}', 'h')""",
                name);
    }

    private String l(String path) { return "/api/leagues/" + league + path; }
    private String s(String path) { return l("/seasons/" + season + path); }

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
