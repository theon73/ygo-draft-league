package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Gauntlet presets (YGO-73): named setups for the New Gauntlet page. A fixed list of built-in ones, defined here so the
 * page, the quick start page (planned) and tests share them, and each player's own saved ones ({@code gauntlet_preset},
 * private to their owner). A built-in preset leaves the card pool as the player chose it; a saved one includes it.
 *
 * <p>Built-ins (Theo, 2026-12-03): Standard, High power, No packages (no starters, bundles or synergy) and Pure random
 * (no tiers or unlock rules either; the page offers a switch to mix monsters, spells and traps in one offer). A slim "core" pool is
 * planned as its own work item.
 */
@Component
public class GauntletPresets {

    /**
     * A preset as the page shows it. {@code tcgCutoff} is null for built-ins: they keep the chosen card pool. {@code bot}
     * (YGO-212): the Gauntlet starts with a bot drafting beside you.
     */
    public record Preset(String id, String name, String summary, boolean builtIn, LocalDate tcgCutoff, GauntletSettings settings,
                         boolean bot) {
        Preset(String id, String name, String summary, boolean builtIn, LocalDate tcgCutoff, GauntletSettings settings) {
            this(id, name, summary, builtIn, tcgCutoff, settings, false);
        }
    }

    /** Saving or replacing a player's preset. */
    public record SaveRequest(String name, LocalDate tcgCutoff, GauntletSettings settings) {}

    public static final int MAX_NAME = 40;
    public static final int MAX_SAVED = 50;

    public static final String STANDARD = "standard";
    public static final String HIGH_POWER = "high-power";
    public static final String NO_PACKAGES = "no-packages";
    public static final String PURE_RANDOM = "pure-random";

    /** The New Gauntlet page's "High power" card power odds. */
    static final GauntletSettings.TierMix HIGH_POWER_MIX = new GauntletSettings.TierMix(5, 30, 45, 20, 10, null, null, null, null, null, null, 3);

    public static final List<Preset> BUILT_IN = List.of(
            builtIn(STANDARD, "Standard", "A package to start, same strength for everyone; bundles, card power tiers and synergy.",
                    settings(true, true, 8, GauntletSettings.TierMix.BALANCED, true, true, null)),
            builtIn(HIGH_POWER, "High power", "Stronger decks: packages of tier 3 and up, more bundles and more top offers.",
                    settings(true, true, 6, HIGH_POWER_MIX, true, true, 3)),
            builtIn(NO_PACKAGES, "No packages", "Card by card from the first pick: no package, bundles or synergy; card power tiers stay.",
                    settings(false, false, null, GauntletSettings.TierMix.BALANCED, false, false, null)),
            builtIn(PURE_RANDOM, "Pure random", "Three random cards each pick, whatever their tier: no packages, bundles, synergy or unlocks.",
                    settings(false, false, null, null, false, false, null).withoutUnlocks()));

    /**
     * Bot Gauntlet (YGO-212, Theo 2026-12-16): Standard's settings, with a bot drafting beside you. Only on the New Gauntlet
     * page: a bot isn't a setting, so stats count these Gauntlets as Standard.
     */
    public static final Preset BOT_GAUNTLET = new Preset("bot", "Bot Gauntlet",
            "Standard, with a bot drafting beside you to duel; add more bots from the Gauntlet any time.",
            true, null, BUILT_IN.getFirst().settings(), true);

    /** What stats call a Gauntlet made without a built-in's settings (a saved preset, or the full form). */
    public static final String CUSTOM = "custom";

    /**
     * Which built-in preset these settings are (YGO-77): the one whose settings they equal, Pure random with or without its
     * any-kind switch; else {@link #CUSTOM}. Stored with a Gauntlet when it's made, and used for older ones.
     */
    public static String classify(GauntletSettings s) {
        for (Preset p : BUILT_IN) {
            if (p.settings().equals(s)) return p.id();
            if (p.id().equals(PURE_RANDOM) && p.settings().withBalanced(false).equals(s)) return p.id();
        }
        return CUSTOM;
    }

    private static Preset builtIn(String id, String name, String summary, GauntletSettings settings) {
        return new Preset(id, name, summary, true, null, settings);
    }

    /** 40 picks at 22 / 10 / 8, private picks, no Attribute synergy (YGO-59), and the given parts. */
    private static GauntletSettings settings(boolean packages, boolean bundles, Integer bundleOdds, GauntletSettings.TierMix mix,
                                             boolean synergy, boolean fair, Integer starterTierMin) {
        return new GauntletSettings(40, null, true, null, null, false, synergy, synergy ? GauntletSettings.DEFAULT_SYNERGY_WEIGHT : null,
                packages, bundles, bundleOdds, mix, false, packages && fair, packages ? starterTierMin : null, null, null);
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublicIds ids;

    public GauntletPresets(JdbcClient jdbc, ObjectMapper json, PublicIds ids) {
        this.jdbc = jdbc;
        this.json = json;
        this.ids = ids;
    }

    /** The built-in presets, then the player's own by name. */
    @Transactional(readOnly = true)
    public List<Preset> list(CurrentUser user) {
        List<Preset> out = new ArrayList<>(BUILT_IN);
        out.add(BOT_GAUNTLET);
        out.addAll(jdbc.sql("select id, name, tcg_cutoff, settings::text from gauntlet_preset where owner_user_id = :u order by lower(name)")
                .param("u", user.userId())
                .query((rs, n) -> saved(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class), rs.getString(4))).list());
        return out;
    }

    @Transactional
    public Preset save(SaveRequest req, CurrentUser user) {
        String name = validName(req);
        int count = jdbc.sql("select count(*) from gauntlet_preset where owner_user_id = :u").param("u", user.userId()).query(Integer.class).single();
        if (count >= MAX_SAVED) throw bad("You can keep up to " + MAX_SAVED + " presets; delete one first");
        try {
            long id = jdbc.sql("""
                            insert into gauntlet_preset (owner_user_id, name, tcg_cutoff, settings)
                            values (:u, :n, :c, cast(:s as jsonb)) returning id""")
                    .param("u", user.userId()).param("n", name).param("c", req.tcgCutoff()).param("s", json.writeValueAsString(req.settings()))
                    .query(Long.class).single();
            return saved(id, name, req.tcgCutoff(), json.writeValueAsString(req.settings()));
        } catch (DuplicateKeyException e) {
            throw taken(name);
        }
    }

    /** Renames a saved preset, or replaces its card pool and settings too. */
    @Transactional
    public Preset update(String presetId, SaveRequest req, CurrentUser user) {
        long id = owned(presetId, user);
        String name = validName(req);
        try {
            jdbc.sql("""
                            update gauntlet_preset set name = :n, tcg_cutoff = :c, settings = cast(:s as jsonb), updated_at = now()
                            where id = :id""")
                    .param("n", name).param("c", req.tcgCutoff()).param("s", json.writeValueAsString(req.settings())).param("id", id).update();
        } catch (DuplicateKeyException e) {
            throw taken(name);
        }
        return saved(id, name, req.tcgCutoff(), json.writeValueAsString(req.settings()));
    }

    @Transactional
    public void delete(String presetId, CurrentUser user) {
        jdbc.sql("delete from gauntlet_preset where id = :id").param("id", owned(presetId, user)).update();
    }

    /** The preset's id if the player owns it; 404 otherwise (someone else's looks like none at all). */
    private long owned(String presetId, CurrentUser user) {
        long id = ids.decode(PublicIdType.GAUNTLET_PRESET, presetId).orElseThrow(GauntletPresets::notFound);
        boolean mine = jdbc.sql("select exists (select 1 from gauntlet_preset where id = :id and owner_user_id = :u)")
                .param("id", id).param("u", user.userId()).query(Boolean.class).single();
        if (!mine) throw notFound();
        return id;
    }

    private static String validName(SaveRequest req) {
        String name = req.name() == null ? "" : req.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME) throw bad("A preset needs a name of 1 to " + MAX_NAME + " characters");
        if (java.util.stream.Stream.concat(BUILT_IN.stream(), java.util.stream.Stream.of(BOT_GAUNTLET)).anyMatch(p -> p.name().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT)))) {
            throw bad("\"" + name + "\" is a built-in preset; choose another name");
        }
        if (req.tcgCutoff() == null) throw bad("A preset needs a card pool: a TCG cutoff date");
        if (req.settings() == null) throw bad("A preset needs its settings");
        return name;
    }

    private Preset saved(long id, String name, LocalDate cutoff, String settings) {
        GauntletSettings s = json.readValue(settings, GauntletSettings.class);
        return new Preset(ids.encode(PublicIdType.GAUNTLET_PRESET, id), name, null, false, cutoff, s);
    }

    private static ResponseStatusException taken(String name) {
        return new ResponseStatusException(HttpStatus.CONFLICT, "You already have a preset called \"" + name + "\"");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such preset");
    }
}
