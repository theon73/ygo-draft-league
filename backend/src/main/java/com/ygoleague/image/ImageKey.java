package com.ygoleague.image;

import java.util.Optional;

/**
 * One cached image: a card artwork (its passcode) at one size. {@link #path()} is the same in
 * every place an image lives (local disk, R2 key, URL), so switching where images are served
 * from is configuration only. Images are immutable once stored.
 */
public record ImageKey(ImageVariant variant, long passcode) {

    public ImageKey {
        if (passcode <= 0) throw new IllegalArgumentException("passcode must be positive");
    }

    /** e.g. {@code small/46986414.jpg} */
    public String path() {
        return variant.path() + "/" + passcode + ".jpg";
    }

    /** The passcode in a stored file name ({@code 46986414.jpg}), or empty for anything else (temp files, strays). */
    static Optional<Long> passcodeOf(String fileName) {
        if (!fileName.endsWith(".jpg")) return Optional.empty();
        String digits = fileName.substring(0, fileName.length() - 4);
        if (digits.isEmpty() || digits.length() > 18 || !digits.chars().allMatch(Character::isDigit)) return Optional.empty();
        long passcode = Long.parseLong(digits);
        return passcode > 0 ? Optional.of(passcode) : Optional.empty();
    }
}
