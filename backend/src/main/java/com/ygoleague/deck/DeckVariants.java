package com.ygoleague.deck;

import com.ygoleague.deck.DeckLists.Section;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A variant's list from the base and the variant's changes (YGO-131, docs/deck-editor-plan.md decisions 1 and 10). No
 * Spring; the editor has the same rules in the browser ({@code editor/variants.ts}).
 *
 * <p>A change adds copies of a card in one artwork to a section (positive) or takes them out (negative). The variant's
 * list is the base's, in the base's order, with each change applied (a row taken down to nothing goes); added cards
 * the base doesn't have go at the end of their kind (monsters, spells, traps), in the order they were added. A section
 * the base keeps in the editor's Sort order is in that order in the variant too, added cards included (YGO-268). A change
 * that takes out more than the base has is <em>stale</em>: it's kept (and flagged) rather than dropped, and applies
 * again if the base gets the card back.
 */
public final class DeckVariants {

    private DeckVariants() {}

    /**
     * A row of a list or a change: {@code kind} 0 monster, 1 spell, 2 trap (for placing added cards); {@code level} (its
     * Level, Rank or Link Rating, 0 for none) and {@code name} for the Sort order.
     */
    public record Line(Section section, long cardId, long passcode, int copies, int kind, int level, String name) {
        public Line {
            name = name == null ? "" : name;
        }

        /** A row without what the Sort order needs (tests that don't sort). */
        public Line(Section section, long cardId, long passcode, int copies, int kind) {
            this(section, cardId, passcode, copies, kind, 0, "");
        }

        String key() {
            return section + ":" + cardId + ":" + passcode;
        }

        Line withCopies(int n) {
            return new Line(section, cardId, passcode, n, kind, level, name);
        }
    }

    /**
     * The editor's Sort (deckState.ts {@code sorted}): monsters, spells, traps; monsters by Level (or Rank, or Link
     * Rating), highest first; then by name, as the browser orders names; then by artwork.
     */
    static final Comparator<Line> SORT_ORDER = Comparator.comparingInt(Line::kind)
            .thenComparing(Comparator.comparingInt(Line::level).reversed())
            .thenComparing(Line::name, CardNameOrder.INSTANCE)
            .thenComparingLong(Line::passcode);

    /** Whether rows are in the Sort order (an empty or one-row section is). */
    static boolean sorted(List<Line> rows) {
        for (int i = 1; i < rows.size(); i++) if (SORT_ORDER.compare(rows.get(i - 1), rows.get(i)) > 0) return false;
        return true;
    }

    public static List<Line> resolve(List<Line> base, List<Line> changes) {
        Map<String, Integer> delta = new HashMap<>();
        for (Line c : changes) delta.merge(c.key(), c.copies(), Integer::sum);
        Map<String, Line> inBase = new HashMap<>();
        for (Line b : base) inBase.put(b.key(), b);
        List<Line> out = new ArrayList<>();
        for (Section s : Section.values()) {
            List<Line> section = new ArrayList<>();
            List<Line> baseSection = base.stream().filter(b -> b.section() == s).toList();
            for (Line b : baseSection) {
                int n = b.copies() + delta.getOrDefault(b.key(), 0);
                if (n > 0) section.add(b.withCopies(n));
            }
            for (Line c : changes) {
                if (c.section() != s || c.copies() <= 0 || inBase.containsKey(c.key())) continue;
                int at = section.size();
                for (int i = section.size() - 1; i >= -1; i--) {
                    if (i == -1 || section.get(i).kind() <= c.kind()) { at = i + 1; break; }
                }
                section.add(at, c);
            }
            if (sorted(baseSection)) section.sort(SORT_ORDER);
            out.addAll(section);
        }
        return out;
    }

    /** Whether a change takes out more copies than the base has (including a card the base doesn't have at all). */
    public static boolean stale(Line change, List<Line> base) {
        if (change.copies() >= 0) return false;
        int have = 0;
        for (Line b : base) if (b.key().equals(change.key())) have += b.copies();
        return have + change.copies() < 0;
    }
}
