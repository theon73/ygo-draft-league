package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.BothSides.Duel;
import com.ygoleague.duel.bot.BothSides.Side;
import com.ygoleague.duel.engine.Board;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's misplays from his 2026-12-11 practice duels (YGO-162), each from a set board in the real engine, the opponent a
 * generic bot. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class BotMisplaysEngineTest {

    static final int VANITY = 47084486, MOBIUS = 4929256, TRAP_HOLE = 4206964, BOTTOMLESS = 29401950,
            ZERO_GRAVITY = 83133491, ROPE = 93382620, TRUNADE = 42703248, ORC = 73698349, RENGE = 60606759,
            SNIPE = 84290642, OFFERING = 80604091, GARZETT = 47942531, TOMATO = 83011277, ZURE = 7459013,
            SANGAN = 26202165, SAKURETSU = 56120475, KARMA_CUT = 71587526, PRODIGY = 50304345, NECROFEAR = 31829185,
            SOLDIER = 49881766, GARDIUS = 48948935, BEAST = 49064413, TIKI = 13676474, MELCHID = 86569121,
            MANJU = 95492061, ALLURE = 1475311, ARA = 46052429, REBORN = 83764718;

    // ---- answers to summons: the empty "respond?" window before Trap Hole's no longer hides the summon

    @Test
    void trapHoleAnswersATributeSummonedVanitysFiend() {
        Duel d = play(new Side(List.of(set(TRAP_HOLE, 0))).withPlan("masked-beast"),
                new Side(List.of(monster(MOKEY, 0), hand(VANITY))), false, 1);
        assertThat(d.chained()).contains(TRAP_HOLE);
        assertThat(d.theirGrave()).contains(VANITY);
    }

    @Test
    void bottomlessTrapHoleAnswersMobius() {
        Duel d = play(new Side(List.of(set(BOTTOMLESS, 0))).withPlan("skill-drain"),
                new Side(List.of(monster(MOKEY, 0), hand(MOBIUS))), false, 1);
        assertThat(d.chained()).contains(BOTTOMLESS);
        assertThat(d.them().banished()).extracting(Board.Card::code).contains(MOBIUS);
    }

    // ---- answers to attacks

    @Test
    void zeroGravityStopsThreeLethalDirectAttacks() {
        Duel d = play(new Side(List.of(set(ZERO_GRAVITY, 0))).withPlan("skill-drain").withLp(6000),
                new Side(List.of(monster(ORC, 0), monster(GEMINI, 1), monster(BLUE_EYES, 2))), true, 2);
        assertThat(d.chained()).contains(ZERO_GRAVITY);
        assertThat(d.myLp()).isEqualTo(6000);
    }

    @Test
    void ropeOfLifeBringsZureBackToBlockLethal() {
        // Giant Orc destroys Zure; Blue-Eyes's direct attack would then be lethal at 3000.
        Duel d = play(new Side(List.of(set(ROPE, 0), monster(ZURE, 0), hand(NECROFEAR))).withPlan("fiends").withLp(3000),
                new Side(List.of(monster(ORC, 0), monster(BLUE_EYES, 1))), true, 2);
        assertThat(d.chained()).contains(ROPE);
        assertThat(d.myLp()).isEqualTo(3000);
    }

    @Test
    void ropeOfLifeWaitsWhenTheHandIsWorthMore() {
        // No lethal, and three cards for an 1800 + 800.
        Duel d = play(new Side(List.of(set(ROPE, 0), monster(ZURE, 0), hand(NECROFEAR), hand(NECROFEAR), hand(NECROFEAR))).withPlan("fiends"),
                new Side(List.of(monster(ORC, 0))), true, 2);
        assertThat(d.chained()).doesNotContain(ROPE);
    }

    // ---- the bot's own turn

    @Test
    void giantOrcAttacksSnipeHunterRatherThanRenge() {
        for (var renge : List.of(defense(RENGE, 0), monster(RENGE, 0))) {
            Duel d = play(new Side(List.of(monster(ORC, 0))).withPlan("skill-drain"),
                    new Side(List.of(renge, monster(SNIPE, 1))), false, 2);
            assertThat(d.theirGrave()).contains(SNIPE);
            assertThat(d.theirField()).contains(RENGE);
        }
    }

    @Test
    void mysticTomatoBringsAnAttackerNotRenge() {
        Duel d = play(new Side(List.of(monster(TOMATO, 0))).withPlan("fiends").withDeck(RENGE, PRODIGY, SANGAN, ZURE),
                new Side(List.of(monster(ORC, 0), monster(GEMINI, 1))), true, 2);
        assertThat(d.summoned()).contains(SANGAN).doesNotContain(RENGE);
    }

    @Test
    void giantTrunadeInHandDoesntStopTheBotSettingItsTraps() {
        Duel d = play(new Side(List.of(hand(TRUNADE), hand(SAKURETSU), hand(KARMA_CUT), hand(ZERO_GRAVITY), hand(BOTTOMLESS))).withPlan("skill-drain"),
                new Side(List.of(monster(GEMINI, 0))), true, 1);
        assertThat(d.me().fieldSpells().map(Board.Card::code)).contains(SAKURETSU, KARMA_CUT, ZERO_GRAVITY, BOTTOMLESS);
    }

    @Test
    void ultimateOfferingSummonsGreatMajuFaceUpOffItsTribute() {
        // Theo's case: the extra summon Set Great Maju face-down at 0 DEF over a Set Giant Orc. Now the first Garzett
        // Tributes the Set Orc (4400), and Ultimate Offering's summon the Archfiend Soldier (3800), both face-up.
        Duel d = play(new Side(List.of(setMonster(ORC, 0), monster(SOLDIER, 1), set(OFFERING, 0), hand(GARZETT), hand(GARZETT))).withPlan("fiends"),
                new Side(List.of(monster(GEMINI, 0))), false, 2);
        List<Board.Card> garzetts = d.me().fieldMonsters().filter(c -> c.code() == GARZETT).toList();
        assertThat(garzetts).hasSize(2).allMatch(c -> c.faceUp() && c.inAttack());
        assertThat(garzetts).extracting(Board.Card::attack).containsExactlyInAnyOrder(4400, 3800);
    }

    // ---- the Masked Beast plan

    @Test
    void manjuMakesTheRitualRatherThanAllureBanishingTheMaskedBeast() {
        Duel d = play(new Side(List.of(hand(ALLURE), hand(BEAST), hand(MANJU), hand(GARDIUS))).withPlan("masked-beast").withDeck(ARA, TIKI, MELCHID),
                new Side(List.of(monster(GEMINI, 0))), false, 2);
        assertThat(d.chained()).doesNotContain(ALLURE).contains(ARA);
        assertThat(d.summoned()).containsSubsequence(MANJU, BEAST);
    }

    @Test
    void manjuIsSummonedNotSetWhenItsSearchMakesTheRitual() {
        Duel d = play(new Side(List.of(hand(ARA), hand(MANJU))).withPlan("masked-beast").withDeck(BEAST, TIKI, MELCHID),
                new Side(List.of(monster(GEMINI, 0), monster(GEMINI, 1), monster(GEMINI, 2))), false, 2);
        assertThat(d.summoned()).containsSubsequence(MANJU, BEAST);
    }

    @Test
    void monsterRebornBringsTikiBackForGardiusAfterManju() {
        Duel d = play(new Side(List.of(hand(GARDIUS), hand(REBORN), hand(MANJU), grave(TIKI))).withPlan("masked-beast").withDeck(ARA),
                new Side(List.of(monster(GEMINI, 0))), false, 2);
        assertThat(d.summoned()).containsSubsequence(MANJU, TIKI, GARDIUS);
    }

    @Test
    void monsterRebornIsGardiussSecondBesideAMask() {
        // Nothing to Normal Summon (the draw is a Ritual Monster): Monster Reborn brings the second Tribute.
        Duel d = play(new Side(List.of(monster(TIKI, 0), hand(GARDIUS), hand(REBORN), grave(SOLDIER))).withPlan("masked-beast").withFiller(BEAST),
                new Side(List.of(monster(GEMINI, 0))), false, 2);
        assertThat(d.summoned()).containsSubsequence(SOLDIER, GARDIUS);
    }

    @Test
    void monsterRebornWaitsForGardiusRatherThanATrade() {
        // Theo's case: Reborn spent on a Tiki to trade with a 1500 while Gardius sat in hand with no second Tribute.
        Duel d = play(new Side(List.of(hand(GARDIUS), hand(REBORN), grave(TIKI), grave(SOLDIER))).withPlan("masked-beast").withFiller(BEAST),
                new Side(List.of(monster(GEMINI, 0))), false, 2);
        assertThat(d.chained()).doesNotContain(REBORN);
    }

    // ---- YGO-218: Cloning's token, Theo 2026-12-17

    static final int CLONING = 86871614, SUMMONED_SKULL = 70781052;

    @Test
    void cloningsTokenTakesAttackPositionWhenItMatchesTheirSummon() {
        // Their Summoned Skull (2500, Tributing Mokey); the bot answers with Cloning. Its 0 ATK card data put the copy in
        // Defense (1200 DEF), so the Skull destroyed it without a trade.
        Side bot = new Side(List.of(set(CLONING, 0)));
        Side them = new Side(List.of(monster(MOKEY, 0), hand(SUMMONED_SKULL)));
        Duel duel = play(bot, them, false, 1);

        assertThat(duel.chained()).contains(CLONING);
        Board.Card token = duel.onField(GenericBot.CLONE_TOKEN);
        assertThat(token).isNotNull();
        assertThat(token.attack()).isEqualTo(2500);
        assertThat(token.position()).isEqualTo(Board.POS_FACEUP_ATTACK);
    }
}
