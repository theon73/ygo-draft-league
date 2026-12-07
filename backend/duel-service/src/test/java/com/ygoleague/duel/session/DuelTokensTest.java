package com.ygoleague.duel.session;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DuelTokensTest {

    static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
    static final UUID DUEL = UUID.fromString("7d1f3c2a-0000-4000-8000-000000000110");

    final DuelTokens tokens = new DuelTokens("s3cret", Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void aTokenNamesItsDuelAndPlayer() {
        DuelTokens.Claims c = tokens.verify(tokens.issue(DUEL, 1, Duration.ofMinutes(10))).orElseThrow();
        assertThat(c.duel()).isEqualTo(DUEL);
        assertThat(c.player()).isEqualTo(1);
        assertThat(c.expires()).isEqualTo(NOW.plusSeconds(600));
    }

    @Test
    void refusesExpiredForgedAndForeignTokens() {
        String token = tokens.issue(DUEL, 0, Duration.ofMinutes(10));
        DuelTokens later = new DuelTokens("s3cret", Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC));
        assertThat(later.verify(token)).isEmpty();

        // Claim player 1 with player 0's signature.
        String[] parts = token.split("\\.");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(parts[0])).replace(":0:", ":1:");
        String forged = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes()) + "." + parts[1];
        assertThat(tokens.verify(forged)).isEmpty();

        assertThat(new DuelTokens("other", Clock.fixed(NOW, ZoneOffset.UTC)).verify(token)).isEmpty();
        assertThat(tokens.verify(null)).isEmpty();
        assertThat(tokens.verify("garbage")).isEmpty();
        assertThat(tokens.verify("a.b")).isEmpty();
    }
}
