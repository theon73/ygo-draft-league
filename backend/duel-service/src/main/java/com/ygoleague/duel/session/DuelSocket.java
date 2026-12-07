package com.ygoleague.duel.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * A player's socket: {@code /duel-socket?token=...}, the token from the league app (it names the duel and the
 * player). The service sends {@code state} messages ({@link Views}) and {@code error}s; the player sends
 * <pre>{"type": "answer", "seq": n, "answer": {...}}</pre> (the answer's shape: {@link AnswerCodec}) or
 * <pre>{"type": "concede"}</pre> or, for a "declare a card name" prompt, <pre>{"type": "declarable", "query": "pot"}</pre>
 */
@Component
public class DuelSocket extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(DuelSocket.class);
    private static final String CONNECTION = "connection", DUEL = "duel";

    private final DuelSessions sessions;
    private final DuelTokens tokens;
    private final JsonMapper json;

    public DuelSocket(DuelSessions sessions, Optional<DuelTokens> tokens, JsonMapper json) {
        this.sessions = sessions;
        this.tokens = tokens.orElse(null);
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession raw) throws Exception {
        String token = raw.getUri() == null ? null
                : UriComponentsBuilder.fromUri(raw.getUri()).build().getQueryParams().getFirst("token");
        Optional<DuelTokens.Claims> claims = tokens == null ? Optional.empty() : tokens.verify(token);
        if (claims.isEmpty()) {
            raw.close(CloseStatus.POLICY_VIOLATION.withReason("a valid token is needed"));
            return;
        }
        WebSocketSession ws = new ConcurrentWebSocketSessionDecorator(raw, 10_000, 1024 * 1024);
        Conn c = new Conn(ws, claims.get().player());
        raw.getAttributes().put(CONNECTION, c);
        raw.getAttributes().put(DUEL, claims.get().duel());
        try {
            sessions.connect(claims.get().duel(), c);
        } catch (DuelSessions.NotFound e) {
            raw.close(CloseStatus.POLICY_VIOLATION.withReason("no such duel"));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) {
        Conn c = (Conn) raw.getAttributes().get(CONNECTION);
        UUID duel = (UUID) raw.getAttributes().get(DUEL);
        if (c == null) return;
        JsonNode m;
        try {
            m = json.readTree(message.getPayload());
        } catch (RuntimeException e) {
            c.send(Views.error(json, "messages are JSON"));
            return;
        }
        String type = m.path("type").asString("");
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
            case "declarable" -> sessions.searchDeclarable(duel, c, m.path("query").asString(""));
            default -> c.send(Views.error(json, "unknown message type '" + type + "'"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession raw, CloseStatus status) {
        Conn c = (Conn) raw.getAttributes().get(CONNECTION);
        UUID duel = (UUID) raw.getAttributes().get(DUEL);
        if (c != null) sessions.disconnect(duel, c);
    }

    private final class Conn implements DuelSessions.Connection {
        private final WebSocketSession ws;
        private final int player;

        Conn(WebSocketSession ws, int player) {
            this.ws = ws;
            this.player = player;
        }

        public int player() {
            return player;
        }

        public void send(JsonNode message) {
            try {
                if (ws.isOpen()) ws.sendMessage(new TextMessage(json.writeValueAsString(message)));
            } catch (IOException | RuntimeException e) {
                log.debug("Couldn't send to a duel socket: {}", e.toString());
            }
        }

        public void close(String reason) {
            try {
                ws.close(CloseStatus.NORMAL.withReason(reason));
            } catch (IOException e) {
                log.debug("Couldn't close a duel socket: {}", e.toString());
            }
        }
    }
}
