package com.ygoleague.duels;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Counts games of matches against a person that ended while nobody had the match open (YGO-149): a match learns a
 * game's result when it's looked at, so without this a Gauntlet game both players closed the tab on would never be
 * recorded. Every minute, each match with a game on is brought up to date ({@link Matches#sweep}), and old matches
 * nobody plays are closed (YGO-205, {@link Matches#expire}). Off with
 * {@code app.duels.match-sweep.enabled=false} (tests that drive games themselves).
 */
@Component
@ConditionalOnProperty(name = "app.duels.match-sweep.enabled", havingValue = "true", matchIfMissing = true)
class MatchSweeper {

    private static final Logger log = LoggerFactory.getLogger(MatchSweeper.class);

    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "match-sweeper");
        t.setDaemon(true);
        return t;
    });

    MatchSweeper(Matches matches, GauntletBotDuels botDuels, @Value("${app.duels.match-sweep.tick-seconds:60}") long tickSeconds) {
        ticker.scheduleWithFixedDelay(() -> {
            try {
                botDuels.settle();   // YGO-212: games against a Gauntlet's bot, recorded as they end
                for (String code : matches.playing()) {
                    try {
                        matches.sweep(code);
                    } catch (RuntimeException e) {
                        log.warn("Couldn't bring match {} up to date", code, e);   // the next one still goes
                    }
                }
                for (String code : matches.stale()) {
                    try {
                        if (matches.expire(code)) log.info("Closed match {}: unaccepted or unplayed for too long", code);
                    } catch (RuntimeException e) {
                        log.warn("Couldn't close match {}", code, e);
                    }
                }
            } catch (RuntimeException e) {
                log.warn("Match sweep failed", e);   // keep ticking
            }
        }, tickSeconds, tickSeconds, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        ticker.shutdownNow();
    }
}
