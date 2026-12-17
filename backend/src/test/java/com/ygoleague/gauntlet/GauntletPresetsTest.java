package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletPresets.Preset;
import com.ygoleague.gauntlet.GauntletPresets.SaveRequest;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Gauntlet presets (YGO-73): the built-in list, and each player's own saved ones. */
@SpringBootTest(properties = {
        "app.catalog.sync.scheduled=false",
        "app.banlists.import-on-startup=false",
        "app.draft.timer.enabled=false"})
@Import(PostgresTestConfig.class)
class GauntletPresetsTest {

    static final LocalDate GOAT = LocalDate.of(2005, 4, 1);

    @Autowired GauntletPresets presets;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;

    CurrentUser alice, bob;

    @BeforeEach
    void seed() {
        jdbc.execute("truncate gauntlet_preset, app_user restart identity cascade");
        alice = user("Alice");
        bob = user("Bob");
    }

    @Test
    void theBuiltInPresetsAreTheAgreedList() {
        List<Preset> list = presets.list(alice);
        assertEquals(List.of("Standard", "High power", "No packages", "Pure random", "Bot Gauntlet"), list.stream().map(Preset::name).toList());
        Preset bot = list.getLast();
        assertTrue(bot.bot(), "YGO-212: Bot Gauntlet starts with a bot");
        assertEquals(byId(list, GauntletPresets.STANDARD), bot.settings(), "with Standard's settings");
        assertTrue(list.stream().filter(p -> p != bot).noneMatch(Preset::bot));
        assertTrue(list.stream().allMatch(p -> p.builtIn() && p.tcgCutoff() == null && p.summary() != null), "built-ins keep the chosen card pool");

        GauntletSettings standard = byId(list, GauntletPresets.STANDARD);
        assertEquals(40, standard.deckSize());
        assertTrue(standard.packages() && standard.bundles() && standard.synergy() && standard.starterFairness());
        assertEquals(GauntletSettings.TierMix.BALANCED, standard.tierMix());
        assertFalse(standard.synergyAttributes());

        GauntletSettings high = byId(list, GauntletPresets.HIGH_POWER);
        assertEquals(3, high.starterTierMin());
        assertEquals(20, high.tierMix().premium());
        assertEquals(6, high.bundleOdds());

        GauntletSettings none = byId(list, GauntletPresets.NO_PACKAGES);
        assertFalse(none.packages() || none.bundles() || none.synergy() || none.starterFairness(), "no packages, bundles or synergy (Theo)");
        assertEquals(GauntletSettings.TierMix.BALANCED, none.tierMix(), "card power tiers stay");

        GauntletSettings random = byId(list, GauntletPresets.PURE_RANDOM);
        assertFalse(random.packages() || random.bundles() || random.synergy());
        assertNull(random.tierMix(), "the whole pool, whatever the tier");
        assertTrue(random.balanced(), "the page's switch turns this off to mix kinds in one offer");
        assertFalse(random.unlocks(), "no unlock chips in a random draft (Theo)");
        assertTrue(standard.unlocks() && high.unlocks() && none.unlocks());
    }

    @Test
    void aPlayerSavesRenamesAndDeletesTheirOwnPresets() {
        GauntletSettings mine = new GauntletSettings(40, null, false, null, null, true, null, null, null, null, null, null);
        Preset saved = presets.save(new SaveRequest("  Friday chaos ", GOAT, mine), alice);
        assertEquals("Friday chaos", saved.name());
        assertFalse(saved.builtIn());
        assertEquals(GOAT, saved.tcgCutoff(), "a saved preset keeps its card pool");

        List<Preset> list = presets.list(alice);
        assertEquals(6, list.size());
        Preset back = list.getLast();
        assertEquals(saved.id(), back.id());
        assertFalse(back.settings().balanced());
        assertTrue(back.settings().picksPublic());
        assertEquals(5, presets.list(bob).size(), "private to its owner");

        Preset renamed = presets.update(saved.id(), new SaveRequest("Goat chaos", GOAT, mine), alice);
        assertEquals("Goat chaos", renamed.name());
        assertEquals(HttpStatus.NOT_FOUND, status(() -> presets.update(saved.id(), new SaveRequest("Mine now", GOAT, mine), bob)));
        assertEquals(HttpStatus.NOT_FOUND, status(() -> presets.delete(saved.id(), bob)));

        presets.delete(saved.id(), alice);
        assertEquals(5, presets.list(alice).size());
    }

    @Test
    void namesAreRequiredUniquePerPlayerAndNotABuiltInOne() {
        GauntletSettings s = GauntletSettings.defaults();
        presets.save(new SaveRequest("Mine", GOAT, s), alice);
        assertEquals(HttpStatus.CONFLICT, status(() -> presets.save(new SaveRequest("mine", GOAT, s), alice)), "names ignore case");
        presets.save(new SaveRequest("Mine", GOAT, s), bob);   // another player's names don't count
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> presets.save(new SaveRequest(" ", GOAT, s), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> presets.save(new SaveRequest("x".repeat(41), GOAT, s), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> presets.save(new SaveRequest("Standard", GOAT, s), alice)));
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> presets.save(new SaveRequest("No cutoff", null, s), alice)));
    }

    private static GauntletSettings byId(List<Preset> list, String id) {
        return list.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow().settings();
    }

    private static HttpStatus status(Runnable call) {
        var e = assertThrows(ResponseStatusException.class, call::run);
        return HttpStatus.valueOf(e.getStatusCode().value());
    }

    private CurrentUser user(String name) {
        AppUser u = users.save(new AppUser(name));
        return new CurrentUser(u.getId(), name, null, "dev", "u" + u.getId(), false);
    }
}
