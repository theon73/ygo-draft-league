package com.ygoleague.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HealthControllerTest {

    @Test
    void reportsTheDeployedCommitWhenTheHostSetsIt() {
        assertThat(new HealthController("d92a74c0ffee").health())
                .containsEntry("status", "ok")
                .containsEntry("commit", "d92a74c0ffee");
    }

    @Test
    void leavesTheCommitOutElsewhere() {
        assertThat(new HealthController("").health())
                .containsEntry("status", "ok")
                .doesNotContainKey("commit");
    }
}
