package com.ygoleague.gauntlet;

import com.ygoleague.catalog.CatalogVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * Gauntlet bundles (YGO-47): 2 to 7 cards that only work together (a ritual and its spell, three
 * copies of Giant Germ, an LV chain), offered mid-draft as one option that counts as one pick per
 * card. Read from {@code gauntlet/bundles/*.yaml} (see the file's header for the fields); each file
 * is a rating set for {@link BundleRatings}, named after the file.
 *
 * <p>Variants (YGO-50): a <b>family</b> can list {@code variants}, each with its own cards (and tier):
 * Instant Fusion with a weak fusion, or with Thousand-Eyes Restrict. Each variant is a bundle of its
 * own here, named {@code "Family / Variant"} (ratings and stored offers use that name), with
 * {@link Definition#family()} saying which family it belongs to. A bundle without variants is a
 * family of one, named like the family, so files from before variants read as they did. The draft
 * picks a family first and then one of its variants ({@link GauntletService}), and a deck holds at
 * most one bundle per family.
 *
 * <p>The bundle workshop (YGO-51) edits families in the app: a stored family
 * ({@code gauntlet_bundle_draft}) replaces the file's family of that name, a stored deletion removes
 * it, and families the file doesn't have are added after the file's. {@link #export} writes the
 * file back with those changes, keeping everything else (comments, order, untouched entries) as it
 * was; stored families the committed file already matches are dropped at startup.
 *
 * <p>Like {@link GauntletPackages}, names are resolved against the catalog on use and again after a
 * catalog change; a bundle with a name the catalog doesn't have is logged and left out. Whether a
 * bundle fits an offer (cutoff, copy limits, picks left) is {@link OfferGenerator}'s and
 * {@link GauntletService}'s call.
 */
@Component
public class GauntletBundles {

    public static final int MIN_CARDS = 2;
    /**
     * At most 7 Main Deck cards: fits Exodia Necross with the five pieces and Contract with Exodia (raised from 5 in
     * YGO-51). Extra Deck cards don't count (YGO-65): they come free, as extras, up to the draft's Extra Deck limit
     * ({@link OfferGenerator#EXTRA_DECK_MAX}).
     */
    public static final int MAX_CARDS = 7;

    /**
     * Frame types whose cards only ever come in bundles: Ritual Monsters, and fusion and other Extra
     * Deck monsters (Theo, 2026-11-30). Ritual Spells are matched by race.
     */
    public static final String ALWAYS_IN_BUNDLES_FRAMES =
            "'ritual', 'ritual_pendulum', 'fusion', 'fusion_pendulum', 'synchro', 'synchro_pendulum', 'xyz', 'xyz_pendulum', 'link'";

    /** Separates a family's name from its variant's in a variant bundle's name. */
    public static final String VARIANT_SEPARATOR = " / ";

    /**
     * A bundle as written in its file ({@code set} is the file's name without .yaml): one variant of
     * {@code family}, or the whole family when it has no variants (then {@code name} equals {@code family}).
     */
    public record Definition(String set, String name, String why, List<String> cards, Set<String> exclusive, String family,
                             boolean starter, String strategy, Unlocks.Condition lockedUntil, Integer id) {
        /** Without an id (YGO-77). */
        public Definition(String set, String name, String why, List<String> cards, Set<String> exclusive, String family,
                          boolean starter, String strategy, Unlocks.Condition lockedUntil) {
            this(set, name, why, cards, exclusive, family, starter, strategy, lockedUntil, null);
        }

        public Definition(String set, String name, String why, List<String> cards, Set<String> exclusive, String family,
                          boolean starter, String strategy) {
            this(set, name, why, cards, exclusive, family, starter, strategy, null);
        }

        /** A bundle without variants: a family of one. */
        public Definition(String set, String name, String why, List<String> cards, Set<String> exclusive) {
            this(set, name, why, cards, exclusive, name);
        }

        /** A mid-draft bundle. */
        public Definition(String set, String name, String why, List<String> cards, Set<String> exclusive, String family) {
            this(set, name, why, cards, exclusive, family, false, null);
        }
    }

    /**
     * A bundle resolved against the catalog: card ids in order (repeats for copies), their passcodes
     * (for its tier's seed), each card's kind, the latest release among them, and its family.
     */
    public record Resolved(String set, String name, String why, List<Long> cardIds, List<CardKind> kinds, LocalDate latestRelease,
                           String family, List<Long> passcodes, boolean starter, String strategy, Unlocks.Condition lockedUntil,
                           Integer id) {

        /** Without an id (YGO-77). */
        public Resolved(String set, String name, String why, List<Long> cardIds, List<CardKind> kinds, LocalDate latestRelease,
                        String family, List<Long> passcodes, boolean starter, String strategy, Unlocks.Condition lockedUntil) {
            this(set, name, why, cardIds, kinds, latestRelease, family, passcodes, starter, strategy, lockedUntil, null);
        }

        /** Whether the card at {@code i} is an Extra Deck card (YGO-52): its kind is null. Those come free, without a pick. */
        public boolean extraDeck(int i) {
            return kinds.get(i) == null;
        }

        /** The Main Deck cards' kinds, in order: one pick each. */
        public List<CardKind> mainKinds() {
            return kinds.stream().filter(java.util.Objects::nonNull).toList();
        }

        /** How many of its cards are Extra Deck cards. */
        public int extraDeckCount() {
            return kinds.size() - mainKinds().size();
        }
    }

    /**
     * One variant of a family. {@code why} null uses the family's; {@code exclusive} are this
     * variant's own exclusive cards (on top of the family's that it holds).
     */
    public record Variant(String name, String why, List<String> cards, List<String> exclusive) {
        public Variant {
            cards = cards == null ? List.of() : List.copyOf(cards);
            exclusive = exclusive == null ? List.of() : List.copyOf(exclusive);
            why = why == null || why.isBlank() ? null : why;
        }
    }

    /** A starter bundle's size: it fills the draft's first picks, so every opening choice costs the same. */
    public static final int STARTER_CARDS = 5;
    /**
     * A starter's catch-all strategy (YGO-67): always offered in the workshop, and two "Other" starters can be on
     * offer together, since they aren't the same plan.
     */
    public static final String OTHER_STRATEGY = "Other";

    /**
     * A family as written: {@code single} means it's written with {@code cards} (no variants), as one
     * variant named like the family; otherwise each variant is a bundle named {@code "Family / Variant"}.
     * A {@code starter} bundle (one set of cards, exactly {@value #STARTER_CARDS}) is only offered as an
     * opening choice, never mid-draft; its {@code strategy} keeps the three opening choices different plans.
     * Missing {@code starter} reads as false (bundles from before starters).
     *
     * <p>{@code id} (YGO-77) is the bundle's stable number, unique across the files: it stays when the bundle is renamed, so
     * stats follow it. Every bundle in a file has one; the workshop keeps it on rename and gives a new bundle the next free one.
     * Stored workshop drafts from before ids read it as null and get the file's (by name) or a new one when loaded.
     */
    public record Family(String name, String why, List<String> exclusive, List<Variant> variants, Boolean single, Boolean starter,
                         String strategy, Unlocks.Condition lockedUntil, Integer id) {
        /** Without an id (YGO-77). */
        public Family(String name, String why, List<String> exclusive, List<Variant> variants, Boolean single, Boolean starter,
                      String strategy, Unlocks.Condition lockedUntil) {
            this(name, why, exclusive, variants, single, starter, strategy, lockedUntil, null);
        }

        /** The same family with this id. */
        public Family withId(Integer newId) {
            return new Family(name, why, exclusive, variants, single, starter, strategy, lockedUntil, newId);
        }

        /** A mid-draft family. */
        public Family(String name, String why, List<String> exclusive, List<Variant> variants, Boolean single) {
            this(name, why, exclusive, variants, single, false, null);
        }

        /** A bundle that isn't locked. */
        public Family(String name, String why, List<String> exclusive, List<Variant> variants, Boolean single, Boolean starter, String strategy) {
            this(name, why, exclusive, variants, single, starter, strategy, null);
        }

        public Family {
            name = name == null ? "" : name.strip();
            why = why == null ? "" : why;
            single = single != null && single;
            starter = starter != null && starter;
            strategy = strategy == null || strategy.isBlank() ? null : strategy.strip();
            exclusive = exclusive == null ? List.of() : List.copyOf(exclusive);
            variants = variants == null ? List.of() : List.copyOf(variants);
            // Locked until (YGO-54): a mid-draft bundle the draft doesn't offer until the deck meets it. Missing or empty: not locked.
            lockedUntil = lockedUntil == null || !lockedUntil.hasAny() ? null : lockedUntil;
        }

        /** Its bundles, one per variant. */
        public List<Definition> definitions(String set) {
            if (single) {
                Variant v = variants.getFirst();
                return List.of(new Definition(set, name, why, v.cards(), new LinkedHashSet<>(exclusive), name, starter, strategy, lockedUntil, id));
            }
            List<Definition> out = new ArrayList<>();
            for (Variant v : variants) {
                Set<String> ex = new LinkedHashSet<>(exclusive);
                ex.retainAll(v.cards());
                ex.addAll(v.exclusive());
                out.add(new Definition(set, name + VARIANT_SEPARATOR + v.name(), v.why() == null ? why : v.why(), v.cards(), ex, name));
            }
            return out;
        }

        /**
         * What's wrong with it as a family (empty when it's well formed); card names aren't checked
         * here, and nor is anything that depends on which cards are Extra Deck cards (see the overload;
         * the draft checks those once it has the catalog).
         */
        public List<String> problems() {
            return problems(null);
        }

        /**
         * As {@link #problems()}, knowing which cards are Extra Deck cards (YGO-52): they come free, so
         * a bundle needs a Main Deck card to take a pick, and a starter's {@value #STARTER_CARDS} are
         * Main Deck cards (its Extra Deck cards ride along).
         *
         * @param extraDeck which card names are Extra Deck cards; null when unknown (those checks are skipped)
         */
        public List<String> problems(java.util.function.Predicate<String> extraDeck) {
            List<String> out = new ArrayList<>();
            if (name.isBlank()) out.add("It needs a name");
            // A grouped family's bundles are named "Family / Variant", so its own name can't hold the separator; a lone bundle's can.
            if (!single && name.contains(VARIANT_SEPARATOR.strip())) out.add("A name can't contain '" + VARIANT_SEPARATOR.strip() + "'");
            if (variants.isEmpty()) out.add("It needs cards");
            if (single && variants.size() != 1) out.add("A bundle without variants has one set of cards");
            Set<String> names = new HashSet<>();
            Set<String> anyCard = new HashSet<>();
            for (Variant v : variants) {
                String label = single ? "It" : "Variant '" + v.name() + "'";
                if (!single) {
                    if (v.name() == null || v.name().isBlank()) out.add("Every variant needs a name");
                    else if (v.name().contains(VARIANT_SEPARATOR.strip())) out.add("A name can't contain '" + VARIANT_SEPARATOR.strip() + "'");
                    else if (!names.add(v.name())) out.add("Two variants are called '" + v.name() + "'");
                }
                // Extra Deck cards are extras (YGO-65): the maximum counts Main Deck cards only (all cards when unknown).
                // Not knowing which cards are Extra Deck cards (the file on its own), only the outer bound is checked;
                // the Main Deck count is checked once the bundle is resolved against the catalog.
                long main = extraDeck == null ? 0 : v.cards().stream().filter(extraDeck.negate()).count();
                long extra = extraDeck == null ? 0 : v.cards().size() - main;
                if (extraDeck == null && v.cards().size() > MAX_CARDS + OfferGenerator.EXTRA_DECK_MAX) {
                    out.add(label + " has more than " + (MAX_CARDS + OfferGenerator.EXTRA_DECK_MAX) + " cards");
                }
                if (v.cards().size() < MIN_CARDS || main > MAX_CARDS) {
                    out.add(label + " needs " + MIN_CARDS + " to " + MAX_CARDS + " cards (Extra Deck cards don't count towards the " + MAX_CARDS + ")");
                }
                if (extra > OfferGenerator.EXTRA_DECK_MAX) out.add(label + " has more than " + OfferGenerator.EXTRA_DECK_MAX + " Extra Deck cards");
                if (extraDeck != null && !v.cards().isEmpty() && v.cards().stream().allMatch(extraDeck)) out.add(label + " needs a Main Deck card");
                if (!v.cards().containsAll(v.exclusive())) out.add(label + " marks exclusive cards that aren't in it");
                anyCard.addAll(v.cards());
            }
            if (!anyCard.containsAll(exclusive)) out.add("It marks exclusive cards that none of its cards are");
            if (starter) {
                if (!single) out.add("A starter bundle has one set of cards");
                else if (extraDeck != null && variants.getFirst().cards().stream().filter(extraDeck.negate()).count() != STARTER_CARDS) {
                    out.add("A starter bundle has exactly " + STARTER_CARDS + " Main Deck cards");
                }
                if (strategy == null) out.add("A starter bundle needs a strategy");
                if (lockedUntil != null) out.add("A starter bundle can't be locked: nothing is held yet when it's offered");
            }
            if (lockedUntil != null) {
                if (!single) out.add("Only a bundle on its own can be locked");
                out.addAll(lockedUntil.problems());
                if (lockedUntil.bundles().contains(name)) out.add("It can't be unlocked by itself");
            }
            return out;
        }
    }

    /** Whether a family in the workshop's list comes from the file as is, is edited, or is new. */
    public enum Source { FILE, EDITED, NEW }

    /** A family in a set, with where it comes from. */
    public record SetFamily(Family family, Source source) {}

    private record BundleFile(String set, String text, List<Family> families) {}

    private record Built(String version, List<Resolved> bundles, Set<Long> exclusive, Set<Long> starterExclusive) {}

    private static final Logger log = LoggerFactory.getLogger(GauntletBundles.class);

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate cleanup;
    private final Map<String, BundleFile> files;
    /** Stored families by set, then family name; a null family deletes the file's. Loaded on first use (after Flyway). */
    private final Map<String, Map<String, Family>> stored = new LinkedHashMap<>();
    private volatile boolean loaded;
    private volatile List<Definition> merged;
    private volatile long changes;
    private volatile Built built;
    private final CatalogVersion catalogVersion;

    GauntletBundles(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager tx, CatalogVersion catalogVersion,
                    @Value("${app.gauntlet.bundles:classpath*:gauntlet/bundles/*.yaml}") String location) throws IOException {
        this.jdbc = jdbc;
        this.catalogVersion = catalogVersion;
        this.json = json;
        this.cleanup = CardRatings.cleanupTransaction(tx);
        Map<String, BundleFile> all = new LinkedHashMap<>();
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            String set = file.getFilename() == null ? "bundles" : file.getFilename().replaceFirst("\\.ya?ml$", "");
            try (InputStream in = file.getInputStream()) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                all.put(set, new BundleFile(set, text, parseFamilies(text, set)));
            }
        }
        this.files = all;
        log.info("Gauntlet bundles: {} families in {} file(s)", all.values().stream().mapToInt(f -> f.families().size()).sum(), all.size());
    }

    // ---- Reading files ----------------------------------------------------------------------------

    /** The bundles in a file, one per variant; a malformed family is logged and skipped. */
    static List<Definition> parse(InputStream yaml, String set) {
        String text;
        try {
            text = new String(yaml.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        List<Definition> out = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (Family f : parseFamilies(text, set)) {
            for (Definition d : f.definitions(set)) {
                if (names.add(d.name())) out.add(d);
                else log.warn("{}: bundle '{}' is defined twice", set, d.name());
            }
        }
        return out;
    }

    /** The families in a file, in order; a malformed one is logged and skipped. */
    static List<Family> parseFamilies(String yaml, String set) {
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        List<Family> out = new ArrayList<>();
        if (!(doc instanceof Map<?, ?> root) || !(root.get("bundles") instanceof List<?> list)) {
            log.warn("{}: no 'bundles' list", set);
            return out;
        }
        Set<String> names = new HashSet<>();
        for (Object item : list) {
            Family f = family(item);
            if (f == null) continue;
            List<String> problems = new ArrayList<>(f.problems());
            if (item instanceof Map<?, ?> m && m.containsKey("cards") && m.containsKey("variants")) {
                problems.add("it has both cards and variants; give each variant its cards");
            }
            if (!problems.isEmpty()) {
                log.warn("{}: bundle '{}' left out: {}", set, f.name(), String.join("; ", problems));
                continue;
            }
            if (!names.add(f.name())) {
                log.warn("{}: bundle '{}' is defined twice", set, f.name());
                continue;
            }
            out.add(f);
        }
        return out;
    }

    /** One family from a parsed YAML item, or null when it isn't a map. */
    private static Family family(Object item) {
        if (!(item instanceof Map<?, ?> b)) return null;
        String name = String.valueOf(b.get("name"));
        String why = b.get("why") == null ? "" : String.valueOf(b.get("why"));
        List<String> exclusive = strings(b.get("exclusive"));
        if (b.get("variants") instanceof List<?> variants) {
            List<Variant> vs = new ArrayList<>();
            for (Object v : variants) {
                if (v instanceof Map<?, ?> vm) {
                    vs.add(new Variant(vm.get("name") == null ? "" : String.valueOf(vm.get("name")),
                            vm.get("why") == null ? null : String.valueOf(vm.get("why")), strings(vm.get("cards")), strings(vm.get("exclusive"))));
                }
            }
            return new Family(name, why, exclusive, vs, false);
        }
        Unlocks.Condition lockedUntil = null;
        if (b.get("lockedUntil") instanceof Map<?, ?> l) {
            lockedUntil = new Unlocks.Condition(strings(l.get("cards")), strings(l.get("bundles")),
                    l.get("archetype") == null ? null : String.valueOf(l.get("archetype")),
                    l.get("atLeast") instanceof Number n ? n.intValue() : null,
                    l.get("monsters") == null ? null : String.valueOf(l.get("monsters")),
                    l.get("monstersAtLeast") instanceof Number m ? m.intValue() : null,
                    Boolean.TRUE.equals(l.get("differentNames")));
        }
        return new Family(name, why, exclusive, List.of(new Variant(name, null, strings(b.get("cards")), List.of())), true,
                Boolean.TRUE.equals(b.get("starter")), b.get("strategy") == null ? null : String.valueOf(b.get("strategy")), lockedUntil,
                b.get("id") instanceof Number id ? id.intValue() : null);
    }

    @SuppressWarnings("unchecked")
    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> l)) return List.of();
        return ((List<Object>) l).stream().map(String::valueOf).toList();
    }

    // ---- What the draft uses --------------------------------------------------------------------

    /** Every bundle (one per variant) across the sets, with the workshop's changes. */
    public List<Definition> definitions() {
        ensureLoaded();
        List<Definition> m = merged;
        if (m != null) return m;
        synchronized (this) {
            if (merged != null) return merged;
            List<Definition> all = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (String set : sets()) {
                for (SetFamily sf : families(set)) {
                    for (Definition d : sf.family().definitions(set)) {
                        if (names.add(d.name())) all.add(d);
                        else log.warn("{}: bundle '{}' is defined twice (names are unique across files)", set, d.name());
                    }
                }
            }
            merged = List.copyOf(all);
            return merged;
        }
    }

    /** The family a bundle name belongs to: its own name for a family of one, or one no longer in the files. */
    public String familyOf(String name) {
        return definitions().stream().filter(d -> d.name().equals(name)).map(Definition::family).findFirst().orElse(name);
    }

    /** Every bundle whose cards the catalog has. */
    public List<Resolved> all() {
        return build().bundles();
    }

    public Resolved byName(String name) {
        return all().stream().filter(b -> b.name().equals(name)).findFirst().orElse(null);
    }

    /**
     * Cards never offered on their own while bundles (starter or mid-draft) are on: those any bundle
     * marks "only in bundles" (a flag that belongs to the card), and every Ritual Monster and Ritual Spell.
     */
    public Set<Long> exclusive() {
        return build().exclusive();
    }

    /**
     * Cards never offered on their own while the opening offers starter bundles: those a starter
     * bundle marks exclusive, and every Ritual Monster and Ritual Spell.
     */
    public Set<Long> starterExclusive() {
        return build().starterExclusive();
    }

    // ---- The workshop (YGO-51) ------------------------------------------------------------------

    /** The bundle sets: the files, plus any set only the workshop has families in. */
    public List<String> sets() {
        ensureLoaded();
        Set<String> out = new LinkedHashSet<>(files.keySet());
        synchronized (stored) {
            out.addAll(stored.keySet());
        }
        return List.copyOf(out);
    }

    /** The set's families in order: the file's (as edited, less deletions), then new ones by name. */
    public List<SetFamily> families(String set) {
        ensureLoaded();
        Map<String, Family> edits;
        synchronized (stored) {
            edits = new LinkedHashMap<>(stored.getOrDefault(set, Map.of()));
        }
        List<SetFamily> out = new ArrayList<>();
        BundleFile file = files.get(set);
        Set<String> inFile = new HashSet<>();
        if (file != null) {
            for (Family f : file.families()) {
                inFile.add(f.name());
                if (!edits.containsKey(f.name())) out.add(new SetFamily(f, Source.FILE));
                else if (edits.get(f.name()) != null) out.add(new SetFamily(edits.get(f.name()), Source.EDITED));
            }
        }
        edits.entrySet().stream().filter(e -> !inFile.contains(e.getKey()) && e.getValue() != null)
                .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> out.add(new SetFamily(e.getValue(), Source.NEW)));
        return out;
    }

    /** Whether the committed file has a family of this name. */
    public boolean inFile(String set, String family) {
        BundleFile file = files.get(set);
        return file != null && file.families().stream().anyMatch(f -> f.name().equals(family));
    }

    /**
     * Saves a family (replacing {@code previous} when it's renamed). The caller has checked it;
     * stored edits matching the file are kept off the table.
     */
    public void save(String set, String previous, Family family, Long userId) {
        ensureLoaded();
        family = family.withId(idFor(set, previous != null ? previous : family.name()));
        if (previous != null && !previous.equals(family.name())) delete(set, previous, userId);
        Family fromFile = fileFamily(set, family.name());
        if (family.equals(fromFile)) {
            revert(set, family.name());
            return;
        }
        jdbc.sql("""
                        insert into gauntlet_bundle_draft (rating_set, family, definition, updated_by) values (:s, :f, cast(:d as jsonb), :u)
                        on conflict (rating_set, family) do update
                            set definition = excluded.definition, updated_by = excluded.updated_by, updated_at = now()""")
                .param("s", set).param("f", family.name()).param("d", json.writeValueAsString(family))
                .param("u", userId, java.sql.Types.BIGINT).update();
        put(set, family.name(), family);
    }

    /** Deletes a family: a stored deletion for the file's, or just the stored one for a new family. */
    public void delete(String set, String family, Long userId) {
        ensureLoaded();
        if (fileFamily(set, family) == null) {
            revert(set, family);
            return;
        }
        jdbc.sql("""
                        insert into gauntlet_bundle_draft (rating_set, family, definition, updated_by) values (:s, :f, null, :u)
                        on conflict (rating_set, family) do update set definition = null, updated_by = excluded.updated_by, updated_at = now()""")
                .param("s", set).param("f", family).param("u", userId, java.sql.Types.BIGINT).update();
        put(set, family, null);
    }

    /** Drops the workshop's change to a family: back to the file's (or gone, for a new one). */
    public void revert(String set, String family) {
        ensureLoaded();
        jdbc.sql("delete from gauntlet_bundle_draft where rating_set = :s and family = :f").param("s", set).param("f", family).update();
        synchronized (stored) {
            Map<String, Family> m = stored.get(set);
            if (m != null) {
                m.remove(family);
                if (m.isEmpty()) stored.remove(set);
            }
        }
        changed();
    }

    /** How many of the set's families the workshop has changed (edited, new or deleted) since the file. */
    public int unexported(String set) {
        ensureLoaded();
        synchronized (stored) {
            return stored.getOrDefault(set, Map.of()).size();
        }
    }

    /**
     * The set's file with the workshop's changes: edited families replaced where they are, deleted
     * ones removed, new ones added at the end; everything else (comments, order, spacing) as it was.
     */
    public String export(String set) {
        ensureLoaded();
        Map<String, Family> edits;
        synchronized (stored) {
            edits = new LinkedHashMap<>(stored.getOrDefault(set, Map.of()));
        }
        BundleFile file = files.get(set);
        return rewrite(file != null ? file.text() : "bundles:\n", edits);
    }

    /**
     * A bundles file's text with {@code edits} applied: by family name, a family replaces the file's
     * entry where it is, null removes it, and families the file doesn't have go at the end.
     * Everything else is kept as it was. An entry is a line starting {@code "  - "} and the lines
     * after it indented 4 or more.
     */
    static String rewrite(String text, Map<String, Family> edits) {
        List<String> lines = new ArrayList<>(text.lines().toList());
        StringBuilder out = new StringBuilder();
        Set<String> written = new HashSet<>();
        int i = 0;
        while (i < lines.size()) {
            String line = lines.get(i);
            if (!line.startsWith("  - ")) {
                out.append(line).append('\n');
                i++;
                continue;
            }
            int end = i + 1;
            while (true) {
                while (end < lines.size() && lines.get(end).startsWith("    ")) end++;
                // A comment (or blank) line followed by more of this entry's keys is inside the entry: without this,
                // replacing the entry left the keys after the comment behind, attached to it as duplicates (YGO-67).
                int next = end;
                while (next < lines.size() && (lines.get(next).isBlank() || lines.get(next).stripLeading().startsWith("#"))) next++;
                if (next > end && next < lines.size() && lines.get(next).startsWith("    ")) end = next;
                else break;
            }
            List<String> block = lines.subList(i, end);
            Family f = family(blockItem(block));
            String name = f == null ? null : f.name();
            if (name != null && edits.containsKey(name)) {
                written.add(name);
                Family edit = edits.get(name);
                if (edit != null) out.append(yaml(edit));
                // Comments that were inside the entry (a section heading) are kept, after it.
                block.stream().filter(l -> l.stripLeading().startsWith("#")).forEach(l -> out.append(l).append('\n'));
            } else {
                block.forEach(l -> out.append(l).append('\n'));
            }
            i = end;
        }
        List<Family> added = edits.entrySet().stream().filter(e -> !written.contains(e.getKey()) && e.getValue() != null)
                .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER)).map(Map.Entry::getValue).toList();
        if (!added.isEmpty()) {
            if (!out.toString().endsWith("\n\n")) out.append('\n');
            out.append("  # ---- Added in the bundle workshop ---------------------------------------------------------\n\n");
            added.forEach(f -> out.append(yaml(f)));
        }
        return out.toString();
    }

    private static Object blockItem(List<String> block) {
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(String.join("\n", block));
        return doc instanceof List<?> l && !l.isEmpty() ? l.getFirst() : null;
    }

    /** A family as the bundles file writes it (one list item, two-space indented). */
    static String yaml(Family f) {
        StringBuilder out = new StringBuilder();
        out.append("  - name: ").append(quote(f.name())).append('\n');
        if (f.id() != null) out.append("    id: ").append(f.id()).append('\n');
        if (f.starter()) out.append("    starter: true\n");
        if (f.strategy() != null) out.append("    strategy: ").append(quote(f.strategy())).append('\n');
        if (!f.why().isBlank()) out.append("    why: ").append(quote(f.why())).append('\n');
        if (f.single()) {
            out.append("    cards: ").append(list(f.variants().getFirst().cards())).append('\n');
            if (!f.exclusive().isEmpty()) out.append("    exclusive: ").append(list(f.exclusive())).append('\n');
            Unlocks.Condition l = f.lockedUntil();
            if (l != null) {
                out.append("    lockedUntil:\n");
                if (!l.cards().isEmpty()) out.append("      cards: ").append(list(l.cards())).append('\n');
                if (!l.bundles().isEmpty()) out.append("      bundles: ").append(list(l.bundles())).append('\n');
                if (l.archetype() != null) {
                    out.append("      archetype: ").append(quote(l.archetype())).append('\n');
                    out.append("      atLeast: ").append(l.atLeast()).append('\n');
                    if (l.differentNames()) out.append("      differentNames: true\n");
                }
                if (l.monsters() != null) {
                    out.append("      monsters: ").append(quote(l.monsters())).append('\n');
                    out.append("      monstersAtLeast: ").append(l.monstersAtLeast()).append('\n');
                }
            }
            return out.toString();
        }
        if (!f.exclusive().isEmpty()) out.append("    exclusive: ").append(list(f.exclusive())).append('\n');
        out.append("    variants:\n");
        for (Variant v : f.variants()) {
            out.append("      - name: ").append(quote(v.name())).append('\n');
            if (v.why() != null) out.append("        why: ").append(quote(v.why())).append('\n');
            out.append("        cards: ").append(list(v.cards())).append('\n');
            if (!v.exclusive().isEmpty()) out.append("        exclusive: ").append(list(v.exclusive())).append('\n');
        }
        return out.toString();
    }

    private static String list(List<String> items) {
        return "[" + String.join(", ", items.stream().map(GauntletBundles::quote).toList()) + "]";
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Re-reads the stored families (tests truncate the table between cases). */
    public synchronized void reload() {
        loaded = false;
        ensureLoaded();
    }

    /** Loads (and drops stored families the committed file already has) at startup, after Flyway. */
    @EventListener(ApplicationReadyEvent.class)
    void loadAtStartup() {
        ensureLoaded();
    }

    // ---- Internals ----------------------------------------------------------------------------

    private Family fileFamily(String set, String name) {
        BundleFile file = files.get(set);
        if (file == null) return null;
        return file.families().stream().filter(f -> f.name().equals(name)).findFirst().orElse(null);
    }

    private void put(String set, String family, Family f) {
        synchronized (stored) {
            stored.computeIfAbsent(set, k -> new LinkedHashMap<>()).put(family, f);
        }
        changed();
    }

    private void changed() {
        merged = null;
        changes++;
    }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (this) {
            if (loaded) return;
            record Row(String set, String family, String definition) {}
            List<Row> rows = jdbc.sql("select rating_set, family, definition::text from gauntlet_bundle_draft")
                    .query((rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3))).list();
            int dropped = 0;
            synchronized (stored) {
                stored.clear();
                for (Row r : rows) {
                    Family f = r.definition() == null ? null : json.readValue(r.definition(), Family.class);
                    Family fromFile = fileFamily(r.set(), r.family());
                    // A draft stored before ids (YGO-77) compares with the file as if it had the file's.
                    if (f != null && f.id() == null && fromFile != null) f = f.withId(fromFile.id());
                    if (Objects.equals(f, fromFile)) {
                        // The committed file already says this (an export was committed): the file is the source again.
                        cleanup.executeWithoutResult(t -> jdbc.sql("delete from gauntlet_bundle_draft where rating_set = :s and family = :f")
                                .param("s", r.set()).param("f", r.family()).update());
                        dropped++;
                    } else {
                        stored.computeIfAbsent(r.set(), k -> new LinkedHashMap<>()).put(r.family(), f);
                    }
                }
            }
            if (!rows.isEmpty()) log.info("Gauntlet bundles: {} workshop change(s), {} already in the files and dropped", rows.size() - dropped, dropped);
            splitStoredVariants();
            giveStoredIds();
            loaded = true;
            changed();
        }
    }

    /**
     * The id a saved bundle keeps (YGO-77): the one it had under {@code name} (a stored edit's, else the file's), or the
     * next free one for a new bundle.
     */
    private Integer idFor(String set, String name) {
        Family before;
        synchronized (stored) {
            before = stored.getOrDefault(set, Map.of()).get(name);
        }
        if (before == null) before = fileFamily(set, name);
        return before != null && before.id() != null ? before.id() : nextId();
    }

    /** One more than the highest id in any file or stored edit. */
    private int nextId() {
        int max = files.values().stream().flatMap(f -> f.families().stream()).map(Family::id).filter(Objects::nonNull)
                .mapToInt(Integer::intValue).max().orElse(0);
        synchronized (stored) {
            for (Map<String, Family> m : stored.values()) {
                for (Family f : m.values()) if (f != null && f.id() != null) max = Math.max(max, f.id());
            }
        }
        return max + 1;
    }

    /** Stored edits from before ids (YGO-77) get the file's id by name, or a new one (in memory; saved with the next edit). */
    private void giveStoredIds() {
        synchronized (stored) {
            for (var set : stored.entrySet()) {
                for (var e : set.getValue().entrySet()) {
                    Family f = e.getValue();
                    if (f == null || f.id() != null) continue;
                    Family file = fileFamily(set.getKey(), e.getKey());
                    e.setValue(f.withId(file != null && file.id() != null ? file.id() : nextId()));
                }
            }
        }
    }

    /**
     * The workshop works with lone bundles (Theo, 2026-11-30): a stored family with variants is split
     * into one stored bundle per variant, keeping its name ("Toon World / Gemini Elf") so its tier and
     * past offers still match, and the family itself is removed (a deletion, if the file has it).
     * Families with variants in the committed files are left as they are.
     */
    private void splitStoredVariants() {
        List<Map.Entry<String, Family>> grouped = new ArrayList<>();
        synchronized (stored) {
            stored.forEach((set, families) -> families.forEach((name, f) -> {
                if (f != null && !f.single()) grouped.add(Map.entry(set, f));
            }));
        }
        for (Map.Entry<String, Family> e : grouped) {
            String set = e.getKey();
            Family f = e.getValue();
            cleanup.executeWithoutResult(t -> {
                for (Definition d : f.definitions(set)) {
                    Family lone = new Family(d.name(), d.why(), List.copyOf(d.exclusive()), List.of(new Variant(d.name(), null, d.cards(), List.of())), true);
                    jdbc.sql("""
                                    insert into gauntlet_bundle_draft (rating_set, family, definition) values (:s, :f, cast(:d as jsonb))
                                    on conflict (rating_set, family) do update set definition = excluded.definition, updated_at = now()""")
                            .param("s", set).param("f", lone.name()).param("d", json.writeValueAsString(lone)).update();
                    synchronized (stored) {
                        stored.computeIfAbsent(set, k -> new LinkedHashMap<>()).put(lone.name(), lone);
                    }
                }
                boolean inFile = fileFamily(set, f.name()) != null;
                if (inFile) {
                    jdbc.sql("update gauntlet_bundle_draft set definition = null, updated_at = now() where rating_set = :s and family = :f")
                            .param("s", set).param("f", f.name()).update();
                } else {
                    jdbc.sql("delete from gauntlet_bundle_draft where rating_set = :s and family = :f").param("s", set).param("f", f.name()).update();
                }
                synchronized (stored) {
                    if (inFile) stored.get(set).put(f.name(), null);
                    else stored.get(set).remove(f.name());
                }
            });
            log.info("Gauntlet bundles: split '{}' into {} bundles", f.name(), f.variants().size());
        }
    }

    private Built build() {
        String version = catalogVersion.current()
                + ":" + changes;
        Built b = built;
        if (b != null && b.version().equals(version)) return b;
        synchronized (this) {
            if (built != null && built.version().equals(version)) return built;
            List<Definition> definitions = definitions();
            Set<String> wanted = new HashSet<>();
            definitions.forEach(d -> wanted.addAll(d.cards()));
            // kind is null for an Extra Deck card (extra), which a bundle carries free (YGO-52).
            record Card(long id, CardKind kind, boolean extra, LocalDate released, long passcode) {}
            Map<String, Card> byName = new HashMap<>();
            if (!wanted.isEmpty()) {
                jdbc.sql("select id, name, frame_type, tcg_date, passcodes[1] as passcode from card where name in (:names)").param("names", wanted)
                        .query((rs, n) -> Map.entry(rs.getString("name"), new Card(rs.getLong("id"),
                                CardKind.ofFrame(rs.getString("frame_type")), CardKind.isExtraDeck(rs.getString("frame_type")),
                                rs.getObject("tcg_date", LocalDate.class), rs.getLong("passcode"))))
                        .list().forEach(e -> byName.putIfAbsent(e.getKey(), e.getValue()));
            }
            List<Resolved> bundles = new ArrayList<>();
            Set<Long> exclusive = new HashSet<>(), starterExclusive = new HashSet<>();
            for (Definition d : definitions) {
                List<String> missing = d.cards().stream()
                        .filter(n -> !byName.containsKey(n) || (byName.get(n).kind() == null && !byName.get(n).extra())
                                || byName.get(n).released() == null).toList();
                if (!missing.isEmpty()) {
                    log.debug("Gauntlet bundle '{}' left out: not released Main or Extra Deck cards in the catalog: {}", d.name(), missing);
                    continue;
                }
                List<Card> cards = d.cards().stream().map(byName::get).toList();
                if (cards.stream().allMatch(Card::extra)) {
                    log.debug("Gauntlet bundle '{}' left out: it has no Main Deck card to take a pick", d.name());
                    continue;
                }
                if (cards.stream().filter(c -> !c.extra()).count() > MAX_CARDS) {
                    log.warn("Gauntlet bundle '{}' left out: more than {} Main Deck cards", d.name(), MAX_CARDS);
                    continue;
                }
                if (d.starter() && cards.stream().filter(c -> !c.extra()).count() != STARTER_CARDS) {
                    log.warn("Gauntlet starter bundle '{}' left out: it needs exactly {} Main Deck cards", d.name(), STARTER_CARDS);
                    continue;
                }
                bundles.add(new Resolved(d.set(), d.name(), d.why(), cards.stream().map(Card::id).toList(),
                        cards.stream().map(Card::kind).toList(), cards.stream().map(Card::released).max(LocalDate::compareTo).orElseThrow(),
                        d.family(), cards.stream().map(Card::passcode).toList(), d.starter(), d.strategy(), d.lockedUntil(), d.id()));
                // "Only in bundles" belongs to the card (Theo, 2026-11-30): marked in any bundle, starter or not, it's never offered loose.
                d.exclusive().forEach(n -> { exclusive.add(byName.get(n).id()); starterExclusive.add(byName.get(n).id()); });
            }
            List<Long> rituals = jdbc.sql("select id from card where frame_type in (" + ALWAYS_IN_BUNDLES_FRAMES + ") or (frame_type = 'spell' and race = 'Ritual')")
                    .query(Long.class).list();
            exclusive.addAll(rituals);
            starterExclusive.addAll(rituals);
            built = new Built(version, List.copyOf(bundles), Set.copyOf(exclusive), Set.copyOf(starterExclusive));
            return built;
        }
    }
}
