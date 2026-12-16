package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.engine.Board;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.CrystalBeastsPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Crystal Beasts plan in the real engine (YGO-198, docs/deck-plans/crystal-beasts.md), on the plan's turn.
 * Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class CrystalBeastsPlanEngineTest {

    static final int MST = 5318639;

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, deck, theirs);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    static List<Integer> spells(Board.Side side) {
        return side.fieldSpells().map(Board.Card::code).toList();
    }

    @Test
    void pegasusPlacesCarbuncleForCrystalPromiseWhichBringsItOut() {
        Turn t = play(List.of(hand(PEGASUS), hand(TIGER), hand(PROMISE)), deck(TIGER, CARBUNCLE), List.of());
        assertThat(t.summoned()).startsWith(PEGASUS);
        assertThat(t.chained()).contains(PROMISE);
        assertThat(t.field()).contains(PEGASUS, CARBUNCLE);
    }

    @Test
    void pegasusPlacesANameTheBotLacks() {
        Turn t = play(List.of(hand(PEGASUS), grave(CARBUNCLE)), deck(CARBUNCLE, MAMMOTH), List.of());
        assertThat(spells(t.me())).contains(MAMMOTH).doesNotContain(CARBUNCLE);   // Carbuncle's name is in the Graveyard
    }

    @Test
    void pegasusLeavesTheLastZoneForASpellInHand() {
        Turn t = play(List.of(hand(PEGASUS), hand(MST), set(MIRROR_FORCE, 0), set(MIRROR_FORCE, 1), set(MIRROR_FORCE, 2),
                set(MIRROR_FORCE, 3)), deck(TIGER), List.of());
        assertThat(t.summoned()).contains(PEGASUS);
        assertThat(spells(t.me())).doesNotContain(TIGER);
    }

    @Test
    void shieldCrushTakesTheirSetMonster() {
        Turn t = play(List.of(hand(SHIELD_CRUSH)), deck(), List.of(setMonster(BLUE_EYES, 0)));
        assertThat(t.chained()).contains(SHIELD_CRUSH);
        assertThat(t.them().fieldMonsters().toList()).isEmpty();
    }
}
