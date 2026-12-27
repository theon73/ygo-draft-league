package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
 *   <li>the opponent's face-down cards a card showed it (YGO-182: Mind Haxorz, Seal of the Ancients), until they move;</li>
 *   <li>the cards it knows are in the opponent's hand (YGO-184): searched (the core shows a search to the other player),
 *       taken back from the Graveyard, field or banished, shown (Mind Haxorz, The Forceful Sentry, a draw from a deck
 *       turned over) or kept public (Mind on Air), until they leave it. A card Set from the hand could be any known one
 *       that fits the zone, so each such one counts once fewer; when the whole hand was known and only one card fit,
 *       the Set card is remembered as that card.</li>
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
    /** The opponent's hand cards the bot knows are there (YGO-184), by code: at least that many copies. */
    private final Map<Integer, Integer> knownHand = new HashMap<>();
    /** The opponent's hand size as the messages go (from the last board, then each draw and move); -1 before any board. */
    private int theirHand = -1;

    /** The code of the opponent's last Normal or Flip Summon (YGO-218: what Cloning's token copies); 0 before any. */
    private int theirLastSummon;

    int theirLastSummon() {
        return theirLastSummon;
    }

    /** The monsters the opponent has Special Summoned this duel, by code (YGO-256: what a Barrier Statue would stop). */
    private final Set<Integer> theirSpecialSummons = new HashSet<>();

    Set<Integer> theirSpecialSummons() {
        return theirSpecialSummons;
    }

    /**
     * The Extra Deck monsters each player has summoned to the field this duel, as (controller, code) (YGO-275): one in a
     * Graveyard was summoned properly, so a revival can bring it back (one sent there from the Extra Deck can't be).
     */
    private final Set<List<Integer>> fromExtraDeck = new HashSet<>();

    boolean summonedFromExtraDeck(Board.Card c) {
        return fromExtraDeck.contains(List.of(c.owner(), c.code())) || fromExtraDeck.contains(List.of(c.controller(), c.code()));
    }

    /** The last turn the opponent Special Summoned (YGO-273: Maxx "C" waits for their first of the turn); -1 for none. */
    private int theirSpecialSummonTurn = -1;

    boolean theySpecialSummonedThisTurn(Board board) {
        return theirSpecialSummonTurn == board.turn();
    }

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
                case Message.Move mv -> {
                    if (mv.from().location() == Board.LOCATION_EXTRA && mv.to().location() == Board.LOCATION_MZONE && mv.to().code() != 0)
                        fromExtraDeck.add(List.of(mv.to().controller(), mv.to().code()));
                    moved(mv.from(), mv.to());
                    handMove(mv.from(), mv.to(), board, cards);
                }
                case Message.Draw d when d.player() != board.seat() -> {
                    if (theirHand >= 0) theirHand += d.cards().size();
                    for (CardRef r : d.cards()) if (r.code() != 0) knownHand.merge(r.code(), 1, Integer::sum);   // drawn face-up
                }
                case Message.Attack a -> attacked.add(key(a.attacker()));
                case Message.Summoning su when su.card().controller() != board.seat() && su.card().code() != 0
                        && (su.type() == Message.MSG_SUMMONING || su.type() == Message.MSG_FLIPSUMMONING) ->
                        theirLastSummon = su.card().code();
                case Message.Summoning su when su.card().controller() != board.seat() && su.type() == Message.MSG_SPSUMMONING -> {
                    if (su.card().code() != 0) theirSpecialSummons.add(su.card().code());
                    theirSpecialSummonTurn = board.turn();
                }
                case Message.Confirm c when c.player() == board.seat() -> {
                    if (cards != null) confirmed(c, board, cards);
                    shownInHand(c, board);
                }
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
        settleHand(board);
    }

    // ---- the bot's own deck (YGO-185)

    /** The bot's Main Deck as built, by code with its copies; null when it wasn't told (tests, older callers). */
    private Map<Integer, Integer> deckList;

    void knowDeck(List<Integer> main) {
        deckList = new HashMap<>();
        for (int code : main) deckList.merge(code, 1, Integer::sum);
    }

    /** Whether the bot knows its decklist. */
    boolean knowsDeck() {
        return deckList != null;
    }

    /** Whether the decklist holds {@code code} (anywhere: deck, hand, field...). */
    boolean inDeckList(int code) {
        return deckList != null && deckList.containsKey(code);
    }

    /**
     * What the bot's Main Deck still holds, unordered, by code: the decklist less every card of its own it can see in
     * hand, on the field, in the Graveyard and banished (a card face-down banished, or one the opponent took, it can't
     * place, so the count can be a card or two high). Empty when the bot doesn't know its decklist.
     */
    Map<Integer, Integer> deckLeft(Board board) {
        if (deckList == null) return Map.of();
        Map<Integer, Integer> left = new HashMap<>(deckList);
        java.util.function.Consumer<Card> out = c -> {
            if (c != null && c.code() != 0) left.computeIfPresent(c.code(), (k, n) -> n > 1 ? n - 1 : null);
        };
        Board.Side me = board.me();
        me.hand().forEach(out);
        me.fieldMonsters().filter(c -> !borrowed(c)).forEach(out);
        me.fieldSpells().forEach(out);
        me.graveyard().forEach(out);
        me.banished().forEach(out);
        return left;
    }

    // ---- the opponent's deck (YGO-261): their decklist, as they entered the duel (Theo, 2026-12-26)

    /** The opponent's Main Deck as built, by code with its copies; null when the bot wasn't told. */
    private Map<Integer, Integer> theirDeckList;

    void knowOpponentDeck(List<Integer> main) {
        theirDeckList = new HashMap<>();
        for (int code : main) theirDeckList.merge(code, 1, Integer::sum);
    }

    /** Whether the bot knows the opponent's decklist. */
    boolean knowsTheirDeck() {
        return theirDeckList != null;
    }

    /**
     * What the opponent's deck and hand may still hold, unordered, by code: their decklist less every card of theirs the
     * bot can see or knows is in their hand. Their face-down cards stay in (the bot can't tell which ones they are), so a
     * count can be high. Empty when the bot doesn't know their decklist. Never which of these are in hand.
     */
    Map<Integer, Integer> theirDeckLeft(Board board) {
        if (theirDeckList == null) return Map.of();
        Map<Integer, Integer> left = new HashMap<>(theirDeckList);
        java.util.function.Consumer<Card> out = c -> {
            if (c != null && c.known() && c.code() != 0) left.computeIfPresent(c.code(), (k, n) -> n > 1 ? n - 1 : null);
        };
        Board.Side them = board.opponent();
        them.fieldMonsters().map(this::recall).forEach(out);
        them.fieldSpells().map(this::recall).forEach(out);
        them.graveyard().forEach(out);
        them.banished().forEach(out);
        // The bot's own field may hold their monsters (taken); a card of theirs it holds counts as out of their deck too.
        board.me().fieldMonsters().filter(this::borrowed).forEach(out);
        knownHand.forEach((code, n) -> {
            for (int i = 0; i < n; i++) left.computeIfPresent(code, (k, m) -> m > 1 ? m - 1 : null);
        });
        return left;
    }

    // ---- the opponent's hand (YGO-184)

    /** The cards the bot knows are in the opponent's hand, by code, with how many copies at least. */
    Map<Integer, Integer> opponentHand() {
        return Map.copyOf(knownHand);
    }

    /** Opponent's hand cards a Confirm showed the bot: at least that many of each (a card already known isn't counted twice). */
    private void shownInHand(Message.Confirm c, Board board) {
        Map<Integer, Integer> shown = new HashMap<>();
        for (CardRef r : c.cards())
            if (r.code() != 0 && r.controller() != board.seat() && r.location() == LOCATION_HAND) shown.merge(r.code(), 1, Integer::sum);
        shown.forEach((code, n) -> knownHand.merge(code, n, Math::max));
    }

    /** A card into or out of the opponent's hand: known when its name was shown, and gone when it leaves. */
    private void handMove(CardRef from, CardRef to, Board board, Cards cards) {
        int them = 1 - board.seat();
        boolean in = to.controller() == them && to.location() == LOCATION_HAND;
        boolean out = from.controller() == them && from.location() == LOCATION_HAND;
        if (in == out) return;
        if (in) {
            if (theirHand >= 0) theirHand++;
            if (to.code() != 0) knownHand.merge(to.code(), 1, Integer::sum);   // from the Graveyard, the field, banished
            return;
        }
        int before = theirHand;
        if (theirHand > 0) theirHand--;
        if (from.code() != 0) {
            forget(from.code());
            return;
        }
        // Set (or sent face-down): any known card that fits the zone may be the one.
        List<Integer> fits = knownHand.keySet().stream().filter(code -> fits(code, to, cards)).sorted().toList();
        int known = knownHand.values().stream().mapToInt(Integer::intValue).sum();
        if (fits.size() == 1 && known == before && onField(to.location()) && cards != null) {
            int code = fits.getFirst();
            cards.card(code).ifPresent(d -> seen.put(key(to), new Card(code, to.controller(), to.location(), to.sequence(),
                    to.position(), true, d.type(), d.level(), d.attribute(), d.race(), d.attack(), d.defense())));
        }
        fits.forEach(this::forget);
    }

    /** Whether a known hand card could be the one that left for {@code to}: a Monster to a Monster Zone, a Spell or Trap to a Spell & Trap Zone. */
    private static boolean fits(int code, CardRef to, Cards cards) {
        if (cards == null || !onField(to.location())) return true;
        int type = cards.card(code).map(com.ygoleague.duel.engine.DuelEngine.CardData::type).orElse(0);
        return (to.location() & LOCATION_MZONE) != 0 ? (type & TYPE_MONSTER) != 0 : (type & (TYPE_SPELL | TYPE_TRAP)) != 0;
    }

    private void forget(int code) {
        knownHand.computeIfPresent(code, (k, n) -> n > 1 ? n - 1 : null);
    }

    /**
     * After the messages: the hand as the board has it. A hand kept public adds its cards; more known cards than the hand
     * holds means something was missed (the bot came in mid-duel), so it starts over.
     */
    private void settleHand(Board board) {
        Map<Integer, Integer> open = new HashMap<>();
        board.opponent().hand().stream().filter(c -> c != null && c.known() && c.code() != 0).forEach(c -> open.merge(c.code(), 1, Integer::sum));
        open.forEach((code, n) -> knownHand.merge(code, n, Math::max));
        theirHand = board.opponent().handCount();
        if (knownHand.values().stream().mapToInt(Integer::intValue).sum() > theirHand) {
            knownHand.clear();
            open.forEach(knownHand::put);
        }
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
