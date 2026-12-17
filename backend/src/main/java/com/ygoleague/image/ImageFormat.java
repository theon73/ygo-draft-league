package com.ygoleague.image;

import java.util.Arrays;
import java.util.Optional;

/**
 * The file formats an image is stored and served in (YGO-215). JPEG is the master copy: what YGOPRODeck sends (or our
 * resize of it), kept as it is. WebP is what pages load: made from the JPEG ({@link WebpEncoder}), a third to two
 * fifths smaller at the same look. Both live side by side under the same {@link ImageKey#path()}, by extension.
 */
public enum ImageFormat {
    JPEG("jpg", "image/jpeg"),
    WEBP("webp", "image/webp");

    private final String extension;
    private final String contentType;

    ImageFormat(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    /** The file extension, without the dot: {@code jpg}, {@code webp}. */
    public String extension() { return extension; }

    public String contentType() { return contentType; }

    public static Optional<ImageFormat> fromExtension(String extension) {
        return Arrays.stream(values()).filter(f -> f.extension.equals(extension)).findFirst();
    }
}
