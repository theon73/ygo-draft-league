package com.ygoleague.image;

import java.util.Optional;

/**
 * One cached image: a card artwork (its passcode) at one size, in one format. {@link #path()} is the same in every
 * place an image lives (local disk, R2 key, URL), so switching where images are served from is configuration only.
 * Images are immutable once stored.
 */
public record ImageKey(ImageVariant variant, long passcode, ImageFormat format) {

    public ImageKey {
        if (passcode <= 0) throw new IllegalArgumentException("passcode must be positive");
        if (format == null) throw new IllegalArgumentException("format is required");
    }

    /** The JPEG: the master copy, as YGOPRODeck sends it (or our resize of it). */
    public ImageKey(ImageVariant variant, long passcode) {
        this(variant, passcode, ImageFormat.JPEG);
    }

    /** The same image in another format. */
    public ImageKey as(ImageFormat other) {
        return new ImageKey(variant, passcode, other);
    }

    /** e.g. {@code small/46986414.jpg}, {@code small/46986414.webp} */
    public String path() {
        return variant.path() + "/" + passcode + "." + format.extension();
    }

    /**
     * The passcode in a stored file name in this format ({@code 46986414.webp}), or empty for anything else (the other
     * format, temp files, strays).
     */
    static Optional<Long> passcodeOf(String fileName, ImageFormat format) {
        String suffix = "." + format.extension();
        if (!fileName.endsWith(suffix)) return Optional.empty();
        String digits = fileName.substring(0, fileName.length() - suffix.length());
        if (digits.isEmpty() || digits.length() > 18 || !digits.chars().allMatch(Character::isDigit)) return Optional.empty();
        long passcode = Long.parseLong(digits);
        return passcode > 0 ? Optional.of(passcode) : Optional.empty();
    }
}
