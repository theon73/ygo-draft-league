package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.Board;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.LegendaryOceanPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Legendary Ocean plan in the real engine (YGO-197, docs/deck-plans/legendary-ocean.md), on the plan's turn.
 * Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class LegendaryOceanPlanEngineTest {

    static final int TERRORKING_SALMON = 78060096, GIGA_GAGAGIGO = 43793530, MAGE_POWER = 83746708, GEMINI_ELF = 69140098;

    static Turn play(List<BoardCard> mine, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, PlanTurns.deck(MOKEY), theirs);
    }

    static BoardCard ocean() {
        return new BoardCard(OCEAN, Zone.FIELD, null, false, null);
    }

    static List<Integer> spells(Board.Side side) {
        return side.fieldSpells().map(Board.Card::code).toList();
    }

    @Test
    void theOceanComesFirstSoALevelFiveNeedsNoTribute() {
        Turn t = play(List.of(hand(TERRORKING_SALMON), hand(OCEAN)), List.of());
        assertThat(t.chained()).startsWith(OCEAN);
        assertThat(t.field()).contains(TERRORKING_SALMON);
    }

    @Test
    void daedalusWipesTheFieldWhenTheBotIsntAhead() {
        Turn t = play(List.of(monster(DAEDALUS, 0), ocean()), List.of(monster(BLUE_EYES, 0), set(MIRROR_FORCE, 0)));
        assertThat(t.chained()).contains(DAEDALUS);
        assertThat(t.them().fieldMonsters().toList()).isEmpty();
        assertThat(spells(t.them())).isEmpty();
        assertThat(t.field()).contains(DAEDALUS);
    }

    @Test
    void daedalusWaitsWhenTheBotIsAhead() {
        Turn t = play(List.of(monster(DAEDALUS, 0), monster(GIGA_GAGAGIGO, 1), monster(TERRORKING_SALMON, 2), ocean()),
                List.of(set(MIRROR_FORCE, 0)));
        assertThat(t.chained()).doesNotContain(DAEDALUS);
    }

    @Test
    void noblemanOfExterminationTakesTheirSetCard() {
        Turn t = play(List.of(hand(NOBLEMAN)), List.of(set(MIRROR_FORCE, 0)));
        assertThat(t.chained()).contains(NOBLEMAN);
        assertThat(spells(t.them())).isEmpty();
    }

    @Test
    void warriorOfAtlantisKeepsItsPlaceWhileTheOceanIsUp() {
        Turn t = play(List.of(hand(WARRIOR_OF_ATLANTIS), ocean()), List.of());
        assertThat(t.chained()).doesNotContain(WARRIOR_OF_ATLANTIS);
    }

    @Test
    void magePowerCountsTheBotsSpellsAndTraps() {
        // Gemini Elf 1900 + 500 x (Mage Power, the Ocean, a Set card) = 3400 beats Blue-Eyes.
        Turn t = play(List.of(monster(GEMINI_ELF, 0), hand(MAGE_POWER), ocean(), set(MIRROR_FORCE, 0)),
                List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).contains(MAGE_POWER);
        assertThat(t.them().fieldMonsters().toList()).isEmpty();
    }
}
