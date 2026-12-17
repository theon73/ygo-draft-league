package com.ygoleague.gauntlet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the card-power sim measured for each card (YGO-207, YGO-211; {@code docs/card-power.md}): read from
 * {@code gauntlet/card-power/*.csv}, the duel service's {@code cardPower} report copied in. The Gauntlet bot (YGO-212)
 * drafts by it: a card the sim flagged counts at its suggested tier, and the shrunk improvement when drawn breaks ties.
 * A pool with no file has no measurements; the bot then goes by tiers and synergy alone.
 */
@Component
public class MeasuredPower {

    private static final Logger log = LoggerFactory.getLogger(MeasuredPower.class);

    /**
     * One card's measurement: {@code suggested} the tier its win rate when drawn points to, which counts only when
     * {@code flagged} (strong evidence, tiers 1 to 3); {@code shrunk} its improvement when drawn, shrunk toward its tier.
     */
    public record Power(int suggested, boolean flagged, double shrunk) {}

    private final Map<Long, Power> byPasscode;

    @org.springframework.beans.factory.annotation.Autowired
    MeasuredPower(@Value("${app.gauntlet.card-power:classpath*:gauntlet/card-power/*.csv}") String location) throws IOException {
        Map<Long, Power> all = new HashMap<>();
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            try (InputStream in = file.getInputStream()) {
                all.putAll(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        byPasscode = Collections.unmodifiableMap(all);
        log.info("Gauntlet measured card power: {} cards", byPasscode.size());
    }

    /** Built from measurements given directly (tests). */
    MeasuredPower(Map<Long, Power> powers) {
        byPasscode = Map.copyOf(powers);
    }

    /** The card's measurement, or null when the sim didn't measure it. */
    public Power of(long passcode) {
        return byPasscode.get(passcode);
    }

    /**
     * The card-power CSV ({@code passcode, ..., suggested, flagged, ..., shrunk, ...}); rows that don't parse are
     * skipped.
     */
    static Map<Long, Power> parse(String csv) {
        List<List<String>> rows = CardRatings.rows(csv);
        Map<Long, Power> out = new HashMap<>();
        if (rows.isEmpty()) return out;
        List<String> header = rows.getFirst();
        int passcode = header.indexOf("passcode"), suggested = header.indexOf("suggested"), flagged = header.indexOf("flagged"),
                shrunk = header.indexOf("shrunk");
        if (passcode < 0 || suggested < 0 || flagged < 0 || shrunk < 0) return out;
        for (List<String> row : rows.subList(1, rows.size())) {
            try {
                out.put(Long.parseLong(row.get(passcode).trim()), new Power(Integer.parseInt(row.get(suggested).trim()),
                        !row.get(flagged).isBlank(), Double.parseDouble(row.get(shrunk).trim())));
            } catch (RuntimeException e) {
                // a short or malformed row: not measured
            }
        }
        return out;
    }
}
