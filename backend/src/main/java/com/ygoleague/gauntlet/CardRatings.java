package com.ygoleague.gauntlet;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Card value tiers for Gauntlet (YGO-44), read from {@code gauntlet/ratings/*.csv} at startup.
 *
 * <p>Tiers run from 1 (filler) to 6 (Forbidden on the format's list), rated within each kind of
 * card (monster, spell, trap, Extra Deck): 6 Forbidden, 5 Limited, 4 Semi-Limited, and 3 / 2 / 1
 * for unlimited cards (good, playable, filler). The file is edited by hand (Theo reviews the
 * {@code tier} column), so a bad row is logged and skipped rather than failing startup; a test
 * checks the committed files are clean. Cards are matched by passcode, so catalog renames don't
 * break a rating. Cards with no rating (e.g. newer than the rated pool) have no tier.
 */
@Component
public class CardRatings {

    public static final int MIN_TIER = 1;
    public static final int MAX_TIER = 6;

    private static final Logger log = LoggerFactory.getLogger(CardRatings.class);

    private final Map<Long, Integer> tiers;

    public CardRatings() throws IOException {
        this(new PathMatchingResourcePatternResolver().getResources("classpath*:gauntlet/ratings/*.csv"));
    }

    CardRatings(Resource[] files) throws IOException {
        Map<Long, Integer> all = new HashMap<>();
        for (Resource file : files) {
            try (InputStream in = file.getInputStream()) {
                Parsed parsed = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                parsed.problems().forEach(p -> log.warn("{}: {}", file.getFilename(), p));
                all.putAll(parsed.tiers());
            }
        }
        this.tiers = Map.copyOf(all);
        log.info("Gauntlet card ratings: {} cards", tiers.size());
    }

    /** The card's tier (1 to 6), or null when it isn't rated. */
    public Integer tier(long passcode) {
        return tiers.get(passcode);
    }

    public int size() {
        return tiers.size();
    }

    /** A ratings file's tiers by passcode, and the rows that couldn't be read. */
    public record Parsed(Map<Long, Integer> tiers, List<String> problems) {}

    /** Reads a ratings CSV: a header with at least {@code tier} and {@code passcode} columns. */
    public static Parsed parse(String csv) {
        List<List<String>> rows = rows(csv);
        Map<Long, Integer> tiers = new HashMap<>();
        List<String> problems = new ArrayList<>();
        if (rows.isEmpty()) return new Parsed(tiers, List.of("empty file"));
        List<String> header = rows.getFirst();
        int tierCol = header.indexOf("tier"), passcodeCol = header.indexOf("passcode"), nameCol = header.indexOf("name");
        if (tierCol < 0 || passcodeCol < 0) return new Parsed(tiers, List.of("header needs 'tier' and 'passcode' columns"));
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            String where = "line " + (i + 1) + (nameCol >= 0 && nameCol < row.size() ? " (" + row.get(nameCol) + ")" : "");
            try {
                long passcode = Long.parseLong(row.get(passcodeCol).trim());
                int tier = Integer.parseInt(row.get(tierCol).trim());
                if (tier < MIN_TIER || tier > MAX_TIER) {
                    problems.add(where + ": tier " + tier + " is not " + MIN_TIER + " to " + MAX_TIER);
                } else if (tiers.putIfAbsent(passcode, tier) != null) {
                    problems.add(where + ": passcode " + passcode + " is rated twice (the first row counts)");
                }
            } catch (RuntimeException e) {
                problems.add(where + ": can't read the tier or passcode");
            }
        }
        return new Parsed(tiers, problems);
    }

    /** RFC 4180 rows: commas, quoted fields with "" for a quote, and line breaks inside quotes. */
    static List<List<String>> rows(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < csv.length() && csv.charAt(i + 1) == '"') { field.append('"'); i++; }
                else if (c == '"') quoted = false;
                else field.append(c);
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString()); field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') i++;
                row.add(field.toString()); field.setLength(0);
                if (!(row.size() == 1 && row.getFirst().isEmpty())) rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); rows.add(row); }
        return rows;
    }
}
