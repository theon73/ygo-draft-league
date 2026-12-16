package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The tier 3 coverage review (YGO-181, docs/bot-card-rules.md, "Coverage review: tier 3"): Theo's decisions on the 88
 * Gauntlet tier 3 cards the coverage report found on the generic fallback, all as recommended (2026-12-14).
 * {@link CoverageRules} holds the table of passcodes and asks here for the groups this ticket added: the support
 * cards (2), the locks it added (3), the position and attack stoppers (4), the battle responses (5), the Trap
 * monsters (6) and the effects with a sacrifice (7). Group 1 keeps the generic play, group 8 is never used, and the
 * summon spells of group 6 share YGO-145's summon rule in {@link CoverageRules}.
 * <p>
 * The bot can't see its own deck list, so the locks count the cards each side has shown: the bot's hand, field,
 * Graveyard and banished cards against the opponent's field, Graveyard and banished cards. The bot sees more of its
 * own, so the comparison leans toward not locking.
 */
final class CoverageTier3 {

    // Group 2: support cards.
    static final int A_LEGENDARY_OCEAN = 295517, NECROVALLEY = 47355498, RAINBOW_RUINS = 34487429,
            HARPIES_HUNTING_GROUND = 75782277, PANDEMONIUM = 94585852, ANCIENT_GEAR_CASTLE = 92001300,
            FRONTLINE_BASE = 46181000, SIX_SAMURAI_UNITED = 72345736;
    // Group 3: locks.
    static final int STUMBLING = 34646691, VENGEFUL_BOG_SPIRIT = 95220856, THE_DARK_DOOR = 30606547,
            MACRO_COSMOS = 30241314, DIMENSIONAL_FISSURE = 81674782, MASK_OF_RESTRICT = 29549364, ROYAL_COMMAND = 33950246,
            CHAIN_BURST = 48276469, CURSE_OF_DARKNESS = CardRules.CURSE_OF_DARKNESS, CHAIN_ENERGY = 79323590,
            DARK_SNAKE_SYNDROME = 47233801, FIELD_BARRIER = 7153114;
    // Group 4: position and attack stoppers.
    static final int SWORDS_OF_CONCEALING_LIGHT = 12923641, WINDSTORM_OF_ETAQUA = 59744639, BLIZZARD_DRAGON = 61802346,
            NIGHTMARE_WHEEL = 54704216, THUNDER_OF_RULER = 91781589, EARTHQUAKE = 82828051, CURSE_OF_ANUBIS = 66742250,
            FINAL_ATTACK_ORDERS = 52503575;
    // Group 5: battle responses.
    static final int CALL_OF_THE_EARTHBOUND = 65743242, DIMENSION_WALL = 67095270, MAGICAL_HATS = 81210420,
            A_HERO_EMERGES = 21597117, RAINBOW_LIFE = 34002992, METEORAIN = 64274292, DAMAGE_CONDENSER = 28378427;
    // Group 6: Trap monsters.
    static final int EMBODIMENT_OF_APOPHIS = 28649820, STRONGHOLD = 13955608, CYBER_SHADOW_GARDNA = 90440725;
    // Group 7: effects with a sacrifice.
    static final int WICKED_ERASER = 57793869, ORDER_TO_CHARGE = 78986941, RAVIEL = 69890967, TEMPEST = 83121692,
            ALLURE_OF_DARKNESS = 1475311, COMMON_CHARITY = 40465719, FEATHER_OF_THE_PHOENIX = 49140998,
            MAGICAL_MALLET = 85852291, GEAR_GOLEM = 30190809, BLIND_DESTRUCTION = 32015116,
            BOTTOMLESS_SHIFTING_SAND = 76532077, DORA_OF_FATE = 67464807, DOUBLE_SPELL = 24096228;

    /** Dimension Wall's least damage worth reflecting (Theo, 2026-12-14). */
    static final int DIMENSION_WALL_DAMAGE = 1000;
    /** Rainbow Life's least damage worth turning into LP, besides lethal damage (it costs a discard). */
    static final int RAINBOW_LIFE_DAMAGE = 2000;
    /** Thunder of Ruler: their attacks must cost the bot this much (as Fires of Doomsday's block). */
    static final int THUNDER_OF_RULER_COST = CoverageRules.FIRES_BLOCK;
    static final int GEAR_GOLEM_LP = 800, NIGHTMARE_WHEEL_BURN = 500;

    private static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_FIELD = CardRules.TYPE_FIELD;
    private static final int ATTRIBUTE_DARK = 0x20;

    private final CardRules rules;
    private final Values values;

    CoverageTier3(CardRules rules) {
        this.rules = rules;
        this.values = rules.values();
    }

    /** A pick for a cost prompt that comes before the effect's own target (Elemental HERO Tempest), or null. */
    CardRef costPick;
    private CardRef plannedCostPick;

    /** The bot activates the card it just judged: keep its cost pick. */
    void commit() {
        costPick = plannedCostPick;
        plannedCostPick = null;
    }

    // ---- 2. support cards

    /**
     * Field Spells and archetype supports (group 2): placed whenever, but a Field Spell never over the bot's own
     * face-up one. Six Samurai United is sent for its draws at 2 Bushido Counters, or at 1 when the opponent's chain
     * link is about to destroy it; Frontline Base's summon is the summon rule ({@link CoverageRules}).
     */
    CardRules.Verdict support(Activatable a, Board board, boolean effect) {
        int code = a.card().code();
        if (effect && code == SIX_SAMURAI_UNITED) {
            Card self = board.find(a.card());
            int counters = self == null ? 0 : self.counters().stream().mapToInt(Board.Counter::count).sum();
            List<CardRef> targets = CardRules.lastLinkTargets(board);
            boolean threatened = targets != null && targets.stream().anyMatch(r -> sameRef(r, a.card()));
            if (counters >= 2 || counters >= 1 && threatened) return new CardRules.Verdict(counters * Values.CARD, null, "draws " + counters);
            return CardRules.Verdict.no("waits for a second Bushido Counter");
        }
        if (effect) return new CardRules.Verdict(1, null, "its effect, whenever offered");
        if (isField(a, board) && ownFieldSpell(board)) return CardRules.Verdict.no("never over the bot's own Field Spell");
        return new CardRules.Verdict(1, null, "placed whenever");
    }

    private boolean isField(Activatable a, Board board) {
        Card c = board.find(a.card());
        return c != null && (c.type() & TYPE_FIELD) != 0;
    }

    /** Whether the bot has a face-up Field Spell (the Field Zone). */
    static boolean ownFieldSpell(Board board) {
        return board.me().fieldSpells().anyMatch(c -> c.faceUp() && (c.sequence() == 5 || (c.type() & TYPE_FIELD) != 0));
    }

    // ---- 3. locks

    /**
     * The locks this ticket added (group 3), played only when they cost the opponent more than the bot. Null for a lock
     * that isn't one of them (YGO-145's are judged in {@link CoverageRules}).
     */
    CardRules.Verdict lock(Activatable a, Board board) {
        int code = a.card().code();
        Card self = board.find(a.card());
        return switch (code) {
            case STUMBLING, VENGEFUL_BOG_SPIRIT -> summonLock(board);
            case THE_DARK_DOOR -> darkDoor(board);
            case MACRO_COSMOS, DIMENSIONAL_FISSURE -> counted(shown(board.opponent(), false), shown(board.me(), true), self,
                    this::usesGraveyard, "cards that use the Graveyard");
            case MASK_OF_RESTRICT -> counted(shown(board.opponent(), false), shown(board.me(), true), self,
                    this::tributes, "Tribute Summons and Tribute costs");
            case ROYAL_COMMAND -> royalCommand(board, self);
            case CHAIN_BURST -> counted(withSetCards(board.opponent()), shown(board.me(), true), self, Card::isTrap, "Traps");
            case CURSE_OF_DARKNESS -> counted(shown(board.opponent(), false), shown(board.me(), true), self, Card::isSpell, "Spells");
            case CHAIN_ENERGY -> board.myLp() > board.opponentLp() && board.me().hand().size() - 1 < board.opponent().handCount()
                    ? new CardRules.Verdict(1, null, "ahead on LP with the smaller hand")
                    : CardRules.Verdict.no("only ahead on LP with the smaller hand");
            case DARK_SNAKE_SYNDROME -> board.myLp() > board.opponentLp()
                    ? new CardRules.Verdict(1, null, "ahead on LP: the same damage ends the duel in the bot's favour")
                    : CardRules.Verdict.no("only while ahead on LP");
            case FIELD_BARRIER -> ownFieldSpell(board) ? new CardRules.Verdict(1, null, "keeps the bot's Field Spell")
                    : CardRules.Verdict.no("no Field Spell of the bot's to keep");
            default -> null;
        };
    }

    /** The card codes a lock counts on a side: its cards the bot can see. */
    static List<Card> shown(Side side, boolean own) {
        List<Card> out = new ArrayList<>();
        side.fieldMonsters().filter(c -> c.known() && c.code() != 0).forEach(out::add);
        side.fieldSpells().filter(c -> c.known() && c.code() != 0).forEach(out::add);
        if (own) out.addAll(side.hand());
        out.addAll(side.graveyard());
        out.addAll(side.banished());
        return out;
    }

    /** The opponent's shown cards plus their Set Spells and Traps, counted as Traps (Chain Burst). */
    private static List<Card> withSetCards(Side side) {
        List<Card> out = shown(side, false);
        side.spells().stream().limit(5).filter(c -> c != null && !c.faceUp() && !c.known())
                .forEach(c -> out.add(new Card(0, c.controller(), c.location(), c.sequence(), c.position(), false, TYPE_TRAP, 0, 0, 0, 0, 0)));
        return out;
    }

    /** A lock by counts: the opponent's cards it stops against the bot's (the lock itself not counted). */
    private CardRules.Verdict counted(List<Card> theirs, List<Card> mine, Card self, java.util.function.Predicate<Card> stops, String what) {
        long t = theirs.stream().filter(stops).count();
        long m = mine.stream().filter(c -> self == null || !CardRules.same(c, self)).filter(stops).count();
        return t > m ? new CardRules.Verdict((int) (t - m) * Values.CARD, null, t + " of their " + what + " against " + m)
                : CardRules.Verdict.no(t + " of their " + what + " against " + m + " of the bot's");
    }

    /** Macro Cosmos and Dimensional Fissure stop it: an effect from or into the Graveyard (revival, floaters). */
    boolean usesGraveyard(Card c) {
        if (c.code() == 0) return false;
        return values.tags().effects(c.code()).stream().anyMatch(e -> e.zone() != null && e.zone().contains("grave")
                || e.when().contains("to-grave") || e.when().contains("destroyed"));
    }

    /** Mask of Restrict stops it: a monster that needs Tributes, or an effect that Tributes. */
    boolean tributes(Card c) {
        if (c.code() == 0) return false;
        if (c.isMonster() && c.level() >= 5 && (c.type() & (0x40 | 0x80 | 0x2000 | 0x800000)) == 0) return true;
        return values.tags().effects(c.code()).stream().anyMatch(e -> e.tributes() > 0);
    }

    /**
     * Stumbling and Vengeful Bog Spirit stop the monsters summoned from then on (into Defense Position; no attack the
     * turn they're summoned), so they cost the side that relies on new summons: played once the bot's own summon is
     * done (Main Phase 2, or after its Normal Summon), when it has more monsters on the field than the opponent.
     */
    private CardRules.Verdict summonLock(Board board) {
        if (!board.myTurn()) return CardRules.Verdict.no("in the bot's turn");
        if (board.phase() != MAIN2 && !rules.normalSummonUsed) return CardRules.Verdict.no("after the bot's own summon");
        long mine = board.me().fieldMonsters().filter(Card::faceUp).count(), theirs = board.opponent().fieldMonsters().count();
        return mine > theirs ? new CardRules.Verdict((int) (mine - theirs) * Values.CARD, null, "the bot's field is set, theirs isn't")
                : CardRules.Verdict.no(mine + " monsters against their " + theirs);
    }

    /**
     * The Dark Door: one attack per Battle Phase. Their attacks it stops (all of them, less their best one) against the
     * bot's (its battles, less its best one), played once the bot's own attacks are done.
     */
    private CardRules.Verdict darkDoor(Board board) {
        if (!board.myTurn() || board.phase() == MAIN1 && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack()) && board.turn() > 1)
            return CardRules.Verdict.no("after the bot's attacks");
        List<Card> theirs = board.opponent().fieldMonsters().toList(), mine = board.me().fieldMonsters().toList();
        int all = values.attacksCost(theirs, mine, board.myLp());
        int one = theirs.stream().mapToInt(t -> values.attacksCost(List.of(t), mine, board.myLp())).max().orElse(0);
        List<Integer> attackers = mine.stream().filter(c -> c.faceUp()).map(c -> Math.max(c.attack(), 0)).toList();
        int mineAll = values.battleGain(attackers, theirs, board, rules::punishesAttack);
        int mineOne = attackers.stream().mapToInt(x -> values.battleGain(List.of(x), theirs, board, rules::punishesAttack)).max().orElse(0);
        int net = (all - one) - (mineAll - mineOne);
        return net > 0 ? new CardRules.Verdict(net, null, "stops more of their attacks than the bot's")
                : CardRules.Verdict.no("stops " + net + " net");
    }

    /** Royal Command: flip effects. Their face-down monsters and shown flip monsters against the bot's. */
    private CardRules.Verdict royalCommand(Board board, Card self) {
        long theirs = board.opponent().fieldMonsters().filter(c -> !c.faceUp()).count()
                + shown(board.opponent(), false).stream().filter(c -> c.faceUp() || c.location() != LOCATION_MZONE)
                .filter(c -> rules.isFlipMonster(c.code())).count();
        long mine = shown(board.me(), true).stream().filter(c -> c.code() != 0 && rules.isFlipMonster(c.code())).count();
        return theirs > mine ? new CardRules.Verdict((int) (theirs - mine) * Values.CARD, null, theirs + " flips of theirs against " + mine)
                : CardRules.Verdict.no(theirs + " flips of theirs against " + mine + " of the bot's");
    }

    // ---- 4. position and attack stoppers

    /**
     * Position and attack stoppers (group 4), by rule 17's value test: what the change wins in the bot's battles this
     * turn (Main Phase 1) or stops of their attacks, less the card. The cards that hit both sides (Earthquake, Curse of
     * Anubis, Final Attack Orders) by the net change.
     */
    CardRules.Verdict position(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        boolean effect = a.card().location() == LOCATION_MZONE;
        Card[] attack = CoverageRules.theirAttack(board);
        return switch (code) {
            case SWORDS_OF_CONCEALING_LIGHT -> mainOnly(board, swing(board, theirs -> faceDownDefense(theirs), null, true) - Values.CARD,
                    "their monsters face-down for two turns");
            case WINDSTORM_OF_ETAQUA -> {
                if (attack != null) yield stopping(swing(board, CoverageTier3::switched, null, false) - Values.CARD, "turns their attackers");
                yield response ? CardRules.Verdict.no("on their attack, or in the bot's Main Phase 1")
                        : main1(board, swing(board, CoverageTier3::switched, null, false) - Values.CARD, "opens battles");
            }
            case EARTHQUAKE -> main1(board, swing(board, CoverageTier3::toDefense, null, false) - Values.CARD, "their monsters to Defense Position");
            case CURSE_OF_ANUBIS -> {
                if (attack != null) yield stopping(swing(board, CoverageTier3::anubis, CoverageTier3::anubis, false) - Values.CARD,
                        "their Effect Monsters to Defense Position");
                yield response ? CardRules.Verdict.no("on their attack, or in the bot's Main Phase 1")
                        : main1(board, swing(board, CoverageTier3::anubis, CoverageTier3::anubis, false) - Values.CARD, "their Effect Monsters at 0 DEF");
            }
            case FINAL_ATTACK_ORDERS -> response ? CardRules.Verdict.no("in the bot's Main Phase 1")
                    : main1(board, swing(board, CoverageTier3::toAttack, CoverageTier3::toAttack, true) - Values.CARD, "every monster to Attack Position");
            case BLIZZARD_DRAGON -> effect && board.myTurn() ? stopOne(board, 0, false) : CardRules.Verdict.no("in the bot's Main Phase");
            case NIGHTMARE_WHEEL -> {
                if (attack != null) {
                    int stops = rules.attackCost(attack[0], attack[1], board);
                    yield stops + NIGHTMARE_WHEEL_BURN - Values.CARD > 0
                            ? new CardRules.Verdict(stops + NIGHTMARE_WHEEL_BURN - Values.CARD, attack[0].ref(), "locks the attacker")
                            : CardRules.Verdict.no("the attack costs " + stops);
                }
                yield board.myTurn() && !response ? stopOne(board, NIGHTMARE_WHEEL_BURN - Values.CARD, true)
                        : CardRules.Verdict.no("on their attack, or in the bot's Main Phase");
            }
            case THUNDER_OF_RULER -> {
                if (board.myTurn() || board.phase() != STANDBY) yield CardRules.Verdict.no("at their Standby Phase");
                int cost = values.attacksCost(board.opponent().fieldMonsters().toList(), board.me().fieldMonsters().toList(), board.myLp());
                yield cost >= THUNDER_OF_RULER_COST ? new CardRules.Verdict(cost - Values.CARD, null, "their attacks would cost " + cost)
                        : CardRules.Verdict.no("their attacks would cost " + cost);
            }
            default -> CardRules.Verdict.no("not a stopper");
        };
    }

    private CardRules.Verdict mainOnly(Board board, int gain, String why) {
        if (!board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2) return CardRules.Verdict.no("in the bot's Main Phase");
        return gain > 0 ? new CardRules.Verdict(gain, null, why) : CardRules.Verdict.no("worth " + gain);
    }

    private static CardRules.Verdict main1(Board board, int gain, String why) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return CardRules.Verdict.no("in the bot's Main Phase 1");
        return gain > 0 ? new CardRules.Verdict(gain, null, why) : CardRules.Verdict.no("worth " + gain);
    }

    private static CardRules.Verdict stopping(int gain, String why) {
        return gain > 0 ? new CardRules.Verdict(gain, null, why) : CardRules.Verdict.no("worth " + gain);
    }

    /**
     * What changing positions is worth to the bot: the bot's battles this turn (only in its Main Phase 1) and the
     * opponent's attacks, before and after. {@code theirs} and {@code mine} change each side's face-up monsters (null:
     * unchanged). {@code lasting}: the change holds into their next turn (they can't change positions back), so their
     * next attacks count too; else only their attacks still to come this turn (on their turn).
     */
    int swing(Board board, UnaryOperator<Card> theirs, UnaryOperator<Card> mine, boolean lasting) {
        return swing(board, theirs, mine, lasting, false);
    }

    /**
     * {@link #swing}, with the bot's battles counted before its Main Phase 1 too ({@code battlesAhead}: Curse of Fiend in
     * the Standby Phase, YGO-182).
     */
    int swing(Board board, UnaryOperator<Card> theirs, UnaryOperator<Card> mine, boolean lasting, boolean battlesAhead) {
        List<Card> t0 = board.opponent().fieldMonsters().toList(), m0 = board.me().fieldMonsters().toList();
        List<Card> t1 = t0.stream().map(c -> c.faceUp() ? theirs.apply(c) : c).toList();
        List<Card> m1 = mine == null ? m0 : m0.stream().map(c -> c.faceUp() ? mine.apply(c) : c).toList();
        int gain = 0;
        if (board.myTurn() && (board.phase() == MAIN1 || battlesAhead && board.phase() < MAIN1) && board.turn() > 1) {
            List<Integer> before = m0.stream().filter(c -> c.faceUp() && c.inAttack()).map(Card::attack).toList();
            // The bot turns its own monsters back to Attack Position where it may (the idle loop does), except those
            // locked by the change (Curse of Anubis): they're the ones that changed and stay in Defense.
            List<Integer> after = (mine == null ? m0 : m1).stream().filter(c -> c.faceUp() && c.inAttack()).map(Card::attack).toList();
            gain += battleGain(after, t0, t1, board) - battleGain(before, t0, t0, board);
        }
        if (!board.myTurn() || lasting) gain += values.attacksCost(t0, m0, board.myLp()) - values.attacksCost(t1, m1, board.myLp());
        return gain;
    }

    /**
     * {@link Values#battleGain} with the opponent's monsters changed: each is beaten by its stat in {@code after}, but
     * worth what it was in {@code before} (same order), since it goes back to its position on their turn (YGO-181: an
     * Attack Position 2500 forced into Defense with 1000 DEF is still a 2500 to destroy, not a 1000).
     */
    private int battleGain(List<Integer> attackers, List<Card> before, List<Card> after, Board board) {
        List<Integer> atk = new ArrayList<>(attackers);
        atk.sort(Comparator.reverseOrder());
        List<Integer> left = new ArrayList<>();
        for (int i = 0; i < after.size(); i++) left.add(i);
        int gain = 0, direct = 0;
        for (int a : atk) {
            if (left.isEmpty()) {
                direct += a;
                continue;
            }
            Integer best = null;
            for (int i : left) {
                Card t = after.get(i);
                if (rules.punishesAttack(t)) continue;
                if (a > values.statToBeat(t) && (best == null || values.worth(before.get(i), board) > values.worth(before.get(best), board))) best = i;
            }
            if (best != null) {
                gain += values.worth(before.get(best), board);
                left.remove(best);
            }
        }
        if (direct >= board.opponentLp()) return Values.LETHAL;
        return gain + direct;
    }

    /**
     * Blizzard Dragon and Nightmare Wheel: their monster whose attacks cost the bot most, stopped. {@code extra} is added
     * to the gain (Nightmare Wheel's burn less the card). The target is the verdict's.
     */
    private CardRules.Verdict stopOne(Board board, int extra, boolean mainPhase) {
        if (mainPhase && board.phase() != MAIN1 && board.phase() != MAIN2) return CardRules.Verdict.no("in the bot's Main Phase");
        List<Card> theirs = board.opponent().fieldMonsters().toList(), mine = board.me().fieldMonsters().toList();
        int all = values.attacksCost(theirs, mine, board.myLp());
        CardRules.Verdict best = CardRules.Verdict.no("stops nothing");
        for (Card t : theirs) {
            if (!t.faceUp()) continue;
            List<Card> rest = theirs.stream().filter(c -> !CardRules.same(c, t)).toList();
            int gain = all - values.attacksCost(rest, mine, board.myLp()) + extra;
            if (gain > best.gain()) best = new CardRules.Verdict(gain, t.ref(), "stops their " + t.attack());
        }
        return best;
    }

    static Card withPosition(Card c, int position) {
        return new Card(c.code(), c.controller(), c.location(), c.sequence(), position, c.known(), c.type(), c.level(),
                c.attribute(), c.race(), c.attack(), c.defense(), c.counters(), c.equippedTo(), c.targets(), c.turnCounter());
    }

    private static Card faceDownDefense(Card c) {
        // Remembered, so judged by its known DEF: face-up Defense stands in for it.
        return withPosition(c, POS_FACEUP_DEFENSE);
    }

    private static Card switched(Card c) {
        return withPosition(c, c.inAttack() ? POS_FACEUP_DEFENSE : POS_FACEUP_ATTACK);
    }

    private static Card toDefense(Card c) {
        return withPosition(c, POS_FACEUP_DEFENSE);
    }

    private static Card toAttack(Card c) {
        return withPosition(c, POS_FACEUP_ATTACK);
    }

    /** Curse of Anubis: an Effect Monster to Defense Position at 0 DEF; others unchanged. */
    private static Card anubis(Card c) {
        if ((c.type() & TYPE_EFFECT) == 0) return c;
        return new Card(c.code(), c.controller(), c.location(), c.sequence(), POS_FACEUP_DEFENSE, c.known(), c.type(), c.level(),
                c.attribute(), c.race(), c.attack(), 0, c.counters(), c.equippedTo(), c.targets(), c.turnCounter());
    }

    // ---- 5. battle responses

    /** Battle responses (group 5), each at its moment. */
    CardRules.Verdict battle(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        if (code == METEORAIN) return meteorain(board);
        if (code == DAMAGE_CONDENSER) return damageCondenser(board);
        Card[] attack = CoverageRules.theirAttack(board);
        if (!response || attack == null) return CardRules.Verdict.no("on the opponent's attack");
        Card attacker = attack[0], target = attack[1];
        int cost = rules.attackCost(attacker, target, board);
        int damage = damage(attacker, target);
        return switch (code) {
            case CALL_OF_THE_EARTHBOUND -> redirect(attacker, target, board);
            case DIMENSION_WALL -> damage >= DIMENSION_WALL_DAMAGE
                    ? new CardRules.Verdict(Math.min(Values.LETHAL, 2 * damage) - Values.CARD, null, "reflects " + damage)
                    : CardRules.Verdict.no("only " + damage + " damage");
            case MAGICAL_HATS -> target != null && cost > 0
                    ? new CardRules.Verdict(Math.max(1, cost * 2 / 3 - Values.CARD), null, "hides the monster it would destroy")
                    : CardRules.Verdict.no("doesn't destroy a monster of the bot's");
            case A_HERO_EMERGES -> heroEmerges(attacker, cost, board);
            case RAINBOW_LIFE -> {
                if (board.me().hand().isEmpty()) yield CardRules.Verdict.no("no card to discard");
                yield damage >= board.myLp() || damage >= RAINBOW_LIFE_DAMAGE
                        ? new CardRules.Verdict(Math.min(Values.LETHAL, 2 * damage) - 2 * Values.CARD, null, "turns " + damage + " into LP")
                        : CardRules.Verdict.no("only " + damage + " damage");
            }
            default -> CardRules.Verdict.no("not a battle response");
        };
    }

    /**
     * Call of the Earthbound (and Shift, YGO-182): the attack redirected to the bot's monster where it costs least, the
     * attacker's loss in battle counted, when that's less than it costs now.
     */
    CardRules.Verdict redirect(Card attacker, Card target, Board board) {
        int cost = rules.attackCost(attacker, target, board);
        Card best = null;
        int now = cost - (target == null ? 0 : battleWin(attacker, target, board));
        int bestCost = now;
        for (Card m : board.me().fieldMonsters().toList()) {
            if (target != null && CardRules.same(m, target)) continue;
            int c = rules.attackCost(attacker, m, board) - battleWin(attacker, m, board);
            if (c < bestCost) {
                best = m;
                bestCost = c;
            }
        }
        return best == null ? CardRules.Verdict.no("no better target for the attack")
                : new CardRules.Verdict(now - bestCost, best.ref(), "redirects the attack");
    }

    /** The battle damage an attack would deal the bot. */
    private static int damage(Card attacker, Card target) {
        if (target == null) return attacker.attack();
        return target.faceUp() && target.inAttack() ? Math.max(0, attacker.attack() - target.attack()) : 0;
    }

    /** What the bot wins when {@code attacker} runs into {@code m}: the attacker, when {@code m} beats it. */
    private int battleWin(Card attacker, Card m, Board board) {
        if (!m.faceUp()) return 0;
        int stat = m.inAttack() ? m.attack() : m.defense();
        return stat > attacker.attack() && m.inAttack() ? values.worth(attacker, board) : 0;
    }

    /** A Hero Emerges: on an attack that costs the bot, when most of the hand is monsters that would stop it. */
    private CardRules.Verdict heroEmerges(Card attacker, int cost, Board board) {
        if (cost <= 0) return CardRules.Verdict.no("the attack costs nothing");
        List<Card> hand = board.me().hand();
        if (hand.isEmpty()) return CardRules.Verdict.no("an empty hand");
        long stoppers = hand.stream().filter(c -> c.isMonster() && Math.max(c.attack(), c.defense()) >= attacker.attack()).count();
        return stoppers * 2 > hand.size() ? new CardRules.Verdict(1, null, stoppers + " of " + hand.size() + " cards stop it")
                : CardRules.Verdict.no("only " + stoppers + " of " + hand.size() + " cards stop it");
    }

    /**
     * Meteorain as a battle trick (rule 7): in the bot's Main Phase 1, when the piercing damage its attackers can deal
     * this turn (each against a Defense Position monster it beats) is worth more than the card, or is lethal.
     */
    private CardRules.Verdict meteorain(Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return CardRules.Verdict.no("in the bot's Main Phase 1");
        List<Card> defenders = new ArrayList<>(board.opponent().fieldMonsters().filter(c -> c.faceUp() && !c.inAttack()).toList());
        int pierce = 0;
        for (Card a : board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                .sorted(Comparator.comparingInt(Card::attack).reversed()).toList()) {
            Card best = defenders.stream().filter(d -> a.attack() > d.defense()).min(Comparator.comparingInt(Card::defense)).orElse(null);
            if (best == null) continue;
            pierce += a.attack() - best.defense();
            defenders.remove(best);
        }
        if (pierce >= board.opponentLp()) return new CardRules.Verdict(Values.LETHAL, null, "piercing damage is lethal");
        return pierce > Values.CARD ? new CardRules.Verdict(pierce - Values.CARD, null, "pierces for " + pierce)
                : CardRules.Verdict.no("pierces for " + pierce);
    }

    /**
     * Damage Condenser: on battle damage, a monster from the deck with at most that ATK, for a discard. The deck is
     * hidden from the bot, but the card is only offered when it holds one; taken as the damage's worth, at most an
     * unseen deck monster's, against the hand's least valuable card.
     */
    private CardRules.Verdict damageCondenser(Board board) {
        int damage = 0;
        for (Message m : board.recent())
            if (m instanceof Message.LifePoints lp && lp.type() == Message.MSG_DAMAGE && lp.player() == board.seat()) damage = lp.amount();
        if (damage <= 0) return CardRules.Verdict.no("no battle damage");
        int least = board.me().hand().stream().mapToInt(c -> c.isMonster() ? Math.max(c.attack(), c.defense()) : Values.CARD).min().orElse(-1);
        if (least < 0) return CardRules.Verdict.no("no card to discard");
        int body = Math.min(damage, CoverageRules.UNSEEN_DECK_MONSTER);
        return body > least ? new CardRules.Verdict(body - least, null, "a " + body + " for a card worth " + least)
                : CardRules.Verdict.no("a " + body + " isn't worth the discard");
    }

    // ---- 6. Trap monsters

    /**
     * Trap monsters (group 6), on the opponent's turn: as blockers on a direct attack, or at their End Phase as a Tribute
     * for the bot's turn. Cyber Shadow Gardna is only offered in their Main Phase: used there when they have a monster
     * that can attack.
     */
    CardRules.Verdict trapMonster(Activatable a, Board board) {
        if (board.myTurn()) return CardRules.Verdict.no("on the opponent's turn");
        if (board.me().fieldMonsters().count() >= 5) return CardRules.Verdict.no("no free Monster Zone");
        if (a.card().code() == CYBER_SHADOW_GARDNA) {
            boolean attackers = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
            return attackers ? new CardRules.Verdict(1, null, "copies their attacker's stats") : CardRules.Verdict.no("nothing of theirs to attack");
        }
        Card[] attack = CoverageRules.theirAttack(board);
        if (attack != null) {
            if (attack[1] != null) return CardRules.Verdict.no("not on a direct attack");
            int cost = rules.attackCost(attack[0], null, board);
            return cost > 0 ? new CardRules.Verdict(cost, null, "blocks the direct attack") : CardRules.Verdict.no("a harmless attack");
        }
        if (board.phase() != END) return CardRules.Verdict.no("on a direct attack, or at their End Phase");
        long mine = board.me().fieldMonsters().count();
        boolean wantsTributes = board.me().hand().stream().anyMatch(c -> c.isMonster() && c.level() >= 5
                && (c.type() & (0x40 | 0x80)) == 0 && mine < (c.level() >= 7 ? 2 : 1));
        return wantsTributes ? new CardRules.Verdict(1, null, "a Tribute for the bot's turn") : CardRules.Verdict.no("no Tribute wanted");
    }

    // ---- 7. effects with a sacrifice

    /** Effects with a sacrifice (group 7), each judged by the family rule it belongs to, the sacrifice its cost. */
    CardRules.Verdict sacrifice(Activatable a, Board board, boolean response) {
        int code = a.card().code();
        Card source = board.find(a.card());
        boolean main = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        boolean theirEnd = !board.myTurn() && board.phase() == END;
        return switch (code) {
            case WICKED_ERASER -> {
                if (!main || source == null) yield CardRules.Verdict.no("in the bot's Main Phase");
                // Destroying itself sends it to the Graveyard: every card on the field is destroyed (rule 1).
                CardRules.Verdict v = rules.removal(wipe(), source, false, null, board);
                int gain = v.gain() - values.value(source);
                yield gain > 0 || v.why().startsWith("desperation") ? new CardRules.Verdict(Math.max(1, gain), null, "a board wipe: " + v.why())
                        : CardRules.Verdict.no("a board wipe that doesn't pay: " + v.why());
            }
            case ORDER_TO_CHARGE -> {
                if (!main) yield CardRules.Verdict.no("in the bot's Main Phase");
                Card fodder = board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_NORMAL) != 0 && !Values.isToken(c))
                        .min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
                if (fodder == null) yield CardRules.Verdict.no("no Normal Monster to Tribute");
                CardRules.Verdict v = rules.removal(destroyOne(), source, true, null, board);
                int gain = v.gain() - rules.tributeValue(fodder);
                yield gain > 0 ? new CardRules.Verdict(gain, v.target(), "removal for a " + fodder.attack() + " Normal Monster")
                        : CardRules.Verdict.no("not worth its Tribute: " + v.why());
            }
            case RAVIEL -> raviel(source, board);
            case TEMPEST -> tempest(source, board);
            case ALLURE_OF_DARKNESS, COMMON_CHARITY -> {
                if (!main && !(response && theirEnd)) yield CardRules.Verdict.no("in the bot's Main Phase, or at their End Phase");
                boolean dark = code == ALLURE_OF_DARKNESS;
                boolean banishable = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card()))
                        .anyMatch(c -> c.isMonster() && (dark ? (c.attribute() & ATTRIBUTE_DARK) != 0 : (c.type() & TYPE_NORMAL) != 0 && (c.type() & TYPE_EFFECT) == 0));
                if (!banishable) yield CardRules.Verdict.no(dark ? "no DARK monster in hand to banish" : "no Normal Monster in hand to banish");
                yield rules.effectOf(a, board).map(e -> rules.drawSearch(e, board)).orElse(CardRules.Verdict.no("untagged"));
            }
            case FEATHER_OF_THE_PHOENIX -> {
                if (!main) yield CardRules.Verdict.no("in the bot's Main Phase");
                int best = board.me().graveyard().stream().mapToInt(c -> graveWorth(c, board)).max().orElse(0);
                int least = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card()))
                        .mapToInt(this::handWorth).min().orElse(Integer.MAX_VALUE);
                yield least != Integer.MAX_VALUE && best > least ? new CardRules.Verdict(best - least, null, "returns " + best + " for a card worth " + least)
                        : CardRules.Verdict.no("nothing in the Graveyard worth more than the discard");
            }
            case MAGICAL_MALLET -> {
                if (!main) yield CardRules.Verdict.no("in the bot's Main Phase");
                Card dead = board.me().hand().stream().filter(c -> !sameRef(c.ref(), a.card())).filter(c -> dead(c, board))
                        .findFirst().orElse(null);
                if (dead == null) yield CardRules.Verdict.no("no card in hand it can't use soon");
                if (board.me().deckCount() < 1) yield CardRules.Verdict.no("an empty deck");
                yield new CardRules.Verdict(1, dead.ref(), "shuffles back a card it can't use soon");
            }
            case GEAR_GOLEM -> {
                if (!board.myTurn() || board.phase() != MAIN1 || source == null || !source.faceUp() || !source.inAttack())
                    yield CardRules.Verdict.no("in Main Phase 1, in Attack Position");
                boolean lethal = source.attack() >= board.opponentLp() && board.myLp() > GEAR_GOLEM_LP;
                yield lethal ? new CardRules.Verdict(Values.LETHAL, null, "a lethal direct attack") : CardRules.Verdict.no("only when it's lethal");
            }
            case BLIND_DESTRUCTION -> {
                if (!main) yield CardRules.Verdict.no("in the bot's Main Phase");
                int net = 0;
                for (int roll = 1; roll <= 6; roll++) {
                    final int r = roll;
                    java.util.function.Predicate<Card> hit = c -> c.faceUp() && (r < 6 ? c.level() == r : c.level() >= 6);
                    net += board.opponent().fieldMonsters().filter(hit).mapToInt(c -> values.worth(c, board)).sum()
                            - board.me().fieldMonsters().filter(hit).mapToInt(values::value).sum();
                }
                yield net / 6 > 0 ? new CardRules.Verdict(net / 6, null, "the die hits theirs more on average")
                        : CardRules.Verdict.no("the die hits the bot's as much");
            }
            case BOTTOMLESS_SHIFTING_SAND -> {
                if (!main) yield CardRules.Verdict.no("in the bot's Main Phase");
                int theirs = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(-1);
                int mine = board.me().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(-1);
                yield theirs > mine ? new CardRules.Verdict(1, null, "the highest ATK is theirs") : CardRules.Verdict.no("the highest ATK isn't theirs");
            }
            case DORA_OF_FATE -> {
                if (!theirEnd) yield CardRules.Verdict.no("at their End Phase");
                for (Card t : board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.level() > 1)
                        .sorted(Comparator.comparingInt(Card::level).reversed()).toList()) {
                    boolean holds = board.me().hand().stream().anyMatch(c -> c.isMonster() && c.level() == t.level() - 1 && c.level() <= 4);
                    if (holds) yield new CardRules.Verdict(t.level() * 500, t.ref(), "a Level " + (t.level() - 1) + " in hand");
                }
                yield CardRules.Verdict.no("no monster in hand one Level below theirs");
            }
            case DOUBLE_SPELL -> {
                if (!main) yield CardRules.Verdict.no("in the bot's Main Phase");
                Card best = board.opponent().graveyard().stream().filter(c -> c.isSpell() && c.code() != 0)
                        .max(Comparator.comparingInt(c -> rules.spellWorth(c.code(), board))).orElse(null);
                if (best == null) yield CardRules.Verdict.no("no Spell in their Graveyard");
                int worth = rules.spellWorth(best.code(), board);
                yield worth > Values.CARD ? new CardRules.Verdict(worth - Values.CARD, best.ref(), "copies a Spell worth " + worth)
                        : CardRules.Verdict.no("their best Spell is worth " + worth);
            }
            default -> CardRules.Verdict.no("not a sacrifice card");
        };
    }

    /**
     * Raviel's Tribute (rule 7): in Main Phase 1, his least valuable other monster Tributed for its original ATK, when the
     * battles he then wins are worth more than it.
     */
    private CardRules.Verdict raviel(Card source, Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1 || source == null || !source.faceUp() || !source.inAttack())
            return CardRules.Verdict.no("in Main Phase 1, in Attack Position");
        Card fodder = board.me().fieldMonsters().filter(c -> !CardRules.same(c, source)).min(Comparator.comparingInt(rules::tributeValue)).orElse(null);
        if (fodder == null) return CardRules.Verdict.no("nothing to Tribute");
        List<Integer> before = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).map(Card::attack).toList();
        List<Integer> after = new ArrayList<>(board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && !CardRules.same(c, fodder)
                && !CardRules.same(c, source)).map(Card::attack).toList());
        after.add(source.attack() + Math.max(0, rules.originalAttack(fodder)));
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        int gain = values.battleGain(after, theirs, board, rules::punishesAttack) - values.battleGain(before, theirs, board, rules::punishesAttack)
                - rules.tributeValue(fodder);
        if (gain <= 0) return CardRules.Verdict.no("the boost doesn't pay for the Tribute");
        plannedCostPick = fodder.ref();
        return new CardRules.Verdict(gain, null, "Tributes a " + fodder.attack() + " to win more battles");
    }

    /**
     * Elemental HERO Tempest: its best monster made safe from battle when the opponent has a monster that would destroy
     * it, paying with its least valuable other card on the field (a cost picked before the target).
     */
    private CardRules.Verdict tempest(Card source, Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2 || source == null) return CardRules.Verdict.no("in the bot's Main Phase");
        Card best = board.me().fieldMonsters().filter(Card::faceUp).filter(c -> !CardRules.same(c, source))
                .max(Comparator.comparingInt(values::value)).orElse(null);
        if (best == null || !inDanger(best, board)) return CardRules.Verdict.no("no monster of the bot's in danger in battle");
        Card cost = Stream.concat(board.me().fieldMonsters(), board.me().fieldSpells())
                .filter(c -> !CardRules.same(c, source) && !CardRules.same(c, best))
                .min(Comparator.comparingInt(values::value)).orElse(null);
        if (cost == null || values.value(cost) >= values.value(best)) return CardRules.Verdict.no("nothing cheaper to send");
        plannedCostPick = cost.ref();
        return new CardRules.Verdict(values.value(best) - values.value(cost), best.ref(), "keeps its best monster safe in battle");
    }

    /** Whether a face-up monster of the opponent's would destroy {@code mine} in battle. */
    static boolean inDanger(Card mine, Board board) {
        int stat = mine.inAttack() ? mine.attack() : mine.defense();
        return board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > stat);
    }

    /** A Graveyard card's worth when it comes back: a Spell by what it would do now, a monster its value. */
    private int graveWorth(Card c, Board board) {
        if (c.code() == 0) return 0;
        if (c.isSpell()) return rules.spellWorth(c.code(), board);
        if (c.isMonster()) return values.value(c);
        return Values.CARD;
    }

    private int handWorth(Card c) {
        return c.isMonster() ? Math.max(Values.CARD, Math.max(c.attack(), c.defense())) : Values.CARD;
    }

    /**
     * A card in hand the bot can't use soon (Magical Mallet): a monster needing more Tributes than its field holds, or a
     * card the bot never uses ({@link CoverageRules.Cover#NEVER}).
     */
    boolean dead(Card c, Board board) {
        if (c.code() == 0) return false;
        if (CoverageRules.TABLE.get(c.code()) == CoverageRules.Cover.NEVER
                || CoverageTier2.TABLE.get(c.code()) == CoverageRules.Cover.NEVER
                || CoverageTier1.TABLE.get(c.code()) == CoverageRules.Cover.BLUFF
                || CoverageTier1.TABLE.get(c.code()) == CoverageRules.Cover.NOT_OFFERED) return true;
        if (!c.isMonster() || (c.type() & (0x40 | 0x80)) != 0) return false;
        int needed = c.level() >= 7 ? 2 : c.level() >= 5 ? 1 : 0;
        return needed > board.me().fieldMonsters().count();
    }

    // ---- stand-in effects for the family rules

    private static CardTags.Effect effect(String side, String zone, String scope, Integer count) {
        return new CardTags.Effect("activate", List.of("destroy"), side, zone, scope, count, null, List.of(), List.of(),
                null, null, false, false, false, List.of(), false, false, null, false, List.of());
    }

    /** The Wicked Eraser's: every card on the field destroyed. */
    private static CardTags.Effect wipe() {
        return effect("both", "field", "all", null);
    }

    /** Order to Charge's: one monster of the opponent's destroyed. */
    private static CardTags.Effect destroyOne() {
        return effect("opp", "monster", "target", 1);
    }

    private static boolean sameRef(CardRef a, CardRef b) {
        return a.controller() == b.controller() && (a.location() & 0x7f) == (b.location() & 0x7f) && a.sequence() == b.sequence();
    }
}
