package com.ygoleague.api.duel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.image.CardImageService;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.List;
import java.util.UUID;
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
 * Practice duels (YGO-112): your finished Gauntlet deck against the bot playing a random finished deck of the same pool,
 * never someone's deck from a Gauntlet still running (its picks are private). The duel service is mocked.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class PracticeApiTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;

    AppUser yugi, kaiba;
    long elf, dragon, magician, ultimate;
    final UUID duel = UUID.randomUUID();

    @BeforeEach
    void reset() {
        jdbc.execute("truncate player_duel, gauntlet_extra_card, gauntlet_offer, gauntlet_player, gauntlet, card, user_identity, app_user restart identity cascade");
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        elf = card("Gemini Elf", 69140098);
        dragon = card("Blue-Eyes White Dragon", 89631139);
        magician = card("Dark Magician", 46986414);
        ultimate = card("Blue-Eyes Ultimate Dragon", 23995346);
        when(service.configured()).thenReturn(true);
        when(service.start(any())).thenReturn(duel);
        when(service.get(any())).thenAnswer(i -> new DuelServiceClient.Summary(i.getArgument(0), "ACTIVE", null, 0));
    }

    @Test
    void listsYourFinishedDecksOnly() throws Exception {
        deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        deck(yugi, "Duelist Kingdom", "2008-03-01", "OPEN", false, magician, null);   // not finished
        deck(kaiba, "Kaiba Corp", "2008-03-01", "ENDED", true, dragon, null);
        send(get("/api/duels/practice/decks"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].gauntlet").value("Battle City"))
                .andExpect(jsonPath("$[0].cards").value(3));
    }

    @Test
    void theBotPlaysAnEndedGauntletsDeckOfTheSamePool() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        deck(kaiba, "Running", "2008-03-01", "OPEN", true, magician, null);         // still private
        deck(kaiba, "Older pool", "2005-01-01", "ENDED", true, magician, null);     // another pool
        deck(kaiba, "Kaiba Corp", "2008-03-01", "ENDED", true, dragon, ultimate);   // the one

        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(duel.toString()));
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        DuelSpec.Player you = spec.getValue().players().get(0), bot = spec.getValue().players().get(1);
        assertThat(you.controller()).isEqualTo(DuelSpec.Controller.HUMAN);
        assertThat(you.deck().main()).containsExactly(69140098, 69140098, 69140098);
        assertThat(bot.controller()).isEqualTo(DuelSpec.Controller.BOT);
        assertThat(bot.deck().main()).containsExactly(89631139, 89631139, 89631139);
        assertThat(bot.deck().extra()).containsExactly(23995346);

        send(get("/api/duels"), yugi, null).andExpect(jsonPath("$[0].purpose").value("PRACTICE"))
                .andExpect(jsonPath("$[0].opponent").value(org.hamcrest.Matchers.startsWith("Kaiba - Gauntlet ")))
                .andExpect(jsonPath("$[0].opponent").value(org.hamcrest.Matchers.endsWith("(Kaiba Corp)")));
    }

    @Test
    void withNoOtherDeckTheBotMirrorsYours() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "OPEN", true, elf, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(69140098, 69140098, 69140098);
    }

    @Test
    void atMostThreeUnfinishedDuelsAtATime() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        for (int i = 0; i < 3; i++) send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("3 unfinished duels")));
        // One ends: there's room again.
        String ended = jdbc.queryForObject("select duel_id::text from player_duel limit 1", String.class);
        when(service.get(UUID.fromString(ended))).thenReturn(new DuelServiceClient.Summary(UUID.fromString(ended), "FINISHED", null, 0));
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
    }

    @Test
    void someoneElsesDeckIsNotYoursToPlay() throws Exception {
        String theirs = deck(kaiba, "Kaiba Corp", "2008-03-01", "ENDED", true, dragon, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + theirs + "\"}").andExpect(status().isNotFound());
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"nonsense\"}").andExpect(status().isNotFound());
        verify(service, never()).start(any());
    }

    // ---- fixtures

    long card(String name, long passcode) {
        return jdbc.queryForObject("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (array[?]::bigint[], ?, 'Normal Monster', 'normal', 'Dragon', 'text', '2002-03-08', '{}', ?) returning id""",
                Long.class, passcode, name, name);
    }

    /** A Gauntlet with one player whose deck is three copies of {@code main} (and {@code extra} if given). */
    String deck(AppUser owner, String gauntlet, String cutoff, String status, boolean finished, long main, Long extra) throws Exception {
        long g = jdbc.queryForObject("""
                insert into gauntlet (owner_user_id, name, tcg_cutoff, join_code, status) values (?, ?, ?::date, ?, ?) returning id""",
                Long.class, owner.getId(), gauntlet, cutoff, UUID.randomUUID().toString(), status);
        long p = jdbc.queryForObject("""
                insert into gauntlet_player (gauntlet_id, user_id, seed, finished_at) values (?, ?, 1, ?) returning id""",
                Long.class, g, owner.getId(), finished ? java.sql.Timestamp.from(java.time.Instant.now()) : null);
        for (int pick = 1; pick <= 3; pick++)
            jdbc.update("insert into gauntlet_offer (player_id, pick_number, card_ids, chosen_card_id) values (?, ?, array[?]::bigint[], ?)",
                    p, pick, main, main);
        if (extra != null)
            jdbc.update("insert into gauntlet_extra_card (player_id, card_id, bundle_name, pick_number) values (?, ?, 'Bundle', 1)", p, extra);
        String body = send(get("/api/duels/practice/decks"), owner, null).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$[?(@.gauntlet == '" + gauntlet + "')].id");
        return ids.isEmpty() ? "unlisted-" + p : ids.get(0);
    }

    private ResultActions send(MockHttpServletRequestBuilder req, AppUser user, String body) throws Exception {
        // Not site admins: duels are open to everyone signed in (YGO-124).
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), false);
        req.with(csrf()).with(authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev")));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }
}
