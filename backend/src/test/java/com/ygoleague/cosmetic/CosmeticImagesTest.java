package com.ygoleague.cosmetic;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Uploads are stored at one size per kind, as WebP, whatever shape they came in (YGO-279). */
class CosmeticImagesTest {

    @Test
    void eachKindIsStoredAtItsOwnSize() throws Exception {
        assertSize(CosmeticImages.toWebp(png(240, 350, Color.RED), CosmeticKind.SLEEVE), 240, 350);
        assertSize(CosmeticImages.toWebp(png(3000, 3000, Color.RED), CosmeticKind.SLEEVE), 240, 350);
        assertSize(CosmeticImages.toWebp(png(100, 30, Color.RED), CosmeticKind.MAT), 1600, 450);   // small: scaled up
        assertSize(CosmeticImages.toWebp(png(4000, 1125, Color.RED), CosmeticKind.MAT), 1600, 450);
    }

    @Test
    void theWrongShapeIsCutFromTheMiddle() throws Exception {
        // A wide picture as a sleeve: the middle third is blue, the sides red. A cover crop keeps the middle.
        BufferedImage wide = new BufferedImage(900, 350, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = wide.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, 900, 350);
        g.setColor(Color.BLUE);
        g.fillRect(300, 0, 300, 350);
        g.dispose();
        BufferedImage stored = read(CosmeticImages.toWebp(encode(wide), CosmeticKind.SLEEVE));
        Color corner = new Color(stored.getRGB(5, 5));
        Assertions.assertTrue(corner.getBlue() > 200 && corner.getRed() < 60, "kept the middle, got " + corner);
    }

    @Test
    void aNarrowPictureIsCutBeforeItIsScaled() throws Exception {
        // YGO-289: scaling the whole of a 1 × 500 px picture to cover a mat made it 1600 × 800,000 px (5 GB) and the
        // server ran out of memory. Cut first, it's a 1 × 1 middle scaled to the mat.
        assertSize(CosmeticImages.toWebp(png(1, 500, Color.RED), CosmeticKind.MAT), 1600, 450);
        assertSize(CosmeticImages.toWebp(png(1, 20_000, Color.RED), CosmeticKind.SLEEVE), 240, 350);
        assertSize(CosmeticImages.toWebp(png(20_000, 1, Color.RED), CosmeticKind.MAT), 1600, 450);
    }

    @Test
    void theMiddleIsTheKindsShape() {
        Assertions.assertEquals(new java.awt.Rectangle(330, 0, 240, 350), CosmeticImages.middle(900, 350, CosmeticKind.SLEEVE));
        Assertions.assertEquals(new java.awt.Rectangle(0, 0, 1600, 450), CosmeticImages.middle(1600, 450, CosmeticKind.MAT));
        Assertions.assertEquals(new java.awt.Rectangle(0, 249, 1, 1), CosmeticImages.middle(1, 500, CosmeticKind.MAT));
    }

    @Test
    void onlyPngJpegAndWebpAndUnderSixteenMegapixels() throws Exception {
        BufferedImage red = new BufferedImage(240, 350, BufferedImage.TYPE_INT_RGB);
        for (String format : new String[] {"tiff", "bmp"}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Assertions.assertTrue(ImageIO.write(red, format, out), format);
            IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                    () -> CosmeticImages.toWebp(out.toByteArray(), CosmeticKind.SLEEVE), format);
            Assertions.assertTrue(e.getMessage().contains("PNG, JPEG or WebP"), e.getMessage());
        }
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        ImageIO.write(red, "jpeg", jpeg);
        assertSize(CosmeticImages.toWebp(jpeg.toByteArray(), CosmeticKind.SLEEVE), 240, 350);
        byte[] webp = CosmeticImages.toWebp(png(240, 350, Color.RED), CosmeticKind.SLEEVE);
        assertSize(CosmeticImages.toWebp(webp, CosmeticKind.SLEEVE), 240, 350);   // WebP in, too
        IllegalArgumentException big = Assertions.assertThrows(IllegalArgumentException.class,
                () -> CosmeticImages.toWebp(png(4001, 4001, Color.RED), CosmeticKind.MAT));
        Assertions.assertTrue(big.getMessage().contains("16 megapixels"), big.getMessage());
    }

    @Test
    void anythingButAPictureIsRefused() {
        IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> CosmeticImages.toWebp("not a picture".getBytes(), CosmeticKind.SLEEVE));
        Assertions.assertTrue(e.getMessage().contains("PNG, JPEG or WebP"), e.getMessage());
        Assertions.assertThrows(IllegalArgumentException.class, () -> CosmeticImages.toWebp(new byte[0], CosmeticKind.MAT));
    }

    private static void assertSize(byte[] webp, int w, int h) throws Exception {
        Assertions.assertEquals('W', (char) webp[8], "a WebP file");
        BufferedImage image = read(webp);
        Assertions.assertEquals(w, image.getWidth());
        Assertions.assertEquals(h, image.getHeight());
    }

    private static BufferedImage read(byte[] bytes) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static byte[] png(int w, int h, Color colour) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(colour);
        g.fillRect(0, 0, w, h);
        g.dispose();
        return encode(image);
    }

    private static byte[] encode(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
