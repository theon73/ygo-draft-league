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
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectTribute;
import com.ygoleague.duel.engine.Message.SelectUnselectCard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.END;
import static com.ygoleague.duel.engine.Board.LOCATION_HAND;
import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;
import static com.ygoleague.duel.engine.Board.LOCATION_SZONE;
import static com.ygoleague.duel.engine.Board.MAIN1;

/**
 * Theo's Fiends plan (YGO-158; docs/deck-plans/fiends.md): out-trade the opponent with bigger DARK Fiends, Snipe Hunter
 * clearing the way. Fires of Doomsday and Great Maju Garzett's line are the card rules' (YGO-157); the plan picks
 * Garzett's Tribute (never Snipe Hunter if anything else will do) and the Level 6s' (the Tokens first), holds Vanity's
 * Fiend while the bot's own Special Summons matter, runs Snipe Hunter itself (its targets and discards), and picks what
 * Sangan, Mystic Tomato and Crush Card Virus take.
 */
final class FiendsPlan extends PlanBase {

    static final String ID = "fiends";

    static final int ARCHFIEND_SOLDIER = 49881766, OPTICLOPS = 14531242, ZURE = 7459013, RENGE = 60606759,
            NECROFEAR = 31829185, SKULL = 61370518, VANITY = 47084486, GARZETT = 47942531, ORC = 73698349, SNIPE = 84290642,
            TOMATO = 83011277, SANGAN = 26202165, PRODIGY = 50304345, NEWDORIA = 4335645, REBORN = 83764718,
            FIRES = 46173679, TORRENTIAL = 53582587, CCV = 57728570, HATE_BUSTER = 93895605, ROPE = 93382620;
    static final Set<Integer> TOKENS = Set.of(46173680, 46173681);
    static final Set<Integer> LEVEL_SIXES = Set.of(SKULL, VANITY);
    /** The bot's Special Summon cards: Vanity's Fiend would stop them (call 4). */
    static final Set<Integer> SPECIAL_SUMMONERS = Set.of(FIRES, PRODIGY, REBORN, ROPE, TOMATO, NECROFEAR);
    static final int GARZETT_MIN = 1400;
    /** Crush Card Virus is worth it when it destroys a monster of theirs with this much ATK (call 7). */
    static final int VIRUS_ATK = 1500;

    /** Garzett's Tribute, by zone, once the plan summons him. */
    private Integer garzettTribute;
    /** Snipe Hunter's target, once the plan activates it. */
    private CardRef snipeTarget;
    private int snipes;

    FiendsPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        garzettTribute = null;
        snipeTarget = null;
        snipes = 0;
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectChain m -> Optional.of(chain(m, board, below));
            case SelectCard m -> selectCard(m.cards(), m.min(), board);
            case SelectUnselectCard m -> virusUnselect(m, board);
            case SelectTribute m -> tribute(m, board);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        List<Integer> hand = hand(board);
        // 1. Snipe Hunter on what's worth a discard, again while a target and a spare card are left (calls 5 and 6).
        Integer snipe = snipeEffect(m);
        if (snipe != null) {
            Card target = snipeTarget(board);
            if (target != null && discardFor(board, snipes == 0) != null && snipes < 4) {
                snipes++;
                snipeTarget = target.ref();
                return Answers.command(ACTIVATE, snipe);
            }
        }
        // 2. Crush Card Virus, Set earlier, when it destroys something now.
        Integer virus = activation(m, CCV);
        if (virus != null && virusNow(board) && use("virus")) return Answers.command(ACTIVATE, virus);
        // 3. Great Maju Garzett with a 1400+ Tribute, before a plain Level 4 (call 2).
        Integer garzett = index(m.summonable(), GARZETT);
        if (garzett != null) {
            Card t = garzettTribute(board);
            if (t != null && use("garzett")) {
                garzettTribute = t.sequence();
                return Answers.command(SUMMON, garzett);
            }
        }
        // 4. Infernal Prodigy only as a Level 6's Tribute this turn (call 9); then the Level 6 on a Token or Prodigy.
        Integer prodigy = index(m.specialSummonable(), PRODIGY);
        if (prodigy != null && !normalSummoned && levelSixInHand(board, hand) != 0 && use("prodigy"))
            return Answers.command(SPECIAL_SUMMON, prodigy);
        boolean freeFodder = board.me().fieldMonsters().anyMatch(c -> TOKENS.contains(c.code()) || c.code() == PRODIGY);
        int six = levelSixInHand(board, hand);
        if (six != 0 && (freeFodder || six == VANITY && opponentSpecialSummoned)) {
            Integer i = index(m.summonable(), six);
            if (i != null && use("level-six")) return Answers.command(SUMMON, i);
        }
        boolean vanityOk = vanityAllowed(board, hand);
        Predicate<CardRef> banned = r -> r.location() == LOCATION_HAND
                && (r.code() == GARZETT || r.code() == PRODIGY || r.code() == VANITY && !vanityOk);
        Predicate<Activatable> noEffect = a -> a.card().code() == SNIPE && a.card().location() == LOCATION_MZONE || a.card().code() == CCV;
        return Narrow.idle(m, board, below, banned, noEffect);
    }

    private static Integer snipeEffect(SelectIdleCmd m) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == SNIPE && c.location() == LOCATION_MZONE) return i;
        }
        return null;
    }

    /** The Level 6 to summon (Vanity's Fiend when they Special Summon and it's allowed, else Skull Archfiend), or 0. */
    private int levelSixInHand(Board board, List<Integer> hand) {
        boolean vanity = hand.contains(VANITY) && vanityAllowed(board, hand);
        if (vanity && opponentSpecialSummoned) return VANITY;
        if (hand.contains(SKULL)) return SKULL;
        return vanity ? VANITY : 0;
    }

    /**
     * Vanity's Fiend (call 4): never while Mystic Tomato (face-up) or Dark Necrofear (in hand) is the bot's plan; else
     * when they Special Summon, or when the bot holds no Special Summon card of its own.
     */
    boolean vanityAllowed(Board board, List<Integer> hand) {
        boolean tomato = board.me().fieldMonsters().anyMatch(c -> c.code() == TOMATO && c.faceUp());
        if (tomato || hand.contains(NECROFEAR)) return false;
        if (opponentSpecialSummoned) return true;
        boolean holds = hand.stream().anyMatch(SPECIAL_SUMMONERS::contains)
                || board.me().fieldSpells().anyMatch(c -> SPECIAL_SUMMONERS.contains(c.code()));
        return !holds;
    }

    // ---- Great Maju Garzett and the Level 6s (calls 2 and 3)

    /**
     * Garzett's Tribute: the highest original ATK of {@value #GARZETT_MIN} or more, never Snipe Hunter while anything
     * else will do; Snipe Hunter (3000) only when Garzett is then lethal or beats their strongest monster.
     */
    Card garzettTribute(Board board) {
        List<Card> mine = board.me().fieldMonsters().filter(c -> !TOKENS.contains(c.code()) && attack(c.code()) >= GARZETT_MIN).toList();
        Card best = mine.stream().filter(c -> c.code() != SNIPE).max(Comparator.comparingInt(c -> attack(c.code()))).orElse(null);
        if (best != null) return best;
        Card snipe = mine.stream().filter(c -> c.code() == SNIPE).findFirst().orElse(null);
        if (snipe == null) return null;
        int garzett = 2 * attack(SNIPE);
        boolean empty = board.opponent().fieldMonsters().findAny().isEmpty();
        int others = board.me().fieldMonsters().filter(c -> c != snipe && c.faceUp() && c.inAttack()).mapToInt(Card::attack).sum();
        boolean lethal = empty && garzett + others >= board.opponentLp();
        int theirBest = theirBest(board);
        boolean beatsBest = theirBest > 0 && garzett > theirBest;
        return lethal || beatsBest ? snipe : null;
    }

    /**
     * The Tributes: Garzett's as planned; a Level 6's a Token first, then Infernal Prodigy, then the weakest (a 1400+
     * monster last while Garzett is in hand: it's his).
     */
    private Optional<byte[]> tribute(SelectTribute m, Board board) {
        Integer top = myChainTop(board);
        if (top != null && top == CCV) return virusCost(m.cards().stream().map(t -> t.card()).toList(), m.min());
        if (summoning == GARZETT && garzettTribute != null) {
            int i = indexOf(m.cards().stream().map(t -> t.card()).toList(), board.seat(), LOCATION_MZONE, garzettTribute);
            garzettTribute = null;
            if (i >= 0 && m.min() <= 1) return pick(i);
        }
        if (!LEVEL_SIXES.contains(summoning) || m.min() > 1) return Optional.empty();
        boolean garzettInHand = hand(board).contains(GARZETT);
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < m.cards().size(); i++) {
            CardRef r = m.cards().get(i).card();
            if (r.controller() != board.seat() || r.location() != LOCATION_MZONE) continue;
            int rank;
            if (TOKENS.contains(r.code())) rank = 0;
            else if (r.code() == PRODIGY) rank = 1;
            else rank = 10 + attack(r.code()) + (garzettInHand && attack(r.code()) >= GARZETT_MIN ? 10_000 : 0);
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best < 0 ? Optional.empty() : pick(best);
    }

    // ---- Snipe Hunter (calls 5 and 6)

    /**
     * What's worth a discard: a monster of theirs the bot can't beat in battle (the strongest first), a face-up
     * Continuous or Field card of theirs, or a Set card of theirs before the bot attacks (Main Phase 1).
     */
    Card snipeTarget(Board board) {
        Card monster = board.opponent().fieldMonsters().filter(t -> !beatable(t, board))
                .max(Comparator.comparingInt(PlanBase::stat)).orElse(null);
        if (monster != null) return monster;
        Card lasting = board.opponent().fieldSpells().filter(c -> c.faceUp() && (c.type() & (TYPE_CONTINUOUS | TYPE_FIELD)) != 0)
                .findFirst().orElse(null);
        if (lasting != null) return lasting;
        if (board.phase() == MAIN1 && board.turn() > 1)
            return board.opponent().fieldSpells().filter(c -> !c.faceUp() && c.location() == LOCATION_SZONE).findFirst().orElse(null);
        return null;
    }

    /**
     * Snipe Hunter's discard, best first (call 6): a Fiend the bot can't use soon (a Level 5+ with no Tribute on the
     * field), a dead card (Fires of Doomsday with Vanity's Fiend out; Rope of Life), a duplicate; then the rest,
     * cheapest first, only for the turn's first Snipe. Never Dark Necrofear, the removal Traps, or Garzett with a 1400+
     * Tribute on the field. Null: nothing may go.
     */
    Integer discardFor(Board board, boolean first) {
        List<Card> hand = board.me().hand();
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < hand.size(); i++) {
            int rank = discardRank(hand.get(i).code(), board);
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        if (best < 0 || bestRank >= NEVER || !first && bestRank >= 3) return null;
        return hand.get(best).code();
    }

    static final int NEVER = 1_000_000;

    int discardRank(int code, Board board) {
        List<Integer> hand = hand(board);
        boolean garzettFodder = board.me().fieldMonsters().anyMatch(c -> !TOKENS.contains(c.code()) && attack(c.code()) >= GARZETT_MIN);
        if (code == NECROFEAR || code == TORRENTIAL || code == CCV || code == GARZETT && garzettFodder) return NEVER;
        boolean vanityOut = Stream.concat(board.me().fieldMonsters(), board.opponent().fieldMonsters())
                .anyMatch(c -> c.faceUp() && c.code() == VANITY);
        boolean noTribute = board.me().fieldMonsters().noneMatch(c -> c.code() != SNIPE);
        if (monster(code) && fiend(code) && level(code) >= 5 && noTribute) return 0;
        if (code == ROPE || code == FIRES && vanityOut) return 1;
        if (count(hand, code) >= 2) return 2;
        return 3 + (monster(code) ? attack(code) : 1500);
    }

    // ---- Crush Card Virus (call 7)

    /** Crush Card Virus: a Tribute for it, and a monster of theirs it destroys now ({@value #VIRUS_ATK}+), or their End Phase. */
    boolean virusNow(Board board) {
        boolean tribute = board.me().fieldMonsters().anyMatch(c -> c.faceUp() && dark(c.code()) && c.attack() <= 1000 || TOKENS.contains(c.code()));
        if (!tribute) return false;
        boolean target = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.attack() >= VIRUS_ATK);
        return target || !board.myTurn() && board.phase() == END;
    }

    /** Its Tribute: a Doomsday Token, then Sangan (its search triggers), Infernal Prodigy, Renge. */
    private static Optional<byte[]> virusCost(List<CardRef> options, int min) {
        List<Integer> order = new ArrayList<>();
        for (int code : List.of(46173680, 46173681, SANGAN, PRODIGY, RENGE))
            for (int i = 0; i < options.size(); i++) if (options.get(i).code() == code && !order.contains(i)) order.add(i);
        if (order.isEmpty()) return Optional.empty();
        return Optional.of(Answers.cards(order.subList(0, Math.max(1, Math.min(min, order.size())))));
    }

    private Optional<byte[]> virusUnselect(SelectUnselectCard m, Board board) {
        Integer top = myChainTop(board);
        if (top == null || top != CCV) return Optional.empty();
        if (!m.unselect().isEmpty() && (m.finishable() || m.cancelable())) return Optional.of(Answers.none());
        for (int code : List.of(46173680, 46173681, SANGAN, PRODIGY, RENGE)) {
            Integer i = index(m.select(), code);
            if (i != null) return Optional.of(Answers.pickOne(i));
        }
        return Optional.empty();
    }

    // ---- responses

    /**
     * Crush Card Virus by call 7. Fires of Doomsday is the card rules', except when Hate Buster answers the attack
     * (call 1: Fires blocks only when no Trap of the bot's does).
     */
    private byte[] chain(SelectChain m, Board board, Bot below) {
        Integer virus = chainIndex(m.chains(), CCV);
        if (virus != null && virusNow(board) && use("virus")) return Answers.index(virus);
        boolean hateBuster = chainIndex(m.chains(), HATE_BUSTER) != null;
        return Narrow.chain(m, board, below, a -> a.card().code() == CCV || a.card().code() == FIRES && hateBuster);
    }

    // ---- picks

    private Optional<byte[]> selectCard(List<CardRef> options, int min, Board board) {
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        return switch (top) {
            case SNIPE -> {
                boolean fromHand = options.stream().allMatch(r -> r.controller() == board.seat() && r.location() == LOCATION_HAND);
                if (fromHand) {
                    Integer code = discardFor(board, true);
                    yield code == null ? Optional.empty() : first(options, List.of(code));
                }
                if (snipeTarget == null) yield Optional.empty();
                int i = indexOf(options, snipeTarget.controller(), snipeTarget.location(), snipeTarget.sequence());
                snipeTarget = null;
                yield i < 0 ? Optional.empty() : pick(i);
            }
            case SANGAN -> first(options, List.of(SNIPE, TOMATO, NEWDORIA));
            case TOMATO -> first(options, moreAttacksComing(board) ? List.of(NEWDORIA, SNIPE) : List.of(SNIPE, NEWDORIA));
            case CCV -> options.stream().allMatch(r -> r.controller() == board.seat() && r.location() == LOCATION_MZONE)
                    ? virusCost(options, min) : Optional.empty();
            default -> Optional.empty();
        };
    }

    /** Their turn, with face-up Attack Position monsters that haven't attacked yet: Mystic Tomato's pick blocks (Newdoria). */
    private boolean moreAttacksComing(Board board) {
        return !board.myTurn() && board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && !attacked(c));
    }
}
