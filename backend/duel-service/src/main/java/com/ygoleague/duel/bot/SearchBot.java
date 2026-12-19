package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongFunction;

import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * The search spike (YGO-165, docs/board.yaml "search-bot-spike"): in its own Main Phase, with no chain, the bot tries
 * each action the core offers in a copy of the duel and keeps the one that leaves the best board, by {@link Values}.
 * Every other prompt, and any Main Phase where nothing scores better than its own pick, is the fallback's.
 * <p>
 * <b>The copy</b> is the real duel replayed from its spec and the answers given so far: the engine gives the same duel
 * for the same answers, so counters, once-per-turn effects, equips and the turn are all exact. A spec with cards placed
 * can't do that (it starts at turn 1, without any of them).
 * <p>
 * <b>A try</b> is the option, then a fresh fallback playing the rest of the Main Phase (its Tributes, targets, later
 * summons), so every option is scored at the same point: the start of the Battle Phase (from Main Phase 1) or the end of
 * the turn. Scoring one action alone made Soul Exchange and Foolish Burial look like lost cards.
 * <p>
 * <b>Cheating, mostly not:</b> the copy holds the opponent's real hand and Set cards, so the opponent's side of it is
 * played by {@link PassiveBot} (never chains, never activates), and a try stops before any attack or the next turn could
 * show the bot what it can't see. What can leak: a random effect's outcome (a coin, a die), which the copy rolls as the
 * real duel will, and the bot's own next cards when a try draws them (Pot of Greed) and the fallback then plays them.
 * <p>
 * Outside a {@link BotDuel} (no spec and answers attached) it's just its fallback.
 */
public final class SearchBot implements Bot {

    /** Spike numbers, summed over every SearchBot in the JVM, for {@link Simulation}'s report. */
    public static final AtomicLong SEARCHES = new AtomicLong(), TRIES = new AtomicLong(), NANOS = new AtomicLong(),
            OVERRIDES = new AtomicLong(), MISMATCHES = new AtomicLong();

    /** A try that runs longer than this many answers is cut off (a loop) and scored where it stopped. */
    static final int MAX_TRY_ANSWERS = 400;
    /** How much better than the fallback's pick an option must score to replace it: more than a card. */
    static final int MARGIN = Values.CARD;
    static final int SUMMON = 0, SPECIAL_SUMMON = 1, REPOSITION = 2, SET_MONSTER = 3, SET_SPELL = 4, ACTIVATE = 5,
            TO_BATTLE = 6, TO_END = 7;

    private final Bot fallback;
    private final LongFunction<Bot> fresh;
    private final Cards cards;
    private final Values values;
    private final long seed;

    private DuelEngine engine;
    private DuelSpec spec;
    private List<byte[]> history;
    private java.util.function.Consumer<Divergence> shadow;

    /**
     * A Main Phase where the search would have changed the fallback's pick (YGO-166): the duel up to that prompt (its
     * spec and every answer before it) and both picks, for {@link BranchBench} to play out from there both ways.
     *
     * @param seat   the seat that was asked
     * @param labels the two picks in words ("summon Gravekeeper's Spy"), the fallback's first
     */
    public record Divergence(DuelSpec spec, List<byte[]> history, int seat, int turn, int phase, byte[] own, byte[] search,
                             String ownLabel, String searchLabel, int ownScore, int searchScore, String board,
                             int ownCode, int searchCode) {}

    /**
     * @param fallback the bot it plays as (GenericBot, with a game plan if any): every prompt but the searched ones
     * @param fresh    a new bot like the fallback, from a seed: plays the bot's prompts inside a try
     */
    /** The bot's own Main Deck (YGO-185), handed to the fallback and to each try's fresh bot. */
    private List<Integer> deck;

    @Override
    public void knowDeck(List<Integer> main) {
        deck = main;
        fallback.knowDeck(main);
        if (learned != null) learned.knowDeck(main);
    }

    /** The learned search (YGO-234), judging the tries with the model; null: the spike's {@link Values} score. */
    private final LearnedSearch learned;

    public SearchBot(Bot fallback, LongFunction<Bot> fresh, Cards cards, long seed) {
        this(fallback, fresh, cards, seed, null);
    }

    SearchBot(Bot fallback, LongFunction<Bot> fresh, Cards cards, long seed, LearnedSearch learned) {
        this.fallback = fallback;
        this.fresh = fresh;
        this.cards = cards;
        this.values = new Values(CardTags.shipped());
        this.seed = seed;
        this.learned = learned;
    }

    /** Whether this is the learned search (YGO-234) rather than the spike's. */
    public boolean isLearned() {
        return learned != null;
    }

    /** The learned search's training-data mode ({@link LearnedSearch#collect}); a spike search ignores it. */
    SearchBot collect(int every, java.util.function.Consumer<List<Divergence>> into) {
        if (learned != null) learned.collect(every, into);
        return this;
    }

    /** Hears every learned decision this bot makes, overrides and all (YGO-234: for the replays and the reports). */
    public SearchBot listen(java.util.function.Consumer<LearnedSearch.Decision> listener) {
        if (learned != null) learned.listen(listener);
        return this;
    }

    /**
     * Shadow mode (YGO-166): the bot always plays the fallback's pick, and reports each Main Phase where the search
     * would have picked something else.
     */
    public SearchBot shadow(java.util.function.Consumer<Divergence> listener) {
        this.shadow = listener;
        return this;
    }

    /**
     * The duel it plays in: its spec, the answers sent so far (a live list, appended to as the duel goes on), and the
     * spec's player it plays (the learned search's knowledge of both decklists comes from it).
     */
    public void attach(DuelEngine engine, DuelSpec spec, List<byte[]> history, int player) {
        this.engine = engine;
        this.spec = spec;
        this.history = history;
        if (learned != null) learned.attach(spec, player);
    }

    @Override
    public byte[] answer(Prompt prompt, Board board) {
        byte[] own = fallback.answer(prompt, board);   // always asked, so its own bookkeeping stays as if it played
        if (learned != null) learned.see(board);
        if (engine == null || !(prompt instanceof SelectIdleCmd m) || !searchable(board)) return own;
        List<byte[]> options = options(m);
        if (options.size() < 2) return own;
        if (learned != null) return learned.attached() ? learned.decide(m, board, own, this, history.size(), shadow) : own;

        long start = System.nanoTime();
        SEARCHES.incrementAndGet();
        threats = new java.util.HashMap<>();
        field(board.opponent()).forEach(c -> threats.put(key(c), values.threat(c, board)));
        byte[] best = own;
        Integer ownScore = null, bestScore = null;
        String ownWhy = "", bestWhy = "";
        for (int i = 0; i < options.size(); i++) {
            byte[] option = options.get(i);
            Integer score = tryOption(option, prompt.player(), seed + 31L * history.size() + i);
            if (score == null) continue;
            if (Arrays.equals(option, own)) {
                ownScore = score;
                ownWhy = why;
            }
            if (bestScore == null || score > bestScore) {
                bestScore = score;
                best = option;
                bestWhy = why;
            }
        }
        NANOS.addAndGet(System.nanoTime() - start);
        // The fallback keeps its pick unless something scores a card better: the score can't see what a card in the
        // Graveyard is for (Foolish Burial), and the fallback won't come back to a pick it was talked out of this turn.
        if (ownScore == null || bestScore == null || bestScore <= ownScore + MARGIN) return own;
        OVERRIDES.incrementAndGet();
        if (shadow != null) {
            shadow.accept(new Divergence(spec, List.copyOf(history), prompt.player(), board.turn(), board.phase(), own, best,
                    describe(m, own, board), describe(m, best, board), ownScore, bestScore, sketch(board),
                    code(m, own), code(m, best)));
            return own;
        }
        if (TRACE) System.out.printf("search T%d %s: %s %d -> %s %d%n", board.turn(), board.phase() == MAIN1 ? "M1" : "M2",
                describe(m, own, board), ownScore, describe(m, best, board), bestScore);
        if (TRACE) System.out.printf("  why: %s%n   vs: %s%n", ownWhy, bestWhy);
        return best;
    }

    /** -Dsearch.trace=true prints every override (spike debugging). */
    static final boolean TRACE = Boolean.getBoolean("search.trace");

    /** A Main Phase pick the search would make instead of the fallback's, for the branch-point test (YGO-166). */
    Divergence divergence(SelectIdleCmd m, Board board, byte[] own, byte[] best, int ownScore, int bestScore) {
        return new Divergence(spec, List.copyOf(history), m.player(), board.turn(), board.phase(), own, best,
                describe(m, own, board), describe(m, best, board), ownScore, bestScore, sketch(board), code(m, own), code(m, best));
    }

    /**
     * A copy of the duel at the prompt the bot is answering: replayed from the spec and every answer so far (YGO-165),
     * or null (closed) when the copy isn't at the seat's Main Phase prompt. The caller closes it.
     */
    EngineDuel replay(int seat) {
        EngineDuel copy = engine.start(spec);
        try {
            copy.advance();
            for (byte[] a : history) copy.answer(a);
            Prompt here = copy.prompt().orElse(null);
            if (here instanceof SelectIdleCmd && here.player() == seat) return copy;
        } catch (RuntimeException e) {
            copy.close();
            throw e;
        }
        copy.close();
        return null;
    }

    /** The seed of a try's bots: from the bot's seed, the duel so far and the option, so a duel replays exactly. */
    long trySeed(byte[] option) {
        return seed + 31L * history.size() + Arrays.hashCode(option);
    }

    String describe(SelectIdleCmd m, byte[] answer, Board board) {
        int v = java.nio.ByteBuffer.wrap(answer).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(), t = v & 0xffff;
        String[] kinds = {"summon", "special", "reposition", "set", "set", "activate", "battle", "end"};
        com.ygoleague.duel.engine.Message.CardRef ref = ref(m, answer);
        String name = ref == null ? "" : " " + cards.card(ref.code()).map(d -> d.name()).orElse("?");
        return (t < kinds.length ? kinds[t] : "cmd" + t) + name;
    }

    /** The card a Main Phase answer acts with (0: none, Battle or End Phase). */
    private static int code(SelectIdleCmd m, byte[] answer) {
        com.ygoleague.duel.engine.Message.CardRef ref = ref(m, answer);
        return ref == null ? 0 : ref.code();
    }

    private static com.ygoleague.duel.engine.Message.CardRef ref(SelectIdleCmd m, byte[] answer) {
        int v = java.nio.ByteBuffer.wrap(answer).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(), t = v & 0xffff, i = v >>> 16;
        return switch (t) {
            case SUMMON -> m.summonable().get(i);
            case SPECIAL_SUMMON -> m.specialSummonable().get(i);
            case REPOSITION -> m.repositionable().get(i);
            case SET_MONSTER -> m.monsterSettable().get(i);
            case SET_SPELL -> m.spellSettable().get(i);
            case ACTIVATE -> m.activatable().get(i).card();
            default -> null;
        };
    }

    /** The bot's own Main Phase 1 or 2, no chain going. */
    private static boolean searchable(Board board) {
        return board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2) && board.chain().isEmpty();
    }

    /** Every action the prompt offers, as answers: summons, Sets, activations, repositions, then Battle and End Phase. */
    static List<byte[]> options(SelectIdleCmd m) {
        List<byte[]> out = new ArrayList<>();
        for (int i = 0; i < m.summonable().size(); i++) out.add(Answers.command(SUMMON, i));
        for (int i = 0; i < m.specialSummonable().size(); i++) out.add(Answers.command(SPECIAL_SUMMON, i));
        for (int i = 0; i < m.repositionable().size(); i++) out.add(Answers.command(REPOSITION, i));
        for (int i = 0; i < m.monsterSettable().size(); i++) out.add(Answers.command(SET_MONSTER, i));
        for (int i = 0; i < m.spellSettable().size(); i++) out.add(Answers.command(SET_SPELL, i));
        for (int i = 0; i < m.activatable().size(); i++) out.add(Answers.command(ACTIVATE, i));
        if (m.canBattle()) out.add(Answers.command(TO_BATTLE, 0));
        if (m.canEnd()) out.add(Answers.command(TO_END, 0));
        return out;
    }

    /** The score after {@code option} in a copy of the duel, or null if the copy didn't match or refused it. */
    private Integer tryOption(byte[] option, int seat, long trySeed) {
        TRIES.incrementAndGet();
        try (EngineDuel copy = engine.start(spec)) {
            copy.advance();
            for (byte[] a : history) copy.answer(a);
            Prompt here = copy.prompt().orElse(null);
            if (!(here instanceof SelectIdleCmd) || here.player() != seat) {
                MISMATCHES.incrementAndGet();
                return null;
            }
            int turn = copy.turn();
            List<Message> messages = copy.answer(option);
            if (refused(messages)) return null;
            Bot mine = fresh.apply(trySeed), theirs = new PassiveBot(trySeed, cards);
            if (deck != null) mine.knowDeck(deck);
            Bot forced = new RandomBot(trySeed ^ 0x5DEECE66DL, cards);
            for (int n = 0; n < MAX_TRY_ANSWERS && !copy.finished() && copy.turn() == turn; n++) {
                Prompt p = copy.prompt().orElseThrow();
                // The fallback plays the rest of the Main Phase, so every option is scored at the same point: the
                // Battle Phase (Main Phase 1) or the end of the turn, with whatever the option led to.
                if (p.player() == seat && p instanceof SelectBattleCmd) break;
                Bot bot = refused(messages) ? forced : p.player() == seat ? mine : theirs;
                messages = copy.answer(bot.answer(p, copy.board(p.player())));
            }
            return score(copy, seat);
        } catch (RuntimeException e) {
            return null;   // a copy that misbehaves is just not an option
        }
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Retry;
    }

    /**
     * The board's worth to the bot, in {@link Values}' units (1000 a card, LP one to one): its cards on the field minus
     * the opponent's (theirs with their threat), a card per card in hand, the LP difference; then the battle still to
     * come this turn (from Main Phase 1) and the opponent's reply next turn ({@link #battle}). A duel won or lost
     * outweighs all.
     */
    int score(EngineDuel copy, int seat) {
        if (copy.finished()) {
            Message.Win w = copy.result().orElseThrow();
            return w.draw() ? 0 : w.player() == seat ? Values.LETHAL * 10 : -Values.LETHAL * 10;
        }
        Board b = copy.board(seat);
        int lp = b.myLp() - b.opponentLp();
        int hand = Values.CARD * b.me().handCount();   // not theirs: their next draw would count against ending the turn
        int mine = field(b.me()).mapToInt(values::value).sum();
        int theirs = field(b.opponent()).mapToInt(c -> values.value(c) + threats.getOrDefault(key(c), values.threat(c, b))).sum();
        boolean canAttack = b.myTurn() && b.phase() < MAIN2 && b.turn() > 1;   // Main Phase 1, or the Battle Phase ahead
        int battle = battle(b, canAttack);
        if (TRACE) why = String.format("lp %d hand %d mine %d theirs -%d battle %d | me %s | them %s", lp, hand, mine, theirs,
                battle, monsters(b.me()), monsters(b.opponent()));
        return lp + hand + mine - theirs + battle;
    }

    /**
     * The battles ahead (YGO-165, second pass): what the bot's attacks would gain this turn, if it can still attack,
     * minus what the opponent's surviving monsters would cost it next turn ({@link Values#attacksCost}). Without the
     * reply the score summoned Gravekeeper's Spy face-up to attack, and never valued a Set monster or a card that stops
     * attacks. Attacks don't all land: each of the opponent's Set Spells and Traps is taken to stop one, the strongest
     * attacker's (that monster stays, its attack doesn't happen).
     */
    int battle(Board b, boolean canAttack) {
        return battle(values, b, canAttack);
    }

    /** {@link #battle(Board, boolean)} with {@code values} as the judge (YGO-233: the learned bot's bar to beat). */
    static int battle(Values values, Board b, boolean canAttack) {
        List<Card> theirs = new ArrayList<>(b.opponent().fieldMonsters().toList());
        int gain = 0, direct = 0;
        if (canAttack) {
            List<Card> attackers = new ArrayList<>(b.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList());
            attackers.sort(java.util.Comparator.comparingInt(Card::attack).reversed());
            long setCards = b.opponent().fieldSpells().filter(c -> !c.faceUp()).count();
            for (int i = 0; i < setCards && !attackers.isEmpty(); i++) attackers.removeFirst();
            for (Card a : attackers) {
                if (theirs.isEmpty()) {
                    direct += a.attack();
                    continue;
                }
                Card best = null;
                for (Card t : theirs)
                    if (a.attack() > values.statToBeat(t) && (best == null || values.worth(t, b) > values.worth(best, b))) best = t;
                if (best != null) {
                    gain += values.worth(best, b);
                    if (best.faceUp() && best.inAttack()) direct += a.attack() - best.attack();
                    theirs.remove(best);
                }
            }
            if (direct >= b.opponentLp()) return Values.LETHAL;
        }
        int reply = values.attacksCost(theirs, b.me().fieldMonsters().toList(), b.myLp());
        return gain + direct - reply;
    }

    private String why = "";

    /**
     * The opponent's cards' threat as it stood when the decision began (third pass). Threat is measured against the bot's
     * board: an attack lock (Prickle Fairy) is worth the ATK it stops, so with live threat every summon made their
     * cards worth more, and the search talked the bot out of its Tribute Summons. Frozen, removing a card still gains
     * its threat, but a summon can't inflate it. A card that's new to the field is judged on the board after the try.
     */
    private java.util.Map<String, Integer> threats = java.util.Map.of();

    private static String key(Card c) {
        return c.code() + "@" + c.location() + ":" + c.sequence();
    }

    /** The board in a line, as the bot sees it: LP, hand, both fields (for reading a branch point). */
    String sketch(Board b) {
        java.util.function.Function<Card, String> name = c -> c.known() && c.code() != 0
                ? cards.card(c.code()).map(d -> d.name()).orElse("?") : "?";
        java.util.function.Function<Board.Side, String> spells = side -> side.fieldSpells()
                .map(c -> c.faceUp() ? name.apply(c) : "set " + (c.controller() == b.seat() ? name.apply(c) : "card")).toList().toString();
        return String.format("LP %d/%d | hand %s | mine %s %s | theirs %s %s (hand %d)", b.myLp(), b.opponentLp(),
                b.me().hand().stream().map(name).toList(), monstersSeen(b.me(), b), spells.apply(b.me()),
                monstersSeen(b.opponent(), b), spells.apply(b.opponent()), b.opponent().handCount());
    }

    private String monstersSeen(Board.Side side, Board b) {
        return side.fieldMonsters().map(c -> (c.faceUp() || c.controller() == b.seat()
                ? cards.card(c.code()).map(d -> d.name()).orElse("?") : "set") + " " + c.attack() + "/" + c.defense()
                + (c.faceUp() ? (c.inAttack() ? " atk" : " def") : " facedown")).toList().toString();
    }

    private String monsters(Board.Side side) {
        return side.fieldMonsters().map(c -> (c.faceUp() ? cards.card(c.code()).map(d -> d.name()).orElse("?") : "set")
                + " " + (c.inAttack() ? c.attack() : c.defense())).toList().toString();
    }

    private static java.util.stream.Stream<Card> field(Board.Side side) {
        return java.util.stream.Stream.concat(side.fieldMonsters(), side.fieldSpells());
    }
}
