package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The coverage rules (YGO-145): Theo's decisions on the tier 4-6 fallback cards (docs/bot-card-rules.md, "Coverage
 * review"), with the real tags. Boards and helpers from {@link CardRulesTest}.
 */
class CoverageRulesTest {

    static final int GRAVITY_BIND = CoverageRules.GRAVITY_BIND, SKILL_DRAIN = CoverageRules.SKILL_DRAIN,
            ROYAL_DECREE = CoverageRules.ROYAL_DECREE, WALL = CoverageRules.WALL_OF_REVEALING_LIGHT,
            SPELLBINDING = 18807108, METAL_REFLECT_SLIME = 26905245, SCAPEGOAT = 73915051, OJAMA_TRIO = 29843091,
            ADHESION = 62325062, SHRINK = 55713623, INSTANT_FUSION = CoverageRules.INSTANT_FUSION,
            CYBER_STEIN = CoverageRules.CYBER_STEIN, HAND_DESTRUCTION = 74519184, PAINFUL_CHOICE = 74191942,
            GOLEM_SENTRY = 52323207, STEALTH_BIRD = 3510565, MIRAGE = 41482598, FUSION = 2_200_000,
            MID_SHIELD_GARDNA = 75487237;
    static final int TYPE_EFFECT = 0x20, TYPE_FUSION = 0x40, CONTINUOUS = 0x20000;

    static {
        DATA.put(GRAVITY_BIND, new CardData(GRAVITY_BIND, "Gravity Bind", TYPE_TRAP | CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(WALL, new CardData(WALL, "Wall of Revealing Light", TYPE_TRAP | CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(MIRAGE, new CardData(MIRAGE, "Mirage of Nightmare", TYPE_SPELL | CONTINUOUS, 0, 0, 0, 0, 0));
    }

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
    final CoverageRules coverage = new CoverageRules(rules, CARDS);

    // ---- 2. locks

    @Test
    void gravityBindWhenItStopsMoreOfTheirAttacks() {
        Card set = card(GRAVITY_BIND, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card big = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);   // Level 4: stopped
        Card mine = monster(ME, 0, 1200, 1000, POS_FACEUP_DEFENSE);
        Board losing = board(THEM, MAIN1, List.of(set, mine), List.of(big), List.of(), List.of());
        assertThat(verdict(set, losing, true).use()).isTrue();
        assertThat(new GenericBot(1, CARDS).answer(chain(set), losing)).isEqualTo(Answers.index(0));
        // The bot is the one attacking: its own attacks would stop too.
        Card attacker = monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        Board winning = board(ME, MAIN1, List.of(set, attacker), List.of(small), List.of(), List.of());
        assertThat(verdict(set, winning, false).use()).isFalse();
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(set)), winning)).isNotEqualTo(Answers.command(5, 0));
    }

    @Test
    void skillDrainWhenItNegatesMoreOfTheirEffectMonsters() {
        Card set = card(SKILL_DRAIN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card theirs = card(VANILLA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER | TYPE_EFFECT);
        Card mine1 = card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1500, 1000, TYPE_MONSTER | TYPE_EFFECT);
        Card mine2 = card(VANILLA, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1500, 1000, TYPE_MONSTER | TYPE_EFFECT);
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set), List.of(theirs), List.of(), List.of()), true).use()).isTrue();
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set, mine1, mine2), List.of(theirs), List.of(), List.of()), true).use()).isFalse();
    }

    @Test
    void skillDrainCountsTheBotsDrawbackMonstersForIt() {
        DATA.put(CoverageRules.FUSILIER_DRAGON, new CardData(CoverageRules.FUSILIER_DRAGON, "Fusilier Dragon, the Dual-Mode Beast",
                TYPE_MONSTER | TYPE_EFFECT, 7, 0, 0, 2800, 2000));
        int goblin = 78658564, chainsaw = 77252217;   // Goblin Attack Force, Chainsaw Insect
        Card set = card(SKILL_DRAIN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card theirs = card(VANILLA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER | TYPE_EFFECT);
        Card mine1 = card(goblin, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2300, 0, TYPE_MONSTER | TYPE_EFFECT);
        Card mine2 = card(chainsaw, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 2400, 0, TYPE_MONSTER | TYPE_EFFECT);
        // Before YGO-156 two of the bot's effect monsters against one of theirs said no; now their drawbacks count for it.
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set, mine1, mine2), List.of(theirs), List.of(), List.of()), true).use()).isTrue();
        // With no monster of theirs, the bot's drawbacks alone are worth it, on its own turn too.
        assertThat(verdict(set, board(ME, MAIN1, List.of(set, mine1), List.of(), List.of(), List.of()), false).use()).isTrue();
        // An opponent's drawback monster counts for them: negating their Goblin helps them.
        Card theirGoblin = card(goblin, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2300, 0, TYPE_MONSTER | TYPE_EFFECT);
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set), List.of(theirGoblin), List.of(), List.of()), true).use()).isFalse();
        // Fusilier Dragon: a drawback only while halved.
        Card halved = card(CoverageRules.FUSILIER_DRAGON, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1400, 1000, TYPE_MONSTER | TYPE_EFFECT);
        Card full = card(CoverageRules.FUSILIER_DRAGON, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2800, 2000, TYPE_MONSTER | TYPE_EFFECT);
        assertThat(verdict(set, board(ME, MAIN1, List.of(set, halved), List.of(), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(set, board(ME, MAIN1, List.of(set, full), List.of(), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void royalDecreeWhenTheyHaveMoreSetCardsThanTheBotHasTraps() {
        Card decree = card(ROYAL_DECREE, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card myTrap = card(GRAVITY_BIND, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card myTrap2 = card(WALL, ME, LOCATION_SZONE, 2, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card theirSet1 = new Card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Card theirSet2 = new Card(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        List<Card> theirs = List.of(theirSet1, theirSet2);
        assertThat(verdict(decree, board(THEM, MAIN1, List.of(decree, myTrap), theirs, List.of(), List.of()), true).use()).isTrue();
        assertThat(verdict(decree, board(THEM, MAIN1, List.of(decree, myTrap, myTrap2), theirs, List.of(), List.of()), true).use()).isFalse();
    }

    @Test
    void wallOfRevealingLightPaysTheLeastThatStopsTheMost() {
        Card wall = card(WALL, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card a = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK), b = monster(THEM, 1, 2600, 1000, POS_FACEUP_ATTACK);
        Board board = board(THEM, MAIN1, List.of(wall), List.of(a, b), List.of(), List.of());
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(chain(wall), board)).isEqualTo(Answers.index(0));
        // Its cost: the number prompt, 1000 to 8000.
        List<Long> options = new ArrayList<>();
        for (long x = 1000; x <= 8000; x += 1000) options.add(x);
        assertThat(bot.answer(new AnnounceNumber(ME, options), board)).isEqualTo(Answers.index(2));   // 3000
    }

    // ---- 3. responses

    @Test
    void spellbindingCircleOnACostlyAttackAtTheAttacker() {
        Card set = card(SPELLBINDING, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Board direct = board(THEM, BATTLE_STEP, List.of(set), List.of(attacker), List.of(), List.of(new Attack(attacker.ref(), null)));
        CardRules.Verdict v = verdict(set, direct, true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(attacker.ref());
        // Never in the bot's own Main Phase.
        assertThat(verdict(set, board(ME, MAIN1, List.of(set), List.of(attacker), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void metalReflectSlimeBlocksADirectAttackOnly() {
        Card set = card(METAL_REFLECT_SLIME, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(set, board(THEM, BATTLE_STEP, List.of(set), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), null))), true).use()).isTrue();
        assertThat(verdict(set, board(THEM, BATTLE_STEP, List.of(set, mine), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), mine.ref()))), true).use()).isFalse();
    }

    @Test
    void scapegoatAndOjamaTrioAtTheirEndPhase() {
        Card goat = card(SCAPEGOAT, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL);
        Card trio = card(OJAMA_TRIO, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board end = board(THEM, Board.END, List.of(goat, trio), List.of(), List.of(), List.of());
        Board theirMain = board(THEM, MAIN1, List.of(goat, trio), List.of(), List.of(), List.of());
        Board myMain = board(ME, MAIN1, List.of(goat, trio), List.of(), List.of(), List.of());
        assertThat(verdict(goat, end, true).use()).isTrue();
        assertThat(verdict(trio, end, true).use()).isTrue();
        assertThat(verdict(goat, theirMain, true).use()).isFalse();
        assertThat(verdict(trio, theirMain, true).use()).isFalse();
        assertThat(verdict(goat, myMain, false).use()).isFalse();
    }

    @Test
    void firesOfDoomsdayOnlyOnTheOpponentsTurn() {
        int fires = CoverageRules.FIRES_OF_DOOMSDAY;
        Card set = card(fires, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL);
        Card attacker = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        // Never in the bot's own turn (Theo, YGO-157): it would stop the Normal Summon.
        assertThat(verdict(set, board(ME, MAIN1, List.of(set), List.of(), List.of(), List.of()), false).use()).isFalse();
        assertThat(verdict(set, board(ME, Board.END, List.of(set), List.of(), List.of(), List.of()), true).use()).isFalse();
        // Blocks an attack that costs the bot 1500 or more; lets a small one through.
        assertThat(verdict(set, board(THEM, BATTLE_STEP, List.of(set), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), null))), true).use()).isTrue();
        assertThat(verdict(set, board(THEM, BATTLE_STEP, List.of(set), List.of(small), List.of(),
                List.of(new Attack(small.ref(), null))), true).use()).isFalse();
        // At their End Phase: blockers for an empty field.
        assertThat(verdict(set, board(THEM, Board.END, List.of(set), List.of(), List.of(), List.of()), true).use()).isTrue();
        // ...or Tributes for a DARK Level 5+ the field can't feed yet; not with a monster already there to Tribute.
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card darkSix = new Card(VANILLA, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 6, 0x20, 0, 2400, 1200);
        Card darkEight = new Card(VANILLA, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 8, 0x20, 0, 2800, 1200);
        assertThat(verdict(set, board(THEM, Board.END, List.of(set, mine), List.of(), List.of(darkSix), List.of()), true).use()).isFalse();
        assertThat(verdict(set, board(THEM, Board.END, List.of(set, mine), List.of(), List.of(darkEight), List.of()), true).use()).isTrue();
        // Not in their Main Phase, and never while Vanity's Fiend is out.
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set), List.of(), List.of(), List.of()), true).use()).isFalse();
        Card vanity = card(CoverageRules.VANITYS_FIEND, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 1200, TYPE_MONSTER | TYPE_EFFECT);
        assertThat(verdict(set, board(THEM, Board.END, List.of(set), List.of(vanity), List.of(), List.of()), true).use()).isFalse();
    }

    @Test
    void adhesionTrapHoleWhenHalvingTakesTheThreatAway() {
        Card set = card(ADHESION, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card big = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);   // halved: 1200
        Card huge = monster(THEM, 0, 4000, 1000, POS_FACEUP_ATTACK);  // halved: 2000, still a threat
        List<Message> summonBig = List.of(new Summoning(Message.MSG_SUMMONING, big.ref()));
        List<Message> summonHuge = List.of(new Summoning(Message.MSG_SUMMONING, huge.ref()));
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set, mine), List.of(big), List.of(), summonBig), true).use()).isTrue();
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set, mine), List.of(huge), List.of(), summonHuge), true).use()).isFalse();
    }

    @Test
    void shrinkIsABattleTrickOnTheirMonster() {
        Card shrink = card(SHRINK, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL);
        Card theirs = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card mine = monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK);
        Board board = board(THEM, BATTLE_STEP, List.of(shrink, mine), List.of(theirs), List.of(), List.of());
        Activatable a = new Activatable(shrink.ref(), 0, 0);
        assertThat(rules.family(a, board)).isEqualTo(CardRules.Family.TRICK);
        CardRules.Verdict v = rules.trick(rules.effectOf(a, board).orElseThrow(), theirs, mine, board);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(theirs.ref());
    }

    // ---- 4. special-summon spells

    @Test
    void instantFusionWhenItsMonsterHoldsTheField() {
        Card spell = inHand(INSTANT_FUSION, 0, TYPE_SPELL);
        Card strong = new Card(FUSION, ME, LOCATION_EXTRA, 0, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_FUSION, 5, 0, 0, 2500, 2000);
        Card weak = new Card(FUSION, ME, LOCATION_EXTRA, 0, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_FUSION, 5, 0, 0, 1200, 900);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(spell, withExtra(MAIN2, 8000, List.of(spell), List.of(strong), List.of(theirs)), false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(strong.ref());
        assertThat(verdict(spell, withExtra(MAIN2, 8000, List.of(spell), List.of(weak), List.of(theirs)), false).use()).isFalse();
    }

    @Test
    void cyberSteinPaysOnlyOutOfLethalRange() {
        Card stein = card(CYBER_STEIN, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 700, 500, TYPE_MONSTER | TYPE_EFFECT);
        Card fusion = new Card(FUSION, ME, LOCATION_EXTRA, 0, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_FUSION, 8, 0, 0, 3000, 2500);
        Card theirs = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(stein, withExtra(MAIN2, 8000, List.of(), List.of(fusion), List.of(), stein), false).use()).isTrue();
        // 6000 LP: paying 5000 leaves 1000, and one of their three 2000s gets past the bot's two monsters.
        Card theirs2 = monster(THEM, 1, 2000, 1000, POS_FACEUP_ATTACK);
        Card theirs3 = monster(THEM, 2, 2000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(stein, withExtra(MAIN2, 6000, List.of(), List.of(fusion), List.of(theirs, theirs2, theirs3), stein), false).use()).isFalse();
    }

    // ---- 5. deck and hand cards

    @Test
    void handDestructionOnlyWhenTheBotsHandIsTheWorse() {
        Card spell = inHand(HAND_DESTRUCTION, 0, TYPE_SPELL);
        Card weak1 = new Card(VANILLA, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 2, 0, 0, 500, 400);
        Card weak2 = new Card(VANILLA, ME, LOCATION_HAND, 2, POS_FACEDOWN, true, TYPE_MONSTER, 2, 0, 0, 300, 600);
        Card good1 = inHand(PAINFUL_CHOICE, 1, TYPE_SPELL), good2 = inHand(PAINFUL_CHOICE, 2, TYPE_SPELL);
        assertThat(verdict(spell, board(ME, MAIN1, List.of(), List.of(), List.of(spell, weak1, weak2), List.of()), false).use()).isTrue();
        assertThat(verdict(spell, board(ME, MAIN1, List.of(), List.of(), List.of(spell, good1, good2), List.of()), false).use()).isFalse();
    }

    @Test
    void painfulChoiceNeverEmptiesTheDeck() {
        Card spell = inHand(PAINFUL_CHOICE, 0, TYPE_SPELL);
        assertThat(verdict(spell, board(ME, MAIN1, List.of(), List.of(), List.of(spell), List.of()), false).use()).isTrue();
        Board thin = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), List.of(spell), 5), side(List.of(), List.of(), 30),
                List.of(), List.of());
        assertThat(verdict(spell, thin, false).use()).isFalse();
    }

    // ---- 6. monsters that turn themselves face-down

    @Test
    void golemSentryTurnsFaceDownInMainPhase2AndFlipsOnPurpose() {
        Card golem = card(GOLEM_SENTRY, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 800, 1800, TYPE_MONSTER | TYPE_EFFECT);
        assertThat(coverage.cover(GOLEM_SENTRY)).isEqualTo(CoverageRules.Cover.FACE_DOWN);
        assertThat(verdict(golem, board(ME, MAIN2, List.of(golem), List.of(), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(golem, board(ME, MAIN1, List.of(golem), List.of(), List.of(), List.of()), false).use()).isFalse();
        // Face-down, it's a flip monster: flipped when its bounce is worth it.
        assertThat(rules.isFlipMonster(GOLEM_SENTRY)).isTrue();
        assertThat(rules.isFlipMonster(STEALTH_BIRD)).isTrue();
        Card down = card(GOLEM_SENTRY, ME, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, 800, 1800, TYPE_MONSTER | TYPE_EFFECT);
        Card big = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(rules.flipVerdict(down, board(ME, MAIN1, List.of(down), List.of(big), List.of(), List.of())).use()).isTrue();
    }

    @Test
    void otherFlipSummonTriggersDontMakeFlipMonsters() {
        assertThat(rules.isFlipMonster(23401839)).isFalse();   // Senju of the Thousand Hands: also on its Normal Summon
        // Turning face-down without a flip effect to use next turn: not group 6's rule. Since YGO-182 it's the tier 2
        // review's (group 7: face-down in Main Phase 2).
        assertThat(coverage.cover(MID_SHIELD_GARDNA)).isNotEqualTo(CoverageRules.Cover.FACE_DOWN).isEqualTo(CoverageRules.Cover.SACRIFICE);
    }

    // ---- the report

    @Test
    void coveredCardsAreNoLongerFallback() {
        RuleCoverage report = new RuleCoverage(CardTags.shipped(), CARDS);
        for (int code : new int[]{MIRAGE, GRAVITY_BIND, WALL, SKILL_DRAIN, CoverageRules.FIRES_OF_DOOMSDAY})
            assertThat(report.cover(code, "card " + code).fallback()).as("card %d", code).isFalse();
    }

    // ---- boards

    private CardRules.Verdict verdict(Card c, Board board, boolean response) {
        return coverage.verdict(new Activatable(c.ref(), 0, 0), board, response);
    }

    /** The bot's turn with an Extra Deck: {@code field} its monsters and Spells/Traps besides. */
    private static Board withExtra(int phase, int lp, List<Card> hand, List<Card> extra, List<Card> theirs, Card... field) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : field) (c.location() == LOCATION_MZONE ? monsters : spells).set(c.sequence(), c);
        Side me = new Side(monsters, spells, hand, hand.size(), List.of(), List.of(), 30, extra.size(), extra);
        return new Board(ME, ME, phase, 3, new int[]{lp, 8000}, me, side(theirs, List.of(), 30), List.of(), List.of());
    }
}
