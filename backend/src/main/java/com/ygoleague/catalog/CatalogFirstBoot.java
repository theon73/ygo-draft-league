package com.ygoleague.catalog;

import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A fresh database fills itself (YGO-87): when the app starts with an empty card catalog, it syncs from YGOPRODeck
 * straight away instead of waiting for the weekly schedule. The ban lists follow on their own, because a finished
 * sync re-runs the ban list import ({@code CatalogSyncedEvent}).
 *
 * <p>It runs in the background, so the app is up (and passes its health check) while the catalog downloads. On by
 * default only in the {@code prod} profile: {@code app.catalog.sync.on-empty-at-startup}. Tests leave it off, since
 * their databases start empty and must never call YGOPRODeck.
 */
@Component
@ConditionalOnProperty(name = "app.catalog.sync.on-empty-at-startup", havingValue = "true")
class CatalogFirstBoot {

    private static final Logger log = LoggerFactory.getLogger(CatalogFirstBoot.class);

    private final CardRepository cards;
    private final CatalogSyncService sync;
    private final Executor background;

    @Autowired
    CatalogFirstBoot(CardRepository cards, CatalogSyncService sync) {
        this(cards, sync, task -> Thread.ofVirtual().name("catalog-first-boot").start(task));
    }

    CatalogFirstBoot(CardRepository cards, CatalogSyncService sync, Executor background) {
        this.cards = cards;
        this.sync = sync;
        this.background = background;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        if (cards.count() > 0) return;
        log.info("The card catalog is empty: syncing from YGOPRODeck now (ban lists import once it's done)");
        // sync() logs and records its own failures; the weekly schedule tries again.
        background.execute(() -> sync.sync(SyncTrigger.SCHEDULED, false));
    }
}
