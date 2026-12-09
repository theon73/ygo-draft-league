package com.ygoleague.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.banlist.BanStatus;
import com.ygoleague.deck.DeckCheck.Kind;
import com.ygoleague.deck.DeckCheck.Problem;
import com.ygoleague.deck.DeckCheck.Row;
import com.ygoleague.deck.DeckCheck.Rules;
import com.ygoleague.deck.DeckLists.Section;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The deck check (YGO-130): sizes, copies, ban lists, release dates, sections. */
class DeckCheckTest {

    static final LocalDate OLD = LocalDate.of(2002, 6, 1);
    static final LocalDate MARCH_2008 = LocalDate.of(2008, 3, 1);

    /** 40 Main Deck cards: 13 different cards at 3, and one at 1. */
    static List<Row> legal40() {
        List<Row> rows = new ArrayList<>();
        for (long i = 1; i <= 13; i++) rows.add(new Row(i, "Card " + i, Section.MAIN, 3, false, OLD));
        rows.add(new Row(14, "Card 14", Section.MAIN, 1, false, OLD));
        return rows;
    }

    @Test
    void aLegalDeckHasNoProblems() {
        assertEquals(List.of(), DeckCheck.check(legal40(), Rules.standard(Map.of(), MARCH_2008)));
    }

    @Test
    void sizes() {
        List<Row> rows = new ArrayList<>(legal40());
        rows.removeLast();
        rows.add(new Row(20, "Side", Section.SIDE, 3, false, OLD));
        for (long i = 21; i <= 25; i++) rows.add(new Row(i, "Side " + i, Section.SIDE, 3, false, OLD));
        List<Problem> p = DeckCheck.check(rows, Rules.standard(Map.of(), null));
        assertEquals(List.of("The Main Deck has 39 cards; it needs at least 40", "The Side Deck has 18 cards; it can have at most 15"),
                p.stream().map(Problem::message).toList());
        assertTrue(p.stream().allMatch(x -> x.kind() == Kind.SIZE));
    }

    @Test
    void copiesCountAcrossSections() {
        List<Row> rows = new ArrayList<>(legal40());
        rows.add(new Row(1, "Card 1", Section.SIDE, 1, false, OLD));
        List<Problem> p = DeckCheck.check(rows, Rules.standard(Map.of(), null));
        assertEquals(1, p.size());
        assertEquals(Kind.COPIES, p.getFirst().kind());
        assertEquals("4 copies of Card 1; at most 3", p.getFirst().message());
        assertEquals(List.of(1L), p.getFirst().cardIds());
    }

    @Test
    void theBanListLowersCopies() {
        Map<Long, BanStatus> list = Map.of(1L, BanStatus.FORBIDDEN, 2L, BanStatus.LIMITED, 3L, BanStatus.SEMI_LIMITED,
                14L, BanStatus.LIMITED);
        List<Problem> p = DeckCheck.check(legal40(), Rules.standard(list, null));
        assertEquals(List.of("Card 1 is Forbidden", "3 copies of Card 2; it's Limited (1)", "3 copies of Card 3; it's Semi-Limited (2)"),
                p.stream().map(Problem::message).toList(), "a Limited card at 1 is fine");
        assertTrue(p.stream().allMatch(x -> x.kind() == Kind.BAN_LIST));
        assertFalse(DeckCheck.passes(legal40(), list, null));
        assertTrue(DeckCheck.passes(legal40(), Map.of(14L, BanStatus.LIMITED), null));
    }

    @Test
    void cardsReleasedAfterTheCutoffOrNeverInTheTcg() {
        List<Row> rows = new ArrayList<>(legal40());
        rows.set(0, new Row(1, "Late", Section.MAIN, 3, false, LocalDate.of(2008, 3, 2)));
        rows.set(1, new Row(2, "OCG only", Section.MAIN, 3, false, null));
        List<Problem> p = DeckCheck.check(rows, Rules.standard(Map.of(), MARCH_2008));
        assertEquals(1, p.size());
        assertEquals(Kind.RELEASE, p.getFirst().kind());
        assertEquals("Late, OCG only weren't released in the TCG by 2008-03-01", p.getFirst().message());
        assertEquals(List.of(1L, 2L), p.getFirst().cardIds());
        assertFalse(DeckCheck.passes(rows, Map.of(), MARCH_2008));
        assertTrue(DeckCheck.passes(rows, Map.of(), null), "no cutoff, no release check");
        assertTrue(DeckCheck.passes(List.of(new Row(1, "On the day", Section.MAIN, 1, false, MARCH_2008)), Map.of(), MARCH_2008));
    }

    @Test
    void cardsInTheWrongSection() {
        List<Row> rows = new ArrayList<>(legal40());
        rows.add(new Row(30, "Fusion", Section.MAIN, 1, true, OLD));
        rows.add(new Row(31, "Spell", Section.EXTRA, 1, false, OLD));
        rows.add(new Row(32, "Fusion in Side", Section.SIDE, 1, true, OLD));
        List<String> messages = DeckCheck.check(rows, Rules.standard(Map.of(), null)).stream()
                .filter(x -> x.kind() == Kind.SECTION).map(Problem::message).toList();
        assertEquals(List.of("Fusion belongs in the Extra Deck", "Spell can't be in the Extra Deck"), messages,
                "the Side Deck can hold anything");
    }

    // ---- Season decks (YGO-133) ----

    static DeckCheck.SeasonRules season(java.util.Set<Long> mine, Map<Long, String> others, Map<Long, DeckCheck.Limit> limits) {
        java.util.Set<Long> pool = new java.util.HashSet<>();
        for (long i = 1; i <= 14; i++) pool.add(i);
        return new DeckCheck.SeasonRules("Spring", pool, limits, mine, others);
    }

    static java.util.Set<Long> all14() {
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (long i = 1; i <= 14; i++) ids.add(i);
        return ids;
    }

    @Test
    void aSeasonDeckOfYourOwnCardsHasNoProblems() {
        assertEquals(List.of(), DeckCheck.check(legal40(), Rules.season(season(all14(), Map.of(), Map.of()))));
    }

    @Test
    void theSeasonsPoolReplacesTheReleaseDate() {
        List<Row> rows = new ArrayList<>(legal40());
        rows.removeLast();
        rows.add(new Row(14, "Late exception", Section.MAIN, 1, false, LocalDate.of(2009, 1, 1)));
        rows.add(new Row(99, "Not in the pool", Section.SIDE, 1, false, OLD));
        List<Problem> p = DeckCheck.check(rows, Rules.season(season(all14(), Map.of(), Map.of())));
        assertEquals(List.of("Not in the pool isn't in the Spring pool"), p.stream().map(Problem::message).toList(),
                "an exception past the cutoff is fine; a card outside the pool isn't, and isn't also an ownership problem");
        assertEquals(Kind.POOL, p.getFirst().kind());
    }

    @Test
    void seasonLimitsSoftBansAndHouseLimits() {
        Map<Long, DeckCheck.Limit> limits = Map.of(
                1L, new DeckCheck.Limit(1, DeckCheck.Why.LIMITED),
                2L, new DeckCheck.Limit(0, DeckCheck.Why.SOFT_BANNED),
                3L, new DeckCheck.Limit(2, DeckCheck.Why.LEAGUE_LIMIT),
                4L, new DeckCheck.Limit(0, DeckCheck.Why.FORBIDDEN),
                5L, new DeckCheck.Limit(2, DeckCheck.Why.SEMI_LIMITED));
        List<Problem> p = DeckCheck.check(legal40(), Rules.season(season(all14(), Map.of(), limits)));
        assertEquals(List.of("3 copies of Card 1; it's Limited (1)", "Card 2 is soft-banned in Spring", "3 copies of Card 3; the league allows 2",
                "Card 4 is Forbidden", "3 copies of Card 5; it's Semi-Limited (2)"), p.stream().map(Problem::message).toList());
        assertEquals(List.of(Kind.BAN_LIST, Kind.BAN_LIST, Kind.COPIES, Kind.BAN_LIST, Kind.BAN_LIST), p.stream().map(Problem::kind).toList());
    }

    @Test
    void cardsOffYourRosterAreFlagged() {
        java.util.Set<Long> mine = all14();
        mine.removeAll(List.of(1L, 2L, 3L, 4L));
        List<Problem> p = DeckCheck.check(legal40(), Rules.season(season(mine, Map.of(1L, "Bob", 3L, "Bob", 2L, "Ann"), Map.of())));
        assertEquals(List.of("Card 2 is on Ann's roster", "Card 1, Card 3 are on Bob's roster",
                "Not on your roster: Card 4 (free agent: claim it to play it in league matches)"), p.stream().map(Problem::message).toList());
        assertEquals(List.of(List.of(2L), List.of(1L, 3L), List.of(4L)), p.stream().map(Problem::cardIds).toList());
        // Someone who doesn't play in the season isn't checked for ownership.
        assertEquals(List.of(), DeckCheck.check(legal40(), Rules.season(season(null, Map.of(1L, "Bob"), Map.of()))));
    }
}
