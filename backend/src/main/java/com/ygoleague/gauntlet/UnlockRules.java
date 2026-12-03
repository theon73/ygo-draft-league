package com.ygoleague.gauntlet;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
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
 * Unlock rules (YGO-54), read from {@code gauntlet/unlocks/*.yaml}: one file per rating set, named
 * like it ({@code tcg-2008-03}), with a list of rules ({@link Unlocks.Rule}, one per card) and the
 * suggestions dismissed in the workshop. See the file's header for the fields.
 *
 * <p>Like bundles, the workshop's edits are stored ({@code gauntlet_unlock_draft}, by card name; a
 * null definition deletes the file's rule) and override the file at once, in the draft too, until
 * {@link #export} writes them into the file to commit. Stored rows the committed file already matches
 * are dropped at startup. Dismissals work the same way ({@code gauntlet_unlock_dismissal}).
 *
 * <p>Names are checked against the pool by the workshop, not here: a rule whose card the catalog
 * doesn't have simply never applies.
 */
@Component
public class UnlockRules {

    /** Whether a rule comes from the file as is, is edited in the workshop, or is new. */
    public enum Source { FILE, EDITED, NEW }

    public record SetRule(Unlocks.Rule rule, Source source) {}

    record RuleFile(String header, List<Unlocks.Rule> rules, Set<String> dismissed) {}

    static final String DEFAULT_HEADER = """
            # Gauntlet unlock rules (YGO-54): cards that get better once the deck being drafted holds what they need.
            # Edited in the bundle workshop (Unlocks tab) and exported here; hand edits are fine too.
            #
            # Each rule is for one card (by name) and is met by ANY of its conditions:
            #   cards:     any of these cards held, Main or Extra Deck
            #   bundles:   any of these bundles taken (starter or mid-draft)
            #   archetype: at least `atLeast` (default 2) Main Deck monsters whose name contains it, copies counting
            #   monsters:  at least `monstersAtLeast` (default 1) monsters of a Type ("Dinosaur", Main Deck), a kind
            #              ("Gemini", "Spirit", "Union", "Fusion"..., either deck) or "LV" (a level in the name)
            # Options: `differentNames: true` counts each archetype monster's name once (7 different Crystal Beasts);
            # `guaranteed: true` puts the card in the next offer of its kind once the rule is met, until it's been offered.
            # Once met, for that player: a Locked card (rating page, key L) or an "only in bundles" card is
            # offered on its own, at `tier` (or its own rating); any other card moves up to `tier` (never down).
            # At most one unlocked card per offer. `dismissed` lists suggested rules turned down in the workshop.
            """;

    private static final Logger log = LoggerFactory.getLogger(UnlockRules.class);

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate cleanup;
    private final Map<String, RuleFile> files;
    /** Stored rules by set, then card; a null rule deletes the file's. */
    private final Map<String, Map<String, Unlocks.Rule>> stored = new LinkedHashMap<>();
    /** Stored dismissals by set, then card (false brings back one the file dismisses). */
    private final Map<String, Map<String, Boolean>> dismissals = new LinkedHashMap<>();
    private volatile boolean loaded;
    private volatile Map<String, Unlocks.Rule> merged;

    UnlockRules(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager tx,
                @Value("${app.gauntlet.unlocks:classpath*:gauntlet/unlocks/*.yaml}") String location) throws IOException {
        this.jdbc = jdbc;
        this.json = json;
        this.cleanup = CardRatings.cleanupTransaction(tx);
        Map<String, RuleFile> all = new LinkedHashMap<>();
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            String set = file.getFilename() == null ? "unlocks" : file.getFilename().replaceFirst("\\.ya?ml$", "");
            try (InputStream in = file.getInputStream()) {
                all.put(set, parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), set));
            }
        }
        this.files = all;
        log.info("Gauntlet unlock rules: {} in {} file(s)", all.values().stream().mapToInt(f -> f.rules().size()).sum(), all.size());
    }

    // ---- Reading files ----------------------------------------------------------------------------

    /** A rules file: the comment lines before its content, its rules (malformed ones logged and skipped) and dismissals. */
    static RuleFile parse(String yaml, String set) {
        StringBuilder header = new StringBuilder();
        for (String line : yaml.lines().toList()) {
            if (!line.startsWith("#") && !line.isBlank()) break;
            header.append(line).append('\n');
        }
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        List<Unlocks.Rule> rules = new ArrayList<>();
        Set<String> dismissed = new LinkedHashSet<>();
        if (doc instanceof Map<?, ?> root) {
            Set<String> cards = new HashSet<>();
            if (root.get("unlocks") instanceof List<?> list) {
                for (Object item : list) {
                    Unlocks.Rule r = rule(item);
                    if (r == null) continue;
                    if (!r.problems().isEmpty()) {
                        log.warn("{}: unlock rule for '{}' left out: {}", set, r.card(), String.join("; ", r.problems()));
                    } else if (!cards.add(r.card())) {
                        log.warn("{}: '{}' has two unlock rules (the first counts)", set, r.card());
                    } else {
                        rules.add(r);
                    }
                }
            }
            dismissed.addAll(strings(root.get("dismissed")));
        }
        return new RuleFile(header.isEmpty() ? DEFAULT_HEADER : header.toString(), List.copyOf(rules), dismissed);
    }

    private static Unlocks.Rule rule(Object item) {
        if (!(item instanceof Map<?, ?> m)) return null;
        return new Unlocks.Rule(m.get("card") == null ? null : String.valueOf(m.get("card")), integer(m.get("tier")),
                strings(m.get("cards")), strings(m.get("bundles")),
                m.get("archetype") == null ? null : String.valueOf(m.get("archetype")), integer(m.get("atLeast")),
                m.get("monsters") == null ? null : String.valueOf(m.get("monsters")), integer(m.get("monstersAtLeast")),
                yes(m.get("differentNames")), yes(m.get("guaranteed")));
    }

    /** A YAML yes/no: true, or "true" / "yes" written as text. */
    private static Boolean yes(Object v) {
        return v instanceof Boolean b ? b : v != null && List.of("true", "yes").contains(String.valueOf(v).strip().toLowerCase(java.util.Locale.ROOT));
    }

    private static Integer integer(Object v) {
        if (v instanceof Number n) return n.intValue();
        if (v == null) return null;
        try {
            return Integer.valueOf(String.valueOf(v).strip());
        } catch (NumberFormatException e) {
            return -1;   // reported as a bad tier or count
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> l)) return List.of();
        return ((List<Object>) l).stream().map(String::valueOf).toList();
    }

    // ---- What the draft uses ------------------------------------------------------------------------

    /** Every rule across the sets, with the workshop's changes, by card (the first set that has a card's rule wins). */
    public Map<String, Unlocks.Rule> all() {
        ensureLoaded();
        Map<String, Unlocks.Rule> m = merged;
        if (m != null) return m;
        synchronized (this) {
            if (merged != null) return merged;
            Map<String, Unlocks.Rule> out = new LinkedHashMap<>();
            for (String set : sets()) for (SetRule r : rules(set)) out.putIfAbsent(r.rule().card(), r.rule());
            merged = java.util.Collections.unmodifiableMap(out);
            return merged;
        }
    }

    // ---- The workshop ---------------------------------------------------------------------------------

    /** The rule sets: the files, plus any set only the workshop has rules in. */
    public List<String> sets() {
        ensureLoaded();
        Set<String> out = new LinkedHashSet<>(files.keySet());
        synchronized (stored) {
            out.addAll(stored.keySet());
        }
        return List.copyOf(out);
    }

    /** The set's rules in order: the file's (as edited, less deletions), then new ones by card name. */
    public List<SetRule> rules(String set) {
        ensureLoaded();
        Map<String, Unlocks.Rule> edits;
        synchronized (stored) {
            edits = new LinkedHashMap<>(stored.getOrDefault(set, Map.of()));
        }
        List<SetRule> out = new ArrayList<>();
        RuleFile file = files.get(set);
        Set<String> inFile = new HashSet<>();
        if (file != null) {
            for (Unlocks.Rule r : file.rules()) {
                inFile.add(r.card());
                if (!edits.containsKey(r.card())) out.add(new SetRule(r, Source.FILE));
                else if (edits.get(r.card()) != null) out.add(new SetRule(edits.get(r.card()), Source.EDITED));
            }
        }
        edits.entrySet().stream().filter(e -> !inFile.contains(e.getKey()) && e.getValue() != null)
                .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> out.add(new SetRule(e.getValue(), Source.NEW)));
        return out;
    }

    /** Whether the committed file has a rule for this card (deleting it then stores a deletion). */
    public boolean inFile(String set, String card) {
        return fileRule(set, card) != null;
    }

    /** Saves a card's rule (the caller has checked it); one matching the file just drops the stored change. */
    public void save(String set, Unlocks.Rule rule, Long userId) {
        ensureLoaded();
        if (rule.equals(fileRule(set, rule.card()))) {
            revert(set, rule.card());
            return;
        }
        jdbc.sql("""
                        insert into gauntlet_unlock_draft (rating_set, card, definition, updated_by) values (:s, :c, cast(:d as jsonb), :u)
                        on conflict (rating_set, card) do update
                            set definition = excluded.definition, updated_by = excluded.updated_by, updated_at = now()""")
                .param("s", set).param("c", rule.card()).param("d", json.writeValueAsString(rule))
                .param("u", userId, java.sql.Types.BIGINT).update();
        put(set, rule.card(), rule);
    }

    /** Deletes a card's rule: a stored deletion for the file's, or just the stored one for a new rule. */
    public void delete(String set, String card, Long userId) {
        ensureLoaded();
        if (fileRule(set, card) == null) {
            revert(set, card);
            return;
        }
        jdbc.sql("""
                        insert into gauntlet_unlock_draft (rating_set, card, definition, updated_by) values (:s, :c, null, :u)
                        on conflict (rating_set, card) do update set definition = null, updated_by = excluded.updated_by, updated_at = now()""")
                .param("s", set).param("c", card).param("u", userId, java.sql.Types.BIGINT).update();
        put(set, card, null);
    }

    /** Drops the workshop's change to a card's rule: back to the file's (or none, for a new one). */
    public void revert(String set, String card) {
        ensureLoaded();
        jdbc.sql("delete from gauntlet_unlock_draft where rating_set = :s and card = :c").param("s", set).param("c", card).update();
        synchronized (stored) {
            Map<String, Unlocks.Rule> m = stored.get(set);
            if (m != null) {
                m.remove(card);
                if (m.isEmpty()) stored.remove(set);
            }
        }
        merged = null;
    }

    /** Bundles are named in rules: a renamed bundle is renamed in every rule of the set that names it. */
    public void renameBundle(String set, String from, String to, Long userId) {
        if (from == null || from.equals(to)) return;
        for (SetRule sr : rules(set)) {
            Unlocks.Rule r = sr.rule();
            if (!r.bundles().contains(from)) continue;
            List<String> bundles = r.bundles().stream().map(b -> b.equals(from) ? to : b).toList();
            save(set, new Unlocks.Rule(r.card(), r.tier(), r.cards(), bundles, r.archetype(), r.atLeast(), r.monsters(), r.monstersAtLeast(),
                    r.differentNames(), r.guaranteed()), userId);
        }
    }

    /** The cards whose suggested rule was turned down. */
    public Set<String> dismissed(String set) {
        ensureLoaded();
        Set<String> out = new LinkedHashSet<>();
        RuleFile file = files.get(set);
        if (file != null) out.addAll(file.dismissed());
        synchronized (dismissals) {
            dismissals.getOrDefault(set, Map.of()).forEach((card, d) -> {
                if (d) out.add(card);
                else out.remove(card);
            });
        }
        return out;
    }

    /** Dismisses (or brings back) the suggested rule for a card. */
    public void dismiss(String set, String card, boolean dismissed, Long userId) {
        ensureLoaded();
        RuleFile file = files.get(set);
        boolean inFile = file != null && file.dismissed().contains(card);
        if (inFile == dismissed) {
            jdbc.sql("delete from gauntlet_unlock_dismissal where rating_set = :s and card = :c").param("s", set).param("c", card).update();
            synchronized (dismissals) {
                Map<String, Boolean> m = dismissals.get(set);
                if (m != null) m.remove(card);
            }
            return;
        }
        jdbc.sql("""
                        insert into gauntlet_unlock_dismissal (rating_set, card, dismissed, updated_by) values (:s, :c, :d, :u)
                        on conflict (rating_set, card) do update set dismissed = excluded.dismissed, updated_by = excluded.updated_by, updated_at = now()""")
                .param("s", set).param("c", card).param("d", dismissed).param("u", userId, java.sql.Types.BIGINT).update();
        synchronized (dismissals) {
            dismissals.computeIfAbsent(set, k -> new LinkedHashMap<>()).put(card, dismissed);
        }
    }

    /** How many of the set's rules and dismissals the workshop has changed since the file. */
    public int unexported(String set) {
        ensureLoaded();
        int n;
        synchronized (stored) {
            n = stored.getOrDefault(set, Map.of()).size();
        }
        synchronized (dismissals) {
            n += dismissals.getOrDefault(set, Map.of()).size();
        }
        return n;
    }

    /** The set's rules file with the workshop's changes: the file's header, then every rule in order, then the dismissed cards. */
    public String export(String set) {
        ensureLoaded();
        RuleFile file = files.get(set);
        return write(file == null ? DEFAULT_HEADER : file.header(), rules(set).stream().map(SetRule::rule).toList(), dismissed(set));
    }

    /** A rules file's text. Lists are written inline, names quoted. */
    static String write(String header, List<Unlocks.Rule> rules, Collection<String> dismissed) {
        StringBuilder out = new StringBuilder(header);
        if (!header.endsWith("\n\n")) out.append('\n');
        out.append(rules.isEmpty() ? "unlocks: []\n" : "unlocks:\n");
        for (Unlocks.Rule r : rules) {
            out.append("  - card: ").append(quote(r.card())).append('\n');
            if (r.tier() != null) out.append("    tier: ").append(r.tier()).append('\n');
            if (!r.cards().isEmpty()) out.append("    cards: ").append(list(r.cards())).append('\n');
            if (!r.bundles().isEmpty()) out.append("    bundles: ").append(list(r.bundles())).append('\n');
            if (r.archetype() != null) {
                out.append("    archetype: ").append(quote(r.archetype())).append('\n');
                out.append("    atLeast: ").append(r.atLeast()).append('\n');
                if (r.differentNames()) out.append("    differentNames: true\n");
            }
            if (r.monsters() != null) {
                out.append("    monsters: ").append(quote(r.monsters())).append('\n');
                out.append("    monstersAtLeast: ").append(r.monstersAtLeast()).append('\n');
            }
            if (r.guaranteed()) out.append("    guaranteed: true\n");
        }
        out.append('\n').append("dismissed: ").append(list(new ArrayList<>(new TreeSet<>(dismissed)))).append('\n');
        return out.toString();
    }

    private static String list(List<String> items) {
        return "[" + String.join(", ", items.stream().map(UnlockRules::quote).toList()) + "]";
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Re-reads the stored rules (tests truncate the tables between cases). */
    public synchronized void reload() {
        loaded = false;
        ensureLoaded();
    }

    @EventListener(ApplicationReadyEvent.class)
    void loadAtStartup() {
        ensureLoaded();
    }

    // ---- Internals ----------------------------------------------------------------------------

    private Unlocks.Rule fileRule(String set, String card) {
        RuleFile file = files.get(set);
        if (file == null) return null;
        return file.rules().stream().filter(r -> r.card().equals(card)).findFirst().orElse(null);
    }

    private void put(String set, String card, Unlocks.Rule r) {
        synchronized (stored) {
            stored.computeIfAbsent(set, k -> new LinkedHashMap<>()).put(card, r);
        }
        merged = null;
    }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (this) {
            if (loaded) return;
            record Row(String set, String card, String definition) {}
            List<Row> rows = jdbc.sql("select rating_set, card, definition::text from gauntlet_unlock_draft")
                    .query((rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3))).list();
            synchronized (stored) {
                stored.clear();
                for (Row r : rows) {
                    Unlocks.Rule rule = r.definition() == null ? null : json.readValue(r.definition(), Unlocks.Rule.class);
                    if (Objects.equals(rule, fileRule(r.set(), r.card()))) {
                        // The committed file already says this (an export was committed): the file is the source again.
                        cleanup.executeWithoutResult(t -> jdbc.sql("delete from gauntlet_unlock_draft where rating_set = :s and card = :c")
                                .param("s", r.set()).param("c", r.card()).update());
                    } else {
                        stored.computeIfAbsent(r.set(), k -> new LinkedHashMap<>()).put(r.card(), rule);
                    }
                }
            }
            record Dismissal(String set, String card, boolean dismissed) {}
            List<Dismissal> ds = jdbc.sql("select rating_set, card, dismissed from gauntlet_unlock_dismissal")
                    .query((rs, n) -> new Dismissal(rs.getString(1), rs.getString(2), rs.getBoolean(3))).list();
            synchronized (dismissals) {
                dismissals.clear();
                for (Dismissal d : ds) {
                    RuleFile file = files.get(d.set());
                    if ((file != null && file.dismissed().contains(d.card())) == d.dismissed()) {
                        cleanup.executeWithoutResult(t -> jdbc.sql("delete from gauntlet_unlock_dismissal where rating_set = :s and card = :c")
                                .param("s", d.set()).param("c", d.card()).update());
                    } else {
                        dismissals.computeIfAbsent(d.set(), k -> new LinkedHashMap<>()).put(d.card(), d.dismissed());
                    }
                }
            }
            merged = null;
            loaded = true;
        }
    }
}
