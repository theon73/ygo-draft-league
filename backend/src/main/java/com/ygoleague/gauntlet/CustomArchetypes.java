package com.ygoleague.gauntlet;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Custom archetypes (YGO-66): themes the catalog doesn't tag, such as cards that toss a coin, as a curated list of
 * cards per archetype in {@code gauntlet/archetypes/<set>.yaml}. They act like real archetypes:
 * <ul>
 *   <li><b>Synergy</b> ({@link SynergyIndex}): a drafted member makes the other members more likely, with a chip;</li>
 *   <li><b>Unlock conditions</b> ({@link Unlocks.Held#archetype}): {@code archetype: "Coin toss"} counts held Main Deck
 *       monsters on the list, not monsters whose name contains it.</li>
 * </ul>
 * Names are matched ignoring case. A card can be in several; files for every set are read together (names are
 * the catalog's, the same in every format).
 */
@Component
public class CustomArchetypes {

    private static final Logger log = LoggerFactory.getLogger(CustomArchetypes.class);

    /** One custom archetype: its name as written, why it's a theme (for people), and its cards. */
    public record Archetype(String name, String why, List<String> cards) {}

    private final Map<String, Archetype> byKey;

    @Autowired
    CustomArchetypes(@Value("${app.gauntlet.archetypes:classpath*:gauntlet/archetypes/*.yaml}") String location) throws IOException {
        Map<String, Archetype> all = new LinkedHashMap<>();
        Resource[] files = new PathMatchingResourcePatternResolver().getResources(location);
        for (Resource file : files) {
            try (InputStream in = file.getInputStream()) {
                for (Archetype a : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), file.getFilename())) {
                    Archetype before = all.get(key(a.name()));
                    if (before == null) all.put(key(a.name()), a);
                    else {   // the same archetype in two files: one list
                        Set<String> cards = new LinkedHashSet<>(before.cards());
                        cards.addAll(a.cards());
                        all.put(key(a.name()), new Archetype(before.name(), before.why(), List.copyOf(cards)));
                    }
                }
            }
        }
        this.byKey = all;
        log.info("Gauntlet custom archetypes: {} in {} file(s)", all.size(), files.length);
    }

    /** For tests: these archetypes. */
    public CustomArchetypes(List<Archetype> archetypes) {
        Map<String, Archetype> all = new LinkedHashMap<>();
        archetypes.forEach(a -> all.put(key(a.name()), a));
        this.byKey = all;
    }

    public List<Archetype> all() {
        return List.copyOf(byKey.values());
    }

    /** The archetype called {@code name} (case ignored), or null. */
    public Archetype get(String name) {
        return name == null ? null : byKey.get(key(name));
    }

    /** Each archetype's name as written, with the names of its cards. */
    public Map<String, Set<String>> members() {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        byKey.values().forEach(a -> out.put(a.name(), new LinkedHashSet<>(a.cards())));
        return out;
    }

    /** The archetypes in a file; a malformed entry is logged and skipped. */
    static List<Archetype> parse(String yaml, String file) {
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        List<Archetype> out = new ArrayList<>();
        if (!(doc instanceof Map<?, ?> root) || !(root.get("archetypes") instanceof List<?> list)) {
            log.warn("{}: no 'archetypes' list", file);
            return out;
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m) || m.get("name") == null || String.valueOf(m.get("name")).isBlank()
                    || !(m.get("cards") instanceof List<?> cards) || cards.isEmpty()) {
                log.warn("{}: an archetype needs a name and cards: {}", file, item);
                continue;
            }
            List<String> names = cards.stream().filter(c -> c != null && !String.valueOf(c).isBlank()).map(c -> String.valueOf(c).strip()).distinct().toList();
            out.add(new Archetype(String.valueOf(m.get("name")).strip(), m.get("why") == null ? "" : String.valueOf(m.get("why")).strip(), names));
        }
        return out;
    }

    static String key(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }
}
