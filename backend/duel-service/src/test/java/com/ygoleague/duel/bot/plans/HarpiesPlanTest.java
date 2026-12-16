package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.HarpiesPlan.*;
import static com.ygoleague.duel.bot.plans.PlanBoards.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Icarus Attack on the opponent's turn (YGO-196, docs/deck-plans/harpies.md call 2), on hand-built boards. */
class HarpiesPlanTest {

    static final long WINGED_BEAST = 0x200;
    final Cards cards = cards(monster(CYBER_HARPIE, 4, 0x8, WINGED_BEAST, 1800, 1300, true), trap(ICARUS));

    Board theirStandby(List<Card> mine, List<Card> theirMonsters, List<Card> theirSpells) {
        Board.Side me = side(mine, List.of(setTrap(ICARUS, 0)), List.of());
        Board.Side them = side(theirMonsters, theirSpells, List.of());
        return board(THEM, STANDBY, me, them, List.of(), List.of());
    }

    static Card theirSet(int seq) {
        return new Card(0, THEM, LOCATION_SZONE, seq, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
    }

    Card harpie() {
        return new Card(CYBER_HARPIE, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER | 0x20, 4, 0x8, WINGED_BEAST, 1800, 1300);
    }

    @Test
    void icarusFiresAtTheFirstChanceOnTheirTurnWithTwoCardsToHit() {
        Board b = theirStandby(List.of(harpie()), List.of(mon(1, THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(theirSet(0)));
        HarpiesPlan plan = new HarpiesPlan(cards);
        assertThat(plan.icarusNow(b)).isTrue();
        assertThat(plan.answer(chain(setTrap(ICARUS, 0)), b, PASS).orElseThrow()).isEqualTo(Answers.index(0));
    }

    @Test
    void icarusWaitsWithOnlyOneCardOfTheirsToHit() {
        Board b = theirStandby(List.of(harpie()), List.of(mon(1, THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of());
        HarpiesPlan plan = new HarpiesPlan(cards);
        assertThat(plan.icarusNow(b)).isFalse();
        assertThat(plan.answer(chain(setTrap(ICARUS, 0)), b, PASS).orElseThrow()).isEqualTo(Answers.none());
    }

    @Test
    void aSetWingedBeastCountsAsTheTribute() {
        Card set = new Card(CYBER_HARPIE, ME, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, true, TYPE_MONSTER | 0x20, 4, 0x8, WINGED_BEAST, 1800, 1300);
        Board b = theirStandby(List.of(set), List.of(mon(1, THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(theirSet(0)));
        assertThat(new HarpiesPlan(cards).icarusNow(b)).isTrue();
    }

    @Test
    void icarusNeedsAWingedBeastToTribute() {
        Board b = theirStandby(List.of(), List.of(mon(1, THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(theirSet(0)));
        assertThat(new HarpiesPlan(cards).icarusNow(b)).isFalse();
    }

    // ---- on the bot's own turn (call 2): only when a monster of theirs stops its attacks

    Board myMain1(int theirAtk) {
        Board.Side me = side(List.of(harpie()), List.of(setTrap(ICARUS, 0)), List.of());
        Board.Side them = side(List.of(mon(1, THEM, 0, theirAtk, 1000, POS_FACEUP_ATTACK)), List.of(theirSet(0)), List.of());
        return board(ME, MAIN1, me, them, List.of(), List.of());
    }

    static com.ygoleague.duel.engine.Message.SelectIdleCmd idleWithIcarus() {
        return new com.ygoleague.duel.engine.Message.SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new com.ygoleague.duel.engine.Message.Activatable(setTrap(ICARUS, 0).ref(), 0, 0)), true, true, false);
    }

    @Test
    void onItsTurnIcarusClearsAMonsterTheBotCantBeat() {
        assertThat(new HarpiesPlan(cards).answer(idleWithIcarus(), myMain1(2000), PASS).orElseThrow())
                .isEqualTo(Answers.command(PlanBase.ACTIVATE, 0));
    }

    @Test
    void onItsTurnIcarusWaitsWhenTheBotBeatsTheirMonsters() {
        com.ygoleague.duel.bot.Bot ends = (p, b) -> Answers.command(PlanBase.END_TURN, 0);   // the rules below: nothing to do
        assertThat(new HarpiesPlan(cards).answer(idleWithIcarus(), myMain1(1500), ends).orElseThrow())
                .isEqualTo(Answers.command(PlanBase.END_TURN, 0));
    }
}
