package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.support.PostgresTestConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A human against a bot over the real socket, with the answer log in a real Postgres (YGO-110): play, leave, come
 * back after the duel left memory, play on to the end. Needs the native core and Docker (skipped without Docker:
 * CI's macOS runner has none; the Linux one runs it).
 */
@Tag("engine")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.secret=test-secret",
        "app.engine.library=${duel.engine.library}",
        "app.engine.vendor=${duel.engine.vendor}",
        "app.sessions.idle=0s",
        "app.sessions.sweep=1h",
        "app.sessions.allowed-origins=*",
        "app.sessions.socket-rate=100000"})   // the tests answer at machine speed (RateLimitTest has the limit)
@Import({PostgresTestConfig.class, DuelSocketTest.TestClock.class})
class DuelSocketTest {

    static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    int port;

    @Autowired
    DuelSessions sessions;

    @Autowired
    MutableClock time;

    /** The service's clock, moved on by the tests (the turn clock, an opponent away). */
    static final class MutableClock extends java.time.Clock {
        volatile java.time.Duration offset = java.time.Duration.ZERO;

        void advance(java.time.Duration d) {
            offset = offset.plus(d);
        }

        @Override
        public java.time.ZoneId getZone() {
            return java.time.ZoneOffset.UTC;
        }

        @Override
        public java.time.Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public java.time.Instant instant() {
            return java.time.Instant.now().plus(offset);
        }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class TestClock {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    final HttpClient http = HttpClient.newHttpClient();

    @Test
    void aHumanPlaysABotLeavesComesBackAndFinishes() throws Exception {
        JsonNode created = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201);
        String id = created.get("id").asString();

        Client client = connect(id, 0);
        JsonNode state = client.next("state");
        assertThat(state.get("seat").intValue()).isZero();
        assertThat(state.get("waitingFor").asString()).isEqualTo("you");
        assertThat(state.at("/prompt/kind").asString()).isEqualTo("SelectIdleCmd");
        assertThat(state.at("/board/opponent/hand").size()).isZero();          // hidden
        assertThat(state.at("/board/opponent/handCount").intValue()).isEqualTo(5);
        assertThat(state.at("/board/me/hand/0/name").asString()).isNotBlank();               // names for the screen
        assertThat(state.at("/prompt/summonable/0/name").asString()).isNotBlank();

        // A stale answer is refused, and the state resent.
        client.send(answerMessage(state.get("seq").intValue() + 1, JSON.readTree("{\"action\": 7}")));
        assertThat(client.next("error").get("message").asString()).contains("out of date");
        state = client.next("state");

        for (int i = 0; i < 6 && !finished(state); i++) state = play(client, state);
        int seqBefore = state.get("seq").intValue();
        JsonNode boardBefore = state.get("board");
        client.close();

        // Away long enough for the duel to leave memory; it comes back by replay.
        Thread.sleep(200);
        sessions.closeIdle();
        assertThat(sessions.inMemory()).isZero();
        client = connect(id, 0);
        state = client.next("state");
        assertThat(state.get("seq").intValue()).isEqualTo(seqBefore);
        assertThat(state.get("board")).isEqualTo(boardBefore);

        for (int i = 0; i < 500 && !finished(state); i++) state = play(client, state);
        assertThat(finished(state)).isTrue();
        assertThat(state.get("prompt").isNull()).isTrue();
        JsonNode summary = internal("GET", "/internal/duels/" + id, null, 200);
        assertThat(summary.get("status").asString()).isEqualTo("FINISHED");
        assertThat(summary.at("/result/winner").intValue()).isEqualTo(1);   // the human only ever ends their turn
        assertThat(summary.get("answers").intValue()).isEqualTo(state.get("seq").intValue());

        // YGO-228: the whole record for the admin export, every answer in order, each base64.
        JsonNode log = internal("GET", "/internal/duels/" + id + "/log", null, 200);
        assertThat(log.get("status").asString()).isEqualTo("FINISHED");
        assertThat(log.at("/spec/seed").longValue()).isEqualTo(LiveDuelTest.humanVsBot(0).seed());
        assertThat(log.get("answers").size()).isEqualTo(summary.get("answers").intValue());
        assertThat(log.at("/answers/0/seq").intValue()).isZero();
        assertThat(java.util.Base64.getDecoder().decode(log.at("/answers/0/answer").asString())).isNotEmpty();
        internal("GET", "/internal/duels/" + java.util.UUID.randomUUID() + "/log", null, 404);
        client.close();
    }

    @Test
    void theBotsMovesComeAsStepsBeforeTheFinalState() throws Exception {
        // The bot goes first: nothing is played until you connect, so you see its turn.
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(1)), 201).get("id").asString();
        assertThat(internal("GET", "/internal/duels/" + id, null, 200).get("answers").intValue()).isZero();

        Client client = connect(id, 0);
        JsonNode state = client.next("state");
        assertThat(state.get("waitingFor").asString()).isEqualTo("opponent");

        // Play on (ending every turn) and collect what arrives: steps, each followed by a state.
        int stepMessages = 0, steps = 0;
        for (int i = 0; i < 200 && !finished(state); i++) {
            JsonNode m = client.next(null);
            switch (m.get("type").asString()) {
                case "steps" -> {
                    stepMessages++;
                    for (JsonNode step : m.get("steps")) {
                        steps++;
                        assertThat(step.get("prompt").isNull()).isTrue();             // nothing to answer mid-playback
                        assertThat(step.get("board").get("me").get("hand")).isNotNull();
                    }
                    JsonNode after = client.next(null);
                    assertThat(after.get("type").asString()).isEqualTo("state");      // the final state follows at once
                    state = after;
                }
                case "state" -> state = m;
                default -> throw new AssertionError("unexpected " + m);
            }
            if ("you".equals(state.path("waitingFor").asString(""))) client.send(answerMessage(state.get("seq").intValue(), answerTo(state.get("prompt"))));
        }
        assertThat(stepMessages).isPositive();
        assertThat(steps).isGreaterThan(stepMessages);   // the bot's turns come in several steps
        client.close();
    }

    @Test
    void aFinishedDuelReplaysTurnByTurnFromItsPlayersSeat() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201).get("id").asString();
        Client client = connect(id, 0);
        JsonNode state = client.next("state");
        internal("GET", "/internal/duels/" + id + "/replay?player=0&turn=1", null, 409);   // not over yet
        for (int i = 0; i < 500 && !finished(state); i++) state = play(client, state);
        client.close();
        int turns = internal("GET", "/internal/duels/" + id, null, 200).at("/result/turns").intValue();

        JsonNode first = internal("GET", "/internal/duels/" + id + "/replay?player=0&turn=1", null, 200);
        assertThat(first.get("turns").intValue()).isEqualTo(turns);
        assertThat(first.get("steps").size()).isPositive();
        for (JsonNode step : first.get("steps")) {
            assertThat(step.get("prompt").isNull()).isTrue();
            assertThat(step.at("/board/turn").intValue()).isEqualTo(1);
            // YGO-151 (Theo): replays show the bot's hand too, card for card.
            assertThat(step.at("/board/opponent/hand").size()).isEqualTo(step.at("/board/opponent/handCount").intValue());
            // YGO-154: and both decks in order, card for card.
            assertThat(step.at("/board/opponent/deck").size()).isEqualTo(step.at("/board/opponent/deckCount").intValue());
            assertThat(step.at("/board/me/deck").size()).isEqualTo(step.at("/board/me/deckCount").intValue());
        }
        // The decks as brought, named.
        DuelSpec spec = LiveDuelTest.humanVsBot(0);
        assertThat(JSON.treeToValue(first.at("/decks/me/main"), Integer[].class))
                .containsExactlyElementsOf(spec.players().get(0).deck().main());
        assertThat(JSON.treeToValue(first.at("/decks/opponent/main"), Integer[].class))
                .containsExactlyElementsOf(spec.players().get(1).deck().main());
        for (JsonNode c : first.at("/decks/me/main")) assertThat(first.at("/names/" + c.intValue()).isString()).isTrue();
        // A card drawn is the one the step before showed on top (the deck's last).
        if (turns >= 2) {
            JsonNode second = internal("GET", "/internal/duels/" + id + "/replay?player=0&turn=2", null, 200);
            java.util.List<JsonNode> all = new java.util.ArrayList<>();
            first.get("steps").forEach(all::add);
            second.get("steps").forEach(all::add);
            boolean checked = false;
            for (int i = 1; i < all.size(); i++) {
                for (String side : new String[] {"me", "opponent"}) {
                    JsonNode before = all.get(i - 1).at("/board/" + side), after = all.get(i).at("/board/" + side);
                    if (after.get("deckCount").intValue() != before.get("deckCount").intValue() - 1) continue;
                    if (after.get("handCount").intValue() != before.get("handCount").intValue() + 1) continue;
                    int top = before.get("deck").get(before.get("deck").size() - 1).intValue();
                    assertThat(after.get("hand")).anySatisfy(c -> assertThat(c.get("code").intValue()).isEqualTo(top));
                    checked = true;
                }
            }
            assertThat(checked).isTrue();
        }
        assertThat(first.get("steps")).anySatisfy(step -> assertThat(step.at("/board/opponent/hand").size()).isPositive());
        JsonNode end = internal("GET", "/internal/duels/" + id + "/replay?player=0&turn=" + turns, null, 200);
        JsonNode last = end.get("steps").get(end.get("steps").size() - 1);
        assertThat(last.get("status").asString()).isEqualTo("FINISHED");
        assertThat(last.at("/result/winner").intValue()).isEqualTo(1);
        // The replay ends on the board the player last saw live, with the bot's hidden cards shown on top (YGO-151).
        ObjectNode replayed = (ObjectNode) last.get("board").deepCopy(), live = (ObjectNode) state.get("board").deepCopy();
        replayed.remove("recent");
        live.remove("recent");
        ((ObjectNode) replayed.get("me")).remove("deck");
        // Live, your Deck's contents (YGO-305); a replay has its order instead.
        assertThat(((ObjectNode) live.get("me")).remove("deckCards")).hasSize(live.at("/me/deckCount").intValue());
        assertThat(replayed.get("me").has("deckCards")).isFalse();
        assertThat(replayed.get("me")).isEqualTo(live.get("me"));
        assertThat(replayed.at("/opponent/handCount")).isEqualTo(live.at("/opponent/handCount"));
        assertThat(replayed.at("/opponent/graveyard")).isEqualTo(live.at("/opponent/graveyard"));
        assertThat(replayed.at("/opponent/deckCount")).isEqualTo(live.at("/opponent/deckCount"));
        replayed.remove("opponent");
        live.remove("opponent");
        assertThat(replayed).isEqualTo(live);

        // YGO-291: sealed (the match or Gauntlet still on), each step is what the player saw live, and only their own
        // deck is listed.
        JsonNode sealed = internal("GET", "/internal/duels/" + id + "/replay?player=0&turn=1&sealed=true", null, 200);
        assertThat(sealed.get("sealed").booleanValue()).isTrue();
        assertThat(sealed.at("/decks/me/main").size()).isEqualTo(spec.players().get(0).deck().main().size());
        assertThat(sealed.at("/decks/opponent").isMissingNode()).isTrue();
        java.util.Set<String> own = new java.util.HashSet<>();
        spec.players().get(0).deck().main().forEach(c -> own.add(String.valueOf(c)));
        spec.players().get(0).deck().extra().forEach(c -> own.add(String.valueOf(c)));
        assertThat(sealed.get("names").propertyNames()).as("named: only your own deck's cards").isSubsetOf(own);
        for (JsonNode step : sealed.get("steps")) {
            assertThat(step.at("/board/opponent/deck").isMissingNode()).isTrue();
            assertThat(step.at("/board/me/deck").size()).isEqualTo(step.at("/board/me/deckCount").intValue());
            assertThat(step.at("/board/opponent/hand").size()).as("hidden, as live").isZero();
        }
        JsonNode sealedEnd = internal("GET", "/internal/duels/" + id + "/replay?player=0&turn=" + turns + "&sealed=true", null, 200);
        ObjectNode sealedLast = (ObjectNode) sealedEnd.get("steps").get(sealedEnd.get("steps").size() - 1).get("board").deepCopy();
        sealedLast.remove("recent");
        ((ObjectNode) sealedLast.get("me")).remove("deck");
        ObjectNode liveAgain = (ObjectNode) state.get("board").deepCopy();
        liveAgain.remove("recent");
        assertThat(sealedLast).as("the board as it was live, opponent's side and all").isEqualTo(liveAgain);
    }

    @Test
    void conceding() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201).get("id").asString();
        Client client = connect(id, 0);
        client.next("state");
        client.send("{\"type\": \"concede\"}");
        JsonNode state = client.next("state");
        assertThat(state.get("status").asString()).isEqualTo("FINISHED");
        assertThat(state.at("/result/reason").asString()).isEqualTo("CONCEDED");
        assertThat(internal("GET", "/internal/duels/" + id, null, 200).at("/result/winner").intValue()).isEqualTo(1);
        client.close();
    }

    /** YGO-293: a token connects once; a duel takes a few tabs per player; a deck over a duel's size is refused. */
    @Test
    void socketsAreLimited() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201).get("id").asString();
        String token = internal("POST", "/internal/duels/" + id + "/tokens", "{\"player\": 0}", 200).get("token").asString();
        Client first = connectWith(token);
        first.next("state");
        Client again = connectWith(token);
        assertThat(again.closed.poll(5, TimeUnit.SECONDS)).isEqualTo(1008);   // policy: a valid token is needed

        java.util.List<Client> tabs = new java.util.ArrayList<>(java.util.List.of(first));
        for (int i = 1; i < DuelSessions.MAX_PER_PLAYER; i++) {
            Client c = connect(id, 0);
            c.next("state");
            tabs.add(c);
        }
        Client tooMany = connect(id, 0);
        assertThat(tooMany.next("error").get("message").asString()).contains("too many tabs");
        assertThat(tooMany.closed.poll(5, TimeUnit.SECONDS)).isNotNull();
        for (Client c : tabs) c.close();

        DuelSpec spec = LiveDuelTest.humanVsBot(0);
        java.util.List<Integer> big = java.util.Collections.nCopies(DuelSpec.MAX_MAIN + 1, spec.players().get(0).deck().main().getFirst());
        DuelSpec tooBig = new DuelSpec(spec.seed(), spec.rules(), java.util.List.of(
                new DuelSpec.Player(spec.players().get(0).controller(), null, new DuelSpec.Deck(big, java.util.List.of()), null, null, null, null, null),
                spec.players().get(1)), spec.firstPlayer());
        internal("POST", "/internal/duels", JSON.writeValueAsString(tooBig), 400);
    }

    @Test
    void deletingADuelErasesItAndDisconnectsItsPlayers() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201).get("id").asString();
        Client client = connect(id, 0);
        client.next("state");
        internal("DELETE", "/internal/duels/" + id, null, 204);
        assertThat(client.next("error").get("message").asString()).contains("deleted");
        assertThat(client.closed.poll(5, TimeUnit.SECONDS)).isNotNull();
        internal("GET", "/internal/duels/" + id, null, 404);
        internal("DELETE", "/internal/duels/" + id, null, 404);
    }

    @Test
    void theInternalApiGuardsItsDuels() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201).get("id").asString();
        internal("POST", "/internal/duels/" + id + "/tokens", "{\"player\": 1}", 404);   // the bot needs no token
        DuelSpec botsOnly = new DuelSpec(1L, null, java.util.List.of(LiveDuelTest.humanVsBot(0).players().get(1),
                LiveDuelTest.humanVsBot(0).players().get(1)), 0);
        internal("POST", "/internal/duels", JSON.writeValueAsString(botsOnly), 400);
        HttpResponse<String> noSecret = http.send(HttpRequest.newBuilder(URI.create(base() + "/internal/duels/" + id)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(noSecret.statusCode()).isEqualTo(401);

        Client forged = new Client();
        http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/duel-socket?token=forged"), forged).join();
        assertThat(forged.closed.poll(5, TimeUnit.SECONDS)).isEqualTo(1008);   // policy violation
    }

    // ---- two humans (YGO-148 spike)

    @Test
    void twoHumansPlayEachOtherOverTheirOwnSockets() throws Exception {
        DuelSpec spec = humanVsHuman();
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(spec), 201).get("id").asString();
        Client[] clients = {connect(id, 0), connect(id, 1)};
        JsonNode[] states = {clients[0].next("state"), clients[1].next("state")};
        assertThat(states[0].get("seat").intValue()).isZero();
        assertThat(states[1].get("seat").intValue()).isOne();
        assertThat(states[0].get("waitingFor").asString()).isEqualTo("you");
        assertThat(states[1].get("waitingFor").asString()).isEqualTo("opponent");
        // Each sees their own hand and only the other's count.
        assertThat(states[1].at("/board/me/hand/0/name").asString()).isNotBlank();
        assertThat(states[1].at("/board/opponent/hand").size()).isZero();

        int answers = 0, opponentSteps = 0;
        boolean reconnected = false;
        long started = System.nanoTime();
        while (!finished(states[0]) || !finished(states[1])) {
            int mover = "you".equals(states[0].path("waitingFor").asString("")) ? 0
                    : "you".equals(states[1].path("waitingFor").asString("")) ? 1 : -1;
            assertThat(mover).as("someone must be asked: %s / %s", states[0], states[1]).isNotNegative();
            int other = 1 - mover;
            int seq = states[mover].get("seq").intValue();
            clients[mover].send(answerMessage(seq, answerTo(states[mover].get("prompt"))));
            answers++;
            // Both hear about it: the mover a state, the other their view's steps then a state.
            states[mover] = stateAfter(clients[mover], seq, new int[1]);
            int[] steps = {0};
            states[other] = stateAfter(clients[other], seq, steps);
            opponentSteps += steps[0];
            assertThat(states[0].get("seq")).isEqualTo(states[1].get("seq"));

            if (!reconnected && answers == 20) {
                // One player drops; the other's turn goes on, and the first comes back to the same duel.
                reconnected = true;
                clients[1].close();
                clients[1] = connect(id, 1);
                JsonNode back = clients[1].next("state");
                assertThat(back.get("seq")).isEqualTo(states[1].get("seq"));
                assertThat(back.get("board")).isEqualTo(states[1].get("board"));
                states[1] = back;
            }
            assertThat(answers).isLessThan(2000);
        }
        long ms = (System.nanoTime() - started) / 1_000_000;
        System.out.printf("YGO-148: %d answers over two sockets in %d ms (%.1f ms each), %d opponent steps%n",
                answers, ms, (double) ms / answers, opponentSteps);
        assertThat(opponentSteps).isPositive();
        JsonNode summary = internal("GET", "/internal/duels/" + id, null, 200);
        assertThat(summary.get("status").asString()).isEqualTo("FINISHED");
        // The log holds the players' answers and the "respond?" prompts passed for them.
        assertThat(summary.get("answers").intValue()).isEqualTo(states[0].get("seq").intValue()).isGreaterThan(answers);
        assertThat(states[0].get("result")).isEqualTo(states[1].get("result"));
        for (Client c : clients) c.close();
    }

    @Test
    void aSpectatorWatchesBothPlayersLiveWithoutSeeingEitherHand() throws Exception {
        // YGO-193: a spectator's socket gets every state and step, from player 0's side, knowing only what's public.
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(humanVsHuman()), 201).get("id").asString();
        internal("POST", "/internal/duels/" + java.util.UUID.randomUUID() + "/tokens", "{\"spectator\": true}", 404);
        Client[] clients = {connect(id, 0), connect(id, 1)};
        JsonNode[] states = {clients[0].next("state"), clients[1].next("state")};
        Client spectator = watch(id);
        JsonNode watched = spectator.next("state");
        assertThat(watched.get("spectator").booleanValue()).isTrue();
        assertThat(watched.get("seat").intValue()).isEqualTo(states[0].get("seat").intValue());   // player 0's side
        assertThat(watched.get("prompt").isNull()).isTrue();
        assertThat(watched.get("waitingFor").asString()).isEqualTo(states[0].get("waitingFor").asString());
        assertThat(watched.at("/board/me/handCount").intValue()).isEqualTo(5);
        assertThat(watched.at("/board/me/hand").size()).isZero();   // even player 0's own hand is hidden
        assertThat(watched.at("/board/opponent/hand").size()).isZero();
        assertPublicOnly(watched);

        // Nothing a spectator sends changes the duel.
        spectator.send(answerMessage(watched.get("seq").intValue(), answerTo(states[0].get("prompt"))));
        assertThat(spectator.next("error").get("message").asString()).contains("spectators");
        spectator.send("{\"type\": \"concede\"}");
        assertThat(spectator.next("error").get("message").asString()).contains("spectators");

        int answers = 0, watchedSteps = 0, turns = 0;
        while (!finished(states[0]) || !finished(states[1])) {
            int mover = "you".equals(states[0].path("waitingFor").asString("")) ? 0 : 1;
            int seq = states[mover].get("seq").intValue();
            clients[mover].send(answerMessage(seq, answerTo(states[mover].get("prompt"))));
            answers++;
            states[mover] = stateAfter(clients[mover], seq, new int[1]);
            states[1 - mover] = stateAfter(clients[1 - mover], seq, new int[1]);
            // The spectator: each step and the state after it, all public only.
            while (true) {
                JsonNode m = spectator.next(null);
                if (m.get("type").asString().equals("steps")) {
                    for (JsonNode step : m.get("steps")) assertPublicOnly(step);
                    watchedSteps += m.get("steps").size();
                    continue;
                }
                assertThat(m.get("type").asString()).isEqualTo("state");
                if (m.get("seq").intValue() <= seq && !finished(m)) continue;   // a resend (someone connected)
                watched = m;
                break;
            }
            assertPublicOnly(watched);
            assertThat(watched.get("seq")).isEqualTo(states[0].get("seq"));
            assertThat(watched.at("/board/lp")).isEqualTo(states[0].at("/board/lp"));
            // The events of the turn so far: a new turn starts them again.
            JsonNode recent = watched.at("/board/recent");
            if (watched.at("/board/turn").intValue() > 1 && !recent.isEmpty())
                assertThat(recent.get(0).get("kind").asString()).isEqualTo("NewTurn");
            turns = watched.at("/board/turn").intValue();
            assertThat(answers).isLessThan(2000);
        }
        assertThat(watchedSteps).isPositive();
        assertThat(turns).isGreaterThan(1);
        assertThat(finished(watched)).isTrue();
        assertThat(watched.get("result")).isEqualTo(states[0].get("result"));
        // A spectator leaving changes nothing for the players.
        spectator.close();
        for (Client c : clients) c.close();
    }

    /** Every card a spectator's board names (code not 0) is one everyone may see: face-up, or in a Graveyard. */
    static void assertPublicOnly(JsonNode state) {
        for (String side : new String[] {"me", "opponent"}) {
            JsonNode s = state.at("/board/" + side);
            for (String place : new String[] {"hand", "monsters", "spells", "banished", "extra"}) {
                for (JsonNode c : s.path(place)) {
                    if (c.isNull() || c.path("code").intValue() == 0) continue;
                    assertThat(c.get("position").intValue() & 0x5).as("%s %s: %s", side, place, c).isNotZero();   // face-up
                }
            }
        }
    }

    Client watch(String id) throws Exception {
        String token = internal("POST", "/internal/duels/" + id + "/tokens", "{\"spectator\": true}", 200).get("token").asString();
        Client c = new Client();
        c.ws = http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/duel-socket?token=" + token), c).join();
        return c;
    }

    @Test
    void eitherHumanMayConcede() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(humanVsHuman()), 201).get("id").asString();
        Client first = connect(id, 0), second = connect(id, 1);
        first.next("state");
        second.next("state");
        second.send("{\"type\": \"concede\"}");   // not their turn: still allowed
        assertThat(finishedState(second).at("/result/reason").asString()).isEqualTo("CONCEDED");
        JsonNode seen = finishedState(first);
        assertThat(seen.get("status").asString()).isEqualTo("FINISHED");
        assertThat(seen.at("/result/winner").intValue()).isZero();
        first.close();
        second.close();
    }

    @Test
    void runningOutOfTimeLosesTheDuel() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(humanVsHuman(60)), 201).get("id").asString();
        Client first = connect(id, 0), second = connect(id, 1);
        JsonNode state = first.next("state");
        second.next("state");
        assertThat(state.at("/clock/limit").intValue()).isEqualTo(60);
        assertThat(state.at("/clock/running").asString()).isEqualTo("you");
        assertThat(state.get("opponentHuman").booleanValue()).isTrue();

        time.advance(java.time.Duration.ofSeconds(61));
        sessions.checkClocks();
        JsonNode lost = finishedState(first);
        assertThat(lost.at("/result/reason").asString()).isEqualTo("TIMEOUT");
        assertThat(lost.at("/result/winner").intValue()).isOne();
        assertThat(finishedState(second).at("/result/winner").intValue()).isOne();
        assertThat(internal("GET", "/internal/duels/" + id, null, 200).at("/result/reason").asString()).isEqualTo("TIMEOUT");
        first.close();
        second.close();
    }

    @Test
    void theTurnClockPausesWhileBothPlayersAreAway() throws Exception {
        // Theo, 2026-12-15: with both players gone nobody loses on time; the clock goes on from where it stopped.
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(humanVsHuman(60)), 201).get("id").asString();
        Client first = connect(id, 0), second = connect(id, 1);
        first.next("state");
        second.next("state");
        Client spectator = watch(id);   // stays, and doesn't keep the clock running
        spectator.next("state");
        time.advance(java.time.Duration.ofSeconds(20));   // 20 s of player 0's 60 used
        first.close();
        second.close();
        JsonNode seen = spectator.next("state");
        while (!seen.at("/away/0").isNumber() || !seen.at("/away/1").isNumber()) seen = spectator.next("state");
        assertThat(seen.at("/clock/running").isNull()).isTrue();

        time.advance(java.time.Duration.ofMinutes(5));
        sessions.checkClocks();
        assertThat(internal("GET", "/internal/duels/" + id, null, 200).get("status").asString()).isEqualTo("ACTIVE");

        Client back = connect(id, 0);   // the clock runs again, with the time left when they went
        JsonNode state = back.next("state");
        assertThat(state.at("/clock/running").asString()).isEqualTo("you");
        assertThat(state.at("/clock/me").longValue()).isBetween(35_000L, 40_500L);
        time.advance(java.time.Duration.ofSeconds(41));
        sessions.checkClocks();
        assertThat(finishedState(back).at("/result/reason").asString()).isEqualTo("TIMEOUT");
        back.close();
        spectator.close();
    }

    @Test
    void theWinCanBeClaimedOnceTheOpponentHasBeenAwayLongEnough() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(humanVsHuman()), 201).get("id").asString();
        Client first = connect(id, 0), second = connect(id, 1);
        first.next("state");
        second.next("state");
        second.close();
        JsonNode seen = first.next("state");
        while (!seen.get("opponentAway").isNumber()) seen = first.next("state");   // told they've gone
        assertThat(seen.get("claimAfter").intValue()).isEqualTo(300);

        first.send("{\"type\": \"claim\"}");
        assertThat(first.next("error").get("message").asString()).contains("5 minutes");
        time.advance(java.time.Duration.ofMinutes(6));
        first.send("{\"type\": \"claim\"}");
        JsonNode won = finishedState(first);
        assertThat(won.at("/result/reason").asString()).isEqualTo("ABANDONED");
        assertThat(won.at("/result/winner").intValue()).isZero();
        first.close();
    }

    @Test
    void manualRespondingAsksEveryRespondAndAutomaticPassesItAgain() throws Exception {
        String id = internal("POST", "/internal/duels", JSON.writeValueAsString(humanVsHuman()), 201).get("id").asString();
        Client first = connect(id, 0), second = connect(id, 1, "every");
        JsonNode state = first.next("state");
        second.next("state");
        first.send(answerMessage(state.get("seq").intValue(), JSON.readTree("{\"action\": 7}")));   // end the turn
        // The second player is asked to respond on the way, though they have nothing to respond with.
        JsonNode asked = stateAfter(second, state.get("seq").intValue(), new int[1]);
        assertThat(asked.get("waitingFor").asString()).isEqualTo("you");
        assertThat(asked.at("/prompt/kind").asString()).isEqualTo("SelectChain");
        assertThat(asked.get("passable").booleanValue()).isTrue();
        // Back to Automatic: passed at once, on to their own turn.
        second.send("{\"type\": \"respond\", \"every\": false}");
        JsonNode own = stateAfter(second, asked.get("seq").intValue(), new int[1]);
        assertThat(own.at("/prompt/kind").asString()).isEqualTo("SelectIdleCmd");
        assertThat(own.at("/board/turn").intValue()).isEqualTo(2);
        first.close();
        second.close();
    }

    /** Both of {@link LiveDuelTest#humanVsBot}'s decks, both seats human. */
    static DuelSpec humanVsHuman() {
        return humanVsHuman(null);
    }

    /** {@link #humanVsHuman()} with a turn clock of {@code turnSeconds}. */
    static DuelSpec humanVsHuman(Integer turnSeconds) {
        DuelSpec vsBot = LiveDuelTest.humanVsBot(0);
        DuelSpec.Player bot = vsBot.players().get(1);
        DuelSpec.Player human = new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, bot.deck(), null, null, null, null, null);
        DuelSpec.Rules rules = new DuelSpec.Rules(null, null, null, null, turnSeconds);
        return new DuelSpec(vsBot.seed(), rules, java.util.List.of(vsBot.players().get(0), human), 0);
    }

    /**
     * The first state after the answer at {@code seq}, counting the steps before it. Earlier states are skipped: a
     * second player connecting resends the current state to both.
     */
    static JsonNode stateAfter(Client c, int seq, int[] steps) throws Exception {
        while (true) {
            JsonNode m = c.next(null);
            switch (m.get("type").asString()) {
                case "steps" -> steps[0] += m.get("steps").size();
                case "state" -> {
                    if (m.get("seq").intValue() > seq || finished(m)) return m;
                }
                default -> throw new AssertionError("unexpected " + m);
            }
        }
    }

    static JsonNode finishedState(Client c) throws Exception {
        while (true) {
            JsonNode m = c.next("state");
            if (finished(m)) return m;
        }
    }

    // ---- a scripted human: ends every turn, passes every chain, takes the first legal choice otherwise

    JsonNode play(Client client, JsonNode state) throws Exception {
        if ("you".equals(state.path("waitingFor").asString(""))) {
            client.send(answerMessage(state.get("seq").intValue(), answerTo(state.get("prompt"))));
        }
        while (true) {
            JsonNode m = client.next(null);
            String type = m.get("type").asString();
            if (type.equals("error")) throw new AssertionError("refused: " + m + " to " + state.get("prompt"));
            if (type.equals("steps")) continue;   // the bot's moves, for the screen to play back
            return m;
        }
    }

    static JsonNode answerTo(JsonNode p) {
        ObjectNode a = JSON.createObjectNode();
        switch (p.get("kind").asString()) {
            case "SelectIdleCmd" -> a.put("action", p.get("canEnd").booleanValue() ? 7 : 6);
            case "SelectBattleCmd" -> a.put("action", p.get("canEnd").booleanValue() ? 3 : 2);
            case "SelectChain" -> {
                if (p.get("forced").booleanValue()) a.put("index", 0);
                else a.put("pass", true);
            }
            case "SelectEffectYesNo", "SelectYesNo" -> a.put("yes", true);
            case "SelectOption", "AnnounceNumber" -> a.put("index", 0);
            case "SelectCard", "SelectTribute" -> {
                var cards = a.putArray("cards");
                for (int i = 0; i < Math.max(1, p.get("min").intValue()); i++) cards.add(i);
            }
            case "SelectUnselectCard" -> {
                if (p.get("finishable").booleanValue() || p.get("cancelable").booleanValue()) a.put("finish", true);
                else a.put("card", 0);
            }
            case "SelectPlace" -> {
                int blocked = p.get("blockedZones").intValue(), player = p.get("player").intValue();
                var zones = a.putArray("zones");
                for (int bit = 0; bit < 16 && zones.size() < p.get("count").intValue(); bit++) {
                    if ((blocked & (1 << bit)) != 0 || bit == 7) continue;
                    ObjectNode z = zones.addObject();
                    z.put("player", player);
                    z.put("location", bit < 7 ? 4 : 8);
                    z.put("sequence", bit < 7 ? bit : bit - 8);
                }
            }
            case "SelectPosition" -> a.put("position", Integer.lowestOneBit(p.get("positions").intValue()));
            case "SortCards" -> a.put("default", true);
            case "RockPaperScissors" -> a.put("choice", 1);
            default -> throw new AssertionError("the scripted human can't answer " + p);
        }
        return a;
    }

    static boolean finished(JsonNode state) {
        return state.get("status").asString().equals("FINISHED");
    }

    @Test
    void aRoundTheBotCantFinishGoesBackToTheLastSavedMove() throws Exception {
        // YGO-118: Theo's Soul Exchange duel sat on "Waiting for your opponent" after a round failed. Now the player
        // is told, the socket closes, and reconnecting shows the last saved move again.
        JsonNode created = internal("POST", "/internal/duels", JSON.writeValueAsString(LiveDuelTest.humanVsBot(0)), 201);
        String id = created.get("id").asString();
        Client client = connect(id, 0);
        JsonNode state = client.next("state");
        int seq = state.get("seq").intValue();
        byte[] nonsense = com.ygoleague.duel.engine.Answers.command(99, 99);
        sessions.inMemory(java.util.UUID.fromString(id), d -> d.useBots(1, (p, b) -> nonsense, (p, b) -> nonsense));

        client.send(answerMessage(seq, JSON.readTree("{\"action\": 7}")));   // end the turn: the bot's turn fails
        assertThat(client.next("error").get("message").asString()).contains("couldn't find a move").contains("last saved move");
        assertThat(client.closed.poll(10, java.util.concurrent.TimeUnit.SECONDS)).isNotNull();

        Client again = connect(id, 0);   // a fresh duel from the log: your end of turn wasn't saved, so it's asked again
        JsonNode back = again.next("state");
        assertThat(back.get("seq").intValue()).isEqualTo(seq);
        assertThat(back.get("waitingFor").asString()).isEqualTo("you");
        assertThat(back.at("/prompt/kind").asString()).isEqualTo("SelectIdleCmd");
        again.close();
    }

    static String answerMessage(int seq, JsonNode answer) {
        ObjectNode m = JSON.createObjectNode();
        m.put("type", "answer");
        m.put("seq", seq);
        m.set("answer", answer);
        return JSON.writeValueAsString(m);
    }

    // ---- plumbing

    String base() {
        return "http://localhost:" + port;
    }

    JsonNode internal(String method, String path, String body, int expected) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base() + path)).header("Authorization", "Bearer test-secret")
                .header("Content-Type", "application/json");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(expected);
        return r.body().isEmpty() ? null : JSON.readTree(r.body());
    }

    Client connect(String id, int player) throws Exception {
        return connect(id, player, null);
    }

    Client connectWith(String token) throws Exception {
        Client c = new Client();
        c.ws = http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/duel-socket?token=" + token), c).join();
        return c;
    }

    /** {@code respond}: the socket's {@code respond} setting ("every"), or null. */
    Client connect(String id, int player, String respond) throws Exception {
        String token = internal("POST", "/internal/duels/" + id + "/tokens", "{\"player\": " + player + "}", 200).get("token").asString();
        Client c = new Client();
        String query = "?token=" + token + (respond == null ? "" : "&respond=" + respond);
        c.ws = http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/duel-socket" + query), c).join();
        return c;
    }

    static final class Client implements WebSocket.Listener {
        final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
        final BlockingQueue<Integer> closed = new LinkedBlockingQueue<>();
        final StringBuilder partial = new StringBuilder();
        WebSocket ws;

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                messages.add(JSON.readTree(partial.toString()));
                partial.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.add(statusCode);
            return null;
        }

        /** The next message, of {@code type} if given (others are skipped). */
        JsonNode next(String type) throws InterruptedException {
            while (true) {
                JsonNode m = messages.poll(10, TimeUnit.SECONDS);
                if (m == null) throw new AssertionError("no " + (type == null ? "message" : type) + " within 10 s");
                if (type == null || m.get("type").asString().equals(type)) return m;
            }
        }

        void send(String text) {
            ws.sendText(text, true).join();
        }

        void close() {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").join();
        }
    }
}
