package com.ygoleague.live;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SseStreamsTest {

    private final SseStreams<String> streams = new SseStreams<>("test");

    @AfterEach
    void stop() {
        streams.shutdown();
    }

    /** YGO-293: ten streams a person, across seasons; one more ends their oldest. */
    @Test
    void eachPersonKeepsTenStreams() {
        org.springframework.web.servlet.mvc.method.annotation.SseEmitter first = streams.open(1, 7, "carol", "messages", "hello");
        for (int i = 0; i < SseStreams.MAX_PER_USER - 1; i++) streams.open(2, 7, "carol", "messages", "hello");
        streams.open(1, 8, "dave", "messages", "hello");
        assertEquals(SseStreams.MAX_PER_USER, streams.openFor(7));
        assertEquals(2, streams.openStreams(1));
        streams.open(2, 7, "carol", "messages", "hello");
        assertEquals(SseStreams.MAX_PER_USER, streams.openFor(7));
        assertEquals(1, streams.openStreams(1), "Carol's oldest, in season 1, ended; Dave's stays");
        assertEquals(1, streams.openFor(8));
        org.junit.jupiter.api.Assertions.assertNotNull(first);
    }

    /** By the time it runs the change is saved: a failing live update must not fail the request (YGO-35). */
    @Test
    void aFailingSendNeverEscapesPublish() {
        streams.open(1, 7, "carol", "messages", "hello");
        assertEquals(1, streams.openStreams(1));
        assertDoesNotThrow(() -> streams.publish(1, tag -> { throw new IllegalArgumentException("boom"); }, "messages", "x"));
    }
}
