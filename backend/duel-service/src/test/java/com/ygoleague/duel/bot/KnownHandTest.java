package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ygoleague.duel.bot.CardRulesTest.ME;
import static com.ygoleague.duel.bot.CardRulesTest.THEM;
import static com.ygoleague.duel.bot.CoverageTier2.PROHIBITION;
import static com.ygoleague.duel.bot.CoverageTier2.SENRI_EYE;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the bot knows of the opponent's hand (YGO-184): searched, taken back, shown or public cards, until they leave;
 * and what it does with it: Mind Crush and D.D. Designator wait for a known card (Theo, 2026-12-14), the cards that name
 * a hand card name it, and Archfiend's Oath names a turned-over deck's top card.
 */
class KnownHandTest {

    static final int BLUE_EYES = CoverageTier2Test.BLUE_EYES;

    /** Blue-Eyes and two Spells as they are, and every one of them declarable. */
    static final Cards CARDS = new Cards() {
        public Optional<CardData> card(int code) {
            return CoverageTier2Test.KNOWN.card(code);
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of(BLUE_EYES, PROHIBITION, SENRI_EYE);
        }
    };

    final Memory memory = new Memory();

    @Test
    void aSearchedCardIsKnownUntilItIsPlayed() {
        see(1, new Message.Move(blank(LOCATION_DECK, 10), blank(LOCATION_HAND, 0), 0),
                new Message.Confirm(ME, List.of(new CardRef(PROHIBITION, THEM, LOCATION_HAND, 0, 0))));
        assertThat(memory.opponentHand()).isEqualTo(Map.of(PROHIBITION, 1));
        see(0, new Message.Move(new CardRef(PROHIBITION, THEM, LOCATION_HAND, 0, 0), new CardRef(PROHIBITION, THEM, LOCATION_SZONE, 2, POS_FACEUP), 0));
        assertThat(memory.opponentHand()).isEmpty();
    }

    @Test
    void aCardTakenBackFromTheGraveyardIsKnown() {
        see(1, new Message.Move(new CardRef(BLUE_EYES, THEM, LOCATION_GRAVE, 0, POS_FACEUP), new CardRef(BLUE_EYES, THEM, LOCATION_HAND, 0, 0), 0));
        assertThat(memory.opponentHand()).isEqualTo(Map.of(BLUE_EYES, 1));
        // Shown again by an effect: still one copy, not two.
        see(1, new Message.Confirm(ME, List.of(new CardRef(BLUE_EYES, THEM, LOCATION_HAND, 0, 0))));
        assertThat(memory.opponentHand()).isEqualTo(Map.of(BLUE_EYES, 1));
    }

    @Test
    void aCardSetFromAWhollyKnownHandIsRememberedAsTheOneThatFits() {
        see(2, new Message.Confirm(ME, List.of(new CardRef(PROHIBITION, THEM, LOCATION_HAND, 0, 0), new CardRef(BLUE_EYES, THEM, LOCATION_HAND, 1, 0))));
        see(1, new Message.Move(blank(LOCATION_HAND, 0), new CardRef(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN), 0));
        assertThat(memory.opponentHand()).isEqualTo(Map.of(BLUE_EYES, 1));
        Card set = new Card(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        assertThat(memory.recall(set).code()).isEqualTo(PROHIBITION);
    }

    @Test
    void aCardSetFromAPartlyKnownHandMayBeTheKnownOne() {
        see(3, new Message.Confirm(ME, List.of(new CardRef(PROHIBITION, THEM, LOCATION_HAND, 0, 0))));
        see(2, new Message.Move(blank(LOCATION_HAND, 0), new CardRef(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN), 0));
        assertThat(memory.opponentHand()).isEmpty();
        assertThat(memory.recall(new Card(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0))).isNull();
    }

    @Test
    void aMonsterSetDoesntTakeAKnownSpell() {
        see(3, new Message.Confirm(ME, List.of(new CardRef(PROHIBITION, THEM, LOCATION_HAND, 0, 0))));
        see(2, new Message.Move(blank(LOCATION_HAND, 0), new CardRef(0, THEM, LOCATION_MZONE, 1, POS_FACEDOWN_DEFENSE), 0));
        assertThat(memory.opponentHand()).isEqualTo(Map.of(PROHIBITION, 1));
    }

    @Test
    void aPublicHandIsKnownAndAMissedEventStartsOver() {
        Card open = new Card(BLUE_EYES, THEM, LOCATION_HAND, 0, POS_FACEUP, true, TYPE_MONSTER, 8, 0, 0, 3000, 2500);
        memory.update(board(1, List.of(open), null, null, List.of()), CardTags.shipped(), CARDS);
        assertThat(memory.opponentHand()).isEqualTo(Map.of(BLUE_EYES, 1));
        see(0);   // the hand went without the bot seeing how
        assertThat(memory.opponentHand()).isEmpty();
    }

    @Test
    void mindCrushWaitsForACardItKnows() {
        CardRules rules = new CardRules(new Values(CardTags.shipped(), memory), CARDS);
        assertThat(rules.blindNaming(CardRules.MIND_CRUSH).use()).isFalse();
        assertThat(rules.blindNaming(CardRules.DD_DESIGNATOR).use()).isFalse();
        assertThat(rules.blindNaming(CardRules.GREAT_PHANTOM_THIEF)).isNull();   // no cost to a miss
        see(1, new Message.Confirm(ME, List.of(new CardRef(BLUE_EYES, THEM, LOCATION_HAND, 0, 0))));
        assertThat(rules.blindNaming(CardRules.MIND_CRUSH)).isNull();
    }

    @Test
    void mindCrushNamesTheCardItKnowsIsInTheirHand() {
        GenericBot bot = new GenericBot(1, CARDS);
        Board board = board(2, List.of(), null, new Board.Link(CardRules.MIND_CRUSH, ME, 0, List.of()),
                List.of(new Message.Confirm(ME, List.of(new CardRef(SENRI_EYE, THEM, LOCATION_HAND, 1, 0)))));
        assertThat(bot.answer(new Message.AnnounceCard(ME, List.of()), board)).isEqualTo(Answers.index(SENRI_EYE));
    }

    @Test
    void archfiendsOathNamesItsOwnFaceUpTopCard() {
        Card top = new Card(BLUE_EYES, ME, LOCATION_DECK, 29, POS_FACEUP_DEFENSE, true, TYPE_MONSTER, 8, 0, 0, 3000, 2500);
        Board board = board(2, List.of(), top, new Board.Link(CardRules.ARCHFIEND_OATH, ME, 0, List.of()), List.of());
        assertThat(new GenericBot(1, CARDS).answer(new Message.AnnounceCard(ME, List.of()), board)).isEqualTo(Answers.index(BLUE_EYES));
    }

    // ---- helpers

    /** The bot shown a board whose opponent holds {@code hand} cards, after {@code recent}. */
    private void see(int hand, Message... recent) {
        memory.update(board(hand, List.of(), null, null, List.of(recent)), CardTags.shipped(), CARDS);
    }

    private static CardRef blank(int location, int sequence) {
        return new CardRef(0, THEM, location, sequence, POS_FACEDOWN);
    }

    private static Board board(int theirHand, List<Card> theirOpenHand, Card myDeckTop, Board.Link link, List<Message> recent) {
        Side me = new Side(empty(7), empty(8), List.of(), 0, List.of(), List.of(), 30, 0, List.of(), myDeckTop);
        Side them = new Side(empty(7), empty(8), theirOpenHand, theirHand, List.of(), List.of(), 30, 0);
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, me, them, link == null ? List.of() : List.of(link), recent);
    }

    private static List<Card> empty(int n) {
        return new ArrayList<>(Arrays.asList(new Card[n]));
    }
}
