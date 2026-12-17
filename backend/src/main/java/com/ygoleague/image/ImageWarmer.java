package com.ygoleague.image;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ygoleague.catalog.CatalogSyncedEvent;

/**
 * Keeps the image store filled with every card's image (YGO-90), thumbnail and full size, so players see images from
 * the CDN instead of waiting on first fetches, whatever format a league or Gauntlet uses.
 *
 * <p>Every card's first artwork, oldest release first (so the classic formats fill before newer cards), thumbnails
 * before full cards. That's ~14k cards, about 2.6 GB of JPEGs and 1.6 GB of WebPs, and an hour and a half of fetching
 * the first time; after that only the weekly sync's new cards. What's warmed is the WebP pages load (YGO-215), which
 * brings its JPEG along: for a store already full of JPEGs (production before YGO-215) that's only encoding, with no
 * requests to YGOPRODeck. Art crops go first, but only for the avatars people have chosen (YGO-98): a
 * handful, and a new one is fetched as soon as it's chosen ({@code AvatarService}). Other alternate artworks and art
 * crops stay on demand.
 *
 * <p>{@link #warmAll()} compares the catalog against one listing of the store and queues what's missing, so a full
 * store costs a few listing requests. It runs at startup and after each catalog sync when
 * {@code app.images.warm-on-startup} is on (production only: dev and tests never bulk-fetch from YGOPRODeck). The
 * fetching itself, throttled and behind anyone's page views, is {@link CardImageService}'s.
 */
@Component
public class ImageWarmer {

    private static final Logger log = LoggerFactory.getLogger(ImageWarmer.class);

    /** How much of the catalog is in the store as WebP (what pages load), per size, and how many images are still queued. */
    public record Status(boolean enabled, Coverage small, Coverage full, int queued) {}

    public record Coverage(int wanted, int cached) {}

    private final CardImageService images;
    private final ImageStore store;
    private final JdbcClient jdbc;
    private final boolean warmOnStartup;
    private final Executor background;

    @Autowired
    ImageWarmer(CardImageService images, ImageStore store, JdbcClient jdbc,
                @Value("${app.images.warm-on-startup:false}") boolean warmOnStartup) {
        this(images, store, jdbc, warmOnStartup, task -> Thread.ofVirtual().name("image-warmer").start(task));
    }

    ImageWarmer(CardImageService images, ImageStore store, JdbcClient jdbc, boolean warmOnStartup, Executor background) {
        this.images = images;
        this.store = store;
        this.jdbc = jdbc;
        this.warmOnStartup = warmOnStartup;
        this.background = background;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        if (warmOnStartup) background.execute(this::warmAllLogged);
    }

    /** A fresh database has no catalog at startup; the first sync brings it, and each weekly sync its new cards. */
    @EventListener(CatalogSyncedEvent.class)
    void onCatalogSynced() {
        if (warmOnStartup) background.execute(this::warmAllLogged);
    }

    /** Queues every missing image, thumbnails first. Returns how many were queued. */
    public int warmAll() {
        if (!images.enabled()) return 0;
        List<Long> cards = catalog();
        return images.prefetch(avatars(), ImageVariant.ART) + images.prefetch(cards, ImageVariant.SMALL)
                + images.prefetch(cards, ImageVariant.FULL);
    }

    public Status status() {
        if (!images.enabled()) return new Status(false, new Coverage(0, 0), new Coverage(0, 0), 0);
        Set<Long> cards = Set.copyOf(catalog());
        return new Status(true, coverage(cards, ImageVariant.SMALL), coverage(cards, ImageVariant.FULL), images.backlog());
    }

    private Coverage coverage(Set<Long> wanted, ImageVariant variant) {
        Set<Long> stored = wanted.isEmpty() ? Set.of() : store.stored(variant, ImageFormat.WEBP);
        return new Coverage(wanted.size(), (int) wanted.stream().filter(stored::contains).count());
    }

    private void warmAllLogged() {
        try {
            int queued = warmAll();
            if (queued == 0) log.info("Image warm-up: every card image is already stored");
            else log.info("Image warm-up: {} missing images queued", queued);
        } catch (RuntimeException e) {
            // e.g. the store unreachable: pages still fetch on demand, and the next start or sync tries again.
            log.warn("Image warm-up failed: {}", e.toString());
        }
    }

    /** Every avatar chosen anywhere: profiles, league defaults and season overrides (YGO-98). */
    private List<Long> avatars() {
        return jdbc.sql("""
                        select avatar_passcode from app_user where avatar_passcode is not null
                        union select avatar_passcode from league_member where avatar_passcode is not null
                        union select avatar_passcode from season_player where avatar_passcode is not null""")
                .query(Long.class).list();
    }

    /** Every card's first artwork, oldest TCG release first; cards never released in the TCG last. */
    private List<Long> catalog() {
        return jdbc.sql("select passcodes[1] from card where passcodes[1] is not null order by tcg_date nulls last, id")
                .query(Long.class).list();
    }
}
