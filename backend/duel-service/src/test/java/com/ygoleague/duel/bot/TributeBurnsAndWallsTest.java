package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-210: the last two gaps whyNotPlayed found (docs/card-power.md, "Drawn but never played"). Burns that deal a
 * Tributed monster's ATK read as "no damage to deal"; monsters that need a Tribute were never Set, so walls with 0 ATK
 * (Labyrinth Wall, Millennium Shield) never reached the field.
 */
class TributeBurnsAndWallsTest {

    static final int GATE = CardRules.CASTLE_GATE, CANNON = CardRules.LINEAR_ACCELERATOR_CANNON, LABYRINTH = 67284908,
            BEATER = VANILLA + 210, BIG = VANILLA + 211;
    static final int SET_MONSTER = 3;

    static {
        DATA.put(GATE, new CardData(GATE, "Castle Gate", TYPE_MONSTER | 0x20, 6, 0x20, 0x2000, 0, 2400));
        DATA.put(CANNON, new CardData(CANNON, "Linear Accelerator Cannon", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(LABYRINTH, new CardData(LABYRINTH, "Labyrinth Wall", TYPE_MONSTER | 0x10, 5, 0x10, 0x2000, 0, 3000));
        DATA.put(BEATER, new CardData(BEATER, "a beater", TYPE_MONSTER | 0x10, 4, 0, 0, 1800, 500));
        DATA.put(BIG, new CardData(BIG, "a Level 7", TYPE_MONSTER | 0x10, 7, 0, 0, 2500, 2000));
    }

    final GenericBot bot = new GenericBot(1, CARDS);
    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);

    // ---- Tribute burns

    @Test
    void castleGateTributesForLethalAtAnyTime() {
        Card gate = mine(GATE, 0, 0, 2400, POS_FACEUP_ATTACK);
        Card beater = mine(BEATER, 1, 1800, 500, POS_FACEUP_ATTACK);
        CardRules.Verdict v = gateBurn(gate, board(MAIN1, List.of(gate, beater), 1500));
        assertThat(v.gain()).isEqualTo(Values.LETHAL);
        assertThat(v.target()).isEqualTo(beater.ref());
    }

    @Test
    void castleGateTributesAMonsterWorthLessThanItsAtkAfterTheAttacks() {
        Card gate = mine(GATE, 0, 0, 2400, POS_FACEUP_ATTACK);
        Card beater = mine(BEATER, 1, 1800, 500, POS_FACEUP_DEFENSE);   // worth a card in Defense Position, deals 1800
        assertThat(gateBurn(gate, board(MAIN1, List.of(gate, beater), 8000)).use()).isFalse();   // attacks first
        CardRules.Verdict v = gateBurn(gate, board(MAIN2, List.of(gate, beater), 8000));
        assertThat(v.gain()).isEqualTo(1800 - Values.CARD);
        assertThat(v.target()).isEqualTo(beater.ref());
    }

    @Test
    void castleGateCantTributeAboveLevelFive() {
        Card gate = mine(GATE, 0, 0, 2400, POS_FACEUP_ATTACK);
        Card big = mine(BIG, 1, 2500, 2000, POS_FACEUP_ATTACK);
        assertThat(gateBurn(gate, board(MAIN2, List.of(gate, big), 2000)).use()).isFalse();
    }

    @Test
    void linearAcceleratorCannonIsForLethal() {
        Card beater = mine(BEATER, 0, 1800, 500, POS_FACEUP_ATTACK);
        assertThat(rules.tributeBurn(CANNON, true, board(MAIN2, List.of(beater), 8000)).use()).isFalse();
        assertThat(rules.tributeBurn(CANNON, true, board(MAIN1, List.of(beater), 900)).gain()).isEqualTo(Values.LETHAL);
    }

    // ---- Tribute walls

    @Test
    void labyrinthWallIsSetWhenTheirAttackerOutclassesTheBot() {
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card wall = inHand(LABYRINTH, 0, TYPE_MONSTER);
        Board board = CardRulesTest.board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(wall), List.of());
        assertThat(bot.answer(setPrompt(wall), board)).isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void labyrinthWallStaysInHandWhileTheBotHoldsTheField() {
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1400, 1000, POS_FACEUP_ATTACK);
        Card wall = inHand(LABYRINTH, 0, TYPE_MONSTER);
        Board board = CardRulesTest.board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(wall), List.of());
        assertThat(bot.answer(setPrompt(wall), board)).isNotEqualTo(Answers.command(SET_MONSTER, 0));
    }

    // ---- helpers

    private CardRules.Verdict gateBurn(Card gate, Board board) {
        CardTags.Effect e = CardTags.shipped().effects(GATE).stream().filter(x -> x.does("damage")).findFirst().orElseThrow();
        return rules.burn(e, gate, false, board);
    }

    private static Card mine(int code, int seq, int attack, int defense, int position) {
        return card(code, ME, LOCATION_MZONE, seq, position, attack, defense, TYPE_MONSTER);
    }

    private static Board board(int phase, List<Card> mine, int theirLp) {
        return new Board(ME, ME, phase, 3, new int[]{8000, theirLp}, side(mine, List.of(), 30), side(List.of(), List.of(), 30),
                List.of(), List.of());
    }

    private static SelectIdleCmd setPrompt(Card monster) {
        return new SelectIdleCmd(ME, List.of(monster.ref()), List.of(), List.of(), List.of(monster.ref()), List.of(),
                List.<Activatable>of(), true, true, false);
    }
}
