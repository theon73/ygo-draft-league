package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.gauntlet.Elo.Sitting;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EloTest {

    static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void anEvenGameWonGainsHalfOfK() {
        assertEquals(10, Elo.change(1500, 1500, null, null, 1, 0), 1e-9);
        assertEquals(-10, Elo.change(1500, 1500, null, null, 0, 1), 1e-9);
        assertEquals(0, Elo.change(1500, 1500, null, null, 2, 2), 1e-9, "a level sitting between equals changes nothing");
        assertEquals(100, Elo.change(1500, 1500, 2.5, 2.5, 10, 0), 1e-9, "ten games: K per game");
    }

    @Test
    void theWeakerDeckGainsMoreForAWinAndTheStrongerLosesMoreForALoss() {
        double level = Elo.change(1500, 1500, 2.5, 2.5, 1, 0);
        double weaker = Elo.change(1500, 1500, 2.2, 2.8, 1, 0);   // A's deck 0.6 worse: counts like a 60-point gap
        assertTrue(weaker > level, weaker + " > " + level);
        assertEquals(Elo.change(1500, 1560, null, null, 1, 0), weaker, 1e-9, "100 points per tier, once, on the gap");
        assertTrue(Elo.change(1500, 1500, 2.8, 2.2, 0, 1) < Elo.change(1500, 1500, 2.5, 2.5, 0, 1), "losing with the stronger deck costs more");
        assertEquals(Elo.change(1500, 1500, null, null, 1, 0), Elo.change(1500, 1500, null, 2.9, 1, 0), 1e-9, "a missing score counts as level");
    }

    @Test
    void replayGoesInReportedOrderAndIsZeroSum() {
        // Given out of order: Bob beats Alice 2-0, then Alice beats Carol 3-1.
        var ladder = Elo.replay(List.of(
                new Sitting(2, 1, 3, 3, 1, null, null, T0.plusSeconds(60)),
                new Sitting(1, 2, 1, 2, 0, null, null, T0)));
        var alice = ladder.ratings().get(1L);
        var bob = ladder.ratings().get(2L);
        var carol = ladder.ratings().get(3L);
        assertEquals(1520, bob.rating(), 1e-9, "2 even games won: +20");
        assertEquals(20, ladder.changeA().get(1L), 1e-9);
        assertEquals(1520, ladder.after().get(1L)[0], 1e-9, "Bob after the first sitting");
        assertEquals(1480, ladder.after().get(1L)[1], 1e-9, "Alice after it");
        assertEquals(List.of(1L, 2L), ladder.order().stream().map(Sitting::id).toList(), "replayed oldest first");
        assertEquals(4500, alice.rating() + bob.rating() + carol.rating(), 1e-6, "zero-sum");
        assertEquals(6, alice.games());
        assertEquals(3, alice.won());
        assertEquals(3, alice.lost());
        assertTrue(alice.provisional());
        // At 1480 against Carol's 1500, Alice's 3-1 gains more than it would between equals.
        assertTrue(ladder.changeA().get(2L) > Elo.change(1500, 1500, null, null, 3, 1));
        assertFalse(new Elo.Rating(1, 1500, 10, 5, 5).provisional(), "10 games: established");
    }
}
