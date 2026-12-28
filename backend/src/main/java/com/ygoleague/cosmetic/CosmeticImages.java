package com.ygoleague.cosmetic;

import com.ygoleague.image.WebpEncoder;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * An uploaded picture made into a stored sleeve or mat (YGO-279): decoded, cut to the kind's shape (filling it, the
 * middle kept: the browser has already framed it, so this only evens out rounding), scaled to the stored size and
 * re-encoded as WebP. Re-encoding means only pixels are kept: no metadata (a photo's location), nothing malformed.
 * Spring-free, so it's unit-tested directly.
 */
public final class CosmeticImages {

    /** Larger than any camera's photo; refused before decoding, so a crafted file can't make the server decode a giant. */
    static final long MAX_PIXELS = 50_000_000L;
    static final float QUALITY = 0.85f;
    /** What shows through a transparent part of the picture: the board's own dark. */
    private static final Color UNDER = new Color(0x14, 0x12, 0x2a);

    private CosmeticImages() {}

    /** @throws IllegalArgumentException with a message for the player when the file isn't a picture we can use */
    public static byte[] toWebp(byte[] upload, CosmeticKind kind) {
        BufferedImage src = decode(upload);
        BufferedImage out = new BufferedImage(kind.width, kind.height, BufferedImage.TYPE_INT_RGB);
        // Fill the shape: scale so both sides cover it, keep the middle.
        double scale = Math.max((double) kind.width / src.getWidth(), (double) kind.height / src.getHeight());
        int w = (int) Math.ceil(src.getWidth() * scale), h = (int) Math.ceil(src.getHeight() * scale);
        BufferedImage scaled = downscale(src, w, h);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(UNDER);
            g.fillRect(0, 0, kind.width, kind.height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(scaled, (kind.width - w) / 2, (kind.height - h) / 2, w, h, null);
        } finally {
            g.dispose();
        }
        return WebpEncoder.fromImage(out, QUALITY);
    }

    private static BufferedImage decode(byte[] upload) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) throw unreadable();
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > MAX_PIXELS) throw new IllegalArgumentException("That picture is too large: use one under 50 megapixels.");
                BufferedImage image = reader.read(0);
                if (image == null || image.getWidth() < 1 || image.getHeight() < 1) throw unreadable();
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException iae) throw iae;
            throw unreadable();
        }
    }

    /**
     * Scaled to w × h. Halving in steps while it's more than twice too big, then one bicubic step: one bicubic pass
     * straight from a large photo skips most of its pixels and looks grainy.
     */
    private static BufferedImage downscale(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        while (cur.getWidth() / 2 >= w && cur.getHeight() / 2 >= h) cur = resize(cur, cur.getWidth() / 2, cur.getHeight() / 2);
        return cur.getWidth() == w && cur.getHeight() == h ? cur : resize(cur, w, h);
    }

    private static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static IllegalArgumentException unreadable() {
        return new IllegalArgumentException("That file isn't a picture we can read: use a PNG, JPEG or WebP.");
    }
}
