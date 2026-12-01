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

    /**
     * An unlock rule for {@code card}: met by any of {@code cards} held (Main or Extra Deck), any of
     * {@code bundles} taken (starter or mid-draft), or at least {@code atLeast} Main Deck monsters whose
     * name contains {@code archetype}, copies counting. {@code tier} is the tier it unlocks to; null
     * keeps the card's own rating (only useful for a locked or only-in-bundles card).
     */
    public record Rule(String card, Integer tier, List<String> cards, List<String> bundles, String archetype, Integer atLeast) {
        public Rule {
            card = card == null ? "" : card.strip();
            cards = clean(cards);
            bundles = clean(bundles);
            archetype = archetype == null || archetype.isBlank() ? null : archetype.strip();
            atLeast = archetype == null ? null : atLeast == null ? DEFAULT_AT_LEAST : atLeast;
        }

        public boolean hasCondition() {
            return condition().hasAny();
        }

        /** Its conditions, as a bundle's lock has them. */
        public Condition condition() {
            return new Condition(cards, bundles, archetype, atLeast);
        }

        /** What's wrong with its shape (names aren't checked here). */
        public List<String> problems() {
            List<String> out = new ArrayList<>();
            if (card.isBlank()) out.add("It needs a card");
            if (!hasCondition()) out.add("It needs a condition: a card, a bundle or an archetype");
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
    public record Condition(List<String> cards, List<String> bundles, String archetype, Integer atLeast) {
        public Condition {
            cards = clean(cards);
            bundles = clean(bundles);
            archetype = archetype == null || archetype.isBlank() ? null : archetype.strip();
            atLeast = archetype == null ? null : atLeast == null ? DEFAULT_AT_LEAST : atLeast;
        }

        public boolean hasAny() {
            return !cards.isEmpty() || !bundles.isEmpty() || archetype != null;
        }

        /** Shape problems (names aren't checked here). */
        public List<String> problems() {
            List<String> out = new ArrayList<>();
            if (atLeast != null && (atLeast < 1 || atLeast > MAX_AT_LEAST)) out.add("An archetype needs 1 to " + MAX_AT_LEAST + " monsters");
            return out;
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

        /** Adds a card: {@code mainMonster} for a Main Deck monster (they count towards archetypes). */
        public Held add(String name, boolean mainMonster) {
            cards.merge(name, 1, Integer::sum);
            if (mainMonster) monsters.add(name);
            return this;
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
            return h;
        }

        public boolean has(String card) {
            return cards.containsKey(card);
        }

        public boolean took(String bundle) {
            return bundles.contains(bundle);
        }

        /** Main Deck monsters whose name contains {@code archetype} (ignoring case), copies counting. */
        public int archetype(String archetype) {
            String needle = archetype.toLowerCase(Locale.ROOT);
            return (int) monsters.stream().filter(n -> n.toLowerCase(Locale.ROOT).contains(needle)).count();
        }
    }

    /**
     * Why the rule is met by what the deck holds, as players read it ("Dark Magician", "the Exodia
     * Necross bundle", "2 Gladiator Beast monsters"), or null when it isn't. The first option met wins.
     */
    public static String reason(Rule rule, Held held) {
        return reason(rule.condition(), held);
    }

    /** {@link #reason(Rule, Held)} for conditions on their own (a bundle's lock). */
    public static String reason(Condition c, Held held) {
        for (String card : c.cards()) if (held.has(card)) return card;
        for (String b : c.bundles()) if (held.took(b)) return "the " + b + " bundle";
        if (c.archetype() != null) {
            int n = held.archetype(c.archetype());
            if (n >= c.atLeast()) return c.atLeast() + " " + c.archetype() + " monsters";
        }
        return null;
    }
}
