package com.ygoleague.image;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import software.amazon.awssdk.services.s3.S3Client;

/**
 * R2ImageStore against Adobe's S3Mock, an S3-compatible server like R2 (needs Docker, like the repository tests).
 * MinIO was the usual choice, but it stopped publishing its images in 2025.
 */
class R2ImageStoreTest {

    @SuppressWarnings("resource") // stopped in stop()
    private static final GenericContainer<?> S3 = new GenericContainer<>("adobe/s3mock:5.2.3")
            .withExposedPorts(9090)
            .waitingFor(Wait.forHttp("/").forPort(9090));
    private static S3Client s3;
    private static R2ImageStore store;

    @BeforeAll
    static void start() {
        S3.start();
        // S3Mock accepts any credentials.
        s3 = R2ImageStore.client(URI.create("http://" + S3.getHost() + ":" + S3.getMappedPort(9090)), "test", "test");
        s3.createBucket(r -> r.bucket("card-images"));
        store = new R2ImageStore(s3, "card-images");
    }

    @AfterAll
    static void stop() {
        store.close();
        S3.stop();
    }

    @Test
    void storesAndReadsAnImageUnderItsPath() {
        ImageKey key = new ImageKey(ImageVariant.SMALL, 46986414);
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3};

        store.put(key, jpeg);

        assertThat(store.exists(key)).isTrue();
        assertThat(store.get(key)).hasValue(jpeg);
        var head = s3.headObject(r -> r.bucket("card-images").key("small/46986414.jpg"));
        assertThat(head.contentType()).isEqualTo("image/jpeg");
        assertThat(head.cacheControl()).isEqualTo(R2ImageStore.CACHE_CONTROL);
    }

    /** YGO-215: the WebP sits next to its JPEG, typed as WebP so browsers and the CDN treat it as one. */
    @Test
    void storesAWebpNextToItsJpeg() {
        ImageKey jpeg = new ImageKey(ImageVariant.SMALL, 55144522);
        ImageKey webp = jpeg.as(ImageFormat.WEBP);
        store.put(jpeg, new byte[] {(byte) 0xFF, (byte) 0xD8, 1});
        store.put(webp, new byte[] {'R', 'I', 'F', 'F'});

        assertThat(store.get(webp)).hasValue(new byte[] {'R', 'I', 'F', 'F'});
        var head = s3.headObject(r -> r.bucket("card-images").key("small/55144522.webp"));
        assertThat(head.contentType()).isEqualTo("image/webp");
        assertThat(head.cacheControl()).isEqualTo(R2ImageStore.CACHE_CONTROL);
    }

    @Test
    void aMissingImageIsAbsentNotAnError() {
        ImageKey key = new ImageKey(ImageVariant.FULL, 89631139);

        assertThat(store.exists(key)).isFalse();
        assertThat(store.get(key)).isEmpty();
    }

    /** The warmer's listing (YGO-90): one size's passcodes, across pages, ignoring anything that isn't an image. */
    @Test
    void listsTheStoredPasscodesOfOneSize() {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, 9};
        for (long p = 1; p <= 1003; p++) store.put(new ImageKey(ImageVariant.ART, 70_000_000 + p), jpeg);   // over one page
        store.put(new ImageKey(ImageVariant.SMALL, 70_000_001), jpeg);
        s3.putObject(r -> r.bucket("card-images").key("art/notes.txt"), software.amazon.awssdk.core.sync.RequestBody.fromString("x"));

        store.put(new ImageKey(ImageVariant.ART, 70_000_001, ImageFormat.WEBP), jpeg);

        assertThat(store.stored(ImageVariant.ART, ImageFormat.JPEG)).hasSize(1003).contains(70_000_001L, 70_001_003L);
        assertThat(store.stored(ImageVariant.SMALL, ImageFormat.JPEG)).contains(70_000_001L).doesNotContain(70_000_002L);
        // Each format is listed on its own: the warmer asks which WebPs are missing.
        assertThat(store.stored(ImageVariant.ART, ImageFormat.WEBP)).containsExactly(70_000_001L);
    }

    /** Spring can build it from settings alone (a second constructor once made production fail to start). */
    @Test
    void springBuildsItFromSettings() {
        new ApplicationContextRunner()
                .withUserConfiguration(R2ImageStore.class)
                .withPropertyValues("app.images.store=r2",
                        "app.images.r2.endpoint=http://" + S3.getHost() + ":" + S3.getMappedPort(9090),
                        "app.images.r2.bucket=card-images", "app.images.r2.access-key-id=test", "app.images.r2.secret-access-key=test")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ImageStore.class).exists(new ImageKey(ImageVariant.ART, 12345))).isFalse();
                });
    }
}
