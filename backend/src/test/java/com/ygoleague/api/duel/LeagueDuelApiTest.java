package com.ygoleague.api.duel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.deck.DeckService;
import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.image.CardImageService;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

/**
 * League matches played on the site (YGO-192): started from the schedule by either player, decks held to the league's
 * deck check, the result recorded in the league when the match is decided, and games replayed when both agree. The
 * duel service is mocked: each started duel is ACTIVE until the test finishes it.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false",
        "app.duels.match-sweep.enabled=false", "app.notifications.synchronous=true", "app.results.auto-confirm.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class LeagueDuelApiTest {

    static final String[] NAMES = {"Ant", "Bee", "Cat", "Dog", "Eel", "Fox", "Gnu", "Hen", "Ibis", "Jay", "Kite", "Lynx", "Mole",
            "Newt", "Owl", "Pug", "Quail", "Rat", "Seal", "Toad"};

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeckService decks;
    @Autowired com.ygoleague.duels.Matches matches;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;

    AppUser yugi, kaiba, joey;
    String league, season, kaibaDeck, joeyDeck, joeyBadDeck;
    final Map<UUID, DuelServiceClient.Summary> duels = new ConcurrentHashMap<>();

    @BeforeEach
    void reset() throws Exception {
        jdbc.execute("""
                truncate match_report, duel_match, player_duel, notification, season_match, schedule_draw, stage, draft_queue, draft_pick,
                         draft, pool_change, pool_card, season_seat_draw, season_commissioner, season_rules, season_player, season,
                         league_invite, league_member, league, ban_list_entry, ban_list_revision, ban_list, card_print, card_text_version,
                         card, user_identity, app_user restart identity cascade""");
        duels.clear();
        for (String name : NAMES) {
            jdbc.update("""
                    insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                    values (array[(select coalesce(max(id), 0) + 1000 from card)]::bigint[], ?, 'Effect Monster', 'effect', 'Beast', 'text',
                            '2002-03-08', '{}', 'h')""", name);
        }
        when(service.configured()).thenReturn(true);
        when(service.start(any())).thenAnswer(i -> {
            UUID id = UUID.randomUUID();
            duels.put(id, new DuelServiceClient.Summary(id, "ACTIVE", null, 0));
            return id;
        });
        when(service.get(any())).thenAnswer(i -> duels.get((UUID) i.getArgument(0)));
        when(service.support(any())).thenAnswer(i -> new DuelServiceClient.Support(((java.util.Collection<Integer>) i.getArgument(0))
                .stream().map(p -> new DuelServiceClient.CardSupport(p, true, true)).toList(), List.of()));

        yugi = users.save(new AppUser("Yugi"));     // the owner: commissions, doesn't play
        kaiba = users.save(new AppUser("Kaiba"));
        joey = users.save(new AppUser("Joey"));
        league = read(send(post("/api/leagues"), yugi, "{\"name\":\"Battle City\",\"timeZone\":\"America/Chicago\"}"), "$.id");
        for (AppUser u : List.of(kaiba, joey)) {
            String code = read(send(post(l("/invites")), yugi, "{}"), "$.code");
            send(post("/api/invites/" + code + "/accept"), u, null).andExpect(status().isOk());
        }
        season = read(send(post(l("/seasons")), yugi, "{\"name\":\"S1\"}"), "$.id");
        long seasonId = jdbc.queryForObject("select id from season", Long.class);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P1', 'MEMBER' from season returning id", Long.class), 1, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Kaiba'", Long.class), 2, seasonId);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P3', 'MEMBER' from season returning id", Long.class), 3, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Joey'", Long.class), 4, seasonId);
        send(put(s("/draft/settings")), yugi, "{\"order\":\"SNAKE\",\"rounds\":[{\"fromRound\":1,\"toRound\":2,\"picksPerTurn\":1}]}").andExpect(status().isOk());
        // Master Rule 3, best of 3 (to a majority).
        send(put(s("/rules")), yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,"
                + "\"tcgCutoff\":\"2008-03-01\",\"masterRule\":3}").andExpect(status().isOk());
        send(post(s("/pool/generate")), yugi, null).andExpect(status().isOk());
        send(post(s("/draft/start")), yugi, null).andExpect(status().isOk());
        // Kaiba drafts Bee and Gnu, Joey Dog and Eel; the last twelve cards are shared, so everyone may play them.
        AppUser[] by = {yugi, kaiba, yugi, joey, joey, yugi, kaiba, yugi};
        for (int i = 1; i <= 8; i++) pick(by[i - 1], NAMES[i - 1], i);
        jdbc.update("update pool_card set shared = true where card_id in (select id from card where name = any(?))",
                (Object) java.util.Arrays.copyOfRange(NAMES, 8, 20));
        String shared = String.join("\n", java.util.Arrays.stream(NAMES, 8, 20).map(n -> "3 " + n).toList());
        kaibaDeck = editorDeck(kaiba, "Kaiba's", "3 Bee\n3 Gnu\n" + shared);
        joeyDeck = editorDeck(joey, "Joey's", "3 Dog\n3 Eel\n" + shared);
        joeyBadDeck = editorDeck(joey, "Joey's borrowed", "3 Bee\n3 Eel\n" + shared);   // Bee is Kaiba's
    }

    @Test
    void aLeagueMatchIsPlayedOnTheSiteAndItsResultRecorded() throws Exception {
        String match = kaibaJoey();
        assertThat((Object) scheduleMatch(kaiba, match, "$.canPlay")).isEqualTo(true);
        assertThat((Object) scheduleMatch(yugi, match, "$.canPlay")).as("the commissioner doesn't play it").isEqualTo(false);

        // A deck that breaks the league's deck check can't be played.
        start(joey, match, joeyBadDeck).andExpect(status().isBadRequest())
                .andExpect(r -> assertThat(r.getResponse().getContentAsString()).contains("league's deck check").contains("Bee"));
        // The play form shows the same check as the deck is chosen.
        String checkUrl = "/api/duels/matches/league/" + league + "/" + season + "/" + match + "/check?deck=";
        send(get(checkUrl + joeyBadDeck), joey, null).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0]").value(org.hamcrest.Matchers.containsString("Bee")));
        send(get(checkUrl + joeyDeck), joey, null).andExpect(jsonPath("$.length()").value(0));
        // Kaiba starts it: reserved for Joey, under the league's rules. Kaiba has named his roster, Joey hasn't (YGO-260).
        jdbc.update("update season_player set team_name = 'Kaiba Corp' where league_member_id in (select id from league_member where user_id = ?)",
                kaiba.getId());
        String code = read(start(kaiba, match, kaibaDeck).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.guest.name").value("Joey"))
                .andExpect(jsonPath("$.host.team").value("Kaiba Corp"))
                .andExpect(jsonPath("$.guest.team").doesNotExist())
                .andExpect(jsonPath("$.settings.bestOf").value(3))
                .andExpect(jsonPath("$.settings.masterRule").value(3))
                .andExpect(jsonPath("$.league.league").value("Battle City"))
                .andExpect(jsonPath("$.league.matchId").value(match)), "$.code");
        assertThat(jdbc.queryForObject("select title from notification where user_id = ? and kind = 'DUEL_INVITE'", String.class, joey.getId()))
                .isEqualTo("Kaiba wants to play your league match");
        // Either player starting it again lands in the same match.
        start(kaiba, match, kaibaDeck).andExpect(jsonPath("$.code").value(code));
        start(joey, match, null).andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.you").value(1));
        assertThat((Object) scheduleMatch(kaiba, match, "$.site.code")).isEqualTo(code);

        // Joey joins with a deck of his choice, which must pass too.
        join(joey, code, joeyBadDeck).andExpect(status().isBadRequest());
        join(joey, code, joeyDeck).andExpect(jsonPath("$.status").value("DECIDING"));
        // Under way, it isn't reported by hand.
        assertThat((Object) scheduleMatch(kaiba, match, "$.canReport")).isEqualTo(false);
        send(post(s("/matches/" + match + "/report")), joey, "{\"gamesA\":2,\"gamesB\":0}").andExpect(status().isConflict());

        // Kaiba wins two games: the match is over and the result is in the league, final.
        game(code, kaiba, joey, 0);
        // The duel screen shows each player's roster name under their name: never a deck's.
        String first = read(send(get("/api/duels/matches/" + code), kaiba, null), "$.games[0].duelId");
        send(get("/api/duels/" + first), kaiba, null)
                .andExpect(jsonPath("$.team").value("Kaiba Corp")).andExpect(jsonPath("$.opponentTeam").doesNotExist());
        send(get("/api/duels/" + first), joey, null)
                .andExpect(jsonPath("$.team").doesNotExist()).andExpect(jsonPath("$.opponentTeam").value("Kaiba Corp"));
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().rules().ruleset()).isEqualTo(DuelSpec.Ruleset.masterRule(3));
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.status").value("DECIDING"));
        assertThat((Object) scheduleMatch(kaiba, match, "$.result")).as("nothing recorded mid-match").isNull();
        game(code, joey, kaiba, 0);   // Joey lost, so he chooses
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.status").value("FINISHED"));
        assertThat((Object) scheduleMatch(joey, match, "$.result.status")).isEqualTo("CONFIRMED");
        assertThat(kaibaGames(match)).isEqualTo(List.of(2, 0));
        assertThat((Object) scheduleMatch(joey, match, "$.site.status")).isEqualTo("FINISHED");
        assertThat((Object) scheduleMatch(joey, match, "$.canPlay")).isEqualTo(false);
        start(joey, match, joeyDeck).andExpect(status().isConflict());
        send(post("/api/duels/matches/" + code + "/rematch"), kaiba, null).andExpect(status().isConflict());
    }

    @Test
    void leagueMatchesNeverExpire() throws Exception {
        // YGO-205: a league match's result belongs to the league, so it stays open however long it waits.
        String code = read(start(kaiba, kaibaJoey(), kaibaDeck), "$.code");
        jdbc.update("update duel_match set created_at = now() - interval '90 days', updated_at = now() - interval '90 days' where code = ?", code);
        assertThat(matches.stale()).isEmpty();
        assertThat(matches.expire(code)).isFalse();
        send(get("/api/duels/matches/" + code), joey, null).andExpect(jsonPath("$.status").value("OPEN"));
    }

    @Test
    void gamesBothPlayersAgreeOnAreReplayed() throws Exception {
        String match = kaibaJoey();
        String code = read(start(kaiba, match, kaibaDeck), "$.code");
        join(joey, code, joeyDeck);
        rps(code);
        send(post("/api/duels/matches/" + code + "/choose"), kaiba, "{\"goFirst\": true}").andExpect(jsonPath("$.status").value("PLAYING"));
        String first = duelId(code);

        // Kaiba's connection drops mid-game: he asks to replay it, Joey declines, then accepts when asked again.
        send(post("/api/duels/matches/" + code + "/replay"), kaiba, null)
                .andExpect(jsonPath("$.replay.by").value(0)).andExpect(jsonPath("$.replay.duel").value(first));
        send(post("/api/duels/matches/" + code + "/replay/answer"), kaiba, "{\"accept\": true}").andExpect(status().isConflict());
        send(post("/api/duels/matches/" + code + "/replay/answer"), joey, "{\"accept\": false}")
                .andExpect(jsonPath("$.status").value("PLAYING")).andExpect(jsonPath("$.replay").doesNotExist());
        send(post("/api/duels/matches/" + code + "/replay"), kaiba, null);
        send(post("/api/duels/matches/" + code + "/replay/answer"), joey, "{\"accept\": true}")
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.games[0].replayed").value(true))
                .andExpect(jsonPath("$.decision.method").value("RPS"));
        verify(service).delete(UUID.fromString(first));

        // Kaiba wins two games; the second ended badly, so they agree to replay it: the result is withdrawn.
        game(code, kaiba, joey, 0);
        game(code, joey, kaiba, 0);
        assertThat(kaibaGames(match)).isEqualTo(List.of(2, 0));
        send(post("/api/duels/matches/" + code + "/replay"), joey, null).andExpect(status().isOk());
        send(post("/api/duels/matches/" + code + "/replay/answer"), kaiba, "{\"accept\": true}")
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.hostWins").value(1));
        assertThat((Object) scheduleMatch(joey, match, "$.result")).isNull();
        assertThat(jdbc.queryForObject("select count(*) from match_report where status = 'SUPERSEDED'", Integer.class)).isEqualTo(1);

        // Joey wins the replay and the next; the new result is recorded.
        rps(code);
        send(post("/api/duels/matches/" + code + "/choose"), kaiba, "{\"goFirst\": true}");
        finish(duelId(code), 1);
        game(code, kaiba, joey, 1);   // Kaiba lost, so he chooses; Joey (the guest) wins
        assertThat(kaibaGames(match)).isEqualTo(List.of(1, 2));
    }

    @Test
    void decksChangeBetweenGames() throws Exception {
        String match = kaibaJoey();
        String code = read(start(kaiba, match, kaibaDeck), "$.code");
        join(joey, code, joeyDeck);
        String joeySided = editorDeck(joey, "Joey's sided", "2 Dog\n3 Eel\n" + String.join("\n",
                java.util.Arrays.stream(NAMES, 8, 20).map(n -> "3 " + n).toList()));
        // Before game 1 and between games, either player may switch to another deck that passes the league's check.
        send(post("/api/duels/matches/" + code + "/deck"), joey, "{\"deck\": \"" + joeyBadDeck + "\"}")
                .andExpect(status().isBadRequest());
        send(post("/api/duels/matches/" + code + "/deck"), joey, "{\"deck\": \"" + joeySided + "\"}")
                .andExpect(jsonPath("$.yourDeckId").value(joeySided)).andExpect(jsonPath("$.yourDeck").value(org.hamcrest.Matchers.containsString("sided")));
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.yourDeckId").value(kaibaDeck));
        // Not mid-game.
        rps(code);
        send(post("/api/duels/matches/" + code + "/choose"), kaiba, "{\"goFirst\": true}");
        send(post("/api/duels/matches/" + code + "/deck"), joey, "{\"deck\": \"" + joeyDeck + "\"}").andExpect(status().isConflict());
        // The game was played with the sided deck: 2 Dogs, so 41 cards.
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).hasSize(41);
        // Someone not in the match can't.
        send(post("/api/duels/matches/" + code + "/deck"), yugi, "{\"deck\": \"" + joeyDeck + "\"}").andExpect(status().isNotFound());
    }

    @Test
    void aResultEnteredMeanwhileStandsAndStopsTheMatch() throws Exception {
        String match = kaibaJoey();
        String code = read(start(kaiba, match, kaibaDeck), "$.code");
        join(joey, code, joeyDeck);
        rps(code);
        // A commissioner settles it while they're deciding who goes first: no more games, and the site match can't overwrite it.
        send(post(s("/matches/" + match + "/result")), yugi, "{\"gamesA\":1,\"gamesB\":2}").andExpect(status().is2xxSuccessful());
        send(post("/api/duels/matches/" + code + "/choose"), kaiba, "{\"goFirst\": true}").andExpect(status().isConflict());
        assertThat((Object) scheduleMatch(joey, match, "$.result.byCommissioner")).isEqualTo(true);
    }

    /** YGO-292: an archived league is read-only for its site matches too: no game started, no result recorded. */
    @Test
    void anArchivedLeaguesMatchStopsAndRecordsNothing() throws Exception {
        String match = kaibaJoey();
        String code = read(start(kaiba, match, kaibaDeck), "$.code");
        join(joey, code, joeyDeck);
        game(code, kaiba, joey, 0);
        jdbc.update("update league set archived_at = now()");
        send(post("/api/duels/matches/" + code + "/choose"), joey, "{\"goFirst\": true}").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from match_report", Integer.class)).isZero();
    }

    @Test
    void matchesOutsideALeagueKeepTheirRules() throws Exception {
        // A Player Duel can't ask for a league's every-game-played length, nor a best of 5.
        send(post("/api/duels/matches"), kaiba, "{\"deck\": \"" + kaibaDeck + "\", \"settings\": {\"bestOf\": 3, \"playAll\": true}}")
                .andExpect(status().isBadRequest());
        send(post("/api/duels/matches"), kaiba, "{\"deck\": \"" + kaibaDeck + "\", \"settings\": {\"bestOf\": 5}}")
                .andExpect(status().isBadRequest());
        // Settings stored before YGO-192 read as before.
        com.ygoleague.duels.Matches.Settings old = new tools.jackson.databind.json.JsonMapper()
                .readValue("{\"bestOf\": 3}", com.ygoleague.duels.Matches.Settings.class);
        assertThat(old.playAll()).isFalse();
    }

    // ---- helpers

    /** Plays one game: rock-paper-scissors if no loser chooses, {@code chooser} goes first, {@code winner} (0 host) wins. */
    void game(String code, AppUser chooser, AppUser other, int winner) throws Exception {
        String view = send(get("/api/duels/matches/" + code), chooser, null).andReturn().getResponse().getContentAsString();
        if (JsonPath.read(view, "$.decision.method").equals("RPS")) rps(code);
        send(post("/api/duels/matches/" + code + "/choose"), chooser, "{\"goFirst\": true}").andExpect(jsonPath("$.status").value("PLAYING"));
        finish(duelId(code), winner);
        send(get("/api/duels/matches/" + code), other, null).andExpect(status().isOk());
    }

    /** Rock-paper-scissors won by Kaiba. */
    void rps(String code) throws Exception {
        send(post("/api/duels/matches/" + code + "/play"), kaiba, "{\"hand\": \"ROCK\"}");
        send(post("/api/duels/matches/" + code + "/play"), joey, "{\"hand\": \"SCISSORS\"}");
    }

    String duelId(String code) throws Exception {
        return read(send(get("/api/duels/matches/" + code), kaiba, null), "$.duelId");
    }

    void finish(String duelId, int winner) {
        UUID id = UUID.fromString(duelId);
        duels.put(id, new DuelServiceClient.Summary(id, "FINISHED", new DuelResult(winner, DuelResult.Reason.LP, 1, 5, List.of(0, 8000)), 100));
    }

    ResultActions start(AppUser user, String match, String deck) throws Exception {
        return send(post("/api/duels/matches/league/" + league + "/" + season + "/" + match), user,
                deck == null ? "{}" : "{\"deck\": \"" + deck + "\"}");
    }

    ResultActions join(AppUser user, String code, String deck) throws Exception {
        return send(post("/api/duels/matches/" + code + "/join"), user, "{\"deck\": \"" + deck + "\"}");
    }

    /** The Kaiba v Joey match's id. */
    String kaibaJoey() throws Exception {
        String body = send(get(s("/schedule")), kaiba, null).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$.weeks[*].matches[?(@.b && ((@.a.name == 'Kaiba' && @.b.name == 'Joey') || (@.a.name == 'Joey' && @.b.name == 'Kaiba')))].id");
        return ids.getFirst();
    }

    /** A field of the match in the schedule, as {@code user} sees it. */
    Object scheduleMatch(AppUser user, String match, String path) throws Exception {
        String body = send(get(s("/schedule")), user, null).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(body, "$.weeks[*].matches[?(@.id == '" + match + "')]");
        try {
            return JsonPath.read(found.getFirst(), path);
        } catch (com.jayway.jsonpath.PathNotFoundException e) {
            return null;
        }
    }

    /** The recorded result's games as [Kaiba's, Joey's]. */
    List<Integer> kaibaGames(String match) throws Exception {
        String kaibaSide = (String) scheduleMatch(kaiba, match, "$.a.name");
        int a = (Integer) scheduleMatch(kaiba, match, "$.result.gamesA"), b = (Integer) scheduleMatch(kaiba, match, "$.result.gamesB");
        return "Kaiba".equals(kaibaSide) ? List.of(a, b) : List.of(b, a);
    }

    String editorDeck(AppUser owner, String name, String list) {
        CurrentUser u = new CurrentUser(owner.getId(), owner.getDisplayName(), null, "dev", "u" + owner.getId(), false);
        String id = decks.importDeck(name, null, list, u).id();
        return decks.deck(id, u).variants().getFirst().id();
    }

    void seat(long memberId, int seat, long seasonId) {
        jdbc.update("insert into season_player (season_id, league_id, league_member_id, seat) select ?, league_id, ?, ? from league_member where id = ?",
                seasonId, memberId, seat, memberId);
    }

    void pick(AppUser user, String card, int overallPick) throws Exception {
        long id = jdbc.queryForObject("select id from card where name = ?", Long.class, card);
        send(post(s("/draft/picks")), user, "{\"cardId\":" + id + ",\"overallPick\":" + overallPick + "}").andExpect(status().isOk());
    }

    String l(String path) { return "/api/leagues/" + league + path; }
    String s(String path) { return l("/seasons/" + season + path); }

    static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    ResultActions send(MockHttpServletRequestBuilder req, AppUser user, String body) throws Exception {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), false);
        req.with(csrf()).with(authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev")));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }
}
