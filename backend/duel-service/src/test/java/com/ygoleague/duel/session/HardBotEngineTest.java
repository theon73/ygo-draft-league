package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.BotDuel;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.HardBot;
import com.ygoleague.duel.bot.RandomBot;
import com.ygoleague.duel.bot.Ydk;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.ygoleague.duel.session.LiveDuelTest.prompt;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The hard bot (YGO-263) in a live duel and a simulated one: it searches against a person, its copies of the duel keep
 * step with the real one, and it doesn't search again while a duel's log is replayed into it. Needs the native core.
 */
@Tag("engine")
class HardBotEngineTest {

    static DuelSpec humanVsHardBot() {
        try {
            Path decks = Path.of("src/spike/decks");
            return new DuelSpec(263L, null, List.of(
                    new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, Ydk.read(decks.resolve("gauntlet-player-19.ydk")), null, null, null, null, null),
                    new DuelSpec.Player(DuelSpec.Controller.BOT, Bots.HARD, Ydk.read(decks.resolve("gauntlet-player-20.ydk")), null, null, null, null, null)),
                    1);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void searchesInALiveDuelAndNotWhileItsLogIsReplayed() throws Exception {
        DuelSpec spec = humanVsHardBot();
        List<LiveDuel.Logged> log = new ArrayList<>();
        long decisions = HardBot.DECISIONS.get(), outOfStep = HardBot.OUT_OF_STEP.get(), playouts = HardBot.PLAYOUTS_RUN.get();
        RandomBot human = new RandomBot(11, TestEngine.cards());
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            log.addAll(live.runBots());
            // A few turns: the bot goes first, so its Main Phases come at once.
            for (int i = 0; i < 400 && !live.finished() && live.turn() < 6; i++)
                log.addAll(live.answer(0, human.answer(prompt(live), live.board(0))));
            assertThat(HardBot.DECISIONS.get()).as("it searched its Main Phases").isGreaterThan(decisions);
            assertThat(HardBot.PLAYOUTS_RUN.get()).isGreaterThan(playouts);
            assertThat(HardBot.OUT_OF_STEP.get()).as("every copy of the duel reached the prompt it was asked").isEqualTo(outOfStep);

            long before = HardBot.DECISIONS.get();
            try (LiveDuel replayed = LiveDuel.replay(spec, log, TestEngine.get())) {
                assertThat(HardBot.DECISIONS.get()).as("a replay's answers are thrown away: no search").isEqualTo(before);
                assertThat(replayed.answers()).isEqualTo(live.answers());
                // Live again after the replay: it searches on its next Main Phase.
                for (int i = 0; i < 400 && !replayed.finished() && HardBot.DECISIONS.get() == before; i++) {
                    if (replayed.promptFor(0).isEmpty()) replayed.runBots();
                    else replayed.answer(0, human.answer(prompt(replayed), replayed.board(0)));
                }
                assertThat(HardBot.DECISIONS.get() > before || replayed.finished()).isTrue();
            }
        }
    }

    @Test
    void playsAWholeSimulatedDuel() throws Exception {
        Path decks = Path.of("src/spike/decks");
        DuelSpec spec = new DuelSpec(5L, null, List.of(
                new DuelSpec.Player(DuelSpec.Controller.BOT, Bots.HARD, Ydk.read(decks.resolve("gauntlet-player-19.ydk")), null, null, null, null, null),
                new DuelSpec.Player(DuelSpec.Controller.BOT, Bots.GENERIC, Ydk.read(decks.resolve("gauntlet-player-20.ydk")), null, null, null, null, null)),
                0);
        long overrides = HardBot.OVERRIDES.get(), decisions = HardBot.DECISIONS.get();
        BotDuel.Outcome o = BotDuel.play(TestEngine.get(), spec,
                Bots.create(Bots.HARD, null, Bots.seed(spec, 0), TestEngine.cards()),
                Bots.create(Bots.GENERIC, null, Bots.seed(spec, 1), TestEngine.cards()));
        assertThat(o.finished()).isTrue();
        assertThat(HardBot.DECISIONS.get()).isGreaterThan(decisions);
        System.out.printf("hard bot: %d decisions, %d changed, winner %d%n", HardBot.DECISIONS.get() - decisions,
                HardBot.OVERRIDES.get() - overrides, o.winner());
    }
}
