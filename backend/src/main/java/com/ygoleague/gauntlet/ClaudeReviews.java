package com.ygoleague.gauntlet;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reviewing Claude's passes (YGO-61, generalized in YGO-64): a pass is a review file of Claude's decisions (one CSV
 * row each, keyed by its first column) and the reviewer's verdict on each one (agree, disagree or question, with an
 * optional note). Two passes: {@code unlocks} ({@code docs/unlock-review.csv}, one row per card) and {@code bundles}
 * ({@code docs/bundle-review.csv}, one row per bundle).
 *
 * <p>Deliberately not in the database: the verdicts are throwaway review state for one person on one machine, kept
 * as one JSON file per set and pass under {@code app.gauntlet.review-feedback-dir} (gitignored, beside the card
 * image cache), where Claude reads them back once the review is done. Fixes themselves still go through the rating
 * and workshop endpoints like any other edit.
 */
@Component
public class ClaudeReviews {

    public static final String UNLOCKS = "unlocks";
    public static final String BUNDLES = "bundles";
    public static final Set<String> VERDICTS = Set.of("agree", "disagree", "question");
    private static final Pattern SET_NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final int MAX_NOTE = 2000;

    /** A verdict on one decision; {@code at} is when it was last changed (ISO-8601). */
    public record Feedback(String verdict, String note, String at) {}

    /** Every decision, in the file's order, as column → cell (the first column is the key), and the verdicts so far by key. */
    public record Pass(List<Map<String, String>> rows, Map<String, Feedback> feedback) {}

    private final Map<String, Path> reviewFiles;
    private final Path feedbackDir;
    private final Clock clock;
    private final ObjectMapper json = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    /**
     * Strings, not {@code Path}s: Spring's {@code Path} conversion resolves a relative value against the servlet
     * context under Tomcat, which rejects {@code ../docs/...}. These are plain files relative to the working
     * directory ({@code backend/}).
     */
    @Autowired
    public ClaudeReviews(@Value("${app.gauntlet.unlock-review-file}") String unlockReviewFile,
                         @Value("${app.gauntlet.bundle-review-file}") String bundleReviewFile,
                         @Value("${app.gauntlet.review-feedback-dir}") String feedbackDir) {
        this(Map.of(UNLOCKS, Path.of(unlockReviewFile), BUNDLES, Path.of(bundleReviewFile)), Path.of(feedbackDir), Clock.systemUTC());
    }

    ClaudeReviews(Map<String, Path> reviewFiles, Path feedbackDir, Clock clock) {
        this.reviewFiles = Map.copyOf(reviewFiles);
        this.feedbackDir = feedbackDir;
        this.clock = clock;
    }

    /** The decisions and the verdicts for {@code set} in pass {@code kind}. 404 for an unknown pass or a missing review file. */
    public Pass pass(String kind, String set) {
        return new Pass(rows(kind), load(feedbackFile(kind, set)));
    }

    /**
     * Records (or, with no verdict and no note, clears) the verdict on the decision keyed {@code key}, and returns
     * every verdict. The key must be one of the review file's.
     */
    public synchronized Map<String, Feedback> save(String kind, String set, String key, String verdict, String note) {
        Path file = feedbackFile(kind, set);
        String v = verdict == null || verdict.isBlank() ? null : verdict.strip().toLowerCase();
        String n = note == null || note.isBlank() ? null : note.strip();
        if (v != null && !VERDICTS.contains(v)) throw bad("A verdict is agree, disagree or question");
        if (n != null && n.length() > MAX_NOTE) throw bad("A note is at most " + MAX_NOTE + " characters");
        List<Map<String, String>> rows = rows(kind);
        if (key == null || rows.stream().noneMatch(r -> key.equals(r.values().iterator().next()))) throw bad("There's no decision about " + key);
        Map<String, Feedback> all = load(file);
        if (v == null && n == null) all.remove(key);
        else all.put(key, new Feedback(v, n, Instant.now(clock).toString()));
        write(file, all);
        return all;
    }

    private Path reviewFile(String kind) {
        Path p = reviewFiles.get(kind);
        if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No review called " + kind);
        return p;
    }

    private List<Map<String, String>> rows(String kind) {
        Path reviewFile = reviewFile(kind);
        if (!Files.isRegularFile(reviewFile)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There's no " + kind + " review file");
        List<List<String>> rows;
        try {
            rows = CardRatings.rows(Files.readString(reviewFile, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (rows.isEmpty()) return List.of();
        List<String> header = rows.getFirst();
        List<Map<String, String>> out = new ArrayList<>();
        for (List<String> r : rows.subList(1, rows.size())) {
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) row.put(header.get(i), i < r.size() ? r.get(i) : "");
            out.add(row);
        }
        return out;
    }

    /** One file per set and pass; the unlock pass keeps YGO-61's name ({@code <set>.json}) so earlier verdicts still read. */
    private Path feedbackFile(String kind, String set) {
        reviewFile(kind);
        if (set == null || !SET_NAME.matcher(set).matches()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No rating set " + set);
        return feedbackDir.resolve(kind.equals(UNLOCKS) ? set + ".json" : set + "-" + kind + ".json");
    }

    private Map<String, Feedback> load(Path file) {
        if (!Files.isRegularFile(file)) return new TreeMap<>();
        return new TreeMap<>(json.readValue(file.toFile(), new TypeReference<Map<String, Feedback>>() {}));
    }

    /** Written to a temporary file and moved into place, so a crash never leaves half a file. */
    private void write(Path file, Map<String, Feedback> all) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(tmp.toFile(), all);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
