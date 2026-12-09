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
import java.util.TreeMap;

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
     * The rules: section sizes, copies per card, a ban list's statuses (empty: none), and a release cutoff (null: none);
     * or, for a deck built for a league season, that season's rules ({@code season}), which replace the list and cutoff.
     */
    public record Rules(int mainMin, int mainMax, int extraMax, int sideMax, int copies, Map<Long, BanStatus> statuses,
                        LocalDate cutoff, SeasonRules season) {
        public Rules {
            statuses = statuses == null ? Map.of() : Map.copyOf(statuses);
        }

        /** Today's TCG sizes and 3 copies, with a ban list and cutoff (either may be absent). */
        public static Rules standard(Map<Long, BanStatus> statuses, LocalDate cutoff) {
            return new Rules(40, 60, 15, 15, 3, statuses, cutoff, null);
        }

        /** Today's TCG sizes, with a season's pool, limits and rosters (YGO-133). */
        public static Rules season(SeasonRules season) {
            return new Rules(40, 60, 15, 15, 3, Map.of(), null, season);
        }
    }

    /** Why a season allows fewer than 3 copies of a card (or more, for a house limit): its list, a soft ban, or the league. */
    public enum Why { FORBIDDEN, LIMITED, SEMI_LIMITED, SOFT_BANNED, LEAGUE_LIMIT }

    public record Limit(int max, Why why) {}

    /**
     * A league season's rules for a deck (YGO-133): the valid cards are its pool (the dated pool with the commissioners'
     * exceptions and removals, not a list plus a cutoff), copies come from {@code limits} (cards not in it: 3), and every
     * card should be on your roster (Theo, 2026-12-08: league matches take only cards you own; free agents are allowed
     * while planning, and flagged). {@code mine} is null when you don't play in the season: then ownership isn't checked.
     * {@code others}: cards on other players' rosters, with their names.
     */
    public record SeasonRules(String name, Set<Long> pool, Map<Long, Limit> limits, Set<Long> mine, Map<Long, String> others) {
        public SeasonRules {
            pool = Set.copyOf(pool);
            limits = Map.copyOf(limits);
            mine = mine == null ? null : Set.copyOf(mine);
            others = others == null ? Map.of() : Map.copyOf(others);
        }
    }

    public enum Kind { SIZE, COPIES, BAN_LIST, RELEASE, SECTION, POOL, OWNERSHIP }

    public record Problem(Kind kind, String message, List<Long> cardIds) {}

    public static List<Problem> check(List<Row> rows, Rules rules) {
        List<Problem> out = new ArrayList<>();
        Map<Section, Integer> sizes = new EnumMap<>(Section.class);
        for (Section s : Section.values()) sizes.put(s, 0);
        Map<Long, Card> cards = new LinkedHashMap<>();
        for (Row r : rows) {
            sizes.merge(r.section(), r.copies(), Integer::sum);
            cards.merge(r.cardId(), new Card(r.name(), r.copies(), r.tcgDate()),
                    (a, b) -> new Card(a.name(), a.copies() + b.copies(), a.tcgDate()));
        }
        size(out, "Main Deck", sizes.get(Section.MAIN), rules.mainMin(), rules.mainMax());
        size(out, "Extra Deck", sizes.get(Section.EXTRA), 0, rules.extraMax());
        size(out, "Side Deck", sizes.get(Section.SIDE), 0, rules.sideMax());

        if (rules.season() != null) season(out, rules.season(), cards);
        else for (var e : cards.entrySet()) {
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

    /** A card of the deck: its copies across sections and artworks. */
    private record Card(String name, int copies, LocalDate tcgDate) {}

    /** A season's copies, pool and ownership problems; {@code cards} in the deck's order. */
    private static void season(List<Problem> out, SeasonRules season, Map<Long, Card> cards) {
        for (var e : cards.entrySet()) {
            long id = e.getKey();
            String name = e.getValue().name();
            int n = e.getValue().copies();
            Limit limit = season.limits().get(id);
            if (limit == null) {
                if (n > 3) out.add(new Problem(Kind.COPIES, n + " copies of " + name + "; at most 3", List.of(id)));
                continue;
            }
            switch (limit.why()) {
                case SOFT_BANNED -> out.add(new Problem(Kind.BAN_LIST, name + " is soft-banned in " + season.name(), List.of(id)));
                case FORBIDDEN -> out.add(new Problem(Kind.BAN_LIST, name + " is Forbidden", List.of(id)));
                case LIMITED, SEMI_LIMITED -> {
                    if (n > limit.max()) out.add(new Problem(Kind.BAN_LIST, n + " copies of " + name + "; it's "
                            + (limit.why() == Why.LIMITED ? "Limited (1)" : "Semi-Limited (2)"), List.of(id)));
                }
                case LEAGUE_LIMIT -> {
                    if (n > limit.max()) out.add(new Problem(Kind.COPIES, n + " copies of " + name + "; the league allows "
                            + (limit.max() == 0 ? "none" : String.valueOf(limit.max())), List.of(id)));
                }
            }
        }

        List<Long> outside = cards.keySet().stream().filter(id -> !season.pool().contains(id)).toList();
        if (!outside.isEmpty()) {
            out.add(new Problem(Kind.POOL, join(outside, cards) + (outside.size() == 1 ? " isn't" : " aren't") + " in the "
                    + season.name() + " pool", outside));
        }
        if (season.mine() == null) return;
        Map<String, List<Long>> byOwner = new TreeMap<>();
        List<Long> free = new ArrayList<>();
        for (long id : cards.keySet()) {
            if (!season.pool().contains(id) || season.mine().contains(id)) continue;
            String owner = season.others().get(id);
            if (owner != null) byOwner.computeIfAbsent(owner, k -> new ArrayList<>()).add(id);
            else free.add(id);
        }
        byOwner.forEach((owner, ids) -> out.add(new Problem(Kind.OWNERSHIP, join(ids, cards) + (ids.size() == 1 ? " is" : " are")
                + " on " + owner + "'s roster", ids)));
        if (!free.isEmpty()) {
            out.add(new Problem(Kind.OWNERSHIP, "Not on your roster: " + join(free, cards) + " (free agent" + (free.size() == 1 ? "" : "s")
                    + ": claim " + (free.size() == 1 ? "it" : "them") + " to play " + (free.size() == 1 ? "it" : "them")
                    + " in league matches)", free));
        }
    }

    private static String join(List<Long> ids, Map<Long, Card> cards) {
        return String.join(", ", ids.stream().map(id -> cards.get(id).name()).toList());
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
