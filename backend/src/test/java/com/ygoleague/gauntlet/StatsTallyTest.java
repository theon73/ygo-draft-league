package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.ygoleague.gauntlet.StatsTally.Played;
import com.ygoleague.gauntlet.StatsTally.Rates;
import com.ygoleague.gauntlet.StatsTally.Shown;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatsTallyTest {

    static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void ratesWaitForTheirMinimumSampleButCountsAlwaysShow() {
        List<Shown> shown = shown(19, i -> i % 2 == 0);
        Rates r = StatsTally.rates(shown, 3, played(6, 2, 1));   // 18 games
        assertEquals(19, r.offered());
        assertEquals(10, r.picked());
        assertNull(r.pickRate(), "19 offers: not yet");
        assertNull(r.recentPickRate());
        assertEquals(12, r.gamesWon());
        assertEquals(6, r.gamesLost());
        assertNull(r.winRate(), "18 games: not yet");
        assertEquals(3, r.decks());
    }

    @Test
    void theRecentRatesCoverTheLatestTenWhateverTheOrderTheyCameIn() {
        // 20 offers: taken in the first 10 (by time), never after. Given newest first, to check it sorts.
        List<Shown> shown = new ArrayList<>(shown(20, i -> i < 10));
        java.util.Collections.reverse(shown);
        Rates r = StatsTally.rates(shown, 0, List.of());
        assertEquals(0.5, r.pickRate());
        assertEquals(0.0, r.recentPickRate(), "the latest 10 were all passed over");

        // 12 sittings: the first two lost 0-2, the last ten won 2-1 (games: 20 won, 14 lost).
        List<Played> played = new ArrayList<>();
        for (int i = 0; i < 12; i++) played.add(new Played(T0.plusSeconds(i), i < 2 ? 0 : 2, i < 2 ? 2 : 1));
        Rates w = StatsTally.rates(List.of(), 1, played);
        assertEquals(20 / 34.0, w.winRate(), 1e-9, "games, not matches");
        assertEquals(14 / 21.0, w.recentWinRate(), 1e-9, "whole sittings from the newest until 20 games: seven of 3");
    }

    private static List<Shown> shown(int n, java.util.function.IntPredicate taken) {
        List<Shown> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Shown(T0.plusSeconds(i), taken.test(i)));
        return out;
    }

    private static List<Played> played(int n, int won, int lost) {
        List<Played> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Played(T0.plusSeconds(i), won, lost));
        return out;
    }
}
