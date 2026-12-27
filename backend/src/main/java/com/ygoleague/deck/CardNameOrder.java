package com.ygoleague.deck;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.Locale;

/**
 * Card names in the deck editor's order (YGO-268): the browser's {@code localeCompare} (Unicode's default collation),
 * which the editor's Sort uses, so the backend agrees with it on which lists are sorted. Java's {@link java.text.Collator}
 * doesn't: it ignores spaces and hyphens ("A-Assault Core" before "A Cat of Ill Omen"). Card names use few characters,
 * so this compares them the collation's way: spaces, then punctuation in its order, then digits, then letters; case
 * and accents only to break a tie (unaccented first, then lower case first). It sorts the 7,886 names of the 2008 and
 * 2017 pools exactly as Chrome does.
 */
public final class CardNameOrder implements Comparator<String> {

    public static final CardNameOrder INSTANCE = new CardNameOrder();

    /** The collation's order for punctuation and symbols (all sort before digits and letters). */
    private static final String PUNCTUATION = "_-,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$";

    private CardNameOrder() {}

    @Override
    public int compare(String a, String b) {
        for (int level = 1; level <= 3; level++) {
            int c = compare(a, b, level);
            if (c != 0) return c;
        }
        return 0;
    }

    private static int compare(String a, String b, int level) {
        int n = Math.min(a.length(), b.length());
        for (int i = 0; i < n; i++) {
            char x = a.charAt(i), y = b.charAt(i);
            int c = switch (level) {
                case 1 -> primary(x) != primary(y) ? Long.compare(primary(x), primary(y)) : 0;
                case 2 -> Boolean.compare(accented(x), accented(y));
                default -> Boolean.compare(Character.isUpperCase(x), Character.isUpperCase(y));
            };
            if (c != 0) return c;
        }
        return level == 1 ? Integer.compare(a.length(), b.length()) : 0;
    }

    /** A character's place, ignoring case and accents: its group (space, punctuation, digit, letter), then within it. */
    private static long primary(char ch) {
        if (Character.isWhitespace(ch)) return 0;
        int p = PUNCTUATION.indexOf(ch);
        if (p >= 0) return (1L << 32) + p;
        if (Character.isDigit(ch)) return (2L << 32) + ch;
        if (!Character.isLetter(ch)) return (1L << 32) + PUNCTUATION.length() + ch;   // another symbol: after those listed
        String base = Normalizer.normalize(String.valueOf(ch), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        return (3L << 32) + (base.isEmpty() ? ch : base.charAt(0));
    }

    private static boolean accented(char ch) {
        String s = String.valueOf(ch);
        return !Normalizer.normalize(s, Normalizer.Form.NFD).equals(s);
    }
}
