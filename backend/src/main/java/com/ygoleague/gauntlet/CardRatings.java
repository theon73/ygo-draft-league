package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * Card value tiers for Gauntlet (YGO-44), read from {@code gauntlet/ratings/*.csv} at startup, plus
 * the ratings site admins make on the rating page (YGO-46).
 *
 * <p>Tiers run from 1 (filler) to 6 (Forbidden on the format's list), rated within each kind of
 * card (monster, spell, trap, Extra Deck): 6 Forbidden, 5 Limited, 4 Semi-Limited, and 3 / 2 / 1
 * for unlimited cards (good, playable, filler). Cards are matched by passcode, so catalog renames
 * don't break a rating. Cards with no rating (e.g. newer than the rated pool) have no tier.
 *
 * <p>Each file is a <b>rating set</b>, named after the file ({@code tcg-2008-03}). The committed file
 * is the source; a rating made on the page is stored in {@code gauntlet_card_rating} and overrides
 * the file's row until the file is exported and committed. An optional {@code reviewed} column
 * marks rows someone has looked at (a seed confirmed counts), so progress survives the round trip.
 * Once the committed file says the same as a stored rating (same tier, reviewed), the stored row is
 * dropped at startup, so a later hand edit of the file isn't silently overridden.
 *
 * <p>A card can also be <b>flagged for package</b> (YGO-47): it probably belongs with other cards, in
 * a bundle or package, to be worked out later. The flag is separate from the tier (a card can be
 * flagged unrated), stored in {@code gauntlet_card_flag} the same way, and exported as an optional
 * {@code package} column ({@code yes} or blank).
 *
 * <p>More yes/no marks work the same way, each an optional column: <b>undraftable</b> (YGO-51, never offered),
 * <b>locked</b> (YGO-54, not offered on its own until an unlock rule is met), <b>done</b> (YGO-55, every decision
 * made) and <b>core</b> (YGO-85, in the smaller core pool for simpler drafts; nothing draws from it yet).
 *
 * <p>Files are edited by hand too, so a bad row is logged and skipped rather than failing startup; a
 * test checks the committed files are clean.
 */
@Component
public class CardRatings {

    public static final int MIN_TIER = 1;
    public static final int MAX_TIER = 6;

    private static final Logger log = LoggerFactory.getLogger(CardRatings.class);

    /** A row of a ratings file; {@code kind}, {@code name}, {@code line}, {@code text} and {@code seed} are context (blank if absent). */
    public record Row(long passcode, int tier, boolean reviewed, String kind, String name, String line, String text, String seed,
                      boolean flagged, boolean undraftable, boolean locked, boolean done, boolean core) {
        public Row(long passcode, int tier, boolean reviewed, String kind, String name, String line, String text, String seed, boolean flagged) {
            this(passcode, tier, reviewed, kind, name, line, text, seed, flagged, false, false, false, false);
        }
    }

    /** A ratings file's rows by passcode (in file order), and the rows that couldn't be read. */
    public record Parsed(Map<Long, Row> rows, List<String> problems) {
        /** Each card's tier in the file. */
        public Map<Long, Integer> tiers() {
            Map<Long, Integer> tiers = new HashMap<>();
            rows.forEach((passcode, row) -> tiers.put(passcode, row.tier()));
            return tiers;
        }
    }

    /**
     * A card as the rating page shows it: its tier now (a stored rating, else the file's), and the
     * file's own values, so the page can show what clearing a rating goes back to.
     */
    public record RatedCard(long passcode, String kind, String name, String line, String text, String seed,
                            int tier, boolean reviewed, int fileTier, boolean fileReviewed, String ratedBy, Instant ratedAt,
                            boolean flagged, boolean fileFlagged, boolean undraftable, boolean fileUndraftable,
                            boolean locked, boolean fileLocked, boolean done, boolean fileDone, boolean core, boolean fileCore) {}

    public record SetSummary(String name, int cards, int reviewed, int flagged, int undraftable, int locked, int done, int core) {}

    private record RatingFile(String name, String csv, Map<Long, Row> rows) {}

    private record Stored(int tier, String ratedBy, Instant ratedAt) {}

    private final JdbcClient jdbc;
    /**
     * Deleting stored ratings the committed file already has runs in its own read-write transaction:
     * the first lookup can come from a read-only request (a deck view), where a delete would fail.
     */
    private final TransactionTemplate cleanup;
    private final Map<String, RatingFile> files;
    /** Stored ratings by set, then passcode. Loaded on first use (after Flyway has run). */
    private final Map<String, Map<Long, Stored>> stored = new ConcurrentHashMap<>();
    /** Stored package flags by set, then passcode (true flags, false unflags what the file flags). */
    private final Map<String, Map<Long, Boolean>> flags = new ConcurrentHashMap<>();
    /** Stored "undraftable" marks (YGO-51) and "locked" marks (YGO-54), each overriding a column of the file. */
    private final Mark undraftable = new Mark("gauntlet_card_undraftable", "undraftable", Row::undraftable);
    private final Mark locked = new Mark("gauntlet_card_locked", "locked", Row::locked);
    /** "Done" on the card review page (YGO-55): every decision about the card has been made. */
    private final Mark done = new Mark("gauntlet_card_done", "done", Row::done);
    /** In the core pool (YGO-85): a smaller pool for simpler drafts, flagged by hand from an empty list. */
    private final Mark core = new Mark("gauntlet_card_core", "core", Row::core);
    private volatile boolean loaded;

    CardRatings(JdbcClient jdbc, PlatformTransactionManager tx,
                @Value("${app.gauntlet.ratings:classpath*:gauntlet/ratings/*.csv}") String location) throws IOException {
        this.jdbc = jdbc;
        this.cleanup = cleanupTransaction(tx);
        Map<String, RatingFile> all = new LinkedHashMap<>();
        for (Resource file : new PathMatchingResourcePatternResolver().getResources(location)) {
            String name = file.getFilename() == null ? "ratings" : file.getFilename().replaceFirst("\\.csv$", "");
            try (InputStream in = file.getInputStream()) {
                String csv = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                Parsed parsed = parse(csv);
                parsed.problems().forEach(p -> log.warn("{}: {}", file.getFilename(), p));
                all.put(name, new RatingFile(name, csv, parsed.rows()));
            }
        }
        this.files = Collections.unmodifiableMap(all);
        log.info("Gauntlet card ratings: {} cards in {} file(s)", files.values().stream().mapToInt(f -> f.rows().size()).sum(), files.size());
    }

    /** The card's tier (1 to 6), or null when it isn't rated. The first file that has the card decides. */
    public Integer tier(long passcode) {
        ensureLoaded();
        for (RatingFile f : files.values()) {
            Row row = f.rows().get(passcode);
            if (row == null) continue;
            Stored s = storedIn(f.name()).get(passcode);
            return s != null ? s.tier() : row.tier();
        }
        return null;
    }

    public int size() {
        return files.values().stream().mapToInt(f -> f.rows().size()).sum();
    }

    // ---- The rating page (site admins; the controller is under /api/admin) -------------------

    public List<SetSummary> sets() {
        ensureLoaded();
        return files.values().stream()
                .map(f -> new SetSummary(f.name(), f.rows().size(),
                        (int) f.rows().values().stream().filter(r -> card(f, r).reviewed()).count(),
                        (int) f.rows().values().stream().filter(r -> card(f, r).flagged()).count(),
                        (int) f.rows().values().stream().filter(r -> card(f, r).undraftable()).count(),
                        (int) f.rows().values().stream().filter(r -> card(f, r).locked()).count(),
                        (int) f.rows().values().stream().filter(r -> card(f, r).done()).count(),
                        (int) f.rows().values().stream().filter(r -> card(f, r).core()).count()))
                .toList();
    }

    /** Every card in the set, in file order (kind, then seed tier, then name). */
    public List<RatedCard> cards(String set) {
        ensureLoaded();
        RatingFile f = file(set);
        return f.rows().values().stream().map(r -> card(f, r)).toList();
    }

    /** Rates a card (confirming its current tier counts as a review). */
    public RatedCard rate(String set, long passcode, Integer tier, CurrentUser by) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        if (tier == null || tier < MIN_TIER || tier > MAX_TIER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A tier is " + MIN_TIER + " to " + MAX_TIER);
        }
        Instant at = jdbc.sql("""
                        insert into gauntlet_card_rating (rating_set, passcode, tier, rated_by) values (:set, :p, :tier, :by)
                        on conflict (rating_set, passcode) do update
                            set tier = excluded.tier, rated_by = excluded.rated_by, rated_at = now()
                        returning rated_at""")
                .param("set", set).param("p", passcode).param("tier", tier).param("by", by.userId())
                .query(Instant.class).single();
        storedIn(set).put(passcode, new Stored(tier, by.displayName(), at));
        return card(f, row);
    }

    /** Flags (or unflags) a card for a package: it probably belongs with other cards. Doesn't touch its tier. */
    public RatedCard flag(String set, long passcode, boolean flagged, CurrentUser by) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        jdbc.sql("""
                        insert into gauntlet_card_flag (rating_set, passcode, flagged, flagged_by) values (:set, :p, :f, :by)
                        on conflict (rating_set, passcode) do update
                            set flagged = excluded.flagged, flagged_by = excluded.flagged_by, flagged_at = now()""")
                .param("set", set).param("p", passcode).param("f", flagged).param("by", by.userId()).update();
        flagsIn(set).put(passcode, flagged);
        return card(f, row);
    }

    /**
     * Marks (or clears) a card as undraftable (YGO-51): the Gauntlet never offers it, on its own or in
     * a bundle. Doesn't touch its tier or package flag.
     */
    public RatedCard markUndraftable(String set, long passcode, boolean value, CurrentUser by) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        undraftable.store(set, passcode, value, by);
        return card(f, row);
    }

    /** Passcodes of every card marked undraftable, in any set (the draft never offers them). */
    public Set<Long> undraftable() {
        ensureLoaded();
        return undraftable.all();
    }

    /**
     * Locks (or unlocks) a card (YGO-54): the Gauntlet doesn't offer it on its own until an unlock rule
     * ({@link UnlockRules}) is met for the player; bundles still offer it. Doesn't touch its tier.
     */
    public RatedCard markLocked(String set, long passcode, boolean value, CurrentUser by) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        locked.store(set, passcode, value, by);
        return card(f, row);
    }

    /** Marks (or clears) a card as done on the card review page (YGO-55). Doesn't touch anything else. */
    public RatedCard markDone(String set, long passcode, boolean value, CurrentUser by) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        done.store(set, passcode, value, by);
        return card(f, row);
    }

    /** Puts a card in (or takes it out of) the core pool (YGO-85). Doesn't touch anything else. */
    public RatedCard markCore(String set, long passcode, boolean value, CurrentUser by) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        core.store(set, passcode, value, by);
        return card(f, row);
    }

    /** Passcodes of every locked card, in any set. */
    public Set<Long> locked() {
        ensureLoaded();
        return locked.all();
    }

    /**
     * A yes/no mark on cards, kept apart from the tier: a column of the ratings file, overridden by a
     * stored row per card until the file is exported and committed (then the row is dropped at startup).
     */
    private final class Mark {
        private final String table, column;
        private final java.util.function.Predicate<Row> inFile;
        private final Map<String, Map<Long, Boolean>> bySet = new ConcurrentHashMap<>();

        Mark(String table, String column, java.util.function.Predicate<Row> inFile) {
            this.table = table;
            this.column = column;
            this.inFile = inFile;
        }

        boolean of(RatingFile f, Row r) {
            Boolean v = in(f.name()).get(r.passcode());
            return v != null ? v : inFile.test(r);
        }

        Set<Long> all() {
            Set<Long> out = new java.util.HashSet<>();
            for (RatingFile f : files.values()) {
                for (Row r : f.rows().values()) if (of(f, r)) out.add(r.passcode());
            }
            return out;
        }

        void store(String set, long passcode, boolean value, CurrentUser by) {
            jdbc.sql("insert into " + table + " (rating_set, passcode, " + column + ", marked_by) values (:set, :p, :v, :by) "
                            + "on conflict (rating_set, passcode) do update set " + column + " = excluded." + column
                            + ", marked_by = excluded.marked_by, marked_at = now()")
                    .param("set", set).param("p", passcode).param("v", value).param("by", by.userId()).update();
            in(set).put(passcode, value);
        }

        private Map<Long, Boolean> in(String set) {
            return bySet.computeIfAbsent(set, k -> new ConcurrentHashMap<>());
        }

        /** Loads the stored marks, dropping those the committed file already says. */
        void load() {
            bySet.clear();
            record Stored(String set, long passcode, boolean value) {}
            for (Stored m : jdbc.sql("select rating_set, passcode, " + column + " from " + table)
                    .query((rs, n) -> new Stored(rs.getString(1), rs.getLong(2), rs.getBoolean(3))).list()) {
                RatingFile f = files.get(m.set());
                Row row = f == null ? null : f.rows().get(m.passcode());
                if (row != null && inFile.test(row) == m.value()) {
                    // The committed file already says this: the file is the source again.
                    cleanup.executeWithoutResult(t -> jdbc.sql("delete from " + table + " where rating_set = :set and passcode = :p")
                            .param("set", m.set()).param("p", m.passcode()).update());
                } else {
                    in(m.set()).put(m.passcode(), m.value());
                }
            }
        }
    }

    /** Forgets the stored rating, so the card goes back to what the file says. */
    public RatedCard clear(String set, long passcode) {
        ensureLoaded();
        RatingFile f = file(set);
        Row row = row(f, passcode);
        jdbc.sql("delete from gauntlet_card_rating where rating_set = :set and passcode = :p").param("set", set).param("p", passcode).update();
        storedIn(set).remove(passcode);
        return card(f, row);
    }

    /**
     * The set's file with the stored ratings written in: the same rows, columns and order, the
     * {@code tier} column updated and a {@code reviewed} column (added after {@code tier} if the file
     * has none). Ready to replace the committed file.
     */
    public String export(String set) {
        ensureLoaded();
        RatingFile f = file(set);
        List<List<String>> rows = rows(f.csv());
        if (rows.isEmpty()) return f.csv();
        List<String> header = new ArrayList<>(rows.getFirst());
        int tierCol = header.indexOf("tier");
        int reviewedCol = header.indexOf("reviewed");
        boolean addReviewed = reviewedCol < 0;
        if (addReviewed) {
            reviewedCol = tierCol + 1;
            header.add(reviewedCol, "reviewed");
        }
        int packageCol = header.indexOf("package");
        boolean addPackage = packageCol < 0;
        if (addPackage) {
            packageCol = reviewedCol + 1;
            header.add(packageCol, "package");
        }
        int undraftableCol = header.indexOf("undraftable");
        boolean addUndraftable = undraftableCol < 0;
        if (addUndraftable) {
            undraftableCol = packageCol + 1;
            header.add(undraftableCol, "undraftable");
        }
        int lockedCol = header.indexOf("locked");
        boolean addLocked = lockedCol < 0;
        if (addLocked) {
            lockedCol = undraftableCol + 1;
            header.add(lockedCol, "locked");
        }
        int doneCol = header.indexOf("done");
        boolean addDone = doneCol < 0;
        if (addDone) {
            doneCol = lockedCol + 1;
            header.add(doneCol, "done");
        }
        int coreCol = header.indexOf("core");
        boolean addCore = coreCol < 0;
        if (addCore) {
            coreCol = doneCol + 1;
            header.add(coreCol, "core");
        }
        int passcodeCol = header.indexOf("passcode");   // after the inserts, which may have moved it
        StringBuilder out = new StringBuilder();
        writeRow(out, header);
        for (List<String> original : rows.subList(1, rows.size())) {
            List<String> row = new ArrayList<>(original);
            if (addReviewed) row.add(Math.min(reviewedCol, row.size()), "");
            if (addPackage) row.add(Math.min(packageCol, row.size()), "");
            if (addUndraftable) row.add(Math.min(undraftableCol, row.size()), "");
            if (addLocked) row.add(Math.min(lockedCol, row.size()), "");
            if (addDone) row.add(Math.min(doneCol, row.size()), "");
            if (addCore) row.add(Math.min(coreCol, row.size()), "");
            Row parsed = passcodeCol < row.size() ? f.rows().get(parseLong(row.get(passcodeCol))) : null;
            if (parsed != null) {
                RatedCard c = card(f, parsed);
                row.set(tierCol, String.valueOf(c.tier()));
                row.set(reviewedCol, c.reviewed() ? "yes" : "");
                row.set(packageCol, c.flagged() ? "yes" : "");
                row.set(undraftableCol, c.undraftable() ? "yes" : "");
                row.set(lockedCol, c.locked() ? "yes" : "");
                row.set(doneCol, c.done() ? "yes" : "");
                row.set(coreCol, c.core() ? "yes" : "");
            }
            writeRow(out, row);
        }
        return out.toString();
    }

    /** Re-reads the stored ratings (tests truncate the table between cases). */
    public synchronized void reload() {
        loaded = false;
        ensureLoaded();
    }

    static TransactionTemplate cleanupTransaction(PlatformTransactionManager tx) {
        TransactionTemplate t = new TransactionTemplate(tx);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return t;
    }

    // ---- Internals ----------------------------------------------------------------------------

    private RatingFile file(String set) {
        RatingFile f = set == null ? null : files.get(set);
        if (f == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No rating set " + set);
        return f;
    }

    private static Row row(RatingFile f, long passcode) {
        Row row = f.rows().get(passcode);
        if (row == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Card " + passcode + " isn't in " + f.name());
        return row;
    }

    private RatedCard card(RatingFile f, Row r) {
        Stored s = storedIn(f.name()).get(r.passcode());
        Boolean flag = flagsIn(f.name()).get(r.passcode());
        return new RatedCard(r.passcode(), r.kind(), r.name(), r.line(), r.text(), r.seed(),
                s != null ? s.tier() : r.tier(), s != null || r.reviewed(), r.tier(), r.reviewed(),
                s == null ? null : s.ratedBy(), s == null ? null : s.ratedAt(), flag != null ? flag : r.flagged(), r.flagged(),
                undraftable.of(f, r), r.undraftable(), locked.of(f, r), r.locked(), done.of(f, r), r.done(), core.of(f, r), r.core());
    }

    private Map<Long, Stored> storedIn(String set) {
        return stored.computeIfAbsent(set, k -> new ConcurrentHashMap<>());
    }

    private Map<Long, Boolean> flagsIn(String set) {
        return flags.computeIfAbsent(set, k -> new ConcurrentHashMap<>());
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
            record Loaded(String set, long passcode, int tier, String ratedBy, Instant ratedAt) {}
            List<Loaded> all = jdbc.sql("""
                            select r.rating_set, r.passcode, r.tier, u.display_name, r.rated_at
                            from gauntlet_card_rating r left join app_user u on u.id = r.rated_by""")
                    .query((rs, n) -> new Loaded(rs.getString(1), rs.getLong(2), rs.getInt(3), rs.getString(4),
                            rs.getTimestamp(5).toInstant()))
                    .list();
            int dropped = 0;
            for (Loaded l : all) {
                RatingFile f = files.get(l.set());
                Row row = f == null ? null : f.rows().get(l.passcode());
                if (row != null && row.reviewed() && row.tier() == l.tier()) {
                    // The committed file already says this (an export was committed): the file is the source again.
                    cleanup.executeWithoutResult(t -> jdbc.sql("delete from gauntlet_card_rating where rating_set = :set and passcode = :p")
                            .param("set", l.set()).param("p", l.passcode()).update());
                    dropped++;
                } else {
                    storedIn(l.set()).put(l.passcode(), new Stored(l.tier(), l.ratedBy(), l.ratedAt()));
                }
            }
            if (!all.isEmpty()) log.info("Gauntlet card ratings: {} stored rating(s), {} already in the files and dropped", all.size() - dropped, dropped);
            flags.clear();
            record Flag(String set, long passcode, boolean flagged) {}
            for (Flag fl : jdbc.sql("select rating_set, passcode, flagged from gauntlet_card_flag")
                    .query((rs, n) -> new Flag(rs.getString(1), rs.getLong(2), rs.getBoolean(3))).list()) {
                RatingFile f = files.get(fl.set());
                Row row = f == null ? null : f.rows().get(fl.passcode());
                if (row != null && row.flagged() == fl.flagged()) {
                    // The committed file already says this: the file is the source again.
                    cleanup.executeWithoutResult(t -> jdbc.sql("delete from gauntlet_card_flag where rating_set = :set and passcode = :p")
                            .param("set", fl.set()).param("p", fl.passcode()).update());
                } else {
                    flagsIn(fl.set()).put(fl.passcode(), fl.flagged());
                }
            }
            undraftable.load();
            locked.load();
            done.load();
            core.load();
            loaded = true;
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Reads a ratings CSV: a header with at least {@code tier} and {@code passcode} columns. */
    public static Parsed parse(String csv) {
        List<List<String>> rows = rows(csv);
        Map<Long, Row> parsed = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        if (rows.isEmpty()) return new Parsed(parsed, List.of("empty file"));
        List<String> header = rows.getFirst();
        int tierCol = header.indexOf("tier"), passcodeCol = header.indexOf("passcode"), nameCol = header.indexOf("name");
        int reviewedCol = header.indexOf("reviewed"), kindCol = header.indexOf("kind"), lineCol = header.indexOf("line");
        int textCol = header.indexOf("text"), seedCol = header.indexOf("seed"), packageCol = header.indexOf("package");
        int undraftableCol = header.indexOf("undraftable"), lockedCol = header.indexOf("locked"), doneCol = header.indexOf("done");
        int coreCol = header.indexOf("core");
        if (tierCol < 0 || passcodeCol < 0) return new Parsed(parsed, List.of("header needs 'tier' and 'passcode' columns"));
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            String where = "line " + (i + 1) + (nameCol >= 0 && nameCol < row.size() ? " (" + row.get(nameCol) + ")" : "");
            try {
                long passcode = Long.parseLong(row.get(passcodeCol).trim());
                int tier = Integer.parseInt(row.get(tierCol).trim());
                if (tier < MIN_TIER || tier > MAX_TIER) {
                    problems.add(where + ": tier " + tier + " is not " + MIN_TIER + " to " + MAX_TIER);
                } else if (parsed.containsKey(passcode)) {
                    problems.add(where + ": passcode " + passcode + " is rated twice (the first row counts)");
                } else {
                    parsed.put(passcode, new Row(passcode, tier, !cell(row, reviewedCol).isBlank(), cell(row, kindCol),
                            cell(row, nameCol), cell(row, lineCol), cell(row, textCol), cell(row, seedCol),
                            !cell(row, packageCol).isBlank(), !cell(row, undraftableCol).isBlank(), !cell(row, lockedCol).isBlank(),
                            !cell(row, doneCol).isBlank(), !cell(row, coreCol).isBlank()));
                }
            } catch (RuntimeException e) {
                problems.add(where + ": can't read the tier or passcode");
            }
        }
        return new Parsed(parsed, problems);
    }

    private static String cell(List<String> row, int col) {
        return col >= 0 && col < row.size() ? row.get(col) : "";
    }

    /** RFC 4180 rows: commas, quoted fields with "" for a quote, and line breaks inside quotes. */
    static List<List<String>> rows(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int start = !csv.isEmpty() && csv.charAt(0) == '﻿' ? 1 : 0;   // a BOM, as Excel's "CSV UTF-8" writes
        for (int i = start; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < csv.length() && csv.charAt(i + 1) == '"') { field.append('"'); i++; }
                else if (c == '"') quoted = false;
                else field.append(c);
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString()); field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') i++;
                row.add(field.toString()); field.setLength(0);
                if (!(row.size() == 1 && row.getFirst().isEmpty())) rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); rows.add(row); }
        return rows;
    }

    /** One CSV line: fields quoted only when they need it (a comma, quote or line break). */
    static void writeRow(StringBuilder out, List<String> row) {
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) out.append(',');
            String v = row.get(i);
            if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
                out.append('"').append(v.replace("\"", "\"\"")).append('"');
            } else {
                out.append(v);
            }
        }
        out.append('\n');
    }
}
