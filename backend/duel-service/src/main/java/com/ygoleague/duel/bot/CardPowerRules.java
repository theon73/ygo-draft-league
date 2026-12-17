package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.CoverageRules.Cover;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Cards the card-power run found the bots playing at a loss (YGO-217, docs/bot-card-rules.md "Cards played at a
 * loss"). Each was played whenever offered and lost the duels it was drawn in: Card of Sanctity -25 points, Mystik Wok
 * -17, Destruction Ring -17, Altar for Tribute -15. Theo's rules (2026-12-17), each read from the engine's own script
 * (the current card text, not the 2008 one):
 * <ul>
 *   <li><b>Mystik Wok, Altar for Tribute</b> (LP for one of the bot's monsters): only when the gain keeps the bot out
 *   of lethal range, or the monster is lost anyway (the opponent's chain link takes or destroys it, or an attack under
 *   way destroys it).</li>
 *   <li><b>Destruction Ring</b> (destroy one of the bot's face-up monsters; 1000 damage to each player): only when the
 *   1000 wins and the bot survives it, or the monster is lost anyway and the bot has the LP to spare.</li>
 *   <li><b>Card of Sanctity</b> (banish every other card in the bot's hand and field; draw until it holds 2): only when
 *   it banishes a single card, never a monster on the field.</li>
 * </ul>
 * Like the coverage tiers, these come through {@link CoverageRules}; {@link CardRules#family} leaves them to it rather
 * than to the burn and draw rules. Grinder Golem's rule, a Special Summon from the hand, is {@link #takesBackGolem}.
 */
final class CardPowerRules {

    static final int MYSTIK_WOK = 80161395, ALTAR_FOR_TRIBUTE = 21070956, DESTRUCTION_RING = 21219755,
            CARD_OF_SANCTITY = 42664989, GRINDER_GOLEM = 75732622;
    /** What Destruction Ring deals each player. */
    static final int RING_DAMAGE = 1000;

    static final Map<Integer, Cover> TABLE = Map.of(MYSTIK_WOK, Cover.OWN_MONSTER, ALTAR_FOR_TRIBUTE, Cover.OWN_MONSTER,
            DESTRUCTION_RING, Cover.OWN_MONSTER, CARD_OF_SANCTITY, Cover.EMPTY_HAND);

    private final CardRules rules;
    private final Values values;

    CardPowerRules(CardRules rules) {
        this.rules = rules;
        this.values = rules.values();
    }

    // ---- what the bot remembers between the verdict and the prompts that follow

    /** The monster Mystik Wok Tributes or Altar for Tribute sends: its cost prompt comes before anything else. */
    private CardRef plannedCost;
    /** Mystik Wok: the stat to gain (1 ATK, 2 DEF, its two options), once the bot has chosen to use it. */
    int wokStat;
    private int plannedWokStat;

    /** The bot activates the card it just judged: keep its cost pick (for {@link GenericBot}'s cost prompts). */
    void commit(CoverageTier3 tier3) {
        if (plannedCost != null) tier3.costPick = plannedCost;
        wokStat = plannedWokStat;
        plannedCost = null;
        plannedWokStat = 0;
    }

    CardRules.Verdict verdict(Activatable a, Board board, boolean response) {
        plannedCost = null;
        plannedWokStat = 0;
        int code = a.card().code();
        return switch (code) {
            case MYSTIK_WOK, ALTAR_FOR_TRIBUTE -> lpForMonster(code, board, response);
            case DESTRUCTION_RING -> destructionRing(board);
            case CARD_OF_SANCTITY -> sanctity(a, board);
            default -> CardRules.Verdict.no("not one of the card-power run's cards");
        };
    }

    // ---- Mystik Wok, Altar for Tribute

    /**
     * LP for one of the bot's monsters: the one lost anyway (the most LP), else, when the opponent's monsters have the
     * bot in lethal range, the cheapest one whose LP takes it out of range. Mystik Wok gains the monster's ATK or DEF,
     * the higher; Altar for Tribute its original ATK. On the bot's own turn, a monster that isn't lost waits until after
     * the bot's attacks, if it has any.
     */
    CardRules.Verdict lpForMonster(int code, Board board, boolean response) {
        boolean wok = code == MYSTIK_WOK;
        List<Card> mine = board.me().fieldMonsters().toList();
        Card lostBest = null, aliveBest = null;
        int lostGain = 0;
        boolean inRange = values.lethalNextTurn(board);
        for (Card c : mine) {
            int gain = wok ? Math.max(c.attack(), c.defense()) : Math.max(0, rules.data(c.code()).attack());
            if (gain <= 0) continue;
            if (lost(c, board)) {
                if (gain > lostGain) { lostBest = c; lostGain = gain; }
                continue;
            }
            // Out of lethal range once the LP are in and the monster is gone from the bot's blockers.
            boolean saves = inRange && Values.damageNextTurn(board.opponent().fieldMonsters().toList(), mine.size() - 1)
                    < board.myLp() + gain;
            if (saves && (aliveBest == null || values.value(c) < values.value(aliveBest))) aliveBest = c;
        }
        if (lostBest != null) return plan(lostBest, wok, lostGain + Values.CARD, "LP for a monster lost anyway");
        if (aliveBest == null) return CardRules.Verdict.no(inRange ? "no monster's LP takes the bot out of lethal range"
                : "only to stay alive, or for a monster lost anyway");
        // Before its attacks the monster may still attack; a bot with no attacker ends its turn from Main Phase 1.
        boolean attacksFirst = board.myTurn() && board.phase() == MAIN1 && !response
                && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack() && c.attack() > 0);
        if (attacksFirst) return CardRules.Verdict.no("after the attacks");
        return plan(aliveBest, wok, Values.CARD, "keeps the bot out of lethal range");
    }

    private CardRules.Verdict plan(Card c, boolean wok, int gain, String why) {
        plannedCost = c.ref();
        plannedWokStat = wok ? (c.attack() >= c.defense() ? 1 : 2) : 0;
        return new CardRules.Verdict(gain, null, why);
    }

    // ---- Destruction Ring

    /**
     * Destruction Ring: 1000 to each player for one of the bot's face-up monsters. Lethal when the opponent has 1000 or
     * less and the bot more (the cheapest monster); otherwise only for a monster lost anyway, out of lethal range after
     * the 1000 (rule 13's safety limit).
     */
    CardRules.Verdict destructionRing(Board board) {
        List<Card> faceUp = board.me().fieldMonsters().filter(Card::faceUp).toList();
        if (faceUp.isEmpty()) return CardRules.Verdict.no("no face-up monster of the bot's");
        if (board.opponentLp() <= RING_DAMAGE && board.myLp() > RING_DAMAGE) {
            Card cheapest = faceUp.stream().min(Comparator.comparingInt(values::value)).orElseThrow();
            return new CardRules.Verdict(Values.LETHAL, cheapest.ref(), "1000 to each player wins");
        }
        Card lost = faceUp.stream().filter(c -> lost(c, board)).findFirst().orElse(null);
        if (lost == null) return CardRules.Verdict.no("only to win, or for a monster lost anyway");
        if (board.myLp() <= RING_DAMAGE || !rules.lpSafe(RING_DAMAGE, List.of(), -1, board))
            return CardRules.Verdict.no("its 1000 would leave the bot in lethal range");
        return new CardRules.Verdict(RING_DAMAGE, lost.ref(), "1000 to each player for a monster lost anyway");
    }

    // ---- Card of Sanctity

    /**
     * Card of Sanctity: every other card in the bot's hand and on its field is banished, then it draws until it holds 2.
     * Worth it for a single card that isn't a monster on the field (one card for two); more than that, it trades a hand
     * and a board for two cards.
     */
    CardRules.Verdict sanctity(Activatable a, Board board) {
        List<Card> others = Stream.concat(board.me().hand().stream(),
                        Stream.concat(board.me().fieldMonsters(), board.me().fieldSpells()))
                .filter(c -> !CoverageTier3.sameRef(c.ref(), a.card())).toList();
        if (others.isEmpty()) return CardRules.Verdict.no("nothing to banish");
        if (others.size() > 1) return CardRules.Verdict.no("would banish " + others.size() + " cards to draw 2");
        Card only = others.getFirst();
        if (only.location() == LOCATION_MZONE) return CardRules.Verdict.no("would banish the bot's monster");
        if (board.me().deckCount() < 3) return CardRules.Verdict.no("would leave no card to draw next turn");
        return new CardRules.Verdict(Values.CARD, null, "banishes one card to draw 2");
    }

    // ---- Grinder Golem

    /** Grinder Golem's ATK, on the opponent's field. */
    static final int GOLEM_ATTACK = 3000;

    /**
     * Grinder Golem goes to the opponent's field (3000 ATK) and gives the bot two 0 ATK Tokens; no Normal Summon that
     * turn. Only when the bot can take it straight back and keep it, with a Spell in hand (a Trap can't be used the turn
     * it's Set; Soul Exchange's Tribute needs the Normal Summon the Golem forbids):
     * <ul>
     *   <li>an Equip Spell that takes control (Snatch Steal): always;</li>
     *   <li>a swap (Creature Swap): only when the Golem is the opponent's only monster, since they choose what to give;</li>
     *   <li>control for the turn (Change of Heart, Brain Control): only when the Golem's direct attack is lethal; at the
     *   End Phase it goes back, to face two 0 ATK Tokens.</li>
     * </ul>
     */
    boolean takesBackGolem(Board board) {
        if (board.me().fieldSpells().filter(c -> c.sequence() < 5).count() >= 5) return false;
        boolean alone = board.opponent().fieldMonsters().findAny().isEmpty();
        boolean lethal = alone && board.opponentLp() <= GOLEM_ATTACK;
        return board.me().hand().stream().filter(Card::isSpell).anyMatch(c -> {
            CardTags.Card tags = values.tags().card(c.code()).orElse(null);
            if (tags == null) return false;
            if (tags.equip() != null && tags.effects().stream().anyMatch(e -> "equip".equals(e.when()) && e.does("control"))) return true;
            return tags.effects().stream().anyMatch(e -> e.when().startsWith("activate") && e.does("control") && !e.does("tribute-theirs")
                    && board.myLp() > Math.max(0, e.lpCost())
                    && ("own".equals(e.side()) || "both".equals(e.side()) ? alone : lethal));
        });
    }

    // ---- shared

    /**
     * Whether the bot's monster is lost anyway: the opponent's chain link takes or destroys it ({@link
     * CardRules#threatened}), or the opponent's attack under way destroys it.
     */
    boolean lost(Card c, Board board) {
        if (rules.threatened(c, board)) return true;
        Card[] battle = CardRules.lastAttack(board);
        if (battle == null || battle[1] == null || battle[0].controller() == board.seat() || !CardRules.same(battle[1], c)) return false;
        Card attacker = battle[0];
        return attacker.faceUp() && attacker.attack() > (c.inAttack() ? c.attack() : c.defense());
    }
}
