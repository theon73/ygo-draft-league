package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SimulationTest {

    @Test
    void decksTakeTurnsGoingFirstAndEachDuelHasItsOwnSeed() {
        Simulation.Config c = new Simulation.Config(new Simulation.Side("a", DuelSpec.Deck.EMPTY, "generic"),
                new Simulation.Side("b", DuelSpec.Deck.EMPTY, "random"), 4, 100, 1, DuelSpec.Rules.DEFAULT);
        assertThat(List.of(0, 1, 2, 3)).allSatisfy(i -> {
            DuelSpec spec = Simulation.spec(c, i);
            assertThat(spec.seed()).isEqualTo(100L + i);
            assertThat(spec.firstPlayer()).isEqualTo(i % 2);
            assertThat(spec.players().get(1).bot()).isEqualTo("random");
        });
    }

    @Test
    void pairedRunsShareASeedPerPairAndSwapWhoGoesFirst() {
        // YGO-166: duplicate duels. The shuffles are dealt by seat, so the pair's two sides get each other's draws.
        Simulation.Config c = new Simulation.Config(new Simulation.Side("a", DuelSpec.Deck.EMPTY, "generic"),
                new Simulation.Side("b", DuelSpec.Deck.EMPTY, "random"), 4, 100, 1, DuelSpec.Rules.DEFAULT, true);
        assertThat(List.of(0, 1, 2, 3).stream().map(i -> Simulation.spec(c, i).seed())).containsExactly(100L, 100L, 101L, 101L);
        assertThat(List.of(0, 1, 2, 3).stream().map(i -> Simulation.spec(c, i).firstPlayer())).containsExactly(0, 1, 0, 1);
    }

    @Test
    void pairedRateCountsEachPairOnce() {
        // A wins both of pair 1, splits pair 2: 0.75, and the sweeps say so.
        List<BotDuel.Outcome> o = List.of(outcome(0), outcome(0), outcome(0), outcome(1));
        Simulation.Config c = new Simulation.Config(new Simulation.Side("a", DuelSpec.Deck.EMPTY, "generic"),
                new Simulation.Side("b", DuelSpec.Deck.EMPTY, "generic"), 4, 1, 1, DuelSpec.Rules.DEFAULT, true);
        Simulation.Report r = new Simulation.Report(c, o, 0);
        assertThat(r.pairedRateA()[0]).isEqualTo(0.75);
        assertThat(r.sweeps()).containsExactly(1, 1, 0);
        assertThat(r.format()).contains("pairs: A won both 1, split 1, B won both 0");
    }

    static BotDuel.Outcome outcome(int winner) {
        return new BotDuel.Outcome(winner, true, 1, 10, new int[]{0, 0}, 0, 100, 0, List.of());
    }

    @Test
    void wilsonIntervalIsHonestForSmallRuns() {
        double[] w = Simulation.wilson(8, 10);
        assertThat(w[0]).isEqualTo(0.8);
        assertThat(w[1]).isCloseTo(0.490, within(0.001));
        assertThat(w[2]).isCloseTo(0.943, within(0.001));
        assertThat(Simulation.wilson(0, 0)).containsExactly(0, 0, 1);
    }

    @Test
    void readsAYdkFile() {
        DuelSpec.Deck d = Ydk.parse(List.of("#created by someone", "#main", "89631139", "89631139", "", "#extra",
                "23995346", "!side", "44095762"));
        assertThat(d.main()).containsExactly(89631139, 89631139);
        assertThat(d.extra()).containsExactly(23995346);
    }

    @Test
    void unknownBotProfilesAreRefused() {
        assertThat(Bots.create(null, 1, null)).isInstanceOf(GenericBot.class);
        assertThat(Bots.create("random", 1, null)).isInstanceOf(RandomBot.class);
        assertThat(Bots.create("search", null, 1, null)).isInstanceOf(SearchBot.class);   // the YGO-165 spike
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> Bots.create("smart", 1, null))
                .hasMessageContaining("unknown bot profile 'smart'");
    }
}
