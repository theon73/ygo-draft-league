package com.ygoleague.duel.bot;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How bold a generic bot plays (YGO-186, docs/bot-personality.md): a few settings the card rules read in place of the
 * fixed numbers they used before. 1.0 is the bot as it was, and {@link #BALANCED} plays exactly as before. A deck's game
 * plan still wins over these; they tune only the general rules.
 *
 * @param aggression       0 to 2. Lowers the ATK it takes to attack a face-down monster (1500 at 1.0), keeps monsters
 *                         in Attack Position against stronger threats, and fears Set Spells/Traps less (rule 26's
 *                         penalty per Set card, and their worth as removal targets before an attack)
 * @param lpRisk           0 to 2. How close to the opponent's lethal range a Life Point payment may leave the bot
 *                         (rule 13: at 1.0 just out of it, at 2 anything above 0 LP), and how much an LP cost weighs
 *                         against a removal's gain
 * @param removalPatience  0 to 2. The gain a removal must make before it's used: above 0 at 1.0, above 1000 (a card)
 *                         at 2; below 1 it is used even at a loss of up to a card. Desperation and opening lethal still
 *                         use it at once
 * @param bluffs           whether cards with no good use are Set as bluffs as the turn ends (YGO-182)
 */
public record Personality(String id, double aggression, double lpRisk, double removalPatience, boolean bluffs) {

    public Personality {
        aggression = clamp(aggression);
        lpRisk = clamp(lpRisk);
        removalPatience = clamp(removalPatience);
    }

    /** Today's bot: every setting as it was before YGO-186. */
    public static final Personality BALANCED = new Personality("balanced", 1, 1, 1, true);

    /** The presets, by id (first: the default). */
    public static final Map<String, Personality> PRESETS;

    static {
        Map<String, Personality> m = new LinkedHashMap<>();
        for (Personality p : new Personality[]{
                BALANCED,
                new Personality("aggressive", 1.5, 1.5, 0.5, true),
                new Personality("cautious", 0.5, 0.5, 1.5, true),
                new Personality("control", 1, 0.75, 1.75, true),
                new Personality("reckless", 2, 2, 0, false)}) m.put(p.id(), p);
        PRESETS = java.util.Collections.unmodifiableMap(m);
    }

    /**
     * The preset by its id; null or an unknown id (one since removed) is {@link #BALANCED}, so old duels still replay.
     * For experiments, {@code custom:<aggression>,<lpRisk>,<removalPatience>,<bluffs>} gives any mix (the bench's
     * one-setting-at-a-time runs); a malformed one is balanced too.
     */
    public static Personality of(String id) {
        if (id != null && id.startsWith(CUSTOM)) {
            String[] f = id.substring(CUSTOM.length()).split(",");
            try {
                if (f.length == 4) return new Personality(id, Double.parseDouble(f[0]), Double.parseDouble(f[1]),
                        Double.parseDouble(f[2]), Boolean.parseBoolean(f[3]));
            } catch (NumberFormatException e) {
                return BALANCED;
            }
        }
        return id == null ? BALANCED : PRESETS.getOrDefault(id, BALANCED);
    }

    static final String CUSTOM = "custom:";

    // ---- what each setting means, in the rules' own numbers

    /** The ATK it takes to attack a face-down monster the bot knows nothing about (1500 at aggression 1). */
    int faceDownAttack() {
        return (int) Math.round(1500 * (2 - aggression));
    }

    /** What a Set Spell/Trap adds to its worth as a removal target when the bot is about to attack (500 at 1). */
    int setCardBeforeAttack() {
        return (int) Math.round(500 * (2 - aggression));
    }

    /** What each Set Spell/Trap of the opponent's takes off an attack's value in rule 26 (0.25 at 1). */
    double setCardRisk() {
        return 0.25 * (2 - aggression);
    }

    /** A monster goes to Defense Position against a threat stronger than this share of it (all of it at 1). */
    double defenseAgainst() {
        return 2 - aggression;
    }

    /** The share of the opponent's next-turn damage the bot keeps above after paying LP (1 at lpRisk 1, 0 at 2). */
    double lethalMargin() {
        return 2 - lpRisk;
    }

    /** How much one LP of a removal's cost weighs (1 at lpRisk 1). */
    double lpWeight() {
        return 2 - lpRisk;
    }

    /** The gain a removal must beat (0 at patience 1, a card at 2, minus a card at 0). */
    int removalBar() {
        return (int) Math.round((removalPatience - 1) * Values.CARD);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(2, v));
    }
}
