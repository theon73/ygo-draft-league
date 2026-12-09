package com.ygoleague.api.deck;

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
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
 * Decks built for a league season (YGO-133): the season's pool (exceptions in, removals out), its soft bans and house
 * limits, and rosters (yours, someone else's, free agents) in the check and the search.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false", "app.notifications.synchronous=true"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class SeasonDeckApiTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CardImageService images;
    @MockitoBean DiscordWebhook discord;

    AppUser yugi, kaiba, joey;
    String league, season;

    @BeforeEach
    void reset() throws Exception {
        jdbc.execute("truncate deck_entry, deck_variant, deck, deck_folder, league_notification, draft_timer_change, draft_pause, "
                + "draft_queue, draft_pick, draft, pool_change, pool_card, season_seat_draw, season_commissioner, season_rules, "
                + "season_player, season, league_invite, league_member, ban_list_entry, ban_list_revision, ban_list, card_print, "
                + "card_text_version, card, league, user_identity, app_user restart identity cascade");
        for (int i = 1; i <= 10; i++) card("Card " + i, "2002-03-08");
        card("Gone", "2002-03-08");        // in the dated pool, then removed by hand
        card("Late Card", "2009-01-01");   // past the cutoff: an exception
        yugi = users.save(new AppUser("Yugi"));     // the owner: commissions, doesn't play
        kaiba = users.save(new AppUser("Kaiba"));
        joey = users.save(new AppUser("Joey"));     // not in the league
        league = read(send(post("/api/leagues"), yugi, "{\"name\":\"Battle City\",\"timeZone\":\"America/Chicago\"}"), "$.id");
        String code = read(send(post(l("/invites")), yugi, "{}"), "$.code");
        mvc.perform(post("/api/invites/" + code + "/accept").with(csrf()).with(as(kaiba))).andExpect(status().is2xxSuccessful());
        season = read(send(post(l("/seasons")), yugi, "{\"name\":\"S1\"}"), "$.id");

        long seasonId = jdbc.queryForObject("select id from season", Long.class);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P1', 'MEMBER' from season returning id", Long.class), 1, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Kaiba'", Long.class), 2, seasonId);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P3', 'MEMBER' from season returning id", Long.class), 3, seasonId);
        send(put(s("/draft/settings")), yugi, "{\"order\":\"SNAKE\",\"rounds\":[{\"fromRound\":1,\"toRound\":2,\"picksPerTurn\":1}]}").andExpect(status().is2xxSuccessful());
        send(put(s("/rules")), yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,\"tcgCutoff\":\"2008-03-01\"}")
                .andExpect(status().is2xxSuccessful());
        send(post(s("/pool/generate")), yugi, null).andExpect(status().is2xxSuccessful());
        send(post(s("/pool/cards")), yugi, "{\"cardId\":" + cardId("Late Card") + "}").andExpect(status().is2xxSuccessful());
        send(delete(s("/pool/cards/" + cardId("Gone"))), yugi, null).andExpect(status().is2xxSuccessful());
        send(patch(s("/pool/cards/" + cardId("Card 9"))), yugi, "{\"softBanned\":true}").andExpect(status().is2xxSuccessful());
        send(patch(s("/pool/cards/" + cardId("Card 10"))), yugi, "{\"maxPlayable\":1}").andExpect(status().is2xxSuccessful());

        // Snake, 2 rounds: P1, Kaiba, P3, P3, Kaiba, P1. Kaiba holds Card 2 and Card 5.
        send(post(s("/draft/start")), yugi, null).andExpect(status().is2xxSuccessful());
        pick(yugi, "Card 1", 1);
        pick(kaiba, "Card 2", 2);
        pick(yugi, "Card 3", 3);
        pick(yugi, "Card 4", 4);
        pick(kaiba, "Card 5", 5);
        pick(yugi, "Card 6", 6);
    }

    @Test
    void theSeasonsRulesAsADeckSeesThem() throws Exception {
        mvc.perform(get(s("/deck-rules")).with(as(kaiba))).andExpect(status().is2xxSuccessful())
                .andExpect(jsonPath("$.season").value("S1"))
                .andExpect(jsonPath("$.league").value("Battle City"))
                .andExpect(jsonPath("$.player").value(true))
                .andExpect(listAt("$.pool", ids("Card 1", "Card 2", "Card 3", "Card 4", "Card 5", "Card 6", "Card 7", "Card 8", "Card 9",
                        "Card 10", "Late Card")))
                .andExpect(listAt("$.mine", ids("Card 2", "Card 5")))
                .andExpect(jsonPath("$.others." + cardId("Card 1")).value("P1"))
                .andExpect(jsonPath("$.others." + cardId("Card 2")).doesNotExist())
                .andExpect(jsonPath("$.limits." + cardId("Card 9") + ".max").value(0))
                .andExpect(jsonPath("$.limits." + cardId("Card 9") + ".why").value("SOFT_BANNED"))
                .andExpect(jsonPath("$.limits." + cardId("Card 10") + ".max").value(1))
                .andExpect(jsonPath("$.limits." + cardId("Card 10") + ".why").value("LEAGUE_LIMIT"));
        // The owner commissions but doesn't play: no roster of their own.
        mvc.perform(get(s("/deck-rules")).with(as(yugi))).andExpect(jsonPath("$.player").value(false)).andExpect(listAt("$.mine", List.of()));
        mvc.perform(get(s("/deck-rules")).with(as(joey))).andExpect(status().isNotFound());
    }

    @Test
    void aSeasonDeckIsCheckedAgainstThePoolAndYourRoster() throws Exception {
        String deck = read(send(post("/api/decks"), kaiba, "{\"name\":\"Kaiba S1\",\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\"}"), "$.id");
        mvc.perform(get("/api/decks/" + deck).with(as(kaiba)))
                .andExpect(jsonPath("$.format.season.seasonId").value(season))
                .andExpect(jsonPath("$.format.season.name").value("S1"))
                .andExpect(jsonPath("$.format.season.league").value("Battle City"))
                .andExpect(jsonPath("$.format.season.player").value(true))
                .andExpect(jsonPath("$.format.season.newerSeason").doesNotExist())
                .andExpect(jsonPath("$.format.banListId").doesNotExist())
                .andExpect(jsonPath("$.format.unavailable").value(false));

        String main = Stream.of(entry("Card 2", 3), entry("Card 5", 1), entry("Card 1", 1), entry("Card 7", 1), entry("Late Card", 1),
                entry("Gone", 1), entry("Card 9", 1), entry("Card 10", 2)).collect(Collectors.joining(","));
        send(put("/api/decks/" + deck + "/cards"), kaiba, "{\"version\":0,\"main\":[" + main + "],\"extra\":[],\"side\":[]}")
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/decks/" + deck + "/check").with(as(kaiba))).andExpect(status().is2xxSuccessful())
                .andExpect(listAt("$[*].message", List.of(
                        "The Main Deck has 11 cards; it needs at least 40",
                        "Card 9 is soft-banned in S1",
                        "2 copies of Card 10; the league allows 1",
                        "Gone isn't in the S1 pool",
                        "Card 1 is on P1's roster",
                        "Not on your roster: Card 7, Late Card, Card 9, Card 10 (free agents: claim them to play them in league matches)")))
                .andExpect(listAt("$[*].kind", List.of("SIZE", "BAN_LIST", "COPIES", "POOL", "OWNERSHIP", "OWNERSHIP")));
        // Any other list is still a choice: no pool or roster then.
        mvc.perform(get("/api/decks/" + deck + "/check?format=false").with(as(kaiba)))
                .andExpect(listAt("$[*].message", List.of("The Main Deck has 11 cards; it needs at least 40")));

        // A duplicate keeps the season.
        String copy = read(send(post("/api/decks/" + deck + "/duplicate"), kaiba, null), "$.id");
        mvc.perform(get("/api/decks/" + copy).with(as(kaiba))).andExpect(jsonPath("$.format.season.seasonId").value(season));
    }

    @Test
    void someoneWhoDoesntPlayIsntCheckedForOwnership() throws Exception {
        String deck = read(send(post("/api/decks"), yugi, "{\"name\":\"Ideas\"}"), "$.id");
        send(put("/api/decks/" + deck + "/format"), yugi, "{\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\"}").andExpect(status().is2xxSuccessful());
        send(put("/api/decks/" + deck + "/cards"), yugi, "{\"version\":0,\"main\":[" + entry("Card 1", 1) + "," + entry("Gone", 1) + "],\"extra\":[],\"side\":[]}")
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/decks/" + deck).with(as(yugi))).andExpect(jsonPath("$.format.season.player").value(false));
        mvc.perform(get("/api/decks/" + deck + "/check").with(as(yugi)))
                .andExpect(listAt("$[*].kind", List.of("SIZE", "POOL")));
    }

    @Test
    void formatsAreASeasonOrAListAndOnlyYourLeaguesSeasons() throws Exception {
        String deck = read(send(post("/api/decks"), kaiba, "{\"name\":\"Deck\"}"), "$.id");
        send(put("/api/decks/" + deck + "/format"), kaiba, "{\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\",\"tcgCutoff\":\"2008-03-01\"}")
                .andExpect(status().isBadRequest());
        send(put("/api/decks/" + deck + "/format"), kaiba, "{\"leagueId\":\"" + league + "\"}").andExpect(status().isBadRequest());
        String joeys = read(send(post("/api/decks"), joey, "{\"name\":\"Mine\"}"), "$.id");
        send(put("/api/decks/" + joeys + "/format"), joey, "{\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\"}").andExpect(status().isNotFound());
        send(post("/api/decks"), joey, "{\"name\":\"Mine 2\",\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\"}").andExpect(status().isNotFound());

        // A deck naming a season of a league you're not in (you left it) keeps the link but shows nothing of it.
        jdbc.update("update deck set format_season_id = (select id from season) where name = 'Mine'");
        mvc.perform(get("/api/decks/" + joeys).with(as(joey)))
                .andExpect(jsonPath("$.format.unavailable").value(true))
                .andExpect(jsonPath("$.format.season").doesNotExist());
        mvc.perform(get("/api/decks/" + joeys + "/check").with(as(joey))).andExpect(status().is2xxSuccessful());

        // Clearing goes back to no format.
        send(put("/api/decks/" + deck + "/format"), kaiba, "{\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\"}").andExpect(status().is2xxSuccessful());
        send(put("/api/decks/" + deck + "/format"), kaiba, "{}").andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/decks/" + deck).with(as(kaiba))).andExpect(jsonPath("$.format").doesNotExist());

        mvc.perform(get("/api/decks/seasons").with(as(kaiba)))
                .andExpect(listAt("$[*].name", List.of("S1")))
                .andExpect(listAt("$[*].player", List.of(true)))
                .andExpect(listAt("$[*].current", List.of(true)));
        mvc.perform(get("/api/decks/seasons").with(as(joey))).andExpect(listAt("$[*].name", List.of()));
    }

    @Test
    void aPinnedDeckHearsOfANewerSeasonButStays() throws Exception {
        String deck = read(send(post("/api/decks"), kaiba, "{\"name\":\"Kaiba S1\",\"leagueId\":\"" + league + "\",\"seasonId\":\"" + season + "\"}"), "$.id");
        String s2 = read(send(post(l("/seasons")), yugi, "{\"name\":\"S2\"}"), "$.id");
        // S1 is being played, so a season set up for later doesn't take over.
        mvc.perform(get("/api/decks/" + deck).with(as(kaiba))).andExpect(jsonPath("$.format.season.newerSeason").doesNotExist());
        jdbc.update("update season set status = 'COMPLETE' where name = 'S1'");
        mvc.perform(get("/api/decks/" + deck).with(as(kaiba)))
                .andExpect(jsonPath("$.format.season.seasonId").value(season))
                .andExpect(jsonPath("$.format.season.newerSeasonId").value(s2))
                .andExpect(jsonPath("$.format.season.newerSeason").value("S2"));
    }

    @Test
    void thePoolSearchByHolder() throws Exception {
        mvc.perform(get(s("/pool/cards?holder=MINE")).with(as(kaiba))).andExpect(listAt("$.items[*].name", List.of("Card 2", "Card 5")));
        mvc.perform(get(s("/pool/cards?holder=FREE")).with(as(kaiba)))
                .andExpect(listAt("$.items[*].name", List.of("Card 10", "Card 7", "Card 8", "Card 9", "Late Card")));
        mvc.perform(get(s("/pool/cards?holder=MINE_OR_FREE")).with(as(kaiba))).andExpect(jsonPath("$.total").value(7))
                .andExpect(listAt("$.items[*].name", List.of("Card 2", "Card 5", "Card 10", "Card 7", "Card 8", "Card 9", "Late Card")));
        // Someone without a roster has no cards of their own.
        mvc.perform(get(s("/pool/cards?holder=MINE")).with(as(yugi))).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(s("/pool/cards?holder=MINE_OR_FREE")).with(as(yugi))).andExpect(jsonPath("$.total").value(5));
    }

    // ---- helpers ----

    private String entry(String card, int copies) {
        return "{\"cardId\":" + cardId(card) + ",\"copies\":" + copies + "}";
    }

    private List<Integer> ids(String... names) {
        return Stream.of(names).map(n -> (int) cardId(n)).sorted().toList();
    }

    private void seat(long memberId, int seat, long seasonId) {
        jdbc.update("insert into season_player (season_id, league_id, league_member_id, seat) select ?, league_id, ?, ? from league_member where id = ?",
                seasonId, memberId, seat, memberId);
    }

    private void pick(AppUser user, String card, int overallPick) throws Exception {
        send(post(s("/draft/picks")), user, "{\"cardId\":" + cardId(card) + ",\"overallPick\":" + overallPick + "}").andExpect(status().is2xxSuccessful());
    }

    private long cardId(String name) {
        return jdbc.queryForObject("select id from card where name = ?", Long.class, name);
    }

    private void card(String name, String tcgDate) {
        jdbc.update("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (array[(select coalesce(max(id), 0) + 1000 from card)]::bigint[], ?, 'Effect Monster', 'effect', 'Fiend', 'text', cast(? as date), '{}', 'h')""",
                name, tcgDate);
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
