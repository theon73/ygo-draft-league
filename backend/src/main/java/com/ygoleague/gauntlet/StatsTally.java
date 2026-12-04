package com.ygoleague.gauntlet;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * The arithmetic of Gauntlet stats (YGO-77), free of Spring: from the times something was shown and the matches decks
 * holding it played, its counts, pick rate and win rate, all-time and over its latest {@value #RECENT} (Theo, 2026-12-03:
 * to see whether a re-rated card plays differently now).
 *
 * <p>Decided with Theo, 2026-12-03: a rate shows once it has {@value #MIN_OFFERS} offers (pick rate) or
 * {@value #MIN_MATCHES} matches (win rate); win rate counts games (a 2-1 win is 2 won, 1 lost).
 */
public final class StatsTally {

    public static final int MIN_OFFERS = 20;
    public static final int MIN_MATCHES = 10;
    public static final int RECENT = 10;

    private StatsTally() {}

    /** One time a card or bundle was in an offer, and whether it was taken. */
    public record Shown(Instant at, boolean taken) {}

    /** One confirmed match a deck holding it played: the games that deck won and lost. */
    public record Played(Instant at, int won, int lost) {}

    /**
     * Counts and rates. A rate is null below its minimum sample; the recent ones cover the latest {@value #RECENT} offers
     * or matches and show when the all-time one does.
     *
     * @param offered how often it was shown (surfaced)
     * @param picked  how often it was taken
     * @param decks   how many decks hold it
     */
    public record Rates(int offered, int picked, Double pickRate, Double recentPickRate, int decks, int matches, int gamesWon,
                        int gamesLost, Double winRate, Double recentWinRate) {}

    public static Rates rates(List<Shown> shown, int decks, List<Played> played) {
        List<Shown> byTime = shown.stream().sorted(Comparator.comparing(Shown::at)).toList();
        int picked = (int) byTime.stream().filter(Shown::taken).count();
        boolean pickShown = byTime.size() >= MIN_OFFERS;
        List<Shown> lastShown = byTime.subList(Math.max(0, byTime.size() - RECENT), byTime.size());

        List<Played> matches = played.stream().sorted(Comparator.comparing(Played::at)).toList();
        int won = matches.stream().mapToInt(Played::won).sum();
        int lost = matches.stream().mapToInt(Played::lost).sum();
        boolean winShown = matches.size() >= MIN_MATCHES;
        List<Played> lastPlayed = matches.subList(Math.max(0, matches.size() - RECENT), matches.size());

        return new Rates(byTime.size(), picked,
                pickShown ? ratio(picked, byTime.size()) : null,
                pickShown ? ratio((int) lastShown.stream().filter(Shown::taken).count(), lastShown.size()) : null,
                decks, matches.size(), won, lost,
                winShown ? ratio(won, won + lost) : null,
                winShown ? ratio(lastPlayed.stream().mapToInt(Played::won).sum(),
                        lastPlayed.stream().mapToInt(p -> p.won() + p.lost()).sum()) : null);
    }

    /** {@code part / whole}, or null when there's nothing to divide. */
    static Double ratio(int part, int whole) {
        return whole == 0 ? null : (double) part / whole;
    }
}
