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
 * {@value #MIN_GAMES} games (win rate, the share of games won). Since YGO-78 results are sittings of any number of games,
 * so the win rate's minimum and its recent window ({@value #RECENT_GAMES}) count games, not matches.
 */
public final class StatsTally {

    public static final int MIN_OFFERS = 20;
    public static final int MIN_GAMES = 20;
    /** The latest offers the recent pick rate covers. */
    public static final int RECENT = 10;
    /** The latest games the recent win rate covers (whole sittings, from the newest, until there are this many). */
    public static final int RECENT_GAMES = 20;

    private StatsTally() {}

    /** One time a card or bundle was in an offer, and whether it was taken. */
    public record Shown(Instant at, boolean taken) {}

    /** One confirmed sitting a deck holding it played: the games that deck won and lost. */
    public record Played(Instant at, int won, int lost) {}

    /**
     * Counts and rates. A rate is null below its minimum sample; the recent ones cover the latest {@value #RECENT} offers
     * or {@value #RECENT_GAMES} games and show when the all-time one does.
     *
     * @param offered how often it was shown (surfaced)
     * @param picked  how often it was taken
     * @param decks   how many decks hold it
     */
    public record Rates(int offered, int picked, Double pickRate, Double recentPickRate, int decks, int gamesWon, int gamesLost,
                        Double winRate, Double recentWinRate) {}

    public static Rates rates(List<Shown> shown, int decks, List<Played> played) {
        List<Shown> byTime = shown.stream().sorted(Comparator.comparing(Shown::at)).toList();
        int picked = (int) byTime.stream().filter(Shown::taken).count();
        boolean pickShown = byTime.size() >= MIN_OFFERS;
        List<Shown> lastShown = byTime.subList(Math.max(0, byTime.size() - RECENT), byTime.size());

        List<Played> sittings = played.stream().sorted(Comparator.comparing(Played::at)).toList();
        int won = sittings.stream().mapToInt(Played::won).sum();
        int lost = sittings.stream().mapToInt(Played::lost).sum();
        boolean winShown = won + lost >= MIN_GAMES;
        int recentWon = 0, recentGames = 0;
        for (int i = sittings.size() - 1; i >= 0 && recentGames < RECENT_GAMES; i--) {
            recentWon += sittings.get(i).won();
            recentGames += sittings.get(i).won() + sittings.get(i).lost();
        }

        return new Rates(byTime.size(), picked,
                pickShown ? ratio(picked, byTime.size()) : null,
                pickShown ? ratio((int) lastShown.stream().filter(Shown::taken).count(), lastShown.size()) : null,
                decks, won, lost,
                winShown ? ratio(won, won + lost) : null,
                winShown ? ratio(recentWon, recentGames) : null);
    }

    /** {@code part / whole}, or null when there's nothing to divide. */
    static Double ratio(int part, int whole) {
        return whole == 0 ? null : (double) part / whole;
    }
}
