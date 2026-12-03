package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.BundleRatings;
import com.ygoleague.gauntlet.ClaudeReviews;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Gauntlet bundle rating page (YGO-47): like {@link AdminCardRatingsController}, for bundles.
 * Bundles are addressed by name in the body or a query parameter (names have spaces and quotes).
 */
@RestController
@RequestMapping("/api/admin/bundle-ratings")
public class AdminBundleRatingsController {

    public record SetView(String name, List<BundleRatings.RatedBundle> bundles) {}

    public record RateRequest(String name, Integer tier) {}

    private final BundleRatings ratings;
    private final ClaudeReviews reviews;

    public AdminBundleRatingsController(BundleRatings ratings, ClaudeReviews reviews) {
        this.ratings = ratings;
        this.reviews = reviews;
    }

    /** Claude's bundle proposals and notes on every bundle (YGO-64), and the verdicts on them so far. */
    @GetMapping("/{set}/claude-pass")
    public ClaudeReviews.Pass claudePass(@PathVariable String set) {
        return reviews.pass(ClaudeReviews.BUNDLES, set);
    }

    /** A verdict on one bundle: {@code key} is its name (the review file's first column). */
    public record FeedbackRequest(String key, String verdict, String note) {}

    /** Records a verdict (agree, disagree or question) and/or a note on one bundle; neither clears it. Returns every verdict. */
    @PutMapping("/{set}/claude-pass/feedback")
    public Map<String, ClaudeReviews.Feedback> feedback(@PathVariable String set, @RequestBody FeedbackRequest body) {
        return reviews.save(ClaudeReviews.BUNDLES, set, body.key(), body.verdict(), body.note());
    }

    @GetMapping
    public List<BundleRatings.SetSummary> sets() {
        return ratings.sets();
    }

    @GetMapping("/{set}")
    public SetView set(@PathVariable String set) {
        return new SetView(set, ratings.bundles(set));
    }

    @PutMapping("/{set}/bundles")
    public BundleRatings.RatedBundle rate(@PathVariable String set, @RequestBody RateRequest body, @AuthenticationPrincipal CurrentUser admin) {
        return ratings.rate(set, body.name(), body.tier(), admin);
    }

    @DeleteMapping("/{set}/bundles")
    public BundleRatings.RatedBundle clear(@PathVariable String set, @RequestParam String name) {
        return ratings.clear(set, name);
    }

    /** The bundle ratings file, to save as {@code gauntlet/bundle-ratings/{set}.csv}. */
    @GetMapping(value = "/{set}/export.csv", produces = "text/csv")
    public ResponseEntity<String> export(@PathVariable String set) {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(set + ".csv").build().toString())
                .body(ratings.export(set));
    }
}
