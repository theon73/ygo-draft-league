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
import com.ygoleague.duel.engine.Message.SelectSum;
import com.ygoleague.duel.engine.Message.SelectUnselectCard;
import com.ygoleague.duel.engine.Message.SumCard;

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

/**
 * Theo's Masked Beast plan (YGO-158; docs/deck-plans/masked-beast.md): land Masked Beast Des Gardius (or The Masked
 * Beast) and make every removal on Gardius cost the opponent a monster. Fix the hand towards a boss, summon Gardius
 * before the ritual, Tribute the spent monsters for it, use Brain Control only for a Tribute or a big LP swing, and
 * trade Newdoria, Mystic Tomato and Gardius into bigger monsters when the trade wins. Where it speaks, it wins over the
 * card rules; the rest is theirs (Mask of the Accursed, Trap Hole, the attacks they find).
 */
final class MaskedBeastPlan extends PlanBase {

    static final String ID = "masked-beast";

    static final int GARDIUS = 48948935, BEAST = 49064413, TIKI = 13676474, MELCHID = 86569121, MANJU = 95492061,
            SANGAN = 26202165, TOMATO = 83011277, NEWDORIA = 4335645, ALLURE = 1475311, REMNANTS = 22610082,
            TRADE_IN = 38120068, GOLD = 75500286, REBORN = 83764718, BRAIN_CONTROL = 87910978, DARK_FACTORY = 90928333,
            ARA = 46052429, CURSE = 94377247, HATE_BUSTER = 93895605, DARK_ILLUSION = 5562461;

    static final Set<Integer> MASKS = Set.of(TIKI, MELCHID);
    static final Set<Integer> BOSSES = Set.of(GARDIUS, BEAST);
    /** Claude's call 5: Gardius attacks into a bigger monster only when the one it would take has this much ATK. */
    static final int STEAL_WORTH = 1900;
    /** Claude's call 3: a boss with a powerful effect, until listed per card: this much ATK. */
    static final int BOSS_ATK = 2500;
    /** Claude's call 4: Brain Control's attack takes them to this or less (or is lethal). */
    static final int LP_SWING = 2000;
    static final int BRAIN_CONTROL_COST = 800;

    /** Gardius's own summon was chosen: its two Tribute prompts follow. */
    private boolean gardiusSummon;
    /** The monster Brain Control takes (their zone). */
    private Integer brainControlTarget;
    /** An attack the plan chose itself (a trade): its target, their zone. */
    private Integer attackTarget;
    /** The Graveyard monster Monster Reborn brings for Gardius's second Tribute. */
    private CardRef rebornTarget;

    MaskedBeastPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        gardiusSummon = false;
        brainControlTarget = null;
        attackTarget = null;
        rebornTarget = null;
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectBattleCmd m -> Optional.of(battle(m, board, below));
            case SelectChain m -> Optional.of(chain(m, board, below));
            case SelectCard m -> selectCard(m, board, below);
            case SelectUnselectCard m -> gardiusTribute(m.select(), m.unselect().size(), m.max(), m.finishable() || m.cancelable(), board);
            case SelectSum m -> curseTributes(m, board);
            default -> Optional.empty();
        };
    }

    // ---- the hand

    /** What the hand (and the field's masks) can make: Theo's bad hand is one that can make neither boss. */
    record Hand(List<Integer> codes, boolean maskOnField) {
        boolean has(int code) {
            return codes.contains(code);
        }

        long count(int code) {
            return codes.stream().filter(c -> c == code).count();
        }

        boolean ritualSpell() {
            return has(ARA) || has(CURSE);
        }

        /** Gardius and a Tiki or Melchid, or a card that gets one (Sangan, Mystic Tomato, Dark Factory). */
        boolean canGardius() {
            return has(GARDIUS) && (maskOnField || has(TIKI) || has(MELCHID) || has(SANGAN) || has(TOMATO) || has(DARK_FACTORY));
        }

        boolean canBeast() {
            return has(BEAST) && (ritualSpell() || has(MANJU));
        }

        boolean bad() {
            return !canGardius() && !canBeast();
        }

        /** Claude's call 2: Manju isn't needed with The Masked Beast and a Ritual Spell, or a Manju, in hand. */
        boolean manjuNeeded() {
            return !(has(BEAST) && ritualSpell()) && !has(MANJU);
        }

        /** Key cards (never discarded or banished while anything else can go): the first Gardius, a makeable Masked Beast. */
        boolean key(int code) {
            return code == GARDIUS || code == BEAST && (ritualSpell() || has(MANJU));
        }
    }

    Hand handOf(Board board) {
        boolean mask = board.me().fieldMonsters().anyMatch(c -> MASKS.contains(c.code()));
        return new Hand(hand(board), mask);
    }

    /**
     * Trade-In's discard (Theo): a second Gardius, a second The Masked Beast (call 1), the one the hand can't make
     * first. Never the only copy of a boss. Empty: Trade-In waits.
     */
    static List<Integer> tradeInDiscards(Hand h) {
        List<Integer> out = new ArrayList<>();
        boolean spareG = h.count(GARDIUS) >= 2, spareB = h.count(BEAST) >= 2;
        if (spareB && !h.canBeast()) out.add(BEAST);
        if (spareG) out.add(GARDIUS);
        if (spareB && !out.contains(BEAST)) out.add(BEAST);
        return out;
    }

    /**
     * Allure of Darkness's banish, best first (Theo): a spare Level 8, Mystic Tomato, Newdoria, then Tiki and Melchid;
     * key cards last. With Trade-In in hand, one spare Level 8 is kept for it (it goes after Newdoria).
     */
    static int allureRank(int code, Hand h) {
        boolean spareL8 = (code == GARDIUS && h.count(GARDIUS) >= 2) || (code == BEAST && (h.count(BEAST) >= 2 || !h.key(BEAST)));
        if (spareL8) {
            long spares = Math.max(0, h.count(GARDIUS) - 1) + (h.key(BEAST) ? Math.max(0, h.count(BEAST) - 1) : h.count(BEAST));
            return h.has(TRADE_IN) && spares <= 1 ? 3 : 0;
        }
        if (code == TOMATO) return 1;
        if (code == NEWDORIA) return 2;
        if (code == SANGAN) return 4;
        if (MASKS.contains(code)) return 6;
        if (h.key(code)) return KEY_RANK;
        return 5;
    }

    /** {@link #allureRank} of a key card: Allure waits rather than banish one. */
    static final int KEY_RANK = 10;

    /** Sangan's search (Theo): Manju when it's needed, else Tiki or Melchid; Mystic Tomato rarely. */
    static List<Integer> sanganOrder(Hand h) {
        return h.manjuNeeded() ? List.of(MANJU, MELCHID, TIKI, NEWDORIA, TOMATO) : List.of(MELCHID, TIKI, MANJU, NEWDORIA, TOMATO);
    }

    /** Manju's search (Theo): Advanced Ritual Art; The Masked Beast with a Ritual Spell in hand; Curse when ARA is gone. */
    static List<Integer> manjuOrder(Hand h) {
        return h.ritualSpell() ? List.of(BEAST, ARA, CURSE) : List.of(ARA, CURSE, BEAST);
    }

    /** Gold Sarcophagus (Theo): never The Mask of Remnants; the missing piece on a bad hand, else Brain Control, Monster Reborn. */
    static List<Integer> goldOrder(Hand h) {
        List<Integer> out = new ArrayList<>();
        if (h.bad()) {
            if (h.has(GARDIUS)) out.addAll(List.of(MELCHID, TIKI));
            if (h.has(BEAST)) out.addAll(List.of(ARA, CURSE, MANJU));
            if (h.ritualSpell()) out.add(BEAST);
            out.addAll(List.of(MANJU, GARDIUS));
        }
        out.addAll(List.of(BRAIN_CONTROL, REBORN));
        return out;
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        Hand h = handOf(board);
        gardiusSummon = false;
        // 1. The Mask of Remnants back into the Deck, so Gardius can steal again.
        Integer remnants = activation(m, REMNANTS);
        if (remnants != null && m.activatable().get(remnants).card().location() == LOCATION_HAND && use("remnants"))
            return Answers.command(ACTIVATE, remnants);
        // 2. Trade-In with a spare boss; Allure with a DARK monster in hand; Dark Factory whenever it can.
        Integer tradeIn = activation(m, TRADE_IN);
        if (tradeIn != null && !tradeInDiscards(h).isEmpty() && use("trade-in")) return Answers.command(ACTIVATE, tradeIn);
        Integer allure = activation(m, ALLURE);
        if (allure != null && allureBanish(board, h) && use("allure")) return Answers.command(ACTIVATE, allure);
        Integer factory = activation(m, DARK_FACTORY);
        if (factory != null && use("factory")) return Answers.command(ACTIVATE, factory);
        // 3. Gardius before the ritual.
        Integer gardius = index(m.specialSummonable(), GARDIUS);
        if (gardius != null && use("gardius")) {
            gardiusSummon = true;
            return Answers.command(SPECIAL_SUMMON, gardius);
        }
        // 4. Brain Control for a Tribute this turn (Gardius's second, or Curse's levels).
        Integer bc = activation(m, BRAIN_CONTROL);
        if (bc != null && board.myLp() > BRAIN_CONTROL_COST) {
            Card take = brainControlForTribute(board, h, m);
            if (take == null) take = brainControlSwing(board);
            if (take != null && use("brain-control")) {
                brainControlTarget = take.sequence();
                return Answers.command(ACTIVATE, bc);
            }
        }
        // 5. The Normal Summon that makes Gardius: the second monster beside a mask, or a mask beside a monster (with
        // Monster Reborn to bring the other, from an empty field).
        if (h.has(GARDIUS) && !normalSummoned) {
            Integer fodder = gardiusFodder(m, board, h);
            if (fodder != null && use("gardius-fodder")) return Answers.command(SUMMON, fodder);
        }
        // 5b. Monster Reborn as Gardius's other summon (Theo, 2026-12-11).
        Integer reborn = activation(m, REBORN);
        if (reborn != null) {
            CardRef back = rebornForGardius(m, board, h);
            if (back != null && use("reborn-gardius")) {
                rebornTarget = back;
                return Answers.command(ACTIVATE, reborn);
            }
        }
        // 5c. Manju summoned, not Set, when its search completes The Masked Beast's ritual this turn (Theo, 2026-12-11).
        if (!normalSummoned && h.has(MANJU) && h.has(BEAST) != h.ritualSpell()) {
            Integer manju = index(m.summonable(), MANJU);
            if (manju != null && use("manju")) return Answers.command(SUMMON, manju);
        }
        // 6. The ritual: Advanced Ritual Art over Curse of the Masked Beast.
        if (h.has(BEAST)) {
            Integer ara = activation(m, ARA);
            if (ara != null && use("ritual")) return Answers.command(ACTIVATE, ara);
            Integer curse = activation(m, CURSE);
            if (curse != null && curseHasTributes(board, h) && use("ritual")) return Answers.command(ACTIVATE, curse);
        }
        // The rest is the card rules', without what Theo's rules keep for themselves.
        // A monster the plan trades in the Battle Phase stays in Attack Position (the card rules would turn it).
        List<Card> targets = board.opponent().fieldMonsters().toList();
        Predicate<CardRef> trading = r -> {
            if (r.location() != LOCATION_MZONE || board.phase() != MAIN1 || !m.canBattle() || !m.repositionable().contains(r)) return false;
            Card c = board.find(r);
            return c != null && c.faceUp() && c.inAttack() && trade(c, targets, board) != null;
        };
        Predicate<CardRef> noSet = r -> r.location() == LOCATION_HAND && r.code() == DARK_ILLUSION && !bossOut(board, h) || trading.test(r);
        boolean holdReborn = rebornHeldForGardius(board, h);
        Predicate<Activatable> noEffect = a -> switch (a.card().code()) {
            case TRADE_IN, ALLURE, BRAIN_CONTROL, ARA, CURSE -> true;
            case REMNANTS -> a.card().location() != LOCATION_HAND;
            case REBORN -> holdReborn;
            default -> false;
        };
        return Narrow.idle(m, board, below, noSet, noEffect);
    }

    /**
     * Allure of Darkness only with a DARK monster in hand it may banish (Theo): never a key card (Theo, 2026-12-11: with
     * The Masked Beast and Manju in hand it banished The Masked Beast; Manju's search makes the ritual instead).
     */
    private static boolean allureBanish(Board board, Hand h) {
        return board.me().hand().stream().anyMatch(c -> c.isMonster() && (c.attribute() & ATTRIBUTE_DARK) != 0
                && allureRank(c.code(), h) < KEY_RANK);
    }

    /** A boss on the field, or one the hand can make (Dark Illusion is Set for it). */
    private static boolean bossOut(Board board, Hand h) {
        return board.me().fieldMonsters().anyMatch(c -> BOSSES.contains(c.code())) || h.canGardius() || h.canBeast();
    }

    /**
     * The Normal Summon that completes Gardius's two Tributes this turn: with a mask alone on the field, the cheapest
     * second monster (Sangan, Manju, the other mask, then anything but Newdoria and Mystic Tomato, then those); with
     * monsters but no mask, a mask (Melchid first).
     */
    private Integer gardiusFodder(SelectIdleCmd m, Board board, Hand h) {
        long mine = board.me().fieldMonsters().count();
        if (mine >= 5) return null;
        if (h.maskOnField() && mine == 1) {
            List<Integer> order = new ArrayList<>(List.of(SANGAN, MANJU, MELCHID, TIKI));
            m.summonable().stream().map(CardRef::code).filter(c -> !order.contains(c) && !BOSSES.contains(c) && c != NEWDORIA && c != TOMATO)
                    .sorted(Comparator.comparingInt(this::attack)).forEach(order::add);
            order.addAll(List.of(NEWDORIA, TOMATO));
            for (int code : order) {
                Integer i = index(m.summonable(), code);
                if (i != null) return i;
            }
        } else if (!h.maskOnField() && mine >= 1) {
            for (int code : List.of(MELCHID, TIKI)) {
                Integer i = index(m.summonable(), code);
                if (i != null) return i;
            }
        } else if (mine == 0 && activation(m, REBORN) != null) {
            // Theo (2026-12-11): from an empty field, the Normal Summon and Monster Reborn make Gardius's two. A mask
            // when the Graveyards hold any monster; else the cheapest monster, when they hold a mask.
            if (graveMonster(board, c -> true) != null)
                for (int code : List.of(MELCHID, TIKI)) {
                    Integer i = index(m.summonable(), code);
                    if (i != null) return i;
                }
            if (graveMonster(board, c -> MASKS.contains(c.code())) != null)
                for (int code : List.of(SANGAN, MANJU)) {
                    Integer i = index(m.summonable(), code);
                    if (i != null) return i;
                }
        }
        return null;
    }

    /**
     * Monster Reborn's target as Gardius's other summon (Theo, 2026-12-11), or null: Gardius in hand and not yet
     * summonable, and one summon short. Beside a mask alone on the field, any monster, once the Normal Summon can't
     * bring it (the strongest in either Graveyard); beside monsters without a mask, a mask from either Graveyard,
     * unless the Normal Summon brings one from the hand.
     */
    private CardRef rebornForGardius(SelectIdleCmd m, Board board, Hand h) {
        if (!h.has(GARDIUS) || index(m.specialSummonable(), GARDIUS) != null) return null;
        long mine = board.me().fieldMonsters().count();
        if (mine == 0 || mine >= 5) return null;
        boolean summonLeft = !normalSummoned && m.summonable().stream().anyMatch(r -> !BOSSES.contains(r.code()));
        if (h.maskOnField()) {
            if (mine > 1 || summonLeft) return null;
            Card any = graveMonster(board, c -> true);
            return any == null ? null : any.ref();
        }
        boolean maskSummon = !normalSummoned && m.summonable().stream().anyMatch(r -> MASKS.contains(r.code()));
        if (maskSummon) return null;
        Card mask = graveMonster(board, c -> MASKS.contains(c.code()));
        return mask == null ? null : mask.ref();
    }

    /**
     * Monster Reborn waits for Gardius (Theo, 2026-12-11: it was spent on a Grand Tiki Elder to trade with a 1500 while
     * Gardius sat in hand) while Gardius is in hand with a way to make him, unless either Graveyard holds a really good
     * target (call 13: {@value #BOSS_ATK} ATK or more).
     */
    private boolean rebornHeldForGardius(Board board, Hand h) {
        if (!h.has(GARDIUS)) return false;
        boolean way = h.canGardius() || graveMonster(board, c -> MASKS.contains(c.code())) != null;
        return way && graveMonster(board, c -> c.attack() >= BOSS_ATK) == null;
    }

    /** The strongest monster in either Graveyard passing {@code filter} that Monster Reborn could bring (not a boss), or null. */
    private Card graveMonster(Board board, Predicate<Card> filter) {
        return Stream.concat(board.me().graveyard().stream(), board.opponent().graveyard().stream())
                .filter(c -> c.isMonster() && c.known() && !BOSSES.contains(c.code()) && filter.test(c))
                .max(Comparator.comparingInt(Card::attack)).orElse(null);
    }

    /**
     * Brain Control for a Tribute this turn (Theo): Gardius in hand with a mask on the field and one monster short, or
     * The Masked Beast with only Curse to summon it and the levels short. Their strongest face-up monster.
     */
    private Card brainControlForTribute(Board board, Hand h, SelectIdleCmd m) {
        Card best = board.opponent().fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(Card::attack)).orElse(null);
        if (best == null || board.me().fieldMonsters().count() >= 5) return null;
        long mine = board.me().fieldMonsters().count();
        if (h.has(GARDIUS) && h.maskOnField() && mine == 1 && index(m.specialSummonable(), GARDIUS) == null) {
            boolean summonLeft = !normalSummoned && m.summonable().stream().anyMatch(r -> !BOSSES.contains(r.code()));
            if (!summonLeft) return best;
        }
        if (h.has(BEAST) && h.has(CURSE) && activation(m, ARA) == null && activation(m, CURSE) == null
                && tributeLevels(board, h) + best.level() >= 8) return best;
        return null;
    }

    /** The levels Curse could Tribute now: the field's monsters, and the hand's but the summoned Masked Beast. */
    private int tributeLevels(Board board, Hand h) {
        int field = board.me().fieldMonsters().mapToInt(Card::level).sum();
        int hand = board.me().hand().stream().filter(Card::isMonster).mapToInt(Card::level).sum() - 8;
        return field + Math.max(0, hand);
    }

    /**
     * Brain Control for the LP swing (call 4): with the monster taken, their field is empty and the bot's attacks are
     * lethal or take them to {@link #LP_SWING} or less. The monster that leaves the most damage.
     */
    private Card brainControlSwing(Board board) {
        if (board.phase() != MAIN1 || board.turn() <= 1) return null;
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        if (theirs.size() != 1 || !theirs.getFirst().faceUp() || board.me().fieldMonsters().count() >= 5) return null;
        Card take = theirs.getFirst();
        int damage = take.attack() + board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).mapToInt(Card::attack).sum();
        return board.opponentLp() - damage <= LP_SWING ? take : null;
    }

    // ---- Gardius's Tributes

    /**
     * Gardius's two Tribute prompts (its own summon, outside any chain): first a mask, then, in Theo's order, a monster
     * taken with Brain Control, Sangan, a Manju (it has searched), the other mask, anything but Newdoria and Mystic
     * Tomato (cheapest first), then those.
     */
    private Optional<byte[]> gardiusTribute(List<CardRef> select, int picked, int max, boolean canStop, Board board) {
        if (!gardiusSummon || !board.chain().isEmpty()) return Optional.empty();
        if (canStop && picked >= Math.max(max, 1)) return Optional.of(Answers.none());
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < select.size(); i++) {
            int rank = tributeRank(select.get(i));
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best < 0 ? Optional.empty() : Optional.of(Answers.pickOne(best));
    }

    private int tributeRank(CardRef r) {
        if (r.location() == LOCATION_MZONE && borrowed.contains(r.sequence())) return 0;
        return switch (r.code()) {
            case SANGAN -> 1;
            case MANJU -> 2;
            case MELCHID, TIKI -> 3;
            case NEWDORIA, TOMATO -> 5000;
            case GARDIUS, BEAST -> 9000;
            default -> 10 + attack(r.code());
        };
    }

    // ---- Curse of the Masked Beast

    /** Whether Curse has Tributes Theo allows: 8 levels without a Gardius on the field, or that Gardius may go. */
    private boolean curseHasTributes(Board board, Hand h) {
        // The Masked Beast on the field isn't a Tribute for another (YGO-226's rule, which this plan ran before: Phase 0,
        // duel 11, YGO-231).
        int levels = board.me().fieldMonsters().filter(c -> c.code() != GARDIUS && c.code() != BEAST).mapToInt(Card::level).sum()
                + Math.max(0, board.me().hand().stream().filter(Card::isMonster).mapToInt(Card::level).sum() - 8);
        return levels >= 8 || gardiusMayGo(board);
    }

    /**
     * A Gardius on the field may be Curse's Tribute (Theo) only when it takes something worth it: they have a face-up
     * monster for it, and a monster the bot can't get past (call 3: none of its monsters beats it, no removal in hand)
     * or one of {@link #BOSS_ATK} or more.
     */
    private boolean gardiusMayGo(Board board) {
        List<Card> faceUp = board.opponent().fieldMonsters().filter(Card::faceUp).toList();
        if (faceUp.isEmpty()) return false;
        boolean removal = board.me().hand().stream().anyMatch(c -> c.code() == BRAIN_CONTROL);
        return faceUp.stream().anyMatch(t -> t.attack() >= BOSS_ATK || !beatable(t, board) && !removal);
    }

    /**
     * Curse's Tributes (Theo): a Gardius on the field when it may go; else a spare Level 8 from hand, then spent monsters
     * on the field (taken ones, Sangan, Manju, the masks), then two Level 4s from hand. Exactly what reaches 8 with no
     * card to spare.
     */
    private Optional<byte[]> curseTributes(SelectSum m, Board board) {
        if (!Integer.valueOf(CURSE).equals(myChainTop(board)) || !m.mustSelect().isEmpty()) return Optional.empty();
        boolean gardiusOk = gardiusMayGo(board);
        List<SumCard> opts = m.cards();
        int[] rank = new int[opts.size()];
        for (int i = 0; i < opts.size(); i++) rank[i] = curseRank(opts.get(i).card(), gardiusOk);
        List<Integer> best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int i = 0; i < opts.size(); i++) {
            if (rank[i] >= Integer.MAX_VALUE / 4) continue;
            int li = opts.get(i).param() & 0xffff;
            if (li >= m.target() && rank[i] < bestCost) {
                best = List.of(i);
                bestCost = rank[i];
            }
            for (int j = i + 1; j < opts.size(); j++) {
                if (rank[j] >= Integer.MAX_VALUE / 4) continue;
                int lj = opts.get(j).param() & 0xffff;
                boolean exact = li + lj >= m.target() && li < m.target() && lj < m.target();
                if (exact && rank[i] + rank[j] < bestCost) {
                    best = List.of(i, j);
                    bestCost = rank[i] + rank[j];
                }
            }
        }
        return best == null ? Optional.empty() : Optional.of(Answers.cards(best));
    }

    private int curseRank(CardRef r, boolean gardiusOk) {
        boolean field = r.location() == LOCATION_MZONE;
        if (r.code() == GARDIUS && field) return gardiusOk ? 0 : Integer.MAX_VALUE / 2;
        if (!field && level(r.code()) >= 8) return 10;   // a spare Level 8 from hand
        if (field && borrowed.contains(r.sequence())) return 20;
        if (field) return switch (r.code()) {
            case SANGAN, MANJU -> 21;
            case MELCHID, TIKI -> 22;
            case BEAST -> Integer.MAX_VALUE / 2;
            default -> 30;
        };
        return r.code() == NEWDORIA || r.code() == TOMATO ? 45 : 40;   // two Level 4s from hand
    }

    // ---- battle

    /**
     * The card rules' attacks first (they attack into what they beat). Then Theo's trades: Newdoria and Mystic Tomato
     * into a bigger Attack Position monster (Newdoria destroys one; Tomato brings out a monster), and Gardius into
     * one that beats it when they have another face-up monster worth taking ({@link #STEAL_WORTH}). Never for lethal
     * damage to the bot.
     */
    private byte[] battle(SelectBattleCmd m, Board board, Bot below) {
        byte[] theirs = below.answer(m, board);
        int kind = ByteBuffer.wrap(theirs).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xffff;
        if (kind == ATTACK || kind == BATTLE_ACTIVATE) return theirs;
        List<Card> targets = board.opponent().fieldMonsters().toList();
        for (int i = 0; i < m.attackers().size(); i++) {
            Attacker a = m.attackers().get(i);
            Card c = board.find(a.card());
            if (c == null || targets.isEmpty()) continue;
            Card t = trade(c, targets, board);
            if (t != null && use("trade:" + c.sequence())) {
                attackTarget = t.sequence();
                return Answers.command(ATTACK, i);
            }
        }
        return theirs;
    }

    private Card trade(Card c, List<Card> targets, Board board) {
        List<Card> bigger = targets.stream().filter(t -> t.faceUp() && t.inAttack() && t.attack() >= c.attack()
                && t.attack() - c.attack() < board.myLp()).toList();
        if (bigger.isEmpty()) return null;
        return switch (c.code()) {
            // Newdoria: into their strongest (its effect then destroys one of theirs).
            case NEWDORIA -> bigger.stream().max(Comparator.comparingInt(Card::attack)).orElse(null);
            // Mystic Tomato: the least damage.
            case TOMATO -> bigger.stream().min(Comparator.comparingInt(Card::attack)).orElse(null);
            case GARDIUS -> {
                Card t = bigger.stream().min(Comparator.comparingInt(Card::attack)).orElse(null);
                boolean worthTaking = t != null && targets.stream().anyMatch(o -> o != t && o.faceUp() && o.attack() >= STEAL_WORTH);
                yield worthTaking ? t : null;
            }
            default -> null;
        };
    }

    // ---- responses

    /**
     * Hate Buster (Theo): when the attacker is their strongest monster, or would destroy Gardius. Dark Illusion: on
     * anything that targets one of the bot's bosses. The rest is the card rules'.
     */
    private byte[] chain(SelectChain m, Board board, Bot below) {
        Integer hb = chainIndex(m.chains(), HATE_BUSTER);
        if (hb != null && hateBusterNow(board) && use("hate-buster")) return Answers.index(hb);
        Integer di = chainIndex(m.chains(), DARK_ILLUSION);
        if (di != null && bossTargeted(board) && use("dark-illusion")) return Answers.index(di);
        return Narrow.chain(m, board, below, a -> a.card().code() == HATE_BUSTER || a.card().code() == DARK_ILLUSION);
    }

    private boolean hateBusterNow(Board board) {
        Message.Attack at = lastAttack(board);
        if (at == null || at.attacker().controller() == board.seat() || at.target() == null) return false;
        Card attacker = board.find(at.attacker()), target = board.find(at.target());
        if (attacker == null || target == null) return false;
        if (attacker.attack() >= theirBest(board)) return true;
        int stat = target.inAttack() ? target.attack() : target.defense();
        return target.code() == GARDIUS && attacker.attack() >= stat;
    }

    private static Message.Attack lastAttack(Board board) {
        for (Message e : board.recent().reversed()) if (e instanceof Message.Attack at) return at;
        return null;
    }

    private boolean bossTargeted(Board board) {
        if (board.chain().isEmpty() || board.chain().getLast().player() == board.seat()) return false;
        List<CardRef> targets = new ArrayList<>(board.chain().getLast().targets());
        for (Message e : board.recent().reversed()) {
            if (e instanceof Message.BecomeTarget t) {
                targets.addAll(t.cards());
                break;
            }
        }
        return targets.stream().anyMatch(r -> {
            if (r.controller() != board.seat() || r.location() != LOCATION_MZONE) return false;
            Card c = board.find(r);
            return c != null && BOSSES.contains(c.code());
        });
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
        if (gardiusSummon && board.chain().isEmpty()) return gardiusTribute(options, 0, m.max(), false, board);
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        Hand h = handOf(board);
        return switch (top) {
            case TRADE_IN -> first(options, tradeInDiscards(h));
            case ALLURE -> {
                int best = -1, bestRank = Integer.MAX_VALUE;
                for (int i = 0; i < options.size(); i++) {
                    int r = allureRank(options.get(i).code(), h);
                    if (r < bestRank) {
                        best = i;
                        bestRank = r;
                    }
                }
                yield best < 0 ? Optional.empty() : pick(best);
            }
            case SANGAN -> first(options, sanganOrder(h));
            case TOMATO -> first(options, h.has(GARDIUS) && !h.maskOnField()
                    ? List.of(MELCHID, TIKI, NEWDORIA, SANGAN) : List.of(NEWDORIA, MELCHID, TIKI, SANGAN));
            case MANJU -> first(options, manjuOrder(h));
            case GOLD -> {
                Optional<byte[]> a = first(options, goldOrder(h));
                yield a.isPresent() ? a : Optional.of(Narrow.card(m, board, below, r -> r.code() == REMNANTS));
            }
            case BRAIN_CONTROL -> {
                if (brainControlTarget == null) yield Optional.empty();
                int i = indexOf(options, 1 - board.seat(), LOCATION_MZONE, brainControlTarget);
                brainControlTarget = null;
                yield i < 0 ? Optional.empty() : pick(i);
            }
            case REBORN -> {
                CardRef want = rebornTarget;
                rebornTarget = null;
                int i = want == null ? -1 : indexOf(options, want.controller(), want.location(), want.sequence());
                yield i >= 0 ? pick(i) : reborn(options);
            }
            default -> Optional.empty();
        };
    }

    /**
     * Monster Reborn (Theo): the best monster in either Graveyard, by ATK. A Gardius counts a steal more while The Mask
     * of Remnants is back in the Deck (the core only offers a Gardius that was properly summoned).
     */
    private Optional<byte[]> reborn(List<CardRef> options) {
        int best = -1, bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            if (!monster(r.code())) continue;
            int score = attack(r.code()) + (r.code() == GARDIUS && remnantsInDeck ? 1000 : 0);
            if (score > bestScore) {
                best = i;
                bestScore = score;
            }
        }
        return best < 0 ? Optional.empty() : pick(best);
    }

    /** Whether The Mask of Remnants is in the Deck: the bot sees it nowhere else. */
    private boolean remnantsInDeck = true;

    @Override
    void watchBoard(Board board) {
        Stream<Card> seen = Stream.of(board.me().hand(), board.me().graveyard(), board.me().banished()).flatMap(List::stream);
        remnantsInDeck = Stream.concat(seen, board.me().fieldSpells()).noneMatch(c -> c.code() == REMNANTS);
    }
}
