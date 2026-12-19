package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** What stops a learned-search try (YGO-234): anything that would show the seat a card it can't know yet. */
class RevealsTest {

    static final int ME = 0, THEM = 1;

    static CardRef at(int code, int controller, int location, int position) {
        return new CardRef(code, controller, location, 0, position);
    }

    private static String of(Message m) {
        return Reveals.first(List.of(m), ME, false);
    }

    @Test
    void chanceStopsATry() {
        assertThat(of(new Message.Draw(ME, List.of(at(5, ME, LOCATION_HAND, POS_FACEDOWN))))).isEqualTo("a draw");
        assertThat(of(new Message.Draw(THEM, List.of(at(5, THEM, LOCATION_HAND, POS_FACEDOWN))))).isEqualTo("a draw");
        assertThat(of(new Message.Toss(Message.MSG_TOSS_COIN, ME, List.of(1)))).isEqualTo("a coin");
        assertThat(of(new Message.Toss(Message.MSG_TOSS_DICE, ME, List.of(3)))).isEqualTo("a die");
        assertThat(of(new Message.Other(Reveals.MSG_RANDOM_SELECTED, new byte[0]))).isEqualTo("a random pick");
    }

    @Test
    void theirHiddenCardsShownStopATry() {
        // A Set card destroyed, a hand card discarded, a Set monster flipped, a card shown to the bot.
        assertThat(of(new Message.Move(at(7, THEM, LOCATION_SZONE, POS_FACEDOWN), at(7, THEM, LOCATION_GRAVE, POS_FACEUP), 1)))
                .isEqualTo("a hidden card shown");
        assertThat(of(new Message.Move(at(7, THEM, LOCATION_HAND, POS_FACEDOWN), at(7, THEM, LOCATION_GRAVE, POS_FACEUP), 0)))
                .isEqualTo("a hidden card shown");
        assertThat(of(new Message.PosChange(at(7, THEM, LOCATION_MZONE, POS_FACEUP_DEFENSE), POS_FACEDOWN_DEFENSE)))
                .isEqualTo("a face-down card turned up");
        assertThat(of(new Message.Confirm(ME, List.of(at(7, THEM, LOCATION_HAND, POS_FACEDOWN))))).isEqualTo("a card shown");
    }

    @Test
    void whatTheBotAlreadySeesDoesnt() {
        // Their face-up monster destroyed; the bot's own Set card sent to the Graveyard; their Set card back to their
        // hand (still hidden); the bot's own card shown to them.
        assertThat(of(new Message.Move(at(7, THEM, LOCATION_MZONE, POS_FACEUP_ATTACK), at(7, THEM, LOCATION_GRAVE, POS_FACEUP), 1))).isNull();
        assertThat(of(new Message.Move(at(7, ME, LOCATION_SZONE, POS_FACEDOWN), at(7, ME, LOCATION_GRAVE, POS_FACEUP), 1))).isNull();
        assertThat(of(new Message.Move(at(7, THEM, LOCATION_SZONE, POS_FACEDOWN), at(7, THEM, LOCATION_HAND, POS_FACEDOWN), 0))).isNull();
        assertThat(of(new Message.Confirm(THEM, List.of(at(7, ME, LOCATION_HAND, POS_FACEDOWN))))).isNull();
        assertThat(of(new Message.PosChange(at(7, ME, LOCATION_MZONE, POS_FACEUP_DEFENSE), POS_FACEDOWN_DEFENSE))).isNull();
    }

    @Test
    void aCardLeavingADeckStopsATryUnlessTheBotPickedIt() {
        Message search = new Message.Move(at(7, ME, LOCATION_DECK, POS_FACEDOWN), at(7, ME, LOCATION_HAND, POS_FACEDOWN), 0);
        Message mill = new Message.Move(at(7, ME, LOCATION_DECK, POS_FACEDOWN), at(7, ME, LOCATION_GRAVE, POS_FACEUP), 0);
        Message theirSearch = new Message.Move(at(7, THEM, LOCATION_DECK, POS_FACEDOWN), at(7, THEM, LOCATION_GRAVE, POS_FACEUP), 0);
        assertThat(Reveals.first(List.of(search), ME, true)).isNull();
        assertThat(Reveals.first(List.of(mill), ME, false)).isEqualTo("a hidden card shown");
        assertThat(Reveals.first(List.of(theirSearch), ME, true)).isEqualTo("a hidden card shown");
        // A card searched into their hand stays hidden, unless the core shows it to the bot.
        assertThat(of(new Message.Move(at(7, THEM, LOCATION_DECK, POS_FACEDOWN), at(7, THEM, LOCATION_HAND, POS_FACEDOWN), 0))).isNull();
    }

    @Test
    void aPickAmongItsOwnDeckIsTheBots() {
        CardRef inDeck = at(7, ME, LOCATION_DECK, POS_FACEDOWN), inHand = at(8, ME, LOCATION_HAND, POS_FACEDOWN);
        assertThat(Reveals.picksFromOwnDeck(new Message.SelectCard(ME, false, 1, 1, List.of(inHand, inDeck)), ME)).isTrue();
        assertThat(Reveals.picksFromOwnDeck(new Message.SelectCard(ME, false, 1, 1, List.of(inHand)), ME)).isFalse();
        assertThat(Reveals.picksFromOwnDeck(new Message.SelectSum(ME, false, 8, 1, 3, List.of(),
                List.of(new Message.SumCard(inDeck, 4))), ME)).isTrue();
        assertThat(Reveals.picksFromOwnDeck(new Message.SelectCard(THEM, false, 1, 1, List.of(inDeck)), ME)).isFalse();
    }
}
