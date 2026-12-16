package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.SelectCard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.PlanBoards.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The Zombies and Legendary Ocean plans' picks the passive engine opponent never asks for (YGO-197), on hand-built boards. */
class ZombiesAndOceanPlanTest {

    static final int OTHER = 11111111;

    // ---- Zombies: Patrician of Darkness picks the target of the opponent's attack

    Board underAttack(List<Card> mine) {
        Board.Side me = side(mine, List.of(), List.of());
        Board.Side them = side(List.of(mon(BLUE_EYES, THEM, 0, 3000, 2500, POS_FACEUP_ATTACK)), List.of(), List.of());
        return board(THEM, BATTLE_STEP, me, them, List.of(), List.of());
    }

    static final int BLUE_EYES = PlanTurns.BLUE_EYES;

    static SelectCard pickOf(List<Card> mine) {
        return new SelectCard(ME, false, 1, 1, mine.stream().map(Card::ref).toList());
    }

    @Test
    void underPatricianTheAttackGoesToSpiritReaper() {
        List<Card> mine = List.of(mon(ZombiesPlan.PATRICIAN, ME, 0, 2000, 1400, POS_FACEUP_ATTACK),
                mon(ZombiesPlan.PYRAMID_TURTLE, ME, 1, 1200, 1400, POS_FACEUP_DEFENSE),
                mon(ZombiesPlan.SPIRIT_REAPER, ME, 2, 300, 200, POS_FACEUP_DEFENSE));
        ZombiesPlan plan = new ZombiesPlan(cards());
        assertThat(plan.answer(pickOf(mine), underAttack(mine), PASS).orElseThrow()).isEqualTo(Answers.cards(List.of(2)));
    }

    @Test
    void underPatricianWithoutSpiritReaperPyramidTurtleTakesIt() {
        List<Card> mine = List.of(mon(ZombiesPlan.PATRICIAN, ME, 0, 2000, 1400, POS_FACEUP_ATTACK),
                mon(OTHER, ME, 1, 1800, 0, POS_FACEUP_ATTACK),
                mon(ZombiesPlan.PYRAMID_TURTLE, ME, 2, 1200, 1400, POS_FACEUP_DEFENSE));
        ZombiesPlan plan = new ZombiesPlan(cards());
        assertThat(plan.answer(pickOf(mine), underAttack(mine), PASS).orElseThrow()).isEqualTo(Answers.cards(List.of(2)));
    }

    @Test
    void goblinZombieFetchesZombieMasterUnlessOneIsHeld() {
        Board none = board(ME, MAIN1, side(List.of(), List.of(), List.of()), side(List.of(), List.of(), List.of()), List.of(), List.of());
        assertThat(ZombiesPlan.goblinOrder(none)).startsWith(ZombiesPlan.ZOMBIE_MASTER);
        Board held = board(ME, MAIN1, side(List.of(), List.of(), List.of(inHand(ZombiesPlan.ZOMBIE_MASTER, 0))),
                side(List.of(), List.of(), List.of()), List.of(), List.of());
        assertThat(ZombiesPlan.goblinOrder(held)).startsWith(ZombiesPlan.SPIRIT_REAPER);
    }

    // ---- Legendary Ocean: Fenrir and Mother Grizzly are the Tributes

    @Test
    void fenrirThenMotherGrizzlyGoAsTributes() {
        List<Card> mine = List.of(mon(OTHER, ME, 0, 1000, 1000, POS_FACEUP_ATTACK),
                mon(LegendaryOceanPlan.GRIZZLY, ME, 1, 1400, 1000, POS_FACEUP_ATTACK),
                mon(LegendaryOceanPlan.FENRIR, ME, 2, 1400, 1200, POS_FACEUP_ATTACK));
        Board b = board(ME, MAIN1, side(mine, List.of(), List.of()), side(List.of(), List.of(), List.of()), List.of(), List.of());
        List<CardRef> options = mine.stream().map(Card::ref).toList();
        LegendaryOceanPlan plan = new LegendaryOceanPlan(cards());
        assertThat(plan.tribute(options, 1, b).orElseThrow()).isEqualTo(Answers.cards(List.of(2)));
        assertThat(plan.tribute(options, 2, b).orElseThrow()).isEqualTo(Answers.cards(List.of(2, 1)));
    }

    @Test
    void daedalusWipesOnlyWhenTheBotIsntAhead() {
        Card daedalus = mon(LegendaryOceanPlan.DAEDALUS, ME, 0, 2800, 1600, POS_FACEUP_ATTACK);
        Board.Side them = side(List.of(mon(BLUE_EYES, THEM, 0, 3000, 2500, POS_FACEUP_ATTACK)), List.of(), List.of());
        Board even = board(ME, MAIN1, side(List.of(daedalus, mon(OTHER, ME, 1, 1000, 1000, POS_FACEUP_ATTACK)), List.of(), List.of()),
                them, List.of(), List.of());
        assertThat(LegendaryOceanPlan.wipeWorthIt(even)).isTrue();
        Board ahead = board(ME, MAIN1, side(List.of(daedalus, mon(OTHER, ME, 1, 1000, 1000, POS_FACEUP_ATTACK),
                mon(OTHER, ME, 2, 1000, 1000, POS_FACEUP_ATTACK)), List.of(), List.of()), them, List.of(), List.of());
        assertThat(LegendaryOceanPlan.wipeWorthIt(ahead)).isFalse();
    }
}
