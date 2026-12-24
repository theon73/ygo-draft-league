package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.engine.Board;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.MonarchsPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Monarch plan in the real engine (YGO-163, docs/deck-plans/monarchs.md): a position per rule. Needs the native
 * core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class MonarchsPlanEngineTest {

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, deck, List.of(BUGROTH), theirs, null);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    // ---- Soul Exchange

    @Test
    void soulExchangeTributesTheirBestMonsterAndZaborgTakesTheNext() {
        Turn t = play(List.of(monster(SPY, 0), hand(SOUL_EXCHANGE), hand(ZABORG)), deck(), List.of(monster(GEMINI, 0), monster(BLUE_EYES, 1)));
        assertThat(t.chained()).contains(SOUL_EXCHANGE);
        assertThat(t.summoned()).contains(ZABORG);
        assertThat(t.them().fieldMonsters()).isEmpty();
        assertThat(t.field()).contains(SPY, ZABORG);   // the bot's own fodder kept
    }

    @Test
    void soulExchangeWaitsWhenZaborgWouldHaveToDestroyTheBotsOwn() {
        Turn t = play(List.of(hand(SOUL_EXCHANGE), hand(ZABORG)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).doesNotContain(SOUL_EXCHANGE);
    }

    @Test
    void soulExchangeBringsMobiusOffTheirOnlyMonster() {
        // Mobius's effect is optional: nothing of the bot's is at risk.
        Turn t = play(List.of(hand(SOUL_EXCHANGE), hand(MOBIUS)), deck(), List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).contains(SOUL_EXCHANGE);
        assertThat(t.field()).containsExactly(MOBIUS);
    }

    // ---- Instant Fusion

    @Test
    void instantFusionIsMobiussTribute() {
        Turn t = play(List.of(hand(INSTANT_FUSION), hand(MOBIUS)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.summoned()).containsSubsequence(BUGROTH, MOBIUS);
        assertThat(t.field()).containsExactly(MOBIUS);
    }

    @Test
    void instantFusionWaitsWithoutATributeMonster() {
        Turn t = play(List.of(hand(INSTANT_FUSION)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).doesNotContain(INSTANT_FUSION);
    }

    @Test
    void instantFusionWaitsWhenTheFieldHasFodder() {
        Turn t = play(List.of(monster(FROG, 0), hand(INSTANT_FUSION), hand(MOBIUS)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).doesNotContain(INSTANT_FUSION);
        assertThat(t.summoned()).contains(MOBIUS);
    }

    @Test
    void instantFusionWaitsWhenZaborgWouldDestroyHimself() {
        // YGO-237 (Lance: a bot summoned Zaborg and had to destroy him): their field is empty, so his forced effect
        // has only the bot's monsters to hit, and Bugroth is his Tribute.
        Turn t = play(List.of(hand(INSTANT_FUSION), hand(ZABORG)), deck(), List.of());
        assertThat(t.chained()).doesNotContain(INSTANT_FUSION);
        assertThat(t.summoned()).doesNotContain(ZABORG);
    }

    @Test
    void zaborgStaysInHandWhenTheirFieldIsEmpty() {
        // The card rules' side of YGO-237: off the bot's only monster he would destroy himself.
        Turn t = play(List.of(monster(FROG, 0), hand(ZABORG)), deck(), List.of());
        assertThat(t.summoned()).doesNotContain(ZABORG);
        assertThat(t.field()).containsExactly(FROG);
        // Nor off the Frog to destroy the Spy beside it (Theo, 2026-12-23: only when his attack then wins the duel).
        Turn two = play(List.of(monster(FROG, 0), monster(SPY, 1), hand(ZABORG)), deck(), List.of());
        assertThat(two.summoned()).doesNotContain(ZABORG);
        assertThat(two.field()).contains(FROG, SPY);
    }

    // ---- Gravekeeper's Spy

    @Test
    void aSetSpyFloatsIntoAnotherBeforeTheMonarch() {
        Turn t = play(List.of(setMonster(SPY, 0), hand(MOBIUS)), deck(SPY, SPY), List.of(monster(GEMINI, 0)));
        assertThat(t.summoned()).containsSubsequence(SPY, SPY, MOBIUS);
        assertThat(t.field()).containsExactlyInAnyOrder(SPY, MOBIUS);
    }

    @Test
    void spyIsSetNotSummonedOntoAnEmptyField() {
        Turn t = play(List.of(hand(SPY)), deck(), List.of());
        Board.Card spy = t.onField(SPY);
        assertThat(spy).isNotNull();
        assertThat(spy.faceUp()).isFalse();
    }

    @Test
    void spyAttacksWhenItsLethal() {
        Turn t = PlanTurns.play(ID, List.of(hand(SPY)), deck(), List.of(BUGROTH), List.of(), 1200);
        assertThat(t.theirLp()).isLessThanOrEqualTo(0);
    }

    // ---- Foolish Burial

    @Test
    void foolishBurialSendsTreebornFrog() {
        Turn t = play(List.of(hand(FOOLISH_BURIAL)), deck(FROG, JINZO), List.of());
        assertThat(t.grave()).contains(FROG).doesNotContain(JINZO);
    }
}
