package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.BothSides.Duel;
import com.ygoleague.duel.bot.BothSides.Side;
import com.ygoleague.duel.engine.Message;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Extra Deck and Pendulum decisions (YGO-220) from set boards in the real engine, under Master Rule 3 (the March
 * 2017 league's), the bot going first. Each board is one the bot misplayed before: it made the first Synchro or Xyz
 * offered, wiped its own Black Rose Dragon, spent Abyss Dweller's material for nothing, Pendulum Summoned one monster of
 * three, and put Odd-Eyes in a Scale with nothing to summon. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class ExtraDeckEngineTest {

    static final int JUNK_SYNCHRON = 63977008, WARWOLF = 69247929, MYSTICAL_ELF = 15025844, SKULL = 70781052,
            BLACK_ROSE = 73580471, ANCIENT_FAIRY = 25862681, ABYSS_DWELLER = 21044178, DIRE_WOLF = 95169481,
            LAVALVAL = 34086406, TIGER_KING = 96381979, PEARL = 71594310, CASTEL = 82633039, UTOPIA = 84013237,
            STARGAZER = 94415058, TIMEGAZER = 20409757, ODD_EYES = 16178681, GAGAGA = 26082117, GHOST_OGRE = 59438930,
            BLUE_EYES = 89631139;

    private static Duel turn(Side bot, Side them) {
        return BothSides.play(bot.masterRule3(), them, true, 1);
    }

    /** The bot's Special Summons (Pendulum, Synchro, Xyz), by code. */
    private static List<Integer> specialSummoned(Duel duel) {
        return duel.messages().stream().filter(m -> m instanceof Message.Summoning s && s.type() == Message.MSG_SPSUMMONING
                && s.card().controller() == duel.seat()).map(m -> ((Message.Summoning) m).card().code()).toList();
    }

    // ---- Synchro and Xyz

    @Test
    void makesTheStrongestXyzNotTheFirstOffered() {
        Duel duel = turn(new Side(List.of(monster(WARWOLF, 0), monster(WARWOLF, 1)))
                        .withExtra(ABYSS_DWELLER, DIRE_WOLF, LAVALVAL, TIGER_KING, PEARL, CASTEL, UTOPIA),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(specialSummoned(duel)).containsExactly(PEARL);
    }

    @Test
    void keepsItsMaterialsWhenNoXyzIsStrongerThanThem() {
        // Two 2000s; the Extra Deck tops out at 2000.
        Duel duel = turn(new Side(List.of(monster(WARWOLF, 0), monster(WARWOLF, 1))).withExtra(ABYSS_DWELLER, DIRE_WOLF, CASTEL),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(specialSummoned(duel)).isEmpty();
        assertThat(duel.field()).containsExactly(WARWOLF, WARWOLF);
    }

    @Test
    void abyssDwellerKeepsItsMaterialsWhenNoRuleWantsItsEffect() {
        // Two 800s make Abyss Dweller (1700); its effect (the opponent's Graveyard effects stopped) isn't worth a material.
        Duel duel = turn(new Side(List.of(monster(MYSTICAL_ELF, 0), monster(MYSTICAL_ELF, 1))).withExtra(ABYSS_DWELLER),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(specialSummoned(duel)).containsExactly(ABYSS_DWELLER);
        assertThat(duel.chained()).doesNotContain(ABYSS_DWELLER);
    }

    // ---- Xyz effects (YGO-221: a material is a cost, and an effect worth one is used)

    @Test
    void castelShufflesAwayTheMonsterItCantBeat() {
        Duel duel = turn(new Side(List.of(monster(MYSTICAL_ELF, 0), monster(MYSTICAL_ELF, 1))).withExtra(CASTEL),
                new Side(List.of(monster(BLUE_EYES, 0))));
        assertThat(specialSummoned(duel)).containsExactly(CASTEL);
        assertThat(duel.chained()).contains(CASTEL);
        assertThat(duel.theirField()).doesNotContain(BLUE_EYES);
    }

    @Test
    void castelOverAStrongerXyzWhenItsEffectAnswersTheirMonster() {
        // Two 2000s: Gem-Knight Pearl (2600) still loses to Blue-Eyes; Castel (1900) sends Blue-Eyes away.
        Duel duel = turn(new Side(List.of(monster(WARWOLF, 0), monster(WARWOLF, 1))).withExtra(PEARL, CASTEL),
                new Side(List.of(monster(BLUE_EYES, 0))));
        assertThat(specialSummoned(duel)).containsExactly(CASTEL);
        assertThat(duel.theirField()).doesNotContain(BLUE_EYES);
    }

    @Test
    void diamondDireWolfDestroysTheMonsterItCantBeat() {
        Duel duel = turn(new Side(List.of(monster(MYSTICAL_ELF, 0), monster(MYSTICAL_ELF, 1))).withExtra(DIRE_WOLF),
                new Side(List.of(monster(BLUE_EYES, 0))));
        assertThat(specialSummoned(duel)).containsExactly(DIRE_WOLF);
        assertThat(duel.chained()).contains(DIRE_WOLF);
        assertThat(duel.theirGrave()).contains(BLUE_EYES);
    }

    @Test
    void utopiaNegatesTheAttackThatWouldDestroyIt() {
        // The bot makes Utopia (2500) on its turn; on theirs, Blue-Eyes (3000) attacks it.
        Duel duel = BothSides.play(new Side(List.of(monster(WARWOLF, 0), monster(WARWOLF, 1))).withExtra(UTOPIA).masterRule3(),
                new Side(List.of(monster(BLUE_EYES, 0))), true, 2);
        assertThat(specialSummoned(duel)).containsExactly(UTOPIA);
        assertThat(duel.chained()).contains(UTOPIA);
        assertThat(duel.field()).contains(UTOPIA);
    }

    @Test
    void blackRoseDragonDoesntWipeABoardWhereOnlyItWouldGo() {
        Duel duel = turn(new Side(List.of(monster(JUNK_SYNCHRON, 0), monster(WARWOLF, 1))).withExtra(BLACK_ROSE, ANCIENT_FAIRY),
                new Side(List.of()));
        assertThat(specialSummoned(duel)).containsExactly(BLACK_ROSE);
        assertThat(duel.field()).containsExactly(BLACK_ROSE);
    }

    // ---- Summoning toward a Synchro or Xyz (YGO-272)

    @Test
    void summonsTheWeakestSecondLevel4ForAnXyz() {
        // Warwolf on the field; Mystical Elf and Gagaga Magician in hand, both Level 4: the weaker goes into Gem-Knight
        // Pearl, Gagaga stays in hand.
        Duel duel = turn(new Side(List.of(monster(WARWOLF, 0), hand(GAGAGA), hand(MYSTICAL_ELF))).withExtra(PEARL),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(duel.summoned()).containsSubsequence(MYSTICAL_ELF, PEARL);
        assertThat(duel.field()).contains(PEARL);
        assertThat(duel.me().hand()).extracting(c -> c.code()).contains(GAGAGA);
    }

    @Test
    void summonsTheTunerForASynchroOverAStrongerMonster() {
        // Warwolf (Level 4) and Junk Synchron (Tuner, Level 3) make Black Rose Dragon (Level 7); Gagaga (1500) would be
        // the stronger summon on its own.
        Duel duel = turn(new Side(List.of(monster(WARWOLF, 0), hand(GAGAGA), hand(JUNK_SYNCHRON))).withExtra(BLACK_ROSE),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(duel.summoned()).containsSubsequence(JUNK_SYNCHRON, BLACK_ROSE);
        assertThat(duel.me().hand()).extracting(c -> c.code()).contains(GAGAGA);
    }

    @Test
    void aSummonThatWinsTheDuelComesFirst() {
        // 3300 LP left and nothing to block: Warwolf (2000) and Junk Synchron (1300) attacking win; Mystical Elf into
        // Gem-Knight Pearl (2600 alone) wouldn't. The bot goes second, so it can attack; the opponent draws only
        // Blue-Eyes, which it can't summon.
        Duel duel = BothSides.play(new Side(List.of(monster(WARWOLF, 0), hand(MYSTICAL_ELF), hand(JUNK_SYNCHRON))).withExtra(PEARL)
                .masterRule3(), new Side(List.of()).withFiller(BLUE_EYES).withLp(3300), false, 2);
        assertThat(duel.summoned()).contains(JUNK_SYNCHRON).doesNotContain(PEARL);
        assertThat(duel.theirLp()).isZero();
    }

    // ---- Pendulum

    @Test
    void setsBothScalesAndPendulumSummonsEverythingInRange() {
        // Scales 1 and 8 (Stargazer reads 4 until Timegazer joins it): the three Level 4s all come out.
        Duel duel = turn(new Side(List.of(hand(STARGAZER), hand(TIMEGAZER), hand(WARWOLF), hand(WARWOLF), hand(GAGAGA))),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(duel.chained()).contains(STARGAZER, TIMEGAZER);
        assertThat(specialSummoned(duel)).containsExactlyInAnyOrder(WARWOLF, WARWOLF, GAGAGA);
    }

    @Test
    void aHandTrapStaysInHand() {
        // Ghost Ogre & Snow Rabbit (Level 3, in range) works by sending itself from the hand, so it isn't summoned.
        Duel duel = turn(new Side(List.of(hand(STARGAZER), hand(TIMEGAZER), hand(WARWOLF), hand(WARWOLF), hand(GHOST_OGRE))),
                new Side(List.of(monster(SKULL, 0))));
        assertThat(specialSummoned(duel)).containsExactly(WARWOLF, WARWOLF);
    }

    @Test
    void noScalesWhenTheRangeBringsNothing() {
        // Odd-Eyes (Scale 4) and Stargazer (1): Levels 2 and 3 only, and the hand holds a Level 4.
        Duel duel = turn(new Side(List.of(hand(ODD_EYES), hand(STARGAZER), hand(WARWOLF))), new Side(List.of(monster(SKULL, 0))));
        assertThat(duel.chained()).doesNotContain(ODD_EYES, STARGAZER);
        assertThat(duel.field()).containsExactly(WARWOLF);
    }
}
