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
 * Gauntlet packages (YGO-44): hand-made bundles of 5 cards that open a draft, read from
 * {@code gauntlet/packages/*.yaml} (see the file's header for the fields).
 *
 * <p>Names are resolved to catalog cards on use, and again when the catalog changes, the same way
 * as {@link SynergyIndexCache}. A package with a name the catalog doesn't have is logged and left
 * out rather than failing startup; {@code GauntletDataFilesTest} keeps the committed files
 * well-formed. Which packages fit a given Gauntlet (cutoff, ban list, proportions) is
 * {@link GauntletService}'s call.
 */
@Component
public class GauntletPackages {

    /** A package as written in the file. */
    public record Definition(String name, String strategy, String why, List<String> cards, Set<String> exclusive) {}

    /**
     * A package resolved against the catalog: its card ids in order (repeats for copies), each
     * card's kind, and the latest release date among them (the earliest cutoff it can be offered at).
     */
    public record Resolved(String name, String strategy, String why, List<Long> cardIds, List<CardKind> kinds,
                           LocalDate latestRelease) {}

    private record Built(String version, List<Resolved> packages, Set<Long> exclusive) {}

    private static final Logger log = LoggerFactory.getLogger(GauntletPackages.class);

    private final JdbcClient jdbc;
    private final List<Definition> definitions;
    private volatile Built built;

    GauntletPackages(JdbcClient jdbc, @Value("${app.gauntlet.packages:classpath*:gauntlet/packages/*.yaml}") String location)
            throws IOException {
        this.jdbc = jdbc;
        List<Definition> all = new ArrayList<>();
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            try (InputStream in = file.getInputStream()) {
                all.addAll(parse(in, file.getFilename()));
            }
        }
        this.definitions = List.copyOf(all);
        log.info("Gauntlet packages: {} defined", definitions.size());
    }

    /** The packages in a file; a malformed package is logged and skipped. */
    @SuppressWarnings("unchecked")
    static List<Definition> parse(InputStream yaml, String fileName) {
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        List<Definition> out = new ArrayList<>();
        if (!(doc instanceof Map<?, ?> root) || !(root.get("packages") instanceof List<?> list)) {
            log.warn("{}: no 'packages' list", fileName);
            return out;
        }
        Set<String> names = new HashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> p)) continue;
            String name = String.valueOf(p.get("name"));
            Object cards = p.get("cards");
            Object exclusive = p.get("exclusive");
            if (!(cards instanceof List<?> c) || c.size() != 5) {
                log.warn("{}: package '{}' needs exactly 5 cards", fileName, name);
                continue;
            }
            List<String> cardNames = ((List<Object>) c).stream().map(String::valueOf).toList();
            Set<String> ex = new LinkedHashSet<>();
            if (exclusive instanceof List<?> e) ((List<Object>) e).forEach(x -> ex.add(String.valueOf(x)));
            if (!cardNames.containsAll(ex)) {
                log.warn("{}: package '{}' marks exclusive cards that aren't in it", fileName, name);
                continue;
            }
            if (!names.add(name)) {
                log.warn("{}: package '{}' is defined twice", fileName, name);
                continue;
            }
            out.add(new Definition(name, String.valueOf(p.get("strategy")), String.valueOf(p.get("why")), cardNames, ex));
        }
        return out;
    }

    /** Every package whose cards the catalog has. */
    public List<Resolved> all() {
        return build().packages();
    }

    /**
     * Cards that are never offered on their own: those a package marks exclusive, and every Ritual
     * Monster and Ritual Spell (dead without their partner, so only offered inside packages).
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
            List<Resolved> packages = new ArrayList<>();
            Set<Long> exclusive = new HashSet<>();
            for (Definition d : definitions) {
                List<String> missing = d.cards().stream().filter(n -> !byName.containsKey(n) || byName.get(n).kind() == null).toList();
                if (!missing.isEmpty()) {
                    log.warn("Gauntlet package '{}' left out: not Main Deck cards in the catalog: {}", d.name(), missing);
                    continue;
                }
                List<Card> cards = d.cards().stream().map(byName::get).toList();
                packages.add(new Resolved(d.name(), d.strategy(), d.why(), cards.stream().map(Card::id).toList(),
                        cards.stream().map(Card::kind).toList(),
                        cards.stream().map(Card::released).max(LocalDate::compareTo).orElseThrow()));
                d.exclusive().forEach(n -> exclusive.add(byName.get(n).id()));
            }
            exclusive.addAll(jdbc.sql("select id from card where frame_type in ('ritual', 'ritual_pendulum') or (frame_type = 'spell' and race = 'Ritual')")
                    .query(Long.class).list());
            built = new Built(version, List.copyOf(packages), Set.copyOf(exclusive));
            return built;
        }
    }
}
