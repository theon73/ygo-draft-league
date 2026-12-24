package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Draw;
import com.ygoleague.duel.engine.Message.Move;
import com.ygoleague.duel.engine.Message.PosChange;

/**
 * What a seat may know of an event (YGO-115): the core sends every card's code to both players, and a client must not
 * learn the opponent's draws, searches or Set cards from them. A seat sees the code of a card that is or was its own,
 * and of the opponent's cards only where they are public: in the Graveyard, or face-up on the field, banished or in
 * the Extra Deck, and Xyz materials. Hands and decks are private, except a hand card face-up because an effect keeps that hand public; a card drawn
 * face-up (the core's "public" draw) isn't either.
 */
final class Sight {

    private Sight() {}

    /** The "seat" of a spectator (YGO-193): no card is theirs, so they see only what's public. */
    static final int NEUTRAL = -1;

    /** {@code m} as {@code seat} may see it: the same message, with codes blanked where the seat can't see the card. */
    static Message of(Message m, int seat) {
        return switch (m) {
            case Move v -> {
                boolean seen = v.from().controller() == seat || v.to().controller() == seat
                        || isPublic(v.from()) || isPublic(v.to());
                yield seen ? v : new Move(blank(v.from()), blank(v.to()), v.reason());
            }
            case PosChange p -> {
                boolean seen = p.card().controller() == seat || (p.card().position() & Board.POS_FACEUP) != 0
                        || (p.previousPosition() & Board.POS_FACEUP) != 0;
                yield seen ? p : new PosChange(blank(p.card()), p.previousPosition());
            }
            case Draw d -> d.player() == seat ? d : new Draw(d.player(), d.cards().stream()
                    .map(c -> (c.position() & Board.POS_FACEUP) != 0 ? c : blank(c)).toList());
            // Cards shown to one player: the others learn only where they are, unless the cards are theirs (YGO-182).
            case Message.Confirm c -> c.player() == seat ? c : new Message.Confirm(c.player(), c.cards().stream()
                    .map(r -> r.controller() == seat || isPublic(r) ? r : blank(r)).toList());
            case Message.RandomPick r -> new Message.RandomPick(r.player(), r.cards().stream()
                    .map(c -> c.controller() == seat || isPublic(c) ? c : blank(c)).toList());
            default -> m;
        };
    }

    /** Whether everyone may know which card is at this place. */
    static boolean isPublic(CardRef c) {
        // An Xyz Monster's material (LOCATION_OVERLAY with its monster's location): public, as at the table (YGO-188).
        if ((c.location() & Board.LOCATION_OVERLAY) != 0) return true;
        return switch (c.location()) {
            case Board.LOCATION_GRAVE -> true;
            // A hand card is face-up only while an effect keeps that hand public (YGO-183: Mind on Air, Respect Play).
            case Board.LOCATION_MZONE, Board.LOCATION_SZONE, Board.LOCATION_REMOVED, Board.LOCATION_EXTRA,
                 Board.LOCATION_HAND ->
                    (c.position() & Board.POS_FACEUP) != 0;
            default -> false;   // deck and anything else
        };
    }

    private static CardRef blank(CardRef c) {
        return new CardRef(0, c.controller(), c.location(), c.sequence(), c.position());
    }
}
