package com.ygoleague.inbox;

import com.ygoleague.live.SseStreams;
import jakarta.annotation.PreDestroy;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live notifications (YGO-260): one server-sent-event stream per signed-in person, told when a notification reaches
 * them, so a challenge pops up at once instead of at the bell's next look. An event is a signal, not the
 * notification: {@code inbox}, with nothing in it; the page refetches {@code GET /api/inbox}, which keeps access in
 * one place. Sent after the sender's transaction commits. See {@link SseStreams} for delivery and heartbeats.
 */
@Component
public class InboxEvents {

    private final SseStreams<Boolean> streams = new SseStreams<>("inbox-events");

    /** Opens a stream for a person; its first event says to look now (catching up on anything missed). */
    public SseEmitter subscribe(long userId) {
        return streams.open(userId, userId, Boolean.TRUE, "inbox", Map.of());
    }

    /** Tells the person's open pages something new is in their inbox. */
    public void changed(long userId) {
        streams.publish(userId, any -> true, "inbox", Map.of());
    }

    int openStreams(long userId) {
        return streams.openStreams(userId);
    }

    @PreDestroy
    void shutdown() {
        streams.shutdown();
    }
}
