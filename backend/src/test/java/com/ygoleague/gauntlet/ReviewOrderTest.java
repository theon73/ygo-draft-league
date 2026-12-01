package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The card review queue's order (YGO-55): related cards together, archetypes kept apart, hubs linking nothing. */
class ReviewOrderTest {

    private final List<ReviewOrder.Card> cards = new ArrayList<>();

    private void card(String name, String kind, String archetype, Set<String> namedArchetypes, String... namedCards) {
        cards.add(new ReviewOrder.Card(1000 + cards.size(), name, kind, archetype, namedArchetypes, List.of(namedCards)));
    }

    /** Group label (or "-" when alone) -> names, in queue order. */
    private Map<String, List<String>> groups(List<List<String>> bundles) {
        Map<Long, String> names = new LinkedHashMap<>();
        cards.forEach(c -> names.put(c.passcode(), c.name()));
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (ReviewOrder.Entry e : ReviewOrder.order(cards, bundles)) {
            out.computeIfAbsent(e.group() == null ? "-" : e.group(), k -> new ArrayList<>()).add(names.get(e.passcode()));
        }
        return out;
    }

    @Test
    void relatedCardsComeTogetherAndTheRestFollowInFileOrder() {
        card("Pot of Greed", "Spell", null, Set.of());
        card("Defensive Tactics", "Trap", null, Set.of("Gladiator Beast"));
        card("Gladiator Beast Bestiari", "Monster", "Gladiator Beast", Set.of());
        card("Thousand Knives", "Spell", null, Set.of(), "Dark Magician");
        card("Sangan", "Monster", null, Set.of());
        card("Dark Magician", "Monster", null, Set.of());
        card("Contract with Exodia", "Spell", null, Set.of());
        card("Exodia Necross", "Monster", null, Set.of());
        assertEquals(Map.of(
                        "Dark Magician", List.of("Dark Magician", "Thousand Knives"),
                        "Exodia Necross", List.of("Exodia Necross", "Contract with Exodia"),
                        "Gladiator Beast", List.of("Gladiator Beast Bestiari", "Defensive Tactics"),
                        "-", List.of("Pot of Greed", "Sangan")),
                groups(List.of(List.of("Exodia Necross", "Contract with Exodia"))));
        assertEquals(List.of("Dark Magician", "Exodia Necross", "Gladiator Beast", "-"), List.copyOf(groups(List.of(
                List.of("Exodia Necross", "Contract with Exodia"))).keySet()), "groups by label, monsters first within one; lone cards last");
    }

    @Test
    void cardsThatBridgeTwoArchetypesDontMergeThem() {
        card("Toon World", "Spell", "Toon", Set.of());
        card("Toon Summoned Skull", "Monster", "Archfiend", Set.of("Toon"), "Toon World");
        card("Archfiend Soldier", "Monster", "Archfiend", Set.of());
        var g = groups(List.of());
        assertEquals(List.of("Archfiend Soldier", "Toon Summoned Skull"), g.get("Archfiend"), "its own tag decides");
        assertEquals(List.of("Toon World"), g.get("-"), "not pulled into Archfiend through Toon Summoned Skull");
    }

    @Test
    void hubCardsLinkNothing() {
        card("Polymerization", "Spell", null, Set.of());
        for (String f : List.of("A", "B", "C")) {
            card("Fusion " + f, "Extra Deck", null, Set.of());
            card("Material " + f, "Monster", null, Set.of());
        }
        var bundles = List.of(List.of("Polymerization", "Material A", "Fusion A"), List.of("Polymerization", "Material B", "Fusion B"),
                List.of("Polymerization", "Material C", "Fusion C"));
        var g = groups(bundles);
        assertEquals(3, g.size() - 1, "three fusion groups, not one through Polymerization: " + g);
        assertEquals(List.of("Polymerization"), g.get("-"));
    }
}
