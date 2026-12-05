package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletStats.BundleRow;
import com.ygoleague.gauntlet.GauntletStats.CardRow;
import com.ygoleague.gauntlet.GauntletStats.PlayerRow;
import com.ygoleague.gauntlet.GauntletStats.StatsView;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Gauntlet stats (YGO-77) against Postgres: counts from real drafts and results, privacy, presets, stored tiers and ids. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.results.auto-confirm.enabled=false",
        "app.gauntlet.bundles=classpath*:fixtures/gauntlet-bundles/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/gauntlet-unlocks/*.yaml"})
@Import(PostgresTestConfig.class)
class GauntletStatsTest {

    static final LocalDate CUTOFF = LocalDate.of(2005, 4, 1);
    /** 20 picks, public picks, starting with a package. */
    static final GauntletSettings PUBLIC_WITH_PACKAGES = new GauntletSettings(20, null, null, null, null, true, null, null, true);
    /** 20 picks, private picks. */
    static final GauntletSettings PRIVATE = new GauntletSettings(20, null, null, null, null, false);

    @Autowired GauntletService gauntlets;
    @Autowired GauntletResults results;
    @Autowired GauntletStats stats;
    @Autowired GauntletBundles bundles;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice, bob, carol, dave;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate gauntlet_match_report, gauntlet_match, gauntlet_package_offer, gauntlet_extra_card, gauntlet_offer, "
                + "gauntlet_player, gauntlet, gauntlet_bundle_draft, card_print, card_text_version, card, card_set, catalog_sync, "
                + "user_identity, app_user restart identity cascade");
        bundles.reload();
        card("Pot of Greed", 55144522L, "Spell Card", "spell");
        card("Sangan", 26202165L, "Effect Monster", "effect");
        card("Dark Magician", 46986414L, "Normal Monster", "normal");
        for (int i = 1; i <= 8; i++) card("Monster " + i, 1000 + i, "Effect Monster", "effect");
        for (int i = 1; i <= 6; i++) card("Spell " + i, 2000 + i, "Spell Card", "spell");
        for (int i = 1; i <= 6; i++) card("Trap " + i, 3000 + i, "Trap Card", "trap");
        card("Ritual Knight", 4001, "Ritual Monster", "ritual");
        card("Knight Ritual", 4002, "Spell Card", "spell");
        alice = user("Alice");
        bob = user("Bob");
        carol = user("Carol");
        dave = user("Dave");
    }

    @Test
    void countsComeFromFinishedChoicesAndConfirmedGamesAndPrivateDraftsStayOut() {
        String id = gauntlets.create(new CreateRequest("Public", CUTOFF, null, PUBLIC_WITH_PACKAGES), alice);
        gauntlets.join(gauntlets.view(id, alice).joinCode(), bob);
        draftAll(id, alice);
        draftAll(id, bob);
        // Carol drafts in a Gauntlet whose picks are private and that hasn't ended: none of it may show.
        String hidden = gauntlets.create(new CreateRequest("Private", CUTOFF, null, PRIVATE), carol);
        gauntlets.join(gauntlets.view(hidden, carol).joinCode(), alice);
        for (int i = 0; i < 5; i++) pickOnce(hidden, carol);
        // YGO-80: and one with public picks that's still drafting counts no more than that, until it ends.
        String drafting = gauntlets.create(new CreateRequest("Still drafting", CUTOFF, null, PUBLIC_WITH_PACKAGES), carol);
        gauntlets.join(gauntlets.view(drafting, carol).joinCode(), dave);
        gauntlets.join(gauntlets.view(drafting, carol).joinCode(), alice);
        draftAll(drafting, carol);
        draftAll(drafting, alice);

        String bobId = gauntlets.view(id, bob).you().playerId();
        String m = results.report(id, new GauntletResults.ReportRequest(bobId, 2, 1), alice).matches().getFirst().id();
        results.confirm(id, m, bob);

        StatsView v = stats.stats(null, alice);
        assertEquals("all", v.preset());
        assertEquals(1, v.totals().gauntlets(), "only the concluded one");
        assertEquals(2, v.totals().decks());
        assertEquals(3, v.totals().games());

        // Every card offered and taken in the public Gauntlet, on its own (not as a bundle's or package's pick).
        long gid = jdbc.queryForObject("select id from gauntlet where name = 'Public'", Long.class);
        int shown = jdbc.queryForObject("""
                select coalesce(sum((select count(distinct c) from unnest(o.card_ids) c)), 0) from gauntlet_offer o
                join gauntlet_player p on p.id = o.player_id
                where p.gauntlet_id = ? and o.chosen_card_id is not null and not o.bundle_part and o.package_name is null""", Integer.class, gid);
        int taken = jdbc.queryForObject("""
                select count(*) from gauntlet_offer o join gauntlet_player p on p.id = o.player_id
                where p.gauntlet_id = ? and o.chosen_card_id is not null and o.chosen_bundle is null and not o.bundle_part
                  and o.package_name is null""", Integer.class, gid);
        assertEquals(shown, v.cards().stream().mapToInt(c -> c.rates().offered()).sum(), "Carol's unconcluded offers don't count");
        assertEquals(taken, v.cards().stream().mapToInt(c -> c.rates().picked()).sum());
        assertEquals(shown, v.tiers().stream().mapToInt(GauntletStats.TierRow::offered).sum(), "by tier adds up the same");

        // A card in both decks: two decks, and both sides' games of the one match (2-1 and 1-2).
        long sharedId = jdbc.queryForObject("""
                select o.chosen_card_id from gauntlet_offer o join gauntlet_player p on p.id = o.player_id
                where p.gauntlet_id = ? and o.chosen_card_id is not null group by o.chosen_card_id
                having count(distinct o.player_id) = 2 limit 1""", Long.class, gid);
        CardRow shared = v.cards().stream().filter(c -> c.cardId() == sharedId).findFirst().orElseThrow();
        assertEquals(2, shared.rates().decks());
        assertEquals(3, shared.rates().gamesWon());
        assertEquals(3, shared.rates().gamesLost());

        // Starters: each player was offered some, took one; known by their stable ids.
        var starters = v.bundles().stream().filter(BundleRow::starter).toList();
        assertEquals(2, starters.stream().mapToInt(b -> b.rates().picked()).sum());
        assertEquals(2, starters.stream().mapToInt(b -> b.rates().decks()).sum());
        assertTrue(starters.stream().allMatch(b -> b.id() != null), "every fixture starter has an id");

        PlayerRow a = v.players().stream().filter(p -> p.name().equals("Alice")).findFirst().orElseThrow();
        assertTrue(a.you());
        assertEquals(1, a.gauntlets(), "a Gauntlet counts once she has picked in it; she hasn't in the private one");
        assertEquals(1, a.decks());
        // 2-1 from 1500 each, weighed by the decks' scores as stored with the result.
        Double scoreA = jdbc.queryForObject("select score_a::float8 from gauntlet_match", Double.class);
        Double scoreB = jdbc.queryForObject("select score_b::float8 from gauntlet_match", Double.class);
        assertEquals((int) Math.round(1500 + Elo.change(1500, 1500, scoreA, scoreB, 2, 1)), a.rating());
        assertEquals(2, a.gamesWon());
        assertEquals(1, a.gamesLost());
        assertEquals(null, a.winRate(), "three games: below the minimum");
        assertTrue(a.provisional());
        assertTrue(v.players().stream().noneMatch(p -> p.name().equals("Carol")), "nothing of Carol's has concluded, and she has no games");
        assertEquals(1, v.presets().getFirst().gauntlets(), "the preset counts agree");

        // YGO-96: its drafting ending isn't enough; a player's draft counts once they've played a confirmed game.
        draftAll(drafting, dave);   // the last deck: its drafting ends
        assertEquals(GauntletService.Status.ENDED, gauntlets.view(drafting, carol).status());
        StatsView ended = stats.stats(null, alice);
        assertEquals(1, ended.totals().gauntlets(), "ended, but nobody has played in it");
        assertEquals(shown, ended.cards().stream().mapToInt(c -> c.rates().offered()).sum());
        assertTrue(ended.players().stream().noneMatch(p -> p.name().equals("Carol")));

        String daveId = gauntlets.view(drafting, dave).you().playerId();
        String m2 = results.report(drafting, new GauntletResults.ReportRequest(daveId, 2, 0), carol).matches().getFirst().id();
        StatsView reported = stats.stats(null, alice);
        assertEquals(1, reported.totals().gauntlets(), "reported but not confirmed: still not counted");
        results.confirm(drafting, m2, dave);

        StatsView after = stats.stats(null, alice);
        assertEquals(2, after.totals().gauntlets(), "once a game in it is confirmed, it counts");
        assertEquals(1, after.players().stream().filter(p -> p.name().equals("Carol")).findFirst().orElseThrow().decks());
        assertTrue(after.cards().stream().mapToInt(c -> c.rates().offered()).sum() > shown);
        PlayerRow alicesAfter = after.players().stream().filter(p -> p.name().equals("Alice")).findFirst().orElseThrow();
        assertEquals(1, alicesAfter.gauntlets(), "per player: Alice drafted there too but never played, so hers doesn't count");
        assertEquals(1, alicesAfter.decks());
        long carolsCards = jdbc.queryForObject("""
                select coalesce(sum((select count(distinct c) from unnest(o.card_ids) c)), 0) from gauntlet_offer o
                join gauntlet_player p on p.id = o.player_id join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
                where g.name = 'Still drafting' and u.display_name in ('Carol', 'Dave') and o.chosen_card_id is not null
                  and not o.bundle_part and o.package_name is null""", Long.class);
        assertEquals(shown + carolsCards, after.cards().stream().mapToInt(c -> c.rates().offered()).sum(),
                "Carol's and Dave's offers join the stats; Alice's in the same Gauntlet don't");
    }

    @Test
    void offersKeepTheirTiersAndBundleIdsAndFinishedDecksTheirScore() {
        String id = gauntlets.create(new CreateRequest("Public", CUTOFF, null, PUBLIC_WITH_PACKAGES), alice);
        draftAll(id, alice);
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from gauntlet_offer where package_name is null and not bundle_part and card_tiers is null""", Integer.class),
                "every offer made now stores its tiers");
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from gauntlet_offer where bundle_name is not null and bundle_id is null""", Integer.class));
        String options = jdbc.queryForObject("select options::text from gauntlet_package_offer", String.class);
        assertTrue(options.contains("\"id\":"), options);
        Double score = gauntlets.deck(id, gauntlets.view(id, alice).you().playerId(), alice).score();
        assertEquals(score, jdbc.queryForObject("select final_score::float8 from gauntlet_player", Double.class));
        assertEquals("custom", jdbc.queryForObject("select preset from gauntlet", String.class));
    }

    @Test
    void presetsComeFromTheSettingsAndFilterTheStats() {
        assertEquals(GauntletPresets.STANDARD, GauntletPresets.classify(GauntletPresets.BUILT_IN.getFirst().settings()));
        GauntletSettings pureRandom = GauntletPresets.BUILT_IN.stream().filter(p -> p.id().equals(GauntletPresets.PURE_RANDOM))
                .findFirst().orElseThrow().settings();
        assertEquals(GauntletPresets.PURE_RANDOM, GauntletPresets.classify(pureRandom.withBalanced(false)), "with its any-kind switch");
        assertEquals(GauntletPresets.CUSTOM, GauntletPresets.classify(PRIVATE));

        String one = gauntlets.create(new CreateRequest("One", CUTOFF, null, PRIVATE), alice);
        gauntlets.join(gauntlets.view(one, alice).joinCode(), bob);
        jdbc.update("update gauntlet set preset = null");   // as if made before presets were stored
        assertEquals(0, stats.stats("custom", alice).totals().gauntlets(), "still drafting: not counted yet");
        draftAll(one, alice);
        draftAll(one, bob);   // both decks done: its drafting ends
        assertEquals(0, stats.stats("custom", alice).totals().gauntlets(), "ended, no games: not counted yet (YGO-96)");
        String m = results.report(one, new GauntletResults.ReportRequest(gauntlets.view(one, bob).you().playerId(), 2, 0), alice)
                .matches().getFirst().id();
        results.confirm(one, m, bob);
        StatsView custom = stats.stats("custom", alice);
        assertEquals(1, custom.totals().gauntlets());
        assertEquals(0, stats.stats("standard", alice).totals().gauntlets());
        assertEquals(1, custom.presets().stream().filter(p -> p.id().equals("custom")).findFirst().orElseThrow().gauntlets());
        assertThrows(ResponseStatusException.class, () -> stats.stats("nonsense", alice));
    }

    // ---- helpers ----

    private void pickOnce(String id, CurrentUser who) {
        OfferView o = gauntlets.offer(id, who).orElseThrow();
        if (o.packages() != null) gauntlets.choosePackage(id, o.packages().getFirst().name(), who);
        else gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), who);
    }

    private void draftAll(String id, CurrentUser who) {
        Optional<OfferView> offer = gauntlets.offer(id, who);
        while (offer.isPresent()) {
            OfferView o = offer.get();
            offer = o.packages() != null ? gauntlets.choosePackage(id, o.packages().getFirst().name(), who)
                    : gauntlets.pick(id, o.pickNumber(), o.cards().getFirst().cardId(), who);
        }
        assertNotNull(gauntlets.view(id, who).you());
    }

    private CurrentUser user(String name) {
        AppUser u = users.save(new AppUser(name));
        return new CurrentUser(u.getId(), name, null, "dev", "u" + u.getId(), false);
    }

    private void card(String name, long passcode, String type, String frame) {
        jdbc.update("""
                insert into card (konami_id, passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (null, array[?]::bigint[], ?, ?, ?, 'Fiend', 'text', '2002-06-01'::date, '{}', 'h')""",
                passcode, name, type, frame);
    }
}
