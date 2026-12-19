package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;

import java.util.List;

/**
 * Whether an event would show a seat something it can't know yet (YGO-234, the learned search; design doc "Inside a
 * try"): the learned bot's tries in a copy of the duel stop just before such an event, so nothing a try shows counts as
 * known. Read from the messages as the core sent them, with every code ({@link EngineDuel#answer}'s list).
 * <p>
 * What counts:
 * <ul>
 *   <li>chance: a draw (either player's), a coin, a die, a random pick, a deck turned over;</li>
 *   <li>a card shown to the seat that is the opponent's and hidden, or in a deck (an excavated top card);</li>
 *   <li>the opponent's face-down card turned face-up;</li>
 *   <li>a card that was hidden from the seat moving where the seat sees it: the opponent's Set card destroyed, a card
 *       discarded from their hand, a card leaving either deck (a mill shows the deck's order). A card the seat itself
 *       picked from its own deck (a search: it knows its decklist and the core lists every card) is not hidden.</li>
 * </ul>
 */
public final class Reveals {

    /** Messages the parser leaves raw: a random pick's result, and Convulsion of Nature turning the decks over. */
    static final int MSG_RANDOM_SELECTED = 81;

    private Reveals() {}

    /**
     * What in {@code messages} would show {@code seat} something hidden, in words ("a draw"), or null for nothing.
     *
     * @param choseFromOwnDeck the seat answered a pick among its own deck's cards just before these messages: cards
     *                         leaving its deck are the ones it chose, not hidden ones
     */
    public static String first(List<Message> messages, int seat, boolean choseFromOwnDeck) {
        for (Message m : messages) {
            String why = of(m, seat, choseFromOwnDeck);
            if (why != null) return why;
        }
        return null;
    }

    static String of(Message m, int seat, boolean choseFromOwnDeck) {
        return switch (m) {
            case Message.Draw d -> "a draw";
            case Message.Toss t -> t.coins() ? "a coin" : "a die";
            case Message.Other o when o.type() == MSG_RANDOM_SELECTED -> "a random pick";
            case Message.Other o when o.type() == Message.MSG_REVERSE_DECK -> "a deck turned over";
            case Message.Confirm c when c.player() == seat && c.cards().stream().anyMatch(r -> r.code() != 0
                    && (r.location() == Board.LOCATION_DECK || r.controller() != seat && !Sight.isPublic(r))) -> "a card shown";
            case Message.PosChange p when p.card().controller() != seat && (p.previousPosition() & Board.POS_FACEUP) == 0
                    && (p.card().position() & Board.POS_FACEUP) != 0 -> "a face-down card turned up";
            case Message.Move v when hiddenBefore(v.from(), seat, choseFromOwnDeck) && seenAfter(v.to(), seat) -> "a hidden card shown";
            default -> null;
        };
    }

    /** Whether the seat couldn't tell which card this was. */
    private static boolean hiddenBefore(CardRef from, int seat, boolean choseFromOwnDeck) {
        if (from.location() == Board.LOCATION_DECK) return !(choseFromOwnDeck && from.controller() == seat);
        return from.controller() != seat && !Sight.isPublic(from);
    }

    /** Whether the seat can tell which card this is now. */
    private static boolean seenAfter(CardRef to, int seat) {
        if (to.location() == Board.LOCATION_DECK) return false;
        return to.controller() == seat || Sight.isPublic(to);
    }

    /** Whether {@code p} asks {@code seat} to pick among cards in its own deck (a search). */
    public static boolean picksFromOwnDeck(Message.Prompt p, int seat) {
        List<CardRef> cards = switch (p) {
            case Message.SelectCard m -> m.cards();
            case Message.SelectUnselectCard m -> m.select();
            // A Ritual's Tributes from the deck (Advanced Ritual Art): a pick by Levels among the deck's cards.
            case Message.SelectSum m -> java.util.stream.Stream.concat(m.mustSelect().stream(), m.cards().stream())
                    .map(Message.SumCard::card).toList();
            default -> List.of();
        };
        return p.player() == seat && cards.stream().anyMatch(r -> r.location() == Board.LOCATION_DECK && r.controller() == seat);
    }
}
