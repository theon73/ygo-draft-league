package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.engine.Board;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static com.ygoleague.duel.bot.plans.SkillDrainPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Skill Drain plan in the real engine (YGO-158, docs/deck-plans/skill-drain.md): a position per rule. Needs the
 * native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class SkillDrainPlanEngineTest {

    static final int LEI_LEI = 84173492, GOBLIN_ATTACK_FORCE = 78658564;

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, deck, theirs);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    @Test
    void fusilierComesOutWithoutTributesUnderSkillDrainAtTwentyEightHundred() {
        Turn t = play(List.of(faceUp(SKILL_DRAIN, 0), monster(GOBLIN_ATTACK_FORCE, 0), monster(LEI_LEI, 1), hand(FUSILIER)), deck(), List.of());
        Board.Card fusilier = t.onField(FUSILIER);
        assertThat(fusilier).as("summoned without Tributing the beaters").isNotNull();
        assertThat(t.field()).contains(GOBLIN_ATTACK_FORCE, LEI_LEI);
        assertThat(fusilier.attack()).isEqualTo(2800);
    }

    @Test
    void fusilierComesOutWithoutTributesWhenASetSkillDrainCanBeActivated() {
        Turn t = play(List.of(set(SKILL_DRAIN, 0), hand(FUSILIER)), deck(), List.of(monster(GEMINI, 0)));
        assertThat(t.field()).contains(FUSILIER);
        assertThat(t.chained()).contains(SKILL_DRAIN);
        assertThat(t.onField(FUSILIER).attack()).isEqualTo(2800);
    }

    @Test
    void heavyStormStaysInHandOverTheBotsSkillDrain() {
        Turn t = play(List.of(faceUp(SKILL_DRAIN, 0), hand(HEAVY_STORM)), deck(), List.of(set(MIRROR_FORCE, 0), set(MIRROR_FORCE, 1)));
        assertThat(t.hand()).contains(HEAVY_STORM);
    }

    @Test
    void skillDrainIsSetThoughHeavyStormIsInHand() {
        // Theo, 2026-12-12: two Skill Drains sat in hand behind Heavy Storm against an opponent with no Spells or Traps.
        Turn t = play(List.of(hand(SKILL_DRAIN), hand(SKILL_DRAIN), hand(HEAVY_STORM), hand(LEI_LEI)), deck(), List.of());
        assertThat(t.me().fieldSpells().map(Board.Card::code).toList()).containsExactly(SKILL_DRAIN);
        assertThat(t.hand()).contains(HEAVY_STORM, SKILL_DRAIN);
        // Rule 20 no longer holds Sets with nothing of theirs for Storm to hit (YGO-170): the second copy still waits.
        assertThat(t.hand().stream().filter(c -> c == SKILL_DRAIN).count()).isEqualTo(1);
    }

    @Test
    void goldSarcophagusTakesSkillDrain() {
        Turn t = play(List.of(hand(GOLD)), deck(HEAVY_STORM, DOUBLE_SUMMON, SKILL_DRAIN), List.of());
        assertThat(t.me().banished()).extracting(Board.Card::code).containsExactly(SKILL_DRAIN);
    }

    @Test
    void goldSarcophagusLeavesHeavyStormWhileSkillDrainIsOut() {
        Turn t = play(List.of(faceUp(SKILL_DRAIN, 0), hand(GOLD)), deck(HEAVY_STORM, TRUNADE, DOUBLE_SUMMON, SKILL_DRAIN), List.of());
        assertThat(t.me().banished()).extracting(Board.Card::code).doesNotContain(HEAVY_STORM, TRUNADE, SKILL_DRAIN);
    }

    @Test
    void doubleSummonBringsASecondBeaterThatAttacks() {
        Turn t = play(List.of(hand(DOUBLE_SUMMON), hand(LEI_LEI), hand(GOBLIN_ATTACK_FORCE)), deck(), List.of());
        assertThat(t.chained()).contains(DOUBLE_SUMMON);
        assertThat(t.summoned()).contains(LEI_LEI, GOBLIN_ATTACK_FORCE);
        assertThat(t.theirLp()).isEqualTo(8000 - 2300 - 2300);
    }

    @Test
    void doubleSummonWaitsWithoutASecondBeater() {
        Turn t = play(List.of(hand(DOUBLE_SUMMON), hand(LEI_LEI)), deck(), List.of());
        assertThat(t.chained()).doesNotContain(DOUBLE_SUMMON);
    }

    @Test
    void aBeaterWithNoDefenseStaysInAttackPosition() {
        // Their 2500 would turn a 2300 to Defense Position by the card rules; with 0 DEF that protects nothing.
        Turn t = play(List.of(monster(LEI_LEI, 0)), deck(), List.of(monster(SUMMONED_SKULL, 0)));
        assertThat(t.onField(LEI_LEI).inAttack()).isTrue();
    }

    static final int SUMMONED_SKULL = 70781052;
}
