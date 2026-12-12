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
