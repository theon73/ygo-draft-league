package com.ygoleague.gauntlet;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Gauntlet bundles (YGO-47): 2 to 5 cards that only work together (a ritual and its spell, three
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
 * <p>Like {@link GauntletPackages}, names are resolved against the catalog on use and again after a
 * catalog change; a bundle with a name the catalog doesn't have is logged and left out. Whether a
 * bundle fits an offer (cutoff, copy limits, picks left) is {@link OfferGenerator}'s and
 * {@link GauntletService}'s call.
 */
@Component
public class GauntletBundles {

    public static final int MIN_CARDS = 2;
    public static final int MAX_CARDS = 5;

    /** Separates a family's name from its variant's in a variant bundle's name. */
    public static final String VARIANT_SEPARATOR = " / ";

    /**
     * A bundle as written in its file ({@code set} is the file's name without .yaml): one variant of
     * {@code family}, or the whole family when it has no variants (then {@code name} equals {@code family}).
     */
    public record Definition(String set, String name, String why, List<String> cards, Set<String> exclusive, String family) {
        /** A bundle without variants: a family of one. */
        public Definition(String set, String name, String why, List<String> cards, Set<String> exclusive) {
            this(set, name, why, cards, exclusive, name);
        }
    }

    /**
     * A bundle resolved against the catalog: card ids in order (repeats for copies), their passcodes
     * (for its tier's seed), each card's kind, the latest release among them, and its family.
     */
    public record Resolved(String set, String name, String why, List<Long> cardIds, List<CardKind> kinds, LocalDate latestRelease,
                           String family, List<Long> passcodes) {}

    private record Built(String version, List<Resolved> bundles, Set<Long> exclusive) {}

    private static final Logger log = LoggerFactory.getLogger(GauntletBundles.class);

    private final JdbcClient jdbc;
    private final List<Definition> definitions;
    private volatile Built built;

    GauntletBundles(JdbcClient jdbc, @Value("${app.gauntlet.bundles:classpath*:gauntlet/bundles/*.yaml}") String location) throws IOException {
        this.jdbc = jdbc;
        List<Definition> all = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            String set = file.getFilename() == null ? "bundles" : file.getFilename().replaceFirst("\\.ya?ml$", "");
            try (InputStream in = file.getInputStream()) {
                for (Definition d : parse(in, set)) {
                    if (names.add(d.name())) all.add(d);
                    else log.warn("{}: bundle '{}' is defined twice (names are unique across files)", set, d.name());
                }
            }
        }
        this.definitions = List.copyOf(all);
        log.info("Gauntlet bundles: {} defined", definitions.size());
    }

    /** The bundles in a file; a malformed bundle is logged and skipped. */
    @SuppressWarnings("unchecked")
    static List<Definition> parse(InputStream yaml, String set) {
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        List<Definition> out = new ArrayList<>();
        if (!(doc instanceof Map<?, ?> root) || !(root.get("bundles") instanceof List<?> list)) {
            log.warn("{}: no 'bundles' list", set);
            return out;
        }
        Set<String> names = new HashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> b)) continue;
            String family = String.valueOf(b.get("name"));
            String why = b.get("why") == null ? "" : String.valueOf(b.get("why"));
            Set<String> familyExclusive = names(b.get("exclusive"));
            if (b.get("variants") instanceof List<?> variants) {
                if (b.containsKey("cards")) {
                    log.warn("{}: bundle '{}' has both cards and variants; give each variant its cards", set, family);
                    continue;
                }
                List<Definition> parsed = new ArrayList<>();
                Set<String> anyCard = new HashSet<>();
                for (Object v : variants) {
                    if (!(v instanceof Map<?, ?> vm)) continue;
                    String name = family + VARIANT_SEPARATOR + vm.get("name");
                    List<String> cards = cards(vm.get("cards"), set, name);
                    if (cards == null) continue;
                    anyCard.addAll(cards);
                    // The family's exclusive cards apply to the variants that hold them, plus the variant's own.
                    Set<String> exclusive = new LinkedHashSet<>(familyExclusive);
                    exclusive.retainAll(cards);
                    Set<String> own = names(vm.get("exclusive"));
                    if (!cards.containsAll(own)) {
                        log.warn("{}: bundle '{}' marks exclusive cards that aren't in it", set, name);
                        continue;
                    }
                    exclusive.addAll(own);
                    parsed.add(new Definition(set, name, vm.get("why") == null ? why : String.valueOf(vm.get("why")), cards, exclusive, family));
                }
                if (!anyCard.containsAll(familyExclusive)) {
                    log.warn("{}: bundle '{}' marks exclusive cards that none of its variants hold", set, family);
                    continue;
                }
                if (parsed.isEmpty()) {
                    log.warn("{}: bundle '{}' has no usable variants", set, family);
                    continue;
                }
                if (!names.add(family)) {
                    log.warn("{}: bundle '{}' is defined twice", set, family);
                    continue;
                }
                for (Definition d : parsed) {
                    if (names.add(d.name())) out.add(d);
                    else log.warn("{}: bundle '{}' is defined twice", set, d.name());
                }
                continue;
            }
            List<String> cards = cards(b.get("cards"), set, family);
            if (cards == null) continue;
            if (!cards.containsAll(familyExclusive)) {
                log.warn("{}: bundle '{}' marks exclusive cards that aren't in it", set, family);
                continue;
            }
            if (!names.add(family)) {
                log.warn("{}: bundle '{}' is defined twice", set, family);
                continue;
            }
            out.add(new Definition(set, family, why, cards, familyExclusive));
        }
        return out;
    }

    /** A bundle's card names, or null (logged) when it doesn't have {@value #MIN_CARDS} to {@value #MAX_CARDS}. */
    @SuppressWarnings("unchecked")
    private static List<String> cards(Object value, String set, String name) {
        if (!(value instanceof List<?> c) || c.size() < MIN_CARDS || c.size() > MAX_CARDS) {
            log.warn("{}: bundle '{}' needs {} to {} cards", set, name, MIN_CARDS, MAX_CARDS);
            return null;
        }
        return ((List<Object>) c).stream().map(String::valueOf).toList();
    }

    @SuppressWarnings("unchecked")
    private static Set<String> names(Object value) {
        Set<String> out = new LinkedHashSet<>();
        if (value instanceof List<?> e) ((List<Object>) e).forEach(x -> out.add(String.valueOf(x)));
        return out;
    }

    /** The family a bundle name belongs to: its own name for a family of one, or one no longer in the files. */
    public String familyOf(String name) {
        return definitions.stream().filter(d -> d.name().equals(name)).map(Definition::family).findFirst().orElse(name);
    }

    public List<Definition> definitions() {
        return definitions;
    }

    /** Every bundle whose cards the catalog has. */
    public List<Resolved> all() {
        return build().bundles();
    }

    public Resolved byName(String name) {
        return all().stream().filter(b -> b.name().equals(name)).findFirst().orElse(null);
    }

    /**
     * Cards never offered on their own while bundles are on: those a bundle marks exclusive, and
     * every Ritual Monster and Ritual Spell (they come in bundles instead).
     */
    public Set<Long> exclusive() {
        return build().exclusive();
    }

    private Built build() {
        String version = jdbc.sql("select count(*) || ':' || coalesce(max(updated_at)::text, '') from card").query(String.class).single();
        Built b = built;
        if (b != null && b.version().equals(version)) return b;
        synchronized (this) {
            if (built != null && built.version().equals(version)) return built;
            Set<String> wanted = new HashSet<>();
            definitions.forEach(d -> wanted.addAll(d.cards()));
            record Card(long id, CardKind kind, LocalDate released, long passcode) {}
            Map<String, Card> byName = new HashMap<>();
            if (!wanted.isEmpty()) {
                jdbc.sql("select id, name, frame_type, tcg_date, passcodes[1] as passcode from card where name in (:names)").param("names", wanted)
                        .query((rs, n) -> Map.entry(rs.getString("name"), new Card(rs.getLong("id"),
                                CardKind.ofFrame(rs.getString("frame_type")), rs.getObject("tcg_date", LocalDate.class), rs.getLong("passcode"))))
                        .list().forEach(e -> byName.putIfAbsent(e.getKey(), e.getValue()));
            }
            List<Resolved> bundles = new ArrayList<>();
            Set<Long> exclusive = new HashSet<>();
            for (Definition d : definitions) {
                List<String> missing = d.cards().stream()
                        .filter(n -> !byName.containsKey(n) || byName.get(n).kind() == null || byName.get(n).released() == null).toList();
                if (!missing.isEmpty()) {
                    log.warn("Gauntlet bundle '{}' left out: not released Main Deck cards in the catalog: {}", d.name(), missing);
                    continue;
                }
                List<Card> cards = d.cards().stream().map(byName::get).toList();
                bundles.add(new Resolved(d.set(), d.name(), d.why(), cards.stream().map(Card::id).toList(),
                        cards.stream().map(Card::kind).toList(), cards.stream().map(Card::released).max(LocalDate::compareTo).orElseThrow(),
                        d.family(), cards.stream().map(Card::passcode).toList()));
                d.exclusive().forEach(n -> exclusive.add(byName.get(n).id()));
            }
            exclusive.addAll(jdbc.sql("select id from card where frame_type in ('ritual', 'ritual_pendulum') or (frame_type = 'spell' and race = 'Ritual')")
                    .query(Long.class).list());
            built = new Built(version, List.copyOf(bundles), Set.copyOf(exclusive));
            return built;
        }
    }
}
