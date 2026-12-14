package com.ygoleague.api.season;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.image.CardImageService;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.List;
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

/** Shared pool cards (YGO-174): everyone may play them; nobody drafts, claims or holds them. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class SharedCardsApiTest {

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
    void aSharedCardIsntDraftedOrClaimedAndEveryoneMayPlayIt() throws Exception {
        send(patch(s("/pool/cards/" + cardId("Card 7"))), yugi, "{\"shared\":true}").andExpect(status().isOk());
        send(post(s("/draft/start")), yugi, null).andExpect(status().isOk());
        send(post(s("/draft/picks")), yugi, "{\"cardId\":" + cardId("Card 7") + ",\"overallPick\":1}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Card 7 is shared: everyone may play it, so it isn't drafted"));
        for (int i = 1; i <= 6; i++) pick(i == 2 || i == 5 ? kaiba : yugi, "Card " + i, i);

        // Not a free agent, so it can't be claimed.
        String free = mvc.perform(get(s("/pool/cards")).param("available", "true").param("pageSize", "100").with(as(kaiba)))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(free, "$.items[*].name")).doesNotContain("Card 7").contains("Card 8");
        send(post(s("/free-agency/claims")), kaiba, "{\"claimCardId\":" + cardId("Card 7") + ",\"dropCardId\":" + cardId("Card 2") + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Card 7 is shared: everyone may play it without claiming it"));

        // Kaiba may play it in his decks as if he held it; it shows with his cards, not the free agents.
        String rules = mvc.perform(get(s("/deck-rules")).with(as(kaiba))).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Integer>>read(rules, "$.mine")).contains((int) cardId("Card 7"), (int) cardId("Card 2"));
        String mine = mvc.perform(get(s("/pool/cards")).param("holder", "MINE").with(as(kaiba))).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(mine, "$.items[*].name")).containsExactlyInAnyOrder("Card 2", "Card 5", "Card 7");
        String fa = mvc.perform(get(s("/pool/cards")).param("holder", "FREE").param("pageSize", "100").with(as(kaiba)))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(fa, "$.items[*].name")).doesNotContain("Card 7");

        // The AI files say so.
        String csv = mvc.perform(get(s("/brief/pool")).with(as(kaiba))).andReturn().getResponse().getContentAsString();
        assertThat(csv.lines().filter(x -> x.contains(",Card 7,")).findFirst().orElseThrow()).contains(",3,,,,yes,,,");
    }

    @Test
    void aHeldCardCantBeMadeShared() throws Exception {
        draft();
        send(patch(s("/pool/cards/" + cardId("Card 2"))), yugi, "{\"shared\":true,\"effectiveFromWeek\":0}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Card 2 is held by Kaiba: shared cards belong to nobody, so it has to be dropped or traded away first"));
        // Only commissioners change the pool.
        send(patch(s("/pool/cards/" + cardId("Card 8"))), kaiba, "{\"shared\":true,\"effectiveFromWeek\":1}").andExpect(status().isForbidden());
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
