package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.SelectCard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-209: the cards whyNotPlayed found offered and never played (docs/card-power.md, "Drawn but never played"). Stat
 * tricks that are Normal Spells were only weighed when an attack is declared, where they can't be activated; equips that
 * don't add ATK had no value at all.
 */
class MainPhaseTricksAndEquipsTest {

    static final int RIRYOKU = CardRules.RIRYOKU, WILD = CardRules.WILD_NATURES_RELEASE, MIST_BODY = 47529357,
            METEOR_CRUSH = 97687912, HORN_OF_LIGHT = 38552107, NITRO_UNIT = CardRules.NITRO_UNIT, BEAST = 0x4000;

    static {
        for (int code : List.of(RIRYOKU, WILD, MIST_BODY, METEOR_CRUSH, HORN_OF_LIGHT, NITRO_UNIT))
            DATA.put(code, new CardData(code, "spell " + code, TYPE_SPELL, 0, 0, 0, 0, 0));
    }

    final GenericBot bot = new GenericBot(1, CARDS);
    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);

    // ---- Main Phase tricks

    @Test
    void riryokuHalvesTheirMonsterIntoAWinForTheBotsAttacker() {
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card riryoku = inHand(RIRYOKU, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(riryoku), List.of());
        assertThat(bot.answer(idle(List.of(riryoku)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        // Both targets (offered mine first), then the one to halve: theirs.
        SelectCard targets = new SelectCard(ME, false, 2, 2, List.of(mine.ref(), theirs.ref()));
        assertThat(bot.answer(targets, board)).isEqualTo(Answers.cards(List.of(1, 0)));
        SelectCard halve = new SelectCard(ME, false, 1, 1, List.of(mine.ref(), theirs.ref()));
        assertThat(bot.answer(halve, board)).isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void riryokuWaitsWhenNoBattleTurns() {
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card wall = monster(THEM, 0, 1000, 3000, POS_FACEUP_DEFENSE);   // 2100 still doesn't get through 3000 DEF
        Card riryoku = inHand(RIRYOKU, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(wall), List.of(riryoku), List.of());
        assertThat(rules.mainPhaseTrick(RIRYOKU, board).use()).isFalse();
        assertThat(bot.answer(idle(List.of(riryoku)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void wildNaturesReleaseFinishesTheDuelWithABeast() {
        Card beast = new Card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, 0, BEAST, 1500, 1200);
        Card wild = inHand(WILD, 0, TYPE_SPELL);
        Board board = new Board(ME, ME, MAIN1, 3, new int[]{8000, 2500}, side(List.of(beast), List.of(wild), 30),
                side(List.of(), List.of(), 30), List.of(), List.of());
        CardRules.Verdict v = rules.mainPhaseTrick(WILD, board);
        assertThat(v.gain()).isEqualTo(Values.LETHAL);
        assertThat(v.target()).isEqualTo(beast.ref());
    }

    @Test
    void wildNaturesReleaseNeedsABeast() {
        Card other = monster(ME, 0, 1500, 1200, POS_FACEUP_ATTACK);
        Board board = new Board(ME, ME, MAIN1, 3, new int[]{8000, 2500}, side(List.of(other), List.of(), 30),
                side(List.of(), List.of(), 30), List.of(), List.of());
        assertThat(rules.mainPhaseTrick(WILD, board).use()).isFalse();
    }

    // ---- equips that don't add ATK

    @Test
    void mistBodyGoesOnAMonsterTheirAttackerWouldDestroy() {
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN2, List.of(mine), List.of(theirs), List.of(), List.of());
        CardRules.Verdict v = rules.equip(MIST_BODY, board);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(mine.ref());
        // Nothing of theirs stronger: no need.
        Board safe = board(ME, MAIN2, List.of(mine), List.of(monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK)), List.of(), List.of());
        assertThat(rules.equip(MIST_BODY, safe).use()).isFalse();
    }

    @Test
    void fairyMeteorCrushGoesOnAnAttackerThatPiercesForMoreThanACard() {
        Card mine = monster(ME, 0, 2500, 1000, POS_FACEUP_ATTACK);
        Card wall = monster(THEM, 0, 0, 1000, POS_FACEUP_DEFENSE);
        Board board = board(ME, MAIN1, List.of(mine), List.of(wall), List.of(), List.of());
        assertThat(rules.equip(METEOR_CRUSH, board).target()).isEqualTo(mine.ref());
        assertThat(rules.equip(METEOR_CRUSH, board).use()).isTrue();
        Board small = board(ME, MAIN1, List.of(monster(ME, 0, 1300, 1000, POS_FACEUP_ATTACK)), List.of(wall), List.of(), List.of());
        assertThat(rules.equip(METEOR_CRUSH, small).use()).isFalse();   // 300 damage isn't worth the card
    }

    @Test
    void nitroUnitGoesOnTheirMonsterTheBotDestroysInBattle() {
        Card mine = monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(), List.of());
        CardRules.Verdict v = rules.equip(NITRO_UNIT, board);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(theirs.ref());
    }

    @Test
    void hornOfLightMakesADefenderSafe() {
        Card mine = monster(ME, 0, 1200, 1500, POS_FACEUP_DEFENSE);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN2, List.of(mine), List.of(theirs), List.of(), List.of());
        CardRules.Verdict v = rules.equip(HORN_OF_LIGHT, board);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(mine.ref());
    }
}
