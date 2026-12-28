package com.ygoleague.api.duel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.duels.Matches;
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
 * Gauntlet duels (YGO-149): a challenge to another player of the Gauntlet, both with their Gauntlet decks; each game
 * recorded as a confirmed result as it ends, a walkover when the other player left or forfeited; "Play again". The duel
 * service is mocked: each started duel is ACTIVE until the test finishes it.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false",
        "app.duels.match-sweep.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class GauntletDuelApiTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PublicIds ids;
    @Autowired Matches matches;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.ygoleague.inbox.InboxEvents inboxEvents;

    AppUser yugi, kaiba, joey, mai;
    String gauntlet, kaibaPlayer, joeyPlayer;
    long yugiP, kaibaP;
    final Map<UUID, DuelServiceClient.Summary> duels = new ConcurrentHashMap<>();

    @BeforeEach
    void reset() {
        jdbc.execute("""
                truncate gauntlet_match_report, gauntlet_match, duel_match, player_duel, notification, gauntlet_extra_card, gauntlet_offer,
                         gauntlet_player, gauntlet, card, user_identity, app_user restart identity cascade""");
        duels.clear();
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        joey = users.save(new AppUser("Joey"));
        mai = users.save(new AppUser("Mai"));
        long magician = card("Dark Magician", 46986414), dragon = card("Blue-Eyes White Dragon", 89631139);
        when(service.configured()).thenReturn(true);
        when(service.start(any())).thenAnswer(i -> {
            UUID id = UUID.randomUUID();
            duels.put(id, new DuelServiceClient.Summary(id, "ACTIVE", null, 0));
            return id;
        });
        when(service.get(any())).thenAnswer(i -> duels.get((UUID) i.getArgument(0)));
        when(service.support(any())).thenAnswer(i -> new DuelServiceClient.Support(((java.util.Collection<Integer>) i.getArgument(0))
                .stream().map(p -> new DuelServiceClient.CardSupport(p, true, true)).toList(), List.of("tcg-2008-03-01")));
        // Battle City is still drafting: Yugi and Kaiba are done, Joey isn't.
        long g = jdbc.queryForObject("""
                insert into gauntlet (owner_user_id, name, tcg_cutoff, join_code, status) values (?, 'Battle City', '2008-03-01', 'bc', 'OPEN')
                returning id""", Long.class, yugi.getId());
        gauntlet = ids.encode(PublicIdType.GAUNTLET, g);
        yugiP = player(g, yugi, true, magician);
        kaibaP = player(g, kaiba, true, dragon);
        long joeyP = player(g, joey, false, magician);
        kaibaPlayer = ids.encode(PublicIdType.GAUNTLET_PLAYER, kaibaP);
        joeyPlayer = ids.encode(PublicIdType.GAUNTLET_PLAYER, joeyP);
    }

    @Test
    void aChallengeIsPlayedRecordedAndPlayedAgain() throws Exception {
        // Standard rules whatever is asked: no ban list, the duel's own LP.
        String code = challenge(yugi, kaibaPlayer, "{\"startingLp\": 4000, \"banList\": 9}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.challenge").value(true))
                .andExpect(jsonPath("$.gauntlet.name").value("Battle City"))
                .andExpect(jsonPath("$.guest.name").value("Kaiba"))
                .andExpect(jsonPath("$.settings.bestOf").value(1))
                .andExpect(jsonPath("$.settings.startingLp").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        code = JsonPath.read(code, "$.code");
        Map<String, Object> note = jdbc.queryForMap("select title, detail, link from notification where user_id = ? and kind = 'DUEL_INVITE'", kaiba.getId());
        assertThat(note.get("title")).isEqualTo("Yugi challenged you to a Gauntlet duel");
        assertThat(note.get("detail")).isEqualTo("Battle City: Best of 1 · rock-paper-scissors");
        // Only Kaiba can accept it; anyone else with the link may watch it (YGO-193).
        send(get("/api/duels/matches/" + code), mai, null).andExpect(status().isOk()).andExpect(jsonPath("$.you").doesNotExist());
        send(post("/api/duels/matches/" + code + "/join"), mai, "{\"deck\": \"x\"}").andExpect(status().isNotFound());
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.you").value(1))
                .andExpect(jsonPath("$.yourDeck").value(org.hamcrest.Matchers.startsWith("Kaiba - Gauntlet ")));

        // Kaiba accepts: no deck to choose.
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{}").andExpect(jsonPath("$.status").value("DECIDING"));
        play(yugi, code, "ROCK");
        play(kaiba, code, "SCISSORS");
        send(post("/api/duels/matches/" + code + "/choose"), yugi, "{\"goFirst\": true}").andExpect(jsonPath("$.status").value("PLAYING"));
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(0).deck().main()).containsExactly(46986414, 46986414, 46986414);
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(89631139, 89631139, 89631139);
        assertThat(spec.getValue().rules().startingLp()).as("not the 4000 asked for").isEqualTo(8000);

        // Kaiba wins: it's in the Gauntlet's results at once, confirmed, once however often it's looked at.
        String duel = duelId(code);
        finish(duel, 1, DuelResult.Reason.LP);
        send(get("/api/duels/matches/" + code), yugi, null).andExpect(jsonPath("$.status").value("FINISHED"));
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.winner").value(1));
        send(get("/api/gauntlets/" + gauntlet + "/results"), yugi, null)
                .andExpect(jsonPath("$.matches.length()").value(1))
                .andExpect(jsonPath("$.matches[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.matches[0].inApp").value(true))
                .andExpect(jsonPath("$.matches[0].walkover").value(false))
                .andExpect(jsonPath("$.matches[0].replay").value(duel))
                .andExpect(jsonPath("$.matches[0].gamesA").value(0))
                .andExpect(jsonPath("$.matches[0].gamesB").value(1))
                .andExpect(jsonPath("$.standings[0].player.name").value("Kaiba"))
                .andExpect(jsonPath("$.standings[0].gamesWon").value(1));
        assertThat(jdbc.queryForObject("select count(*) from gauntlet_match", Integer.class)).isOne();
        // YGO-291: the match is over, but Battle City keeps its picks private: the replay is as Yugi saw it, until the
        // Gauntlet ends or shows its picks.
        when(service.replay(any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyBoolean())).thenReturn("{\"turns\": 3, \"turn\": 1, \"steps\": []}");
        send(get("/api/duels/" + duel + "/replay?turn=1"), yugi, null).andExpect(jsonPath("$.sealed").value("gauntlet"));
        jdbc.update("update gauntlet set settings = '{\"picksPublic\": true}'");
        send(get("/api/duels/" + duel + "/replay?turn=1"), yugi, null).andExpect(jsonPath("$.sealed").doesNotExist());
        jdbc.update("update gauntlet set settings = '{}', status = 'ENDED'");
        send(get("/api/duels/" + duel + "/replay?turn=1"), yugi, null).andExpect(jsonPath("$.sealed").doesNotExist());
        jdbc.update("update gauntlet set status = 'OPEN'");

        // Play again: Kaiba asks; Yugi asking too finds the same match, reserved for him.
        String again = JsonPath.read(send(post("/api/duels/matches/" + code + "/rematch"), kaiba, null)
                .andExpect(jsonPath("$.host.name").value("Kaiba"))
                .andExpect(jsonPath("$.guest.name").value("Yugi"))
                .andExpect(jsonPath("$.challenge").value(true))
                .andExpect(jsonPath("$.gauntlet.name").value("Battle City"))
                .andReturn().getResponse().getContentAsString(), "$.code");
        send(post("/api/duels/matches/" + code + "/rematch"), yugi, null).andExpect(jsonPath("$.code").value(again))
                .andExpect(jsonPath("$.you").value(1));
        send(get("/api/duels/matches/" + code), yugi, null).andExpect(jsonPath("$.rematch").value(again));
        send(post("/api/duels/matches/" + again + "/join"), yugi, "{}").andExpect(jsonPath("$.status").value("DECIDING"));
    }

    @Test
    void leavingAndForfeitingAreWalkoverLosses() throws Exception {
        String code = JsonPath.read(challenge(yugi, kaibaPlayer, "{\"bestOf\": 3}").andReturn().getResponse().getContentAsString(), "$.code");
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{}");
        play(yugi, code, "PAPER");
        play(kaiba, code, "ROCK");
        send(post("/api/duels/matches/" + code + "/choose"), yugi, "{\"goFirst\": false}");
        // Kaiba left game 1 and Yugi claimed it.
        finish(duelId(code), 0, DuelResult.Reason.ABANDONED);
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.hostWins").value(1));
        // Then Kaiba gives the match up: the game Yugi still needed is his too.
        send(post("/api/duels/matches/" + code + "/forfeit"), kaiba, null).andExpect(jsonPath("$.winner").value(0));
        assertThat(jdbc.queryForList("select walkover from gauntlet_match order by id", Boolean.class)).containsExactly(true, true);
        send(get("/api/gauntlets/" + gauntlet + "/results"), kaiba, null)
                .andExpect(jsonPath("$.standings[0].player.name").value("Yugi"))
                .andExpect(jsonPath("$.standings[0].gamesWon").value(2))
                .andExpect(jsonPath("$.matches[0].walkover").value(true))
                .andExpect(jsonPath("$.matches[0].replay").doesNotExist());
    }

    @Test
    void aGameIsRecordedEvenIfNobodyLooksAgain() throws Exception {
        String code = JsonPath.read(challenge(yugi, kaibaPlayer, "{}").andReturn().getResponse().getContentAsString(), "$.code");
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{}");
        play(yugi, code, "SCISSORS");
        play(kaiba, code, "PAPER");
        send(post("/api/duels/matches/" + code + "/choose"), yugi, "{\"goFirst\": true}");
        // YGO-269: a Gauntlet game counts, so it can't be deleted like a casual one.
        send(delete("/api/duels/matches/" + code + "/game"), kaiba, null).andExpect(status().isConflict());
        finish(duelId(code), 0, DuelResult.Reason.TIMEOUT);
        assertThat(matches.playing()).containsExactly(code);
        matches.sweep(code);
        assertThat(matches.playing()).isEmpty();
        assertThat(jdbc.queryForList("select walkover from gauntlet_match", Boolean.class)).as("ran out of time: played").containsExactly(false);
    }

    @Test
    void whoCanBeChallenged() throws Exception {
        challenge(yugi, joeyPlayer, "{}").andExpect(status().isConflict());   // Joey's deck isn't done
        challenge(mai, kaibaPlayer, "{}").andExpect(status().isNotFound());  // Mai isn't in the Gauntlet
        challenge(kaiba, ids.encode(PublicIdType.GAUNTLET_PLAYER, kaibaP), "{}").andExpect(status().isBadRequest());
        // Kaiba turns one down.
        String code = JsonPath.read(challenge(yugi, kaibaPlayer, "{}").andReturn().getResponse().getContentAsString(), "$.code");
        send(post("/api/duels/matches/" + code + "/decline"), yugi, null).andExpect(status().isNotFound());
        send(post("/api/duels/matches/" + code + "/decline"), kaiba, null).andExpect(jsonPath("$.status").value("CANCELLED"));
        send(get("/api/duels/matches/" + code), yugi, null).andExpect(jsonPath("$.declined").value(true))
                .andExpect(jsonPath("$.forfeitedBy").doesNotExist());
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{}").andExpect(status().isConflict());
    }

    @Test
    void challengesThatCrossLandInOneMatch() throws Exception {
        String yugiPlayer = ids.encode(PublicIdType.GAUNTLET_PLAYER, yugiP);
        String code = JsonPath.read(challenge(yugi, kaibaPlayer, "{\"bestOf\": 3}").andReturn().getResponse().getContentAsString(), "$.code");
        verify(inboxEvents).changed(kaiba.getId());   // Kaiba's open pages hear of it at once (YGO-260)
        // Kaiba challenges Yugi before he's seen it: he lands in Yugi's, under its rules, and Yugi isn't told twice.
        challenge(kaiba, yugiPlayer, "{}").andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.you").value(1))
                .andExpect(jsonPath("$.settings.bestOf").value(3));
        assertThat(jdbc.queryForObject("select count(*) from duel_match", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from notification where user_id = ? and kind = 'DUEL_INVITE'", Integer.class, yugi.getId()))
                .isZero();
        // Turned down, a new challenge is a new match.
        send(post("/api/duels/matches/" + code + "/decline"), kaiba, null).andExpect(jsonPath("$.status").value("CANCELLED"));
        challenge(kaiba, yugiPlayer, "{}").andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(code)))
                .andExpect(jsonPath("$.you").value(0));
    }

    // ---- helpers

    ResultActions challenge(AppUser who, String opponent, String settings) throws Exception {
        return send(post("/api/duels/matches/challenge"), who,
                "{\"gauntlet\": \"" + gauntlet + "\", \"opponent\": \"" + opponent + "\", \"settings\": " + settings + "}");
    }

    ResultActions play(AppUser user, String code, String hand) throws Exception {
        return send(post("/api/duels/matches/" + code + "/play"), user, "{\"hand\": \"" + hand + "\"}");
    }

    String duelId(String code) throws Exception {
        return JsonPath.read(send(get("/api/duels/matches/" + code), yugi, null).andReturn().getResponse().getContentAsString(), "$.duelId");
    }

    void finish(String duelId, int winner, DuelResult.Reason reason) {
        UUID id = UUID.fromString(duelId);
        duels.put(id, new DuelServiceClient.Summary(id, "FINISHED", new DuelResult(winner, reason, 1, 5, List.of(0, 8000)), 100));
    }

    /** A player of Gauntlet {@code g} whose deck is three copies of {@code card}, done or not. */
    long player(long g, AppUser user, boolean finished, long card) {
        long p = jdbc.queryForObject("insert into gauntlet_player (gauntlet_id, user_id, seed, finished_at) values (?, ?, 1, ?) returning id",
                Long.class, g, user.getId(), finished ? java.sql.Timestamp.from(java.time.Instant.now()) : null);
        for (int pick = 1; pick <= 3; pick++)
            jdbc.update("insert into gauntlet_offer (player_id, pick_number, card_ids, chosen_card_id) values (?, ?, array[?]::bigint[], ?)",
                    p, pick, card, card);
        return p;
    }

    long card(String name, long passcode) {
        return jdbc.queryForObject("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (array[?]::bigint[], ?, 'Normal Monster', 'normal', 'Dragon', 'text', '2002-03-08', '{}', ?) returning id""",
                Long.class, passcode, name, name);
    }

    private ResultActions send(MockHttpServletRequestBuilder req, AppUser user, String body) throws Exception {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), false);
        req.with(csrf()).with(authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev")));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }
}
