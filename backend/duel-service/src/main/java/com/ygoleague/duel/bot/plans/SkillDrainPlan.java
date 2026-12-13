package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Narrow;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.Attacker;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectOption;
import com.ygoleague.duel.engine.Message.SelectPosition;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static com.ygoleague.duel.engine.Board.BATTLE_START;
import static com.ygoleague.duel.engine.Board.END;
import static com.ygoleague.duel.engine.Board.LOCATION_HAND;
import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;
import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * Theo's Skill Drain plan (YGO-158; docs/deck-plans/skill-drain.md): Level 4 beaters whose drawbacks Skill Drain
 * negates. Skill Drain itself is the card rules' (YGO-156 counts the bot's drawback monsters for it); the plan keeps
 * Heavy Storm and Giant Trunade off the bot's own Skill Drain, puts Skill Drain on top with A Cat of Ill Omen and takes it
 * with Gold Sarcophagus, summons Fusilier Dragon without Tributes when Skill Drain makes it a full 2800, attacks with
 * every beater that wins something, keeps the 0-DEF beaters in Attack Position, and plays Zero Gravity and Double
 * Summon by Claude's calls.
 */
final class SkillDrainPlan extends PlanBase {

    static final String ID = "skill-drain";

    static final int SKILL_DRAIN = 82732705, CAT = 24140059, GOLD = 75500286, HEAVY_STORM = 19613556, TRUNADE = 42703248,
            FUSILIER = 51632798, ZERO_GRAVITY = 83133491, DOUBLE_SUMMON = 43422537, KARMA_CUT = 71587526;
    /** A beater: a Level 4 with this much ATK. */
    static final int BEATER_ATK = 2100;
    /** Call 6: below this DEF, Defense Position protects nothing; the monster stays in Attack Position. */
    static final int LOW_DEF = 1000;
    /** A destroyed monster counts this much in Zero Gravity's sums (a card). */
    static final int CARD = 1000;
    /** Zero Gravity as a stopper: it must save at least this much more than it costs. */
    static final int STOP_MARGIN = 500;

    /** The bot chose Fusilier's no-Tribute summon: the core asks which way next. */
    private boolean fusilierNoTribute;
    /** The bot's monsters that attacked on its last turn, by zone: stuck in Defense Position until its next turn ends. */
    private Set<Integer> stuck = new HashSet<>();
    private Set<Integer> attackingNow = new HashSet<>();

    SkillDrainPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        fusilierNoTribute = false;
        if (board.myTurn()) {
            stuck = attackingNow;
            attackingNow = new HashSet<>();
        }
    }

    @Override
    void watchBoard(Board board) {
        for (Message m : board.recent()) {
            if (m instanceof Message.Attack a && a.attacker().controller() == board.seat() && board.myTurn())
                attackingNow.add(a.attacker().sequence());
            if (m instanceof Message.Move mv && mv.from().controller() == board.seat() && mv.from().location() == LOCATION_MZONE) {
                stuck.remove(mv.from().sequence());
                attackingNow.remove(mv.from().sequence());
            }
        }
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectBattleCmd m -> Optional.of(battle(m, board, below));
            case SelectChain m -> Optional.of(chain(m, board, below));
            case SelectCard m -> selectCard(m, board, below);
            case SelectOption m -> option(m);
            case SelectPosition m -> position(m, board);
            default -> Optional.empty();
        };
    }

    /** A face-up Skill Drain on either side: the opponent's negates the bot's monsters just the same (YGO-166). */
    boolean drainOut(Board board) {
        return faceUpSpell(board, SKILL_DRAIN)
                || board.opponent().fieldSpells().anyMatch(c -> c.code() == SKILL_DRAIN && c.faceUp());
    }

    /** The bot's Skill Drain on the field, face-up or Set (call 2: Storm and Trunade would take it either way). */
    boolean drainOnField(Board board) {
        return board.me().fieldSpells().anyMatch(c -> c.code() == SKILL_DRAIN);
    }

    boolean beater(int code) {
        return monster(code) && level(code) <= 4 && attack(code) >= BEATER_ATK;
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        fusilierNoTribute = false;
        boolean drainReady = drainOut(board) || activation(m, SKILL_DRAIN) != null;
        // 1. Fusilier Dragon without Tributes under Skill Drain (or with a Set one to activate this turn): a full 2800.
        Integer fusilier = index(m.summonable(), FUSILIER);
        if (fusilier != null && drainReady && use("fusilier")) {
            fusilierNoTribute = true;
            return Answers.command(SUMMON, fusilier);
        }
        // 1b. Skill Drain for the bot's own Fusilier at half ATK (YGO-166): the card rules can't see the 1400 it adds,
        // as Fusilier has no tags. The 1000 LP only out of reach of the opponent's attackers.
        Integer drain = activation(m, SKILL_DRAIN);
        if (drain != null && !drainOut(board) && halvedFusilier(board)
                && board.myLp() - 1000 > board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).mapToInt(Card::attack).sum()
                && use("drain-fusilier"))
            return Answers.command(ACTIVATE, drain);
        // 1c. Karma Cut in Main Phase 1 on a monster none of the bot's beaters can get past (YGO-166): removing it opens
        // the attacks, which the removal rule (one card for two) can't see.
        Integer karma = activation(m, KARMA_CUT);
        if (karma != null && board.phase() == MAIN1 && m.canBattle() && board.me().hand().size() >= 1 && blocked(board)
                && use("karma-cut"))
            return Answers.command(ACTIVATE, karma);
        // 2. Zero Gravity as a trick: the bot's stuck beaters back in Attack Position, when the attacks gain.
        Integer zg = activation(m, ZERO_GRAVITY);
        if (zg != null && board.phase() == MAIN1 && m.canBattle() && zeroGravityTrick(board) && use("zero-gravity"))
            return Answers.command(ACTIVATE, zg);
        // 3. Double Summon after the Normal Summon, for a second beater that attacks this turn.
        Integer ds = activation(m, DOUBLE_SUMMON);
        if (ds != null && doubleSummonWanted(board, m) && use("double-summon")) return Answers.command(ACTIVATE, ds);
        // 4. Fusilier at 1400 only with nothing else to summon or Set.
        if (fusilier != null && m.summonable().size() == 1 && m.monsterSettable().stream().allMatch(r -> r.code() == FUSILIER)
                && board.me().fieldMonsters().count() < 2 && use("fusilier-alone")) {
            fusilierNoTribute = true;
            return Answers.command(SUMMON, fusilier);
        }
        boolean drainOut = drainOut(board), drainOnField = drainOnField(board);
        // 5. Skill Drain first, Heavy Storm as the backup (Theo, 2026-12-12): with none of its Skill Drains on the field,
        // one is Set once the attacks are done, though the card rules hold every Set while Storm is in hand (rule 20:
        // two Skill Drains sat in hand behind it for the whole duel). Storm then waits (above) until Skill Drain is gone.
        Integer setDrain = index(m.spellSettable(), SKILL_DRAIN);
        if (setDrain != null && !drainOnField && (board.phase() == MAIN2 || !m.canBattle()) && use("set-drain"))
            return Answers.command(SET_SPELL, setDrain);
        // A second Skill Drain stays in hand while one is on the field: one Heavy Storm would take both.
        Predicate<CardRef> banned = r -> r.location() == LOCATION_HAND && r.code() == CAT && drainOut && m.monsterSettable().contains(r)
                || r.location() == LOCATION_HAND && r.code() == SKILL_DRAIN && drainOnField && m.spellSettable().contains(r);
        Predicate<Activatable> noEffect = a -> switch (a.card().code()) {
            case HEAVY_STORM, TRUNADE -> drainOnField;
            case ZERO_GRAVITY, DOUBLE_SUMMON -> true;
            default -> false;
        };
        // Call 6: the 0-DEF beaters stay in Attack Position (the card rules would turn them).
        Predicate<CardRef> toDefense = r -> {
            Card c = board.find(r);
            return c != null && r.location() == LOCATION_MZONE && c.faceUp() && c.inAttack() && c.defense() < LOW_DEF;
        };
        return Narrow.idle(m, board, below, r -> banned.test(r) || m.repositionable().contains(r) && toDefense.test(r), noEffect);
    }

    /** The bot's own Fusilier face-up at half its ATK (summoned without Tributes, no Skill Drain out). */
    boolean halvedFusilier(Board board) {
        return board.me().fieldMonsters().anyMatch(c -> c.code() == FUSILIER && c.faceUp() && c.attack() < attack(FUSILIER));
    }

    /**
     * Whether an opposing face-up monster stands in the way of every one of the bot's monsters: its battle stat (ATK in
     * Attack Position, DEF in Defense) is at least the bot's best ATK.
     */
    boolean blocked(Board board) {
        int best = board.me().fieldMonsters().filter(c -> c.code() != 0).mapToInt(Card::attack).max().orElse(0);
        if (best == 0) return false;
        return board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && (c.inAttack() ? c.attack() : c.defense()) >= best);
    }

    /**
     * Double Summon (call 9): the Normal Summon is used, it's Main Phase 1, and the hand holds a beater (or Fusilier under
     * Skill Drain) that attacks this turn: their field is empty, or it beats one of their monsters.
     */
    private boolean doubleSummonWanted(Board board, SelectIdleCmd m) {
        if (!normalSummoned || board.phase() != MAIN1 || !m.canBattle() || board.me().fieldMonsters().count() >= 5) return false;
        boolean drain = drainOut(board);
        return board.me().hand().stream().filter(Card::isMonster).anyMatch(c -> {
            int atk = c.code() == FUSILIER ? (drain ? attack(FUSILIER) : 0) : beater(c.code()) ? attack(c.code()) : 0;
            if (atk == 0) return false;
            List<Card> theirs = board.opponent().fieldMonsters().toList();
            return theirs.isEmpty() || theirs.stream().anyMatch(t -> beats(atk, t));
        });
    }

    private Optional<byte[]> option(SelectOption m) {
        if (!fusilierNoTribute) return Optional.empty();
        fusilierNoTribute = false;
        return ownWay(m, FUSILIER, true);
    }

    /** Call 6: beaters with no DEF to speak of come out in Attack Position; Fusilier too under Skill Drain. */
    private Optional<byte[]> position(SelectPosition m, Board board) {
        boolean attack = beater(m.code()) && defense(m.code()) < LOW_DEF || m.code() == FUSILIER && drainOut(board);
        return attack ? position(m, true) : Optional.empty();
    }

    // ---- battle

    /**
     * Theo: play aggressively. The card rules' attacks first; then any beater that destroys a monster or attacks
     * directly (call 4), whatever its drawback (the position switch, Chainsaw Insect's draw).
     */
    private byte[] battle(SelectBattleCmd m, Board board, Bot below) {
        byte[] theirs = below.answer(m, board);
        int kind = ByteBuffer.wrap(theirs).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xffff;
        if (kind == ATTACK || kind == BATTLE_ACTIVATE) return theirs;
        List<Card> targets = board.opponent().fieldMonsters().toList();
        for (int i = 0; i < m.attackers().size(); i++) {
            Attacker a = m.attackers().get(i);
            Card c = board.find(a.card());
            if (c == null || !use("aggressive:" + c.sequence())) continue;
            if (targets.isEmpty() || a.canAttackDirectly()) return Answers.command(ATTACK, i);
            if (targets.stream().anyMatch(t -> beats(c.attack(), t))) {
                attackTarget = targets.stream().filter(t -> beats(c.attack(), t)).max(Comparator.comparingInt(PlanBase::stat)).orElseThrow().sequence();
                return Answers.command(ATTACK, i);
            }
        }
        return theirs;
    }

    private Integer attackTarget;

    // ---- Zero Gravity (call 5)

    /** One side's monster as Zero Gravity's sums see it: its stats and position, and whether it can attack. */
    record Unit(int attack, int defense, boolean attackPosition, boolean canAttack, boolean faceUp) {}

    /**
     * What one side's attacks win against the other's monsters: direct damage, each monster destroyed as a card, and
     * the damage through Attack Position monsters. The strongest attacker first, each into the best target it beats.
     */
    static int attackSum(List<Unit> attackers, List<Unit> defenders) {
        List<Unit> left = new ArrayList<>(defenders);
        int total = 0;
        for (Unit a : attackers.stream().filter(u -> u.canAttack() && u.attackPosition() && u.faceUp())
                .sorted(Comparator.comparingInt(Unit::attack).reversed()).toList()) {
            if (left.isEmpty()) {
                total += a.attack();
                continue;
            }
            Unit best = null;
            int bestGain = 0;
            for (Unit d : left) {
                int gain;
                if (!d.faceUp()) gain = a.attack() >= FACE_DOWN_ATTACK ? CARD : 0;
                else if (d.attackPosition()) gain = a.attack() > d.attack() ? CARD + a.attack() - d.attack() : 0;
                else gain = a.attack() > d.defense() ? CARD : 0;
                if (gain > bestGain) {
                    best = d;
                    bestGain = gain;
                }
            }
            if (best != null) {
                left.remove(best);
                total += bestGain;
            }
        }
        return total;
    }

    /** Every face-up monster changes position (Zero Gravity); face-down ones stay. */
    static List<Unit> flipped(List<Unit> side) {
        return side.stream().map(u -> u.faceUp() ? new Unit(u.attack(), u.defense(), !u.attackPosition(), u.canAttack(), true) : u).toList();
    }

    /**
     * The bot's monsters for its own attacks: the stuck ones (attacked last turn, locked in Defense Position) can't
     * attack unless Zero Gravity turns them; the others can be turned to Attack Position by hand.
     */
    private List<Unit> mineToAttack(Board board, boolean afterZeroGravity) {
        List<Unit> out = new ArrayList<>();
        for (Card c : board.me().fieldMonsters().toList()) {
            boolean isStuck = stuck.contains(c.sequence()) && c.faceUp() && !c.inAttack();
            boolean attackPos = c.faceUp() && (isStuck ? afterZeroGravity : c.attack() > 0);
            out.add(new Unit(c.attack(), c.defense(), attackPos, true, c.faceUp()));
        }
        return out;
    }

    private static List<Unit> units(List<Card> cards, Predicate<Card> canAttack) {
        return cards.stream().map(c -> new Unit(c.attack(), c.defense(), c.inAttack(), canAttack.test(c), c.faceUp() && c.known())).toList();
    }

    /** Has the bot a beater stuck in Defense Position that Zero Gravity frees? */
    private boolean stuckBeater(Board board) {
        return board.me().fieldMonsters().anyMatch(c -> stuck.contains(c.sequence()) && c.faceUp() && !c.inAttack() && beater(c.code()));
    }

    /**
     * Zero Gravity on the bot's turn (call 5): it frees a stuck beater, and the bot's attacks then win more than they
     * would without it (their Attack Position monsters go to Defense and theirs in Defense to Attack).
     */
    boolean zeroGravityTrick(Board board) {
        if (!stuckBeater(board)) return false;
        List<Unit> theirs = units(board.opponent().fieldMonsters().toList(), c -> true);
        int without = attackSum(mineToAttack(board, false), theirs);
        int with = attackSum(mineToAttack(board, true), flipped(theirs));
        return with > without;
    }

    /**
     * Zero Gravity as a stopper on their attack (call 5): their Attack Position monsters still to attack (this one
     * included) go to Defense; their Defense ones come to Attack and may attack the bot's monsters, now in Defense.
     * Only when it stops more than it lets through, by {@link #STOP_MARGIN}.
     */
    boolean zeroGravityStops(Board board) {
        Message.Attack at = null;
        for (Message e : board.recent().reversed()) if (e instanceof Message.Attack a) { at = a; break; }
        if (at == null || at.attacker().controller() == board.seat()) return false;
        int attacker = at.attacker().sequence();
        List<Unit> theirs = units(board.opponent().fieldMonsters().toList(), c -> c.sequence() == attacker || !attacked(c));
        List<Unit> mine = units(board.me().fieldMonsters().toList(), c -> true);
        int before = attackSum(theirs, mine);
        int after = attackSum(flipped(theirs), flipped(mine));
        return before - after >= STOP_MARGIN;
    }

    /** Zero Gravity at their End Phase (call 5): it sets up the bot's next turn the same way as the trick. */
    boolean zeroGravitySetsUp(Board board) {
        if (board.myTurn() || board.phase() != END || !attackingNowStuck(board)) return false;
        List<Unit> theirs = units(board.opponent().fieldMonsters().toList(), c -> true);
        int without = attackSum(nextTurnMine(board, false), theirs);
        int with = attackSum(nextTurnMine(board, true), flipped(theirs));
        return with > without;
    }

    /** On their turn, the bot's monsters that attacked on its last turn stay stuck through its next one. */
    private boolean attackingNowStuck(Board board) {
        return board.me().fieldMonsters().anyMatch(c -> attackingNow.contains(c.sequence()) && c.faceUp() && !c.inAttack() && beater(c.code()));
    }

    private List<Unit> nextTurnMine(Board board, boolean afterZeroGravity) {
        List<Unit> out = new ArrayList<>();
        for (Card c : board.me().fieldMonsters().toList()) {
            boolean isStuck = attackingNow.contains(c.sequence()) && c.faceUp() && !c.inAttack();
            boolean attackPos = c.faceUp() && (isStuck ? afterZeroGravity : c.attack() > 0);
            out.add(new Unit(c.attack(), c.defense(), attackPos, true, c.faceUp()));
        }
        return out;
    }

    // ---- responses

    private byte[] chain(SelectChain m, Board board, Bot below) {
        Integer zg = chainIndex(m.chains(), ZERO_GRAVITY);
        if (zg != null && !board.myTurn()) {
            // The core announces only the Battle Phase's start, never its steps: the board says BATTLE_START all through
            // the attacks (YGO-162: a check for BATTLE_STEP never passed, and three direct attacks went through).
            boolean stop = board.phase() >= BATTLE_START && board.phase() < Board.MAIN2 && zeroGravityStops(board);
            if ((stop || zeroGravitySetsUp(board)) && use("zero-gravity")) return Answers.index(zg);
        }
        return Narrow.chain(m, board, below, a -> a.card().code() == ZERO_GRAVITY);
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board, Bot below) {
        List<CardRef> options = m.cards();
        if (attackTarget != null && options.stream().allMatch(r -> r.controller() != board.seat() && r.location() == LOCATION_MZONE)) {
            int t = attackTarget;
            attackTarget = null;
            int i = indexOf(options, 1 - board.seat(), LOCATION_MZONE, t);
            if (i >= 0) return pick(i);
        }
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        return switch (top) {
            case CAT -> first(options, List.of(SKILL_DRAIN));
            case GOLD -> {
                boolean haveDrain = drainOnField(board) || board.me().hand().stream().anyMatch(c -> c.code() == SKILL_DRAIN);
                if (!haveDrain) {
                    Optional<byte[]> a = first(options, List.of(SKILL_DRAIN));
                    if (a.isPresent()) yield a;
                }
                // Call 8: the card rules pick, without Storm and Trunade while the bot's Skill Drain is out.
                boolean drain = drainOnField(board);
                yield Optional.of(Narrow.card(m, board, below, r -> drain && (r.code() == HEAVY_STORM || r.code() == TRUNADE)
                        || haveDrain && r.code() == SKILL_DRAIN));
            }
            default -> Optional.empty();
        };
    }
}
