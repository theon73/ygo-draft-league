package com.ygoleague.cosmetic;

/**
 * A card sleeve or a duel mat (YGO-279), with the size its pictures are stored at. Both are drawn smaller than that on
 * the duel board (a card back at most ~57 CSS px wide, a player's half of the field at most ~620 × 175), so a stored
 * picture stays sharp on a high-density screen.
 *
 * <p>A sleeve has a card's shape (59:86). A mat covers one player's half of the field: two rows of seven zones, about
 * 3.56 times as wide as tall.
 */
public enum CosmeticKind {
    SLEEVE(240, 350),
    MAT(1600, 450);

    /** Uploads a player may keep of each kind (Theo, 2026-12-27); deleting one frees its slot. */
    public static final int UPLOADS_EACH = 6;

    public final int width;
    public final int height;

    CosmeticKind(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /** The column of {@code app_user} that holds the player's chosen look of this kind. */
    String column() {
        return this == SLEEVE ? "sleeve" : "mat";
    }
}
