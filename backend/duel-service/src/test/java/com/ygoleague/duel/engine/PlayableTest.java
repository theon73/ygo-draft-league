package com.ygoleague.duel.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Which cards the engine can play (YGO-132), by catalog passcode. */
@Tag("engine")
class PlayableTest {

    @Test
    void cardsWithDataAndAScriptOrNoEffect() {
        DuelEngine e = TestEngine.get();
        assertThat(e.playable(44095762)).as("Mirror Force: a script").isTrue();
        assertThat(e.playable(89631139)).as("Blue-Eyes White Dragon: a Normal Monster, no script needed").isTrue();
        assertThat(e.playable(1)).as("no such card").isFalse();
    }
}
