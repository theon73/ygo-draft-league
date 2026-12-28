package com.ygoleague.duel.session;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** YGO-293: a socket's messages, 10 a second and 40 at once. */
class RateLimitTest {

    static final long SECOND = 1_000_000_000L;

    @Test
    void aBurstThenTheRate() {
        RateLimit l = new RateLimit(10, 40, 0);
        for (int i = 0; i < 40; i++) assertThat(l.take(0)).isTrue();
        assertThat(l.take(0)).as("the burst is spent").isFalse();
        assertThat(l.take(SECOND / 10)).as("one more a tenth of a second later").isTrue();
        assertThat(l.take(SECOND / 10)).isFalse();
        // A minute's quiet refills it to the burst, no more.
        long later = 60 * SECOND;
        for (int i = 0; i < 40; i++) assertThat(l.take(later)).isTrue();
        assertThat(l.take(later)).isFalse();
    }
}
