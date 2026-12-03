package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Value tiers for Gauntlet bundles (YGO-47), the bundle counterpart of {@link CardRatings}: same
 * 1 to 6 scale, same rating page flow, same storage rules.
 *
 * <p>A bundle's tier is, in order: a rating made on the page ({@code gauntlet_bundle_rating}), the
 * committed file {@code gauntlet/bundle-ratings/<set>.csv} (columns {@code name}, {@code tier},
 * {@code reviewed}; others are context), or a <b>seed</b>: its cards' average tier, rounded (2 when
 * none are rated). Ratings are keyed by bundle name, kept apart from the bundle YAML so exporting
 * never rewrites the hand-edited definitions. The export lists every bundle in the YAML's order.
 * Stored ratings the committed file already has (same tier, reviewed) are dropped at startup.
 */
@Component
public class BundleRatings {

    private static final Logger log = LoggerFactory.getLogger(BundleRatings.class);

    /** One card of a bundle as the rating page shows it. */
    /** A card in a bundle; {@code cardId} is the catalog's, for the card preview on hover (YGO-64). */
    public record BundleCard(String name, long passcode, String type, String text, Integer tier, long cardId) {}

    /** A bundle as the rating page shows it. {@code seed} is its cards' average tier, which a missing file row falls back to. */
    public record RatedBundle(String name, String why, List<BundleCard> cards, int tier, boolean reviewed, Integer fileTier,
                              boolean fileReviewed, double seed, String ratedBy, Instant ratedAt) {}

    private record FileRow(int tier, boolean reviewed) {}

    private record Stored(int tier, String ratedBy, Instant ratedAt) {}

    private final JdbcClient jdbc;
    /**
     * Deleting stored ratings the committed file already has runs in its own read-write transaction:
     * the first lookup can come from a read-only request (a deck view), where a delete would fail.
     */
    private final TransactionTemplate cleanup;
    private final GauntletBundles bundles;
    private final CardRatings cardRatings;
    /** File rows by set, then bundle name. */
    private final Map<String, Map<String, FileRow>> files = new HashMap<>();
    private final Map<String, Map<String, Stored>> stored = new ConcurrentHashMap<>();
    private volatile boolean loaded;

    BundleRatings(JdbcClient jdbc, GauntletBundles bundles, CardRatings cardRatings, PlatformTransactionManager tx,
                  @Value("${app.gauntlet.bundle-ratings:classpath*:gauntlet/bundle-ratings/*.csv}") String location) throws IOException {
        this.jdbc = jdbc;
        this.cleanup = CardRatings.cleanupTransaction(tx);
        this.bundles = bundles;
        this.cardRatings = cardRatings;
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            String set = file.getFilename() == null ? "bundles" : file.getFilename().replaceFirst("\\.csv$", "");
            try (InputStream in = file.getInputStream()) {
                files.put(set, parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), set));
            }
        }
    }

    /** A bundle ratings CSV: a header with at least {@code name} and {@code tier}; bad rows are logged and skipped. */
    static Map<String, FileRow> parse(String csv, String set) {
        Map<String, FileRow> out = new LinkedHashMap<>();
        List<List<String>> rows = CardRatings.rows(csv);
        if (rows.isEmpty()) return out;
        List<String> header = rows.getFirst();
        int nameCol = header.indexOf("name"), tierCol = header.indexOf("tier"), reviewedCol = header.indexOf("reviewed");
        if (nameCol < 0 || tierCol < 0) {
            log.warn("{}: bundle ratings need 'name' and 'tier' columns", set);
            return out;
        }
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            try {
                int tier = Integer.parseInt(row.get(tierCol).trim());
                if (tier < CardRatings.MIN_TIER || tier > CardRatings.MAX_TIER) throw new NumberFormatException();
                boolean reviewed = reviewedCol >= 0 && reviewedCol < row.size() && !row.get(reviewedCol).isBlank();
                out.putIfAbsent(row.get(nameCol), new FileRow(tier, reviewed));
            } catch (RuntimeException e) {
                log.warn("{}: line {}: can't read the tier", set, i + 1);
            }
        }
        return out;
    }

    /** The bundle's tier now; {@code passcodes} are its cards', for the seed. */
    public int tier(String set, String name, List<Long> passcodes) {
        ensureLoaded();
        Stored s = storedIn(set).get(name);
        if (s != null) return s.tier();
        FileRow f = files.getOrDefault(set, Map.of()).get(name);
        return f != null ? f.tier() : (int) Math.round(seed(passcodes));
    }

    /** The cards' average tier (2 when none are rated). */
    double seed(List<Long> passcodes) {
        var stats = passcodes.stream().map(cardRatings::tier).filter(Objects::nonNull).mapToInt(Integer::intValue).summaryStatistics();
        return stats.getCount() == 0 ? 2 : Math.round(stats.getAverage() * 10) / 10.0;
    }

    // ---- The rating page ------------------------------------------------------------------------

    public record SetSummary(String name, int bundles, int reviewed) {}

    public List<SetSummary> sets() {
        Map<String, List<GauntletBundles.Definition>> bySet = new LinkedHashMap<>();
        bundles.definitions().forEach(d -> bySet.computeIfAbsent(d.set(), k -> new ArrayList<>()).add(d));
        return bySet.entrySet().stream().map(e -> {
            List<RatedBundle> rated = bundles(e.getKey());
            return new SetSummary(e.getKey(), rated.size(), (int) rated.stream().filter(RatedBundle::reviewed).count());
        }).toList();
    }

    /** Every bundle in the set that the catalog can resolve, in file order. */
    public List<RatedBundle> bundles(String set) {
        ensureLoaded();
        List<GauntletBundles.Definition> defs = definitions(set);
        Map<String, GauntletBundles.Resolved> resolved = new HashMap<>();
        bundles.all().forEach(b -> resolved.put(b.name(), b));
        List<Long> ids = defs.stream().map(d -> resolved.get(d.name())).filter(Objects::nonNull)
                .flatMap(b -> b.cardIds().stream()).distinct().toList();
        record Card(String name, long passcode, String type, String text) {}
        Map<Long, Card> cards = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("select id, name, passcodes[1], card_type, description from card where id in (:ids)").param("ids", ids)
                    .query((rs, n) -> Map.entry(rs.getLong(1), new Card(rs.getString(2), rs.getLong(3), rs.getString(4), rs.getString(5))))
                    .list().forEach(e -> cards.put(e.getKey(), e.getValue()));
        }
        List<RatedBundle> out = new ArrayList<>();
        for (GauntletBundles.Definition d : defs) {
            GauntletBundles.Resolved b = resolved.get(d.name());
            if (b == null) continue;
            List<BundleCard> list = b.cardIds().stream().map(id -> {
                Card c = cards.get(id);
                return new BundleCard(c.name(), c.passcode(), c.type(), c.text(), cardRatings.tier(c.passcode()), id);
            }).toList();
            out.add(rated(set, d, list));
        }
        return out;
    }

    public RatedBundle rate(String set, String name, Integer tier, CurrentUser by) {
        requireResolved(name);
        store(set, name, tier, by);
        return find(set, name);
    }

    /**
     * Stores a bundle's tier. Unlike {@link #rate} it only needs the bundle to be defined, so the
     * workshop (YGO-51) can rate bundles the draft can't offer yet (Extra Deck cards).
     */
    public void store(String set, String name, Integer tier, CurrentUser by) {
        ensureLoaded();
        requireDefined(set, name);
        if (tier == null || tier < CardRatings.MIN_TIER || tier > CardRatings.MAX_TIER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A tier is " + CardRatings.MIN_TIER + " to " + CardRatings.MAX_TIER);
        }
        Instant at = jdbc.sql("""
                        insert into gauntlet_bundle_rating (rating_set, bundle_name, tier, rated_by) values (:set, :n, :tier, :by)
                        on conflict (rating_set, bundle_name) do update
                            set tier = excluded.tier, rated_by = excluded.rated_by, rated_at = now()
                        returning rated_at""")
                .param("set", set).param("n", name).param("tier", tier).param("by", by.userId()).query(Instant.class).single();
        storedIn(set).put(name, new Stored(tier, by.displayName(), at));
    }

    public RatedBundle clear(String set, String name) {
        requireResolved(name);
        unstore(set, name);
        return find(set, name);
    }

    /**
     * Moves a stored tier to a bundle's new name (the workshop merging or renaming families, YGO-51).
     * Nothing happens when the old name has no stored tier; a tier already stored under the new name is replaced.
     */
    public void rename(String set, String from, String to) {
        ensureLoaded();
        Stored s = storedIn(set).get(from);
        if (s == null || from.equals(to)) return;
        jdbc.sql("delete from gauntlet_bundle_rating where rating_set = :set and bundle_name = :to").param("set", set).param("to", to).update();
        jdbc.sql("update gauntlet_bundle_rating set bundle_name = :to where rating_set = :set and bundle_name = :from")
                .param("set", set).param("from", from).param("to", to).update();
        storedIn(set).remove(from);
        storedIn(set).put(to, s);
    }

    /** Drops a stored tier (back to the file's or the seed); like {@link #store}, the bundle only needs to be defined. */
    public void unstore(String set, String name) {
        ensureLoaded();
        requireDefined(set, name);
        jdbc.sql("delete from gauntlet_bundle_rating where rating_set = :set and bundle_name = :n").param("set", set).param("n", name).update();
        storedIn(set).remove(name);
    }

    /** A bundle's rating, by name, for the workshop: whether the draft can offer it or not. */
    public record Rating(int tier, boolean reviewed, double seed, boolean stored, String ratedBy) {}

    /** The rating of a bundle of these cards ({@code passcodes}, for the seed), defined or not. */
    public Rating rating(String set, String name, List<Long> passcodes) {
        ensureLoaded();
        Stored s = storedIn(set).get(name);
        FileRow f = files.getOrDefault(set, Map.of()).get(name);
        double seed = seed(passcodes);
        int tier = s != null ? s.tier() : f != null ? f.tier() : (int) Math.round(seed);
        return new Rating(tier, s != null || (f != null && f.reviewed()), seed, s != null, s == null ? null : s.ratedBy());
    }

    /** The set's ratings file: every bundle in the YAML's order, with its tier now, whether it's reviewed, the seed and the cards (context). */
    public String export(String set) {
        StringBuilder out = new StringBuilder();
        CardRatings.writeRow(out, List.of("name", "tier", "reviewed", "seed", "cards"));
        for (RatedBundle b : bundles(set)) {
            CardRatings.writeRow(out, List.of(b.name(), String.valueOf(b.tier()), b.reviewed() ? "yes" : "", String.valueOf(b.seed()),
                    String.join(" + ", b.cards().stream().map(BundleCard::name).toList())));
        }
        return out.toString();
    }

    /** Re-reads the stored ratings (tests truncate the table between cases). */
    public synchronized void reload() {
        loaded = false;
        ensureLoaded();
    }

    // ---- Internals ----------------------------------------------------------------------------

    private List<GauntletBundles.Definition> definitions(String set) {
        List<GauntletBundles.Definition> defs = bundles.definitions().stream().filter(d -> d.set().equals(set)).toList();
        if (defs.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No bundle set " + set);
        return defs;
    }

    private void requireDefined(String set, String name) {
        if (definitions(set).stream().noneMatch(d -> d.name().equals(name))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No bundle " + name + " in " + set);
        }
    }

    /** The rating page lists only bundles the catalog resolves. */
    private void requireResolved(String name) {
        if (bundles.byName(name) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No bundle " + name);
    }

    private RatedBundle find(String set, String name) {
        return bundles(set).stream().filter(b -> b.name().equals(name)).findFirst().orElseThrow();
    }

    private RatedBundle rated(String set, GauntletBundles.Definition d, List<BundleCard> cards) {
        Stored s = storedIn(set).get(d.name());
        FileRow f = files.getOrDefault(set, Map.of()).get(d.name());
        double seed = seed(cards.stream().map(BundleCard::passcode).toList());
        int tier = s != null ? s.tier() : f != null ? f.tier() : (int) Math.round(seed);
        return new RatedBundle(d.name(), d.why(), cards, tier, s != null || (f != null && f.reviewed()), f == null ? null : f.tier(),
                f != null && f.reviewed(), seed, s == null ? null : s.ratedBy(), s == null ? null : s.ratedAt());
    }

    private Map<String, Stored> storedIn(String set) {
        return stored.computeIfAbsent(set, k -> new ConcurrentHashMap<>());
    }

    /** Loads (and drops stored ratings the committed file already has) at startup, after Flyway. */
    @EventListener(ApplicationReadyEvent.class)
    void loadAtStartup() {
        ensureLoaded();
    }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (this) {
            if (loaded) return;
            stored.clear();
            record Loaded(String set, String name, int tier, String ratedBy, Instant ratedAt) {}
            List<Loaded> all = jdbc.sql("""
                            select r.rating_set, r.bundle_name, r.tier, u.display_name, r.rated_at
                            from gauntlet_bundle_rating r left join app_user u on u.id = r.rated_by""")
                    .query((rs, n) -> new Loaded(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getTimestamp(5).toInstant()))
                    .list();
            for (Loaded l : all) {
                FileRow f = files.getOrDefault(l.set(), Map.of()).get(l.name());
                if (f != null && f.reviewed() && f.tier() == l.tier()) {
                    // The committed file already says this: the file is the source again.
                    cleanup.executeWithoutResult(t -> jdbc.sql("delete from gauntlet_bundle_rating where rating_set = :set and bundle_name = :n")
                            .param("set", l.set()).param("n", l.name()).update());
                } else {
                    storedIn(l.set()).put(l.name(), new Stored(l.tier(), l.ratedBy(), l.ratedAt()));
                }
            }
            loaded = true;
        }
    }
}
