package com.ygoleague.duels;

import java.util.List;

/**
 * Who goes first in a game against a person (YGO-148, Theo's rules): rock-paper-scissors by default (a tie plays
 * again), or a coin toss the host calls if the match is set to it; the winner of either chooses to go first or second.
 * In later games of a best-of-3, the loser of the last game chooses. Kept free of Spring.
 */
public final class FirstTurn {

    private FirstTurn() {}

    /** How a game's first player is decided. */
    public enum Method { RPS, COIN, CHOICE }

    public enum Hand { ROCK, PAPER, SCISSORS }

    /** One round of rock-paper-scissors that both played. */
    public record Round(Hand host, Hand guest) {}

    /**
     * Where deciding stands, as stored with the match. {@code first}: the player who goes first (0 the host, 1 the
     * guest) once decided, null until then. {@code chooser}: the player who chooses {@code first} (the winner of
     * rock-paper-scissors or the toss, or with CHOICE the last game's loser), null until known. RPS: the current round's
     * hands ({@code host}, {@code guest}; null until played) and the tied rounds before it. COIN: {@code call}, the
     * host's call (true heads), and {@code heads}, how the coin landed; both null until the host calls.
     * <p>
     * Stored as JSON: decisions made before the winner chose (YGO-148's first version) have {@code first} set with no
     * {@code chooser}, and coins tossed before the host called have no {@code call} (the host called heads).
     */
    public record Decision(Method method, Hand host, Hand guest, List<Round> ties, Boolean heads, Integer chooser,
                           Integer first, Boolean call) {

        public Decision {
            ties = ties == null ? List.of() : List.copyOf(ties);
        }

        static Decision rps() {
            return new Decision(Method.RPS, null, null, List.of(), null, null, null, null);
        }

        static Decision coin() {
            return new Decision(Method.COIN, null, null, List.of(), null, null, null, null);
        }

        static Decision choice(int chooser) {
            return new Decision(Method.CHOICE, null, null, List.of(), null, chooser, null, null);
        }

        /** True while rock-paper-scissors is being played (no one has won yet). */
        boolean playing() {
            return method == Method.RPS && chooser == null && first == null;
        }

        /** True while the coin waits for the host's call. */
        boolean calling() {
            return method == Method.COIN && heads == null && first == null;
        }

        /** True while the chooser is choosing to go first or second. */
        boolean choosing() {
            return chooser != null && first == null;
        }

        /**
         * {@code player} (0 or 1) plays {@code hand}. Once both have, the round is decided: the winner chooses who goes
         * first, or on a tie the round goes to the ties and a new one starts.
         *
         * @throws IllegalStateException if this isn't rock-paper-scissors, or the player has played this round
         */
        Decision play(int player, Hand hand) {
            if (!playing()) throw new IllegalStateException("not playing rock-paper-scissors");
            if ((player == 0 ? host : guest) != null) throw new IllegalStateException("already played this round");
            Hand h = player == 0 ? hand : host, g = player == 1 ? hand : guest;
            if (h == null || g == null) return new Decision(method, h, g, ties, null, null, null, null);
            Integer winner = winner(h, g);
            if (winner == null) {
                List<Round> more = new java.util.ArrayList<>(ties);
                more.add(new Round(h, g));
                return new Decision(method, null, null, more, null, null, null, null);
            }
            return new Decision(method, h, g, ties, null, winner, null, null);
        }

        /**
         * The host calls the coin ({@code callHeads}) and it lands on {@code heads}: whoever won the toss chooses.
         *
         * @throws IllegalStateException if this isn't a coin waiting for a call, or {@code player} isn't the host
         */
        Decision call(int player, boolean callHeads, boolean heads) {
            if (!calling()) throw new IllegalStateException("not tossing a coin");
            if (player != 0) throw new IllegalStateException("the host calls");
            return new Decision(method, null, null, ties, heads, callHeads == heads ? 0 : 1, null, callHeads);
        }

        /** The chooser picks whether they go first. */
        Decision choose(int player, boolean goFirst) {
            if (!choosing()) throw new IllegalStateException("not choosing");
            if (player != chooser) throw new IllegalStateException("the other player chooses");
            return new Decision(method, host, guest, ties, heads, chooser, goFirst ? player : 1 - player, call);
        }
    }

    /** Rock-paper-scissors: 0 if the host's hand wins, 1 the guest's, null for a tie. */
    static Integer winner(Hand host, Hand guest) {
        if (host == guest) return null;
        boolean hostWins = host == Hand.ROCK && guest == Hand.SCISSORS
                || host == Hand.PAPER && guest == Hand.ROCK
                || host == Hand.SCISSORS && guest == Hand.PAPER;
        return hostWins ? 0 : 1;
    }
}
