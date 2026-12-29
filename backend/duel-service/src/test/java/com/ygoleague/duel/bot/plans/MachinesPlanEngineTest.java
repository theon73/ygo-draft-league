package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.MachinesPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Machines plan in the real engine (YGO-301, docs/deck-plans/machines.md): a position per rule. Needs the native
 * core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class MachinesPlanEngineTest {

    static final List<Integer> EXTRA = List.of(CYBER_END, CYBER_TWIN, OVERDRAGON, XYZ_CANNON, XY_CANNON, XZ_CANNON,
            VW_CATAPULT, VWXYZ_CANNON);

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs, Integer theirLp) {
        return PlanTurns.play(ID, mine, deck, EXTRA, theirs, theirLp);
    }

    static Turn play(List<BoardCard> mine, List<BoardCard> theirs) {
        return play(mine, deck(), theirs, null);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    static final int SWORDS_OF_REVEALING_LIGHT = 72302403;

    static long attacks(Turn t) {
        return t.messages().stream().filter(m -> m instanceof Message.Attack a && a.attacker().controller() == t.seat()).count();
    }

    // ---- 1. Power Bond

    @Test
    void powerBondCyberTwinAttacksForLethal() {
        Turn t = play(List.of(hand(POWER_BOND), hand(CYBER_DRAGON), hand(CYBER_DRAGON)), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).contains(POWER_BOND);
        assertThat(t.summoned()).contains(CYBER_TWIN);
        assertThat(t.theirLp()).isNotPositive();   // 5600 twice: Gemini Elf, then their Life Points
    }

    @Test
    void powerBondsMonsterAttacksEvenWithoutLethal() {
        // A bot once ended the turn under Power Bond and took its damage for nothing.
        Turn t = play(List.of(hand(POWER_BOND), hand(CYBER_DRAGON), hand(CYBER_DRAGON)), deck(), List.of(monster(GEMINI, 0)), 16000);
        assertThat(t.summoned()).contains(CYBER_TWIN);
        assertThat(attacks(t)).isEqualTo(2);
    }

    @Test
    void powerBondWaitsWhenItsDamageLeavesTheBotInReach() {
        // Cyber Twin clears the two Ultimates, but the bot at 5200 then faces 6000 from the two Blue-Eyes.
        Turn t = play(List.of(hand(POWER_BOND), hand(CYBER_DRAGON), hand(CYBER_DRAGON)), List.of(
                monster(BLUE_EYES_ULTIMATE, 0), monster(BLUE_EYES_ULTIMATE, 1), monster(BLUE_EYES, 2), monster(BLUE_EYES, 3)));
        assertThat(t.chained()).doesNotContain(POWER_BOND);
    }

    @Test
    void powerBondWaitsWhileTheirCardStopsAttacks() {
        // A Power Bond Overdragon once sat out their Nightmare's Steelcage and took the damage.
        Turn t = play(List.of(hand(POWER_BOND), hand(CYBER_DRAGON), hand(CYBER_DRAGON)), List.of(monster(GEMINI, 0),
                faceUp(SWORDS_OF_REVEALING_LIGHT, 0)));
        assertThat(t.chained()).doesNotContain(POWER_BOND);
    }

    // ---- 2. Chimeratech Overdragon

    @Test
    void powerBondsOverdragonTakesEveryMachineAndAttacks() {
        // It once took two of the three and came out in Defense Position (its ATK is "?" until it's summoned), and the
        // card rules then Tributed it for the Cyber Dragon left in hand.
        Turn t = play(List.of(hand(POWER_BOND), hand(CYBER_DRAGON), hand(Z_METAL), hand(HEX)), List.of(monster(GEMINI, 0)));
        assertThat(t.grave()).contains(CYBER_DRAGON, Z_METAL, HEX);
        assertThat(t.onField(OVERDRAGON)).isNotNull();
        assertThat(t.onField(OVERDRAGON).attack()).isEqualTo(2 * 3 * OVERDRAGON_PER_MATERIAL);
        assertThat(attacks(t)).isPositive();
    }

    @Test
    void overloadFusionMakesABigOverdragonFromTheGraveyard() {
        Turn t = play(List.of(hand(OVERLOAD_FUSION), grave(CYBER_DRAGON), grave(X_HEAD), grave(Y_DRAGON), grave(Z_METAL),
                grave(CYBER_VALLEY)), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).contains(OVERLOAD_FUSION);
        assertThat(t.field()).contains(OVERDRAGON);
    }

    @Test
    void overdragonNeverGoesOnTopOfTheBotsOwnFusionMonster() {
        Turn t = play(List.of(monster(CYBER_TWIN, 0), hand(OVERLOAD_FUSION), grave(CYBER_DRAGON), grave(X_HEAD),
                grave(Y_DRAGON), grave(Z_METAL), grave(CYBER_VALLEY)), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).doesNotContain(OVERLOAD_FUSION);
        assertThat(t.field()).contains(CYBER_TWIN);
    }

    @Test
    void overdragonWaitsWhenItSendsAwayMoreThanItIsWorth() {
        // 1600 ATK for three Spells and Traps.
        Turn t = play(List.of(hand(OVERLOAD_FUSION), grave(CYBER_DRAGON), grave(X_HEAD), faceUp(FRONTLINE_BASE, 0),
                set(ROYAL_DECREE, 1), set(ROYAL_DECREE, 2)), List.of(monster(GEMINI, 0)));
        assertThat(t.chained()).doesNotContain(OVERLOAD_FUSION);
    }

    // ---- 3. Future Fusion

    // The card as errata'd shows its monster and sends the materials at the next Standby Phase, after the turn these
    // positions play: what it shows is the plan's futureFusionShow, here only whether it's activated.

    @Test
    void futureFusionWhileBothCyberDragonsAreInTheDeck() {
        Turn t = play(List.of(hand(FUTURE_FUSION)), deck(CYBER_DRAGON, CYBER_DRAGON), List.of(), null);
        assertThat(t.chained()).contains(FUTURE_FUSION);
    }

    @Test
    void futureFusionAsAMillForOverloadFusion() {
        Turn t = play(List.of(hand(FUTURE_FUSION), hand(OVERLOAD_FUSION), grave(CYBER_DRAGON)), deck(CYBER_DRAGON), List.of(), null);
        assertThat(t.chained()).contains(FUTURE_FUSION);
    }

    @Test
    void futureFusionWaitsWithoutTheCyberDragonsOrOverload() {
        Turn t = play(List.of(hand(FUTURE_FUSION), grave(CYBER_DRAGON)), deck(CYBER_DRAGON), List.of(), null);
        assertThat(t.chained()).doesNotContain(FUTURE_FUSION);
    }

    // ---- 4. Limiter Removal

    @Test
    void limiterRemovalForLethal() {
        Turn t = play(List.of(monster(X_HEAD, 0), monster(CYBER_DRAGON, 1), hand(LIMITER_REMOVAL)), deck(), List.of(), 7000);
        assertThat(t.chained()).contains(LIMITER_REMOVAL);
        assertThat(t.theirLp()).isNotPositive();
    }

    @Test
    void limiterRemovalWaitsWithoutLethalOrCyberValley() {
        Turn t = play(List.of(monster(X_HEAD, 0), monster(CYBER_DRAGON, 1), hand(LIMITER_REMOVAL)), List.of());
        assertThat(t.chained()).doesNotContain(LIMITER_REMOVAL);
    }

    @Test
    void limiterRemovalWithCyberValleyBanishesTheDoubledMonsterForTwoCards() {
        Turn t = play(List.of(defense(CYBER_VALLEY, 0), monster(CYBER_DRAGON, 1), hand(LIMITER_REMOVAL)), List.of());
        assertThat(t.chained()).contains(LIMITER_REMOVAL, CYBER_VALLEY);
        assertThat(t.me().banished().stream().map(Board.Card::code)).contains(CYBER_VALLEY, CYBER_DRAGON);
        assertThat(t.theirLp()).isEqualTo(8000 - 4200);
        assertThat(t.hand().size() + t.field().size()).isEqualTo(2);   // the 2 cards drawn (one may be summoned)
    }

    // ---- 5. The cannons

    @Test
    void frontlineBaseCompletesXyzDragonCannon() {
        Turn t = play(List.of(monster(X_HEAD, 0), faceUp(FRONTLINE_BASE, 0), hand(Y_DRAGON), hand(Z_METAL)), List.of());
        assertThat(t.summoned()).contains(XYZ_CANNON).doesNotContain(XY_CANNON, XZ_CANNON);
    }

    @Test
    void xyDragonCannonWhenZCan_tComeThisTurn() {
        Turn t = play(List.of(monster(X_HEAD, 0), monster(Y_DRAGON, 1)), List.of());
        assertThat(t.summoned()).contains(XY_CANNON);
    }
}
