package com.ygoleague.api.duel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
 * Duels against a person (YGO-148): a lobby anyone with the link can join, who goes first, games counted from the duel
 * service's results. The duel service is mocked: each started duel is ACTIVE until the test finishes it.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false",
        "app.duels.match-sweep.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class MatchApiTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.ygoleague.deck.DeckService decks;
    @Autowired com.ygoleague.common.PublicIds ids;
    @Autowired com.ygoleague.duels.Matches matches;
    @MockitoBean CardImageService images;
    @MockitoBean DuelServiceClient service;

    AppUser yugi, kaiba, joey;
    String yugiDeck, kaibaDeck;
    /** The duel service's duels: status and result by id. */
    final Map<UUID, DuelServiceClient.Summary> duels = new ConcurrentHashMap<>();

    @BeforeEach
    void reset() {
        jdbc.execute("truncate lobby_settings, duel_match, player_duel, notification, friendship, ban_list_entry, ban_list_revision, ban_list, card, user_identity, app_user restart identity cascade");
        duels.clear();
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        joey = users.save(new AppUser("Joey"));
        card("Dark Magician", 46986414);
        card("Blue-Eyes White Dragon", 89631139);
        when(service.configured()).thenReturn(true);
        when(service.start(any())).thenAnswer(i -> {
            UUID id = UUID.randomUUID();
            duels.put(id, new DuelServiceClient.Summary(id, "ACTIVE", null, 0));
            return id;
        });
        when(service.get(any())).thenAnswer(i -> duels.get((UUID) i.getArgument(0)));
        when(service.support(any())).thenAnswer(i -> new DuelServiceClient.Support(((java.util.Collection<Integer>) i.getArgument(0))
                .stream().map(p -> new DuelServiceClient.CardSupport(p, true, true)).toList(), List.of("tcg-2008-03-01")));
        yugiDeck = editorDeck(yugi, "Magicians", "3 Dark Magician");
        kaibaDeck = editorDeck(kaiba, "Dragons", "3 Blue-Eyes White Dragon");
    }

    @Test
    void aBestOfThreeFromTheLobbyToTheLastGame() throws Exception {
        String code = create(yugi, yugiDeck, "{\"bestOf\": 3, \"turnSeconds\": 120}");
        // Anyone with the link sees the open lobby, but not the host's deck.
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.you").doesNotExist())
                .andExpect(jsonPath("$.yourDeck").doesNotExist())
                .andExpect(jsonPath("$.host.name").value("Yugi"));

        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.you").value(1))
                .andExpect(jsonPath("$.decision.method").value("RPS"));
        assertThat(jdbc.queryForObject("select count(*) from notification where user_id = ? and kind = 'DUEL_JOINED'",
                Integer.class, yugi.getId())).isOne();
        // The match is the two of theirs now; anyone else with the link watches it (YGO-193): no deck, no hand.
        send(get("/api/duels/matches/" + code), joey, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.you").doesNotExist())
                .andExpect(jsonPath("$.yourDeck").doesNotExist())
                .andExpect(jsonPath("$.yourDeckId").doesNotExist())
                .andExpect(jsonPath("$.guest.name").value("Kaiba"));
        send(post("/api/duels/matches/" + code + "/join"), joey, "{\"deck\": \"x\"}").andExpect(status().is4xxClientError());

        // Rock-paper-scissors: a hand stays hidden until both have played; a tie plays again.
        play(yugi, code, "ROCK").andExpect(jsonPath("$.decision.yours").value("ROCK"));
        send(get("/api/duels/matches/" + code), kaiba, null)
                .andExpect(jsonPath("$.decision.opponentPlayed").value(true))
                .andExpect(jsonPath("$.decision.host").doesNotExist());
        play(yugi, code, "PAPER").andExpect(status().isConflict());
        play(kaiba, code, "ROCK").andExpect(jsonPath("$.decision.ties.length()").value(1))
                .andExpect(jsonPath("$.decision.yours").doesNotExist());
        play(yugi, code, "PAPER");
        // Yugi won: he chooses, and chooses to go first.
        play(kaiba, code, "ROCK").andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.decision.chooser").value(0))
                .andExpect(jsonPath("$.decision.first").doesNotExist())
                .andExpect(jsonPath("$.decision.host").value("PAPER"))
                .andExpect(jsonPath("$.decision.guest").value("ROCK"));
        play(yugi, code, "ROCK").andExpect(status().isConflict());
        choose(kaiba, code, true).andExpect(status().isConflict());
        choose(yugi, code, true).andExpect(jsonPath("$.status").value("PLAYING"))
                .andExpect(jsonPath("$.decision.first").value(0));

        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().firstPlayer()).isZero();
        assertThat(spec.getValue().rules().turnSeconds()).isEqualTo(120);
        assertThat(spec.getValue().shuffle()).as("YGO-291").isEqualTo(DuelSpec.SECURE_SHUFFLE);
        // YGO-159: each player's deck goes with their game, and is the deck their duel lobby preselects next.
        send(get("/api/duels/practice/recent"), yugi, null).andExpect(jsonPath("$[0]").value(yugiDeck));
        send(get("/api/duels/practice/recent"), kaiba, null).andExpect(jsonPath("$[0]").value(kaibaDeck));
        assertThat(spec.getValue().players()).allMatch(p -> p.controller() == DuelSpec.Controller.HUMAN);
        assertThat(spec.getValue().players().get(0).deck().main()).containsExactly(46986414, 46986414, 46986414);
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(89631139, 89631139, 89631139);
        String first = JsonPath.read(send(get("/api/duels/matches/" + code), yugi, null).andReturn().getResponse().getContentAsString(), "$.duelId");
        // YGO-193: anyone signed in with the link gets a spectator's token for a game of the match, and only of its games.
        when(service.spectatorToken(UUID.fromString(first))).thenReturn(new DuelServiceClient.Token("watch-token", java.time.Instant.now()));
        send(post("/api/duels/matches/" + code + "/games/" + first + "/watch"), joey, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("watch-token"))
                .andExpect(jsonPath("$.socketPath").value("/duel-socket"));
        send(post("/api/duels/matches/" + code + "/games/" + UUID.randomUUID() + "/watch"), joey, null).andExpect(status().isNotFound());
        send(post("/api/duels/matches/nonsense/games/" + first + "/watch"), joey, null).andExpect(status().isNotFound());
        send(post("/api/duels/" + first + "/connection"), joey, null).andExpect(status().isNotFound());   // never a player's seat
        send(get("/api/duels/" + first + "/watchable"), joey, null).andExpect(jsonPath("$.match").value(code));   // YGO-194
        send(post("/api/duels/" + first + "/watch"), joey, null).andExpect(status().isNotFound());   // a match's game: through its match
        // A game's link opened by someone else leads to its match (YGO-193: the match link is the one to share).
        send(get("/api/duels/" + first + "/match"), joey, null).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(code));
        send(get("/api/duels/" + UUID.randomUUID() + "/match"), joey, null).andExpect(status().isNotFound());
        // Both players have the game in their duels, against each other, and may connect to their own seat.
        // YGO-259: and each sees the other's avatar (Kaiba has none).
        jdbc.update("update app_user set avatar_card_id = (select min(id) from card), avatar_passcode = 46986414 where id = ?", yugi.getId());
        send(get("/api/duels"), kaiba, null).andExpect(jsonPath("$[0].opponent").value("Yugi"))
                .andExpect(jsonPath("$[0].opponentAvatar").value(46986414))
                .andExpect(jsonPath("$[0].player").value(1))
                .andExpect(jsonPath("$[0].match").value(code));
        send(get("/api/duels"), yugi, null).andExpect(jsonPath("$[0].opponent").value("Kaiba"))
                .andExpect(jsonPath("$[0].opponentAvatar").doesNotExist());
        send(get("/api/duels/" + first), kaiba, null).andExpect(jsonPath("$.opponentAvatar").value(46986414))
                // Outside a league match no roster name, and never a deck's name (YGO-260).
                .andExpect(jsonPath("$.team").doesNotExist()).andExpect(jsonPath("$.opponentTeam").doesNotExist());

        // Kaiba wins game 1: Yugi, who lost, chooses who goes first.
        finish(first, 1);
        // YGO-292: a game against a person stays with its match: deleting it as a duel is refused.
        send(delete("/api/duels/" + first), yugi, null).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from player_duel where duel_id = ?", Integer.class, UUID.fromString(first))).isEqualTo(2);
        send(get("/api/duels/matches/" + code), kaiba, null)
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.guestWins").value(1))
                .andExpect(jsonPath("$.decision.method").value("CHOICE"))
                .andExpect(jsonPath("$.decision.chooser").value(0));
        choose(kaiba, code, true).andExpect(status().isConflict());
        // YGO-291: game 1's replay, mid-match, is as each saw it: no look at the other's deck before game 2.
        when(service.replay(any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyBoolean())).thenReturn("{\"turns\": 3, \"turn\": 1, \"steps\": []}");
        send(get("/api/duels/" + first + "/replay?turn=1"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.sealed").value("match")).andExpect(jsonPath("$.turns").value(3));
        verify(service).replay(UUID.fromString(first), 0, 1, true);
        choose(yugi, code, false).andExpect(jsonPath("$.status").value("PLAYING"));
        verify(service, times(2)).start(spec.capture());
        assertThat(spec.getValue().firstPlayer()).as("Yugi goes second").isOne();

        // A drawn game doesn't count: rock-paper-scissors again.
        String second = JsonPath.read(send(get("/api/duels/matches/" + code), yugi, null).andReturn().getResponse().getContentAsString(), "$.duelId");
        finish(second, null);
        send(get("/api/duels/matches/" + code), yugi, null)
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.decision.method").value("RPS"))
                .andExpect(jsonPath("$.games.length()").value(2));
        play(yugi, code, "SCISSORS");
        play(kaiba, code, "PAPER").andExpect(jsonPath("$.decision.chooser").value(0));
        // The winner may go second.
        choose(yugi, code, false).andExpect(jsonPath("$.decision.first").value(1));
        verify(service, times(3)).start(spec.capture());
        assertThat(spec.getValue().firstPlayer()).as("Yugi chose to go second").isOne();

        String third = JsonPath.read(send(get("/api/duels/matches/" + code), yugi, null).andReturn().getResponse().getContentAsString(), "$.duelId");
        finish(third, 1);
        send(get("/api/duels/matches/" + code), yugi, null)
                .andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.winner").value(1))
                .andExpect(jsonPath("$.guestWins").value(2))
                .andExpect(jsonPath("$.games[2].winner").value(1))
                .andExpect(jsonPath("$.games[2].reason").value("LP"));
        send(get("/api/duels/matches"), kaiba, null).andExpect(jsonPath("$[0].code").value(code));
        // The match over, game 1 replays in full.
        send(get("/api/duels/" + first + "/replay?turn=1"), kaiba, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.sealed").doesNotExist());
        verify(service).replay(UUID.fromString(first), 1, 1, false);
    }

    /**
     * YGO-307: players said that after losing rock-paper-scissors their deck went back to the one they played before.
     * The host's deck change was shown but never saved, so the next step (a hand played) read the old deck back.
     */
    @Test
    void aDeckChangedBetweenGamesStaysChangedForTheHostAndTheGuest() throws Exception {
        String yugiDragons = editorDeck(yugi, "Borrowed dragons", "3 Blue-Eyes White Dragon");
        String kaibaMagicians = editorDeck(kaiba, "Borrowed magicians", "3 Dark Magician");
        String code = create(yugi, yugiDeck, "{\"bestOf\": 3}");
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}").andExpect(status().isOk());
        send(post("/api/duels/matches/" + code + "/deck"), yugi, "{\"deck\": \"" + yugiDragons + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.yourDeckId").value(yugiDragons));
        send(post("/api/duels/matches/" + code + "/deck"), kaiba, "{\"deck\": \"" + kaibaMagicians + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.yourDeckId").value(kaibaMagicians));
        play(yugi, code, "ROCK");
        play(kaiba, code, "PAPER");   // Yugi lost
        send(get("/api/duels/matches/" + code), yugi, null).andExpect(jsonPath("$.yourDeckId").value(yugiDragons))
                .andExpect(jsonPath("$.yourDeck").value(org.hamcrest.Matchers.containsString("Borrowed dragons")));
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.yourDeckId").value(kaibaMagicians));
        choose(kaiba, code, true).andExpect(jsonPath("$.status").value("PLAYING"));
        // The game is played with the decks chosen: Yugi's Blue-Eyes, Kaiba's Dark Magicians.
        ArgumentCaptor<com.ygoleague.duel.api.DuelSpec> spec = ArgumentCaptor.forClass(com.ygoleague.duel.api.DuelSpec.class);
        org.mockito.Mockito.verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(0).deck().main()).containsOnly(89631139);
        assertThat(spec.getValue().players().get(1).deck().main()).containsOnly(46986414);
    }

    @Test
    void theHostCallsTheCoinAndTheTossWinnerChooses() throws Exception {
        String code = create(yugi, yugiDeck, "{\"firstTurn\": \"COIN\"}");
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}")
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andExpect(jsonPath("$.decision.method").value("COIN"))
                .andExpect(jsonPath("$.decision.heads").doesNotExist());
        call(kaiba, code, true).andExpect(status().isConflict());   // the host calls
        String called = call(yugi, code, false).andExpect(jsonPath("$.decision.call").value(false))
                .andExpect(jsonPath("$.status").value("DECIDING"))
                .andReturn().getResponse().getContentAsString();
        call(yugi, code, true).andExpect(status().isConflict());    // tossed already
        boolean heads = JsonPath.read(called, "$.decision.heads");
        int chooser = JsonPath.read(called, "$.decision.chooser");
        assertThat(chooser).as("Yugi called tails").isEqualTo(heads ? 1 : 0);
        AppUser winner = chooser == 0 ? yugi : kaiba;
        String body = choose(winner, code, false).andExpect(jsonPath("$.status").value("PLAYING"))
                .andReturn().getResponse().getContentAsString();
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().firstPlayer()).as("the toss's winner went second").isEqualTo(1 - chooser);
        assertThat(spec.getValue().rules().turnSeconds()).as("no clock unless set").isNull();
        // Best of 1: one game decides it.
        finish(JsonPath.read(body, "$.duelId"), 0);
        send(get("/api/duels/matches/" + code), kaiba, null).andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.winner").value(0));
    }

    @Test
    void theLobbysRules() throws Exception {
        create(yugi, yugiDeck, "{\"bestOf\": 2}", 400);
        create(yugi, yugiDeck, "{\"turnSeconds\": 5}", 400);
        create(kaiba, yugiDeck, "{}", 404);   // not your deck
        String code = create(yugi, yugiDeck, "{}");
        send(post("/api/duels/matches/" + code + "/join"), yugi, "{\"deck\": \"" + yugiDeck + "\"}").andExpect(status().isBadRequest());
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}").andExpect(status().isOk());
        String joeyDeck = editorDeck(joey, "Joey's", "3 Dark Magician");
        send(post("/api/duels/matches/" + code + "/join"), joey, "{\"deck\": \"" + joeyDeck + "\"}").andExpect(status().isConflict());
        // Between games either player may give the match up; once joined, the host can't just close it.
        send(post("/api/duels/matches/" + code + "/cancel"), yugi, null).andExpect(status().isConflict());
        send(post("/api/duels/matches/" + code + "/forfeit"), kaiba, null).andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.winner").value(0))
                .andExpect(jsonPath("$.forfeitedBy").value(1));

        String open = create(yugi, yugiDeck, "{}");
        send(post("/api/duels/matches/" + open + "/cancel"), kaiba, null).andExpect(status().isNotFound());
        send(post("/api/duels/matches/" + open + "/cancel"), yugi, null).andExpect(jsonPath("$.status").value("CANCELLED"));
        send(post("/api/duels/matches/" + open + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}").andExpect(status().isConflict());
    }

    @Test
    void invitesGoToFriendsAndPeopleYouShareAGroupWith() throws Exception {
        jdbc.update("insert into friendship (requester_id, addressee_id, status, accepted_at) values (?, ?, 'ACCEPTED', now())",
                yugi.getId(), kaiba.getId());
        String code = create(yugi, yugiDeck, "{\"bestOf\": 3, \"turnSeconds\": 180}");
        String kaibaId = JsonPath.read(send(get("/api/duels/matches/people"), yugi, null)
                .andExpect(jsonPath("$.length()").value(1)).andReturn().getResponse().getContentAsString(), "$[0].userId");
        send(post("/api/duels/matches/" + code + "/invite"), yugi, "{\"userId\": \"" + kaibaId + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.joinInstead").doesNotExist());
        Map<String, Object> note = jdbc.queryForMap("select title, detail, link from notification where user_id = ? and kind = 'DUEL_INVITE'", kaiba.getId());
        assertThat(note.get("title")).isEqualTo("Yugi challenged you to a duel");
        assertThat(note.get("detail")).isEqualTo("Best of 3 · 3 min per turn · rock-paper-scissors");
        assertThat(note.get("link")).isEqualTo("/duels/match/" + code);
        // Joey is neither a friend nor in a group with Yugi.
        String joeyId = ids.encode(com.ygoleague.common.PublicIdType.USER, joey.getId());
        send(post("/api/duels/matches/" + code + "/invite"), yugi, "{\"userId\": \"" + joeyId + "\"}").andExpect(status().isBadRequest());
        send(post("/api/duels/matches/" + code + "/invite"), kaiba, "{\"userId\": \"" + kaibaId + "\"}").andExpect(status().isNotFound());

        // Crossed (YGO-260): Kaiba opens a lobby and invites Yugi back. Yugi's invite to him stands, so nothing is
        // sent and Kaiba is pointed at Yugi's lobby.
        String yugiId = ids.encode(com.ygoleague.common.PublicIdType.USER, yugi.getId());
        String kaibas = create(kaiba, kaibaDeck, "{}");
        send(post("/api/duels/matches/" + kaibas + "/invite"), kaiba, "{\"userId\": \"" + yugiId + "\"}")
                .andExpect(jsonPath("$.joinInstead").value(code));
        assertThat(jdbc.queryForObject("select count(*) from notification where user_id = ? and kind = 'DUEL_INVITE'", Integer.class, yugi.getId()))
                .isZero();
        // Once Yugi's lobby is closed, Kaiba's invite goes out.
        send(post("/api/duels/matches/" + code + "/cancel"), yugi, null).andExpect(jsonPath("$.status").value("CANCELLED"));
        send(post("/api/duels/matches/" + kaibas + "/invite"), kaiba, "{\"userId\": \"" + yugiId + "\"}")
                .andExpect(jsonPath("$.joinInstead").doesNotExist());
        assertThat(jdbc.queryForObject("select count(*) from notification where user_id = ? and kind = 'DUEL_INVITE'", Integer.class, yugi.getId()))
                .isOne();
    }

    @Test
    void aMatchStoredWithFewerSettingsReadsWithTheDefaults() throws Exception {
        jdbc.update("insert into duel_match (code, host_id, host_deck, settings) values ('old', ?, ?, '{}'::jsonb)", yugi.getId(), yugiDeck);
        send(get("/api/duels/matches/old"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.bestOf").value(1))
                .andExpect(jsonPath("$.settings.firstTurn").value("RPS"))
                .andExpect(jsonPath("$.yourDeck").value("Magicians"));
    }

    @Test
    void oldMatchesCloseOnTheirOwn() throws Exception {
        // YGO-205: a lobby nobody joined within a day closes; one 23 hours old stays open.
        String old = create(yugi, yugiDeck, "{}"), recent = create(yugi, yugiDeck, "{\"bestOf\": 3}");
        age(old, "created_at", 25);
        age(recent, "created_at", 23);
        assertThat(matches.stale()).containsExactly(old);
        assertThat(matches.expire(old)).isTrue();
        assertThat(matches.expire(recent)).as("checked again under the lock").isFalse();
        send(get("/api/duels/matches/" + old), yugi, null).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.expired").value(true));
        send(get("/api/duels/matches/" + recent), yugi, null).andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.expired").value(false));
        assertThat(notes(yugi)).containsExactly("Your duel lobby closed: Nobody joined it within a day.");

        // A match with a game played, then nothing for 7 days, closes between games: finished, no winner, games kept.
        send(post("/api/duels/matches/" + recent + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}");
        play(yugi, recent, "PAPER");
        play(kaiba, recent, "ROCK");
        choose(yugi, recent, true);
        finish(JsonPath.read(send(get("/api/duels/matches/" + recent), yugi, null).andReturn().getResponse().getContentAsString(), "$.duelId"), 0);
        send(get("/api/duels/matches/" + recent), yugi, null).andExpect(jsonPath("$.status").value("DECIDING"));
        age(recent, "updated_at", 6 * 24);
        assertThat(matches.stale()).isEmpty();
        age(recent, "updated_at", 8 * 24);
        assertThat(matches.expire(recent)).isTrue();
        send(get("/api/duels/matches/" + recent), kaiba, null).andExpect(jsonPath("$.status").value("FINISHED"))
                .andExpect(jsonPath("$.expired").value(true))
                .andExpect(jsonPath("$.winner").doesNotExist())
                .andExpect(jsonPath("$.hostWins").value(1))
                .andExpect(jsonPath("$.games.length()").value(1))
                .andExpect(jsonPath("$.canReplay").value(false));
        assertThat(notes(kaiba)).contains("Your match with Yugi closed: No game in 7 days; it stopped at Yugi 1, Kaiba 0.");
        // It stays in your duels, and can still be played again.
        send(get("/api/duels/matches"), yugi, null).andExpect(jsonPath("$[0].code").value(recent));
        String again = JsonPath.read(send(post("/api/duels/matches/" + recent + "/rematch"), yugi, null)
                .andExpect(jsonPath("$.challenge").value(true)).andReturn().getResponse().getContentAsString(), "$.code");

        // A challenge nobody accepted within a day: both players are told.
        age(again, "created_at", 25);
        assertThat(matches.expire(again)).isTrue();
        assertThat(notes(yugi)).contains("Your challenge to Kaiba closed: Kaiba didn't accept it within a day.");
        assertThat(notes(kaiba)).contains("Yugi's challenge closed: You didn't accept it within a day.");
        send(post("/api/duels/matches/" + again + "/join"), kaiba, "{}").andExpect(status().isConflict());
    }

    @Test
    void theMatchLobbyOpensOnTheLastMatchsDeckAndRules() throws Exception {
        // YGO-270: kept as a lobby opens.
        create(yugi, yugiDeck, "{\"bestOf\": 3, \"turnSeconds\": 120, \"firstTurn\": \"COIN\", \"startingLp\": 4000}");
        send(get("/api/duels/lobby-settings"), yugi, null)
                .andExpect(jsonPath("$.player.deck").value(yugiDeck))
                .andExpect(jsonPath("$.player.settings.bestOf").value(3))
                .andExpect(jsonPath("$.player.settings.turnSeconds").value(120))
                .andExpect(jsonPath("$.player.settings.firstTurn").value("COIN"))
                .andExpect(jsonPath("$.player.settings.startingLp").value(4000))
                .andExpect(jsonPath("$.bot").doesNotExist());
        // The next one replaces it.
        create(yugi, yugiDeck, "{}");
        send(get("/api/duels/lobby-settings"), yugi, null)
                .andExpect(jsonPath("$.player.settings.bestOf").value(1))
                .andExpect(jsonPath("$.player.settings.turnSeconds").doesNotExist());
    }

    @Test
    void eitherPlayerDeletesAnUnfinishedCasualGame() throws Exception {
        // YGO-269: a game left on turn 1 (they went on in another lobby). Kaiba deletes it on his own: it goes for both,
        // and with no other game the match goes too.
        String code = create(yugi, yugiDeck, "{\"bestOf\": 3}");
        send(post("/api/duels/matches/" + code + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}");
        send(delete("/api/duels/matches/" + code + "/game"), kaiba, null).andExpect(status().isConflict());   // no game yet
        String game = startGame(code);
        send(delete("/api/duels/matches/" + code + "/game"), joey, null).andExpect(status().is4xxClientError());   // not his
        assertThat(jdbc.queryForObject("select count(*) from player_duel where duel_id = ?", Integer.class, UUID.fromString(game))).isEqualTo(2);
        send(delete("/api/duels/matches/" + code + "/game"), kaiba, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.match").doesNotExist());
        verify(service).delete(UUID.fromString(game));
        assertThat(jdbc.queryForObject("select count(*) from player_duel", Integer.class)).as("gone for both").isZero();
        send(get("/api/duels/matches/" + code), yugi, null).andExpect(status().isNotFound());
        send(get("/api/duels/matches"), yugi, null).andExpect(jsonPath("$.length()").value(0));
        assertThat(jdbc.queryForList("select title || ': ' || detail from notification where user_id = ? and title like '%deleted%'",
                String.class, yugi.getId())).containsExactly("Kaiba deleted your unfinished game: It doesn't count.");

        // With a game played before it, the match closes with no winner; the game before it stays.
        String other = create(yugi, yugiDeck, "{\"bestOf\": 3}");
        send(post("/api/duels/matches/" + other + "/join"), kaiba, "{\"deck\": \"" + kaibaDeck + "\"}");
        finish(startGame(other), 0);
        send(get("/api/duels/matches/" + other), kaiba, null);   // Kaiba lost game 1: he chooses
        choose(kaiba, other, true).andExpect(jsonPath("$.status").value("PLAYING"));
        send(delete("/api/duels/matches/" + other + "/game"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.match.status").value("FINISHED"))
                .andExpect(jsonPath("$.match.expired").value(true))
                .andExpect(jsonPath("$.match.gameDeletedBy").value(0))
                .andExpect(jsonPath("$.match.games.length()").value(1));
        send(get("/api/duels/matches/" + other), kaiba, null).andExpect(jsonPath("$.winner").doesNotExist())
                .andExpect(jsonPath("$.hostWins").value(1))
                .andExpect(jsonPath("$.gameDeletedBy").value(0))
                .andExpect(jsonPath("$.canReplay").value(false));
        assertThat(jdbc.queryForObject("select count(*) from player_duel", Integer.class)).as("game 1, for both").isEqualTo(2);
        send(delete("/api/duels/matches/" + other + "/game"), kaiba, null).andExpect(status().isConflict());
    }

    /** Decides who goes first by rock-paper-scissors (the host wins and goes first) and returns the game's duel id. */
    String startGame(String code) throws Exception {
        play(yugi, code, "PAPER");
        play(kaiba, code, "ROCK");
        choose(yugi, code, true).andExpect(jsonPath("$.status").value("PLAYING"));
        return JsonPath.read(send(get("/api/duels/matches/" + code), yugi, null).andReturn().getResponse().getContentAsString(), "$.duelId");
    }

    /** Sets a match's {@code column} (created_at or updated_at) {@code hours} back. */
    void age(String code, String column, int hours) {
        jdbc.update("update duel_match set " + column + " = now() - make_interval(hours => ?) where code = ?", hours, code);
    }

    /** The notifications {@code user} got about closed matches, as "title: detail". */
    List<String> notes(AppUser user) {
        return jdbc.queryForList("select title || ': ' || detail from notification where user_id = ? and title like '%closed' order by id",
                String.class, user.getId());
    }

    // ---- helpers

    String create(AppUser host, String deck, String settings) throws Exception {
        return JsonPath.read(create(host, deck, settings, 201).andReturn().getResponse().getContentAsString(), "$.code");
    }

    ResultActions create(AppUser host, String deck, String settings, int expected) throws Exception {
        return send(post("/api/duels/matches"), host, "{\"deck\": \"" + deck + "\", \"settings\": " + settings + "}")
                .andExpect(status().is(expected));
    }

    ResultActions play(AppUser user, String code, String hand) throws Exception {
        return send(post("/api/duels/matches/" + code + "/play"), user, "{\"hand\": \"" + hand + "\"}");
    }

    ResultActions call(AppUser user, String code, boolean heads) throws Exception {
        return send(post("/api/duels/matches/" + code + "/call"), user, "{\"heads\": " + heads + "}");
    }

    ResultActions choose(AppUser user, String code, boolean goFirst) throws Exception {
        return send(post("/api/duels/matches/" + code + "/choose"), user, "{\"goFirst\": " + goFirst + "}");
    }

    /** The duel service reports the duel over: {@code winner} 0 or 1, or null for a draw. */
    void finish(String duelId, Integer winner) {
        UUID id = UUID.fromString(duelId);
        DuelResult r = new DuelResult(winner, winner == null ? DuelResult.Reason.DRAW : DuelResult.Reason.LP, 1, 5, List.of(0, 8000));
        duels.put(id, new DuelServiceClient.Summary(id, "FINISHED", r, 100));
    }

    String editorDeck(AppUser owner, String name, String list) {
        CurrentUser u = new CurrentUser(owner.getId(), owner.getDisplayName(), null, "dev", "u" + owner.getId(), false);
        String id = decks.importDeck(name, null, list, u).id();
        return decks.deck(id, u).variants().getFirst().id();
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
