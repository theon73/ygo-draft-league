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
import static com.ygoleague.duel.bot.CoverageTier2.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tier 2 coverage review (YGO-182): Theo's decisions on the tier 2 fallback cards (docs/bot-card-rules.md,
 * "Coverage review: tier 2"), one or more per group, with the real tags. Boards and helpers from {@link CardRulesTest}.
 */
class CoverageTier2Test {

    static final int FIELD = 0x80000, CONTINUOUS = 0x20000;
    static final int BLUE_EYES = 89631139, SET_SPELL = 4;

    /** The test cards, with Blue-Eyes and two Spells as they are (CardRulesTest's stand-in knows every card as a vanilla 0/0). */
    static final Cards KNOWN = new Cards() {
        public java.util.Optional<CardData> card(int code) {
            return switch (code) {
                case BLUE_EYES -> java.util.Optional.of(new CardData(code, "Blue-Eyes White Dragon", TYPE_MONSTER | 0x10, 8, LIGHT, 0x2000, 3000, 2500));
                case PROHIBITION, SENRI_EYE -> java.util.Optional.of(new CardData(code, "spell", TYPE_SPELL, 0, 0, 0, 0, 0));
                default -> CARDS.card(code);
            };
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of();
        }
    };

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
    final CoverageRules coverage = new CoverageRules(rules, CARDS);

    // ---- the table

    @Test
    void everyTierTwoCardHasARule() {
        RuleCoverage report = new RuleCoverage(CardTags.shipped(), CARDS);
        for (int code : CoverageTier2.TABLE.keySet())
            assertThat(report.cover(code, "card " + code).fallback()).as("card %d", code).isFalse();
        assertThat(CoverageTier2.TABLE).hasSize(216);
    }

    @Test
    void aBluffIsNeverActivatedButSetAsTheTurnEnds() {
        Card eye = inHand(SENRI_EYE, 0, TYPE_SPELL);
        assertThat(verdict(eye, board(ME, MAIN1, List.of(), List.of(), List.of(eye)), false).use()).isFalse();
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(eye.ref()), List.of(), false, true, false);
        assertThat(new GenericBot(ME, CARDS).answer(idle, board(ME, MAIN2, List.of(), List.of(), List.of(eye))))
                .isEqualTo(Answers.command(SET_SPELL, 0));
    }

    @Test
    void jamBreedingMachineIsScrapped() {
        Card jam = inHand(JAM_BREEDING_MACHINE, 0, TYPE_SPELL);
        Card big = new Card(BLUE_EYES, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 6, LIGHT, 0, 2400, 2000);
        assertThat(verdict(jam, board(ME, MAIN1, List.of(), List.of(), List.of(jam, big)), false).use()).isFalse();
    }

    // ---- 2. Field Spells

    @Test
    void aStatFieldSpellWhenItHelpsTheBotsMonstersMore() {
        Card gaia = new Card(GAIA_POWER, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_SPELL | FIELD, 0, 0, 0, 0, 0);
        Card myEarth = earth(ME, 0, 1600);
        Card theirEarth = earth(THEM, 0, 1700), theirEarth2 = earth(THEM, 1, 1500);
        assertThat(verdict(gaia, board(ME, MAIN1, List.of(myEarth), List.of(), List.of(gaia)), false).use()).isTrue();
        assertThat(verdict(gaia, board(ME, MAIN1, List.of(myEarth), List.of(theirEarth, theirEarth2), List.of(gaia)), false).use()).isFalse();
    }

    @Test
    void aFieldSpellNeverGoesOverTheBotsOwn() {
        Card canyon = new Card(CANYON, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_SPELL | FIELD, 0, 0, 0, 0, 0);
        Card own = new Card(DARK_CITY, ME, LOCATION_SZONE, 5, POS_FACEUP, true, TYPE_SPELL | FIELD, 0, 0, 0, 0, 0);
        assertThat(verdict(canyon, board(ME, MAIN1, List.of(), List.of(), List.of(canyon)), false).use()).isTrue();
        assertThat(verdict(canyon, board(ME, MAIN1, List.of(own), List.of(), List.of(canyon)), false).use()).isFalse();
    }

    // ---- 3. locks

    @Test
    void fatalAbacusOnlyWhileAhead() {
        Card abacus = card(FATAL_ABACUS, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(verdict(abacus, board(ME, MAIN1, 8000, 4000, List.of(abacus), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(abacus, board(ME, MAIN1, 4000, 8000, List.of(abacus), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void elementalAbsorberBanishesAMonsterOfTheirAttackersAttribute() {
        Card absorber = card(ELEMENTAL_ABSORBER, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card fire = new Card(BLUE_EYES, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 4, FIRE, 0, 1000, 1000);
        Card theirs = new Card(BLUE_EYES, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 7, FIRE, 0, 2800, 2000);
        CardRules.Verdict v = verdict(absorber, board(ME, MAIN2, List.of(absorber), List.of(theirs), List.of(fire)), false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(fire.ref());
        Card water = new Card(BLUE_EYES, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 4, WATER, 0, 1000, 1000);
        assertThat(verdict(absorber, board(ME, MAIN2, List.of(absorber), List.of(theirs), List.of(water)), false).use()).isFalse();
    }

    @Test
    void prohibitionWaitsUntilTheyShowACard() {
        Card prohibition = inHand(PROHIBITION, 0, TYPE_SPELL);
        assertThat(verdict(prohibition, board(ME, MAIN1, List.of(), List.of(), List.of(prohibition)), false).use()).isFalse();
        Card shown = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(prohibition, board(ME, MAIN1, List.of(), List.of(shown), List.of(prohibition)), false).use()).isTrue();
    }

    // ---- 4. position and attack stoppers

    @Test
    void noEntryStopsACostlyAttack() {
        Card noEntry = card(NO_ENTRY, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(noEntry, attacked(List.of(mine, noEntry), attacker, mine), true).use()).isTrue();
        Card weak = monster(THEM, 0, 900, 1000, POS_FACEUP_ATTACK);
        Card wall = monster(ME, 0, 1000, 2000, POS_FACEUP_DEFENSE);
        assertThat(verdict(noEntry, attacked(List.of(wall, noEntry), weak, wall), true).use()).isFalse();
    }

    @Test
    void staunchDefenderSendsTheirAttacksIntoAMonsterThatBeatsThem() {
        Card staunch = card(STAUNCH_DEFENDER, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card big = monster(ME, 0, 2500, 1000, POS_FACEUP_ATTACK), small = monster(ME, 1, 1000, 800, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(staunch, attacked(List.of(big, small, staunch), attacker, small), true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(big.ref());
    }

    @Test
    void shiftRedirectsAnAttackLikeCallOfTheEarthbound() {
        Card shift = card(SHIFT, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card big = monster(ME, 0, 2500, 1000, POS_FACEUP_ATTACK), small = monster(ME, 1, 1000, 800, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(shift, attacked(List.of(big, small, shift), attacker, small), true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(big.ref());
    }

    // ---- 5. battle tricks and boosts

    @Test
    void coveringFireLendsAnotherMonstersAtk() {
        Card fire = card(COVERING_FIRE, ME, LOCATION_SZONE, 2, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card target = monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK), helper = monster(ME, 1, 1000, 1000, POS_FACEUP_DEFENSE);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(fire, attacked(List.of(target, helper, fire), attacker, target), true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(helper.ref());
    }

    @Test
    void secretPassWhenTheDirectAttackIsLethal() {
        Card pass = inHand(SECRET_PASS, 0, TYPE_SPELL);
        Card low = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        Card wall = monster(THEM, 0, 500, 2500, POS_FACEUP_DEFENSE);
        assertThat(verdict(pass, board(ME, MAIN1, 8000, 900, List.of(low), List.of(wall), List.of(pass)), false).gain())
                .isEqualTo(Values.LETHAL);
        assertThat(verdict(pass, board(ME, MAIN1, 8000, 8000, List.of(low), List.of(wall), List.of(pass)), false).use()).isFalse();
    }

    // ---- 6. summon cards

    @Test
    void avalanchingAussaTributesItsLeastEarthForABetterOne() {
        Card aussa = new Card(AVALANCHING_AUSSA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, EARTH, 0, 1400, 1500);
        Card fodder = earth(ME, 1, 800);
        Card big = new Card(BLUE_EYES, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 7, EARTH, 0, 2600, 2000);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Activatable a = new Activatable(aussa.ref(), 0, 0);
        Board board = board(ME, MAIN1, List.of(aussa, fodder), List.of(theirs), List.of(big));
        CardRules.Verdict v = coverage.verdict(a, board, false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(big.ref());
        coverage.commit(a, board);
        assertThat(coverage.tier3.costPick).isEqualTo(fodder.ref());
    }

    @Test
    void rescueCatOnlyForTheTributeSummonItEnables() {
        Card cat = new Card(RESCUE_CAT, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 2, EARTH, 0, 300, 100);
        Card big = new Card(BLUE_EYES, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 8, LIGHT, 0, 3000, 2500);
        assertThat(verdict(cat, board(ME, MAIN1, List.of(cat), List.of(), List.of(big)), false).use()).isTrue();
        assertThat(verdict(cat, board(ME, MAIN1, List.of(cat), List.of(), List.of()), false).use()).isFalse();
    }

    // ---- 7. sacrifice

    @Test
    void massDriverOnlyWhenLethal() {
        Card driver = card(MASS_DRIVER, ME, LOCATION_SZONE, 1, POS_FACEUP, 0, 0, TYPE_SPELL | CONTINUOUS);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(driver, board(ME, MAIN2, 8000, 400, List.of(mine, driver), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(driver, board(ME, MAIN2, 8000, 800, List.of(mine, driver), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void differentDimensionGateTradesTheBotsLeastForTheirBest() {
        Card gate = inHand(DIFFERENT_DIMENSION_GATE, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 300, 200, POS_FACEUP_DEFENSE);
        Card theirs = monster(THEM, 0, 2600, 1000, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(gate, board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(gate)), false);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(theirs.ref());
        Card even = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(gate, board(ME, MAIN1, List.of(monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK)), List.of(even), List.of(gate)), false)
                .use()).isFalse();
    }

    @Test
    void midShieldGardnaGoesFaceDownInMainPhaseTwo() {
        Card gardna = new Card(MID_SHIELD_GARDNA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, 0, 0, 100, 1800);
        assertThat(verdict(gardna, board(ME, MAIN2, List.of(gardna), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(gardna, board(ME, MAIN1, List.of(gardna), List.of(), List.of()), false).use()).isFalse();
    }

    // ---- 8. narrow use

    @Test
    void royalWritOnlyWhenTheDamageIsLethalToThemAlone() {
        Card writ = card(ROYAL_WRIT_OF_TAXATION, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(verdict(writ, board(THEM, STANDBY, 8000, 1000, List.of(writ), List.of(), List.of()), true).use()).isTrue();
        assertThat(verdict(writ, board(THEM, STANDBY, 8000, 3000, List.of(writ), List.of(), List.of()), true).use()).isFalse();
    }

    @Test
    void finalCountdownOnlyWhileTheBotHoldsTheField() {
        Card countdown = inHand(FINAL_COUNTDOWN, 0, TYPE_SPELL);
        assertThat(verdict(countdown, board(ME, MAIN2, List.of(), List.of(), List.of(countdown)), false).use()).isTrue();
        Card attacker = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(countdown, board(ME, MAIN2, List.of(), List.of(attacker), List.of(countdown)), false).use()).isFalse();
    }

    @Test
    void mindHaxorzLooksAtTheirSetCardsInMainPhaseOne() {
        Card haxorz = card(MIND_HAXORZ, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card set = card(BLUE_EYES, THEM, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(verdict(haxorz, board(ME, MAIN1, List.of(haxorz), List.of(set), List.of()), false).use()).isTrue();
        assertThat(verdict(haxorz, board(ME, MAIN1, List.of(haxorz), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void whatACardShowsTheBotIsRemembered() {
        Card setMonster = new Card(0, THEM, LOCATION_MZONE, 2, POS_FACEDOWN_DEFENSE, false, 0, 0, 0, 0, 0, 0);
        Board board = CardRulesTest.board(ME, MAIN1, List.of(), List.of(setMonster), List.of(),
                List.of(new Message.Confirm(ME, List.of(new CardRef(BLUE_EYES, THEM, LOCATION_MZONE, 2, 0)))));
        Memory memory = new Memory();
        memory.update(board, CardTags.shipped(), KNOWN);
        assertThat(memory.recall(setMonster).defense()).isEqualTo(2500);
        // Shown to the other player: nothing learned.
        Memory other = new Memory();
        other.update(CardRulesTest.board(ME, MAIN1, List.of(), List.of(setMonster), List.of(),
                List.of(new Message.Confirm(THEM, List.of(new CardRef(BLUE_EYES, THEM, LOCATION_MZONE, 2, 0))))), CardTags.shipped(), KNOWN);
        assertThat(other.recall(setMonster)).isNull();
    }

    @Test
    void itsNextDrawsPutAMonsterFirstWhenItHasNone() {
        CardRef spell = new CardRef(PROHIBITION, ME, LOCATION_DECK, 39, 0), monster = new CardRef(BLUE_EYES, ME, LOCATION_DECK, 38, 0),
                other = new CardRef(SENRI_EYE, ME, LOCATION_DECK, 37, 0);
        SortCards sort = new SortCards(ME, false, List.of(spell, monster, other));
        byte[] answer = new GenericBot(ME, KNOWN).answer(sort, board(ME, MAIN2, List.of(), List.of(), List.of()));
        assertThat(answer[1]).isEqualTo((byte) 0);   // the monster to the top
        assertThat(new GenericBot(ME, CARDS).answer(new SortCards(ME, true, List.of(spell, monster)), board(ME, MAIN2, List.of(), List.of(), List.of())))
                .isEqualTo(Answers.defaultOrder());
    }

    @Test
    void spellbookOrganizationInMainPhaseTwo() {
        Card book = inHand(SPELLBOOK_ORGANIZATION, 0, TYPE_SPELL);
        assertThat(verdict(book, board(ME, MAIN2, List.of(), List.of(), List.of(book)), false).use()).isTrue();
        assertThat(verdict(book, board(ME, MAIN1, List.of(), List.of(), List.of(book)), false).use()).isFalse();
    }

    // ---- boards

    private CardRules.Verdict verdict(Card c, Board board, boolean response) {
        return coverage.verdict(new Activatable(c.ref(), 0, 0), board, response);
    }

    private static Card earth(int controller, int seq, int attack) {
        return new Card(BLUE_EYES, controller, LOCATION_MZONE, seq, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, EARTH, 0, attack, 1000);
    }

    private static Board board(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return CardRulesTest.board(turnPlayer, phase, mine, theirs, hand, List.of());
    }

    private static Board board(int turnPlayer, int phase, int myLp, int theirLp, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return new Board(ME, turnPlayer, phase, 3, new int[]{myLp, theirLp}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), List.of());
    }

    /** The opponent's turn, {@code attacker} attacking {@code target} (null: directly). */
    private static Board attacked(List<Card> mine, Card attacker, Card target) {
        return CardRulesTest.board(THEM, BATTLE_STEP, mine, List.of(attacker), List.of(),
                List.of(new Message.Attack(attacker.ref(), target == null ? null : target.ref())));
    }
}
