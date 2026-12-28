package com.ygoleague.cosmetic;

import com.ygoleague.image.WebpEncoder;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * An uploaded picture made into a stored sleeve or mat (YGO-279): decoded, cut to the kind's shape (filling it, the
 * middle kept: the browser has already framed it, so this only evens out rounding), scaled to the stored size and
 * re-encoded as WebP. Re-encoding means only pixels are kept: no metadata (a photo's location), nothing malformed.
 * Spring-free, so it's unit-tested directly.
 *
 * <p>Memory is bounded by the upload, never by its shape (YGO-289): the shape is cut out while decoding (only that
 * region is read, every n-th pixel when it's far larger than needed), and only the cut is scaled, to the stored size.
 * Scaling the whole picture to cover the shape first made a 1 × 500 px mat 1600 × 800,000 px: 5 GB, and the server
 * stopped.
 */
public final class CosmeticImages {

    /**
     * Refused before decoding, so a crafted file can't make the server decode a giant. The site's own uploads arrive
     * already cut to the stored size (at most 1600 × 450), so this only stops pictures sent some other way.
     */
    static final long MAX_PIXELS = 16_000_000L;
    /** The formats decoded; ImageIO knows others (TIFF, BMP, GIF) that a sleeve never needs. */
    private static final Set<String> FORMATS = Set.of("png", "jpeg", "jpg", "webp");
    static final float QUALITY = 0.85f;
    /** What shows through a transparent part of the picture: the board's own dark. */
    private static final Color UNDER = new Color(0x14, 0x12, 0x2a);

    private CosmeticImages() {}

    /** @throws IllegalArgumentException with a message for the player when the file isn't a picture we can use */
    public static byte[] toWebp(byte[] upload, CosmeticKind kind) {
        BufferedImage cut = decode(upload, kind);
        BufferedImage scaled = downscale(cut, kind.width, kind.height);
        BufferedImage out = new BufferedImage(kind.width, kind.height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(UNDER);
            g.fillRect(0, 0, kind.width, kind.height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(scaled, 0, 0, kind.width, kind.height, null);
        } finally {
            g.dispose();
        }
        return WebpEncoder.fromImage(out, QUALITY);
    }

    /** The upload's middle, in the kind's shape: at least the stored size where the upload has it, at most about twice. */
    private static BufferedImage decode(byte[] upload, CosmeticKind kind) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) throw unreadable();
            ImageReader reader = readers.next();
            try {
                if (!FORMATS.contains(reader.getFormatName().toLowerCase(Locale.ROOT))) throw unreadable();
                reader.setInput(in, true, true);
                int sw = reader.getWidth(0), sh = reader.getHeight(0);
                if (sw < 1 || sh < 1) throw unreadable();
                if ((long) sw * sh > MAX_PIXELS) throw new IllegalArgumentException("That picture is too large: use one under 16 megapixels.");
                Rectangle middle = middle(sw, sh, kind);
                // Every step-th pixel when the cut is more than twice the stored size each way; the halving in
                // downscale does the rest smoothly.
                int step = Math.max(1, Math.min(middle.width / (2 * kind.width), middle.height / (2 * kind.height)));
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceRegion(middle);
                param.setSourceSubsampling(step, step, 0, 0);
                BufferedImage image = reader.read(0, param);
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

    /** The largest rectangle of the kind's shape in the middle of a w × h picture (at least 1 × 1). */
    static Rectangle middle(int w, int h, CosmeticKind kind) {
        double shape = (double) kind.width / kind.height;
        if ((double) w / h > shape) {
            int cw = (int) Math.max(1, Math.min(w, Math.round(h * shape)));
            return new Rectangle((w - cw) / 2, 0, cw, h);
        }
        int ch = (int) Math.max(1, Math.min(h, Math.round(w / shape)));
        return new Rectangle(0, (h - ch) / 2, w, ch);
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
