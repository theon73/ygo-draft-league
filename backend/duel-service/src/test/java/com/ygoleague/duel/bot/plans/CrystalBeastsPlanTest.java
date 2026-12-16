package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.SelectEffectYesNo;
import com.ygoleague.duel.engine.Answers;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.CrystalBeastsPlan.*;
import static com.ygoleague.duel.bot.plans.PlanBoards.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Rainbow Ruins' halving and Crystal Tree's timing (YGO-198, docs/deck-plans/crystal-beasts.md), on hand-built boards. */
class CrystalBeastsPlanTest {

    static Card theirs(int seq, int atk) {
        return mon(1000 + seq, THEM, seq, atk, 0, POS_FACEUP_ATTACK);
    }

    Board attackedBy(Card attacker, List<Card> theirMonsters) {
        Board.Side me = side(List.of(), List.of(new Card(RUINS, ME, LOCATION_SZONE, 5, POS_FACEUP, true, TYPE_SPELL, 0, 0, 0, 0, 0)), List.of());
        Board.Side them = side(theirMonsters, List.of(), List.of());
        return board(THEM, DAMAGE_CALCULATION, me, them, List.of(), List.of(new Message.Attack(attacker.ref(), null)));
    }

    SelectEffectYesNo ruins() {
        return new SelectEffectYesNo(ME, new Message.CardRef(RUINS, ME, LOCATION_SZONE, 5, POS_FACEUP), 0);
    }

    @Test
    void ruinsHalvesTheBiggestHit() {
        Card big = theirs(0, 3000), small = theirs(1, 1500);
        Board b = attackedBy(big, List.of(big, small));
        assertThat(new CrystalBeastsPlan(cards()).answer(ruins(), b, PASS).orElseThrow()).isEqualTo(Answers.yesNo(true));
    }

    @Test
    void ruinsWaitsWhenABiggerAttackerIsStillToCome() {
        Card big = theirs(0, 3000), small = theirs(1, 1500);
        Board b = attackedBy(small, List.of(big, small));
        assertThat(new CrystalBeastsPlan(cards()).answer(ruins(), b, PASS).orElseThrow()).isEqualTo(Answers.yesNo(false));
    }

    Board withTree(int counters, List<Card> spells, List<Card> hand) {
        Card tree = new Card(TREE, ME, LOCATION_SZONE, 0, POS_FACEUP, true, TYPE_SPELL, 0, 0, 0, 0, 0,
                List.of(new Board.Counter(CRYSTAL_COUNTER, counters)), null, List.of(), 0);
        List<Card> all = new java.util.ArrayList<>(spells);
        all.add(tree);
        return board(ME, MAIN1, side(List.of(), all, hand), side(List.of(), List.of(), List.of()), List.of(), List.of());
    }

    @Test
    void crystalTreeWaitsForTwoCounters() {
        CrystalBeastsPlan plan = new CrystalBeastsPlan(cards());
        assertThat(plan.treeNow(withTree(1, List.of(), List.of()))).isFalse();
        assertThat(plan.treeNow(withTree(2, List.of(), List.of()))).isTrue();
    }

    @Test
    void crystalTreeAtOneCounterWhenPromiseWaitsForCarbuncle() {
        assertThat(new CrystalBeastsPlan(cards()).treeNow(withTree(1, List.of(), List.of(inHand(PROMISE, 0))))).isTrue();
    }

    @Test
    void crystalTreeNeedsTheZones() {
        List<Card> full = List.of(setTrap(1, 1), setTrap(2, 2), setTrap(3, 3), setTrap(4, 4));
        assertThat(new CrystalBeastsPlan(cards()).treeNow(withTree(3, full, List.of()))).isFalse();
    }
}
