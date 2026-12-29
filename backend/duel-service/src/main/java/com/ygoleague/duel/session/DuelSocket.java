package com.ygoleague.duel.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;

/**
 * A player's socket: {@code /duel-socket?token=...}, the token from the league app (it names the duel and the
 * player, or a spectator: YGO-193, who is sent the states and steps and may send nothing). The service sends {@code state} messages ({@link Views}) and {@code error}s; the player sends
 * <pre>{"type": "answer", "seq": n, "answer": {...}}</pre> (the answer's shape: {@link AnswerCodec}) or
 * <pre>{"type": "concede"}</pre> or, for a "declare a card name" prompt, <pre>{"type": "declarable", "query": "pot"}</pre>
 * How you're asked "respond?" (YGO-148, YGO-235): <pre>{"type": "respond", "mode": "every"}</pre> for every one (Always
 * or Bluff), {@code "never"} for none, {@code "auto"} for Automatic (also {@code &respond=every} or {@code never} on the
 * socket's address, so it holds from the first prompt; the older <pre>{"type": "respond", "every": true}</pre> still works);
 * and <pre>{"type": "claim"}</pre> to claim the win over an opponent who has been away long enough.
 * <p>
 * Heartbeat (YGO-148): every {@code app.sessions.heartbeat} each socket gets a ping (browsers answer it by themselves);
 * one that hasn't been heard from in three of them is closed and its player counts as gone. A laptop that sleeps or a
 * network that drops never closes its socket, and without this the opponent would never see them leave.
 * <p>
 * YGO-293: what's sent to a socket goes in its outbox, and the socket's own (virtual) thread writes it out. A
 * connection that stops reading only fills its outbox, and is closed once {@value #OUTBOX} messages are waiting: it
 * used to hold its duel's lock while each write timed out, and the clocks of every duel with it. Each socket may send
 * {@code app.sessions.socket-rate} messages a second (10), four times that at once; past that it's closed.
 */
@Component
public class DuelSocket extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(DuelSocket.class);
    private static final String CONNECTION = "connection", DUEL = "duel";
    static final int OUTBOX = 256;
    /** In an outbox: close the socket once what's before it is sent. */
    private static final WebSocketMessage<?> CLOSE = new TextMessage("");

    private final DuelSessions sessions;
    private final DuelTokens tokens;
    private final JsonMapper json;
    private final Duration heartbeat;
    /** Messages a socket may send a second, and at once (YGO-293). */
    private final double rate, burst;
    private final Set<Conn> open = ConcurrentHashMap.newKeySet();

    public DuelSocket(DuelSessions sessions, Optional<DuelTokens> tokens, JsonMapper json,
                      @Value("${app.sessions.heartbeat:15s}") Duration heartbeat,
                      @Value("${app.sessions.socket-rate:10}") double rate) {
        this.rate = rate;
        this.burst = 4 * rate;
        this.sessions = sessions;
        this.tokens = tokens.orElse(null);
        this.json = json;
        this.heartbeat = heartbeat;
    }

    /** Pings every socket; closes those not heard from in three heartbeats (their player has gone). */
    @Scheduled(fixedDelayString = "${app.sessions.heartbeat:15s}")
    public void heartbeat() {
        long now = System.nanoTime(), silent = heartbeat.multipliedBy(3).toNanos();
        for (Conn c : open) {
            if (now - c.lastHeard > silent) {
                log.debug("Duel socket for {} player {} went silent; closing it", c.duel, c.player);
                Thread.ofVirtual().start(() -> gone(c));   // it waits for the duel's lock: not on the scheduler's thread (YGO-293)
                c.close("no answer to pings");
            } else {
                c.ping();
            }
        }
    }

    /** The socket is done: its player leaves the duel once (a close after a timeout doesn't count twice). */
    private void gone(Conn c) {
        if (open.remove(c)) sessions.disconnect(c.duel, c);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession raw) throws Exception {
        var query = raw.getUri() == null ? null : UriComponentsBuilder.fromUri(raw.getUri()).build().getQueryParams();
        String token = query == null ? null : query.getFirst("token");
        LiveDuel.Respond respond = LiveDuel.Respond.of(query == null ? null : query.getFirst("respond"));
        Optional<DuelTokens.Claims> claims = tokens == null ? Optional.empty() : tokens.claim(token);   // once each (YGO-293)
        if (claims.isEmpty()) {
            raw.close(CloseStatus.POLICY_VIOLATION.withReason("a valid token is needed"));
            return;
        }
        WebSocketSession ws = new ConcurrentWebSocketSessionDecorator(raw, 10_000, 1024 * 1024);
        Conn c = new Conn(ws, claims.get().duel(), claims.get().player(), respond);
        open.add(c);
        raw.getAttributes().put(CONNECTION, c);
        raw.getAttributes().put(DUEL, claims.get().duel());
        try {
            sessions.connect(claims.get().duel(), c);
        } catch (DuelSessions.NotFound e) {
            raw.close(CloseStatus.POLICY_VIOLATION.withReason("no such duel"));
        }
    }

    @Override
    protected void handlePongMessage(WebSocketSession raw, PongMessage message) {
        if (raw.getAttributes().get(CONNECTION) instanceof Conn c) c.lastHeard = System.nanoTime();
    }

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) {
        Conn c = (Conn) raw.getAttributes().get(CONNECTION);
        UUID duel = (UUID) raw.getAttributes().get(DUEL);
        if (c == null) return;
        c.lastHeard = System.nanoTime();
        if (!c.allowed()) {
            log.debug("Duel socket for {} player {} sent too much; closing it", c.duel, c.player);
            c.send(Views.error(json, "too many messages"));
            gone(c);
            c.close("too many messages");
            return;
        }
        JsonNode m;
        try {
            m = json.readTree(message.getPayload());
        } catch (RuntimeException e) {
            c.send(Views.error(json, "messages are JSON"));
            return;
        }
        String type = m.path("type").asString("");
        if (c.player == DuelTokens.SPECTATOR) {   // YGO-193: a spectator watches; nothing they send changes the duel
            c.send(Views.error(json, "spectators can't play in the duel"));
            return;
        }
        switch (type) {
            case "answer" -> {
                JsonNode seq = m.get("seq");
                if (seq == null || !seq.canConvertToInt()) {
                    c.send(Views.error(json, "an answer needs the state's seq"));
                    return;
                }
                sessions.answer(duel, c, seq.intValue(), m.get("answer"));
            }
            case "concede" -> sessions.concede(duel, c);
            case "respond" -> {
                c.respond = m.has("mode") ? LiveDuel.Respond.of(m.path("mode").asString(""))
                        : m.path("every").asBoolean(false) ? LiveDuel.Respond.EVERY : LiveDuel.Respond.AUTOMATIC;
                sessions.respondMode(duel, c, c.respond);
            }
            case "claim" -> sessions.claim(duel, c);
            case "declarable" -> sessions.searchDeclarable(duel, c, m.path("query").asString(""));
            default -> c.send(Views.error(json, "unknown message type '" + type + "'"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession raw, CloseStatus status) {
        Conn c = (Conn) raw.getAttributes().get(CONNECTION);
        if (c != null) {
            gone(c);
            c.sender.interrupt();   // nothing more to write
        }
    }

    private final class Conn implements DuelSessions.Connection {
        private final WebSocketSession ws;
        private final UUID duel;
        private final int player;
        volatile LiveDuel.Respond respond;
        volatile long lastHeard = System.nanoTime();
        private final java.util.concurrent.BlockingQueue<WebSocketMessage<?>> outbox = new java.util.concurrent.LinkedBlockingQueue<>(OUTBOX);
        final Thread sender;
        /** Only the socket's reader uses it. */
        private final RateLimit limit = new RateLimit(rate, burst, System.nanoTime());

        Conn(WebSocketSession ws, UUID duel, int player, LiveDuel.Respond respond) {
            this.ws = ws;
            this.duel = duel;
            this.player = player;
            this.respond = respond;
            this.sender = Thread.ofVirtual().name("duel-socket-" + duel + "-" + player).start(this::drain);
        }

        /** Writes the outbox out, in order, until the socket closes. */
        private void drain() {
            try {
                while (true) {
                    WebSocketMessage<?> m = outbox.take();
                    if (m == CLOSE) {
                        ws.close(CloseStatus.NORMAL.withReason(closing));
                        return;
                    }
                    if (ws.isOpen()) ws.sendMessage(m);
                }
            } catch (InterruptedException e) {
                // closed: nothing more to write
            } catch (IOException | RuntimeException e) {
                log.debug("Couldn't write to a duel socket: {}", e.toString());
                closeNow("couldn't write");
            }
        }

        private volatile String closing = "";

        private void enqueue(WebSocketMessage<?> m) {
            if (!ws.isOpen() || outbox.offer(m)) return;
            // Not left here (gone): the caller may be sending to all of the duel's sockets. Closing it does that.
            log.debug("Duel socket for {} player {} fell {} messages behind; closing it", duel, player, OUTBOX);
            closeNow("too far behind");
        }

        /** Closes the socket at once, off the caller's thread: its writer may be stuck. */
        private void closeNow(String reason) {
            sender.interrupt();
            Thread.ofVirtual().start(() -> {
                try {
                    ws.close(CloseStatus.SESSION_NOT_RELIABLE.withReason(reason));
                } catch (IOException | RuntimeException e) {
                    log.debug("Couldn't close a duel socket: {}", e.toString());
                }
            });
        }

        /** Whether one more message fits the rate limit. */
        boolean allowed() {
            return limit.take(System.nanoTime());
        }

        void ping() {
            enqueue(new PingMessage(ByteBuffer.allocate(0)));
        }

        public int player() {
            return player;
        }

        @Override
        public LiveDuel.Respond respond() {
            return respond;
        }

        public void send(JsonNode message) {
            enqueue(new TextMessage(json.writeValueAsString(message)));
        }

        /** Closes the socket once what's already in its outbox is sent (an error just before it, say). */
        public void close(String reason) {
            closing = reason;
            enqueue(CLOSE);
        }
    }
}
