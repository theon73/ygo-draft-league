package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/** The bundle workshop (YGO-51) over a small fixture set ("ws": a ratings file and a bundles file). */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false",
        "app.gauntlet.ratings=classpath*:fixtures/workshop/*.csv",
        "app.gauntlet.bundles=classpath*:fixtures/workshop/*.yaml",
        "app.gauntlet.unlocks=classpath*:fixtures/workshop/unlocks/*.yaml",
        "app.gauntlet.bundle-ratings=classpath*:fixtures/workshop/none/*.csv"})
@Import(PostgresTestConfig.class)
class BundleWorkshopTest {

    @Autowired BundleWorkshop workshop;
    @Autowired GauntletBundles bundles;
    @Autowired BundleRatings bundleRatings;
    @Autowired CardRatings cardRatings;
    @Autowired UnlockRules unlockRules;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    CurrentUser alice;

    static BundleWorkshop.SaveRequest save(String previous, String name, String... cards) {
        return new BundleWorkshop.SaveRequest(previous, new BundleWorkshop.BundleDef(name, "Why " + name, List.of(cards), List.of()));
    }

    @BeforeEach
    void reset() {
        jdbc.execute("truncate gauntlet_bundle_draft, gauntlet_bundle_rating, gauntlet_card_rating, gauntlet_card_flag, gauntlet_card_undraftable, "
                + "gauntlet_card_locked, gauntlet_unlock_draft, gauntlet_unlock_dismissal, user_identity, app_user restart identity cascade");
        unlockRules.reload();
        bundles.reload();
        bundleRatings.reload();
        cardRatings.reload();
        AppUser a = users.save(new AppUser("Alice"));
        alice = new CurrentUser(a.getId(), "Alice", null, "dev", "alice", true);
    }

    @Test
    void flaggedCardsShowTheBundlesThatHoldThem() {
        var view = workshop.view("ws");
        assertEquals(List.of("Bundled pair", "To delete"), names());
        assertEquals(List.of("Flame Ghost Partner", "Bundled Monster", "Fusion Helper", "Big Fusion"),
                view.flagged().stream().map(BundleWorkshop.FlaggedCard::name).toList());
        assertEquals(List.of("Bundled pair"), flagged(view, "Bundled Monster").bundles());
        assertTrue(flagged(view, "Flame Ghost Partner").bundles().isEmpty(), "still to do");
        assertEquals(new BundleWorkshop.SetSummary("ws", 2, 4, 3, 0), workshop.sets().getFirst());
    }

    @Test
    void aCardCanBeInSeveralBundlesEachRatedOnItsOwn() {
        var weak = workshop.save("ws", save(null, "Helper + Partner", "Fusion Helper", "Flame Ghost Partner"), alice);
        var strong = workshop.save("ws", save(null, "Helper / Big", "Fusion Helper", "Big Fusion"), alice);
        assertEquals(GauntletBundles.Source.NEW, weak.source());
        assertEquals(2.5, weak.rating().seed(), "its cards' average");
        assertEquals(List.of(), strong.problems(), "Extra Deck cards come free (YGO-52)");

        var view = workshop.view("ws");
        assertEquals(List.of("Helper + Partner", "Helper / Big"), flagged(view, "Fusion Helper").bundles(), "every bundle the card is in");
        assertEquals(2, view.unexported());

        // A bundle the draft can't offer yet can still be rated.
        workshop.rate("ws", "Helper / Big", 5, alice);
        assertEquals(5, bundle("Helper / Big").rating().tier());
        workshop.rate("ws", "Helper / Big", null, alice);
        assertFalse(bundle("Helper / Big").rating().reviewed(), "cleared");

        // They survive a restart, and the export adds them to the file as lone bundles.
        bundles.reload();
        assertEquals(List.of("Bundled pair", "To delete", "Helper + Partner", "Helper / Big"), names());
        var exported = GauntletBundles.parseFamilies(workshop.export("ws"), "ws");
        assertTrue(exported.stream().allMatch(GauntletBundles.Family::single));
        assertEquals(List.of("Fusion Helper", "Big Fusion"), exported.getLast().variants().getFirst().cards());
    }

    @Test
    void renamingKeepsTheTier() {
        workshop.save("ws", save(null, "Old name", "Fusion Helper", "Flame Ghost Partner"), alice);
        workshop.rate("ws", "Old name", 4, alice);
        workshop.save("ws", save("Old name", "New name", "Fusion Helper", "Flame Ghost Partner"), alice);
        assertEquals(List.of("Bundled pair", "To delete", "New name"), names());
        assertEquals(4, bundle("New name").rating().tier());
        assertTrue(bundle("New name").rating().reviewed());
    }

    @Test
    void aBundleKeepsItsIdThroughEditsAndRenamesAndANewOneTakesTheNext() {
        // YGO-77: stats follow a bundle by its id. The file's are 1 and 2.
        workshop.save("ws", save("Bundled pair", "Bundled pair (renamed)", "Bundled Monster", "Plain Spell"), alice);
        workshop.save("ws", save(null, "Brand new", "Fusion Helper", "Flame Ghost Partner"), alice);
        workshop.save("ws", save("Brand new", "Brand new, renamed", "Fusion Helper", "Flame Ghost Partner"), alice);
        java.util.Map<String, Integer> ids = new java.util.HashMap<>();
        bundles.definitions().forEach(d -> ids.put(d.name(), d.id()));
        assertEquals(1, ids.get("Bundled pair (renamed)"));
        assertEquals(2, ids.get("To delete"));
        assertEquals(3, ids.get("Brand new, renamed"));
        bundles.reload();
        assertEquals(3, bundles.definitions().stream().filter(d -> d.name().equals("Brand new, renamed")).findFirst().orElseThrow().id(),
                "kept across a restart");
        String exported = bundles.export("ws");
        assertTrue(exported.contains("  - name: \"Bundled pair (renamed)\"\n    id: 1\n"), exported);
        assertTrue(exported.contains("  - name: \"Brand new, renamed\"\n    id: 3\n"), exported);
    }

    @Test
    void savingChecksTheBundle() {
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.save("ws", save(null, "Typo", "Plain Spell", "Plain Spel"), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.save("ws", save(null, "Small", "Plain Spell"), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.save("ws", save(null, " ", "Plain Spell", "Plain Trap"), alice)));
        assertEquals(HttpStatus.CONFLICT, status(() -> workshop.save("ws", save(null, "Bundled pair", "Plain Spell", "Plain Trap"), alice)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> workshop.save("ws", save("Nope", "X", "Plain Spell", "Plain Trap"), alice)));
    }

    @Test
    void editingDeletingAndRevertingFileBundles() {
        workshop.save("ws", save("Bundled pair", "Bundled pair", "Bundled Monster", "Plain Spell", "Plain Spell"), alice);
        assertEquals(GauntletBundles.Source.EDITED, bundle("Bundled pair").source());
        workshop.delete("ws", "To delete", alice);
        assertEquals(List.of("Bundled pair"), names());
        String exported = workshop.export("ws");
        assertEquals(List.of("Bundled pair"), GauntletBundles.parseFamilies(exported, "ws").stream().map(GauntletBundles.Family::name).toList());
        assertTrue(exported.contains("# ---- From the file ----"), "comments are kept");

        workshop.revert("ws", "To delete");
        workshop.revert("ws", "Bundled pair");
        assertEquals(List.of("Bundled pair", "To delete"), names(), "back to the file");
        assertEquals(0, workshop.view("ws").unexported());

        // Saving a bundle exactly as the file has it stores nothing.
        workshop.save("ws", new BundleWorkshop.SaveRequest("Bundled pair",
                new BundleWorkshop.BundleDef("Bundled pair", "In the file.", List.of("Bundled Monster", "Plain Spell"), List.of())), alice);
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_bundle_draft", Integer.class));
    }

    @Test
    void storedBundlesTheCommittedFileAlreadyHasAreDroppedAtStartup() {
        jdbc.update("insert into gauntlet_bundle_draft (rating_set, family, definition) values ('ws', 'Bundled pair', cast(? as jsonb))",
                "{\"name\":\"Bundled pair\",\"why\":\"In the file.\",\"exclusive\":[],\"variants\":[{\"name\":\"Bundled pair\",\"cards\":[\"Bundled Monster\",\"Plain Spell\"]}],\"single\":true}");
        bundles.reload();
        assertEquals(0, jdbc.queryForObject("select count(*) from gauntlet_bundle_draft", Integer.class));
    }

    @Test
    void storedGroupedBundlesAreSplitKeepingTheirNamesAndTiers() {
        // What the workshop stored before bundles stood alone: a family with variants.
        jdbc.update("insert into gauntlet_bundle_draft (rating_set, family, definition) values ('ws', 'Helper', cast(? as jsonb))", """
                {"name":"Helper","why":"The helper.","exclusive":["Fusion Helper"],"single":false,"variants":[
                  {"name":"Partner","cards":["Fusion Helper","Flame Ghost Partner"]},
                  {"name":"Big","why":"With a fusion.","cards":["Fusion Helper","Big Fusion"]}]}""");
        jdbc.update("insert into gauntlet_bundle_rating (rating_set, bundle_name, tier) values ('ws', 'Helper / Big', 6)");
        bundleRatings.reload();
        bundles.reload();
        assertEquals(List.of("Bundled pair", "To delete", "Helper / Big", "Helper / Partner"), names());
        var big = bundle("Helper / Big");
        assertEquals("With a fusion.", big.why());
        assertEquals(List.of("Fusion Helper"), big.exclusive(), "the family's exclusive cards stay with each bundle");
        assertEquals(6, big.rating().tier(), "same name, same tier");
        assertEquals("The helper.", bundle("Helper / Partner").why());
        assertEquals(2, jdbc.queryForObject("select count(*) from gauntlet_bundle_draft", Integer.class), "the family row is gone");
        // And it stays split.
        bundles.reload();
        assertEquals(List.of("Bundled pair", "To delete", "Helper / Big", "Helper / Partner"), names());
    }

    @Test
    void aStarterBundleNeedsFiveCardsAndAStrategyAndCoversItsCards() {
        var five = List.of("Flame Ghost Partner", "Bundled Monster", "Fusion Helper", "Plain Spell", "Plain Trap");
        var noStrategy = new BundleWorkshop.SaveRequest(null, new BundleWorkshop.BundleDef("Opening", "", five, List.of(), true, null));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.save("ws", noStrategy, alice)));
        var four = new BundleWorkshop.SaveRequest(null, new BundleWorkshop.BundleDef("Opening", "", five.subList(0, 4), List.of(), true, "Beatdown"));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.save("ws", four, alice)));

        var saved = workshop.save("ws", new BundleWorkshop.SaveRequest(null,
                new BundleWorkshop.BundleDef("Opening", "Five to start.", five, List.of(), true, "Beatdown")), alice);
        assertTrue(saved.starter());
        assertEquals("Beatdown", saved.strategy());
        var view = workshop.view("ws");
        assertEquals(List.of("Beatdown", "Other"), view.strategies(), "\"Other\" is always on offer (YGO-67)");
        assertEquals(List.of("Opening"), flagged(view, "Flame Ghost Partner").bundles(), "a starter bundle covers its cards");
        var exported = GauntletBundles.parseFamilies(workshop.export("ws"), "ws").getLast();
        assertTrue(exported.starter());
        assertEquals("Beatdown", exported.strategy());

        // Unticking it makes it a mid-draft bundle again (and drops the strategy).
        var mid = workshop.save("ws", new BundleWorkshop.SaveRequest("Opening",
                new BundleWorkshop.BundleDef("Opening", "Five to start.", five, List.of(), false, "Beatdown")), alice);
        assertFalse(mid.starter());
        assertEquals(null, mid.strategy());
    }

    @Test
    void onlyInBundlesBelongsToTheCard() {
        // Two bundles with Fusion Helper; marking it in one marks it everywhere, and a new bundle picks it up.
        workshop.save("ws", save(null, "A", "Fusion Helper", "Flame Ghost Partner"), alice);
        workshop.save("ws", new BundleWorkshop.SaveRequest(null,
                new BundleWorkshop.BundleDef("B", "", List.of("Fusion Helper", "Plain Spell"), List.of("Fusion Helper"))), alice);
        assertEquals(List.of("Fusion Helper"), workshop.view("ws").exclusiveCards());
        assertTrue(bundle("A").exclusive().isEmpty(), "A doesn't say so itself yet, but the card counts as marked (a conflict reads as marked)");
        workshop.save("ws", save(null, "C", "Fusion Helper", "Plain Trap"), alice);
        assertEquals(List.of("Fusion Helper"), bundle("C").exclusive(), "a new bundle picks up the card's flag");

        workshop.setExclusive("ws", "Fusion Helper", true, alice);
        assertEquals(List.of("Fusion Helper"), bundle("A").exclusive(), "now every bundle says so");
        workshop.setExclusive("ws", "Fusion Helper", false, alice);
        for (String b : List.of("A", "B", "C")) assertTrue(bundle(b).exclusive().isEmpty(), b);
        assertTrue(workshop.view("ws").exclusiveCards().isEmpty());
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.setExclusive("ws", "Big Fusion", true, alice)), "in no bundle");
    }

    @Test
    void anUndraftableCardIsDoneAndCantBeInABundle() {
        long partner = workshop.search("ws", "flame ghost").getFirst().passcode();
        workshop.markUndraftable("ws", partner, true, alice);
        var card = flagged(workshop.view("ws"), "Flame Ghost Partner");
        assertTrue(card.undraftable());
        assertFalse(card.todo(), "undraftable counts as done");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.save("ws", save(null, "With it", "Flame Ghost Partner", "Plain Spell"), alice)),
                "an undraftable card can't go in a bundle");

        long monster = workshop.search("ws", "bundled monster").getFirst().passcode();
        assertEquals(HttpStatus.CONFLICT, status(() -> workshop.markUndraftable("ws", monster, true, alice)), "it's in 'Bundled pair'");
        workshop.markUndraftable("ws", partner, false, alice);
        assertFalse(flagged(workshop.view("ws"), "Flame Ghost Partner").undraftable(), "clearing is always allowed");
    }

    @Test
    void searchFindsPoolCardsStartingWithTheTextFirst() {
        assertEquals(List.of("Plain Spell", "Plain Trap"), workshop.search("ws", "plain").stream().map(BundleWorkshop.Card::name).toList());
        assertEquals(List.of("Fusion Helper", "Big Fusion"), workshop.search("ws", "fusion").stream().map(BundleWorkshop.Card::name).toList());
        assertTrue(workshop.search("ws", "p").isEmpty(), "two letters at least");
    }

    // ---- unlock rules (YGO-54) ----

    @Test
    void unlockRulesAreCheckedAgainstThePoolAndTheCardsState() {
        var rule = workshop.view("ws").unlocks().getFirst();
        assertEquals("Plain Trap", rule.rule().card());
        assertEquals("Tier 2", rule.start());
        assertEquals(UnlockRules.Source.FILE, rule.source());
        assertEquals(List.of(), rule.problems());

        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.saveRule("ws", UnlocksTest.byCards("Plain Trap", 2, "Plain Spell"), alice)),
                "no downgrades: a card offered at tier 2 needs a higher tier");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.saveRule("ws", UnlocksTest.byCards("Big Fusion", 6, "Plain Spell"), alice)),
                "Extra Deck cards only come in bundles");
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.saveRule("ws", UnlocksTest.byCards("Plain Spell", 3, "Nope"), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> workshop.saveRule("ws",
                new Unlocks.Rule("Plain Spell", 3, null, List.of("No such bundle"), null, null), alice)));

        // A locked card needs no tier: it comes at its own once unlocked.
        long spell = workshop.search("ws", "plain spell").getFirst().passcode();
        cardRatings.markLocked("ws", spell, true, alice);
        var saved = workshop.saveRule("ws", new Unlocks.Rule("Plain Spell", null, null, null, "Bundled", null), alice);
        assertEquals("Locked", saved.start());
        assertEquals(UnlockRules.Source.NEW, saved.source());
        assertEquals(2, saved.rule().atLeast());
        assertTrue(workshop.search("ws", "plain spell").getFirst().locked());
    }

    @Test
    void renamingABundleRenamesItInRulesAndTheExportHasEveryChange() {
        workshop.save("ws", save("To delete", "Renamed", "Plain Spell", "Plain Trap"), alice);
        var rule = workshop.view("ws").unlocks().getFirst();
        assertEquals(List.of("Renamed"), rule.rule().bundles());
        assertEquals(UnlockRules.Source.EDITED, rule.source());

        workshop.dismiss("ws", "Plain Spell", false, alice);
        workshop.dismiss("ws", "Fusion Helper", true, alice);
        assertEquals(3, workshop.view("ws").unexportedUnlocks());
        var exported = UnlockRules.parse(workshop.exportRules("ws"), "ws");
        assertEquals(List.of(new Unlocks.Rule("Plain Trap", 3, null, List.of("Renamed"), null, null)), exported.rules());
        assertEquals(java.util.Set.of("Fusion Helper"), exported.dismissed());

        workshop.deleteRule("ws", "Plain Trap", alice);
        assertTrue(workshop.view("ws").unlocks().isEmpty(), "a stored deletion of the file's rule");
        workshop.revertRule("ws", "Plain Trap");
        assertEquals(UnlockRules.Source.FILE, workshop.view("ws").unlocks().getFirst().source(), "back to the file's");
    }

    private List<String> names() {
        return workshop.view("ws").bundles().stream().map(BundleWorkshop.BundleView::name).toList();
    }

    private BundleWorkshop.BundleView bundle(String name) {
        return workshop.view("ws").bundles().stream().filter(b -> b.name().equals(name)).findFirst().orElseThrow();
    }

    private static BundleWorkshop.FlaggedCard flagged(BundleWorkshop.SetView view, String name) {
        return view.flagged().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    }

    private static HttpStatus status(Runnable call) {
        var e = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(e.getStatusCode().value());
    }
}
