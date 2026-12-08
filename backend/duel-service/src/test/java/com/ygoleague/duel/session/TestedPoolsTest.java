package com.ygoleague.duel.session;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The tested pools come from the pools/*.tsv files packed into the jar (YGO-132). */
class TestedPoolsTest {

    @Test
    void readsThePoolFiles() throws Exception {
        TestedPools pools = new TestedPools();
        assertThat(pools.names()).contains("tcg-2008-03-01");
        assertThat(pools.tested(86988864)).as("3-Hump Lacooda, the pool's first card").isTrue();
        assertThat(pools.tested(1)).isFalse();
    }
}
