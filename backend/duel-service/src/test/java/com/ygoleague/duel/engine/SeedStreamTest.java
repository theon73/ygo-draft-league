package com.ygoleague.duel.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** YGO-291: the secure shuffle's streams. */
class SeedStreamTest {

    @Test
    void theSameSeedGivesTheSameStreams() {
        assertThat(draws(SeedStream.deck(42, 0))).isEqualTo(draws(SeedStream.deck(42, 0)));
        assertThat(SeedStream.core(42)).isEqualTo(SeedStream.core(42));
        assertThat(shuffled(SeedStream.deck(42, 1))).isEqualTo(shuffled(SeedStream.deck(42, 1)));
    }

    @Test
    void eachPurposeAndSeedHasItsOwnStream() {
        // A player's own deck order says nothing of the other's: different streams from the one seed.
        assertThat(draws(SeedStream.deck(42, 0))).isNotEqualTo(draws(SeedStream.deck(42, 1)));
        assertThat(draws(SeedStream.deck(42, 0))).isNotEqualTo(draws(SeedStream.deck(43, 0)));
        assertThat(draws(new Random(42))).isNotEqualTo(draws(SeedStream.deck(42, 0)));
        assertThat(SeedStream.core(42)).isNotEqualTo(SeedStream.core(43));
    }

    @Test
    void boundedDrawsStayInBoundsAndCoverThem() {
        Random r = SeedStream.deck(7, 0);
        int[] seen = new int[40];
        for (int i = 0; i < 40_000; i++) seen[r.nextInt(40)]++;
        assertThat(IntStream.of(seen).min().orElseThrow()).as("every position, roughly evenly").isGreaterThan(800);
    }

    private static List<Integer> draws(Random r) {
        return IntStream.range(0, 20).map(i -> r.nextInt()).boxed().toList();
    }

    private static List<Integer> shuffled(Random r) {
        List<Integer> deck = new ArrayList<>(IntStream.range(0, 40).boxed().toList());
        Collections.shuffle(deck, r);
        return deck;
    }
}
