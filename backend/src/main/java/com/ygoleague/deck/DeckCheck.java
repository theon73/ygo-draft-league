package com.ygoleague.deck;

import com.ygoleague.banlist.BanStatus;
import com.ygoleague.deck.DeckLists.Section;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What's wrong with a deck under a set of rules (YGO-130, docs/deck-editor-plan.md §5). No Spring: the deck service feeds
 * it, and the editor runs the same rules in the browser (frontend {@code editor/deckState.ts}) so it can check as you
 * edit. Problems are advice: a deck that has them still saves; only the duel lobby (and later league play) refuses.
 */
public final class DeckCheck {

    private DeckCheck() {}

    /** One row of a deck: a card (all artworks of it count together) in a section, with its copies. */
    public record Row(long cardId, String name, Section section, int copies, boolean extraDeckCard, LocalDate tcgDate) {}

    /**
     * The rules: section sizes, copies per card, a ban list's statuses (empty: none), and a release cutoff (null: none).
     */
    public record Rules(int mainMin, int mainMax, int extraMax, int sideMax, int copies, Map<Long, BanStatus> statuses,
                        LocalDate cutoff) {
        public Rules {
            statuses = statuses == null ? Map.of() : Map.copyOf(statuses);
        }

        /** Today's TCG sizes and 3 copies, with a ban list and cutoff (either may be absent). */
        public static Rules standard(Map<Long, BanStatus> statuses, LocalDate cutoff) {
            return new Rules(40, 60, 15, 15, 3, statuses, cutoff);
        }
    }

    public enum Kind { SIZE, COPIES, BAN_LIST, RELEASE, SECTION }

    public record Problem(Kind kind, String message, List<Long> cardIds) {}

    public static List<Problem> check(List<Row> rows, Rules rules) {
        List<Problem> out = new ArrayList<>();
        Map<Section, Integer> sizes = new EnumMap<>(Section.class);
        for (Section s : Section.values()) sizes.put(s, 0);
        record Card(String name, int copies, LocalDate tcgDate) {}
        Map<Long, Card> cards = new LinkedHashMap<>();
        for (Row r : rows) {
            sizes.merge(r.section(), r.copies(), Integer::sum);
            cards.merge(r.cardId(), new Card(r.name(), r.copies(), r.tcgDate()),
                    (a, b) -> new Card(a.name(), a.copies() + b.copies(), a.tcgDate()));
        }
        size(out, "Main Deck", sizes.get(Section.MAIN), rules.mainMin(), rules.mainMax());
        size(out, "Extra Deck", sizes.get(Section.EXTRA), 0, rules.extraMax());
        size(out, "Side Deck", sizes.get(Section.SIDE), 0, rules.sideMax());

        for (var e : cards.entrySet()) {
            Card c = e.getValue();
            BanStatus status = rules.statuses().get(e.getKey());
            if (status == BanStatus.FORBIDDEN) {
                out.add(new Problem(Kind.BAN_LIST, c.name() + " is Forbidden", List.of(e.getKey())));
            } else if (status != null && c.copies() > status.maxCopies()) {
                out.add(new Problem(Kind.BAN_LIST, c.copies() + " copies of " + c.name() + "; it's "
                        + (status == BanStatus.LIMITED ? "Limited (1)" : "Semi-Limited (2)"), List.of(e.getKey())));
            } else if (c.copies() > rules.copies()) {
                out.add(new Problem(Kind.COPIES, c.copies() + " copies of " + c.name() + "; at most " + rules.copies(),
                        List.of(e.getKey())));
            }
        }

        if (rules.cutoff() != null) {
            List<Long> late = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (var e : cards.entrySet()) {
                LocalDate d = e.getValue().tcgDate();
                if (d == null || d.isAfter(rules.cutoff())) {
                    late.add(e.getKey());
                    names.add(e.getValue().name());
                }
            }
            if (!late.isEmpty()) {
                out.add(new Problem(Kind.RELEASE, String.join(", ", names) + (late.size() == 1 ? " wasn't" : " weren't")
                        + " released in the TCG by " + rules.cutoff(), late));
            }
        }

        section(out, rows, Section.MAIN, true, " belong%s in the Extra Deck");
        section(out, rows, Section.EXTRA, false, " can't be in the Extra Deck");
        return out;
    }

    /** Whether the deck passes a ban list and its cutoff: copies against the list's statuses and release dates only. */
    public static boolean passes(List<Row> rows, Map<Long, BanStatus> statuses, LocalDate cutoff) {
        Map<Long, Integer> copies = new LinkedHashMap<>();
        for (Row r : rows) {
            copies.merge(r.cardId(), r.copies(), Integer::sum);
            if (cutoff != null && (r.tcgDate() == null || r.tcgDate().isAfter(cutoff))) return false;
        }
        for (var e : copies.entrySet()) {
            BanStatus s = statuses.get(e.getKey());
            if (s != null && e.getValue() > s.maxCopies()) return false;
        }
        return true;
    }

    private static void size(List<Problem> out, String section, int n, int min, int max) {
        if (n < min) out.add(new Problem(Kind.SIZE, "The " + section + " has " + n + " card" + (n == 1 ? "" : "s")
                + "; it needs at least " + min, List.of()));
        if (n > max) out.add(new Problem(Kind.SIZE, "The " + section + " has " + n + " cards; it can have at most " + max,
                List.of()));
    }

    private static void section(List<Problem> out, List<Row> rows, Section section, boolean extraDeckCards, String what) {
        Set<Long> ids = new LinkedHashSet<>();
        Set<String> names = new LinkedHashSet<>();
        for (Row r : rows) {
            if (r.section() == section && r.extraDeckCard() == extraDeckCards) {
                ids.add(r.cardId());
                names.add(r.name());
            }
        }
        if (!ids.isEmpty()) {
            out.add(new Problem(Kind.SECTION, String.join(", ", names) + what.formatted(names.size() == 1 ? "s" : ""),
                    List.copyOf(ids)));
        }
    }
}
