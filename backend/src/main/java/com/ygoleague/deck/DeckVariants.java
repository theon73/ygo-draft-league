package com.ygoleague.deck;

import com.ygoleague.deck.DeckLists.Section;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A variant's list from the base and the variant's changes (YGO-131, docs/deck-editor-plan.md decisions 1 and 10). No
 * Spring; the editor has the same rules in the browser ({@code editor/variants.ts}).
 *
 * <p>A change adds copies of a card in one artwork to a section (positive) or takes them out (negative). The variant's
 * list is the base's, in the base's order, with each change applied (a row taken down to nothing goes); added cards
 * the base doesn't have go at the end of their kind (monsters, spells, traps), in the order they were added. A change
 * that takes out more than the base has is <em>stale</em>: it's kept (and flagged) rather than dropped, and applies
 * again if the base gets the card back.
 */
public final class DeckVariants {

    private DeckVariants() {}

    /** A row of a list or a change: {@code kind} 0 monster, 1 spell, 2 trap (for placing added cards). */
    public record Line(Section section, long cardId, long passcode, int copies, int kind) {
        String key() {
            return section + ":" + cardId + ":" + passcode;
        }

        Line withCopies(int n) {
            return new Line(section, cardId, passcode, n, kind);
        }
    }

    public static List<Line> resolve(List<Line> base, List<Line> changes) {
        Map<String, Integer> delta = new HashMap<>();
        for (Line c : changes) delta.merge(c.key(), c.copies(), Integer::sum);
        Map<String, Line> inBase = new HashMap<>();
        for (Line b : base) inBase.put(b.key(), b);
        List<Line> out = new ArrayList<>();
        for (Section s : Section.values()) {
            List<Line> section = new ArrayList<>();
            for (Line b : base) {
                if (b.section() != s) continue;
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
