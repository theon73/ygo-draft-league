package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Burn whose damage depends on the board (YGO-167): Solar Ray (600 per face-up LIGHT monster), Misfortune (half a
 * monster's original ATK), Cemetary Bomb and the like. The card tags can't read these amounts ("?"), so the burn rule
 * saw no damage and never fired them, even for lethal: the branch-point test found Solar Ray and Misfortune held with
 * the opponent at 500 and 1100 LP. Only cards the bot activates whose damage it can count now; triggers, random
 * amounts (Fire Darts) and amounts that hang on a Tribute or cost still read as no damage.
 */
final class BoardBurn {

    /** The damage the card deals now, and the monster it targets when it targets one (null otherwise). */
    record Burn(int damage, Card target) {}

    static final int SOLAR_RAY = 44472639, MISFORTUNE = 1036974, CEMETARY_BOMB = 51394546, MAGICAL_BLAST = 91819979,
            SECRET_BARREL = 27053506, RESTRUCTER_REVOLUTION = 99518961, DD_DYNAMITE = 8628798,
            MAGICAL_EXPLOSION = 32723153, INFERNO_FIRE_BLAST = 52684508, RED_EYES = 74677422, CEASEFIRE = 36468556;

    static final List<Integer> CODES = List.of(SOLAR_RAY, MISFORTUNE, CEMETARY_BOMB, MAGICAL_BLAST, SECRET_BARREL,
            RESTRUCTER_REVOLUTION, DD_DYNAMITE, MAGICAL_EXPLOSION, INFERNO_FIRE_BLAST, CEASEFIRE);

    static final int ATTRIBUTE_LIGHT = 0x10, TYPE_EFFECT = 0x20;
    static final long RACE_SPELLCASTER = 0x2;

    private final Cards cards;

    BoardBurn(Cards cards) {
        this.cards = cards;
    }

    static boolean handles(int code) {
        return CODES.contains(code);
    }

    /** What {@code code} would deal if the bot activated it now; empty for a card this doesn't know. */
    Optional<Burn> of(int code, Board board) {
        Board.Side me = board.me(), them = board.opponent();
        return Optional.ofNullable(switch (code) {
            case SOLAR_RAY -> new Burn(600 * count(me.fieldMonsters().filter(c -> c.faceUp() && (attribute(c) & ATTRIBUTE_LIGHT) != 0)), null);
            case MISFORTUNE -> them.fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(this::originalAttack))
                    .map(c -> new Burn(originalAttack(c) / 2, c)).orElse(new Burn(0, null));
            case CEMETARY_BOMB -> new Burn(100 * them.graveyard().size(), null);
            case MAGICAL_BLAST -> new Burn(200 * count(me.fieldMonsters().filter(c -> c.faceUp() && (race(c) & RACE_SPELLCASTER) != 0)), null);
            case SECRET_BARREL -> new Burn(200 * (them.handCount() + count(Stream.concat(them.fieldMonsters(), them.fieldSpells()))), null);
            case RESTRUCTER_REVOLUTION -> new Burn(200 * them.handCount(), null);
            case DD_DYNAMITE -> new Burn(300 * them.banished().size(), null);
            case MAGICAL_EXPLOSION -> new Burn(me.handCount() == 0 ? 200 * count(me.graveyard().stream().filter(Card::isSpell)) : 0, null);
            case INFERNO_FIRE_BLAST -> me.fieldMonsters().filter(c -> c.faceUp() && c.code() == RED_EYES).findFirst()
                    .map(c -> new Burn(originalAttack(c), c)).orElse(new Burn(0, null));
            // Every Effect Monster on the field; the opponent's face-down ones are unknown, so they don't count.
            case CEASEFIRE -> new Burn(500 * count(Stream.concat(me.fieldMonsters(), them.fieldMonsters())
                    .filter(c -> c.known() && c.code() != 0 && (type(c) & TYPE_EFFECT) != 0)), null);
            default -> null;
        });
    }

    private static int count(Stream<Card> cards) {
        return (int) cards.count();
    }

    private int originalAttack(Card c) {
        return Math.max(0, data(c.code()).attack());
    }

    private int attribute(Card c) {
        return c.attribute() != 0 ? c.attribute() : data(c.code()).attribute();
    }

    private long race(Card c) {
        return c.race() != 0 ? c.race() : data(c.code()).race();
    }

    private int type(Card c) {
        return c.type() != 0 ? c.type() : data(c.code()).type();
    }

    private CardData data(int code) {
        return cards.card(code).orElse(new CardData(code, null, 0, 0, 0, 0, 0, 0));
    }
}
