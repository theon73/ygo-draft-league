package com.ygoleague.duel.session;

/**
 * A token bucket (YGO-293): {@code rate} a second on average, {@code burst} at once. Not thread-safe: one per socket,
 * used by its reader.
 */
final class RateLimit {

    private final double rate, burst;
    private double allowance;
    private long refilled;

    RateLimit(double rate, double burst, long nowNanos) {
        this.rate = rate;
        this.burst = burst;
        this.allowance = burst;
        this.refilled = nowNanos;
    }

    /** Whether one more fits now; if so, it's counted. */
    boolean take(long nowNanos) {
        allowance = Math.min(burst, allowance + (nowNanos - refilled) / 1e9 * rate);
        refilled = nowNanos;
        if (allowance < 1) return false;
        allowance--;
        return true;
    }
}
