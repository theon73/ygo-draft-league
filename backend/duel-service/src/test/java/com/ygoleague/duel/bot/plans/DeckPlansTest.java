package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.SelectCard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.PlanBoards.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Masked Beast, Skill Drain and Fiends plans (YGO-158, docs/deck-plans/) on hand-built boards: the hand orderings,
 * and the rules that answer the opponent's turn (an engine test's passive opponent never attacks). No engine needed.
 */
class DeckPlansTest {

    // ---- Masked Beast

    static MaskedBeastPlan.Hand mb(Integer... codes) {
        return new MaskedBeastPlan.Hand(List.of(codes), false);
    }

    @Test
    void maskedBeastsBadHandCanMakeNeitherBoss() {
        assertThat(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.SANGAN).bad()).isFalse();
        assertThat(mb(MaskedBeastPlan.BEAST, MaskedBeastPlan.ARA).bad()).isFalse();
        assertThat(mb(MaskedBeastPlan.BEAST, MaskedBeastPlan.MANJU).bad()).isFalse();
        assertThat(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.BEAST, MaskedBeastPlan.NEWDORIA).bad()).isTrue();
        assertThat(new MaskedBeastPlan.Hand(List.of(MaskedBeastPlan.GARDIUS), true).bad()).as("a mask on the field").isFalse();
    }

    @Test
    void tradeInPitchesOnlySpareBossesTheUnmakeableFirst() {
        assertThat(MaskedBeastPlan.tradeInDiscards(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.GARDIUS))).containsExactly(MaskedBeastPlan.GARDIUS);
        assertThat(MaskedBeastPlan.tradeInDiscards(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.BEAST))).isEmpty();
        assertThat(MaskedBeastPlan.tradeInDiscards(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.GARDIUS, MaskedBeastPlan.BEAST, MaskedBeastPlan.BEAST)))
                .as("no Ritual Spell or Manju: the second Masked Beast goes first").containsExactly(MaskedBeastPlan.BEAST, MaskedBeastPlan.GARDIUS);
    }

    @Test
    void allureBanishesSpareLevelEightsThenTomatoThenNewdoriaMasksLast() {
        MaskedBeastPlan.Hand h = mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.GARDIUS, MaskedBeastPlan.TOMATO, MaskedBeastPlan.NEWDORIA, MaskedBeastPlan.TIKI);
        assertThat(MaskedBeastPlan.allureRank(MaskedBeastPlan.GARDIUS, h)).isLessThan(MaskedBeastPlan.allureRank(MaskedBeastPlan.TOMATO, h));
        assertThat(MaskedBeastPlan.allureRank(MaskedBeastPlan.TOMATO, h)).isLessThan(MaskedBeastPlan.allureRank(MaskedBeastPlan.NEWDORIA, h));
        assertThat(MaskedBeastPlan.allureRank(MaskedBeastPlan.NEWDORIA, h)).isLessThan(MaskedBeastPlan.allureRank(MaskedBeastPlan.TIKI, h));
        MaskedBeastPlan.Hand tradeIn = mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.GARDIUS, MaskedBeastPlan.TOMATO, MaskedBeastPlan.NEWDORIA, MaskedBeastPlan.TRADE_IN);
        assertThat(MaskedBeastPlan.allureRank(MaskedBeastPlan.GARDIUS, tradeIn)).as("kept for Trade-In")
                .isGreaterThan(MaskedBeastPlan.allureRank(MaskedBeastPlan.NEWDORIA, tradeIn));
        MaskedBeastPlan.Hand single = mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.TIKI);
        assertThat(MaskedBeastPlan.allureRank(MaskedBeastPlan.GARDIUS, single)).as("the only Gardius is key")
                .isGreaterThan(MaskedBeastPlan.allureRank(MaskedBeastPlan.TIKI, single));
    }

    @Test
    void sanganTakesManjuOnlyWhenItsNeeded() {
        assertThat(MaskedBeastPlan.sanganOrder(mb(MaskedBeastPlan.GARDIUS)).getFirst()).isEqualTo(MaskedBeastPlan.MANJU);
        assertThat(MaskedBeastPlan.sanganOrder(mb(MaskedBeastPlan.BEAST, MaskedBeastPlan.ARA)).getFirst()).isEqualTo(MaskedBeastPlan.MELCHID);
        assertThat(MaskedBeastPlan.sanganOrder(mb(MaskedBeastPlan.MANJU)).getFirst()).isEqualTo(MaskedBeastPlan.MELCHID);
    }

    @Test
    void manjuAndGoldSarcophagusFollowTheHand() {
        assertThat(MaskedBeastPlan.manjuOrder(mb()).getFirst()).isEqualTo(MaskedBeastPlan.ARA);
        assertThat(MaskedBeastPlan.manjuOrder(mb(MaskedBeastPlan.CURSE)).getFirst()).isEqualTo(MaskedBeastPlan.BEAST);
        assertThat(MaskedBeastPlan.goldOrder(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.BEAST)).getFirst()).as("bad: the missing mask")
                .isEqualTo(MaskedBeastPlan.MELCHID);
        assertThat(MaskedBeastPlan.goldOrder(mb(MaskedBeastPlan.GARDIUS, MaskedBeastPlan.TIKI))).containsExactly(MaskedBeastPlan.BRAIN_CONTROL, MaskedBeastPlan.REBORN);
        assertThat(MaskedBeastPlan.goldOrder(mb())).doesNotContain(MaskedBeastPlan.REMNANTS);
    }

    @Test
    void hateBusterFiresOnTheirStrongestAttackerOnly() {
        MaskedBeastPlan plan = new MaskedBeastPlan(cards());
        Card hb = setTrap(MaskedBeastPlan.HATE_BUSTER, 0);
        Card mine = mon(MaskedBeastPlan.NEWDORIA, ME, 0, 1200, 800, POS_FACEUP_ATTACK);
        Card big = mon(1, THEM, 0, 2400, 1000, POS_FACEUP_ATTACK), small = mon(2, THEM, 1, 1600, 1000, POS_FACEUP_ATTACK);
        Board.Side me = side(List.of(mine), List.of(hb), List.of());
        Board onBig = board(THEM, BATTLE_STEP, me, side(List.of(big, small), List.of(), List.of()), List.of(),
                List.of(new Message.Attack(big.ref(), mine.ref())));
        assertThat(plan.answer(chain(hb), onBig, FIRST)).contains(Answers.index(0));
        Board onSmall = board(THEM, BATTLE_STEP, me, side(List.of(big, small), List.of(), List.of()), List.of(),
                List.of(new Message.Attack(small.ref(), mine.ref())));
        assertThat(new MaskedBeastPlan(cards()).answer(chain(hb), onSmall, FIRST)).contains(Answers.none());
    }

    @Test
    void hateBusterFiresWhenTheAttackWouldDestroyGardius() {
        Card hb = setTrap(MaskedBeastPlan.HATE_BUSTER, 0);
        Card gardius = mon(MaskedBeastPlan.GARDIUS, ME, 0, 3300, 2500, POS_FACEUP_ATTACK);
        Card huge = mon(1, THEM, 0, 4500, 3800, POS_FACEUP_ATTACK), bigger = mon(2, THEM, 1, 5000, 1000, POS_FACEUP_ATTACK);
        Board b = board(THEM, BATTLE_STEP, side(List.of(gardius), List.of(hb), List.of()), side(List.of(huge, bigger), List.of(), List.of()),
                List.of(), List.of(new Message.Attack(huge.ref(), gardius.ref())));
        assertThat(new MaskedBeastPlan(cards()).answer(chain(hb), b, PASS)).contains(Answers.index(0));
    }

    @Test
    void darkIllusionAnswersOnlyWhatTargetsABoss() {
        Card di = setTrap(MaskedBeastPlan.DARK_ILLUSION, 0);
        Card gardius = mon(MaskedBeastPlan.GARDIUS, ME, 0, 3300, 2500, POS_FACEUP_ATTACK);
        Card newdoria = mon(MaskedBeastPlan.NEWDORIA, ME, 1, 1200, 800, POS_FACEUP_ATTACK);
        Board.Side me = side(List.of(gardius, newdoria), List.of(di), List.of());
        Board onBoss = board(THEM, MAIN1, me, side(List.of(), List.of(), List.of()), List.of(new Board.Link(99, THEM, 0, List.of(gardius.ref()))), List.of());
        assertThat(new MaskedBeastPlan(cards()).answer(chain(di), onBoss, PASS)).contains(Answers.index(0));
        Board onNewdoria = board(THEM, MAIN1, me, side(List.of(), List.of(), List.of()), List.of(new Board.Link(99, THEM, 0, List.of(newdoria.ref()))), List.of());
        assertThat(new MaskedBeastPlan(cards()).answer(chain(di), onNewdoria, FIRST)).contains(Answers.none());
    }

    // ---- Skill Drain: Zero Gravity's sums (call 5)

    static SkillDrainPlan.Unit up(int atk, int def, boolean attack) {
        return new SkillDrainPlan.Unit(atk, def, attack, true, true);
    }

    @Test
    void attackSumCountsDamageAndKills() {
        assertThat(SkillDrainPlan.attackSum(List.of(up(2300, 0, true)), List.of())).as("direct").isEqualTo(2300);
        assertThat(SkillDrainPlan.attackSum(List.of(up(2300, 0, true)), List.of(up(1900, 0, true)))).isEqualTo(1000 + 400);
        assertThat(SkillDrainPlan.attackSum(List.of(up(2300, 0, true)), List.of(up(1000, 2500, false)))).as("a wall").isZero();
        assertThat(SkillDrainPlan.attackSum(List.of(up(2300, 0, false)), List.of())).as("in Defense: no attack").isZero();
    }

    @Test
    void zeroGravityStopsTheirAttacksWhenItSavesMore() {
        SkillDrainPlan plan = new SkillDrainPlan(cards());
        Card zg = setTrap(SkillDrainPlan.ZERO_GRAVITY, 0);
        Card mine1 = mon(84173492, ME, 0, 2300, 0, POS_FACEUP_ATTACK), mine2 = mon(78658564, ME, 1, 2300, 0, POS_FACEUP_ATTACK);
        Card a = mon(1, THEM, 0, 2500, 1200, POS_FACEUP_ATTACK), b = mon(2, THEM, 1, 2500, 1200, POS_FACEUP_ATTACK);
        Board attacked = board(THEM, BATTLE_STEP, side(List.of(mine1, mine2), List.of(zg), List.of()), side(List.of(a, b), List.of(), List.of()),
                List.of(), List.of(new Message.Attack(a.ref(), mine1.ref())));
        assertThat(plan.answer(chain(zg), attacked, PASS)).contains(Answers.index(0));
    }

    @Test
    void zeroGravityWaitsWhenItWouldTurnTheirWallsIntoAttackers() {
        Card zg = setTrap(SkillDrainPlan.ZERO_GRAVITY, 0);
        Card mine1 = mon(84173492, ME, 0, 2300, 0, POS_FACEUP_ATTACK), mine2 = mon(78658564, ME, 1, 2300, 0, POS_FACEUP_ATTACK);
        Card weak = mon(1, THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        Card wall1 = mon(2, THEM, 1, 2500, 2600, POS_FACEUP_DEFENSE), wall2 = mon(3, THEM, 2, 2500, 2600, POS_FACEUP_DEFENSE);
        Board attacked = board(THEM, BATTLE_STEP, side(List.of(mine1, mine2), List.of(zg), List.of()),
                side(List.of(weak, wall1, wall2), List.of(), List.of()), List.of(), List.of(new Message.Attack(weak.ref(), mine1.ref())));
        assertThat(new SkillDrainPlan(cards()).answer(chain(zg), attacked, FIRST)).contains(Answers.none());
    }

    @Test
    void catOfIllOmenPutsSkillDrainOnTop() {
        Board b = board(ME, MAIN1, side(List.of(), List.of(), List.of()), side(List.of(), List.of(), List.of()),
                List.of(new Board.Link(SkillDrainPlan.CAT, ME, 0)), List.of());
        SelectCard pick = new SelectCard(ME, false, 1, 1, List.of(new Message.CardRef(SkillDrainPlan.HEAVY_STORM, ME, LOCATION_DECK, 0, 0),
                new Message.CardRef(SkillDrainPlan.SKILL_DRAIN, ME, LOCATION_DECK, 1, 0)));
        assertThat(new SkillDrainPlan(cards()).answer(pick, b, PASS)).contains(Answers.cards(List.of(1)));
    }

    // ---- Fiends

    static final Cards FIEND_CARDS = cards(
            monster(FiendsPlan.SKULL, 6, 0x20, 0x8, 2500, 1200, true),
            monster(FiendsPlan.VANITY, 6, 0x20, 0x8, 2400, 1200, true),
            monster(FiendsPlan.GARZETT, 6, 0x20, 0x8, 0, 0, true),
            monster(FiendsPlan.NECROFEAR, 8, 0x20, 0x8, 2200, 2800, true),
            monster(FiendsPlan.OPTICLOPS, 4, 0x20, 0x8, 1800, 1700, false),
            monster(FiendsPlan.SNIPE, 4, 0x20, 0x8, 1500, 600, true),
            trap(FiendsPlan.ROPE), trap(FiendsPlan.FIRES), trap(FiendsPlan.TORRENTIAL), trap(FiendsPlan.CCV), trap(FiendsPlan.HATE_BUSTER));

    @Test
    void snipeHunterDiscardsAnUnusableFiendThenADeadCardThenADuplicateAndNeverNecrofear() {
        FiendsPlan plan = new FiendsPlan(FIEND_CARDS);
        Card snipe = mon(FiendsPlan.SNIPE, ME, 0, 1500, 600, POS_FACEUP_ATTACK);
        Board b = board(ME, MAIN1, side(List.of(snipe), List.of(), List.of()), side(List.of(), List.of(), List.of()), List.of(), List.of());
        assertThat(plan.discardRank(FiendsPlan.SKULL, b)).as("no Tribute but Snipe Hunter").isLessThan(plan.discardRank(FiendsPlan.ROPE, b));
        assertThat(plan.discardRank(FiendsPlan.ROPE, b)).isLessThan(plan.discardRank(FiendsPlan.OPTICLOPS, b));
        assertThat(plan.discardRank(FiendsPlan.NECROFEAR, b)).isEqualTo(FiendsPlan.NEVER);
        assertThat(plan.discardRank(FiendsPlan.CCV, b)).isEqualTo(FiendsPlan.NEVER);
        Card opticlops = mon(FiendsPlan.OPTICLOPS, ME, 1, 1800, 1700, POS_FACEUP_ATTACK);
        Board fodder = board(ME, MAIN1, side(List.of(snipe, opticlops), List.of(), List.of()), side(List.of(), List.of(), List.of()), List.of(), List.of());
        assertThat(plan.discardRank(FiendsPlan.GARZETT, fodder)).as("Garzett with a 1400+ Tribute out").isEqualTo(FiendsPlan.NEVER);
    }

    @Test
    void firesOfDoomsdayGivesWayToHateBuster() {
        FiendsPlan plan = new FiendsPlan(FIEND_CARDS);
        Card fires = setTrap(FiendsPlan.FIRES, 0), hb = setTrap(FiendsPlan.HATE_BUSTER, 1);
        Card mine = mon(FiendsPlan.OPTICLOPS, ME, 0, 1800, 1700, POS_FACEUP_ATTACK), theirs = mon(1, THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board b = board(THEM, BATTLE_STEP, side(List.of(mine), List.of(fires, hb), List.of()), side(List.of(theirs), List.of(), List.of()),
                List.of(), List.of(new Message.Attack(theirs.ref(), mine.ref())));
        assertThat(plan.answer(chain(fires, hb), b, FIRST)).as("the stack below sees only Hate Buster").contains(Answers.index(1));
    }

    @Test
    void mysticTomatoBringsSnipeHunterUnlessMoreAttacksAreComing() {
        Board.Side empty = side(List.of(), List.of(), List.of());
        List<Message.CardRef> deck = List.of(new Message.CardRef(4335645, ME, LOCATION_DECK, 0, 0), new Message.CardRef(FiendsPlan.SNIPE, ME, LOCATION_DECK, 1, 0));
        SelectCard pick = new SelectCard(ME, false, 1, 1, deck);
        List<Board.Link> tomato = List.of(new Board.Link(FiendsPlan.TOMATO, ME, 0));
        Card attacker = mon(1, THEM, 0, 1900, 1000, POS_FACEUP_ATTACK), waiting = mon(2, THEM, 1, 1800, 1000, POS_FACEUP_ATTACK);
        Board more = board(THEM, DAMAGE, empty, side(List.of(attacker, waiting), List.of(), List.of()), tomato,
                List.of(new Message.Attack(attacker.ref(), null)));
        assertThat(new FiendsPlan(FIEND_CARDS).answer(pick, more, PASS)).as("Newdoria blocks the next").contains(Answers.cards(List.of(0)));
        Board last = board(THEM, DAMAGE, empty, side(List.of(attacker), List.of(), List.of()), tomato, List.of(new Message.Attack(attacker.ref(), null)));
        assertThat(new FiendsPlan(FIEND_CARDS).answer(pick, last, PASS)).contains(Answers.cards(List.of(1)));
    }

    @Test
    void vanitysFiendIsHeldWhileTheBotsOwnSpecialSummonsMatter() {
        FiendsPlan plan = new FiendsPlan(FIEND_CARDS);
        Board.Side empty = side(List.of(), List.of(), List.of());
        Board b = board(ME, MAIN1, empty, empty, List.of(), List.of());
        assertThat(plan.vanityAllowed(b, List.of(FiendsPlan.VANITY))).isTrue();
        assertThat(plan.vanityAllowed(b, List.of(FiendsPlan.VANITY, FiendsPlan.REBORN))).isFalse();
        assertThat(plan.vanityAllowed(b, List.of(FiendsPlan.VANITY, FiendsPlan.NECROFEAR))).isFalse();
    }
}
