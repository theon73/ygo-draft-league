package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Bot level 1: rules of thumb that work for any deck, judging cards by what's on the board (ATK, DEF, position) and,
 * since YGO-119, by what their effects do as the card tags say ({@link CardTags}, read from the card scripts): the
 * card rules of docs/bot-card-rules.md ({@link CardRules}) decide its removal, equips, battle tricks, draws, revivals,
 * steals, burn, LP, attack traps, negation, position tricks, flip monsters and Tributes, by the value model ({@link
 * Values}) and what it remembers ({@link Memory}), in the turn order of rule 20. Cards the rules don't cover yet keep the rules of thumb
 * below. The fallback under smarter bots ({@link LayeredBot}), not meant to be fun on its own
 * (docs/duel-sim-plan.md, "Bots"; YGO-109).
 * <ul>
 *   <li><b>Main Phase:</b> activate every card or effect it may; Special Summon when it can; Normal (or Tribute)
 *       Summon the highest-ATK monster, tributing only for a stronger monster, or Set the best defender when the
 *       opponent has something bigger; switch positions to fight or to survive; Set traps and Quick-Play Spells before
 *       ending the turn.</li>
 *   <li><b>Battle:</b> attack directly when it can; otherwise attack the strongest monster it destroys without losing
 *       its own (a face-down one only with 1500+ ATK; an equal-ATK trade only with the opponent's strongest).</li>
 *   <li><b>Responses:</b> monster effects whenever offered; Spells and Traps only in answer to the opponent (their
 *       chain link, summon or attack) or at the end of the opponent's turn. Optional effects: yes.</li>
 *   <li><b>Choosing cards:</b> the opponent's most valuable; from its own deck or Graveyard, the most valuable; from
 *       its own hand or field (costs, discards, tributes), the least valuable. Declarations follow what the opponent
 *       has shown.</li>
 * </ul>
 * Ties keep the prompt's order; the few random choices come from the seed, so duels replay exactly.
 */
public final class GenericBot implements Bot {

    /** How often one effect is used in a turn, at most: stops loops on effects the core keeps offering. */
    private static final int USES_PER_TURN = 2;
    /**
     * YGO-277: how often each card was used by the fallback ("used whenever offered", no rule judging it), across every
     * generic bot in the process: the pool check reports the most used, which orders the card-rule work where the pool
     * has no Gauntlet tiers. Bounded by the number of distinct cards.
     */
    static final java.util.concurrent.ConcurrentHashMap<Integer, java.util.concurrent.atomic.LongAdder> FALLBACK_USES =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static void countFallback(int code) {
        FALLBACK_USES.computeIfAbsent(code, k -> new java.util.concurrent.atomic.LongAdder()).increment();
    }
    /** Main and Battle Phase decisions in a turn before the bot moves on regardless. */
    private static final int ACTIONS_PER_TURN = 60;
    /** What a card whose stats don't apply (a Spell, a Trap, a hidden card) is worth. */
    private static final int CARD_VALUE = 1000;
    /** What completing a pair in hand adds to a searched card (YGO-170): more than any card's own value. */
    private static final int MISSING_PIECE = 5000;

    private final Random rng;
    private final Cards cards;
    private final CardTags tags;
    private final Memory memory = new Memory();

    /** What it remembers of the duel (tests). */
    Memory memory() {
        return memory;
    }
    private final CardRules rules;
    private final CoverageRules coverage;
    /** Synchro, Xyz and Pendulum decisions (YGO-220). */
    private final ExtraDeckRules extraDeck;
    /** A Pendulum Summon the bot chose is being made: its card picks follow (YGO-220). */
    private boolean pendulumSummoning;
    /** The card a rule chose for the activation just made: the selection prompt that follows picks it. */
    private CardRef intent;

    private int turn = -1, actions;
    private final Map<String, Integer> uses = new HashMap<>();
    private final Set<Integer> skippedAttackers = new HashSet<>();
    /** The summon way chosen with the last Normal or Tribute Summon (rule 23): the core may ask which way next. */
    private int summonCode;
    private boolean summonOwnWay;
    /** The Tributes the last summon was worked out with (the Garzetts, YGO-157), for the Tribute prompt; else none. */
    private List<CardRef> plannedTributes = List.of();
    /** Two targets chosen together (Riryoku: the monster it halves, then the one that gains), for the next selection. */
    private List<CardRef> pairTargets = List.of();
    /** Set after choosing an attacker: the attack's target selection follows. */
    private Integer attacker, plannedTarget;
    /** The attack was forced (the Battle Phase couldn't end): its target prompt mustn't take it back. */
    private boolean forcedAttack;
    /** What an unknown face-down monster is taken to have, choosing a forced attack's target. */
    private static final int FACE_DOWN_STAT = 1500;

    public GenericBot(long seed, Cards cards) {
        this(seed, cards, CardTags.shipped());
    }

    public GenericBot(long seed, Cards cards, CardTags tags) {
        this.rng = new Random(seed);
        this.cards = cards;
        this.tags = tags;
        this.rules = new CardRules(new Values(tags, memory), cards, rng);
        this.coverage = new CoverageRules(rules, cards);
        this.extraDeck = new ExtraDeckRules(rules, cards, tags);
    }

    /** How bold it plays (YGO-186). */
    public GenericBot personality(Personality p) {
        rules.values().personality(p);
        return this;
    }

    @Override
    public void knowDeck(List<Integer> main) {
        memory.knowDeck(main);
    }

    @Override
    public void knowOpponentDeck(List<Integer> main) {
        memory.knowOpponentDeck(main);
    }

    /**
     * Hears why the bot didn't activate a card the engine offered in its Main Phase (YGO-207: the card-power run's
     * "why not played" report). The reason is the rule's own words, or which filter passed it over.
     */
    public interface Explain {
        void declined(int code, String reason);
    }

    private Explain explain;

    /** Reports to {@code explain} why offered cards aren't activated; null (the default) for no reports. */
    public GenericBot explain(Explain explain) {
        this.explain = explain;
        return this;
    }

    private void whySummon(int code, String reason) {
        if (explain != null) explain.declined(code, reason);
    }

    private void why(Activatable a, String reason) {
        if (explain != null) explain.declined(a.card().code(), reason);
    }

    @Override
    public byte[] answer(Prompt p, Board board) {
        if (board.turn() != turn) {
            turn = board.turn();
            actions = 0;
            uses.clear();
            skippedAttackers.clear();
            forcedAttack = false;
            rules.normalSummonUsed = false;
            rules.reserveMaterials(List.of(), 0);   // YGO-272: materials are kept for this turn only
        }
        memory.update(board, tags, cards);
        if (board.myTurn() && normalSummonSeen(board)) rules.normalSummonUsed = true;
        if (!(p instanceof SelectCard)) attacker = null;
        return switch (p) {
            case SelectIdleCmd m -> idle(m, board);
            case SelectBattleCmd m -> battle(m, board);
            case SelectChain m -> chain(m, board);
            case SelectEffectYesNo m -> Answers.yesNo(effectYes(m, board));
            case SelectYesNo m -> Answers.yesNo(yesNo(m, board));
            case SelectOption m when m.options().equals(DECLARE_TYPE) -> Answers.index(cardTypeGuess(board));
            case SelectOption m -> Answers.index(option(m));
            // A rule's one pick answers only a one-card prompt (YGO-162: it answered Dark Factory's two, and was refused).
            case SelectCard m when !pairTargets.isEmpty() && m.min() == pairTargets.size() -> pair(m, board);
            case SelectCard m -> attacker != null ? attackTarget(m, board) : (m.min() <= 1 ? costPicked(m.cards()).or(() -> intended(m.cards())) : java.util.Optional.<Integer>empty())
                    .map(i -> Answers.cards(List.of(i))).orElseGet(() -> selectCard(m, board));
            case SelectUnselectCard m -> unselect(m, board);
            case SelectTribute m -> tribute(m, board);
            case SelectSum m -> sum(m, board);
            case SelectCounter m -> counter(m);
            case SelectPlace m -> place(m);
            case SelectPosition m -> position(m, board);
            case SortCards m -> sortCards(m, board);
            case AnnounceRace m -> {
                long planned = declared(true, m.count(), m.available());
                yield Answers.race(planned != 0 ? planned : mostShown(board, m.count(), m.available(), true));
            }
            case AnnounceAttribute m -> {
                long available = Integer.toUnsignedLong(m.available());
                long planned = declared(false, m.count(), available);
                yield Answers.attribute((int) (planned != 0 ? planned : mostShown(board, m.count(), available, false)));
            }
            case AnnounceCard m -> announceCard(m, board);
            case AnnounceNumber m -> announceNumber(m, board);
            case RockPaperScissors m -> Answers.index(1 + rng.nextInt(3));
        };
    }

    // ---- main phase

    private static final int SUMMON = 0, SPECIAL_SUMMON = 1, REPOSITION = 2, SET_MONSTER = 3, SET_SPELL = 4, ACTIVATE = 5,
            TO_BATTLE = 6, END_TURN = 7;

    private byte[] idle(SelectIdleCmd m, Board board) {
        boolean tired = ++actions > ACTIONS_PER_TURN;
        int threat = threat(board);
        intent = null;
        pairTargets = List.of();
        pendulumSummoning = false;
        coverage.tier3.costPick = null;   // an unused cost pick doesn't outlive its card's prompts
        rules.summonableAttack = m.summonable().stream().map(r -> data(r.code())).filter(d -> d.level() <= 4)
                .mapToInt(d -> effectiveAttack(d, board)).max().orElse(0);
        ExtraDeckRules.Setup setup = reserveMaterials(m, board);

        if (tired) for (Activatable a : m.activatable()) why(a, "the bot's limit of actions for the turn");
        if (!tired) {
            // YGO-217: Grinder Golem before the steals, when one of them can take it back (else the steal goes elsewhere).
            for (int i = 0; i < m.specialSummonable().size(); i++) {
                if (m.specialSummonable().get(i).code() == CardPowerRules.GRINDER_GOLEM && coverage.cardPower.takesBackGolem(board)
                        && use("special:" + CardPowerRules.GRINDER_GOLEM)) return Answers.command(SPECIAL_SUMMON, i);
            }
            // Rule 20's order: draw and search; removal and steals (before summoning: a wipe mustn't take the bot's own
            // new monster); revival; burn when it's lethal or after the attacks; the cards the rules don't cover yet;
            // summons and Sets (rules 18-19), Flip Summons; equips and position tricks that win battles; LP gain last.
            for (CardRules.Family f : List.of(CardRules.Family.DRAW_SEARCH, CardRules.Family.REMOVAL, CardRules.Family.STEAL,
                    CardRules.Family.REVIVAL, CardRules.Family.BURN)) {
                Integer chosen = best(m.activatable(), board, f);
                if (chosen != null) return Answers.command(ACTIVATE, chosen);
            }
            for (int i = 0; i < m.activatable().size(); i++) {
                Activatable a = m.activatable().get(i);
                if (rules.family(a, board) != CardRules.Family.OTHER) continue;   // judged by the rules, not worth it now
                if (extraDeck.isScaleActivation(a)) {   // YGO-220: a Scale only when the range brings monsters
                    Card pendulum = board.find(a.card());
                    String not = pendulum == null ? "not on the board" : extraDeck.scaleVerdict(pendulum, board);
                    if (not != null) { why(a, "Scale: " + not); continue; }
                    if (use("activate:" + a.card().code() + ":" + a.description())) return Answers.command(ACTIVATE, i);
                    continue;
                }
                if (xyzWithoutRule(a, board)) { why(a, "detaches a material for an effect no rule weighs (YGO-220)"); continue; }
                CardRef ownTarget = null;
                if (extraDeck.isScaleEffect(a, board) && extraDeck.leavesScales(a, board)) {   // YGO-274
                    String not = extraDeck.scaleEffectWaits(board, uses.getOrDefault("special:pendulum", 0) > 0);
                    if (not != null) { why(a, "Scale effect: " + not); continue; }
                    if (extraDeck.targetsOwnCard(a, board)) {   // the Metalfoes: a Pendulum card, never a monster for good
                        ownTarget = extraDeck.ownTarget(a, board);
                        if (ownTarget == null) { why(a, "Scale effect: would destroy a card that isn't a Pendulum card"); continue; }
                    }
                }
                if (a.card().location() == LOCATION_HAND && rules.handTraps().is(a.card().code())) {   // YGO-273
                    why(a, "a hand trap: kept for a play of the opponent's worth stopping");
                    continue;
                }
                if (rules.neverUsed(a)) { why(a, "a rule never uses it (rule 25)"); continue; }   // Cyber Valley is a wall only
                if (rules.isStandingTrap(a.card().code())) { why(a, "kept for the opponent's turn"); continue; }   // YGO-123
                if (a.card().code() == CardRules.AFTER_THE_STRUGGLE) continue;   // its own rule, after the summons (YGO-141)
                if (rules.redundantCopy(a, board)) { why(a, "a copy is already active"); continue; }   // a second Skill Drain (YGO-141)
                if (rules.discardsForWhatsHeld(a, board)) { why(a, "would discard what it's for"); continue; }   // YGO-195
                if (rules.curseCost(a, board) > 0) { why(a, "not worth Curse of Darkness's 1000"); continue; }   // YGO-167
                if (ritualCostsMore(a, board)) { why(a, "its Tributes would cost as much as the Ritual Monster (YGO-226)"); continue; }
                Integer covered = covered(a, i, board, false, "activate:");
                if (covered != null) {
                    if (covered >= 0) return Answers.command(ACTIVATE, covered);
                    continue;
                }
                if (!fallbackLpSafe(a, board)) { why(a, "its LP cost would leave the bot in lethal range (YGO-277)"); continue; }
                Card source = board.find(a.card());
                int boost = rules.millBoost(a.card().code());
                if (boost > 0 && source != null && rules.millCount(source.attack(), boost, board) == 0) {   // rule 25
                    why(a, "its mill would send nothing");
                    continue;
                }
                if (use("activate:" + a.card().code() + ":" + a.description())) {
                    if (ownTarget != null) intent = ownTarget;
                    else countFallback(a.card().code());
                    return Answers.command(ACTIVATE, i);
                }
                why(a, "already used this turn");
            }
            // YGO-220: a Pendulum Summon when the range brings something; the best Synchro or Xyz worth its materials.
            for (int i = 0; i < m.specialSummonable().size(); i++) {
                if (extraDeck.isPendulumSummon(m.specialSummonable().get(i)) && extraDeck.pendulumWorthIt(board)
                        && use("special:pendulum")) {
                    pendulumSummoning = true;
                    return Answers.command(SPECIAL_SUMMON, i);
                }
            }
            ExtraDeckRules.Pick extra = extraDeck.bestExtraDeck(m.specialSummonable(), board,
                    (i, why) -> whySummon(m.specialSummonable().get(i).code(), why));
            if (extra != null && use("special:" + m.specialSummonable().get(extra.index()).code()))
                return Answers.command(SPECIAL_SUMMON, extra.index());
            for (int i = 0; i < m.specialSummonable().size(); i++) {
                CardRef ref = m.specialSummonable().get(i);
                int code = ref.code();
                if (extraDeck.isExtraDeckSummon(ref) || extraDeck.isPendulumSummon(ref)) continue;
                // YGO-217: Grinder Golem goes to the opponent's field, only when the bot can take it straight back.
                if (code == CardPowerRules.GRINDER_GOLEM && !coverage.cardPower.takesBackGolem(board)) continue;
                if (use("special:" + code)) return Answers.command(SPECIAL_SUMMON, i);
            }

            // YGO-272: summon the monster that completes a Synchro or Xyz worth making (made at the next prompt), over
            // the strongest summon, unless that one wins the duel this turn and the Synchro or Xyz wouldn't.
            if (setup != null) {
                SummonPlan plain = bestSummon(m.summonable(), board, -1);
                int target = rules.stats().attack(setup.target().code(), board.seat(), board);
                boolean plainWins = plain != null && plain.line() >= Values.LETHAL
                        && rules.summonLineWith(setup.target().code(), target, setup.fieldMaterials(), board) < Values.LETHAL;
                if (!plainWins) {
                    if (plain != null && plain.index() != setup.index())
                        whySummon(m.summonable().get(plain.index()).code(), "summoning a material instead, " + setup.why() + " (YGO-272)");
                    return summon(SUMMON, setup.index());
                }
            }
            // The best summon that holds the field (beats their strongest, or its effect takes their monsters); a better
            // line that doesn't (Senju's search on a 1400) mustn't stop a beater from being summoned.
            SummonPlan safe = bestSummon(m.summonable(), board, threat);
            if (safe != null) return summon(safe, m.summonable());
            Integer searcher = searcher(m.summonable(), board);
            if (searcher != null) return summon(SUMMON, searcher);
            Integer faceUp = faceUpEffect(m.summonable(), board);
            if (faceUp != null) return summon(SUMMON, faceUp);
            Integer statue = barrierStatue(m.summonable(), board);
            if (statue != null) return summon(SUMMON, statue);
            SummonPlan best = bestSummon(m.summonable(), board, -1);
            int wall = wall(m.summonable(), board);
            if (wall >= 0) return summon(SUMMON, wall);   // rule 25: Cyber Valley against attackers it can't stop otherwise
            int set = bestSet(m.monsterSettable(), board);
            if (set >= 0) return summon(SET_MONSTER, set);
            if (best != null) return summon(best, m.summonable());

            Integer flip = flipSummon(m.repositionable(), board);
            if (flip != null) return Answers.command(REPOSITION, flip);

            // Tricks here are the Normal Spells (YGO-209: Riryoku); Quick-Plays and Traps wait for the battle (rule 7).
            for (CardRules.Family f : List.of(CardRules.Family.EQUIP, CardRules.Family.POSITION, CardRules.Family.TRICK,
                    CardRules.Family.RECOVER)) {
                Integer chosen = best(m.activatable(), board, f);
                if (chosen != null) return Answers.command(ACTIVATE, chosen);
            }

            // After the Struggle before any position change: its attacker would otherwise go to Defense Position.
            Integer struggle = afterTheStruggle(m.activatable(), board);
            if (struggle != null) return Answers.command(ACTIVATE, struggle);

            for (int i = 0; i < m.repositionable().size() && rules.struggleTurn != board.turn(); i++) {
                Card c = board.find(m.repositionable().get(i));
                if (c == null || !c.faceUp() && rules.isFlipMonster(c.code())) continue;   // rule 18: flipped on purpose only
                int attack = rules.battleAttack(c, board);   // Lily's with her boost while the bot can pay it (YGO-141)
                if (!c.faceUp()) attack += rules.flipBoost(c.code());   // Slate Warrior's flip (YGO-167)
                boolean toAttack = !c.inAttack() && board.phase() == MAIN1 && m.canBattle()
                        && (attack > threat || destroysInBattle(attack, board));
                boolean toDefense = c.inAttack() && c.faceUp() && attack < threat * rules.values().personality().defenseAgainst()
                        && !WANTS_ATTACKING.contains(c.code());
                // YGO-171: the turn ends with a low-DEF monster in Defense Position (Lei Lei and Goblin Attack Force
                // after attacking): there it dies to anything; in Attack Position it holds against what it isn't
                // outclassed by (branch-point test, search right 17 to 0).
                boolean turnEnds = board.phase() == MAIN2 || board.phase() == MAIN1 && !m.canBattle();
                boolean holds = !c.inAttack() && turnEnds && c.defense() * 2 <= attack && attack >= threat;
                if ((toAttack || toDefense || holds) && use("position:" + c.sequence())) return Answers.command(REPOSITION, i);
            }
        }

        boolean willBattle = !tired && board.phase() == MAIN1 && m.canBattle()
                && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
        if (willBattle) return Answers.command(TO_BATTLE, 0);

        if (!tired) {
            Integer freed = freeZone(m.activatable(), board);
            if (freed != null) return Answers.command(ACTIVATE, freed);
            // Rule 20: holding a Spell/Trap wipe (Heavy Storm), Set only what the opponent's next turn needs.
            boolean holdingWipe = rules.holdsSpellTrapWipe(board);
            // YGO-170: a card whose cost can't be paid on their turn waits in hand, unless the hand is over the
            // End Phase limit (Set rather than discarded).
            boolean overLimit = board.me().hand().size() > 6;
            for (int i = 0; i < m.spellSettable().size(); i++) {
                int code = m.spellSettable().get(i).code();
                CardData d = data(code);
                boolean settable = (d.type() & TYPE_TRAP) != 0 || (d.type() & TYPE_QUICKPLAY) != 0;
                if (settable && holdingWipe && !rules.neededNextTurn(code, board)) continue;
                if (settable && !overLimit && !rules.payableWhenSet(code, board)) continue;
                if (settable) return Answers.command(SET_SPELL, i);
            }
            // YGO-182: a card with no good use is Set as a bluff, once nothing better is, as the turn ends.
            for (int i = 0; i < m.spellSettable().size(); i++) {
                if (rules.values().personality().bluffs()
                        && coverage.cover(m.spellSettable().get(i).code()) == CoverageRules.Cover.BLUFF && use("bluff:" + i))
                    return Answers.command(SET_SPELL, i);
            }
        }
        if (m.canEnd()) return Answers.command(END_TURN, 0);
        return Answers.command(TO_BATTLE, 0);
    }

    /**
     * Whether the bot has just Normal (or Tribute) Summoned or Set a monster, by any route: a game plan above it summons
     * without asking it (YGO-162: after the Fiends plan's Great Maju Garzett, Ultimate Offering still thought the turn's
     * Normal Summon was unused, and offered nothing).
     */
    public static boolean normalSummonSeen(Board board) {
        for (Message e : board.recent()) {
            if (e instanceof Summoning s && s.type() == Message.MSG_SUMMONING && s.card().controller() == board.seat()) return true;
            if (e instanceof Move mv && mv.from().location() == LOCATION_HAND && mv.to().location() == LOCATION_MZONE
                    && mv.to().controller() == board.seat() && (mv.to().position() & POS_FACEDOWN) != 0) return true;
        }
        return false;
    }

    /** A Normal Summon or Set, which uses up the turn's Normal Summon (rule 9: a revival can feed a Tribute before it). */
    private byte[] summon(int command, int index) {
        rules.normalSummonUsed = true;
        summonCode = 0;
        return Answers.command(command, index);
    }

    /** A Normal or Tribute Summon in the way chosen (rule 23), remembered for the core's question which way. */
    private byte[] summon(SummonPlan plan, List<CardRef> summonable) {
        byte[] answer = summon(SUMMON, plan.index());
        summonCode = summonable.get(plan.index()).code();
        summonOwnWay = plan.way().own();
        plannedTributes = plan.tributes();
        return answer;
    }

    /** A prompt to call a card type, Monster, Spell or Trap (the core's strings 70 to 72): Ordeal of a Traveler's. */
    static final List<Long> DECLARE_TYPE = List.of(70L, 71L, 72L);

    /**
     * The type to call for a random card from the opponent's hand (YGO-261, Theo's duel 24: attacking into Ordeal of a
     * Traveler, the bot called Monster four times when the one card in hand had been shown to be a Trap). Each type
     * weighs the hand cards the bot knows are of it, plus the unknown ones by the share of their decklist's remaining
     * cards of that type (as built, never which are in hand). Ties go Monster, Spell, Trap. 0 Monster, 1 Spell, 2 Trap.
     */
    int cardTypeGuess(Board board) {
        double[] weight = new double[3];
        int known = 0;
        for (var en : memory.opponentHand().entrySet()) {
            int type = cards.card(en.getKey()).map(com.ygoleague.duel.engine.DuelEngine.CardData::type).orElse(0);
            int k = cardType(type);
            if (k < 0) continue;
            weight[k] += en.getValue();
            known += en.getValue();
        }
        int unknown = Math.max(0, board.opponent().handCount() - known);
        if (unknown > 0) {
            double[] share = new double[3];
            double all = 0;
            for (var en : memory.theirDeckLeft(board).entrySet()) {
                int type = cards.card(en.getKey()).map(com.ygoleague.duel.engine.DuelEngine.CardData::type).orElse(0);
                int k = cardType(type);
                if (k < 0) continue;
                share[k] += en.getValue();
                all += en.getValue();
            }
            for (int k = 0; k < 3; k++) weight[k] += all > 0 ? unknown * share[k] / all : k == 0 ? unknown : 0;
        }
        int best = 0;
        for (int k = 1; k < 3; k++) if (weight[k] > weight[best]) best = k;
        return best;
    }

    private static int cardType(int type) {
        if ((type & TYPE_MONSTER) != 0) return 0;
        if ((type & TYPE_SPELL) != 0) return 1;
        if ((type & TYPE_TRAP) != 0) return 2;
        return -1;
    }

    /**
     * An option to pick: after a summon, the way chosen (rule 23: Gilford the Lightning's own 3-Tribute way is offered
     * under its description, the Level's way first); otherwise the first.
     */
    private int option(SelectOption m) {
        if (coverage.cardPower.wokStat > 0) {
            // Mystik Wok (YGO-217): the higher of its monster's ATK and DEF, its options 1 and 2; with one of them 0, the
            // core asks nothing, so a two-way prompt here is the Wok's.
            int stat = coverage.cardPower.wokStat;
            coverage.cardPower.wokStat = 0;
            for (int i = 0; i < m.options().size(); i++) {
                long o = m.options().get(i);
                if (o >> 4 == CardPowerRules.MYSTIK_WOK && (o & 0xf) == stat || o >> 20 == CardPowerRules.MYSTIK_WOK && (o & 0xfffff) == stat)
                    return i;
            }
            if (m.options().size() == 2) return stat - 1;
        }
        if (coverage.mausoleumTributes > 0) {
            // Mausoleum of the Emperor: pay for 1 or 2 Tributes, its options 1 and 2 (YGO-145).
            int n = coverage.mausoleumTributes;
            coverage.mausoleumTributes = 0;
            for (int i = 0; i < m.options().size(); i++) {
                long o = m.options().get(i);
                if (o >> 20 == CoverageRules.MAUSOLEUM && (o & 0xfffff) == n) return i;
            }
        }
        int code = summonCode;
        summonCode = 0;
        if (code == 0) return 0;
        for (int i = 0; i < m.options().size(); i++) {
            boolean ownWay = (m.options().get(i) >> 20) == code;
            if (ownWay == summonOwnWay) return i;
        }
        return 0;
    }

    /**
     * YGO-277: the fallback pays an LP cost only when that doesn't leave the bot in lethal range next turn (rule 13's
     * limit, {@link CardRules#lpSafe}). The Kozmo monsters pay 500 to 1000 a summon; used whenever offered, they paid
     * the bot into lethal range.
     */
    private boolean fallbackLpSafe(Activatable a, Board board) {
        int lp = rules.effectOf(a, board).map(CardTags.Effect::lpCost).orElse(0);
        if (lp == 0) return true;
        return rules.lpSafe(lp < 0 ? board.myLp() / 2 : lp, List.of(), 0, board);
    }

    /**
     * A card the coverage rules judge (YGO-145) instead of the fallback: {@code index} when it's worth using now (its
     * pick remembered for the prompts that follow), -1 when it isn't, null when the card isn't covered or is one Theo
     * decided is fine whenever offered (the fallback goes on).
     */
    private Integer covered(Activatable a, int index, Board board, boolean response, String key) {
        CoverageRules.Cover cover = coverage.cover(a.card().code());
        if (cover == null || cover == CoverageRules.Cover.WHENEVER) return null;
        CardRules.Verdict v = rules.underCurse(a, null, coverage.verdict(a, board, response), board);
        if (!v.use()) {
            if (!response) why(a, "its card rule: " + v.why());
            return -1;
        }
        if (!use(key + a.card().code() + ":" + a.description())) {
            if (!response) why(a, "already used this turn");
            return -1;
        }
        intent = v.target();
        coverage.commit(a, board);
        return index;
    }

    /** A face-down flip monster worth Flip Summoning now (rule 18), its effect's target remembered; or null. */
    private Integer flipSummon(List<CardRef> repositionable, Board board) {
        if (board.phase() != MAIN1) return null;
        for (int i = 0; i < repositionable.size(); i++) {
            Card c = board.find(repositionable.get(i));
            if (c == null || c.faceUp() || !rules.isFlipMonster(c.code())) continue;
            CardRules.Verdict v = rules.flipVerdict(c, board);
            if (v.use() && use("flip:" + c.sequence())) {
                intent = v.target();
                return i;
            }
        }
        return null;
    }

    /**
     * An optional effect the core asks about by itself: yes, except Magical Blast's "add it to your hand instead of
     * drawing" (YGO-169), taken only when it's worth more than the draw.
     */
    private boolean effectYes(SelectEffectYesNo m, Board board) {
        if (insteadOfDrawing(m.card())) return rules.takeBackInsteadOfDrawing(m.card().code(), board);
        // YGO-220: an optional trigger that wipes both sides (Black Rose Dragon's) is judged as the wipe it is (rules
        // 1-4): only when the opponent loses more than the bot.
        Card source = board.find(m.card());
        for (CardTags.Effect e : tags.effects(m.card().code())) {
            if (e.when().startsWith("trigger") && e.removes() && "both".equals(e.side()) && "all".equals(e.scope())
                    && !rules.removal(e, source, false, null, board).use()) return false;
        }
        return true;
    }

    /**
     * An effect of the bot's Xyz Monster on the field that no rule weighs (YGO-220): its cost is a material, and nothing
     * says the effect is worth one (Abyss Dweller's, used just after its summon).
     */
    private boolean xyzWithoutRule(Activatable a, Board board) {
        Card source = board.find(a.card());
        return source != null && source.location() == LOCATION_MZONE && source.controller() == board.seat()
                && (source.type() & ExtraDeckRules.TYPE_XYZ) != 0 && rules.family(a, board) == CardRules.Family.OTHER;
    }

    /** Magical Blast in the Graveyard, offering itself instead of the bot's draw. */
    private static boolean insteadOfDrawing(CardRef card) {
        return card.code() == BoardBurn.MAGICAL_BLAST && card.location() == LOCATION_GRAVE;
    }

    /** Yes/no questions: a card's upkeep is paid only while it's worth it (rule 13); anything else, yes. */
    private boolean yesNo(SelectYesNo m, Board board) {
        int code = (int) (m.description() >> 4);
        boolean upkeep = tags.effects(code).stream().anyMatch(e -> e.does("upkeep"));
        return !upkeep || rules.payUpkeep(code, board);
    }

    /**
     * The best activation of a family the card rules judge, if one is worth using now (its index), remembering its
     * target for the selection that follows; null if none is.
     */
    private Integer best(List<Activatable> options, Board board, CardRules.Family family) {
        if (family == CardRules.Family.BURN) {
            Integer together = burnTogether(options, board);
            if (together != null) return together;
        }
        Integer best = null;
        CardRules.Verdict bestVerdict = null;
        for (int i = 0; i < options.size(); i++) {
            Activatable a = options.get(i);
            if (rules.family(a, board) != family) continue;
            CardRules.Verdict v = rules.underCurse(a, family, judge(a, family, board, null, null), board);
            String name = family.name().toLowerCase(java.util.Locale.ROOT).replace('_', '/');
            if (!v.use()) why(a, name + ": " + v.why());
            else if (uses.getOrDefault("activate:" + a.card().code() + ":" + a.description(), 0) >= USES_PER_TURN) why(a, "already used this turn");
            else if (bestVerdict == null || v.rank() > bestVerdict.rank()) {
                if (best != null) why(options.get(best), "a better " + name + " play was offered");
                best = i;
                bestVerdict = v;
            } else why(a, "a better " + name + " play was offered");
        }
        if (best == null) return null;
        Activatable a = options.get(best);
        use("activate:" + a.card().code() + ":" + a.description());
        intent = bestVerdict.target();
        if (CardRules.isTributeBurn(a.card().code())) {   // the target is the Tribute, a cost (YGO-210)
            coverage.tier3.costPick = bestVerdict.target();
            intent = null;
        }
        if (a.card().code() == CardRules.RIRYOKU) {   // two targets, then the one to halve (YGO-209)
            CardRules.RiryokuPlan plan = rules.riryokuPlan(board);
            pairTargets = plan == null ? List.of() : List.of(plan.halved().ref(), plan.gainer().ref());
        }
        if (tags.effects(a.card().code()).stream().anyMatch(e -> e.does("tribute-theirs"))) {
            rules.soulTarget = bestVerdict.target();   // Soul Exchange: its target is a Tribute this turn (YGO-126)
            rules.soulTurn = board.turn();
        }
        return best;
    }

    /**
     * Burn that adds up (YGO-169, Theo): when the burn the bot can activate now together reaches the opponent's LP, it's
     * all fired, the biggest first, in any phase, though no card alone is lethal (each prompt after it checks again
     * against what's left). Under Curse of Darkness only while the bot can pay 1000 for each Spell. Effects that
     * Tribute (Cannon Soldier) aren't counted. Null when it doesn't add up.
     */
    private Integer burnTogether(List<Activatable> options, Board board) {
        int total = 0, curse = 0, best = -1, bestDamage = 0;
        CardRef bestTarget = null;
        for (int i = 0; i < options.size(); i++) {
            Activatable a = options.get(i);
            if (rules.family(a, board) != CardRules.Family.BURN) continue;
            if (uses.getOrDefault("activate:" + a.card().code() + ":" + a.description(), 0) >= USES_PER_TURN) continue;
            java.util.Optional<CardTags.Effect> e = rules.effectNow(a, board);
            if (e.isEmpty() || e.get().tributes() > 0) continue;
            Card source = board.find(a.card());
            int dmg = rules.damage(e.get(), "opp", source, null, null, board);
            if (dmg <= 0) continue;
            total += dmg;
            curse += rules.curseCost(a, board);
            if (dmg > bestDamage) {
                best = i;
                bestDamage = dmg;
                bestTarget = rules.burn(e.get(), source, false, board).target();
            }
        }
        if (best < 0 || total < board.opponentLp() || bestDamage >= board.opponentLp() || board.myLp() <= curse) return null;
        Activatable a = options.get(best);
        use("activate:" + a.card().code() + ":" + a.description());
        intent = bestTarget;
        return best;
    }

    /**
     * A full Spell/Trap Zone freed (YGO-169, Theo): with all five zones taken and a Spell or Trap in hand the bot would
     * play or Set, it activates a dead Set battle trick (Rush Recklessly: a boost until the end of the turn, worth
     * nothing now) to make room. On its own monster if it has one, else on the opponent's, harmless once the bot isn't
     * battling (this runs after the decision to battle). The branch-point test: Rush Recklessly fired with the zones full
     * and End of the World stuck in hand, search right 10 to 0. Null when nothing needs freeing.
     */
    private Integer freeZone(List<Activatable> options, Board board) {
        if (!board.myTurn() || board.me().fieldSpells().filter(c -> c.sequence() < 5).count() < 5) return null;
        boolean wanted = board.me().hand().stream().anyMatch(c -> wantsZone(c, board));
        if (!wanted) return null;
        for (int i = 0; i < options.size(); i++) {
            Activatable a = options.get(i);
            Card c = board.find(a.card());
            if (c == null || c.location() != LOCATION_SZONE || c.faceUp()) continue;
            if (rules.family(a, board) != CardRules.Family.TRICK) continue;
            java.util.Optional<CardTags.Effect> e = rules.effectNow(a, board);
            if (e.isEmpty() || !e.get().untilEndOfTurn() || e.get().atk() == null || e.get().atk() <= 0 || e.get().removes()) continue;
            if (!use("activate:" + a.card().code() + ":" + a.description())) continue;
            Card own = board.me().fieldMonsters().filter(Card::faceUp).findFirst().orElse(null);
            Card theirs = board.opponent().fieldMonsters().filter(Card::faceUp).findFirst().orElse(null);
            intent = own != null ? own.ref() : theirs != null ? theirs.ref() : null;
            return i;
        }
        return null;
    }

    /** Whether a card in hand is a Spell or Trap the bot would play now (a rule's verdict says so) or Set (Traps, Quick-Plays). */
    private boolean wantsZone(Card c, Board board) {
        CardData d = data(c.code());
        if ((d.type() & (TYPE_SPELL | TYPE_TRAP)) == 0 || (d.type() & 0x80000) != 0) return false;   // not a Field Spell
        if ((d.type() & TYPE_TRAP) != 0 || (d.type() & TYPE_QUICKPLAY) != 0) return true;
        Activatable a = new Activatable(c.ref(), 0, 0);
        CardRules.Family family = rules.family(a, board);
        if (family == CardRules.Family.OTHER) {
            // The coverage rules' verdict, or the fallback's "use it when offered" (End of the World), as in idle.
            if (rules.neverUsed(a) || rules.curseCost(a, board) > 0) return false;
            CoverageRules.Cover cover = coverage.cover(c.code());
            return cover == null || cover == CoverageRules.Cover.WHENEVER || coverage.verdict(a, board, false).use();
        }
        return rules.underCurse(a, family, judge(a, family, board, null, null), board).use();
    }

    /** A rule's verdict on one activation. {@code event} and {@code other} are a response's cards (a summon, a battle). */
    private CardRules.Verdict judge(Activatable a, CardRules.Family family, Board board, Card event, Card other) {
        CardRules.Verdict blind = rules.blindNaming(a.card().code());
        if (blind != null) return blind;
        boolean monsterOnField = a.card().location() == LOCATION_MZONE;
        Card source = board.find(a.card());
        boolean spends = !monsterOnField && !(source != null && source.faceUp() && a.card().location() == LOCATION_SZONE);
        if (family == CardRules.Family.EQUIP) return rules.equip(a.card().code(), board);
        if (family == CardRules.Family.STEAL && tags.card(a.card().code()).map(c -> c.equip() != null).orElse(false))
            return rules.steal(null, true, true, board);   // Snatch Steal
        java.util.Optional<CardTags.Effect> effect = rules.effectNow(a, board);
        if (effect.isEmpty()) return CardRules.Verdict.no("untagged");
        CardTags.Effect e = effect.get();
        return switch (family) {
            case DRAW_SEARCH -> rules.drawSearch(e, board);
            case REMOVAL -> rules.removal(e, source, !monsterOnField, event, board);
            case TRICK -> event == null && other == null ? rules.mainPhaseTrick(a.card().code(), board) : rules.trick(e, event, other, board);
            case REVIVAL -> rules.revival(e, spends, event, board);
            case STEAL -> rules.steal(e, false, spends, board);
            case BURN -> rules.burn(e, source, spends, board);
            case RECOVER -> rules.recover(e, board);
            case ATTACK_TRAP -> rules.attackTrap(e, event, other, board);
            case NEGATE -> rules.negate(e, board);
            case POSITION -> rules.position(e, a.card().code(), spends, event, other, board);
            default -> CardRules.Verdict.no("not a rule's family");
        };
    }

    /**
     * The cost the coverage rules picked for a card the bot just activated (YGO-181: Elemental HERO Tempest's card to
     * send, asked before its target; Raviel's Tribute), if it's offered (then it's used up).
     */
    private java.util.Optional<Integer> costPicked(List<CardRef> options) {
        CardRef want = coverage.tier3.costPick;
        if (want == null) return java.util.Optional.empty();
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            if (r.controller() == want.controller() && (r.location() & 0x7f) == (want.location() & 0x7f) && r.sequence() == want.sequence()) {
                coverage.tier3.costPick = null;
                return java.util.Optional.of(i);
            }
        }
        return java.util.Optional.empty();
    }

    /** The planned pair of targets (Riryoku's), then the first of them (the one it halves) for the prompt that follows. */
    private byte[] pair(SelectCard m, Board board) {
        List<Integer> chosen = new ArrayList<>();
        for (CardRef want : pairTargets)
            for (int i = 0; i < m.cards().size(); i++) {
                CardRef r = m.cards().get(i);
                if (r.controller() == want.controller() && (r.location() & 0x7f) == (want.location() & 0x7f)
                        && r.sequence() == want.sequence() && !chosen.contains(i)) { chosen.add(i); break; }
            }
        CardRef halved = pairTargets.getFirst();
        pairTargets = List.of();
        if (chosen.size() != m.min()) return selectCard(m, board);   // the board moved on: choose as usual
        intent = halved;
        return Answers.cards(chosen);
    }

    /**
     * The prompt's option a rule chose, if it's offered (then it's used up). A prompt without it (a cost's discard
     * before the target) leaves it for the next one.
     */
    private java.util.Optional<Integer> intended(List<CardRef> options) {
        CardRef want = intent;
        if (want == null) return java.util.Optional.empty();
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            if (r.controller() == want.controller() && (r.location() & 0x7f) == (want.location() & 0x7f)
                    && r.sequence() == want.sequence()) {
                intent = null;
                return java.util.Optional.of(i);
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * The Normal (or Tribute) Summon, or null: the monster and way whose turn is worth most (rule 19: its battles this
     * turn and the field left after its Tributes); a Tribute Summon only when that beats summoning nothing, never into
     * lethal range. Flip monsters are Set instead (rule 18). With {@code threat} 0 or more, only summons that hold the
     * field: at least that ATK, an effect that takes their monsters, or an empty field on their side.
     */
    private SummonPlan bestSummon(List<CardRef> summonable, Board board, int threat) {
        SummonPlan best = null;
        int bestLine = Integer.MIN_VALUE;
        int none = rules.noSummonLine(board);
        int boost = threat >= 0 ? equipBoost(board) : 0;
        for (int i = 0; i < summonable.size(); i++) {
            CardData d = data(summonable.get(i).code());
            if (keptInHand(d.code(), board)) continue;
            if (rules.isFlipMonster(d.code()) || rules.isWall(d.code())) {   // Set (rule 18), or a wall (rule 25)
                whySummon(d.code(), rules.isWall(d.code()) ? "a wall: summoned only when outclassed, Level 4 or lower (rule 25)" : "a flip monster: Set, not summoned (rule 18)");
                continue;
            }
            if (CardRules.atkFromTributes(d.code())) {
                // The Garzetts (YGO-157): their ATK comes from their Tributes' original ATK, so each set is its own line.
                for (CardRules.TributeLine t : rules.tributeLines(d.code(), board)) {
                    int line = rules.summonLineWith(d.code(), t.attack(), t.tributes(), board);
                    if (line == Integer.MIN_VALUE || line <= none || line <= bestLine) continue;
                    if (threat >= 0 && t.attack() < threat && !opponentHasNoMonsters(board) && !destroysInBattle(t.attack(), board)) continue;
                    best = new SummonPlan(i, t.attack(), new CardRules.SummonWay(t.tributes().size(), false, false), false,
                            t.tributes().stream().map(Card::ref).toList(), line);
                    bestLine = line;
                }
                continue;
            }
            int printed = effectiveAttack(d, board);
            // The Level in hand now, when an effect lowered it (Cost Down, YGO-181); else the printed one.
            Card inHand = board.find(summonable.get(i));
            int level = inHand != null && inHand.level() > 0 ? Math.min(d.level(), inHand.level()) : d.level();
            for (CardRules.SummonWay way : rules.summonWays(d.code(), level)) {
                if (way.alone() && board.me().hand().size() != 1) continue;   // Swift Gaia: the only card in the hand
                int attack = way.atk() != null ? way.atk() : printed;   // Fusilier Dragon: 1400 without a Tribute
                int line = way.leaves() ? rules.oneTurnSummonLine(attack, way.selfDamage(), board)
                        : rules.summonLine(d.code(), attack, way.tributes(), way.effect(), board);
                // A Tribute, or a monster gone at the End Phase, costs a card: only when it beats summoning nothing.
                if (line == Integer.MIN_VALUE || (way.tributes() > 0 || way.leaves()) && line <= none) {
                    whySummon(d.code(), way.tributes() > 0 ? "its Tribute Summon is worth less than summoning nothing (rule 19)"
                            : "summoning it is worth less than summoning nothing (rule 19)");
                    continue;
                }
                if (line <= bestLine) { whySummon(d.code(), "a better summon was offered"); continue; }
                boolean clears = way.effect() && !rules.summonEffect(d.code(), attack, List.of(), board).removed().isEmpty();
                String set = threat >= 0 && way.tributes() == 0 && !clears ? betterSet(d, attack, board) : null;
                if (set != null) { whySummon(d.code(), set); continue; }
                if (threat >= 0 && attack + boost < threat && !clears && !opponentHasNoMonsters(board) && !destroysInBattle(attack, board)) {
                    whySummon(d.code(), "wouldn't hold the field against their monsters");
                    continue;
                }
                best = new SummonPlan(i, attack, way, clears, List.of(), line);
                bestLine = line;
            }
        }
        return best;
    }

    /**
     * The ATK the bot can still add this turn to a monster it summons (YGO-167): its best Equip Spell in hand while a
     * Spell/Trap Zone is free, or a Set equip Trap (Metalmorph). The equip rules then play it in Main Phase 1 when it
     * wins a battle, so a 1900 with Horn of the Unicorn in hand holds the field against a 2400 (the branch-point test:
     * Insect Knight, Neo Bug, Great Angus Set where the summon won). Battle tricks (Rush Recklessly) don't count: the
     * bot doesn't attack into a bigger monster counting on one.
     */
    private int equipBoost(Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return 0;
        boolean zoneFree = board.me().fieldSpells().filter(c -> c.sequence() < 5).count() < 5;
        int best = 0;
        if (zoneFree) for (Card c : board.me().hand()) best = Math.max(best, rules.equipAtk(c.code()));
        for (Card c : board.me().fieldSpells().filter(c -> !c.faceUp()).toList()) best = Math.max(best, rules.equipAtk(c.code()));
        return best;
    }

    /**
     * The summon chosen: the monster's index, its ATK this turn (Card Trooper's after its mill), the way, and whether
     * its summon effect takes opposing monsters (then it's summoned even if it doesn't beat their strongest), and the
     * Tributes it was worked out with when that matters (the Garzetts), else none; {@code line}, the turn's worth with it
     * (rule 19).
     */
    private record SummonPlan(int index, int attack, CardRules.SummonWay way, boolean clears, List<CardRef> tributes, int line) {}

    /**
     * YGO-272 (Theo, 2026-12-27: "this turn only"): the materials of a Synchro or Xyz the bot can make this turn are
     * Tributed last, so a cost paid first doesn't take them: one it can make now, or else one a Normal Summon from hand
     * would complete (returned, for the summon). Nothing kept once the turn's Normal Summon is used and nothing can be made.
     */
    private ExtraDeckRules.Setup reserveMaterials(SelectIdleCmd m, Board board) {
        rules.reserveMaterials(List.of(), 0);
        if (!board.myTurn()) return null;
        ExtraDeckRules.Pick now = extraDeck.bestExtraDeck(m.specialSummonable(), board, (i, why) -> {});
        if (now != null) {
            CardData d = data(m.specialSummonable().get(now.index()).code());
            rules.reserveMaterials(extraDeck.materials(d, board), rules.stats().attack(d.code(), board.seat(), board));
            return null;
        }
        if (rules.normalSummonUsed) return null;
        ExtraDeckRules.Setup setup = extraDeck.setup(m.summonable(), board, i -> withoutTribute(m.summonable().get(i), board));
        if (setup != null)
            rules.reserveMaterials(setup.fieldMaterials(), rules.stats().attack(setup.target().code(), board.seat(), board));
        return setup;
    }

    /** Whether a monster in hand can be Normal Summoned without a Tribute (YGO-272): Level 4 or lower, or a way that needs none. */
    private boolean withoutTribute(CardRef ref, Board board) {
        CardData d = data(ref.code());
        Card inHand = board.find(ref);
        int level = inHand != null && inHand.level() > 0 ? Math.min(d.level(), inHand.level()) : d.level();
        if (level <= 4) return true;
        return rules.summonWays(d.code(), level).stream().anyMatch(w -> w.tributes() == 0 && !w.leaves()
                && (!w.alone() || board.me().hand().size() == 1));
    }

    /**
     * A monster's ATK this turn: Card Trooper's with the cards it would mill (rule 25), and one whose ATK comes from its
     * effect with what it would have (YGO-164: Chaos Necromancer by the monsters in the Graveyard).
     */
    private int effectiveAttack(CardData d, Board board) {
        int boost = rules.millBoost(d.code());
        int base = rules.stats().attack(d.code(), board.seat(), board);
        int attack = boost == 0 ? base : base + boost * rules.millCount(base, boost, board);
        return rules.battleAttack(d.code(), attack, board) + fieldBoost(d, board);   // Injection Fairy Lily's boost (YGO-141)
    }

    /**
     * YGO-195: the ATK a monster summoned now would get from the face-up cards' boosts to monsters on the field
     * (Harpies' Hunting Ground: Winged Beasts +200, either side's; A Legendary Ocean: WATER +200). Judged by printed ATK
     * alone, Cyber Harpie Lady (1800) looked outclassed by a 1900 and was Set where summoning her won (the branch-point
     * test: Set lost to the summon in Harpies, Legendary Ocean and Crystal Beasts decks). Only boosts the tags fully
     * describe (side, and a race or attribute, or every monster) and that don't depend on a condition.
     */
    private int fieldBoost(CardData d, Board board) {
        int boost = 0;
        for (Board.Side side : List.of(board.me(), board.opponent())) {
            boolean mine = side == board.me();
            for (Card c : java.util.stream.Stream.concat(side.fieldSpells(), side.fieldMonsters()).toList()) {
                if (!c.faceUp() || !c.known()) continue;
                for (CardTags.Effect e : tags.card(c.code()).map(CardTags.Card::effects).orElse(List.of())) {
                    if (!"continuous".equals(e.when()) || !e.does("stat") || e.atk() == null || e.conditional()) continue;
                    if (!"all".equals(e.scope()) || !"monster".equals(e.zone()) || e.side() == null) continue;
                    boolean reaches = switch (e.side()) {
                        case "both" -> true;
                        case "own" -> mine;    // the boosting card's controller's monsters: the bot's when it's the bot's
                        case "opp" -> !mine;
                        default -> false;
                    };
                    if (reaches && boostsMonster(e.filter(), d)) boost += e.atk();
                }
            }
        }
        return boost + selfBoost(d);
    }

    /**
     * YGO-256: the boost a monster gives itself once face-up, by the same tags (Harpie Lady 1: WIND monsters +300, her
     * own WIND included). Lance's duel: judged a 1500 against D.D. Assailant's 1700, she was Set where her 1800 won.
     */
    private int selfBoost(CardData d) {
        int boost = 0;
        for (CardTags.Effect e : tags.card(d.code()).map(CardTags.Card::effects).orElse(List.of())) {
            if (!"continuous".equals(e.when()) || !e.does("stat") || e.atk() == null || e.conditional()) continue;
            if (!"all".equals(e.scope()) || !"monster".equals(e.zone()) || !"both".equals(e.side()) && !"own".equals(e.side())) continue;
            if (boostsMonster(e.filter(), d)) boost += e.atk();
        }
        return boost;
    }

    /** Whether a boost's filters take the monster {@code d}: race and attribute only; anything else, not counted. */
    private static boolean boostsMonster(List<String> filters, CardData d) {
        for (String f : filters) {
            if (f.equals("faceup")) continue;   // summoned face-up
            if (f.startsWith("race:")) {
                if (Values.raceBit(f.substring(5)).map(b -> (d.race() & b) == 0).orElse(true)) return false;
            } else if (f.startsWith("attribute:")) {
                if (Values.attributeBit(f.substring(10)).map(b -> (d.attribute() & b) == 0).orElse(true)) return false;
            } else {
                return false;
            }
        }
        return true;
    }

    /**
     * YGO-264 (Theo): Reflect Bounder burns the attacker's ATK back only while it's attacked in face-up Attack Position,
     * so it's never Set (Khuf's duel of 2026-12-26: Set as a 1000 DEF against an Insect Knight, it died for nothing) and
     * never put into Defense Position by the bot.
     */
    static final Set<Integer> WANTS_ATTACKING = Set.of(2851070);

    /** YGO-226 (Theo): Neo-Spacian Grand Mole bounces what it battles, so it's summoned to attack, never Set; YGO-264's. */
    static final Set<Integer> NEVER_SET = Set.of(80344569, 2851070);

    /** Below this ATK a Level 4 or lower monster is Set rather than summoned for its stats alone (YGO-226: Ruby Carbuncle). */
    static final int WEAK_ATTACK = 1000;

    /**
     * Why a monster is better Set than Normal Summoned into Attack Position to hold the field, or null (YGO-226, Theo's
     * bot duels: Obsidian Dragon and Grave Protector summoned on turn 1, Giant Germ by the Monarchs, Ruby Carbuncle by
     * Crystal Beasts): a wall by its stats (ATK below DEF) unless it wins a battle now, a weak one, or one that burns
     * the opponent when it's destroyed in battle. Its summon can still come later, when nothing better is offered (and a face-up
     * effect or a search has its own rules, before this).
     */
    private String betterSet(CardData d, int attack, Board board) {
        if (NEVER_SET.contains(d.code())) return null;
        // An attack straight to the opponent's last LP wins whatever it leaves standing (Monarchs: Gravekeeper's Spy).
        boolean canAttack = board.myTurn() && board.phase() <= MAIN1 && board.turn() > 1;
        if (canAttack && opponentHasNoMonsters(board) && attack >= board.lp()[1 - board.seat()]) return null;
        if (attack < d.defense() && !destroysInBattle(attack, board)) return "a wall by its stats: Set (YGO-226)";
        if (attack < WEAK_ATTACK) return "too weak to stand in Attack Position: Set (YGO-226)";
        if (rules.battleFloater(d.code())) return "it burns when destroyed in battle: Set to be attacked (YGO-226)";
        return null;
    }

    /**
     * YGO-226: a Ritual Spell whose Tributes would cost as much as the Ritual Monster it brings (the bot Tributed a face-up
     * The Masked Beast to Ritual Summon another). True when no Ritual Monster in hand can be reached by the Levels of the
     * bot's other monsters (in hand and on the field) worth less than it; the Tributes are then the cheapest.
     */
    private boolean ritualCostsMore(Activatable a, Board board) {
        CardData spell = data(a.card().code());
        if ((spell.type() & TYPE_SPELL) == 0 || (spell.type() & CardRules.TYPE_RITUAL) == 0) return false;
        List<Card> rituals = board.me().hand().stream().filter(c -> c != null && c.known())
                .filter(c -> (data(c.code()).type() & (TYPE_MONSTER | CardRules.TYPE_RITUAL)) == (TYPE_MONSTER | CardRules.TYPE_RITUAL)).toList();
        if (rituals.isEmpty()) return false;   // nothing the bot can see to judge by: as before
        for (Card r : rituals) {
            CardData rd = data(r.code());
            int worth = Math.max(rd.attack(), rd.defense());
            int levels = java.util.stream.Stream.concat(board.me().hand().stream().filter(java.util.Objects::nonNull),
                            board.me().fieldMonsters())
                    .filter(c -> c.known() && (data(c.code()).type() & TYPE_MONSTER) != 0)
                    .filter(c -> (data(c.code()).type() & CardRules.TYPE_RITUAL) == 0)   // Ritual Monsters aren't fodder
                    .filter(c -> value(c, board) < worth)
                    .mapToInt(c -> Math.max(c.level(), data(c.code()).level())).sum();
            if (levels >= rd.level()) return false;
        }
        return true;
    }

    /** A wall to summon face-up (rule 25: Cyber Valley) when the opponent's attackers outclass the bot's board, or -1. */
    private int wall(List<CardRef> summonable, Board board) {
        if (!rules.outclassed(board)) return -1;
        for (int i = 0; i < summonable.size(); i++) {
            CardData d = data(summonable.get(i).code());
            if (d.level() <= 4 && rules.isWall(d.code()) && !keptInHand(d.code(), board)) return i;
        }
        return -1;
    }

    /**
     * The monster to Set, or -1: the highest DEF that needs no tribute, plus what a flip monster does (rule 18) or a
     * floater brings when it's destroyed (rule 24: Sangan's search); never a wall, which works only face-up. A flip
     * monster that needs Tributes (YGO-208: Hade-Hane, Nobleman-Eater Bug, Guardian Sphinx were never played) is Set
     * when what its flip would take from the opponent's field now beats the Tributes it costs, the cheapest ones; a
     * Tribute wall (YGO-210: Labyrinth Wall, Millennium Shield) by {@link CardRules#tributeWall}.
     */
    private int bestSet(List<CardRef> settable, Board board) {
        int best = -1, bestScore = -1;
        for (int i = 0; i < settable.size(); i++) {
            CardData d = data(settable.get(i).code());
            if (keptInHand(d.code(), board)) continue;
            int extra = 0;
            if (d.level() >= 5) {
                int tributes = d.level() >= 7 ? 2 : 1;
                List<Integer> mine = board.me().fieldMonsters().map(rules::tributeValue).sorted().toList();
                if (mine.size() < tributes) continue;   // the engine wouldn't offer the Set
                int cost = mine.subList(0, tributes).stream().mapToInt(Integer::intValue).sum();
                if (!rules.isFlipMonster(d.code())) {
                    String no = rules.tributeWall(d, cost, board);
                    if (no != null) { whySummon(d.code(), no); continue; }
                    int holds = rules.wallHolds(d, board);   // its DEF, or what battle can't get past (YGO-217)
                    extra = holds - cost;
                    int score = holds + extra;
                    if (score > bestScore) { best = i; bestScore = score; }
                    continue;
                }
                int worth = rules.flipWorth(d.code(), board);
                if (worth <= cost) {
                    whySummon(d.code(), "its flip would take " + worth + ", less than its Tributes' " + cost);
                    continue;
                }
                extra = worth - cost;
            } else if (rules.isWall(d.code())) continue;
            if (NEVER_SET.contains(d.code())) { whySummon(d.code(), "never Set: its effect needs it face-up in Attack Position (YGO-226, YGO-264)"); continue; }
            int score = d.defense() + (rules.isFlipMonster(d.code()) ? 1000 : 0) + rules.floaterValue(d.code()) + extra;
            if (score > bestScore) {
                best = i;
                bestScore = score;
            }
        }
        return best;
    }

    // ---- battle

    private static final int BATTLE_ACTIVATE = 0, ATTACK = 1, TO_MAIN2 = 2, BATTLE_END = 3;

    private byte[] battle(SelectBattleCmd m, Board board) {
        boolean tired = ++actions > ACTIONS_PER_TURN;
        if (rules.struggleTurn == board.turn()) return struggleAttack(m, board);
        List<Card> targets = board.opponent().fieldMonsters().toList();
        int bestIndex = -1, bestScore = Integer.MIN_VALUE;
        Integer bestTarget = null;
        for (int i = 0; i < m.attackers().size() && !tired; i++) {
            Attacker a = m.attackers().get(i);
            Card c = board.find(a.card());
            if (c == null || skippedAttackers.contains(c.sequence())) continue;
            if (targets.isEmpty() || a.canAttackDirectly()) {
                if (!rules.worthAttackCost(c.code(), c.attack(), board)) continue;   // rule 13: Dark Elf
                // Direct attacks first, strongest first; the weakest first into Set Spells/Traps (rule 20).
                int score = 1_000_000 + (CardRules.setCards(board) > 0 ? -c.attack() : c.attack());
                if (score > bestScore) {
                    bestIndex = i;
                    bestScore = score;
                    bestTarget = null;
                }
                continue;
            }
            Card target = bestTarget(c.attack(), c.sequence(), targets, board);
            if (target == null && rules.canBoost(c.code(), board)) {
                // Injection Fairy Lily (YGO-141): with her boost, on a monster worth the LP it costs.
                Card boosted = bestTarget(rules.battleAttack(c, board), c.sequence(), targets, board);
                if (boosted != null && rules.boostWorth(c.code(), boosted, board)) target = boosted;
            }
            if (target != null && !rules.worthAttackCost(c.code(), rules.values().value(target), board)) target = null;
            if (target != null) {
                // The most valuable target, by the strongest attacker; into Set Spells/Traps, by the weakest one that
                // can (rule 20: bait out single-target traps).
                // (The target's worth alone here: its battle damage ranks one attacker's targets, not which attacks first.)
                int score = 1000 * rules.values().worth(target, board) + (CardRules.setCards(board) > 0 ? -c.attack() : c.attack());
                if (score > bestScore) {
                    bestIndex = i;
                    bestScore = score;
                    bestTarget = target.sequence();
                }
            }
        }
        if (bestIndex >= 0) {
            attacker = board.find(m.attackers().get(bestIndex).card()).sequence();
            plannedTarget = bestTarget;
            return Answers.command(ATTACK, bestIndex);
        }
        if (m.canMain2()) return Answers.command(TO_MAIN2, 0);
        if (!m.canEnd() && !m.attackers().isEmpty()) {
            // A monster that must attack if able (Berserk Gorilla): the Battle Phase can't end, so the strongest attacks
            // the least bad target (YGO-186: ending it was refused and a random answer played instead).
            int strongest = 0;
            for (int i = 1; i < m.attackers().size(); i++) {
                Card c = board.find(m.attackers().get(i).card()), s = board.find(m.attackers().get(strongest).card());
                if (c != null && (s == null || c.attack() > s.attack())) strongest = i;
            }
            Card c = board.find(m.attackers().get(strongest).card());
            attacker = c == null ? null : c.sequence();
            plannedTarget = null;
            forcedAttack = true;
            return Answers.command(ATTACK, strongest);
        }
        return Answers.command(BATTLE_END, 0);
    }

    /**
     * After the Struggle's index among the activations, if its rule says to play it now (YGO-141); the plan it was
     * judged on (attacker and target) is kept for the Battle Phase.
     */
    private Integer afterTheStruggle(List<Activatable> options, Board board) {
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).card().code() != CardRules.AFTER_THE_STRUGGLE) continue;
            if (!rules.afterTheStruggle(board).use()) return null;
            rules.struggleTurn = board.turn();
            rules.struggleAttacker = rules.lastStruggle.attacker().sequence();
            rules.struggleTarget = rules.lastStruggle.target().sequence();
            return i;
        }
        return null;
    }

    /**
     * The Battle Phase after After the Struggle: every monster that battles is destroyed at its end, so only the planned
     * attacker attacks, into the planned target; the others stay home. If the plan fell through (the target left the
     * field), nothing attacks, unless direct attacks on an empty field are lethal.
     */
    private byte[] struggleAttack(SelectBattleCmd m, Board board) {
        boolean targetThere = board.opponent().monsters().get(rules.struggleTarget) != null;
        for (int i = 0; i < m.attackers().size() && targetThere; i++) {
            Card c = board.find(m.attackers().get(i).card());
            if (c == null || c.sequence() != rules.struggleAttacker) continue;
            attacker = c.sequence();
            plannedTarget = rules.struggleTarget;
            rules.struggleAttacker = -1;   // one attack
            return Answers.command(ATTACK, i);
        }
        boolean lethal = opponentHasNoMonsters(board) && m.attackers().stream().map(x -> board.find(x.card()))
                .filter(c -> c != null).mapToInt(Card::attack).sum() >= board.opponentLp();
        if (lethal && !m.attackers().isEmpty()) return Answers.command(ATTACK, 0);
        if (m.canMain2()) return Answers.command(TO_MAIN2, 0);
        return Answers.command(BATTLE_END, 0);
    }

    /**
     * The most valuable of {@code targets} an attacker with {@code attack} ATK destroys and survives ({@link
     * #targetWorth}), or null.
     */
    private Card bestTarget(int attack, int from, List<Card> targets, Board board) {
        int strongest = targets.stream().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        Card best = null;
        for (Card t : targets) {
            boolean good;
            if (!t.faceUp() && rules.values().memory().recall(t) != null) good = attack > rules.values().statToBeat(t);
            else if (!t.known()) good = attack >= rules.values().personality().faceDownAttack();
            else if (t.inAttack()) good = attack > t.attack() || (attack == t.attack() && t.attack() == strongest && attack > 0);
            else good = attack > t.defense();
            // YGO-261: a monster that brings a replacement when destroyed in battle (Pyramid Turtle) is worth attacking
            // only if destroying it gains more than what it brings.
            if (good && (rules.replacementCost(t, from, board) > 0 || rules.attackBurn(t, attack, board) > 0)
                    && targetWorth(attack, from, t, board) <= 0) good = false;
            if (good && !t.inAttack() && rules.battleProof(t)) good = false;   // Spirit Reaper in Defense: nothing to gain
            if (good && (best == null || targetWorth(attack, from, t, board) > targetWorth(attack, from, best, board))) best = t;
        }
        return best;
    }

    /**
     * What destroying {@code t} in battle is worth (YGO-162): the card rules' worth (its stat in its position, plus the
     * threat its effect poses: Snipe Hunter's removal) and the battle damage the attack deals. Theo's case: Giant Orc
     * attacked Renge's 2100 DEF rather than an Attack Position Snipe Hunter, by the bigger of ATK and DEF alone.
     */
    private int targetWorth(int attack, int from, Card t, Board board) {
        int damage = t.faceUp() && t.inAttack() ? Math.max(0, attack - t.attack()) : 0;
        // YGO-261: less what it brings (Pyramid Turtle) and what it burns back (Reflect Bounder)
        return rules.values().worth(t, board) + damage - rules.replacementCost(t, from, board) - rules.attackBurn(t, attack, board);
    }

    /** The attack's target: the one planned, else the best one, else take the attack back. */
    private byte[] attackTarget(SelectCard m, Board board) {
        Integer who = attacker;
        attacker = null;
        List<CardRef> options = m.cards();
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            if (plannedTarget != null && r.controller() != board.seat() && r.location() == LOCATION_MZONE
                    && r.sequence() == plannedTarget) return Answers.cards(List.of(i));
        }
        Card mine = board.me().monsters().get(who);
        List<Card> targets = options.stream().map(board::find).toList();
        Card best = mine == null ? null : bestTarget(mine.attack(), who,
                targets.stream().filter(c -> c != null && c.controller() != board.seat()).toList(), board);
        if (best != null) return Answers.cards(List.of(targets.indexOf(best)));
        if (forcedAttack) {
            // It must attack: the target it loses least to, the one with the lowest stat it battles.
            forcedAttack = false;
            int pick = -1, lowest = Integer.MAX_VALUE;
            for (int i = 0; i < targets.size(); i++) {
                Card t = targets.get(i);
                if (t == null || t.controller() == board.seat()) continue;
                int stat = !t.known() ? FACE_DOWN_STAT : t.inAttack() ? t.attack() : t.defense();
                if (stat < lowest) {
                    lowest = stat;
                    pick = i;
                }
            }
            if (pick >= 0) return Answers.cards(List.of(pick));
        }
        skippedAttackers.add(who);
        if (m.cancelable()) return Answers.none();
        return selectCard(m, board);
    }

    // ---- responses

    private byte[] chain(SelectChain m, Board board) {
        if (m.chains().isEmpty()) return Answers.none();
        if (m.forced()) return Answers.index(0);
        // The pick for the bot's own link still on the chain (Ultimate Offering's summon, chosen when it was activated)
        // waits for that link to resolve, unless the bot chains something else now (YGO-162: passing here lost it).
        CardRef pending = board.chain().stream().anyMatch(l -> l.player() == board.seat()) ? intent : null;
        intent = null;
        Integer ruled = response(m.chains(), board);
        if (ruled != null) return Answers.index(ruled);
        Integer last = lastChance(m.chains(), board);
        if (last != null) return Answers.index(last);
        boolean responding = respondingToOpponent(board);
        for (int i = 0; i < m.chains().size(); i++) {
            Activatable a = m.chains().get(i);
            if (a.card().location() == LOCATION_MZONE && rules.battleBoost(a.card().code()) != null) {
                // Injection Fairy Lily (YGO-141): only when the boost turns the battle and is worth its LP.
                if (rules.boostNow(a, board)) return Answers.index(i);
                continue;
            }
            if (a.card().code() == CardRules.ROPE_OF_LIFE) {
                // Its own rule (YGO-162): to block lethal, or when the monster is worth the hand.
                if (rules.ropeOfLife(board).use() && use("chain:" + a.card().code() + ":" + a.description())) return Answers.index(i);
                continue;
            }
            if (insteadOfDrawing(a.card())) {   // YGO-169: Magical Blast back instead of the draw, when it's worth it
                if (rules.takeBackInsteadOfDrawing(a.card().code(), board)) return Answers.index(i);
                continue;
            }
            if (rules.family(a, board) != CardRules.Family.OTHER) continue;   // judged by the rules: not worth it now
            // YGO-220: an Xyz's material only against an attack (Utopia), not for an effect no rule weighs.
            Card[] battle = CardRules.lastAttack(board);
            boolean theirAttack = battle != null && battle[0].controller() != board.seat();
            if (xyzWithoutRule(a, board) && !theirAttack) continue;
            if (rules.isDodge(a, board) && !rules.threatened(board.find(a.card()), board)) continue;   // Winged Rhynos
            if (rules.redundantCopy(a, board)) continue;   // a second Skill Drain (YGO-141)
            Integer covered = covered(a, i, board, true, "chain:");
            if (covered != null) {
                if (covered >= 0) return Answers.index(covered);
                continue;
            }
            if (!fallbackLpSafe(a, board)) continue;   // YGO-277
            if (a.card().location() == LOCATION_HAND && rules.handTraps().is(a.card().code())) {
                CardRef target = handTrapNow(a, board, theirAttack);
                if (target != null && use("chain:" + a.card().code() + ":" + a.description())) {
                    if (target != NO_TARGET) intent = target;
                    return Answers.index(i);
                }
                continue;
            }
            boolean spellOrTrap = (data(a.card().code()).type() & (TYPE_SPELL | TYPE_TRAP)) != 0;
            if (rules.isStandingTrap(a.card().code())) {
                // Fairy Box, Mirror Wall: on the opponent's turn when they work, never at its end (YGO-123).
                if (rules.standingTrapNow(a.card().code(), board) && use("chain:" + a.card().code() + ":" + a.description()))
                    return Answers.index(i);
                continue;
            }
            if (spellOrTrap && !responding) continue;
            if (use("chain:" + a.card().code() + ":" + a.description())) {
                countFallback(a.card().code());
                return Answers.index(i);
            }
        }
        intent = pending;
        return Answers.none();
    }

    /** {@link #handTrapNow}'s answer for a hand trap that names no target. */
    private static final CardRef NO_TARGET = new CardRef(0, 0, 0, 0, 0);

    /**
     * Whether to use a hand trap the rules don't weigh now (YGO-273, Theo: each on a play worth stopping, not at its
     * first chance): its target ({@link #NO_TARGET} for none), or null to keep it. Maxx "C" on the opponent's turn once
     * they've Special Summoned, or chained to an effect of theirs that Special Summons; Droll & Lock Bird in their Main
     * Phase (in their End Phase it stops nothing); Effect Veiler chained to their monster's effect that removes the
     * bot's cards, draws, searches or Special Summons; the rest in answer to the opponent (their chain link, summon
     * or attack), never on an empty chain of their own accord.
     */
    private CardRef handTrapNow(Activatable a, Board board, boolean theirAttack) {
        int code = a.card().code();
        HandTraps traps = rules.handTraps();
        if (code == HandTraps.MAXX_C) {
            boolean summoning = !board.chain().isEmpty() && board.chain().getLast().player() != board.seat()
                    && traps.specialSummons(board.chain().getLast());
            return !board.myTurn() && (memory.theySpecialSummonedThisTurn(board) || summoning) ? NO_TARGET : null;
        }
        if (code == HandTraps.DROLL_AND_LOCK_BIRD)
            return !board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2) ? NO_TARGET : null;
        if (traps.negatesMonster(code)) {
            Card source = traps.worthNegating(board);
            return source == null ? null : source.ref();
        }
        return respondingToOpponent(board) || theirAttack ? NO_TARGET : null;
    }

    /**
     * A response the card rules judge worth making now, or null (rules 1, 3, 4, 7): removal against the monster just
     * summoned (if it threatens the bot: rule 15's test), against an attacker whose attack costs the bot, chained to
     * an opponent's Equip Spell, or at the end of their turn; a battle trick that flips the battle under way.
     */
    private Integer response(List<Activatable> options, Board board) {
        Card summoned = CardRules.lastSummon(board);
        Card[] battle = CardRules.lastAttack(board);
        boolean theirAttack = battle != null && battle[0].controller() != board.seat();
        boolean theirEnd = !board.myTurn() && board.phase() == END;
        Integer best = null;
        CardRules.Verdict bestVerdict = null;
        for (int i = 0; i < options.size(); i++) {
            Activatable a = options.get(i);
            CardRules.Family family = rules.family(a, board);
            CardRules.Verdict v = CardRules.Verdict.no("");
            java.util.Optional<CardTags.Effect> e = rules.effectOf(a, board);
            if (family == CardRules.Family.REMOVAL) {
                if (e.isEmpty()) continue;
                String w = e.get().when();
                boolean onSummon = w.contains("summon"), onAttack = w.equals("activate:attack");
                boolean single = !"all".equals(e.get().scope());
                if (onSummon && summoned != null && rules.threatens(summoned, board)) {
                    v = judge(a, family, board, summoned, null);
                    v = new CardRules.Verdict(v.gain(), v.target(), v.why(), v.rank() - rules.versatility(a.card().code()));
                } else if (onAttack && theirAttack && attackCosts(battle, board)) {
                    if (single && rules.waitForBiggerAttacker(battle[0], battle[1], board)) continue;   // rule 14: bait
                    v = judge(a, family, board, battle[0], null);
                } else if (!onSummon && !onAttack) {
                    if (theirAttack && attackCosts(battle, board)) {
                        if (single && rules.waitForBiggerAttacker(battle[0], battle[1], board)) continue;
                        v = rules.removal(e.get(), null, true, battle[0], board);
                        if (!v.use() && "target".equals(e.get().scope())) v = targetAttacker(e.get(), battle[0], board);
                    } else if (summoned != null && rules.threatens(summoned, board) && "target".equals(e.get().scope())) {
                        v = targetAttacker(e.get(), summoned, board);   // rule 3: before its effect can be used
                    } else if (chainedEquip(board) != null && "target".equals(e.get().scope())) {
                        // Rule 4: it never lands. The opponent loses the card and the effect it would have given.
                        Card equip = chainedEquip(board);
                        int effect = rules.values().tags().effects(equip.code()).stream()
                                .filter(x -> "equip".equals(x.when()) && x.atk() != null).mapToInt(x -> Math.abs(x.atk())).sum();
                        v = new CardRules.Verdict(Values.CARD + effect - Values.CARD, equip.ref(), "the equip never lands");
                    } else if (theirEnd) {
                        v = judge(a, family, board, null, null);
                    }
                }
            } else if (family == CardRules.Family.TRICK && battle != null) {
                v = judge(a, family, board, battle[0], battle[1]);
            } else if (family == CardRules.Family.EQUIP && battle != null
                    && CardRules.isEquipTrap(tags.card(a.card().code()))) {
                v = rules.equipTrick(a.card().code(), battle[0], battle[1], board);   // Metalmorph mid-battle (YGO-147)
            } else if (family == CardRules.Family.DRAW_SEARCH && theirEnd && !(e.isPresent() && e.get().does("skip-draw"))) {
                // A draw that skips the bot's Draw Phase (Reckless Greed) waits for its Main Phase 1 (rule 8): fired at
                // the end of the opponent's turn it would cost the draw the bot is about to make (Theo, YGO-123).
                v = judge(a, family, board, null, null);
            } else if (family == CardRules.Family.NEGATE) {
                v = judge(a, family, board, summoned, null);   // rules 15-16
            } else if (family == CardRules.Family.ATTACK_TRAP) {
                v = theirAttack ? judge(a, family, board, battle[0], battle[1]) : judge(a, family, board, null, null);
            } else if (family == CardRules.Family.REVIVAL && !board.myTurn()) {
                // Call of the Haunted: on an attack it blocks or beats, or at the end of their turn (rule 9).
                if (theirAttack) v = judge(a, family, board, battle[0], null);
                else if (theirEnd) v = judge(a, family, board, null, null);
            } else if (family == CardRules.Family.POSITION && (theirAttack || summoned != null)) {
                v = theirAttack ? judge(a, family, board, battle[0], battle[1]) : judge(a, family, board, null, null);
            } else if (family == CardRules.Family.BURN || family == CardRules.Family.RECOVER || family == CardRules.Family.STEAL) {
                v = judge(a, family, board, null, null);   // their own timing rules (rules 10-12)
            }
            v = rules.underCurse(a, family, v, board);
            if (v.use() && (bestVerdict == null || v.rank() > bestVerdict.rank())
                    && uses.getOrDefault("chain:" + a.card().code() + ":" + a.description(), 0) < USES_PER_TURN) {
                best = i;
                bestVerdict = v;
            }
        }
        if (best == null) return null;
        Activatable a = options.get(best);
        use("chain:" + a.card().code() + ":" + a.description());
        intent = bestVerdict.target();
        return best;
    }

    /**
     * A Set card of the bot's that the opponent's chain link is about to destroy or take, used while it still can
     * (YGO-170, {@link CardRules#lastChance}): the one doing the most, or null.
     */
    private Integer lastChance(List<Activatable> options, Board board) {
        Integer best = null;
        CardRules.Verdict bestVerdict = null;
        for (int i = 0; i < options.size(); i++) {
            Activatable a = options.get(i);
            if (a.card().location() != LOCATION_SZONE) continue;
            Card self = board.find(a.card());
            if (self == null || self.faceUp() || !rules.threatened(self, board)) continue;
            CardRules.Family family = rules.family(a, board);
            if (family == CardRules.Family.OTHER) continue;   // the generic answer below already uses it
            CardRules.Verdict v = rules.underCurse(a, family, rules.lastChance(a, family, board), board);
            if (v.use() && (bestVerdict == null || v.rank() > bestVerdict.rank())) {
                best = i;
                bestVerdict = v;
            }
        }
        if (best == null) return null;
        Activatable a = options.get(best);
        use("chain:" + a.card().code() + ":" + a.description());
        intent = bestVerdict.target();
        return best;
    }

    /** A targeted removal aimed at one particular monster of the opponent's (the attacker, the monster just summoned). */
    private CardRules.Verdict targetAttacker(CardTags.Effect e, Card target, Board board) {
        if (!rules.values().passes(e, target)) return CardRules.Verdict.no("filter");
        int gain = rules.worthToRemove(e, target, board) - Values.CARD;
        return new CardRules.Verdict(gain, target.ref(), "removes " + target.code());
    }

    /** Whether an opponent's attack costs the bot: a direct attack, or it destroys the bot's monster. */
    private static boolean attackCosts(Card[] battle, Board board) {
        Card attacker = battle[0], target = battle[1];
        if (target == null) return attacker.attack() > 0;
        int stat = target.inAttack() ? target.attack() : target.defense();
        return target.faceUp() && attacker.attack() > stat;
    }

    /**
     * The Equip Spell the opponent just activated (rule 4: it needs to stay on the field, so destroying it in response
     * means it never lands, a whole card for one), or null.
     */
    private Card chainedEquip(Board board) {
        if (board.chain().isEmpty()) return null;
        Board.Link last = board.chain().getLast();
        boolean equip = last.player() != board.seat()
                && rules.values().tags().card(last.code()).map(c -> c.equip() != null).orElse(false);
        if (!equip) return null;
        return board.opponent().fieldSpells().filter(c -> c.faceUp() && c.code() == last.code()).findFirst().orElse(null);
    }

    /** Whether the opponent just did something worth answering, or it's the end of their turn. */
    private static boolean respondingToOpponent(Board board) {
        int me = board.seat();
        if (!board.chain().isEmpty()) return board.chain().getLast().player() != me;
        for (Message e : board.recent()) {
            if (e instanceof Summoning s && s.card().controller() != me) return true;
            if (e instanceof Attack a && a.attacker().controller() != me) return true;
        }
        return !board.myTurn() && board.phase() == END;
    }

    // ---- card selections

    private byte[] selectCard(SelectCard m, Board board) {
        List<Integer> order = byPreference(m.cards(), board);
        List<Integer> chosen = new ArrayList<>();
        for (int i : order) {
            if (chosen.size() >= m.max()) break;
            if (chosen.size() >= Math.max(m.min(), 1) && preference(m.cards().get(i), board) <= 0) break;
            chosen.add(i);
        }
        if (chosen.isEmpty() && m.cancelable()) return Answers.none();
        return Answers.cards(chosen);
    }

    private byte[] unselect(SelectUnselectCard m, Board board) {
        int picked = m.unselect().size();
        if (pendulumSummoning) {
            // YGO-220: everything in range but a hand trap, the strongest first. The Pendulum procedure asks one card at a
            // time until the bot stops, and offers only what the free zones still allow.
            List<Integer> picks = extraDeck.pendulumPicks(m.select(), board);
            if (!picks.isEmpty()) return Answers.pickOne(picks.getFirst());
            if (m.finishable() || m.cancelable()) return Answers.none();
        }
        List<Integer> order = byPreference(m.select(), board);
        boolean canStop = m.finishable() || m.cancelable();
        if (order.isEmpty()) return Answers.none();
        int best = order.getFirst();
        boolean wanted = picked < Math.max(m.min(), 1) || preference(m.select().get(best), board) > 0;
        if (canStop && (!wanted || picked >= m.max())) return Answers.none();
        return Answers.pickOne(best);
    }

    private byte[] tribute(SelectTribute m, Board board) {
        if (m.min() <= 1) {   // a cost the coverage rules picked (Raviel's Tribute, YGO-181)
            java.util.Optional<Integer> cost = costPicked(m.cards().stream().map(TributeCard::card).toList());
            if (cost.isPresent()) return Answers.cards(List.of(cost.get()));
        }
        List<CardRef> planned = !plannedTributes.isEmpty() ? plannedTributes : coverage.offeringTributes;
        plannedTributes = List.of();
        coverage.offeringTributes = List.of();
        if (!planned.isEmpty() && m.min() <= planned.size()) {
            List<Integer> chosen = new ArrayList<>();
            for (int i = 0; i < m.cards().size(); i++) {
                CardRef r = m.cards().get(i).card();
                if (planned.stream().anyMatch(p -> r.controller() == p.controller() && r.location() == p.location() && r.sequence() == p.sequence()))
                    chosen.add(i);
            }
            if (chosen.size() == planned.size() && chosen.size() <= m.max()) return Answers.cards(chosen);
        }
        int n = m.cards().size();
        int[] release = m.cards().stream().mapToInt(TributeCard::releaseParam).toArray();
        int[] value = m.cards().stream().mapToInt(t -> {
            Card c = board.find(t.card());
            if (c != null && c.location() == LOCATION_MZONE && c.controller() != board.seat()) return -1;   // theirs: free (Soul Exchange)
            if (heldHandTrap(t.card(), board)) return value(t.card(), board) + Values.LETHAL;   // YGO-273: a hand trap last
            return c != null && c.location() == LOCATION_MZONE && c.controller() == board.seat() ? rules.tributeValue(c) : value(t.card(), board);
        }).toArray();
        // The cheapest set of at most max cards whose tribute values reach min. Few cards, so try every subset.
        int bestMask = 0, bestCost = Integer.MAX_VALUE;
        for (int mask = 1; mask < (1 << Math.min(n, 16)); mask++) {
            int count = Integer.bitCount(mask), total = 0, cost = 0;
            if (count > m.max()) continue;
            for (int i = 0; i < n; i++) if ((mask & (1 << i)) != 0) {
                total += release[i];
                cost += value[i];
            }
            if (total >= m.min() && cost < bestCost) {
                bestMask = mask;
                bestCost = cost;
            }
        }
        if (bestMask == 0) {
            if (m.cancelable()) return Answers.none();
            throw new IllegalStateException("no legal tribute");
        }
        List<Integer> chosen = new ArrayList<>();
        for (int i = 0; i < n; i++) if ((bestMask & (1 << i)) != 0) chosen.add(i);
        return Answers.cards(chosen);
    }

    private byte[] sum(SelectSum m, Board board) {
        // Cheapest cards first: the search takes the first legal set in this order.
        List<CardRef> refs = m.cards().stream().map(SumCard::card).toList();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt(i -> value(refs.get(i), board) + (heldHandTrap(refs.get(i), board) ? Values.LETHAL : 0)));
        List<Integer> chosen = Sums.find(m, order);
        if (chosen == null) throw new IllegalStateException("no legal sum for target=" + m.target());
        return Answers.cards(chosen);
    }

    /** Whether {@code ref} is a hand trap in the bot's own hand (YGO-273: a Ritual's Tribute or sum takes it last). */
    private boolean heldHandTrap(CardRef ref, Board board) {
        if (ref.controller() != board.seat() || ref.location() != LOCATION_HAND) return false;
        Card c = board.find(ref);
        return c != null && rules.handTraps().held(c);
    }

    private static byte[] counter(SelectCounter m) {
        int need = m.count();
        int[] take = new int[m.cards().size()];
        for (int i = 0; i < take.length && need > 0; i++) {
            take[i] = Math.min(need, m.cards().get(i).counters());
            need -= take[i];
        }
        return Answers.counters(take);
    }

    /**
     * Indices of {@code refs}, the most wanted first (stable: ties keep the prompt's order). The bot's own hand cards go
     * spares first, then dead cards, then by value (YGO-170, {@link CardRules#discardTier}); only the order changes,
     * so an optional pick takes no more than before.
     */
    private List<Integer> byPreference(List<CardRef> refs, Board board) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) order.add(i);
        int[] tier = new int[refs.size()];
        for (int i = 0; i < refs.size(); i++) {
            CardRef r = refs.get(i);
            Card c = r.controller() == board.seat() && r.location() == LOCATION_HAND ? board.find(r) : null;
            tier[i] = c == null ? 0 : rules.discardTier(c, board);
        }
        order.sort(Comparator.comparingInt((Integer i) -> tier[i]).thenComparingInt(i -> preference(refs.get(i), board)).reversed());
        return order;
    }

    /**
     * How much the bot wants to pick a card: the opponent's cards and its own in the deck, Graveyard, banished or
     * Extra Deck are worth taking (targets, searches, revivals); its own in hand or on the field are a cost.
     */
    private int preference(CardRef ref, Board board) {
        int v = value(ref, board);
        if (ref.controller() != board.seat()) {
            // YGO-261: a monster that negates and destroys what targets it (Coelacanth) comes last: the pick is wasted.
            Card c = ref.location() == LOCATION_MZONE ? board.find(ref) : null;
            return c != null && rules.refusesTargeting(c, board) ? Math.min(v, 0) - Values.CARD : v;
        }
        if (ref.location() == LOCATION_DECK && ref.code() != 0 && recruiting(board))
            return rules.stats().attack(ref.code(), board.seat(), board) + rules.floaterValue(ref.code()) / 2;
        // YGO-170: a search takes the card that completes a pair in hand before the most valuable one.
        if (ref.location() == LOCATION_DECK && ref.code() != 0 && rules.searching(board) && rules.missingPiece(ref.code(), board))
            return v + MISSING_PIECE;
        if (ref.location() == LOCATION_GRAVE && ref.code() != 0 && (data(ref.code()).type() & TYPE_SPELL) != 0)
            return rules.spellWorth(ref.code(), board);   // rule 18: Magician of Faith takes back the Spell that does most
        return switch (ref.location()) {
            case LOCATION_HAND, LOCATION_MZONE, LOCATION_SZONE -> -v;
            default -> v;
        };
    }

    /**
     * Whether the bot's own chain link is a recruiter's: a monster that, destroyed in battle, Special Summons one with
     * limited ATK from the Deck (Mystic Tomato, Shining Angel, Giant Rat). It comes out in Attack Position, often with
     * the opponent's attacks still to come, so the pick goes by ATK (YGO-162: Tomato brought out Renge, 100 ATK, for its
     * 2100 DEF), plus half of what it brings in turn when it's destroyed.
     */
    private boolean recruiting(Board board) {
        if (board.chain().isEmpty() || board.chain().getLast().player() != board.seat()) return false;
        return tags.effects(board.chain().getLast().code()).stream().anyMatch(e -> e.when().startsWith("trigger:destroyed")
                && e.does("specialsummon") && e.zone() != null && e.zone().contains("deck")
                && e.filter().stream().anyMatch(f -> f.startsWith("atk<=")));
    }

    // ---- zones, positions, declarations

    private static byte[] place(SelectPlace m) {
        int player = m.player(), blocked = m.blockedZones();
        List<byte[]> mine = new ArrayList<>(), theirs = new ArrayList<>();
        for (int bit = 0; bit < 32; bit++) {
            if ((blocked & (1 << bit)) != 0) continue;
            int local = bit % 16;
            if (local == 7) continue;
            boolean own = bit < 16, mzone = local < 7;
            byte[] zone = {(byte) (own ? player : 1 - player), (byte) (mzone ? LOCATION_MZONE : LOCATION_SZONE), (byte) (mzone ? local : local - 8)};
            (own ? mine : theirs).add(zone);
        }
        // Disabling a zone hurts the opponent; placing a card helps the bot.
        List<byte[]> order = new ArrayList<>(m.disableField() ? theirs : mine);
        order.addAll(m.disableField() ? mine : theirs);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < m.count(); i++) out.writeBytes(order.get(i));
        return out.toByteArray();
    }

    /** Cloning's "Clone Token" (Cloning is 86871614). */
    static final int CLONE_TOKEN = 86871615;

    private byte[] position(SelectPosition m, Board board) {
        int allowed = m.positions();
        CardData d = data(m.code());
        // The Garzetts' ATK comes from their Tributes, which are still on the field when the core asks (YGO-162: Great
        // Maju was Set face-down at 0 DEF over a Giant Orc that made him 4400).
        // YGO-218: Cloning's token prints 0 ATK; it takes the original ATK of the monster the opponent just summoned.
        int printed = d.code() == CLONE_TOKEN && memory.theirLastSummon() != 0
                ? Math.max(0, data(memory.theirLastSummon()).attack())
                : CardRules.atkFromTributes(d.code())
                ? rules.tributeLines(d.code(), board).stream().mapToInt(CardRules.TributeLine::attack).max().orElse(0)
                : rules.stats().attack(d.code(), board.seat(), board);   // YGO-164: stats from effects
        int atk = rules.battleAttack(d.code(), printed, board);
        // YGO-224 (player testing): a Flip monster is Set, so its effect can come (Dark-Eyes Illusionist went face-up in
        // Attack from Cyber Jar).
        if ((d.type() & CoverageTier2.TYPE_FLIP) != 0 && (allowed & POS_FACEDOWN_DEFENSE) != 0) return Answers.index(POS_FACEDOWN_DEFENSE);
        boolean attack = WANTS_ATTACKING.contains(d.code()) || attackPosition(atk, d.defense(), board);   // YGO-264
        int[] preference = attack
                ? new int[]{POS_FACEUP_ATTACK, POS_FACEUP_DEFENSE, POS_FACEDOWN_DEFENSE, POS_FACEDOWN_ATTACK}
                : new int[]{POS_FACEDOWN_DEFENSE, POS_FACEUP_DEFENSE, POS_FACEUP_ATTACK, POS_FACEDOWN_ATTACK};
        for (int p : preference) if ((allowed & p) != 0) return Answers.index(p);
        return Answers.index(Integer.lowestOneBit(allowed));
    }

    /**
     * Whether a monster with {@code atk} goes in Attack Position when an effect lets the bot choose (YGO-224). Never at 0
     * ATK. It must be worth attacking with: at least the opponent's strongest monster (a face-down one counts as
     * {@link #CARD_VALUE}: Cyber Jar summons both players' monsters at once, the turn player's first, and Grave
     * Protector went into Attack against face-down ones), or a battle it wins; or the field empty. Out of the bot's own
     * Main Phase 1 (no attack to make this turn) it also has to be no weaker standing than defending (Obsidian Dragon,
     * 800/2100).
     */
    static boolean attackPosition(int atk, int def, Board board) {
        if (atk <= 0) return false;
        boolean canAttack = board.myTurn() && board.phase() <= MAIN1 && board.turn() > 1;
        if (opponentHasNoMonsters(board)) return canAttack || atk >= def;
        int threat = board.opponent().fieldMonsters()
                .mapToInt(c -> c.faceUp() ? c.attack() : CARD_VALUE).max().orElse(0);
        return (atk >= threat || destroysInBattle(atk, board)) && (canAttack || atk >= def);
    }

    /** {@code count} bits of {@code available}: the Types (or Attributes) the opponent has shown most, then the lowest. */
    /**
     * The Type (or Attribute) planned with the card being resolved (Abyssal Designator, YGO-185: a monster the bot
     * knows is in their hand), when one bit is asked for and it's available; else 0. Used once: the plan is cleared.
     */
    private long declared(boolean race, int count, long available) {
        long planned = race ? coverage.tier1.declaredRace : coverage.tier1.declaredAttribute;
        if (race) coverage.tier1.declaredRace = 0;
        else coverage.tier1.declaredAttribute = 0;
        return count == 1 ? Long.lowestOneBit(planned & available) : 0;
    }

    private static long mostShown(Board board, int count, long available, boolean race) {
        Map<Long, Integer> shown = new HashMap<>();
        shownCards(board).filter(Card::isMonster).forEach(c -> {
            long bits = race ? c.race() : Integer.toUnsignedLong(c.attribute());
            for (int i = 0; i < 64; i++) if ((bits & (1L << i)) != 0) shown.merge(1L << i, 1, Integer::sum);
        });
        List<Long> options = new ArrayList<>();
        for (int i = 0; i < 64; i++) if ((available & (1L << i)) != 0) options.add(1L << i);
        options.sort(Comparator.comparingInt((Long b) -> shown.getOrDefault(b, 0)).reversed());
        long chosen = 0;
        for (int i = 0; i < count && i < options.size(); i++) chosen |= options.get(i);
        return chosen;
    }

    /**
     * A number to declare (rule 21, Theo 2026-12-07). A Level (Reasoning: the opponent's next summonable monster is
     * Special Summoned unless the bot calls its Level) is the one most common among the opponent's Main Deck monsters
     * the bot has seen this duel, on the field, in the Graveyard or banished; with none seen, Level 4, the pool's most
     * common. It never looks at their deck. Other numbers stay random.
     */
    private byte[] announceNumber(AnnounceNumber m, Board board) {
        List<Long> options = m.options();
        if (coverage.wallPay > 0) {
            // Wall of Revealing Light: the LP its rule chose (YGO-145).
            int pay = coverage.wallPay;
            coverage.wallPay = 0;
            for (int i = 0; i < options.size(); i++) if (options.get(i) == pay) return Answers.index(i);
        }
        Integer mill = millAnswer(options, board);
        if (mill != null) return Answers.index(mill);
        boolean levels = !options.isEmpty() && options.stream().allMatch(v -> v >= 1 && v <= 12);
        if (!levels) return Answers.index(rng.nextInt(options.size()));
        Map<Long, Integer> seen = new HashMap<>();
        shownCards(board).filter(c -> c.isMonster() && (c.type() & EXTRA_OR_TOKEN) == 0)
                .forEach(c -> seen.merge((long) (c.level() & 0xff), 1, Integer::sum));
        int best = 0;
        for (int i = 1; i < options.size(); i++) {
            long a = options.get(i), b = options.get(best);
            int ca = seen.getOrDefault(a, 0), cb = seen.getOrDefault(b, 0);
            if (ca > cb || ca == cb && a == 4 && b != 4) best = i;   // ties: Level 4, then the lowest
        }
        return Answers.index(best);
    }

    /**
     * Card Trooper's mill count (rule 25), when the number asked is the cost of the bot's own activation: the option
     * nearest below {@link CardRules#millCount}, else the smallest. Null for any other number.
     */
    private Integer millAnswer(List<Long> options, Board board) {
        Chaining last = null;
        for (Message e : board.recent()) if (e instanceof Chaining c) last = c;
        if (last == null || last.player() != board.seat()) return null;
        Card source = board.find(last.card());
        int boost = rules.millBoost(last.card().code());
        if (source == null || boost == 0) return null;
        int want = Math.max(1, rules.millCount(source.attack(), boost, board));
        int best = -1;
        for (int i = 0; i < options.size(); i++) {
            long v = options.get(i);
            if (v <= want && (best < 0 || v > options.get(best))) best = i;
        }
        if (best >= 0) return best;
        for (int i = 0; i < options.size(); i++) if (best < 0 || options.get(i) < options.get(best)) best = i;
        return best;
    }

    /** Fusion, Synchro, Xyz, Link and Token monsters: not what a Main Deck excavation turns up. */
    private static final int EXTRA_OR_TOKEN = 0x40 | 0x2000 | 0x800000 | 0x4000000 | 0x4000;

    private byte[] announceCard(AnnounceCard m, Board board) {
        List<Integer> ok = cards.declarable(m.opcodes());
        if (ok.isEmpty()) throw new IllegalStateException("no declarable card");
        Set<Integer> declarable = new HashSet<>(ok);
        Integer known = knownNaming(board, declarable);
        if (known != null) return Answers.index(known);
        Map<Integer, Integer> shown = new HashMap<>();
        shownCards(board).forEach(c -> shown.merge(c.code(), 1, Integer::sum));
        return shown.entrySet().stream().filter(e -> declarable.contains(e.getKey()))
                .max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> Answers.index(e.getKey()))
                .orElseGet(() -> Answers.index(ok.get(rng.nextInt(ok.size()))));
    }

    /**
     * The order of its own next draws (YGO-182: Fruits of Kozaky's Studies, Spellbook Organization), by
     * {@link CoverageTier2#drawOrder}. Any other sort (a chain's order, another player's cards) keeps the default.
     */
    private byte[] sortCards(SortCards m, Board board) {
        if (m.chain() || m.cards().isEmpty() || m.cards().stream().anyMatch(r -> r.controller() != board.seat() || r.location() != LOCATION_DECK || r.code() == 0))
            return Answers.defaultOrder();
        List<Card> top = m.cards().stream().map(r -> {
            CardData d = data(r.code());
            return new Card(r.code(), r.controller(), r.location(), r.sequence(), POS_FACEDOWN, true, d.type(), d.level(),
                    d.attribute(), d.race(), d.attack(), d.defense());
        }).toList();
        return Answers.order(coverage.tier2.drawOrder(top, board));
    }

    /**
     * A name the bot knows will hit (YGO-184), for the card on the chain asking: for Mind Crush, D.D. Designator, Great
     * Phantom Thief and Prohibition, the card it knows is in the opponent's hand in most copies; for Archfiend's Oath,
     * its own top card when the deck is turned over (Convulsion of Nature). Null for any other card, or when it knows none.
     */
    private Integer knownNaming(Board board, Set<Integer> declarable) {
        if (board.chain().isEmpty()) return null;
        int by = board.chain().getLast().code();
        if (by == CardRules.ARCHFIEND_OATH) {
            Card top = board.me().deckTop();
            return top != null && declarable.contains(top.code()) ? top.code() : null;
        }
        if (!CardRules.NAMES_A_HAND_CARD.contains(by) && by != CoverageTier2.PROHIBITION) return null;
        return memory.opponentHand().entrySet().stream().filter(e -> declarable.contains(e.getKey()))
                .max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse(null);
    }

    /** The opponent's cards the bot has seen: face-up on the field, in the Graveyard, banished face-up. */
    private static java.util.stream.Stream<Card> shownCards(Board board) {
        Side o = board.opponent();
        return java.util.stream.Stream.of(o.fieldMonsters(), o.fieldSpells(), o.graveyard().stream(), o.banished().stream())
                .flatMap(s -> s).filter(c -> c.known() && c.code() != 0);
    }

    // ---- values

    /**
     * Whether a monster with {@code attack} would destroy in battle this turn every opposing monster that out-ATKs it
     * (YGO-166): each is face-up in Defense Position with less DEF, and the bot can still attack (Main Phase 1, not the
     * first turn). Goblin Attack Force stuck in Defense at 2300/0 stopped a 2200 beater from being summoned or switched
     * to attack, though the beater would destroy it.
     */
    static boolean destroysInBattle(int attack, Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return false;
        List<Card> stronger = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.attack() >= attack).toList();
        return !stronger.isEmpty() && stronger.stream().allMatch(c -> !c.inAttack() && c.defense() < attack);
    }

    /**
     * A monster to Normal Summon for its search (Sonic Bird, Manju, Senju) rather than Set anything (YGO-166), when the
     * summon doesn't leave the bot in lethal range; null if none.
     */
    private Integer searcher(List<CardRef> summonable, Board board) {
        if (board.me().deckCount() == 0) return null;
        for (int i = 0; i < summonable.size(); i++) {
            CardData d = data(summonable.get(i).code());
            if (d.level() > 4 || !rules.searchesOnSummon(d.code()) || rules.isFlipMonster(d.code()) || keptInHand(d.code(), board)) continue;
            if (rules.summonLine(d.code(), effectiveAttack(d, board), 0, true, board) == Integer.MIN_VALUE) continue;
            return i;
        }
        return null;
    }

    /**
     * A monster to Normal Summon rather than Set for an effect that works only face-up and earns something this turn
     * ({@link CardRules#faceUpEffect}: YGO-167's branch-point test on random decks, search right 36 to about 7;
     * Theo's nuance), when the summon doesn't leave the bot in lethal range; the one whose effect earns most, or null.
     */
    private Integer faceUpEffect(List<CardRef> summonable, Board board) {
        Integer best = null;
        int bestGain = 0;
        for (int i = 0; i < summonable.size(); i++) {
            CardData d = data(summonable.get(i).code());
            if (d.level() > 4 || rules.isFlipMonster(d.code()) || rules.isWall(d.code()) || keptInHand(d.code(), board)) continue;
            CardRules.Verdict v = rules.faceUpEffect(d.code(), board);
            if (v == null || v.gain() <= bestGain) continue;
            if (rules.summonLine(d.code(), effectiveAttack(d, board), 0, true, board) == Integer.MIN_VALUE) continue;
            best = i;
            bestGain = v.gain();
        }
        return best;
    }

    /**
     * The Barrier Statues (YGO-256, Theo): face-up, neither player can Special Summon except monsters of the statue's
     * Attribute. Their tags carry nothing, so the bot used to Set them as a 1000 DEF, where they lock nothing (Lance's
     * duels: Stormwinds Set twice against Crystal Beasts). Summoned once the opponent has shown a Special Summon the
     * statue would have stopped (the bot doesn't guess at decks it hasn't seen), unless the summon leaves it in lethal range.
     */
    static final Set<Integer> BARRIER_STATUES = Set.of(84478195, 19740112, 46145256, 47961808, 73356503, 10963799);

    private Integer barrierStatue(List<CardRef> summonable, Board board) {
        for (int i = 0; i < summonable.size(); i++) {
            CardData d = data(summonable.get(i).code());
            if (!BARRIER_STATUES.contains(d.code())) continue;
            boolean stops = memory.theirSpecialSummons().stream().anyMatch(c -> (data(c).attribute() & d.attribute()) == 0);
            if (!stops) { whySummon(d.code(), "the opponent hasn't Special Summoned anything it would stop"); continue; }
            if (rules.summonLine(d.code(), effectiveAttack(d, board), 0, true, board) == Integer.MIN_VALUE) continue;
            return i;
        }
        return null;
    }

    /**
     * A hand trap kept in hand rather than Normal Summoned or Set (YGO-273, {@link CardRules#keptInHand}): reported once
     * to the why-not report.
     */
    private boolean keptInHand(int code, Board board) {
        if (!rules.keptInHand(code, board)) return false;
        whySummon(code, "a hand trap: kept in hand unless the opponent's attacks would be lethal (YGO-273)");
        return true;
    }

    /** The opponent's strongest face-up monster's ATK: what a monster must beat to be safe in Attack Position. */
    private static int threat(Board board) {
        return board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
    }

    private static boolean opponentHasNoMonsters(Board board) {
        return board.opponent().fieldMonsters().findAny().isEmpty();
    }

    /**
     * What a card is worth: a monster its better stat (off the field, the one it would have there: YGO-164), anything
     * else (or hidden) a flat value.
     */
    private int value(Card c, Board board) {
        if (!c.known() || !c.isMonster()) return CARD_VALUE;
        EffectStats.Stats s = rules.stats().of(c, board);
        return Math.max(s.attack(), s.defense());
    }

    private int value(CardRef ref, Board board) {
        Card c = board.find(ref);
        if (c != null) return value(c, board);
        if (ref.code() == 0) return CARD_VALUE;
        CardData d = data(ref.code());
        return (d.type() & TYPE_MONSTER) != 0 ? rules.stats().better(ref.code(), ref.controller(), board) : CARD_VALUE;
    }

    private CardData data(int code) {
        return cards.card(code).orElse(new CardData(code, null, 0, 0, 0, 0, 0, 0));
    }

    /** Counts one use of an effect this turn; false once it's been used {@link #USES_PER_TURN} times. */
    private boolean use(String key) {
        int n = uses.merge(key, 1, Integer::sum);
        return n <= USES_PER_TURN;
    }
}
