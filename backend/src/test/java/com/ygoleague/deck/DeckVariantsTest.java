package com.ygoleague.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.deck.DeckLists.Section;
import com.ygoleague.deck.DeckVariants.Line;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Variants as changes on top of the base (YGO-131). */
class DeckVariantsTest {

    static Line main(long card, int copies, int kind) { return new Line(Section.MAIN, card, card, copies, kind); }
    static Line side(long card, int copies, int kind) { return new Line(Section.SIDE, card, card, copies, kind); }

    static final List<Line> BASE = List.of(main(1, 3, 0), main(2, 1, 0), main(3, 2, 1), main(4, 3, 2), side(5, 2, 0));

    @Test
    void noChangesIsTheBase() {
        assertEquals(BASE, DeckVariants.resolve(BASE, List.of()));
    }

    @Test
    void changesAddTakeOutAndPlaceNewCardsByKind() {
        List<Line> v = DeckVariants.resolve(BASE, List.of(
                main(4, -3, 2),        // all of a trap out
                main(1, -1, 0),        // one fewer
                main(9, 2, 1),         // a new spell: after the spells
                main(8, 1, 0),         // a new monster: after the monsters
                side(5, -1, 0), side(1, 1, 0)));   // sided: one out of Side, one Main monster into Side
        assertEquals(List.of(main(1, 2, 0), main(2, 1, 0), main(8, 1, 0), main(3, 2, 1), main(9, 2, 1),
                side(5, 1, 0), side(1, 1, 0)), v);
    }

    @Test
    void aChangeThatTakesOutMoreThanTheBaseHasIsStaleAndClamped() {
        Line gone = main(7, -2, 2);   // the base doesn't have card 7
        Line tooMany = main(2, -2, 0); // the base has 1
        assertTrue(DeckVariants.stale(gone, BASE));
        assertTrue(DeckVariants.stale(tooMany, BASE));
        assertFalse(DeckVariants.stale(main(1, -3, 0), BASE), "exactly all of them is fine");
        assertFalse(DeckVariants.stale(main(1, 2, 0), BASE));
        List<Line> v = DeckVariants.resolve(BASE, List.of(gone, tooMany));
        assertEquals(List.of(main(1, 3, 0), main(3, 2, 1), main(4, 3, 2), side(5, 2, 0)), v, "clamped at none");
        List<Line> later = DeckVariants.resolve(List.of(main(7, 3, 2)), List.of(gone));
        assertEquals(List.of(main(7, 1, 2)), later, "the base gets the card back: the change applies again");
    }

    @Test
    void artworksAreSeparateRows() {
        List<Line> base = List.of(new Line(Section.MAIN, 1, 100, 2, 0));
        List<Line> v = DeckVariants.resolve(base, List.of(new Line(Section.MAIN, 1, 101, 1, 0)));
        assertEquals(List.of(new Line(Section.MAIN, 1, 100, 2, 0), new Line(Section.MAIN, 1, 101, 1, 0)), v);
    }
}
