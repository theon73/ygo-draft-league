package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.bot.CoverageTier3.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tier 3 coverage review (YGO-181): Theo's decisions on the tier 3 fallback cards (docs/bot-card-rules.md,
 * "Coverage review: tier 3"), one or more per group, with the real tags. Boards and helpers from {@link CardRulesTest}.
 */
class CoverageTier3Test {

    static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_FIELD = 0x80000, CONTINUOUS = 0x20000;
    static final int MONSTER_REBORN = 83764718, DNA_SURGERY = 74701381, DOUBLE_SUMMON = CoverageRules.DOUBLE_SUMMON,
            ANCIENT_RULES = CoverageRules.ANCIENT_RULES, RETURN_FROM_DD = CoverageRules.RETURN_FROM_DD, CARD_TRADER = 48712195;

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
    final CoverageRules coverage = new CoverageRules(rules, CARDS);

    // ---- the table

    @Test
    void everyTierThreeCardHasARule() {
        RuleCoverage report = new RuleCoverage(CardTags.shipped(), CARDS);
        for (int code : new int[]{CARD_TRADER, A_LEGENDARY_OCEAN, MACRO_COSMOS, SWORDS_OF_CONCEALING_LIGHT, DIMENSION_WALL,
                ANCIENT_RULES, EMBODIMENT_OF_APOPHIS, ORDER_TO_CHARGE, DNA_SURGERY, CardRules.ROPE_OF_LIFE})
            assertThat(report.cover(code, "card " + code).fallback()).as("card %d", code).isFalse();
    }

    @Test
    void groupEightIsNeverUsed() {
        Card set = card(DNA_SURGERY, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(verdict(set, board(THEM, MAIN1, List.of(set), List.of(), List.of()), true).use()).isFalse();
        assertThat(new GenericBot(1, CARDS).answer(chain(set), board(THEM, MAIN1, List.of(set), List.of(), List.of())))
                .isEqualTo(Answers.none());
    }

    // ---- 2. support

    @Test
    void aFieldSpellNeverGoesOverTheBotsOwn() {
        Card ocean = new Card(A_LEGENDARY_OCEAN, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_SPELL | TYPE_FIELD, 0, 0, 0, 0, 0);
        Card own = new Card(NECROVALLEY, ME, LOCATION_SZONE, 5, POS_FACEUP, true, TYPE_SPELL | TYPE_FIELD, 0, 0, 0, 0, 0);
        assertThat(verdict(ocean, board(ME, MAIN1, List.of(), List.of(), List.of(ocean)), false).use()).isTrue();
        assertThat(verdict(ocean, board(ME, MAIN1, List.of(own), List.of(), List.of(ocean)), false).use()).isFalse();
    }

    @Test
    void sixSamuraiUnitedDrawsAtTwoCounters() {
        Card one = new Card(SIX_SAMURAI_UNITED, ME, LOCATION_SZONE, 0, POS_FACEUP, true, TYPE_SPELL | CONTINUOUS, 0, 0, 0, 0, 0,
                List.of(new Board.Counter(0x3, 1)), null, List.of(), 0);
        Card two = new Card(SIX_SAMURAI_UNITED, ME, LOCATION_SZONE, 0, POS_FACEUP, true, TYPE_SPELL | CONTINUOUS, 0, 0, 0, 0, 0,
                List.of(new Board.Counter(0x3, 2)), null, List.of(), 0);
        assertThat(verdict(one, board(ME, MAIN1, List.of(one), List.of(), List.of()), false).use()).isFalse();
        assertThat(verdict(two, board(ME, MAIN1, List.of(two), List.of(), List.of()), false).use()).isTrue();
    }

    // ---- 3. locks

    @Test
    void darkSnakeSyndromeOnlyWhileAhead() {
        Card snake = inHand(DARK_SNAKE_SYNDROME, 0, TYPE_SPELL);
        assertThat(verdict(snake, board(ME, MAIN1, 8000, 4000, List.of(), List.of(), List.of(snake)), false).use()).isTrue();
        assertThat(verdict(snake, board(ME, MAIN1, 4000, 8000, List.of(), List.of(), List.of(snake)), false).use()).isFalse();
    }

    @Test
    void chainEnergyAheadWithTheSmallerHand() {
        Card energy = inHand(CHAIN_ENERGY, 0, TYPE_SPELL);
        Board ahead = new Board(ME, ME, MAIN1, 3, new int[]{8000, 4000}, side(List.of(), List.of(energy), 30),
                new Side(new ArrayList<>(Arrays.asList(new Card[7])), new ArrayList<>(Arrays.asList(new Card[8])), List.of(), 5,
                        List.of(), List.of(), 30, 0), List.of(), List.of());
        assertThat(verdict(energy, ahead, false).use()).isTrue();
        assertThat(verdict(energy, board(ME, MAIN1, 8000, 4000, List.of(), List.of(), List.of(energy)), false).use()).isFalse();
    }

    @Test
    void macroCosmosWhenTheyUseTheGraveyardMore() {
        Card cosmos = card(MACRO_COSMOS, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card theirReborn = new Card(MONSTER_REBORN, THEM, LOCATION_GRAVE, 0, POS_FACEUP, true, TYPE_SPELL, 0, 0, 0, 0, 0);
        Card myReborn = inHand(MONSTER_REBORN, 0, TYPE_SPELL);
        assertThat(verdict(cosmos, board(ME, MAIN1, List.of(cosmos), List.of(), List.of(), List.of(theirReborn)), false).use()).isTrue();
        assertThat(verdict(cosmos, board(ME, MAIN1, List.of(cosmos), List.of(), List.of(myReborn), List.of(theirReborn)), false).use()).isFalse();
    }

    @Test
    void stumblingOnceTheBotsSummonIsDoneAndItsFieldIsBigger() {
        Card stumbling = inHand(STUMBLING, 0, TYPE_SPELL);
        Card a = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK), b = monster(ME, 1, 1600, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(stumbling, board(ME, MAIN2, List.of(a, b), List.of(theirs), List.of(stumbling)), false).use()).isTrue();
        assertThat(verdict(stumbling, board(ME, MAIN1, List.of(a, b), List.of(theirs), List.of(stumbling)), false).use()).isFalse();
        assertThat(verdict(stumbling, board(ME, MAIN2, List.of(a), List.of(theirs), List.of(stumbling)), false).use()).isFalse();
    }

    @Test
    void theDarkDoorWhenTheyHaveMoreAttackers() {
        Card door = inHand(THE_DARK_DOOR, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_DEFENSE);
        List<Card> theirs = List.of(monster(THEM, 0, 1900, 1000, POS_FACEUP_ATTACK), monster(THEM, 1, 1800, 1000, POS_FACEUP_ATTACK),
                monster(THEM, 2, 1700, 1000, POS_FACEUP_ATTACK));
        assertThat(verdict(door, board(ME, MAIN2, List.of(mine), theirs, List.of(door)), false).use()).isTrue();
        Card big = monster(ME, 0, 2500, 1000, POS_FACEUP_ATTACK), big2 = monster(ME, 1, 2400, 1000, POS_FACEUP_ATTACK);
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(door, board(ME, MAIN2, List.of(big, big2), List.of(small), List.of(door)), false).use()).isFalse();
    }

    // ---- 4. position and attack stoppers

    @Test
    void swordsOfConcealingLightWhenTheirAttacksCost() {
        Card swords = inHand(SWORDS_OF_CONCEALING_LIGHT, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 1200, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(swords, board(ME, MAIN2, List.of(mine), List.of(theirs), List.of(swords)), false).use()).isTrue();
        Card weak = monster(THEM, 0, 800, 600, POS_FACEUP_DEFENSE);
        assertThat(verdict(swords, board(ME, MAIN2, List.of(mine), List.of(weak), List.of(swords)), false).use()).isFalse();
    }

    @Test
    void thunderOfRulerAtTheirStandbyWhenTheirAttacksCostEnough() {
        Card thunder = card(THUNDER_OF_RULER, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card big = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(thunder, board(THEM, STANDBY, List.of(thunder), List.of(big), List.of()), true).use()).isTrue();
        assertThat(verdict(thunder, board(THEM, STANDBY, List.of(thunder), List.of(small), List.of()), true).use()).isFalse();
        assertThat(verdict(thunder, board(THEM, MAIN1, List.of(thunder), List.of(big), List.of()), true).use()).isFalse();
    }

    @Test
    void blizzardDragonStopsTheirBiggestAttacker() {
        Card dragon = card(BLIZZARD_DRAGON, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER | TYPE_EFFECT);
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK), big = monster(THEM, 1, 2400, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(dragon, board(ME, MAIN1, List.of(dragon), List.of(small, big), List.of()), false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(big.ref());
    }

    @Test
    void earthquakeOpensBattlesInMainPhaseOne() {
        Card quake = inHand(EARTHQUAKE, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2500, 1000, POS_FACEUP_ATTACK);   // DEF 1000: the bot's 2000 gets over it
        assertThat(verdict(quake, board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(quake)), false).use()).isTrue();
        assertThat(verdict(quake, board(ME, MAIN2, List.of(mine), List.of(theirs), List.of(quake)), false).use()).isFalse();
    }

    // ---- 5. battle responses

    @Test
    void dimensionWallOnAnAttackDealingAThousandOrMore() {
        Card wall = card(DIMENSION_WALL, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card big = monster(THEM, 0, 2500, 1000, POS_FACEUP_ATTACK), small = monster(THEM, 0, 800, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(wall, attacked(List.of(wall), big, null), true).use()).isTrue();
        assertThat(verdict(wall, attacked(List.of(wall), small, null), true).use()).isFalse();
        assertThat(new GenericBot(1, CARDS).answer(chain(wall), attacked(List.of(wall), big, null))).isEqualTo(Answers.index(0));
    }

    @Test
    void callOfTheEarthboundRedirectsToTheMonsterThatWins() {
        Card call = card(CALL_OF_THE_EARTHBOUND, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card weak = monster(ME, 0, 1000, 800, POS_FACEUP_ATTACK), strong = monster(ME, 1, 2500, 2000, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(call, attacked(List.of(call, weak, strong), attacker, weak), true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(strong.ref());
        // An attack on the monster that wins anyway: nothing to redirect.
        assertThat(verdict(call, attacked(List.of(call, weak, strong), attacker, strong), true).use()).isFalse();
    }

    @Test
    void meteorainWhenThePiercingIsWorthTheCard() {
        Card rain = card(METEORAIN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 2600, 1000, POS_FACEUP_ATTACK);
        Card wall = monster(THEM, 0, 500, 1000, POS_FACEUP_DEFENSE), sturdy = monster(THEM, 0, 500, 2000, POS_FACEUP_DEFENSE);
        assertThat(verdict(rain, board(ME, MAIN1, List.of(rain, mine), List.of(wall), List.of()), false).use()).isTrue();
        assertThat(verdict(rain, board(ME, MAIN1, List.of(rain, mine), List.of(sturdy), List.of()), false).use()).isFalse();
    }

    @Test
    void aHeroEmergesWhenMostOfTheHandStopsTheAttack() {
        Card hero = card(A_HERO_EMERGES, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card wall = new Card(VANILLA, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 1000, 2000);
        Card big = new Card(VANILLA, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 1900, 1000);
        Card spell = inHand(MONSTER_REBORN, 2, TYPE_SPELL), spell2 = inHand(MONSTER_REBORN, 3, TYPE_SPELL);
        assertThat(verdict(hero, attacked(List.of(hero), attacker, null, List.of(wall, big, spell)), true).use()).isTrue();
        assertThat(verdict(hero, attacked(List.of(hero), attacker, null, List.of(wall, spell, spell2)), true).use()).isFalse();
    }

    // ---- 6. summon spells and Trap monsters

    @Test
    void embodimentOfApophisBlocksADirectAttackOnTheirTurnOnly() {
        Card apophis = card(EMBODIMENT_OF_APOPHIS, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(apophis, attacked(List.of(apophis), attacker, null), true).use()).isTrue();
        assertThat(verdict(apophis, attacked(List.of(apophis, mine), attacker, mine), true).use()).isFalse();
        assertThat(verdict(apophis, board(ME, MAIN1, List.of(apophis), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void ancientRulesBringsANormalMonsterThatHoldsTheField() {
        int normal7 = 2_100_007;
        DATA.put(ANCIENT_RULES, new CardData(ANCIENT_RULES, "Ancient Rules", TYPE_SPELL, 0, 0, 0, 0, 0));
        Card rules7 = inHand(ANCIENT_RULES, 0, TYPE_SPELL);
        Card big = new Card(normal7, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_NORMAL, 7, 0, 0, 2800, 2000);
        Card effect7 = new Card(normal7, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_EFFECT, 7, 0, 0, 2800, 2000);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(rules7, board(ME, MAIN1, List.of(), List.of(theirs), List.of(rules7, big)), false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(big.ref());
        assertThat(verdict(rules7, board(ME, MAIN1, List.of(), List.of(theirs), List.of(rules7, effect7)), false).use()).isFalse();
    }

    @Test
    void doubleSummonOnlyAfterTheNormalSummonWithAnotherToMake() {
        Card ds = inHand(DOUBLE_SUMMON, 0, TYPE_SPELL);
        Card beater = new Card(VANILLA, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 1900, 1000);
        Board board = board(ME, MAIN1, List.of(), List.of(), List.of(ds, beater));
        assertThat(verdict(ds, board, false).use()).isFalse();   // the turn's own Normal Summon first
        rules.normalSummonUsed = true;
        assertThat(verdict(ds, board, false).use()).isTrue();
    }

    @Test
    void returnFromTheDifferentDimensionForTheBattlesThisTurn() {
        Card ret = card(RETURN_FROM_DD, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card gone1 = new Card(VANILLA, ME, LOCATION_REMOVED, 0, POS_FACEUP, true, TYPE_MONSTER, 4, 0, 0, 1900, 1000);
        Card gone2 = new Card(VANILLA, ME, LOCATION_REMOVED, 1, POS_FACEUP, true, TYPE_MONSTER, 4, 0, 0, 1800, 1000);
        Board open = new Board(ME, ME, MAIN1, 3, new int[]{8000, 3000}, new Side(slots(List.of(ret)), spells(List.of(ret)), List.of(), 0,
                List.of(), List.of(gone1, gone2), 30, 0), side(List.of(), List.of(), 30), List.of(), List.of());
        assertThat(verdict(ret, open, false).use()).isTrue();   // 3700 direct into 3000: lethal
        Board none = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, new Side(slots(List.of(ret)), spells(List.of(ret)), List.of(), 0,
                List.of(), List.of(), 30, 0), side(List.of(), List.of(), 30), List.of(), List.of());
        assertThat(verdict(ret, none, false).use()).isFalse();
    }

    // ---- 7. sacrifices

    @Test
    void orderToChargeTributesANormalMonsterForTheirBest() {
        Card order = inHand(ORDER_TO_CHARGE, 0, TYPE_SPELL);
        Card normal = new Card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER | TYPE_NORMAL, 4, 0, 0, 1200, 1000);
        Card big = monster(THEM, 0, 2800, 2000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(order, board(ME, MAIN1, List.of(normal), List.of(big), List.of(order)), false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(big.ref());
        Card effect = new Card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER | TYPE_EFFECT, 4, 0, 0, 1200, 1000);
        assertThat(verdict(order, board(ME, MAIN1, List.of(effect), List.of(big), List.of(order)), false).use()).isFalse();
    }

    @Test
    void gearGolemPaysForADirectAttackOnlyWhenItsLethal() {
        Card golem = card(GEAR_GOLEM, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 800, 2200, TYPE_MONSTER | TYPE_EFFECT);
        assertThat(verdict(golem, board(ME, MAIN1, 8000, 800, List.of(golem), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(golem, board(ME, MAIN1, 8000, 4000, List.of(golem), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void allureOfDarknessOnlyWithADarkMonsterToBanish() {
        Card allure = inHand(ALLURE_OF_DARKNESS, 0, TYPE_SPELL);
        Card dark = new Card(VANILLA, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0x20, 0, 1000, 1000);
        Card light = new Card(VANILLA, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0x10, 0, 1000, 1000);
        assertThat(verdict(allure, board(ME, MAIN1, List.of(), List.of(), List.of(allure, dark)), false).use()).isTrue();
        assertThat(verdict(allure, board(ME, MAIN1, List.of(), List.of(), List.of(allure, light)), false).use()).isFalse();
    }

    @Test
    void tempestPaysWithItsCheapestCardBeforeTheTarget() {
        Card tempest = card(TEMPEST, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2800, 2800, TYPE_MONSTER | TYPE_EFFECT | 0x40);
        Card best = monster(ME, 1, 2400, 1000, POS_FACEUP_ATTACK);
        Card cheap = card(MONSTER_REBORN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL);
        Card theirs = monster(THEM, 0, 2600, 1000, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN2, List.of(tempest, best, cheap), List.of(theirs), List.of());
        GenericBot bot = new GenericBot(1, CARDS);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new Activatable(tempest.ref(), 0, 0)), false, true, false);
        assertThat(bot.answer(idle, board)).isEqualTo(Answers.command(5, 0));
        // The cost first: the cheap Set card, not the monster it protects.
        SelectCard cost = new SelectCard(ME, false, 1, 1, List.of(best.ref(), cheap.ref()));
        assertThat(bot.answer(cost, board)).isEqualTo(Answers.cards(List.of(1)));
        SelectCard target = new SelectCard(ME, false, 1, 1, List.of(tempest.ref(), best.ref()));
        assertThat(bot.answer(target, board)).isEqualTo(Answers.cards(List.of(1)));
    }

    // ---- boards

    private CardRules.Verdict verdict(Card c, Board board, boolean response) {
        return coverage.verdict(new Activatable(c.ref(), 0, 0), board, response);
    }

    private static Board board(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return CardRulesTest.board(turnPlayer, phase, mine, theirs, hand, List.of());
    }

    private static Board board(int turnPlayer, int phase, int myLp, int theirLp, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return new Board(ME, turnPlayer, phase, 3, new int[]{myLp, theirLp}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), List.of());
    }

    /** The bot's turn with the opponent's Graveyard. */
    private static Board board(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand, List<Card> theirGrave) {
        Side them = new Side(slots(theirs), spells(theirs), List.of(), 0, theirGrave, List.of(), 30, 0);
        return new Board(ME, turnPlayer, phase, 3, new int[]{8000, 8000}, side(mine, hand, 30), them, List.of(), List.of());
    }

    /** The opponent's turn, {@code attacker} attacking {@code target} (null: directly). */
    private static Board attacked(List<Card> mine, Card attacker, Card target) {
        return attacked(mine, attacker, target, List.of());
    }

    private static Board attacked(List<Card> mine, Card attacker, Card target, List<Card> hand) {
        return CardRulesTest.board(THEM, BATTLE_STEP, mine, List.of(attacker), hand,
                List.of(new Message.Attack(attacker.ref(), target == null ? null : target.ref())));
    }

    private static List<Card> slots(List<Card> cards) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        for (Card c : cards) if (c.location() == LOCATION_MZONE) monsters.set(c.sequence(), c);
        return monsters;
    }

    private static List<Card> spells(List<Card> cards) {
        List<Card> out = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : cards) if (c.location() == LOCATION_SZONE) out.set(c.sequence(), c);
        return out;
    }
}
