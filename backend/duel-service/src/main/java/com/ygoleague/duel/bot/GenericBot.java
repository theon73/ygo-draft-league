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
 * Bot level 1: rules of thumb that work for any deck, judging cards by what's on the board (ATK, DEF, position),
 * never by their text. The fallback under smarter bots ({@link LayeredBot}), not meant to be fun on its own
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
    /** Main and Battle Phase decisions in a turn before the bot moves on regardless. */
    private static final int ACTIONS_PER_TURN = 60;
    /** A face-down monster's ATK or DEF is unknown: attack it only this strong. */
    private static final int FACE_DOWN_ATTACK = 1500;
    /** What a card whose stats don't apply (a Spell, a Trap, a hidden card) is worth. */
    private static final int CARD_VALUE = 1000;

    private final Random rng;
    private final Cards cards;

    private int turn = -1, actions;
    private final Map<String, Integer> uses = new HashMap<>();
    private final Set<Integer> skippedAttackers = new HashSet<>();
    /** Set after choosing an attacker: the attack's target selection follows. */
    private Integer attacker, plannedTarget;

    public GenericBot(long seed, Cards cards) {
        this.rng = new Random(seed);
        this.cards = cards;
    }

    @Override
    public byte[] answer(Prompt p, Board board) {
        if (board.turn() != turn) {
            turn = board.turn();
            actions = 0;
            uses.clear();
            skippedAttackers.clear();
        }
        if (!(p instanceof SelectCard)) attacker = null;
        return switch (p) {
            case SelectIdleCmd m -> idle(m, board);
            case SelectBattleCmd m -> battle(m, board);
            case SelectChain m -> chain(m, board);
            case SelectEffectYesNo m -> Answers.yesNo(true);
            case SelectYesNo m -> Answers.yesNo(true);
            case SelectOption m -> Answers.index(0);
            case SelectCard m -> attacker != null ? attackTarget(m, board) : selectCard(m, board);
            case SelectUnselectCard m -> unselect(m, board);
            case SelectTribute m -> tribute(m, board);
            case SelectSum m -> sum(m, board);
            case SelectCounter m -> counter(m);
            case SelectPlace m -> place(m);
            case SelectPosition m -> position(m, board);
            case SortCards m -> Answers.defaultOrder();
            case AnnounceRace m -> Answers.race(mostShown(board, m.count(), m.available(), true));
            case AnnounceAttribute m -> Answers.attribute((int) mostShown(board, m.count(), Integer.toUnsignedLong(m.available()), false));
            case AnnounceCard m -> announceCard(m, board);
            case AnnounceNumber m -> Answers.index(rng.nextInt(m.options().size()));
            case RockPaperScissors m -> Answers.index(1 + rng.nextInt(3));
        };
    }

    // ---- main phase

    private static final int SUMMON = 0, SPECIAL_SUMMON = 1, REPOSITION = 2, SET_MONSTER = 3, SET_SPELL = 4, ACTIVATE = 5,
            TO_BATTLE = 6, END_TURN = 7;

    private byte[] idle(SelectIdleCmd m, Board board) {
        boolean tired = ++actions > ACTIONS_PER_TURN;
        int threat = threat(board);

        if (!tired) {
            for (int i = 0; i < m.activatable().size(); i++) {
                Activatable a = m.activatable().get(i);
                if (use("activate:" + a.card().code() + ":" + a.description())) return Answers.command(ACTIVATE, i);
            }
            for (int i = 0; i < m.specialSummonable().size(); i++) {
                if (use("special:" + m.specialSummonable().get(i).code())) return Answers.command(SPECIAL_SUMMON, i);
            }

            int best = bestSummon(m.summonable(), board);
            int bestAttack = best < 0 ? -1 : data(m.summonable().get(best).code()).attack();
            if (best >= 0 && (bestAttack >= threat || opponentHasNoMonsters(board)))
                return Answers.command(SUMMON, best);
            int set = bestSet(m.monsterSettable());
            if (set >= 0) return Answers.command(SET_MONSTER, set);
            if (best >= 0) return Answers.command(SUMMON, best);

            for (int i = 0; i < m.repositionable().size(); i++) {
                Card c = board.find(m.repositionable().get(i));
                if (c == null) continue;
                boolean toAttack = !c.inAttack() && board.phase() == MAIN1 && m.canBattle() && c.attack() > threat;
                boolean toDefense = c.inAttack() && c.faceUp() && c.attack() < threat;
                if ((toAttack || toDefense) && use("position:" + c.sequence())) return Answers.command(REPOSITION, i);
            }
        }

        boolean willBattle = !tired && board.phase() == MAIN1 && m.canBattle()
                && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
        if (willBattle) return Answers.command(TO_BATTLE, 0);

        if (!tired) {
            for (int i = 0; i < m.spellSettable().size(); i++) {
                CardData d = data(m.spellSettable().get(i).code());
                if ((d.type() & TYPE_TRAP) != 0 || (d.type() & TYPE_QUICKPLAY) != 0) return Answers.command(SET_SPELL, i);
            }
        }
        if (m.canEnd()) return Answers.command(END_TURN, 0);
        return Answers.command(TO_BATTLE, 0);
    }

    /** The summonable monster with the highest ATK worth its tributes, or -1. */
    private int bestSummon(List<CardRef> summonable, Board board) {
        int best = -1, bestAttack = -1;
        List<Integer> mine = board.me().fieldMonsters().map(this::value).sorted().toList();
        for (int i = 0; i < summonable.size(); i++) {
            CardData d = data(summonable.get(i).code());
            int tributes = d.level() >= 7 ? 2 : d.level() >= 5 ? 1 : 0;
            if (tributes > mine.size()) continue;
            int cost = mine.subList(0, tributes).stream().mapToInt(Integer::intValue).sum();
            if (tributes > 0 && d.attack() <= cost) continue;
            if (d.attack() > bestAttack) {
                best = i;
                bestAttack = d.attack();
            }
        }
        return best;
    }

    /** The settable monster with the highest DEF that needs no tribute, or -1. */
    private int bestSet(List<CardRef> settable) {
        int best = -1, bestDefense = -1;
        for (int i = 0; i < settable.size(); i++) {
            CardData d = data(settable.get(i).code());
            if (d.level() >= 5) continue;
            if (d.defense() > bestDefense) {
                best = i;
                bestDefense = d.defense();
            }
        }
        return best;
    }

    // ---- battle

    private static final int BATTLE_ACTIVATE = 0, ATTACK = 1, TO_MAIN2 = 2, BATTLE_END = 3;

    private byte[] battle(SelectBattleCmd m, Board board) {
        boolean tired = ++actions > ACTIONS_PER_TURN;
        List<Card> targets = board.opponent().fieldMonsters().toList();
        int bestIndex = -1, bestScore = Integer.MIN_VALUE;
        Integer bestTarget = null;
        for (int i = 0; i < m.attackers().size() && !tired; i++) {
            Attacker a = m.attackers().get(i);
            Card c = board.find(a.card());
            if (c == null || skippedAttackers.contains(c.sequence())) continue;
            if (targets.isEmpty() || a.canAttackDirectly()) {
                int score = 1_000_000 + c.attack();   // direct attacks first, strongest first
                if (score > bestScore) {
                    bestIndex = i;
                    bestScore = score;
                    bestTarget = null;
                }
                continue;
            }
            Card target = bestTarget(c.attack(), targets);
            if (target != null) {
                int score = 1000 * value(target) + c.attack();   // the most valuable target, by the strongest attacker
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
        return Answers.command(BATTLE_END, 0);
    }

    /** The most valuable of {@code targets} an attacker with {@code attack} ATK destroys and survives, or null. */
    private Card bestTarget(int attack, List<Card> targets) {
        int strongest = targets.stream().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        Card best = null;
        for (Card t : targets) {
            boolean good;
            if (!t.known()) good = attack >= FACE_DOWN_ATTACK;
            else if (t.inAttack()) good = attack > t.attack() || (attack == t.attack() && t.attack() == strongest && attack > 0);
            else good = attack > t.defense();
            if (good && (best == null || value(t) > value(best))) best = t;
        }
        return best;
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
        Card best = mine == null ? null : bestTarget(mine.attack(),
                targets.stream().filter(c -> c != null && c.controller() != board.seat()).toList());
        if (best != null) return Answers.cards(List.of(targets.indexOf(best)));
        skippedAttackers.add(who);
        if (m.cancelable()) return Answers.none();
        return selectCard(m, board);
    }

    // ---- responses

    private byte[] chain(SelectChain m, Board board) {
        if (m.chains().isEmpty()) return Answers.none();
        if (m.forced()) return Answers.index(0);
        boolean responding = respondingToOpponent(board);
        for (int i = 0; i < m.chains().size(); i++) {
            Activatable a = m.chains().get(i);
            boolean spellOrTrap = (data(a.card().code()).type() & (TYPE_SPELL | TYPE_TRAP)) != 0;
            if (spellOrTrap && !responding) continue;
            if (use("chain:" + a.card().code() + ":" + a.description())) return Answers.index(i);
        }
        return Answers.none();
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
        List<Integer> order = byPreference(m.select(), board);
        boolean canStop = m.finishable() || m.cancelable();
        if (order.isEmpty()) return Answers.none();
        int best = order.getFirst();
        boolean wanted = picked < Math.max(m.min(), 1) || preference(m.select().get(best), board) > 0;
        if (canStop && (!wanted || picked >= m.max())) return Answers.none();
        return Answers.pickOne(best);
    }

    private byte[] tribute(SelectTribute m, Board board) {
        int n = m.cards().size();
        int[] release = m.cards().stream().mapToInt(TributeCard::releaseParam).toArray();
        int[] value = m.cards().stream().mapToInt(t -> value(t.card(), board)).toArray();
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
        order.sort(Comparator.comparingInt(i -> value(refs.get(i), board)));
        List<Integer> chosen = Sums.find(m, order);
        if (chosen == null) throw new IllegalStateException("no legal sum for target=" + m.target());
        return Answers.cards(chosen);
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

    /** Indices of {@code refs}, the most wanted first (stable: ties keep the prompt's order). */
    private List<Integer> byPreference(List<CardRef> refs, Board board) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt((Integer i) -> preference(refs.get(i), board)).reversed());
        return order;
    }

    /**
     * How much the bot wants to pick a card: the opponent's cards and its own in the deck, Graveyard, banished or
     * Extra Deck are worth taking (targets, searches, revivals); its own in hand or on the field are a cost.
     */
    private int preference(CardRef ref, Board board) {
        int v = value(ref, board);
        if (ref.controller() != board.seat()) return v;
        return switch (ref.location()) {
            case LOCATION_HAND, LOCATION_MZONE, LOCATION_SZONE -> -v;
            default -> v;
        };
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

    private byte[] position(SelectPosition m, Board board) {
        int allowed = m.positions();
        CardData d = data(m.code());
        boolean attack = d.attack() >= threat(board) || opponentHasNoMonsters(board);
        int[] preference = attack
                ? new int[]{POS_FACEUP_ATTACK, POS_FACEUP_DEFENSE, POS_FACEDOWN_DEFENSE, POS_FACEDOWN_ATTACK}
                : new int[]{POS_FACEDOWN_DEFENSE, POS_FACEUP_DEFENSE, POS_FACEUP_ATTACK, POS_FACEDOWN_ATTACK};
        for (int p : preference) if ((allowed & p) != 0) return Answers.index(p);
        return Answers.index(Integer.lowestOneBit(allowed));
    }

    /** {@code count} bits of {@code available}: the Types (or Attributes) the opponent has shown most, then the lowest. */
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

    private byte[] announceCard(AnnounceCard m, Board board) {
        List<Integer> ok = cards.declarable(m.opcodes());
        if (ok.isEmpty()) throw new IllegalStateException("no declarable card");
        Set<Integer> declarable = new HashSet<>(ok);
        Map<Integer, Integer> shown = new HashMap<>();
        shownCards(board).forEach(c -> shown.merge(c.code(), 1, Integer::sum));
        return shown.entrySet().stream().filter(e -> declarable.contains(e.getKey()))
                .max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> Answers.index(e.getKey()))
                .orElseGet(() -> Answers.index(ok.get(rng.nextInt(ok.size()))));
    }

    /** The opponent's cards the bot has seen: face-up on the field, in the Graveyard, banished face-up. */
    private static java.util.stream.Stream<Card> shownCards(Board board) {
        Side o = board.opponent();
        return java.util.stream.Stream.of(o.fieldMonsters(), o.fieldSpells(), o.graveyard().stream(), o.banished().stream())
                .flatMap(s -> s).filter(c -> c.known() && c.code() != 0);
    }

    // ---- values

    /** The opponent's strongest face-up monster's ATK: what a monster must beat to be safe in Attack Position. */
    private static int threat(Board board) {
        return board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
    }

    private static boolean opponentHasNoMonsters(Board board) {
        return board.opponent().fieldMonsters().findAny().isEmpty();
    }

    /** What a card is worth: a monster its better stat, anything else (or hidden) a flat value. */
    private int value(Card c) {
        if (!c.known() || !c.isMonster()) return CARD_VALUE;
        return Math.max(c.attack(), c.defense());
    }

    private int value(CardRef ref, Board board) {
        Card c = board.find(ref);
        if (c != null) return value(c);
        if (ref.code() == 0) return CARD_VALUE;
        CardData d = data(ref.code());
        return (d.type() & TYPE_MONSTER) != 0 ? Math.max(d.attack(), d.defense()) : CARD_VALUE;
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
