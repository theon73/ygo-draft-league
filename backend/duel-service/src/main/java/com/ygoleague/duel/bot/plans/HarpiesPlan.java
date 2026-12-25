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
import com.ygoleague.duel.engine.Message.SelectEffectYesNo;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectTribute;
import com.ygoleague.duel.engine.Message.SelectUnselectCard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Theo's Harpies plan (YGO-196; docs/deck-plans/harpies.md): Creature Swap on Flying Kamakiri #1, then attacking it
 * to float a Hunter Owl; Icarus Attack, the deck's best card, on two of the opponent's cards at the first chance on
 * their turn; Harpies' Hunting Ground after the Harpie's summon unless the opponent has a Spell or Trap for its
 * trigger. The rest is the card rules'.
 */
final class HarpiesPlan extends PlanBase {

    static final String ID = "harpies";

    static final int HARPIE_QUEEN = 75064463, HUNTING_GROUND = 75782277, CYBER_HARPIE = 80316585, HARPIE_LADY_1 = 91932350,
            SISTERS = 12206212, KAMAKIRI = 84834865, HUNTER_OWL = 51962254, BARRIER_STATUE = 73356503,
            CREATURE_SWAP = 31036355, ICARUS = 53567095;
    /** The monsters Hunting Ground's trigger answers: the "Harpie Lady"s (Harpie Queen and Cyber Harpie Lady are named so) and the Sisters. */
    static final Set<Integer> HARPIES = Set.of(HARPIE_QUEEN, CYBER_HARPIE, HARPIE_LADY_1, SISTERS);
    /** What Flying Kamakiri #1 floats into, best first (Theo: a Hunter Owl, sometimes Barrier Statue or Harpie Lady 1). */
    static final List<Integer> FLOAT = List.of(HUNTER_OWL, BARRIER_STATUE, HARPIE_LADY_1, KAMAKIRI);
    static final long RACE_WINGED_BEAST = 0x200;

    /** The opponent's Monster Zone holding the bot's Flying Kamakiri after Creature Swap, or null. */
    Integer givenKamakiri;
    /** Creature Swap was activated for the Kamakiri line: give the Kamakiri. */
    private boolean swapping;
    /** Icarus Attack was activated by the plan: its Tribute and targets are the plan's. */
    private boolean icarus;
    private Integer attackTarget;

    HarpiesPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        swapping = false;
        icarus = false;
        attackTarget = null;
    }

    @Override
    void watchBoard(Board board) {
        for (Message m : board.recent()) {
            if (!(m instanceof Message.Move mv)) continue;
            CardRef from = mv.from(), to = mv.to();
            if (from.code() == KAMAKIRI && from.controller() == board.seat() && from.location() == LOCATION_MZONE
                    && to.controller() != board.seat() && to.location() == LOCATION_MZONE) givenKamakiri = to.sequence();
            else if (givenKamakiri != null && from.controller() != board.seat() && from.location() == LOCATION_MZONE
                    && from.sequence() == givenKamakiri) givenKamakiri = null;
        }
        if (givenKamakiri != null && kamakiriThere(board) == null) givenKamakiri = null;
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectChain m -> Optional.of(chain(m, board, below));
            case SelectBattleCmd m -> battle(m, board, below);
            case SelectEffectYesNo m when m.card().code() == KAMAKIRI -> Optional.of(Answers.yesNo(true));
            case SelectCard m -> selectCard(m, board);
            case SelectTribute m -> icarus ? icarusCost(m.cards().stream().map(Message.TributeCard::card).toList(), m.min(), board)
                    : Optional.empty();
            case SelectUnselectCard m -> icarusUnselect(m, board);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        // 1. Icarus Attack on the bot's turn only when a monster of theirs stops its attacks (call 2).
        Integer ic = activation(m, ICARUS);
        if (ic != null && board.phase() == MAIN1 && blocked(board) && icarusTargets(board).size() >= 2 && hasTribute(board)
                && use("icarus")) {
            icarus = true;
            return Answers.command(ACTIVATE, ic);
        }
        // 2. Creature Swap for the Kamakiri line (Theo): the Kamakiri goes over, then dies in battle and floats.
        Integer swap = activation(m, CREATURE_SWAP);
        if (swap != null && kamakiriLine(board) && use("swap")) {
            swapping = true;
            return Answers.command(ACTIVATE, swap);
        }
        // 3. A beater first when the Kamakiri line needs one and Creature Swap waits in hand (call 3).
        if (swap != null && kamakiriReady(board) && !normalSummoned && attackerFor(board) == null) {
            Integer beater = beaterToSummon(m, board);
            if (beater != null && use("beater")) return Answers.command(SUMMON, beater);
        }
        // 4. Hunting Ground before a Harpie only when its trigger has a Spell or Trap of theirs to hit (Theo).
        Integer ground = huntingGroundActivation(m);
        boolean harpieToCome = !normalSummoned && m.summonable().stream().anyMatch(r -> HARPIES.contains(r.code()));
        boolean theirBackrow = board.opponent().fieldSpells().findAny().isPresent();
        if (ground != null && harpieToCome && theirBackrow && !faceUpSpell(board, HUNTING_GROUND) && use("ground"))
            return Answers.command(ACTIVATE, ground);
        // 5. YGO-256: with Hunting Ground face-up and a Spell or Trap of theirs, the Harpie is summoned, never Set: its
        // trigger takes that card (Lance's duel: Harpie Lady 1 Set against a Bottomless Trap Hole and Crystal Tree).
        if (!normalSummoned && theirBackrow && faceUpSpell(board, HUNTING_GROUND)) {
            Integer harpie = harpieToSummon(m);
            if (harpie != null && use("harpie")) return Answers.command(SUMMON, harpie);
        }
        boolean holdGround = harpieToCome && !theirBackrow;
        Predicate<Activatable> noEffect = a -> a.card().code() == ICARUS
                || a.card().code() == HUNTING_GROUND && a.card().location() != LOCATION_SZONE && holdGround
                || a.card().code() == CREATURE_SWAP && kamakiriReady(board);   // kept for the line (call 3)
        return Narrow.idle(m, board, below, r -> false, noEffect);
    }

    /** The Harpie to Normal Summon without a Tribute for Hunting Ground's trigger: the strongest, or null. */
    private Integer harpieToSummon(SelectIdleCmd m) {
        Integer best = null;
        int bestAtk = -1;
        for (int i = 0; i < m.summonable().size(); i++) {
            int code = m.summonable().get(i).code();
            if (!HARPIES.contains(code) || level(code) > 4) continue;
            if (attack(code) > bestAtk) {
                best = i;
                bestAtk = attack(code);
            }
        }
        return best;
    }

    private static Integer huntingGroundActivation(SelectIdleCmd m) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == HUNTING_GROUND && c.location() == LOCATION_HAND) return i;
        }
        return null;
    }

    // ---- Creature Swap and Flying Kamakiri #1

    /** The bot's face-up Flying Kamakiri #1 that could go over, and a battle to follow (Main Phase 1, not turn 1). */
    private boolean kamakiriReady(Board board) {
        return board.phase() == MAIN1 && board.turn() > 1 && kamakiri(board) != null
                && board.opponent().fieldMonsters().findAny().isPresent();
    }

    /** Ready, and something of the bot's will then destroy the Kamakiri in battle. */
    boolean kamakiriLine(Board board) {
        return kamakiriReady(board) && attackerFor(board) != null;
    }

    private Card kamakiri(Board board) {
        return board.me().fieldMonsters().filter(c -> c.code() == KAMAKIRI && c.faceUp() && !borrowed.contains(c.sequence()))
                .findFirst().orElse(null);
    }

    /** A face-up Attack Position monster of the bot's, other than the Kamakiri, that destroys it in battle. */
    private Card attackerFor(Board board) {
        Card k = kamakiri(board);
        if (k == null) return null;
        return board.me().fieldMonsters().filter(c -> c != k && c.faceUp() && c.inAttack() && c.attack() > stat(k))
                .min(Comparator.comparingInt(Card::attack)).orElse(null);
    }

    /** A monster in hand to Normal Summon that would destroy the Kamakiri: the weakest that does. */
    private Integer beaterToSummon(SelectIdleCmd m, Board board) {
        Card k = kamakiri(board);
        int best = -1, bestAtk = Integer.MAX_VALUE;
        for (int i = 0; i < m.summonable().size(); i++) {
            int code = m.summonable().get(i).code();
            if (level(code) > 4) continue;
            int atk = attack(code) + (faceUpSpell(board, HUNTING_GROUND) && wingedBeast(code) ? 200 : 0);
            if (atk > stat(k) && atk < bestAtk) {
                best = i;
                bestAtk = atk;
            }
        }
        return best < 0 ? null : best;
    }

    /** The bot's Kamakiri on the opponent's field, or null. */
    private Card kamakiriThere(Board board) {
        if (givenKamakiri == null) return null;
        return board.opponent().fieldMonsters().filter(c -> c.sequence() == givenKamakiri && c.code() == KAMAKIRI)
                .findFirst().orElse(null);
    }

    // ---- battle

    /** Attacks the Kamakiri the bot gave away with its weakest monster that destroys it (Theo); the rest is the rules'. */
    private Optional<byte[]> battle(SelectBattleCmd m, Board board, Bot below) {
        Card k = kamakiriThere(board);
        if (k == null) return Optional.empty();
        int best = -1, bestAtk = Integer.MAX_VALUE;
        for (int i = 0; i < m.attackers().size(); i++) {
            Attacker a = m.attackers().get(i);
            Card c = board.find(a.card());
            if (c == null || c.attack() <= stat(k) || c.attack() >= bestAtk) continue;
            best = i;
            bestAtk = c.attack();
        }
        if (best < 0) return Optional.empty();
        attackTarget = k.sequence();
        return Optional.of(Answers.command(ATTACK, best));
    }

    // ---- Icarus Attack (call 2)

    /** The opponent's cards Icarus Attack would destroy, best first; cards already on the chain don't count. */
    List<Card> icarusTargets(Board board) {
        Set<Integer> chained = new java.util.HashSet<>();
        for (Board.Link l : board.chain()) chained.add(l.code());
        List<Card> out = new ArrayList<>();
        board.opponent().fieldMonsters().filter(c -> !beatable(c, board) && c.faceUp())
                .sorted(Comparator.comparingInt(PlanBase::stat).reversed()).forEach(out::add);
        board.opponent().fieldSpells().filter(c -> !c.faceUp()).forEach(out::add);
        board.opponent().fieldSpells().filter(c -> c.faceUp() && !chained.contains(c.code())
                && (c.type() & (TYPE_CONTINUOUS | TYPE_FIELD | TYPE_EQUIP)) != 0).forEach(out::add);
        board.opponent().fieldMonsters().filter(c -> !out.contains(c))
                .sorted(Comparator.comparingInt(PlanBase::stat).reversed()).forEach(out::add);
        out.removeIf(c -> givenKamakiri != null && c.location() == LOCATION_MZONE && c.sequence() == givenKamakiri);
        return out;
    }

    /** A Winged Beast of the bot's to Tribute, face-down ones included (the bot knows its own Set monsters). */
    private boolean hasTribute(Board board) {
        return board.me().fieldMonsters().anyMatch(c -> c.known() && wingedBeast(c.code()));
    }

    /** One of their monsters none of the bot's face-up Attack Position monsters destroys in battle. */
    private boolean blocked(Board board) {
        return board.opponent().fieldMonsters().anyMatch(t -> !beatable(t, board));
    }

    /** On the opponent's turn: at the first chance with two cards of theirs to hit (Theo: it prevents their plays). */
    boolean icarusNow(Board board) {
        return !board.myTurn() && board.phase() != DAMAGE && board.phase() != DAMAGE_CALCULATION
                && icarusTargets(board).size() >= 2 && hasTribute(board);
    }

    private byte[] chain(SelectChain m, Board board, Bot below) {
        Integer i = chainIndex(m.chains(), ICARUS);
        if (i != null && icarusNow(board) && use("icarus")) {
            icarus = true;
            return Answers.index(i);
        }
        return Narrow.chain(m, board, below, a -> a.card().code() == ICARUS);
    }

    /** Icarus Attack's Tribute: a monster taken from the opponent first, then the weakest Winged Beast. */
    private Optional<byte[]> icarusCost(List<CardRef> options, int min, Board board) {
        if (min > 1) return Optional.empty();
        int i = costIndex(options, board);
        return i < 0 ? Optional.empty() : pick(i);
    }

    private int costIndex(List<CardRef> options, Board board) {
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            if (r.controller() != board.seat() || r.location() != LOCATION_MZONE) continue;
            Card c = board.find(r);
            int rank = (borrowed.contains(r.sequence()) ? 0 : 10_000) + (c == null ? 0 : c.attack());
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best;
    }

    private Optional<byte[]> icarusUnselect(SelectUnselectCard m, Board board) {
        if (!icarus) return Optional.empty();
        boolean cost = m.select().stream().allMatch(r -> r.controller() == board.seat() && r.location() == LOCATION_MZONE);
        if (!cost) return Optional.empty();
        if (!m.unselect().isEmpty() && (m.finishable() || m.cancelable())) return Optional.of(Answers.none());
        int i = costIndex(m.select(), board);
        return i < 0 ? Optional.empty() : Optional.of(Answers.pickOne(i));
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        List<CardRef> options = m.cards();
        if (attackTarget != null && options.stream().allMatch(r -> r.controller() != board.seat() && r.location() == LOCATION_MZONE)) {
            int target = attackTarget;
            attackTarget = null;
            for (int i = 0; i < options.size(); i++) if (options.get(i).sequence() == target) return pick(i);
        }
        if (swapping && options.stream().allMatch(r -> r.controller() == board.seat() && r.location() == LOCATION_MZONE)) {
            swapping = false;
            Card k = kamakiri(board);
            if (k != null) {
                int i = indexOf(options, board.seat(), LOCATION_MZONE, k.sequence());
                if (i >= 0) return pick(i);
            }
        }
        if (icarus) {
            boolean ownMonsters = options.stream().allMatch(r -> r.controller() == board.seat() && r.location() == LOCATION_MZONE);
            if (ownMonsters) return icarusCost(options, m.min(), board);
            if (m.min() == 2) {
                icarus = false;
                List<Integer> chosen = new ArrayList<>();
                for (Card t : icarusTargets(board)) {
                    int i = indexOf(options, t.controller(), t.location(), t.sequence());
                    if (i >= 0 && !chosen.contains(i)) chosen.add(i);
                    if (chosen.size() == 2) return Optional.of(Answers.cards(chosen));
                }
                return Optional.empty();
            }
        }
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        if (top == KAMAKIRI && options.stream().allMatch(r -> r.location() == LOCATION_DECK)) return first(options, FLOAT);
        if (top == HUNTING_GROUND && m.min() == 1) return groundTarget(options, board);
        return Optional.empty();
    }

    /**
     * Hunting Ground's trigger (it must destroy a Spell or Trap): the opponent's, a Set card first; else the bot's own
     * least needed: a Set card other than Icarus Attack, then a spare Hunting Ground, Icarus Attack last.
     */
    private Optional<byte[]> groundTarget(List<CardRef> options, Board board) {
        int best = -1, bestRank = Integer.MAX_VALUE;
        long grounds = board.me().fieldSpells().filter(c -> c.code() == HUNTING_GROUND).count();
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            Card c = board.find(r);
            boolean faceDown = c != null && !c.faceUp();
            int rank;
            if (r.controller() != board.seat()) rank = faceDown ? 0 : 1;
            else if (r.code() == ICARUS) rank = 40;
            else if (r.code() == HUNTING_GROUND) rank = grounds > 1 ? 20 : 30;
            else rank = 10;
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best < 0 ? Optional.empty() : pick(best);
    }

    boolean wingedBeast(int code) {
        var d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && (d.race() & RACE_WINGED_BEAST) != 0;
    }
}
