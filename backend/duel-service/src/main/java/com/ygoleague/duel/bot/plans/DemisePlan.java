package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Layer;
import com.ygoleague.duel.bot.Narrow;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.Attacker;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectPosition;
import com.ygoleague.duel.engine.Message.SelectSum;
import com.ygoleague.duel.engine.Message.SelectTribute;
import com.ygoleague.duel.engine.Message.SumCard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static com.ygoleague.duel.engine.Board.LOCATION_GRAVE;
import static com.ygoleague.duel.engine.Board.LOCATION_HAND;
import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;
import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;
import static com.ygoleague.duel.engine.Board.POS_FACEDOWN_DEFENSE;
import static com.ygoleague.duel.engine.Board.POS_FACEUP_ATTACK;
import static com.ygoleague.duel.engine.Board.POS_FACEUP_DEFENSE;

/**
 * Theo's Demise, King of Armageddon plan (YGO-152; docs/deck-plans/demise.md, from his old duel sim's notes): fix the
 * hand until it holds Demise and a Ritual Spell, wipe the field with Demise when the opponent has backrow or several
 * monsters, pick ritual materials that stock the Graveyard for Doom Dozer, and keep the rest of the turn tidy. Where
 * it speaks, it wins over the card rules (Theo, 2026-12-10); everything else is the generic bot's.
 * <p>
 * Which card an effect's pick belongs to is the top of the chain (the trace in the doc): Trade-In's discard, Gold
 * Sarcophagus's and the searchers' picks, the Ritual Spells' monster and materials. Attacks and the turn's wipe are
 * remembered here, since the plan answers what follows from its own choices.
 */
final class DemisePlan implements Layer {

    static final String ID = "demise-koa";

    static final int DEMISE = 72426662, DOZER = 76039636, MAB = 65957473, NEO = 16587243, KNIGHT = 35052053,
            MANJU = 95492061, SENJU = 23401839, SONIC = 57617178,
            ARA = 46052429, EOTW = 8198712, TRADE_IN = 38120068, GOLD = 75500286, HAND_DESTRUCTION = 74519184,
            HEAVY_STORM = 19613556, TRUNADE = 42703248, FORCED_CEASEFIRE = 97806240, SWING = 96765646, MEGAMORPH = 22046459,
            COMMON_CHARITY = 40465719, KARMA_CUT = 71587526, GARZETT = 47942531, MAJU_GARZETT = 8794435;

    static final Set<Integer> SEARCHERS = Set.of(MANJU, SENJU, SONIC);
    static final Set<Integer> RITUALS = Set.of(ARA, EOTW);
    /** Kept by Hand Destruction (and any discard) as long as there's anything else: the combo and its helpers. */
    static final List<Integer> KEEP = List.of(DEMISE, ARA, EOTW, MANJU, SENJU, SONIC, HEAVY_STORM, TRUNADE, DOZER);

    static final long RACE_INSECT = 0x800;
    static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20;
    /** The wipe costs 2000 LP: at 2000 or less it can't be paid (or would end the duel). */
    static final int WIPE_COST = 2000;
    /** A face-down monster is attacked only by something this strong (its stats are unknown). */
    static final int FACE_DOWN_ATTACK = 2400;
    /** Karma Cut on an attacker this strong (Theo). */
    static final int KARMA_CUT_ATTACK = 2400;
    static final int POSITION_FLOOR = 1900, POSITION_MARGIN = 300;
    /** A Tribute with this much original ATK or more makes Great Maju Garzett big (twice it). */
    static final int GARZETT_MIN = 1400;

    private final Cards cards;

    private int turn = -1;
    /** The opponent's board called for a wipe this turn: kept once decided, so clearing their backrow first doesn't undo it. */
    private boolean wipePlanned;
    private boolean wiped;
    /** Demise monsters on the field when the turn began, by zone: "already on the field" (Theo's weak-board rule). */
    private final Set<Integer> demiseAtStart = new HashSet<>();
    private final Map<String, Integer> uses = new HashMap<>();
    /** The attack the plan chose: its target is picked next. */
    private Integer attackTarget;
    /** Swing of Memories revives a Normal Insect as End of the World's Tribute: which one. */
    private Integer swingFor;
    /** The monster Megamorph goes on (the lethal line it was played for). */
    private Integer megamorphOn;
    /** The opponent's Garzett Megamorph goes on (YGO-178: his original ATK is 0, so it makes him 0), by zone. */
    private Integer megamorphTheirs;
    /** The bot has Normal Summoned or Set this turn. */
    private boolean normalSummoned;
    /** The monster Great Maju Garzett is Tributed with (the lethal line it was summoned for), by zone. */
    private Integer garzettTribute;

    DemisePlan(Cards cards) {
        this.cards = cards;
    }

    @Override
    public Optional<byte[]> answer(Prompt prompt, Board board, Bot below) {
        newTurn(board);
        if (board.myTurn() && com.ygoleague.duel.bot.GenericBot.normalSummonSeen(board)) normalSummoned = true;
        if (prompt.player() != board.seat()) return Optional.empty();
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectBattleCmd m -> Optional.of(battle(m, board, below));
            case SelectChain m -> Optional.of(chain(m, board, below));
            case SelectCard m -> selectCard(m, board);
            case SelectSum m -> sum(m, board);
            case SelectPosition m -> position(m, board);
            case SelectTribute m -> tribute(m, board);
            default -> Optional.empty();
        };
    }

    private void newTurn(Board board) {
        if (board.turn() == turn) return;
        turn = board.turn();
        wipePlanned = false;
        wiped = false;
        uses.clear();
        attackTarget = null;
        swingFor = null;
        megamorphOn = null;
        megamorphTheirs = null;
        normalSummoned = false;
        garzettTribute = null;
        demiseAtStart.clear();
        board.me().fieldMonsters().filter(c -> c.code() == DEMISE).forEach(c -> demiseAtStart.add(c.sequence()));
    }

    // ---- the hand

    /** What the hand holds of the combo (Theo: Demise and a Ritual Spell) and of the searchers that complete it. */
    record Hand(List<Integer> codes) {
        int count(int code) {
            return (int) codes.stream().filter(c -> c == code).count();
        }

        boolean has(int code) {
            return codes.contains(code);
        }

        boolean missingDemise() {
            return !has(DEMISE);
        }

        boolean missingRitual() {
            return !has(ARA) && !has(EOTW);
        }

        boolean anySearcher() {
            return codes.stream().anyMatch(SEARCHERS::contains);
        }

        /** Theo: missing Demise or a Ritual Spell, and no searcher. */
        boolean bad() {
            return (missingDemise() || missingRitual()) && !anySearcher();
        }

        boolean complete() {
            return !missingDemise() && !missingRitual();
        }
    }

    static Hand hand(Board board) {
        return new Hand(board.me().hand().stream().map(Card::code).toList());
    }

    /**
     * Trade-In's discard, best first (Theo): any Metal Armored Bug, a second Doom Dozer, a second Demise; on a bad hand
     * also Doom Dozer, then Demise if there's no Ritual Spell. Empty: nothing may go, so Trade-In waits.
     */
    static List<Integer> tradeInDiscards(Hand h) {
        List<Integer> out = new ArrayList<>();
        if (h.has(MAB)) out.add(MAB);
        if (h.count(DOZER) >= 2) out.add(DOZER);
        if (h.count(DEMISE) >= 2) out.add(DEMISE);
        if (h.bad()) {
            if (h.has(DOZER) && !out.contains(DOZER)) out.add(DOZER);
            if (h.has(DEMISE) && h.missingRitual() && !out.contains(DEMISE)) out.add(DEMISE);
        }
        return out;
    }

    /**
     * The searcher to Normal Summon when a piece is missing (Theo): both missing, Manju, Senju, Sonic Bird; only Demise,
     * Senju, Manju; only the Ritual Spell, Sonic Bird, Manju. Null when the hand is complete.
     */
    static Integer searcherFor(Hand h, Set<Integer> summonable) {
        List<Integer> order;
        if (h.missingDemise() && h.missingRitual()) order = List.of(MANJU, SENJU, SONIC);
        else if (h.missingDemise()) order = List.of(SENJU, MANJU);
        else if (h.missingRitual()) order = List.of(SONIC, MANJU);
        else return null;
        return order.stream().filter(summonable::contains).findFirst().orElse(null);
    }

    /**
     * What Manju fetches (Theo): the piece the other searchers in hand can't cover, Advanced Ritual Art by default.
     * Manju's own copy is the one resolving, so a second Manju in hand counts as covering either.
     */
    static int manjuTarget(Hand h) {
        boolean demiseCovered = !h.missingDemise() || h.has(SENJU) || h.count(MANJU) >= 2;
        boolean ritualCovered = !h.missingRitual() || h.has(SONIC) || h.count(MANJU) >= 2;
        if (!demiseCovered && ritualCovered) return DEMISE;
        if (h.missingDemise() && !h.missingRitual()) return DEMISE;
        return ARA;
    }

    /** Doom Dozer in hand and fewer than 2 Insects to banish for it: Hand Destruction can dump Normal Insects (Theo). */
    private boolean dozerNeedsInsects(Board board, Hand h) {
        long insects = board.me().graveyard().stream().filter(c -> insect(c.code())).count();
        boolean normalInsectInHand = h.codes().stream().anyMatch(c -> insect(c) && normal(c));
        return h.has(DOZER) && insects < 2 && normalInsectInHand;
    }

    /**
     * Cards to discard, best first (Hand Destruction, Karma Cut's cost): Normal Insects (Neo Bug, Insect Knight, Metal
     * Armored Bug), then anything outside the combo, then the combo's cards from least to most needed (Theo's keep list).
     */
    private List<Integer> discardOrder(List<CardRef> options) {
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) idx.add(i);
        idx.sort(Comparator.comparingInt(i -> discardRank(options.get(i).code())));
        return idx;
    }

    private int discardRank(int code) {
        if (insect(code) && normal(code)) return 0;
        int keep = KEEP.indexOf(code);
        return keep < 0 ? 1 : 100 - keep;   // Doom Dozer goes before Storm, ..., Demise last
    }

    // ---- the wipe

    /**
     * Whether the opponent's board calls for Demise's wipe (Theo): any backrow (a Field Spell like Harpies' Hunting
     * Ground counts) or more than one monster. On a weak board (one monster, no backrow): not if a Demise was already
     * out when the turn began (just attack), else only with no other monster worth keeping. Never at 2000 LP or less.
     */
    boolean wipeWanted(Board board, Card demise) {
        if (board.myLp() <= WIPE_COST) return false;
        long monsters = board.opponent().fieldMonsters().count();
        boolean backrow = board.opponent().fieldSpells().findAny().isPresent();
        if (backrow || monsters > 1) return true;
        if (monsters == 0) return false;
        if (demise != null && demiseAtStart.contains(demise.sequence())) return false;
        return board.me().fieldMonsters().noneMatch(c -> c.code() != DEMISE && worthKeeping(c));
    }

    /** Claude's reading of "a monster worth keeping": anything but a searcher (they've done their job). */
    static boolean worthKeeping(Card c) {
        return !SEARCHERS.contains(c.code());
    }

    private boolean opponentHasCards(Board board) {
        return board.opponent().fieldMonsters().findAny().isPresent() || board.opponent().fieldSpells().findAny().isPresent();
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        Hand h = hand(board);
        Set<Integer> summonable = new HashSet<>(m.summonable().stream().map(CardRef::code).toList());
        boolean firstTurnFirst = board.turn() == 1 && board.myTurn();
        Card demiseOut = board.me().fieldMonsters().filter(c -> c.code() == DEMISE && c.faceUp()).findFirst().orElse(null);
        boolean canRitual = h.has(DEMISE) && !firstTurnFirst && ritualSpell(m, board) != null;
        if (!wipePlanned && board.myLp() > WIPE_COST && (demiseOut != null || canRitual) && wipeWanted(board, demiseOut)) wipePlanned = true;

        // 1. Trade-In, when something may go (draws first, rule 20).
        if (!tradeInDiscards(h).isEmpty()) {
            Integer i = activation(m, TRADE_IN);
            if (i != null && use("trade-in")) return Answers.command(ACTIVATE, i);
        }
        // 1b. With Demise already out, the wipe comes before a searcher's summon, which it would destroy (YGO-166).
        Integer earlyWipe = demiseEffect(m);
        boolean backrowToClear = board.opponent().fieldSpells().findAny().isPresent()
                && List.of(HEAVY_STORM, TRUNADE, FORCED_CEASEFIRE).stream().anyMatch(c -> activation(m, c) != null);
        if (demiseOut != null && earlyWipe != null && wipePlanned && !backrowToClear && opponentHasCards(board)
                && board.myLp() > WIPE_COST && use("wipe")) {
            wiped = true;
            return Answers.command(ACTIVATE, earlyWipe);
        }
        // 2. A searcher, when a piece is missing.
        Integer searcher = searcherFor(h, summonable);
        if (searcher != null) {
            Integer i = index(m.summonable(), searcher);
            if (i != null && use("searcher")) return Answers.command(SUMMON, i);
        }
        // 3. Hand Destruction: dig for a missing piece, or dump Normal Insects for Doom Dozer.
        if (!h.complete() || dozerNeedsInsects(board, h)) {
            Integer i = activation(m, HAND_DESTRUCTION);
            if (i != null && use("hand-destruction")) return Answers.command(ACTIVATE, i);
        }
        // 4. The wipe: their backrow first (Heavy Storm, Giant Trunade, Forced Ceasefire), then the Ritual, then Demise.
        if (wipePlanned && board.opponent().fieldSpells().findAny().isPresent()) {
            for (int clear : List.of(HEAVY_STORM, TRUNADE, FORCED_CEASEFIRE)) {
                Integer i = activation(m, clear);
                if (i != null && use("clear:" + clear)) return Answers.command(ACTIVATE, i);
            }
        }
        if (canRitual) {
            Integer i = ritualSpell(m, board);
            if (i != null && use("ritual")) return Answers.command(ACTIVATE, i);
        }
        Integer wipe = demiseEffect(m);
        if (wipe != null && wipePlanned && opponentHasCards(board) && board.myLp() > WIPE_COST && use("wipe")) {
            wiped = true;
            return Answers.command(ACTIVATE, wipe);
        }
        // 5. Doom Dozer whenever it can come out (2 Insects in the Graveyard).
        Integer dozer = index(m.specialSummonable(), DOZER);
        if (dozer != null && use("dozer")) return Answers.command(SPECIAL_SUMMON, dozer);
        // 6. Swing of Memories: after the wipe or into an empty board; or to revive End of the World's missing Tribute.
        Integer swing = activation(m, SWING);
        if (swing != null && swingWanted(board, h, m) && use("swing")) return Answers.command(ACTIVATE, swing);
        // 7. Great Maju Garzett, for lethal only (Theo: think of him as a Megamorph): Tributing the right monster (Dozer)
        // after the wipe makes the attack lethal, alone or with Megamorph on another monster. Before the Normal Summon,
        // which he needs.
        Integer garzett = index(m.summonable(), GARZETT);
        if (garzett != null && garzettLethal(board, activation(m, MEGAMORPH) != null) && use("garzett")) return Answers.command(SUMMON, garzett);
        // 7b. Garzett when he's big (Theo, 2026-12-12, from YGO-166's branch-point test): he beats their strongest monster.
        if (garzett != null && garzettBig(board) && use("garzett-big")) return Answers.command(SUMMON, garzett);
        // 8. The Normal Summon: Insect Knight, Neo Bug, then searchers; Set instead when it would end up in defense anyway.
        for (int code : List.of(KNIGHT, NEO, MANJU, SENJU, SONIC)) {
            if (!summonable.contains(code)) continue;
            // Searchers are summoned face-up even when they'd be outclassed: Set, they search nothing (Theo, 2026-12-12).
            // Below the threshold it's Set, unless it beats everything of theirs face-up (Theo, 2026-12-13, from YGO-171's
            // branch-point test: Neo Bug and Insect Knight Set into an empty field, search right 23 to 2).
            if (attack(code) < threshold(board) && attack(code) <= theirBest(board) && !SEARCHERS.contains(code)) {
                Integer set = index(m.monsterSettable(), code);
                if (set != null && use("normal")) return Answers.command(SET_MONSTER, set);
            } else {
                Integer i = index(m.summonable(), code);
                if (i != null && use("normal")) return Answers.command(SUMMON, i);
            }
            break;
        }
        // 9. Megamorph: only after a wipe, behind on LP, when it makes lethal.
        Integer mega = activation(m, MEGAMORPH);
        if (mega != null && megamorphLethal(board) && use("megamorph")) return Answers.command(ACTIVATE, mega);
        // 9b. Megamorph on their Garzett at any LP (Theo, 2026-12-14, YGO-178): his original ATK is 0, so doubled or
        // halved he's 0 (search right 28, wrong 1). With more LP than theirs it's the card rules' weakener too (below).
        if (mega != null && megamorphOnGarzett(board) && use("megamorph-garzett")) return Answers.command(ACTIVATE, mega);
        // 10. Positions before the turn ends (Theo's End Phase rule).
        if (board.phase() == MAIN2 || (board.phase() == MAIN1 && !m.canBattle())) {
            for (int i = 0; i < m.repositionable().size(); i++) {
                Card c = board.find(m.repositionable().get(i));
                if (c != null && wrongPosition(c, board) && use("position:" + c.sequence())) return Answers.command(REPOSITION, i);
            }
        }
        // The rest is the card rules', without what Theo's rules forbid.
        // End-of-turn positions are Theo's End Phase rule (step 10), not the card rules' (YGO-171's switch to Attack).
        boolean turnEnds = board.phase() == MAIN2 || board.phase() == MAIN1 && !m.canBattle();
        Predicate<CardRef> ownPosition = r -> turnEnds && r.location() == LOCATION_MZONE && m.repositionable().contains(r)
                && m.activatable().stream().noneMatch(a -> a.card().equals(r));
        Predicate<CardRef> noSet = r -> r.location() == LOCATION_HAND && (r.code() == GARZETT || !setAllowed(r.code(), h))
                || ownPosition.test(r);
        Predicate<Activatable> noEffect = a -> !effectAllowed(a, board, h, firstTurnFirst);
        return Narrow.idle(m, board, below, noSet, noEffect);
    }

    static final int SUMMON = 0, SPECIAL_SUMMON = 1, REPOSITION = 2, SET_MONSTER = 3, ACTIVATE = 5;

    /**
     * Which Ritual Spell to Summon Demise with: End of the World when the wipe is coming and the field holds its Tribute
     * (those monsters die anyway), else Advanced Ritual Art (it costs nothing and stocks the Graveyard for Doom Dozer),
     * else End of the World. Claude's call: Theo's notes rank searches, not the two spells.
     */
    private Integer ritualSpell(SelectIdleCmd m, Board board) {
        Integer ara = activation(m, ARA), eotw = activation(m, EOTW);
        boolean fieldFodder = board.me().fieldMonsters().anyMatch(c -> c.code() != DEMISE && c.level() >= 8)
                || board.me().fieldMonsters().filter(c -> c.level() == 4).count() >= 2;
        // Theo: with Doom Dozer in hand and fewer than 2 Insects in the Graveyard, Advanced Ritual Art (its materials are
        // Insects from the Deck), unless the Insects still needed are on the field and End of the World sends them there.
        if (hand(board).has(DOZER) && ara != null) {
            long need = 2 - board.me().graveyard().stream().filter(c -> insect(c.code())).count();
            long fieldInsects = board.me().fieldMonsters().filter(c -> c.code() != DEMISE && insect(c.code())).count();
            if (need > 0 && !(eotw != null && fieldInsects >= need)) return ara;
        }
        if (eotw != null && wipePlanned && fieldFodder) return eotw;
        return ara != null ? ara : eotw;
    }

    private static Integer demiseEffect(SelectIdleCmd m) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == DEMISE && c.location() == LOCATION_MZONE) return i;
        }
        return null;
    }

    /**
     * Swing of Memories (Theo): only after the wipe or into an empty board; or to revive a Normal Insect as End of the
     * World's Tribute when Demise is in hand and neither Ritual Spell can be played without it.
     */
    private boolean swingWanted(Board board, Hand h, SelectIdleCmd m) {
        List<Card> normals = board.me().graveyard().stream().filter(c -> normal(c.code())).toList();
        if (normals.isEmpty()) return false;
        if (wiped || board.opponent().fieldMonsters().findAny().isEmpty()) {
            swingFor = null;
            return true;
        }
        // Garzett's Tribute (Theo, 2026-12-14, YGO-178: search right 18, wrong 2): with Garzett in hand and the Normal
        // Summon free, a revived Normal whose doubled ATK makes him big (step 7b). It dies at the End Phase anyway.
        if (h.has(GARZETT) && !normalSummoned && !garzettBig(board)) {
            int theirBest = theirBest(board);
            Card pick = normals.stream().filter(c -> attack(c.code()) >= GARZETT_MIN && 2 * attack(c.code()) > theirBest)
                    .max(Comparator.comparingInt(c -> attack(c.code()))).orElse(null);
            if (pick != null) {
                garzettTribute = null;
                swingFor = pick.code();
                return true;
            }
        }
        boolean ritualStuck = h.has(DEMISE) && h.has(EOTW) && activation(m, ARA) == null && activation(m, EOTW) == null
                && !(board.turn() == 1 && board.myTurn());
        if (!ritualStuck) return false;
        int levels = board.me().hand().stream().filter(c -> c.isMonster() && c.code() != DEMISE).mapToInt(c -> level(c.code())).sum()
                + board.me().fieldMonsters().mapToInt(Card::level).sum() + (h.count(DEMISE) >= 2 ? 8 : 0);
        Card pick = normals.stream().filter(c -> levels + level(c.code()) >= 8)
                .min(Comparator.comparingInt(c -> level(c.code()))).orElse(null);
        if (pick == null) return false;
        swingFor = pick.code();
        return true;
    }

    /**
     * Megamorph (Theo): only after the wipe, with fewer LP than the opponent, when the attack with it is lethal. It sets
     * ATK to double the <em>original</em> ATK, so it never goes on Great Maju Garzett (original 0: he'd drop to 0; the
     * real ruling too). Remembers which monster it goes on.
     */
    private boolean megamorphLethal(Board board) {
        if (!wiped || board.myLp() >= board.opponentLp() || board.opponent().fieldMonsters().findAny().isPresent()) return false;
        List<Card> attackers = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList();
        int total = attackers.stream().mapToInt(Card::attack).sum();
        if (total >= board.opponentLp()) return false;   // lethal already: keep it
        Card best = attackers.stream().filter(c -> c.code() != GARZETT)
                .max(Comparator.comparingInt(c -> 2 * attack(c.code()) - c.attack())).orElse(null);
        if (best == null || total + 2 * attack(best.code()) - best.attack() < board.opponentLp()) return false;
        megamorphOn = best.sequence();
        return true;
    }

    /**
     * Megamorph on the opponent's Great Maju Garzett or Maju Garzett (Theo, 2026-12-14, YGO-178): it sets ATK from the
     * original, and theirs is 0, so at any LP he drops to 0 (not at equal LP, where Megamorph changes nothing). Their face-up one with the
     * most ATK.
     */
    private boolean megamorphOnGarzett(Board board) {
        if (board.myLp() == board.opponentLp()) return false;   // Megamorph changes nothing at equal LP
        Card g = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.attack() > 0 && (c.code() == GARZETT || c.code() == MAJU_GARZETT))
                .max(Comparator.comparingInt(Card::attack)).orElse(null);
        if (g == null) return false;
        megamorphTheirs = g.sequence();
        return true;
    }

    /**
     * Great Maju Garzett for lethal (Theo, 2026-12-10): with the opponent's field empty (after the wipe), Tributing one
     * of the bot's monsters (never Demise) for him (ATK: double the Tribute's original ATK) makes the attack lethal; or
     * would with Megamorph played after him (on another monster, after the wipe, behind on LP). Picks the Tribute that
     * deals the most: Doom Dozer or Metal Armored Bug (5600) before Insect Knight (3800).
     */
    private boolean garzettLethal(Board board, boolean megamorphInHand) {
        if (opponentHasCards(board)) return false;
        List<Card> mine = board.me().fieldMonsters().toList();
        int attacking = mine.stream().filter(c -> c.faceUp() && c.inAttack()).mapToInt(Card::attack).sum();
        Card best = null;
        int bestDamage = -1;
        for (Card t : mine) {
            if (t.code() == DEMISE) continue;
            int damage = attacking - (t.faceUp() && t.inAttack() ? t.attack() : 0) + 2 * attack(t.code());
            if (damage > bestDamage) {
                best = t;
                bestDamage = damage;
            }
        }
        if (best == null) return false;
        int extra = 0;
        if (megamorphInHand && wiped && board.myLp() < board.opponentLp()) {
            Card tribute = best;
            extra = mine.stream().filter(c -> c != tribute && c.faceUp() && c.inAttack())
                    .mapToInt(c -> 2 * attack(c.code()) - c.attack()).max().orElse(0);
        }
        if (bestDamage + Math.max(0, extra) < board.opponentLp()) return false;
        garzettTribute = best.sequence();
        return true;
    }

    /**
     * Garzett when he's big: the Tribute (any monster of the bot's with 1400+ original ATK, Demise only when nothing else
     * will do) makes him at least 1000 stronger than the Tribute and stronger than the opponent's strongest face-up
     * monster. In the branch-point test the Tribute was nearly always Demise after the wipe (4800).
     */
    private boolean garzettBig(Board board) {
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        Card best = null;
        for (Card t : board.me().fieldMonsters().filter(c -> c.code() != 0).toList()) {
            int doubled = 2 * attack(t.code());
            if (attack(t.code()) < GARZETT_MIN || doubled <= theirBest || doubled < t.attack() + 1000) continue;
            boolean better = best == null || (best.code() == DEMISE && t.code() != DEMISE)
                    || (best.code() == DEMISE) == (t.code() == DEMISE) && attack(t.code()) > attack(best.code());
            if (better) best = t;
        }
        if (best == null) return false;
        garzettTribute = best.sequence();
        return true;
    }

    /** Garzett's Tribute: the monster his lethal line was worked out with. The rest is the card rules'. */
    private Optional<byte[]> tribute(SelectTribute m, Board board) {
        if (garzettTribute == null) return Optional.empty();
        for (int i = 0; i < m.cards().size(); i++) {
            CardRef r = m.cards().get(i).card();
            if (r.controller() == board.seat() && r.location() == LOCATION_MZONE && r.sequence() == garzettTribute) {
                garzettTribute = null;
                return Optional.of(Answers.cards(List.of(i)));
            }
        }
        return Optional.empty();
    }

    /** Theo's End Phase threshold: below the opponent's best attacker plus 300, or below 1900 if that's higher, defends. */
    static int threshold(Board board) {
        return Math.max(theirBest(board) + POSITION_MARGIN, POSITION_FLOOR);
    }

    /** Their strongest face-up monster's ATK, 0 for none. */
    static int theirBest(Board board) {
        return board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
    }

    /** Demise always attacks; anything else defends below the threshold and attacks at or above it. */
    private boolean wrongPosition(Card c, Board board) {
        boolean attack = c.code() == DEMISE || c.attack() >= threshold(board);
        return c.inAttack() != attack;
    }

    /** Theo's rules on Setting: Common Charity with a Normal monster in hand, Forced Ceasefire with Demise and no Storm or Trunade, Karma Cut with 2+ other cards. */
    private boolean setAllowed(int code, Hand h) {
        return switch (code) {
            case COMMON_CHARITY -> h.codes().stream().anyMatch(this::normalMonster);
            case FORCED_CEASEFIRE -> h.has(DEMISE) && !h.has(HEAVY_STORM) && !h.has(TRUNADE);
            case KARMA_CUT -> h.codes().size() - 1 >= 2;
            default -> true;
        };
    }

    /** The activations the plan keeps from the card rules (it plays these itself, when Theo says so). */
    private boolean effectAllowed(Activatable a, Board board, Hand h, boolean firstTurnFirst) {
        int code = a.card().code();
        return switch (code) {
            case TRADE_IN -> !tradeInDiscards(h).isEmpty();
            case HAND_DESTRUCTION -> !h.complete() || dozerNeedsInsects(board, h);
            case ARA, EOTW -> !firstTurnFirst && h.has(DEMISE);
            case DEMISE -> a.card().location() != LOCATION_MZONE || (wipePlanned && board.myLp() > WIPE_COST);
            case SWING -> false;
            // Halving their monster when the bot has more LP (Theo, 2026-12-14, YGO-178: 50 right, 19 wrong): the card
            // rules' weakener test decides, and places it.
            case MEGAMORPH -> board.myLp() > board.opponentLp();
            case COMMON_CHARITY -> h.codes().stream().anyMatch(this::normalMonster);
            default -> true;
        };
    }

    // ---- battle

    static final int ATTACK = 1, TO_MAIN2 = 2, BATTLE_END = 3;

    /**
     * Theo: the biggest monster attacks first, and only into something it beats; nothing to beat, no attack. Except the
     * monster Megamorph went on, which attacks first: Megamorph checks LP all the time, and once the other attacks put
     * the bot ahead it halves instead of doubling.
     */
    private byte[] battle(SelectBattleCmd m, Board board, Bot below) {
        List<Card> targets = board.opponent().fieldMonsters().toList();
        if (megamorphOn != null && board.myLp() < board.opponentLp()) {
            for (int i = 0; i < m.attackers().size(); i++) {
                Attacker a = m.attackers().get(i);
                Card c = board.find(a.card());
                if (c == null || c.sequence() != megamorphOn) continue;
                Card t = targets.isEmpty() || a.canAttackDirectly() ? null : beaten(c.attack(), targets);
                if (targets.isEmpty() || a.canAttackDirectly() || t != null) {
                    attackTarget = t == null ? null : t.sequence();
                    return Answers.command(ATTACK, i);
                }
            }
        }
        int best = -1, bestAtk = -1;
        Integer bestTarget = null;
        for (int i = 0; i < m.attackers().size(); i++) {
            Attacker a = m.attackers().get(i);
            Card c = board.find(a.card());
            if (c == null || c.attack() <= bestAtk) continue;
            if (targets.isEmpty() || a.canAttackDirectly()) {
                best = i;
                bestAtk = c.attack();
                bestTarget = null;
                continue;
            }
            Card t = beaten(c.attack(), targets);
            if (t != null) {
                best = i;
                bestAtk = c.attack();
                bestTarget = t.sequence();
            }
        }
        if (best >= 0 && bestTarget != null) {
            // Rule 27 (YGO-261): when the card rules would attack nothing, the monsters there bring or burn back more
            // than an attack gains (Zach's Pyramid Turtle, Reflect Bounder): the plan doesn't attack them either.
            byte[] rules = below.answer(m, board);
            int kind = java.nio.ByteBuffer.wrap(rules).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt() & 0xffff;
            if (kind != ATTACK) return rules;
        }
        if (best >= 0) {
            attackTarget = bestTarget;
            return Answers.command(ATTACK, best);
        }
        return Answers.command(m.canMain2() ? TO_MAIN2 : BATTLE_END, 0);
    }

    /** The strongest of {@code targets} an attacker with {@code atk} destroys and survives, or null. */
    static Card beaten(int atk, List<Card> targets) {
        Card out = null;
        for (Card t : targets) {
            boolean beats = !t.known() ? atk >= FACE_DOWN_ATTACK : t.inAttack() ? atk > t.attack() : atk > t.defense();
            if (beats && (out == null || stat(t) > stat(out))) out = t;
        }
        return out;
    }

    private static int stat(Card c) {
        return !c.known() ? 0 : c.inAttack() ? c.attack() : c.defense();
    }

    // ---- responses

    /**
     * Karma Cut (Theo): at an attacker that would destroy a key monster (Demise, Doom Dozer), deal lethal, or has 2400+
     * ATK; or in answer to an effect that targets it (Harpies' Hunting Ground). Common Charity only with a Normal monster
     * in hand. The rest is the card rules'.
     */
    private byte[] chain(SelectChain m, Board board, Bot below) {
        for (int i = 0; i < m.chains().size(); i++) {
            Activatable a = m.chains().get(i);
            if (a.card().code() == KARMA_CUT && karmaCutNow(a.card(), board) && use("karma-cut")) return Answers.index(i);
        }
        Hand h = hand(board);
        return Narrow.chain(m, board, below, a -> a.card().code() == KARMA_CUT
                || (a.card().code() == COMMON_CHARITY && h.codes().stream().noneMatch(this::normalMonster)));
    }

    private boolean karmaCutNow(CardRef karmaCut, Board board) {
        for (Message e : board.recent().reversed()) {
            if (e instanceof Message.BecomeTarget t && board.chain().stream().anyMatch(l -> l.player() != board.seat())
                    && t.cards().stream().anyMatch(c -> c.controller() == board.seat() && c.location() == karmaCut.location()
                    && c.sequence() == karmaCut.sequence())) return true;
            if (e instanceof Message.Attack at && at.attacker().controller() != board.seat()) {
                Card attacker = board.find(at.attacker());
                if (attacker == null) return false;
                if (attacker.attack() >= KARMA_CUT_ATTACK) return true;
                boolean direct = at.target() == null || at.target().code() == 0 && at.target().location() == 0;
                if (direct) return attacker.attack() >= board.myLp();
                Card target = board.find(at.target());
                return target != null && (target.code() == DEMISE || target.code() == DOZER)
                        && attacker.attack() > (target.inAttack() ? target.attack() : target.defense());
            }
        }
        return false;
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        List<CardRef> options = m.cards();
        if (attackTarget != null && options.stream().allMatch(r -> r.controller() != board.seat() && r.location() == LOCATION_MZONE)) {
            Integer target = attackTarget;
            attackTarget = null;
            for (int i = 0; i < options.size(); i++) if (options.get(i).sequence() == target) return pick(i);
        }
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        Hand h = hand(board);
        return switch (top) {
            case TRADE_IN -> first(options, tradeInDiscards(h));
            case GOLD -> h.bad() ? first(options, List.of(MANJU)) : first(options, List.of(HEAVY_STORM, TRUNADE));
            case SENJU -> first(options, List.of(DEMISE));
            case SONIC -> first(options, List.of(ARA, EOTW));
            case MANJU -> first(options, manjuTarget(h) == DEMISE ? List.of(DEMISE, ARA, EOTW) : List.of(ARA, EOTW, DEMISE));
            case HAND_DESTRUCTION, KARMA_CUT -> {
                boolean mine = options.stream().allMatch(r -> r.controller() == board.seat() && r.location() == LOCATION_HAND);
                if (mine) yield Optional.of(Answers.cards(discardOrder(options).subList(0, Math.max(m.min(), 1))));
                if (top == KARMA_CUT) yield karmaCutTarget(options, board);
                yield Optional.empty();
            }
            case SWING -> swingFor == null ? Optional.empty() : first(options, List.of(swingFor));
            case MEGAMORPH -> {
                if (megamorphTheirs != null) {
                    for (int i = 0; i < options.size(); i++) {
                        CardRef r = options.get(i);
                        if (r.controller() != board.seat() && r.location() == LOCATION_MZONE && r.sequence() == megamorphTheirs) yield pick(i);
                    }
                }
                if (megamorphOn == null) yield Optional.empty();
                for (int i = 0; i < options.size(); i++) {
                    CardRef r = options.get(i);
                    if (r.controller() == board.seat() && r.location() == LOCATION_MZONE && r.sequence() == megamorphOn) yield pick(i);
                }
                yield Optional.empty();
            }
            default -> Optional.empty();
        };
    }

    /** Karma Cut's target: the attacking monster, else their strongest. */
    private Optional<byte[]> karmaCutTarget(List<CardRef> options, Board board) {
        for (Message e : board.recent().reversed()) {
            if (e instanceof Message.Attack at && at.attacker().controller() != board.seat()) {
                for (int i = 0; i < options.size(); i++) {
                    CardRef r = options.get(i);
                    if (r.controller() == at.attacker().controller() && r.location() == at.attacker().location()
                            && r.sequence() == at.attacker().sequence()) return pick(i);
                }
            }
        }
        int best = -1, atk = -1;
        for (int i = 0; i < options.size(); i++) {
            Card c = board.find(options.get(i));
            if (c != null && c.attack() > atk) {
                best = i;
                atk = c.attack();
            }
        }
        return best < 0 ? Optional.empty() : pick(best);
    }

    // ---- ritual materials

    /**
     * Advanced Ritual Art (Theo): two Normal Level 4 Insects, Neo Bug first, to stock the Graveyard for Doom Dozer;
     * Metal Armored Bug instead when holding Swing of Memories and no Doom Dozer. End of the World: Theo's two orders,
     * one when the wipe is coming (the field dies anyway), one when it isn't (the hand first).
     */
    private Optional<byte[]> sum(SelectSum m, Board board) {
        Integer top = myChainTop(board);
        if (top == null || !m.mustSelect().isEmpty()) return Optional.empty();
        List<SumCard> opts = m.cards();
        Hand h = hand(board);
        List<List<Predicate<SumCard>>> combos = new ArrayList<>();
        Predicate<SumCard> l4Insect = s -> level(s.card().code()) == 4 && insect(s.card().code()) && normal(s.card().code());
        if (top == ARA) {
            if (h.has(SWING) && !h.has(DOZER)) combos.add(List.of(code(MAB)));
            combos.add(List.of(code(NEO), code(NEO)));
            combos.add(List.of(code(NEO), l4Insect));
            combos.add(List.of(l4Insect, l4Insect));
            combos.add(List.of(code(MAB)));
        } else if (top == EOTW) {
            Predicate<SumCard> l4Hand = s -> s.card().location() == LOCATION_HAND && level(s.card().code()) == 4;
            Predicate<SumCard> l4Field = s -> s.card().location() == LOCATION_MZONE && level(s.card().code()) == 4;
            Predicate<SumCard> l8Field = s -> s.card().location() == LOCATION_MZONE && level(s.card().code()) == 8;
            Predicate<SumCard> mabHand = s -> s.card().location() == LOCATION_HAND && s.card().code() == MAB;
            Predicate<SumCard> demiseHand = s -> s.card().location() == LOCATION_HAND && s.card().code() == DEMISE;
            Predicate<SumCard> dozerHand = s -> s.card().location() == LOCATION_HAND && s.card().code() == DOZER;
            if (wipePlanned) {
                combos.add(List.of(mabHand));
                combos.add(List.of(l8Field));
                combos.add(List.of(l4Field, l4Field));
                combos.add(List.of(demiseHand));
                combos.add(List.of(l4Field, l4Hand));
                combos.add(List.of(l4Hand, l4Hand));
                combos.add(List.of(dozerHand));
            } else {
                combos.add(List.of(mabHand));
                combos.add(List.of(demiseHand));
                combos.add(List.of(l4Hand, l4Hand));
                combos.add(List.of(dozerHand));
                combos.add(List.of(l8Field));
                combos.add(List.of(l4Field, l4Hand));
                combos.add(List.of(l4Field, l4Field));
            }
        } else {
            return Optional.empty();
        }
        for (List<Predicate<SumCard>> combo : combos) {
            List<Integer> chosen = match(opts, combo);
            if (chosen != null && levels(opts, chosen) == m.target() && chosen.size() >= m.min() && chosen.size() <= m.max())
                return Optional.of(Answers.cards(chosen));
        }
        return Optional.empty();
    }

    private static Predicate<SumCard> code(int code) {
        return s -> s.card().code() == code;
    }

    /** Distinct options matching each predicate in turn, or null. */
    private static List<Integer> match(List<SumCard> opts, List<Predicate<SumCard>> combo) {
        List<Integer> out = new ArrayList<>();
        for (Predicate<SumCard> p : combo) {
            int found = -1;
            for (int i = 0; i < opts.size() && found < 0; i++) if (!out.contains(i) && p.test(opts.get(i))) found = i;
            if (found < 0) return null;
            out.add(found);
        }
        return out;
    }

    private static int levels(List<SumCard> opts, List<Integer> chosen) {
        return chosen.stream().mapToInt(i -> opts.get(i).param() & 0xffff).sum();
    }

    // ---- positions

    /** Demise always in Attack Position; Doom Dozer by the threshold. The rest is the card rules'. */
    private Optional<byte[]> position(SelectPosition m, Board board) {
        boolean attack;
        if (m.code() == DEMISE) attack = true;
        else if (m.code() == DOZER) attack = attack(DOZER) >= threshold(board);
        else return Optional.empty();
        int[] order = attack ? new int[]{POS_FACEUP_ATTACK, POS_FACEUP_DEFENSE, POS_FACEDOWN_DEFENSE}
                : new int[]{POS_FACEUP_DEFENSE, POS_FACEDOWN_DEFENSE, POS_FACEUP_ATTACK};
        for (int p : order) if ((m.positions() & p) != 0) return Optional.of(Answers.index(p));
        return Optional.empty();
    }

    // ---- helpers

    /** The card whose effect is asking: the top link of the chain, if it's the plan's own. */
    private static Integer myChainTop(Board board) {
        if (board.chain().isEmpty()) return null;
        Board.Link top = board.chain().getLast();
        return top.player() == board.seat() ? top.code() : null;
    }

    private static Integer activation(SelectIdleCmd m, int code) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == code && c.location() != LOCATION_GRAVE) return i;
        }
        return null;
    }

    private static Integer index(List<CardRef> refs, int code) {
        for (int i = 0; i < refs.size(); i++) if (refs.get(i).code() == code) return i;
        return null;
    }

    private static Optional<byte[]> first(List<CardRef> options, List<Integer> wanted) {
        for (int code : wanted) for (int i = 0; i < options.size(); i++) if (options.get(i).code() == code) return pick(i);
        return Optional.empty();
    }

    private static Optional<byte[]> pick(int i) {
        return Optional.of(Answers.cards(List.of(i)));
    }

    /** At most twice per turn per action: the core may offer the same thing again, and the plan mustn't loop. */
    private boolean use(String key) {
        int n = uses.merge(key, 1, Integer::sum);
        return n <= 2;
    }

    private CardData data(int code) {
        return cards.card(code).orElse(null);
    }

    private int level(int code) {
        CardData d = data(code);
        return d == null ? 0 : d.level();
    }

    private int attack(int code) {
        CardData d = data(code);
        return d == null ? 0 : d.attack();
    }

    private boolean insect(int code) {
        CardData d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && (d.race() & RACE_INSECT) != 0;
    }

    private boolean normal(int code) {
        CardData d = data(code);
        return d != null && (d.type() & TYPE_NORMAL) != 0 && (d.type() & TYPE_EFFECT) == 0;
    }

    private boolean normalMonster(int code) {
        CardData d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && normal(code);
    }
}
