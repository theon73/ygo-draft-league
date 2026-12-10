package com.ygoleague.duel.session;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** The turn clock (YGO-148): each player's own deciding time per turn. */
class TurnClockTest {

    static final Instant T0 = Instant.parse("2026-12-09T20:00:00Z");

    static Instant at(int seconds) {
        return T0.plusSeconds(seconds);
    }

    @Test
    void countsOnlyTheWaitingPlayersTime() {
        TurnClock c = new TurnClock(Duration.ofSeconds(60));
        c.update(1, 0, at(0));
        assertThat(c.remainingMs(0, at(20))).isEqualTo(40_000);
        assertThat(c.remainingMs(1, at(20))).isEqualTo(60_000);
        // Player 1 answers a "respond?" in player 0's turn: 10 s of their own.
        c.update(1, 1, at(20));
        c.update(1, 0, at(30));
        assertThat(c.remainingMs(0, at(30))).isEqualTo(40_000);
        assertThat(c.remainingMs(1, at(30))).isEqualTo(50_000);
        // A bot's move or a finished duel: no one's time runs.
        c.update(1, null, at(40));
        assertThat(c.remainingMs(0, at(100))).isEqualTo(30_000);
        assertThat(c.expired(at(100))).isNull();
    }

    @Test
    void aNewTurnStartsBothAfresh() {
        TurnClock c = new TurnClock(Duration.ofSeconds(60));
        c.update(1, 0, at(0));
        c.update(1, 1, at(50));
        c.update(2, 1, at(55));   // player 0 ended the turn: player 1's turn 2, both full again
        assertThat(c.remainingMs(0, at(55))).isEqualTo(60_000);
        assertThat(c.remainingMs(1, at(55))).isEqualTo(60_000);
        assertThat(c.running()).isEqualTo(1);
    }

    @Test
    void runningOutNamesThePlayer() {
        TurnClock c = new TurnClock(Duration.ofSeconds(60));
        c.update(1, 0, at(0));
        assertThat(c.expired(at(59))).isNull();
        assertThat(c.expired(at(60))).isZero();
        assertThat(c.remainingMs(0, at(90))).isZero();
    }
}
