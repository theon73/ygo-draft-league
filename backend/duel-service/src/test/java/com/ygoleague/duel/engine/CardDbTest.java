package com.ygoleague.duel.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CardDbTest {

    /** Calling a coin toss (Time Wizard, YGO-116) offers the core's system strings 60 and 61. */
    @Test
    void namesTheCoinCall() throws Exception {
        CardDb db = new CardDb(List.of());
        assertThat(db.describe(60)).isEqualTo("Heads");
        assertThat(db.describe(61)).isEqualTo("Tails");
        assertThat(db.describe(1234)).isNull();
    }

    /** Ominous Fortunetelling calls a card type with system strings 70 to 72 (YGO-117). */
    @Test
    void namesTheCardTypeCall() throws Exception {
        CardDb db = new CardDb(List.of());
        assertThat(List.of(db.describe(70), db.describe(71), db.describe(72)))
                .containsExactly("Monster Cards", "Spell Cards", "Trap Cards");
    }

    /**
     * YGO-266, the 2017 pool: skipping the Main Phase asks Battle or End Phase (80, 81), and Dimensional Barrier
     * declares a type (1057, 1056, 1063, 1073, 1074). Before, the screen offered "Option 1" to "Option 5".
     */
    @Test
    void namesThePhaseChoiceAndDimensionalBarriersTypes() throws Exception {
        CardDb db = new CardDb(List.of());
        assertThat(List.of(db.describe(80), db.describe(81))).containsExactly("Enter the Battle Phase", "Go to the End Phase");
        assertThat(db.describe(90)).isEqualTo("Summon it without Tributing?");
        assertThat(List.of(db.describe(1057), db.describe(1056), db.describe(1063), db.describe(1073), db.describe(1074)))
                .containsExactly("Ritual", "Fusion", "Synchro", "Xyz", "Pendulum");
    }
}
