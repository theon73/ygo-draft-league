package com.ygoleague.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.deck.DeckLists.Line;
import com.ygoleague.deck.DeckLists.Parsed;
import com.ygoleague.deck.DeckLists.Row;
import com.ygoleague.deck.DeckLists.Section;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Reading and writing deck lists (YGO-128): .ydk files and the text shapes people paste. */
class DeckListsTest {

    @Test
    void readsAYdkWithItsSections() {
        Parsed p = DeckLists.parse("""
                #created by someone
                #main
                46986414
                46986414

                #extra
                12345678
                !side
                555
                not a passcode
                """);
        assertTrue(p.ydk());
        assertEquals(List.of(Section.MAIN, Section.MAIN, Section.EXTRA, Section.SIDE), p.cards().stream().map(Line::section).toList());
        assertEquals(46986414L, p.cards().getFirst().passcode());
        assertEquals(1, p.junk().size());
        assertEquals(10, p.junk().getFirst().number(), "line numbers count from 1, blank lines included");
    }

    @Test
    void bareLinesOfPasscodesAreAYdk() {
        assertTrue(DeckLists.parse("46986414\n89631139\n").ydk());
        assertFalse(DeckLists.parse("46986414\nDark Magician\n").ydk());
    }

    @Test
    void readsTheSitesOwnTextShape() {
        Parsed p = DeckLists.parse("""
                Main Deck:
                3x Des Frog
                1x T.A.D.P.O.L.E.
                ---------
                Extra Deck:
                3x D.3.S. Frog
                ---------
                Side Deck:
                1x Slime Toad
                ---------
                """);
        assertFalse(p.ydk());
        assertEquals(List.of("Des Frog", "T.A.D.P.O.L.E.", "D.3.S. Frog", "Slime Toad"), p.cards().stream().map(Line::name).toList());
        assertEquals(List.of(3, 1, 3, 1), p.cards().stream().map(Line::copies).toList());
        assertEquals(List.of(Section.MAIN, Section.MAIN, Section.EXTRA, Section.SIDE), p.cards().stream().map(Line::section).toList());
    }

    @Test
    void readsOtherCountsAndHeaders() {
        Parsed p = DeckLists.parse("""
                Monsters (3)
                3 Des Frog
                Mother Grizzly x2
                - Sangan
                // a comment
                Fusion Deck (1)
                1 x D.3.S. Frog
                SIDE
                2×Kycoo the Ghost Destroyer
                """);
        assertEquals(List.of("Des Frog", "Mother Grizzly", "Sangan", "D.3.S. Frog", "Kycoo the Ghost Destroyer"),
                p.cards().stream().map(Line::name).toList());
        assertEquals(List.of(3, 2, 1, 1, 2), p.cards().stream().map(Line::copies).toList());
        assertEquals(List.of(Section.MAIN, Section.MAIN, Section.MAIN, Section.EXTRA, Section.SIDE),
                p.cards().stream().map(Line::section).toList());
    }

    @Test
    void keepsTheWholeLineForNamesStartingWithANumber() {
        Line l = DeckLists.parse("7 Colored Fish").cards().getFirst();
        assertEquals("Colored Fish", l.name());
        assertEquals(7, l.copies());
        assertEquals("7 Colored Fish", l.text(), "the resolver tries the whole line first");
    }

    @Test
    void writesTheTextShape() {
        String text = DeckLists.text(List.of(new Row("Des Frog", 1, 3), new Row("Sangan", 2, 1)), List.of(),
                List.of(new Row("Slime Toad", 3, 1)));
        assertEquals("""
                Main Deck:
                3x Des Frog
                1x Sangan
                ---------
                Side Deck:
                1x Slime Toad
                ---------
                """, text);
    }

    @Test
    void writesAYdkWithOneLinePerCopy() {
        String ydk = DeckLists.ydk(List.of(new Row("A", 11, 2)), List.of(new Row("B", 22, 1)), List.of());
        assertEquals("#created by YGO Draft League\n#main\n11\n11\n#extra\n22\n!side\n", ydk);
        Parsed back = DeckLists.parse(ydk);
        assertEquals(3, back.cards().size(), "a written .ydk reads back");
    }
}
