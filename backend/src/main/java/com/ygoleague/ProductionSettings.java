package com.ygoleague;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Under the {@code prod} profile, refuses to start unless every required environment variable is set (YGO-87),
 * and names the missing ones. It runs before any bean is created: without it, a missing {@code DB_URL} surfaces as
 * a confusing {@code 'url' must start with "jdbc"} from the connection pool, and a missing Google client id would
 * start the app with the literal text {@code ${GOOGLE_CLIENT_ID}} as its id.
 */
final class ProductionSettings implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

    /** Property, and the environment variable application-prod.yml takes it from. */
    static final Map<String, String> REQUIRED = new LinkedHashMap<>();
    static {
        REQUIRED.put("spring.datasource.url", "DB_URL");
        REQUIRED.put("spring.datasource.username", "DB_USER");
        REQUIRED.put("spring.datasource.password", "DB_PASSWORD");
        REQUIRED.put("app.auth.google.client-id", "GOOGLE_CLIENT_ID");
        REQUIRED.put("app.auth.google.client-secret", "GOOGLE_CLIENT_SECRET");
        REQUIRED.put("app.images.r2.endpoint", "R2_ENDPOINT");
        REQUIRED.put("app.images.r2.bucket", "R2_BUCKET");
        REQUIRED.put("app.images.r2.access-key-id", "R2_ACCESS_KEY_ID");
        REQUIRED.put("app.images.r2.secret-access-key", "R2_SECRET_ACCESS_KEY");
    }

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        ConfigurableEnvironment env = event.getEnvironment();
        if (!env.matchesProfiles("prod")) return;
        // Raw values: getProperty would throw on the first unresolvable placeholder instead of listing them all.
        check(key -> {
            try {
                return env.getProperty(key);
            } catch (IllegalArgumentException unresolvable) {
                return null;
            }
        });
    }

    static void check(UnaryOperator<String> property) {
        List<String> missing = new ArrayList<>();
        REQUIRED.forEach((key, variable) -> {
            String value = property.apply(key);
            if (value == null || value.isBlank() || value.contains("${")) missing.add(variable);
        });
        if (!missing.isEmpty()) {
            throw new IllegalStateException("The 'prod' profile needs these environment variables set: "
                    + String.join(", ", missing) + " (see application-prod.yml)");
        }
    }
}
