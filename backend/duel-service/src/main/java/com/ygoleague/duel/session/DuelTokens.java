package com.ygoleague.duel.session;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Tokens that let a browser connect to one duel as one player, or as a spectator ({@link #SPECTATOR}, YGO-193): {@code base64url("duel:player:expiry").base64url(HMAC)}.
 * The league app asks for one (internal API) when the player opens the duel, and hands it to the browser; it's only
 * needed to connect, so it's short-lived, and a returning player gets a fresh one.
 */
public final class DuelTokens {

    /** {@code player}: 0 or 1, or {@link #SPECTATOR} for someone watching (YGO-193). */
    public record Claims(UUID duel, int player, Instant expires) {
        public boolean spectator() {
            return player == SPECTATOR;
        }
    }

    /** The player of a spectator's token (YGO-193): they watch, from no seat. */
    public static final int SPECTATOR = -1;

    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final byte[] key;
    private final Clock clock;

    /** {@code secret} is the service's shared secret; tokens use a key derived from it, not the secret itself. */
    public DuelTokens(String secret, Clock clock) {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("no secret");
        this.key = hmac(secret.getBytes(StandardCharsets.UTF_8), "duel-tokens".getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public String issue(UUID duel, int player, Duration ttl) {
        String payload = duel + ":" + player + ":" + clock.instant().plus(ttl).getEpochSecond();
        byte[] p = payload.getBytes(StandardCharsets.UTF_8);
        return ENC.encodeToString(p) + "." + ENC.encodeToString(hmac(key, p));
    }

    /** The token's claims if it's genuine and not expired. */
    public Optional<Claims> verify(String token) {
        try {
            int dot = token == null ? -1 : token.indexOf('.');
            if (dot < 0) return Optional.empty();
            byte[] p = DEC.decode(token.substring(0, dot)), sig = DEC.decode(token.substring(dot + 1));
            if (!MessageDigest.isEqual(sig, hmac(key, p))) return Optional.empty();
            String[] f = new String(p, StandardCharsets.UTF_8).split(":");
            Instant expires = Instant.ofEpochSecond(Long.parseLong(f[2]));
            if (!clock.instant().isBefore(expires)) return Optional.empty();
            return Optional.of(new Claims(UUID.fromString(f[0]), Integer.parseInt(f[1]), expires));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
