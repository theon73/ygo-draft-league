package com.ygoleague.catalog;

import java.time.Duration;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * A short string that changes whenever the card catalog does, so in-memory caches built from it (the Gauntlet's
 * synergy index, bundles, the bundle workshop's ids) know when to rebuild (YGO-95).
 *
 * <p>Asking the database scans the whole card table, and a Gauntlet pick used to ask 32 times. The catalog only
 * changes in a sync, so the answer is kept: dropped at once when an in-app sync finishes ({@link CatalogSyncedEvent}),
 * and otherwise re-asked after {@code app.catalog.version-ttl} (a minute), which covers {@code ./gradlew syncCatalog}
 * run beside a running app. Tests set it to zero: they swap cards in and out between tests.
 */
@Component
public class CatalogVersion {

    private final JdbcClient jdbc;
    private final long ttlNanos;
    private final LongSupplier clock;

    private record Known(String version, long at) {}

    private volatile Known known;

    @Autowired
    CatalogVersion(JdbcClient jdbc, @Value("${app.catalog.version-ttl:60s}") Duration ttl) {
        this(jdbc, ttl, System::nanoTime);
    }

    CatalogVersion(JdbcClient jdbc, Duration ttl, LongSupplier clock) {
        this.jdbc = jdbc;
        this.ttlNanos = ttl.toNanos();
        this.clock = clock;
    }

    public String current() {
        Known k = known;
        long now = clock.getAsLong();
        if (k != null && now - k.at() < ttlNanos) return k.version();
        String version = jdbc.sql("select count(*) || ':' || coalesce(max(updated_at)::text, '') from card")
                .query(String.class).single();
        known = new Known(version, now);
        return version;
    }

    @EventListener(CatalogSyncedEvent.class)
    void catalogChanged() {
        known = null;
    }
}
