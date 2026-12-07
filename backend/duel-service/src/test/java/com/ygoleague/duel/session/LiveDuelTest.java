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
