package com.ygoleague.api.admin;

import com.ygoleague.gauntlet.CardReview;
import com.ygoleague.gauntlet.ClaudeReviews;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The card review page (YGO-55), site admins only (all of {@code /api/admin}). Edits go through the rating and workshop endpoints. */
@RestController
@RequestMapping("/api/admin/card-review")
public class AdminCardReviewController {

    private final CardReview review;
    private final ClaudeReviews reviews;

    public AdminCardReviewController(CardReview review, ClaudeReviews reviews) {
        this.review = review;
        this.reviews = reviews;
    }

    /** Claude's unlock-rule decisions (YGO-60) and the verdicts on them so far (YGO-61). */
    @GetMapping("/{set}/claude-pass")
    public ClaudeReviews.Pass claudePass(@PathVariable String set) {
        return reviews.pass(ClaudeReviews.UNLOCKS, set);
    }

    /** A verdict on one decision: {@code key} is its card (the review file's first column). */
    public record FeedbackRequest(String key, String verdict, String note) {}

    /** Records a verdict (agree, disagree or question) and/or a note on one decision; neither clears it. Returns every verdict. */
    @PutMapping("/{set}/claude-pass/feedback")
    public Map<String, ClaudeReviews.Feedback> feedback(@PathVariable String set, @RequestBody FeedbackRequest body) {
        return reviews.save(ClaudeReviews.UNLOCKS, set, body.key(), body.verdict(), body.note());
    }

    /** Every card in the set in queue order: related cards together. */
    @GetMapping("/{set}/order")
    public List<CardReview.QueueCard> order(@PathVariable String set) {
        return review.order(set);
    }

    /** The ratings CSV, bundles YAML and unlock rules YAML, zipped at their paths under backend/src/main/resources. */
    @GetMapping(value = "/{set}/export.zip", produces = "application/zip")
    public ResponseEntity<byte[]> export(@PathVariable String set) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(set + "-review.zip").build().toString())
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(review.export(set));
    }
}
