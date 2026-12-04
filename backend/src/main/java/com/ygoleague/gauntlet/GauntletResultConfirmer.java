package com.ygoleague.gauntlet;

import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Auto-confirms Gauntlet results nobody answered in time ({@link GauntletResults#autoConfirmDue}), like the league's
 * {@code ResultConfirmer}, and switched off by the same {@code app.results.auto-confirm.enabled=false}.
 */
@Component
@ConditionalOnProperty(name = "app.results.auto-confirm.enabled", havingValue = "true", matchIfMissing = true)
class GauntletResultConfirmer {

    private static final Logger log = LoggerFactory.getLogger(GauntletResultConfirmer.class);

    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "gauntlet-result-confirmer");
        t.setDaemon(true);
        return t;
    });

    GauntletResultConfirmer(GauntletResults results, @Value("${app.results.auto-confirm.tick-seconds:60}") long tickSeconds) {
        ticker.scheduleWithFixedDelay(() -> {
            try {
                int n = results.autoConfirmDue(Instant.now());
                if (n > 0) log.info("Auto-confirmed {} Gauntlet result(s)", n);
            } catch (RuntimeException e) {
                log.warn("Gauntlet result auto-confirm tick failed", e);   // keep ticking
            }
        }, tickSeconds, tickSeconds, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        ticker.shutdownNow();
    }
}
