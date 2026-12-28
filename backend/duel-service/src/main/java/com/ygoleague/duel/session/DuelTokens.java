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
 * Tokens that let a browser connect to one duel as one player, or as a spectator ({@link #SPECTATOR}, YGO-193): {@code base64url("duel:player:expiry:nonce").base64url(HMAC)}.
 * The league app asks for one (internal API) when the player opens the duel, and hands it to the browser; it's only
 * needed to connect, so it's short-lived, and a returning player gets a fresh one.
 * <p>
 * YGO-293: each connects once ({@link #claim}). A token sits in the socket's address, so in proxies' logs; reusable for
 * its ten minutes, one seen there was a seat at the duel.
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
    /** Nonces of tokens already used to connect, until they'd have expired anyway. */
    private final java.util.Map<String, Instant> used = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.security.SecureRandom random = new java.security.SecureRandom();

    /** {@code secret} is the service's shared secret; tokens use a key derived from it, not the secret itself. */
    public DuelTokens(String secret, Clock clock) {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("no secret");
        this.key = hmac(secret.getBytes(StandardCharsets.UTF_8), "duel-tokens".getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public String issue(UUID duel, int player, Duration ttl) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        String payload = duel + ":" + player + ":" + clock.instant().plus(ttl).getEpochSecond() + ":" + ENC.encodeToString(nonce);
        byte[] p = payload.getBytes(StandardCharsets.UTF_8);
        return ENC.encodeToString(p) + "." + ENC.encodeToString(hmac(key, p));
    }

    /**
     * The token's claims if it's genuine, not expired and not used before; it can't be used again. For connecting.
     */
    public Optional<Claims> claim(String token) {
        Optional<Claims> c = verify(token);
        if (c.isEmpty()) return c;
        Instant now = clock.instant();
        if (used.size() > 10_000) used.values().removeIf(expiry -> !now.isBefore(expiry));
        return used.putIfAbsent(token.substring(token.indexOf('.') + 1), c.get().expires()) == null ? c : Optional.empty();
    }

    /** The token's claims if it's genuine and not expired. */
    public Optional<Claims> verify(String token) {
        try {
            int dot = token == null ? -1 : token.indexOf('.');
            if (dot < 0) return Optional.empty();
            byte[] p = DEC.decode(token.substring(0, dot)), sig = DEC.decode(token.substring(dot + 1));
            if (!MessageDigest.isEqual(sig, hmac(key, p))) return Optional.empty();
            String[] f = new String(p, StandardCharsets.UTF_8).split(":");
            if (f.length != 4) return Optional.empty();   // one from before YGO-293 has no nonce: the browser gets a new one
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
