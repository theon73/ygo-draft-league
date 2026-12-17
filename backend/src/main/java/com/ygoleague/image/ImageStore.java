package com.ygoleague.image;

import java.util.Optional;
import java.util.Set;

/** Where cached images live: local disk in dev ({@link LocalDiskImageStore}), Cloudflare R2 in production ({@link R2ImageStore}). */
public interface ImageStore {

    Optional<byte[]> get(ImageKey key);

    boolean exists(ImageKey key);

    /**
     * The passcodes stored at this size in this format: one listing, so the warmer can tell what's missing without
     * asking about each image (YGO-90).
     */
    Set<Long> stored(ImageVariant variant, ImageFormat format);

    /** Stores the image, in the key's format. Writers must make it appear atomically: readers never see a partial file. */
    void put(ImageKey key, byte[] image);
}
