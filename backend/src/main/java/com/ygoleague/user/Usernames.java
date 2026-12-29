package com.ygoleague.user;

import java.util.regex.Pattern;

/**
 * What a username may be (YGO-83, Theo 2026-12-03): 3 to 24 characters of letters, numbers, spaces, {@code _ - .}; no
 * space at either end or two in a row. Unique ignoring case (the database enforces that). Free of Spring, for tests.
 * <p>
 * YGO-295, against lookalikes: a name is stored NFKC-normalised (full-width and other compatibility forms become the
 * plain letters); Latin, Greek and Cyrillic letters can't be mixed in one (a Cyrillic "а" in "Kaiba" looked like
 * Kaiba's); and a few names that would read as the site speaking are reserved.
 */
public final class Usernames {

    public static final int MIN = 3;
    public static final int MAX = 24;

    private static final Pattern ALLOWED = Pattern.compile("[\\p{L}\\p{N} _.\\-]+");
    /** Reserved, compared ignoring case, spaces, dots, dashes and underscores. */
    private static final java.util.Set<String> RESERVED = java.util.Set.of("admin", "administrator", "moderator", "mod",
            "staff", "support", "system", "official", "ygodraftduel", "draftleague", "bot", "gauntletbot");
    private static final java.util.Set<Character.UnicodeScript> LOOKALIKES = java.util.EnumSet.of(
            Character.UnicodeScript.LATIN, Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC);

    private Usernames() {}

    /** The name as it will be stored: NFKC, trimmed. */
    public static String normalize(String name) {
        return name == null ? "" : java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKC).strip();
    }

    /** Why a name can't be used, or null when it can (uniqueness aside). */
    public static String problem(String raw) {
        String name = normalize(raw);
        if (name.length() < MIN || name.length() > MAX) return "A username is " + MIN + " to " + MAX + " characters";
        if (!ALLOWED.matcher(name).matches()) return "Use letters, numbers, spaces, _ - and . only";
        if (name.contains("  ")) return "No double spaces";
        if (!Character.isLetterOrDigit(name.codePointAt(0))) return "Start with a letter or number";
        if (mixesLookalikes(name)) return "Use one alphabet: Latin, Greek and Cyrillic letters can't be mixed";
        if (reserved(name)) return "That name is reserved";
        return null;
    }

    /** Whether the name has letters from more than one of Latin, Greek and Cyrillic. */
    static boolean mixesLookalikes(String name) {
        return name.codePoints().filter(Character::isLetter).mapToObj(Character.UnicodeScript::of)
                .filter(LOOKALIKES::contains).distinct().count() > 1;
    }

    static boolean reserved(String name) {
        return RESERVED.contains(name.toLowerCase(java.util.Locale.ROOT).replaceAll("[ ._\\-]", ""));
    }

    /**
     * A first suggestion from a sign-in name: the allowed characters only, cut to size, or "Player" when nothing's left.
     * The caller makes it unique.
     */
    public static String suggest(String fromSignIn) {
        String s = normalize(fromSignIn).replaceAll("[^\\p{L}\\p{N} _.\\-]", "").replaceAll(" {2,}", " ").strip();
        while (!s.isEmpty() && !Character.isLetterOrDigit(s.codePointAt(0))) s = s.substring(1).strip();
        if (s.length() > MAX - 3) s = s.substring(0, MAX - 3).strip();
        return s.length() < MIN || mixesLookalikes(s) || reserved(s) ? "Player" : s;
    }
}
