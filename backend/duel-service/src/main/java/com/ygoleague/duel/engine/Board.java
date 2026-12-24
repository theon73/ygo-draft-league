package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The duel as one seat may see it ({@link EngineDuel#board}): what a bot decides from. Hidden information is hidden
 * the way a player at the table can't see it: the opponent's hand is a count, and their face-down cards have no code
 * or stats. A seat sees its own face-down cards and hand, never either deck's order.
 *
 * @param seat       whose view this is; {@link #me()} is that seat's side
 * @param turnPlayer the seat whose turn it is
 * @param phase      the core's {@code PHASE_*} bit, e.g. {@link #MAIN1}
 * @param turn       turns started so far (1 during the first turn)
 * @param lp         Life Points by seat
 * @param chain      the chain being built, link 1 first
 * @param recent     what happened since this seat last answered a prompt (summons, activations, attacks, ...)
 */
public record Board(int seat, int turnPlayer, int phase, int turn, int[] lp, Side me, Side opponent, List<Link> chain,
                    List<Message> recent) {

    public static final int DRAW = 0x1, STANDBY = 0x2, MAIN1 = 0x4, BATTLE_START = 0x8, BATTLE_STEP = 0x10,
            DAMAGE = 0x20, DAMAGE_CALCULATION = 0x40, BATTLE = 0x80, MAIN2 = 0x100, END = 0x200;
    public static final int LOCATION_DECK = 0x01, LOCATION_HAND = 0x02, LOCATION_MZONE = 0x04, LOCATION_SZONE = 0x08,
            LOCATION_GRAVE = 0x10, LOCATION_REMOVED = 0x20, LOCATION_EXTRA = 0x40,
            /** An Xyz material: this bit with its monster's location; the sequence is the monster's (YGO-188). */
            LOCATION_OVERLAY = 0x80;
    public static final int POS_FACEUP_ATTACK = 0x1, POS_FACEDOWN_ATTACK = 0x2, POS_FACEUP_DEFENSE = 0x4,
            POS_FACEDOWN_DEFENSE = 0x8, POS_FACEUP = 0x5, POS_FACEDOWN = 0xa, POS_ATTACK = 0x3, POS_DEFENSE = 0xc;
    public static final int TYPE_MONSTER = 0x1, TYPE_SPELL = 0x2, TYPE_TRAP = 0x4, TYPE_QUICKPLAY = 0x10000;

    public Board {
        lp = lp.clone();
        chain = List.copyOf(chain);
        recent = List.copyOf(recent);
    }

    public boolean myTurn() {
        return turnPlayer == seat;
    }

    public int myLp() {
        return lp[seat];
    }

    public int opponentLp() {
        return lp[1 - seat];
    }

    /** My side, or the opponent's, by seat. */
    public Side side(int player) {
        return player == seat ? me : opponent;
    }

    /** The card a prompt names, if this seat can see it: on the field, in a hand, Graveyard or banished. */
    public Card find(CardRef ref) {
        Side side = side(ref.controller());
        List<Card> cards = switch (ref.location()) {
            case LOCATION_MZONE -> side.monsters();
            case LOCATION_SZONE -> side.spells();
            case LOCATION_HAND -> side.hand();
            case LOCATION_GRAVE -> side.graveyard();
            case LOCATION_REMOVED -> side.banished();
            default -> List.of();
        };
        for (Card c : cards) if (c != null && c.sequence() == ref.sequence()) return c;
        return null;
    }

    /**
     * One player's cards.
     *
     * @param monsters  the Monster Zones by sequence (5 Main, then 2 Extra), {@code null} where empty
     * @param spells    the Spell &amp; Trap Zones by sequence (5, then the Field Zone, then 2 Pendulum), {@code null} where empty
     * @param hand      my hand; for the opponent's, empty (its size is {@code handCount}) unless some of it is public
     *                  (YGO-183), then every card, the hidden ones unknown
     * @param graveyard face-up, in order
     * @param banished  face-up ones; face-down banished cards of the opponent have no code
     * @param deckTop   the Main Deck's top card while it is face-up (YGO-183: Convulsion of Nature turns the decks over),
     *                  for both players to see; {@code null} the rest of the time
     */
    public record Side(List<Card> monsters, List<Card> spells, List<Card> hand, int handCount, List<Card> graveyard,
                       List<Card> banished, int deckCount, int extraCount, List<Card> extra, Card deckTop) {

        public Side {
            monsters = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(monsters));
            spells = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(spells));
            hand = List.copyOf(hand);
            graveyard = List.copyOf(graveyard);
            banished = List.copyOf(banished);
            extra = List.copyOf(extra);
        }

        /** A side whose deck's top card is face-down, as it nearly always is. */
        public Side(List<Card> monsters, List<Card> spells, List<Card> hand, int handCount, List<Card> graveyard,
                    List<Card> banished, int deckCount, int extraCount, List<Card> extra) {
            this(monsters, spells, hand, handCount, graveyard, banished, deckCount, extraCount, extra, null);
        }

        /** A side without its Extra Deck's cards (the opponent's, or a test's). */
        public Side(List<Card> monsters, List<Card> spells, List<Card> hand, int handCount, List<Card> graveyard,
                    List<Card> banished, int deckCount, int extraCount) {
            this(monsters, spells, hand, handCount, graveyard, banished, deckCount, extraCount, List.of());
        }

        /** The monsters on the field, without the empty zones. */
        public Stream<Card> fieldMonsters() {
            return monsters.stream().filter(Objects::nonNull);
        }

        /** The Spell and Trap Zones' cards (and the Field Zone's), without the empty zones. */
        public Stream<Card> fieldSpells() {
            return spells.stream().filter(Objects::nonNull);
        }
    }

    /**
     * A card this seat can see. A hidden one (the opponent's face-down card) has {@code known} false and no code or stats.
     * Stats are the current ones, after effects (an equipped monster's ATK includes the equip).
     */
    public record Card(int code, int controller, int location, int sequence, int position, boolean known, int type,
                       int level, int attribute, long race, int attack, int defense, List<Counter> counters,
                       CardRef equippedTo, List<CardRef> targets, int turnCounter, List<Material> materials,
                       int lscale, int rscale, int owner) {

        public Card {
            counters = List.copyOf(counters);
            targets = List.copyOf(targets);
            materials = materials == null ? List.of() : List.copyOf(materials);
        }

        /** A card its controller owns (YGO-254: {@code owner} differs only for a card taken with Creature Swap and the like). */
        public Card(int code, int controller, int location, int sequence, int position, boolean known, int type,
                    int level, int attribute, long race, int attack, int defense, List<Counter> counters,
                    CardRef equippedTo, List<CardRef> targets, int turnCounter, List<Material> materials,
                    int lscale, int rscale) {
            this(code, controller, location, sequence, position, known, type, level, attribute, race, attack, defense,
                    counters, equippedTo, targets, turnCounter, materials, lscale, rscale, controller);
        }

        /** Whether the other player owns it: it was taken (Creature Swap, Snatch Steal, Change of Heart). */
        public boolean taken() {
            return owner != controller;
        }

        /** A card without Xyz materials or Pendulum Scales. */
        public Card(int code, int controller, int location, int sequence, int position, boolean known, int type,
                    int level, int attribute, long race, int attack, int defense, List<Counter> counters,
                    CardRef equippedTo, List<CardRef> targets, int turnCounter) {
            this(code, controller, location, sequence, position, known, type, level, attribute, race, attack, defense,
                    counters, equippedTo, targets, turnCounter, List.of(), 0, 0);
        }

        /** A card without counters, equip target, continuous targets or turn count. */
        public Card(int code, int controller, int location, int sequence, int position, boolean known, int type,
                    int level, int attribute, long race, int attack, int defense) {
            this(code, controller, location, sequence, position, known, type, level, attribute, race, attack, defense,
                    List.of(), null, List.of(), 0);
        }

        public boolean isMonster() {
            return (type & TYPE_MONSTER) != 0;
        }

        public boolean isSpell() {
            return (type & TYPE_SPELL) != 0;
        }

        public boolean isTrap() {
            return (type & TYPE_TRAP) != 0;
        }

        public boolean faceUp() {
            return (position & POS_FACEUP) != 0;
        }

        public boolean inAttack() {
            return (position & POS_ATTACK) != 0;
        }

        public CardRef ref() {
            return new CardRef(code, controller, location, sequence, position);
        }
    }

    /**
     * Counters on a card (YGO-123): {@code type} is the script's counter type (0x1 Spell Counter, 0x1009 Venom...),
     * {@code count} how many.
     */
    public record Counter(int type, int count) {}

    /**
     * One of an Xyz Monster's materials (YGO-188), top first as the core keeps them. Public: everyone sees which cards
     * are attached, as at the table.
     */
    public record Material(int code) {}

    /** A link of the chain: the card, the player who activated it, and the cards it targets (places only; YGO-123). */
    public record Link(int code, int player, long description, List<CardRef> targets) {
        public Link {
            targets = List.copyOf(targets);
        }

        public Link(int code, int player, long description) {
            this(code, player, description, List.of());
        }
    }
}
