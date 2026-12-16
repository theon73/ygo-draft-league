package com.ygoleague.api.season;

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
import java.util.ArrayList;
import java.util.HashMap;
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
 * A March 2017 league run end to end through the API (YGO-206), standing in for a manual walkthrough of the next
 * league's format: set up with the format's cutoff, its official ban list and Master Rule 3; a pool and a draft with
 * the card kinds 2008 didn't have (Synchro, Xyz, Pendulum, and their crossings); deck checks that put each in the right
 * deck and hold the ban list; a trade that moves an Extra Deck card between rosters; and a league match played on the
 * site to a recorded result, its duels started under Master Rule 3 with the right Main and Extra Decks.
 * <p>
 * The cards carry the catalog's real card and frame types for these kinds (as YGOPRODeck names them); passcodes are
 * made up. The duel service is mocked: the engine side of these summons is covered by the duel service's own tests.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false",
        "app.duels.match-sweep.enabled=false", "app.notifications.synchronous=true", "app.results.auto-confirm.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class League2017RehearsalTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeckService decks;
    @Autowired com.ygoleague.common.PublicIds ids;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;

    AppUser yugi, kaiba, joey;
    String league, season;
    /** Each card's passcode, by name. */
    final Map<String, Integer> passcodes = new HashMap<>();
    final Map<UUID, DuelServiceClient.Summary> duels = new ConcurrentHashMap<>();
    /** Filler monsters everyone may play (shared after the draft), so each deck reaches 40. */
    final List<String> fillers = new ArrayList<>();

    @BeforeEach
    void reset() throws Exception {
        jdbc.execute("""
                truncate match_report, duel_match, player_duel, notification, season_match, schedule_draw, stage, draft_queue, draft_pick,
                         draft, pool_change, pool_card, season_seat_draw, season_commissioner, season_rules, season_player, season,
                         league_invite, league_member, league, ban_list_entry, ban_list_revision, ban_list, card_print, card_text_version,
                         card, user_identity, app_user restart identity cascade""");
        duels.clear();
        passcodes.clear();
        fillers.clear();
        when(service.configured()).thenReturn(true);
        when(service.start(any())).thenAnswer(i -> {
            UUID id = UUID.randomUUID();
            duels.put(id, new DuelServiceClient.Summary(id, "ACTIVE", null, 0));
            return id;
        });
        when(service.get(any())).thenAnswer(i -> duels.get((UUID) i.getArgument(0)));
        when(service.support(any())).thenAnswer(i -> new DuelServiceClient.Support(((java.util.Collection<Integer>) i.getArgument(0))
                .stream().map(p -> new DuelServiceClient.CardSupport(p, true, true)).toList(), List.of("tcg-2017-03-31")));
    }

    @Test
    void aMarch2017LeagueFromSetupToARecordedMatch() throws Exception {
        // ---- The catalog: each kind of card the format has, with the catalog's card and frame types.
        card("Brionac, Dragon of the Ice Barrier", "Synchro Monster", "synchro", "2009-03-03");
        card("Clear Wing Synchro Dragon", "Synchro Monster", "synchro", "2015-02-06");
        card("Formula Synchron", "Synchro Tuner Monster", "synchro", "2010-02-16");
        card("Number 39: Utopia", "XYZ Monster", "xyz", "2011-08-09");
        card("Number 16: Shock Master", "XYZ Monster", "xyz", "2012-11-09");
        card("Thousand-Eyes Restrict", "Fusion Monster", "fusion", "2004-03-01");
        card("Odd-Eyes Pendulum Dragon", "Pendulum Effect Monster", "effect_pendulum", "2014-05-16");
        card("Luster Pendulum, the Dracoslayer", "Pendulum Tuner Effect Monster", "effect_pendulum", "2015-05-15");
        card("Odd-Eyes Meteorburst Dragon", "Synchro Pendulum Effect Monster", "synchro_pendulum", "2016-05-06");
        card("Odd-Eyes Rebellion Dragon", "XYZ Pendulum Effect Monster", "xyz_pendulum", "2015-11-13");
        card("Junk Synchron", "Tuner Monster", "effect", "2008-02-14");
        card("Effect Veiler", "Tuner Monster", "effect", "2010-02-16");
        card("Pendulum Call", "Spell Card", "spell", "2015-11-13");
        card("Decode Talker", "Link Monster", "link", "2017-08-03");   // after the cutoff: not in the pool
        card("Odd-Eyes Token", "Token", "token", "2015-01-01");         // tokens never are
        for (int i = 1; i <= 13; i++) {
            String name = "Filler " + i;
            card(name, i % 4 == 0 ? "Normal Tuner Monster" : "Effect Monster", i % 4 == 0 ? "normal" : "effect", "2012-01-01");
            fillers.add(name);
        }
        // The official March 2017 list, as importBanLists stores it (only the entries these cards meet).
        long list = jdbc.queryForObject("""
                insert into ban_list (official_key, name, effective_date) values ('tcg/2017-03-31', 'TCG March 2017', '2017-03-31')
                returning id""", Long.class);
        long revision = jdbc.queryForObject("insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'a') returning id",
                Long.class, list);
        ban(revision, "Number 16: Shock Master", "FORBIDDEN");
        ban(revision, "Brionac, Dragon of the Ice Barrier", "LIMITED");
        ban(revision, "Luster Pendulum, the Dracoslayer", "LIMITED");
        ban(revision, "Pendulum Call", "LIMITED");

        // ---- The league: Yugi commissions; Kaiba and Joey play, beside two placeholder seats.
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        joey = users.save(new AppUser("Joey"));
        league = read(send(post("/api/leagues"), yugi, "{\"name\":\"Heartland\",\"timeZone\":\"America/Chicago\"}"), "$.id");
        for (AppUser u : List.of(kaiba, joey)) {
            String code = read(send(post(l("/invites")), yugi, "{}"), "$.code");
            send(post("/api/invites/" + code + "/accept"), u, null).andExpect(status().isOk());
        }
        season = read(send(post(l("/seasons")), yugi, "{\"name\":\"March 2017\"}"), "$.id");
        long seasonId = jdbc.queryForObject("select id from season", Long.class);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P1', 'MEMBER' from season returning id", Long.class), 1, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Kaiba'", Long.class), 2, seasonId);
        seat(jdbc.queryForObject("insert into league_member (league_id, display_name, role) select league_id, 'P3', 'MEMBER' from season returning id", Long.class), 3, seasonId);
        seat(jdbc.queryForObject("select id from league_member where display_name = 'Joey'", Long.class), 4, seasonId);
        send(put(s("/draft/settings")), yugi, "{\"order\":\"SNAKE\",\"rounds\":[{\"fromRound\":1,\"toRound\":3,\"picksPerTurn\":1}]}")
                .andExpect(status().isOk());
        send(put(s("/rules")), yugi, "{\"startDate\":\"2030-01-07\",\"competitionFormat\":\"ROUND_ROBIN\",\"roundRobinCycles\":1,"
                + "\"tcgCutoff\":\"2017-03-31\",\"banListRevisionId\":" + revision + ",\"masterRule\":3,\"tradesPerWeek\":2}")
                .andExpect(status().isOk());
        send(get(s("/rules")), kaiba, null)
                .andExpect(jsonPath("$.format.tcgCutoff").value("2017-03-31"))
                .andExpect(jsonPath("$.format.banList.name").value("TCG March 2017"))
                .andExpect(jsonPath("$.format.masterRule").value(3));

        // ---- The pool: every card up to the cutoff, Extra Deck kinds included; not the later Link monster, nor tokens.
        send(post(s("/pool/generate")), yugi, null).andExpect(status().isOk());
        List<String> pool = jdbc.queryForList("select c.name from pool_card p join card c on c.id = p.card_id", String.class);
        assertThat(pool).contains("Brionac, Dragon of the Ice Barrier", "Number 39: Utopia", "Thousand-Eyes Restrict",
                "Odd-Eyes Meteorburst Dragon", "Odd-Eyes Rebellion Dragon", "Luster Pendulum, the Dracoslayer", "Number 16: Shock Master");
        assertThat(pool).doesNotContain("Decode Talker", "Odd-Eyes Token");

        // ---- The draft (snake, 3 rounds): Extra Deck cards are drafted like any other; a Forbidden card isn't draftable.
        send(post(s("/draft/start")), yugi, null).andExpect(status().isOk());
        send(post(s("/draft/picks")), yugi, "{\"cardId\":" + cardId("Number 16: Shock Master") + ",\"overallPick\":1}")
                .andExpect(status().is4xxClientError());
        String[][] picks = {
                {"P1", "Formula Synchron"}, {"Kaiba", "Brionac, Dragon of the Ice Barrier"}, {"P3", "Clear Wing Synchro Dragon"},
                {"Joey", "Luster Pendulum, the Dracoslayer"}, {"Joey", "Odd-Eyes Meteorburst Dragon"}, {"P3", "Pendulum Call"},
                {"Kaiba", "Number 39: Utopia"}, {"P1", "Thousand-Eyes Restrict"}, {"P1", "Junk Synchron"},
                {"Kaiba", "Odd-Eyes Pendulum Dragon"}, {"P3", "Effect Veiler"}, {"Joey", "Odd-Eyes Rebellion Dragon"}};
        for (int i = 0; i < picks.length; i++) {
            AppUser by = picks[i][0].equals("Kaiba") ? kaiba : picks[i][0].equals("Joey") ? joey : yugi;
            send(post(s("/draft/picks")), by, "{\"cardId\":" + cardId(picks[i][1]) + ",\"overallPick\":" + (i + 1) + "}")
                    .andExpect(status().isOk());
        }
        jdbc.update("update pool_card set shared = true where card_id in (select id from card where name like 'Filler %')");

        // ---- Decks: an editor deck sorts each kind into its deck (Synchro, Xyz and their Pendulum crossings to the Extra
        // Deck; Pendulum monsters, the Tuner among them, stay in the Main Deck).
        String kaibaDeck = deck(kaiba, "Kaiba's Odd-Eyes", "3 Odd-Eyes Pendulum Dragon\n1 Brionac, Dragon of the Ice Barrier\n3 Number 39: Utopia\n");
        assertThat(sections(kaibaDeck)).containsEntry("Odd-Eyes Pendulum Dragon", "MAIN")
                .containsEntry("Brionac, Dragon of the Ice Barrier", "EXTRA").containsEntry("Number 39: Utopia", "EXTRA");
        String joeyDeck = deck(joey, "Joey's Dracoslayers",
                "1 Luster Pendulum, the Dracoslayer\n3 Odd-Eyes Meteorburst Dragon\n3 Odd-Eyes Rebellion Dragon\n");
        assertThat(sections(joeyDeck)).containsEntry("Luster Pendulum, the Dracoslayer", "MAIN")
                .containsEntry("Odd-Eyes Meteorburst Dragon", "EXTRA").containsEntry("Odd-Eyes Rebellion Dragon", "EXTRA");

        // The league's deck check: both pass; a Limited card twice, or another player's card, doesn't.
        String match = kaibaJoey();
        assertThat(check(kaiba, match, kaibaDeck)).isEmpty();
        assertThat(check(joey, match, joeyDeck)).isEmpty();
        String twoBrionac = deck(kaiba, "Two Brionac", "3 Odd-Eyes Pendulum Dragon\n2 Brionac, Dragon of the Ice Barrier\n");
        assertThat(check(kaiba, match, twoBrionac)).anyMatch(p -> p.contains("Brionac"));
        String borrowed = deck(joey, "Joey's borrowed Utopia", "1 Luster Pendulum, the Dracoslayer\n1 Number 39: Utopia\n");
        assertThat(check(joey, match, borrowed)).anyMatch(p -> p.contains("Utopia"));

        // ---- A trade moves an Extra Deck card: Kaiba's Utopia for Joey's Rebellion Dragon. The check follows the rosters.
        String offer = read(send(post(s("/trades/offers")), kaiba, "{\"toMemberId\":\"" + memberId("Joey") + "\",\"give\":"
                + cards("Number 39: Utopia") + ",\"get\":" + cards("Odd-Eyes Rebellion Dragon") + "}").andExpect(status().isCreated()), "$.id");
        send(post(s("/trades/offers/" + offer + "/accept")), joey, "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXECUTED"));
        assertThat(check(joey, match, borrowed)).isEmpty();
        assertThat(check(kaiba, match, kaibaDeck)).anyMatch(p -> p.contains("Utopia"));
        assertThat(check(joey, match, joeyDeck)).anyMatch(p -> p.contains("Rebellion"));
        kaibaDeck = deck(kaiba, "Kaiba's after the trade",
                "3 Odd-Eyes Pendulum Dragon\n1 Brionac, Dragon of the Ice Barrier\n1 Odd-Eyes Rebellion Dragon\n");
        joeyDeck = deck(joey, "Joey's after the trade",
                "1 Luster Pendulum, the Dracoslayer\n3 Odd-Eyes Meteorburst Dragon\n1 Number 39: Utopia\n");
        assertThat(check(kaiba, match, kaibaDeck)).isEmpty();
        assertThat(check(joey, match, joeyDeck)).isEmpty();

        // ---- The league match, played on the site: Master Rule 3, best of 3, each player's Extra Deck sent with their deck.
        String code = read(send(post(play(match)), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.masterRule").value(3))
                .andExpect(jsonPath("$.settings.bestOf").value(3)), "$.code");
        send(post("/api/duels/matches/" + code + "/join"), joey, "{\"deck\": \"" + joeyDeck + "\"}").andExpect(status().isOk());
        send(post("/api/duels/matches/" + code + "/play"), kaiba, "{\"hand\": \"ROCK\"}");
        send(post("/api/duels/matches/" + code + "/play"), joey, "{\"hand\": \"SCISSORS\"}");
        send(post("/api/duels/matches/" + code + "/choose"), kaiba, "{\"goFirst\": true}").andExpect(jsonPath("$.status").value("PLAYING"));
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().rules().ruleset()).isEqualTo(DuelSpec.Ruleset.MR3);
        DuelSpec.Deck host = spec.getValue().players().get(0).deck(), guest = spec.getValue().players().get(1).deck();
        assertThat(host.extra()).containsExactlyInAnyOrder(code("Brionac, Dragon of the Ice Barrier"), code("Odd-Eyes Rebellion Dragon"));
        assertThat(host.main()).contains(code("Odd-Eyes Pendulum Dragon")).hasSize(42);
        assertThat(guest.extra()).containsExactlyInAnyOrder(code("Odd-Eyes Meteorburst Dragon"), code("Odd-Eyes Meteorburst Dragon"),
                code("Odd-Eyes Meteorburst Dragon"), code("Number 39: Utopia"));
        assertThat(guest.main()).contains(code("Luster Pendulum, the Dracoslayer")).hasSize(40);

        // Kaiba wins two games; the league has the result, final, at once.
        finish(code, 0);
        send(post("/api/duels/matches/" + code + "/choose"), joey, "{\"goFirst\": true}").andExpect(jsonPath("$.status").value("PLAYING"));
        finish(code, 0);
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.winner").value(0));
        assertThat(kaibaGames(match)).containsExactly(2, 0);
    }

    // ---- helpers

    void card(String name, String cardType, String frameType, String tcgDate) {
        int passcode = 10_000_000 + passcodes.size();
        passcodes.put(name, passcode);
        jdbc.update("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (array[?]::bigint[], ?, ?, ?, 'Dragon', 'text', ?::date, '{}', ?)""", passcode, name, cardType, frameType, tcgDate, name);
    }

    int code(String name) {
        return passcodes.get(name);
    }

    long cardId(String name) {
        return jdbc.queryForObject("select id from card where name = ?", Long.class, name);
    }

    void ban(long revision, String name, String status) {
        jdbc.update("insert into ban_list_entry (revision_id, card_id, status) values (?, ?, ?)", revision, cardId(name), status);
    }

    void seat(long memberId, int seat, long seasonId) {
        jdbc.update("insert into season_player (season_id, league_id, league_member_id, seat) select ?, league_id, ?, ? from league_member where id = ?",
                seasonId, memberId, seat, memberId);
    }

    /** An editor deck of {@code owner}'s: {@code list} plus three of every filler (39 Main Deck cards before the list's). */
    String deck(AppUser owner, String name, String list) {
        String full = list + String.join("\n", fillers.stream().map(f -> "3 " + f).toList());
        String id = decks.importDeck(name, null, full, user(owner)).id();
        return decks.deck(id, user(owner)).variants().getFirst().id();
    }

    /** Which section each card of a deck's variant landed in, by name. */
    Map<String, String> sections(String variant) {
        Map<String, String> out = new HashMap<>();
        jdbc.query("select c.name, e.section from deck_entry e join card c on c.id = e.card_id where e.variant_id = ?",
                rs -> { out.put(rs.getString(1), rs.getString(2)); },
                ids.decode(com.ygoleague.common.PublicIdType.DECK_VARIANT, variant).orElseThrow());
        return out;
    }

    /** The league's deck check of {@code deck} for {@code user} in {@code match}: its problems, empty when it passes. */
    List<String> check(AppUser user, String match, String deck) throws Exception {
        return JsonPath.read(send(get(play(match) + "/check?deck=" + deck), user, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$");
    }

    String cards(String... names) {
        return "[" + String.join(",", java.util.Arrays.stream(names).map(n -> "{\"kind\":\"CARD\",\"cardId\":" + cardId(n) + "}").toList()) + "]";
    }

    String memberId(String name) throws Exception {
        List<String> ids = JsonPath.read(send(get(s("")), yugi, null).andReturn().getResponse().getContentAsString(),
                "$.participants[?(@.displayName == '" + name + "')].memberId");
        return ids.getFirst();
    }

    /** The game being played ends: {@code winner} 0 the host (Kaiba), 1 the guest. */
    void finish(String code, int winner) throws Exception {
        UUID id = UUID.fromString(read(send(get("/api/duels/matches/" + code), kaiba, null), "$.duelId"));
        duels.put(id, new DuelServiceClient.Summary(id, "FINISHED", new DuelResult(winner, DuelResult.Reason.LP, 1, 5, List.of(0, 8000)), 100));
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(status().isOk());
    }

    String play(String match) {
        return "/api/duels/matches/league/" + league + "/" + season + "/" + match;
    }

    /** The Kaiba v Joey match's id. */
    String kaibaJoey() throws Exception {
        String body = send(get(s("/schedule")), kaiba, null).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$.weeks[*].matches[?(@.b && ((@.a.name == 'Kaiba' && @.b.name == 'Joey') || (@.a.name == 'Joey' && @.b.name == 'Kaiba')))].id");
        return ids.getFirst();
    }

    /** The recorded result's games as [Kaiba's, Joey's]. */
    List<Integer> kaibaGames(String match) throws Exception {
        String body = send(get(s("/schedule")), kaiba, null).andReturn().getResponse().getContentAsString();
        Map<String, Object> m = JsonPath.<List<Map<String, Object>>>read(body, "$.weeks[*].matches[?(@.id == '" + match + "')]").getFirst();
        int a = JsonPath.read(m, "$.result.gamesA"), b = JsonPath.read(m, "$.result.gamesB");
        return "Kaiba".equals(JsonPath.read(m, "$.a.name")) ? List.of(a, b) : List.of(b, a);
    }

    CurrentUser user(AppUser u) {
        return new CurrentUser(u.getId(), u.getDisplayName(), null, "dev", "u" + u.getId(), false);
    }

    String l(String path) { return "/api/leagues/" + league + path; }
    String s(String path) { return l("/seasons/" + season + path); }

    static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    ResultActions send(MockHttpServletRequestBuilder req, AppUser user, String body) throws Exception {
        CurrentUser principal = user(user);
        req.with(csrf()).with(authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev")));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }
}
