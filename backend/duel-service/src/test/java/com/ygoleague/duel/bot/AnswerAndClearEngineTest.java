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
 * The bot's misplays from people's duels of 2026-12-18 (YGO-230's Phase 0 report) that today's rules still made
 * (YGO-231), each from a set board in the real engine, the opponent a generic bot. Needs the native core:
 * ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class AnswerAndClearEngineTest {

    static final int SHRINK = 55713623, TRUNADE = 42703248, TORRENTIAL = 53582587, PRISON = 70342110,
            SKILLED_DM = 73752131, WARWOLF = 69247929, SALMON = 78060096, GARZETT = 47942531,
            BEAST = 49064413, CURSE = 94377247;

    // ---- answering big damage: Shrink on a direct attack

    @Test
    void shrinkHalvesABigDirectAttack() {
        // Phase 0, duel 16: Terrorking Salmon, raised by Mage Power, hit directly with Shrink Set.
        Duel d = play(new Side(List.of(set(SHRINK, 0))).withPlan("harpies"),
                new Side(List.of(monster(SALMON, 0), monster(BLUE_EYES, 1))), true, 2);
        assertThat(d.chained()).contains(SHRINK);
        assertThat(d.myLp()).isEqualTo(8000 - 1500 - 2400);   // Blue-Eyes halved, Salmon in full
    }

    @Test
    void shrinkBlocksALethalDirectAttack() {
        Duel d = play(new Side(List.of(set(SHRINK, 0))).withPlan("harpies").withLp(3000),
                new Side(List.of(monster(BLUE_EYES, 0))), true, 2);
        assertThat(d.chained()).contains(SHRINK);
        assertThat(d.myLp()).isEqualTo(1500);
    }

    @Test
    void shrinkStaysSetForASmallDirectAttack() {
        // Halving Mokey Mokey's 300 saves 150: less than the card.
        Duel d = play(new Side(List.of(set(SHRINK, 0))).withPlan("harpies"),
                new Side(List.of(monster(MOKEY, 0))), true, 2);
        assertThat(d.chained()).doesNotContain(SHRINK);
    }

    static final int HARPIE_LADY_1 = 91932350, AMBER_MAMMOTH = 69937550, ORDEAL = 39537362, TRAP_HOLE = 4206964;

    @Test
    void shrinkSavesASetMonsterFromAnAttackerItHalves() {
        // YGO-261, Theo's duel 15: Crystal Beast Amber Mammoth (1700) destroyed a Set Harpie Lady 1 (1400 DEF) while
        // Shrink stayed Set; halved, the Mammoth bounces off.
        Duel d = play(new Side(List.of(setMonster(HARPIE_LADY_1, 0), set(SHRINK, 0))).withPlan("harpies"),
                new Side(List.of(monster(AMBER_MAMMOTH, 0))), true, 2);
        assertThat(d.chained()).contains(SHRINK);
        assertThat(d.field()).contains(HARPIE_LADY_1);
    }

    // ---- Ordeal of a Traveler: call the type their deck holds

    @Test
    void callsTrapIntoOrdealOfATravelerWhenTheirDeckIsTraps() {
        // YGO-261, Theo's duel 24: attacking into Ordeal of a Traveler, the bot called Monster into a Trap four times.
        // Their Spell & Trap Zones are full, so the one Trap Hole stays in hand; their decklist is all Trap Holes.
        Side traps = new Side(List.of(new com.ygoleague.duel.api.DuelSpec.BoardCard(ORDEAL, com.ygoleague.duel.api.DuelSpec.Zone.SPELL_TRAP, 0, false, null),
                set(TRAP_HOLE, 1), set(TRAP_HOLE, 2), set(TRAP_HOLE, 3), set(TRAP_HOLE, 4), hand(TRAP_HOLE)))
                .withFiller(TRAP_HOLE);
        Duel d = play(new Side(List.of(monster(GEMINI, 0))).withFiller(TRAP_HOLE), traps, false, 2, true);
        assertThat(d.theirLp()).as("Gemini Elf's attack goes through").isEqualTo(8000 - 1900);
        assertThat(d.field()).contains(GEMINI);
    }

    // ---- clearing before swinging: Giant Trunade

    @Test
    void giantTrunadeClearsSetTrapsBeforeABigAttack() {
        // Phase 0, duel 20: Great Maju Garzett attacked into a Set Dimensional Prison with Giant Trunade in hand.
        Duel d = play(new Side(List.of(monster(GARZETT, 0), hand(TRUNADE))).withPlan("demise-koa"),
                new Side(List.of(set(PRISON, 0), set(PRISON, 1), monster(MOKEY, 0))), false, 2);
        assertThat(d.chained()).contains(TRUNADE);
        assertThat(d.onField(GARZETT)).isNotNull();
    }

    // ---- Torrential Tribute when the bot's monster is lost anyway

    @Test
    void torrentialTakesASummonThatWouldDestroyTheBotsMonsterAnyway() {
        // Phase 0, duel 4: Dark Magician summoned beside the bot's lone Skilled Dark Magician, Torrential Set.
        Duel d = play(new Side(List.of(monster(SKILLED_DM, 0), set(TORRENTIAL, 0))).withPlan("harpies"),
                new Side(List.of(hand(WARWOLF))), true, 2);
        assertThat(d.chained()).contains(TORRENTIAL);
        assertThat(d.theirGrave()).contains(WARWOLF);
    }

    @Test
    void torrentialWaitsWhenTheBotsMonsterWouldSurvive() {
        // Mokey Mokey can't get past the bot's 1700 DEF, so Torrential would trade the bot's monster for a weaker one.
        Duel d = play(new Side(List.of(defense(SKILLED_DM, 0), set(TORRENTIAL, 0))).withPlan("harpies"),
                new Side(List.of(hand(MOKEY))), true, 2);
        assertThat(d.chained()).doesNotContain(TORRENTIAL);
        assertThat(d.field()).contains(SKILLED_DM);
    }

    // ---- the Masked Beast plan: no Ritual off its own copy

    @Test
    void curseOfTheMaskedBeastDoesntTributeAFaceUpMaskedBeast() {
        // Phase 0, duel 11: the plan Tributed a face-up The Masked Beast to Ritual Summon the one in hand.
        Duel d = play(new Side(List.of(monster(BEAST, 0), hand(BEAST), hand(CURSE))).withPlan("masked-beast"),
                new Side(List.of(monster(MOKEY, 0))), false, 2);
        assertThat(d.chained()).doesNotContain(CURSE);
        assertThat(d.field()).contains(BEAST);
    }
}
