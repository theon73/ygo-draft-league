package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectEffectYesNo;

import java.util.Set;

/**
 * The opponent inside a learned-search try (YGO-234; design doc "Inside a try"): played by the rules, but answering
 * only with what a person at the table could see coming: their face-up cards' effects, and the triggers of their cards
 * that left the field during the try (Mystic Tomato from the Graveyard). Their Set cards and hand stay silent, since
 * using them would show them. A forced effect goes ahead (the core requires it); if it shows a hidden card, the try
 * stops there ({@link com.ygoleague.duel.engine.Reveals}).
 */
final class FaceUpOnly implements Bot {

    private final Bot rules;
    /** Places ("controller:location:sequence") of the cards that left the field during the try, kept by the try. */
    private final Set<String> leftField;

    FaceUpOnly(Bot rules, Set<String> leftField) {
        this.rules = rules;
        this.leftField = leftField;
    }

    @Override
    public void knowDeck(java.util.List<Integer> main) {
        rules.knowDeck(main);
    }

    @Override
    public byte[] answer(Prompt prompt, Board board) {
        return switch (prompt) {
            case SelectChain m -> Narrow.chain(m, board, rules, a -> !allowed(a, board));
            case SelectEffectYesNo m -> allowed(m.card(), board) ? rules.answer(prompt, board) : Answers.yesNo(false);
            default -> rules.answer(prompt, board);
        };
    }

    private boolean allowed(Activatable a, Board board) {
        return allowed(a.card(), board);
    }

    private boolean allowed(CardRef r, Board board) {
        if ((r.location() & (Board.LOCATION_MZONE | Board.LOCATION_SZONE)) != 0) {
            Board.Card c = board.find(r);
            return c != null && c.faceUp();
        }
        return leftField.contains(place(r));
    }

    static String place(CardRef r) {
        return r.controller() + ":" + (r.location() & 0x7f) + ":" + r.sequence();
    }
}
