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
}
