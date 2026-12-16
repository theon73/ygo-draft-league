package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-208: the cards whyNotPlayed found drawn but never played though the engine offered them (docs/card-power.md,
 * "Drawn but never played"). Hand disruption was judged as field removal and found nothing to hit; flip monsters that
 * need a Tribute were neither summoned (rule 18 Sets flip monsters) nor Set (only monsters needing no Tribute were).
 */
class HandAndFlipRulesTest {

    static final int FORCEFUL_SENTRY = 42829885, DELINQUENT_DUO = 44763025, CONFISCATION = 17375316,
            CARD_DESTRUCTION = 72892473, HADE_HANE = 28357177;
    static final int SET_MONSTER = 3;

    static {
        for (int code : List.of(FORCEFUL_SENTRY, DELINQUENT_DUO, CONFISCATION, CARD_DESTRUCTION))
            DATA.put(code, new CardData(code, "spell " + code, TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(HADE_HANE, new CardData(HADE_HANE, "Hade-Hane", TYPE_MONSTER | 0x20 | 0x200000, 6, 0x10, 0x2000, 1450, 1800));
    }

    final GenericBot bot = new GenericBot(1, CARDS);
    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);

    // ---- hand disruption

    @Test
    void theForcefulSentryTakesACardFromTheirHand() {
        Card sentry = inHand(FORCEFUL_SENTRY, 0, TYPE_SPELL);
        Board board = board(List.of(), List.of(), List.of(sentry), 5);
        assertThat(bot.answer(idle(List.of(sentry)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void theForcefulSentryWaitsWhileTheirHandIsEmpty() {
        Card sentry = inHand(FORCEFUL_SENTRY, 0, TYPE_SPELL);
        Board board = board(List.of(), List.of(), List.of(sentry), 0);
        assertThat(bot.answer(idle(List.of(sentry)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void handDisruptionIsWeighedByTheCardsItTakesAgainstItsCost() {
        Board board = board(List.of(), List.of(), List.of(), 5);
        // A chosen card is worth a card and a half, and the disruption a card more; the Sentry costs only itself.
        assertThat(verdict(FORCEFUL_SENTRY, board).gain()).isEqualTo(CardRules.HAND_PICK + CardRules.DISRUPTION);
        // Two cards for the card and 1000 LP (a card at the balanced bot's LP price): the disruption is the gain.
        assertThat(verdict(DELINQUENT_DUO, board).gain()).isEqualTo(CardRules.DISRUPTION);
        assertThat(verdict(CONFISCATION, board).gain()).isEqualTo(CardRules.HAND_PICK + CardRules.DISRUPTION - Values.CARD);
        // A one-card hand: the Duo takes only that one.
        assertThat(verdict(DELINQUENT_DUO, board(List.of(), List.of(), List.of(), 1)).why()).startsWith("takes 1 ");
    }

    @Test
    void delinquentDuoAndConfiscationArePlayed() {
        for (int code : List.of(DELINQUENT_DUO, CONFISCATION)) {
            Card card = inHand(code, 0, TYPE_SPELL);
            Board board = board(List.of(), List.of(), List.of(card), 5);
            assertThat(bot.answer(idle(List.of(card)), board)).as("%d", code).isEqualTo(Answers.command(ACTIVATE, 0));
        }
    }

    @Test
    void delinquentDuoWaitsWhenItsLpWouldLeaveTheBotInLethalRange() {
        // 2500 LP against a 2000 attacker and no blockers: paying 1000 leaves 1500, in range of next turn's attack.
        Card duo = inHand(DELINQUENT_DUO, 0, TYPE_SPELL);
        Board board = new Board(ME, ME, MAIN1, 3, new int[]{2500, 8000}, side(List.of(), List.of(duo), 30),
                theirSide(List.of(monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), 5), List.of(), List.of());
        assertThat(verdict(DELINQUENT_DUO, board).use()).isFalse();
        assertThat(verdict(DELINQUENT_DUO, board).why()).contains("lethal range");
    }

    @Test
    void cardDestructionGivesBothPlayersNewHandsSoItIsNoDisruption() {
        assertThat(verdict(CARD_DESTRUCTION, board(List.of(), List.of(), List.of(), 5)).use()).isFalse();
    }

    // ---- Tribute flip monsters

    @Test
    void hadeHaneIsSetWithATributeWhenItsFlipWouldBounceTheirBigMonsters() {
        Card mine = monster(ME, 0, 300, 300, POS_FACEUP_DEFENSE);
        List<Card> theirs = List.of(monster(THEM, 0, 2400, 2000, POS_FACEUP_ATTACK), monster(THEM, 1, 2300, 2000, POS_FACEUP_ATTACK));
        Card hade = inHand(HADE_HANE, 0, TYPE_MONSTER);
        Board board = board(List.of(mine), theirs, List.of(hade), 3);
        assertThat(bot.answer(setPrompt(hade), board)).isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void hadeHaneStaysInHandWhenTheirFieldIsEmpty() {
        Card mine = monster(ME, 0, 300, 300, POS_FACEUP_DEFENSE);
        Card hade = inHand(HADE_HANE, 0, TYPE_MONSTER);
        Board board = board(List.of(mine), List.of(), List.of(hade), 3);
        assertThat(bot.answer(setPrompt(hade), board)).isNotEqualTo(Answers.command(SET_MONSTER, 0));
    }

    // ---- helpers

    private CardRules.Verdict verdict(int code, Board board) {
        CardTags.Effect e = CardTags.shipped().effects(code).getFirst();
        return rules.removal(e, null, true, null, board);
    }

    private static SelectIdleCmd setPrompt(Card monster) {
        return new SelectIdleCmd(ME, List.of(monster.ref()), List.of(), List.of(), List.of(monster.ref()), List.of(),
                List.<Activatable>of(), true, true, false);
    }

    /** The bot's Main Phase 1 on turn 3, the opponent holding {@code theirHand} cards. */
    private static Board board(List<Card> mine, List<Card> theirs, List<Card> hand, int theirHand) {
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(mine, hand, 30), theirSide(theirs, theirHand),
                List.of(), List.of());
    }

    private static Side theirSide(List<Card> cards, int handCount) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : cards) (c.location() == LOCATION_MZONE ? monsters : spells).set(c.sequence(), c);
        return new Side(monsters, spells, List.of(), handCount, List.of(), List.of(), 30, 0);
    }
}
