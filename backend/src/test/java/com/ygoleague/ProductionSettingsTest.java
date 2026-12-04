package com.ygoleague;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ProductionSettingsTest {

    private static Map<String, String> complete() {
        Map<String, String> p = new HashMap<>();
        p.put("spring.datasource.url", "jdbc:postgresql://db.internal:5432/ygo");
        p.put("spring.datasource.username", "ygo");
        p.put("spring.datasource.password", "secret");
        p.put("app.auth.google.client-id", "123.apps.googleusercontent.com");
        p.put("app.auth.google.client-secret", "shh");
        p.put("app.images.r2.endpoint", "https://abc123.r2.cloudflarestorage.com");
        p.put("app.images.r2.bucket", "card-images");
        p.put("app.images.r2.access-key-id", "key");
        p.put("app.images.r2.secret-access-key", "secret");
        return p;
    }

    @Test
    void everythingSetStarts() {
        assertThatCode(() -> ProductionSettings.check(complete()::get)).doesNotThrowAnyException();
    }

    @Test
    void namesEveryMissingVariable() {
        Map<String, String> p = complete();
        p.remove("spring.datasource.url");                       // not set at all
        p.put("app.auth.google.client-id", "${GOOGLE_CLIENT_ID}"); // placeholder left unresolved
        p.put("app.auth.google.client-secret", " ");             // blank

        assertThatThrownBy(() -> ProductionSettings.check(p::get))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL, GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET")
                .hasMessageNotContaining("DB_USER");
    }
}
