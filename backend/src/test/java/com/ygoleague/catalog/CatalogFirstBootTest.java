package com.ygoleague.catalog;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;

import org.junit.jupiter.api.Test;

class CatalogFirstBootTest {

    private final CardRepository cards = mock(CardRepository.class);
    private final CatalogSyncService sync = mock(CatalogSyncService.class);
    private final CatalogFirstBoot firstBoot = new CatalogFirstBoot(cards, sync, Runnable::run);

    @Test
    void anEmptyCatalogSyncsAtStartup() {
        when(cards.count()).thenReturn(0L);

        firstBoot.onReady();

        verify(sync).sync(SyncTrigger.SCHEDULED, false);
    }

    @Test
    void aFilledCatalogWaitsForTheSchedule() {
        when(cards.count()).thenReturn(14_085L);

        firstBoot.onReady();

        verify(sync, never()).sync(any(), anyBoolean());
    }
}
