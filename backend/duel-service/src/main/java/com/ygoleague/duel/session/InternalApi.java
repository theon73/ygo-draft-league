package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What the league app calls ({@link InternalAuth}: its shared secret as a bearer token). Results are read here, over
 * this authenticated call, so only the duel service can report them.
 * <ul>
 *   <li>{@code POST /internal/duels} with a DuelSpec: starts a duel, {@code 201 {"id": ...}}</li>
 *   <li>{@code POST /internal/duels/{id}/tokens} with {@code {"player": 0}}: a token for that player's socket; with
 *   {@code {"spectator": true}}, a spectator's (YGO-193)</li>
 *   <li>{@code GET /internal/duels/{id}}: status and, once finished, the result</li>
 *   <li>{@code GET /internal/duels/{id}/log}: the spec, status, result and every answer (YGO-228, the admin export)</li>
 *   <li>{@code DELETE /internal/duels/{id}}: erases the duel and its answers (its players deleted it)</li>
 * </ul>
 */
@RestController
@RequestMapping("/internal/duels")
public class InternalApi {

    public record Created(UUID id) {}

    /** {@code player}: 0 or 1; or {@code spectator}: true for a spectator's token (YGO-193). */
    public record TokenRequest(Integer player, Boolean spectator) {}

    public record Token(String token, Instant expiresAt) {}

    public record Summary(UUID id, DuelStore.Status status, DuelResult result, int answers) {}

    private final DuelSessions sessions;
    private final Optional<DuelTokens> tokens;
    private final Duration tokenTtl;

    public InternalApi(DuelSessions sessions, Optional<DuelTokens> tokens, @Value("${app.sessions.token-ttl}") Duration tokenTtl) {
        this.sessions = sessions;
        this.tokens = tokens;
        this.tokenTtl = tokenTtl;
    }

    @PostMapping
    public ResponseEntity<Created> create(@RequestBody DuelSpec spec) {
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(sessions.create(spec)));
    }

    @PostMapping("/{id}/tokens")
    public Token token(@PathVariable UUID id, @RequestBody TokenRequest request) {
        DuelTokens t = tokens.orElseThrow(() -> new IllegalStateException("no secret configured"));
        if (Boolean.TRUE.equals(request.spectator())) {
            sessions.requireDuel(id);
            return new Token(t.issue(id, DuelTokens.SPECTATOR, tokenTtl), Instant.now().plus(tokenTtl));
        }
        int player = request.player() == null ? -1 : request.player();
        sessions.requireHuman(id, player);
        return new Token(t.issue(id, player, tokenTtl), Instant.now().plus(tokenTtl));
    }

    @GetMapping("/{id}")
    public Summary get(@PathVariable UUID id) {
        DuelStore.Row r = sessions.find(id).orElseThrow(() -> new DuelSessions.NotFound("no duel " + id));
        return new Summary(r.id(), r.status(), r.result(), r.answers());
    }

    /** The whole duel as saved, to replay elsewhere (YGO-228): {@link DuelSessions#log}. */
    @GetMapping("/{id}/log")
    public DuelSessions.Log log(@PathVariable UUID id) {
        return sessions.log(id);
    }

    /** One turn of a finished duel as {@code player} saw it (YGO-125): {@link DuelSessions#replay}. */
    @GetMapping("/{id}/replay")
    public tools.jackson.databind.JsonNode replay(@PathVariable UUID id, @org.springframework.web.bind.annotation.RequestParam int player,
                                                  @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") int turn,
                                                  @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean sealed) {
        return sessions.replay(id, player, turn, sealed);
    }

    @ExceptionHandler(DuelSessions.Busy.class)
    ResponseEntity<Map<String, String>> busy(DuelSessions.Busy e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "2").body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(DuelSessions.NotOver.class)
    ResponseEntity<Map<String, String>> notOver(DuelSessions.NotOver e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        sessions.delete(id);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(DuelSessions.NotFound.class)
    ResponseEntity<Map<String, String>> notFound(DuelSessions.NotFound e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badSpec(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
