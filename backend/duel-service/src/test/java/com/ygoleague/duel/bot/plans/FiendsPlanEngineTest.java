package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.FiendsPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Fiends plan in the real engine (YGO-158, docs/deck-plans/fiends.md): a position per rule. Needs the native
 * core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class FiendsPlanEngineTest {

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, deck, theirs);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    @Test
    void garzettTributesTheBiggestMonsterButNotSnipeHunter() {
        Turn t = play(List.of(monster(SNIPE, 0), monster(OPTICLOPS, 1), hand(GARZETT)), deck(), List.of());
        assertThat(t.field()).contains(GARZETT, SNIPE).doesNotContain(OPTICLOPS);
        assertThat(t.onField(GARZETT).attack()).isEqualTo(3600);
    }

    @Test
    void garzettWaitsWhenOnlySnipeHunterCouldGoAndItsNotWorthIt() {
        Turn t = play(List.of(monster(SNIPE, 0), hand(GARZETT)), deck(), List.of());
        assertThat(t.hand()).contains(GARZETT);
        assertThat(t.field()).contains(SNIPE);
    }

    @Test
    void snipeHunterDiscardsRopeOfLifeAtAMonsterTheBotCantBeat() {
        Turn t = play(List.of(monster(SNIPE, 0), hand(ROPE), hand(OPTICLOPS)), deck(), List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).contains(SNIPE);
        assertThat(t.grave()).contains(ROPE);
        assertThat(t.hand()).doesNotContain(ROPE);
    }

    @Test
    void snipeHunterLeavesAMonsterTheBotBeats() {
        Turn t = play(List.of(monster(SNIPE, 0), monster(ARCHFIEND_SOLDIER, 1), hand(ROPE)), deck(), List.of(monster(MOKEY, 0)));
        assertThat(t.chained()).doesNotContain(SNIPE);
        assertThat(t.grave()).doesNotContain(ROPE);
    }

    @Test
    void snipeHunterNeverDiscardsDarkNecrofear() {
        Turn t = play(List.of(monster(SNIPE, 0), hand(NECROFEAR)), deck(), List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).doesNotContain(SNIPE);
        assertThat(t.hand()).contains(NECROFEAR);
    }

    @Test
    void aLevelSixTributesInfernalProdigyNotOpticlops() {
        Turn t = play(List.of(monster(PRODIGY, 0), monster(OPTICLOPS, 1), hand(SKULL)), deck(), List.of());
        assertThat(t.field()).contains(SKULL, OPTICLOPS).doesNotContain(PRODIGY);
    }

    @Test
    void infernalProdigyComesOutOnlyAsALevelSixsTribute() {
        Turn alone = play(List.of(hand(PRODIGY)), deck(), List.of());
        assertThat(alone.summoned()).doesNotContain(PRODIGY);
        Turn withSkull = play(List.of(hand(PRODIGY), hand(SKULL)), deck(), List.of());
        assertThat(withSkull.summoned()).containsExactly(PRODIGY, SKULL);
        assertThat(withSkull.grave()).contains(PRODIGY);
    }

    @Test
    void vanitysFiendStaysInHandWithDarkNecrofearThere() {
        Turn t = play(List.of(monster(OPTICLOPS, 0), hand(VANITY), hand(NECROFEAR)), deck(), List.of());
        assertThat(t.hand()).contains(VANITY);
    }

    @Test
    void vanitysFiendComesOutWithNoSpecialSummonCardsToProtect() {
        Turn t = play(List.of(monster(OPTICLOPS, 0), hand(VANITY)), deck(), List.of());
        assertThat(t.field()).contains(VANITY);
    }
}
