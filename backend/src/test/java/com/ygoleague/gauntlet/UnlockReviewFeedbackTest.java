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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class UnlockReviewFeedbackTest {

    @TempDir
    Path dir;
    Path review;
    UnlockReviewFeedback feedback;

    @BeforeEach
    void setUp() throws Exception {
        review = dir.resolve("unlock-review.csv");
        Files.writeString(review, """
                card,kind,tier,group,action,rule,confidence,reason,bundle_idea
                Thousand Knives,Spell,1,Dark Magician,raise,any of Dark Magician -> tier 3,sure,"Theo's example, with a comma",
                Spirit Message "A",Spell,1,Small groups (1),none,,sure,Bundles only,
                """.replace("Spirit Message \"A\"", "\"Spirit Message \"\"A\"\"\""));
        feedback = new UnlockReviewFeedback(review, dir.resolve("feedback"), Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void readsTheDecisionsInFileOrderWithQuotedCells() {
        var pass = feedback.pass("tcg-2008-03");
        assertEquals(2, pass.rows().size());
        var knives = pass.rows().getFirst();
        assertEquals("Thousand Knives", knives.card());
        assertEquals("any of Dark Magician -> tier 3", knives.rule());
        assertEquals("Theo's example, with a comma", knives.reason());
        assertEquals("", knives.bundleIdea());
        assertEquals("Spirit Message \"A\"", pass.rows().get(1).card());
        assertTrue(pass.feedback().isEmpty(), "no verdicts before the first one");
    }

    @Test
    void savesVerdictsAndNotesAndReadsThemBack() {
        feedback.save("tcg-2008-03", "Thousand Knives", "Disagree", "  should be 2  ");
        var saved = feedback.pass("tcg-2008-03").feedback().get("Thousand Knives");
        assertEquals("disagree", saved.verdict());
        assertEquals("should be 2", saved.note());
        assertEquals("2026-12-02T10:00:00Z", saved.at());
        assertTrue(Files.exists(dir.resolve("feedback/tcg-2008-03.json")));

        // A note alone is allowed (a question without a verdict yet), and no verdict and no note clears it.
        feedback.save("tcg-2008-03", "Spirit Message \"A\"", null, "why not locked?");
        assertNull(feedback.pass("tcg-2008-03").feedback().get("Spirit Message \"A\"").verdict());
        feedback.save("tcg-2008-03", "Thousand Knives", "", " ");
        assertFalse(feedback.pass("tcg-2008-03").feedback().containsKey("Thousand Knives"));
    }

    @Test
    void verdictsAreKeptPerSet() {
        feedback.save("tcg-2008-03", "Thousand Knives", "agree", null);
        assertTrue(feedback.pass("other-set").feedback().isEmpty());
    }

    @Test
    void refusesUnknownVerdictsCardsAndSetNames() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> feedback.save("tcg-2008-03", "Thousand Knives", "maybe", null)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> feedback.save("tcg-2008-03", "Pot of Greed", "agree", null)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> feedback.save("../escape", "Thousand Knives", "agree", null)).getStatusCode());
    }

    @Test
    void theDefaultRelativeSettingReadsTheRealReviewFile() {
        // application.yml's default, as Spring hands it over: a string relative to backend/ (where tests run).
        var real = new UnlockReviewFeedback("../docs/unlock-review.csv", dir.resolve("feedback").toString());
        var rows = real.pass("tcg-2008-03").rows();
        assertTrue(rows.size() > 1000, "every decision of the YGO-60 pass");
        assertTrue(rows.stream().allMatch(r -> UnlockReviewFeedback.VERDICTS.size() == 3 && !r.card().isEmpty() && !r.confidence().isEmpty()));
    }

    @Test
    void noReviewFileIsA404() throws Exception {
        Files.delete(review);
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class, () -> feedback.pass("tcg-2008-03")).getStatusCode());
    }
}
