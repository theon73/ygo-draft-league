package com.ygoleague.gauntlet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Conditional ratings and locked cards (YGO-54), the pure part: no Spring, no database.
 *
 * <p>A card has a <b>starting state</b> ({@link Start}) and at most one <b>unlock rule</b>: once the
 * deck being drafted holds any of some cards, has taken any of some bundles, or holds at least N
 * monsters of an archetype, the card moves to a better state for that player. Conditions only ever
 * become true as a deck grows, so a card never re-locks, and the state is worked out again from the
 * picks each time; nothing is stored.
 */
public final class Unlocks {

    private Unlocks() {}

    /** How many archetype monsters a rule needs when it doesn't say (Theo, 2026-11-30). */
    public static final int DEFAULT_AT_LEAST = 2;
    public static final int MAX_AT_LEAST = 10;
    /** How many monsters of a kind a rule needs when it doesn't say (YGO-62): one Gemini makes Gemini support live. */
    public static final int DEFAULT_MONSTERS_AT_LEAST = 1;

    /**
     * An unlock rule for {@code card}: met by any of {@code cards} held (Main or Extra Deck), any of
     * {@code bundles} taken (starter or mid-draft), or at least {@code atLeast} Main Deck monsters whose
     * name contains {@code archetype}, copies counting. {@code tier} is the tier it unlocks to; null
     * keeps the card's own rating (only useful for a locked or only-in-bundles card).
     */
    public record Rule(String card, Integer tier, List<String> cards, List<String> bundles, String archetype, Integer atLeast,
                       String monsters, Integer monstersAtLeast, Boolean differentNames, Boolean guaranteed) {
        /**
         * {@code differentNames} (YGO-63): the archetype's monsters must have different names (Rainbow Dragon's 7
         * Crystal Beasts). {@code guaranteed} (YGO-63): once met, the card comes in the next offer of its kind
         * whatever its tier group, until it has been offered once. Both false when missing.
         */
        public Rule {
            card = card == null ? "" : card.strip();
            cards = clean(cards);
            bundles = clean(bundles);
            archetype = archetype == null || archetype.isBlank() ? null : archetype.strip();
            atLeast = archetype == null ? null : atLeast == null ? DEFAULT_AT_LEAST : atLeast;
            monsters = monsters == null || monsters.isBlank() ? null : monsters.strip();
            monstersAtLeast = monsters == null ? null : monstersAtLeast == null ? DEFAULT_MONSTERS_AT_LEAST : monstersAtLeast;
            differentNames = archetype != null && Boolean.TRUE.equals(differentNames);
            guaranteed = Boolean.TRUE.equals(guaranteed);
        }

        /** A rule without a {@code monsters} condition (YGO-54's shape). */
        public Rule(String card, Integer tier, List<String> cards, List<String> bundles, String archetype, Integer atLeast) {
            this(card, tier, cards, bundles, archetype, atLeast, null, null, null, null);
        }

        /** A rule with a {@code monsters} condition but neither YGO-63 option (YGO-62's shape). */
        public Rule(String card, Integer tier, List<String> cards, List<String> bundles, String archetype, Integer atLeast,
                    String monsters, Integer monstersAtLeast) {
            this(card, tier, cards, bundles, archetype, atLeast, monsters, monstersAtLeast, null, null);
        }

        public boolean hasCondition() {
            return condition().hasAny();
        }

        /** Its conditions, as a bundle's lock has them. */
        public Condition condition() {
            return new Condition(cards, bundles, archetype, atLeast, monsters, monstersAtLeast, differentNames);
        }

        /** What's wrong with its shape (names aren't checked here). */
        public List<String> problems() {
            List<String> out = new ArrayList<>();
            if (card.isBlank()) out.add("It needs a card");
            if (!hasCondition()) out.add("It needs a condition: a card, a bundle, an archetype or a kind of monster");
            if (tier != null && (tier < CardRatings.MIN_TIER || tier > CardRatings.MAX_TIER)) {
                out.add("A tier is " + CardRatings.MIN_TIER + " to " + CardRatings.MAX_TIER);
            }
            out.addAll(condition().problems());
            if (cards.contains(card)) out.add("It can't be unlocked by itself");
            return out;
        }
    }

    /**
     * Conditions, any one of which is enough (YGO-54): any of {@code cards} held, any of {@code bundles}
     * taken, or at least {@code atLeast} Main Deck monsters whose name contains {@code archetype}. A
     * card's rule has them; so does a bundle that's locked until the deck holds something
     * ({@link GauntletBundles.Family#lockedUntil()}).
     */
    public record Condition(List<String> cards, List<String> bundles, String archetype, Integer atLeast, String monsters, Integer monstersAtLeast,
                            Boolean differentNames) {
        public Condition {
            cards = clean(cards);
            bundles = clean(bundles);
            archetype = archetype == null || archetype.isBlank() ? null : archetype.strip();
            atLeast = archetype == null ? null : atLeast == null ? DEFAULT_AT_LEAST : atLeast;
            monsters = monsters == null || monsters.isBlank() ? null : monsters.strip();
            monstersAtLeast = monsters == null ? null : monstersAtLeast == null ? DEFAULT_MONSTERS_AT_LEAST : monstersAtLeast;
            differentNames = archetype != null && Boolean.TRUE.equals(differentNames);
        }

        /** Conditions without a {@code monsters} one (YGO-54's shape). */
        public Condition(List<String> cards, List<String> bundles, String archetype, Integer atLeast) {
            this(cards, bundles, archetype, atLeast, null, null, null);
        }

        /** Conditions with a {@code monsters} one, archetype monsters counting copies (YGO-62's shape). */
        public Condition(List<String> cards, List<String> bundles, String archetype, Integer atLeast, String monsters, Integer monstersAtLeast) {
            this(cards, bundles, archetype, atLeast, monsters, monstersAtLeast, null);
        }

        public boolean hasAny() {
            return !cards.isEmpty() || !bundles.isEmpty() || archetype != null || monsters != null;
        }

        /** Shape problems (names aren't checked here). */
        public List<String> problems() {
            List<String> out = new ArrayList<>();
            if (atLeast != null && (atLeast < 1 || atLeast > MAX_AT_LEAST)) out.add("An archetype needs 1 to " + MAX_AT_LEAST + " monsters");
            if (monstersAtLeast != null && (monstersAtLeast < 1 || monstersAtLeast > MAX_AT_LEAST)) {
                out.add("A kind of monster needs 1 to " + MAX_AT_LEAST + " of them");
            }
            if (monsters != null && MonsterKinds.of(monsters) == null) {
                out.add("\"" + monsters + "\" isn't a monster Type, a kind of monster (" + String.join(", ", MonsterKinds.KINDS) + ") or LV");
            }
            return out;
        }
    }

    /**
     * What a {@code monsters} condition counts (YGO-62): a monster <b>Type</b> ("Dinosaur", "Rock"), a <b>kind</b>
     * of monster card ("Gemini", "Spirit", "Union", "Fusion", ...) or <b>"LV"</b> (monsters with a level in their
     * name, "Armed Dragon LV5"; matched as a word and a number, so Silver Fang doesn't count).
     */
    public static final class MonsterKinds {
        private MonsterKinds() {}

        public static final List<String> TYPES = List.of("Aqua", "Beast", "Beast-Warrior", "Dinosaur", "Divine-Beast", "Dragon", "Fairy",
                "Fiend", "Fish", "Insect", "Machine", "Plant", "Psychic", "Pyro", "Reptile", "Rock", "Sea Serpent", "Spellcaster",
                "Thunder", "Warrior", "Winged Beast", "Zombie");
        public static final List<String> KINDS = List.of("Gemini", "Spirit", "Union", "Toon", "Flip", "Tuner", "Ritual", "Fusion");
        public static final String LV = "LV";
        private static final java.util.regex.Pattern LV_NAME = java.util.regex.Pattern.compile("\\bLV\\d+\\b");

        /** The canonical spelling of {@code value} (case ignored), or null when it isn't one. */
        public static String of(String value) {
            if (value == null) return null;
            if (value.strip().equalsIgnoreCase(LV)) return LV;
            for (String k : KINDS) if (k.equalsIgnoreCase(value.strip())) return k;
            for (String t : TYPES) if (t.equalsIgnoreCase(value.strip())) return t;
            return null;
        }

        static boolean lv(String name) {
            return LV_NAME.matcher(name).find();
        }
    }

    private static List<String> clean(List<String> names) {
            if (names == null) return List.of();
            return List.copyOf(new LinkedHashSet<>(names.stream().filter(n -> n != null && !n.isBlank()).map(String::strip).toList()));
    }

    /**
     * A card's state before any rule: {@code LOCKED} (not offered on its own), {@code BUNDLES_ONLY}
     * (offered only inside its bundles), or {@code TIER} (offered normally at its rating).
     * Undraftable cards have no state here: a rule never changes them.
     */
    public enum Start { LOCKED, BUNDLES_ONLY, TIER }

    /**
     * What a met rule does: the card's tier for this player, and whether it changes anything at all.
     * A locked or only-in-bundles card is let in (at the rule's tier, else its own); a card already
     * offered only moves up (no downgrades).
     *
     * @param rating the card's own tier; null when unrated
     * @return the card as unlocked, or null when the rule changes nothing
     */
    public static Effect effect(Start start, Integer rating, Integer ruleTier) {
        if (start != Start.TIER) return new Effect(ruleTier != null ? ruleTier : rating);
        if (ruleTier != null && (rating == null || ruleTier > rating)) return new Effect(ruleTier);
        return null;
    }

    /** A card once its rule is met: its tier for this player (null: unrated). */
    public record Effect(Integer tier) {}

    /** What a deck holds, for checking conditions: every card by name with copies, the Main Deck monsters, and bundles taken. */
    public static final class Held {
        private final Map<String, Integer> cards = new HashMap<>();
        private final List<String> monsters = new ArrayList<>();
        private final Set<String> bundles = new LinkedHashSet<>();
        /** Every monster held, Main and Extra Deck, with its Type and kinds (YGO-62). */
        private final List<Monster> allMonsters = new ArrayList<>();
        /** Custom archetypes (YGO-66), by lower-case name: the names of their cards, lower case. */
        private final Map<String, Set<String>> customArchetypes = new HashMap<>();

        /**
         * Custom archetypes for {@link #archetype} (YGO-66): each one's name with its cards' names. An archetype condition
         * naming one counts the held monsters on its list instead of monsters whose name contains it.
         */
        public Held archetypes(Map<String, Set<String>> custom) {
            custom.forEach((name, cards) -> customArchetypes.put(name.strip().toLowerCase(Locale.ROOT),
                    cards.stream().map(c -> c.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet())));
            return this;
        }

        private record Monster(String name, boolean main, String type, Set<String> kinds) {}

        /** Adds a card: {@code mainMonster} for a Main Deck monster (they count towards archetypes). */
        public Held add(String name, boolean mainMonster) {
            return add(name, mainMonster, false, null, Set.of());
        }

        /**
         * Adds a card with what {@code monsters} conditions count (YGO-62): {@code extraMonster} for an Extra Deck
         * monster, its Type ({@code race}, "Dinosaur") and its kinds ("Gemini", "Fusion", from the catalog's tags).
         */
        public Held add(String name, boolean mainMonster, boolean extraMonster, String race, Set<String> kinds) {
            cards.merge(name, 1, Integer::sum);
            if (mainMonster) monsters.add(name);
            if (mainMonster || extraMonster) allMonsters.add(new Monster(name, mainMonster, race, kinds == null ? Set.of() : Set.copyOf(kinds)));
            return this;
        }

        /**
         * Monsters of a kind, copies counting (YGO-62): Main Deck monsters of a Type or with "LV" in their name, and
         * monsters of a card kind in either deck (so "Fusion" counts the Extra Deck's fusions). 0 for an unknown kind.
         */
        public int monsters(String kind) {
            String k = MonsterKinds.of(kind);
            if (k == null) return 0;
            if (k.equals(MonsterKinds.LV)) return (int) allMonsters.stream().filter(m -> m.main() && MonsterKinds.lv(m.name())).count();
            if (MonsterKinds.KINDS.contains(k)) return (int) allMonsters.stream().filter(m -> m.kinds().stream().anyMatch(k::equalsIgnoreCase)).count();
            return (int) allMonsters.stream().filter(m -> m.main() && k.equalsIgnoreCase(m.type())).count();
        }

        public Held bundle(String name) {
            if (name != null) bundles.add(name);
            return this;
        }

        public Held copy() {
            Held h = new Held();
            h.cards.putAll(cards);
            h.monsters.addAll(monsters);
            h.bundles.addAll(bundles);
            h.allMonsters.addAll(allMonsters);
            h.customArchetypes.putAll(customArchetypes);
            return h;
        }

        public boolean has(String card) {
            return cards.containsKey(card);
        }

        public boolean took(String bundle) {
            return bundles.contains(bundle);
        }

        /**
         * Main Deck monsters of {@code archetype}, copies counting: those on its list for a custom archetype (YGO-66),
         * otherwise those whose name contains it (ignoring case).
         */
        public int archetype(String archetype) {
            return (int) monsters.stream().filter(of(archetype)).count();
        }

        /** {@link #archetype} with each name counted once (YGO-63): "7 Crystal Beasts with different names". */
        public int archetypeNames(String archetype) {
            return (int) monsters.stream().filter(of(archetype)).distinct().count();
        }

        private java.util.function.Predicate<String> of(String archetype) {
            String needle = archetype.strip().toLowerCase(Locale.ROOT);
            Set<String> list = customArchetypes.get(needle);
            return list != null ? n -> list.contains(n.toLowerCase(Locale.ROOT)) : n -> n.toLowerCase(Locale.ROOT).contains(needle);
        }
    }

    /**
     * Why the rule is met by what the deck holds, as players read it ("Dark Magician", "the Exodia
     * Necross bundle", "2 Gladiator Beast monsters"), or null when it isn't. The first option met wins.
     */
    public static String reason(Rule rule, Held held) {
        return reason(rule.condition(), held);
    }

    /**
     * The first pick a guaranteed rule (YGO-63) is owed from: the smallest pick number up to {@code nextPick} whose
     * offer was made with the rule already met, given {@code heldBefore(p)} (what was held before pick p), or null
     * when it isn't met yet. The card is owed until it has appeared in an offer from that pick on.
     */
    public static Integer metFrom(Rule rule, java.util.function.IntFunction<Held> heldBefore, int nextPick) {
        for (int p = 1; p <= nextPick; p++) if (reason(rule, heldBefore.apply(p)) != null) return p;
        return null;
    }

    /** {@link #reason(Rule, Held)} for conditions on their own (a bundle's lock). */
    public static String reason(Condition c, Held held) {
        for (String card : c.cards()) if (held.has(card)) return card;
        for (String b : c.bundles()) if (held.took(b)) return "the " + b + " bundle";
        if (c.archetype() != null) {
            int n = c.differentNames() ? held.archetypeNames(c.archetype()) : held.archetype(c.archetype());
            if (n >= c.atLeast()) return c.atLeast() + (c.differentNames() ? " different " : " ") + c.archetype() + " monsters";
        }
        if (c.monsters() != null && held.monsters(c.monsters()) >= c.monstersAtLeast()) return monstersText(c.monsters(), c.monstersAtLeast());
        return null;
    }

    /** "a Gemini monster", "2 Dinosaur monsters", "2 LV monsters". */
    public static String monstersText(String kind, int n) {
        String k = MonsterKinds.of(kind) == null ? kind : MonsterKinds.of(kind);
        boolean an = k.matches("(?i)[aeio].*") || k.equals(MonsterKinds.LV);   // "an Insect", "an LV", but "a Union"
        return n == 1 ? "a" + (an ? "n " : " ") + k + " monster" : n + " " + k + " monsters";
    }
}
