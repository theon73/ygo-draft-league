package com.ygoleague.image;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Card images, cached on first request (see PLANNING.md, "Card images").
 *
 * <ul>
 *   <li><b>Only catalog passcodes</b> are fetched, so the endpoint can't be used as an open proxy
 *       to YGOPRODeck and storage stays bounded by the catalog.
 *   <li><b>One throttle for the whole app</b> ({@code app.images.fetches-per-second}) keeps us well
 *       under YGOPRODeck's limits however many people load images at once.
 *   <li><b>Concurrent requests for the same image share one fetch.</b>
 *   <li><b>Background fetches</b> (pool prefetches, the warm-up at start: {@link ImageWarmer}) run one at a time
 *       from a queue and wait while anyone is waiting on an image, so page views always go first.
 *   <li>A caller waits at most {@link #MAX_WAIT}; after that it gets "unavailable, retry" while the
 *       fetch carries on and lands in the cache. <b>Bounded (YGO-290, from the security review):</b> at most
 *       {@link #MAX_WAITING} requests wait at once, the rest are told to retry at once (their fetch still starts), and
 *       at most {@link #MAX_QUEUED} fetches queue, the rest refused unqueued. Each wait holds a server thread, and the
 *       throttle lets only a few fetches a second through: requests for many images nobody has viewed yet used to
 *       hold every thread, and the site stopped answering. Pages retry a refusal 5 s later (CardImage.tsx).
 *   <li><b>WebP</b> (YGO-215): pages load WebP, made from the stored JPEG ({@link WebpEncoder}) the first time it's
 *       asked for and stored next to it. The JPEG stays the master copy: only it is ever fetched from YGOPRODeck, so
 *       making WebPs of images already stored costs no upstream requests. Background fetches queue the WebP (which
 *       brings its JPEG along).
 *   <li><b>Tokens</b> (YGO-146): a token the catalog has no image of shows the picture of a card standing in for it
 *       (usually the card that creates it; {@link TokenStandIns}), stored under the token's own passcode.
 *   <li><b>Text-only mode</b> ({@code app.images.enabled=false}, YGO-88): no image is served or fetched, and the
 *       frontend shows cards by name. The switch for a takedown request: flip it, then empty the R2 bucket.
 * </ul>
 */
@Service
public class CardImageService {

    private static final Logger log = LoggerFactory.getLogger(CardImageService.class);
    static final Duration MAX_WAIT = Duration.ofSeconds(5);
    static final int MAX_WAITING = 32;
    static final int MAX_QUEUED = 300;
    private static final int LIST_ABOVE = 20;
    private static final long YIELD_MILLIS = 25;

    private final ImageStore store;
    private final ImageSource source;
    private final JdbcClient jdbc;
    private final Throttle throttle;
    private final boolean enabled;
    private final ConcurrentHashMap<ImageKey, CompletableFuture<Optional<byte[]>>> inFlight = new ConcurrentHashMap<>();
    private final ExecutorService fetchers = Executors.newFixedThreadPool(4, Thread.ofPlatform().name("image-fetch-", 0).daemon().factory());
    private final AtomicInteger foreground = new AtomicInteger();   // fetches someone is waiting for
    private volatile Semaphore waiting = new Semaphore(MAX_WAITING);        // requests waiting on a fetch
    private volatile int maxQueued = MAX_QUEUED;
    private final TokenStandIns tokens = TokenStandIns.bundled();
    private final Set<ImageKey> backlog = new LinkedHashSet<>();     // background fetches, oldest first; guarded by itself
    private boolean draining;                                         // guarded by backlog
    private final ExecutorService prefetcher = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("image-prefetch").daemon().factory());

    CardImageService(ImageStore store, ImageSource source, JdbcClient jdbc,
                     @Value("${app.images.fetches-per-second}") double fetchesPerSecond,
                     @Value("${app.images.enabled:true}") boolean enabled) {
        this.enabled = enabled;
        this.store = store;
        this.source = source;
        this.jdbc = jdbc;
        this.throttle = new Throttle(fetchesPerSecond);
    }

    /**
     * @return the image in the key's format, or empty if the passcode isn't in the catalog or YGOPRODeck has no image
     * @throws ImageUnavailableException if it couldn't be fetched (yet); worth retrying
     */
    public Optional<byte[]> image(ImageKey key) {
        if (!enabled) return Optional.empty();
        Optional<byte[]> cached = store.get(key);
        if (cached.isPresent()) return cached;
        List<Long> standIns = tokens.of(key.passcode());
        if (standIns.isEmpty()) return inCatalog(key.passcode()) ? fetchWaiting(key) : Optional.empty();
        // A token: its own picture if the catalog (and YGOPRODeck) has one, else the first stand-in that has one,
        // stored under the token's passcode so the bucket serves it from then on.
        for (long code : standIns) {
            if (!inCatalog(code)) continue;
            ImageKey candidate = new ImageKey(key.variant(), code, key.format());
            Optional<byte[]> found = code == key.passcode() ? fetchWaiting(key) : store.get(candidate).or(() -> fetchWaiting(candidate));
            if (found.isPresent()) {
                if (code != key.passcode()) store.put(key, found.get());
                return found;
            }
        }
        return Optional.empty();
    }

    /**
     * The tokens printed as cards of their own (YGO-146): those in the catalog, so they have a real card picture. The
     * duel screen shows these as they are, and draws the others as a token card with a stand-in's artwork.
     */
    public List<Long> tokensWithOwnCard() {
        Long[] all = tokens.tokens().toArray(Long[]::new);
        if (all.length == 0) return List.of();
        return jdbc.sql("select distinct p from card, unnest(passcodes) p where p = any(:codes) order by p")
                .param("codes", all).query(Long.class).list();
    }

    /** Fetches a catalog image, waiting at most {@link #MAX_WAIT}, and only while few others are waiting. */
    private Optional<byte[]> fetchWaiting(ImageKey key) {
        if (!inFlight.containsKey(key) && inFlight.size() >= maxQueued)
            throw new ImageUnavailableException("Too many images being fetched to queue " + key.path() + "; try again shortly");
        // Counted until the fetch ends (even past MAX_WAIT): the background queue waits for it.
        foreground.incrementAndGet();
        CompletableFuture<Optional<byte[]>> fetch = fetchOnce(key);
        fetch.whenComplete((r, e) -> foreground.decrementAndGet());
        Semaphore turn = waiting;
        if (!turn.tryAcquire()) throw new ImageUnavailableException("Fetching " + key.path() + "; try again shortly");
        try {
            return fetch.get(MAX_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new ImageUnavailableException("Still fetching " + key.path() + "; try again shortly");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ImageUnavailableException u) throw u;
            throw new ImageUnavailableException("Couldn't fetch " + key.path(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ImageUnavailableException("Interrupted fetching " + key.path());
        } finally {
            turn.release();
        }
    }

    /** Tests: other limits than {@link #MAX_WAITING} and {@link #MAX_QUEUED}. */
    void limits(int maxWaiting, int queued) {
        waiting = new Semaphore(maxWaiting);
        maxQueued = queued;
    }

    /**
     * Queues every artwork of every card released in the TCG on or before {@code tcgCutoff} for
     * background fetching (the admin warm-up). Already-cached images are skipped. Returns how many were queued.
     */
    public int prefetchUpTo(LocalDate tcgCutoff, ImageVariant variant) {
        return prefetch(jdbc.sql("select distinct unnest(passcodes) from card where tcg_date <= :d order by 1")
                .param("d", tcgCutoff).query(Long.class).list(), variant);
    }

    /**
     * Queues these passcodes' images for background fetching (a season's pool, a Gauntlet's, the warm-up at start), as
     * the WebPs pages load (each brings its JPEG along). Images already stored or already queued are skipped; returns
     * how many were added. Background fetches give way to images someone is waiting for (YGO-90), so they never slow
     * a page down.
     */
    public int prefetch(Collection<Long> passcodes, ImageVariant variant) {
        if (!enabled || passcodes.isEmpty()) return 0;
        Set<Long> distinct = new LinkedHashSet<>(passcodes);
        // A big batch lists the store once (a few requests to R2); a card or two just asks about each.
        Set<Long> stored = distinct.size() > LIST_ABOVE ? store.stored(variant, ImageFormat.WEBP) : null;
        List<ImageKey> missing = distinct.stream()
                .map(p -> new ImageKey(variant, p, ImageFormat.WEBP))
                .filter(k -> stored != null ? !stored.contains(k.passcode()) : !store.exists(k))
                .toList();
        int added = 0;
        synchronized (backlog) {
            for (ImageKey key : missing) if (backlog.add(key)) added++;
            if (added > 0 && !draining) {
                draining = true;
                prefetcher.execute(this::drain);
            }
        }
        if (added > 0) log.info("Image prefetch: {} {} images queued", added, variant.path());
        return added;
    }

    /**
     * Fetches one image now, ahead of the background queue, without waiting for it (YGO-98): an avatar just chosen, so
     * it's in the store by the time a page shows it. Counts as someone waiting, so the background warm-up gives way.
     */
    public void fetchSoon(ImageVariant variant, long passcode) {
        if (!enabled || passcode <= 0) return;
        foreground.incrementAndGet();
        fetchOnce(new ImageKey(variant, passcode, ImageFormat.WEBP)).whenComplete((r, e) -> foreground.decrementAndGet());
    }

    /** Images waiting to be fetched in the background (the admin status). */
    public int backlog() {
        synchronized (backlog) {
            return backlog.size();
        }
    }

    /** The background worker: one image at a time, each only when nobody is waiting on an image of their own. */
    private void drain() {
        int done = 0;
        while (true) {
            ImageKey key;
            synchronized (backlog) {
                Iterator<ImageKey> next = backlog.iterator();
                if (!next.hasNext()) {
                    draining = false;
                    if (done > 0) log.info("Image prefetch finished: {} images", done);
                    return;
                }
                key = next.next();
                next.remove();
            }
            try {
                while (foreground.get() > 0) Thread.sleep(YIELD_MILLIS);
                fetchOnce(key).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException e) {
                log.warn("Prefetch of {} failed: {}", key.path(), e.getCause().getMessage());
            }
            if (++done % 250 == 0) log.info("Image prefetch: {} done, {} to go", done, backlog());
        }
    }

    /** False in text-only mode: no card images anywhere (the frontend reads this from the session). */
    public boolean enabled() {
        return enabled;
    }

    private CompletableFuture<Optional<byte[]>> fetchOnce(ImageKey key) {
        CompletableFuture<Optional<byte[]>> mine = new CompletableFuture<>();
        CompletableFuture<Optional<byte[]>> existing = inFlight.putIfAbsent(key, mine);
        if (existing != null) return existing;
        fetchers.execute(() -> {
            try {
                mine.complete(fetchAndStore(key));
            } catch (Throwable t) {
                mine.completeExceptionally(t);
            } finally {
                inFlight.remove(key, mine);
            }
        });
        return mine;
    }

    private Optional<byte[]> fetchAndStore(ImageKey key) throws InterruptedException {
        Optional<byte[]> cached = store.get(key);   // another fetch may have just finished
        if (cached.isPresent()) return cached;
        if (key.format() == ImageFormat.WEBP) {
            // Made from the master JPEG: the stored one, or fetched (and stored) first.
            ImageKey master = key.as(ImageFormat.JPEG);
            Optional<byte[]> jpeg = store.get(master);
            if (jpeg.isEmpty()) jpeg = fetchJpeg(master);
            Optional<byte[]> webp = jpeg.map(bytes -> webpOf(key, bytes));
            webp.ifPresent(bytes -> store.put(key, bytes));
            return webp;
        }
        return fetchJpeg(key);
    }

    /** The master JPEG from YGOPRODeck (throttled), resized for the crops, and stored. */
    private Optional<byte[]> fetchJpeg(ImageKey key) throws InterruptedException {
        throttle.acquire();
        Integer max = key.variant().maxDimension();
        Optional<byte[]> fetched = source.fetch(key).map(bytes -> max == null ? bytes : ImageResizer.fitWithin(bytes, max));
        fetched.ifPresent(bytes -> store.put(key, bytes));
        return fetched;
    }

    private static byte[] webpOf(ImageKey key, byte[] jpeg) {
        try {
            return WebpEncoder.fromJpeg(jpeg, key.variant().webpQuality());
        } catch (IllegalStateException e) {
            // Pages fall back to the JPEG (CardImage.tsx's last retry), so this shows as slower images, not missing ones.
            throw new ImageUnavailableException("Couldn't make " + key.path() + ": " + e.getMessage(), e);
        }
    }

    private boolean inCatalog(long passcode) {
        return jdbc.sql("select exists (select 1 from card where passcodes @> array[cast(:p as bigint)])")
                .param("p", passcode).query(Boolean.class).single();
    }

    @PreDestroy
    void shutdown() {
        prefetcher.shutdownNow();
        fetchers.shutdownNow();
    }
}
