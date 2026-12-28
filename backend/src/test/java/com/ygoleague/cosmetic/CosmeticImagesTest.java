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
