package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.DuelEngine.CardData;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;

/**
 * Monsters whose ATK or DEF comes from their own effect (YGO-164): Chaos Necromancer, the Helios, The Wicked Avatar.
 * They print 0 or ? (? is -2 in the card data), so judged by printed stats they look worthless in hand, in the Deck or
 * the Graveyard: the bot never summoned, searched or revived them. On the field the engine reports their real stats,
 * so this is only for a card that isn't there yet: what it would have if it reached its owner's field now, read off
 * the board as it is (the cards in the Graveyard, the banished ones, the field).
 * <p>
 * Where the stats depend on a choice still to come (Copycat's target, Phantom of Chaos's banish, a Fusion's materials)
 * it's the best the board offers. The Garzetts aren't here: their ATK depends on which Tributes, so the summon rules
 * weigh each set ({@link CardRules#tributeLines}). Every other card keeps its printed stats, ? read as 0.
 * The list is in docs/bot-card-rules.md, "Stats from effects".
 */
final class EffectStats {

    record Stats(int attack, int defense) {}

    static final int CHAOS_NECROMANCER = 1434352, DOOMSDAY_HORROR = 64379430, GREN_MAJU = 36584821, HELIOS = 54493213,
            HELIOS_DUO = 80887952, KING_OF_SKULL_SERVANTS = 36021814, LOST_GUARDIAN = 45871897,
            TYRANNO_INFINITY = 83235263, CALCULATOR = 51196174, WICKED_AVATAR = 21208154, WICKED_ERASER = 57793869,
            GOBLIN_KING = 18590133, PARASITIC_TICKY = 87978805, URIA = 6007213, VENNOMINAGA = 8062132,
            VENNOMINON = 72677437, BATTERYMAN_AA = 63142001, BATTERYMAN_C = 19733961, DREADMASTER = 40591390,
            THOUSAND_EYES_RESTRICT = 63519819, RELINQUISHED = 64631466, COPYCAT = 26376390, PHANTOM_OF_CHAOS = 30312361,
            MARS = 91123920, SANCTUARY_IN_THE_SKY = 56433456, GRADIUS_OPTION = 14291024, GRADIUS = 10992251,
            MEGAROCK_DRAGON = 71544954, CHIMERATECH_OVERDRAGON = 64599569, DARK_GAIA = 58332301,
            UFOROID_FIGHTER = 32752319, UFOROID = 7602840, HUNTER_OWL = 51962254;

    /** The monsters this knows, for the coverage list and tests. */
    static final List<Integer> CODES = List.of(CHAOS_NECROMANCER, DOOMSDAY_HORROR, GREN_MAJU, HELIOS, HELIOS_DUO,
            KING_OF_SKULL_SERVANTS, LOST_GUARDIAN, TYRANNO_INFINITY, CALCULATOR, WICKED_AVATAR, WICKED_ERASER, GOBLIN_KING,
            PARASITIC_TICKY, URIA, VENNOMINAGA, VENNOMINON, BATTERYMAN_AA, BATTERYMAN_C, DREADMASTER,
            THOUSAND_EYES_RESTRICT, RELINQUISHED, COPYCAT, PHANTOM_OF_CHAOS, MARS, GRADIUS_OPTION, MEGAROCK_DRAGON,
            CHIMERATECH_OVERDRAGON, DARK_GAIA, UFOROID_FIGHTER, HUNTER_OWL);

    static final long RACE_WARRIOR = 0x1, RACE_FIEND = 0x8, RACE_MACHINE = 0x20, RACE_ROCK = 0x100,
            RACE_DINOSAUR = 0x10000, RACE_REPTILE = 0x80000;
    static final int ATTRIBUTE_WIND = 0x8, ATTRIBUTE_DARK = 0x20, TYPE_EFFECT = 0x20, TYPE_CONTINUOUS = 0x20000, TYPE_TOKEN = 0x4000;

    private final Cards cards;

    EffectStats(Cards cards) {
        this.cards = cards;
    }

    /** Whether the monster's stats come from its effect (one this class works out). */
    static boolean fromEffect(int code) {
        return CODES.contains(code);
    }

    /** The stats {@code code} would have on {@code controller}'s field now; the printed ones (? as 0) for other cards. */
    Stats of(int code, int controller, Board board) {
        CardData d = data(code);
        int atk = Math.max(0, d.attack()), def = Math.max(0, d.defense());
        Side own = board.side(controller), other = board.side(1 - controller);
        return switch (code) {
            case CHAOS_NECROMANCER -> new Stats(300 * count(own.graveyard(), Card::isMonster), def);
            case DOOMSDAY_HORROR -> both(300 * count(banished(board), c -> c.isMonster() && (attribute(c) & ATTRIBUTE_DARK) != 0));
            case GREN_MAJU -> both(400 * own.banished().size());
            case HELIOS -> both(100 * count(banished(board), Card::isMonster));
            case HELIOS_DUO -> both(200 * count(banished(board), Card::isMonster));
            case KING_OF_SKULL_SERVANTS -> new Stats(1000 * count(own.graveyard(),
                    c -> c.code() == KING_OF_SKULL_SERVANTS || name(c).equals("Skull Servant")), def);   // alt art too
            case LOST_GUARDIAN -> new Stats(atk, 700 * count(own.banished(), c -> isRace(c, RACE_ROCK)));
            case TYRANNO_INFINITY -> new Stats(1000 * count(own.banished(), c -> isRace(c, RACE_DINOSAUR)), def);
            // Itself included: "all face-up monsters you control".
            case CALCULATOR -> new Stats(300 * (d.level() + own.fieldMonsters().filter(Card::faceUp).mapToInt(this::level).sum()), def);
            case WICKED_AVATAR -> both(100 + field(board).filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0));
            case WICKED_ERASER -> both(1000 * (int) Stream.concat(other.fieldMonsters(), other.fieldSpells()).count());
            case GOBLIN_KING -> both(1000 * (int) field(board).filter(c -> c.faceUp() && isRace(c, RACE_FIEND)).count());
            case PARASITIC_TICKY -> both(500 * (int) field(board).filter(c -> (c.type() & TYPE_TOKEN) != 0).count());
            case URIA -> new Stats(1000 * count(own.graveyard(), c -> c.isTrap() && (type(c) & TYPE_CONTINUOUS) != 0), def);
            case VENNOMINAGA, VENNOMINON -> new Stats(500 * count(own.graveyard(), c -> c.isMonster() && isRace(c, RACE_REPTILE)), def);
            // The Batterymen in Attack Position, as the summon rules would summon them.
            case BATTERYMAN_AA -> new Stats(1000 * (1 + (int) own.fieldMonsters().filter(c -> c.code() == BATTERYMAN_AA && c.faceUp()).count()), def);
            case BATTERYMAN_C -> new Stats(500 * (1 + (int) own.fieldMonsters().filter(c -> c.code() == BATTERYMAN_C && c.faceUp()).count()), def);
            case DREADMASTER -> both(own.fieldMonsters().filter(c -> c.faceUp() && name(c).startsWith("Destiny HERO"))
                    .mapToInt(c -> Math.max(0, data(c.code()).attack())).sum());
            // Absorbs one of the opponent's monsters and takes its stats: their strongest face-up one.
            case THOUSAND_EYES_RESTRICT, RELINQUISHED -> other.fieldMonsters().filter(Card::faceUp)
                    .map(c -> new Stats(c.attack(), c.defense())).max(java.util.Comparator.comparingInt(Stats::attack))
                    .orElse(new Stats(0, 0));
            case COPYCAT -> other.fieldMonsters().filter(Card::faceUp).map(c -> data(c.code()))
                    .map(o -> new Stats(Math.max(0, o.attack()), Math.max(0, o.defense())))
                    .max(java.util.Comparator.comparingInt(Stats::attack)).orElse(new Stats(0, 0));
            case PHANTOM_OF_CHAOS -> new Stats(own.graveyard().stream().filter(c -> c.isMonster() && (type(c) & TYPE_EFFECT) != 0)
                    .mapToInt(c -> Math.max(0, data(c.code()).attack())).max().orElse(0), def);
            case MARS -> {
                boolean sanctuary = Stream.concat(field(board), board.side(controller).fieldSpells())
                        .anyMatch(c -> c.code() == SANCTUARY_IN_THE_SKY && c.faceUp());
                int lead = board.lp()[controller] - board.lp()[1 - controller];
                yield both(sanctuary && lead > 0 ? lead : 0);
            }
            case GRADIUS_OPTION -> own.fieldMonsters().filter(c -> c.code() == GRADIUS && c.faceUp())
                    .map(c -> new Stats(c.attack(), c.defense())).findFirst().orElse(new Stats(0, 0));
            case MEGAROCK_DRAGON -> both(700 * count(own.graveyard(), c -> c.isMonster() && isRace(c, RACE_ROCK)));
            // Fusions: the materials the bot could use now, from hand and field.
            case CHIMERATECH_OVERDRAGON -> both(800 * Math.max(2, (int) material(own).filter(c -> isRace(c, RACE_MACHINE)).count()));
            case DARK_GAIA -> new Stats(best(own, RACE_FIEND) + best(own, RACE_ROCK), def);
            case UFOROID_FIGHTER -> both(Math.max(0, data(UFOROID).attack()) + best(own, RACE_WARRIOR));
            // YGO-196: 500 for each face-up WIND monster its controller has, itself included (prints 1000).
            case HUNTER_OWL -> new Stats(500 * (1 + count(own.fieldMonsters().toList(),
                    c -> c.faceUp() && (attribute(c) & ATTRIBUTE_WIND) != 0)), def);
            default -> new Stats(atk, def);
        };
    }

    int attack(int code, int controller, Board board) {
        return of(code, controller, board).attack();
    }

    /** What a monster is worth by its stats: the higher of the two. */
    int better(int code, int controller, Board board) {
        Stats s = of(code, controller, board);
        return Math.max(s.attack(), s.defense());
    }

    /** A card's stats: the engine's, unless it's one of these off the field (then {@link #of}). */
    Stats of(Card c, Board board) {
        if (c.location() == LOCATION_MZONE || !fromEffect(c.code())) return new Stats(c.attack(), c.defense());
        return of(c.code(), c.controller(), board);
    }

    private static Stats both(int value) {
        return new Stats(value, value);
    }

    private static int count(List<Card> cards, Predicate<Card> filter) {
        return (int) cards.stream().filter(c -> c.known() && filter.test(c)).count();
    }

    private static List<Card> banished(Board board) {
        return Stream.concat(board.me().banished().stream(), board.opponent().banished().stream()).toList();
    }

    private static Stream<Card> field(Board board) {
        return Stream.concat(board.me().fieldMonsters(), board.opponent().fieldMonsters());
    }

    private static Stream<Card> material(Side own) {
        return Stream.concat(own.fieldMonsters().filter(Card::faceUp), own.hand().stream().filter(c -> c.known() && c.isMonster()));
    }

    /** The highest original ATK of a monster of {@code race} the bot could use as a material. */
    private int best(Side own, long race) {
        return material(own).filter(c -> isRace(c, race)).mapToInt(c -> Math.max(0, data(c.code()).attack())).max().orElse(0);
    }

    // The board's cards carry race and attribute; the card data covers one that doesn't (a card in hand).

    private boolean isRace(Card c, long race) {
        return ((c.race() != 0 ? c.race() : data(c.code()).race()) & race) != 0;
    }

    private int attribute(Card c) {
        return c.attribute() != 0 ? c.attribute() : data(c.code()).attribute();
    }

    private int type(Card c) {
        return c.type() != 0 ? c.type() : data(c.code()).type();
    }

    private int level(Card c) {
        return c.level() != 0 ? c.level() : data(c.code()).level();
    }

    private String name(Card c) {
        String n = data(c.code()).name();
        return n == null ? "" : n;
    }

    private CardData data(int code) {
        return cards.card(code).orElse(new CardData(code, null, 0, 0, 0, 0, 0, 0));
    }
}
