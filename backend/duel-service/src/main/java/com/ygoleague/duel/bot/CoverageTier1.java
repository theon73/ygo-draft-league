package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.CoverageRules.Cover;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;
import static java.util.Map.entry;

/**
 * The tier 1 review (YGO-185): Theo's decisions on the last 268 cards the coverage report left on the generic fallback,
 * in the ten groups of docs/bot-card-rules.md, "Coverage review: tier 1". Like {@link CoverageTier2}, only cards no
 * family rule judges come here, through {@link CoverageRules}. Most are archetype pieces that the engine only offers
 * when their archetype is on the field, so a verdict here weighs what the card does, not whether it can be played.
 * No card is left dead: the narrow ones have their one good moment, the rest are Set as bluffs.
 */
final class CoverageTier1 {

    static final int A_CELL_BREEDING_DEVICE = 34541863, A_CELL_INCUBATOR = 64163367, A_CELL_SCATTER_BURST = 73262676, SEVEN = 67048711,
            EIGHT_CLAWS_SCORPION = 14261867, A_DEAL_WITH_DARK_RULER = 6850209, ABYSSAL_DESIGNATOR = 89801755,
            AMAZONESS_SPELLCASTER = 81325903, AN_UNFORTUNATE_REPORT = 19763315, ANCIENT_GEAR_FACTORY = 30435145, ANCIENT_LAMP = 54912977,
            ARCHFIENDS_OATH = 22796548, ARSENAL_ROBBER = 55348096, ATTACK_REFLECTOR_UNIT = 91989718, BATTLE_SCARRED = 94463200,
            BEAST_SOUL_SWAP = 35149085, BIG_EVOLUTION_PILL = 84808313, BIG_WAVE_SMALL_WAVE = 51562916, BLACK_DRAGONS_CHICK = 36262024,
            BLACK_ILLUSION_RITUAL = 41426869, BLACK_LUSTER_RITUAL = 55761792, BLACK_MAGIC_RITUAL = 76792184, BLAZE_ACCELERATOR = 69537999,
            BOSS_RUSH = 66947414, BRAINWASHING_BEAM = 59258334, BRANCH = 30548775, BREAKTHROUGH = 96218085, BUBBLE_CRASH = 61622107,
            BUBBLE_ILLUSION = 80075749, BUBBLE_SHUFFLE = 61968753, BYROAD_SACRIFICE = 36935434, CARD_SHUFFLE = 12183332,
            CHAIN_SUMMONING = 9952083, CHARM_OF_SHABTI = 50412166, CHECKMATE = 69313735, CHRYSALIS_CHICKY = 17363041,
            CHRYSALIS_DOLPHIN = 42682609, CHRYSALIS_LARVA = 16241441, CHRYSALIS_MOLE = 42239546, CHRYSALIS_PANTAIL = 43751755,
            CHRYSALIS_PINNY = 29246354, COCOON_REBIRTH = 43644025, COMBINATION_ATTACK = 8964854, COMMENCEMENT_DANCE = 43417563,
            COMMON_SOUL = 14772491, CONTACT = 16616620, CONTACT_OUT = 69270537, CONTRACT_WITH_EXODIA = 33244944,
            CONTRACT_WITH_THE_DARK_MASTER = 96420087, CONVERT_CONTACT = 82639107, CORRUPTION_CELL_A = 2561846, COUNTER_CLEANER = 38834303,
            COUNTER_GEM = 11136371, CROP_CIRCLES = 24082387, CRYSTAL_BEACON = 95326659, CRYSTAL_BEAST_COBALT_EAGLE = 21698716,
            CRYSTAL_BLESSING = 35486099, CRYSTAL_PAIR = 47121070, CRYSTAL_PROMISE = 8275702, CRYSTAL_TREE = 47408488,
            CURSE_OF_THE_MASKED_BEAST = 94377247, CYBER_SUMMON_BLASTER = 63477921, CYBERDARK_IMPACT = 80033124,
            CYBERNETIC_HIDDEN_TECHNOLOGY = 92773018, D_SHIELD = 62868900, D_SPIRIT = 89899996, D_TRIBE = 2833249, DARK_COFFIN = 1804528,
            DARK_CURE = 3701074, DARK_SCORPION_COMBINATION = 20858318, DARK_WORLD_GRIMOIRE = 61623148, DEFENSIVE_TACTICS = 28877100,
            DEGENERATE_CIRCUIT = 36995273, DESROOK_ARCHFIEND = 72192100, DESTINY_BOARD = 94212438, DESTINY_HERO_MALICIOUS = 9411399,
            DESTINY_SIGNAL = 35464895, DESTRUCTION_OF_DESTINY = 62980542, DESTRUCTIVE_DRAW = 77859858, DIMENSION_DISTORTION = 95194279,
            DORIADOS_BLESSING = 23965037, DOUBLE_TAG_TEAM = 67223587, DRAGON_CAPTURE_JAR = 50045299, DRAMATIC_RESCUE = 80193355,
            DREADSCYTHE_HARVESTER = 66973070, ELEGANT_EGOTIST = 90219263, EMBLEM_OF_THE_AWAKENING = 9845733, END_OF_THE_WORLD = 8198712,
            ENERVATING_MIST = 26022485, ETERNAL_DREAD = 35787450, EXHAUSTING_SPELL = 95451366, FAIRY_GUARDIAN = 22419772,
            FAKE_HERO = 78387742, FAKE_TRAP = 3027001, FEATHER_SHOT = 19394153, FIFTH_HOPE = 55428811,
            FINAL_RITUAL_OF_THE_ANCIENTS = 60369732, FINE = 92595643, FOG_CONTROL = 63741331, FORMATION_UNION = 26931058,
            FORTRESS_WHALES_OATH = 77454922, GARMA_SWORD_OATH = 78577570, GIANT_AXE_MUMMY = 78266168, GIFT_CARD = 39526584,
            GLADIATOR_BEASTS_RESPITE = 98891840, GLADIATORS_RETURN = 24285858, GODDESS_OF_WHIM = 67959180,
            GOOD_GOBLIN_HOUSEKEEPING = 9744376, GREED = 89405199, HAMBURGER_RECIPE = 80811661, HAND_OF_NEPHTHYS = 98446407,
            HEAVY_SLUMP = 52417194, HERO_COUNTERATTACK = 19024706, HERO_FLASH = 191749, HERO_MEDAL = 10489311, HERO_RING = 26647858,
            HERO_SIGNAL = 22020907, HIEROGLYPH_LITHOGRAPH = 10248192, HUMAN_WAVE_TACTICS = 30353551, HUNTING_INSTINCT = 11925569,
            INCANDESCENT_ORDEAL = 33031674, INFERNO_RECKLESS_SUMMON = 12247206, INSECT_IMITATION = 96965364,
            INTRODUCTION_TO_GALLANTRY = 69091732, JADE_INSECT_WHISTLE = 95214051, JAM_DEFENDER = 21558682, JAVELIN_BEETLE_PACT = 41182875,
            JUDGMENT_OF_THE_DESERT = 4869446, JUDGMENT_OF_THE_PHARAOH = 55948544, KAIBAMAN = 34627841, KAMINOTE_BLOW = 97570038,
            KAZEJIN = 62340868, KIRYU = 84814897, KOZAKYS_SELF_DESTRUCT_BUTTON = 21908319, LEVEL_UP = 25290459,
            LIFE_ABSORBING_MACHINE = 14318794, LIFE_EQUALIZER = 17178486, LUCKY_CLOUD = 82760689, MACHINE_DUPLICATION = 63995093,
            MAGNET_CIRCLE_LV2 = 94940436, MARSHMALLON_GLASSES = 66865880, MESMERIC_CONTROL = 48642904, METAL_DETECTOR = 75646520,
            MINOR_GOBLIN_OFFICIAL = 1918087, MIRACLE_FUSION = 45906428, MIRACULOUS_DESCENT = 80551130, MOKEY_MOKEY_SMACKDOWN = 1965724,
            MORALE_BOOST = 93671934, MULTIPLICATION_OF_ANTS = 22493811, MUSTERING_OF_THE_DARK_SCORPIONS = 68191243,
            MYSTIC_PROBE = 49251811, NEX = 81913510, NARROW_PASS = 40172183, NATURAL_DISASTER = 18158397, NEO_SPACE = 42015635,
            NEXT_TO_BE_LOST = 7076131, NINJITSU_ART_OF_DECOY = 89628781, NINJITSU_ART_OF_TRANSFORMATION = 70861343,
            NON_AGGRESSION_AREA = 76848240, NOVOXS_PRAYER = 43694075, OJAMAGIC = 24643836, OTHERWORLD_THE_A_ZONE = 60946968,
            PALADIN_OF_WHITE_DRAGON = 73398797, PENALTY_GAME = 967928, PHANTASMAL_MARTYRS = 93224848, PHARAOHS_TREASURE = 63571750,
            PIKERUS_CIRCLE_OF_ENCHANTMENT = 74270067, PIKERUS_SECOND_SIGHT = 58015506, PITCH_BLACK_POWER_STONE = 34029630,
            POT_OF_GENEROSITY = 70278545, POWER_CAPSULE = 54289683, PREPARE_TO_STRIKE_BACK = 4483989, PRIMAL_SEED = 23701465,
            PROTECTIVE_SOUL_AILIN = 11678191, PYRAMID_OF_LIGHT = 53569894, PYRO_CLOCK_OF_DESTINY = 1082946, RAIN_STORM = 45653036,
            RAINBOW_DARK_DRAGON = 79407975, RAINBOW_DRAGON = 79856792, RARE_VALUE = 60876124, RAY_OF_HOPE = 82529174, RECYCLE = 96316857,
            RELEASE_RESTRAINT = 75417459, RELEASE_FROM_STONE = 26956670, REMOVE_BRAINWASHING = 94739788, RESPECT_PLAY = 8951260,
            RETURN_OF_THE_DOOMED = 19827717, REVERSE_TRAP = 77622396, REVERSE_OF_NEOS = 18302224, REVIVAL_OF_DOKURORIDER = 31066283,
            REVOKE_FUSION = 49469105, RISE_OF_THE_SNAKE_DEITY = 16067089, ROLL_OUT = 91597389, RUTHLESS_DENIAL = 73148972,
            SAGES_STONE = 13604200, SANGA_OF_THE_THUNDER = 25955164, SECOND_GOBLIN = 19086954, SEISMIC_SHOCKWAVE = 79569173,
            SELF_DESTRUCT_BUTTON = 57585212, SENET_SWITCH = 63394872, SHADOW_OF_EYES = 58621589, SHIENS_CASTLE_OF_MIST = 11102908,
            SHINATOS_ARK = 60365591, SKYSCRAPER = 63035430, SKYSCRAPER_2 = 47596607, SNAKE_RAIN = 17189677, SNAKE_WHISTLE = 81791932,
            SOLOMONS_LAWBOOK = 23471572, SOUL_DEMOLITION = 76297408, SOUL_DEVOURING_BAMBOO_SWORD = 51670553, SPATIAL_COLLAPSE = 20644748,
            SPELL_CALLING = 41160595, SPELL_CHRONICLE = 74402414, SPELL_ECONOMICS = 4259068, SPIRAL_SPEAR_STRIKE = 49328340,
            SPIRIT_ELIMINATION = 69832741, SPIRIT_MESSAGE_A = 94772232, SPIRIT_MESSAGE_I = 31893528, SPIRIT_MESSAGE_L = 30170981,
            SPIRIT_MESSAGE_N = 67287533, SPIRITUAL_ENERGY_SETTLE_MACHINE = 99173029, STATUE_OF_THE_WICKED = 65810489,
            SUCCESS_PROBABILITY_0 = 6859683, SUIJIN = 98434877, SUMMON_CLOUD = 55375684, SUPER_DOUBLE_SUMMON = 26120084,
            SUPER_REJUVENATION = 27770341, SUPER_ROBOLADY = 75923050, SUPER_ROBOYAROU = 1412158, SWIFT_SAMURAI_STORM = 71934924,
            SWIFTSTRIKE_ARMOR = 84613836, SYNTHESIS_SPELL = 72446038, TAIL_SWIPE = 83682725, TALISMAN_OF_SPELL_SEALING = 71983925,
            TALISMAN_OF_TRAP_SEALING = 19312169, TEST_TIGER = 92373006, THE_CHEERFUL_COFFIN = 41142615, THE_EYE_OF_TRUTH = 34694160,
            THE_FIRST_SARCOPHAGUS = 31076103, GRAVEYARD_IN_THE_FOURTH_DIMENSION = 88089103, THE_INEXPERIENCED_SPY = 81820689,
            LEAGUE_OF_UNIFORM_NOMENCLATURE = 55008284, LITTLE_SWORDSMAN_OF_AILE = 25109950, THE_MASK_OF_REMNANTS = 22610082,
            THE_REGULATION_OF_TRIBE = 296499, THE_SECOND_SARCOPHAGUS = 4081094, THE_THIRD_SARCOPHAGUS = 78697395, TIMIDITY = 40350910,
            TOON_DEFENSE = 43509019, TOON_WORLD = 15259703, TRANSCENDENT_WINGS = 25573054, TRANSMIGRATION_BREAK = 66100045,
            TRI_BLAZE_ACCELERATOR = 21420702, TRIANGLE_POWER = 32298781, TURTLE_OATH = 76806714, TWO_PRONGED_ATTACK = 83887306,
            TYPE_ZERO_MAGIC_CRUSHER = 21237481, ULTRA_EVOLUTION_PILL = 22431243, VEHICROID_CONNECTION_ZONE = 23299957,
            VENOM_SWAMP = 54306223, VOLCANIC_RECHARGE = 33725271, WHITE_DRAGON_RITUAL = 9786492, WHITE_HOLE = 43487744,
            WILD_FIRE = 68815401, WINGED_MINION = 89258225, WONDER_GARAGE = 50684552, WORLD_SUPPRESSION = 12253117, ZERA_RITUAL = 81756897;

    /** The monsters the tier 1 summon cards name, with their printed ATK in {@link #NAMED_ATTACK}. */
    static final int BERSERK_DRAGON = 85605684, LA_JINN = 97590747, RED_EYES = 74677422, BLUE_EYES = 89631139, DARK_MAGICIAN = 46986414,
            EXODIA_NECROSS = 12600382, GEARFRIED_THE_IRON_KNIGHT = 423705, GEARFRIED_THE_SWORDMASTER = 57046845,
            SACRED_PHOENIX = 61441708, CYBER_DRAGON = 70095154, TERRORKING_ARCHFIEND = 35975813, ELEMENTAL_HERO_AVIAN = 21844576,
            REVIVAL_JAM = 31709826, CLOCK_TOWER_PRISON = 75041269, BAD_REACTION_TO_SIMOCHI = 40633297, FINAL_COUNTDOWN = 95308449,
            SWORDS_OF_REVEALING_LIGHT = 72302403, STAMPING_DESTRUCTION = 81385346, VENNOMINAGA = 8062132, VENNOMINON = 72677437;

    private static final Map<Integer, Integer> NAMED_ATTACK = Map.of(BERSERK_DRAGON, 3500, LA_JINN, 1800, RED_EYES, 2400,
            BLUE_EYES, 3000, DARK_MAGICIAN, 2500, EXODIA_NECROSS, 1800, GEARFRIED_THE_SWORDMASTER, 2600, SACRED_PHOENIX, 2400);

    static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_FUSION = 0x40, TYPE_RITUAL = 0x80, TYPE_SPIRIT = 0x200,
            TYPE_UNION = 0x400, TYPE_TOON = 0x400000, TYPE_CONTINUOUS = 0x20000, TYPE_FIELD = CardRules.TYPE_FIELD,
            TYPE_EQUIP = CardRules.TYPE_EQUIP;
    static final long RACE_FAIRY = 0x4, RACE_FIEND = 0x8, RACE_MACHINE = 0x20, RACE_AQUA = 0x40, RACE_PYRO = 0x80, RACE_ROCK = 0x100,
            RACE_WINGEDBEAST = 0x200, RACE_INSECT = 0x800, RACE_DRAGON = 0x2000, RACE_BEAST = 0x4000, RACE_DINOSAUR = 0x10000,
            RACE_REPTILE = 0x80000;
    static final int WATER = 0x2, DARK = 0x20;
    /** EDOPro's counters: a Spell Counter, an A-Counter. */
    static final int COUNTER_SPELL = 0x1, COUNTER_A = 0xe;

    static final int ABYSSAL_LP = 1000, OATH_LP = 500, CARD_SHUFFLE_LP = 300, TOON_WORLD_LP = 1000, SOUL_DEMOLITION_LP = 500,
            WILD_FIRE_LP = 500, DEGENERATE_LP = 500, CRYSTAL_TREE_COUNTERS = 2, SCORPION_HIT = 400, CRUSHER_DAMAGE = 500,
            PIKERU_DAMAGE = CoverageTier3.RAINBOW_LIFE_DAMAGE, TACTICS_DAMAGE = 1000, COUNTER_GEM_LEAST = 3;

    /** Theo's decisions (2026-12-14, all as recommended), by passcode. */
    static final Map<Integer, Cover> TABLE = Map.ofEntries(
            // 1. Fine whenever offered: summons offered only when they apply, battle and chain responses, one-sided
            // cards, knowledge of their hand (YGO-184), draws and plus cards.
            entry(HERO_SIGNAL, Cover.WHENEVER), entry(DESTINY_SIGNAL, Cover.WHENEVER), entry(BYROAD_SACRIFICE, Cover.WHENEVER),
            entry(SNAKE_WHISTLE, Cover.WHENEVER), entry(DOUBLE_TAG_TEAM, Cover.WHENEVER), entry(REVERSE_OF_NEOS, Cover.WHENEVER),
            entry(RISE_OF_THE_SNAKE_DEITY, Cover.WHENEVER), entry(HUNTING_INSTINCT, Cover.WHENEVER), entry(DESROOK_ARCHFIEND, Cover.WHENEVER),
            entry(DESTINY_HERO_MALICIOUS, Cover.WHENEVER), entry(BRANCH, Cover.WHENEVER), entry(CRYSTAL_PAIR, Cover.WHENEVER),
            entry(SEISMIC_SHOCKWAVE, Cover.WHENEVER), entry(HERO_COUNTERATTACK, Cover.WHENEVER), entry(KAZEJIN, Cover.WHENEVER),
            entry(SUIJIN, Cover.WHENEVER), entry(SANGA_OF_THE_THUNDER, Cover.WHENEVER), entry(WHITE_HOLE, Cover.WHENEVER),
            entry(FAKE_TRAP, Cover.WHENEVER), entry(MINOR_GOBLIN_OFFICIAL, Cover.WHENEVER), entry(INTRODUCTION_TO_GALLANTRY, Cover.WHENEVER),
            entry(HEAVY_SLUMP, Cover.WHENEVER), entry(PENALTY_GAME, Cover.WHENEVER), entry(SUCCESS_PROBABILITY_0, Cover.WHENEVER),
            entry(A_CELL_BREEDING_DEVICE, Cover.WHENEVER), entry(CORRUPTION_CELL_A, Cover.WHENEVER), entry(A_CELL_INCUBATOR, Cover.WHENEVER),
            entry(OJAMAGIC, Cover.WHENEVER), entry(PIKERUS_SECOND_SIGHT, Cover.WHENEVER), entry(THE_INEXPERIENCED_SPY, Cover.WHENEVER),
            entry(GLADIATOR_BEASTS_RESPITE, Cover.WHENEVER), entry(GLADIATORS_RETURN, Cover.WHENEVER), entry(FIFTH_HOPE, Cover.WHENEVER),
            entry(CONVERT_CONTACT, Cover.WHENEVER), entry(GOOD_GOBLIN_HOUSEKEEPING, Cover.WHENEVER), entry(RARE_VALUE, Cover.WHENEVER),
            entry(CRYSTAL_BLESSING, Cover.WHENEVER), entry(PHARAOHS_TREASURE, Cover.WHENEVER),
            // Eternal Dread is in group 1 too, but only on the bot's own Clock Tower Prison.
            entry(ETERNAL_DREAD, Cover.NARROW),
            // 2. Archetype supports: placed whenever, never over the bot's own Field Spell; some with a check.
            entry(NEO_SPACE, Cover.SUPPORT), entry(SKYSCRAPER, Cover.SUPPORT), entry(SKYSCRAPER_2, Cover.SUPPORT),
            entry(SHIENS_CASTLE_OF_MIST, Cover.SUPPORT), entry(OTHERWORLD_THE_A_ZONE, Cover.SUPPORT), entry(SWIFT_SAMURAI_STORM, Cover.SUPPORT),
            entry(SWIFTSTRIKE_ARMOR, Cover.SUPPORT), entry(SPIRAL_SPEAR_STRIKE, Cover.SUPPORT), entry(MOKEY_MOKEY_SMACKDOWN, Cover.SUPPORT),
            entry(DARK_WORLD_GRIMOIRE, Cover.SUPPORT), entry(HUMAN_WAVE_TACTICS, Cover.SUPPORT), entry(CYBER_SUMMON_BLASTER, Cover.SUPPORT),
            entry(NATURAL_DISASTER, Cover.SUPPORT), entry(PYRAMID_OF_LIGHT, Cover.SUPPORT), entry(CRYSTAL_TREE, Cover.SUPPORT),
            entry(PITCH_BLACK_POWER_STONE, Cover.SUPPORT), entry(RECYCLE, Cover.SUPPORT), entry(SEVEN, Cover.SUPPORT),
            entry(DESTINY_BOARD, Cover.SUPPORT), entry(THE_FIRST_SARCOPHAGUS, Cover.SUPPORT), entry(MARSHMALLON_GLASSES, Cover.SUPPORT),
            entry(BATTLE_SCARRED, Cover.SUPPORT), entry(SOUL_DEVOURING_BAMBOO_SWORD, Cover.SUPPORT), entry(LIFE_ABSORBING_MACHINE, Cover.SUPPORT),
            entry(SPELL_ECONOMICS, Cover.SUPPORT), entry(TOON_WORLD, Cover.SUPPORT), entry(SPIRITUAL_ENERGY_SETTLE_MACHINE, Cover.SUPPORT),
            // 3. Locks, only when they cost the opponent more.
            entry(BUBBLE_CRASH, Cover.LOCK), entry(SPATIAL_COLLAPSE, Cover.LOCK), entry(NARROW_PASS, Cover.LOCK), entry(TIMIDITY, Cover.LOCK),
            entry(TALISMAN_OF_SPELL_SEALING, Cover.LOCK), entry(TALISMAN_OF_TRAP_SEALING, Cover.LOCK), entry(GREED, Cover.LOCK),
            entry(MORALE_BOOST, Cover.LOCK), entry(DEGENERATE_CIRCUIT, Cover.LOCK), entry(VENOM_SWAMP, Cover.LOCK),
            entry(SOUL_DEMOLITION, Cover.LOCK), entry(TRANSMIGRATION_BREAK, Cover.LOCK), entry(DRAGON_CAPTURE_JAR, Cover.LOCK),
            entry(THE_REGULATION_OF_TRIBE, Cover.LOCK), entry(NON_AGGRESSION_AREA, Cover.LOCK), entry(ABYSSAL_DESIGNATOR, Cover.LOCK),
            entry(THE_EYE_OF_TRUTH, Cover.LOCK), entry(RESPECT_PLAY, Cover.LOCK), entry(METAL_DETECTOR, Cover.LOCK),
            entry(MYSTIC_PROBE, Cover.LOCK), entry(WORLD_SUPPRESSION, Cover.LOCK), entry(JUDGMENT_OF_THE_PHARAOH, Cover.LOCK),
            // 4. Position and attack stoppers, battle responses.
            entry(SHADOW_OF_EYES, Cover.POSITION_STOP), entry(MESMERIC_CONTROL, Cover.POSITION_STOP), entry(DEFENSIVE_TACTICS, Cover.POSITION_STOP),
            entry(D_SHIELD, Cover.POSITION_STOP), entry(NINJITSU_ART_OF_DECOY, Cover.POSITION_STOP), entry(CHARM_OF_SHABTI, Cover.POSITION_STOP),
            entry(HERO_RING, Cover.POSITION_STOP), entry(JAM_DEFENDER, Cover.POSITION_STOP), entry(TOON_DEFENSE, Cover.POSITION_STOP),
            entry(CYBERNETIC_HIDDEN_TECHNOLOGY, Cover.POSITION_STOP), entry(DRAMATIC_RESCUE, Cover.POSITION_STOP),
            entry(PIKERUS_CIRCLE_OF_ENCHANTMENT, Cover.POSITION_STOP), entry(REVERSE_TRAP, Cover.POSITION_STOP),
            entry(PREPARE_TO_STRIKE_BACK, Cover.POSITION_STOP),
            // 5. Battle tricks and boosts (rule 7), direct attacks, Union monsters, monsters that turn face-down.
            entry(AMAZONESS_SPELLCASTER, Cover.BOOST), entry(BREAKTHROUGH, Cover.BOOST), entry(CHECKMATE, Cover.BOOST),
            entry(COMBINATION_ATTACK, Cover.BOOST), entry(FEATHER_SHOT, Cover.BOOST), entry(DREADSCYTHE_HARVESTER, Cover.BOOST),
            entry(LITTLE_SWORDSMAN_OF_AILE, Cover.BOOST), entry(WINGED_MINION, Cover.BOOST), entry(KAMINOTE_BLOW, Cover.BOOST),
            entry(TRIANGLE_POWER, Cover.BOOST), entry(POWER_CAPSULE, Cover.BOOST), entry(GODDESS_OF_WHIM, Cover.BOOST), entry(KIRYU, Cover.BOOST),
            entry(DARK_SCORPION_COMBINATION, Cover.BOOST), entry(SUPER_ROBOLADY, Cover.BOOST), entry(SUPER_ROBOYAROU, Cover.BOOST),
            entry(RAINBOW_DRAGON, Cover.BOOST), entry(RAINBOW_DARK_DRAGON, Cover.BOOST), entry(SECOND_GOBLIN, Cover.BOOST),
            entry(PROTECTIVE_SOUL_AILIN, Cover.BOOST), entry(EIGHT_CLAWS_SCORPION, Cover.BOOST), entry(GIANT_AXE_MUMMY, Cover.BOOST),
            // 6. Summon cards: the summon rule.
            entry(A_DEAL_WITH_DARK_RULER, Cover.SUMMON_SPELL), entry(ANCIENT_LAMP, Cover.SUMMON_SPELL), entry(ATTACK_REFLECTOR_UNIT, Cover.SUMMON_SPELL),
            entry(BEAST_SOUL_SWAP, Cover.SUMMON_SPELL), entry(BIG_WAVE_SMALL_WAVE, Cover.SUMMON_SPELL), entry(BLACK_DRAGONS_CHICK, Cover.SUMMON_SPELL),
            entry(BUBBLE_SHUFFLE, Cover.SUMMON_SPELL), entry(CHRYSALIS_CHICKY, Cover.SUMMON_SPELL), entry(CHRYSALIS_DOLPHIN, Cover.SUMMON_SPELL),
            entry(CHRYSALIS_LARVA, Cover.SUMMON_SPELL), entry(CHRYSALIS_MOLE, Cover.SUMMON_SPELL), entry(CHRYSALIS_PANTAIL, Cover.SUMMON_SPELL),
            entry(CHRYSALIS_PINNY, Cover.SUMMON_SPELL), entry(COCOON_REBIRTH, Cover.SUMMON_SPELL), entry(COMMON_SOUL, Cover.SUMMON_SPELL),
            entry(CONTACT, Cover.SUMMON_SPELL), entry(CONTACT_OUT, Cover.SUMMON_SPELL), entry(CONTRACT_WITH_EXODIA, Cover.SUMMON_SPELL),
            entry(CRYSTAL_BEACON, Cover.SUMMON_SPELL), entry(CRYSTAL_PROMISE, Cover.SUMMON_SPELL), entry(D_SPIRIT, Cover.SUMMON_SPELL),
            entry(DIMENSION_DISTORTION, Cover.SUMMON_SPELL), entry(ELEGANT_EGOTIST, Cover.SUMMON_SPELL), entry(HAND_OF_NEPHTHYS, Cover.SUMMON_SPELL),
            entry(HERO_FLASH, Cover.SUMMON_SPELL), entry(INSECT_IMITATION, Cover.SUMMON_SPELL), entry(KAIBAMAN, Cover.SUMMON_SPELL),
            entry(LEVEL_UP, Cover.SUMMON_SPELL), entry(MACHINE_DUPLICATION, Cover.SUMMON_SPELL), entry(MAGNET_CIRCLE_LV2, Cover.SUMMON_SPELL),
            entry(MULTIPLICATION_OF_ANTS, Cover.SUMMON_SPELL), entry(MUSTERING_OF_THE_DARK_SCORPIONS, Cover.SUMMON_SPELL), entry(NEX, Cover.SUMMON_SPELL),
            entry(PALADIN_OF_WHITE_DRAGON, Cover.SUMMON_SPELL), entry(PHANTASMAL_MARTYRS, Cover.SUMMON_SPELL), entry(RELEASE_RESTRAINT, Cover.SUMMON_SPELL),
            entry(REVOKE_FUSION, Cover.SUMMON_SPELL), entry(SAGES_STONE, Cover.SUMMON_SPELL), entry(SUMMON_CLOUD, Cover.SUMMON_SPELL),
            entry(TEST_TIGER, Cover.SUMMON_SPELL), entry(LEAGUE_OF_UNIFORM_NOMENCLATURE, Cover.SUMMON_SPELL),
            entry(INFERNO_RECKLESS_SUMMON, Cover.SUMMON_SPELL), entry(TRANSCENDENT_WINGS, Cover.SUMMON_SPELL), entry(ULTRA_EVOLUTION_PILL, Cover.SUMMON_SPELL),
            entry(NINJITSU_ART_OF_TRANSFORMATION, Cover.SUMMON_SPELL), entry(CROP_CIRCLES, Cover.SUMMON_SPELL), entry(FAKE_HERO, Cover.SUMMON_SPELL),
            entry(FORMATION_UNION, Cover.SUMMON_SPELL), entry(ROLL_OUT, Cover.SUMMON_SPELL), entry(MIRACULOUS_DESCENT, Cover.SUMMON_SPELL),
            entry(RELEASE_FROM_STONE, Cover.SUMMON_SPELL), entry(BIG_EVOLUTION_PILL, Cover.SUMMON_SPELL), entry(ANCIENT_GEAR_FACTORY, Cover.SUMMON_SPELL),
            entry(CHAIN_SUMMONING, Cover.SUMMON_SPELL), entry(SUPER_DOUBLE_SUMMON, Cover.SUMMON_SPELL), entry(CYBERDARK_IMPACT, Cover.SUMMON_SPELL),
            entry(MIRACLE_FUSION, Cover.SUMMON_SPELL), entry(VEHICROID_CONNECTION_ZONE, Cover.SUMMON_SPELL),
            entry(BLACK_ILLUSION_RITUAL, Cover.SUMMON_SPELL), entry(BLACK_LUSTER_RITUAL, Cover.SUMMON_SPELL), entry(BLACK_MAGIC_RITUAL, Cover.SUMMON_SPELL),
            entry(COMMENCEMENT_DANCE, Cover.SUMMON_SPELL), entry(CONTRACT_WITH_THE_DARK_MASTER, Cover.SUMMON_SPELL),
            entry(CURSE_OF_THE_MASKED_BEAST, Cover.SUMMON_SPELL), entry(DORIADOS_BLESSING, Cover.SUMMON_SPELL),
            entry(EMBLEM_OF_THE_AWAKENING, Cover.SUMMON_SPELL), entry(END_OF_THE_WORLD, Cover.SUMMON_SPELL),
            entry(FINAL_RITUAL_OF_THE_ANCIENTS, Cover.SUMMON_SPELL), entry(FORTRESS_WHALES_OATH, Cover.SUMMON_SPELL),
            entry(GARMA_SWORD_OATH, Cover.SUMMON_SPELL), entry(HAMBURGER_RECIPE, Cover.SUMMON_SPELL), entry(INCANDESCENT_ORDEAL, Cover.SUMMON_SPELL),
            entry(JAVELIN_BEETLE_PACT, Cover.SUMMON_SPELL), entry(NOVOXS_PRAYER, Cover.SUMMON_SPELL), entry(REVIVAL_OF_DOKURORIDER, Cover.SUMMON_SPELL),
            entry(SHINATOS_ARK, Cover.SUMMON_SPELL), entry(SYNTHESIS_SPELL, Cover.SUMMON_SPELL), entry(TURTLE_OATH, Cover.SUMMON_SPELL),
            entry(WHITE_DRAGON_RITUAL, Cover.SUMMON_SPELL), entry(ZERA_RITUAL, Cover.SUMMON_SPELL),
            // 7. Effects with a sacrifice, by their family rule.
            entry(BLAZE_ACCELERATOR, Cover.SACRIFICE), entry(TRI_BLAZE_ACCELERATOR, Cover.SACRIFICE), entry(RAIN_STORM, Cover.SACRIFICE),
            entry(TWO_PRONGED_ATTACK, Cover.SACRIFICE), entry(TAIL_SWIPE, Cover.SACRIFICE), entry(A_CELL_SCATTER_BURST, Cover.SACRIFICE),
            entry(FOG_CONTROL, Cover.SACRIFICE), entry(WILD_FIRE, Cover.SACRIFICE), entry(BRAINWASHING_BEAM, Cover.SACRIFICE),
            entry(RUTHLESS_DENIAL, Cover.SACRIFICE), entry(TYPE_ZERO_MAGIC_CRUSHER, Cover.SACRIFICE), entry(PRIMAL_SEED, Cover.SACRIFICE),
            entry(RETURN_OF_THE_DOOMED, Cover.SACRIFICE), entry(FINE, Cover.SACRIFICE), entry(THE_CHEERFUL_COFFIN, Cover.SACRIFICE),
            entry(NEXT_TO_BE_LOST, Cover.SACRIFICE), entry(SNAKE_RAIN, Cover.SACRIFICE), entry(RAY_OF_HOPE, Cover.SACRIFICE),
            entry(GRAVEYARD_IN_THE_FOURTH_DIMENSION, Cover.SACRIFICE), entry(VOLCANIC_RECHARGE, Cover.SACRIFICE),
            entry(FAIRY_GUARDIAN, Cover.SACRIFICE), entry(CRYSTAL_BEAST_COBALT_EAGLE, Cover.SACRIFICE), entry(COUNTER_GEM, Cover.SACRIFICE),
            // 8. Narrow use: each card's one good moment.
            entry(ARCHFIENDS_OATH, Cover.NARROW), entry(CARD_SHUFFLE, Cover.NARROW), entry(COUNTER_CLEANER, Cover.NARROW),
            entry(EXHAUSTING_SPELL, Cover.NARROW), entry(PYRO_CLOCK_OF_DESTINY, Cover.NARROW), entry(SOLOMONS_LAWBOOK, Cover.NARROW),
            entry(LIFE_EQUALIZER, Cover.NARROW), entry(SELF_DESTRUCT_BUTTON, Cover.NARROW), entry(SUPER_REJUVENATION, Cover.NARROW),
            entry(LUCKY_CLOUD, Cover.NARROW), entry(REMOVE_BRAINWASHING, Cover.NARROW), entry(GIFT_CARD, Cover.NARROW),
            entry(DARK_CURE, Cover.NARROW), entry(BOSS_RUSH, Cover.NARROW), entry(BUBBLE_ILLUSION, Cover.NARROW), entry(D_TRIBE, Cover.NARROW),
            // 9. Set, never activated: their effect fires when destroyed while Set, or they're bluffs.
            entry(STATUE_OF_THE_WICKED, Cover.BLUFF), entry(DARK_COFFIN, Cover.BLUFF), entry(KOZAKYS_SELF_DESTRUCT_BUTTON, Cover.BLUFF),
            entry(HERO_MEDAL, Cover.BLUFF), entry(SPELL_CALLING, Cover.BLUFF), entry(WONDER_GARAGE, Cover.BLUFF),
            entry(ARSENAL_ROBBER, Cover.BLUFF), entry(ENERVATING_MIST, Cover.BLUFF), entry(HIEROGLYPH_LITHOGRAPH, Cover.BLUFF),
            entry(JADE_INSECT_WHISTLE, Cover.BLUFF), entry(POT_OF_GENEROSITY, Cover.BLUFF), entry(DESTRUCTION_OF_DESTINY, Cover.BLUFF),
            entry(DESTRUCTIVE_DRAW, Cover.BLUFF), entry(JUDGMENT_OF_THE_DESERT, Cover.BLUFF), entry(SPIRIT_ELIMINATION, Cover.BLUFF),
            entry(THE_MASK_OF_REMNANTS, Cover.BLUFF), entry(SPELL_CHRONICLE, Cover.BLUFF), entry(AN_UNFORTUNATE_REPORT, Cover.BLUFF),
            entry(SENET_SWITCH, Cover.BLUFF),
            // 10. Never offered: only Destiny Board and The First Sarcophagus place them.
            entry(SPIRIT_MESSAGE_I, Cover.NOT_OFFERED), entry(SPIRIT_MESSAGE_N, Cover.NOT_OFFERED), entry(SPIRIT_MESSAGE_A, Cover.NOT_OFFERED),
            entry(SPIRIT_MESSAGE_L, Cover.NOT_OFFERED), entry(THE_SECOND_SARCOPHAGUS, Cover.NOT_OFFERED),
            entry(THE_THIRD_SARCOPHAGUS, Cover.NOT_OFFERED));

    private final CardRules rules;
    private final Values values;
    private final CoverageRules coverage;

    CoverageTier1(CardRules rules, CoverageRules coverage) {
        this.rules = rules;
        this.values = rules.values();
        this.coverage = coverage;
    }

    /** A cost asked before the effect's own pick, handed to {@link CoverageTier3#costPick}. */
    private CardRef plannedCostPick;
    /** Abyssal Designator's declaration: the Type and Attribute of a monster the bot knows is in their hand. */
    private long plannedRace, plannedAttribute;
    long declaredRace, declaredAttribute;

    /** The bot activates the card it just judged: its cost pick and declarations go where the prompts look for them. */
    void commit(CoverageTier3 tier3) {
        if (plannedCostPick != null) tier3.costPick = plannedCostPick;
        declaredRace = plannedRace;
        declaredAttribute = plannedAttribute;
        plannedCostPick = null;
        plannedRace = plannedAttribute = 0;
    }

    /** Whether to use a tier 1 card now. Never called for {@link Cover#WHENEVER}. */
    CardRules.Verdict verdict(Activatable a, Board board, boolean response) {
        boardNow = board;
        plannedCostPick = null;
        plannedRace = plannedAttribute = 0;
        Cover cover = TABLE.get(a.card().code());
        if (cover == null) return no("not a tier 1 card");
        return switch (cover) {
            case SUPPORT -> support(a, board, response);
            case LOCK -> lock(a, board, response);
            case POSITION_STOP -> position(a, board, response);
            case BOOST -> boost(a, board, response);
            case SUMMON_SPELL -> summon(a, board, response);
            case SACRIFICE -> sacrifice(a, board, response);
            case NARROW -> narrow(a, board, response);
            case BLUFF -> no("Set, never activated");
            case NOT_OFFERED -> no("never offered: another card places it");
            default -> yes(1, null, "fine whenever offered");
        };
    }

    // ---- 2. archetype supports

    private CardRules.Verdict support(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        boolean effect = isEffect(a, board);
        if (effect) {
            return switch (code) {
                case CRYSTAL_TREE -> {
                    int counters = counters(board.find(a.card()), -1);
                    yield counters >= CRYSTAL_TREE_COUNTERS ? yes(counters * Values.CARD, null, counters + " Crystal Beasts from the deck")
                            : no("waits for a second Crystal Counter");
                }
                case RECYCLE -> rules.lpSafe(300, List.of(), 0, board) ? yes(1, null, "a Spell back into the deck")
                        : no("300 LP into lethal range");
                default -> yes(1, null, "its effect, whenever offered");
            };
        }
        if (response && !board.myTurn()) return no("placed in the bot's turn");
        if (isField(a, board) && CoverageTier3.ownFieldSpell(board)) return no("never over the bot's own Field Spell");
        return switch (code) {
            case LIFE_ABSORBING_MACHINE, SPELL_ECONOMICS -> paysLp(board, code == SPELL_ECONOMICS)
                    ? yes(1, null, "the bot's cards pay LP") : no("nothing of the bot's pays LP");
            case TOON_WORLD -> {
                boolean toon = board.me().hand().stream().anyMatch(c -> c.isMonster() && (c.type() & TYPE_TOON) != 0);
                if (!toon) yield no("no Toon to summon");
                yield board.myLp() > TOON_WORLD_LP && rules.lpSafe(TOON_WORLD_LP, List.of(), 0, board)
                        ? yes(1, null, "a Toon to summon") : no("1000 LP into lethal range");
            }
            case SPIRITUAL_ENERGY_SETTLE_MACHINE -> {
                boolean spirit = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && (c.type() & TYPE_SPIRIT) != 0);
                long others = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).count();
                yield spirit && others > 0 ? yes(1, null, "keeps its Spirit monster") : no("no Spirit monster up, or nothing to discard");
            }
            default -> yes(1, null, "placed whenever");
        };
    }

    /** Whether the bot's own cards it can see pay LP (Life Absorbing Machine; Spell Economics: its Spells only). */
    private boolean paysLp(Board board, boolean spellsOnly) {
        return CoverageTier3.shown(board.me(), true).stream().filter(c -> c.code() != 0 && (!spellsOnly || c.isSpell()))
                .anyMatch(c -> values.tags().effects(c.code()).stream().anyMatch(e -> e.lpCost() != 0));
    }

    // ---- 3. locks

    private CardRules.Verdict lock(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        List<Card> theirs = CoverageTier3.shown(board.opponent(), false), mine = CoverageTier3.shown(board.me(), true);
        int myHand = board.me().hand().size() - (a.card().location() == LOCATION_HAND ? 1 : 0);
        return switch (code) {
            case BUBBLE_CRASH -> {
                int t = Math.max(0, cards(board.opponent(), board.opponent().handCount()) - 5);
                int m = Math.max(0, cards(board.me(), myHand) - 5);
                yield t > m ? yes((t - m) * Values.CARD, null, "they send " + t + " against " + m) : no("they send " + t + " against " + m);
            }
            case SPATIAL_COLLAPSE, NARROW_PASS -> {
                int t = board.opponent().handCount();
                boolean field = board.me().fieldMonsters().count() >= board.opponent().fieldMonsters().count();
                yield t > myHand && field ? yes(1, null, "their bigger hand can't come out") : no("caps the bot as much");
            }
            case TIMIDITY -> {
                List<CardRef> targets = CardRules.lastLinkTargets(board);
                boolean saves = response && !board.chain().isEmpty() && board.chain().getLast().player() != board.seat() && targets != null
                        && targets.stream().map(board::find).anyMatch(c -> c != null && c.controller() == board.seat()
                        && c.location() == LOCATION_SZONE && !c.faceUp() && !sameRef(c.ref(), a.card()));
                if (saves) yield yes(Values.CARD, null, "saves its Set card from their removal");
                long t = setSpells(board.opponent()), m = setSpells(board.me()) - (self != null && !self.faceUp() ? 1 : 0);
                yield m > t ? yes((int) (m - t) * Values.CARD, null, m + " Set cards of the bot's against " + t) : no(m + " Set cards against their " + t);
            }
            case TALISMAN_OF_SPELL_SEALING -> counted(theirs, mine, self, Card::isSpell, "Spells");
            case TALISMAN_OF_TRAP_SEALING -> counted(theirs, mine, self, Card::isTrap, "Traps");
            case GREED -> counted(theirs, mine, self, c -> does(c, "draw"), "draw cards");
            case MORALE_BOOST -> counted(theirs, mine, self, c -> (c.type() & TYPE_EQUIP) != 0, "Equip Spells");
            case DEGENERATE_CIRCUIT -> {
                if (!rules.lpSafe(DEGENERATE_LP, List.of(), 0, board)) yield no("500 a turn into lethal range");
                yield counted(theirs, mine, self, c -> does(c, "bounce"), "bounces");
            }
            case VENOM_SWAMP -> {
                int t = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(c -> values.worth(c, board)).sum();
                int m = board.me().fieldMonsters().filter(Card::faceUp).mapToInt(values::value).sum();
                yield t > m ? yes(t - m, null, "wears down " + t + " of theirs against " + m) : no("wears down the bot's as much");
            }
            case SOUL_DEMOLITION -> {
                if (isEffect(a, board)) {
                    int t = board.opponent().graveyard().stream().filter(Card::isMonster).mapToInt(values::value).max().orElse(0);
                    int m = board.me().graveyard().stream().filter(Card::isMonster).mapToInt(values::value).max().orElse(0);
                    yield t > m && rules.lpSafe(SOUL_DEMOLITION_LP, List.of(), 0, board) ? yes(t - m, null, "their best Graveyard monster for the bot's")
                            : no("their Graveyard holds nothing better");
                }
                yield counted(theirs, mine, self, coverage.tier3::usesGraveyard, "cards that use the Graveyard");
            }
            case TRANSMIGRATION_BREAK -> counted(theirs, mine, self, c -> does(c, "todeck"), "cards that return the Graveyard to the deck");
            case DRAGON_CAPTURE_JAR -> {
                long t = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && (c.race() & RACE_DRAGON) != 0).count();
                long m = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && (c.race() & RACE_DRAGON) != 0).count();
                yield t > m ? yes((int) (t - m) * Values.CARD, null, t + " of their Dragons against " + m) : no(t + " of their Dragons against " + m);
            }
            case THE_REGULATION_OF_TRIBE -> {
                if (isEffect(a, board)) yield yes(1, null, "its effect, whenever offered");
                Card best = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (best == null) yield no("no attacker of theirs to stop");
                long race = best.race();
                long t = board.opponent().fieldMonsters().filter(c -> c.faceUp() && (c.race() & race) != 0).count();
                long m = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & race) != 0).count();
                yield t > m ? yes((int) (t - m) * Values.CARD, null, "stops their " + t + " of that Type") : no("stops the bot's as much");
            }
            case NON_AGGRESSION_AREA -> {
                if (!board.myTurn() || board.phase() != STANDBY) yield no("in the bot's Standby Phase");
                boolean attackers = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
                boolean empty = board.opponent().fieldMonsters().findAny().isEmpty();
                yield attackers && empty && myHand > 0 ? yes(2 * Values.CARD, null, "their field stays empty for its attacks")
                        : no("only when their field is empty and the bot has attackers");
            }
            case ABYSSAL_DESIGNATOR -> {
                if (board.myLp() <= ABYSSAL_LP || !rules.lpSafe(ABYSSAL_LP, List.of(), 0, board)) yield no("1000 LP into lethal range");
                Card known = knownMonster(board);
                if (known == null) yield no("no monster it knows is in their hand");
                plannedRace = known.race();
                plannedAttribute = Integer.toUnsignedLong(known.attribute());
                yield yes(Values.CARD, null, "names a monster it knows is in their hand");
            }
            case THE_EYE_OF_TRUTH, RESPECT_PLAY -> board.me().hand().stream().anyMatch(c -> usesKnownHand(c.code()))
                    ? yes(1, null, "a card that uses their known hand") : no("no card that uses their hand");
            case METAL_DETECTOR, MYSTIC_PROBE, WORLD_SUPPRESSION -> !board.chain().isEmpty() && board.chain().getLast().player() != board.seat()
                    ? yes(Values.CARD, null, "negates their card") : no("only on the opponent's card");
            case JUDGMENT_OF_THE_PHARAOH -> {
                if (!board.myTurn() || board.phase() != MAIN1) yield no("in the bot's Main Phase 1");
                boolean lethal = rules.battleGainWith(List.of(), List.of(), board) >= Values.LETHAL;
                boolean blocks = setSpells(board.opponent()) > 0 || board.opponent().fieldMonsters().anyMatch(c -> !c.faceUp());
                yield lethal && blocks ? yes(Values.LETHAL, null, "its attacks are lethal once they can't answer") : no("only to win this turn");
            }
            default -> no("not a tier 1 lock");
        };
    }

    /** A side's cards on the field and in hand (Bubble Crash). */
    private static int cards(Side side, int hand) {
        return hand + (int) side.fieldMonsters().count() + (int) side.fieldSpells().count();
    }

    private static long setSpells(Side side) {
        return side.spells().stream().limit(5).filter(c -> c != null && !c.faceUp()).count();
    }

    private boolean does(Card c, String action) {
        return c.code() != 0 && values.tags().effects(c.code()).stream().anyMatch(e -> e.does(action));
    }

    private CardRules.Verdict counted(List<Card> theirs, List<Card> mine, Card self, Predicate<Card> stops, String what) {
        long t = theirs.stream().filter(c -> c.code() != 0).filter(stops).count();
        long m = mine.stream().filter(c -> c.code() != 0 && (self == null || !CardRules.same(c, self))).filter(stops).count();
        return t > m ? yes((int) (t - m) * Values.CARD, null, t + " of their " + what + " against " + m)
                : no(t + " of their " + what + " against " + m + " of the bot's");
    }

    /** A monster the bot knows is in the opponent's hand (YGO-184), the best of them. */
    private Card knownMonster(Board board) {
        return values.memory().opponentHand().keySet().stream().map(code -> coverage.cards().card(code).orElse(null))
                .filter(d -> d != null && (d.type() & TYPE_MONSTER) != 0)
                .map(d -> new Card(d.code(), 1 - board.seat(), LOCATION_HAND, 0, POS_FACEDOWN, true, d.type(), d.level(), d.attribute(),
                        d.race(), d.attack(), d.defense()))
                .max(Comparator.comparingInt(Card::attack)).orElse(null);
    }

    /** The cards that use what the bot knows of the opponent's hand (YGO-184). */
    static boolean usesKnownHand(int code) {
        return CardRules.NAMES_A_HAND_CARD.contains(code) || code == CoverageTier2.PROHIBITION || code == ABYSSAL_DESIGNATOR;
    }

    // ---- 4. position and attack stoppers, battle responses

    private CardRules.Verdict position(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card[] attack = CoverageRules.theirAttack(board);
        int cost = attack == null ? 0 : rules.attackCost(attack[0], attack[1], board);
        return switch (code) {
            case SHADOW_OF_EYES -> {
                Card set = CoverageTier2.lastSetOfTheirs(board);
                boolean attackers = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
                yield set != null && attackers ? yes(1, set.ref(), "their Set monster face-up in Attack Position") : no("on their Set monster");
            }
            case MESMERIC_CONTROL -> {
                if (!board.myTurn() || board.phase() != MAIN2) yield no("in the bot's Main Phase 2");
                int mine = board.me().fieldMonsters().filter(Card::faceUp).mapToInt(c -> c.inAttack() ? c.attack() : c.defense()).min().orElse(0);
                boolean stuck = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && !c.inAttack() && c.attack() > mine);
                yield stuck ? yes(1, null, "their Defense Position attackers stay in Defense") : no("no Defense monster of theirs that would attack");
            }
            case DEFENSIVE_TACTICS -> attack != null && (cost >= TACTICS_DAMAGE || attack[1] != null && cost > 0)
                    ? yes(cost, null, "no losses this turn") : no("on an attack that costs the bot");
            case D_SHIELD, NINJITSU_ART_OF_DECOY, CHARM_OF_SHABTI, HERO_RING -> {
                if (attack != null && attack[1] != null && destroys(attack[0], attack[1]))
                    yield yes(Math.max(1, cost - Values.CARD / 2), attack[1].ref(), "saves the attacked monster");
                if (code == HERO_RING && board.myTurn() && board.phase() == MAIN2) {
                    Card weak = board.me().fieldMonsters().filter(c -> c.faceUp() && c.attack() <= 1500 && CoverageTier3.inDanger(c, board))
                            .max(Comparator.comparingInt(values::value)).orElse(null);
                    if (weak != null) yield yes(1, weak.ref(), "keeps their big attackers off it");
                }
                yield no("on an attack that would destroy its monster");
            }
            case JAM_DEFENDER -> attack != null && attack[1] != null && attack[1].code() != REVIVAL_JAM && cost > 0
                    ? yes(cost, null, "Revival Jam takes the attack") : no("on an attack that costs more than Revival Jam");
            case TOON_DEFENSE -> {
                if (attack == null || attack[1] == null) yield no("on an attack on its Toon");
                int direct = attack[0].attack();
                yield direct < board.myLp() && direct < cost ? yes(cost - direct, null, "takes " + direct + " instead") : no("the battle costs less");
            }
            case CYBERNETIC_HIDDEN_TECHNOLOGY -> {
                if (attack == null) yield no("on their attack");
                Card cyber = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.code() == CYBER_DRAGON || (c.type() & TYPE_FUSION) != 0))
                        .min(Comparator.comparingInt(values::value)).orElse(null);
                if (cyber == null) yield no("nothing to send");
                int gain = values.worth(attack[0], board) + cost - values.value(cyber);
                if (gain <= 0) yield no("the attacker is worth less than its Cyber Dragon");
                plannedCostPick = cyber.ref();
                yield yes(gain, attack[0].ref(), "destroys the attacker");
            }
            case DRAMATIC_RESCUE -> yes(1, null, "a dodge (rule 22)");
            case PIKERUS_CIRCLE_OF_ENCHANTMENT -> {
                int damage = burnOnChain(board);
                yield damage >= board.myLp() || damage >= PIKERU_DAMAGE ? yes(damage, null, "stops " + damage + " effect damage")
                        : no("on effect damage that is lethal or 2000 or more");
            }
            case REVERSE_TRAP -> reverseTrap(board, attack);
            case PREPARE_TO_STRIKE_BACK -> {
                if (!board.myTurn() || board.phase() != MAIN2) yield no("placed in the bot's Main Phase 2");
                int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
                boolean safe = board.me().fieldMonsters().filter(c -> c.faceUp() && !c.inAttack()).findAny().isPresent()
                        && board.me().fieldMonsters().filter(c -> c.faceUp() && !c.inAttack()).allMatch(c -> c.defense() >= theirBest && c.attack() >= theirBest);
                yield safe ? yes(1, null, "every coin outcome costs nothing") : no("a wrong call costs the bot");
            }
            default -> no("not a tier 1 stopper");
        };
    }

    private boolean destroys(Card attacker, Card target) {
        int stat = !target.faceUp() || !target.inAttack() ? target.defense() : target.attack();
        return attacker.attack() > stat || attacker.attack() == stat && target.inAttack();
    }

    /** The effect damage the opponent's last chain link deals the bot, by its tags. */
    private int burnOnChain(Board board) {
        if (board.chain().isEmpty() || board.chain().getLast().player() == board.seat()) return 0;
        int code = board.chain().getLast().code();
        return values.tags().effects(code).stream().map(e -> e.amount("damage", "opp")).filter(a -> a != null && a.value() != null)
                .mapToInt(CardTags.Amount::value).max().orElse(0);
    }

    /** Reverse Trap: on their ATK boost mid-battle, when reversing it turns the battle the bot's way. */
    private CardRules.Verdict reverseTrap(Board board, Card[] attack) {
        if (attack == null || attack[1] == null || board.chain().isEmpty() || board.chain().getLast().player() == board.seat())
            return no("on their boost in battle");
        int boost = values.tags().effects(board.chain().getLast().code()).stream().map(CardTags.Effect::atk)
                .filter(x -> x != null && x > 0).mapToInt(Integer::intValue).max().orElse(0);
        if (boost == 0) return no("their card isn't a boost");
        Card target = attack[1];
        int stat = target.faceUp() && target.inAttack() ? target.attack() : target.defense();
        boolean loses = attack[0].attack() + boost > stat, wins = attack[0].attack() - boost < stat;
        return loses && wins ? yes(values.worth(attack[0], board), null, "their boost becomes a loss") : no("reversing it changes no battle");
    }

    // ---- 5. battle tricks and boosts

    private CardRules.Verdict boost(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        boolean main1 = board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
        CoverageTier2 t2 = coverage.tier2;
        return switch (code) {
            case EIGHT_CLAWS_SCORPION, GIANT_AXE_MUMMY -> {
                if (!board.myTurn() || self == null) yield no("in the bot's Main Phase");
                boolean defending = self.faceUp() && !self.inAttack();
                yield board.phase() == MAIN2 || board.phase() == MAIN1 && defending ? yes(1, null, "face-down for the opponent's turn")
                        : no("in Main Phase 2, after attacking");
            }
            case COMBINATION_ATTACK, POWER_CAPSULE -> board.myTurn() ? yes(1, null, "only offered at its moment") : no("in the bot's turn");
            case AMAZONESS_SPELLCASTER -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                Card theirs = board.opponent().fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(Card::attack)).orElse(null);
                Card mine = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).min(Comparator.comparingInt(Card::attack)).orElse(null);
                if (theirs == null || mine == null || theirs.attack() <= mine.attack()) yield no("no bigger monster of theirs to swap with");
                int gain = t2.boostGain(mine, theirs.attack(), List.of(), board) - Values.CARD;
                yield gain > 0 ? yes(gain, theirs.ref(), "swaps ATK with their best") : no("worth " + gain);
            }
            case BREAKTHROUGH -> t2.direct(board, board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList(), Values.CARD);
            case CHECKMATE -> {
                Card king = board.me().fieldMonsters().filter(c -> c.faceUp() && c.code() == TERRORKING_ARCHFIEND).findFirst().orElse(null);
                Card fodder = board.me().fieldMonsters().filter(c -> king == null || !CardRules.same(c, king))
                        .min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
                if (king == null || fodder == null) yield no("needs Terrorking Archfiend and an Archfiend to Tribute");
                CardRules.Verdict v = t2.direct(board, List.of(king), Values.CARD + rules.tributeValue(fodder));
                if (v.use()) plannedCostPick = fodder.ref();
                yield v.use() ? yes(v.gain(), king.ref(), v.why()) : v;
            }
            case FEATHER_SHOT -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                Card avian = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && c.code() == ELEMENTAL_HERO_AVIAN).findFirst().orElse(null);
                if (avian == null) yield no("no Avian to attack with");
                int n = (int) board.me().fieldMonsters().count();
                List<Integer> attacks = new ArrayList<>();
                for (int i = 0; i < n; i++) attacks.add(avian.attack());
                int after = values.battleGain(attacks, board.opponent().fieldMonsters().toList(), board, rules::punishesAttack);
                int gain = after - rules.battleGainWith(List.of(), List.of(), board) - Values.CARD;
                yield gain > 0 ? yes(gain, avian.ref(), n + " attacks with Avian") : no("worth " + gain);
            }
            case DREADSCYTHE_HARVESTER -> t2.selfBoost(self, board, main1, c -> (c.race() & RACE_INSECT) != 0 && c.location() == LOCATION_MZONE, 500, false);
            case LITTLE_SWORDSMAN_OF_AILE -> t2.selfBoost(self, board, main1, c -> c.location() == LOCATION_MZONE, 700, false);
            case WINGED_MINION -> {
                if (!board.myTurn() || self == null) yield no("in the bot's Main Phase");
                Card fiend = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & RACE_FIEND) != 0 && !CardRules.same(c, self))
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (fiend == null) yield no("no Fiend of the bot's to boost");
                int gain = (main1 ? t2.boostGain(fiend, fiend.attack() + 700, List.of(self), board) : 0) + 700 / 2 - values.value(self);
                yield gain > 0 ? yes(gain, fiend.ref(), "+700 for good on its Fiend") : no("worth " + gain);
            }
            case KAMINOTE_BLOW -> main1 && board.opponent().fieldMonsters().findAny().isPresent()
                    && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack()) ? yes(Values.CARD, null, "their monsters that battle it are lost")
                    : no("in Main Phase 1, with a battle to fight");
            case TRIANGLE_POWER -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                List<Card> ones = board.me().fieldMonsters().filter(c -> c.faceUp() && c.level() == 1 && (c.type() & TYPE_NORMAL) != 0 && !Values.isToken(c)).toList();
                if (ones.isEmpty()) yield no("no Level 1 Normal Monster");
                List<Integer> after = new ArrayList<>(board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && !ones.contains(c)).map(Card::attack).toList());
                ones.stream().filter(Card::inAttack).forEach(c -> after.add(c.attack() + 2000));
                int won = values.battleGain(after, board.opponent().fieldMonsters().toList(), board, rules::punishesAttack);
                if (won >= Values.LETHAL) yield yes(Values.LETHAL, null, "lethal");
                int gain = won - rules.battleGainWith(List.of(), List.of(), board) - ones.stream().mapToInt(values::value).sum() - Values.CARD;
                yield gain > 0 ? yes(gain, null, "+2000 for this turn's battles") : no("worth " + gain);
            }
            case GODDESS_OF_WHIM -> {
                if (!main1 || self == null) yield no("in Main Phase 1");
                yield t2.boostGain(self, self.attack() * 2, List.of(), board) > 0 ? yes(1, null, "doubled, it wins a battle") : no("doubling wins nothing");
            }
            case KIRYU -> {
                if (a.card().location() == LOCATION_MZONE)
                    yield main1 ? yes(1, null, "equipped to its Dark Blade") : no("in the bot's Main Phase 1");
                Card equipped = self == null || self.equippedTo() == null ? null : board.find(self.equippedTo());
                yield equipped == null ? no("not equipped") : t2.direct(board, List.of(equipped), values.value(self));
            }
            case DARK_SCORPION_COMBINATION -> {
                if (!board.myTurn() || board.phase() != MAIN1) yield no("in the bot's Main Phase 1");
                int damage = 5 * SCORPION_HIT;
                if (damage >= board.opponentLp()) yield yes(Values.LETHAL, null, "lethal");
                int gain = damage - rules.battleGainWith(List.of(), List.of(), board) - Values.CARD;
                yield gain > 0 ? yes(gain, null, "direct attacks for " + damage) : no("worth " + gain);
            }
            case SUPER_ROBOLADY, SUPER_ROBOYAROU -> {
                if (!main1) yield no("in the bot's Main Phase 1");
                boolean theirMonsters = board.opponent().fieldMonsters().findAny().isPresent();
                yield (code == SUPER_ROBOLADY) == theirMonsters ? yes(1, null, theirMonsters ? "Roboyarou for the battles" : "Robolady for the direct attack")
                        : no("already the right one");
            }
            case RAINBOW_DRAGON -> rainbow(a, self, board, main1);
            case RAINBOW_DARK_DRAGON -> {
                if (!main1 || self == null) yield no("in Main Phase 1");
                List<Card> field = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.attribute() & DARK) != 0 && !CardRules.same(c, self)).toList();
                long grave = board.me().graveyard().stream().filter(c -> c.isMonster() && (c.attribute() & DARK) != 0).count();
                int n = field.size() + (int) grave;
                if (n == 0) yield no("no other DARK monster");
                int gain = t2.boostGain(self, self.attack() + 500 * n, field, board) - field.stream().mapToInt(values::value).sum()
                        - (int) grave * Values.CARD / 4;
                yield gain > 0 ? yes(gain, null, "+" + 500 * n + " that wins a battle") : no("worth " + gain);
            }
            case SECOND_GOBLIN, PROTECTIVE_SOUL_AILIN -> {
                if (a.card().location() != LOCATION_MZONE) yield no("stays equipped");
                if (!board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2) yield no("in the bot's Main Phase");
                int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
                boolean holds = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && !CardRules.same(c, self) && c.attack() > theirBest);
                yield holds ? yes(1, null, "equipped to its partner, which holds the field") : no("its partner doesn't hold the field");
            }
            default -> no("not a tier 1 boost");
        };
    }

    /**
     * Rainbow Dragon: its ATK effect (sending its Crystal Beasts) as a battle trick; its shuffle (banishing them from the
     * Graveyard) as a board wipe when the opponent's field is worth more than the bot's.
     */
    private CardRules.Verdict rainbow(Activatable a, Card self, Board board, boolean main1) {
        if (self == null) return no("not on the field");
        Card[] battle = CardRules.lastAttack(board);
        List<Card> others = board.me().fieldMonsters().filter(c -> c.faceUp() && !CardRules.same(c, self)).toList();
        if (battle != null && (CardRules.same(battle[0], self) || battle[1] != null && CardRules.same(battle[1], self)) && !others.isEmpty())
            return coverage.tier2.battleTrick(self, battle, 1000 * others.size(), others.stream().mapToInt(values::value).sum(), board);
        if (!board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2) return no("in a battle, or the bot's Main Phase");
        int theirs = Stream.concat(board.opponent().fieldMonsters().map(c -> values.worth(c, board)), board.opponent().fieldSpells().map(c -> Values.CARD))
                .mapToInt(Integer::intValue).sum();
        int mine = Stream.concat(board.me().fieldMonsters().map(values::value), board.me().fieldSpells().map(c -> Values.CARD))
                .mapToInt(Integer::intValue).sum();
        return theirs > mine && !main1 || theirs > mine + values.value(self) ? yes(theirs - mine, null, "shuffles a field worth more to them")
                : no("the field is worth more to the bot");
    }

    // ---- 6. summon cards

    private CardRules.Verdict summon(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        int free = 5 - (int) board.me().fieldMonsters().count();
        boolean effect = isEffect(a, board);
        boolean spends = !effect && a.card().location() != LOCATION_MZONE;
        int card = spends ? Values.CARD : 0;
        // The responses first: they come at the opponent's moment.
        switch (code) {
            case INFERNO_RECKLESS_SUMMON -> {
                return inferno(board);
            }
            case CONTACT_OUT -> {
                Card neos = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_FUSION) != 0 && rules.threatened(c, board))
                        .findFirst().orElse(null);
                return neos == null ? no("its Neos Fusion isn't about to be lost") : yes(values.value(neos), neos.ref(), "its materials back for a Fusion about to be lost");
            }
            case ROLL_OUT -> {
                return board.myTurn() || !board.myTurn() && board.phase() == END ? yes(1, null, "a Union monster back on its partner")
                        : no("in the bot's turn, or at their End Phase");
            }
            case COCOON_REBIRTH, SUMMON_CLOUD -> {
                if (!effect) return board.myTurn() && !response ? yes(1, null, "placed whenever") : no("placed in the bot's turn");
            }
            default -> { }
        }
        if (response || !board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2) return no("in the bot's Main Phase");
        Card fodder = board.me().fieldMonsters().filter(c -> self == null || !CardRules.same(c, self))
                .min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
        int selfValue = self != null && self.location() == LOCATION_MZONE ? rules.tributeValue(self) : 0;
        return switch (code) {
            case A_DEAL_WITH_DARK_RULER -> here(board, BERSERK_DRAGON) ? bring(named(BERSERK_DRAGON), card, null, true) : no("no Berserk Dragon left");
            case ANCIENT_LAMP -> inHand(board, LA_JINN) ? bring(named(LA_JINN), 0, null, true) : no("no La Jinn in hand");
            case BLACK_DRAGONS_CHICK -> inHand(board, RED_EYES) ? bring(named(RED_EYES), selfValue, null, true) : no("no Red-Eyes in hand");
            case KAIBAMAN -> inHand(board, BLUE_EYES) ? bring(named(BLUE_EYES), selfValue, null, true) : no("no Blue-Eyes in hand");
            case PALADIN_OF_WHITE_DRAGON -> here(board, BLUE_EYES) ? bringNoAttack(named(BLUE_EYES), selfValue, board) : no("no Blue-Eyes left");
            case SAGES_STONE -> here(board, DARK_MAGICIAN) ? bring(named(DARK_MAGICIAN), card, null, true) : no("no Dark Magician left");
            case CONTRACT_WITH_EXODIA -> free > 0 ? yes(1, null, "Exodia Necross, which battle and removal can't touch") : no("no free Monster Zone");
            case HAND_OF_NEPHTHYS -> fodder == null || !here(board, SACRED_PHOENIX) ? no("needs another monster to Tribute, and the Phoenix")
                    : bring(named(SACRED_PHOENIX), selfValue + rules.tributeValue(fodder), fodder.ref(), true);
            case RELEASE_RESTRAINT -> {
                Card knight = board.me().fieldMonsters().filter(c -> c.faceUp() && c.code() == GEARFRIED_THE_IRON_KNIGHT).findFirst().orElse(null);
                yield knight == null ? no("no Gearfried the Iron Knight") : bring(named(GEARFRIED_THE_SWORDMASTER), card + rules.tributeValue(knight), null, true);
            }
            case ATTACK_REFLECTOR_UNIT -> {
                Card cyber = board.me().fieldMonsters().filter(c -> c.faceUp() && c.code() == CYBER_DRAGON).findFirst().orElse(null);
                yield cyber != null && CoverageTier3.inDanger(cyber, board) ? yes(1, null, "Cyber Barrier Dragon stops the attacks Cyber Dragon would lose")
                        : no("Cyber Dragon isn't in danger");
            }
            case BEAST_SOUL_SWAP -> {
                CardRules.Verdict best = no("no Beast in hand better than the one returned");
                for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && (c.race() & RACE_BEAST) != 0).toList()) {
                    Card better = hand(board).filter(c -> (c.race() & RACE_BEAST) != 0 && c.level() == m.level() && c.attack() > m.attack())
                            .max(Comparator.comparingInt(Card::attack)).orElse(null);
                    if (better != null && better.attack() - m.attack() > best.gain()) best = yes(better.attack() - m.attack(), m.ref(), "a better Beast of its Level");
                }
                yield best;
            }
            case BIG_WAVE_SMALL_WAVE -> {
                List<Card> water = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.attribute() & WATER) != 0).toList();
                List<Card> better = hand(board).filter(c -> (c.attribute() & WATER) != 0).sorted(Comparator.comparingInt(Card::attack).reversed())
                        .limit(water.size()).toList();
                int gain = better.stream().mapToInt(c -> Math.max(0, coverage.summonWorth(c.attack(), true, true, board))).sum()
                        - water.stream().mapToInt(values::value).sum() - card;
                yield gain > 0 ? yes(gain, null, "swaps its WATER monsters for better ones") : no("worth " + gain);
            }
            case BUBBLE_SHUFFLE, D_SPIRIT, MAGNET_CIRCLE_LV2, MUSTERING_OF_THE_DARK_SCORPIONS, ULTRA_EVOLUTION_PILL, FAKE_HERO -> fromHand(code, board, card, fodder);
            case CHRYSALIS_CHICKY, CHRYSALIS_DOLPHIN, CHRYSALIS_LARVA, CHRYSALIS_MOLE, CHRYSALIS_PANTAIL, CHRYSALIS_PINNY, COCOON_REBIRTH, CONTACT, NEX ->
                    bring(neoSpacianAttack(code), selfValue + (code == COCOON_REBIRTH || code == NEX ? fodderValue(fodder) : 0) + card,
                            null, true);
            case COMMON_SOUL -> {
                Card neo = hand(board).max(Comparator.comparingInt(Card::attack)).orElse(null);
                Card best = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (neo == null || best == null || free <= 0) yield no("needs a monster in hand and one to boost");
                int gain = coverage.tier2.boostGain(best, best.attack() + neo.attack(), List.of(), board) + Math.max(0,
                        coverage.summonWorth(neo.attack(), true, true, board)) - Values.CARD;
                yield gain > 0 ? yes(gain, best.ref(), "a Neo-Spacian and its ATK on the bot's best") : no("worth " + gain);
            }
            case CRYSTAL_BEACON -> fromDeck(board, d -> d.name().contains("Crystal Beast"), card, null);
            case ELEGANT_EGOTIST -> fromDeck(board, d -> d.name().contains("Harpie Lady"), card, null);
            case HERO_FLASH -> fromDeck(board, d -> d.name().contains("Elemental HERO") && (d.type() & TYPE_NORMAL) != 0, card, null);
            case INSECT_IMITATION, NINJITSU_ART_OF_TRANSFORMATION, CROP_CIRCLES -> tributeForDeck(code, board, card, self);
            case CRYSTAL_PROMISE -> {
                Card best = board.me().fieldSpells().filter(c -> c.faceUp() && c.code() != 0)
                        .map(c -> coverage.cards().card(c.code()).filter(d -> (d.type() & TYPE_MONSTER) != 0).map(d -> withAttack(c, d.attack())).orElse(null))
                        .filter(c -> c != null).max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield best == null ? no("no Crystal Beast in its Spell & Trap Zone") : bring(best.attack(), card, best.ref(), true);
            }
            case DIMENSION_DISTORTION, MIRACULOUS_DESCENT, RELEASE_FROM_STONE -> {
                long race = code == MIRACULOUS_DESCENT ? RACE_FAIRY : code == RELEASE_FROM_STONE ? RACE_ROCK : -1L;
                Card best = board.me().banished().stream().filter(c -> c.isMonster() && (race == -1L || (c.race() & race) != 0))
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield best == null ? no("no banished monster to bring") : bring(best.attack(), card, best.ref(), true);
            }
            case LEVEL_UP -> {
                Card lv = board.me().fieldMonsters().filter(Card::faceUp).min(Comparator.comparingInt(values::value)).orElse(null);
                yield lv == null ? no("no LV monster") : bring(lv.attack() + 800, card + values.value(lv), lv.ref(), true);
            }
            case MACHINE_DUPLICATION, LEAGUE_OF_UNIFORM_NOMENCLATURE, MULTIPLICATION_OF_ANTS, PHANTASMAL_MARTYRS -> bodies(a, code, board, free, fodder);
            case REVOKE_FUSION -> {
                Card best = hand(board).max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (best == null || board.phase() != MAIN1) yield no("in Main Phase 1, with a material in hand");
                int worth = coverage.summonWorth(best.attack(), true, false, board);
                yield worth > 2 * Values.CARD ? yes(worth - 2 * Values.CARD, best.ref(), "a " + best.attack() + " for this turn's battles")
                        : no("this turn's battles aren't worth the Polymerization");
            }
            case TEST_TIGER, FORMATION_UNION, SUPER_DOUBLE_SUMMON -> board.phase() == MAIN1 ? yes(1, null, "only offered at its moment")
                    : no("in Main Phase 1");
            case TRANSCENDENT_WINGS -> {
                long attackers = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).count();
                yield attackers >= 2 ? yes((int) attackers * Values.CARD - 2 * Values.CARD, null, "Winged Kuriboh LV10 against " + attackers + " attackers")
                        : no("fewer than two attackers of theirs");
            }
            case BIG_EVOLUTION_PILL, ANCIENT_GEAR_FACTORY -> {
                long race = code == BIG_EVOLUTION_PILL ? RACE_DINOSAUR : -1L;
                Card big = hand(board).filter(c -> c.level() >= 5 && (race == -1L || (c.race() & race) != 0))
                        .max(Comparator.comparingInt(Card::attack)).orElse(null);
                if (rules.normalSummonUsed || big == null) yield no("no Level 5 or higher to summon without Tributes");
                yield bring(big.attack(), card + (code == BIG_EVOLUTION_PILL ? fodderValue(fodder) : 2 * Values.CARD / 4), null, true);
            }
            case SUMMON_CLOUD -> {
                Card best = Stream.concat(hand(board), board.me().graveyard().stream().filter(Card::isMonster))
                        .filter(c -> c.level() <= 4).max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield best == null ? no("no Cloudian to bring") : bring(best.attack(), 0, best.ref(), true);
            }
            case CHAIN_SUMMONING -> hand(board).filter(c -> c.level() <= 4).count() >= 2 ? yes(1, null, "two monsters to summon")
                    : no("fewer than two monsters to summon");
            case CYBERDARK_IMPACT, MIRACLE_FUSION, VEHICROID_CONNECTION_ZONE -> {
                int materials = code == MIRACLE_FUSION ? Values.CARD : 2 * Values.CARD;
                Card best = board.me().extra().stream().filter(c -> (c.type() & TYPE_FUSION) != 0).max(Comparator.comparingInt(Card::attack)).orElse(null);
                yield best == null ? no("no Fusion Monster") : bring(best.attack(), materials, best.ref(), true);
            }
            default -> ritual(board);
        };
    }

    /**
     * A named monster the card brings from the hand or the deck: in hand, or still in the deck (YGO-185); when the bot
     * doesn't know its decklist, assumed there.
     */
    private boolean here(Board board, int code) {
        return inHand(board, code) || !coverage.knowsDeck() || coverage.inDeck(board, code);
    }

    /** The best monster of the deck that {@code fits} (YGO-185: from its contents), by the summon rule. */
    private CardRules.Verdict fromDeck(Board board, Predicate<com.ygoleague.duel.engine.DuelEngine.CardData> fits, int cost, CardRef pick) {
        int attack = coverage.bestInDeck(board, fits);
        return attack < 0 ? no("nothing it can bring left in the deck") : bring(attack, cost, pick, true);
    }

    /**
     * A Tribute for a monster of the deck that depends on it (YGO-185, from the deck's contents): Insect Imitation an
     * Insect one Level higher, Ninjitsu Art of Transformation (a Ninja) a Beast, Winged Beast or Insect up to 3 Levels
     * higher, Crop Circles an Alien of its Level (a miss costs 2000, so only when the bot knows its deck holds one).
     * The best pair; the Tribute is the cost pick.
     */
    private CardRules.Verdict tributeForDeck(int code, Board board, int card, Card self) {
        if (code == CROP_CIRCLES && !coverage.knowsDeck()) return no("only with the Alien it fetches known in the deck");
        CardRules.Verdict best = no("nothing in the deck for its Tribute");
        CardRef pick = null;
        for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && (self == null || !CardRules.same(c, self))).toList()) {
            if (code == NINJITSU_ART_OF_TRANSFORMATION && !coverage.cards().card(m.code()).map(x -> x.name().contains("Ninja")).orElse(false)) continue;
            int level = m.level();
            Predicate<com.ygoleague.duel.engine.DuelEngine.CardData> fits = switch (code) {
                case INSECT_IMITATION -> x -> (x.race() & RACE_INSECT) != 0 && x.level() == level + 1;
                case NINJITSU_ART_OF_TRANSFORMATION -> x -> (x.race() & (RACE_BEAST | RACE_WINGEDBEAST | RACE_INSECT)) != 0 && x.level() <= level + 3;
                default -> x -> x.name().contains("Alien") && x.level() == level;
            };
            int attack = coverage.bestInDeck(board, fits);
            if (code == NINJITSU_ART_OF_TRANSFORMATION)
                attack = Math.max(attack, hand(board).filter(c -> (c.race() & (RACE_BEAST | RACE_WINGEDBEAST | RACE_INSECT)) != 0
                        && c.level() <= level + 3).mapToInt(Card::attack).max().orElse(-1));
            if (attack < 0) continue;
            CardRules.Verdict v = bring(attack, card + rules.tributeValue(m), null, true);
            if (v.use() && v.gain() > best.gain()) {
                best = v;
                pick = m.ref();
            }
        }
        if (best.use()) plannedCostPick = pick;
        return best;
    }

    /** The Ritual spells (rule 19 with the Tributes counted, as Earth Chant): the best Ritual Monster in hand. */
    private CardRules.Verdict ritual(Board board) {
        CardRules.Verdict best = no("no Ritual Monster worth its Tributes");
        for (Card c : hand(board).filter(c -> (c.type() & TYPE_RITUAL) != 0).toList()) {
            CardRules.Verdict v = bring(c.attack(), Values.CARD * ((c.level() + 3) / 4) + Values.CARD, c.ref(), true);
            if (v.use() && v.gain() > best.gain()) best = v;
        }
        return best;
    }

    /** A monster from the hand, the best that fits (Bubble Shuffle's HERO, D - Spirit's, Magnet Circle's...). */
    private CardRules.Verdict fromHand(int code, Board board, int card, Card fodder) {
        Predicate<Card> fits = switch (code) {
            case D_SPIRIT -> c -> c.level() <= 4;
            case MAGNET_CIRCLE_LV2 -> c -> c.level() <= 2 && (c.race() & RACE_MACHINE) != 0;
            case ULTRA_EVOLUTION_PILL -> c -> (c.race() & RACE_DINOSAUR) != 0;
            default -> c -> true;
        };
        int cost = card + (code == ULTRA_EVOLUTION_PILL ? fodderValue(fodder) : 0) + (code == BUBBLE_SHUFFLE ? Values.CARD : 0);
        if (code == FAKE_HERO) {
            // It can't attack and goes back to the hand: only as a Tribute this turn.
            int line = rules.normalSummonUsed ? 0 : rules.tributeLine(board);
            return line > Values.CARD ? yes(line - Values.CARD, null, "a Tribute for the Tribute Summon it enables") : no("enables no Tribute Summon");
        }
        if (code == MUSTERING_OF_THE_DARK_SCORPIONS) {
            int free = 5 - (int) board.me().fieldMonsters().count();
            int worth = hand(board).sorted(Comparator.comparingInt(Card::attack).reversed()).limit(free)
                    .mapToInt(c -> Math.max(0, coverage.summonWorth(c.attack(), true, true, board))).sum();
            return worth > card ? yes(worth - card, null, "its Dark Scorpions from the hand") : no("brings nothing that wins a battle or holds the field");
        }
        CardRules.Verdict best = no("brings nothing that wins a battle or holds the field");
        for (Card c : hand(board).filter(fits).toList()) {
            CardRules.Verdict v = bring(c.attack(), cost, c.ref(), true);
            if (v.use() && v.gain() > best.gain()) best = v;
        }
        if (best.use() && code == ULTRA_EVOLUTION_PILL && fodder != null) plannedCostPick = fodder.ref();
        return best;
    }

    /** Bodies more than attackers: Tributes for a Tribute Summon this turn, or blockers on a near-empty field. */
    private CardRules.Verdict bodies(Activatable a, int code, Board board, int free, Card fodder) {
        int line = rules.normalSummonUsed || code == MULTIPLICATION_OF_ANTS ? 0 : rules.tributeLine(board);
        boolean blockers = board.me().fieldMonsters().count() <= 1 && free >= 2
                && board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
        int cost = Values.CARD + (code == MULTIPLICATION_OF_ANTS ? fodderValue(fodder) : 0);
        if (code == PHANTASMAL_MARTYRS) {
            boolean dead = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).allMatch(c -> coverage.tier2.deadWorth(c, board) == 0);
            return dead && (line > 0 || blockers) ? yes(1, null, "Tokens for a hand it can't use") : no("the hand is worth more than Tokens");
        }
        int gain = Math.max(line, blockers ? 2 * Values.CARD : 0) - cost;
        return gain > 0 ? yes(gain, null, line > 0 ? "bodies to Tribute" : "blockers") : no("no Tribute or blockers wanted");
    }

    /**
     * Inferno Reckless Summon: the bot's copies of its summoned monster against what their best face-up monster brings
     * them. Copies used are the ones the bot can see on the field and banished; three of each name at most.
     */
    private CardRules.Verdict inferno(Board board) {
        Card summoned = CardRules.lastSummon(board);
        if (summoned == null || summoned.controller() != board.seat()) return no("on the bot's own summon");
        Card theirs = board.opponent().fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(Card::attack)).orElse(null);
        int mine = Math.max(0, 3 - copies(board.me(), summoned.code())) * Math.max(Values.CARD, summoned.attack());
        int them = theirs == null ? 0 : Math.max(0, 3 - copies(board.opponent(), theirs.code())) * Math.max(Values.CARD, theirs.attack());
        return mine > them ? yes(mine - them, null, "its copies outweigh theirs") : no("their copies weigh more");
    }

    private static int copies(Side side, int code) {
        return (int) Stream.concat(side.fieldMonsters(), side.banished().stream()).filter(c -> c.code() == code).count();
    }

    private CardRules.Verdict bring(int attack, int cost, CardRef pick, boolean stays) {
        return worthIt(coverage.summonWorth(attack, true, stays, boardNow), attack, cost, pick);
    }

    private CardRules.Verdict bringNoAttack(int attack, int cost, Board board) {
        return worthIt(coverage.summonWorth(attack, false, true, board), attack, cost, null);
    }

    private CardRules.Verdict worthIt(int worth, int attack, int cost, CardRef pick) {
        if (worth <= 0) return no("brings nothing that wins a battle or holds the field");
        int gain = worth - cost;
        return gain > 0 ? yes(gain, pick, "brings a " + attack + " (worth " + worth + ", costs " + cost + ")") : no("worth " + gain);
    }

    /** The board the current verdict is for ({@link #bring} reads it). */
    private Board boardNow;

    private static int named(int code) {
        return NAMED_ATTACK.getOrDefault(code, CoverageRules.UNSEEN_DECK_MONSTER);
    }

    /** The Neo-Spacians the Chrysalis cards bring: small bodies, 1000 ATK at most. */
    private static int neoSpacianAttack(int code) {
        return switch (code) {
            case CHRYSALIS_CHICKY -> 800;
            case CHRYSALIS_DOLPHIN -> 600;
            case CHRYSALIS_LARVA -> 500;
            case CHRYSALIS_MOLE -> 900;
            case CHRYSALIS_PANTAIL -> 1000;
            case CHRYSALIS_PINNY -> 300;
            default -> 1000;
        };
    }

    private int fodderValue(Card fodder) {
        return fodder == null ? Values.LETHAL : rules.tributeValue(fodder);
    }

    private static CardRef ref(Card c) {
        return c == null ? null : c.ref();
    }

    private static boolean inHand(Board board, int code) {
        return board.me().hand().stream().anyMatch(c -> c.code() == code);
    }

    private static Stream<Card> hand(Board board) {
        return board.me().hand().stream().filter(Card::isMonster);
    }

    private static Card withAttack(Card c, int attack) {
        return new Card(c.code(), c.controller(), c.location(), c.sequence(), c.position(), c.known(), c.type(), c.level(),
                c.attribute(), c.race(), attack, c.defense(), c.counters(), c.equippedTo(), c.targets(), c.turnCounter());
    }

    // ---- 7. effects with a sacrifice

    private CardRules.Verdict sacrifice(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card self = board.find(a.card());
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        boolean effect = isEffect(a, board);
        int lostAttacks = board.phase() == MAIN1 ? Math.max(0, rules.battleGainWith(List.of(), List.of(), board)) : 0;
        Card myLeast = board.me().fieldMonsters().min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
        return switch (code) {
            case BLAZE_ACCELERATOR, TRI_BLAZE_ACCELERATOR, TYPE_ZERO_MAGIC_CRUSHER -> {
                if (!effect) yield main ? yes(1, null, "placed whenever") : no("placed in the bot's Main Phase");
                if (code == TYPE_ZERO_MAGIC_CRUSHER) {
                    Card spell = board.me().hand().stream().filter(Card::isSpell).min(Comparator.comparingInt(c -> coverage.tier2.deadWorth(c, board))).orElse(null);
                    if (spell == null) yield no("no Spell to discard");
                    if (board.opponentLp() <= CRUSHER_DAMAGE) yield yes(Values.LETHAL, spell.ref(), "lethal");
                    yield coverage.tier2.deadWorth(spell, board) == 0 ? yes(CRUSHER_DAMAGE, spell.ref(), "500 for a Spell it can't use")
                            : no("only lethal, or for a dead Spell");
                }
                if (!main) yield no("in the bot's Main Phase");
                Card pyro = board.me().hand().stream().filter(c -> c.isMonster() && (c.race() & RACE_PYRO) != 0
                        && (code == TRI_BLAZE_ACCELERATOR || c.attack() <= 500)).min(Comparator.comparingInt(this::handWorth)).orElse(null);
                if (pyro == null) yield no("no Pyro to send");
                CardRules.Verdict v = rules.removal(destroyOne(), self, false, null, board);
                int gain = v.gain() - handWorth(pyro) - lostAttacks + (code == TRI_BLAZE_ACCELERATOR ? 500 : 0);
                yield v.use() && gain > 0 ? yes(gain, v.target(), "removal for a Pyro" + (lostAttacks > 0 ? " and its attacks" : ""))
                        : no("not worth its Pyro and attacks: " + v.why());
            }
            case RAIN_STORM -> {
                if (!main) yield no("in the bot's Main Phase");
                long spells = board.opponent().fieldSpells().count();
                yield spells > 0 ? yes((int) Math.min(2, spells) * Values.CARD - Values.CARD, null, "destroys their Spells and Traps")
                        : no("no Spell or Trap of theirs");
            }
            case TWO_PRONGED_ATTACK -> {
                List<Card> two = board.me().fieldMonsters().sorted(Comparator.comparingInt(rules::tributeValue)).limit(2).toList();
                Card theirs = board.opponent().fieldMonsters().max(Comparator.comparingInt(c -> values.worth(c, board))).orElse(null);
                if (two.size() < 2 || theirs == null) yield no("needs two of the bot's monsters and one of theirs");
                int gain = values.worth(theirs, board) - two.stream().mapToInt(rules::tributeValue).sum() - Values.CARD;
                yield gain > 0 ? yes(gain, theirs.ref(), "their best for two of its least") : no("worth " + gain);
            }
            case TAIL_SWIPE -> {
                if (!main) yield no("in the bot's Main Phase");
                Card dino = board.me().fieldMonsters().filter(c -> c.faceUp() && c.level() >= 5 && (c.race() & RACE_DINOSAUR) != 0)
                        .max(Comparator.comparingInt(Card::level)).orElse(null);
                if (dino == null) yield no("no Level 5 or higher Dinosaur");
                int gain = board.opponent().fieldMonsters().filter(c -> !c.faceUp() || c.level() < dino.level())
                        .map(c -> values.worth(c, board)).sorted(Comparator.reverseOrder()).limit(2).mapToInt(Integer::intValue).sum() - Values.CARD;
                yield gain > 0 ? yes(gain, dino.ref(), "bounces two of theirs") : no("worth " + gain);
            }
            case A_CELL_SCATTER_BURST -> {
                if (!main) yield no("in the bot's Main Phase");
                Card alien = board.me().fieldMonsters().filter(Card::faceUp).min(Comparator.comparingInt(values::value)).orElse(null);
                if (alien == null || board.opponent().fieldMonsters().noneMatch(Card::faceUp)) yield no("needs an Alien and their face-up monsters");
                int gain = alien.level() * 300 - values.value(alien) - Values.CARD;
                yield gain > 0 ? yes(gain, alien.ref(), alien.level() + " A-Counters on theirs") : no("worth " + gain);
            }
            case FOG_CONTROL -> main && board.me().fieldMonsters().filter(Card::faceUp).count() >= 2 ? yes(1, null, "Fog Counters for its Cloudians")
                    : no("needs a Cloudian to keep");
            case WILD_FIRE -> {
                if (!main || board.myLp() <= WILD_FIRE_LP || !rules.lpSafe(WILD_FIRE_LP, List.of(), 0, board)) yield no("in the bot's Main Phase, out of lethal range");
                int theirs = board.opponent().fieldMonsters().mapToInt(c -> values.worth(c, board)).sum();
                int mine = board.me().fieldMonsters().mapToInt(values::value).sum();
                int gain = theirs - mine - lostAttacks - Values.CARD;
                yield gain > 0 ? yes(gain, null, "a board wipe worth " + theirs + " against " + mine) : no("worth " + gain);
            }
            case BRAINWASHING_BEAM -> rules.steal(null, false, true, board);
            case RUTHLESS_DENIAL -> {
                if (!main || myLeast == null || board.opponent().handCount() == 0) yield no("in the bot's Main Phase, with a monster and their hand");
                int sent = Values.isToken(myLeast) || rules.threatened(myLeast, board) ? 0 : rules.tributeValue(myLeast);
                yield sent < Values.CARD ? yes(1, myLeast.ref(), "a card of theirs for a monster worth less") : no("its monster is worth more");
            }
            case PRIMAL_SEED -> main && board.me().banished().size() >= 2 ? yes(Values.CARD, null, "two banished cards back") : no("fewer than two banished cards");
            case RETURN_OF_THE_DOOMED -> {
                Card lost = coverage.tier2.lostInBattle(board);
                Card discard = board.me().hand().stream().filter(Card::isMonster).min(Comparator.comparingInt(this::handWorth)).orElse(null);
                if (lost == null || discard == null) yield no("no monster lost in battle, or none to discard");
                int gain = values.value(lost) - handWorth(discard);
                yield gain > 0 ? yes(gain, null, "its " + lost.attack() + " back") : no("worth " + gain);
            }
            case FINE, THE_CHEERFUL_COFFIN -> {
                if (!main || !usesGraveyard(board)) yield no("only when the bot's cards use the Graveyard");
                long dead = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card()))
                        .filter(c -> (code == FINE || c.isMonster()) && coverage.tier2.deadWorth(c, board) == 0).count();
                yield dead >= (code == FINE ? 2 : 1) ? yes(1, null, "Graveyard fuel from cards it can't use") : no("would discard cards it can use");
            }
            case NEXT_TO_BE_LOST -> main && usesGraveyard(board) && (!coverage.knowsDeck()
                    || board.me().fieldMonsters().anyMatch(c -> c.faceUp() && coverage.inDeck(board, c.code()))) ? yes(1, null, "a copy into the Graveyard for its revival") : no("only when the bot uses the Graveyard");
            case SNAKE_RAIN -> main && (values.memory().inDeckList(VENNOMINAGA) || values.memory().inDeckList(VENNOMINON)
                    || CoverageTier3.shown(board.me(), true).stream().anyMatch(c -> c.code() == VENNOMINAGA || c.code() == VENNOMINON))
                    ? yes(1, null, "Reptiles for its Snake Deity") : no("only with a Snake Deity");
            case RAY_OF_HOPE, GRAVEYARD_IN_THE_FOURTH_DIMENSION, VOLCANIC_RECHARGE, FAIRY_GUARDIAN -> main && board.me().deckCount() <= 5
                    ? yes(1, null, "cards back into a thin deck") : no("only when the deck is low");
            case CRYSTAL_BEAST_COBALT_EAGLE -> {
                Card lost = board.me().fieldMonsters().filter(c -> c.faceUp() && rules.threatened(c, board) && (self == null || !CardRules.same(c, self)))
                        .findFirst().orElse(null);
                yield lost == null ? no("no Crystal Beast about to be lost") : yes(1, lost.ref(), "back on top of the deck before it's lost");
            }
            case COUNTER_GEM -> {
                long beasts = board.me().graveyard().stream().filter(Card::isMonster).count();
                long others = board.me().fieldSpells().filter(c -> !CardRules.same(c, self == null ? c : self) && c.sequence() < 5).count();
                yield main && board.phase() == MAIN1 && beasts >= COUNTER_GEM_LEAST && others <= 1
                        ? yes(1, null, "its Crystal Beasts back for this turn") : no("needs three Crystal Beasts to use this turn");
            }
            default -> no("not a tier 1 sacrifice");
        };
    }

    /** Whether the bot's cards use the Graveyard (revival, Graveyard effects): Fine, The Cheerful Coffin, Next to be Lost. */
    private boolean usesGraveyard(Board board) {
        return board.me().hand().stream().anyMatch(c -> c.code() != 0 && (coverage.tier3.usesGraveyard(c) || values.tags().effects(c.code()).stream()
                .anyMatch(e -> CardRules.family(e, c.isMonster() ? "monster" : "spell") == CardRules.Family.REVIVAL)));
    }

    private static CardTags.Effect destroyOne() {
        return new CardTags.Effect("activate", List.of("destroy"), "opp", "monster", "target", 1, null, List.of(), List.of(),
                null, null, false, false, false, List.of(), false, false, null, false);
    }

    private int handWorth(Card c) {
        return c.isMonster() ? Math.max(Values.CARD, Math.max(c.attack(), c.defense())) : Values.CARD;
    }

    // ---- 8. narrow use

    private CardRules.Verdict narrow(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        return switch (code) {
            case ETERNAL_DREAD -> board.me().fieldSpells().anyMatch(c -> c.faceUp() && c.code() == CLOCK_TOWER_PRISON)
                    ? yes(1, null, "on its own Clock Tower Prison") : no("only on the bot's own Clock Tower Prison");
            case ARCHFIENDS_OATH -> board.me().deckTop() != null && board.myLp() > OATH_LP && rules.lpSafe(OATH_LP, List.of(), 0, board)
                    ? yes(1, null, "names its face-up top card") : no("only while its deck's top card is face-up");
            case CARD_SHUFFLE -> {
                Card top = board.me().deckTop();
                boolean dead = top != null && (coverage.tier3.dead(top, board) || TABLE.get(top.code()) == Cover.BLUFF);
                yield dead && rules.lpSafe(CARD_SHUFFLE_LP, List.of(), 0, board) ? yes(1, null, "shuffles away a dead top card")
                        : no("only on a face-up top card it can't use");
            }
            case COUNTER_CLEANER, EXHAUSTING_SPELL -> {
                // Counters help the card they're on, but an A-Counter on a monster is its controller's loss.
                int theirs, mine;
                if (code == EXHAUSTING_SPELL) {
                    theirs = counters(board.opponent(), COUNTER_SPELL, false);
                    mine = counters(board.me(), COUNTER_SPELL, false);
                } else {
                    theirs = counters(board.opponent(), -1, false) + counters(board.me(), COUNTER_A, true);
                    mine = counters(board.me(), -1, false) + counters(board.opponent(), COUNTER_A, true);
                }
                yield theirs > mine ? yes(theirs - mine, null, "removes " + theirs + " counters that help them against " + mine)
                        : no("removes the bot's as much");
            }
            case PYRO_CLOCK_OF_DESTINY -> {
                boolean own = board.me().fieldSpells().anyMatch(c -> c.faceUp() && (c.code() == DESTINY_BOARD || c.code() == THE_FIRST_SARCOPHAGUS
                        || c.code() == FINAL_COUNTDOWN));
                boolean theirLock = board.opponent().fieldSpells().anyMatch(c -> c.faceUp() && c.code() == SWORDS_OF_REVEALING_LIGHT);
                yield own || theirLock ? yes(1, null, own ? "speeds its own countdown" : "ends their lock early") : no("no countdown to move");
            }
            case SOLOMONS_LAWBOOK -> {
                boolean before = !board.myTurn() && board.phase() == END || board.myTurn() && board.phase() == DRAW;
                boolean costs = Stream.concat(board.me().fieldMonsters(), board.me().fieldSpells()).anyMatch(c -> c.faceUp()
                        && (c.code() == DESROOK_ARCHFIEND || c.code() == DEGENERATE_CIRCUIT || c.code() == THE_REGULATION_OF_TRIBE));
                yield before && costs ? yes(1, null, "skips a Standby Phase that costs it") : no("only before a Standby Phase that costs it");
            }
            case LIFE_EQUALIZER -> board.myLp() < board.opponentLp() ? yes(Values.CARD, null, "the bot is the one behind") : no("only while behind");
            case SELF_DESTRUCT_BUTTON -> {
                int next = Values.damageNextTurn(board.opponent().fieldMonsters().toList(), 0);
                boolean loses = next >= board.myLp() && board.me().fieldMonsters().noneMatch(Card::faceUp);
                yield loses ? yes(1, null, "desperation: a draw beats the loss next turn") : no("desperation only");
            }
            case SUPER_REJUVENATION -> dragonsSpentThisTurn(board) > 0 ? yes(1, null, "draws for its spent Dragons") : no("no Dragon spent this turn");
            case LUCKY_CLOUD -> {
                boolean pair = board.me().fieldMonsters().filter(Card::faceUp).collect(java.util.stream.Collectors.groupingBy(Card::code,
                        java.util.stream.Collectors.counting())).values().stream().anyMatch(n -> n >= 2);
                yield pair ? yes(2 * Values.CARD, null, "two of a name summoned") : no("needs two Cloudians of a name");
            }
            case REMOVE_BRAINWASHING -> {
                if (board.chain().isEmpty() || board.chain().getLast().player() == board.seat()) yield no("on their steal");
                boolean steal = values.tags().effects(board.chain().getLast().code()).stream().anyMatch(e -> e.does("control"));
                yield steal ? yes(Values.CARD, null, "their steal goes back") : no("on their steal");
            }
            case GIFT_CARD, DARK_CURE -> board.me().fieldSpells().anyMatch(c -> c.faceUp() && c.code() == BAD_REACTION_TO_SIMOCHI)
                    ? yes(code == GIFT_CARD ? 3000 : 1, null, "Bad Reaction to Simochi turns it into damage") : no("only with Bad Reaction to Simochi up");
            case BOSS_RUSH -> board.myTurn() && board.phase() == MAIN2 && hand(board).findAny().isEmpty()
                    ? yes(1, null, "no Normal Summon to lose") : no("after the bot's Normal Summon is spent for good");
            case BUBBLE_ILLUSION -> main && board.me().hand().stream().anyMatch(Card::isTrap) ? yes(1, null, "a Trap from the hand this turn")
                    : no("no Trap in hand");
            case D_TRIBE -> {
                boolean dragonCard = board.me().hand().stream().anyMatch(c -> c.code() == CoverageRules.DRAGONS_MIRROR || c.code() == STAMPING_DESTRUCTION);
                boolean dragon = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && (c.race() & RACE_DRAGON) != 0);
                yield dragonCard && !dragon && main ? yes(1, null, "makes its Dragon card work") : no("no Dragon card it enables");
            }
            default -> no("not a tier 1 narrow card");
        };
    }

    /**
     * A side's counters of {@code kind} (-1: any) on its cards: with {@code aOnMonsters} only the A-Counters on its
     * monsters (a loss to it), else every counter but those.
     */
    private static int counters(Side side, int kind, boolean aOnMonsters) {
        if (aOnMonsters) return side.fieldMonsters().mapToInt(c -> counters(c, COUNTER_A)).sum();
        return Stream.concat(side.fieldMonsters(), side.fieldSpells()).mapToInt(c -> c.counters().stream()
                .filter(x -> (kind == -1 || (x.type() & 0xffff) == kind) && !(c.isMonster() && (x.type() & 0xffff) == COUNTER_A))
                .mapToInt(Board.Counter::count).sum()).sum();
    }

    private static int counters(Card c, int kind) {
        if (c == null) return 0;
        return c.counters().stream().filter(x -> kind == -1 || (x.type() & 0xffff) == kind).mapToInt(Board.Counter::count).sum();
    }

    /** The bot's Dragons sent from hand or field to the Graveyard by a cost or Tribute this turn, as the messages go. */
    private static int dragonsSpentThisTurn(Board board) {
        int n = 0;
        for (Message m : board.recent()) {
            if (m instanceof Message.Move mv && mv.from().controller() == board.seat() && mv.to().location() == LOCATION_GRAVE
                    && (mv.from().location() == LOCATION_HAND || mv.from().location() == LOCATION_MZONE)
                    && (mv.reason() & Message.REASON_BATTLE) == 0) {
                Card c = board.find(mv.to());
                if (c != null && (c.race() & RACE_DRAGON) != 0) n++;
            }
        }
        return n;
    }

    // ---- helpers

    /** A face-up card's own effect, not its activation; or a monster's. */
    private static boolean isEffect(Activatable a, Board board) {
        Card c = board.find(a.card());
        return c != null && c.faceUp() && (a.card().location() == LOCATION_SZONE || a.card().location() == LOCATION_MZONE);
    }

    private static boolean isField(Activatable a, Board board) {
        Card c = board.find(a.card());
        return c != null && (c.type() & TYPE_FIELD) != 0;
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
}
