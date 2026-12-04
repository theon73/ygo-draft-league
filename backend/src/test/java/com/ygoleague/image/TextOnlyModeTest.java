package com.ygoleague.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The takedown switch (YGO-88): with images off, nothing is read, fetched or stored. */
class TextOnlyModeTest {

    private final ImageStore store = mock(ImageStore.class);
    private final ImageSource source = mock(ImageSource.class);
    private final JdbcClient jdbc = mock(JdbcClient.class);
    private final CardImageService images = new CardImageService(store, source, jdbc, 5, false);

    @Test
    void servesNoImageAndTouchesNothing() {
        assertThat(images.enabled()).isFalse();
        assertThat(images.image(new ImageKey(ImageVariant.SMALL, 46986414))).isEmpty();
        assertThat(images.prefetch(List.of(46986414L, 89631139L), ImageVariant.SMALL)).isZero();

        verifyNoInteractions(store, source, jdbc);
        images.shutdown();
    }
}
