package com.ygoleague.duel.session;

import java.time.Duration;
import java.time.Instant;

/**
 * The turn clock (YGO-148): each human player may spend {@code limit} deciding in each turn, counted only while the
 * duel waits for them; both start fresh when a new turn begins. Running out loses the duel (Theo, 2026-12-09).
 * <p>
 * Paused while every person in the duel is away ({@link DuelSessions}, Theo 2026-12-15). Kept in memory only: a duel
 * replayed from its log (dropped after everyone left for {@code app.sessions.idle}, or a deploy) starts the turn's
 * time again. Not thread-safe: used under the duel's lock.
 */
final class TurnClock {

    private final long limitMs;
    private final long[] usedMs = new long[2];
    private int turn = -1;
    private Integer waiting;   // the player whose time is running, if any
    private Instant since;

    TurnClock(Duration limit) {
        this.limitMs = limit.toMillis();
    }

    /**
     * Brings the clock up to {@code now}: the time since the last update goes to whoever it was running for; a new
     * turn starts both afresh; then it runs for {@code waitingFor} (null: no one, a bot's move or the duel's over).
     */
    void update(int currentTurn, Integer waitingFor, Instant now) {
        if (waiting != null) usedMs[waiting] += Duration.between(since, now).toMillis();
        if (currentTurn != turn) {
            turn = currentTurn;
            usedMs[0] = 0;
            usedMs[1] = 0;
        }
        waiting = waitingFor;
        since = now;
    }

    /** What {@code player} has left of this turn at {@code now}, never below 0. */
    long remainingMs(int player, Instant now) {
        long used = usedMs[player];
        if (waiting != null && waiting == player) used += Duration.between(since, now).toMillis();
        return Math.max(0, limitMs - used);
    }

    /** The player whose time has run out at {@code now}, or null. */
    Integer expired(Instant now) {
        return waiting != null && remainingMs(waiting, now) == 0 ? waiting : null;
    }

    /** Whose time is running, or null. */
    Integer running() {
        return waiting;
    }

    long limitMs() {
        return limitMs;
    }
}
