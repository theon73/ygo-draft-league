package com.ygoleague.api.duel;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.image.CardImageService;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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

/** The league app's side of duels (YGO-111), with the duel service mocked: who may start, connect and see what. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class DuelApiTest {

    static final String SPEC = """
            {"seed": 1, "players": [{"controller": "HUMAN", "deck": {"main": [89631139]}},
                                    {"controller": "BOT", "deck": {"main": [89631139]}}]}""";

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;

    AppUser admin, other;
    final UUID duel = UUID.randomUUID();

    @BeforeEach
    void reset() {
        jdbc.execute("truncate player_duel, user_identity, app_user restart identity cascade");
        admin = users.save(new AppUser("Pegasus"));
        other = users.save(new AppUser("Kaiba"));
        when(service.start(any())).thenReturn(duel);
        when(service.token(eq(duel), eq(0))).thenReturn(new DuelServiceClient.Token("tok", Instant.parse("2026-12-06T12:10:00Z")));
    }

    @Test
    void anAdminStartsATestDuelAndConnectsToIt() throws Exception {
        String id = JsonPath.read(send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        assert id.equals(duel.toString());

        send(post("/api/duels/" + duel + "/connection"), admin, true, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.socketPath").value("/duel-socket"))
                .andExpect(jsonPath("$.token").value("tok"));
    }

    @Test
    void onlySiteAdminsStartTestDuelsAndOnlyAsAHuman() throws Exception {
        send(post("/api/admin/duels"), other, false, SPEC).andExpect(status().isForbidden());
        send(post("/api/admin/duels"), admin, true, SPEC.replaceFirst("HUMAN", "BOT")).andExpect(status().isBadRequest());
        verify(service, never()).start(any());
    }

    @Test
    void duelsAreForEveryoneSignedIn() throws Exception {
        // YGO-124: duels are open; only test duels (any spec) stay site admins'.
        send(get("/api/duels"), other, false, null).andExpect(status().isOk());
        send(get("/api/duels/practice/decks"), other, false, null).andExpect(status().isOk());
        mvc.perform(get("/api/duels")).andExpect(status().isUnauthorized());
    }

    @Test
    void someoneElsesDuelIsNotFound() throws Exception {
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        send(post("/api/duels/" + duel + "/connection"), other, true, null).andExpect(status().isNotFound());
        send(get("/api/duels/" + duel), other, true, null).andExpect(status().isNotFound());
        send(get("/api/duels/" + UUID.randomUUID()), admin, true, null).andExpect(status().isNotFound());
    }

    @Test
    void aFinishedDuelOfYoursReplaysThroughTheDuelService() throws Exception {
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "ACTIVE", null, 3));
        send(get("/api/duels/" + duel + "/replay?turn=1"), admin, true, null).andExpect(status().isConflict());   // still playing

        DuelResult won = new DuelResult(0, DuelResult.Reason.LP, 1, 7, List.of(2100, 0));
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "FINISHED", won, 120));
        when(service.replay(duel, 0, 3, false)).thenReturn("{\"turns\": 7, \"turn\": 3, \"steps\": []}");
        send(get("/api/duels/" + duel + "/replay?turn=3"), admin, true, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.turns").value(7)).andExpect(jsonPath("$.turn").value(3));
        send(get("/api/duels/" + duel + "/replay?turn=3"), other, true, null).andExpect(status().isNotFound());   // not theirs
    }

    @Test
    void aResultIsReadFromTheDuelServiceOnceAndRemembered() throws Exception {
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "ACTIVE", null, 3));
        send(get("/api/duels/" + duel), admin, true, null).andExpect(jsonPath("$.status").value("ACTIVE"));

        DuelResult won = new DuelResult(0, DuelResult.Reason.LP, 1, 7, List.of(2100, 0));
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "FINISHED", won, 120));
        send(get("/api/duels/" + duel), admin, true, null).andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.result.winner").value(0)).andExpect(jsonPath("$.result.reason").value("LP"));
        send(get("/api/duels/" + duel), admin, true, null).andExpect(jsonPath("$.result.lp[0]").value(2100));
        verify(service, times(2)).get(duel);   // the finished result came from the database the second time
    }

    @Test
    void aDuelArchivedBeforeArchivingWentShowsInTheListAgain() throws Exception {
        // YGO-124 dropped archiving (replays come instead): a duel archived under YGO-113 is just one of your duels.
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        DuelResult won = new DuelResult(0, DuelResult.Reason.LP, 1, 7, List.of(2100, 0));
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "FINISHED", won, 120));
        jdbc.update("update player_duel set archived_at = now() where duel_id = ?", duel);
        send(get("/api/duels"), admin, true, null).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(duel.toString()));
        send(post("/api/duels/" + duel + "/archive"), admin, true, null).andExpect(status().isNotFound());   // the endpoint is gone
    }

    @Test
    void theListNoticesADuelThatEnded() throws Exception {
        when(service.configured()).thenReturn(true);
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "ACTIVE", null, 3));
        send(get("/api/duels"), admin, true, null).andExpect(jsonPath("$[0].status").value("ACTIVE"));

        // Conceded on the duel screen: only the duel service knows, until the list asks.
        DuelResult conceded = new DuelResult(1, DuelResult.Reason.CONCEDED, null, 3, List.of(8000, 8000));
        when(service.get(duel)).thenReturn(new DuelServiceClient.Summary(duel, "FINISHED", conceded, 3));
        send(get("/api/duels"), admin, true, null).andExpect(jsonPath("$[0].status").value("FINISHED"))
                .andExpect(jsonPath("$[0].result.reason").value("CONCEDED"));
    }

    @Test
    void deletingADuelErasesItOnTheDuelServiceToo() throws Exception {
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        send(delete("/api/duels/" + duel), other, true, null).andExpect(status().isNotFound());   // not theirs
        verify(service, never()).delete(any());

        send(delete("/api/duels/" + duel), admin, true, null).andExpect(status().isNoContent());
        verify(service).delete(duel);
        send(get("/api/duels/" + duel), admin, true, null).andExpect(status().isNotFound());
    }

    @Test
    void whenTheDuelServiceCantBeReachedNothingIsDeleted() throws Exception {
        send(post("/api/admin/duels"), admin, true, SPEC).andExpect(status().isCreated());
        org.mockito.Mockito.doThrow(new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "The duel service didn't answer")).when(service).delete(duel);
        send(delete("/api/duels/" + duel), admin, true, null).andExpect(status().isServiceUnavailable());
        send(get("/api/duels"), admin, true, null).andExpect(jsonPath("$.length()").value(1));
    }

    private ResultActions send(MockHttpServletRequestBuilder req, AppUser user, boolean siteAdmin, String body) throws Exception {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), siteAdmin);
        RequestPostProcessor as = authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev"));
        req.with(csrf()).with(as);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }
}
