package com.ygoleague.duel.api;

import java.util.List;
import java.util.Objects;

/**
 * How a duel ended, as the duel service reports it to the league app. Players are the spec's (0 and 1).
 * Stored as JSON: fields added later must be optional, like DuelSpec's.
 *
 * @param winner     0 or 1; {@code null} for a draw
 * @param reason     how it ended
 * @param coreReason the core's {@code WIN_REASON_*} (1 LP, 2 deck-out, 0x10 Exodia, ...); {@code null} when the
 *                   core didn't end it (a concession)
 * @param turns      turns played
 * @param lp         Life Points left, by player
 */
public record DuelResult(Integer winner, Reason reason, Integer coreReason, Integer turns, List<Integer> lp) {

    /**
     * {@code TIMEOUT}: the loser's turn clock ran out; {@code ABANDONED}: the loser left a duel against a person and
     * the winner claimed it (both YGO-148).
     */
    public enum Reason { LP, DECK_OUT, CARD_EFFECT, DRAW, CONCEDED, TIMEOUT, ABANDONED }

    public DuelResult {
        Objects.requireNonNull(reason, "reason");
        lp = lp == null ? List.of() : List.copyOf(lp);
    }

    /** The core's win reason as a {@link Reason}. */
    public static Reason reasonOf(boolean draw, int coreReason) {
        if (draw) return Reason.DRAW;
        return switch (coreReason) {
            case 1 -> Reason.LP;
            case 2 -> Reason.DECK_OUT;
            default -> Reason.CARD_EFFECT;
        };
    }
}
