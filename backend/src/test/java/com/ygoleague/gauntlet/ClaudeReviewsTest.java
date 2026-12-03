package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Reviewing Claude's passes (YGO-61, two passes since YGO-64): the review files and the verdict files. */
class ClaudeReviewsTest {

    @TempDir
    Path dir;
    Path unlocks, bundles;
    ClaudeReviews reviews;

    @BeforeEach
    void setUp() throws Exception {
        unlocks = dir.resolve("unlock-review.csv");
        bundles = dir.resolve("bundle-review.csv");
        Files.writeString(unlocks, """
                card,kind,tier,group,action,rule,confidence,reason,bundle_idea
                Thousand Knives,Spell,1,Dark Magician,raise,any of Dark Magician -> tier 3,sure,"Theo's example, with a comma",
                \"Spirit Message \"\"A\"\"\",Spell,1,Small groups (1),none,,sure,Bundles only,
                """);
        Files.writeString(bundles, """
                bundle,source,tier,confidence,reason
                Neo Bubbleman,Claude (new),1,judgment,Bubbleman and Metamorphosis bring out Neo Bubbleman
                """);
        reviews = new ClaudeReviews(Map.of(ClaudeReviews.UNLOCKS, unlocks, ClaudeReviews.BUNDLES, bundles), dir.resolve("feedback"),
                Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void readsEachRowAsItsColumnsInFileOrder() {
        var pass = reviews.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03");
        assertEquals(2, pass.rows().size());
        var knives = pass.rows().getFirst();
        assertEquals("Thousand Knives", knives.get("card"));
        assertEquals("any of Dark Magician -> tier 3", knives.get("rule"));
        assertEquals("Theo's example, with a comma", knives.get("reason"));
        assertEquals("", knives.get("bundle_idea"));
        assertEquals("Spirit Message \"A\"", pass.rows().get(1).get("card"));
        assertTrue(pass.feedback().isEmpty(), "no verdicts before the first one");
        assertEquals("Neo Bubbleman", reviews.pass(ClaudeReviews.BUNDLES, "tcg-2008-03").rows().getFirst().get("bundle"));
    }

    @Test
    void savesVerdictsAndNotesAndReadsThemBack() {
        reviews.save(ClaudeReviews.UNLOCKS, "tcg-2008-03", "Thousand Knives", "Disagree", "  should be 2  ");
        var saved = reviews.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03").feedback().get("Thousand Knives");
        assertEquals("disagree", saved.verdict());
        assertEquals("should be 2", saved.note());
        assertEquals("2026-12-02T10:00:00Z", saved.at());
        assertTrue(Files.exists(dir.resolve("feedback/tcg-2008-03.json")), "the unlock pass keeps YGO-61's file name");

        // A note alone is allowed (a question without a verdict yet), and no verdict and no note clears it.
        reviews.save(ClaudeReviews.UNLOCKS, "tcg-2008-03", "Spirit Message \"A\"", null, "why not locked?");
        assertNull(reviews.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03").feedback().get("Spirit Message \"A\"").verdict());
        reviews.save(ClaudeReviews.UNLOCKS, "tcg-2008-03", "Thousand Knives", "", " ");
        assertFalse(reviews.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03").feedback().containsKey("Thousand Knives"));
    }

    @Test
    void verdictsAreKeptPerSetAndPass() {
        reviews.save(ClaudeReviews.UNLOCKS, "tcg-2008-03", "Thousand Knives", "agree", null);
        reviews.save(ClaudeReviews.BUNDLES, "tcg-2008-03", "Neo Bubbleman", "question", "Premium version?");
        assertTrue(reviews.pass(ClaudeReviews.UNLOCKS, "other-set").feedback().isEmpty());
        assertEquals(1, reviews.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03").feedback().size());
        assertEquals("question", reviews.pass(ClaudeReviews.BUNDLES, "tcg-2008-03").feedback().get("Neo Bubbleman").verdict());
        assertTrue(Files.exists(dir.resolve("feedback/tcg-2008-03-bundles.json")));
    }

    @Test
    void refusesUnknownVerdictsKeysPassesAndSetNames() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> reviews.save(ClaudeReviews.UNLOCKS, "tcg-2008-03", "Thousand Knives", "maybe", null)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> reviews.save(ClaudeReviews.UNLOCKS, "tcg-2008-03", "Pot of Greed", "agree", null)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> reviews.save(ClaudeReviews.BUNDLES, "tcg-2008-03", "Thousand Knives", "agree", null)).getStatusCode(), "keys are per pass");
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> reviews.save(ClaudeReviews.UNLOCKS, "../escape", "Thousand Knives", "agree", null)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> reviews.pass("decks", "tcg-2008-03")).getStatusCode());
    }

    @Test
    void theDefaultRelativeSettingsReadTheRealReviewFiles() {
        // application.yml's defaults, as Spring hands them over: strings relative to backend/ (where tests run).
        var real = new ClaudeReviews("../docs/unlock-review.csv", "../docs/bundle-review.csv", dir.resolve("feedback").toString());
        var rows = real.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03").rows();
        assertTrue(rows.size() > 1000, "every decision of the YGO-60 pass");
        assertTrue(rows.stream().allMatch(r -> !r.get("card").isEmpty() && !r.get("confidence").isEmpty()));
        var bundleRows = real.pass(ClaudeReviews.BUNDLES, "tcg-2008-03").rows();
        assertTrue(bundleRows.size() > 200, "every bundle");
        assertTrue(bundleRows.stream().allMatch(r -> !r.get("bundle").isEmpty() && !r.get("source").isEmpty()));
    }

    @Test
    void noReviewFileIsA404() throws Exception {
        Files.delete(unlocks);
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> reviews.pass(ClaudeReviews.UNLOCKS, "tcg-2008-03")).getStatusCode());
    }
}
