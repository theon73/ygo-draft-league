package com.ygoleague.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** YGO-215. Also proves the native encoder loads on this machine: CI runs it on Linux, the Docker image's platform. */
class WebpEncoderTest {

    @Test
    void makesAWebpOfTheSameSize() throws Exception {
        byte[] webp = WebpEncoder.fromJpeg(jpeg(268, 391), 0.75f);

        assertThat(new String(Arrays.copyOfRange(webp, 0, 4), StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(new String(Arrays.copyOfRange(webp, 8, 12), StandardCharsets.US_ASCII)).isEqualTo("WEBP");
        BufferedImage back = ImageIO.read(new ByteArrayInputStream(webp));   // webp-imageio reads them too
        assertThat(back.getWidth()).isEqualTo(268);
        assertThat(back.getHeight()).isEqualTo(391);
    }

    @Test
    void higherQualityKeepsMore() {
        byte[] jpeg = jpeg(268, 391);
        assertThat(WebpEncoder.fromJpeg(jpeg, 0.95f).length).isGreaterThan(WebpEncoder.fromJpeg(jpeg, 0.5f).length);
    }

    @Test
    void takesGreyscaleJpegs() throws Exception {
        BufferedImage grey = new BufferedImage(64, 64, BufferedImage.TYPE_BYTE_GRAY);
        for (int x = 0; x < 64; x++) for (int y = 0; y < 64; y++) grey.getRaster().setSample(x, y, 0, (x * y) & 0xff);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(grey, "jpeg", out);
        assertThat(ImageIO.read(new ByteArrayInputStream(WebpEncoder.fromJpeg(out.toByteArray(), 0.75f))).getWidth()).isEqualTo(64);
    }

    @Test
    void refusesWhatIsntAnImage() {
        assertThatThrownBy(() -> WebpEncoder.fromJpeg(new byte[] {1, 2, 3}, 0.75f)).isInstanceOf(IllegalStateException.class);
    }

    /** A JPEG with some detail (a gradient and stripes), like a card. */
    static byte[] jpeg(int w, int h) {
        try {
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < h; y++) img.setRGB(x, y, ((x * 255 / w) << 16) | ((y * 255 / h) << 8) | ((x / 4 + y / 4) % 2 * 200));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "jpeg", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
