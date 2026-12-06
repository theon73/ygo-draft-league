package com.ygoleague.duel.engine;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasscodesTest {

    private final Passcodes passcodes = Passcodes.load();

    @Test
    void mapsCatalogPasscodesTheEngineNumbersDifferently() {
        assertThat(passcodes.engineCode(111000561)).isEqualTo(511000561);   // Get Your Game On!
    }

    @Test
    void leavesEveryOtherPasscodeAsItIs() {
        assertThat(passcodes.engineCode(89631139)).isEqualTo(89631139);     // Blue-Eyes White Dragon
    }
}
