package com.ygoleague.league;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.image.CardImageService;
import com.ygoleague.notify.DiscordWebhook;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Deleting a league (YGO-103): outright with no results, archived (read-only) with one, and nothing left behind.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false",
        "app.notifications.synchronous=true", "app.results.auto-confirm.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class LeagueDeletionTest {

    static final String WEBHOOK = "https://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyzABCD-_0123";
    static final String CALENDAR = "\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,\"tcgCutoff\":\"2008-03-01\"";

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CardImageService images;
    @MockitoBean DiscordWebhook discord;

    AppUser yugi, kaiba, joey;
    String league, season, other;

    @BeforeEach
    void reset() throws Exception {
        jdbc.execute("truncate notification, site_invite, match_report, playoff_seed, season_match, schedule_draw, stage, trade_thread_read, trade_message, "
                + "trade_offer_asset, trade_offer, trade_thread, season_transaction_allowance, season_transaction_line, season_transaction, "
                + "league_notification, draft_timer_change, draft_pause, draft_queue, draft_pick, draft, pool_change, pool_card, season_seat_draw, season_commissioner, season_rules, season_player, season, "
                + "league_invite, league_member, ban_list_entry, ban_list_revision, ban_list, card_print, card_text_version, card, "
                + "league, user_identity, app_user restart identity cascade");
        for (int i = 1; i <= 20; i++) card("Card " + i);
        org.mockito.Mockito.when(discord.post(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DiscordWebhook.Delivery(true, 204, null));
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        joey = users.save(new AppUser("Joey"));
        // Another of Yugi's leagues, with a season: must come through untouched.
        other = read(send(post("/api/leagues"), yugi, "{\"name\":\"Duelist Kingdom\",\"timeZone\":\"UTC\"}"), "$.id");
        send(post("/api/leagues/" + other + "/seasons"), yugi, "{\"name\":\"Other S1\"}").andExpect(status().isCreated());

        league = read(send(post("/api/leagues"), yugi, "{\"name\":\"Battle City\",\"timeZone\":\"America/Chicago\"}"), "$.id");
        for (AppUser u : List.of(kaiba, joey)) {
            String code = read(send(post(l("/invites")), yugi, "{}"), "$.code");
            mvc.perform(post("/api/invites/" + code + "/accept").with(csrf()).with(as(u))).andExpect(status().isOk());
        }
        season = read(send(post(l("/seasons")), yugi, "{\"name\":\"S1\"}"), "$.id");
        long seasonId = jdbc.queryForObject("select id from season where name = 'S1'", Long.class);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P1', 'MEMBER' from season where id = ? returning id", Long.class, seasonId), 1, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Kaiba'", Long.class), 2, seasonId);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P3', 'MEMBER' from season where id = ? returning id", Long.class, seasonId), 3, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Joey'", Long.class), 4, seasonId);
        send(put(s("/draft/settings")), yugi, "{\"order\":\"SNAKE\",\"rounds\":[{\"fromRound\":1,\"toRound\":2,\"picksPerTurn\":1}]}").andExpect(status().isOk());
        send(put(s("/rules")), yugi, "{\"startDate\":\"2030-01-07\"," + CALENDAR + ",\"freeAgencyPerWeek\":1,\"tradesPerWeek\":1}").andExpect(status().isOk());
        send(post(s("/pool/generate")), yugi, null).andExpect(status().isOk());
        send(post(s("/draft/start")), yugi, null).andExpect(status().isOk());
        AppUser[] by = {yugi, kaiba, yugi, joey, joey, yugi, kaiba, yugi};
        for (int i = 1; i <= 8; i++) pick(by[i - 1], "Card " + i, i);

        // A trade offer with a message, Discord settings, an open invite, a site invite and a custom ban list.
        send(post(s("/trades/offers")), kaiba, "{\"toMemberId\":\"" + memberId("Joey") + "\",\"give\":" + cards("Card 2")
                + ",\"get\":" + cards("Card 4") + ",\"message\":\"Swap?\"}").andExpect(status().isCreated());
        mvc.perform(get(s("/trades/threads/" + memberId("Kaiba"))).with(as(joey))).andExpect(status().isOk());   // marks it read
        send(put(l("/notifications")), yugi, "{\"webhookUrl\":\"" + WEBHOOK + "\",\"events\":[\"RESULTS\"]}").andExpect(status().isOk());
        read(send(post(l("/invites")), yugi, "{}"), "$.code");
        AppUser mai = users.save(new AppUser("Mai"));
        jdbc.update("insert into site_invite (league_id, inviter_id, invitee_id) select id, ?, ? from league where name = 'Battle City'", yugi.getId(), mai.getId());
        long list = jdbc.queryForObject("insert into ban_list (league_id, name) select id, 'House list' from league where name = 'Battle City' returning id", Long.class);
        long rev = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, created_by, content_hash) values (?, 1, ?, 'h') returning id", Long.class, list, yugi.getId());
        jdbc.update("insert into ban_list_entry (revision_id, card_id, status) values (?, ?, 'FORBIDDEN')", rev, cardId("Card 20"));
    }

    @Test
    void withoutResultsTheLeagueAndEverythingUnderItIsDeleted() throws Exception {
        mvc.perform(get(l("")).with(as(yugi))).andExpect(jsonPath("$.keptOnDelete").value(false)).andExpect(jsonPath("$.archivedAt").isEmpty());
        send(delete(l("")), kaiba, null).andExpect(status().isForbidden());   // only the owner

        send(delete(l("")), yugi, null).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("DELETED"));

        mvc.perform(get(l("")).with(as(yugi))).andExpect(status().isNotFound());
        mvc.perform(get("/api/leagues").with(as(kaiba))).andExpect(jsonPath("$.length()").value(0));
        Assertions.assertEquals(List.of("Duelist Kingdom"), jdbc.queryForList("select name from league", String.class));
        Assertions.assertEquals(List.of("Other S1"), jdbc.queryForList("select name from season", String.class));
        for (String table : List.of("draft", "draft_pick", "pool_card", "season_player", "season_match", "stage", "season_transaction",
                "season_transaction_line", "trade_offer", "trade_offer_asset", "trade_thread", "trade_message", "trade_thread_read",
                "league_notification", "league_invite", "site_invite", "ban_list", "ban_list_revision", "ban_list_entry")) {
            Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from " + table, Integer.class), table);
        }
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from league_member", Integer.class));   // Yugi in the other league
    }

    @Test
    void withAResultTheLeagueIsArchivedReadOnly() throws Exception {
        String match = JsonPath.<List<String>>read(mvc.perform(get(s("/schedule")).with(as(kaiba))).andReturn().getResponse().getContentAsString(),
                "$.weeks[*].matches[?(@.a.name == 'Kaiba' || @.b.name == 'Kaiba')].id").getFirst();
        send(post(s("/matches/" + match + "/report")), kaiba, "{\"gamesA\":2,\"gamesB\":0}").andExpect(status().isNoContent());
        mvc.perform(get(l("")).with(as(yugi))).andExpect(jsonPath("$.keptOnDelete").value(true));
        String inviteCode = read(send(post(l("/invites")), yugi, "{}"), "$.code");

        send(delete(l("")), yugi, null).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ARCHIVED"));

        // Its members still see it, flagged, with everything in it.
        mvc.perform(get(l("")).with(as(joey))).andExpect(status().isOk()).andExpect(jsonPath("$.archivedAt").isNotEmpty());
        mvc.perform(get("/api/leagues").with(as(joey))).andExpect(jsonPath("$[0].archivedAt").isNotEmpty());
        mvc.perform(get(s("/standings")).with(as(joey))).andExpect(status().isOk());
        // ...without buttons: no reporting, confirming or commissioning.
        mvc.perform(get(s("/schedule")).with(as(joey)))
                .andExpect(jsonPath("$.weeks[*].matches[?(@.canReport == true || @.canConfirm == true || @.canEnter == true)]").isEmpty());
        mvc.perform(get(s("")).with(as(yugi))).andExpect(jsonPath("$.canManage").value(false));
        mvc.perform(get(s("/trades/threads/" + memberId("Kaiba"))).with(as(joey))).andExpect(status().isOk());
        // Outsiders still get the same 404 as for any league.
        mvc.perform(get(l("")).with(as(users.save(new AppUser("Mako"))))).andExpect(status().isNotFound());

        // Nothing can change: league, season, draft, trades, results, deleting it again.
        send(patch(l("")), yugi, "{\"timeZone\":\"UTC\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(ArchivedLeagueGuard.MESSAGE));
        send(post(l("/invites")), yugi, "{}").andExpect(status().isConflict());
        send(post(s("/matches/" + match + "/confirm")), joey, null).andExpect(status().isConflict());
        send(post(s("/trades/threads/" + memberId("Kaiba") + "/messages")), joey, "{\"text\":\"hi\"}").andExpect(status().isConflict());
        send(post(l("/seasons")), yugi, "{\"name\":\"S2\"}").andExpect(status().isConflict());
        send(delete(l("")), yugi, null).andExpect(status().isConflict());
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from match_report", Integer.class));

        // Invite links stop working; the pending site invite closes; nothing is waiting on anyone.
        mvc.perform(post("/api/invites/" + inviteCode + "/accept").with(csrf()).with(as(users.save(new AppUser("Rex"))))).andExpect(status().isGone());
        Assertions.assertEquals("CLOSED", jdbc.queryForObject("select status from site_invite", String.class));
        mvc.perform(get("/api/me/needs-you").with(as(joey))).andExpect(jsonPath("$.length()").value(0));

        // The other league is unaffected.
        send(post("/api/leagues/" + other + "/seasons"), yugi, "{\"name\":\"Other S2\"}").andExpect(status().isCreated());
    }

    /**
     * Every table that (through any chain of foreign keys) hangs off a league must be deleted by
     * {@link LeagueDeletion#PURGE} or cascade, or deleting a league fails, or leaves rows behind. Gauntlets are the one
     * exception: their {@code ban_list_revision_id} only ever held official lists (YGO-43; none at all since YGO-53),
     * never a league's own. Links that set themselves to null (a deck's format naming a league's list, YGO-130) neither
     * block the delete nor leave rows under the league, so they aren't followed.
     */
    @Test
    void thePurgeCoversEveryTableUnderALeague() {
        List<String> under = jdbc.queryForList("""
                with recursive dep(tbl) as (
                    select 'league'::regclass
                    union
                    select c.conrelid::regclass from pg_constraint c join dep on c.confrelid = dep.tbl
                    where c.contype = 'f' and c.confdeltype not in ('c', 'n') and c.conrelid <> c.confrelid and c.conrelid <> 'gauntlet'::regclass)
                select tbl::text from dep where tbl::text <> 'league' order by 1""", String.class);
        String purge = String.join("\n", LeagueDeletion.PURGE);
        for (String table : under) {
            Assertions.assertTrue(purge.contains("delete from " + table + " "), "LeagueDeletion.PURGE doesn't delete " + table);
        }
    }

    private String cards(String... names) {
        return "[" + String.join(",", java.util.Arrays.stream(names).map(n -> "{\"kind\":\"CARD\",\"cardId\":" + cardId(n) + "}").toList()) + "]";
    }

    private String memberId(String name) throws Exception {
        return JsonPath.read(mvc.perform(get(s("")).with(as(yugi))).andReturn().getResponse().getContentAsString(),
                "$.participants[?(@.displayName == '" + name + "')].memberId").toString().replaceAll("[\\[\\]\"]", "");
    }

    private void notifyOn(String... events) throws Exception {
        String list = String.join(",", java.util.Arrays.stream(events).map(e -> "\"" + e + "\"").toList());
        send(put(l("/notifications")), yugi, "{\"webhookUrl\":\"" + WEBHOOK + "\",\"events\":[" + list + "]}").andExpect(status().isOk());
    }

    private List<String> posts() {
        var captor = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(discord, org.mockito.Mockito.atLeast(0))
                .post(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(), captor.capture(), org.mockito.ArgumentMatchers.any());
        return captor.getAllValues();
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
