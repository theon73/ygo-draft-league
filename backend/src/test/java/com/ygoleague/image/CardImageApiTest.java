package com.ygoleague.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.support.PostgresTestConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false",
        "app.images.fetches-per-second=1000"})
@AutoConfigureMockMvc
@Import({PostgresTestConfig.class, CardImageApiTest.FakeUpstream.class})
class CardImageApiTest {

    /** A real (small) JPEG: WebPs are made from it (YGO-215). */
    static final byte[] JPEG = WebpEncoderTest.jpeg(40, 58);

    @TempDir static Path imageDir;

    @DynamicPropertySource
    static void imageDir(DynamicPropertyRegistry registry) {
        registry.add("app.images.local-dir", () -> imageDir.toString());
    }

    /** Stands in for YGOPRODeck: counts calls, and can be told to fail, 404 or block. */
    @TestConfiguration
    static class FakeUpstream {
        @Bean
        @Primary
        FakeSource fakeSource() {
            return new FakeSource();
        }
    }

    static class FakeSource implements ImageSource {
        final Map<ImageKey, AtomicInteger> calls = new ConcurrentHashMap<>();
        final Map<Long, String> behaviour = new ConcurrentHashMap<>();   // passcode -> "404" | "fail" | "junk"
        volatile CountDownLatch gate;

        @Override
        public Optional<byte[]> fetch(ImageKey key) {
            calls.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
            CountDownLatch g = gate;
            if (g != null) {
                try { g.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            return switch (behaviour.getOrDefault(key.passcode(), "ok")) {
                case "404" -> Optional.empty();
                case "fail" -> throw new ImageUnavailableException("upstream down");
                case "junk" -> Optional.of(new byte[] {(byte) 0xFF, (byte) 0xD8, 42});   // a JPEG nothing can decode
                default -> Optional.of(JPEG);
            };
        }

        int calls(ImageVariant v, long passcode) {
            AtomicInteger n = calls.get(new ImageKey(v, passcode));
            return n == null ? 0 : n.get();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired FakeSource upstream;
    @Autowired JdbcTemplate jdbc;
    @Autowired CardImageService images;
    @Autowired ImageWarmer warmer;
    @Autowired com.ygoleague.league.AvatarService avatars;

    @BeforeEach
    void reset() throws IOException {
        jdbc.execute("truncate ban_list_entry, ban_list_revision, ban_list, card_print, card_text_version, card restart identity cascade");
        card("Dark Magician", 46986414L, 46986415L, "2002-03-08");   // two artworks
        card("Pot of Greed", 55144522L, null, "2002-03-08");
        card("Future Card", 11111111L, null, "2010-01-01");
        upstream.calls.clear();
        upstream.behaviour.clear();
        upstream.gate = null;
        images.limits(CardImageService.MAX_WAITING, CardImageService.MAX_QUEUED);
        try (Stream<Path> files = Files.walk(imageDir)) {
            files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).filter(p -> !p.equals(imageDir)).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    void firstRequestFetchesAndStoresLaterOnesComeFromTheCache() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/card-images/small/46986414.jpg"))   // signed out: images are public
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "image/jpeg"))
                    .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"))
                    .andExpect(content().bytes(JPEG));
        }
        assertEquals(1, upstream.calls(ImageVariant.SMALL, 46986414L));
        assertTrue(Files.isRegularFile(imageDir.resolve("small/46986414.jpg")));
        // No cookies on images: a Set-Cookie would make them uncacheable by a CDN.
        mvc.perform(get("/api/card-images/small/46986414.jpg")).andExpect(header().doesNotExist("Set-Cookie"));
        // Each size is its own image.
        mvc.perform(get("/api/card-images/full/46986414.jpg")).andExpect(status().isOk());
        assertEquals(1, upstream.calls(ImageVariant.FULL, 46986414L));
    }

    @Test
    void onlyCatalogPasscodesAreFetched() throws Exception {
        mvc.perform(get("/api/card-images/small/99999999.jpg")).andExpect(status().isNotFound());
        assertEquals(0, upstream.calls(ImageVariant.SMALL, 99999999L));
        // Alternate artworks count.
        mvc.perform(get("/api/card-images/small/46986415.jpg")).andExpect(status().isOk());
    }

    @Test
    void aTokenWithoutAPictureShowsTheCardThatMakesIt() throws Exception {
        // YGO-146: Skyblaster Token isn't in the catalog; Phantom Skyblaster, which makes it, is (token-stand-ins.tsv).
        card("Phantom Skyblaster", 12958919L, null, "2005-05-26");
        mvc.perform(get("/api/card-images/small/12958920.jpg")).andExpect(status().isOk()).andExpect(content().bytes(JPEG));
        assertEquals(0, upstream.calls(ImageVariant.SMALL, 12958920L), "only catalog passcodes go upstream");
        assertEquals(1, upstream.calls(ImageVariant.SMALL, 12958919L));
        assertTrue(Files.isRegularFile(imageDir.resolve("small/12958920.jpg")), "stored under the token, for the bucket");

        // A catalog token YGOPRODeck has no picture of falls back the same way: Sheep Token, made by Scapegoat.
        card("Sheep Token", 73915052L, null, "2002-03-08");
        card("Scapegoat", 73915051L, null, "2002-03-08");
        upstream.behaviour.put(73915052L, "404");
        mvc.perform(get("/api/card-images/small/73915052.jpg")).andExpect(status().isOk());
        assertEquals(1, upstream.calls(ImageVariant.SMALL, 73915051L));

        // The duel screen asks which tokens have a printed card of their own: the catalog's (Sheep Token), not the rest.
        mvc.perform(get("/api/card-images/tokens")).andExpect(status().isOk())
                .andExpect(content().json("[73915052]"));

        // A token with nothing in the catalog to stand in is still a 404.
        mvc.perform(get("/api/card-images/small/69811711.jpg")).andExpect(status().isNotFound());
    }

    @Test
    void malformedPathsAre404() throws Exception {
        mvc.perform(get("/api/card-images/huge/46986414.jpg")).andExpect(status().isNotFound());
        mvc.perform(get("/api/card-images/small/46986414.png")).andExpect(status().isNotFound());
        mvc.perform(get("/api/card-images/small/0.jpg")).andExpect(status().isNotFound());
        // Encoded slashes are rejected (400) by Spring Security's request firewall before reaching us.
        mvc.perform(get("/api/card-images/small/..%2F..%2Fetc.jpg")).andExpect(status().is4xxClientError());
        assertTrue(upstream.calls.isEmpty());
    }

    @Test
    void upstreamMissingIs404AndFailuresAre503WithoutCaching() throws Exception {
        upstream.behaviour.put(55144522L, "404");
        mvc.perform(get("/api/card-images/small/55144522.jpg")).andExpect(status().isNotFound());
        assertFalse(Files.exists(imageDir.resolve("small/55144522.jpg")));

        upstream.behaviour.put(55144522L, "fail");
        mvc.perform(get("/api/card-images/small/55144522.jpg"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(header().string("Cache-Control", "no-store"));

        upstream.behaviour.remove(55144522L);   // upstream recovers
        mvc.perform(get("/api/card-images/small/55144522.jpg")).andExpect(status().isOk());
    }

    @Test
    void concurrentRequestsForOneImageShareASingleFetch() throws Exception {
        upstream.gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> mvc.perform(get("/api/card-images/full/55144522.jpg")).andReturn().getResponse().getStatus()));
            }
            Thread.sleep(300);           // let them all pile up behind the first fetch
            upstream.gate.countDown();
            for (Future<Integer> r : results) assertEquals(200, r.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, upstream.calls(ImageVariant.FULL, 55144522L));
    }

    @Test
    void pastTheWaitingLimitARequestIsToldToRetryAtOnceWhileItsFetchGoesOn() throws Exception {
        // YGO-290: each wait holds a server thread; requests for many new images used to hold every one.
        images.limits(1, CardImageService.MAX_QUEUED);
        upstream.gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> first = pool.submit(() -> mvc.perform(get("/api/card-images/full/55144522.jpg")).andReturn().getResponse().getStatus());
            for (int i = 0; i < 50 && upstream.calls(ImageVariant.FULL, 55144522L) == 0; i++) Thread.sleep(20);
            long start = System.nanoTime();
            mvc.perform(get("/api/card-images/full/46986414.jpg")).andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "5"));
            assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(2), "refused without waiting");
            upstream.gate.countDown();
            assertEquals(200, first.get(10, TimeUnit.SECONDS));
            for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("full/46986414.jpg")); i++) Thread.sleep(50);
            mvc.perform(get("/api/card-images/full/46986414.jpg")).andExpect(status().isOk());   // the retry finds it stored
            assertEquals(1, upstream.calls(ImageVariant.FULL, 46986414L));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void pastTheQueueLimitAFetchIsRefusedWithoutQueueing() throws Exception {
        images.limits(CardImageService.MAX_WAITING, 1);
        upstream.gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> first = pool.submit(() -> mvc.perform(get("/api/card-images/full/55144522.jpg")).andReturn().getResponse().getStatus());
            for (int i = 0; i < 50 && upstream.calls(ImageVariant.FULL, 55144522L) == 0; i++) Thread.sleep(20);
            mvc.perform(get("/api/card-images/full/46986414.jpg")).andExpect(status().isServiceUnavailable());
            upstream.gate.countDown();
            assertEquals(200, first.get(10, TimeUnit.SECONDS));
            Thread.sleep(300);
            assertEquals(0, upstream.calls(ImageVariant.FULL, 46986414L), "never queued");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void adminPrefetchWarmsAFormatsPoolInTheBackground() throws Exception {
        mvc.perform(post("/api/admin/card-images/prefetch").param("tcgCutoff", "2008-03-01").with(csrf()).with(as(false)))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/admin/card-images/prefetch").param("tcgCutoff", "2008-03-01").with(csrf()).with(as(true)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.queued").value(3));   // both Dark Magician artworks + Pot of Greed; not the 2010 card

        for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("small/55144522.webp")); i++) Thread.sleep(100);
        // The WebPs pages load, each with its JPEG (YGO-215).
        for (long p : List.of(46986414L, 46986415L, 55144522L)) {
            assertTrue(Files.exists(imageDir.resolve("small/" + p + ".webp")), p + " as WebP");
            assertTrue(Files.exists(imageDir.resolve("small/" + p + ".jpg")), p + " as JPEG");
        }
        assertFalse(Files.exists(imageDir.resolve("small/11111111.webp")));

        // Running it again queues nothing: everything is cached.
        mvc.perform(post("/api/admin/card-images/prefetch").param("tcgCutoff", "2008-03-01").with(csrf()).with(as(true)))
                .andExpect(jsonPath("$.queued").value(0));
    }

    @Test
    void backgroundFetchesWaitWhileSomeoneIsWaitingOnAnImage() throws Exception {
        upstream.gate = new CountDownLatch(1);   // holds every fetch until released
        ExecutorService viewer = Executors.newSingleThreadExecutor();
        try {
            Future<?> pageView = viewer.submit(() -> {
                mvc.perform(get("/api/card-images/full/46986414.jpg")).andExpect(status().isOk());
                return null;
            });
            for (int i = 0; i < 50 && upstream.calls(ImageVariant.FULL, 46986414L) == 0; i++) Thread.sleep(20);

            assertEquals(1, images.prefetch(List.of(55144522L), ImageVariant.SMALL));
            Thread.sleep(300);
            assertEquals(0, upstream.calls(ImageVariant.SMALL, 55144522L), "the background fetch waits for the page view");

            upstream.gate.countDown();
            pageView.get(5, TimeUnit.SECONDS);
            for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("small/55144522.webp")); i++) Thread.sleep(100);
            assertTrue(Files.exists(imageDir.resolve("small/55144522.webp")));
        } finally {
            viewer.shutdownNow();
        }
    }

    @Test
    void theWarmerFillsEveryCardsImageAndReportsCoverage() throws Exception {
        mvc.perform(get("/api/admin/card-images/status").with(as(false))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/card-images/status").with(as(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.small.wanted").value(3))   // each card's first artwork
                .andExpect(jsonPath("$.small.cached").value(0))
                .andExpect(jsonPath("$.full.wanted").value(3));

        assertEquals(6, warmer.warmAll());   // three thumbnails, three full cards
        for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("full/11111111.webp")); i++) Thread.sleep(100);
        assertTrue(Files.exists(imageDir.resolve("small/46986414.webp")));
        assertTrue(Files.exists(imageDir.resolve("full/55144522.webp")));
        assertTrue(Files.exists(imageDir.resolve("full/11111111.webp")));
        assertTrue(Files.exists(imageDir.resolve("full/11111111.jpg")), "with its JPEG, the master copy");
        assertFalse(Files.exists(imageDir.resolve("small/46986415.webp")), "alternate artworks only on demand");

        mvc.perform(get("/api/admin/card-images/status").with(as(true)))
                .andExpect(jsonPath("$.small.cached").value(3))
                .andExpect(jsonPath("$.full.cached").value(3))
                .andExpect(jsonPath("$.queued").value(0));
        assertEquals(0, warmer.warmAll(), "nothing left to fetch");
    }

    /** YGO-98: a chosen avatar's art crop is fetched as soon as it's saved, and the warm-up covers every chosen one. */
    @Test
    void avatarArtIsFetchedWhenChosenAndWarmedAtStart() throws Exception {
        long userId = jdbc.queryForObject("insert into app_user (display_name) values ('avatar-picker') returning id", Long.class);
        long cardId = jdbc.queryForObject("select id from card where name = 'Pot of Greed'", Long.class);
        CurrentUser picker = new CurrentUser(userId, "avatar-picker", null, "dev", "avatar-picker", false);
        avatars.setProfileAvatar(new com.ygoleague.league.AvatarService.AvatarRequest(cardId, null), picker);
        for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("art/55144522.webp")); i++) Thread.sleep(100);
        assertTrue(Files.exists(imageDir.resolve("art/55144522.webp")), "fetched straight away, without anyone viewing it");

        // Someone chose an artwork before this existed (or it was lost): the warm-up fetches it.
        jdbc.update("update app_user set avatar_passcode = 46986415 where id = ?", userId);
        assertTrue(warmer.warmAll() >= 1);
        for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("art/46986415.webp")); i++) Thread.sleep(100);
        assertTrue(Files.exists(imageDir.resolve("art/46986415.webp")), "an alternate artwork, because it's someone's avatar");
        jdbc.update("update app_user set avatar_card_id = null, avatar_passcode = null where id = ?", userId);
    }

    /** YGO-215: pages load WebP, made from the JPEG, which is fetched once and kept as the master copy. */
    @Test
    void aWebpIsMadeFromTheJpegAndBothAreKept() throws Exception {
        byte[] webp = mvc.perform(get("/api/card-images/small/46986414.webp"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/webp"))
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"))
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals("RIFF", new String(webp, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals(1, upstream.calls(ImageVariant.SMALL, 46986414L));
        assertTrue(Files.isRegularFile(imageDir.resolve("small/46986414.webp")));
        assertTrue(Files.isRegularFile(imageDir.resolve("small/46986414.jpg")), "the master copy, kept");

        // Both now come from the store; the JPEG is still served to anything that asks for it.
        mvc.perform(get("/api/card-images/small/46986414.webp")).andExpect(status().isOk()).andExpect(content().bytes(webp));
        mvc.perform(get("/api/card-images/small/46986414.jpg")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg")).andExpect(content().bytes(JPEG));
        assertEquals(1, upstream.calls(ImageVariant.SMALL, 46986414L));
    }

    /** A store already full of JPEGs (production before YGO-215) gets its WebPs without asking YGOPRODeck again. */
    @Test
    void aStoredJpegBecomesAWebpWithoutGoingUpstream() throws Exception {
        Files.createDirectories(imageDir.resolve("full"));
        Files.write(imageDir.resolve("full/55144522.jpg"), JPEG);

        mvc.perform(get("/api/card-images/full/55144522.webp")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/webp"));
        assertEquals(0, upstream.calls(ImageVariant.FULL, 55144522L));

        // The warm-up likewise: what's missing is the WebP, and it's made from the stored JPEG.
        Files.createDirectories(imageDir.resolve("small"));
        Files.write(imageDir.resolve("small/55144522.jpg"), JPEG);
        assertEquals(1, images.prefetch(List.of(55144522L), ImageVariant.SMALL));
        for (int i = 0; i < 50 && !Files.exists(imageDir.resolve("small/55144522.webp")); i++) Thread.sleep(100);
        assertTrue(Files.exists(imageDir.resolve("small/55144522.webp")));
        assertEquals(0, upstream.calls(ImageVariant.SMALL, 55144522L));
    }

    @Test
    void aTokenStandInWorksAsWebpToo() throws Exception {
        card("Phantom Skyblaster", 12958919L, null, "2005-05-26");
        mvc.perform(get("/api/card-images/small/12958920.webp")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/webp"));
        assertTrue(Files.isRegularFile(imageDir.resolve("small/12958920.webp")), "stored under the token, for the bucket");
    }

    /** A JPEG the encoder can't read: the WebP is "unavailable, retry" (pages then fall back to the JPEG), not stored. */
    @Test
    void aJpegThatCantBeEncodedIsUnavailableAsWebpButStillServedAsJpeg() throws Exception {
        upstream.behaviour.put(55144522L, "junk");
        mvc.perform(get("/api/card-images/small/55144522.webp"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertFalse(Files.exists(imageDir.resolve("small/55144522.webp")));
        mvc.perform(get("/api/card-images/small/55144522.jpg")).andExpect(status().isOk());
    }

    private void card(String name, long passcode, Long altPasscode, String tcgDate) {
        jdbc.update("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (?::bigint[], ?, 'Effect Monster', 'effect', 'Spellcaster', 'text', ?::date, '{}', 'h')""",
                altPasscode == null ? "{" + passcode + "}" : "{" + passcode + "," + altPasscode + "}", name, tcgDate);
    }

    private static RequestPostProcessor as(boolean admin) {
        CurrentUser user = new CurrentUser(1L, "Admin", null, "dev", "admin", admin);
        return authentication(new OAuth2AuthenticationToken(user, user.getAuthorities(), "dev"));
    }
}
