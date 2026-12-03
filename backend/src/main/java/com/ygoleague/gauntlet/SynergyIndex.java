package com.ygoleague.gauntlet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which cards go together, read from card text (YGO-43, "card synergy"). Pure domain logic: built
 * from the catalog's Main Deck cards, no Spring or database.
 *
 * <p>Four kinds of link, found automatically (so there will be some misses and false links):
 * <ul>
 *   <li><b>Partners</b>: a card names another card in quotes ("Black Luster Ritual" names "Black
 *       Luster Soldier"). Taking one makes the other a <i>follow-up</i>: it's guaranteed a place in
 *       a later offer of its kind. Links go both ways: backwards, every card that names it when at
 *       most {@value #MAX_REVERSE_PARTNERS} do, otherwise only the first one released (an Exodia limb,
 *       named by the head, Contract with Exodia and Exodia Necross, brings back the head); the others
 *       are made more likely instead. A partner you already have isn't owed again.</li>
 *   <li><b>Copies</b>: a card names itself ("Thunder Dragon"). Taking one makes another copy a follow-up.</li>
 *   <li><b>Archetypes</b>: a card names an archetype ("Gravekeeper's"), or shares one with a drafted card.</li>
 *   <li><b>Types and Attributes</b>: a card mentions a Type ("Insect-Type monsters", "Insect
 *       monster") or an Attribute ("WATER monsters") that a drafted monster has, or the reverse.</li>
 * </ul>
 * The last two (and partners too broad to guarantee) make cards <i>more likely</i> in an offer
 * ({@link OfferGenerator}'s weighting) rather than guaranteed.
 */
public final class SynergyIndex {

    public static final int MAX_REVERSE_PARTNERS = 2;

    /** What the index needs to know about a card. {@code monster} is false for spells and traps. */
    public record CardInfo(long id, String name, String archetype, String race, String attribute, String text, boolean monster,
                           java.time.LocalDate released) {

        /** Without a release date (sorts last among cards that name the same one). */
        public CardInfo(long id, String name, String archetype, String race, String attribute, String text, boolean monster) {
            this(id, name, archetype, race, attribute, text, monster, null);
        }
    }

    public enum ChipKind { PARTNER, COPY, ARCHETYPE, TYPE, ATTRIBUTE }

    /** Why an offered card fits what you've drafted: a short label, and a sentence for its tooltip. */
    public record Chip(ChipKind kind, String label, String detail) {}

    /** One past pick, for working out which follow-ups are still due. */
    public record PastOffer(int pickNumber, List<Long> offered, Long chosen) {}

    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");
    // Longest names first, so "Beast-Warrior" isn't read as "Beast".
    private static final List<String> TYPES = List.of("Beast-Warrior", "Winged Beast", "Sea Serpent", "Divine-Beast", "Creator God",
            "Aqua", "Beast", "Cyberse", "Dinosaur", "Dragon", "Fairy", "Fiend", "Fish", "Illusion", "Insect", "Machine", "Plant",
            "Psychic", "Pyro", "Reptile", "Rock", "Spellcaster", "Thunder", "Warrior", "Wyrm", "Zombie");
    private static final Pattern TYPE_MENTION = Pattern.compile(
            "\\b(" + String.join("|", TYPES) + ")(?:-Type)? (?:monsters?|Tokens?|Normal Monsters?|Effect Monsters?)\\b");
    private static final Pattern ATTRIBUTE_MENTION = Pattern.compile("\\b(LIGHT|DARK|WATER|FIRE|EARTH|WIND)\\b");

    private final Map<Long, CardInfo> cards = new LinkedHashMap<>();
    private final Map<Long, Set<Long>> names = new HashMap<>();      // card -> cards it names (not itself)
    private final Map<Long, Set<Long>> namedBy = new HashMap<>();    // card -> cards that name it
    private final Set<Long> selfRef = new HashSet<>();
    private final Map<Long, Set<String>> quotedArchetypes = new HashMap<>();
    /** Custom archetypes (YGO-66) each card is on the list of, by card. */
    private final Map<Long, Set<String>> customArchetypes = new HashMap<>();
    private final Map<Long, Set<String>> types = new HashMap<>();
    private final Map<Long, Set<String>> attributes = new HashMap<>();

    public SynergyIndex(Collection<CardInfo> catalog) {
        this(catalog, Map.of());
    }

    /**
     * With custom archetypes (YGO-66): each archetype's name with the names of its cards. A card on a list belongs to
     * that archetype as it does to its catalog one: drafted, it makes the others more likely, with a chip.
     */
    public SynergyIndex(Collection<CardInfo> catalog, Map<String, Set<String>> custom) {
        Map<String, List<Long>> byName = new HashMap<>();
        Map<String, String> archetypes = new HashMap<>();   // lower case -> as written
        for (CardInfo c : catalog) {
            cards.put(c.id(), c);
            byName.computeIfAbsent(key(c.name()), k -> new ArrayList<>()).add(c.id());
            if (c.archetype() != null) archetypes.putIfAbsent(key(c.archetype()), c.archetype());
        }
        for (CardInfo c : catalog) {
            String text = c.text() == null ? "" : c.text();
            Matcher q = QUOTED.matcher(text);
            while (q.find()) {
                String quoted = q.group(1).trim();
                if (key(quoted).equals(key(c.name()))) {
                    selfRef.add(c.id());
                } else if (byName.containsKey(key(quoted))) {
                    for (long other : byName.get(key(quoted))) {
                        names.computeIfAbsent(c.id(), k -> new LinkedHashSet<>()).add(other);
                        namedBy.computeIfAbsent(other, k -> new LinkedHashSet<>()).add(c.id());
                    }
                } else if (archetypes.containsKey(key(quoted))) {
                    quotedArchetypes.computeIfAbsent(c.id(), k -> new LinkedHashSet<>()).add(archetypes.get(key(quoted)));
                }
            }
            String unquoted = QUOTED.matcher(text).replaceAll("");   // "Thunder Dragon" isn't a Thunder reference
            Matcher t = TYPE_MENTION.matcher(unquoted);
            while (t.find()) types.computeIfAbsent(c.id(), k -> new LinkedHashSet<>()).add(t.group(1));
            Matcher a = ATTRIBUTE_MENTION.matcher(unquoted);
            while (a.find()) attributes.computeIfAbsent(c.id(), k -> new LinkedHashSet<>()).add(a.group(1));
        }
        custom.forEach((archetype, members) -> members.forEach(name -> byName.getOrDefault(key(name), List.of())
                .forEach(id -> customArchetypes.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(archetype))));
    }

    /** The archetypes a card belongs to: its catalog one and its custom ones (YGO-66). */
    private Set<String> memberOf(long cardId) {
        CardInfo c = cards.get(cardId);
        Set<String> out = new LinkedHashSet<>();
        if (c != null && c.archetype() != null) out.add(c.archetype());
        out.addAll(customArchetypes.getOrDefault(cardId, Set.of()));
        return out;
    }

    /** The names of the other cards this card's text names in quotes (for suggested unlock rules, YGO-54). */
    public List<String> namedCards(long cardId) {
        return names.getOrDefault(cardId, Set.of()).stream().map(id -> cards.get(id).name()).distinct().toList();
    }

    /** The archetypes this card's text names in quotes ("Gladiator Beast"), for suggested unlock rules (YGO-54). */
    public Set<String> namedArchetypes(long cardId) {
        return quotedArchetypes.getOrDefault(cardId, Set.of());
    }

    /** Cards that become follow-ups when {@code cardId} is taken: those it names, a few that name it, and itself if it names itself. */
    public List<Long> followUps(long cardId) {
        return followUps(cardId, null);
    }

    /** {@link #followUps(long)} counting only cards released by {@code cutoff} (the format; null: all). */
    public List<Long> followUps(long cardId, java.time.LocalDate cutoff) {
        Set<Long> out = new LinkedHashSet<>(names.getOrDefault(cardId, Set.of()));
        Set<Long> reverse = new LinkedHashSet<>();
        for (long id : namedBy.getOrDefault(cardId, Set.of())) {
            java.time.LocalDate released = cards.get(id).released();
            if (cutoff == null || released == null || !released.isAfter(cutoff)) reverse.add(id);
        }
        if (reverse.size() <= MAX_REVERSE_PARTNERS) {
            out.addAll(reverse);
        } else {
            // Many cards name it: the first one released is the one it belongs with (Exodia's head, not its later supports).
            reverse.stream().min(java.util.Comparator
                            .comparing((Long id) -> cards.get(id).released(), java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                            .thenComparing(id -> id))
                    .ifPresent(out::add);
        }
        if (selfRef.contains(cardId)) out.add(cardId);
        return List.copyOf(out);
    }

    /**
     * Follow-ups still owed, oldest trigger first: a card taken brings its {@link #followUps}, and a
     * follow-up counts as delivered once it has appeared in any offer after the pick that triggered it.
     * Only the first copy of a card brings its partners (so two cards naming each other don't keep
     * bringing each other back); every copy of a self-referencing card brings another copy.
     */
    public List<Long> due(List<PastOffer> history) {
        return due(history, null);
    }

    /** {@link #due(List)} within a format: only cards released by {@code cutoff} count (null: all). */
    public List<Long> due(List<PastOffer> history, java.time.LocalDate cutoff) {
        Set<Long> out = new LinkedHashSet<>();
        Set<Long> taken = new HashSet<>();
        Set<Long> held = new HashSet<>();
        for (PastOffer pick : history) if (pick.chosen() != null) held.add(pick.chosen());
        for (PastOffer pick : history) {
            if (pick.chosen() == null) continue;
            boolean firstCopy = taken.add(pick.chosen());
            for (long partner : followUps(pick.chosen(), cutoff)) {
                if (partner != pick.chosen() && (!firstCopy || held.contains(partner))) continue;   // already yours
                boolean delivered = history.stream()
                        .anyMatch(later -> later.pickNumber() > pick.pickNumber() && later.offered().contains(partner));
                if (!delivered) out.add(partner);
            }
        }
        return List.copyOf(out);
    }

    /**
     * Cards made more likely by what's been drafted: partners too broad to guarantee, archetype
     * links, and Type / Attribute support in either direction. Never includes cards only because
     * they share a drafted monster's Type (that would make offers samey), only when one mentions it.
     */
    public Set<Long> boosted(Collection<Long> drafted) {
        return boosted(drafted, true);
    }

    /**
     * The cards made more likely by what's drafted; with {@code attributes} false, Attribute links
     * don't count (YGO-59: by mid-draft they marked about half the monsters).
     */
    public Set<Long> boosted(Collection<Long> drafted, boolean attributes) {
        Set<String> archetypes = new HashSet<>(), typesWanted = new HashSet<>(), typesHeld = new HashSet<>(),
                attrsWanted = new HashSet<>(), attrsHeld = new HashSet<>();
        Set<Long> out = new HashSet<>();
        for (long d : drafted) {
            CardInfo c = cards.get(d);
            if (c == null) continue;
            archetypes.addAll(memberOf(d));
            archetypes.addAll(quotedArchetypes.getOrDefault(d, Set.of()));
            typesWanted.addAll(types.getOrDefault(d, Set.of()));
            attrsWanted.addAll(this.attributes.getOrDefault(d, Set.of()));
            if (c.monster() && c.race() != null) typesHeld.add(c.race());
            if (c.monster() && c.attribute() != null) attrsHeld.add(c.attribute());
            out.addAll(namedBy.getOrDefault(d, Set.of()));   // broad reverse partners
        }
        for (CardInfo c : cards.values()) {
            if (memberOf(c.id()).stream().anyMatch(archetypes::contains)) out.add(c.id());
            if (quotedArchetypes.getOrDefault(c.id(), Set.of()).stream().anyMatch(archetypes::contains)) out.add(c.id());
            if (c.monster() && c.race() != null && typesWanted.contains(c.race())) out.add(c.id());
            if (attributes && c.monster() && c.attribute() != null && attrsWanted.contains(c.attribute())) out.add(c.id());
            if (types.getOrDefault(c.id(), Set.of()).stream().anyMatch(typesHeld::contains)) out.add(c.id());
            if (attributes && this.attributes.getOrDefault(c.id(), Set.of()).stream().anyMatch(attrsHeld::contains)) out.add(c.id());
        }
        return out;
    }

    /** Why {@code cardId} fits the drafted cards, most specific first (empty when it doesn't). */
    public List<Chip> chips(long cardId, Collection<Long> drafted) {
        return chips(cardId, drafted, true);
    }

    /** As {@link #chips(long, Collection)}; with {@code attributes} false, no Attribute chips (YGO-59). */
    public List<Chip> chips(long cardId, Collection<Long> drafted, boolean attributes) {
        CardInfo card = cards.get(cardId);
        if (card == null || drafted.isEmpty()) return List.of();
        List<Chip> out = new ArrayList<>();
        Set<Long> held = new LinkedHashSet<>(drafted);
        if (selfRef.contains(cardId) && held.contains(cardId)) {
            out.add(new Chip(ChipKind.COPY, "Another copy", "This card works with more copies of itself, and you have one."));
        }
        for (long d : held) {
            if (d == cardId) continue;
            CardInfo other = cards.get(d);
            if (other == null) continue;
            if (names.getOrDefault(cardId, Set.of()).contains(d) || names.getOrDefault(d, Set.of()).contains(cardId)) {
                out.add(new Chip(ChipKind.PARTNER, "Goes with " + other.name(),
                        (names.getOrDefault(cardId, Set.of()).contains(d) ? "This card names " + other.name() : other.name() + " names this card")
                                + ", which you've drafted."));
            }
        }
        Set<String> archetypes = new LinkedHashSet<>(memberOf(cardId));
        archetypes.addAll(quotedArchetypes.getOrDefault(cardId, Set.of()));
        for (String a : archetypes) {
            long n = held.stream().filter(d -> d != cardId && cards.containsKey(d)
                    && (memberOf(d).contains(a) || quotedArchetypes.getOrDefault(d, Set.of()).contains(a))).count();
            if (n > 0) out.add(new Chip(ChipKind.ARCHETYPE, a, "You have " + n + " \"" + a + "\" " + (n == 1 ? "card" : "cards") + "."));
        }
        for (String t : types.getOrDefault(cardId, Set.of())) {
            long n = held.stream().map(cards::get).filter(c -> c != null && c.monster() && t.equals(c.race())).count();
            if (n > 0) out.add(new Chip(ChipKind.TYPE, t + " support", "Supports " + t + " monsters; you have " + n + "."));
        }
        if (card.monster() && card.race() != null) {
            List<String> fans = held.stream().filter(d -> types.getOrDefault(d, Set.of()).contains(card.race()))
                    .map(d -> cards.get(d).name()).toList();
            if (!fans.isEmpty()) out.add(new Chip(ChipKind.TYPE, card.race(), "Supported by your " + String.join(", ", fans) + "."));
        }
        if (!attributes) return out;
        for (String a : this.attributes.getOrDefault(cardId, Set.of())) {
            long n = held.stream().map(cards::get).filter(c -> c != null && c.monster() && a.equals(c.attribute())).count();
            if (n > 0) out.add(new Chip(ChipKind.ATTRIBUTE, a + " support", "Supports " + a + " monsters; you have " + n + "."));
        }
        if (card.monster() && card.attribute() != null) {
            List<String> fans = held.stream().filter(d -> this.attributes.getOrDefault(d, Set.of()).contains(card.attribute()))
                    .map(d -> cards.get(d).name()).toList();
            if (!fans.isEmpty()) out.add(new Chip(ChipKind.ATTRIBUTE, card.attribute(), "Supported by your " + String.join(", ", fans) + "."));
        }
        return out;
    }

    private static String key(String s) {
        return s.trim().toLowerCase(Locale.ROOT);
    }
}
