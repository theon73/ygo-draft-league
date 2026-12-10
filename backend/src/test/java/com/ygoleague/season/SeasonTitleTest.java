package com.ygoleague.season;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ygoleague.league.League;
import org.junit.jupiter.api.Test;

/** How a season is named to people (YGO-144): by its league, plus its own name only on old multi-season leagues. */
class SeasonTitleTest {

    private final League league = new League("Friday Night Edison", null);

    @Test
    void aLeaguesOneSeasonIsJustTheLeague() {
        assertEquals("Friday Night Edison", new Season(league, "Friday Night Edison").title());
        assertEquals("Friday Night Edison", new Season(league, "friday night edison").title());
    }

    @Test
    void anOldLeaguesSeasonsAddTheirOwnName() {
        assertEquals("Friday Night Edison · Season 2", new Season(league, "Season 2").title());
    }
}
