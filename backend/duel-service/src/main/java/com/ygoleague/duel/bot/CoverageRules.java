package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.ygoleague.duel.engine.Board.*;
import static java.util.Map.entry;

/**
 * The coverage rules (YGO-145): Theo's decisions on the tier 4-6 cards that the coverage report (YGO-143,
 * {@link RuleCoverage}) found on the generic fallback, in the six groups of docs/bot-card-rules.md, "Coverage review".
 * Only cards no family rule judges ({@link CardRules.Family#OTHER}) come here: Wave-Motion Cannon's firing stays the
 * burn rule, Shrink is a battle trick by its tags. {@link GenericBot} asks {@link #verdict} for every activation of a
 * covered card instead of using it whenever offered; {@link Cover#WHENEVER} cards keep the generic play on purpose.
 * <p>
 * The groups are a table of passcodes, since Theo decided them card by card; group 6 (monsters that turn themselves
 * face-down) is read from the tags, so the same kind of monster at a lower tier behaves the same way.
 */
final class CoverageRules {

    /** How a covered card is played. {@code label} names the rule in the coverage report. */
    enum Cover {
        WHENEVER("fine whenever offered"),
        LOCK("lock: when it costs the opponent more"),
        ATTACKER("on an attack, at the attacker"),
        BLOCKER("blocker on a direct attack"),
        SCAPEGOAT("on a direct attack, or their End Phase"),
        END_PHASE("at their End Phase"),
        SUMMON_RESPONSE("on a threatening summon"),
        SUMMON_SPELL("summon rule: wins a battle or holds the field"),
        DECK_HAND("deck and hand: whenever offered"),
        HAND_DESTRUCTION("when the bot's hand is the worse"),
        FACE_DOWN("face-down in Main Phase 2"),
        FIRES("on the opponent's turn: blocks an attack, or Tokens at their End Phase"),
        // YGO-181, the tier 3 review (CoverageTier3).
        SUPPORT("support: placed whenever, never over the bot's own Field Spell"),
        POSITION_STOP("position or attack stopper: what it wins or stops"),
        BATTLE("battle response, at its moment"),
        TRAP_MONSTER("Trap monster: a blocker, or a Tribute at their End Phase"),
        SACRIFICE("its family rule, the sacrifice its cost"),
        NEVER("never, unless a deck plan uses it"),
        // YGO-182, the tier 2 review (CoverageTier2).
        FIELD_SPELL("Field Spell: when it helps the bot's monsters more, never over its own"),
        BOOST("battle trick or boost: when it wins more battles"),
        NARROW("narrow use: its one good moment"),
        BLUFF("bluff: Set, never activated"),
        // YGO-185, the tier 1 review (CoverageTier1).
        NOT_OFFERED("never offered: another card places it"),
        // YGO-217, cards the card-power run found played at a loss (CardPowerRules).
        OWN_MONSTER("the bot's own monster for LP or burn: when it saves the bot, wins, or the monster is lost anyway"),
        EMPTY_HAND("a near-empty hand and field: banishes one card at most"),
        // YGO-277, read from the tags (TagRules): the 2017 pool's cards of a kind no rule judged.
        PROTECT("protection: when a card of the bot's is about to go (YGO-277)"),
        NEGATE_MONSTER("negates a monster: on an effect worth stopping (YGO-277)"),
        EXTRA_ATTACK("extra attack: when it wins more than it costs (YGO-277)"),
        SPELL_TRAP_LOCK("a lock on Spells and Traps: before the bot's attacks, against set cards (YGO-277, Theo's call)");

        final String label;

        Cover(String label) {
            this.label = label;
        }
    }

    static final int FIRES_OF_DOOMSDAY = 46173679, VANITYS_FIEND = 47084486;
    /** The attack Fires of Doomsday blocks: what it would cost the bot (damage, or the monster it destroys), at least. */
    static final int FIRES_BLOCK = 1500;
    static final int SKILL_DRAIN = 82732705, ROYAL_DECREE = 51452091, GRAVITY_BIND = 85742772, LEVEL_LIMIT_B = 3136426,
            MESSENGER_OF_PEACE = 44656491, WALL_OF_REVEALING_LIGHT = 17078030, NIGHTMARES_STEELCAGE = 58775978,
            COLD_WAVE = 60682203;
    static final int CYBER_STEIN = 69015963, MAGICAL_SCIENTIST = 34206604, INSTANT_FUSION = 1845204,
            METAMORPHOSIS = 46411259, DIMENSION_FUSION = 23557835, MONSTER_GATE = 43040603, LAST_WILL = 85602018,
            ADVANCED_RITUAL_ART = 46052429, OVERLOAD_FUSION = 3659803, MAUSOLEUM = 80921533, ULTIMATE_OFFERING = 80604091;
    static final int CHIMERATECH_OVERDRAGON = 64599569;
    // YGO-181: the summon spells of the tier 3 review (group 6).
    static final int A_RIVAL_APPEARS = 5728014, ANCIENT_RULES = 10667321, FIENDS_SANCTUARY = 24874630, STRAY_LAMBS = 60764581,
            RETURN_FROM_DD = 27174286, DARK_MAGIC_CURTAIN = 99789342, TWO_MAN_CELL_BATTLE = 25578802, KING_DRAGUN = 13756293,
            REASONING = 58577036, CRY_HAVOC = 39712330, DOUBLE_SUMMON = 43422537, COST_DOWN = 23265313,
            DARK_FUSION = 94820406, DRAGONS_MIRROR = 71490127, FUSION_GATE = 33550694, POWER_BOND = 37630732,
            CONTRACT_WITH_THE_ABYSS = 69035382, EARTH_CHANT = 59820352;
    static final int DARK_MAGICIAN_ATTACK = 2500;

    /** Theo's decisions (2026-12-09), by passcode. */
    static final Map<Integer, Cover> TABLE = Map.ofEntries(
            // 1. Fine whenever offered.
            entry(41482598, Cover.WHENEVER),   // Mirage of Nightmare
            entry(57953380, Cover.WHENEVER),   // Card of Safe Return
            entry(77565204, Cover.WHENEVER),   // Future Fusion
            entry(38992735, Cover.WHENEVER),   // Wave-Motion Cannon (placing it; firing it is the burn rule)
            entry(35316708, Cover.WHENEVER),   // Time Seal
            entry(17484499, Cover.WHENEVER),   // Exchange of the Spirit
            entry(44947065, Cover.WHENEVER),   // Burden of the Mighty (not in the review's groups: one-sided, no cost)
            // 2. Locks.
            entry(SKILL_DRAIN, Cover.LOCK), entry(ROYAL_DECREE, Cover.LOCK), entry(GRAVITY_BIND, Cover.LOCK),
            entry(LEVEL_LIMIT_B, Cover.LOCK), entry(MESSENGER_OF_PEACE, Cover.LOCK),
            entry(WALL_OF_REVEALING_LIGHT, Cover.LOCK), entry(NIGHTMARES_STEELCAGE, Cover.LOCK), entry(COLD_WAVE, Cover.LOCK),
            // 3. Responses at the right moment (Shrink is a battle trick by its tags).
            entry(18807108, Cover.ATTACKER),   // Spellbinding Circle
            entry(29267084, Cover.ATTACKER),   // Shadow Spell
            entry(79852326, Cover.BLOCKER),    // Zoma the Spirit
            entry(26905245, Cover.BLOCKER),    // Metal Reflect Slime
            entry(73915051, Cover.SCAPEGOAT),  // Scapegoat
            entry(29843091, Cover.END_PHASE),  // Ojama Trio
            entry(62325062, Cover.SUMMON_RESPONSE),   // Adhesion Trap Hole
            // 4. Special-summon spells.
            entry(CYBER_STEIN, Cover.SUMMON_SPELL), entry(MAGICAL_SCIENTIST, Cover.SUMMON_SPELL),
            entry(INSTANT_FUSION, Cover.SUMMON_SPELL), entry(METAMORPHOSIS, Cover.SUMMON_SPELL),
            entry(DIMENSION_FUSION, Cover.SUMMON_SPELL), entry(MONSTER_GATE, Cover.SUMMON_SPELL),
            entry(LAST_WILL, Cover.SUMMON_SPELL), entry(ADVANCED_RITUAL_ART, Cover.SUMMON_SPELL),
            entry(OVERLOAD_FUSION, Cover.SUMMON_SPELL), entry(MAUSOLEUM, Cover.SUMMON_SPELL),
            entry(ULTIMATE_OFFERING, Cover.SUMMON_SPELL),
            // 5. Deck and hand cards.
            entry(74191942, Cover.DECK_HAND),  // Painful Choice
            entry(81439173, Cover.DECK_HAND),  // Foolish Burial
            entry(75500286, Cover.DECK_HAND),  // Gold Sarcophagus
            entry(11961740, Cover.DECK_HAND),  // Different Dimension Capsule
            entry(14536035, Cover.DECK_HAND),  // Dark Grepher
            entry(74519184, Cover.HAND_DESTRUCTION),   // Hand Destruction
            // Theo, YGO-157 (from the Fiends deck plan): never on the bot's own turn.
            entry(FIRES_OF_DOOMSDAY, Cover.FIRES),

            // YGO-181, the tier 3 review (Theo, 2026-12-14, all as recommended). 1. Fine whenever offered.
            entry(48712195, Cover.WHENEVER),   // Card Trader
            entry(35762283, Cover.WHENEVER),   // Heart of the Underdog
            entry(68304813, Cover.WHENEVER),   // Precious Cards from Beyond
            entry(36562627, Cover.WHENEVER),   // Second Coin Toss
            entry(68073522, Cover.WHENEVER),   // Soul Absorption
            entry(65830223, Cover.WHENEVER),   // Coffin Seller
            entry(85562745, Cover.WHENEVER),   // Dark Room of Nightmare
            entry(54178050, Cover.WHENEVER),   // Dragon's Rage
            entry(16762927, Cover.WHENEVER),   // Gravekeeper's Servant
            entry(1248895, Cover.WHENEVER),    // Chain Destruction (offered on summons; the fallback answers only theirs)
            entry(58607704, Cover.WHENEVER),   // Fiend's Hand Mirror
            entry(78783370, Cover.WHENEVER),   // Barrel Behind the Door (offered only against damage)
            entry(86871614, Cover.WHENEVER),   // Cloning (a free copy of their summon)
            entry(67169062, Cover.WHENEVER),   // Pot of Avarice
            entry(5556668, Cover.WHENEVER),    // Exchange (its picks like a search: take their best, give the least useful)
            // 2. Field Spells and supports.
            entry(CoverageTier3.A_LEGENDARY_OCEAN, Cover.SUPPORT), entry(CoverageTier3.NECROVALLEY, Cover.SUPPORT),
            entry(CoverageTier3.RAINBOW_RUINS, Cover.SUPPORT), entry(CoverageTier3.HARPIES_HUNTING_GROUND, Cover.SUPPORT),
            entry(CoverageTier3.PANDEMONIUM, Cover.SUPPORT), entry(CoverageTier3.ANCIENT_GEAR_CASTLE, Cover.SUPPORT),
            entry(CoverageTier3.FRONTLINE_BASE, Cover.SUPPORT), entry(CoverageTier3.SIX_SAMURAI_UNITED, Cover.SUPPORT),
            // 3. Locks.
            entry(CoverageTier3.STUMBLING, Cover.LOCK), entry(CoverageTier3.VENGEFUL_BOG_SPIRIT, Cover.LOCK),
            entry(CoverageTier3.THE_DARK_DOOR, Cover.LOCK), entry(CoverageTier3.MACRO_COSMOS, Cover.LOCK),
            entry(CoverageTier3.DIMENSIONAL_FISSURE, Cover.LOCK), entry(CoverageTier3.MASK_OF_RESTRICT, Cover.LOCK),
            entry(CoverageTier3.ROYAL_COMMAND, Cover.LOCK), entry(CoverageTier3.CHAIN_BURST, Cover.LOCK),
            entry(CoverageTier3.CURSE_OF_DARKNESS, Cover.LOCK), entry(CoverageTier3.CHAIN_ENERGY, Cover.LOCK),
            entry(CoverageTier3.DARK_SNAKE_SYNDROME, Cover.LOCK), entry(CoverageTier3.FIELD_BARRIER, Cover.LOCK),
            // 4. Position and attack stoppers.
            entry(CoverageTier3.SWORDS_OF_CONCEALING_LIGHT, Cover.POSITION_STOP), entry(CoverageTier3.WINDSTORM_OF_ETAQUA, Cover.POSITION_STOP),
            entry(CoverageTier3.BLIZZARD_DRAGON, Cover.POSITION_STOP), entry(CoverageTier3.NIGHTMARE_WHEEL, Cover.POSITION_STOP),
            entry(CoverageTier3.THUNDER_OF_RULER, Cover.POSITION_STOP), entry(CoverageTier3.EARTHQUAKE, Cover.POSITION_STOP),
            entry(CoverageTier3.CURSE_OF_ANUBIS, Cover.POSITION_STOP), entry(CoverageTier3.FINAL_ATTACK_ORDERS, Cover.POSITION_STOP),
            // 5. Battle responses (Rope of Life keeps its own rule, YGO-162).
            entry(CoverageTier3.CALL_OF_THE_EARTHBOUND, Cover.BATTLE), entry(CoverageTier3.DIMENSION_WALL, Cover.BATTLE),
            entry(CoverageTier3.MAGICAL_HATS, Cover.BATTLE), entry(CoverageTier3.A_HERO_EMERGES, Cover.BATTLE),
            entry(CoverageTier3.RAINBOW_LIFE, Cover.BATTLE), entry(CoverageTier3.METEORAIN, Cover.BATTLE),
            entry(CoverageTier3.DAMAGE_CONDENSER, Cover.BATTLE),
            // 6. Summon spells (the summon rule) and Trap monsters.
            entry(A_RIVAL_APPEARS, Cover.SUMMON_SPELL), entry(ANCIENT_RULES, Cover.SUMMON_SPELL),
            entry(FIENDS_SANCTUARY, Cover.SUMMON_SPELL), entry(STRAY_LAMBS, Cover.SUMMON_SPELL),
            entry(RETURN_FROM_DD, Cover.SUMMON_SPELL), entry(DARK_MAGIC_CURTAIN, Cover.SUMMON_SPELL),
            entry(TWO_MAN_CELL_BATTLE, Cover.SUMMON_SPELL), entry(KING_DRAGUN, Cover.SUMMON_SPELL),
            entry(REASONING, Cover.SUMMON_SPELL), entry(CRY_HAVOC, Cover.SUMMON_SPELL),
            entry(DOUBLE_SUMMON, Cover.SUMMON_SPELL), entry(COST_DOWN, Cover.SUMMON_SPELL),
            entry(DARK_FUSION, Cover.SUMMON_SPELL), entry(DRAGONS_MIRROR, Cover.SUMMON_SPELL),
            entry(FUSION_GATE, Cover.SUMMON_SPELL), entry(POWER_BOND, Cover.SUMMON_SPELL),
            entry(CONTRACT_WITH_THE_ABYSS, Cover.SUMMON_SPELL), entry(EARTH_CHANT, Cover.SUMMON_SPELL),
            entry(CoverageTier3.EMBODIMENT_OF_APOPHIS, Cover.TRAP_MONSTER), entry(CoverageTier3.STRONGHOLD, Cover.TRAP_MONSTER),
            entry(CoverageTier3.CYBER_SHADOW_GARDNA, Cover.TRAP_MONSTER),
            // 7. Effects with a sacrifice.
            entry(CoverageTier3.WICKED_ERASER, Cover.SACRIFICE), entry(CoverageTier3.ORDER_TO_CHARGE, Cover.SACRIFICE),
            entry(CoverageTier3.RAVIEL, Cover.SACRIFICE), entry(CoverageTier3.TEMPEST, Cover.SACRIFICE),
            entry(CoverageTier3.ALLURE_OF_DARKNESS, Cover.SACRIFICE), entry(CoverageTier3.COMMON_CHARITY, Cover.SACRIFICE),
            entry(CoverageTier3.FEATHER_OF_THE_PHOENIX, Cover.SACRIFICE), entry(CoverageTier3.MAGICAL_MALLET, Cover.SACRIFICE),
            entry(CoverageTier3.GEAR_GOLEM, Cover.SACRIFICE), entry(CoverageTier3.BLIND_DESTRUCTION, Cover.SACRIFICE),
            entry(CoverageTier3.BOTTOMLESS_SHIFTING_SAND, Cover.SACRIFICE), entry(CoverageTier3.DORA_OF_FATE, Cover.SACRIFICE),
            entry(CoverageTier3.DOUBLE_SPELL, Cover.SACRIFICE),
            // 8. Never, unless a deck plan uses them.
            entry(74701381, Cover.NEVER),   // DNA Surgery
            entry(56769674, Cover.NEVER),   // DNA Transplant
            entry(8323633, Cover.NEVER));   // Cloak and Dagger

    /**
     * Monsters whose effects only cost their controller (Theo, 2026-12-10, from the Skill Drain deck plan): negating
     * them helps whoever controls them, so Skill Drain counts them for that side instead of against it. Picked by hand
     * from the March 2008 pool: a tag shape alone also catches costs that pay for a strong effect (Chaos Sorcerer's
     * "can't attack"), and mixed cards (Spear Dragon's piercing, Goblin Black Ops' direct attack, the Archfiends' dice)
     * stay ordinary effect monsters.
     */
    static final int FUSILIER_DRAGON = 51632798;

    static final Set<Integer> DRAWBACK_MONSTERS = Set.of(
            78658564,   // Goblin Attack Force: to Defense Position after attacking
            85306040,   // Goblin Elite Attack Force: the same
            73698349,   // Giant Orc: the same
            84173492,   // Indomitable Fighter Lei Lei: the same
            77252217,   // Chainsaw Insect: the opponent draws after each battle
            54749427,   // Destiny HERO - Defender: the opponent draws every turn
            71107816,   // The Bistro Butcher: the opponent draws 2 on its battle damage
            77379481,   // Sasuke Samurai #3: the opponent draws up to 7 on its battle damage
            88472456,   // Zombyra the Dark: no direct attacks, -200 ATK per kill
            28601770,   // Mist Archfiend: destroyed at the End Phase (1000 damage) when summoned without Tributes
            21340051,   // Boar Soldier: destroyed when Normal Summoned, -1000 ATK
            12953226,   // Nuvia the Wicked: destroyed when Normal Summoned, -200 ATK per opponent's monster
            21417692,   // Dark Elf: 1000 LP to attack
            42035044,   // Panther Warrior: a Tribute to attack
            47754278,   // Infernal Dragon: destroyed at the End Phase after attacking
            32240937,   // Ultimate Obedient Fiend: attacks only with an otherwise empty field and hand
            9603356,    // Shadowknight Archfiend: 900 LP a turn, half battle damage
            102380,     // Lava Golem: 1000 damage a turn to its controller
            423705,     // Gearfried the Iron Knight: destroys its own equips
            FUSILIER_DRAGON);   // only while halved (summoned without Tributes), see drawback()


    /**
     * Whether a face-up monster's effects cost its controller ({@link #DRAWBACK_MONSTERS}). Fusilier Dragon only while
     * its ATK is below its printed ATK (summoned without Tributes): once negated, it keeps its full ATK for good.
     */
    boolean drawback(Card monster) {
        if (!DRAWBACK_MONSTERS.contains(monster.code())) return false;
        if (monster.code() != FUSILIER_DRAGON) return true;
        return cards.card(monster.code()).map(d -> monster.attack() < d.attack()).orElse(false);
    }

    /**
     * Skill Drain's worth in cards: each face-up Effect Monster counts +1 for the side its effects help and -1 for the
     * side they cost ({@link #drawback}), so negating the bot's Goblin Attack Force is a gain like negating their Jinzo.
     */
    int skillDrainNet(Board board) {
        int net = 0;
        for (Card c : board.opponent().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_EFFECT) != 0).toList())
            net += drawback(c) ? -1 : 1;
        for (Card c : board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_EFFECT) != 0).toList())
            net += drawback(c) ? 1 : -1;
        return net;
    }

    /**
     * A monster a summon card brings from the Main Deck, which the bot can't see (Monster Gate's excavation; Last Will's
     * pick, limited to 1500 ATK): about a Level 4's ATK.
     */
    static final int UNSEEN_DECK_MONSTER = 1500;

    // ---- the bot's own deck (YGO-185): its decklist, less what it can see, never the order

    /** The monsters its Main Deck still holds, a copy each time, as card data; empty when it doesn't know its decklist. */
    List<com.ygoleague.duel.engine.DuelEngine.CardData> deckMonsters(Board board) {
        List<com.ygoleague.duel.engine.DuelEngine.CardData> out = new ArrayList<>();
        values.memory().deckLeft(board).forEach((code, n) -> cards.card(code).filter(d -> (d.type() & TYPE_MONSTER) != 0)
                .ifPresent(d -> { for (int i = 0; i < n; i++) out.add(d); }));
        return out;
    }

    /**
     * The ATK of the best monster a card can bring from the deck ({@code fits}): from the deck's contents when the bot
     * knows its decklist (-1 when none fits), else {@link #UNSEEN_DECK_MONSTER}.
     */
    int bestInDeck(Board board, java.util.function.Predicate<com.ygoleague.duel.engine.DuelEngine.CardData> fits) {
        if (!values.memory().knowsDeck()) return UNSEEN_DECK_MONSTER;
        return deckMonsters(board).stream().filter(fits).mapToInt(com.ygoleague.duel.engine.DuelEngine.CardData::attack).max().orElse(-1);
    }

    /**
     * The ATK a card that turns over the deck until a monster (Monster Gate, Reasoning) brings on average: the mean of
     * the deck's monsters that {@code fits}, when the bot knows its decklist (-1 when none), else
     * {@link #UNSEEN_DECK_MONSTER}.
     */
    int averageInDeck(Board board, java.util.function.Predicate<com.ygoleague.duel.engine.DuelEngine.CardData> fits) {
        if (!values.memory().knowsDeck()) return UNSEEN_DECK_MONSTER;
        return (int) deckMonsters(board).stream().filter(fits).mapToInt(com.ygoleague.duel.engine.DuelEngine.CardData::attack).average().orElse(-1);
    }

    /** Whether the bot knows its decklist and {@code code} is still in its deck. */
    boolean inDeck(Board board, int code) {
        return values.memory().deckLeft(board).containsKey(code);
    }

    /** Whether the bot knows its decklist. */
    boolean knowsDeck() {
        return values.memory().knowsDeck();
    }

    private static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_FUSION = 0x40, TYPE_RITUAL = 0x80, TYPE_UNION = 0x400;
    private static final long RACE_MACHINE = 0x20, RACE_FIEND = 0x8, RACE_DRAGON = 0x2000;
    private static final int ATTRIBUTE_DARK = 0x20, ATTRIBUTE_EARTH = 0x1;

    private final CardRules rules;
    private final Values values;
    private final Cards cards;
    final CoverageTier3 tier3;
    final CoverageTier2 tier2;
    final CoverageTier1 tier1;
    /** YGO-217: the cards the card-power run found played at a loss. */
    final CardPowerRules cardPower;
    private final TagRules tagRules;

    CoverageRules(CardRules rules, Cards cards) {
        this.rules = rules;
        this.values = rules.values();
        this.cards = cards;
        this.tier3 = new CoverageTier3(rules);
        this.tier2 = new CoverageTier2(rules, this);
        this.tier1 = new CoverageTier1(rules, this);
        this.cardPower = new CardPowerRules(rules);
        this.tagRules = new TagRules(rules);
    }

    Cards cards() {
        return cards;
    }

    /**
     * How a card is covered, or null: one of Theo's table, or a monster that turns itself face-down and has a flip
     * effect to use next turn (group 6). One that turns face-down for another reason (Mid Shield Gardna) isn't covered.
     */
    Cover cover(int code) {
        Cover c = TABLE.get(code);
        if (c != null) return c;
        c = CoverageTier2.TABLE.get(code);   // YGO-182
        if (c != null) return c;
        c = CoverageTier1.TABLE.get(code);   // YGO-185
        if (c != null) return c;
        c = CardPowerRules.TABLE.get(code);   // YGO-217
        if (c != null) return c;
        boolean flips = values.tags().effects(code).stream().anyMatch(e -> e.when().equals("flip") || e.when().startsWith("trigger:flip"));
        if (rules.turnsFaceDown(code) && flips) return Cover.FACE_DOWN;
        return tagRules.cover(code);   // YGO-277
    }

    // ---- what the bot remembers between the verdict and the prompts that follow

    /** The LP Wall of Revealing Light pays (its number prompt), once the bot has chosen to activate it. */
    int wallPay;
    /** The Tributes Mausoleum of the Emperor pays for (1 or 2: its choice prompt), once the bot has chosen to use it. */
    int mausoleumTributes;
    /** The Tributes for the monster Ultimate Offering's effect summons, when they set its ATK (the Garzetts, YGO-162). */
    List<CardRef> offeringTributes = List.of();
    private int plannedWallPay, plannedMausoleum;
    private List<CardRef> plannedOfferingTributes = List.of();

    /** The bot activates the card it just judged: keep what its prompts will ask. */
    void commit(Activatable a, Board board) {
        int code = a.card().code();
        if (code == WALL_OF_REVEALING_LIGHT) wallPay = plannedWallPay;
        if (code == MAUSOLEUM && isEffect(a, board)) {
            mausoleumTributes = plannedMausoleum;
            rules.normalSummonUsed = true;   // its summon is the turn's Normal Summon
        }
        if (code == ULTIMATE_OFFERING && isEffect(a, board)) offeringTributes = plannedOfferingTributes;
        tier3.commit();
        tier2.commit(tier3);
        tier1.commit(tier3);
        cardPower.commit(tier3);
    }

    // ---- verdicts

    /**
     * Whether to use a covered card now: in the bot's Main Phase ({@code response} false) or as a chain response.
     * Never called for {@link Cover#WHENEVER}, which keeps the generic play.
     */
    CardRules.Verdict verdict(Activatable a, Board board, boolean response) {
        Cover cover = cover(a.card().code());
        if (cover == null) return CardRules.Verdict.no("not covered");
        if (cover != Cover.WHENEVER && CoverageTier2.TABLE.containsKey(a.card().code())) return tier2.verdict(a, board, response);
        if (cover != Cover.WHENEVER && CoverageTier1.TABLE.containsKey(a.card().code())) return tier1.verdict(a, board, response);
        if (CardPowerRules.TABLE.containsKey(a.card().code())) return cardPower.verdict(a, board, response);
        return switch (cover) {
            case WHENEVER -> new CardRules.Verdict(1, null, "fine whenever offered");
            case LOCK -> lock(a, board);
            case ATTACKER -> response ? atTheAttacker(board) : CardRules.Verdict.no("on the opponent's attacks");
            case BLOCKER -> response ? blocker(board) : CardRules.Verdict.no("on the opponent's attacks");
            case SCAPEGOAT -> response ? scapegoat(board) : CardRules.Verdict.no("on the opponent's turn");
            case END_PHASE -> response && theirEnd(board) ? new CardRules.Verdict(1, null, "their End Phase")
                    : CardRules.Verdict.no("at their End Phase");
            case SUMMON_RESPONSE -> response ? adhesion(board) : CardRules.Verdict.no("on the opponent's summons");
            case SUMMON_SPELL -> a.card().code() == TWO_MAN_CELL_BATTLE && isEffect(a, board)
                    ? (board.myTurn() ? new CardRules.Verdict(1, null, "a Normal Monster at the End Phase") : CardRules.Verdict.no("the bot's End Phase"))
                    : response ? CardRules.Verdict.no("in the bot's Main Phase") : summonSpell(a, board);
            case DECK_HAND -> response ? CardRules.Verdict.no("in the bot's Main Phase") : deckHand(a, board);
            case HAND_DESTRUCTION -> response && !theirEnd(board) ? CardRules.Verdict.no("at their End Phase, or in the bot's turn")
                    : handDestruction(a, board);
            case FIRES -> fires(board);
            case FACE_DOWN -> faceDown(a, board, response);
            case SUPPORT -> a.card().code() == CoverageTier3.FRONTLINE_BASE && isEffect(a, board) ? summonSpell(a, board)
                    : tier3.support(a, board, isEffect(a, board));
            case POSITION_STOP -> tier3.position(a, board, response);
            case BATTLE -> tier3.battle(a, board, response);
            case TRAP_MONSTER -> tier3.trapMonster(a, board);
            case SACRIFICE -> tier3.sacrifice(a, board, response);
            case NEVER -> CardRules.Verdict.no("never, unless a deck plan uses it");
            case FIELD_SPELL, BOOST, NARROW, BLUFF, NOT_OFFERED -> CardRules.Verdict.no("a tier 1 or 2 card outside its table");
            case OWN_MONSTER, EMPTY_HAND -> CardRules.Verdict.no("a card-power card outside its table");
            case PROTECT, NEGATE_MONSTER, EXTRA_ATTACK, SPELL_TRAP_LOCK -> tagRules.verdict(cover, a, board, response);
        };
    }

    /**
     * Group 6 (Golem Sentry): back face-down before the turn ends, for next turn's flip. In Main Phase 2 after
     * attacking, or already in Main Phase 1 when it's in Defense Position and won't attack: a bot with no attackers ends
     * its turn from Main Phase 1 and never reached Main Phase 2, so Golem Sentry stayed face-up (YGO-167's branch-point
     * test, search right 10 to 2; Theo: such monsters end their turns face-down).
     */
    private CardRules.Verdict faceDown(Activatable a, Board board, boolean response) {
        if (response || !board.myTurn()) return CardRules.Verdict.no("in the bot's Main Phase");
        Card self = board.find(a.card());
        boolean defending = self != null && self.faceUp() && !self.inAttack();
        if (board.phase() == MAIN2 || board.phase() == MAIN1 && defending)
            return new CardRules.Verdict(1, null, "face-down for next turn's flip");
        return CardRules.Verdict.no("in Main Phase 2, after attacking");
    }

    // ---- 2. locks

    /**
     * A lock (group 2), played only when it costs the opponent more than the bot. Attack locks by the attacks they stop
     * on each side ({@link CardRules#lockWorth}, rule 13's test); Skill Drain by the face-up Effect Monsters on each
     * side; Royal Decree by the opponent's Set cards against the Traps the bot relies on; Cold Wave by the Set cards and
     * Spells/Traps each side can no longer use. LP costs are paid only out of lethal range (rule 13's limit).
     */
    private CardRules.Verdict lock(Activatable a, Board board) {
        int code = a.card().code();
        Card self = board.find(a.card());
        return switch (code) {
            case SKILL_DRAIN -> {
                int net = skillDrainNet(board);
                if (net <= 0) yield CardRules.Verdict.no("negates " + net + " net (drawback monsters count for their side)");
                if (board.myLp() <= 1000 || !rules.lpSafe(1000, List.of(), 0, board)) yield CardRules.Verdict.no("1000 LP into lethal range");
                yield new CardRules.Verdict(net * Values.CARD, null, "negates " + net + " net");
            }
            case ROYAL_DECREE -> {
                long theirs = setCards(board.opponent()) + board.opponent().fieldSpells().filter(c -> c.faceUp() && c.isTrap()).count();
                long mine = board.me().fieldSpells().filter(c -> c.isTrap() && (self == null || !CardRules.same(c, self))).count();
                yield theirs > mine ? new CardRules.Verdict((int) (theirs - mine) * Values.CARD, null, theirs + " Set cards against " + mine + " Traps")
                        : CardRules.Verdict.no(theirs + " of theirs against " + mine + " Traps of the bot's");
            }
            case COLD_WAVE -> {
                long theirs = setCards(board.opponent());
                long mine = setCards(board.me()) + board.me().hand().stream()
                        .filter(c -> (c.isSpell() || c.isTrap()) && !(c.location() == a.card().location() && c.sequence() == a.card().sequence())).count();
                yield theirs > mine ? new CardRules.Verdict((int) (theirs - mine) * Values.CARD, null, theirs + " Set cards against " + mine)
                        : CardRules.Verdict.no(theirs + " of theirs against " + mine + " of the bot's");
            }
            case WALL_OF_REVEALING_LIGHT -> wall(board);
            default -> {
                CardRules.Verdict tier = tier3.lock(a, board);   // YGO-181
                if (tier != null) yield tier;
                Optional<CardTags.Effect> lock = attackLock(code);
                if (lock.isEmpty()) yield CardRules.Verdict.no("untagged lock");
                int worth = rules.lockWorth(lock.get(), board);
                yield worth > 0 ? new CardRules.Verdict(worth, null, "stops more of their attacks than the bot's")
                        : CardRules.Verdict.no("stops " + worth + " net");
            }
        };
    }

    private Optional<CardTags.Effect> attackLock(int code) {
        return values.tags().effects(code).stream().filter(e -> e.does("cannot-attack") && "continuous".equals(e.when())).findFirst();
    }

    /** Face-down cards in the Spell & Trap Zones (not the Field Zone). */
    private static long setCards(Side side) {
        return side.spells().stream().limit(5).filter(c -> c != null && !c.faceUp()).count();
    }

    /**
     * The free Main Monster Zones of {@code side}: never below 0, since a monster in an Extra Monster Zone counts on the
     * field but takes none of the five (the bench found a 6th monster making Mustering of the Dark Scorpions' count -1).
     */
    static int freeZones(Board.Side side) {
        int free = 0;
        for (int i = 0; i < 5 && i < side.monsters().size(); i++) if (side.monsters().get(i) == null) free++;
        return free;
    }

    /**
     * Wall of Revealing Light (one-sided): the LP paid in thousands sets which of the opponent's monsters can't attack.
     * The smallest payment that stops the most, among those the bot can pay out of lethal range of the monsters that
     * can still attack.
     */
    private CardRules.Verdict wall(Board board) {
        plannedWallPay = 0;
        Optional<CardTags.Effect> lock = attackLock(WALL_OF_REVEALING_LIGHT);
        if (lock.isEmpty()) return CardRules.Verdict.no("untagged");
        int bestPay = 0, best = 0;
        for (int pay = 1000; pay < board.myLp(); pay += 1000) {
            final int x = pay;
            List<Card> stopped = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.attack() <= x).toList();
            if (!rules.lpSafe(pay, stopped, 0, board)) continue;
            int worth = rules.lockWorth(lock.get(), c -> c.faceUp() && c.attack() <= x, board);
            if (worth > best) {
                best = worth;
                bestPay = pay;
            }
        }
        if (bestPay == 0) return CardRules.Verdict.no("stops nothing the bot can pay for");
        plannedWallPay = bestPay;
        return new CardRules.Verdict(best, null, "pays " + bestPay + " to stop " + best);
    }

    // ---- 3. responses

    private static boolean theirEnd(Board board) {
        return !board.myTurn() && board.phase() == END;
    }

    /** The opponent's attack just declared: {attacker, target (null: direct)}, or null. */
    static Card[] theirAttack(Board board) {
        Card[] battle = CardRules.lastAttack(board);
        return battle != null && battle[0].controller() != board.seat() && !board.myTurn() ? battle : null;
    }

    /**
     * Spellbinding Circle and Shadow Spell: on an attack that costs the bot, at the attacker, which then never attacks
     * again; single-target, so a harmless attack is let through while a bigger attacker waits (rule 14's bait).
     */
    private CardRules.Verdict atTheAttacker(Board board) {
        Card[] battle = theirAttack(board);
        if (battle == null) return CardRules.Verdict.no("not on an attack");
        int cost = rules.attackCost(battle[0], battle[1], board);
        if (cost <= 0) return CardRules.Verdict.no("the attack costs nothing");
        if (rules.waitForBiggerAttacker(battle[0], battle[1], board)) return CardRules.Verdict.no("waits for the bigger attacker");
        int gain = Math.min(Values.LETHAL, values.worth(battle[0], board) + cost) - Values.CARD;
        return new CardRules.Verdict(gain, battle[0].ref(), "locks the attacker");
    }

    /**
     * Zoma the Spirit and Metal Reflect Slime: Trap monsters as blockers on a direct attack (the attack is replayed
     * against them). An attack on a monster may simply be redirected, so only direct attacks.
     */
    private CardRules.Verdict blocker(Board board) {
        Card[] battle = theirAttack(board);
        if (battle == null || battle[1] != null) return CardRules.Verdict.no("not on a direct attack");
        if (board.me().fieldMonsters().count() >= 5) return CardRules.Verdict.no("no free Monster Zone");
        int cost = rules.attackCost(battle[0], null, board);
        return cost > 0 ? new CardRules.Verdict(cost, null, "blocks the direct attack") : CardRules.Verdict.no("a harmless attack");
    }

    /**
     * Fires of Doomsday (Theo, YGO-157): never on the bot's own turn, where it would stop the turn's Normal Summon. On the
     * opponent's turn, to block an attack that costs the bot {@link #FIRES_BLOCK} or more (the attack is replayed into
     * the Tokens; an attack Trap the rules choose is played before this), or at their End Phase when the Tokens are
     * wanted: the bot's field is empty (blockers), or it holds a DARK Level 5 or higher (not a Garzett, who'd be 0 ATK
     * off a Token) that its field can't Tribute for yet. Never while Vanity's Fiend is face-up.
     */
    private CardRules.Verdict fires(Board board) {
        if (board.myTurn()) return CardRules.Verdict.no("never on the bot's own turn (it stops the Normal Summon)");
        boolean vanity = java.util.stream.Stream.concat(board.me().fieldMonsters(), board.opponent().fieldMonsters())
                .anyMatch(c -> c.faceUp() && c.code() == VANITYS_FIEND);
        if (vanity) return CardRules.Verdict.no("Vanity's Fiend stops the Tokens");
        long mine = board.me().fieldMonsters().count();
        if (mine > 3) return CardRules.Verdict.no("needs 2 free Monster Zones");
        Card[] battle = theirAttack(board);
        if (battle != null) {
            int cost = rules.attackCost(battle[0], battle[1], board);
            return cost >= FIRES_BLOCK ? new CardRules.Verdict(cost - Values.CARD, null, "blocks the attack")
                    : CardRules.Verdict.no("the attack costs " + cost);
        }
        if (!theirEnd(board)) return CardRules.Verdict.no("on an attack, or at their End Phase");
        if (mine == 0) return new CardRules.Verdict(1, null, "Tokens to block with next turn");
        boolean wantsTributes = board.me().hand().stream().anyMatch(c -> c.isMonster() && !CardRules.atkFromTributes(c.code())
                && (c.attribute() & ATTRIBUTE_DARK) != 0 && c.level() >= 5 && mine < (c.level() >= 7 ? 2 : 1));
        return wantsTributes ? new CardRules.Verdict(1, null, "Tokens to Tribute next turn")
                : CardRules.Verdict.no("no use for the Tokens next turn");
    }

    /** Scapegoat: on a direct attack it stops, or at the opponent's End Phase (four Tokens for the bot's turn). */
    private CardRules.Verdict scapegoat(Board board) {
        if (theirEnd(board)) return new CardRules.Verdict(1, null, "Tokens at their End Phase");
        return blocker(board);
    }

    /**
     * Adhesion Trap Hole (retagged, YGO-145): on the opponent's summon, when the monster passes rule 15's threat test
     * and halving its ATK takes it under.
     */
    private CardRules.Verdict adhesion(Board board) {
        Card summoned = CardRules.lastSummon(board);
        if (summoned == null || !summoned.faceUp()) return CardRules.Verdict.no("no summon of theirs");
        if (!rules.threatens(summoned, board)) return CardRules.Verdict.no("not a threat");
        Card halved = withAttack(summoned, summoned.attack() / 2);
        if (rules.threatens(halved, board)) return CardRules.Verdict.no("still a threat at half ATK");
        int gain = Math.max(1, values.worth(summoned, board) - values.worth(halved, board));
        return new CardRules.Verdict(gain, summoned.ref(), "halves a threat");
    }

    private static Card withAttack(Card c, int attack) {
        return new Card(c.code(), c.controller(), c.location(), c.sequence(), c.position(), c.known(), c.type(), c.level(),
                c.attribute(), c.race(), attack, c.defense(), c.counters(), c.equippedTo(), c.targets(), c.turnCounter());
    }

    // ---- 4. special-summon spells

    /** One monster a summon card could bring: what the bot picks for it (or null), its ATK, and what it costs. */
    private record Option(CardRef pick, int attack, int cost, int lp, boolean attacks, boolean stays, int mausoleum,
                          List<CardRef> tributes) {
        Option(CardRef pick, int attack, int cost, int lp, boolean attacks, boolean stays, int mausoleum) {
            this(pick, attack, cost, lp, attacks, stays, mausoleum, List.of());
        }
    }

    /**
     * Special-summon spells (group 4), judged by the summon rule (rule 19): the best monster the card brings, used only
     * when it wins a battle this turn or holds the field (beats the opponent's strongest and the next-turn baseline);
     * the card and any Tribute are its cost. LP are paid only while the bot stays out of lethal range (rule 13's limit,
     * as for Lily), never weighed against the monster. The bot's pick in the prompts that follow (the Fusion Monster,
     * the Ritual Monster, the Tribute) is the verdict's target.
     */
    private CardRules.Verdict summonSpell(Activatable a, Board board) {
        plannedMausoleum = 0;
        plannedOfferingTributes = List.of();
        if (!board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2) return CardRules.Verdict.no("in the bot's Main Phase");
        int code = a.card().code();
        Card source = board.find(a.card());
        boolean spends = !isEffect(a, board) && a.card().location() != LOCATION_MZONE;
        if (code == DIMENSION_FUSION) return dimensionFusion(spends, board);
        CardRules.Verdict special = tier3Summon(a, code, spends, board);   // YGO-181
        if (special != null) return special;
        int free = CoverageRules.freeZones(board.me());
        List<Option> options = options(code, source, board);
        CardRules.Verdict best = CardRules.Verdict.no("brings nothing that wins a battle or holds the field");
        Option chosen = null;
        for (Option o : options) {
            boolean tributes = o.cost() > 0 && o.pick() != null && o.pick().location() == LOCATION_MZONE;
            if (free <= 0 && !tributes) continue;
            if (o.lp() > 0 && (board.myLp() <= o.lp() || !rules.lpSafe(o.lp(), List.of(), o.stays() ? 1 : 0, board))) continue;
            int worth = worth(o.attack(), o.attacks(), o.stays(), board);
            if (worth <= 0) continue;
            int gain = worth - o.cost() - (spends ? Values.CARD : 0);
            if (gain > best.gain()) {
                best = new CardRules.Verdict(gain, o.pick(), "brings " + o.attack() + " ATK (worth " + worth + ", costs " + o.cost() + ")");
                chosen = o;
            }
        }
        // The pick is made by the card's own effect, not its activation from the hand or a Set (Mausoleum, Ultimate
        // Offering): no target to aim at yet.
        if (chosen != null && !isEffect(a, board) && (code == MAUSOLEUM || code == ULTIMATE_OFFERING))
            best = new CardRules.Verdict(best.gain(), null, best.why());
        if (chosen != null) {
            plannedMausoleum = chosen.mausoleum();
            plannedOfferingTributes = chosen.tributes();
        }
        return best;
    }

    /** A face-up card's own effect (Mausoleum's summon, Ultimate Offering's), not its activation; or a monster's. */
    private static boolean isEffect(Activatable a, Board board) {
        Card c = board.find(a.card());
        return c != null && c.faceUp() && (a.card().location() == LOCATION_SZONE || a.card().location() == LOCATION_MZONE);
    }

    /**
     * What a monster brought now is worth (rule 19): the battles it wins this turn (Main Phase 1) plus its body while
     * it stays, or its body alone when it holds the field; 0 when it does neither.
     */
    int summonWorth(int attack, boolean attacks, boolean stays, Board board) {
        return worth(attack, attacks, stays, board);
    }

    private int worth(int attack, boolean attacks, boolean stays, Board board) {
        boolean main1 = board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
        int battle = attacks && main1 ? rules.battleGainWith(List.of(attack), List.of(), board) - rules.battleGainWith(List.of(), List.of(), board) : 0;
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        boolean holds = stays && attack > theirBest && attack >= values.tags().nextTurnBaseline();
        int body = stays ? Math.max(Values.CARD, attack) : 0;
        if (battle > 0) return body + battle;
        return holds ? body : 0;
    }

    private List<Option> options(int code, Card source, Board board) {
        List<Option> out = new ArrayList<>();
        List<Card> extra = board.me().extra().stream().filter(c -> (c.type() & TYPE_FUSION) != 0).toList();
        switch (code) {
            case CYBER_STEIN -> extra.forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 5000, true, true, 0)));
            // Back to the Extra Deck at the End Phase: only its battles count.
            case MAGICAL_SCIENTIST -> extra.stream().filter(c -> c.level() <= 6)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 1000, true, false, 0)));
            case INSTANT_FUSION -> extra.stream().filter(c -> c.level() <= 5)   // it can't attack
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 1000, false, true, 0)));
            case METAMORPHOSIS -> {
                // The Tribute is the pick; the Fusion Monster of its Level follows (the most valuable, as any pick).
                for (Card m : board.me().fieldMonsters().filter(Card::faceUp).toList()) {
                    int best = extra.stream().filter(c -> c.level() == m.level()).mapToInt(Card::attack).max().orElse(-1);
                    if (best >= 0) out.add(new Option(m.ref(), best, Math.max(1, rules.tributeValue(m)), 0, true, true, 0));
                }
            }
            // YGO-185: the monster it turns over is one of the deck's (the average, the order unknown).
            case MONSTER_GATE -> {
                int expected = averageInDeck(board, d -> d.level() <= 4 && (d.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0);
                if (expected >= 0) board.me().fieldMonsters().min(Comparator.comparingInt(rules::tributeValue))
                        .ifPresent(m -> out.add(new Option(m.ref(), expected, Math.max(1, rules.tributeValue(m)), 0, true, true, 0)));
            }
            case LAST_WILL -> {
                int best = bestInDeck(board, d -> d.attack() <= 1500);
                if (best >= 0) out.add(new Option(null, best, 0, 0, true, true, 0));
            }
            case ADVANCED_RITUAL_ART -> board.me().hand().stream().filter(c -> c.isMonster() && (c.type() & TYPE_RITUAL) != 0)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 0, true, true, 0)));
            case OVERLOAD_FUSION -> extra.stream().filter(c -> (c.race() & RACE_MACHINE) != 0 && (c.attribute() & ATTRIBUTE_DARK) != 0)
                    .forEach(c -> out.add(overload(c, board)));
            case MAUSOLEUM -> {
                if (rules.normalSummonUsed) break;
                for (Card c : board.me().hand()) {
                    if (!c.isMonster() || c.level() < 5) continue;
                    int n = c.level() >= 7 ? 2 : 1;
                    out.add(new Option(c.ref(), c.attack(), 0, 1000 * n, true, true, n));
                }
            }
            case ULTIMATE_OFFERING -> {
                // An extra Normal Summon: after the turn's own one.
                if (!rules.normalSummonUsed) break;
                List<Card> field = board.me().fieldMonsters().sorted(Comparator.comparingInt(rules::tributeValue)).toList();
                for (Card c : board.me().hand()) {
                    if (!c.isMonster()) continue;
                    if (CardRules.atkFromTributes(c.code())) {
                        // The Garzetts: their ATK comes from the Tributes (YGO-162: a Set Giant Orc makes Great Maju Garzett
                        // 4400; judged at his printed 0, he was the hand's least valuable card and was Set).
                        for (CardRules.TributeLine t : rules.tributeLines(c.code(), board))
                            out.add(new Option(c.ref(), t.attack(), t.tributes().stream().mapToInt(rules::tributeValue).sum(), 500,
                                    true, true, 0, t.tributes().stream().map(Card::ref).toList()));
                        continue;
                    }
                    int n = c.level() >= 7 ? 2 : c.level() >= 5 ? 1 : 0;
                    if (field.size() < n) continue;
                    int tributes = field.subList(0, n).stream().mapToInt(rules::tributeValue).sum();
                    out.add(new Option(c.ref(), c.attack(), tributes, 500, true, true, 0));
                }
            }
            // YGO-181, the tier 3 review's summon spells (group 6).
            case A_RIVAL_APPEARS -> {
                Set<Integer> levels = new java.util.HashSet<>(board.opponent().fieldMonsters().filter(Card::faceUp).map(Card::level).toList());
                hand(board).filter(c -> levels.contains(c.level())).forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 0, true, true, 0)));
            }
            case ANCIENT_RULES -> hand(board).filter(c -> c.level() >= 5 && (c.type() & TYPE_NORMAL) != 0 && (c.type() & TYPE_EFFECT) == 0)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 0, true, true, 0)));
            // It costs the turn's Normal Summon too, when the hand has one to make.
            case DARK_MAGIC_CURTAIN -> out.add(new Option(null, DARK_MAGICIAN_ATTACK, rules.summonableAttack > 0 ? Values.CARD : 0,
                    board.myLp() / 2, true, true, 0));
            case KING_DRAGUN -> hand(board).filter(c -> (c.race() & RACE_DRAGON) != 0)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 0, true, true, 0)));
            case CoverageTier3.FRONTLINE_BASE -> hand(board).filter(c -> c.level() <= 4 && (c.type() & TYPE_UNION) != 0)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 0, true, true, 0)));
            case REASONING -> {
                int expected = averageInDeck(board, d -> (d.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0);
                if (expected >= 0) out.add(new Option(null, expected, 0, 0, true, true, 0));
            }
            // An extra Normal Summon of a Normal Monster; its cost a monster of the Graveyard banished.
            case CRY_HAVOC -> hand(board).filter(c -> c.level() <= 4 && (c.type() & TYPE_NORMAL) != 0 && (c.type() & TYPE_EFFECT) == 0)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 0, 0, true, true, 0)));
            // Fusion spells: the materials (typically two cards) are the cost; the engine offers only what it can make.
            case DARK_FUSION -> extra.stream().filter(c -> (c.race() & RACE_FIEND) != 0)
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), 2 * Values.CARD, 0, true, true, 0)));
            case DRAGONS_MIRROR -> extra.stream().filter(c -> (c.race() & RACE_DRAGON) != 0)   // materials usually from the Graveyard
                    .forEach(c -> out.add(new Option(c.ref(), c.attack(), Values.CARD, 0, true, true, 0)));
            case FUSION_GATE -> extra.forEach(c -> out.add(new Option(c.ref(), c.attack(), 2 * Values.CARD, 0, true, true, 0)));
            // Power Bond doubles the ATK and costs the gain at the End Phase.
            case POWER_BOND -> extra.stream().filter(c -> (c.race() & RACE_MACHINE) != 0)
                    .forEach(c -> out.add(new Option(c.ref(), 2 * c.attack(), 2 * Values.CARD, c.attack(), true, true, 0)));
            // Ritual spells: the Tributes from hand or field, a card per 4 Levels or so.
            case CONTRACT_WITH_THE_ABYSS, EARTH_CHANT -> {
                int attribute = code == EARTH_CHANT ? ATTRIBUTE_EARTH : ATTRIBUTE_DARK;
                hand(board).filter(c -> (c.type() & TYPE_RITUAL) != 0 && (c.attribute() & attribute) != 0)
                        .forEach(c -> out.add(new Option(c.ref(), c.attack(), Values.CARD * ((c.level() + 3) / 4), 0, true, true, 0)));
            }
            default -> { }
        }
        return out;
    }

    private static java.util.stream.Stream<Card> hand(Board board) {
        return board.me().hand().stream().filter(Card::isMonster);
    }

    /**
     * The tier 3 summon cards that aren't one monster brought now (YGO-181), or null for those that are: placing a
     * Field Spell or a Continuous Spell whose summons come later, Tokens, Return from the Different Dimension's
     * banished monsters for this turn, and the cards that make a summon possible (Double Summon, Cost Down).
     */
    private CardRules.Verdict tier3Summon(Activatable a, int code, boolean spends, Board board) {
        boolean effect = isEffect(a, board);
        switch (code) {
            case FUSION_GATE -> {
                if (effect) return null;
                return CoverageTier3.ownFieldSpell(board) ? CardRules.Verdict.no("never over the bot's own Field Spell")
                        : new CardRules.Verdict(1, null, "placed whenever");
            }
            case TWO_MAN_CELL_BATTLE -> {
                boolean four = hand(board).anyMatch(c -> c.level() == 4 && (c.type() & TYPE_NORMAL) != 0 && (c.type() & TYPE_EFFECT) == 0);
                return four ? new CardRules.Verdict(1, null, "a Level 4 Normal Monster in hand") : CardRules.Verdict.no("no Level 4 Normal Monster in hand");
            }
            case CRY_HAVOC -> {
                if (effect) return null;
                boolean normal = hand(board).anyMatch(c -> (c.type() & TYPE_NORMAL) != 0 && (c.type() & TYPE_EFFECT) == 0);
                return normal ? new CardRules.Verdict(1, null, "a Normal Monster in hand") : CardRules.Verdict.no("no Normal Monster in hand");
            }
            case FIENDS_SANCTUARY, STRAY_LAMBS -> {
                if (freeZones(board.me()) < (code == STRAY_LAMBS ? 2 : 1)) return CardRules.Verdict.no("no free Monster Zone");
                boolean attacked = board.me().fieldMonsters().findAny().isEmpty()
                        && board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
                if (code == FIENDS_SANCTUARY) {
                    int line = rules.tributeLine(board);   // rule 9: valued with the Tribute Summon it enables
                    if (line > Values.CARD) return new CardRules.Verdict(line - Values.CARD, null, "a Token to Tribute now");
                    return attacked ? new CardRules.Verdict(1, null, "a blocker for an empty field") : CardRules.Verdict.no("no Tribute or block it enables");
                }
                // Stray Lambs takes the turn's summons (Sets stay): only when the hand has none worth making.
                if (rules.summonableAttack > 0) return CardRules.Verdict.no("the hand has a summon to make");
                long field = board.me().fieldMonsters().count();
                boolean fodder = hand(board).anyMatch(c -> c.level() >= 5 && (c.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0
                        && field < (c.level() >= 7 ? 2 : 1));
                return attacked || fodder ? new CardRules.Verdict(1, null, attacked ? "blockers for an empty field" : "Tributes for next turn")
                        : CardRules.Verdict.no("no blockers or Tributes wanted");
            }
            case RETURN_FROM_DD -> {
                if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return CardRules.Verdict.no("in the bot's Main Phase 1");
                int free = CoverageRules.freeZones(board.me());
                List<Integer> back = board.me().banished().stream().filter(Card::isMonster).map(Card::attack)
                        .sorted(Comparator.reverseOrder()).limit(Math.max(0, free)).toList();
                if (back.isEmpty()) return CardRules.Verdict.no("nothing banished to bring back");
                int half = board.myLp() / 2;
                if (!rules.lpSafe(half, List.of(), 0, board)) return CardRules.Verdict.no("half the LP into lethal range");
                int battle = rules.battleGainWith(back, List.of(), board) - rules.battleGainWith(List.of(), List.of(), board);
                if (battle >= board.opponentLp()) return new CardRules.Verdict(Values.LETHAL, null, "lethal this turn");
                int gain = battle - (spends ? Values.CARD : 0);
                return gain > 0 ? new CardRules.Verdict(gain, null, "their battles this turn win " + battle)
                        : CardRules.Verdict.no("their battles this turn win " + battle);
            }
            case DOUBLE_SUMMON -> {
                if (!rules.normalSummonUsed) return CardRules.Verdict.no("after the turn's Normal Summon");
                return summonFromHand(board, 0, Values.CARD, "a second Normal Summon");
            }
            case COST_DOWN -> {
                if (rules.normalSummonUsed) return CardRules.Verdict.no("before the turn's Normal Summon");
                if (board.me().hand().size() < 3) return CardRules.Verdict.no("nothing to discard and summon");
                return summonFromHand(board, 2, 2 * Values.CARD, "a monster 2 Levels lower");
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * The best Normal Summon from hand with each monster's Level lowered by {@code lower}: its worth (rule 19) less the
     * Tributes it then needs and {@code cost}. Only Level 5 or higher monsters when the Levels are lowered.
     */
    private CardRules.Verdict summonFromHand(Board board, int lower, int cost, String why) {
        List<Card> field = board.me().fieldMonsters().sorted(Comparator.comparingInt(rules::tributeValue)).toList();
        CardRules.Verdict best = CardRules.Verdict.no("no summon from hand that wins a battle or holds the field");
        for (Card c : hand(board).toList()) {
            if ((c.type() & (TYPE_FUSION | TYPE_RITUAL)) != 0 || lower > 0 && c.level() < 5) continue;
            int level = c.level() - lower;
            int n = level >= 7 ? 2 : level >= 5 ? 1 : 0;
            if (field.size() < n || n == 0 && 5 - field.size() <= 0) continue;
            int tributes = field.subList(0, n).stream().mapToInt(rules::tributeValue).sum();
            int worth = worth(c.attack(), true, true, board);
            int gain = worth - tributes - cost;
            if (worth > 0 && gain > best.gain()) best = new CardRules.Verdict(gain, null, why + ": " + c.attack() + " ATK");
        }
        return best;
    }

    /**
     * Overload Fusion's Fusion Monster. Chimeratech Overdragon's ATK is 800 per Machine it's made of (all the bot's on
     * the field and in the Graveyard), and it sends the bot's other cards on the field to the Graveyard: their worth is
     * its cost.
     */
    private Option overload(Card c, Board board) {
        if (c.code() != CHIMERATECH_OVERDRAGON) return new Option(c.ref(), c.attack(), 0, 0, true, true, 0);
        long machines = java.util.stream.Stream.concat(board.me().fieldMonsters(), board.me().graveyard().stream())
                .filter(m -> m.isMonster() && (m.race() & RACE_MACHINE) != 0).count();
        int others = board.me().fieldMonsters().mapToInt(values::value).sum()
                + (int) board.me().fieldSpells().count() * Values.CARD - Values.CARD;   // not Overload Fusion itself
        return new Option(c.ref(), (int) machines * 800, Math.max(0, others), 0, true, true, 0);
    }

    /**
     * Dimension Fusion: both players Special Summon their banished monsters. Worth the bot's (while one of them wins a
     * battle or holds the field) minus the opponent's.
     */
    private CardRules.Verdict dimensionFusion(boolean spends, Board board) {
        int free = CoverageRules.freeZones(board.me());
        List<Card> mine = board.me().banished().stream().filter(Card::isMonster)
                .sorted(Comparator.comparingInt(Card::attack).reversed()).limit(Math.max(0, free)).toList();
        if (mine.stream().noneMatch(c -> worth(c.attack(), true, true, board) > 0))
            return CardRules.Verdict.no("brings nothing that wins a battle or holds the field");
        if (board.myLp() <= 2000 || !rules.lpSafe(2000, List.of(), mine.size(), board)) return CardRules.Verdict.no("2000 LP into lethal range");
        int theirFree = CoverageRules.freeZones(board.opponent());
        int theirs = board.opponent().banished().stream().filter(c -> c.known() && c.isMonster())
                .map(c -> Math.max(Values.CARD, c.attack())).sorted(Comparator.reverseOrder()).limit(Math.max(0, theirFree))
                .mapToInt(Integer::intValue).sum();
        int ours = mine.stream().mapToInt(c -> Math.max(Values.CARD, c.attack())).sum();
        int gain = ours - theirs - (spends ? Values.CARD : 0);
        return new CardRules.Verdict(gain, null, "brings " + ours + " against their " + theirs);
    }

    // ---- 5. deck and hand cards

    /** Cards each deck-and-hand card takes out of the deck. */
    private static int fromDeck(int code) {
        return code == 74191942 ? 5 : 1;   // Painful Choice picks 5
    }

    /**
     * Deck and hand cards (group 5): whenever offered, the deck pick made like a search (the most valuable, as any pick
     * from the bot's own deck), but never into an empty deck next turn (rule 8's hard rule).
     */
    private CardRules.Verdict deckHand(Activatable a, Board board) {
        if (board.me().deckCount() - fromDeck(a.card().code()) < 1) return CardRules.Verdict.no("would leave no card to draw next turn");
        return new CardRules.Verdict(1, null, "whenever offered");
    }

    /**
     * Hand Destruction: only when the bot's hand is the worse. The opponent's is hidden, so it's taken as average: the
     * bot's two least valuable cards (a monster its better stat, anything else a card) worth less than two cards.
     */
    private CardRules.Verdict handDestruction(Activatable a, Board board) {
        if (board.me().deckCount() - 2 < 1) return CardRules.Verdict.no("would leave no card to draw next turn");
        List<Integer> hand = board.me().hand().stream()
                .filter(c -> !(c.location() == a.card().location() && c.sequence() == a.card().sequence()))
                .map(c -> handValue(c, board)).sorted().toList();
        if (hand.size() < 2) return CardRules.Verdict.no("fewer than two cards to discard");
        int worst = hand.get(0) + hand.get(1);
        return worst < 2 * Values.CARD ? new CardRules.Verdict(2 * Values.CARD - worst, null, "discards " + worst)
                : CardRules.Verdict.no("the bot's hand is as good as theirs");
    }

    private int handValue(Card c, Board board) {
        if (!c.isMonster()) return Values.CARD;
        if (cards.card(c.code()).isEmpty()) return Math.max(c.attack(), c.defense());
        return rules.stats().better(c.code(), c.controller(), board);   // YGO-164: stats from effects
    }
}
