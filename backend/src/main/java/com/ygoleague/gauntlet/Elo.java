package com.ygoleague.gauntlet;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Gauntlet Elo ladder (YGO-78), free of Spring. Ratings are worked out from the confirmed results every time, never
 * stored, so changing {@link #K} or {@link #DECK_WEIGHT} replays history.
 *
 * <p>Decided with Theo, 2026-12-03: every player starts at {@value #START}. A result is a sitting: the games each player
 * won (no drawn games). Each game counts, with {@value #K} points per game: a sitting moves A's rating by
 * {@code K × (games A won − games played × expected)}, and B's by the opposite. The expectation is the usual Elo one on
 * the gap between them, with the decks' scores counted in: {@code gap = ratingA − ratingB + DECK_WEIGHT × (deckA − deckB)},
 * {@value #DECK_WEIGHT} points per tier of average deck score, so winning with the weaker deck gains more and losing with
 * the stronger deck costs more. Every confirmed result counts equally, in the order they were first reported. Under
 * {@value #PROVISIONAL_GAMES} games a rating is provisional.
 */
public final class Elo {

    public static final double START = 1500;
    public static final double K = 20;
    public static final double DECK_WEIGHT = 100;
    public static final int PROVISIONAL_GAMES = 10;

    private Elo() {}

    /** A confirmed sitting between two users: games each won, each deck's score (null: unrated), when it was reported. */
    public record Sitting(long id, long userA, long userB, int gamesA, int gamesB, Double deckA, Double deckB, Instant at) {}

    /** A user's rating after every sitting, with their games. */
    public record Rating(long userId, double rating, int games, int won, int lost) {
        public boolean provisional() { return games < PROVISIONAL_GAMES; }
    }

    /**
     * Ratings by user, how much each sitting moved player A (B moved the opposite), and A's and B's ratings after it
     * (YGO-79: a player's history), by sitting id; and the sittings in the order they were replayed.
     */
    public record Ladder(Map<Long, Rating> ratings, Map<Long, Double> changeA, Map<Long, double[]> after, List<Sitting> order) {}

    public static Ladder replay(List<Sitting> sittings) {
        List<Sitting> ordered = new ArrayList<>(sittings);
        ordered.sort(Comparator.comparing(Sitting::at).thenComparingLong(Sitting::id));
        Map<Long, double[]> state = new LinkedHashMap<>();   // rating, games, won, lost
        Map<Long, Double> changes = new LinkedHashMap<>();
        Map<Long, double[]> after = new LinkedHashMap<>();
        for (Sitting s : ordered) {
            double[] a = state.computeIfAbsent(s.userA(), k -> new double[] {START, 0, 0, 0});
            double[] b = state.computeIfAbsent(s.userB(), k -> new double[] {START, 0, 0, 0});
            double change = change(a[0], b[0], s.deckA(), s.deckB(), s.gamesA(), s.gamesB());
            a[0] += change;
            b[0] -= change;
            int games = s.gamesA() + s.gamesB();
            a[1] += games;
            b[1] += games;
            a[2] += s.gamesA();
            a[3] += s.gamesB();
            b[2] += s.gamesB();
            b[3] += s.gamesA();
            changes.put(s.id(), change);
            after.put(s.id(), new double[] {a[0], b[0]});
        }
        Map<Long, Rating> ratings = new LinkedHashMap<>();
        state.forEach((user, v) -> ratings.put(user, new Rating(user, v[0], (int) v[1], (int) v[2], (int) v[3])));
        return new Ladder(ratings, changes, after, List.copyOf(ordered));
    }

    /** A's expected share of games against B, from the rating gap and the decks' scores (a missing score counts as level). */
    public static double expected(double ratingA, double ratingB, Double deckA, Double deckB) {
        double deckGap = deckA == null || deckB == null ? 0 : deckA - deckB;
        double gap = ratingA - ratingB + DECK_WEIGHT * deckGap;
        return 1 / (1 + Math.pow(10, -gap / 400));
    }

    /** How much a sitting moves A's rating: K per game, against the expectation. */
    public static double change(double ratingA, double ratingB, Double deckA, Double deckB, int gamesA, int gamesB) {
        return K * (gamesA - (gamesA + gamesB) * expected(ratingA, ratingB, deckA, deckB));
    }
}
