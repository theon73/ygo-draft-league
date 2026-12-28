package com.ygoleague.duels;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The duel service's internal API (its README, "Sessions"), over Railway's private network: start a duel, get a
 * player's socket token, read the result. Authenticated with the shared secret ({@code DUEL_SERVICE_SECRET}).
 * <p>
 * Without {@code DUEL_SERVICE_URL} every call answers 503: the site runs without duels.
 */
@Component
public class DuelServiceClient {

    public record Created(UUID id) {}

    public record Token(String token, Instant expiresAt) {}

    public record Summary(UUID id, String status, DuelResult result, int answers) {}

    /** {@code spectator}: a spectator's token (YGO-193), for no player. */
    private record TokenRequest(Integer player, Boolean spectator) {}

    private final RestClient http;
    private final boolean configured;

    public DuelServiceClient(@Value("${app.duels.url:}") String url, @Value("${app.duels.secret:}") String secret) {
        this.configured = !url.isBlank() && !secret.isBlank();
        HttpClient jdk = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdk);
        factory.setReadTimeout(Duration.ofSeconds(30));   // starting a duel loads the engine once, then is quick
        this.http = RestClient.builder().requestFactory(factory).baseUrl(configured ? url : "http://unset")
                .defaultHeader("Authorization", "Bearer " + secret).build();
    }

    /** A card's support in the engine (YGO-132): {@code playable} (data and script), {@code tested} (in a tested pool). */
    public record CardSupport(int passcode, boolean playable, boolean tested) {}

    public record Support(List<CardSupport> cards, List<String> testedPools) {}

    /** Which of these cards (catalog passcodes) the engine can play, and which are in a tested pool. */
    public Support support(java.util.Collection<Integer> passcodes) {
        return call(() -> http.post().uri("/internal/cards/support").contentType(MediaType.APPLICATION_JSON)
                .body(java.util.Map.of("passcodes", List.copyOf(passcodes))).retrieve().body(Support.class));
    }

    /** A bot game plan the duel service has (YGO-152): its id, name and what it knows. */
    /** {@code kind} (YGO-153): "general" or "deck"; null from a duel service before it (treated as "deck"). */
    public record Plan(String id, String name, String description, String kind) {}

    public List<Plan> plans() {
        return call(() -> http.get().uri("/internal/plans").retrieve().body(new org.springframework.core.ParameterizedTypeReference<List<Plan>>() {}));
    }

    public boolean configured() {
        return configured;
    }

    /** Starts a duel; 400 (with the duel service's reason) if the spec can't be played. */
    public UUID start(DuelSpec spec) {
        return call(() -> http.post().uri("/internal/duels").contentType(MediaType.APPLICATION_JSON).body(spec)
                .retrieve().onStatus(HttpStatus.BAD_REQUEST::equals, (req, res) -> {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, new String(res.getBody().readAllBytes()));
                }).body(Created.class)).id();
    }

    public Token token(UUID duel, int player) {
        return call(() -> http.post().uri("/internal/duels/{id}/tokens", duel).contentType(MediaType.APPLICATION_JSON)
                .body(new TokenRequest(player, null)).retrieve().body(Token.class));
    }

    /** A token for a spectator's socket (YGO-193): they're sent the duel as neither player sees it, and can't play. */
    public Token spectatorToken(UUID duel) {
        return call(() -> http.post().uri("/internal/duels/{id}/tokens", duel).contentType(MediaType.APPLICATION_JSON)
                .body(new TokenRequest(null, true)).retrieve().body(Token.class));
    }

    public Summary get(UUID duel) {
        return call(() -> http.get().uri("/internal/duels/{id}", duel).retrieve().body(Summary.class));
    }

    /**
     * One turn of a finished duel as {@code player} saw it (YGO-125), as the duel service's JSON: {@code {"turns",
     * "turn", "steps"}}. 409 for a duel that isn't over. {@code sealed} (YGO-291): only what the player saw live, and only
     * their own deck listed.
     */
    public String replay(UUID duel, int player, int turn, boolean sealed) {
        return call(() -> http.get().uri("/internal/duels/{id}/replay?player={p}&turn={t}&sealed={s}", duel, player, turn, sealed).retrieve()
                .onStatus(HttpStatus.CONFLICT::equals, (req, res) -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This duel can't be replayed until it's over");
                })
                .onStatus(HttpStatus.SERVICE_UNAVAILABLE::equals, (req, res) -> {   // YGO-293: a few replays at once
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Replays are busy: try again in a moment");
                }).body(String.class));
    }

    /**
     * A duel's whole record as the duel service's JSON (YGO-228, the admin export): {@code {"id", "status", "result",
     * "spec", "answers": [{"seq", "player", "answer"}]}}, each answer base64. Null when the duel service has no such duel
     * (deleted by its players).
     */
    public String log(UUID duel) {
        return call(() -> {
            var response = http.get().uri("/internal/duels/{id}/log", duel).retrieve()
                    .onStatus(HttpStatus.NOT_FOUND::equals, (req, res) -> {}).toEntity(String.class);
            return response.getStatusCode().value() == 404 ? null : response.getBody();
        });
    }

    /** Erases the duel and its saved answers on the duel service. Already gone is fine. */
    public void delete(UUID duel) {
        call(() -> http.delete().uri("/internal/duels/{id}", duel).retrieve()
                .onStatus(HttpStatus.NOT_FOUND::equals, (req, res) -> {})
                .toBodilessEntity());
    }

    private <T> T call(java.util.function.Supplier<T> request) {
        if (!configured) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        try {
            return request.get();
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The duel service didn't answer", e);
        }
    }
}
