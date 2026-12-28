package com.ygoleague.image;

import com.luciad.imageio.webp.WebPWriteParam;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Turns a stored JPEG into a lossy WebP (YGO-215), with libwebp through the webp-imageio library (its native code ships
 * inside the jar, for Linux and macOS alike). Spring-free, so it's unit-tested directly.
 *
 * <p>Quality per size is {@link ImageVariant#webpQuality()}: chosen by comparing 30 cards side by side and zoomed in, at
 * which point the card text and artwork look the same as the JPEG while the files are 30-40% smaller. Method 6 is
 * libwebp's slowest and smallest; a card takes milliseconds.
 */
public final class WebpEncoder {

    private static final int METHOD = 6;

    private WebpEncoder() {}

    /**
     * @throws IllegalStateException if the JPEG can't be read or WebP can't be written (no encoder: the native library
     *     didn't load). The caller treats that as "unavailable": pages fall back to the JPEG.
     */
    public static byte[] fromJpeg(byte[] jpeg, float quality) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (image == null) throw new IllegalStateException("Not a readable image");
            return encode(rgb(image), quality);
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't make a WebP: " + e.getMessage(), e);
        }
    }

    /**
     * A decoded picture as a lossy WebP (YGO-279: a player's sleeve or mat, already cut to shape). It must be plain RGB.
     *
     * @throws IllegalStateException if WebP can't be written (no encoder: the native library didn't load)
     */
    public static byte[] fromImage(BufferedImage rgb, float quality) {
        try {
            return encode(rgb(rgb), quality);
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't make a WebP: " + e.getMessage(), e);
        }
    }

    private static byte[] encode(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByMIMEType("image/webp");
        if (!writers.hasNext()) throw new IllegalStateException("No WebP encoder (webp-imageio not on the classpath)");
        ImageWriter writer = writers.next();
        WebPWriteParam param = (WebPWriteParam) writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionType(param.getCompressionTypes()[WebPWriteParam.LOSSY_COMPRESSION]);
        param.setCompressionQuality(quality);
        param.setMethod(METHOD);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (UnsatisfiedLinkError e) {
            throw new IllegalStateException("The WebP encoder's native library didn't load: " + e.getMessage(), e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Plain 8-bit RGB, which the encoder takes whatever the JPEG decoded to (greyscale, odd colour models). */
    private static BufferedImage rgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_RGB || image.getType() == BufferedImage.TYPE_3BYTE_BGR) return image;
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        rgb.createGraphics().drawImage(image, 0, 0, null);
        return rgb;
    }
}
