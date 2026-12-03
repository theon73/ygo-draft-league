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
 * Walking Claude's unlock-rule pass (YGO-61): the decisions in {@code docs/unlock-review.csv} (YGO-60), and the
 * reviewer's verdict on each one (agree, disagree or question, with an optional note).
 *
 * <p>Deliberately not in the database: the verdicts are throwaway review state for one person on one machine, kept
 * as one JSON file per set under {@code app.gauntlet.review-feedback-dir} (gitignored, beside the card image
 * cache), where Claude reads them back once the review is done. Fixes themselves still go through the rating and
 * workshop endpoints like any other edit.
 */
@Component
public class UnlockReviewFeedback {

    public static final Set<String> VERDICTS = Set.of("agree", "disagree", "question");
    private static final Pattern SET_NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final int MAX_NOTE = 2000;

    /** One decision from the review file, as written (tier as text, empty cells as ""). */
    public record Row(String card, String kind, String tier, String group, String action, String rule,
                      String confidence, String reason, String bundleIdea) {}

    /** A verdict on one card; {@code at} is when it was last changed (ISO-8601). */
    public record Feedback(String verdict, String note, String at) {}

    /** Every decision, in the file's order, and the verdicts so far by card name. */
    public record Pass(List<Row> rows, Map<String, Feedback> feedback) {}

    private final Path reviewFile;
    private final Path feedbackDir;
    private final Clock clock;
    private final ObjectMapper json = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    /**
     * Strings, not {@code Path}s: Spring's {@code Path} conversion resolves a relative value against the servlet
     * context under Tomcat, which rejects {@code ../docs/...}. These are plain files relative to the working
     * directory ({@code backend/}).
     */
    @Autowired
    public UnlockReviewFeedback(@Value("${app.gauntlet.unlock-review-file}") String reviewFile,
                                @Value("${app.gauntlet.review-feedback-dir}") String feedbackDir) {
        this(Path.of(reviewFile), Path.of(feedbackDir), Clock.systemUTC());
    }

    UnlockReviewFeedback(Path reviewFile, Path feedbackDir, Clock clock) {
        this.reviewFile = reviewFile;
        this.feedbackDir = feedbackDir;
        this.clock = clock;
    }

    /** The decisions and the verdicts for {@code set}. 404 when there's no review file. */
    public Pass pass(String set) {
        return new Pass(rows(), load(feedbackFile(set)));
    }

    /**
     * Records (or, with no verdict and no note, clears) the verdict on {@code card}, and returns every verdict.
     * The card must be one of the review file's decisions.
     */
    public synchronized Map<String, Feedback> save(String set, String card, String verdict, String note) {
        Path file = feedbackFile(set);
        String v = verdict == null || verdict.isBlank() ? null : verdict.strip().toLowerCase();
        String n = note == null || note.isBlank() ? null : note.strip();
        if (v != null && !VERDICTS.contains(v)) throw bad("A verdict is agree, disagree or question");
        if (n != null && n.length() > MAX_NOTE) throw bad("A note is at most " + MAX_NOTE + " characters");
        if (card == null || rows().stream().noneMatch(r -> r.card().equals(card))) throw bad("There's no decision about " + card);
        Map<String, Feedback> all = load(file);
        if (v == null && n == null) all.remove(card);
        else all.put(card, new Feedback(v, n, Instant.now(clock).toString()));
        write(file, all);
        return all;
    }

    private List<Row> rows() {
        if (!Files.isRegularFile(reviewFile)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There's no unlock review file");
        List<List<String>> rows;
        try {
            rows = CardRatings.rows(Files.readString(reviewFile, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (rows.isEmpty()) return List.of();
        List<String> header = rows.getFirst();
        List<Row> out = new ArrayList<>();
        for (List<String> r : rows.subList(1, rows.size())) {
            out.add(new Row(cell(header, r, "card"), cell(header, r, "kind"), cell(header, r, "tier"), cell(header, r, "group"),
                    cell(header, r, "action"), cell(header, r, "rule"), cell(header, r, "confidence"), cell(header, r, "reason"),
                    cell(header, r, "bundle_idea")));
        }
        return out;
    }

    private static String cell(List<String> header, List<String> row, String column) {
        int i = header.indexOf(column);
        return i >= 0 && i < row.size() ? row.get(i) : "";
    }

    private Path feedbackFile(String set) {
        if (set == null || !SET_NAME.matcher(set).matches()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No rating set " + set);
        return feedbackDir.resolve(set + ".json");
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
