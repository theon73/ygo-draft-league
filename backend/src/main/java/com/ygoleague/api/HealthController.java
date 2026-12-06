package com.ygoleague.api;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight ping for the frontend. Actuator's /actuator/health covers DB checks.
 *
 * <p>{@code commit} is the git commit this backend was built from, so the production smoke test
 * ({@code scripts/smoke-test.sh}, YGO-101) can wait until a merge is actually live. Railway sets
 * {@code RAILWAY_GIT_COMMIT_SHA} on deploys from GitHub; elsewhere it's absent and so is the field.
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final String commit;

    public HealthController(@Value("${RAILWAY_GIT_COMMIT_SHA:}") String commit) {
        this.commit = commit;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("time", Instant.now().toString());
        if (!commit.isBlank()) body.put("commit", commit);
        return body;
    }
}
