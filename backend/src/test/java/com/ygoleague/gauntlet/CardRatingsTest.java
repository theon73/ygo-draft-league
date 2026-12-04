package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** The rating page's storage and export (YGO-46), against Postgres, with fixture rating files. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.gauntlet.ratings=classpath*:fixtures/gauntlet-ratings/*.csv"})
@Import(PostgresTestConfig.class)
class CardRatingsTest {

    static final long SANGAN = 26202165L, POT = 55144522L, DARK_MAGICIAN = 46986414L, MIRROR_FORCE = 44095762L, TRAP_HOLE = 4206964L;

    @Autowired CardRatings ratings;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;

    CurrentUser alice;

    @BeforeEach
    void reset() {
        jdbc.execute("truncate gauntlet_card_rating, gauntlet_card_flag, gauntlet_card_undraftable, user_identity, app_user restart identity cascade");
        ratings.reload();
        AppUser a = users.save(new AppUser("Alice"));
        alice = new CurrentUser(a.getId(), "Alice", null, "dev", "alice", true);
    }

    @Test
    void filesWithoutAReviewedColumnStillRead() {
        assertEquals(Map.of("old-shape", 3, "reviewed", 2),
                Map.of(ratings.sets().get(0).name(), ratings.sets().get(0).cards(), ratings.sets().get(1).name(), ratings.sets().get(1).cards()));
        CardRatings.RatedCard sangan = ratings.cards("old-shape").getFirst();
        assertEquals("Sangan", sangan.name());
        assertEquals(5, sangan.tier());
        assertFalse(sangan.reviewed());
        assertEquals("Limited (Mar 2008)", sangan.seed());
        assertEquals(5, ratings.tier(SANGAN));
    }

    @Test
    void aRatingOverridesTheFileUntilCleared() {
        CardRatings.RatedCard dm = ratings.rate("old-shape", DARK_MAGICIAN, 3, alice);
        assertEquals(3, dm.tier());
        assertTrue(dm.reviewed());
        assertEquals(2, dm.fileTier());
        assertEquals("Alice", dm.ratedBy());
        assertNotNull(dm.ratedAt());
        assertEquals(3, ratings.tier(DARK_MAGICIAN), "Gauntlet sees the new tier straight away");
        assertEquals(1, ratings.sets().stream().filter(s -> s.name().equals("old-shape")).findFirst().orElseThrow().reviewed());

        ratings.reload();
        assertEquals(3, ratings.tier(DARK_MAGICIAN), "stored, so it survives a restart");

        CardRatings.RatedCard cleared = ratings.clear("old-shape", DARK_MAGICIAN);
        assertEquals(2, cleared.tier());
        assertFalse(cleared.reviewed());
        assertNull(cleared.ratedBy());
        assertEquals(2, ratings.tier(DARK_MAGICIAN));
    }

    @Test
    void confirmingTheSeedCountsAsAReview() {
        CardRatings.RatedCard pot = ratings.rate("old-shape", POT, 6, alice);
        assertEquals(6, pot.tier());
        assertTrue(pot.reviewed());
    }

    @Test
    void badRequestsAreRefused() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> ratings.rate("old-shape", POT, 7, alice)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> ratings.rate("old-shape", POT, null, alice)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> ratings.rate("old-shape", MIRROR_FORCE, 3, alice)).getStatusCode(), "a card from another set");
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> ratings.cards("nope")).getStatusCode());
    }

    @Test
    void theExportWritesRatingsAndAddsTheReviewedColumn() {
        ratings.rate("old-shape", DARK_MAGICIAN, 3, alice);
        ratings.rate("old-shape", POT, 6, alice);
        String csv = ratings.export("old-shape");

        List<List<String>> rows = CardRatings.rows(csv);
        assertEquals(List.of("kind", "tier", "reviewed", "package", "undraftable", "locked", "done", "core", "seed", "name", "line", "passcode", "text"), rows.getFirst());
        assertEquals(List.of("Monster", "5", "", "", "", "", "", "", "Limited (Mar 2008)", "Sangan", "Effect Monster · DARK · Fiend · Lv3 · 1000/600", "26202165",
                "If this card is sent from the field to the GY: Add 1 monster with 1500 or less ATK from your Deck to your hand."), rows.get(1));
        assertEquals("yes", rows.get(2).get(2));
        assertEquals(List.of("3", "yes"), rows.get(3).subList(1, 3));

        CardRatings.Parsed back = CardRatings.parse(csv);
        assertEquals(List.of(), back.problems());
        assertEquals(Map.of(SANGAN, 5, POT, 6, DARK_MAGICIAN, 3), back.tiers());
        assertTrue(back.rows().get(DARK_MAGICIAN).reviewed());
        assertFalse(back.rows().get(SANGAN).reviewed());
    }

    @Test
    void theCorePoolStartsEmptyAndIsFlaggedByHand() {
        assertTrue(ratings.cards("old-shape").stream().noneMatch(CardRatings.RatedCard::core), "nothing is core to begin with");
        assertTrue(ratings.markCore("old-shape", POT, true, alice).core());
        assertEquals(1, ratings.sets().stream().filter(x -> x.name().equals("old-shape")).findFirst().orElseThrow().core());
        assertFalse(ratings.markCore("old-shape", POT, false, alice).core());
        ratings.markCore("old-shape", SANGAN, true, alice);
        ratings.reload();
        assertTrue(ratings.cards("old-shape").stream().filter(c -> c.passcode() == SANGAN).findFirst().orElseThrow().core(), "kept across a restart");

        String csv = ratings.export("old-shape");
        assertEquals("yes", CardRatings.rows(csv).get(1).get(7), "exported in the core column");
        assertTrue(CardRatings.parse(csv).rows().get(SANGAN).core(), "and read back");
    }

    @Test
    void storedRatingsTheCommittedFileAlreadyHasAreDropped() {
        // As after committing an export: the file says Mirror Force is a reviewed 3, and so does the stored row.
        jdbc.update("insert into gauntlet_card_rating (rating_set, passcode, tier) values ('reviewed', ?, 3), ('reviewed', ?, 1)",
                MIRROR_FORCE, TRAP_HOLE);
        ratings.reload();
        assertEquals(List.of(TRAP_HOLE), jdbc.queryForList("select passcode from gauntlet_card_rating", Long.class),
                "Trap Hole's rating isn't in the file yet, so it stays");
        assertEquals(3, ratings.tier(MIRROR_FORCE));
        assertEquals(1, ratings.tier(TRAP_HOLE));
        assertTrue(ratings.cards("reviewed").getFirst().reviewed(), "the file's reviewed column counts");
    }

    @Test
    void aFlagForPackageIsSeparateFromTheTierAndExported() {
        CardRatings.RatedCard dm = ratings.flag("old-shape", DARK_MAGICIAN, true, alice);
        assertTrue(dm.flagged());
        assertFalse(dm.fileFlagged());
        assertFalse(dm.reviewed(), "flagging isn't rating");
        assertEquals(2, dm.tier());
        assertEquals(1, ratings.sets().stream().filter(s -> s.name().equals("old-shape")).findFirst().orElseThrow().flagged());

        ratings.reload();
        assertTrue(ratings.cards("old-shape").get(2).flagged(), "stored, so it survives a restart");

        List<List<String>> rows = CardRatings.rows(ratings.export("old-shape"));
        assertEquals("yes", rows.get(3).get(3), "Dark Magician's package column");
        assertEquals("", rows.get(1).get(3));
        assertTrue(CardRatings.parse(ratings.export("old-shape")).rows().get(DARK_MAGICIAN).flagged(), "the export reads back flagged");

        assertFalse(ratings.flag("old-shape", DARK_MAGICIAN, false, alice).flagged(), "unflagged");
    }

    @Test
    void storedFlagsTheCommittedFileAlreadyHasAreDropped() {
        assertTrue(ratings.cards("reviewed").getFirst().flagged(), "the file flags Mirror Force");
        jdbc.update("insert into gauntlet_card_flag (rating_set, passcode, flagged) values ('reviewed', ?, true), ('reviewed', ?, true)",
                MIRROR_FORCE, TRAP_HOLE);
        ratings.reload();
        assertEquals(List.of(TRAP_HOLE), jdbc.queryForList("select passcode from gauntlet_card_flag", Long.class));
        // Unflagging a card the file flags is stored too.
        assertFalse(ratings.flag("reviewed", MIRROR_FORCE, false, alice).flagged());
        ratings.reload();
        assertFalse(ratings.cards("reviewed").getFirst().flagged());
    }

    @Test
    void droppingCommittedRatingsWorksFromAReadOnlyRequest() {
        // The first tier lookup after a restart can come from a read-only request (a deck view); dropping the
        // ratings the committed file already has used to fail there, and kept failing on every later request.
        jdbc.update("insert into gauntlet_card_rating (rating_set, passcode, tier, rated_by) values ('reviewed', ?, 3, ?)",
                MIRROR_FORCE, alice.userId());
        TransactionTemplate readOnly = new TransactionTemplate(tx);
        readOnly.setReadOnly(true);
        assertEquals(Integer.valueOf(3), readOnly.<Integer>execute(t -> {
            ratings.reload();
            return ratings.tier(MIRROR_FORCE);
        }));
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_card_rating", Integer.class), "dropped");
    }

    @Test
    void undraftableIsStoredExportedAndReadBack() {
        assertFalse(ratings.cards("old-shape").get(2).undraftable(), "files from before it read as draftable");
        assertTrue(ratings.undraftable().isEmpty());
        var dm = ratings.markUndraftable("old-shape", DARK_MAGICIAN, true, alice);
        assertTrue(dm.undraftable());
        assertFalse(dm.fileUndraftable());
        assertEquals(java.util.Set.of(DARK_MAGICIAN), ratings.undraftable());
        ratings.reload();
        assertTrue(ratings.cards("old-shape").get(2).undraftable(), "stored, so it survives a restart");
        assertTrue(CardRatings.parse(ratings.export("old-shape")).rows().get(DARK_MAGICIAN).undraftable(), "the export reads back undraftable");
        assertEquals(1, ratings.sets().stream().filter(s -> s.name().equals("old-shape")).findFirst().orElseThrow().undraftable());
    }
}
