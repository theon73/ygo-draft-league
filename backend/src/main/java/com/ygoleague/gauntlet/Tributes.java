package com.ygoleague.gauntlet;

import java.util.regex.Pattern;

/**
 * How many monsters a card costs to summon by Tributing (YGO-69), for the deck list's tribute
 * marks: decks easily fill up with high-Level monsters. Pure logic, no Spring.
 *
 * <ul>
 *   <li>Level 5 or 6: 1; Level 7 or higher: 2, Level 9 and 10 included (Yubel takes 2).</li>
 *   <li>3 only when the card <i>must</i> be summoned by Tributing 3 (the Wicked gods, Raviel, Destiny
 *       HERO - Plasma, King of Destruction - Xexex).</li>
 *   <li>None for Ritual and Extra Deck Monsters and cards that "Cannot be Normal Summoned/Set" (Gate Guardian, Great
 *       Moth): you never Tribute Summon them.</li>
 * </ul>
 * Optional shortcuts (Mist Archfiend without Tributing, Gilford's optional 3) keep the base count:
 * the mark says how heavy the card is, not the cheapest way to play it.
 */
public final class Tributes {

    private static final Pattern THREE = Pattern.compile(
            "(?i)\\b(?:must|except)\\b[^.]*\\bTributing (?:3|three)\\b|\\brequires (?:3|three) Tributes\\b");
    private static final Pattern EXTRA = Pattern.compile("Fusion|Synchro|XYZ|Link");
    private static final Pattern NOMI = Pattern.compile("(?i)cannot be Normal Summoned(?: or Set|/Set)");

    private Tributes() {}

    /** The Tributes the card needs, or null when it's not a Tribute Summon (low Level, no Level, Ritual, Special Summon only). */
    public static Integer of(String cardType, Integer level, String text) {
        if (level == null || level < 5 || cardType == null || !cardType.contains("Monster")
                || cardType.contains("Ritual") || EXTRA.matcher(cardType).find()) return null;
        String t = text == null ? "" : text;
        if (THREE.matcher(t).find()) return 3;
        if (NOMI.matcher(t).find()) return null;
        return level >= 7 ? 2 : 1;
    }
}
