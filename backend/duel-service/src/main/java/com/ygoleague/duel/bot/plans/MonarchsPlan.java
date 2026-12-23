package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Narrow;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectTribute;
import com.ygoleague.duel.engine.Message.TributeCard;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.LOCATION_HAND;
import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;
import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * Theo's Monarch plan (YGO-163; docs/deck-plans/monarchs.md): Tribute Summon a Monarch every turn off cheap fodder.
 * Gravekeeper's Spy is Set (unless its attack is lethal) and floats into another Spy; Instant Fusion is only a Tribute
 * for this turn's summon; Soul Exchange Tributes the opponent's best monster instead of the bot's own. Where it speaks,
 * it wins over the card rules; the rest is theirs (which Monarch, the Monarchs' targets, Brain Control, Cold Wave).
 */
final class MonarchsPlan extends PlanBase {

    static final String ID = "monarchs";

    static final int SPY = 24317029, SOUL_EXCHANGE = 68005187, INSTANT_FUSION = 1845204, BUGROTH = 40173854,
            FROG = 12538374, ZABORG = 51945556, KURAZ = 57666212, RAIZA = 73125233, THESTALOS = 26205777,
            MOBIUS = 4929256, GRANMARG = 60229110, SANGAN = 26202165, FOOLISH_BURIAL = 81439173, JINZO = 77585513,
            HORUS_LV6 = 11224103;
    static final Set<Integer> MONARCHS = Set.of(ZABORG, KURAZ, RAIZA, THESTALOS, MOBIUS, GRANMARG);
    /** Spy's copies in the Deck list: the ones it can float into are those the bot hasn't seen elsewhere. */
    static final int SPIES = 3;
    /** Call 4: Instant Fusion's 1000 LP only while the bot keeps more than this. */
    static final int INSTANT_FUSION_LP = 2000;
    /** A face-down monster of theirs, for the Soul Exchange target: about a card. */
    static final int FACE_DOWN = 1000;

    /** The monster the plan Tribute Summons next (after Soul Exchange or Instant Fusion made its Tribute), or 0. */
    private int pendingSummon;
    /** Soul Exchange's target, their zone, once activated. */
    private Integer soulTarget;

    MonarchsPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        pendingSummon = 0;
        soulTarget = null;
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectCard m -> selectCard(m, board);
            case SelectTribute m -> tribute(m, board);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        // 1. The summon Soul Exchange or Instant Fusion was played for.
        if (pendingSummon != 0 && !normalSummoned) {
            Integer i = index(m.summonable(), pendingSummon);
            if (i != null && use("pending-summon")) return Answers.command(SUMMON, i);
        }
        // 2. Foolish Burial sends Treeborn Frog (call 6).
        Integer burial = activation(m, FOOLISH_BURIAL);
        if (burial != null && frogInDeck(board) && use("foolish")) return Answers.command(ACTIVATE, burial);
        int tributeMonster = main && !normalSummoned ? tributeMonsterInHand(m, board) : 0;
        // 3. A Set Gravekeeper's Spy Flip Summoned before a Tribute Summon: it floats into another Spy, and one of the two
        //    is the Tribute (call 2).
        if (tributeMonster != 0 && board.phase() == MAIN1 && spiesInDeck(board) > 0) {
            for (int i = 0; i < m.repositionable().size(); i++) {
                CardRef r = m.repositionable().get(i);
                Card c = board.find(r);
                if (r.code() == SPY && c != null && !c.faceUp() && use("flip-spy:" + r.sequence()))
                    return Answers.command(REPOSITION, i);
            }
        }
        // 4. Soul Exchange: their best monster is the Tribute (Theo: the bot never played it).
        Integer soul = activation(m, SOUL_EXCHANGE);
        if (soul != null && tributeMonster != 0) {
            Card target = soulExchangeTarget(board);
            int monster = target == null ? 0 : monsterAfterSoulExchange(m, board, target);
            if (monster != 0 && soulExchangeNow(board) && use("soul-exchange")) {
                soulTarget = target.sequence();
                pendingSummon = monster;
                return Answers.command(ACTIVATE, soul);
            }
        }
        // 5. Instant Fusion only as a Tribute for this turn's summon (Theo), when the field has no fodder of its own.
        //    The monster as after Soul Exchange (YGO-237): never Zaborg or Raiza with nothing of theirs to hit, whose
        //    forced effect would take the bot's own (the summon follows unasked, so the card rules can't refuse it).
        Integer fusion = activation(m, INSTANT_FUSION);
        int offFusion = fusion != null && tributeMonster != 0 ? monsterAfterSoulExchange(m, board, null) : 0;
        if (offFusion != 0 && noFodder(board) && board.me().fieldMonsters().count() < 5
                && board.myLp() > INSTANT_FUSION_LP && board.me().extra().stream().anyMatch(c -> c.code() == BUGROTH)
                && use("instant-fusion")) {
            pendingSummon = offFusion;
            return Answers.command(ACTIVATE, fusion);
        }
        // The rest is the card rules', without what the plan keeps for itself.
        Predicate<Activatable> noEffect = a -> switch (a.card().code()) {
            case SOUL_EXCHANGE, INSTANT_FUSION, FOOLISH_BURIAL -> true;
            default -> false;
        };
        byte[] answer = Narrow.idle(m, board, below, r -> false, noEffect);
        // 6. Gravekeeper's Spy is Set, never summoned face-up, unless its attack is lethal (Theo).
        int v = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt(), kind = v & 0xffff, index = v >>> 16;
        if (kind == SUMMON && index < m.summonable().size() && m.summonable().get(index).code() == SPY && !spyLethal(board)) {
            Integer set = index(m.monsterSettable(), SPY);
            if (set != null) return Answers.command(SET_MONSTER, set);
        }
        return answer;
    }

    /**
     * The Tribute monster in hand to summon this turn (one Tribute: the Monarchs, Jinzo, Horus LV6), the strongest
     * summonable one, or 0.
     */
    private int tributeMonsterInHand(SelectIdleCmd m, Board board) {
        return board.me().hand().stream().map(Card::code)
                .filter(c -> monster(c) && level(c) >= 5 && level(c) <= 6)
                .max(Comparator.comparingInt(this::attack)).orElse(0);
    }

    /** Whether the bot's field has no monster the plan would Tribute before keeping it (call 4: Instant Fusion). */
    private boolean noFodder(Board board) {
        return board.me().fieldMonsters().noneMatch(c -> tributeRank(c.ref(), c, board) < 10 + 1500);
    }

    private boolean frogInDeck(Board board) {
        return seen(board).noneMatch(c -> c.code() == FROG);
    }

    /** Gravekeeper's Spies still in the Deck: the list's three less the ones the bot can see. */
    private long spiesInDeck(Board board) {
        return SPIES - seen(board).filter(c -> c.code() == SPY).count();
    }

    /** The bot's cards outside the Deck: hand, field, Graveyard, banished. */
    private static Stream<Card> seen(Board board) {
        return Stream.of(board.me().hand().stream(), board.me().fieldMonsters(), board.me().fieldSpells(),
                board.me().graveyard().stream(), board.me().banished().stream()).flatMap(s -> s);
    }

    /** Whether Spy summoned face-up and attacking would be lethal: their field empty, the bot's attacks reach their LP. */
    private boolean spyLethal(Board board) {
        if (board.phase() != MAIN1 || board.turn() <= 1 || board.opponent().fieldMonsters().findAny().isPresent()) return false;
        int attacks = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).mapToInt(Card::attack).sum();
        return attacks + attack(SPY) >= board.opponentLp();
    }

    // ---- Soul Exchange (calls 1-3)

    /** Their most valuable monster: the highest stat face-up, a face-down one counted as a card. */
    private static Card soulExchangeTarget(Board board) {
        return board.opponent().fieldMonsters()
                .max(Comparator.comparingInt(c -> c.faceUp() ? Math.max(c.attack(), c.defense()) : FACE_DOWN)).orElse(null);
    }

    /**
     * Call 3: the Tribute monster to summon off their {@code target} (null: off a Tribute of the bot's own, Instant
     * Fusion's): one whose summon effect still has something of
     * theirs to hit (Zaborg a monster, Raiza a card, Mobius a Spell or Trap, Thestalos a card in hand), else one with no
     * forced effect that could hit the bot's own (Jinzo, Horus, Kuraz, Mobius, Thestalos); never Zaborg or Raiza with
     * nothing of theirs left. The strongest first. 0: none.
     */
    private int monsterAfterSoulExchange(SelectIdleCmd m, Board board, Card target) {
        long theirMonsters = board.opponent().fieldMonsters().filter(c -> c != target).count();
        long theirSpells = board.opponent().fieldSpells().count();
        int best = 0, bestRank = Integer.MIN_VALUE;
        for (Card c : board.me().hand()) {
            int code = c.code();
            if (!monster(code) || level(code) < 5 || level(code) > 6) continue;
            boolean hits = switch (code) {
                case ZABORG -> theirMonsters > 0;
                case RAIZA -> theirMonsters + theirSpells > 0;
                case MOBIUS -> theirSpells > 0;
                case THESTALOS -> board.opponent().handCount() > 0;
                case GRANMARG -> board.opponent().fieldSpells().anyMatch(s -> !s.faceUp());
                default -> false;
            };
            boolean safe = code != ZABORG && code != RAIZA;
            if (!hits && !safe) continue;
            int rank = (hits ? 10_000 : 0) + attack(code);
            if (rank > bestRank) {
                best = code;
                bestRank = rank;
            }
        }
        return best;
    }

    /**
     * Call 1: Soul Exchange skips the Battle Phase, so in Main Phase 1 only when the bot has no attack worth making (no
     * face-up Attack Position monster that beats one of theirs or attacks directly), or on the first turn; any time in
     * Main Phase 2, its Battle Phase over.
     */
    private boolean soulExchangeNow(Board board) {
        if (board.phase() == MAIN2 || board.turn() <= 1) return true;
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        return board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                .noneMatch(c -> theirs.isEmpty() || theirs.stream().anyMatch(t -> beats(c.attack(), t)));
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        return switch (top) {
            case SOUL_EXCHANGE -> {
                if (soulTarget == null) yield Optional.empty();
                int i = indexOf(m.cards(), 1 - board.seat(), LOCATION_MZONE, soulTarget);
                yield i < 0 ? Optional.empty() : pick(i);
            }
            case FOOLISH_BURIAL -> first(m.cards(), List.of(FROG));
            default -> Optional.empty();
        };
    }

    /**
     * The Tributes (call 5), cheapest first: the opponent's monster (Soul Exchange), Amphibious Bugroth (Instant Fusion:
     * destroyed at the End Phase anyway), Treeborn Frog (it comes back), a Gravekeeper's Spy that has floated (face-up in
     * Attack Position, then in Defense), Sangan (its search), a Set flip monster, then the rest by ATK (the battle
     * floaters lose their float), Tribute monsters last.
     */
    private Optional<byte[]> tribute(SelectTribute m, Board board) {
        if (!board.chain().isEmpty()) return Optional.empty();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < m.cards().size(); i++) order.add(i);
        List<TributeCard> cards = m.cards();
        order.sort(Comparator.comparingInt(i -> tributeRank(cards.get(i).card(), board.find(cards.get(i).card()), board)));
        List<Integer> chosen = new ArrayList<>();
        int released = 0;
        for (int i : order) {
            if (released >= m.min()) break;
            chosen.add(i);
            released += cards.get(i).releaseParam();
        }
        if (released < m.min() || chosen.size() > m.max()) return Optional.empty();
        return Optional.of(Answers.cards(chosen));
    }

    int tributeRank(CardRef r, Card c, Board board) {
        if (r.controller() != board.seat()) return 0;
        boolean faceUp = c != null && c.faceUp();
        return switch (r.code()) {
            case BUGROTH -> 1;
            case FROG -> 2;
            case SPY -> faceUp ? (c.inAttack() ? 3 : 5) : 7;
            case SANGAN -> 4;
            default -> {
                if (monster(r.code()) && level(r.code()) >= 5) yield 100_000 + attack(r.code());
                if (!faceUp) yield 6;
                yield 10 + attack(r.code());
            }
        };
    }
}
