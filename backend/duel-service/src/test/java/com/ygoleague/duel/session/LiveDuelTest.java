package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.RandomBot;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.bot.Ydk;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Resume = replay: a duel rebuilt from its spec and answer log is the same duel (YGO-110). Needs the native core. */
@Tag("engine")
class LiveDuelTest {

    static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void aReplayedDuelIsTheSameDuelAndPlaysOnTheSame() throws Exception {
        DuelSpec spec = humanVsBot(1);   // the bot goes first, so the log starts with its answers
        List<LiveDuel.Logged> log = new ArrayList<>();
        RandomBot human = new RandomBot(7, TestEngine.cards());
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            assertThat(live.waitingFor()).contains(1);   // the bot plays only when asked to
            log.addAll(live.runBots());
            // The bot's answers, and passes for you where you were asked to respond with nothing that could.
            assertThat(log).isNotEmpty().anySatisfy(l -> assertThat(l.player()).isEqualTo(1));
            assertThat(log).filteredOn(l -> l.player() == 0).allSatisfy(l -> assertThat(l.answer()).isEqualTo(Answers.none()));
            assertThat(live.waitingFor()).contains(0);
            for (int i = 0; i < 60 && !live.finished(); i++) log.addAll(live.answer(0, human.answer(prompt(live), live.board(0))));
            assertThat(log).extracting(LiveDuel.Logged::seq).containsExactlyElementsOf(range(log.size()));

            try (LiveDuel replayed = LiveDuel.replay(spec, log, TestEngine.get())) {
                assertThat(replayed.answers()).isEqualTo(live.answers());
                assertThat(replayed.waitingFor()).isEqualTo(live.waitingFor());
                for (int p = 0; p < 2; p++) assertThat(json(replayed.board(p))).isEqualTo(json(live.board(p)));

                // Both play on with the same human answers, to the end: same duel, same result.
                RandomBot a = new RandomBot(8, TestEngine.cards()), b = new RandomBot(8, TestEngine.cards());
                while (!live.finished() && live.answers() < 5000) {
                    List<LiveDuel.Logged> x = live.answer(0, a.answer(prompt(live), live.board(0)));
                    List<LiveDuel.Logged> y = replayed.answer(0, b.answer(prompt(replayed), replayed.board(0)));
                    assertThat(json(y)).isEqualTo(json(x));
                }
                assertThat(live.result()).isPresent();
                assertThat(replayed.result()).isEqualTo(live.result());
            }
        }
    }

    @Test
    void aHumanIsOnlyAskedToRespondWhenItsWorthAsking() {
        // YGO-114: "respond?" with nothing to respond with, or nothing whose timing fits, is passed on the human's behalf.
        try (LiveDuel live = LiveDuel.start(humanVsBot(1), TestEngine.get())) {
            RandomBot human = new RandomBot(3, TestEngine.cards());
            live.runBots();
            int asked = 0;
            for (int i = 0; i < 400 && !live.finished(); i++) {
                if (prompt(live) instanceof com.ygoleague.duel.engine.Message.SelectChain c) {
                    assertThat(LiveDuel.notWorthAsking(c)).as("a respond? prompt that reached the human").isFalse();
                    asked++;
                }
                live.answer(0, human.answer(prompt(live), live.board(0)));
            }
            assertThat(live.answers()).isGreaterThan(50);
            System.out.println("respond? prompts that reached the human: " + asked);
        }
    }

    @Test
    void passesGivenForAHumanKeepWhatTheyHaventSeen() throws Exception {
        // YGO-114: the start of your turn reached you only if no "respond?" was passed for you on the way.
        DuelSpec spec = humanVsBot(1);
        List<LiveDuel.Logged> log = new ArrayList<>();
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            RandomBot human = new RandomBot(5, TestEngine.cards());
            log.addAll(live.runBots());
            int lastTurn = -1, myTurns = 0;
            for (int i = 0; i < 600 && !live.finished(); i++) {
                var board = live.board(0);
                if (board.turn() != lastTurn && board.turnPlayer() == board.seat()) {
                    assertThat(board.recent()).as("turn %d's first prompt", board.turn())
                            .anySatisfy(m -> assertThat(m).isEqualTo(new com.ygoleague.duel.engine.Message.NewTurn(board.seat())));
                    myTurns++;
                }
                lastTurn = board.turn();
                log.addAll(live.answer(0, human.answer(prompt(live), board)));
            }
            assertThat(myTurns).isGreaterThan(1);
            try (LiveDuel replayed = LiveDuel.replay(spec, log, TestEngine.get())) {
                assertThat(json(replayed.board(0))).isEqualTo(json(live.board(0)));   // "what happened" included
            }
        }
    }

    @Test
    void aDamagedLogIsRefused() throws Exception {
        DuelSpec spec = humanVsBot(0);
        List<LiveDuel.Logged> log = new ArrayList<>();
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            RandomBot human = new RandomBot(1, TestEngine.cards());
            while (log.size() < 3) log.addAll(live.answer(0, human.answer(prompt(live), live.board(0))));
        }
        List<LiveDuel.Logged> wrongPlayer = new ArrayList<>(log);
        wrongPlayer.set(0, new LiveDuel.Logged(0, 1, log.getFirst().answer()));
        assertThatThrownBy(() -> LiveDuel.replay(spec, wrongPlayer, TestEngine.get())).hasMessageContaining("player 0 was asked");
        List<LiveDuel.Logged> gap = new ArrayList<>(log);
        gap.remove(1);
        assertThatThrownBy(() -> LiveDuel.replay(spec, gap, TestEngine.get())).hasMessageContaining("answer 2 where 1 was expected");
    }

    @Test
    void aConcessionEndsTheDuel() {
        try (LiveDuel live = LiveDuel.start(humanVsBot(0), TestEngine.get())) {
            var result = live.concede(0);
            assertThat(result.winner()).isEqualTo(1);
            assertThat(live.finished()).isTrue();
            assertThat(live.waitingFor()).isEmpty();
        }
    }

    @Test
    void aBotThatFailsIsCoveredByTheFallback() {
        // YGO-118: a bot that throws (a card it can't handle) mustn't stop the duel: the random fallback answers.
        try (LiveDuel live = LiveDuel.start(humanVsBot(1), TestEngine.get())) {
            live.useBots(1, (p, b) -> { throw new IllegalStateException("a card this bot can't handle"); },
                    new RandomBot(5, TestEngine.cards()));
            List<LiveDuel.Logged> logged = live.runBots();
            assertThat(logged).anySatisfy(l -> assertThat(l.player()).isEqualTo(1));
            assertThat(live.waitingFor()).contains(0);   // the bot's turn played through to yours
        }
    }

    @Test
    void botsWithNoLegalAnswerStopWithAnErrorInsteadOfSpinning() {
        // YGO-118: every answer refused used to loop forever (and the player saw "Waiting for your opponent"). Now a
        // bounded number of tries, then BotStuck, with the prompt still waiting: the answers before it stay good.
        try (LiveDuel live = LiveDuel.start(humanVsBot(1), TestEngine.get())) {
            byte[] nonsense = Answers.command(99, 99);
            live.useBots(1, (p, b) -> nonsense, (p, b) -> nonsense);
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(30), () ->
                    assertThatThrownBy(live::runBots).isInstanceOf(LiveDuel.BotStuck.class).hasMessageContaining("SelectIdleCmd"));
            assertThat(live.waitingFor()).contains(1);
            assertThat(live.waiting()).contains("SelectIdleCmd");
        }
    }

    static Prompt prompt(LiveDuel d) {
        return d.promptFor(0).orElseThrow();
    }

    static String json(Object o) {
        return JSON.writeValueAsString(o);
    }

    static List<Integer> range(int n) {
        List<Integer> r = new ArrayList<>();
        for (int i = 0; i < n; i++) r.add(i);
        return r;
    }

    /** Player 0 a human, player 1 the generic bot, on two Gauntlet decks. */
    /** YGO-151: a duel started with the reveal shows the human the bot's hand; others don't, but every replay does. */
    @Test
    void onlyARevealedDuelShowsTheBotsCardsLiveAndEveryReplayDoes() {
        DuelSpec plain = humanVsBot(0);
        DuelSpec revealed = new DuelSpec(plain.seed(), plain.rules(), plain.players(), plain.firstPlayer(), true);
        try (LiveDuel a = LiveDuel.start(plain, TestEngine.get()); LiveDuel b = LiveDuel.start(revealed, TestEngine.get())) {
            assertThat(a.revealed(0)).isFalse();
            assertThat(a.view(0, false).opponent().hand()).isEmpty();
            assertThat(a.view(0, true).opponent().hand()).hasSize(a.board(1).me().hand().size()).isNotEmpty();
            assertThat(b.revealed(0)).isTrue();
            assertThat(b.revealed(1)).as("never the bot's side").isFalse();
            assertThat(b.view(0, false).opponent()).isEqualTo(b.board(1).me());
            assertThat(b.board(1).opponent().hand()).as("the bot still plays from its own view").isEmpty();
            JsonMapper j = JSON;
            assertThat(Views.state(j, ViewsTest.TEXTS, java.util.UUID.randomUUID(), b, 0, "ACTIVE", null).get("revealed").booleanValue()).isTrue();
            assertThat(Views.state(j, ViewsTest.TEXTS, java.util.UUID.randomUUID(), a, 0, "ACTIVE", null).get("revealed").booleanValue()).isFalse();
            assertThat(Views.state(j, ViewsTest.TEXTS, java.util.UUID.randomUUID(), a, 0, "ACTIVE", null).get("ruleset").stringValue())
                    .as("YGO-189: the screen lays out the zones by it").isEqualTo("MR5");
        }
    }

    /**
     * YGO-305: your state has what's left of your Main Deck, every card and only those, sorted so it never says where
     * they lie; not the opponent's, not in a replay's state (which has the order instead) or a spectator's.
     */
    @Test
    void yourStateHasWhatsLeftOfYourDeckSortedAndNothingElse() {
        try (LiveDuel live = LiveDuel.start(humanVsBot(0), TestEngine.get())) {
            var id = java.util.UUID.randomUUID();
            var state = Views.state(JSON, ViewsTest.TEXTS, id, live, 0, "ACTIVE", null);
            var me = state.get("board").get("me");
            List<Integer> codes = new ArrayList<>();
            List<Integer> sequences = new ArrayList<>();
            me.get("deckCards").forEach(c -> { codes.add(c.get("code").intValue()); sequences.add(c.get("sequence").intValue()); });
            assertThat(codes).hasSize(me.get("deckCount").intValue()).isNotEmpty().isSorted()
                    .containsExactlyInAnyOrderElementsOf(live.deckOrder(0).stream().map(ViewsTest.TEXTS::catalogCode).toList());
            assertThat(sequences).as("numbered as sorted, not by place").isEqualTo(range(codes.size()));
            assertThat(state.get("board").get("opponent").has("deckCards")).isFalse();
            assertThat(Views.state(JSON, ViewsTest.TEXTS, id, live, 0, "FINISHED", null, true).get("board").get("me").has("deckCards")).isFalse();
            assertThat(Views.spectatorState(JSON, ViewsTest.TEXTS, id, live, "ACTIVE", null).get("board").get("me").has("deckCards")).isFalse();
        }
    }

    static DuelSpec humanVsBot(int firstPlayer) {
        try {
            Path decks = Path.of("src/spike/decks");
            return new DuelSpec(110L, null, List.of(
                    new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, Ydk.read(decks.resolve("gauntlet-player-19.ydk")), null, null, null, null, null),
                    new DuelSpec.Player(DuelSpec.Controller.BOT, "generic", Ydk.read(decks.resolve("gauntlet-player-20.ydk")), null, null, null, null, null)),
                    firstPlayer);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
