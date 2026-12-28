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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
        jdbc.execute("truncate bot_deck_folder, bot_deck, player_duel, gauntlet_extra_card, gauntlet_offer, gauntlet_player, gauntlet, ban_list_entry, ban_list_revision, ban_list, card, user_identity, app_user restart identity cascade");
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        elf = card("Gemini Elf", 69140098);
        dragon = card("Blue-Eyes White Dragon", 89631139);
        magician = card("Dark Magician", 46986414);
        ultimate = card("Blue-Eyes Ultimate Dragon", 23995346);
        when(service.configured()).thenReturn(true);
        when(service.start(any())).thenReturn(duel);
        when(service.get(any())).thenAnswer(i -> new DuelServiceClient.Summary(i.getArgument(0), "ACTIVE", null, 0));
        unplayable.clear();
        untested.clear();
        // The duel service's card check (YGO-132): every card playable and tested, but those the test says otherwise.
        when(service.support(any())).thenAnswer(i -> new DuelServiceClient.Support(((java.util.Collection<Integer>) i.getArgument(0))
                .stream().map(p -> new DuelServiceClient.CardSupport(p, !unplayable.contains(p), !untested.contains(p))).toList(),
                List.of("tcg-2008-03-01")));
    }

    final java.util.Set<Integer> unplayable = new java.util.HashSet<>(), untested = new java.util.HashSet<>();

    // ---- Editor decks (YGO-132)

    @Autowired com.ygoleague.deck.DeckService decks;

    /** One of the user's editor decks from a pasted list; returns its base's variant id (its id in the lobby). */
    String editorDeck(AppUser owner, String name, String list) {
        jdbc.update("update card set card_type = 'Fusion Monster', frame_type = 'fusion' where id = ?", ultimate);
        CurrentUser u = new CurrentUser(owner.getId(), owner.getDisplayName(), null, "dev", "u" + owner.getId(), false);
        String id = decks.importDeck(name, null, list, u).id();
        return decks.deck(id, u).variants().getFirst().id();
    }

    /** YGO-293: a deck can hold more than a duel takes; such a deck is refused with the count, before the duel service. */
    @Test
    void aDeckOverSixtyCardsCantDuel() throws Exception {
        String big = editorDeck(kaiba, "Pile", "61 Blue-Eyes White Dragon");
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + big + "\"}").andExpect(status().isBadRequest())
                .andExpect(r -> assertThat(r.getResponse().getContentAsString()).contains("61 Main Deck cards"));
        verify(service, org.mockito.Mockito.never()).start(any());
    }

    @Test
    void editorDecksAndVariantsAreDecksToo() throws Exception {
        String base = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon\n1 Blue-Eyes Ultimate Dragon");
        send(get("/api/duels/practice/decks"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(base))
                .andExpect(jsonPath("$[0].source").value("EDITOR"))
                .andExpect(jsonPath("$[0].name").value("Dragons"))
                .andExpect(jsonPath("$[0].cards").value(3));
        send(get("/api/duels/practice/decks"), kaiba, null).andExpect(jsonPath("$.length()").value(0));
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + base + "\"}").andExpect(status().isNotFound());
    }

    @Test
    void anEditorDeckMeetsARandomGauntletDeckOfAnyPoolOrOneOfYourDecks() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        deck(kaiba, "Older pool", "2005-01-01", "ENDED", true, magician, null);
        String mine = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon\n1 Blue-Eyes Ultimate Dragon");
        String other = editorDeck(yugi, "Elves", "2 Gemini Elf");

        String practiceId = com.jayway.jsonpath.JsonPath.read(send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        // YGO-193: a practice duel is no match's game, so its link never leads anyone to a match to watch.
        send(get("/api/duels/" + practiceId + "/match"), kaiba, null).andExpect(status().isNotFound());
        // YGO-194: anyone else with its link watches it: Yugi against the bot, from the neutral seat.
        jdbc.update("update app_user set avatar_card_id = (select min(id) from card), avatar_passcode = 46986414 where id = ?", yugi.getId());   // YGO-259: with their avatar
        send(get("/api/duels/" + practiceId + "/watchable"), kaiba, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.match").doesNotExist())
                .andExpect(jsonPath("$.player").value("Yugi"))
                .andExpect(jsonPath("$.playerAvatar").value(46986414))
                .andExpect(jsonPath("$.opponent").isNotEmpty());
        when(service.spectatorToken(UUID.fromString(practiceId))).thenReturn(new DuelServiceClient.Token("watch-token", java.time.Instant.now()));
        send(post("/api/duels/" + practiceId + "/watch"), kaiba, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("watch-token"));
        send(get("/api/duels/" + UUID.randomUUID() + "/watchable"), kaiba, null).andExpect(status().isNotFound());
        send(post("/api/duels/" + UUID.randomUUID() + "/watch"), kaiba, null).andExpect(status().isNotFound());
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(0).deck().main()).containsExactly(89631139, 89631139, 89631139);
        assertThat(spec.getValue().players().get(0).deck().extra()).containsExactly(23995346);
        assertThat(spec.getValue().players().get(1).deck().main()).as("a Gauntlet deck, whatever its pool")
                .containsExactly(46986414, 46986414, 46986414);

        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"random\": \"EDITOR\"}").andExpect(status().isCreated());
        verify(service, org.mockito.Mockito.times(2)).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).as("one of your other decks").containsExactly(69140098, 69140098);

        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + other + "\"}").andExpect(status().isCreated());
        send(get("/api/duels/practice/opponents?deck=" + mine), yugi, null)
                .andExpect(jsonPath("$[0].gauntlet").value("Older pool"))
                .andExpect(jsonPath("$[?(@.source == 'EDITOR')].id").value(org.hamcrest.Matchers.containsInAnyOrder(mine, other)));
    }

    @Test
    void anOlderDuelServiceThatCantSayStillDuels() throws Exception {
        org.mockito.Mockito.doThrow(new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_GATEWAY, "404")).when(service).support(any());
        String mine = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon");
        send(get("/api/duels/practice/check?deck=" + mine), yugi, null).andExpect(jsonPath("$.deckCards").doesNotExist());
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
    }

    @Test
    void aGauntletDeckCanMeetYourEditorDecks() throws Exception {
        String gauntlet = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        String dragons = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon");
        send(get("/api/duels/practice/opponents?deck=" + gauntlet), yugi, null)
                .andExpect(jsonPath("$[?(@.source == 'EDITOR')].id").value(org.hamcrest.Matchers.contains(dragons)));
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + gauntlet + "\", \"opponent\": \"" + dragons + "\"}")
                .andExpect(status().isCreated());
    }

    @Test
    void cardsTheEngineCantPlayAreRefusedAndUntestedOnesNoted() throws Exception {
        String mine = editorDeck(yugi, "Mixed", "3 Blue-Eyes White Dragon\n2 Dark Magician\n1 Gemini Elf");
        untested.add(46986414);    // Dark Magician: outside the tested pools
        send(get("/api/duels/practice/check?deck=" + mine), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.deckCards.unplayable.length()").value(0))
                .andExpect(jsonPath("$.deckCards.untested[0]").value("Dark Magician"))
                .andExpect(jsonPath("$.testedPools[0]").value("tcg-2008-03-01"));
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());

        unplayable.add(69140098);  // Gemini Elf: the engine can't
        send(get("/api/duels/practice/check?deck=" + mine), yugi, null)
                .andExpect(jsonPath("$.deckCards.unplayable[0]").value("Gemini Elf"));
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("can't play these cards in your deck yet: Gemini Elf")));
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
    void theDecksYouDuelledWithLastComeFirst() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        String gauntlet = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        String dragons = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon");
        send(get("/api/duels/practice/recent"), yugi, null).andExpect(jsonPath("$.length()").value(0));

        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + dragons + "\"}").andExpect(status().isCreated());
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + gauntlet + "\"}").andExpect(status().isCreated());
        jdbc.update("update player_duel set created_at = now() - interval '1 hour' where deck = ?", dragons);
        send(get("/api/duels/practice/recent"), yugi, null).andExpect(jsonPath("$").value(org.hamcrest.Matchers.contains(gauntlet, dragons)));

        // A hand test isn't a duel; a duel from before decks were recorded has none. Neither counts.
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"" + dragons + "\"}").andExpect(status().isCreated());
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose) values (?, 0, ?, 'PRACTICE')", UUID.randomUUID(), yugi.getId());
        send(get("/api/duels/practice/recent"), yugi, null).andExpect(jsonPath("$").value(org.hamcrest.Matchers.contains(gauntlet, dragons)));
        send(get("/api/duels/practice/recent"), kaiba, null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void someoneElsesDeckIsNotYoursToPlay() throws Exception {
        String theirs = deck(kaiba, "Kaiba Corp", "2008-03-01", "ENDED", true, dragon, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + theirs + "\"}").andExpect(status().isNotFound());
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"nonsense\"}").andExpect(status().isNotFound());
        verify(service, never()).start(any());
    }

    // ---- Hand tests (YGO-137)

    @Test
    void aHandTestPutsTheChosenCardsInYourHandAgainstAnOpponentThatDoesNothing() throws Exception {
        String base = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon\n2 Dark Magician\n1 Blue-Eyes Ultimate Dragon");
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"%s\", \"hand\": [%d, %d], \"second\": true}".formatted(base, dragon, dragon))
                .andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> captor = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(captor.capture());
        DuelSpec spec = captor.getValue();
        DuelSpec.Player me = spec.players().get(0), them = spec.players().get(1);
        assertThat(me.startingBoard()).extracting(DuelSpec.BoardCard::card).containsExactly(89631139, 89631139);
        assertThat(me.startingBoard()).allMatch(b -> b.zone() == DuelSpec.Zone.HAND);
        assertThat(me.deck().main()).as("the chosen copies leave the deck").containsExactlyInAnyOrder(89631139, 46986414, 46986414);
        assertThat(me.startingHand(spec.rules())).as("going second: 6 cards, the rest drawn").isEqualTo(4);
        assertThat(spec.firstPlayer()).as("you still take the first turn").isZero();
        assertThat(them.bot()).isEqualTo("passive");
        assertThat(them.deck().main()).as("cards for your effects to hit").hasSize(40).containsOnly(27288416);
        assertThat(them.startingHand(spec.rules())).isEqualTo(5);
        assertThat(them.drawPerTurn(spec.rules())).isEqualTo(1);
        send(get("/api/duels"), yugi, null).andExpect(jsonPath("$[0].purpose").value("HAND_TEST"))
                .andExpect(jsonPath("$[0].opponent").value("Dragons"));
    }

    @Test
    void aHandTestRefusesCardsTheDeckDoesntHaveEnoughOf() throws Exception {
        String base = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon\n1 Dark Magician");
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"%s\", \"hand\": [%d, %d]}".formatted(base, magician, magician))
                .andExpect(status().isBadRequest());
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"%s\", \"hand\": [%d]}".formatted(base, elf))
                .andExpect(status().isBadRequest());
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"%s\", \"hand\": [%d,%d,%d,%d,%d,%d]}"
                .formatted(base, dragon, dragon, dragon, dragon, dragon, dragon)).andExpect(status().isBadRequest());
        send(post("/api/duels/hand-test"), kaiba, "{\"deck\": \"%s\"}".formatted(base)).andExpect(status().isNotFound());
        verify(service, never()).start(any());
    }

    @Test
    void aNewHandDealsAgainFromTheSameSettingsAndReplacesTheOldOne() throws Exception {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        when(service.start(any())).thenReturn(first, second);
        String base = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon\n2 Dark Magician");
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"%s\", \"hand\": [%d]}".formatted(base, magician))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(first.toString()));
        send(post("/api/duels/" + first + "/new-hand"), kaiba, null).andExpect(status().isNotFound());
        send(post("/api/duels/" + first + "/new-hand"), yugi, null)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(second.toString()));
        ArgumentCaptor<DuelSpec> captor = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service, org.mockito.Mockito.times(2)).start(captor.capture());
        assertThat(captor.getAllValues().get(1).players().get(0).startingBoard())
                .extracting(DuelSpec.BoardCard::card).as("the chosen card stays chosen").containsExactly(46986414);
        assertThat(captor.getAllValues().get(1).players().get(0).startingHand(DuelSpec.Rules.DEFAULT)).isEqualTo(4);
        verify(service).delete(first);
        send(get("/api/duels"), yugi, null).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(second.toString()));
    }

    @Test
    void aNewDealCanChangeTheHandAndTheTurnOrderAndTheDuelPageSeesTheDecksCards() throws Exception {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        when(service.start(any())).thenReturn(first, second);
        String base = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon\n2 Dark Magician");
        send(post("/api/duels/hand-test"), yugi, "{\"deck\": \"%s\"}".formatted(base)).andExpect(status().isCreated());
        send(get("/api/duels/" + first + "/hand-test"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.deck").value("Dragons"))
                .andExpect(jsonPath("$.hand.length()").value(0))
                .andExpect(jsonPath("$.second").value(false))
                .andExpect(jsonPath("$.cards[0].name").value("Blue-Eyes White Dragon"))
                .andExpect(jsonPath("$.cards[0].copies").value(3))
                .andExpect(jsonPath("$.cards[1].copies").value(2));
        send(get("/api/duels/" + first + "/hand-test"), kaiba, null).andExpect(status().isNotFound());
        // YGO-194: a hand test stays private: no one else watches it.
        send(get("/api/duels/" + first + "/watchable"), kaiba, null).andExpect(status().isNotFound());
        send(post("/api/duels/" + first + "/watch"), kaiba, null).andExpect(status().isNotFound());
        send(post("/api/duels/" + first + "/new-hand"), yugi, "{\"hand\": [%d, %d, %d], \"second\": true}".formatted(dragon, dragon, magician))
                .andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> captor = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service, org.mockito.Mockito.times(2)).start(captor.capture());
        DuelSpec.Player me = captor.getAllValues().get(1).players().get(0);
        assertThat(me.startingBoard()).extracting(DuelSpec.BoardCard::card).containsExactly(89631139, 89631139, 46986414);
        assertThat(me.startingHand(DuelSpec.Rules.DEFAULT)).isEqualTo(3);
        send(get("/api/duels/" + second + "/hand-test"), yugi, null)
                .andExpect(jsonPath("$.hand.length()").value(3)).andExpect(jsonPath("$.second").value(true));
    }

    @Test
    void aPracticeDuelIsNoHandTest() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
        send(post("/api/duels/" + duel + "/new-hand"), yugi, null).andExpect(status().isNotFound());
    }

    @Test
    void theLobbysSettingsGoIntoTheDuel() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        deck(kaiba, "Kaiba Corp", "2008-03-01", "ENDED", true, dragon, null);
        String chosen = deck(kaiba, "Kaiba Land", "2008-03-01", "ENDED", true, magician, null);
        send(post("/api/duels/practice"), yugi, """
                {"deck": "%s", "opponent": "%s", "startingLp": 4000, "botLp": 16000, "startingHand": 6,
                 "drawPerTurn": 2, "firstPlayer": "BOT"}""".formatted(mine, chosen)).andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> captor = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(captor.capture());
        DuelSpec spec = captor.getValue();
        assertThat(spec.rules().startingLp()).isEqualTo(4000);
        assertThat(spec.rules().startingHand()).isEqualTo(6);
        assertThat(spec.rules().drawPerTurn()).isEqualTo(2);
        assertThat(spec.firstPlayer()).isEqualTo(1);
        assertThat(spec.players().get(0).startingLp(spec.rules())).isEqualTo(4000);
        assertThat(spec.players().get(1).startingLp(spec.rules())).isEqualTo(16000);
        assertThat(spec.players().get(1).deck().main()).containsExactly(46986414, 46986414, 46986414);
    }

    @Test
    void withoutSettingsTheDuelIsAsBeforeTheLobby() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> captor = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(captor.capture());
        assertThat(captor.getValue().rules()).isEqualTo(DuelSpec.Rules.DEFAULT);
        assertThat(captor.getValue().firstPlayer()).isNull();
        assertThat(captor.getValue().players().get(1).startingLp()).isNull();
    }

    @Test
    void theLobbyOpensOnTheLastDuelsSettings() throws Exception {
        // YGO-270: none before the first duel; then the last duel's, as it started (a refused start keeps nothing).
        send(get("/api/duels/lobby-settings"), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.bot").doesNotExist()).andExpect(jsonPath("$.player").doesNotExist());
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        String chosen = deck(kaiba, "Kaiba Land", "2008-03-01", "ENDED", true, magician, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"startingLp\": 0}").andExpect(status().isBadRequest());
        send(get("/api/duels/lobby-settings"), yugi, null).andExpect(jsonPath("$.bot").doesNotExist());
        send(post("/api/duels/practice"), yugi, """
                {"deck": "%s", "opponent": "%s", "startingLp": 4000, "botLp": 16000, "startingHand": 6, "drawPerTurn": 2,
                 "firstPlayer": "BOT", "masterRule": 3, "hardBot": true}""".formatted(mine, chosen)).andExpect(status().isCreated());
        send(get("/api/duels/lobby-settings"), yugi, null)
                .andExpect(jsonPath("$.bot.deck").value(mine))
                .andExpect(jsonPath("$.bot.opponent").value(chosen))
                .andExpect(jsonPath("$.bot.startingLp").value(4000))
                .andExpect(jsonPath("$.bot.botLp").value(16000))
                .andExpect(jsonPath("$.bot.firstPlayer").value("BOT"))
                .andExpect(jsonPath("$.bot.masterRule").value(3))
                .andExpect(jsonPath("$.bot.hardBot").value(true));
        send(get("/api/duels/lobby-settings"), kaiba, null).andExpect(jsonPath("$.bot").doesNotExist());   // each their own

        // Kept before a field existed: it reads as its default.
        jdbc.update("update lobby_settings set settings = ?::jsonb", "{\"deck\": \"" + mine + "\", \"startingLp\": 4000}");
        send(get("/api/duels/lobby-settings"), yugi, null)
                .andExpect(jsonPath("$.bot.startingLp").value(4000))
                .andExpect(jsonPath("$.bot.hardBot").value(false))
                .andExpect(jsonPath("$.bot.firstPlayer").value("COIN"));
        // Kept settings that no longer read at all: the lobby's defaults.
        jdbc.update("update lobby_settings set settings = '{\"startingLp\": \"lots\"}'::jsonb");
        send(get("/api/duels/lobby-settings"), yugi, null).andExpect(status().isOk()).andExpect(jsonPath("$.bot").doesNotExist());
    }

    @Test
    void aDuelAgainstTheHardBotSaysSo() throws Exception {
        // YGO-269: lists and replays tell the hard bot's duels apart; a duel against today's bot, and older ones, don't.
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"hardBot\": true}").andExpect(status().isCreated());
        send(get("/api/duels/" + duel), yugi, null).andExpect(jsonPath("$.hardBot").value(true));
        send(get("/api/duels"), yugi, null).andExpect(jsonPath("$[0].hardBot").value(true));
        // A duel from before YGO-269, which didn't keep it, reads as today's bot.
        jdbc.update("delete from player_duel");
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose, opponent) values (?, 0, ?, 'PRACTICE', 'Bot')", duel, yugi.getId());
        send(get("/api/duels/" + duel), yugi, null).andExpect(jsonPath("$.hardBot").value(false));
    }

    @Test
    void theBotsDecksAreThePoolsPublicOnesAndYours() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        String running = deck(kaiba, "Running", "2008-03-01", "OPEN", true, magician, null);
        String older = deck(kaiba, "Older pool", "2005-01-01", "ENDED", true, magician, null);
        deck(kaiba, "Kaiba Corp", "2008-03-01", "ENDED", true, dragon, null);
        send(get("/api/duels/practice/opponents?deck=" + mine), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].gauntlet").value("Battle City"))
                .andExpect(jsonPath("$[0].mine").value(true))
                .andExpect(jsonPath("$[1].gauntlet").value("Kaiba Corp"))
                .andExpect(jsonPath("$[1].owner").value("Kaiba"))
                .andExpect(jsonPath("$[1].source").value("GAUNTLET"));
        // A deck from a running Gauntlet or another pool can't be asked for by id either.
        for (String id : List.of(running, older))
            send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + id + "\"}")
                    .andExpect(status().isNotFound());
        send(get("/api/duels/practice/opponents?deck=" + running), yugi, null).andExpect(status().isNotFound());
        verify(service, never()).start(any());
    }

    @Test
    void aDeckThatBreaksTheBanListCantDuel() throws Exception {
        long list = banList("TCG 2008-03-01", java.util.Map.of(elf, "LIMITED", magician, "FORBIDDEN"));
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        String legal = deck(yugi, "Legal", "2008-03-01", "ENDED", true, dragon, null);
        String forbidden = deck(kaiba, "Kaiba Land", "2008-03-01", "ENDED", true, magician, null);

        send(get("/api/duels/practice/check?deck=" + mine + "&banList=" + list), yugi, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.deck[0].card").value("Gemini Elf"))
                .andExpect(jsonPath("$.deck[0].copies").value(3))
                .andExpect(jsonPath("$.deck[0].allowed").value(1))
                .andExpect(jsonPath("$.opponent").doesNotExist())
                .andExpect(jsonPath("$.randomDecks").value(1));   // Legal; not Kaiba Land, nor the deck itself
        send(get("/api/duels/practice/check?deck=" + legal + "&opponent=" + forbidden + "&banList=" + list), yugi, null)
                .andExpect(jsonPath("$.deck.length()").value(0))
                .andExpect(jsonPath("$.opponent[0].status").value("FORBIDDEN"));
        send(get("/api/duels/practice/check?deck=" + mine), yugi, null).andExpect(jsonPath("$.deck.length()").value(0));

        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"banList\": " + list + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Gemini Elf (3, 1 allowed)")));
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + legal + "\", \"opponent\": \"" + forbidden + "\", \"banList\": " + list + "}")
                .andExpect(status().isBadRequest());
        verify(service, never()).start(any());

        // A random opponent is only drawn from decks that keep to the list: here none but your own, so a mirror match.
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + legal + "\", \"banList\": " + list + "}").andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> captor = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service).start(captor.capture());
        assertThat(captor.getValue().players().get(1).deck().main()).containsExactly(89631139, 89631139, 89631139);
    }

    @Test
    void settingsOutOfRangeAreRefused() throws Exception {
        String mine = deck(yugi, "Battle City", "2008-03-01", "ENDED", true, elf, null);
        for (String setting : List.of("\"startingLp\": 0", "\"botLp\": 100001", "\"startingHand\": 21",
                "\"drawPerTurn\": -1", "\"banList\": 999"))
            send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", " + setting + "}").andExpect(status().isBadRequest());
        verify(service, never()).start(any());
    }

    // ---- Bot decks (YGO-150)

    /** YGO-153: bot decks are the shared [Bot Decks] library's decks in its top-level (format) folders, edited by any admin. */
    @Test
    void botDecksAreTheSharedLibrarysFormatFolders() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        long list = banList("TCG 2005-04-01", java.util.Map.of());
        String goat = folder("GOAT", list);
        send(get("/api/admin/bot-decks/plans"), yugi, null).andExpect(status().isForbidden());
        admin(put("/api/deck-folders/" + libraryFolders.get("GOAT") + "/ban-list").header("X-Deck-Library", "bots"), yugi, "{\"banListId\": " + (list + 99) + "}")
                .andExpect(status().isBadRequest());

        // Unfiled, a library deck isn't a bot deck; in a format folder it is, hidden until shown.
        String body = admin(post("/api/decks/import").header("X-Deck-Library", "bots"), yugi,
                "{\"name\": \"Chaos\", \"content\": \"3 Dark Magician\"}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String deck = JsonPath.read(body, "$.id");
        admin(get("/api/admin/bot-decks/decks/" + deck), yugi, null).andExpect(jsonPath("$.settings.folder").doesNotExist());
        admin(put("/api/decks/folder").header("X-Deck-Library", "bots"), kaiba,
                "{\"deckIds\": [\"" + deck + "\"], \"folderId\": \"" + libraryFolders.get("GOAT") + "\"}").andExpect(status().is2xxSuccessful());
        admin(get("/api/admin/bot-decks/decks/" + deck), kaiba, null)
                .andExpect(jsonPath("$.settings.folder").value("GOAT"))
                .andExpect(jsonPath("$.settings.banList").value("TCG 2005-04-01"))
                .andExpect(jsonPath("$.settings.hidden").value(true))
                .andExpect(jsonPath("$.notes.banList.length()").value(0));
        // It takes its folder's format: the ban list and its date as the cutoff.
        assertThat(jdbc.queryForObject("select format_ban_list_id from deck where name = 'Chaos'", Long.class)).isEqualTo(list);
        assertThat(jdbc.queryForObject("select format_tcg_cutoff::text from deck where name = 'Chaos'", String.class)).isEqualTo("2008-03-01");

        // In the library, not in Yugi's own decks; another admin edits it.
        admin(get("/api/decks").header("X-Deck-Library", "bots"), kaiba, null).andExpect(jsonPath("$.decks[*].name").value(org.hamcrest.Matchers.contains("Chaos")));
        admin(get("/api/decks"), yugi, null).andExpect(jsonPath("$.decks.length()").value(0));
        admin(get("/api/decks/" + deck), kaiba, null).andExpect(status().isOk()).andExpect(jsonPath("$.readOnly").value(false));
        // YGO-227: while it's hidden, a non-admin doesn't see it at all.
        send(get("/api/decks").header("X-Deck-Library", "bots"), kaiba, null)
                .andExpect(jsonPath("$.decks.length()").value(0)).andExpect(jsonPath("$.folders.length()").value(0));
        send(get("/api/decks/with-card").param("q", "Dark Magician").header("X-Deck-Library", "bots"), kaiba, null).andExpect(jsonPath("$.length()").value(0));
        send(get("/api/decks/" + deck), kaiba, null).andExpect(status().isNotFound());
        send(get("/api/decks/" + deck + "/deck.ydk"), kaiba, null).andExpect(status().isNotFound());
        // YGO-291: nor with a letter of its id percent-encoded, which the hidden-deck check used to pass by.
        String encoded = "%" + String.format("%02X", (int) deck.charAt(0)) + deck.substring(1);
        send(get(java.net.URI.create("/api/decks/" + encoded)), kaiba, null).andExpect(status().isNotFound());
        send(get(java.net.URI.create("/api/decks/" + encoded + "/deck.ydk")), kaiba, null).andExpect(status().isNotFound());
        admin(get(java.net.URI.create("/api/decks/" + encoded)), kaiba, null).andExpect(status().isOk());
        // An admin's own deck isn't a bot deck.
        String own = JsonPath.read(admin(post("/api/decks/import"), yugi, "{\"name\": \"Mine\", \"content\": \"3 Dark Magician\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");
        admin(get("/api/admin/bot-decks/decks/" + own), yugi, null).andExpect(status().isNotFound());

        // Hidden: out of random draws and non-admins' lobbies; admins still see it, marked.
        String mine = editorDeck(kaiba, "Dragons", "3 Blue-Eyes White Dragon");
        send(get("/api/duels/practice/opponents?deck=" + mine), kaiba, null).andExpect(jsonPath("$[?(@.source == 'BOT')]").isEmpty());
        admin(get("/api/duels/practice/opponents?deck=" + mine), kaiba, null)
                .andExpect(jsonPath("$[?(@.source == 'BOT')].name").value(org.hamcrest.Matchers.contains("Chaos (hidden)")));
        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFolder=" + goat), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(0));
        // YGO-291: nor by its id: a duel against it, or a check of it, as if there were no such deck.
        String hiddenBot = botDeckOf(deck);
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + hiddenBot + "\"}")
                .andExpect(status().isNotFound());
        send(get("/api/duels/practice/check?deck=" + mine + "&opponent=" + hiddenBot), kaiba, null).andExpect(status().isNotFound());
        admin(get("/api/duels/practice/check?deck=" + mine + "&opponent=" + hiddenBot), kaiba, null).andExpect(status().isOk());
        send(put("/api/admin/bot-decks/decks/" + deck + "/hidden"), kaiba, "{\"hidden\": false}").andExpect(status().isForbidden());
        admin(put("/api/admin/bot-decks/decks/" + deck + "/hidden"), yugi, "{\"hidden\": false}").andExpect(status().isNoContent());
        send(get("/api/duels/practice/opponents?deck=" + mine), kaiba, null)
                .andExpect(jsonPath("$[?(@.source == 'BOT')].name").value(org.hamcrest.Matchers.contains("Chaos")))
                .andExpect(jsonPath("$[?(@.source == 'BOT')].view").value(org.hamcrest.Matchers.contains("/decks/" + deck)));
        // YGO-227: once shown, a non-admin looks (and exports), marked read-only, but changes nothing, header or not.
        send(get("/api/decks").header("X-Deck-Library", "bots"), kaiba, null).andExpect(jsonPath("$.decks[*].name").value(org.hamcrest.Matchers.contains("Chaos")))
                .andExpect(jsonPath("$.folders[*].name").value(org.hamcrest.Matchers.contains("GOAT")));
        send(get("/api/decks"), kaiba, null).andExpect(jsonPath("$.decks[?(@.name == 'Chaos')]").isEmpty());
        send(get("/api/decks/" + deck), kaiba, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Chaos")).andExpect(jsonPath("$.readOnly").value(true));
        send(get("/api/decks/" + deck + "/deck.ydk"), kaiba, null).andExpect(status().isOk());
        send(put("/api/decks/" + deck + "/name"), kaiba, "{\"name\": \"Mine now\"}").andExpect(status().isForbidden());
        send(post("/api/decks/delete").header("X-Deck-Library", "bots"), kaiba, "{\"deckIds\": [\"" + deck + "\"]}").andExpect(status().isForbidden());
        send(post("/api/decks/import").header("X-Deck-Library", "bots"), kaiba, "{\"name\": \"Sneaky\", \"content\": \"3 Dark Magician\"}")
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from deck where name in ('Mine now', 'Sneaky') or deleted_at is not null", Integer.class)).isZero();
        // Copying it is importing its .ydk into your own decks (no header).
        send(post("/api/decks/import"), kaiba, "{\"name\": \"Chaos\", \"content\": \"3 Dark Magician\"}").andExpect(status().isOk());
        send(get("/api/decks"), kaiba, null).andExpect(jsonPath("$.decks[?(@.name == 'Chaos')]").isNotEmpty());

        // Live: an edit in the library is what the bot plays.
        jdbc.update("update deck_entry set copies = 2 where variant_id in (select id from deck_variant where deck_id = "
                + "(select id from deck where user_id = (select id from app_user where system_key = 'bot-decks')))");
        String bot = botDeckOf(deck);
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + bot + "\"}").andExpect(status().isCreated());
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(46986414, 46986414);
    }

    /** YGO-153: anyone's top-level folder can have a ban list, which its decks (subfolders included) take as their format. */
    @Test
    void aFoldersBanListIsItsDecksFormat() throws Exception {
        long list = banList("TCG 2005-04-01", java.util.Map.of());
        String top = JsonPath.read(send(post("/api/deck-folders"), kaiba, "{\"name\": \"GOAT\"}").andReturn().getResponse().getContentAsString(), "$.id");
        String sub = JsonPath.read(send(post("/api/deck-folders"), kaiba, "{\"name\": \"Chaos\", \"parentId\": \"" + top + "\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");
        String deck = JsonPath.read(send(post("/api/decks/import"), kaiba, "{\"name\": \"Turbo\", \"folderId\": \"" + sub + "\", \"content\": \"3 Dark Magician\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");

        send(put("/api/deck-folders/" + sub + "/ban-list"), kaiba, "{\"banListId\": " + list + "}").andExpect(status().isBadRequest());
        send(put("/api/deck-folders/" + top + "/ban-list"), yugi, "{\"banListId\": " + list + "}").andExpect(status().isNotFound());
        send(put("/api/deck-folders/" + top + "/ban-list"), kaiba, "{\"banListId\": " + list + "}").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select format_ban_list_id from deck where name = 'Turbo'", Long.class)).isEqualTo(list);
        assertThat(jdbc.queryForObject("select format_tcg_cutoff::text from deck where name = 'Turbo'", String.class)).isEqualTo("2008-03-01");

        // The folder decides: a format picked on the deck goes back to the folder's.
        send(put("/api/decks/" + deck + "/format"), kaiba, "{\"banListId\": null, \"tcgCutoff\": null}").andExpect(status().is2xxSuccessful());
        assertThat(jdbc.queryForObject("select format_ban_list_id from deck where name = 'Turbo'", Long.class)).isEqualTo(list);
        // Out of the folder, it keeps the format it had.
        send(put("/api/decks/folder"), kaiba, "{\"deckIds\": [\"" + deck + "\"], \"folderId\": null}").andExpect(status().is2xxSuccessful());
        send(put("/api/deck-folders/" + top + "/ban-list"), kaiba, "{\"banListId\": null}").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select format_ban_list_id from deck where name = 'Turbo'", Long.class)).isEqualTo(list);
    }

    @Test
    void theBotPlaysABotDeckChosenOrDrawnFromAFolder() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        long list = banList("TCG 2005-04-01", java.util.Map.of());
        String goat = folder("GOAT", list), edison = folder("Edison", null);
        String goatDeck = botDeck("GOAT", "Chaos", "3 Dark Magician");
        botDeck("Edison", "Elves", "2 Gemini Elf");
        // Kaiba isn't an admin; he duels against them all the same.
        String mine = editorDeck(kaiba, "Dragons", "3 Blue-Eyes White Dragon");

        send(get("/api/duels/practice/bot-folders"), kaiba, null)
                .andExpect(jsonPath("$[*].name").value(org.hamcrest.Matchers.contains("Edison", "GOAT")))
                .andExpect(jsonPath("$[1].banListId").value(list));
        send(get("/api/duels/practice/opponents?deck=" + mine), kaiba, null)
                .andExpect(jsonPath("$[?(@.source == 'BOT')].name").value(org.hamcrest.Matchers.contains("Elves", "Chaos")))
                .andExpect(jsonPath("$[?(@.id == '" + goatDeck + "')].folders[0]").value("GOAT"))
                .andExpect(jsonPath("$[?(@.id == '" + goatDeck + "')].banListId").value((int) list));
        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFolder=" + goat), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(1));
        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT"), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(2));

        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + goatDeck + "\"}").andExpect(status().isCreated());
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(46986414, 46986414, 46986414);

        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"random\": \"BOT\", \"botFolder\": \"" + edison + "\"}")
                .andExpect(status().isCreated());
        verify(service, org.mockito.Mockito.times(2)).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(69140098, 69140098);

        // An editor deck's random opponent is a bot deck by default, once there are any.
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
        verify(service, org.mockito.Mockito.times(3)).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main().getFirst()).isIn(46986414, 69140098);

        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFolder=nope"), kaiba, null).andExpect(status().isNotFound());
    }

    /** YGO-222: a library deck's variant built for another ban list is a bot deck in that list's folders, playing the variant. */
    @Test
    void aVariantForAnotherListIsABotDeckInThatListsFolders() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        long goatList = banList("TCG 2005-04-01", java.util.Map.of()), edisonList = banList("TCG 2010-03-01", java.util.Map.of());
        folder("GOAT", goatList);
        String edison = folder("Edison", edisonList);
        String chaos = botDeck("GOAT", "Chaos", "3 Dark Magician");
        String deck = deckOf(chaos);
        String mine = editorDeck(kaiba, "Dragons", "3 Blue-Eyes White Dragon");

        String body = admin(post("/api/decks/" + deck + "/variants").header("X-Deck-Library", "bots"), yugi, "{\"name\": \"Edison\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String variant = JsonPath.read(body, "$.id");
        String sameList = JsonPath.read(admin(post("/api/decks/" + deck + "/variants").header("X-Deck-Library", "bots"), yugi,
                "{\"name\": \"GOAT again\"}").andReturn().getResponse().getContentAsString(), "$.id");
        admin(put("/api/decks/" + deck + "/variants/" + sameList + "/format").header("X-Deck-Library", "bots"), yugi,
                "{\"banListId\": " + goatList + "}").andExpect(status().is2xxSuccessful());
        send(get("/api/duels/practice/opponents?deck=" + mine), kaiba, null)
                .andExpect(jsonPath("$[?(@.source == 'BOT')].name").value(org.hamcrest.Matchers.contains("Chaos")));

        admin(put("/api/decks/" + deck + "/variants/" + variant + "/format").header("X-Deck-Library", "bots"), yugi,
                "{\"banListId\": " + edisonList + "}").andExpect(status().is2xxSuccessful());
        String asBot = publicIds.encode(com.ygoleague.common.PublicIdType.BOT_DECK_VARIANT,
                publicIds.decode(com.ygoleague.common.PublicIdType.DECK_VARIANT, variant).orElseThrow());
        send(get("/api/duels/practice/opponents?deck=" + mine), kaiba, null)
                .andExpect(jsonPath("$[?(@.source == 'BOT')].name").value(org.hamcrest.Matchers.contains("Chaos › Edison", "Chaos")))
                .andExpect(jsonPath("$[?(@.id == '" + asBot + "')].folders[0]").value("Edison"))
                .andExpect(jsonPath("$[?(@.id == '" + asBot + "')].banListId").value((int) edisonList))
                .andExpect(jsonPath("$[?(@.id == '" + chaos + "')].banListId").value((int) goatList));
        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFolder=" + edison), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(1));

        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + asBot + "\"}").andExpect(status().isCreated());
        verify(service).start(spec.capture());
        assertThat(spec.getValue().players().get(1).deck().main()).containsExactly(46986414, 46986414, 46986414);
    }

    /** YGO-151: only site admins may duel with the bot's cards shown; the spec carries it to the duel service. */
    @Test
    void aRandomBotDeckForTheBanListComesFromEveryFolderOfThatList() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        long goatList = banList("TCG 2005-04-01", java.util.Map.of()), edisonList = banList("TCG 2010-03-01", java.util.Map.of());
        folder("GOAT", goatList);
        folder("GOAT Control", goatList);
        folder("Edison", edisonList);
        botDeck("GOAT", "Chaos", "3 Dark Magician");
        botDeck("GOAT Control", "Elves", "2 Gemini Elf");
        botDeck("Edison", "Dragons", "3 Blue-Eyes White Dragon");
        String mine = editorDeck(kaiba, "Dragons", "3 Blue-Eyes White Dragon");

        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFormat=true&banList=" + goatList), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(2));
        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFormat=true&banList=" + edisonList), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(1));
        // No folder of that list (here: none at all): nothing to draw, so the bot mirrors you.
        send(get("/api/duels/practice/check?deck=" + mine + "&random=BOT&botFormat=true"), kaiba, null)
                .andExpect(jsonPath("$.randomDecks").value(0));

        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        for (int i = 1; i <= 6; i++) {
            send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"random\": \"BOT\", \"botFormat\": true, \"banList\": " + goatList + "}")
                    .andExpect(status().isCreated());
            verify(service, org.mockito.Mockito.times(i)).start(spec.capture());
            assertThat(spec.getValue().players().get(1).deck().main().getFirst()).as("a GOAT deck, never Edison's").isIn(46986414, 69140098);
            jdbc.update("update player_duel set status = 'FINISHED'");   // room under the cap on unfinished duels
        }
    }

    @Test
    void onlyAdminsSeeTheBotsCards() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        String mine = editorDeck(yugi, "Dragons", "3 Blue-Eyes White Dragon");
        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"reveal\": true}").andExpect(status().isForbidden());
        verify(service, never()).start(any());

        send(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\"}").andExpect(status().isCreated());
        admin(post("/api/duels/practice"), yugi, "{\"deck\": \"" + mine + "\", \"reveal\": true}").andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service, org.mockito.Mockito.times(2)).start(spec.capture());
        assertThat(spec.getAllValues()).extracting(DuelSpec::reveal).containsExactly(false, true);
    }

    /** YGO-152: a bot deck's game plan, set on the admin page, goes with it into the duel (chosen or drawn at random). */
    @Test
    void aBotDecksGamePlanGoesWithItIntoTheDuel() throws Exception {
        when(service.start(any())).thenAnswer(i -> UUID.randomUUID());
        when(service.plans()).thenReturn(List.of(new DuelServiceClient.Plan("demise-koa", "Demise, King of Armageddon", "...", "deck")));
        String goat = folder("GOAT", null);
        String bot = botDeck("GOAT", "Chaos", "3 Dark Magician"), deck = deckOf(bot);
        String mine = editorDeck(kaiba, "Dragons", "3 Blue-Eyes White Dragon");

        admin(get("/api/admin/bot-decks/plans"), yugi, null).andExpect(jsonPath("$.plans[0].id").value("demise-koa")).andExpect(jsonPath("$.plans[0].kind").value("deck"));
        admin(get("/api/admin/bot-decks/decks/" + deck), yugi, null).andExpect(jsonPath("$.settings.plan").doesNotExist());
        send(put("/api/admin/bot-decks/decks/" + deck + "/plan"), yugi, "{\"plan\": \"demise-koa\"}").andExpect(status().isForbidden());
        admin(put("/api/admin/bot-decks/decks/" + deck + "/plan"), yugi, "{\"plan\": \"demise-koa\"}").andExpect(status().isNoContent());
        admin(get("/api/admin/bot-decks/decks/" + deck), yugi, null).andExpect(jsonPath("$.settings.plan").value("demise-koa"));

        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"opponent\": \"" + bot + "\"}").andExpect(status().isCreated());
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"random\": \"BOT\"}").andExpect(status().isCreated());
        send(post("/api/duels/practice"), kaiba, "{\"deck\": \"" + mine + "\", \"random\": \"EDITOR\"}").andExpect(status().isCreated());
        ArgumentCaptor<DuelSpec> spec = ArgumentCaptor.forClass(DuelSpec.class);
        verify(service, org.mockito.Mockito.times(3)).start(spec.capture());
        assertThat(spec.getAllValues()).extracting(s -> s.players().get(1).plan()).containsExactly("demise-koa", "demise-koa", null);
        assertThat(spec.getAllValues()).extracting(s -> s.players().get(0).plan()).containsOnlyNulls();

        admin(put("/api/admin/bot-decks/decks/" + deck + "/plan"), yugi, "{\"plan\": null}").andExpect(status().isNoContent());
        admin(get("/api/admin/bot-decks/decks/" + deck), yugi, null).andExpect(jsonPath("$.settings.plan").doesNotExist());
    }

    @Autowired com.ygoleague.common.PublicIds publicIds;
    /** The [Bot Decks] library's folders made by {@link #folder}, by name: their deck editor ids. */
    final java.util.Map<String, String> libraryFolders = new java.util.HashMap<>();

    /** A format folder in the [Bot Decks] library (YGO-153); returns its lobby id. */
    String folder(String name, Long banList) throws Exception {
        String body = admin(post("/api/deck-folders").header("X-Deck-Library", "bots"), yugi, "{\"name\": \"" + name + "\"}")
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        libraryFolders.put(name, id);
        if (banList != null) {
            admin(put("/api/deck-folders/" + id + "/ban-list").header("X-Deck-Library", "bots"), yugi, "{\"banListId\": " + banList + "}")
                    .andExpect(status().isNoContent());
        }
        return publicIds.encode(com.ygoleague.common.PublicIdType.BOT_DECK_FOLDER,
                publicIds.decode(com.ygoleague.common.PublicIdType.DECK_FOLDER, id).orElseThrow());
    }

    /** A shown bot deck: a library deck in format folder {@code folder}, from a pasted list; returns its lobby id. */
    String botDeck(String folder, String name, String list) throws Exception {
        String body = admin(post("/api/decks/import").header("X-Deck-Library", "bots"), yugi,
                "{\"name\": \"" + name + "\", \"folderId\": \"" + libraryFolders.get(folder) + "\", \"content\": \"" + list + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String deck = JsonPath.read(body, "$.id");
        admin(put("/api/admin/bot-decks/decks/" + deck + "/hidden"), yugi, "{\"hidden\": false}").andExpect(status().isNoContent());
        return botDeckOf(deck);
    }

    String botDeckOf(String deck) {
        return publicIds.encode(com.ygoleague.common.PublicIdType.BOT_DECK, publicIds.decode(com.ygoleague.common.PublicIdType.DECK, deck).orElseThrow());
    }

    String deckOf(String botDeck) {
        return publicIds.encode(com.ygoleague.common.PublicIdType.DECK, publicIds.decode(com.ygoleague.common.PublicIdType.BOT_DECK, botDeck).orElseThrow());
    }

    private ResultActions admin(MockHttpServletRequestBuilder req, AppUser user, String body) throws Exception {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), true);
        req.with(csrf()).with(authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev")));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    // ---- fixtures

    /** An official ban list with one revision. */
    long banList(String name, java.util.Map<Long, String> entries) {
        long list = jdbc.queryForObject("""
                insert into ban_list (official_key, name, effective_date) values (?, ?, '2008-03-01') returning id""",
                Long.class, "tcg/" + name, name);
        long revision = jdbc.queryForObject("""
                insert into ban_list_revision (ban_list_id, revision, content_hash) values (?, 1, 'x') returning id""",
                Long.class, list);
        entries.forEach((card, status) -> jdbc.update(
                "insert into ban_list_entry (revision_id, card_id, status) values (?, ?, ?)", revision, card, status));
        return list;
    }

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
