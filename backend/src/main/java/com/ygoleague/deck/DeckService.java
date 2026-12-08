package com.ygoleague.deck;

import com.ygoleague.api.explore.CatalogController.CatalogCard;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.BanStatus;
import com.ygoleague.banlist.CardNameIndex;
import com.ygoleague.banlist.CardRef;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.DeckLists.Line;
import com.ygoleague.deck.DeckLists.Parsed;
import com.ygoleague.deck.DeckLists.Row;
import com.ygoleague.deck.DeckLists.Section;
import com.ygoleague.gauntlet.GauntletService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * A user's decks and deck folders (YGO-128, docs/deck-editor-plan.md). Decks are private: every call names the caller,
 * and a deck or folder that isn't theirs is a 404, as if it didn't exist.
 *
 * <p>Each deck has a base variant holding its cards (other variants come with YGO-131). Deleting is soft: a deleted deck
 * is listed under Recently deleted for {@link #KEEP_DELETED} and can be restored; older ones are purged the next time
 * their owner opens the library.
 */
@Service
public class DeckService {

    public static final Duration KEEP_DELETED = Duration.ofDays(30);
    static final int MAX_DECKS = 1000;
    static final int MAX_FOLDERS = 200;
    static final int MAX_NAME = 60;
    static final int MAX_IMPORT_CHARS = 50_000;
    /** Sanity limits on a saved list, far above any real deck; the game's own limits are checks, not refusals. */
    static final int MAX_ROWS = 200;
    static final int MAX_COPIES = 60;

    /** A card as the deck pages show it: enough for the image, the kind and a short stats line. */
    public record DeckCard(long cardId, String name, String cardType, String frameType, String race, String attribute,
                           Integer level, Integer rank, Integer linkRating, Integer atk, Integer def, List<Long> passcodes,
                           LocalDate tcgDate) {}

    /** One card in one artwork in a section, with its copies. */
    public record Entry(DeckCard card, long passcode, int copies) {}

    public record Cover(long cardId, long passcode) {}

    /** A deck's tile in the library. {@code coverPasscode}: the chosen cover, else the first Main Deck card, else null. */
    public record DeckSummary(String id, String name, String folderId, Long coverPasscode, boolean coverChosen, int main,
                              int extra, int side, int variants, Instant createdAt, Instant updatedAt, Instant deletedAt) {}

    public record Folder(String id, String parentId, String name) {}

    /** The library: folders, decks, and decks deleted in the last {@link #KEEP_DELETED} (newest first). */
    public record Library(List<Folder> folders, List<DeckSummary> decks, List<DeckSummary> deleted) {}

    /** {@code version}: how many times the list has been saved; the next {@link #saveCards} sends it back (YGO-129). */
    public record DeckView(String id, String name, String folderId, Cover cover, Long coverPasscode, List<Entry> main,
                           List<Entry> extra, List<Entry> side, int version, Format format, Instant createdAt, Instant updatedAt) {}

    /**
     * A deck's format (YGO-130): a ban list and a release cutoff, either or both absent. {@code cutoff} is the one that
     * applies: the format's own, else the list's date. {@code unavailable}: the list is a league's you're no longer in.
     */
    public record Format(Long banListId, String banList, LocalDate listDate, boolean official, String league,
                         LocalDate tcgCutoff, LocalDate cutoff, boolean unavailable) {}

    /** A ban list you can check a deck against: every official list, and the lists of leagues you're in. */
    public record BanListChoice(long id, String name, LocalDate effectiveDate, boolean official, String league) {}

    /** A list's latest statuses by card id, for the editor's live check and badges. */
    public record BanListRules(long id, String name, LocalDate effectiveDate, Map<Long, BanStatus> statuses) {}

    /** An official list and whether the deck passes it (copies and release dates). */
    public record LegalIn(long banListId, String name, LocalDate effectiveDate, boolean legal) {}

    /** A row of a list to save; {@code passcode} null means the card's first artwork, {@code copies} null means 1. */
    public record ListEntry(Long cardId, Long passcode, Integer copies) {}

    /** A deck's whole list as the editor saves it, each section in its order. */
    public record CardList(List<ListEntry> main, List<ListEntry> extra, List<ListEntry> side) {}

    public record Saved(int version, Instant updatedAt) {}

    /** A line of an import that didn't become cards, with the closest card names when it looked like a name. */
    public record Problem(int line, String text, String reason, List<String> suggestions) {}

    /** What an import would make, before making it. */
    public record ImportPreview(String format, List<Entry> main, List<Entry> extra, List<Entry> side, List<Problem> problems) {}

    public record Created(String id, List<Problem> problems) {}

    /** A deck holding cards whose names contain the search, and which ones. */
    public record CardHit(String deckId, List<String> cards) {}

    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final GauntletService gauntlets;

    public DeckService(JdbcClient jdbc, PublicIds ids, GauntletService gauntlets) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.gauntlets = gauntlets;
    }

    // ---- Reading ------------------------------------------------------------------------------------------------

    @Transactional
    public Library library(CurrentUser user) {
        jdbc.sql("delete from deck where user_id = :u and deleted_at < :cutoff")
                .param("u", user.userId()).param("cutoff", java.sql.Timestamp.from(Instant.now().minus(KEEP_DELETED))).update();
        List<Folder> folders = jdbc.sql("select id, parent_id, name from deck_folder where user_id = :u order by lower(name), id")
                .param("u", user.userId())
                .query((rs, n) -> new Folder(folderId(rs.getLong(1)), folderId(rs.getObject(2, Long.class)), rs.getString(3)))
                .list();
        List<DeckSummary> all = summaries(user.userId());
        return new Library(folders, all.stream().filter(d -> d.deletedAt() == null).toList(),
                all.stream().filter(d -> d.deletedAt() != null).sorted(Comparator.comparing(DeckSummary::deletedAt).reversed()).toList());
    }

    private List<DeckSummary> summaries(long userId) {
        return jdbc.sql("""
                        select d.id, d.name, d.folder_id, d.cover_passcode,
                               (select e.passcode from deck_entry e where e.variant_id = v.id and e.section = 'MAIN'
                                order by e.position limit 1),
                               (select coalesce(sum(e.copies), 0) from deck_entry e where e.variant_id = v.id and e.section = 'MAIN'),
                               (select coalesce(sum(e.copies), 0) from deck_entry e where e.variant_id = v.id and e.section = 'EXTRA'),
                               (select coalesce(sum(e.copies), 0) from deck_entry e where e.variant_id = v.id and e.section = 'SIDE'),
                               (select count(*) from deck_variant x where x.deck_id = d.id),
                               d.created_at, d.updated_at, d.deleted_at
                        from deck d join deck_variant v on v.deck_id = d.id and v.is_base
                        where d.user_id = :u order by d.updated_at desc, d.id desc""")
                .param("u", userId)
                .query((rs, n) -> {
                    Long chosen = rs.getObject(4, Long.class);
                    return new DeckSummary(deckId(rs.getLong(1)), rs.getString(2), folderId(rs.getObject(3, Long.class)),
                            chosen != null ? chosen : rs.getObject(5, Long.class), chosen != null, rs.getInt(6), rs.getInt(7),
                            rs.getInt(8), rs.getInt(9), instant(rs, 10), instant(rs, 11), instant(rs, 12));
                })
                .list();
    }

    @Transactional(readOnly = true)
    public DeckView deck(String deckId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        Map<Section, List<Entry>> sections = entries(d.variantId);
        Long first = sections.get(Section.MAIN).isEmpty() ? null : sections.get(Section.MAIN).getFirst().passcode();
        Cover cover = d.coverCard == null ? null : new Cover(d.coverCard, d.coverPasscode);
        return new DeckView(deckId, d.name, folderId(d.folderId), cover, cover != null ? Long.valueOf(cover.passcode()) : first,
                sections.get(Section.MAIN), sections.get(Section.EXTRA), sections.get(Section.SIDE), d.version, format(d, user),
                d.createdAt, d.updatedAt);
    }

    // ---- Formats, ban lists and checks (YGO-130) -------------------------------------------------------------------

    private Format format(DeckRow d, CurrentUser user) {
        if (d.formatList == null) {
            return d.formatCutoff == null ? null : new Format(null, null, null, false, null, d.formatCutoff, d.formatCutoff, false);
        }
        record L(String name, LocalDate date, boolean official, String league) {}
        L l = jdbc.sql("""
                        select l.name, l.effective_date, l.official_key is not null, g.name
                        from ban_list l left join league g on g.id = l.league_id where l.id = :id""")
                .param("id", d.formatList)
                .query((rs, n) -> new L(rs.getString(1), rs.getObject(2, LocalDate.class), rs.getBoolean(3), rs.getString(4)))
                .single();
        boolean visible = l.official || listVisible(d.formatList, user);
        LocalDate cutoff = d.formatCutoff != null ? d.formatCutoff : l.date;
        return visible
                ? new Format(d.formatList, l.name, l.date, l.official, l.league, d.formatCutoff, cutoff, false)
                : new Format(null, null, null, false, null, d.formatCutoff, d.formatCutoff, true);
    }

    /** Sets the deck's format; both null clears it. The list must be one you can see. */
    @Transactional
    public void setFormat(String deckId, Long banListId, LocalDate tcgCutoff, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        if (banListId != null && !listVisible(banListId, user)) throw notFound();
        jdbc.sql("update deck set format_ban_list_id = :l, format_tcg_cutoff = :c, updated_at = now() where id = :d")
                .param("l", banListId).param("c", tcgCutoff).param("d", d.id).update();
    }

    /** The lists you can check against: official ones, newest first, then your leagues' own lists by league and name. */
    @Transactional(readOnly = true)
    public List<BanListChoice> banLists(CurrentUser user) {
        return jdbc.sql("""
                        select l.id, l.name, l.effective_date, l.official_key is not null, g.name
                        from ban_list l left join league g on g.id = l.league_id
                        where l.official_key is not null
                           or l.league_id in (select league_id from league_member where user_id = :u)
                        order by (l.official_key is null), l.effective_date desc nulls last, g.name, l.name""")
                .param("u", user.userId())
                .query((rs, n) -> new BanListChoice(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class),
                        rs.getBoolean(4), rs.getString(5)))
                .list();
    }

    @Transactional(readOnly = true)
    public BanListRules banListRules(long banListId, CurrentUser user) {
        if (!listVisible(banListId, user)) throw notFound();
        record L(String name, LocalDate date) {}
        L l = jdbc.sql("select name, effective_date from ban_list where id = :id").param("id", banListId)
                .query((rs, n) -> new L(rs.getString(1), rs.getObject(2, LocalDate.class))).single();
        return new BanListRules(banListId, l.name, l.date, statuses(banListId));
    }

    /**
     * The deck's problems under a list and cutoff: those given, else (with {@code useFormat}) the deck's format's. With no
     * list and no cutoff, sizes, copies and sections only.
     */
    @Transactional(readOnly = true)
    public List<DeckCheck.Problem> check(String deckId, Long banListId, LocalDate cutoff, boolean useFormat, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        Long list = banListId;
        LocalDate date = cutoff;
        if (useFormat && list == null && date == null) {
            Format f = format(d, user);
            if (f != null) { list = f.banListId(); date = f.cutoff(); }
        }
        if (list != null && !listVisible(list, user)) throw notFound();
        return DeckCheck.check(checkRows(d.variantId), DeckCheck.Rules.standard(list == null ? Map.of() : statuses(list), date));
    }

    /** Every official list, oldest first, and whether the deck passes it (its date as the release cutoff). */
    @Transactional(readOnly = true)
    public List<LegalIn> legalIn(String deckId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        List<DeckCheck.Row> rows = checkRows(d.variantId);
        record L(long id, String name, LocalDate date, long revision) {}
        List<L> lists = jdbc.sql("""
                        select l.id, l.name, l.effective_date,
                               (select r.id from ban_list_revision r where r.ban_list_id = l.id order by r.revision desc limit 1)
                        from ban_list l where l.official_key is not null order by l.effective_date, l.id""")
                .query((rs, n) -> new L(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class), rs.getLong(4))).list();
        Map<Long, Map<Long, BanStatus>> byRevision = new HashMap<>();
        Set<Long> cardIds = new HashSet<>();
        rows.forEach(r -> cardIds.add(r.cardId()));
        if (!cardIds.isEmpty() && !lists.isEmpty()) {
            jdbc.sql("select revision_id, card_id, status from ban_list_entry where revision_id in (:r) and card_id in (:c)")
                    .param("r", lists.stream().map(L::revision).toList()).param("c", cardIds)
                    .query((rs, n) -> byRevision.computeIfAbsent(rs.getLong(1), k -> new HashMap<>())
                            .put(rs.getLong(2), BanStatus.valueOf(rs.getString(3))))
                    .list();
        }
        return lists.stream().map(l -> new LegalIn(l.id, l.name, l.date,
                DeckCheck.passes(rows, byRevision.getOrDefault(l.revision, Map.of()), l.date))).toList();
    }

    private List<DeckCheck.Row> checkRows(long variantId) {
        return jdbc.sql("""
                        select c.id, c.name, e.section, sum(e.copies), c.card_type, c.tcg_date
                        from deck_entry e join card c on c.id = e.card_id where e.variant_id = :v
                        group by c.id, c.name, e.section, c.card_type, c.tcg_date""")
                .param("v", variantId)
                .query((rs, n) -> new DeckCheck.Row(rs.getLong(1), rs.getString(2), Section.valueOf(rs.getString(3)), rs.getInt(4),
                        isExtraDeck(rs.getString(5)), rs.getObject(6, LocalDate.class)))
                .list();
    }

    /** Official lists, and the lists of leagues you're a member of. */
    private boolean listVisible(long banListId, CurrentUser user) {
        return jdbc.sql("""
                        select exists (select 1 from ban_list l where l.id = :id and (l.official_key is not null
                            or l.league_id in (select league_id from league_member where user_id = :u)))""")
                .param("id", banListId).param("u", user.userId()).query(Boolean.class).single();
    }

    private Map<Long, BanStatus> statuses(long banListId) {
        Map<Long, BanStatus> out = new HashMap<>();
        jdbc.sql("""
                        select e.card_id, e.status from ban_list_entry e
                        where e.revision_id = (select r.id from ban_list_revision r where r.ban_list_id = :id
                                               order by r.revision desc limit 1)""")
                .param("id", banListId)
                .query((rs, n) -> out.put(rs.getLong(1), BanStatus.valueOf(rs.getString(2)))).list();
        return out;
    }

    /** The decks holding a card whose name contains {@code q} (at least 2 characters), with the matching names. */
    @Transactional(readOnly = true)
    public List<CardHit> withCard(String q, CurrentUser user) {
        String term = q == null ? "" : q.strip();
        if (term.length() < 2) return List.of();
        String like = "%" + term.toLowerCase(java.util.Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        Map<Long, Set<String>> hits = new LinkedHashMap<>();
        jdbc.sql("""
                        select d.id, c.name from deck d
                        join deck_variant v on v.deck_id = d.id and v.is_base
                        join deck_entry e on e.variant_id = v.id
                        join card c on c.id = e.card_id
                        where d.user_id = :u and d.deleted_at is null and lower(c.name) like :q
                        order by d.id, c.name""")
                .param("u", user.userId()).param("q", like)
                .query((rs, n) -> hits.computeIfAbsent(rs.getLong(1), k -> new java.util.TreeSet<>()).add(rs.getString(2)))
                .list();
        return hits.entrySet().stream().map(e -> new CardHit(deckId(e.getKey()), List.copyOf(e.getValue()))).toList();
    }

    // ---- Exports --------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public String ydk(String deckId, CurrentUser user) {
        DeckView d = deck(deckId, user);
        return DeckLists.ydk(rows(d.main()), rows(d.extra()), rows(d.side()));
    }

    /** The list as text, one {@code Nx Name} row per card (artworks of the same card counted together). */
    @Transactional(readOnly = true)
    public String text(String deckId, CurrentUser user) {
        DeckView d = deck(deckId, user);
        return DeckLists.text(byName(d.main()), byName(d.extra()), byName(d.side()));
    }

    private static List<Row> rows(List<Entry> entries) {
        return entries.stream().map(e -> new Row(e.card().name(), e.passcode(), e.copies())).toList();
    }

    private static List<Row> byName(List<Entry> entries) {
        Map<Long, Row> out = new LinkedHashMap<>();
        for (Entry e : entries) {
            out.merge(e.card().cardId(), new Row(e.card().name(), e.passcode(), e.copies()),
                    (a, b) -> new Row(a.name(), a.passcode(), a.copies() + b.copies()));
        }
        return List.copyOf(out.values());
    }

    // ---- Making decks ---------------------------------------------------------------------------------------------

    @Transactional
    public Created create(String name, String folderId, CurrentUser user) {
        return new Created(deckId(insert(user, validName(name), folder(folderId, user), null, Map.of())), List.of());
    }

    /** What importing {@code content} (a .ydk or a text list) would make. */
    @Transactional(readOnly = true)
    public ImportPreview preview(String content) {
        Resolved r = resolve(content);
        Map<Long, DeckCard> cards = cards(r.cardIds());
        Map<Section, List<Entry>> sections = new EnumMap<>(Section.class);
        for (Section s : Section.values()) {
            sections.put(s, r.sections.get(s).stream().map(k -> new Entry(cards.get(k.cardId), k.passcode, k.copies)).toList());
        }
        return new ImportPreview(r.ydk ? "ydk" : "text", sections.get(Section.MAIN), sections.get(Section.EXTRA),
                sections.get(Section.SIDE), r.problems);
    }

    /** Makes a deck from a .ydk or text list; lines that aren't cards are left out and returned as problems. */
    @Transactional
    public Created importDeck(String name, String folderId, String content, CurrentUser user) {
        String n = validName(name);
        Long folder = folder(folderId, user);
        Resolved r = resolve(content);
        if (r.sections.values().stream().allMatch(List::isEmpty)) throw bad("No cards found in the list");
        return new Created(deckId(insert(user, n, folder, null, r.sections)), r.problems);
    }

    /**
     * Copies a Gauntlet deck you can see (yours, or anyone's once the Gauntlet has ended) into your decks.
     * {@code gauntletId} may be left out: the deck's player id names its Gauntlet.
     */
    @Transactional
    public Created fromGauntlet(String gauntletId, String playerId, String folderId, CurrentUser user) {
        Long folder = folder(folderId, user);
        GauntletService.DeckView g = gauntlets.deck(gauntletId != null && !gauntletId.isBlank() ? gauntletId : gauntletOf(playerId),
                playerId, user);
        if (g.picks().isEmpty()) throw bad("That deck has no cards yet");
        Map<Section, List<Key>> sections = new EnumMap<>(Section.class);
        sections.put(Section.MAIN, merge(g.picks().stream().map(p -> key(p.card())).toList()));
        sections.put(Section.EXTRA, merge(g.extraDeck().stream().map(e -> key(e.card())).toList()));
        sections.put(Section.SIDE, List.of());
        String name = fileSafe(g.deckName());
        return new Created(deckId(insert(user, name.isEmpty() ? "Gauntlet deck" : name, folder, null, sortByKind(sections))), List.of());
    }

    /** The Gauntlet a deck (a Gauntlet player) belongs to, for callers that only know the deck (the duel lobby's list). */
    private String gauntletOf(String playerId) {
        long pid = ids.decode(PublicIdType.GAUNTLET_PLAYER, playerId).orElseThrow(DeckService::notFound);
        long gid = jdbc.sql("select gauntlet_id from gauntlet_player where id = :p").param("p", pid).query(Long.class)
                .optional().orElseThrow(DeckService::notFound);
        return ids.encode(PublicIdType.GAUNTLET, gid);
    }

    @Transactional
    public Created duplicate(String deckId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        Map<Section, List<Key>> sections = new EnumMap<>(Section.class);
        for (Section s : Section.values()) sections.put(s, new ArrayList<>());
        jdbc.sql("select section, card_id, passcode, copies from deck_entry where variant_id = :v order by section, position")
                .param("v", d.variantId)
                .query((rs, n) -> sections.get(Section.valueOf(rs.getString(1))).add(new Key(rs.getLong(2), rs.getLong(3), rs.getInt(4))))
                .list();
        Cover cover = d.coverCard == null ? null : new Cover(d.coverCard, d.coverPasscode);
        long copy = insert(user, copyName(d.name, user.userId()), d.folderId, cover, sections);
        jdbc.sql("update deck set format_ban_list_id = :l, format_tcg_cutoff = :c where id = :d")
                .param("l", d.formatList).param("c", d.formatCutoff).param("d", copy).update();
        return new Created(deckId(copy), List.of());
    }

    /** "Name (copy)", or "(copy 2)" and on when that's taken; cut to fit the name limit. */
    private String copyName(String name, long userId) {
        Set<String> taken = new HashSet<>(jdbc.sql("select name from deck where user_id = :u and deleted_at is null")
                .param("u", userId).query(String.class).list());
        for (int i = 1; ; i++) {
            String suffix = i == 1 ? " (copy)" : " (copy " + i + ")";
            String base = name.length() + suffix.length() > MAX_NAME ? name.substring(0, MAX_NAME - suffix.length()).strip() : name;
            if (!taken.contains(base + suffix)) return base + suffix;
        }
    }

    private long insert(CurrentUser user, String name, Long folderId, Cover cover, Map<Section, List<Key>> sections) {
        int count = jdbc.sql("select count(*) from deck where user_id = :u").param("u", user.userId()).query(Integer.class).single();
        if (count >= MAX_DECKS) throw bad("You have " + MAX_DECKS + " decks, the most there can be; delete some first");
        long deck = jdbc.sql("""
                        insert into deck (user_id, folder_id, name, cover_card_id, cover_passcode)
                        values (:u, :f, :n, :cc, :cp) returning id""")
                .param("u", user.userId()).param("f", folderId).param("n", name)
                .param("cc", cover == null ? null : cover.cardId()).param("cp", cover == null ? null : cover.passcode())
                .query(Long.class).single();
        long variant = jdbc.sql("insert into deck_variant (deck_id, name, is_base) values (:d, 'Base', true) returning id")
                .param("d", deck).query(Long.class).single();
        insertEntries(variant, sections);
        return deck;
    }

    private void insertEntries(long variant, Map<Section, List<Key>> sections) {
        for (var e : sections.entrySet()) {
            int position = 0;
            for (Key k : e.getValue()) {
                jdbc.sql("""
                                insert into deck_entry (variant_id, section, card_id, passcode, copies, position)
                                values (:v, :s, :c, :p, :n, :pos)""")
                        .param("v", variant).param("s", e.getKey().name()).param("c", k.cardId).param("p", k.passcode)
                        .param("n", k.copies).param("pos", position++).update();
            }
        }
    }

    // ---- Changing decks -------------------------------------------------------------------------------------------

    /**
     * Replaces the deck's list (the editor's autosave, YGO-129) if the deck is still at {@code version}; a save made from
     * an older copy is a 409, so two tabs never overwrite each other silently. Rows of the same card and artwork in a
     * section are added up. The game's rules (40 to 60 cards, 3 copies) aren't enforced: a deck breaking them can still
     * be saved (docs/deck-editor-plan.md decision 3).
     */
    @Transactional
    public Saved saveCards(String deckId, int version, CardList list, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        if (list == null) throw bad("No list to save");
        Map<Section, List<ListEntry>> given = new EnumMap<>(Section.class);
        given.put(Section.MAIN, list.main() == null ? List.of() : list.main());
        given.put(Section.EXTRA, list.extra() == null ? List.of() : list.extra());
        given.put(Section.SIDE, list.side() == null ? List.of() : list.side());
        if (given.values().stream().mapToInt(List::size).sum() > MAX_ROWS) throw bad("That's too many cards for a deck");

        Set<Long> cardIds = new HashSet<>();
        for (List<ListEntry> rows : given.values()) {
            for (ListEntry e : rows) {
                if (e == null || e.cardId() == null) throw bad("A card is missing its id");
                cardIds.add(e.cardId());
            }
        }
        Map<Long, DeckCard> cards = cards(cardIds);
        Map<Section, List<Key>> sections = new EnumMap<>(Section.class);
        for (var s : given.entrySet()) {
            List<Key> keys = new ArrayList<>();
            for (ListEntry e : s.getValue()) {
                DeckCard card = cards.get(e.cardId());
                if (card == null) throw bad("No card with id " + e.cardId());
                long passcode = e.passcode() == null ? card.passcodes().getFirst() : e.passcode();
                if (!card.passcodes().contains(passcode)) throw bad("That artwork isn't one of " + card.name() + "'s");
                int copies = e.copies() == null ? 1 : e.copies();
                if (copies < 1 || copies > MAX_COPIES) throw bad("Copies of " + card.name() + " must be 1 to " + MAX_COPIES);
                keys.add(new Key(card.cardId(), passcode, copies));
            }
            sections.put(s.getKey(), merge(keys));
        }

        Saved saved = jdbc.sql("""
                        update deck set version = version + 1, updated_at = now()
                        where id = :d and version = :v returning version, updated_at""")
                .param("d", d.id).param("v", version)
                .query((rs, n) -> new Saved(rs.getInt(1), instant(rs, 2))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "This deck was changed somewhere else (another tab or device)"));
        jdbc.sql("delete from deck_entry where variant_id = :v").param("v", d.variantId).update();
        insertEntries(d.variantId, sections);
        return saved;
    }

    @Transactional
    public void rename(String deckId, String name, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        jdbc.sql("update deck set name = :n, updated_at = now() where id = :d").param("n", validName(name)).param("d", d.id).update();
    }

    /** Puts decks in a folder, or at the top level when {@code folderId} is null. */
    @Transactional
    public void move(List<String> deckIds, String folderId, CurrentUser user) {
        Long folder = folder(folderId, user);
        for (String id : deckIds(deckIds)) {
            DeckRow d = require(id, user, false);
            jdbc.sql("update deck set folder_id = :f where id = :d").param("f", folder).param("d", d.id).update();
        }
    }

    /** Sets the cover to one artwork of any card, or back to the default (the first Main Deck card) with null. */
    @Transactional
    public void cover(String deckId, Cover cover, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        if (cover != null) {
            List<Long> passcodes = jdbc.sql("select passcodes from card where id = :c").param("c", cover.cardId())
                    .query((rs, n) -> Arrays.asList((Long[]) rs.getArray(1).getArray())).optional()
                    .orElseThrow(() -> bad("No such card"));
            if (!passcodes.contains(cover.passcode())) throw bad("That artwork isn't one of the card's");
        }
        jdbc.sql("update deck set cover_card_id = :c, cover_passcode = :p, updated_at = now() where id = :d")
                .param("c", cover == null ? null : cover.cardId()).param("p", cover == null ? null : cover.passcode())
                .param("d", d.id).update();
    }

    /** Moves decks to Recently deleted. */
    @Transactional
    public void delete(List<String> deckIds, CurrentUser user) {
        for (String id : deckIds(deckIds)) {
            DeckRow d = require(id, user, true);
            jdbc.sql("update deck set deleted_at = coalesce(deleted_at, now()) where id = :d").param("d", d.id).update();
        }
    }

    /** Brings decks back from Recently deleted; one whose folder has gone since comes back at the top level. */
    @Transactional
    public void restore(List<String> deckIds, CurrentUser user) {
        for (String id : deckIds(deckIds)) {
            DeckRow d = require(id, user, true);
            jdbc.sql("update deck set deleted_at = null where id = :d").param("d", d.id).update();
        }
    }

    // ---- Folders --------------------------------------------------------------------------------------------------

    @Transactional
    public Folder createFolder(String name, String parentId, CurrentUser user) {
        String n = validFolderName(name);
        Long parent = folder(parentId, user);
        int count = jdbc.sql("select count(*) from deck_folder where user_id = :u").param("u", user.userId()).query(Integer.class).single();
        if (count >= MAX_FOLDERS) throw bad("You have " + MAX_FOLDERS + " folders, the most there can be");
        long id = jdbc.sql("insert into deck_folder (user_id, parent_id, name) values (:u, :p, :n) returning id")
                .param("u", user.userId()).param("p", parent).param("n", n).query(Long.class).single();
        return new Folder(folderId(id), folderId(parent), n);
    }

    @Transactional
    public void renameFolder(String folderId, String name, CurrentUser user) {
        long id = requireFolder(folderId, user);
        jdbc.sql("update deck_folder set name = :n where id = :f").param("n", validFolderName(name)).param("f", id).update();
    }

    /** Moves a folder (and everything in it) into another, or to the top level with null; never into itself. */
    @Transactional
    public void moveFolder(String folderId, String parentId, CurrentUser user) {
        long id = requireFolder(folderId, user);
        Long parent = folder(parentId, user);
        for (Long at = parent; at != null; at = parentOf(at)) {
            if (at == id) throw bad("A folder can't go inside itself");
        }
        jdbc.sql("update deck_folder set parent_id = :p where id = :f").param("p", parent).param("f", id).update();
    }

    /** Deletes a folder; its decks and folders move up into its parent (or the top level). Nothing else is deleted. */
    @Transactional
    public void deleteFolder(String folderId, CurrentUser user) {
        long id = requireFolder(folderId, user);
        Long parent = parentOf(id);
        jdbc.sql("update deck set folder_id = :p where folder_id = :f").param("p", parent).param("f", id).update();
        jdbc.sql("update deck_folder set parent_id = :p where parent_id = :f").param("p", parent).param("f", id).update();
        jdbc.sql("delete from deck_folder where id = :f").param("f", id).update();
    }

    private Long parentOf(long folder) {
        return jdbc.sql("select parent_id from deck_folder where id = :f").param("f", folder)
                .query((rs, n) -> rs.getObject(1, Long.class)).optional().orElse(null);
    }

    // ---- Import resolution ----------------------------------------------------------------------------------------

    /** A card in one artwork with its copies: a row of a section. */
    private record Key(long cardId, long passcode, int copies) {}

    private record Resolved(boolean ydk, Map<Section, List<Key>> sections, List<Problem> problems) {
        Set<Long> cardIds() {
            Set<Long> out = new HashSet<>();
            sections.values().forEach(l -> l.forEach(k -> out.add(k.cardId)));
            return out;
        }
    }

    private record IndexCard(long id, String name, String cardType, List<Long> passcodes) {}

    /**
     * Matches a list's lines to cards: passcodes for a .ydk (any artwork's), names for a text list (the whole line first,
     * so "7 Colored Fish" is a card and not 7 of "Colored Fish"). Extra Deck monsters listed in the Main Deck move to the
     * Extra Deck; repeated cards merge; each section is sorted monsters, spells, traps, keeping the list's order within.
     */
    private Resolved resolve(String content) {
        if (content == null || content.isBlank()) throw bad("Paste a deck list or choose a .ydk file");
        if (content.length() > MAX_IMPORT_CHARS) throw bad("That list is too long to be a deck");
        Parsed parsed = DeckLists.parse(content);
        List<IndexCard> catalog = jdbc.sql("select id, name, card_type, passcodes from card")
                .query((rs, n) -> new IndexCard(rs.getLong(1), rs.getString(2), rs.getString(3),
                        Arrays.asList((Long[]) rs.getArray(4).getArray())))
                .list();
        Map<Long, IndexCard> byId = new HashMap<>();
        Map<Long, IndexCard> byPasscode = new HashMap<>();
        for (IndexCard c : catalog) {
            byId.put(c.id, c);
            c.passcodes.forEach(p -> byPasscode.put(p, c));
        }
        CardNameIndex names = new CardNameIndex(catalog.stream()
                .map(c -> new CardNameIndex.CatalogCard(c.id, c.name, c.passcodes, null)).toList());

        List<Problem> problems = new ArrayList<>();
        parsed.junk().forEach(l -> problems.add(new Problem(l.number(), l.text(), "Not a passcode", List.of())));
        List<Placed> placed = new ArrayList<>();
        for (Line l : parsed.cards()) {
            if (l.copies() <= 0) {
                problems.add(new Problem(l.number(), l.text(), "No copies", List.of()));
                continue;
            }
            IndexCard card;
            long passcode;
            int copies = l.copies();
            if (l.passcode() != null) {
                card = byPasscode.get(l.passcode());
                if (card == null) {
                    problems.add(new Problem(l.number(), l.text(), "No card has this passcode", List.of()));
                    continue;
                }
                passcode = l.passcode();
            } else {
                CardNameIndex.Resolution whole = names.resolve(new CardRef(l.text(), null));
                if (whole instanceof CardNameIndex.Matched) copies = 1;   // the line is a card's whole name
                CardNameIndex.Resolution split = whole instanceof CardNameIndex.Matched ? whole : names.resolve(new CardRef(l.name(), null));
                if (!(split instanceof CardNameIndex.Matched m)) {
                    CardNameIndex.Unmatched u = (CardNameIndex.Unmatched) split;
                    problems.add(new Problem(l.number(), l.text(), "No card with this name", u.suggestions()));
                    continue;
                }
                card = byId.get(m.card().id());
                passcode = card.passcodes.getFirst();
            }
            Section section = l.section() == Section.MAIN && isExtraDeck(card.cardType) ? Section.EXTRA : l.section();
            placed.add(new Placed(section, kind(card.cardType), new Key(card.id, passcode, copies)));
        }
        Map<Section, List<Key>> sections = new EnumMap<>(Section.class);
        for (Section s : Section.values()) {
            sections.put(s, merge(placed.stream().filter(p -> p.section == s)
                    .sorted(Comparator.comparingInt(Placed::kind)).map(Placed::key).toList()));
        }
        return new Resolved(parsed.ydk(), sections, problems);
    }

    private record Placed(Section section, int kind, Key key) {}

    private Map<Section, List<Key>> sortByKind(Map<Section, List<Key>> sections) {
        Map<Long, DeckCard> cards = cards(sections.values().stream().flatMap(List::stream).map(Key::cardId).toList());
        Map<Section, List<Key>> out = new EnumMap<>(Section.class);
        sections.forEach((s, keys) -> out.put(s, keys.stream()
                .sorted(Comparator.comparingInt(k -> kind(cards.get(k.cardId).cardType()))).toList()));
        return out;
    }

    /** Adds up repeated card-and-artwork rows, keeping each one's first place. */
    private static List<Key> merge(List<Key> keys) {
        Map<String, Key> out = new LinkedHashMap<>();
        for (Key k : keys) {
            out.merge(k.cardId + ":" + k.passcode, k, (a, b) -> new Key(a.cardId, a.passcode, a.copies + b.copies));
        }
        return List.copyOf(out.values());
    }

    private static Key key(CatalogCard card) {
        return new Key(card.cardId(), card.passcode(), 1);
    }

    /** 0 monsters, 1 spells, 2 traps: the order a list is shown in. */
    static int kind(String cardType) {
        if (cardType.startsWith("Spell")) return 1;
        if (cardType.startsWith("Trap")) return 2;
        return 0;
    }

    /** Fusion, Synchro, Xyz and Link monsters (Pendulum ones included) live in the Extra Deck. */
    static boolean isExtraDeck(String cardType) {
        return cardType.contains("Fusion") || cardType.contains("Synchro") || cardType.contains("XYZ") || cardType.contains("Link");
    }

    // ---- Cards ----------------------------------------------------------------------------------------------------

    private Map<Section, List<Entry>> entries(long variantId) {
        record E(Section section, long cardId, long passcode, int copies) {}
        List<E> rows = jdbc.sql("select section, card_id, passcode, copies from deck_entry where variant_id = :v order by position")
                .param("v", variantId)
                .query((rs, n) -> new E(Section.valueOf(rs.getString(1)), rs.getLong(2), rs.getLong(3), rs.getInt(4)))
                .list();
        Map<Long, DeckCard> cards = cards(rows.stream().map(E::cardId).toList());
        Map<Section, List<Entry>> out = new EnumMap<>(Section.class);
        for (Section s : Section.values()) out.put(s, new ArrayList<>());
        rows.forEach(r -> out.get(r.section).add(new Entry(cards.get(r.cardId), r.passcode, r.copies)));
        return out;
    }

    private Map<Long, DeckCard> cards(Collection<Long> cardIds) {
        if (cardIds.isEmpty()) return Map.of();
        Map<Long, DeckCard> out = new HashMap<>();
        jdbc.sql("""
                        select id, name, card_type, frame_type, race, attribute, level, rank, link_rating, atk, def, passcodes,
                               tcg_date
                        from card where id in (:ids)""")
                .param("ids", Set.copyOf(cardIds))
                .query((rs, n) -> new DeckCard(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getObject(7, Integer.class), rs.getObject(8, Integer.class), rs.getObject(9, Integer.class),
                        rs.getObject(10, Integer.class), rs.getObject(11, Integer.class), Arrays.asList((Long[]) rs.getArray(12).getArray()),
                        rs.getObject(13, LocalDate.class)))
                .list().forEach(c -> out.put(c.cardId(), c));
        return out;
    }

    // ---- Access and validation ------------------------------------------------------------------------------------

    private record DeckRow(long id, long variantId, String name, Long folderId, Long coverCard, Long coverPasscode,
                           int version, Long formatList, LocalDate formatCutoff, Instant createdAt, Instant updatedAt) {}

    /** The caller's deck, or 404; a deleted one only when {@code deletedToo}. */
    private DeckRow require(String deckId, CurrentUser user, boolean deletedToo) {
        long id = ids.decode(PublicIdType.DECK, deckId).orElseThrow(DeckService::notFound);
        return jdbc.sql("""
                        select d.id, v.id, d.name, d.folder_id, d.cover_card_id, d.cover_passcode, d.version,
                               d.format_ban_list_id, d.format_tcg_cutoff, d.created_at, d.updated_at
                        from deck d join deck_variant v on v.deck_id = d.id and v.is_base
                        where d.id = :d and d.user_id = :u and (:all or d.deleted_at is null)""")
                .param("d", id).param("u", user.userId()).param("all", deletedToo)
                .query((rs, n) -> new DeckRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getObject(4, Long.class),
                        rs.getObject(5, Long.class), rs.getObject(6, Long.class), rs.getInt(7), rs.getObject(8, Long.class),
                        rs.getObject(9, LocalDate.class), instant(rs, 10), instant(rs, 11)))
                .optional().orElseThrow(DeckService::notFound);
    }

    private long requireFolder(String folderId, CurrentUser user) {
        Long id = folder(folderId, user);
        if (id == null) throw notFound();
        return id;
    }

    /** The caller's folder's id, null for none (the top level), or 404 for a folder that isn't theirs. */
    private Long folder(String folderId, CurrentUser user) {
        if (folderId == null || folderId.isBlank()) return null;
        long id = ids.decode(PublicIdType.DECK_FOLDER, folderId).orElseThrow(DeckService::notFound);
        boolean mine = jdbc.sql("select exists (select 1 from deck_folder where id = :f and user_id = :u)")
                .param("f", id).param("u", user.userId()).query(Boolean.class).single();
        if (!mine) throw notFound();
        return id;
    }

    private static List<String> deckIds(List<String> deckIds) {
        if (deckIds == null || deckIds.isEmpty()) throw bad("Choose at least one deck");
        if (deckIds.size() > MAX_DECKS) throw bad("Too many decks at once");
        return deckIds.stream().filter(Objects::nonNull).distinct().toList();
    }

    /** Characters a deck name can't have: the name is the .ydk's file name (as for Gauntlet decks, YGO-100). */
    private static final Pattern NOT_IN_FILE_NAMES = GauntletService.NOT_IN_FILE_NAMES;

    static String validName(String name) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) throw bad("Give the deck a name");
        if (n.length() > MAX_NAME) throw bad("A deck name can be at most " + MAX_NAME + " characters");
        if (NOT_IN_FILE_NAMES.matcher(n).find()) throw bad("A deck name can't contain \\ / : * ? \" < > |, since it's the file's name");
        if (n.startsWith(".")) throw bad("A deck name can't start with a dot");
        return n;
    }

    /** A name made file-safe rather than refused (for names that come from elsewhere, like a Gauntlet deck's). */
    static String fileSafe(String name) {
        String n = NOT_IN_FILE_NAMES.matcher(name == null ? "" : name).replaceAll("").strip().replaceFirst("^\\.+", "");
        return n.length() > MAX_NAME ? n.substring(0, MAX_NAME).strip() : n;
    }

    static String validFolderName(String name) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) throw bad("Give the folder a name");
        if (n.length() > MAX_NAME) throw bad("A folder name can be at most " + MAX_NAME + " characters");
        return n;
    }

    private String deckId(long id) {
        return ids.encode(PublicIdType.DECK, id);
    }

    private String folderId(Long id) {
        return id == null ? null : ids.encode(PublicIdType.DECK_FOLDER, id);
    }

    private static Instant instant(ResultSet rs, int column) throws SQLException {
        var t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck or folder");
    }
}
