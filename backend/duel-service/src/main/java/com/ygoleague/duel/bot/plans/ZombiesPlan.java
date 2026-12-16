package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Narrow;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Theo's Zombies plan (YGO-197; docs/deck-plans/zombies.md): Pyramid Turtle brings out Ryu Kokki first; Zombie Master
 * sends the Level 5+ Zombies stuck in hand to the Graveyard for Book of Life and Il Blud, and revives Pyramid Turtle or
 * Spirit Reaper; Goblin Zombie fetches Zombie Master; Spirit Reaper is always Set; under Patrician of Darkness the
 * opponent's attacks go to the monsters that don't mind them. The rest is the card rules'.
 */
final class ZombiesPlan extends PlanBase {

    static final String ID = "zombies";

    static final int ZOMBIE_MASTER = 17259470, PATRICIAN = 19153634, BOOK_OF_LIFE = 2204140, SPIRIT_REAPER = 23205979,
            VAMPIRE_LORD = 53839837, RYU_KOKKI = 57281778, GOBLIN_ZOMBIE = 63665875, IL_BLUD = 70595331,
            REGENERATING_MUMMY = 70821187, PYRAMID_TURTLE = 77044671;
    static final long RACE_ZOMBIE = 0x10;

    /** What Pyramid Turtle brings out, best first (Theo: Ryu Kokki by default, then the other beaters). */
    static final List<Integer> TURTLE = List.of(RYU_KOKKI, VAMPIRE_LORD, IL_BLUD, PATRICIAN, ZOMBIE_MASTER,
            REGENERATING_MUMMY, PYRAMID_TURTLE, GOBLIN_ZOMBIE, SPIRIT_REAPER);
    /** What Book of Life revives, best first. */
    static final List<Integer> BOOK = List.of(RYU_KOKKI, VAMPIRE_LORD, PATRICIAN, ZOMBIE_MASTER, REGENERATING_MUMMY,
            PYRAMID_TURTLE, IL_BLUD, GOBLIN_ZOMBIE, SPIRIT_REAPER);
    /** The Level 5+ Zombies Zombie Master sends from the hand first: they come back with Book of Life or Il Blud. */
    static final List<Integer> DEAD_IN_HAND = List.of(RYU_KOKKI, VAMPIRE_LORD, PATRICIAN);
    /** The monsters that don't mind being attacked (Spirit Reaper survives battle; Pyramid Turtle floats). */
    static final Set<Integer> TAKES_ATTACKS = Set.of(SPIRIT_REAPER, PYRAMID_TURTLE);

    ZombiesPlan(Cards cards) {
        super(cards);
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectCard m -> selectCard(m, board);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        // Zombie Master: a Level 4 or lower Zombie worth reviving and a monster in hand to send.
        Integer master = activation(m, ZOMBIE_MASTER);
        if (master != null && m.activatable().get(master).card().location() == LOCATION_MZONE
                && reviveTarget(board) != null && discard(board) != null && use("master"))
            return Answers.command(ACTIVATE, master);
        byte[] a = Narrow.idle(m, board, below, r -> false, x -> false);
        return setReaper(m, a);
    }

    /** Spirit Reaper is always Set (Theo): a Normal Summon of it becomes a Set. */
    static byte[] setReaper(SelectIdleCmd m, byte[] answer) {
        int v = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt(), kind = v & 0xffff, index = v >>> 16;
        if (kind != SUMMON || index >= m.summonable().size() || m.summonable().get(index).code() != SPIRIT_REAPER) return answer;
        Integer set = index(m.monsterSettable(), SPIRIT_REAPER);
        return set == null ? answer : Answers.command(SET_MONSTER, set);
    }

    // ---- Zombie Master

    /**
     * What Zombie Master brings back, from either Graveyard: Pyramid Turtle (more beaters to come), Spirit Reaper while
     * Patrician of Darkness is out (Theo: good stall with him), then the strongest Level 4 or lower Zombie.
     */
    CardRef reviveTarget(Board board) {
        List<Card> grave = java.util.stream.Stream.concat(board.me().graveyard().stream(), board.opponent().graveyard().stream())
                .filter(c -> level(c.code()) <= 4 && zombie(c.code())).toList();
        Card best = null;
        int bestRank = Integer.MAX_VALUE;
        boolean patrician = patricianOut(board);
        for (Card c : grave) {
            int rank = c.code() == PYRAMID_TURTLE ? 0 : c.code() == SPIRIT_REAPER && patrician ? 1
                    : c.code() == SPIRIT_REAPER ? 5000 : 3000 - attack(c.code());
            if (rank < bestRank) {
                best = c;
                bestRank = rank;
            }
        }
        return best == null ? null : best.ref();
    }

    /**
     * Zombie Master's cost, best first: a Level 5+ Zombie (Ryu Kokki, Vampire Lord, Patrician: Book of Life and Il Blud
     * bring them back), then the cheapest Level 4 or lower monster (Theo: expendable, they're recycled). Null: no monster
     * in hand.
     */
    Integer discard(Board board) {
        Integer best = null;
        int bestRank = Integer.MAX_VALUE;
        for (Card c : board.me().hand()) {
            int code = c.code();
            if (!monster(code)) continue;
            int dead = DEAD_IN_HAND.indexOf(code);
            int rank = dead >= 0 ? dead : code == IL_BLUD ? 10_000 : 100 + attack(code);
            if (rank < bestRank) {
                best = code;
                bestRank = rank;
            }
        }
        return best;
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        List<CardRef> options = m.cards();
        if (patricianPick(m, board)) return attackedBy(options, board);
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        return switch (top) {
            case PYRAMID_TURTLE -> first(options, TURTLE);
            case GOBLIN_ZOMBIE -> first(options, goblinOrder(board));
            case ZOMBIE_MASTER -> {
                if (allIn(options, board.seat(), LOCATION_HAND)) {
                    Integer code = discard(board);
                    yield code == null ? Optional.empty() : first(options, List.of(code));
                }
                CardRef t = reviveTarget(board);
                if (t == null) yield Optional.empty();
                int i = indexOf(options, t.controller(), t.location(), t.sequence());
                yield i < 0 ? Optional.empty() : pick(i);
            }
            case BOOK_OF_LIFE -> allIn(options, board.seat(), LOCATION_GRAVE) ? first(options, BOOK) : Optional.empty();
            default -> Optional.empty();
        };
    }

    /** Goblin Zombie's search (Theo: it fetches things like Zombie Master): Zombie Master unless held, then Spirit Reaper. */
    static List<Integer> goblinOrder(Board board) {
        boolean masterHeld = hand(board).contains(ZOMBIE_MASTER);
        return masterHeld ? List.of(SPIRIT_REAPER, ZOMBIE_MASTER, IL_BLUD, GOBLIN_ZOMBIE)
                : List.of(ZOMBIE_MASTER, SPIRIT_REAPER, IL_BLUD, GOBLIN_ZOMBIE);
    }

    // ---- Patrician of Darkness

    /** The bot picks the target of the opponent's attack: their Battle Phase, its own monsters only, Patrician out. */
    private boolean patricianPick(SelectCard m, Board board) {
        return !board.myTurn() && (board.phase() & (BATTLE_START | BATTLE_STEP)) != 0 && patricianOut(board)
                && m.min() == 1 && allIn(m.cards(), board.seat(), LOCATION_MZONE);
    }

    /**
     * The monster the opponent's attack goes to (Theo: Patrician is best with Spirit Reaper or Pyramid Turtle beside
     * him): Spirit Reaper face-up, then Pyramid Turtle, then the Defense Position monster with the highest DEF, then
     * the weakest; Patrician himself last.
     */
    Optional<byte[]> attackedBy(List<CardRef> options, Board board) {
        int best = -1;
        int bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < options.size(); i++) {
            Card c = board.find(options.get(i));
            if (c == null) continue;
            int rank;
            if (c.code() == SPIRIT_REAPER && c.faceUp()) rank = 0;
            else if (c.code() == PYRAMID_TURTLE) rank = 1;
            else if (c.code() == PATRICIAN) rank = 100_000;
            else if (!c.inAttack()) rank = 10_000 - c.defense();
            else rank = 20_000 + c.attack();
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best < 0 ? Optional.empty() : pick(best);
    }

    private static boolean patricianOut(Board board) {
        return board.me().fieldMonsters().anyMatch(c -> c.code() == PATRICIAN && c.faceUp());
    }

    private static boolean allIn(List<CardRef> options, int controller, int location) {
        return !options.isEmpty() && options.stream().allMatch(r -> r.controller() == controller && r.location() == location);
    }

    boolean zombie(int code) {
        var d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && (d.race() & RACE_ZOMBIE) != 0;
    }
}
