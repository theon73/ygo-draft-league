package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Bot personalities (YGO-186, docs/bot-personality.md): each setting on a board where it changes the answer. */
class PersonalityTest {

    static final int POT_OF_GENEROSITY = CoverageTier1.POT_OF_GENEROSITY;

    @Test
    void balancedIsTheBotAsItWas() {
        Personality p = Personality.BALANCED;
        assertThat(p.faceDownAttack()).isEqualTo(1500);
        assertThat(p.setCardBeforeAttack()).isEqualTo(500);
        assertThat(p.setCardRisk()).isEqualTo(0.25);
        assertThat(p.defenseAgainst()).isEqualTo(1.0);
        assertThat(p.lethalMargin()).isEqualTo(1.0);
        assertThat(p.lpWeight()).isEqualTo(1.0);
        assertThat(p.removalBar()).isZero();
        assertThat(p.bluffs()).isTrue();
    }

    @Test
    void anAbsentOrUnknownPresetIsBalanced() {
        // Duels saved before personalities, or naming a preset since removed, replay as they were played.
        assertThat(Personality.of(null)).isSameAs(Personality.BALANCED);
        assertThat(Personality.of("berserk")).isSameAs(Personality.BALANCED);
        assertThat(Personality.of("aggressive").aggression()).isEqualTo(1.5);
        assertThat(Personality.PRESETS.keySet().iterator().next()).isEqualTo("balanced");
        assertThat(new Personality("x", 5, -1, 1, true).aggression()).isEqualTo(2);
    }

    @Test
    void aPatientBotHoldsRemovalForABiggerTarget() {
        Card raigeki = inHand(RAIGEKI, 0, TYPE_SPELL);
        Board middling = board(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK)), List.of(raigeki), List.of());
        assertThat(bot(Personality.BALANCED).answer(idle(List.of(raigeki)), middling)).isEqualTo(Answers.command(ACTIVATE, 0));
        Personality patient = new Personality("patient", 1, 1, 2, true);
        assertThat(bot(patient).answer(idle(List.of(raigeki)), middling)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board big = board(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 2800, 1000, POS_FACEUP_ATTACK)), List.of(raigeki), List.of());
        assertThat(bot(patient).answer(idle(List.of(raigeki)), big)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void anImpatientBotUsesRemovalAtASmallLoss() {
        Card raigeki = inHand(RAIGEKI, 0, TYPE_SPELL);
        Board weak = board(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 500, 300, POS_FACEUP_ATTACK)), List.of(raigeki), List.of());
        assertThat(bot(Personality.BALANCED).answer(idle(List.of(raigeki)), weak)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot(Personality.of("reckless")).answer(idle(List.of(raigeki)), weak)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void lpRiskMovesTheLethalRangeMargin() {
        // 3000 LP, no blockers, their 2500 attacker: paying 1000 leaves 2000, inside its reach.
        Board board = new Board(ME, ME, MAIN1, 3, new int[]{3000, 8000}, side(List.of(), List.of(), 30),
                side(List.of(monster(THEM, 0, 2500, 1000, POS_FACEUP_ATTACK)), List.of(), 30), List.of(), List.of());
        assertThat(rules(Personality.BALANCED).lpSafe(1000, List.of(), 0, board)).isFalse();
        assertThat(rules(Personality.BALANCED).lpSafe(400, List.of(), 0, board)).isTrue();
        assertThat(rules(Personality.of("reckless")).lpSafe(1000, List.of(), 0, board)).isTrue();
        assertThat(rules(Personality.of("cautious")).lpSafe(400, List.of(), 0, board)).isFalse();
    }

    @Test
    void anAggressiveBotAttacksFaceDownMonstersWithLess() {
        assertThat(Personality.of("aggressive").faceDownAttack()).isEqualTo(750);
        assertThat(Personality.of("cautious").faceDownAttack()).isEqualTo(2250);
        assertThat(Personality.of("reckless").faceDownAttack()).isZero();
    }

    @Test
    void aBotWithoutBluffsKeepsItsDeadCardsInHand() {
        Card pot = inHand(POT_OF_GENEROSITY, 0, TYPE_SPELL);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(pot.ref()), List.of(), false, true, false);
        Board board = board(ME, MAIN2, List.of(), List.of(), List.of(pot), List.of());
        assertThat(new GenericBot(ME, CoverageTier1Test.KNOWN).answer(idle, board)).isEqualTo(Answers.command(4, 0));
        assertThat(new GenericBot(ME, CoverageTier1Test.KNOWN).personality(Personality.of("reckless")).answer(idle, board))
                .isEqualTo(Answers.command(CardRulesTest.END, 0));
    }

    @Test
    void aMonsterThatMustAttackAttacksTheLeastBadTarget() {
        // Berserk Gorilla must attack if able: the Battle Phase can't end. The bench's refused answers (YGO-186).
        Card gorilla = monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card wall = monster(THEM, 0, 0, 2500, POS_FACEUP_DEFENSE), big = monster(THEM, 1, 2600, 2000, POS_FACEUP_ATTACK);
        Board board = board(ME, BATTLE, List.of(gorilla), List.of(wall, big), List.of(), List.of());
        GenericBot bot = new GenericBot(1, CARDS).personality(Personality.of("cautious"));
        var battle = new com.ygoleague.duel.engine.Message.SelectBattleCmd(ME, List.of(),
                List.of(new com.ygoleague.duel.engine.Message.Attacker(gorilla.ref(), false)), false, false);
        assertThat(bot.answer(battle, board)).isEqualTo(Answers.command(1, 0));
        var target = new com.ygoleague.duel.engine.Message.SelectCard(ME, false, 1, 1, List.of(wall.ref(), big.ref()));
        assertThat(bot.answer(target, board)).isEqualTo(Answers.cards(List.of(0)));
    }

    @Test
    void theBotFactoryAppliesThePreset() {
        Bot bot = Bots.create(Bots.GENERIC, null, "cautious", 1, CARDS);
        assertThat(bot).isInstanceOf(CarriedEvents.class);
        assertThat(Bots.create(Bots.RANDOM, null, "cautious", 1, CARDS)).isNotNull();   // others ignore it
    }

    private static GenericBot bot(Personality p) {
        return new GenericBot(1, CARDS).personality(p);
    }

    private static CardRules rules(Personality p) {
        Values values = new Values(CardTags.shipped());
        values.personality(p);
        return new CardRules(values, CARDS);
    }
}
