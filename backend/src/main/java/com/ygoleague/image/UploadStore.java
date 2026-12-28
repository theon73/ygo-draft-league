package com.ygoleague.image;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Players' own pictures (YGO-279: card sleeves and duel mats), stored already cut to shape as WebP, by a random key:
 * local disk in dev ({@link LocalDiskUploadStore}), the card images' R2 bucket in production ({@link R2UploadStore}),
 * under {@code cosmetics/}. Unlike card images they can be deleted (by their owner, or a site admin on a report).
 */
public interface UploadStore {

    /** A key is what {@code Cosmetics} makes: 22 URL-safe characters (128 random bits). Nothing else is ever stored or read. */
    Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{22}");

    Optional<byte[]> get(String key);

    void put(String key, byte[] webp);

    void delete(String key);

    static String checked(String key) {
        if (key == null || !KEY.matcher(key).matches()) throw new IllegalArgumentException("Bad upload key");
        return key;
    }
}
