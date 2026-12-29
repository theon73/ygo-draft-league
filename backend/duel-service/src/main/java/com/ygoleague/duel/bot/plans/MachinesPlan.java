package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.CardTags;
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
import com.ygoleague.duel.engine.Message.SelectPosition;
import com.ygoleague.duel.engine.Message.SelectUnselectCard;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.LOCATION_EXTRA;
import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;
import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * The Machines plan (YGO-301; docs/deck-plans/machines.md): Cyber Dragon fusions with Power Bond, Chimeratech
 * Overdragon, and the X-Y-Z / V-W union cannons. Claude's proposals, taken by Theo on 28 Dec 2026:
 * <ol>
 *   <li>Power Bond only when its monster attacks this turn and its End Phase damage doesn't leave the bot in reach of
 *       the opponent's board; lethal is always fine.</li>
 *   <li>Chimeratech Overdragon only when it's worth more than the rest of the bot's field it sends to the Graveyard,
 *       never with a Fusion Monster of the bot's on the field.</li>
 *   <li>Future Fusion shows Cyber Twin Dragon while both Cyber Dragons are in the Deck; Overdragon only as a mill for
 *       Overload Fusion in hand.</li>
 *   <li>Limiter Removal only for lethal, or with Cyber Valley on the field to banish the doubled monster for 2 cards
 *       in Main Phase 2.</li>
 *   <li>The cannons: X-Head Cannon (V-Tiger Jet) first, Frontline Base brings the union piece that completes them, and
 *       the biggest contact fusion is made: VWXYZ, XYZ, VW; XY or XZ only when the missing piece can't come this
 *       turn.</li>
 * </ol>
 * The rest is the card rules' (removal, Enemy Controller, Blowback Dragon, Card Trooper, Royal Decree, the cannons'
 * effects, which materials).
 */
final class MachinesPlan extends PlanBase {

    static final String ID = "machines";

    static final int X_HEAD = 62651957, Y_DRAGON = 65622692, Z_METAL = 64500000, V_TIGER = 51638941, W_WING = 96300057,
            CYBER_DRAGON = 70095154, PROTO_CYBER = 26439287, HEX = 15717011, CYBER_VALLEY = 3657444,
            POWER_BOND = 37630732, OVERLOAD_FUSION = 3659803, FUTURE_FUSION = 77565204, LIMITER_REMOVAL = 23171610,
            FRONTLINE_BASE = 46181000, CYBER_END = 1546123, CYBER_TWIN = 74157028, OVERDRAGON = 64599569,
            XYZ_CANNON = 91998119, XY_CANNON = 2111707, XZ_CANNON = 99724761, VW_CATAPULT = 58859575,
            VWXYZ_CANNON = 84243274, ROYAL_DECREE = 51452091;
    /** The list's Cyber Dragons (Proto-Cyber Dragon is one only on the field). */
    static final int CYBER_DRAGONS = 2;
    static final long RACE_MACHINE = 0x20;
    static final int TYPE_FUSION = 0x40;
    /** Chimeratech Overdragon's ATK per material. */
    static final int OVERDRAGON_PER_MATERIAL = 800;
    /** Cyber Valley's second effect: banish it and a face-up monster of the bot's, draw 2 (aux.Stringid(id, 1): code << 20 | 1). */
    static final long VALLEY_DRAW = (long) CYBER_VALLEY << 20 | 1;
    /** What a card of the bot's sent away is worth, against Overdragon's ATK (call 2). */
    static final int CARD = 1000;
    static final Set<Integer> UNIONS = Set.of(Y_DRAGON, Z_METAL, W_WING);

    /** The Fusion Monster the plan makes with this turn's Power Bond, Overload Fusion or Future Fusion, or 0. */
    private int pendingFusion;
    /** Power Bond resolved this turn: its monster attacks (call 1). */
    private boolean powerBond;
    /** Future Fusion showed Overdragon: Overload Fusion makes it first, so the field isn't sent away for nothing. */
    private boolean futureOverdragon;
    /** The zone of the monster Limiter Removal doubled while Cyber Valley waits to banish it (call 4), or -1. */
    private int limited = -1;

    MachinesPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        pendingFusion = 0;
        powerBond = false;
        limited = -1;
    }

    @Override
    void watchBoard(Board board) {
        if (futureOverdragon && !faceUpSpell(board, FUTURE_FUSION)) futureOverdragon = false;
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectChain m -> Optional.of(Narrow.chain(m, board, below, a -> a.card().code() == LIMITER_REMOVAL && !limiterNow(board)));
            case SelectCard m -> selectCard(m, board);
            case SelectUnselectCard m -> overdragonMaterials(m, board);
            // The monster it fuses attacks: Overdragon's ATK is "?" until it's on the field, so the card rules would
            // put it in Defense Position (and then Tribute it).
            case SelectPosition m when pendingFusion != 0 && m.code() == pendingFusion -> position(m, true);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        boolean main1 = board.myTurn() && board.phase() == MAIN1;
        // Call 4b: the monster Limiter Removal doubled goes with Cyber Valley before the End Phase destroys it.
        if (board.phase() == MAIN2 && limited >= 0) {
            Integer valley = valleyDraw(m);
            if (valley != null && use("valley")) return Answers.command(ACTIVATE, valley);
        }
        // Call 5: the biggest contact fusion.
        for (int code : List.of(VWXYZ_CANNON, XYZ_CANNON, VW_CATAPULT)) {
            Integer i = index(m.specialSummonable(), code);
            if (i != null && use("contact:" + code)) return Answers.command(SPECIAL_SUMMON, i);
        }
        boolean waitForXyz = xyzThisTurn(m, board);
        if (!waitForXyz) {
            for (int code : List.of(XY_CANNON, XZ_CANNON)) {
                Integer i = index(m.specialSummonable(), code);
                if (i != null && use("contact:" + code)) return Answers.command(SPECIAL_SUMMON, i);
            }
        }
        // X-Head Cannon (V-Tiger Jet) is the Normal Summon when its union pieces are at hand.
        if (!normalSummoned) {
            for (int head : List.of(X_HEAD, V_TIGER)) {
                Integer i = index(m.summonable(), head);
                if (i != null && !onField(board, head) && piecesFor(head, board) > 0 && use("head")) return Answers.command(SUMMON, i);
            }
        }
        // Frontline Base: the union piece that completes a cannon.
        Integer frontline = activation(m, FRONTLINE_BASE);
        if (frontline != null && frontlinePiece(board) != 0 && use("frontline")) return Answers.command(ACTIVATE, frontline);
        // The Normal Summon is the cannon's last piece when Frontline Base can't bring it.
        if (waitForXyz && !normalSummoned) {
            for (int piece : List.of(X_HEAD, Y_DRAGON, Z_METAL)) {
                Integer i = index(m.summonable(), piece);
                if (i != null && !controls(board, piece) && use("piece")) return Answers.command(SUMMON, i);
            }
        }
        // Call 1: Power Bond.
        Integer bond = activation(m, POWER_BOND);
        if (bond != null && main1 && m.canBattle()) {
            int fusion = powerBondFusion(board);
            if (fusion != 0 && powerBondNow(fusion, board) && use("power-bond")) {
                pendingFusion = fusion;
                powerBond = true;
                return Answers.command(ACTIVATE, bond);
            }
        }
        // Calls 2 and 3: Overload Fusion makes Overdragon.
        Integer overload = activation(m, OVERLOAD_FUSION);
        if (overload != null && (futureOverdragon || overdragonWorth(overloadMaterials(board), OVERLOAD_FUSION, board)) && use("overload")) {
            pendingFusion = OVERDRAGON;
            return Answers.command(ACTIVATE, overload);
        }
        // Call 3: Future Fusion.
        Integer future = activation(m, FUTURE_FUSION);
        if (future != null && futureFusionShow(board) != 0 && use("future")) return Answers.command(ACTIVATE, future);
        // Call 4: Limiter Removal.
        Integer limiter = activation(m, LIMITER_REMOVAL);
        if (limiter != null && limiterNow(board) && use("limiter")) {
            if (!lethalWithLimiter(board)) limited = limitedMonster(board).map(Card::sequence).orElse(-1);
            return Answers.command(ACTIVATE, limiter);
        }
        // The rest is the card rules', without the cards the plan decides.
        Predicate<CardRef> banned = r -> waitForXyz && (r.code() == XY_CANNON || r.code() == XZ_CANNON);
        Predicate<Activatable> noEffect = a -> switch (a.card().code()) {
            case POWER_BOND, OVERLOAD_FUSION, FUTURE_FUSION, LIMITER_REMOVAL -> true;
            case CYBER_VALLEY -> limited >= 0 && a.description() == VALLEY_DRAW;   // the doubled monster attacks first
            default -> false;
        };
        byte[] answer = Narrow.idle(m, board, below, banned, noEffect);
        // Call 1: Power Bond's monster attacks (a bot once ended the turn under it and took the damage for nothing).
        int kind = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xffff;
        if (kind == END_TURN && main1 && powerBond && m.canBattle()) return Answers.command(TO_BATTLE, 0);
        return answer;
    }

    // ---- call 1: Power Bond

    /** The Fusion Monster Power Bond makes, the biggest first: Cyber End, Cyber Twin, else Overdragon if call 2 allows; 0: none. */
    private int powerBondFusion(Board board) {
        long cyber = cyberDragons(board);
        if (cyber >= 3 && inExtra(board, CYBER_END)) return CYBER_END;
        if (cyber >= 2 && inExtra(board, CYBER_TWIN)) return CYBER_TWIN;
        if (inExtra(board, OVERDRAGON) && overdragonWorth(powerBondMaterials(board), POWER_BOND, board)) return OVERDRAGON;
        return 0;
    }

    /** Call 1: lethal, or the bot still out of the reach of their board after the End Phase damage. */
    private boolean powerBondNow(int fusion, Board board) {
        if (attacksLocked(board)) return false;
        int base = fusion == OVERDRAGON ? OVERDRAGON_PER_MATERIAL * powerBondMaterials(board) : attack(fusion);
        List<Hit> hits = new ArrayList<>(attackers(board, 1));
        hits.add(hit(fusion, 2 * base, powerBondMaterials(board)));
        Battle b = battle(hits, board);
        if (b.dealt() >= board.opponentLp()) return true;
        int after = board.myLp() - base;
        return after > 0 && after > b.left();
    }

    // ---- call 2: Chimeratech Overdragon

    /**
     * Whether Overdragon made of {@code materials} is worth more than what it sends to the Graveyard: never with a
     * Fusion Monster of the bot's on the field; else its ATK (800 a material) against the bot's other cards there,
     * Spells and Traps a card each (not the {@code spell} making it, if Set) and monsters that aren't Machines
     * (Machines are taken as materials) their stat.
     */
    private boolean overdragonWorth(int materials, int spell, Board board) {
        if (materials < 2 || !inExtra(board, OVERDRAGON)) return false;
        if (board.me().fieldMonsters().anyMatch(c -> c.faceUp() && (c.type() & TYPE_FUSION) != 0)) return false;
        int lost = (int) (board.me().fieldSpells().count() - (setSpell(board, spell) ? 1 : 0)) * CARD;
        lost += board.me().fieldMonsters().filter(c -> !material(c)).mapToInt(c -> Math.max(CARD, stat(c))).sum();
        return OVERDRAGON_PER_MATERIAL * materials > lost;
    }

    /** Overdragon's materials for Power Bond: the hand's and the field's (at most). */
    private int powerBondMaterials(Board board) {
        int n = (int) (board.me().hand().stream().filter(this::material).count() + board.me().fieldMonsters().filter(this::material).count());
        return hasCyberSlot(Stream.concat(board.me().hand().stream(), board.me().fieldMonsters())) ? n : 0;
    }

    /** Overdragon's materials for Overload Fusion: the field's and the Graveyard's. */
    private int overloadMaterials(Board board) {
        int n = (int) (board.me().graveyard().stream().filter(this::material).count() + board.me().fieldMonsters().filter(this::material).count());
        return hasCyberSlot(Stream.concat(board.me().graveyard().stream(), board.me().fieldMonsters())) ? n : 0;
    }

    /** A Machine monster, or the Light - Hex-Sealed Fusion (it stands in for the Cyber Dragon). */
    private boolean material(Card c) {
        return c.isMonster() && c.known() && ((c.race() & RACE_MACHINE) != 0 || c.code() == HEX) && (c.type() & TYPE_FUSION) == 0;
    }

    private static boolean hasCyberSlot(Stream<Card> cards) {
        return cards.anyMatch(c -> c.code() == CYBER_DRAGON || c.code() == HEX);
    }

    // ---- call 3: Future Fusion

    /** The monster Future Fusion would show now: Cyber Twin with both Cyber Dragons in the Deck, Overdragon as a mill for Overload Fusion in hand; 0: none. */
    private int futureFusionShow(Board board) {
        long inDeck = cyberDragonsInDeck(board);
        if (inDeck >= 2 && inExtra(board, CYBER_TWIN)) return CYBER_TWIN;
        if (has(hand(board), OVERLOAD_FUSION) && (inDeck >= 1 || hexInDeck(board)) && inExtra(board, OVERDRAGON)) return OVERDRAGON;
        return 0;
    }

    /** Cyber Dragons still in the Deck: the list's less those the bot can see (a face-up Proto-Cyber Dragon shows as one). */
    private long cyberDragonsInDeck(Board board) {
        long seen = seen(board).filter(c -> c.code() == CYBER_DRAGON).count();
        boolean protoElsewhere = Stream.of(board.me().hand().stream(), board.me().graveyard().stream(), board.me().banished().stream())
                .flatMap(s -> s).anyMatch(c -> c.code() == PROTO_CYBER);
        if (!protoElsewhere && board.me().fieldMonsters().anyMatch(c -> c.code() == CYBER_DRAGON)) seen--;
        return Math.max(0, CYBER_DRAGONS - seen);
    }

    private boolean hexInDeck(Board board) {
        return seen(board).noneMatch(c -> c.code() == HEX);
    }

    // ---- call 4: Limiter Removal

    /** Call 4: lethal with the Machines doubled, or Cyber Valley on the field to banish the doubled monster in Main Phase 2. */
    private boolean limiterNow(Board board) {
        if (!board.myTurn() || board.phase() == MAIN2 || board.turn() <= 1 || attacksLocked(board)) return false;
        if (lethalWithLimiter(board)) return true;
        return board.phase() == MAIN1 && board.me().fieldMonsters().anyMatch(c -> c.code() == CYBER_VALLEY && c.faceUp())
                && limitedMonster(board).isPresent();
    }

    private boolean lethalWithLimiter(Board board) {
        return battle(attackers(board, 2), board).dealt() >= board.opponentLp();
    }

    /** The Machine Cyber Valley banishes after Limiter Removal: the strongest face-up Attack Position one but Valley. */
    private static Optional<Card> limitedMonster(Board board) {
        return board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && c.code() != CYBER_VALLEY && (c.race() & RACE_MACHINE) != 0)
                .max(Comparator.comparingInt(Card::attack));
    }

    private static Integer valleyDraw(SelectIdleCmd m) {
        for (int i = 0; i < m.activatable().size(); i++) {
            Activatable a = m.activatable().get(i);
            if (a.card().code() == CYBER_VALLEY && a.description() == VALLEY_DRAW) return i;
        }
        return null;
    }

    // ---- call 5: the cannons

    /** The union pieces for {@code head} in hand or on the field (Y and Z for X-Head Cannon, W for V-Tiger Jet). */
    private static long piecesFor(int head, Board board) {
        Set<Integer> pieces = head == X_HEAD ? Set.of(Y_DRAGON, Z_METAL) : Set.of(W_WING);
        return Stream.concat(board.me().hand().stream(), ownCards(board)).filter(c -> pieces.contains(c.code())).count();
    }

    /** The union piece Frontline Base brings: the one that completes X, Y and Z, else Y or Z with X out, W with V out; 0: none. */
    private static int frontlinePiece(Board board) {
        List<Integer> hand = hand(board);
        boolean x = controls(board, X_HEAD), y = controls(board, Y_DRAGON), z = controls(board, Z_METAL), v = controls(board, V_TIGER);
        if (x && y && !z && has(hand, Z_METAL)) return Z_METAL;
        if (x && !y && has(hand, Y_DRAGON)) return Y_DRAGON;
        if (x && !z && has(hand, Z_METAL)) return Z_METAL;
        if (v && !controls(board, W_WING) && has(hand, W_WING)) return W_WING;
        return 0;
    }

    /** Whether X, Y and Z can all be the bot's this turn: then XY or XZ waits for XYZ. */
    private boolean xyzThisTurn(SelectIdleCmd m, Board board) {
        List<Integer> hand = hand(board);
        boolean frontline = activation(m, FRONTLINE_BASE) != null, normal = !normalSummoned;
        int missing = 0;
        for (int piece : List.of(X_HEAD, Y_DRAGON, Z_METAL)) {
            if (controls(board, piece)) continue;
            missing++;
            if (!has(hand, piece)) return false;
            if (UNIONS.contains(piece) && frontline) frontline = false;
            else if (normal) normal = false;
            else return false;
        }
        return missing > 0;
    }

    /** Whether a card is the bot's on the field: a monster, or a union equipped as a Spell. */
    private static boolean controls(Board board, int code) {
        return ownCards(board).anyMatch(c -> c.code() == code && c.faceUp());
    }

    private static Stream<Card> ownCards(Board board) {
        return Stream.concat(board.me().fieldMonsters(), board.me().fieldSpells());
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        boolean extra = !m.cards().isEmpty() && m.cards().stream().allMatch(r -> r.location() == LOCATION_EXTRA);
        return switch (top) {
            case POWER_BOND, OVERLOAD_FUSION -> extra && pendingFusion != 0 ? first(m.cards(), List.of(pendingFusion)) : Optional.empty();
            case FUTURE_FUSION -> {
                if (!extra) yield Optional.empty();
                int show = futureFusionShow(board);
                if (show == OVERDRAGON) futureOverdragon = true;
                yield show == 0 ? Optional.empty() : first(m.cards(), List.of(show));
            }
            case FRONTLINE_BASE -> {
                int piece = frontlinePiece(board);
                yield piece == 0 ? Optional.empty() : first(m.cards(), List.of(piece));
            }
            case CYBER_VALLEY -> {
                if (limited < 0) yield Optional.empty();
                int i = indexOf(m.cards(), board.seat(), LOCATION_MZONE, limited);
                if (i >= 0) limited = -1;
                yield i < 0 ? Optional.empty() : pick(i);
            }
            default -> Optional.empty();
        };
    }

    /** Overdragon takes every Machine offered: each is 800 ATK and an attack. */
    private Optional<byte[]> overdragonMaterials(SelectUnselectCard m, Board board) {
        Integer top = myChainTop(board);
        if (pendingFusion != OVERDRAGON || top == null || top != POWER_BOND && top != OVERLOAD_FUSION) return Optional.empty();
        if (!m.select().isEmpty()) return Optional.of(Answers.pickOne(0));
        return m.finishable() ? Optional.of(Answers.none()) : Optional.empty();
    }

    // ---- the board

    /**
     * Whether a face-up card of theirs stops attacks (Nightmare's Steelcage, Swords of Revealing Light, Messenger of
     * Peace: tagged cannot-attack). A Power Bond Overdragon once sat out such a turn and took the damage.
     */
    static boolean attacksLocked(Board board) {
        return Stream.concat(board.opponent().fieldSpells(), board.opponent().fieldMonsters()).filter(c -> c.faceUp() && c.known())
                .anyMatch(c -> CardTags.shipped().effects(c.code()).stream()
                        .anyMatch(e -> e.does("cannot-attack") && "continuous".equals(e.when())));
    }

    /** "Cyber Dragon"s for Power Bond: in hand, and face-up on the field (where Proto-Cyber Dragon is one). */
    private static long cyberDragons(Board board) {
        return board.me().hand().stream().filter(c -> c.code() == CYBER_DRAGON).count()
                + board.me().fieldMonsters().filter(c -> c.faceUp() && c.code() == CYBER_DRAGON).count();
    }

    private static boolean inExtra(Board board, int code) {
        return board.me().extra().stream().anyMatch(c -> c.code() == code);
    }

    /** The bot's cards outside the Deck: hand, field, Graveyard, banished. */
    private static Stream<Card> seen(Board board) {
        return Stream.of(board.me().hand().stream(), board.me().fieldMonsters(), board.me().fieldSpells(),
                board.me().graveyard().stream(), board.me().banished().stream()).flatMap(s -> s);
    }

    /** An attacker: its ATK, how many attacks, how many of them may go straight at the opponent. */
    record Hit(int atk, int attacks, int direct) {}

    private static Hit hit(int code, int atk, int materials) {
        return switch (code) {
            case CYBER_TWIN -> new Hit(atk, 2, 2);
            case OVERDRAGON -> new Hit(atk, Math.max(1, materials), 1);   // its extra attacks are on monsters only
            default -> new Hit(atk, 1, 1);
        };
    }

    /** The bot's face-up Attack Position monsters as attackers, Machines' ATK times {@code machineFactor}. */
    private static List<Hit> attackers(Board board, int machineFactor) {
        List<Hit> out = new ArrayList<>();
        for (Card c : board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList()) {
            int atk = (c.race() & RACE_MACHINE) != 0 ? c.attack() * machineFactor : c.attack();
            int n = c.materials().size();
            out.add(hit(c.code(), atk, n));
        }
        return out;
    }

    /** A battle estimate: the damage dealt, and the ATK their face-up monsters left after it could swing back. */
    record Battle(int dealt, int left) {}

    /**
     * What {@code hits} do this turn, roughly: each of their monsters, the hardest first, is attacked by the weakest
     * attack that beats it (an Attack Position one takes the difference); once their field is clear the attacks left
     * go at their Life Points. A monster none beats keeps the rest off their Life Points.
     */
    static Battle battle(List<Hit> hits, Board board) {
        List<int[]> attacks = new ArrayList<>();   // {atk, canGoDirect}
        for (Hit h : hits) for (int i = 0; i < h.attacks(); i++) attacks.add(new int[]{h.atk(), i < h.direct() ? 1 : 0});
        attacks.sort(Comparator.comparingInt(a -> a[0]));
        List<Card> theirs = new ArrayList<>(board.opponent().fieldMonsters().toList());
        theirs.sort(Comparator.comparingInt((Card t) -> !t.known() || !t.faceUp() ? FACE_DOWN_ATTACK : stat(t)).reversed());
        int dealt = 0, left = 0;
        boolean clear = true;
        for (Card t : theirs) {
            int[] used = null;
            for (int[] a : attacks) if (a[0] >= 0 && beats(a[0], t)) { used = a; break; }
            if (used == null) {
                clear = false;
                if (t.faceUp()) left += t.attack();
                continue;
            }
            if (t.faceUp() && t.inAttack()) dealt += used[0] - t.attack();
            used[0] = -1;
        }
        if (clear) for (int[] a : attacks) if (a[0] >= 0 && a[1] == 1) dealt += a[0];
        return new Battle(dealt, left);
    }
}
