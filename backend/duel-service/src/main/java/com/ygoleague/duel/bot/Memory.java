package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static com.ygoleague.duel.engine.Board.*;

/**
 * What the bot remembers of the duel beyond the board in front of it (docs/bot-card-rules.md; YGO-120):
 * <ul>
 *   <li>the cards it has seen face-up, by zone, until they leave it: a monster turned face-down (Book of Moon, a flip
 *       monster Set again) is still that monster, so Acid Trap Hole isn't aimed at one it knows has over 2000 DEF
 *       (rules 3 and 17);</li>
 *   <li>how long its own face-up Spells and Traps have been on the field (Wave-Motion Cannon's charge, rule 11);</li>
 *   <li>the opponent's monsters that have attacked this turn (rule 14: wait for the bigger attacker);</li>
 *   <li>whether the opponent has used Spell/Trap removal this duel (rule 11's bump to fire Wave-Motion Cannon);</li>
 *   <li>the opponent's face-down cards a card showed it (YGO-182: Mind Haxorz, Seal of the Ancients), until they move.</li>
 * </ul>
 * Updated from each board the bot is shown ({@link #update}), in order: the moves it was told about, then what it sees.
 */
final class Memory {

    private final Map<String, Card> seen = new HashMap<>();
    private final Map<String, Integer> placedTurn = new HashMap<>();
    private final Set<String> attacked = new HashSet<>();
    /** The bot's zones holding a monster it took from the opponent (stolen, swapped): free Tribute fodder (rule 19). */
    private final Set<String> borrowed = new HashSet<>();
    private int attackTurn = -1;
    private boolean opponentRemovedSpellTraps;

    void update(Board board, CardTags tags) {
        update(board, tags, null);
    }

    void update(Board board, CardTags tags, Cards cards) {
        if (board.turn() != attackTurn) {
            attackTurn = board.turn();
            attacked.clear();
        }
        for (Message m : board.recent()) {
            switch (m) {
                case Message.Move mv -> moved(mv.from(), mv.to());
                case Message.Attack a -> attacked.add(key(a.attacker()));
                case Message.Confirm c when c.player() == board.seat() && cards != null -> confirmed(c, board, cards);
                case Message.Chaining c when c.player() != board.seat() -> {
                    for (CardTags.Effect e : tags.effects(c.card().code())) {
                        if (e.when().startsWith("activate") && e.removes() && !"own".equals(e.side())
                                && (e.hasFilter("spelltrap") || "spelltrap".equals(e.zone()) || "field".equals(e.zone())))
                            opponentRemovedSpellTraps = true;
                    }
                }
                default -> { }
            }
        }
        for (Board.Side side : new Board.Side[]{board.me(), board.opponent()}) {
            side.fieldMonsters().filter(c -> c.known() && c.faceUp() && c.code() != 0).forEach(c -> seen.put(key(c), c));
            side.fieldSpells().filter(c -> c.known() && c.faceUp() && c.code() != 0).forEach(c -> seen.put(key(c), c));
        }
        board.me().fieldSpells().filter(Card::faceUp).forEach(c -> placedTurn.putIfAbsent(key(c), board.turn()));
    }

    /**
     * The opponent's face-down cards on the field shown to the bot (YGO-182): remembered as if seen face-up, so a Set
     * monster is judged by its DEF ({@link #recall}) and a Set card is known for what it is.
     */
    private void confirmed(Message.Confirm c, Board board, Cards cards) {
        for (CardRef r : c.cards()) {
            if (r.code() == 0 || r.controller() == board.seat() || !onField(r.location())) continue;
            Card here = board.find(new CardRef(0, r.controller(), r.location(), r.sequence(), 0));
            if (here == null || here.faceUp()) continue;
            cards.card(r.code()).ifPresent(d -> seen.put(key(r), new Card(d.code(), r.controller(), r.location(), r.sequence(),
                    here.position(), true, d.type(), d.level(), d.attribute(), d.race(), d.attack(), d.defense())));
        }
    }

    private void moved(CardRef from, CardRef to) {
        boolean fromField = onField(from.location()), toField = onField(to.location());
        if (fromField && toField) {
            // The same card in a new zone (a change of control): it keeps what the bot knows of it.
            Card c = seen.remove(key(from));
            Integer t = placedTurn.remove(key(from));
            if (c != null) seen.put(key(to), c);
            if (t != null) placedTurn.put(key(to), t);
            borrowed.remove(key(from));
            if (from.controller() != to.controller() && (to.location() & LOCATION_MZONE) != 0) borrowed.add(key(to));
            return;
        }
        if (fromField) {
            seen.remove(key(from));
            placedTurn.remove(key(from));
            borrowed.remove(key(from));
        }
        if (toField) {
            seen.remove(key(to));   // a new card in that zone
            placedTurn.remove(key(to));
            borrowed.remove(key(to));
        }
    }

    /** The card the bot last saw face-up in this one's zone, if it hasn't left since; null for a card it never saw. */
    Card recall(Card c) {
        if (c.known() && c.faceUp()) return c;
        Card s = seen.get(key(c));
        return s == null || (c.known() && c.code() != 0 && s.code() != c.code()) ? null : s;
    }

    /** The bot's own turns that have started since its card arrived on the field (Wave-Motion Cannon's counter). */
    int turnsOnField(Card c, Board board) {
        Integer since = placedTurn.get(key(c));
        return since == null ? 0 : Math.max(0, (board.turn() - since) / 2);
    }

    /** Whether one of the opponent's monsters has attacked this turn. */
    boolean hasAttacked(Card c) {
        return attacked.contains(key(c));
    }

    /** Whether a monster of the bot's was taken from the opponent (it would go back, or it's theirs anyway). */
    boolean borrowed(Card c) {
        return borrowed.contains(key(c));
    }

    boolean opponentRemovedSpellTraps() {
        return opponentRemovedSpellTraps;
    }

    private static boolean onField(int location) {
        return (location & (LOCATION_MZONE | LOCATION_SZONE)) != 0;
    }

    private static String key(Card c) {
        return c.controller() + ":" + (c.location() & 0x7f) + ":" + c.sequence();
    }

    private static String key(CardRef r) {
        return r.controller() + ":" + (r.location() & 0x7f) + ":" + r.sequence();
    }
}
