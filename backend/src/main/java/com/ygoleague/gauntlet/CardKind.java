package com.ygoleague.gauntlet;

import java.util.Locale;

/** The three kinds of Main Deck card a balanced Gauntlet offer is drawn from. */
public enum CardKind {
    MONSTER, SPELL, TRAP;

    /**
     * The kind of a Main Deck card from its catalog frame type ({@code effect}, {@code spell},
     * {@code trap}, ...), or null for cards a Gauntlet never offers (Extra Deck, tokens, skills).
     */
    public static CardKind ofFrame(String frameType) {
        if (frameType == null) return null;
        return switch (frameType.toLowerCase(Locale.ROOT)) {
            case "spell" -> SPELL;
            case "trap" -> TRAP;
            case "normal", "effect", "ritual", "normal_pendulum", "effect_pendulum", "ritual_pendulum" -> MONSTER;
            default -> null;
        };
    }
}
