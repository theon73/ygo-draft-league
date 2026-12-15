package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Draw;
import com.ygoleague.duel.engine.Message.Move;
import com.ygoleague.duel.engine.Message.PosChange;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The opponent never learns a card from an event that they couldn't see at the table (YGO-115). */
class SightTest {

    private static final int CODE = 89631139, HAND = 0x02, DECK = 0x01, MZONE = 0x04, SZONE = 0x08, GRAVE = 0x10;
    private static final int FACEUP_ATTACK = 0x1, FACEDOWN_DEFENSE = 0x8, FACEDOWN = 0xa, FACEUP = 0x5;

    @Test
    void confirmedCardsAreSeenOnlyByThePlayerTheyreShownTo() {
        // YGO-182: Mind Haxorz shows seat 0 the opponent's Set card; seat 1 owns it and sees it anyway.
        Message.Confirm shown = new Message.Confirm(0, List.of(new CardRef(CODE, 1, SZONE, 2, 0)));
        assertThat(Sight.of(shown, 0)).isEqualTo(shown);
        assertThat(Sight.of(shown, 1)).isEqualTo(shown);
        Message.Confirm theirs = new Message.Confirm(1, List.of(new CardRef(CODE, 1, HAND, 0, 0)));
        assertThat(((Message.Confirm) Sight.of(theirs, 0)).cards().getFirst().code()).isZero();
    }

    @Test
    void aSearchIsHiddenFromTheOpponentButNotItsOwner() {
        Move search = new Move(new CardRef(CODE, 0, DECK, 10, FACEDOWN), new CardRef(CODE, 0, HAND, 3, FACEDOWN), 0x40);
        assertThat(Sight.of(search, 0)).isEqualTo(search);
        Move seen = (Move) Sight.of(search, 1);
        assertThat(seen.from().code()).isZero();
        assertThat(seen.to().code()).isZero();
        assertThat(seen.to().location()).isEqualTo(HAND);
    }

    @Test
    void aCardAttachedAsXyzMaterialIsSeenEvenFromTheHand() {
        // YGO-188: materials are public at the table (LOCATION_OVERLAY 0x80 with the Xyz Monster's Monster Zone).
        Move attach = new Move(new CardRef(CODE, 0, HAND, 2, FACEDOWN), new CardRef(CODE, 0, 0x80 | MZONE, 1, 0), 0);
        assertThat(Sight.of(attach, 1)).isEqualTo(attach);
    }

    @Test
    void aSearchIntoAPublicHandIsSeen() {
        // YGO-183: under Respect Play or Mind on Air the card arrives face-up, so the opponent learns it like the table does.
        Move search = new Move(new CardRef(CODE, 0, DECK, 10, FACEDOWN), new CardRef(CODE, 0, HAND, 3, FACEUP), 0x40);
        assertThat(Sight.of(search, 1)).isEqualTo(search);
    }

    @Test
    void aSetCardIsHiddenAndASummonIsNot() {
        Move set = new Move(new CardRef(CODE, 0, HAND, 1, FACEDOWN), new CardRef(CODE, 0, SZONE, 2, FACEDOWN), 0);
        assertThat(((Move) Sight.of(set, 1)).to().code()).isZero();
        Move summon = new Move(new CardRef(CODE, 0, HAND, 1, FACEDOWN), new CardRef(CODE, 0, MZONE, 2, FACEUP_ATTACK), 0);
        assertThat(Sight.of(summon, 1)).isEqualTo(summon);
    }

    @Test
    void aSetCardDestroyedIsSeenOnTheWayToTheGraveyard() {
        Move destroyed = new Move(new CardRef(CODE, 0, SZONE, 2, FACEDOWN), new CardRef(CODE, 0, GRAVE, 0, FACEUP), 0x41);
        assertThat(Sight.of(destroyed, 1)).isEqualTo(destroyed);
    }

    @Test
    void aFlipIsSeenAndASetMonsterChangingNothingVisibleIsNot() {
        PosChange flip = new PosChange(new CardRef(CODE, 1, MZONE, 0, FACEUP_ATTACK), FACEDOWN_DEFENSE);
        assertThat(Sight.of(flip, 0)).isEqualTo(flip);
        PosChange hidden = new PosChange(new CardRef(CODE, 1, MZONE, 0, 0x2), FACEDOWN_DEFENSE);
        assertThat(((PosChange) Sight.of(hidden, 0)).card().code()).isZero();
    }

    @Test
    void theOpponentSeesOnlyPublicDraws() {
        Draw draw = new Draw(0, List.of(new CardRef(CODE, 0, HAND, 0, FACEDOWN), new CardRef(46986414, 0, HAND, 0, FACEUP)));
        assertThat(Sight.of(draw, 0)).isEqualTo(draw);
        Draw seen = (Draw) Sight.of(draw, 1);
        assertThat(seen.cards()).extracting(CardRef::code).containsExactly(0, 46986414);
    }
}
