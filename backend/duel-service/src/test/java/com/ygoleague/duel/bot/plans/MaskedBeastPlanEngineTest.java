package com.ygoleague.duel.bot.plans;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.MaskedBeastPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Masked Beast plan in the real engine (YGO-158, docs/deck-plans/masked-beast.md): a position per rule. Needs
 * the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class MaskedBeastPlanEngineTest {

    static Turn play(List<com.ygoleague.duel.api.DuelSpec.BoardCard> mine, List<Integer> deck, List<com.ygoleague.duel.api.DuelSpec.BoardCard> theirs) {
        return PlanTurns.play(ID, mine, deck, theirs);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    @Test
    void tradeInPitchesTheSecondGardiusAndKeepsTheFirst() {
        Turn t = play(List.of(hand(TRADE_IN), hand(GARDIUS), hand(GARDIUS), hand(NEWDORIA)), deck(), List.of());
        assertThat(t.chained()).contains(TRADE_IN);
        assertThat(t.grave()).containsOnlyOnce(GARDIUS);
        assertThat(t.hand()).contains(GARDIUS);
    }

    @Test
    void tradeInWaitsWithOneOfEachBoss() {
        Turn t = play(List.of(hand(TRADE_IN), hand(GARDIUS), hand(BEAST), hand(NEWDORIA)), deck(), List.of());
        assertThat(t.chained()).doesNotContain(TRADE_IN);
    }

    @Test
    void gardiusComesFirstAndTributesSanganBeforeNewdoria() {
        Turn t = play(List.of(monster(MELCHID, 0), monster(SANGAN, 1), monster(NEWDORIA, 2), hand(GARDIUS), hand(BEAST), hand(ARA)),
                deck(TIKI, TIKI), List.of());
        assertThat(t.summoned()).startsWith(GARDIUS);
        assertThat(t.field()).contains(GARDIUS, NEWDORIA).doesNotContain(SANGAN, MELCHID);
        assertThat(t.chained()).contains(ARA);
    }

    @Test
    void theNormalSummonCompletesGardiusWithSangan() {
        Turn t = play(List.of(monster(MELCHID, 0), hand(GARDIUS), hand(SANGAN), hand(NEWDORIA)), deck(), List.of());
        assertThat(t.summoned()).containsSubsequence(SANGAN, GARDIUS);
        assertThat(t.hand()).contains(NEWDORIA);
    }

    @Test
    void brainControlTakesGardiussSecondTribute() {
        Turn t = play(List.of(monster(MELCHID, 0), hand(GARDIUS), hand(BRAIN_CONTROL)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).contains(BRAIN_CONTROL);
        assertThat(t.field()).contains(GARDIUS);
        assertThat(t.them().graveyard()).extracting(c -> c.code()).as("their Gemini Elf, Tributed").contains(GEMINI);
    }

    @Test
    void brainControlIsKeptWithoutAUse() {
        Turn t = play(List.of(monster(NEWDORIA, 0), hand(BRAIN_CONTROL)), deck(), List.of(monster(GEMINI, 0), monster(GEMINI, 1)));
        assertThat(t.chained()).doesNotContain(BRAIN_CONTROL);
    }

    @Test
    void allureBanishesMysticTomatoBeforeMelchid() {
        Turn t = play(List.of(hand(ALLURE), hand(TOMATO), hand(MELCHID)), deck(), List.of());
        assertThat(t.chained()).contains(ALLURE);
        assertThat(t.me().banished()).extracting(c -> c.code()).containsExactly(TOMATO);
    }

    @Test
    void allureWaitsWithoutADarkMonsterInHand() {
        Turn t = play(List.of(hand(ALLURE), hand(MANJU)), deck(), List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).doesNotContain(ALLURE);
    }

    @Test
    void manjuTakesAdvancedRitualArtByDefault() {
        Turn t = play(List.of(hand(MANJU)), deck(BEAST, CURSE, ARA), List.of());
        assertThat(t.hand()).contains(ARA).doesNotContain(BEAST, CURSE);
    }

    @Test
    void theMaskOfRemnantsGoesBackIntoTheDeck() {
        Turn t = play(List.of(hand(REMNANTS)), deck(), List.of());
        assertThat(t.chained()).contains(REMNANTS);
        assertThat(t.hand()).doesNotContain(REMNANTS);
    }

    @Test
    void curseTributesASpareLevelEightFromHand() {
        // Gardius can't be made (no mask): it's the spare Level 8 Curse Tributes, not the two Level 4s.
        Turn t = play(List.of(hand(BEAST), hand(CURSE), hand(GARDIUS), hand(NEWDORIA), hand(TOMATO)), deck(), List.of());
        assertThat(t.field()).contains(BEAST);
        assertThat(t.grave()).contains(GARDIUS, CURSE).doesNotContain(NEWDORIA, TOMATO);
    }

    @Test
    void newdoriaTradesIntoABiggerMonster() {
        Turn t = play(List.of(monster(NEWDORIA, 0)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.them().fieldMonsters().count()).as("Newdoria's effect took Gemini Elf").isZero();
        assertThat(t.grave()).contains(NEWDORIA);
    }

    @Test
    void gardiusTradesIntoABiggerMonsterToTakeAnother() {
        // Nothing Gardius beats: it attacks one, dies, and The Mask of Remnants takes the other.
        Turn t = play(List.of(monster(GARDIUS, 0)), deck(REMNANTS), List.of(monster(BLUE_EYES_ULTIMATE, 0), monster(BLUE_EYES_ULTIMATE, 1)));
        assertThat(t.grave()).contains(GARDIUS);
        boolean taken = t.messages().stream().anyMatch(m -> m instanceof com.ygoleague.duel.engine.Message.Move mv
                && mv.to().code() == BLUE_EYES_ULTIMATE && mv.from().controller() != t.seat() && mv.to().controller() == t.seat()
                && mv.to().location() == com.ygoleague.duel.engine.Board.LOCATION_MZONE);
        assertThat(taken).as("The Mask of Remnants took one (which then traded into the other)").isTrue();
        assertThat(t.them().fieldMonsters().count()).isZero();
    }

    @Test
    void gardiusDoesntSuicideWithNothingWorthTaking() {
        Turn t = play(List.of(monster(GARDIUS, 0)), deck(REMNANTS), List.of(monster(BLUE_EYES_ULTIMATE, 0), monster(MOKEY, 1)));
        assertThat(t.field()).contains(GARDIUS);
    }

    @Test
    void darkIllusionIsntSetWithoutABoss() {
        Turn t = play(List.of(hand(DARK_ILLUSION), hand(NEWDORIA)), deck(), List.of());
        assertThat(t.hand()).contains(DARK_ILLUSION);
    }
}
