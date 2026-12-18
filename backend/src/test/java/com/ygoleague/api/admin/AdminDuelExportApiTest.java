package com.ygoleague.api.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.image.CardImageService;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The admin page's duel export (YGO-228): which duels a range holds, and the zip, with the duel service mocked. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AdminDuelExportApiTest {

    static final String RANGE = "from=2026-12-01T00:00:00Z&to=2026-12-15T00:00:00Z";

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;

    AppUser theo, owen, kaiba;
    final UUID botDuel = UUID.randomUUID(), owenBotDuel = UUID.randomUUID(), personGame = UUID.randomUUID(),
            handTest = UUID.randomUUID(), tooLate = UUID.randomUUID();

    @BeforeEach
    void reset() {
        jdbc.execute("truncate player_duel, duel_match, user_identity, app_user restart identity cascade");
        theo = users.save(new AppUser("Theo"));
        owen = users.save(new AppUser("Owen"));
        kaiba = users.save(new AppUser("Kaiba"));
        practice(botDuel, theo, "PRACTICE", "Demise", "2026-12-02T10:00:00Z");
        practice(owenBotDuel, owen, "PRACTICE", "Monarchs", "2026-12-03T10:00:00Z");
        practice(handTest, owen, "HAND_TEST", "My deck", "2026-12-04T10:00:00Z");      // nobody really played it
        practice(tooLate, owen, "PRACTICE", "Monarchs", "2026-12-20T10:00:00Z");       // after the range
        Long match = jdbc.queryForObject("""
                insert into duel_match (code, host_id, guest_id, host_deck, guest_deck, settings, status)
                values ('abc', ?, ?, 'd1', 'd2', '{}'::jsonb, 'PLAYING') returning id""", Long.class, owen.getId(), kaiba.getId());
        for (int p = 0; p < 2; p++)
            jdbc.update("""
                    insert into player_duel (duel_id, player, user_id, purpose, opponent, match_id, deck, created_at)
                    values (?, ?, ?, 'PERSON', ?, ?, ?, ?)""", personGame, p, p == 0 ? owen.getId() : kaiba.getId(),
                    p == 0 ? "Kaiba" : "Owen", match, p == 0 ? "d1" : "d2", Timestamp.from(Instant.parse("2026-12-05T10:00:00Z")));
        when(service.configured()).thenReturn(true);
        when(service.log(any())).thenAnswer(i -> "{\"id\":\"" + i.getArgument(0) + "\",\"answers\":[{\"seq\":0,\"player\":0,\"answer\":\"AQ==\"}]}");
    }

    private void practice(UUID duel, AppUser user, String purpose, String opponent, String at) {
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose, opponent, deck, created_at) values (?, 0, ?, ?, ?, 'mine', ?)",
                duel, user.getId(), purpose, opponent, Timestamp.from(Instant.parse(at)));
    }

    @Test
    void thePreviewCountsTheDuelsAgainstABotByDefault() throws Exception {
        as(get("/api/admin/duel-export/preview?" + RANGE), theo, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.byKind.BOT").value(2))
                .andExpect(jsonPath("$.players.length()").value(2));
        as(get("/api/admin/duel-export/preview?" + RANGE + "&kinds=BOT,PLAYER"), theo, true)
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.byKind.PLAYER").value(1))
                .andExpect(jsonPath("$.players[0].name").value("Owen"))          // most duels first
                .andExpect(jsonPath("$.players[0].duels").value(2));
    }

    @Test
    void oneDuelsPlayerNarrowsItButKeepsEveryoneToChooseFrom() throws Exception {
        String body = as(get("/api/admin/duel-export/preview?" + RANGE + "&kinds=BOT,PLAYER"), theo, true)
                .andReturn().getResponse().getContentAsString();
        String owenId = json.readTree(body).at("/players/0/id").asString();
        as(get("/api/admin/duel-export/preview?" + RANGE + "&kinds=BOT,PLAYER&player=" + owenId), theo, true)
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.players.length()").value(3));
    }

    @Test
    void theZipHoldsAManifestAndEachDuelWithItsLog() throws Exception {
        when(service.log(botDuel)).thenReturn(null);   // deleted on the duel service by its player
        byte[] zip = as(get("/api/admin/duel-export/duels.zip?" + RANGE + "&kinds=BOT,PLAYER"), theo, true)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"duels-2026-12-01-to-2026-12-15.zip\""))
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, JsonNode> files = unzip(zip);
        assertThat(files).hasSize(4);

        JsonNode manifest = files.get("manifest.json");
        assertThat(manifest.get("count").intValue()).isEqualTo(3);
        assertThat(manifest.at("/missing/0").asString()).isEqualTo(botDuel.toString());

        JsonNode person = files.entrySet().stream().filter(e -> e.getKey().contains(personGame.toString())).findFirst().orElseThrow().getValue();
        assertThat(person.at("/duel/kind").asString()).isEqualTo("PLAYER");
        assertThat(person.at("/duel/match").asString()).isEqualTo("abc");
        assertThat(person.at("/duel/seats/1/name").asString()).isEqualTo("Kaiba");
        assertThat(person.at("/log/answers/0/answer").asString()).isEqualTo("AQ==");

        JsonNode bot = files.entrySet().stream().filter(e -> e.getKey().contains(owenBotDuel.toString())).findFirst().orElseThrow().getValue();
        assertThat(bot.at("/duel/kind").asString()).isEqualTo("BOT");
        assertThat(bot.at("/duel/seats/1/bot").booleanValue()).isTrue();
        assertThat(bot.at("/duel/seats/1/deck").asString()).isEqualTo("Monarchs");
        assertThat(bot.at("/duel/seats/0/name").asString()).isEqualTo("Owen");
        assertThat(files.keySet()).noneMatch(k -> k.contains(handTest.toString()) || k.contains(tooLate.toString()));
    }

    @Test
    void onlySiteAdminsExportAndTheRangeMustMakeSense() throws Exception {
        as(get("/api/admin/duel-export/preview?" + RANGE), owen, false).andExpect(status().isForbidden());
        as(get("/api/admin/duel-export/duels.zip?" + RANGE), owen, false).andExpect(status().isForbidden());
        as(get("/api/admin/duel-export/preview?from=2026-12-15T00:00:00Z&to=2026-12-01T00:00:00Z"), theo, true)
                .andExpect(status().isBadRequest());
        verify(service, never()).log(any());
    }

    private Map<String, JsonNode> unzip(byte[] zip) throws Exception {
        Map<String, JsonNode> files = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; )
                files.put(e.getName(), json.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        }
        return files;
    }

    private ResultActions as(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, AppUser user,
                             boolean siteAdmin) throws Exception {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), siteAdmin);
        return mvc.perform(req.with(authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev"))));
    }
}
