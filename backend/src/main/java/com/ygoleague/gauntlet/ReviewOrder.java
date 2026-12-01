package com.ygoleague.gauntlet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The card review queue's order (YGO-55), pure: related cards come together, so the bundle and
 * unlock decisions about a group are made in one go (all the Gladiator Beast cards in a row; Exodia's
 * pieces with Exodia Necross and Contract with Exodia).
 *
 * <p>Each card joins one archetype: the catalog's tag, else the first archetype its text names in
 * quotes (Defensive Tactics names "Gladiator Beast"). Other links join cards to each other: one
 * names the other in quotes, or a mid-draft bundle holds both. Links never merge two archetypes,
 * since cards that bridge them (Toon Summoned Skull is tagged Archfiend; Toon Dark Magician Girl names
 * Magician of Black Chaos) would chain whole families into one; on the March 2008 pool that made a
 * group of 315. A hub card links nothing by name or bundle: one in {@value #BUNDLE_HUB} or more bundles
 * (Polymerization, Toon World, Dark Magician), or named by more than {@value #NAME_HUB} cards.
 *
 * <p>Each group comes first, by its label (its archetype, else the card its members name most), cards
 * within it by kind and then name. Cards linked to nothing follow, in the ratings file's order.
 */
public final class ReviewOrder {

    private ReviewOrder() {}

    /**
     * A card in the pool, in the ratings file's order. {@code archetype} is the catalog's tag (null if
     * none); {@code namedArchetypes} and {@code namedCards} are what its text names in quotes.
     */
    public record Card(long passcode, String name, String kind, String archetype, Set<String> namedArchetypes, List<String> namedCards) {}

    /** A card's place in the queue: its group's label (null when it's linked to nothing) and size. */
    public record Entry(long passcode, String group, int groupSize) {}

    private static final List<String> KINDS = List.of("Monster", "Spell", "Trap", "Extra Deck");

    /** A card in this many mid-draft bundles or more doesn't link them. */
    public static final int BUNDLE_HUB = 3;
    /** A card named by more cards than this isn't linked to them by name. */
    public static final int NAME_HUB = 8;

    public static List<Entry> order(List<Card> cards, List<List<String>> bundles) {
        int n = cards.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        Map<String, Integer> byName = new HashMap<>();
        for (int i = 0; i < n; i++) byName.putIfAbsent(cards.get(i).name(), i);

        Map<String, Integer> inBundles = new HashMap<>(), namedBy = new HashMap<>();
        for (List<String> bundle : bundles) for (String name : new java.util.HashSet<>(bundle)) inBundles.merge(name, 1, Integer::sum);
        for (Card c : cards) for (String named : new java.util.HashSet<>(c.namedCards())) namedBy.merge(named, 1, Integer::sum);

        // Each group's archetype, by its root (null: none yet). Two groups with different archetypes never merge.
        String[] archetype = new String[n];
        Map<String, Integer> firstWithArchetype = new HashMap<>();
        for (int i = 0; i < n; i++) {
            Card c = cards.get(i);
            String a = c.archetype() != null ? c.archetype() : c.namedArchetypes().stream().sorted().findFirst().orElse(null);
            if (a == null) continue;
            Integer first = firstWithArchetype.putIfAbsent(key(a), i);
            if (first == null) archetype[i] = a;
            else link(parent, archetype, first, i);
        }
        for (int i = 0; i < n; i++) {
            for (String named : cards.get(i).namedCards()) {
                Integer j = byName.get(named);
                if (j != null && j != i && namedBy.getOrDefault(named, 0) <= NAME_HUB) link(parent, archetype, i, j);
            }
        }
        for (List<String> bundle : bundles) {
            Integer first = null;
            for (String name : bundle) {
                Integer j = byName.get(name);
                if (j == null || inBundles.getOrDefault(name, 0) >= BUNDLE_HUB) continue;
                if (first == null) first = j;
                else link(parent, archetype, first, j);
            }
        }

        Map<Integer, List<Integer>> groups = new HashMap<>();
        for (int i = 0; i < n; i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);

        record Group(String label, List<Integer> members) {}
        List<Group> linked = new ArrayList<>();
        List<Integer> alone = new ArrayList<>();
        for (List<Integer> members : groups.values()) {
            if (members.size() == 1) alone.addAll(members);
            else {
                String a = archetype[find(parent, members.getFirst())];
                linked.add(new Group(a != null ? a : label(cards, members), members));
            }
        }
        linked.sort(Comparator.comparing((Group g) -> g.label().toLowerCase(Locale.ROOT)).thenComparing(g -> g.members().getFirst()));
        alone.sort(Comparator.naturalOrder());

        List<Entry> out = new ArrayList<>(n);
        for (Group g : linked) {
            g.members().stream()
                    .sorted(Comparator.comparingInt((Integer i) -> kindOrder(cards.get(i).kind()))
                            .thenComparing(i -> cards.get(i).name().toLowerCase(Locale.ROOT)))
                    .forEach(i -> out.add(new Entry(cards.get(i).passcode(), g.label(), g.members().size())));
        }
        alone.forEach(i -> out.add(new Entry(cards.get(i).passcode(), null, 1)));
        return out;
    }

    /** A group without an archetype's label: the card its members name most, else its first card in queue order (monsters first). */
    private static String label(List<Card> cards, List<Integer> members) {
        Map<String, Integer> archetypes = new HashMap<>();
        Map<String, Integer> named = new HashMap<>();
        Set<String> names = new java.util.HashSet<>();
        for (int i : members) names.add(cards.get(i).name());
        for (int i : members) {
            Card c = cards.get(i);
            if (c.archetype() != null) archetypes.merge(c.archetype(), 1, Integer::sum);
            for (String nc : c.namedCards()) if (names.contains(nc)) named.merge(nc, 1, Integer::sum);
        }
        Comparator<Map.Entry<String, Integer>> most = Map.Entry.<String, Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey());
        if (!archetypes.isEmpty()) return archetypes.entrySet().stream().sorted(most).findFirst().orElseThrow().getKey();
        if (!named.isEmpty()) return named.entrySet().stream().sorted(most).findFirst().orElseThrow().getKey();
        return members.stream().min(Comparator.comparingInt((Integer i) -> kindOrder(cards.get(i).kind()))
                .thenComparing(i -> cards.get(i).name(), String.CASE_INSENSITIVE_ORDER)).map(i -> cards.get(i).name()).orElseThrow();
    }

    private static int kindOrder(String kind) {
        int i = KINDS.indexOf(kind);
        return i < 0 ? KINDS.size() : i;
    }

    private static String key(String s) {
        return s.strip().toLowerCase(Locale.ROOT);
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    /** Joins two cards' groups, unless each already has a different archetype. */
    private static void link(int[] parent, String[] archetype, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra == rb) return;
        if (archetype[ra] != null && archetype[rb] != null && !key(archetype[ra]).equals(key(archetype[rb]))) return;
        int root = Math.min(ra, rb), child = Math.max(ra, rb);
        parent[child] = root;
        if (archetype[root] == null) archetype[root] = archetype[child];
    }
}
