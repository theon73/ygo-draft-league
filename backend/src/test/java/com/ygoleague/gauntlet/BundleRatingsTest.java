package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Bundle ratings (YGO-47) against Postgres: the seed from the cards' tiers, the committed file,
 * ratings made on the page, and the export. Uses the card ratings fixtures (Sangan 5, Pot of Greed 6,
 * Dark Magician 2) and fixture bundles over those cards.
 */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.gauntlet.ratings=classpath*:fixtures/gauntlet-ratings/old-shape.csv",
        "app.gauntlet.bundles=classpath*:fixtures/bundle-ratings/bundles.yaml",
        "app.gauntlet.bundle-ratings=classpath*:fixtures/bundle-ratings/bundles.csv"})
@Import(PostgresTestConfig.class)
class BundleRatingsTest {

    @Autowired BundleRatings ratings;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice;

    @BeforeEach
    void reset() {
        jdbc.execute("truncate gauntlet_bundle_rating, card_print, card_text_version, card, user_identity, app_user restart identity cascade");
        card("Sangan", 26202165L, "effect");
        card("Pot of Greed", 55144522L, "spell");
        card("Dark Magician", 46986414L, "normal");
        ratings.reload();
        AppUser a = users.save(new AppUser("Alice"));
        alice = new CurrentUser(a.getId(), "Alice", null, "dev", "alice", true);
    }

    @Test
    void aBundleWithoutAFileRowStartsAtItsCardsAverage() {
        BundleRatings.RatedBundle b = bundle("Sangan and Pot");
        assertEquals(5.5, b.seed());
        assertEquals(6, b.tier(), "5.5 rounds up");
        assertFalse(b.reviewed());
        assertNull(b.fileTier());
        assertEquals(List.of("Sangan", "Pot of Greed"), b.cards().stream().map(BundleRatings.BundleCard::name).toList());
    }

    @Test
    void theCommittedFileOverridesTheSeedAndARatingOverridesTheFile() {
        BundleRatings.RatedBundle dm = bundle("Dark Magician x2");
        assertEquals(4, dm.tier(), "the file says 4");
        assertTrue(dm.reviewed());

        BundleRatings.RatedBundle rated = ratings.rate("bundles", "Dark Magician x2", 3, alice);
        assertEquals(3, rated.tier());
        assertEquals("Alice", rated.ratedBy());
        assertEquals(3, ratings.tier("bundles", "Dark Magician x2", List.of(46986414L, 46986414L)));

        assertEquals(4, ratings.clear("bundles", "Dark Magician x2").tier(), "back to the file");
    }

    @Test
    void theExportListsEveryBundleInFileOrder() {
        ratings.rate("bundles", "Sangan and Pot", 5, alice);
        List<List<String>> rows = CardRatings.rows(ratings.export("bundles"));
        assertEquals(List.of("name", "tier", "reviewed", "seed", "cards"), rows.getFirst());
        assertEquals(List.of("Sangan and Pot", "5", "yes", "5.5", "Sangan + Pot of Greed"), rows.get(1));
        assertEquals(List.of("Dark Magician x2", "4", "yes", "2.0", "Dark Magician + Dark Magician"), rows.get(2));
    }

    @Test
    void storedRatingsTheFileAlreadyHasAreDropped() {
        jdbc.update("insert into gauntlet_bundle_rating (rating_set, bundle_name, tier) values ('bundles', 'Dark Magician x2', 4)");
        ratings.reload();
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_bundle_rating", Integer.class));
    }

    @Test
    void unknownBundlesAndBadTiersAreRefused() {
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> ratings.rate("bundles", "Nope", 3, alice)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> ratings.rate("bundles", "Sangan and Pot", 0, alice)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class, () -> ratings.bundles("other")).getStatusCode());
    }

    private BundleRatings.RatedBundle bundle(String name) {
        return ratings.bundles("bundles").stream().filter(b -> b.name().equals(name)).findFirst().orElseThrow();
    }

    private void card(String name, long passcode, String frame) {
        String type = switch (frame) {
            case "spell" -> "Spell Card";
            case "normal" -> "Normal Monster";
            default -> "Effect Monster";
        };
        jdbc.update("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, array[?]::bigint[], ?, ?, ?, 'Fiend', 'text', '2002-06-01'::date, '{}', 'h')""",
                passcode, name, type, frame);
    }
}
