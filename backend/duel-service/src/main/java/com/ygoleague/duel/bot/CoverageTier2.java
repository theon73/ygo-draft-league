package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.CoverageRules.Cover;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;
import static java.util.Map.entry;

/**
 * The tier 2 review (YGO-182): Theo's decisions on the 216 tier 2 cards the coverage report left on the generic
 * fallback, in the eight groups of docs/bot-card-rules.md, "Coverage review: tier 2". Like {@link CoverageTier3}, only
 * cards no family rule judges come here, through {@link CoverageRules}. Theo asked that no card be left dead: the
 * narrow cards of group 8 each have their one good moment, and the cards with none are Set as bluffs.
 */
final class CoverageTier2 {

    static final int A_FEINT_PLAN = 68170903, ABSOLUTE_END = 27744077, ACIDIC_DOWNPOUR = 35956022, ALCHEMY_CYCLE = 65384019,
            ALL_OUT_ATTACKS = 30834988, ANCIENT_GEAR_DRILL = 67829249, ANCIENT_TELESCOPE = 17092736, ANTI_SPELL_FRAGRANCE = 58921041,
            APPROPRIATE = 48539234, AQUA_CHORUS = 95132338, ARMORED_GLASS = 36868108, ARRAY_OF_REVEALING_LIGHT = 69296555,
            ASSAULT_ON_GHQ = 62633180, ASTRAL_BARRIER = 37053871, AVALANCHING_AUSSA = 29139104, BACKFIRE = 82705573,
            BAD_REACTION_TO_SIMOCHI = 40633297, BANNER_OF_COURAGE = 10012614, BAZOO = 40133511, BECKONING_LIGHT = 16255442,
            BLAZING_HIITA = 92518817, BLESSINGS_OF_THE_NILE = 30653113, BLOCKMAN = 48115277, CALL_OF_THE_MUMMY = 4861205,
            CANYON = 28120197, CELESTIAL_TRANSFORMATION = 28890974, CENTRIFUGAL_FIELD = 1801154, CHAIN_MATERIAL = 39980304,
            CHAOSRIDER_GUSTAPH = 47829960, CHORUS_OF_SANCTUARY = 81380218, CHOSEN_ONE = 21888494, CLOCK_TOWER_PRISON = 75041269,
            CLOUDIAN_SQUALL = 90135989, COBRAMAN_SAKUZY = 75109441, COCOON_OF_EVOLUTION = 40240595, COLOSSEUM = 52518793,
            CONTINUOUS_DESTRUCTION_PUNCH = 68057622, CONVULSION_OF_NATURE = 62966332, COVERING_FIRE = 74458486,
            CRIMSON_SENTRY = 28358902, EMERALD_TORTOISE = 68215963, CU_CHULAINN = 10789972, CURSE_OF_FIEND = 12470447,
            CYBERNETIC_ZONE = 47295267, DD_BORDERLINE = 60912752, DD_TRAP_HOLE = 5606466, DDM = 82112775, DARK_CALLING = 12071500,
            DARK_CITY = 53527835, DARK_CRUSADER = 91596726, DARK_DEAL = 65824822, DARK_NEPHTHYS = 38107923, DELTA_ATTACKER = 39719977,
            DESERT_SUNLIGHT = 93747864, DICE_RE_ROLL = 83241722, DIFFERENT_DIMENSION_GATE = 56460688, DIFFUSION_WAVE_MOTION = 87880531,
            DIMENSION_EXPLOSION = 1896112, DIMENSIONAL_INVERSION = 98666339, DIMENSIONHOLE = 22959079, DOUBLE_ATTACK = 34187685,
            DUST_BARRIER = 31476755, ECTOPLASMER = 97342942, ELEMENTAL_ABSORBER = 94253609, DARK_NEOS = 28677304,
            ENERGY_ABSORBING_MONOLITH = 57006589, ESCAPE_FROM_THE_DARK_DIMENSION = 31550470, FAIRYS_HAND_MIRROR = 17653779,
            FATAL_ABACUS = 77910045, FINAL_COUNTDOWN = 95308449, FLASHBANG = 9267769, FLINT_LOCK = 83812099,
            FORCED_CEASEFIRE = 97806240, FORCED_REQUISITION = 74923978, FOREST = 87430998, FROZEN_SOUL = 57069605,
            FRUITS_OF_KOZAKYS_STUDIES = 49998907, GAIA_POWER = 56594520, GAIA_SOUL = 51355346, GEM_FLASH_ENERGY = 57753602,
            GENERATION_SHIFT = 34460239, GIFT_OF_THE_MARTYR = 98792570, GOBLIN_FAN = 4149689, GORGONS_EYE = 52648457,
            GRAVEROBBERS_RETRIBUTION = 33737664, GREAT_SPIRIT = 92736188, GROUND_COLLAPSE = 90502999, GUARD_PENALTY = 48653261,
            HIDDEN_SOLDIERS = 2047519, HIDDEN_SPELLBOOK = 21840375, IMPENETRABLE_FORMATION = 96631852, INFINITE_CARDS = 94163677,
            INFINITE_DISMISSAL = 54109233, INSECT_BARRIER = 23615409, INSPECTION = 16227556, INTERDIMENSIONAL_MATTER_TRANSPORTER = 36261276,
            JAM_BREEDING_MACHINE = 21770260, JURASSIC_WORLD = 10080320, KAISER_COLOSSEUM = 35059553, KISHIDO_SPIRIT = 60519422,
            LABYRINTH_OF_NIGHTMARE = 66526672, LADY_PANTHER = 38480590, LEKUNGA = 62543393, LEVEL_CONVERSION_LAB = 84397023,
            LEVEL_LIMIT_AREA_A = 54976796, LIGHT_OF_INTERVENTION = 62867251, LIGHT_IMPRISONING_MIRROR = 53341729,
            LIGHTEN_THE_LOAD = 37231841, LIGHTFORCE_SWORD = 49587034, LONEFIRE_BLOSSOM = 48686504, LUMINOUS_SPARK = 81777047,
            MAGIC_REFLECTOR = 61844784, MAGICAL_DIMENSION = 28553439, MAGICAL_THORN = 53119267, MASK_OF_DISPEL = 20765952,
            MASS_DRIVER = 34906152, MID_SHIELD_GARDNA = 75487237, MIND_HAXORZ = 75392615, MIND_WIPE = 52817046, MIRACLE_DIG = 6343408,
            MIRACLE_JURASSIC_EGG = 63259351, MOAI_INTERCEPTOR_CANNONS = 45159319, MOLTEN_DESTRUCTION = 19384334,
            MONSTER_RECOVERY = 93108433, MOUNTAIN = 50913601, MUKO = 80863132, MYSTIC_PLASMA_ZONE = 18161786, NEEDLE_WALL = 38299233,
            NO_ENTRY = 60306104, NON_FUSION_AREA = 27581098, NON_SPELLCASTING_AREA = 20065549, OFFERING_TO_THE_SNAKE_DEITY = 93217231,
            OMINOUS_FORTUNETELLING = 56995655, ORDER_TO_SMASH = 39019325, THUNDER_PEGASUS = 34961968, PHANTOM_OF_CHAOS = 30312361,
            PHYSICAL_DOUBLE = 63442604, POISON_FANGS = 76539047, POLE_POSITION = 73578229, POLYMERIZATION = 24094653,
            PROHIBITION = 43711255, RAGING_ERIA = 56524813, RARE_METALMORPH = 12503902, RELIEVE_MONSTER = 37507488, RELOAD = 22589918,
            RESCUE_CAT = 14878871, REVERSAL_QUIZ = 5990062, RING_OF_DEFENSE = 58641905, RISING_AIR_CURRENT = 45778932,
            RITUAL_FOREGONE = 65450690, RIVALRY_OF_WARLORDS = 90846359, ROBBIN_ZOMBIE = 83258273, ROYAL_WRIT_OF_TAXATION = 86742443,
            SAMSARA = 44182827, SEAL_OF_THE_ANCIENTS = 97809599, SECRET_PASS = 77876207, SENRI_EYE = 60391791, SERIAL_SPELL = 49398568,
            SHADOW_DELVER = 57827484, SHADOW_IMPRISONING_MIRROR = 99735427, SHARE_THE_PAIN = 56830749, SHATTERED_AXE = 12117532,
            SHIELD_AND_SWORD = 52097679, SHIFT = 59560625, SHIFTING_SHADOWS = 59237154, SIMULTANEOUS_LOSS = 92219931,
            SINISTER_SEEDS = 60406591, SKULL_INVITATION = 98139712, SKULL_LAIR = 6733059, SOGEN = 86318356, SOLEMN_WISHES = 35346968,
            SOUL_REVERSAL = 78864369, SOUL_ROPE = 37383714, SPELL_ABSORPTION = 51481927, SPELL_RECLAMATION = 76137276,
            SPELLBOOK_ORGANIZATION = 96677818, SPIRIT_BARRIER = 53239672, SPIRIT_RYU = 67957315, SPRING_OF_REBIRTH = 94425169,
            STAUNCH_DEFENDER = 92854392, STORMING_WYNN = 29013526, SUPER_POLYMERIZATION = 48130397, COELACANTH = 88307361,
            SYNTHETIC_SERAPHIM = 16946849, TAUNT = 90740329, THE_A_FORCES = 403847, VENUS = 64734921, CREATOR_INCARNATE = 97093037,
            DARK_HEX_SEALED = 52101615, DRAGONS_BEAD = 92408984, EARTH_HEX_SEALED = 88696724, EMPERORS_HOLIDAY = 68400115,
            FLUTE_OF_SUMMONING_DRAGON = 43973174, LIGHT_HEX_SEALED = 15717011, SANCTUARY_IN_THE_SKY = 56433456,
            SECRET_OF_THE_BANDIT = 99351431, THOUSAND_ENERGY = 5703682, TOLL = 82003859, TORNADO_WALL = 18605135,
            TOWER_OF_BABEL = 94256039, TRAP_RECLAMATION = 2122975, TRAP_OF_BOARD_ERASER = 3055837, TRIBUTE_DOLL = 2903036,
            TRIGGERED_SUMMON = 96148285, UMI = 22702055, UMIIRUKA = 82999629, UNLEASH_YOUR_POWER = 73567374,
            VEIL_OF_DARKNESS = 90434926, WANDERING_MUMMY = 42994702, WASTELAND = 23424603, WEAPON_CHANGE = 10035717,
            XING_ZHEN_HU = 76515293, YAMI = 59197169, YELLOW_LUSTER_SHIELD = 4542651, YU_JO_FRIENDSHIP = 81332143,
            ZERO_GRAVITY = 83133491;
    static final int LORD_OF_D = 17985575, THE_CREATOR = 61505339;

    static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_FUSION = 0x40, TYPE_RITUAL = 0x80, TYPE_FLIP = 0x200000,
            TYPE_EQUIP = CardRules.TYPE_EQUIP, TYPE_FIELD = CardRules.TYPE_FIELD, TYPE_TOKEN = 0x4000;
    static final long RACE_WARRIOR = 0x1, RACE_SPELLCASTER = 0x2, RACE_FAIRY = 0x4, RACE_FIEND = 0x8, RACE_ZOMBIE = 0x10,
            RACE_MACHINE = 0x20, RACE_AQUA = 0x40, RACE_PYRO = 0x80, RACE_ROCK = 0x100, RACE_WINGEDBEAST = 0x200,
            RACE_PLANT = 0x400, RACE_INSECT = 0x800, RACE_THUNDER = 0x1000, RACE_DRAGON = 0x2000, RACE_BEAST = 0x4000,
            RACE_BEASTWARRIOR = 0x8000, RACE_DINOSAUR = 0x10000, RACE_FISH = 0x20000, RACE_SEASERPENT = 0x40000,
            RACE_REPTILE = 0x80000;
    static final int EARTH = 0x1, WATER = 0x2, FIRE = 0x4, WIND = 0x8, LIGHT = 0x10, DARK = 0x20;

    /** Final Countdown's and Seal of the Ancients' LP, and the others' as their texts say. */
    static final int FINAL_COUNTDOWN_LP = 2000, SEAL_LP = 1000, HAXORZ_LP = 500, DARK_DEAL_LP = 1000, SOUL_ROPE_LP = 1000,
            DIFFUSION_LP = 1000, VENUS_LP = 500, ROYAL_WRIT_DAMAGE = 1000, MASS_DRIVER_DAMAGE = 400, TOLL_LP = 500;

    /** Theo's decisions (2026-12-14, all as recommended), by passcode. */
    static final Map<Integer, Cover> TABLE = Map.ofEntries(
            // 1. Fine whenever offered.
            entry(APPROPRIATE, Cover.WHENEVER), entry(BACKFIRE, Cover.WHENEVER), entry(BAD_REACTION_TO_SIMOCHI, Cover.WHENEVER),
            entry(BANNER_OF_COURAGE, Cover.WHENEVER), entry(BLESSINGS_OF_THE_NILE, Cover.WHENEVER), entry(GEM_FLASH_ENERGY, Cover.WHENEVER),
            entry(GRAVEROBBERS_RETRIBUTION, Cover.WHENEVER), entry(POISON_FANGS, Cover.WHENEVER), entry(MAGICAL_THORN, Cover.WHENEVER),
            entry(OMINOUS_FORTUNETELLING, Cover.WHENEVER), entry(SOLEMN_WISHES, Cover.WHENEVER), entry(SPELL_ABSORPTION, Cover.WHENEVER),
            entry(SPRING_OF_REBIRTH, Cover.WHENEVER), entry(VEIL_OF_DARKNESS, Cover.WHENEVER), entry(INFINITE_CARDS, Cover.WHENEVER),
            entry(DICE_RE_ROLL, Cover.WHENEVER), entry(CLOCK_TOWER_PRISON, Cover.WHENEVER), entry(CONTINUOUS_DESTRUCTION_PUNCH, Cover.WHENEVER),
            entry(KISHIDO_SPIRIT, Cover.WHENEVER), entry(SPIRIT_BARRIER, Cover.WHENEVER), entry(RING_OF_DEFENSE, Cover.WHENEVER),
            entry(ENERGY_ABSORBING_MONOLITH, Cover.WHENEVER), entry(TRAP_OF_BOARD_ERASER, Cover.WHENEVER), entry(ROBBIN_ZOMBIE, Cover.WHENEVER),
            entry(SYNTHETIC_SERAPHIM, Cover.WHENEVER), entry(DIMENSIONAL_INVERSION, Cover.WHENEVER), entry(SINISTER_SEEDS, Cover.WHENEVER),
            entry(INSECT_BARRIER, Cover.WHENEVER), entry(NEEDLE_WALL, Cover.WHENEVER), entry(SAMSARA, Cover.WHENEVER),
            entry(COCOON_OF_EVOLUTION, Cover.WHENEVER), entry(FLINT_LOCK, Cover.WHENEVER), entry(DARK_NEPHTHYS, Cover.WHENEVER),
            entry(THUNDER_PEGASUS, Cover.WHENEVER), entry(UNLEASH_YOUR_POWER, Cover.WHENEVER), entry(ANCIENT_GEAR_DRILL, Cover.WHENEVER),
            entry(CENTRIFUGAL_FIELD, Cover.WHENEVER), entry(AQUA_CHORUS, Cover.WHENEVER), entry(THE_A_FORCES, Cover.WHENEVER),
            entry(YELLOW_LUSTER_SHIELD, Cover.WHENEVER), entry(DUST_BARRIER, Cover.WHENEVER), entry(IMPENETRABLE_FORMATION, Cover.WHENEVER),
            entry(LIGHTFORCE_SWORD, Cover.WHENEVER), entry(MUKO, Cover.WHENEVER), entry(LEKUNGA, Cover.WHENEVER),
            entry(HIDDEN_SOLDIERS, Cover.WHENEVER), entry(FAIRYS_HAND_MIRROR, Cover.WHENEVER), entry(CLOUDIAN_SQUALL, Cover.WHENEVER),
            entry(TORNADO_WALL, Cover.WHENEVER), entry(FORCED_REQUISITION, Cover.WHENEVER),
            // 2. Field Spells: the stat ones when they help the bot's monsters more; never over the bot's own.
            entry(UMI, Cover.FIELD_SPELL), entry(YAMI, Cover.FIELD_SPELL), entry(FOREST, Cover.FIELD_SPELL),
            entry(MOUNTAIN, Cover.FIELD_SPELL), entry(SOGEN, Cover.FIELD_SPELL), entry(WASTELAND, Cover.FIELD_SPELL),
            entry(GAIA_POWER, Cover.FIELD_SPELL), entry(MOLTEN_DESTRUCTION, Cover.FIELD_SPELL), entry(MYSTIC_PLASMA_ZONE, Cover.FIELD_SPELL),
            entry(RISING_AIR_CURRENT, Cover.FIELD_SPELL), entry(UMIIRUKA, Cover.FIELD_SPELL), entry(LUMINOUS_SPARK, Cover.FIELD_SPELL),
            entry(ACIDIC_DOWNPOUR, Cover.FIELD_SPELL), entry(JURASSIC_WORLD, Cover.FIELD_SPELL), entry(CHORUS_OF_SANCTUARY, Cover.FIELD_SPELL),
            entry(DARK_CITY, Cover.FIELD_SPELL), entry(COLOSSEUM, Cover.FIELD_SPELL), entry(CANYON, Cover.FIELD_SPELL),
            entry(KAISER_COLOSSEUM, Cover.FIELD_SPELL), entry(SANCTUARY_IN_THE_SKY, Cover.FIELD_SPELL),
            // 3. Locks.
            entry(ANTI_SPELL_FRAGRANCE, Cover.LOCK), entry(TOWER_OF_BABEL, Cover.LOCK), entry(NON_FUSION_AREA, Cover.LOCK),
            entry(NON_SPELLCASTING_AREA, Cover.LOCK), entry(LIGHT_IMPRISONING_MIRROR, Cover.LOCK), entry(SHADOW_IMPRISONING_MIRROR, Cover.LOCK),
            entry(INFINITE_DISMISSAL, Cover.LOCK), entry(GOBLIN_FAN, Cover.LOCK), entry(EMPERORS_HOLIDAY, Cover.LOCK),
            entry(ARMORED_GLASS, Cover.LOCK), entry(RIVALRY_OF_WARLORDS, Cover.LOCK), entry(TOLL, Cover.LOCK), entry(DD_BORDERLINE, Cover.LOCK),
            entry(ELEMENTAL_ABSORBER, Cover.LOCK), entry(FATAL_ABACUS, Cover.LOCK), entry(SKULL_INVITATION, Cover.LOCK),
            entry(YU_JO_FRIENDSHIP, Cover.LOCK), entry(FROZEN_SOUL, Cover.LOCK), entry(PROHIBITION, Cover.LOCK),
            entry(ARRAY_OF_REVEALING_LIGHT, Cover.LOCK), entry(XING_ZHEN_HU, Cover.LOCK), entry(POLE_POSITION, Cover.LOCK),
            entry(GORGONS_EYE, Cover.LOCK), entry(LIGHT_OF_INTERVENTION, Cover.LOCK),
            // 4. Position and attack stoppers.
            entry(NO_ENTRY, Cover.POSITION_STOP), entry(ZERO_GRAVITY, Cover.POSITION_STOP), entry(CURSE_OF_FIEND, Cover.POSITION_STOP),
            entry(SHIELD_AND_SWORD, Cover.POSITION_STOP), entry(LEVEL_LIMIT_AREA_A, Cover.POSITION_STOP),
            entry(LABYRINTH_OF_NIGHTMARE, Cover.POSITION_STOP), entry(DESERT_SUNLIGHT, Cover.POSITION_STOP),
            entry(STAUNCH_DEFENDER, Cover.POSITION_STOP), entry(TAUNT, Cover.POSITION_STOP), entry(ASTRAL_BARRIER, Cover.POSITION_STOP),
            entry(A_FEINT_PLAN, Cover.POSITION_STOP), entry(FLASHBANG, Cover.POSITION_STOP), entry(FORCED_CEASEFIRE, Cover.POSITION_STOP),
            entry(SHIFT, Cover.POSITION_STOP),
            // 5. Battle tricks and boosts (rule 7), direct attacks, dodges.
            entry(COVERING_FIRE, Cover.BOOST), entry(GIFT_OF_THE_MARTYR, Cover.BOOST), entry(DOUBLE_ATTACK, Cover.BOOST),
            entry(SPIRIT_RYU, Cover.BOOST), entry(GAIA_SOUL, Cover.BOOST), entry(DARK_CRUSADER, Cover.BOOST), entry(BAZOO, Cover.BOOST),
            entry(CHAOSRIDER_GUSTAPH, Cover.BOOST), entry(CU_CHULAINN, Cover.BOOST), entry(WEAPON_CHANGE, Cover.BOOST),
            entry(CYBERNETIC_ZONE, Cover.BOOST), entry(THOUSAND_ENERGY, Cover.BOOST), entry(PHANTOM_OF_CHAOS, Cover.BOOST),
            entry(DELTA_ATTACKER, Cover.BOOST), entry(SECRET_PASS, Cover.BOOST), entry(SHADOW_DELVER, Cover.BOOST),
            entry(DIFFUSION_WAVE_MOTION, Cover.BOOST), entry(RELIEVE_MONSTER, Cover.BOOST),
            entry(INTERDIMENSIONAL_MATTER_TRANSPORTER, Cover.BOOST),
            // 6. Summon cards: the summon rule.
            entry(AVALANCHING_AUSSA, Cover.SUMMON_SPELL), entry(BLAZING_HIITA, Cover.SUMMON_SPELL), entry(RAGING_ERIA, Cover.SUMMON_SPELL),
            entry(STORMING_WYNN, Cover.SUMMON_SPELL), entry(BLOCKMAN, Cover.SUMMON_SPELL), entry(CALL_OF_THE_MUMMY, Cover.SUMMON_SPELL),
            entry(CELESTIAL_TRANSFORMATION, Cover.SUMMON_SPELL), entry(CHOSEN_ONE, Cover.SUMMON_SPELL), entry(DDM, Cover.SUMMON_SPELL),
            entry(DIMENSION_EXPLOSION, Cover.SUMMON_SPELL), entry(ESCAPE_FROM_THE_DARK_DIMENSION, Cover.SUMMON_SPELL),
            entry(LONEFIRE_BLOSSOM, Cover.SUMMON_SPELL), entry(MAGICAL_DIMENSION, Cover.SUMMON_SPELL),
            entry(MIRACLE_JURASSIC_EGG, Cover.SUMMON_SPELL), entry(PHYSICAL_DOUBLE, Cover.SUMMON_SPELL), entry(RESCUE_CAT, Cover.SUMMON_SPELL),
            entry(SOUL_ROPE, Cover.SUMMON_SPELL), entry(COELACANTH, Cover.SUMMON_SPELL), entry(VENUS, Cover.SUMMON_SPELL),
            entry(CREATOR_INCARNATE, Cover.SUMMON_SPELL), entry(DARK_HEX_SEALED, Cover.SUMMON_SPELL), entry(EARTH_HEX_SEALED, Cover.SUMMON_SPELL),
            entry(LIGHT_HEX_SEALED, Cover.SUMMON_SPELL), entry(FLUTE_OF_SUMMONING_DRAGON, Cover.SUMMON_SPELL),
            entry(TRIBUTE_DOLL, Cover.SUMMON_SPELL), entry(TRIGGERED_SUMMON, Cover.SUMMON_SPELL), entry(POLYMERIZATION, Cover.SUMMON_SPELL),
            entry(SUPER_POLYMERIZATION, Cover.SUMMON_SPELL), entry(DARK_CALLING, Cover.SUMMON_SPELL),
            entry(RITUAL_FOREGONE, Cover.SUMMON_SPELL),
            // Theo, 2026-12-14: scrapped. Its own lock stops the Normal Summon its Tokens would be Tributed for.
            entry(JAM_BREEDING_MACHINE, Cover.NEVER),
            // 7. Effects with a sacrifice.
            entry(DIFFERENT_DIMENSION_GATE, Cover.SACRIFICE), entry(OFFERING_TO_THE_SNAKE_DEITY, Cover.SACRIFICE),
            entry(DD_TRAP_HOLE, Cover.SACRIFICE), entry(ORDER_TO_SMASH, Cover.SACRIFICE), entry(SKULL_LAIR, Cover.SACRIFICE),
            entry(SHARE_THE_PAIN, Cover.SACRIFICE), entry(MASS_DRIVER, Cover.SACRIFICE), entry(MASK_OF_DISPEL, Cover.SACRIFICE),
            entry(SHATTERED_AXE, Cover.SACRIFICE), entry(DARK_NEOS, Cover.SACRIFICE), entry(RARE_METALMORPH, Cover.SACRIFICE),
            entry(MAGIC_REFLECTOR, Cover.SACRIFICE), entry(BECKONING_LIGHT, Cover.SACRIFICE), entry(SOUL_REVERSAL, Cover.SACRIFICE),
            entry(LIGHTEN_THE_LOAD, Cover.SACRIFICE), entry(RELOAD, Cover.SACRIFICE), entry(LADY_PANTHER, Cover.SACRIFICE),
            entry(CRIMSON_SENTRY, Cover.SACRIFICE), entry(GENERATION_SHIFT, Cover.SACRIFICE), entry(DARK_DEAL, Cover.SACRIFICE),
            entry(EMERALD_TORTOISE, Cover.SACRIFICE), entry(MID_SHIELD_GARDNA, Cover.SACRIFICE),
            entry(MOAI_INTERCEPTOR_CANNONS, Cover.SACRIFICE), entry(GREAT_SPIRIT, Cover.SACRIFICE), entry(COBRAMAN_SAKUZY, Cover.SACRIFICE),
            entry(WANDERING_MUMMY, Cover.SACRIFICE),
            // 8. Narrow use: each card's one good moment.
            entry(DRAGONS_BEAD, Cover.NARROW), entry(MIND_HAXORZ, Cover.NARROW), entry(SEAL_OF_THE_ANCIENTS, Cover.NARROW),
            entry(FRUITS_OF_KOZAKYS_STUDIES, Cover.NARROW), entry(SPELLBOOK_ORGANIZATION, Cover.NARROW),
            entry(FINAL_COUNTDOWN, Cover.NARROW), entry(REVERSAL_QUIZ, Cover.NARROW), entry(LEVEL_CONVERSION_LAB, Cover.NARROW),
            entry(ROYAL_WRIT_OF_TAXATION, Cover.NARROW), entry(SERIAL_SPELL, Cover.NARROW), entry(SPELL_RECLAMATION, Cover.NARROW),
            entry(TRAP_RECLAMATION, Cover.NARROW), entry(SIMULTANEOUS_LOSS, Cover.NARROW), entry(MONSTER_RECOVERY, Cover.NARROW),
            entry(HIDDEN_SPELLBOOK, Cover.NARROW), entry(MIRACLE_DIG, Cover.NARROW), entry(ALCHEMY_CYCLE, Cover.NARROW),
            entry(ALL_OUT_ATTACKS, Cover.NARROW), entry(GROUND_COLLAPSE, Cover.NARROW), entry(CHAIN_MATERIAL, Cover.NARROW),
            entry(ASSAULT_ON_GHQ, Cover.NARROW), entry(DIMENSIONHOLE, Cover.NARROW), entry(GUARD_PENALTY, Cover.NARROW),
            entry(ECTOPLASMER, Cover.NARROW), entry(SECRET_OF_THE_BANDIT, Cover.NARROW),
            // Bluffs: Set, never activated.
            entry(ANCIENT_TELESCOPE, Cover.BLUFF), entry(INSPECTION, Cover.BLUFF), entry(SENRI_EYE, Cover.BLUFF),
            entry(CONVULSION_OF_NATURE, Cover.BLUFF), entry(SHIFTING_SHADOWS, Cover.BLUFF), entry(MIND_WIPE, Cover.BLUFF),
            entry(ABSOLUTE_END, Cover.BLUFF));

    private final CardRules rules;
    private final Values values;
    private final CoverageRules coverage;

    CoverageTier2(CardRules rules, CoverageRules coverage) {
        this.rules = rules;
        this.values = rules.values();
        this.coverage = coverage;
    }

    /** A cost asked before the effect's own pick (Avalanching Aussa's Tribute), handed to {@link CoverageTier3#costPick}. */
    private CardRef plannedCostPick;

    /** The bot activates the card it just judged: its cost pick goes where {@link GenericBot} looks for it. */
    void commit(CoverageTier3 tier3) {
        if (plannedCostPick != null) tier3.costPick = plannedCostPick;
        plannedCostPick = null;
    }

    /** Whether to use a tier 2 card now. Never called for {@link Cover#WHENEVER}. */
    CardRules.Verdict verdict(Activatable a, Board board, boolean response) {
        plannedCostPick = null;
        Cover cover = TABLE.get(a.card().code());
        if (cover == null) return no("not a tier 2 card");
        return switch (cover) {
            case FIELD_SPELL -> fieldSpell(a, board);
            case LOCK -> lock(a, board, response);
            case POSITION_STOP -> position(a, board, response);
            case BOOST -> boost(a, board, response);
            case SUMMON_SPELL -> summon(a, board, response);
            case SACRIFICE -> sacrifice(a, board, response);
            case NARROW -> narrow(a, board, response);
            case BLUFF -> no("a bluff: Set, never activated");
            case NEVER -> no("never, unless a deck plan uses it");
            default -> yes(1, null, "fine whenever offered");
        };
    }

    // ---- 2. Field Spells

    /**
     * A Field Spell's stat change on one monster: {ATK, DEF}. Only the ones that change stats; the others are placed
     * whenever.
     */
    static int[] fieldStats(int code, Card c) {
        long r = c.race();
        int at = c.attribute();
        return switch (code) {
            case UMI -> (r & (RACE_FISH | RACE_SEASERPENT | RACE_THUNDER | RACE_AQUA)) != 0 ? new int[]{200, 200}
                    : (r & (RACE_MACHINE | RACE_PYRO)) != 0 ? new int[]{-200, -200} : new int[]{0, 0};
            case YAMI -> (r & (RACE_FIEND | RACE_SPELLCASTER)) != 0 ? new int[]{200, 200}
                    : (r & RACE_FAIRY) != 0 ? new int[]{-200, -200} : new int[]{0, 0};
            case FOREST -> plus(r, RACE_INSECT | RACE_BEAST | RACE_PLANT | RACE_BEASTWARRIOR, 200, 200);
            case MOUNTAIN -> plus(r, RACE_DRAGON | RACE_WINGEDBEAST | RACE_THUNDER, 200, 200);
            case SOGEN -> plus(r, RACE_BEASTWARRIOR | RACE_WARRIOR, 200, 200);
            case WASTELAND -> plus(r, RACE_ZOMBIE | RACE_DINOSAUR | RACE_ROCK, 200, 200);
            case JURASSIC_WORLD -> plus(r, RACE_DINOSAUR, 300, 300);
            case GAIA_POWER -> plus(at, EARTH, 500, -400);
            case MOLTEN_DESTRUCTION -> plus(at, FIRE, 500, -400);
            case MYSTIC_PLASMA_ZONE -> plus(at, DARK, 500, -400);
            case RISING_AIR_CURRENT -> plus(at, WIND, 500, -400);
            case UMIIRUKA -> plus(at, WATER, 500, -400);
            case LUMINOUS_SPARK -> plus(at, LIGHT, 500, -400);
            case ACIDIC_DOWNPOUR -> plus(at, EARTH, -500, 400);
            case CHORUS_OF_SANCTUARY -> c.location() == LOCATION_MZONE && !c.inAttack() ? new int[]{0, 500} : new int[]{0, 0};
            default -> null;
        };
    }

    private static int[] plus(long bits, long match, int atk, int def) {
        return (bits & match) != 0 ? new int[]{atk, def} : new int[]{0, 0};
    }

    /** What a stat change does for one monster: its stat in its position (a monster in hand by its ATK). */
    private static int statChange(Card c, int[] d) {
        if (c.location() == LOCATION_MZONE && c.faceUp() && !c.inAttack()) return d[1];
        return d[0];
    }

    /**
     * Group 2: never over the bot's own face-up Field Spell. A stat Field Spell only when its net change helps the bot's
     * monsters (on the field and in hand) more than the opponent's face-up ones; the others are placed whenever.
     */
    private CardRules.Verdict fieldSpell(Activatable a, Board board) {
        Card self = board.find(a.card());
        if (self != null && self.faceUp() && a.card().location() == LOCATION_SZONE) return yes(1, null, "its effect, whenever offered");
        if (CoverageTier3.ownFieldSpell(board)) return no("never over the bot's own Field Spell");
        int code = a.card().code();
        if (fieldStats(code, new Card(0, 0, LOCATION_HAND, 0, 0, true, 0, 0, 0, 0, 0, 0)) == null)
            return yes(1, null, "placed whenever");
        int mine = Stream.concat(board.me().fieldMonsters().filter(Card::faceUp), board.me().hand().stream().filter(Card::isMonster))
                .mapToInt(c -> statChange(c, fieldStats(code, c))).sum();
        int theirs = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(c -> statChange(c, fieldStats(code, c))).sum();
        return mine > theirs ? yes(mine - theirs, null, "helps the bot's monsters " + mine + " against their " + theirs)
                : no("helps the bot's monsters " + mine + " against their " + theirs);
    }

    // ---- 3. locks

    private CardRules.Verdict lock(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        List<Card> theirs = CoverageTier3.shown(board.opponent(), false), mine = CoverageTier3.shown(board.me(), true);
        return switch (code) {
            case ANTI_SPELL_FRAGRANCE, TOWER_OF_BABEL -> counted(theirs, mine, self, Card::isSpell, "Spells");
            case NON_FUSION_AREA -> {
                List<Card> own = new ArrayList<>(mine);
                own.addAll(board.me().extra());
                yield counted(theirs, own, self, c -> c.isMonster() && (c.type() & TYPE_FUSION) != 0 || isFusionSpell(c.code()), "Fusions");
            }
            case NON_SPELLCASTING_AREA -> counted(theirs, mine, self, c -> c.isMonster() && (c.type() & TYPE_EFFECT) == 0 && !Values.isToken(c),
                    "non-Effect Monsters");
            case LIGHT_IMPRISONING_MIRROR -> counted(theirs, mine, self, c -> effectMonster(c) && (c.attribute() & LIGHT) != 0, "LIGHT Effect Monsters");
            case SHADOW_IMPRISONING_MIRROR -> counted(theirs, mine, self, c -> effectMonster(c) && (c.attribute() & DARK) != 0, "DARK Effect Monsters");
            case INFINITE_DISMISSAL -> counted(theirs, mine, self, c -> c.isMonster() && c.level() <= 3 && !Values.isToken(c)
                    && (c.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0, "Level 3 or lower monsters");
            case GOBLIN_FAN -> counted(theirs, mine, self, c -> c.isMonster() && c.level() <= 2 && (c.type() & TYPE_FLIP) != 0,
                    "Level 2 or lower flip monsters");
            case EMPERORS_HOLIDAY -> counted(theirs, mine, self, c -> (c.type() & TYPE_EQUIP) != 0, "Equip Cards");
            case ARMORED_GLASS -> {
                long t = board.opponent().fieldSpells().filter(c -> c.faceUp() && (c.type() & TYPE_EQUIP) != 0).count();
                long m = board.me().fieldSpells().filter(c -> c.faceUp() && (c.type() & TYPE_EQUIP) != 0).count();
                yield t > m ? yes((int) (t - m) * Values.CARD, null, t + " of their Equip Cards against " + m)
                        : no(t + " of their Equip Cards against " + m);
            }
            case RIVALRY_OF_WARLORDS -> {
                int t = surplusTypes(board.opponent()), m = surplusTypes(board.me());
                yield t > m ? yes((t - m) * Values.CARD, null, "sends " + t + " of theirs against " + m)
                        : no("sends " + t + " of theirs against " + m);
            }
            case TOLL -> {
                long t = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && c.attack() > 0).count();
                long m = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && c.attack() > 0).count();
                yield t > m ? yes((int) (t - m) * TOLL_LP, null, t + " attackers of theirs against " + m)
                        : no(t + " attackers of theirs against " + m);
            }
            case DD_BORDERLINE -> {
                boolean spells = board.me().graveyard().stream().anyMatch(Card::isSpell);
                if (spells) yield no("a Spell in the bot's Graveyard: it stops nothing");
                int worth = rules.lockWorth(stopAll("both"), c -> true, board);
                yield worth > 0 ? yes(worth, null, "stops more of their attacks than the bot's") : no("stops " + worth + " net");
            }
            case ELEMENTAL_ABSORBER -> absorber(a, board);
            case FATAL_ABACUS, SKULL_INVITATION -> board.myLp() > board.opponentLp()
                    ? yes(1, null, "ahead on LP: the same damage ends the duel in the bot's favour") : no("only while ahead on LP");
            case YU_JO_FRIENDSHIP -> board.myLp() < board.opponentLp() ? yes(1, null, "behind on LP: half the total is more")
                    : no("only while behind on LP");
            case FROZEN_SOUL -> {
                if (board.myTurn() || board.phase() != STANDBY && board.phase() != MAIN1) yield no("before their Battle Phase");
                int cost = values.attacksCost(board.opponent().fieldMonsters().toList(), board.me().fieldMonsters().toList(), board.myLp());
                yield cost >= CoverageTier3.THUNDER_OF_RULER_COST ? yes(cost - Values.CARD, null, "their attacks would cost " + cost)
                        : no("their attacks would cost " + cost);
            }
            case PROHIBITION -> !values.memory().opponentHand().isEmpty() ? yes(1, null, "names a card it knows is in their hand")
                    : theirs.isEmpty() ? no("they haven't shown a card to name") : yes(1, null, "names their most-shown card");
            case ARRAY_OF_REVEALING_LIGHT -> arrayOfLight(board, theirs, mine);
            case XING_ZHEN_HU -> {
                long set = board.opponent().spells().stream().limit(5).filter(c -> c != null && !c.faceUp()).count();
                if (set < 2) yield no("needs two of their Set cards");
                Card target = board.opponent().spells().stream().limit(5).filter(c -> c != null && !c.faceUp()).findFirst().orElseThrow();
                boolean attacks = board.myTurn() && board.phase() == MAIN1 && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
                boolean end = !board.myTurn() && board.phase() == END;
                yield attacks || end ? yes(2 * Values.CARD - Values.CARD, target.ref(), "locks two of their Set cards")
                        : no("before the bot's attacks, or at their End Phase");
            }
            case POLE_POSITION -> {
                int t = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(-1);
                int m = board.me().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(-1);
                yield m > t ? yes(1, null, "the highest ATK is the bot's") : no("the highest ATK isn't the bot's");
            }
            case GORGONS_EYE -> {
                if (board.myTurn()) yield no("on the opponent's turn");
                long t = board.opponent().fieldMonsters().filter(c -> !c.inAttack() && effectMonster(c)).count();
                long m = board.me().fieldMonsters().filter(c -> !c.inAttack() && (c.faceUp() ? effectMonster(c) : true)).count();
                yield t > m ? yes((int) (t - m) * Values.CARD, null, "negates " + t + " of theirs against " + m)
                        : no("negates " + t + " of theirs against " + m);
            }
            case LIGHT_OF_INTERVENTION -> {
                long t = board.opponent().fieldMonsters().filter(c -> !c.faceUp()).count()
                        + theirs.stream().filter(c -> c.code() != 0 && rules.isFlipMonster(c.code())).count();
                long m = mine.stream().filter(c -> c.code() != 0 && rules.isFlipMonster(c.code())).count();
                yield t > m ? yes((int) (t - m) * Values.CARD, null, t + " Sets and flips of theirs against " + m)
                        : no(t + " Sets and flips of theirs against " + m);
            }
            default -> no("not a tier 2 lock");
        };
    }

    private static boolean effectMonster(Card c) {
        return c.isMonster() && (c.type() & TYPE_EFFECT) != 0;
    }

    private static boolean isFusionSpell(int code) {
        return code == POLYMERIZATION || code == SUPER_POLYMERIZATION || code == DARK_CALLING || code == CoverageRules.FUSION_GATE
                || code == CoverageRules.DARK_FUSION || code == CoverageRules.POWER_BOND;
    }

    private CardRules.Verdict counted(List<Card> theirs, List<Card> mine, Card self, Predicate<Card> stops, String what) {
        long t = theirs.stream().filter(c -> c.code() != 0).filter(stops).count();
        long m = mine.stream().filter(c -> c.code() != 0 && (self == null || !CardRules.same(c, self))).filter(stops).count();
        return t > m ? yes((int) (t - m) * Values.CARD, null, t + " of their " + what + " against " + m)
                : no(t + " of their " + what + " against " + m + " of the bot's");
    }

    /** Rivalry of Warlords: a side's face-up monsters outside its most common Type, the ones it would send. */
    private static int surplusTypes(Side side) {
        Map<Long, Integer> byRace = new HashMap<>();
        List<Card> up = side.fieldMonsters().filter(Card::faceUp).toList();
        up.forEach(c -> byRace.merge(c.race(), 1, Integer::sum));
        int most = byRace.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return up.size() - most;
    }

    /** A lock that stops every attack of a side ("opp" or "both"), for {@link CardRules#lockWorth}. */
    private static CardTags.Effect stopAll(String side) {
        return new CardTags.Effect("continuous", List.of("cannot-attack"), side, "monster", "all", null, null, List.of(), List.of(),
                null, null, false, false, false, List.of(), false, false, null, false, List.of());
    }

    /**
     * Elemental Absorber: the hand monster to banish (its cost, the verdict's target) whose Attribute stops the most of
     * their attacks, less the card banished.
     */
    private CardRules.Verdict absorber(Activatable a, Board board) {
        Card self = board.find(a.card());
        if (self != null && self.faceUp()) return no("already on the field");
        CardRules.Verdict best = no("stops nothing worth a monster from the hand");
        for (Card c : board.me().hand()) {
            if (!c.isMonster()) continue;
            int attribute = c.attribute();
            int worth = rules.lockWorth(stopAll("opp"), t -> t.faceUp() && (t.attribute() & attribute) != 0, board) - handWorth(c);
            if (worth > best.gain()) best = yes(worth, c.ref(), "stops their attackers of its Attribute");
        }
        return best;
    }

    /**
     * Array of Revealing Light names the Type the opponent has shown most ({@link GenericBot}'s declaration): used
     * once they've shown a monster, when more of theirs than of the bot's are of that Type.
     */
    private CardRules.Verdict arrayOfLight(Board board, List<Card> theirs, List<Card> mine) {
        Map<Long, Integer> shown = new HashMap<>();
        theirs.stream().filter(Card::isMonster).forEach(c -> {
            for (int i = 0; i < 32; i++) if ((c.race() & (1L << i)) != 0) shown.merge(1L << i, 1, Integer::sum);
        });
        if (shown.isEmpty()) return no("they haven't shown a monster");
        long race = shown.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        long t = shown.get(race), m = mine.stream().filter(c -> c.isMonster() && (c.race() & race) != 0).count();
        return t > m ? yes((int) (t - m) * Values.CARD / 2, null, t + " of their Type against " + m) : no(t + " of their Type against " + m);
    }

    // ---- 4. position and attack stoppers

    private CardRules.Verdict position(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        CoverageTier3 t3 = coverage.tier3;
        Card[] attack = CoverageRules.theirAttack(board);
        Card self = board.find(a.card());
        boolean placed = self != null && self.faceUp() && a.card().location() == LOCATION_SZONE;
        return switch (code) {
            case NO_ENTRY -> theirTurnSwing(board, attack, t3.swing(board, CoverageTier2::toDefense, CoverageTier2::toDefense, false),
                    "every Attack Position monster to Defense");
            case ZERO_GRAVITY -> theirTurnSwing(board, attack, t3.swing(board, CoverageTier2::switched, CoverageTier2::switched, false),
                    "every monster's position changed");
            case CURSE_OF_FIEND -> {
                if (!board.myTurn() || board.phase() != STANDBY) yield no("in the bot's Standby Phase");
                int gain = t3.swing(board, CoverageTier2::switched, CoverageTier2::switched, true, true) - Values.CARD;
                yield gain > 0 ? yes(gain, null, "every monster's position changed") : no("worth " + gain);
            }
            case SHIELD_AND_SWORD -> {
                if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) yield no("in the bot's Main Phase 1");
                int gain = t3.swing(board, CoverageTier2::swapped, CoverageTier2::swapped, false) - Values.CARD;
                yield gain > 0 ? yes(gain, null, "ATK and DEF switched") : no("worth " + gain);
            }
            case LEVEL_LIMIT_AREA_A -> {
                UnaryOperator<Card> up = c -> c.level() <= 3 ? toAttack(c) : c;
                int gain = t3.swing(board, up, up, true) - Values.CARD;
                yield gain > 0 && (board.myTurn() ? board.phase() == MAIN1 : attack != null || board.phase() == END)
                        ? yes(gain, null, "Level 3 or lower monsters to Attack") : no("worth " + gain + " now");
            }
            case LABYRINTH_OF_NIGHTMARE -> {
                if (placed) yield yes(1, null, "its effect, whenever offered");
                if (board.myTurn() || board.phase() != END) yield no("at their End Phase");
                int gain = t3.swing(board, CoverageTier2::switched, null, true) - Values.CARD;
                yield gain > 0 ? yes(gain, null, "their monsters' positions changed each turn") : no("worth " + gain);
            }
            case DESERT_SUNLIGHT -> {
                if (attack == null || attack[1] == null) yield no("on their attack on a monster of the bot's");
                int cost = rules.attackCost(attack[0], attack[1], board);
                int after = rules.attackCost(attack[0], toDefense(CoverageTier3.withPosition(attack[1], POS_FACEUP_DEFENSE)), board);
                long flips = board.me().fieldMonsters().filter(c -> !c.faceUp() && rules.isFlipMonster(c.code())).count();
                int gain = cost - after + (int) flips * Values.CARD - Values.CARD;
                yield gain > 0 ? yes(gain, null, "its monsters to Defense: the attack costs " + after) : no("worth " + gain);
            }
            case STAUNCH_DEFENDER, TAUNT -> taunt(board, code == TAUNT);
            case ASTRAL_BARRIER -> {
                if (!placed) yield response ? no("placed in the bot's turn") : yes(1, null, "placed whenever");
                if (attack == null || attack[1] == null) yield no("on an attack on a monster of the bot's");
                int cost = rules.attackCost(attack[0], attack[1], board);
                int damage = attack[0].attack();
                if (damage >= board.myLp() || !rules.lpSafe(damage, List.of(), 0, board)) yield no("the damage puts it in lethal range");
                yield cost > damage ? yes(cost - damage, null, "takes " + damage + " instead of losing " + cost) : no("the monster isn't worth the damage");
            }
            case A_FEINT_PLAN -> {
                if (attack == null || attack[1] == null || attack[1].faceUp()) yield no("on an attack on a face-down monster");
                int cost = rules.attackCost(attack[0], attack[1], board);
                yield cost > 0 ? yes(Math.max(1, cost - Values.CARD / 2), null, "saves the face-down monster") : no("the attack costs nothing");
            }
            case FLASHBANG -> {
                if (board.myTurn()) yield no("after their direct attack");
                List<Card> rest = rules.yetToAttack(attack == null ? null : attack[0], board);
                int stops = values.attacksCost(rest, board.me().fieldMonsters().toList(), board.myLp());
                yield stops > Values.CARD ? yes(stops - Values.CARD, null, "ends their Battle Phase, " + rest.size() + " attacks to come")
                        : no("their remaining attacks cost " + stops);
            }
            case FORCED_CEASEFIRE -> {
                if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) yield no("in the bot's Main Phase 1");
                long set = board.opponent().spells().stream().limit(5).filter(c -> c != null && !c.faceUp()).count();
                int battle = rules.battleGainWith(List.of(), List.of(), board);
                int least = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).mapToInt(this::handWorth).min().orElse(-1);
                if (set == 0 || battle <= 0) yield no("no Set cards of theirs, or no attacks of the bot's");
                if (least < 0) yield no("nothing to discard");
                int gain = (int) Math.min(set * Values.CARD, battle) - least;
                yield gain > 0 ? yes(gain, null, "its attacks safe from " + set + " Set cards") : no("worth " + gain);
            }
            case SHIFT -> {
                if (attack == null || attack[1] == null) yield no("on their attack on a monster of the bot's");
                yield t3.redirect(attack[0], attack[1], board);
            }
            default -> no("not a tier 2 stopper");
        };
    }

    private static CardRules.Verdict theirTurnSwing(Board board, Card[] attack, int swing, String why) {
        if (board.myTurn() || attack == null) return no("on the opponent's attack");
        int gain = swing - Values.CARD;
        return gain > 0 ? yes(gain, null, why) : no("worth " + gain);
    }

    /**
     * Staunch Defender and Taunt: their attacks all go at one of the bot's monsters: the one that beats the most of their
     * attackers. Taunt only in their Main Phase 1, Staunch Defender on their attack.
     */
    private CardRules.Verdict taunt(Board board, boolean taunt) {
        if (board.myTurn()) return no("on the opponent's turn");
        if (taunt ? board.phase() != MAIN1 : CoverageRules.theirAttack(board) == null)
            return no(taunt ? "in their Main Phase 1" : "on their attack");
        List<Card> attackers = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && !values.memory().hasAttacked(c)).toList();
        CardRules.Verdict best = no("no monster of the bot's beats their attackers");
        for (Card m : board.me().fieldMonsters().filter(Card::faceUp).toList()) {
            int stat = m.inAttack() ? m.attack() : m.defense();
            if (attackers.isEmpty() || attackers.stream().anyMatch(t -> t.attack() >= stat)) continue;
            int gain = values.attacksCost(attackers, board.me().fieldMonsters().toList(), board.myLp())
                    + (m.inAttack() ? attackers.stream().mapToInt(t -> values.worth(t, board)).sum() : 0) - Values.CARD;
            if (gain > best.gain()) best = yes(gain, m.ref(), "their attacks into a " + stat);
        }
        return best;
    }

    static Card toDefense(Card c) {
        return c.inAttack() ? CoverageTier3.withPosition(c, POS_FACEUP_DEFENSE) : c;
    }

    static Card toAttack(Card c) {
        return CoverageTier3.withPosition(c, POS_FACEUP_ATTACK);
    }

    static Card switched(Card c) {
        return CoverageTier3.withPosition(c, c.inAttack() ? POS_FACEUP_DEFENSE : POS_FACEUP_ATTACK);
    }

    static Card swapped(Card c) {
        return new Card(c.code(), c.controller(), c.location(), c.sequence(), c.position(), c.known(), c.type(), c.level(),
                c.attribute(), c.race(), c.defense(), c.attack(), c.counters(), c.equippedTo(), c.targets(), c.turnCounter());
    }

    // ---- 5. battle tricks and boosts

    private CardRules.Verdict boost(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        boolean main1 = board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
        Card[] attack = CoverageRules.theirAttack(board);
        return switch (code) {
            case COVERING_FIRE -> {
                if (attack == null || attack[1] == null || !attack[1].faceUp() || !attack[1].inAttack()) yield no("on their attack on a monster of the bot's");
                Card target = attack[1];
                Card helper = board.me().fieldMonsters().filter(c -> c.faceUp() && !CardRules.same(c, target))
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (helper == null) yield no("no other monster to lend its ATK");
                int now = rules.attackCost(attack[0], target, board);
                boolean wins = target.attack() + helper.attack() > attack[0].attack();
                int gain = now + (wins ? values.worth(attack[0], board) : 0) - Values.CARD;
                yield gain > 0 && now > 0 ? yes(gain, helper.ref(), "the attacked monster wins") : no("worth " + gain);
            }
            case GIFT_OF_THE_MARTYR -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                CardRules.Verdict best = no("no sacrifice wins more battles");
                List<Card> mine = board.me().fieldMonsters().filter(Card::faceUp).toList();
                for (Card sent : mine) for (Card up : mine) {
                    if (CardRules.same(sent, up) || !up.inAttack()) continue;
                    int gain = boostGain(up, up.attack() + Math.max(0, rules.originalAttack(sent)), List.of(sent), board)
                            - rules.tributeValue(sent) - Values.CARD;
                    if (gain > best.gain()) {
                        best = yes(gain, up.ref(), "sends a " + sent.attack() + " to win more battles");
                        plannedCostPick = sent.ref();
                    }
                }
                yield best;
            }
            case DOUBLE_ATTACK -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                CardRules.Verdict best = no("no second attack worth a discard");
                for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList()) {
                    Card discard = board.me().hand().stream().filter(c -> c.isMonster() && c.level() > m.level())
                            .min(Comparator.comparingInt(this::handWorth)).orElse(null);
                    if (discard == null) continue;
                    int gain = rules.battleGainWith(List.of(m.attack()), List.of(), board) - rules.battleGainWith(List.of(), List.of(), board)
                            - handWorth(discard) - Values.CARD;
                    if (gain > best.gain()) {
                        best = yes(gain, m.ref(), "a second attack for a " + m.attack());
                        plannedCostPick = discard.ref();
                    }
                }
                yield best;
            }
            case SPIRIT_RYU -> {
                Card[] battle = CardRules.lastAttack(board);
                if (self == null || battle == null || !(CardRules.same(battle[0], self) || battle[1] != null && CardRules.same(battle[1], self)))
                    yield no("when it battles");
                Card dragon = board.me().hand().stream().filter(c -> c.isMonster() && (c.race() & RACE_DRAGON) != 0)
                        .min(Comparator.comparingInt(this::handWorth)).orElse(null);
                if (dragon == null) yield no("no Dragon to discard");
                yield battleTrick(self, battle, 1000, handWorth(dragon), board);
            }
            case GAIA_SOUL -> selfBoost(self, board, main1, c -> (c.race() & RACE_PYRO) != 0 && c.location() == LOCATION_MZONE, 1000, true);
            case DARK_CRUSADER -> {
                Card dark = board.me().hand().stream().filter(c -> c.isMonster() && (c.attribute() & DARK) != 0)
                        .min(Comparator.comparingInt(this::handWorth)).orElse(null);
                if (dark == null || self == null || !main1) yield no("in Main Phase 1, with a DARK monster to send");
                int gain = boostGain(self, self.attack() + 400, List.of(), board) - handWorth(dark);
                if (gain <= 0) yield no("worth " + gain);
                plannedCostPick = dark.ref();
                yield yes(gain, null, "+400 for a DARK monster from the hand");
            }
            case BAZOO -> {
                if (self == null || !main1) yield no("in Main Phase 1");
                long n = Math.min(3, board.me().graveyard().stream().filter(Card::isMonster).count());
                int gain = boostGain(self, self.attack() + 300 * (int) n, List.of(), board) - (int) n * Values.CARD / 4;
                yield n > 0 && gain > 0 ? yes(gain, null, "+" + 300 * n + " for its Graveyard") : no("worth " + gain);
            }
            case CHAOSRIDER_GUSTAPH -> {
                if (self == null || !main1) yield no("in Main Phase 1");
                long n = Math.min(2, board.me().graveyard().stream().filter(Card::isSpell).count());
                int gain = boostGain(self, self.attack() + 300 * (int) n, List.of(), board);
                yield n > 0 && gain > 0 ? yes(gain, null, "+" + 300 * n + " for Spells in its Graveyard") : no("worth " + gain);
            }
            case CU_CHULAINN -> {
                if (self == null || !main1) yield no("in Main Phase 1");
                Card normal = board.me().graveyard().stream().filter(c -> c.isMonster() && (c.type() & TYPE_NORMAL) != 0)
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (normal == null) yield no("no Normal Monster in the Graveyard");
                int gain = boostGain(self, self.attack() + normal.attack(), List.of(), board) - Values.CARD / 4;
                yield gain > 0 ? yes(gain, normal.ref(), "+" + normal.attack()) : no("worth " + gain);
            }
            case PHANTOM_OF_CHAOS -> {
                if (self == null || !main1) yield no("in Main Phase 1");
                Card copy = board.me().graveyard().stream().filter(CoverageTier2::effectMonster).max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (copy == null) yield no("no Effect Monster in the Graveyard");
                // It deals no battle damage: only the monsters it destroys count.
                List<Card> theirs = board.opponent().fieldMonsters().toList();
                int gain = values.battleGain(List.of(copy.attack()), theirs, board, rules::punishesAttack) > 0
                        ? theirs.stream().filter(t -> t.faceUp() && copy.attack() > values.statToBeat(t)).mapToInt(t -> values.worth(t, board)).max().orElse(0)
                        - Values.CARD / 2 : 0;
                yield gain > 0 ? yes(gain, copy.ref(), "becomes a " + copy.attack() + " that wins a battle") : no("wins no battle");
            }
            case WEAPON_CHANGE -> {
                if (self == null || !self.faceUp()) yield response ? no("placed in the bot's turn") : yes(1, null, "placed whenever");
                if (!board.myTurn() || board.phase() != STANDBY) yield no("in the bot's Standby Phase");
                if (!rules.lpSafe(700, List.of(), 0, board)) yield no("700 LP into lethal range");
                CardRules.Verdict best = no("no swap that wins a battle");
                for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & (RACE_WARRIOR | RACE_MACHINE)) != 0).toList()) {
                    if (m.defense() <= m.attack()) continue;
                    int gain = boostGain(m, m.defense(), List.of(), board) - 700;
                    if (gain > best.gain()) best = yes(gain, m.ref(), "its " + m.defense() + " DEF as ATK");
                }
                yield best;
            }
            case CYBERNETIC_ZONE -> {
                if (!board.myTurn() || board.phase() != MAIN2) yield no("in the bot's Main Phase 2");
                Card fusion = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_FUSION) != 0 && (c.race() & RACE_MACHINE) != 0)
                        .filter(c -> CoverageTier3.inDanger(c, board)).max(Comparator.comparingInt(values::value)).orElse(null);
                yield fusion == null ? no("no Machine Fusion in danger") : yes(values.value(fusion) - Values.CARD, fusion.ref(),
                        "out of their reach, back doubled");
            }
            case THOUSAND_ENERGY -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                List<Card> twos = board.me().fieldMonsters().filter(c -> c.faceUp() && c.level() == 2 && (c.type() & TYPE_NORMAL) != 0
                        && (c.type() & TYPE_EFFECT) == 0 && !Values.isToken(c)).toList();
                if (twos.isEmpty()) yield no("no Level 2 Normal Monster");
                List<Integer> after = new ArrayList<>(board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && !twos.contains(c)).map(Card::attack).toList());
                twos.stream().filter(Card::inAttack).forEach(c -> after.add(c.attack() + 1000));
                List<Card> theirs = board.opponent().fieldMonsters().toList();
                int gain = values.battleGain(after, theirs, board, rules::punishesAttack) - rules.battleGainWith(List.of(), List.of(), board)
                        - twos.stream().mapToInt(values::value).sum() - Values.CARD;
                if (values.battleGain(after, theirs, board, rules::punishesAttack) >= Values.LETHAL) gain = Values.LETHAL;
                yield gain > 0 ? yes(gain, null, "+1000 for this turn's battles") : no("worth " + gain);
            }
            case DELTA_ATTACKER -> direct(board, deltaTrio(board), Values.CARD);
            case SECRET_PASS -> {
                Card low = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && c.attack() <= 1000)
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                CardRules.Verdict v = direct(board, low == null ? List.of() : List.of(low), Values.CARD);
                yield v.use() ? yes(v.gain(), low.ref(), v.why()) : v;
            }
            case SHADOW_DELVER -> {
                Card dark = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && (c.attribute() & DARK) != 0 && c.level() <= 4)
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                CardRules.Verdict v = direct(board, dark == null ? List.of() : List.of(dark), 0);
                yield v.use() ? yes(v.gain(), dark.ref(), v.why()) : v;
            }
            case DIFFUSION_WAVE_MOTION -> diffusion(board, main1);
            case RELIEVE_MONSTER -> {
                if (attack == null || attack[1] == null) yield no("on their attack on a monster of the bot's");
                int cost = rules.attackCost(attack[0], attack[1], board);
                boolean four = board.me().hand().stream().anyMatch(c -> c.isMonster() && c.level() == 4);
                yield cost > 0 && four ? yes(Math.max(1, cost - Values.CARD), attack[1].ref(), "returns the monster it would lose")
                        : no(four ? "the attack costs nothing" : "no Level 4 in hand to bring");
            }
            case INTERDIMENSIONAL_MATTER_TRANSPORTER -> {
                Card saved = null;
                if (attack != null && attack[1] != null && attack[1].faceUp() && rules.attackCost(attack[0], attack[1], board) > 0) saved = attack[1];
                if (saved == null) saved = board.me().fieldMonsters().filter(c -> c.faceUp() && rules.threatened(c, board))
                        .max(Comparator.comparingInt(values::value)).orElse(null);
                yield saved == null ? no("no monster of the bot's about to be lost")
                        : yes(Math.max(1, values.value(saved) - Values.CARD), saved.ref(), "dodges with its monster");
            }
            default -> no("not a tier 2 boost");
        };
    }

    /**
     * What raising {@code m}'s ATK to {@code attack} wins in the bot's battles this turn, {@code gone} of its monsters
     * no longer attacking.
     */
    int boostGain(Card m, int attack, List<Card> gone, Board board) {
        List<Card> attackers = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList();
        List<Integer> before = attackers.stream().map(Card::attack).toList();
        List<Integer> after = attackers.stream().filter(c -> gone.stream().noneMatch(g -> CardRules.same(g, c)))
                .map(c -> CardRules.same(c, m) ? attack : c.attack()).toList();
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        int a = values.battleGain(after, theirs, board, rules::punishesAttack);
        if (a >= Values.LETHAL) return Values.LETHAL;
        return a - values.battleGain(before, theirs, board, rules::punishesAttack);
    }

    /** A monster's own Tribute boost (Gaia Soul): its cheapest matching other monster, when it wins more battles. */
    CardRules.Verdict selfBoost(Card self, Board board, boolean main1, Predicate<Card> fodder, int per, boolean destroyedAtEnd) {
        if (self == null || !main1) return no("in Main Phase 1");
        Card cost = board.me().fieldMonsters().filter(c -> !CardRules.same(c, self)).filter(fodder)
                .min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
        if (cost == null) return no("nothing to Tribute");
        int gain = boostGain(self, self.attack() + per, List.of(cost), board) - rules.tributeValue(cost);
        if (gain <= 0) return no("worth " + gain);
        plannedCostPick = cost.ref();
        return yes(gain, null, "+" + per + " for a Tribute");
    }

    /** A boost mid-battle: what the battle becomes with {@code plus} more ATK on the bot's monster, less its cost. */
    CardRules.Verdict battleTrick(Card self, Card[] battle, int plus, int cost, Board board) {
        boolean attacking = CardRules.same(battle[0], self);
        Card other = attacking ? battle[1] : battle[0];
        if (other == null) {
            int gain = plus >= board.opponentLp() - self.attack() && self.attack() + plus >= board.opponentLp() ? Values.LETHAL : plus - cost;
            return gain > 0 ? yes(gain, null, "+" + plus + " to the direct attack") : no("worth " + gain);
        }
        int otherStat = attacking ? values.statToBeat(other) : other.attack();
        int mine = attacking ? self.attack() : (self.inAttack() ? self.attack() : self.defense());
        boolean before = mine > otherStat, after = mine + plus > otherStat;
        if (before || !after) return no(before ? "wins anyway" : "still loses");
        int gain = values.worth(other, board) + (mine < otherStat ? values.value(self) : 0) - cost;
        return gain > 0 ? yes(gain, null, "wins the battle") : no("worth " + gain);
    }

    /** Delta Attacker's three Normal Monsters of the same name, if the bot has them. */
    private static List<Card> deltaTrio(Board board) {
        Map<Integer, List<Card>> byName = new HashMap<>();
        board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_NORMAL) != 0 && !Values.isToken(c))
                .forEach(c -> byName.computeIfAbsent(c.code(), k -> new ArrayList<>()).add(c));
        return byName.values().stream().filter(l -> l.size() >= 3).findFirst().orElse(List.of());
    }

    /**
     * Direct attacks for {@code direct} (Delta Attacker, Secret Pass, Shadow Delver): in the bot's Main Phase 1, when
     * they deal more than the normal attacks would win, or are lethal.
     */
    CardRules.Verdict direct(Board board, List<Card> direct, int cost) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return no("in the bot's Main Phase 1");
        List<Card> attackers = direct.stream().filter(Card::inAttack).toList();
        if (attackers.isEmpty()) return no("no monster to attack directly");
        List<Integer> others = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && attackers.stream().noneMatch(d -> CardRules.same(d, c)))
                .map(Card::attack).toList();
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        int damage = attackers.stream().mapToInt(Card::attack).sum();
        int rest = values.battleGain(others, theirs, board, rules::punishesAttack);
        if (damage >= board.opponentLp() || rest >= Values.LETHAL) return yes(Values.LETHAL, null, "lethal");
        int gain = damage + rest - rules.battleGainWith(List.of(), List.of(), board) - cost;
        return gain > 0 ? yes(gain, null, "direct attacks for " + damage) : no("worth " + gain);
    }

    /** Diffusion Wave-Motion: a Level 7 or higher Spellcaster attacks each of their monsters; the others can't attack. */
    private CardRules.Verdict diffusion(Board board, boolean main1) {
        if (!main1) return no("in the bot's Main Phase 1");
        if (!rules.lpSafe(DIFFUSION_LP, List.of(), 0, board) || board.myLp() <= DIFFUSION_LP) return no("1000 LP into lethal range");
        Card caster = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && c.level() >= 7 && (c.race() & RACE_SPELLCASTER) != 0)
                .max(Comparator.comparingInt(Card::attack)).orElse(null);
        if (caster == null) return no("no Level 7 Spellcaster to attack with");
        int wins = 0, damage = 0;
        for (Card t : board.opponent().fieldMonsters().toList()) {
            if (rules.punishesAttack(t) || caster.attack() <= values.statToBeat(t)) continue;
            wins += values.worth(t, board);
            if (t.faceUp() && t.inAttack()) damage += caster.attack() - t.attack();
        }
        int gain = wins + damage - rules.battleGainWith(List.of(), List.of(), board) - Values.CARD;
        return gain > 0 ? yes(gain, caster.ref(), "attacks every monster of theirs") : no("worth " + gain);
    }

    // ---- 6. summon cards

    private CardRules.Verdict summon(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        int free = CoverageRules.freeZones(board.me());
        boolean placed = self != null && self.faceUp() && a.card().location() == LOCATION_SZONE;
        switch (code) {
            case PHYSICAL_DOUBLE -> {
                Card[] attack = CoverageRules.theirAttack(board);
                if (attack == null || attack[1] != null) return no("on their direct attack");
                if (free <= 0) return no("no free Monster Zone");
                int cost = rules.attackCost(attack[0], null, board);
                return cost > 0 ? yes(cost, attack[0].ref(), "a copy of the attacker blocks it") : no("a harmless attack");
            }
            case SOUL_ROPE -> {
                if (free <= 0) return no("no free Monster Zone");
                if (board.myLp() <= SOUL_ROPE_LP || !rules.lpSafe(SOUL_ROPE_LP, List.of(), 1, board)) return no("1000 LP into lethal range");
                return yes(1, null, "a Level 4 from the deck for the monster lost");
            }
            case TRIGGERED_SUMMON -> {
                Card best = hand(board).filter(c -> c.level() <= 4).max(Comparator.comparingInt(Card::attack)).orElse(null);
                return best != null && free > 0 ? yes(1, best.ref(), "a Level 4 of the bot's too") : no("no Level 4 or lower in hand");
            }
            default -> { }
        }
        if (response || !main) return no("in the bot's Main Phase");
        switch (code) {
            case AVALANCHING_AUSSA, BLAZING_HIITA, RAGING_ERIA, STORMING_WYNN -> {
                int attribute = code == AVALANCHING_AUSSA ? EARTH : code == BLAZING_HIITA ? FIRE : code == RAGING_ERIA ? WATER : WIND;
                Card fodder = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.attribute() & attribute) != 0 && (self == null || !CardRules.same(c, self)))
                        .min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
                if (fodder == null) return no("nothing of its Attribute to Tribute");
                return fromHand(hand(board).filter(c -> (c.attribute() & attribute) != 0), board, rules.tributeValue(fodder), fodder.ref(), true);
            }
            case BLOCKMAN -> {
                int tokens = self == null ? 0 : Math.max(0, self.turnCounter());
                long field = board.me().fieldMonsters().count() - 1;
                boolean tribute = !rules.normalSummonUsed && hand(board).anyMatch(c -> c.level() >= 7 && field < 2 && field + tokens >= 2);
                return tokens >= 2 && tribute ? yes(rules.tributeLine(board) > 0 ? rules.tributeLine(board) : 1, null, tokens + " Tokens to Tribute")
                        : no("waits for Tokens to Tribute");
            }
            case CALL_OF_THE_MUMMY -> {
                if (!placed) return hand(board).anyMatch(c -> (c.race() & RACE_ZOMBIE) != 0) ? yes(1, null, "a Zombie in hand to bring")
                        : no("no Zombie in hand");
                if (board.me().fieldMonsters().findAny().isPresent()) return no("only with an empty field");
                return fromHand(hand(board).filter(c -> (c.race() & RACE_ZOMBIE) != 0), board, 0, null, true);
            }
            case CELESTIAL_TRANSFORMATION -> {
                if (board.phase() != MAIN1 || board.turn() <= 1 || free <= 0) return no("in the bot's Main Phase 1");
                CardRules.Verdict best = no("no Fairy whose battle this turn pays");
                for (Card c : hand(board).filter(c -> (c.race() & RACE_FAIRY) != 0).toList()) {
                    int battle = rules.battleGainWith(List.of(c.attack() / 2), List.of(), board) - rules.battleGainWith(List.of(), List.of(), board);
                    int gain = battle >= Values.LETHAL ? Values.LETHAL : battle - handWorth(c) - Values.CARD;
                    if (gain > best.gain()) best = yes(gain, c.ref(), "a " + c.attack() / 2 + " for this turn's battles");
                }
                return best;
            }
            case CHOSEN_ONE -> {
                List<Card> others = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card()) && !c.isMonster())
                        .sorted(Comparator.comparingInt(c -> deadWorth(c, board))).limit(2).toList();
                if (others.size() < 2 || free <= 0) return no("needs a monster and two other cards");
                CardRules.Verdict best = no("not worth its odds");
                for (Card c : hand(board).toList()) {
                    int worth = coverage.summonWorth(c.attack(), true, true, board);
                    int gain = worth / 3 - 2 * handWorth(c) / 3 - others.stream().mapToInt(o -> deadWorth(o, board)).sum() - Values.CARD;
                    if (gain > best.gain()) best = yes(gain, c.ref(), "a 1 in 3 for a " + c.attack());
                }
                return best;
            }
            case DDM -> {
                Card spell = board.me().hand().stream().filter(Card::isSpell).min(Comparator.comparingInt(c -> deadWorth(c, board))).orElse(null);
                if (spell == null) return no("no Spell to discard");
                return banished(board, c -> true, deadWorth(spell, board), spell.ref());
            }
            case ESCAPE_FROM_THE_DARK_DIMENSION -> {
                return banished(board, c -> (c.attribute() & DARK) != 0, Values.CARD, null);
            }
            case DIMENSION_EXPLOSION -> {
                Card fusion = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_FUSION) != 0)
                        .min(Comparator.comparingInt(values::value)).orElse(null);
                if (fusion == null) return no("no Fusion Monster to return");
                List<Integer> mine = board.me().banished().stream().filter(Card::isMonster).map(Card::attack).sorted(Comparator.reverseOrder()).limit(2).toList();
                int theirs = board.opponent().banished().stream().filter(c -> c.known() && c.isMonster()).map(c -> Math.max(Values.CARD, c.attack()))
                        .sorted(Comparator.reverseOrder()).limit(2).mapToInt(Integer::intValue).sum();
                int ours = mine.stream().mapToInt(x -> Math.max(Values.CARD, x)).sum();
                int gain = ours - theirs - values.value(fusion) - Values.CARD;
                return gain > 0 ? yes(gain, null, "brings " + ours + " against their " + theirs) : no("worth " + gain);
            }
            case LONEFIRE_BLOSSOM -> {
                Card fodder = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & RACE_PLANT) != 0)
                        .min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
                if (fodder == null) return no("no Plant to Tribute");
                int plant = coverage.bestInDeck(board, d -> (d.race() & RACE_PLANT) != 0);
                if (plant < 0) return no("no Plant left in the deck");
                int worth = coverage.summonWorth(plant, true, true, board);
                int gain = worth - rules.tributeValue(fodder);
                if (gain <= 0) return no("worth " + gain);
                plannedCostPick = fodder.ref();
                return yes(gain, null, "a Plant from the deck for a " + fodder.attack());
            }
            case MAGICAL_DIMENSION -> {
                Card fodder = board.me().fieldMonsters().min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
                if (fodder == null) return no("nothing to Tribute");
                int removal = board.opponent().fieldMonsters().mapToInt(c -> values.worth(c, board)).max().orElse(0);
                CardRules.Verdict v = fromHand(hand(board).filter(c -> (c.race() & RACE_SPELLCASTER) != 0), board,
                        rules.tributeValue(fodder) + Values.CARD - removal, fodder.ref(), false);
                return v;
            }
            case MIRACLE_JURASSIC_EGG -> {
                int counters = self == null ? 0 : self.counters().stream().mapToInt(Board.Counter::count).sum();
                if (counters < 4) return no("waits for a Level 4 or higher");
                int level = counters;
                int dino = coverage.knowsDeck() ? coverage.bestInDeck(board, d -> (d.race() & RACE_DINOSAUR) != 0 && d.level() <= level)
                        : CoverageRules.UNSEEN_DECK_MONSTER + 300 * Math.max(0, counters - 4);
                if (dino < 0) return no("no Dinosaur of Level " + counters + " or lower left in the deck");
                int worth = coverage.summonWorth(dino, true, true, board);
                int gain = worth - (self == null ? 0 : values.value(self));
                return gain > 0 ? yes(gain, null, "a Dinosaur of Level " + counters + " or lower") : no("worth " + gain);
            }
            case RESCUE_CAT -> {
                if (rules.normalSummonUsed || free < 1) return no("before the turn's Normal Summon");
                long field = board.me().fieldMonsters().count() - 1;
                Card big = hand(board).filter(c -> c.level() >= 5 && (c.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0
                        && field < (c.level() >= 7 ? 2 : 1)).max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (big == null) return no("no Tribute Summon its Beasts enable");
                int gain = Math.max(Values.CARD, big.attack()) - (self == null ? 0 : values.value(self));
                return gain > 0 ? yes(gain, null, "Beasts to Tribute for a " + big.attack()) : no("worth " + gain);
            }
            case COELACANTH -> {
                Card discard = board.me().hand().stream().min(Comparator.comparingInt(c -> deadWorth(c, board))).orElse(null);
                if (discard == null || free <= 0) return no("nothing to discard");
                int line = rules.tributeLine(board);
                boolean blockers = board.me().fieldMonsters().count() <= 1
                        && board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
                int gain = Math.max(line, blockers ? 2 * Values.CARD : 0) - deadWorth(discard, board);
                if (gain <= 0) return no("no Tribute or blockers its Fish are wanted for");
                plannedCostPick = discard.ref();
                return yes(gain, null, line > 0 ? "Fish to Tribute" : "Fish to block with");
            }
            case VENUS -> {
                if (free <= 0 || !rules.lpSafe(VENUS_LP, List.of(), 1, board)) return no("no zone, or 500 LP into lethal range");
                int line = rules.tributeLine(board);
                boolean blockers = board.me().fieldMonsters().count() <= 1
                        && board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
                return line > VENUS_LP || blockers ? yes(Math.max(1, line - VENUS_LP), null, line > 0 ? "a Shine Ball to Tribute" : "a blocker")
                        : no("no Tribute or blocker wanted");
            }
            case CREATOR_INCARNATE -> {
                Card creator = hand(board).filter(c -> c.code() == THE_CREATOR).findFirst().orElse(null);
                if (creator == null) return no("no The Creator in hand");
                return fromHand(Stream.of(creator), board, self == null ? 0 : values.value(self), null, true);
            }
            case DARK_HEX_SEALED, EARTH_HEX_SEALED, LIGHT_HEX_SEALED -> {
                int attribute = code == DARK_HEX_SEALED ? DARK : code == EARTH_HEX_SEALED ? EARTH : LIGHT;
                int materials = board.me().fieldMonsters().map(rules::tributeValue).sorted().limit(2).mapToInt(Integer::intValue).sum();
                return fusion(board, board.me().extra().stream().filter(c -> (c.attribute() & attribute) != 0), materials, false);
            }
            case FLUTE_OF_SUMMONING_DRAGON -> {
                boolean lord = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.code() == LORD_OF_D);
                if (!lord) return no("no Lord of D. on the field");
                List<Card> dragons = hand(board).filter(c -> (c.race() & RACE_DRAGON) != 0).sorted(Comparator.comparingInt(Card::attack).reversed())
                        .limit(Math.min(2, free)).toList();
                int worth = dragons.stream().mapToInt(c -> Math.max(coverage.summonWorth(c.attack(), true, true, board), 0)).sum();
                return worth > Values.CARD ? yes(worth - Values.CARD, null, dragons.size() + " Dragons from the hand") : no("no Dragon worth it");
            }
            case TRIBUTE_DOLL -> {
                Card fodder = board.me().fieldMonsters().min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
                if (fodder == null) return no("nothing to Tribute");
                CardRules.Verdict best = no("no Level 7 that holds the field");
                for (Card c : hand(board).filter(c -> c.level() == 7 && (c.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0).toList()) {
                    int gain = coverage.summonWorth(c.attack(), false, true, board) - rules.tributeValue(fodder) - Values.CARD;
                    if (gain > best.gain()) {
                        best = yes(gain, c.ref(), "a " + c.attack() + " for a Tribute");
                        plannedCostPick = fodder.ref();
                    }
                }
                return best;
            }
            case POLYMERIZATION -> {
                return fusion(board, board.me().extra().stream().filter(c -> (c.type() & TYPE_FUSION) != 0), 2 * Values.CARD, true);
            }
            case SUPER_POLYMERIZATION -> {
                return fusion(board, board.me().extra().stream().filter(c -> (c.type() & TYPE_FUSION) != 0), 3 * Values.CARD, true);
            }
            case DARK_CALLING -> {
                return fusion(board, board.me().extra().stream().filter(c -> (c.type() & TYPE_FUSION) != 0), Values.CARD, true);
            }
            case RITUAL_FOREGONE -> {
                int line = rules.tributeLine(board);
                if (board.myLp() <= 1000 || !rules.lpSafe(1000, List.of(), 1, board)) return no("1000 LP into lethal range");
                return line > Values.CARD ? yes(line - Values.CARD, null, "a Tribute for the Tribute Summon it enables")
                        : no("enables no Tribute Summon");
            }
            default -> {
                return no("not a tier 2 summon card");
            }
        }
    }

    private static Stream<Card> hand(Board board) {
        return board.me().hand().stream().filter(Card::isMonster);
    }

    /**
     * The best monster from {@code candidates} brought now (the summon rule, {@link CoverageRules#summonWorth}), less
     * {@code cost}; {@code costPick} the cost picked before it. {@code spends}: the card itself is spent too.
     */
    private CardRules.Verdict fromHand(Stream<Card> candidates, Board board, int cost, CardRef costPick, boolean spends) {
        CardRules.Verdict best = no("brings nothing that wins a battle or holds the field");
        for (Card c : candidates.toList()) {
            if ((c.type() & (TYPE_FUSION | TYPE_RITUAL)) != 0) continue;
            int worth = coverage.summonWorth(c.attack(), true, true, board);
            if (worth <= 0) continue;
            int gain = worth - cost;
            if (gain > best.gain()) best = yes(gain, c.ref(), "brings a " + c.attack());
        }
        if (best.use()) plannedCostPick = costPick;
        return best;
    }

    /** One of the bot's banished monsters back (D.D.M., Escape from the Dark Dimension), less {@code cost}. */
    private CardRules.Verdict banished(Board board, Predicate<Card> filter, int cost, CardRef costPick) {
        if (board.me().fieldMonsters().count() >= 5) return no("no free Monster Zone");
        return fromHand(board.me().banished().stream().filter(c -> c.isMonster() && c.faceUp()).filter(filter), board, cost, costPick, false);
    }

    /** A Fusion summon card: the best Fusion Monster it can make (the engine offers only what it can), less the materials. */
    private CardRules.Verdict fusion(Board board, Stream<Card> extra, int materials, boolean spends) {
        CardRules.Verdict best = no("brings nothing that wins a battle or holds the field");
        for (Card c : extra.toList()) {
            int worth = coverage.summonWorth(c.attack(), true, true, board);
            int gain = worth - materials - (spends ? 0 : 0);
            if (worth > 0 && gain > best.gain()) best = yes(gain, c.ref(), "brings a " + c.attack());
        }
        return best;
    }

    // ---- 7. effects with a sacrifice

    private CardRules.Verdict sacrifice(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        boolean placed = self != null && self.faceUp() && a.card().location() == LOCATION_SZONE;
        Card theirBest = board.opponent().fieldMonsters().max(Comparator.comparingInt(c -> values.worth(c, board))).orElse(null);
        Card myLeast = board.me().fieldMonsters().min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
        return switch (code) {
            case DIFFERENT_DIMENSION_GATE -> {
                if (!main) yield no("in the bot's Main Phase");
                if (theirBest == null || myLeast == null) yield no("needs a monster on each side");
                int gain = values.worth(theirBest, board) - rules.tributeValue(myLeast) - Values.CARD;
                if (gain <= 0) yield no("worth " + gain);
                plannedCostPick = myLeast.ref();
                yield yes(gain, theirBest.ref(), "banishes their best for its least");
            }
            case OFFERING_TO_THE_SNAKE_DEITY -> {
                Card reptile = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & RACE_REPTILE) != 0)
                        .min(Comparator.comparingInt(values::value)).orElse(null);
                if (reptile == null) yield no("no Reptile to destroy");
                List<Integer> theirs = Stream.concat(board.opponent().fieldMonsters().map(c -> values.worth(c, board)),
                        board.opponent().fieldSpells().map(c -> Values.CARD)).sorted(Comparator.reverseOrder()).limit(2).toList();
                int gain = theirs.stream().mapToInt(Integer::intValue).sum() - values.value(reptile) - Values.CARD;
                if (theirs.size() < 2 || gain <= 0) yield no("worth " + gain);
                plannedCostPick = reptile.ref();
                yield yes(gain, null, "two of theirs for a Reptile");
            }
            case DD_TRAP_HOLE -> {
                Card set = lastSetOfTheirs(board);
                yield set == null ? no("on their Set monster") : yes(1, set.ref(), "their Set monster, gone for good");
            }
            case ORDER_TO_SMASH -> {
                if (!main) yield no("in the bot's Main Phase");
                Card low = board.me().fieldMonsters().filter(c -> c.faceUp() && c.level() <= 2 && (c.type() & TYPE_NORMAL) != 0
                        && (c.type() & TYPE_EFFECT) == 0 && !Values.isToken(c)).min(Comparator.comparingInt(values::value)).orElse(null);
                long theirs = Math.min(2, board.opponent().fieldSpells().count());
                if (low == null || theirs == 0) yield no("needs a low Normal Monster and their Spells/Traps");
                int gain = (int) theirs * Values.CARD - values.value(low) - Values.CARD;
                yield gain > 0 ? yes(gain, low.ref(), theirs + " of their Spells/Traps") : no("worth " + gain);
            }
            case SKULL_LAIR -> {
                if (!main && !response) yield no("in the bot's Main Phase");
                long grave = board.me().graveyard().stream().filter(Card::isMonster).count();
                Card target = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.level() >= 1 && c.level() <= grave)
                        .max(Comparator.comparingInt(c -> values.worth(c, board))).orElse(null);
                if (target == null || !rules.threatens(target, board) && response) yield no("nothing to destroy");
                int gain = values.worth(target, board) - target.level() * Values.CARD / 4;
                yield gain > 0 ? yes(gain, target.ref(), "destroys a Level " + target.level()) : no("worth " + gain);
            }
            case SHARE_THE_PAIN -> {
                if (!main || myLeast == null) yield no("in the bot's Main Phase, with a monster");
                int theirLeast = board.opponent().fieldMonsters().mapToInt(c -> values.worth(c, board)).min().orElse(-1);
                if (theirLeast < 0) yield no("they have no monster");
                int gain = theirLeast - rules.tributeValue(myLeast) - Values.CARD;
                if (gain <= 0) yield no("worth " + gain);
                plannedCostPick = myLeast.ref();
                yield yes(gain, null, "their least for the bot's least");
            }
            case MASS_DRIVER -> {
                if (!main || myLeast == null) yield no("in the bot's Main Phase, with a monster");
                if (board.opponentLp() > MASS_DRIVER_DAMAGE) yield no("only when lethal");
                plannedCostPick = myLeast.ref();
                yield yes(Values.LETHAL, null, "lethal");
            }
            case MASK_OF_DISPEL -> {
                Card spell = board.opponent().fieldSpells().filter(c -> c.faceUp() && c.isSpell()).findFirst().orElse(null);
                yield spell == null ? no("no face-up Spell of theirs") : yes(1, spell.ref(), "500 a turn for their Spell");
            }
            case SHATTERED_AXE -> {
                Card best = board.opponent().fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield best == null ? no("no face-up monster of theirs") : yes(1, best.ref(), "-500 a turn on their best");
            }
            case DARK_NEOS -> {
                if (!main) yield no("in the bot's Main Phase");
                Card best = board.opponent().fieldMonsters().filter(c -> c.faceUp() && effectMonster(c))
                        .max(Comparator.comparingInt(c -> values.threat(c, board))).orElse(null);
                yield best == null || values.threat(best, board) <= 0 ? no("no Effect Monster of theirs worth negating")
                        : yes(values.threat(best, board), best.ref(), "negates their best effect");
            }
            case RARE_METALMORPH -> {
                Card machine = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & RACE_MACHINE) != 0)
                        .max(Comparator.comparingInt(values::value)).orElse(null);
                yield machine == null ? no("no Machine of the bot's") : yes(1, machine.ref(), "+500 and a shield for its Machine");
            }
            case MAGIC_REFLECTOR -> {
                Card spell = board.me().fieldSpells().filter(c -> c.faceUp() && c.isSpell() && !sameRef(c.ref(), a.card()))
                        .findFirst().orElse(null);
                yield spell == null ? no("no face-up Spell of the bot's") : yes(1, spell.ref(), "shields its Spell");
            }
            case BECKONING_LIGHT -> {
                List<Card> hand = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).toList();
                int handWorth = hand.stream().mapToInt(c -> deadWorth(c, board)).sum();
                int back = board.me().graveyard().stream().filter(c -> c.isMonster() && (c.attribute() & LIGHT) != 0)
                        .map(values::value).sorted(Comparator.reverseOrder()).limit(hand.size()).mapToInt(Integer::intValue).sum();
                int gain = back - handWorth - Values.CARD;
                yield main && gain > 0 ? yes(gain, null, "LIGHT monsters worth " + back + " for a hand worth " + handWorth) : no("worth " + gain);
            }
            case SOUL_REVERSAL -> {
                if (!main) yield no("in the bot's Main Phase");
                Card flip = board.me().graveyard().stream().filter(c -> c.isMonster() && rules.isFlipMonster(c.code()))
                        .max(Comparator.comparingInt(values::value)).orElse(null);
                yield flip == null ? no("no flip monster in the Graveyard") : yes(1, flip.ref(), "its flip monster as the next draw");
            }
            case LIGHTEN_THE_LOAD -> {
                if (!main) yield no("in the bot's Main Phase");
                long field = board.me().fieldMonsters().count();
                Card dead = hand(board).filter(c -> c.level() >= 7 && field < 2).findFirst().orElse(null);
                yield dead == null || board.me().deckCount() < 2 ? no("no Level 7 it can't summon") : yes(1, dead.ref(), "swaps a Level 7 it can't summon");
            }
            case RELOAD -> {
                if (!main) yield no("in the bot's Main Phase");
                List<Card> hand = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).toList();
                long dead = hand.stream().filter(c -> coverage.tier3.dead(c, board) || TABLE.get(c.code()) == Cover.BLUFF).count();
                yield hand.size() > 0 && dead * 2 > hand.size() && board.me().deckCount() > hand.size()
                        ? yes(1, null, dead + " of " + hand.size() + " cards it can't use") : no("most of the hand is fine");
            }
            case LADY_PANTHER, CRIMSON_SENTRY -> {
                if (self == null || !board.myTurn()) yield no("in the bot's turn");
                Card lost = lostInBattle(board);
                int gain = lost == null ? 0 : values.value(lost) - values.value(self);
                yield gain > 0 ? yes(gain, lost.ref(), "its " + lost.attack() + " back into the deck") : no("nothing lost worth more");
            }
            case GENERATION_SHIFT -> {
                Card lost = board.me().fieldMonsters().filter(c -> c.faceUp() && rules.threatened(c, board)).findFirst().orElse(null);
                yield lost == null ? no("no monster of the bot's about to be lost") : yes(1, lost.ref(), "a copy for the monster about to be lost");
            }
            case DARK_DEAL -> {
                if (board.chain().isEmpty() || board.chain().getLast().player() == board.seat()) yield no("on their Normal Spell");
                int spell = board.chain().getLast().code();
                int worth = rules.spellWorth(spell, board);
                if (!rules.lpSafe(DARK_DEAL_LP, List.of(), 0, board) || board.myLp() <= DARK_DEAL_LP) yield no("1000 LP into lethal range");
                yield worth > Values.CARD ? yes(worth, null, "their Spell worth " + worth + " becomes a discard") : no("their Spell is worth " + worth);
            }
            case EMERALD_TORTOISE -> {
                if (!board.myTurn() || board.phase() != MAIN2 || self == null) yield no("in Main Phase 2, after attacking");
                Card tired = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && values.memory().hasAttacked(c)
                        && CoverageTier3.inDanger(c, board) && !CoverageTier3.inDanger(toDefense(c), board)).findFirst().orElse(null);
                yield tired == null ? no("no attacker that Defense Position saves") : yes(1, tired.ref(), "its attacker to Defense Position");
            }
            case MID_SHIELD_GARDNA, MOAI_INTERCEPTOR_CANNONS, GREAT_SPIRIT, COBRAMAN_SAKUZY, WANDERING_MUMMY -> {
                if (!board.myTurn() || self == null) yield no("in the bot's Main Phase");
                boolean defending = self.faceUp() && !self.inAttack();
                yield board.phase() == MAIN2 || board.phase() == MAIN1 && defending ? yes(1, null, "face-down for the opponent's turn")
                        : no("in Main Phase 2, after attacking");
            }
            default -> no("not a tier 2 sacrifice");
        };
    }

    /** The monster the opponent just Set, if that's the last thing they did. */
    static Card lastSetOfTheirs(Board board) {
        Card set = null;
        for (var m : board.recent()) {
            if (m instanceof com.ygoleague.duel.engine.Message.Move mv && mv.to().controller() != board.seat()
                    && mv.to().location() == LOCATION_MZONE && (mv.to().position() & POS_FACEDOWN) != 0)
                set = board.find(mv.to());
        }
        return set;
    }

    /** The bot's most valuable monster destroyed in battle this turn (in its Graveyard now), or null. */
    Card lostInBattle(Board board) {
        Card best = null;
        for (var m : board.recent()) {
            if (!(m instanceof com.ygoleague.duel.engine.Message.Move mv) || (mv.reason() & com.ygoleague.duel.engine.Message.REASON_BATTLE) == 0) continue;
            if (mv.from().controller() != board.seat() || mv.to().location() != LOCATION_GRAVE) continue;
            Card c = board.find(mv.to());
            if (c != null && c.isMonster() && (best == null || values.value(c) > values.value(best))) best = c;
        }
        return best;
    }

    // ---- 8. narrow use

    private CardRules.Verdict narrow(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        boolean main1 = board.myTurn() && board.phase() == MAIN1;
        boolean theirEnd = !board.myTurn() && board.phase() == END;
        boolean placed = self != null && self.faceUp() && a.card().location() == LOCATION_SZONE;
        long theirSet = board.opponent().spells().stream().limit(5).filter(c -> c != null && !c.faceUp()).count()
                + board.opponent().fieldMonsters().filter(c -> !c.faceUp()).count();
        return switch (code) {
            case DRAGONS_BEAD -> {
                if (board.chain().isEmpty() || board.chain().getLast().player() == board.seat()) yield no("on their Trap");
                List<CardRef> targets = CardRules.lastLinkTargets(board);
                Card dragon = targets == null ? null : targets.stream().map(board::find)
                        .filter(c -> c != null && c.controller() == board.seat() && c.faceUp() && (c.race() & RACE_DRAGON) != 0).findFirst().orElse(null);
                Card discard = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).min(Comparator.comparingInt(c -> deadWorth(c, board))).orElse(null);
                if (dragon == null || discard == null) yield no("no Dragon of the bot's targeted, or nothing to discard");
                int gain = values.value(dragon) - deadWorth(discard, board);
                yield gain > 0 ? yes(gain, null, "saves its Dragon") : no("worth " + gain);
            }
            case MIND_HAXORZ, SEAL_OF_THE_ANCIENTS -> {
                int lp = code == MIND_HAXORZ ? HAXORZ_LP : SEAL_LP;
                if (!main1 && !(response && board.myTurn() && board.phase() == MAIN1)) yield no("in the bot's Main Phase 1");
                if (theirSet == 0) yield no("nothing of theirs face-down to see");
                if (board.myLp() <= lp || !rules.lpSafe(lp, List.of(), 0, board)) yield no(lp + " LP into lethal range");
                yield yes(1, null, "sees their " + theirSet + " face-down cards");
            }
            case FRUITS_OF_KOZAKYS_STUDIES, SPELLBOOK_ORGANIZATION -> {
                if (board.me().deckCount() < 2) yield no("too few cards in the deck");
                boolean time = code == SPELLBOOK_ORGANIZATION ? board.myTurn() && board.phase() == MAIN2 : theirEnd;
                yield time ? yes(1, null, "orders its next draws") : no(code == SPELLBOOK_ORGANIZATION ? "in Main Phase 2" : "at their End Phase");
            }
            case FINAL_COUNTDOWN -> {
                if (!main) yield no("in the bot's Main Phase");
                if (board.myLp() <= FINAL_COUNTDOWN_LP || !rules.lpSafe(FINAL_COUNTDOWN_LP, List.of(), 0, board)) yield no("2000 LP into lethal range");
                boolean lock = board.me().fieldSpells().anyMatch(c -> c.faceUp() && rules.values().tags().effects(c.code()).stream()
                        .anyMatch(e -> e.does("cannot-attack") && "continuous".equals(e.when())));
                boolean harmless = values.attacksCost(board.opponent().fieldMonsters().toList(), board.me().fieldMonsters().toList(), board.myLp()) == 0;
                yield lock || harmless ? yes(1, null, "the bot holds the field: the countdown runs") : no("only while the bot holds the field");
            }
            case REVERSAL_QUIZ -> {
                if (!main) yield no("in the bot's Main Phase");
                int next = Values.damageNextTurn(board.opponent().fieldMonsters().toList(), 0);
                boolean loses = next >= board.myLp() && board.opponentLp() > board.myLp()
                        && board.me().fieldMonsters().noneMatch(c -> c.faceUp());
                yield loses ? yes(1, null, "desperation: it loses next turn anyway") : no("desperation only");
            }
            case LEVEL_CONVERSION_LAB -> {
                if (!main || rules.normalSummonUsed) yield no("in the bot's Main Phase, Normal Summon unused");
                long field = board.me().fieldMonsters().count();
                Card big = hand(board).filter(c -> c.level() >= 7 && (c.type() & (TYPE_FUSION | TYPE_RITUAL)) == 0 && field < 2)
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield big == null ? no("no Level 7 the field can't Tribute for") : yes(1, big.ref(), "a 4 in 6 to summon its " + big.attack());
            }
            case ROYAL_WRIT_OF_TAXATION -> board.opponentLp() <= ROYAL_WRIT_DAMAGE && board.myLp() > ROYAL_WRIT_DAMAGE
                    ? yes(1, null, "1000 is lethal to them, not to the bot") : no("only when 1000 is lethal to them alone");
            case SERIAL_SPELL -> {
                if (board.chain().isEmpty() || board.chain().getLast().player() != board.seat()) yield no("chained to the bot's own Normal Spell");
                int spell = board.chain().getLast().code();
                List<Card> rest = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).toList();
                boolean empty = rest.stream().allMatch(c -> deadWorth(c, board) == 0);
                int worth = rules.spellWorth(spell, board);
                yield empty && worth > 0 ? yes(worth, null, "doubles its Spell, the rest of the hand dead") : no("the hand still has cards to play");
            }
            case SPELL_RECLAMATION, TRAP_RECLAMATION -> {
                if (board.chain().isEmpty() || board.chain().getLast().player() != board.seat()) yield no("chained to the bot's own card");
                int card = board.chain().getLast().code();
                boolean worthy = values.tags().effects(card).stream().anyMatch(e -> e.removes() && !"own".equals(e.side())
                        || CardRules.family(e, code == SPELL_RECLAMATION ? "spell" : "trap") == CardRules.Family.DRAW_SEARCH);
                Card discard = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).min(Comparator.comparingInt(c -> deadWorth(c, board))).orElse(null);
                if (!worthy || discard == null) yield no("only on its removal or draws, for a lesser discard");
                yield deadWorth(discard, board) < Values.CARD ? yes(1, null, "keeps its removal or draws") : no("no lesser card to discard");
            }
            case SIMULTANEOUS_LOSS -> board.opponent().deckCount() <= 1 && board.me().deckCount() > 1
                    ? yes(Values.LETHAL, null, "leaves them no draw") : no("only when it leaves them no draw");
            case MONSTER_RECOVERY -> {
                if (!main) yield no("in the bot's Main Phase");
                List<Card> hand = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).toList();
                long dead = hand.stream().filter(c -> deadWorth(c, board) == 0).count();
                Card m = board.me().fieldMonsters().filter(c -> c.faceUp() && values.value(c) <= Values.CARD).findFirst().orElse(null);
                yield m != null && hand.size() > 0 && dead * 2 > hand.size() ? yes(1, m.ref(), dead + " of " + hand.size() + " cards dead")
                        : no("most of the hand is fine");
            }
            case HIDDEN_SPELLBOOK -> {
                List<Integer> spells = board.me().graveyard().stream().filter(Card::isSpell).map(c -> rules.spellWorth(c.code(), board))
                        .sorted(Comparator.reverseOrder()).limit(2).toList();
                boolean low = board.me().deckCount() <= 5;
                yield spells.size() == 2 && (low || spells.get(1) > Values.CARD) ? yes(1, null, low ? "a thin deck" : "two Spells worth more than a card")
                        : no("the deck is thick and its Spells ordinary");
            }
            case MIRACLE_DIG -> {
                if (!main) yield no("in the bot's Main Phase");
                boolean revival = board.me().hand().stream().anyMatch(c -> values.tags().effects(c.code()).stream()
                        .anyMatch(e -> CardRules.family(e, "spell") == CardRules.Family.REVIVAL));
                int banished = board.me().banished().stream().filter(Card::isMonster).mapToInt(values::value).max().orElse(0);
                int grave = board.me().graveyard().stream().filter(Card::isMonster).mapToInt(values::value).max().orElse(0);
                yield revival && banished > grave ? yes(banished - grave, null, "a better monster for its revival") : no("no revival that wants it");
            }
            case ALCHEMY_CYCLE -> {
                Card[] attack = CoverageRules.theirAttack(board);
                if (attack == null || attack[1] == null || !attack[1].faceUp() || !attack[1].inAttack()) yield no("on their attack on a monster of the bot's");
                boolean lost = attack[0].attack() > attack[1].attack();
                int damage = attack[0].attack();
                yield lost && damage < board.myLp() ? yes(1, null, "a draw for the monster it loses anyway") : no("the monster survives, or the damage is lethal");
            }
            case ALL_OUT_ATTACKS -> {
                int mine = board.me().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
                boolean beatsAll = board.opponent().fieldMonsters().allMatch(c -> c.faceUp() && c.attack() < mine);
                yield mine > 0 && beatsAll ? yes(1, null, "its strongest beats all of theirs") : no("its strongest doesn't beat all of theirs");
            }
            case GROUND_COLLAPSE -> board.opponent().fieldMonsters().count() >= 2 && main ? yes(1, null, "closes their empty zones")
                    : no("when they have two monsters");
            case CHAIN_MATERIAL -> {
                if (!board.myTurn() || board.phase() != MAIN2) yield no("in Main Phase 2");
                boolean fusion = board.me().hand().stream().anyMatch(c -> isFusionSpell(c.code()));
                int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
                boolean holds = board.me().extra().stream().anyMatch(c -> c.attack() > theirBest && c.attack() >= values.tags().nextTurnBaseline());
                yield fusion && holds ? yes(1, null, "a Fusion that holds the field") : no("no Fusion spell, or none that holds the field");
            }
            case ASSAULT_ON_GHQ, GUARD_PENALTY -> {
                if (code == GUARD_PENALTY) {
                    if (!main) yield no("in the bot's Main Phase");
                    Card m = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && CoverageTier3.inDanger(c, board)
                            && !CoverageTier3.inDanger(toDefense(c), board)).findFirst().orElse(null);
                    yield m == null ? no("no monster of the bot's about to go to Defense") : yes(1, m.ref(), "a draw for its change to Defense");
                }
                Card lost = board.me().fieldMonsters().filter(c -> c.faceUp() && rules.threatened(c, board)).findFirst().orElse(null);
                yield lost == null ? no("no monster of the bot's about to be lost") : yes(1, lost.ref(), "mills 2 with the monster lost anyway");
            }
            case DIMENSIONHOLE -> {
                if (!board.myTurn() || board.phase() != MAIN2) yield no("in Main Phase 2");
                Card saved = board.me().fieldMonsters().filter(c -> c.faceUp() && values.value(c) > Values.CARD && CoverageTier3.inDanger(c, board))
                        .max(Comparator.comparingInt(values::value)).orElse(null);
                yield saved == null ? no("no valuable monster in danger next turn") : yes(values.value(saved) - Values.CARD, saved.ref(), "keeps its best out of their reach");
            }
            case ECTOPLASMER -> {
                if (placed) {
                    Card best = board.me().fieldMonsters().filter(Card::faceUp).min(Comparator.comparingInt(values::value)).orElse(null);
                    yield best != null && best.attack() / 2 >= board.opponentLp() ? yes(Values.LETHAL, null, "lethal") : no("only when lethal");
                }
                int burn = board.me().fieldMonsters().filter(Card::faceUp).mapToInt(c -> Math.max(0, rules.originalAttack(c)) / 2).max().orElse(0);
                yield main && burn >= board.opponentLp() ? yes(Values.LETHAL, null, "its End Phase burn is lethal") : no("only when its burn is lethal");
            }
            case SECRET_OF_THE_BANDIT -> {
                if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) yield no("in the bot's Main Phase 1");
                List<Card> theirs = board.opponent().fieldMonsters().toList();
                Card dealer = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                        .filter(c -> theirs.isEmpty() || theirs.stream().anyMatch(t -> t.faceUp() && t.inAttack() && c.attack() > t.attack()))
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield dealer == null || board.opponent().handCount() == 0 ? no("no monster that deals battle damage")
                        : yes(1, dealer.ref(), "a discard for its battle damage");
            }
            default -> no("not a tier 2 narrow card");
        };
    }

    // ---- helpers

    /** A card in hand as a cost: a monster its better stat, a card the bot can't use (dead, bluff) nothing, else a card. */
    int deadWorth(Card c, Board board) {
        if (c.code() == 0) return Values.CARD;
        if (coverage.tier3.dead(c, board) || TABLE.get(c.code()) == Cover.BLUFF) return 0;
        return handWorth(c);
    }

    private int handWorth(Card c) {
        return c.isMonster() ? Math.max(Values.CARD, Math.max(c.attack(), c.defense())) : Values.CARD;
    }

    private static boolean sameRef(CardRef a, CardRef b) {
        return a.controller() == b.controller() && (a.location() & 0x7f) == (b.location() & 0x7f) && a.sequence() == b.sequence();
    }

    private static CardRules.Verdict yes(int gain, CardRef target, String why) {
        return new CardRules.Verdict(gain, target, why);
    }

    private static CardRules.Verdict no(String why) {
        return CardRules.Verdict.no(why);
    }

    /**
     * The order the bot puts its next draws in (Fruits of Kozaky's Studies, Spellbook Organization): a monster first
     * when it has none on the field, removal when they have a threat, else the most valuable. {@code sorted} is the
     * cards from the top down; returns each card's new place (0 the top), as the core reads the answer.
     */
    int[] drawOrder(List<Card> top, Board board) {
        boolean noMonster = board.me().fieldMonsters().noneMatch(Card::faceUp);
        boolean threat = board.opponent().fieldMonsters().anyMatch(c -> rules.threatens(c, board));
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < top.size(); i++) order.add(i);
        java.util.function.ToIntFunction<Card> score = c -> {
            int v = c.isMonster() ? Math.max(Values.CARD, Math.max(c.attack(), c.defense())) : Math.max(Values.CARD, rules.spellWorth(c.code(), board));
            if (noMonster && c.isMonster()) v += 10 * Values.CARD;
            boolean removal = values.tags().effects(c.code()).stream().anyMatch(e -> e.removes() && !"own".equals(e.side()));
            if (threat && removal) v += 5 * Values.CARD;
            return v;
        };
        order.sort(Comparator.comparingInt((Integer i) -> score.applyAsInt(top.get(i))).reversed());
        int[] place = new int[top.size()];
        for (int p = 0; p < order.size(); p++) place[order.get(p)] = p;
        return place;
    }
}
