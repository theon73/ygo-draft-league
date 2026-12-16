package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Narrow;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectEffectYesNo;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Theo's Crystal Beasts plan (YGO-198; docs/deck-plans/crystal-beasts.md): Sapphire Pegasus first, placing the Crystal
 * Beast the bot lacks (Rainbow Dragon wants seven names) by Theo's tiers, without filling the last Spell/Trap Zone the
 * bot's own Spells and Traps need; Crystal Promise on Ruby Carbuncle; Crystal Tree at 2 counters (1 for a Carbuncle
 * that Promise is waiting for); Crystal Beacon, Crystal Abundance and Shield Crush when they pay; Ancient City -
 * Rainbow Ruins halves only the biggest hit. The rest is the card rules'.
 */
final class CrystalBeastsPlan extends PlanBase {

    static final String ID = "crystal-beasts";

    static final int PEGASUS = 7093411, CARBUNCLE = 32710364, TIGER = 95600067, MAMMOTH = 69937550, CAT = 32933942,
            TORTOISE = 68215963, EAGLE = 21698716, RAINBOW_DRAGON = 79856792, RUINS = 34487429, PROMISE = 8275702,
            TREE = 47408488, ABUNDANCE = 72881007, BEACON = 95326659, SHIELD_CRUSH = 30683373;
    /** The seven Crystal Beasts, by Theo's tiers (1: Pegasus, Carbuncle, Tiger; 2: Mammoth, Cat; 3: Tortoise, Eagle). */
    static final List<Integer> TIERS = List.of(CARBUNCLE, TIGER, PEGASUS, MAMMOTH, CAT, TORTOISE, EAGLE);
    static final Set<Integer> BEASTS = Set.copyOf(TIERS);
    /** Crystal Tree's counter type. */
    static final int CRYSTAL_COUNTER = 0x6;

    /** The opponent's attack under way (attacker, target or null), for Rainbow Ruins' halving. */
    private CardRef attacker, attacked;
    /** Shield Crush was activated by the plan: its target is the opponent's. */
    private boolean crush;
    /** Crystal Promise was activated by the plan: its target is Ruby Carbuncle. */
    private boolean promising;

    CrystalBeastsPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        attacker = null;
        attacked = null;
        crush = false;
        promising = false;
    }

    @Override
    void watchBoard(Board board) {
        for (Message m : board.recent()) {
            if (m instanceof Message.Attack a && a.attacker().controller() != board.seat()) {
                attacker = a.attacker();
                attacked = a.target();
            }
        }
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectChain m -> chain(m, board, below);
            case SelectEffectYesNo m when m.card().code() == PEGASUS -> Optional.of(Answers.yesNo(placeRoom(board)));
            case SelectEffectYesNo m when m.card().code() == RUINS -> Optional.of(Answers.yesNo(halveNow(board)));
            case SelectCard m -> selectCard(m, board);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        boolean main1 = board.myTurn() && board.phase() == MAIN1;
        // 1. Crystal Promise on Ruby Carbuncle, which brings the other Crystal Beasts out of the Spell/Trap Zone (Theo).
        Integer promise = activation(m, PROMISE);
        boolean carbuncleWaits = beastInZones(board, CARBUNCLE) != null;
        if (promise != null && carbuncleWaits && freeMonsterZones(board) > 0 && use("promise")) {
            promising = true;
            return Answers.command(ACTIVATE, promise);
        }
        // 2. Sapphire Pegasus is the summon (Theo: prioritise it).
        Integer pegasus = index(m.summonable(), PEGASUS);
        if (pegasus != null && !normalSummoned && use("pegasus")) return Answers.command(SUMMON, pegasus);
        // 3. Crystal Tree: at 2 counters, or 1 when the Carbuncle it places is what Crystal Promise waits for.
        Integer tree = treeEffect(m);
        if (tree != null && treeNow(board) && use("tree")) return Answers.command(ACTIVATE, tree);
        // 4. Crystal Beacon (Main Phase 1): a Crystal Beast from the Deck, Pegasus first.
        Integer beacon = activation(m, BEACON);
        if (beacon != null && main1 && freeMonsterZones(board) > 0 && use("beacon")) return Answers.command(ACTIVATE, beacon);
        // 5. Crystal Abundance (Main Phase 1) when it clears at least two of theirs and more of theirs than of the bot's.
        Integer abundance = activation(m, ABUNDANCE);
        if (abundance != null && main1 && abundanceWorthIt(board) && use("abundance")) return Answers.command(ACTIVATE, abundance);
        // 6. Shield Crush on a Defense Position monster of theirs (Theo: play it liberally).
        Integer shield = activation(m, SHIELD_CRUSH);
        if (shield != null && main1 && crushTarget(board) != null && use("crush")) {
            crush = true;
            return Answers.command(ACTIVATE, shield);
        }
        Predicate<Activatable> held = a -> a.card().code() == TREE && a.card().location() == LOCATION_SZONE
                || a.card().code() == ABUNDANCE || a.card().code() == BEACON && !main1;
        return Narrow.idle(m, board, below, r -> false, held);
    }

    private static Integer treeEffect(SelectIdleCmd m) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == TREE && c.location() == LOCATION_SZONE) return i;
        }
        return null;
    }

    // ---- Spell/Trap Zones

    /** The bot's empty Spell/Trap Zones (the five, not the Field Zone). */
    static int freeSpellZones(Board board) {
        long used = board.me().fieldSpells().filter(c -> c.location() == LOCATION_SZONE && c.sequence() < 5).count();
        return 5 - (int) used;
    }

    static int freeMonsterZones(Board board) {
        return 5 - (int) board.me().fieldMonsters().filter(c -> c.sequence() < 5).count();
    }

    /** A face-up Crystal Beast of the bot's in its Spell/Trap Zone, by code. */
    static Card beastInZones(Board board, int code) {
        return board.me().fieldSpells().filter(c -> c.faceUp() && c.code() == code && c.location() == LOCATION_SZONE)
                .findFirst().orElse(null);
    }

    static long beastsInZones(Board board) {
        return board.me().fieldSpells().filter(c -> c.faceUp() && BEASTS.contains(c.code()) && c.location() == LOCATION_SZONE).count();
    }

    /**
     * Room to place a Crystal Beast (Theo: don't fill all five zones with monsters, it stops the deck's Spells and
     * Traps): a zone left after it, or nothing in hand that needs one.
     */
    static boolean placeRoom(Board board) {
        int free = freeSpellZones(board);
        boolean spellsInHand = board.me().hand().stream().anyMatch(c -> c.isSpell() && (c.type() & TYPE_FIELD) == 0 || c.isTrap());
        return free >= 2 || free == 1 && !spellsInHand;
    }

    // ---- Crystal Tree (Theo: at 2 counters, space allowing; at 1 when the beast sets up a play)

    static int counters(Card tree) {
        return tree.counters().stream().filter(c -> c.type() == CRYSTAL_COUNTER).mapToInt(Board.Counter::count).sum();
    }

    boolean treeNow(Board board) {
        Card tree = board.me().fieldSpells().filter(c -> c.code() == TREE && c.faceUp()).findFirst().orElse(null);
        if (tree == null) return false;
        int n = counters(tree);
        int room = freeSpellZones(board) + 1;   // the Tree's own zone frees up
        if (n >= 2) return room >= n;
        boolean promiseWaits = hand(board).contains(PROMISE) || board.me().fieldSpells().anyMatch(c -> c.code() == PROMISE);
        return n == 1 && promiseWaits && beastInZones(board, CARBUNCLE) == null;
    }

    // ---- Crystal Abundance, Shield Crush

    /**
     * Crystal Abundance sends every other card on the field to the Graveyard (four of the bot's face-up Crystal Beasts
     * pay for it) and summons a Crystal Beast per card of theirs it sent: worth it with two or more of theirs, more
     * than of the bot's own that go with them.
     */
    static boolean abundanceWorthIt(Board board) {
        if (beastsInZones(board) < 4) return false;
        long theirs = board.opponent().fieldMonsters().count() + board.opponent().fieldSpells().count();
        long mine = board.me().fieldMonsters().count() + board.me().fieldSpells().count() - 4 - 1;
        return theirs >= 2 && theirs > mine;
    }

    /** A Defense Position monster of theirs for Shield Crush: a face-down one, or the highest DEF. */
    static Card crushTarget(Board board) {
        return board.opponent().fieldMonsters().filter(c -> !c.inAttack())
                .max(Comparator.comparingInt((Card c) -> c.faceUp() ? c.defense() : 1_000_000)).orElse(null);
    }

    // ---- Rainbow Ruins: halve the biggest hit only (Theo)

    /** The attack under way deals at least what any of their monsters still to attack would deal, or it's lethal. */
    boolean halveNow(Board board) {
        Card a = attacker == null ? null : board.find(attacker);
        if (a == null) return true;
        Card t = attacked == null ? null : board.find(attacked);
        int damage = a.attack() - (t == null ? 0 : t.inAttack() ? t.attack() : 0);
        if (damage >= board.myLp()) return true;
        int toCome = board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && !attacked(c)
                && !(c.sequence() == a.sequence())).mapToInt(Card::attack).max().orElse(0);
        return damage >= toCome;
    }

    // ---- responses

    /** Sapphire Pegasus's trigger when it comes as a chain prompt: only with room for the beast (Theo). */
    private Optional<byte[]> chain(SelectChain m, Board board, Bot below) {
        Integer peg = chainIndex(m.chains(), PEGASUS);
        if (peg == null || m.forced()) return Optional.empty();
        if (placeRoom(board)) return Optional.of(Answers.index(peg));
        return Optional.of(Narrow.chain(m, board, below, a -> a.card().code() == PEGASUS));
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        List<CardRef> options = m.cards();
        if (crush) {
            Card t = crushTarget(board);
            crush = false;
            if (t != null) {
                int i = indexOf(options, t.controller(), t.location(), t.sequence());
                if (i >= 0) return pick(i);
            }
        }
        // Crystal Promise (or Rainbow Ruins) bringing a beast out of the zones: Ruby Carbuncle whenever it's there (Theo).
        boolean fromZones = m.max() == 1 && options.stream().allMatch(r -> r.controller() == board.seat()
                && r.location() == LOCATION_SZONE && BEASTS.contains(r.code()));
        if ((promising || fromZones) && options.stream().anyMatch(r -> r.code() == CARBUNCLE && r.location() == LOCATION_SZONE)) {
            promising = false;
            return first(options, List.of(CARBUNCLE));
        }
        Integer top = myChainTop(board);
        if (top == null) return Optional.empty();
        if (top == PEGASUS || top == TREE) {
            if (m.min() > 1) return Optional.empty();
            return placement(options, board);
        }
        if (top == BEACON) return first(options, List.of(PEGASUS, CARBUNCLE, TIGER, MAMMOTH, CAT, TORTOISE, EAGLE));
        return Optional.empty();
    }

    /**
     * The Crystal Beast to place (Pegasus, Crystal Tree): Carbuncle while Crystal Promise waits for it; otherwise a name
     * the bot has on neither the field nor in the Graveyard yet (Rainbow Dragon counts seven), by Theo's tiers; from
     * the Deck first, then the Graveyard, the hand last.
     */
    Optional<byte[]> placement(List<CardRef> options, Board board) {
        Set<Integer> have = new HashSet<>();
        Stream.concat(Stream.concat(board.me().fieldMonsters(), board.me().fieldSpells()), board.me().graveyard().stream())
                .filter(c -> BEASTS.contains(c.code())).forEach(c -> have.add(c.code()));
        boolean promiseWaits = hand(board).contains(PROMISE) && beastInZones(board, CARBUNCLE) == null;
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            int tier = TIERS.indexOf(r.code());
            if (tier < 0) continue;
            int rank = (r.code() == CARBUNCLE && promiseWaits ? 0 : 1_000) + (have.contains(r.code()) ? 100 : 0) + tier * 10
                    + (r.location() == LOCATION_DECK ? 0 : r.location() == LOCATION_GRAVE ? 1 : 2);
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best < 0 ? Optional.empty() : pick(best);
    }
}
