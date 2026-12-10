package com.ygoleague.duel.bot.plans;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.ygoleague.duel.bot.plans.DemisePlan.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Theo's hand rules for the Demise plan (YGO-152, docs/deck-plans/demise.md), without the engine. */
class DemisePlanTest {

    static Hand hand(Integer... codes) {
        return new Hand(List.of(codes));
    }

    @Test
    void aBadHandMissesAPieceWithNoSearcher() {
        assertThat(hand(DEMISE, ARA).bad()).isFalse();
        assertThat(hand(DEMISE, KNIGHT).bad()).isTrue();
        assertThat(hand(DEMISE, SONIC).bad()).as("a searcher covers it").isFalse();
        assertThat(hand(KNIGHT).bad()).isTrue();
    }

    @Test
    void tradeInPitchesSpareLevelEightsAndOnABadHandMore() {
        assertThat(tradeInDiscards(hand(MAB, DEMISE, ARA))).containsExactly(MAB);
        assertThat(tradeInDiscards(hand(DOZER, DOZER, DEMISE, ARA))).containsExactly(DOZER);
        assertThat(tradeInDiscards(hand(DEMISE, DEMISE, ARA))).containsExactly(DEMISE);
        assertThat(tradeInDiscards(hand(DEMISE, ARA, DOZER))).as("a good hand keeps its only Dozer").isEmpty();
        assertThat(tradeInDiscards(hand(DOZER, DEMISE, KNIGHT))).as("bad: no ritual, no searcher").containsExactly(DOZER, DEMISE);
        assertThat(tradeInDiscards(hand(DOZER, ARA, KNIGHT))).as("bad, but the ritual stays useful").containsExactly(DOZER);
    }

    @Test
    void theSearcherToSummonFollowsWhatsMissing() {
        Set<Integer> all = Set.of(MANJU, SENJU, SONIC);
        assertThat(searcherFor(hand(KNIGHT), all)).isEqualTo(MANJU);
        assertThat(searcherFor(hand(KNIGHT), Set.of(SENJU, SONIC))).isEqualTo(SENJU);
        assertThat(searcherFor(hand(ARA), all)).isEqualTo(SENJU);
        assertThat(searcherFor(hand(ARA), Set.of(MANJU, SONIC))).isEqualTo(MANJU);
        assertThat(searcherFor(hand(DEMISE), all)).isEqualTo(SONIC);
        assertThat(searcherFor(hand(DEMISE, EOTW), all)).as("complete: no searcher").isNull();
    }

    @Test
    void manjuTakesWhatTheOtherSearchersCantAndAdvancedRitualArtByDefault() {
        assertThat(manjuTarget(hand(MANJU, SONIC))).as("Sonic Bird covers the ritual").isEqualTo(DEMISE);
        assertThat(manjuTarget(hand(MANJU, SENJU))).as("Senju covers Demise").isEqualTo(ARA);
        assertThat(manjuTarget(hand(MANJU))).as("both missing: the default").isEqualTo(ARA);
        assertThat(manjuTarget(hand(MANJU, ARA))).isEqualTo(DEMISE);
        assertThat(manjuTarget(hand(MANJU, DEMISE))).isEqualTo(ARA);
    }
}
