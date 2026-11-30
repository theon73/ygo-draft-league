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
 * <p>Like {@link GauntletPackages}, names are resolved against the catalog on use and again after a
 * catalog change; a bundle with a name the catalog doesn't have is logged and left out. Whether a
 * bundle fits an offer (cutoff, copy limits, picks left) is {@link OfferGenerator}'s and
 * {@link GauntletService}'s call.
 */
@Component
public class GauntletBundles {

    public static final int MIN_CARDS = 2;
    public static final int MAX_CARDS = 5;

    /** A bundle as written in its file ({@code set} is the file's name without .yaml). */
    public record Definition(String set, String name, String why, List<String> cards, Set<String> exclusive) {}

    /** A bundle resolved against the catalog: card ids in order (repeats for copies), each card's kind, the latest release among them. */
    public record Resolved(String set, String name, String why, List<Long> cardIds, List<CardKind> kinds, LocalDate latestRelease) {}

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
            String name = String.valueOf(b.get("name"));
            if (!(b.get("cards") instanceof List<?> c) || c.size() < MIN_CARDS || c.size() > MAX_CARDS) {
                log.warn("{}: bundle '{}' needs {} to {} cards", set, name, MIN_CARDS, MAX_CARDS);
                continue;
            }
            List<String> cards = ((List<Object>) c).stream().map(String::valueOf).toList();
            Set<String> exclusive = new LinkedHashSet<>();
            if (b.get("exclusive") instanceof List<?> e) ((List<Object>) e).forEach(x -> exclusive.add(String.valueOf(x)));
            if (!cards.containsAll(exclusive)) {
                log.warn("{}: bundle '{}' marks exclusive cards that aren't in it", set, name);
                continue;
            }
            if (!names.add(name)) {
                log.warn("{}: bundle '{}' is defined twice", set, name);
                continue;
            }
            out.add(new Definition(set, name, b.get("why") == null ? "" : String.valueOf(b.get("why")), cards, exclusive));
        }
        return out;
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
            record Card(long id, CardKind kind, LocalDate released) {}
            Map<String, Card> byName = new HashMap<>();
            if (!wanted.isEmpty()) {
                jdbc.sql("select id, name, frame_type, tcg_date from card where name in (:names)").param("names", wanted)
                        .query((rs, n) -> Map.entry(rs.getString("name"), new Card(rs.getLong("id"),
                                CardKind.ofFrame(rs.getString("frame_type")), rs.getObject("tcg_date", LocalDate.class))))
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
                        cards.stream().map(Card::kind).toList(), cards.stream().map(Card::released).max(LocalDate::compareTo).orElseThrow()));
                d.exclusive().forEach(n -> exclusive.add(byName.get(n).id()));
            }
            exclusive.addAll(jdbc.sql("select id from card where frame_type in ('ritual', 'ritual_pendulum') or (frame_type = 'spell' and race = 'Ritual')")
                    .query(Long.class).list());
            built = new Built(version, List.copyOf(bundles), Set.copyOf(exclusive));
            return built;
        }
    }
}
