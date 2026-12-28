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
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonAccess.SeasonRef;
import com.ygoleague.season.SeasonStatus;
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
    /**
     * An imported list's lines and their length (YGO-289): far above any real list (a deck is at most 90 cards, a
     * card's name under 100 characters), and they bound the work. A line no card matches is checked against every
     * card's name for suggestions, so without them a list of junk lines tied up a server thread and a database
     * connection for minutes.
     */
    static final int MAX_IMPORT_LINES = 500;
    static final int MAX_IMPORT_LINE = 200;
    /** Unmatched lines that come back with suggestions; the rest are listed without (it's a pass over every card). */
    static final int MAX_SUGGESTED = 50;
    /** Sanity limits on a saved list, far above any real deck; the game's own limits are checks, not refusals. */
    static final int MAX_ROWS = 200;
    static final int MAX_COPIES = 60;
    static final int MAX_VARIANTS = 20;
    static final int MAX_VARIANT_NAME = 40;

    /** A card as the deck pages show it: enough for the image, the kind and a short stats line. */
    public record DeckCard(long cardId, String name, String cardType, String frameType, String race, String attribute,
                           Integer level, Integer rank, Integer linkRating, Integer atk, Integer def, List<Long> passcodes,
                           LocalDate tcgDate) {}

    /** One card in one artwork in a section, with its copies. */
    public record Entry(DeckCard card, long passcode, int copies) {}

    public record Cover(long cardId, long passcode) {}

    /**
     * A deck's ace (YGO-243): the monster, in one artwork, whose first summon in a duel gets an intro on the duel
     * screen. Until the player chooses, it is the chosen cover when that card is a monster.
     */
    public record Ace(long cardId, long passcode) {}

    /** A deck's tile in the library. {@code coverPasscode}: the chosen cover, else the first Main Deck card, else null. */
    public record DeckSummary(String id, String name, String folderId, Long coverPasscode, boolean coverChosen, int main,
                              int extra, int side, int variants, Instant createdAt, Instant updatedAt, Instant deletedAt,
                              List<Placement> formats) {}

    /**
     * Where a deck shows when the library is divided by format (YGO-223): the base ({@code variantId} null) under the deck's
     * own format, and each variant with a ban list of its own (YGO-222) under that list. {@code group} is a
     * {@link FormatGroup#key()}.
     */
    public record Placement(String group, String variantId, String variantName) {}

    /**
     * One group of the by-format view (YGO-223): a ban list ({@code list:<id>}), a league's format ({@code season:<id>},
     * named after the league), or {@code none} (no ban list, or one you can't see any more). {@code date}: the list's.
     */
    public record FormatGroup(String key, String name, LocalDate date, boolean official, String league) {}

    /** {@code banListId}: a [Bot Decks] library format folder's default ban list (YGO-153); null elsewhere. */
    public record Folder(String id, String parentId, String name, Long banListId) {}

    /** The library: folders, decks, and decks deleted in the last {@link #KEEP_DELETED} (newest first). */
    public record Library(List<Folder> folders, List<DeckSummary> decks, List<DeckSummary> deleted, List<FormatGroup> formats) {}

    /**
     * {@code version}: how many times the list has been saved; the next {@link #saveCards} sends it back (YGO-129).
     * {@code ace}: the deck's ace, if it has one; {@code aceChosen}: whether the player chose it (or chose none), as
     * opposed to it following the cover (YGO-243).
     */
    public record DeckView(String id, String name, String folderId, Cover cover, Long coverPasscode, List<Entry> main,
                           List<Entry> extra, List<Entry> side, int version, Format format, List<VariantView> variants,
                           Instant createdAt, Instant updatedAt, boolean readOnly, Ace ace, boolean aceChosen) {

        /**
         * The same deck, shown to someone who may look but not change it (YGO-227: a [Bot Decks] deck to a player who
         * isn't a site admin).
         */
        public DeckView asReadOnly() {
            return new DeckView(id, name, folderId, cover, coverPasscode, main, extra, side, version, format, variants,
                    createdAt, updatedAt, true, ace, aceChosen);
        }
    }

    /**
     * A deck's variant (YGO-131): the base (first, no changes) or a named set of changes to it. The editor works out each
     * variant's list itself; exports and checks take {@code ?variant=}. {@code format} (YGO-222): the variant's own ban
     * list, its cutoff the list's date; null when it follows the deck's format (always, for the base).
     */
    public record VariantView(String id, String name, boolean base, List<Change> changes, Format format) {}

    /** A variant's change: copies of a card (in one artwork) added to a section, or taken out (negative). */
    public record Change(String section, DeckCard card, long passcode, int copies, boolean stale) {}

    /** A change as the editor saves it. */
    public record ChangeEntry(String section, Long cardId, Long passcode, Integer copies) {}

    /** All of one variant's changes, replacing what it had. */
    public record VariantChanges(String id, List<ChangeEntry> changes) {}

    public record CreatedVariant(String id, int version) {}

    /**
     * A deck's format (YGO-130): a ban list and a release cutoff, either or both absent. {@code cutoff} is the one that
     * applies: the format's own, else the list's date. {@code unavailable}: the list (or season) is a league's you're no
     * longer in. Or a league season (YGO-133): {@code season} set and the rest empty, since the season's pool and rules
     * replace the list and cutoff.
     */
    public record Format(Long banListId, String banList, LocalDate listDate, boolean official, String league,
                         LocalDate tcgCutoff, LocalDate cutoff, boolean unavailable, SeasonFormat season) {}

    /**
     * A deck's season (YGO-133). {@code player}: you play in it (your roster counts). {@code newerSeasonId} and
     * {@code newerSeason}: the season the league now opens on, when it's newer than this one (the deck stays pinned; the
     * editor offers to move it).
     */
    public record SeasonFormat(String leagueId, String league, String seasonId, String name, SeasonStatus status, boolean player,
                               String newerSeasonId, String newerSeason) {}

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
    private final SeasonDecks seasons;

    public DeckService(JdbcClient jdbc, PublicIds ids, GauntletService gauntlets, SeasonDecks seasons) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.gauntlets = gauntlets;
        this.seasons = seasons;
    }

    // ---- Reading ------------------------------------------------------------------------------------------------

    @Transactional
    public Library library(CurrentUser user) {
        jdbc.sql("delete from deck where user_id = :u and deleted_at < :cutoff")
                .param("u", user.userId()).param("cutoff", java.sql.Timestamp.from(Instant.now().minus(KEEP_DELETED))).update();
        List<Folder> folders = jdbc.sql("select id, parent_id, name, ban_list_id from deck_folder where user_id = :u order by lower(name), id")
                .param("u", user.userId())
                .query((rs, n) -> new Folder(folderId(rs.getLong(1)), folderId(rs.getObject(2, Long.class)), rs.getString(3),
                        rs.getObject(4, Long.class)))
                .list();
        Map<Long, List<Placement>> placements = new HashMap<>();
        List<FormatGroup> groups = placements(user, placements);
        List<DeckSummary> all = summaries(user.userId(), placements);
        return new Library(folders, all.stream().filter(d -> d.deletedAt() == null).toList(),
                all.stream().filter(d -> d.deletedAt() != null).sorted(Comparator.comparing(DeckSummary::deletedAt).reversed()).toList(),
                groups);
    }

    /**
     * Fills {@code out} with each deck's placements (base first, then variants in their order) and returns the groups
     * used by decks not deleted: lists newest first, then leagues by name, then {@code none}.
     */
    private List<FormatGroup> placements(CurrentUser user, Map<Long, List<Placement>> out) {
        record V(long deck, long variant, String name, boolean base, Long list, Long season, boolean deleted) {}
        List<V> rows = jdbc.sql("""
                        select d.id, v.id, v.name, v.is_base,
                               case when v.is_base then d.format_ban_list_id else v.format_ban_list_id end,
                               case when v.is_base then d.format_season_id end, d.deleted_at is not null
                        from deck d join deck_variant v on v.deck_id = d.id
                        where d.user_id = :u
                          and (v.is_base or (v.format_ban_list_id is not null and (d.format_season_id is not null
                               or v.format_ban_list_id is distinct from d.format_ban_list_id)))
                        order by d.id, v.is_base desc, v.position, v.id""")
                .param("u", user.userId())
                .query((rs, n) -> new V(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getBoolean(4),
                        rs.getObject(5, Long.class), rs.getObject(6, Long.class), rs.getBoolean(7)))
                .list();
        // The lists and league formats you can still see.
        Map<Long, FormatGroup> lists = new HashMap<>();
        jdbc.sql("""
                        select l.id, l.name, l.effective_date, l.official_key is not null, g.name
                        from ban_list l left join league g on g.id = l.league_id
                        where l.id in (select case when v.is_base then d.format_ban_list_id else v.format_ban_list_id end
                                       from deck d join deck_variant v on v.deck_id = d.id where d.user_id = :u)
                          and (l.official_key is not null or l.league_id in (select league_id from league_member where user_id = :u))""")
                .param("u", user.userId())
                .query(rs -> {
                    lists.put(rs.getLong(1), new FormatGroup("list:" + rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class),
                            rs.getBoolean(4), rs.getString(5)));
                });
        Map<Long, FormatGroup> seasonGroups = new HashMap<>();
        jdbc.sql("""
                        select s.id, g.name from season s join league g on g.id = s.league_id
                        where s.id in (select format_season_id from deck where user_id = :u)
                          and s.league_id in (select league_id from league_member where user_id = :u)""")
                .param("u", user.userId())
                .query(rs -> {
                    seasonGroups.put(rs.getLong(1), new FormatGroup("season:" + ids.encode(PublicIdType.SEASON, rs.getLong(1)),
                            rs.getString(2), null, false, null));
                });
        FormatGroup none = new FormatGroup("none", "No ban list", null, false, null);
        Set<FormatGroup> used = new HashSet<>();
        for (V v : rows) {
            FormatGroup g = v.season != null ? seasonGroups.getOrDefault(v.season, none)
                    : v.list != null ? lists.getOrDefault(v.list, none) : none;
            // A variant whose own list you can't see any more stays under its deck's base.
            if (!v.base && g == none) continue;
            out.computeIfAbsent(v.deck, k -> new ArrayList<>())
                    .add(new Placement(g.key(), v.base ? null : variantId(v.variant), v.base ? null : v.name));
            if (!v.deleted) used.add(g);
        }
        Comparator<FormatGroup> order = Comparator
                .comparingInt((FormatGroup g) -> g.key().startsWith("list:") ? 0 : g.key().startsWith("season:") ? 1 : 2)
                .thenComparing(FormatGroup::date, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(g -> g.name().toLowerCase());
        return used.stream().sorted(order).toList();
    }

    private List<DeckSummary> summaries(long userId, Map<Long, List<Placement>> placements) {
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
                            rs.getInt(8), rs.getInt(9), instant(rs, 10), instant(rs, 11), instant(rs, 12),
                            placements.getOrDefault(rs.getLong(1), List.of()));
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
                variants(d, user), d.createdAt, d.updatedAt, false, d.ace, d.aceChosen);
    }

    // ---- Duels (YGO-132) ----------------------------------------------------------------------------------------------

    /**
     * One of your decks or variants as a duel choice: {@code variantId} names it (the base has one too), {@code deckId} its
     * deck; {@code variant} null for the base; {@code folders} its folder path, outermost first; {@code cutoff} its
     * format's release cutoff; {@code officialList} its format's list when that's an official one (the lobby's default);
     * {@code main} its Main Deck size.
     */
    public record DuelDeck(String variantId, String deckId, String deck, String variant, List<String> folders, LocalDate cutoff,
                           Long officialList, int main, Instant updatedAt) {}

    /** A card of a deck to duel with, one per copy; {@code passcode} the chosen artwork's, {@code firstPasscode} the card's. */
    public record DuelCard(long cardId, String name, long passcode, long firstPasscode) {}

    /** {@code aceCardId}: the deck's ace (YGO-243), which this list may or may not hold; null for none. */
    public record DuelList(String name, List<DuelCard> main, List<DuelCard> extra, List<DuelCard> side, Long aceCardId) {

        /** A list without an ace. */
        public DuelList(String name, List<DuelCard> main, List<DuelCard> extra, List<DuelCard> side) {
            this(name, main, extra, side, null);
        }
    }

    /** Your decks (not deleted) and their variants, most recently edited first; each deck's base, then its variants. */
    @Transactional(readOnly = true)
    public List<DuelDeck> duelDecks(long userId) {
        Map<Long, String[]> folders = new HashMap<>();   // id -> {name, parent id or null}
        jdbc.sql("select id, name, parent_id from deck_folder where user_id = :u").param("u", userId)
                .query((rs, n) -> folders.put(rs.getLong(1), new String[] {rs.getString(2), rs.getString(3)})).list();
        record D(long id, String name, Long folder, LocalDate cutoff, Long official, Long season, Instant updated) {}
        List<D> rows = jdbc.sql("""
                        select d.id, d.name, d.folder_id, coalesce(d.format_tcg_cutoff, l.effective_date),
                               case when l.official_key is not null then l.id end, d.format_season_id, d.updated_at
                        from deck d left join ban_list l on l.id = d.format_ban_list_id
                        where d.user_id = :u and d.deleted_at is null order by d.updated_at desc, d.id desc""")
                .param("u", userId)
                .query((rs, n) -> new D(rs.getLong(1), rs.getString(2), rs.getObject(3, Long.class),
                        rs.getObject(4, LocalDate.class), rs.getObject(5, Long.class), rs.getObject(6, Long.class), instant(rs, 7)))
                .list();
        List<DuelDeck> out = new ArrayList<>();
        for (D row : rows) {
            // A season deck's defaults are its season's: the cutoff, and the list when it's an official one (YGO-133).
            D d = row.season == null ? row : seasons.duelFormat(row.season, userId)
                    .map(f -> new D(row.id, row.name, row.folder, f.cutoff(), f.officialList(), row.season, row.updated))
                    .orElse(new D(row.id, row.name, row.folder, null, null, row.season, row.updated));
            List<String> path = folderPath(folders, d.folder);
            List<VariantRow> variants = variantRows(d.id);
            long baseId = variants.stream().filter(VariantRow::base).findFirst().orElseThrow().id();
            List<DeckVariants.Line> base = lines(baseId);
            for (VariantRow v : variants) {
                List<DeckVariants.Line> list = v.base ? base : DeckVariants.resolve(base, lines(v.id));
                int main = list.stream().filter(l -> l.section() == Section.MAIN).mapToInt(DeckVariants.Line::copies).sum();
                // YGO-222: a variant built for its own list defaults to that list and its date.
                ListInfo own = v.banList == null ? null : listInfo(v.banList);
                LocalDate cutoff = own != null ? own.date() : d.cutoff;
                Long official = own != null ? (own.official() ? v.banList : null) : d.official;
                out.add(new DuelDeck(variantId(v.id), deckId(d.id), d.name, v.base ? null : v.name, path, cutoff, official, main,
                        d.updated));
            }
        }
        return out;
    }

    private static List<String> folderPath(Map<Long, String[]> folders, Long id) {
        List<String> names = new ArrayList<>();
        for (Long f = id; f != null && folders.containsKey(f); ) {
            String[] row = folders.get(f);
            names.addFirst(row[0]);
            f = row[1] == null ? null : Long.valueOf(row[1]);
        }
        return List.copyOf(names);
    }

    /** A deck or variant of yours (by the variant's public id) as cards, one per copy; empty if it isn't yours. */
    @Transactional(readOnly = true)
    public java.util.Optional<DuelList> duelList(long userId, String variantPublicId) {
        java.util.Optional<Long> vid = ids.decode(PublicIdType.DECK_VARIANT, variantPublicId);
        if (vid.isEmpty()) return java.util.Optional.empty();
        java.util.Optional<Long> deckId = jdbc.sql("""
                        select d.id from deck_variant v join deck d on d.id = v.deck_id
                        where v.id = :v and d.user_id = :u and d.deleted_at is null""")
                .param("v", vid.get()).param("u", userId).query(Long.class).optional();
        if (deckId.isEmpty()) return java.util.Optional.empty();
        DeckRow d = requireRow(deckId.get(), userId, false);
        VariantRow v = variantRows(d.id).stream().filter(x -> x.id == vid.get()).findFirst().orElseThrow();
        Map<Section, List<Entry>> list = listOf(d, v);
        java.util.function.Function<List<Entry>, List<DuelCard>> copies = entries -> entries.stream()
                .flatMap(e -> java.util.stream.Stream.generate(() -> new DuelCard(e.card().cardId(), e.card().name(), e.passcode(),
                        e.card().passcodes().getFirst())).limit(e.copies()))
                .toList();
        return java.util.Optional.of(new DuelList(v.base ? d.name : d.name + " › " + v.name, copies.apply(list.get(Section.MAIN)),
                copies.apply(list.get(Section.EXTRA)), copies.apply(list.get(Section.SIDE)),
                d.ace == null ? null : d.ace.cardId()));
    }

    /**
     * A deck or variant of the user's (by the variant's public id) checked against a league's rules as that player sees
     * them (YGO-192: their roster, the pool, the limits); empty if it isn't theirs.
     */
    @Transactional(readOnly = true)
    public java.util.Optional<List<DeckCheck.Problem>> seasonCheck(long userId, String variantPublicId, DeckCheck.SeasonRules rules) {
        java.util.Optional<Long> vid = ids.decode(PublicIdType.DECK_VARIANT, variantPublicId);
        if (vid.isEmpty()) return java.util.Optional.empty();
        java.util.Optional<Long> deckId = jdbc.sql("""
                        select d.id from deck_variant v join deck d on d.id = v.deck_id
                        where v.id = :v and d.user_id = :u and d.deleted_at is null""")
                .param("v", vid.get()).param("u", userId).query(Long.class).optional();
        if (deckId.isEmpty()) return java.util.Optional.empty();
        DeckRow d = requireRow(deckId.get(), userId, false);
        VariantRow v = variantRows(d.id).stream().filter(x -> x.id == vid.get()).findFirst().orElseThrow();
        return java.util.Optional.of(DeckCheck.check(checkRows(listOf(d, v)), DeckCheck.Rules.season(rules)));
    }

    // ---- Variants (YGO-131) ----------------------------------------------------------------------------------------

    /** {@code banList} (YGO-222): the variant's own ban list, or null for the deck's format. */
    private record VariantRow(long id, String name, boolean base, Long banList) {}

    private List<VariantRow> variantRows(long deckId) {
        return jdbc.sql("""
                        select id, name, is_base, format_ban_list_id from deck_variant where deck_id = :d
                        order by is_base desc, position, id""")
                .param("d", deckId).query((rs, n) -> new VariantRow(rs.getLong(1), rs.getString(2), rs.getBoolean(3),
                        rs.getObject(4, Long.class))).list();
    }

    private List<VariantView> variants(DeckRow d, CurrentUser user) {
        List<VariantRow> rows = variantRows(d.id);
        List<DeckVariants.Line> base = lines(d.variantId);
        List<VariantView> out = new ArrayList<>();
        for (VariantRow v : rows) {
            if (v.base) { out.add(new VariantView(variantId(v.id), "Base", true, List.of(), null)); continue; }
            List<DeckVariants.Line> changes = lines(v.id);
            Map<Long, DeckCard> cards = cards(changes.stream().map(DeckVariants.Line::cardId).toList());
            out.add(new VariantView(variantId(v.id), v.name, false, changes.stream()
                    .map(c -> new Change(c.section().name(), cards.get(c.cardId()), c.passcode(), c.copies(), DeckVariants.stale(c, base)))
                    .toList(), v.banList == null ? null : listFormat(v.banList, null, user)));
        }
        return out;
    }

    /** A variant's rows (the base's list, or another variant's changes), in order, with each card's kind, Level and name. */
    private List<DeckVariants.Line> lines(long variantId) {
        return jdbc.sql("""
                        select e.section, e.card_id, e.passcode, e.copies, c.card_type, coalesce(c.level, c.rank, c.link_rating, 0), c.name
                        from deck_entry e join card c on c.id = e.card_id where e.variant_id = :v order by e.section, e.position""")
                .param("v", variantId)
                .query((rs, n) -> new DeckVariants.Line(Section.valueOf(rs.getString(1)), rs.getLong(2), rs.getLong(3), rs.getInt(4),
                        kind(rs.getString(5)), rs.getInt(6), rs.getString(7)))
                .list();
    }

    /** The deck's variant by public id (null or blank: the base), or 404. */
    private VariantRow variant(DeckRow d, String variantId) {
        if (variantId == null || variantId.isBlank()) return new VariantRow(d.variantId, "Base", true, null);
        long id = ids.decode(PublicIdType.DECK_VARIANT, variantId).orElseThrow(DeckService::notFound);
        return jdbc.sql("select id, name, is_base, format_ban_list_id from deck_variant where id = :v and deck_id = :d")
                .param("v", id).param("d", d.id)
                .query((rs, n) -> new VariantRow(rs.getLong(1), rs.getString(2), rs.getBoolean(3), rs.getObject(4, Long.class))).optional()
                .orElseThrow(DeckService::notFound);
    }

    /** A variant's whole list: the base's, or the base with the variant's changes applied. */
    private Map<Section, List<Entry>> listOf(DeckRow d, VariantRow v) {
        if (v.base) return entries(d.variantId);
        List<DeckVariants.Line> resolved = DeckVariants.resolve(lines(d.variantId), lines(v.id));
        Map<Long, DeckCard> cards = cards(resolved.stream().map(DeckVariants.Line::cardId).toList());
        Map<Section, List<Entry>> out = new EnumMap<>(Section.class);
        for (Section s : Section.values()) out.put(s, new ArrayList<>());
        resolved.forEach(l -> out.get(l.section()).add(new Entry(cards.get(l.cardId()), l.passcode(), l.copies())));
        return out;
    }

    /** "Frogs", or "Frogs - vs Chaos" for a variant: the export's file name. */
    public String exportName(String deckId, String variantId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        VariantRow v = variant(d, variantId);
        return v.base ? d.name : d.name + " - " + v.name;
    }

    /** A new variant named {@code name}, starting as a copy of {@code fromId}'s changes (none: the base's list as is). */
    @Transactional
    public CreatedVariant createVariant(String deckId, String name, String fromId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        String n = validVariantName(name);
        VariantRow from = variant(d, fromId);
        int count = jdbc.sql("select count(*) from deck_variant where deck_id = :d").param("d", d.id).query(Integer.class).single();
        if (count > MAX_VARIANTS) throw bad("A deck can have at most " + MAX_VARIANTS + " variants");
        long id = jdbc.sql("""
                        insert into deck_variant (deck_id, name, position, format_ban_list_id)
                        values (:d, :n, (select coalesce(max(position), 0) + 1 from deck_variant where deck_id = :d), :l) returning id""")
                .param("d", d.id).param("n", n).param("l", from.banList, java.sql.Types.BIGINT).query(Long.class).single();
        if (!from.base) {
            jdbc.sql("""
                            insert into deck_entry (variant_id, section, card_id, passcode, copies, position)
                            select :to, section, card_id, passcode, copies, position from deck_entry where variant_id = :from""")
                    .param("to", id).param("from", from.id).update();
        }
        return new CreatedVariant(variantId(id), bump(d.id));
    }

    @Transactional
    public void renameVariant(String deckId, String variantId, String name, CurrentUser user) {
        VariantRow v = variant(require(deckId, user, false), variantId);
        if (v.base) throw bad("The base keeps its name");
        jdbc.sql("update deck_variant set name = :n where id = :v").param("n", validVariantName(name)).param("v", v.id).update();
    }

    /**
     * Builds a variant for its own ban list (YGO-222), its cutoff the list's date; null: back to the deck's format. Not the
     * base, which is the deck's format. The list must be one you can see.
     */
    @Transactional
    public void setVariantFormat(String deckId, String variantId, Long banListId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        VariantRow v = variant(d, variantId);
        if (v.base) throw bad("The base is built for the deck's format");
        if (banListId != null && !listVisible(banListId, user)) throw notFound();
        jdbc.sql("update deck_variant set format_ban_list_id = :l where id = :v")
                .param("l", banListId, java.sql.Types.BIGINT).param("v", v.id).update();
        jdbc.sql("update deck set updated_at = now() where id = :d").param("d", d.id).update();
    }

    /** Deletes a variant (never the base); returns the deck's new version. */
    @Transactional
    public int deleteVariant(String deckId, String variantId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        VariantRow v = variant(d, variantId);
        if (v.base) throw bad("The base can't be deleted");
        jdbc.sql("delete from deck_variant where id = :v").param("v", v.id).update();
        return bump(d.id);
    }

    /** Puts the variants (not the base, which stays first) in the given order. */
    @Transactional
    public void orderVariants(String deckId, List<String> variantIds, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        int position = 1;
        for (String id : variantIds == null ? List.<String>of() : variantIds) {
            VariantRow v = variant(d, id);
            if (!v.base) jdbc.sql("update deck_variant set position = :p where id = :v").param("p", position++).param("v", v.id).update();
        }
    }

    /** "Make its own deck": a new deck holding the variant's whole list, named "Deck - Variant", in the same folder. */
    @Transactional
    public Created copyOut(String deckId, String variantId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        VariantRow v = variant(d, variantId);
        Map<Section, List<Key>> sections = new EnumMap<>(Section.class);
        listOf(d, v).forEach((s, entries) -> sections.put(s, entries.stream()
                .map(e -> new Key(e.card().cardId(), e.passcode(), e.copies())).toList()));
        String name = fileSafe(v.base ? d.name : d.name + " - " + v.name);
        Cover cover = d.coverCard == null ? null : new Cover(d.coverCard, d.coverPasscode);
        boolean taken = jdbc.sql("select exists (select 1 from deck where user_id = :u and name = :n and deleted_at is null)")
                .param("u", user.userId()).param("n", name).query(Boolean.class).single();
        long copy = insert(user, taken ? copyName(name, user.userId()) : name, d.folderId, cover, sections);
        copySettings(d, copy);
        if (v.banList != null) {   // YGO-222: a variant built for its own list makes a deck for that list
            jdbc.sql("update deck set format_ban_list_id = :l, format_tcg_cutoff = null, format_season_id = null where id = :d")
                    .param("l", v.banList).param("d", copy).update();
        }
        return new Created(deckId(copy), List.of());
    }

    /** A copy keeps the deck's format and its combos (YGO-135). */
    private void copySettings(DeckRow from, long to) {
        jdbc.sql("""
                        update deck set format_ban_list_id = :l, format_tcg_cutoff = :c, format_season_id = :s,
                                        combo_odds = (select combo_odds from deck where id = :from),
                                        ace_card_id = (select ace_card_id from deck where id = :from),
                                        ace_passcode = (select ace_passcode from deck where id = :from),
                                        ace_chosen = (select ace_chosen from deck where id = :from)
                        where id = :d""")
                .param("l", from.formatList).param("c", from.formatCutoff).param("s", from.formatSeason, java.sql.Types.BIGINT)
                .param("from", from.id).param("d", to).update();
    }

    private int bump(long deckId) {
        return jdbc.sql("update deck set version = version + 1, updated_at = now() where id = :d returning version")
                .param("d", deckId).query(Integer.class).single();
    }

    static String validVariantName(String name) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) throw bad("Give the variant a name");
        if (n.length() > MAX_VARIANT_NAME) throw bad("A variant name can be at most " + MAX_VARIANT_NAME + " characters");
        return n;
    }

    private String variantId(long id) {
        return ids.encode(PublicIdType.DECK_VARIANT, id);
    }

    // ---- Formats, ban lists and checks (YGO-130) -------------------------------------------------------------------

    private Format format(DeckRow d, CurrentUser user) {
        if (d.formatSeason != null) {
            return seasons.ref(d.formatSeason, user).map(ref -> {
                Season s = ref.season();
                java.util.Optional<Season> newer = seasons.newer(s);
                boolean player = jdbc.sql("select exists (select 1 from season_player where season_id = :s and league_member_id = :m)")
                        .param("s", s.getId()).param("m", ref.me().getId()).query(Boolean.class).single();
                return new Format(null, null, null, false, null, null, null, false, new SeasonFormat(
                        ids.encode(PublicIdType.LEAGUE, s.getLeague().getId()), s.getLeague().getName(),
                        ids.encode(PublicIdType.SEASON, s.getId()), s.getName(), s.getStatus(), player,
                        newer.map(n -> ids.encode(PublicIdType.SEASON, n.getId())).orElse(null), newer.map(Season::getName).orElse(null)));
            }).orElseGet(() -> new Format(null, null, null, false, null, null, null, true, null));
        }
        if (d.formatList == null) {
            return d.formatCutoff == null ? null : new Format(null, null, null, false, null, d.formatCutoff, d.formatCutoff, false, null);
        }
        return listFormat(d.formatList, d.formatCutoff, user);
    }

    /** A ban list's format, with its own cutoff or (null) the list's date; unavailable when you can't see the list any more. */
    private Format listFormat(long banListId, LocalDate tcgCutoff, CurrentUser user) {
        record L(String name, LocalDate date, boolean official, String league) {}
        L l = jdbc.sql("""
                        select l.name, l.effective_date, l.official_key is not null, g.name
                        from ban_list l left join league g on g.id = l.league_id where l.id = :id""")
                .param("id", banListId)
                .query((rs, n) -> new L(rs.getString(1), rs.getObject(2, LocalDate.class), rs.getBoolean(3), rs.getString(4)))
                .single();
        boolean visible = l.official || listVisible(banListId, user);
        LocalDate cutoff = tcgCutoff != null ? tcgCutoff : l.date;
        return visible
                ? new Format(banListId, l.name, l.date, l.official, l.league, tcgCutoff, cutoff, false, null)
                : new Format(null, null, null, false, null, tcgCutoff, tcgCutoff, true, null);
    }

    private record ListInfo(LocalDate date, boolean official) {}

    private ListInfo listInfo(long banListId) {
        return jdbc.sql("select effective_date, official_key is not null from ban_list where id = :id").param("id", banListId)
                .query((rs, n) -> new ListInfo(rs.getObject(1, LocalDate.class), rs.getBoolean(2))).single();
    }

    /** Sets the deck's format; all null clears it. The list must be one you can see. */
    @Transactional
    public void setFormat(String deckId, Long banListId, LocalDate tcgCutoff, CurrentUser user) {
        setFormat(deckId, banListId, tcgCutoff, null, null, user);
    }

    /**
     * Sets the deck's format: a list and cutoff, or a league season ({@code leagueId} and {@code seasonId}: one of your
     * leagues' seasons, YGO-133), not both; all null clears it.
     */
    @Transactional
    public void setFormat(String deckId, Long banListId, LocalDate tcgCutoff, String leagueId, String seasonId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        Long season = seasonOf(leagueId, seasonId, user);
        if (season != null && (banListId != null || tcgCutoff != null)) throw bad("A deck is built for a league or for a ban list, not both");
        if (banListId != null && !listVisible(banListId, user)) throw notFound();
        jdbc.sql("""
                        update deck set format_ban_list_id = :l, format_tcg_cutoff = :c, format_season_id = :s, updated_at = now()
                        where id = :d""")
                .param("l", banListId).param("c", tcgCutoff).param("s", season, java.sql.Types.BIGINT).param("d", d.id).update();
    }

    /** A season of one of your leagues by its public ids (404 if not), or null when neither is given. */
    private Long seasonOf(String leagueId, String seasonId, CurrentUser user) {
        boolean noLeague = leagueId == null || leagueId.isBlank();
        boolean noSeason = seasonId == null || seasonId.isBlank();
        if (noLeague && noSeason) return null;
        if (noLeague || noSeason) throw bad("Choose a league");
        return seasons.require(leagueId, seasonId, user);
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
    public List<DeckCheck.Problem> check(String deckId, String variantId, Long banListId, LocalDate cutoff, boolean useFormat,
                                         CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        VariantRow v = variant(d, variantId);
        Long list = banListId;
        LocalDate date = cutoff;
        if (useFormat && list == null && date == null && v.banList != null) {   // YGO-222: the variant's own list
            Format own = listFormat(v.banList, null, user);
            list = own.banListId();
            date = own.cutoff();
            useFormat = false;
        }
        if (useFormat && list == null && date == null && d.formatSeason != null) {
            java.util.Optional<SeasonRef> ref = seasons.ref(d.formatSeason, user);
            if (ref.isPresent()) {
                return DeckCheck.check(checkRows(listOf(d, v)), DeckCheck.Rules.season(SeasonDecks.checkRules(seasons.rulesOf(ref.get()))));
            }
        }
        if (useFormat && list == null && date == null) {
            Format f = format(d, user);
            if (f != null) { list = f.banListId(); date = f.cutoff(); }
        }
        if (list != null && !listVisible(list, user)) throw notFound();
        return DeckCheck.check(checkRows(listOf(d, v)), DeckCheck.Rules.standard(list == null ? Map.of() : statuses(list), date));
    }

    /** Every official list, oldest first, and whether the deck passes it (its date as the release cutoff). */
    @Transactional(readOnly = true)
    public List<LegalIn> legalIn(String deckId, String variantId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        List<DeckCheck.Row> rows = checkRows(listOf(d, variant(d, variantId)));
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

    private static List<DeckCheck.Row> checkRows(Map<Section, List<Entry>> list) {
        List<DeckCheck.Row> out = new ArrayList<>();
        list.forEach((s, entries) -> entries.forEach(e -> out.add(new DeckCheck.Row(e.card().cardId(), e.card().name(), s,
                e.copies(), isExtraDeck(e.card().cardType()), e.card().tcgDate()))));
        return out;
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
    public String ydk(String deckId, String variantId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        Map<Section, List<Entry>> l = listOf(d, variant(d, variantId));
        return DeckLists.ydk(rows(l.get(Section.MAIN)), rows(l.get(Section.EXTRA)), rows(l.get(Section.SIDE)));
    }

    /** The list as text, one {@code Nx Name} row per card (artworks of the same card counted together). */
    @Transactional(readOnly = true)
    public String text(String deckId, String variantId, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        Map<Section, List<Entry>> l = listOf(d, variant(d, variantId));
        return DeckLists.text(byName(l.get(Section.MAIN)), byName(l.get(Section.EXTRA)), byName(l.get(Section.SIDE)));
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
        return create(name, folderId, null, null, user);
    }

    /** A new empty deck; with a league and season, built for that season (YGO-133: "New deck from my roster"). */
    @Transactional
    public Created create(String name, String folderId, String leagueId, String seasonId, CurrentUser user) {
        Long season = seasonOf(leagueId, seasonId, user);
        long id = insert(user, validName(name), folder(folderId, user), null, Map.of());
        if (season != null) jdbc.sql("update deck set format_season_id = :s where id = :d").param("s", season).param("d", id).update();
        return new Created(deckId(id), List.of());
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
        copySettings(d, copy);
        jdbc.sql("""
                        insert into deck_variant (deck_id, name, position, is_base, format_ban_list_id)
                        select :copy, name, position, false, format_ban_list_id from deck_variant
                        where deck_id = :d and not is_base order by position, id""")
                .param("copy", copy).param("d", d.id).update();
        jdbc.sql("""
                        insert into deck_entry (variant_id, section, card_id, passcode, copies, position)
                        select n.id, e.section, e.card_id, e.passcode, e.copies, e.position
                        from deck_variant o join deck_variant n on n.deck_id = :copy and not n.is_base
                             and n.name = o.name and n.position = o.position
                        join deck_entry e on e.variant_id = o.id
                        where o.deck_id = :d and not o.is_base""")
                .param("copy", copy).param("d", d.id).update();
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
        return saveCards(deckId, version, list, null, user);
    }

    /**
     * Saves the base's list and, when {@code variants} is given, those variants' changes (each replacing what it had),
     * all at one version. Variants left out keep their changes.
     */
    @Transactional
    public Saved saveCards(String deckId, int version, CardList list, List<VariantChanges> variants, CurrentUser user) {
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
        for (VariantChanges vc : variants == null ? List.<VariantChanges>of() : variants) {
            VariantRow v = variant(d, vc.id());
            if (v.base) throw bad("The base's list is the deck's list, not changes");
            Map<Section, List<Key>> changes = changes(vc.changes());
            jdbc.sql("delete from deck_entry where variant_id = :v").param("v", v.id).update();
            insertEntries(v.id, changes);
        }
        return saved;
    }

    /** A variant's changes, checked: real cards and artworks, sections, copies not zero; repeats added up. */
    private Map<Section, List<Key>> changes(List<ChangeEntry> given) {
        List<ChangeEntry> rows = given == null ? List.of() : given;
        if (rows.size() > MAX_ROWS) throw bad("That's too many changes for a variant");
        Map<Long, DeckCard> cards = cards(rows.stream().map(e -> {
            if (e == null || e.cardId() == null) throw bad("A card is missing its id");
            return e.cardId();
        }).toList());
        Map<Section, Map<String, Key>> out = new EnumMap<>(Section.class);
        for (Section s : Section.values()) out.put(s, new LinkedHashMap<>());
        for (ChangeEntry e : rows) {
            Section section;
            try { section = Section.valueOf(String.valueOf(e.section())); } catch (IllegalArgumentException x) { throw bad("No section " + e.section()); }
            DeckCard card = cards.get(e.cardId());
            if (card == null) throw bad("No card with id " + e.cardId());
            long passcode = e.passcode() == null ? card.passcodes().getFirst() : e.passcode();
            if (!card.passcodes().contains(passcode)) throw bad("That artwork isn't one of " + card.name() + "'s");
            int copies = e.copies() == null ? 0 : e.copies();
            if (copies == 0 || Math.abs(copies) > MAX_COPIES) throw bad("A change to " + card.name() + " must be 1 to " + MAX_COPIES + " copies in or out");
            out.get(section).merge(card.cardId() + ":" + passcode, new Key(card.cardId(), passcode, copies),
                    (a, b) -> new Key(a.cardId, a.passcode, a.copies + b.copies));
        }
        Map<Section, List<Key>> result = new EnumMap<>(Section.class);
        out.forEach((s, m) -> result.put(s, m.values().stream().filter(k -> k.copies != 0).toList()));
        return result;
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

    /**
     * Makes one artwork of a monster the deck's ace (YGO-243), or with null gives the deck no ace. Either way the ace
     * stops following the cover. The card needn't be in the deck: a list without it simply has no intro.
     */
    @Transactional
    public void ace(String deckId, Ace ace, CurrentUser user) {
        DeckRow d = require(deckId, user, false);
        if (ace != null) {
            record Card(List<Long> passcodes, boolean monster) {}
            Card card = jdbc.sql("select passcodes, " + IS_MONSTER + " from card c where c.id = :c").param("c", ace.cardId())
                    .query((rs, n) -> new Card(Arrays.asList((Long[]) rs.getArray(1).getArray()), rs.getBoolean(2))).optional()
                    .orElseThrow(() -> bad("No such card"));
            if (!card.passcodes().contains(ace.passcode())) throw bad("That artwork isn't one of the card's");
            if (!card.monster()) throw bad("A deck's ace is a monster");
        }
        jdbc.sql("update deck set ace_card_id = :c, ace_passcode = :p, ace_chosen = true, updated_at = now() where id = :d")
                .param("c", ace == null ? null : ace.cardId(), java.sql.Types.BIGINT)
                .param("p", ace == null ? null : ace.passcode(), java.sql.Types.BIGINT)
                .param("d", d.id).update();
    }

    /** Whether card {@code c} is a monster (not a Spell, Trap, Token or Skill), in SQL. */
    private static final String IS_MONSTER = "(c.card_type like '%Monster%')";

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
        return new Folder(folderId(id), folderId(parent), n, null);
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
        List<String> lines = content.lines().toList();
        if (lines.size() > MAX_IMPORT_LINES) throw bad("That list is too long to be a deck: at most " + MAX_IMPORT_LINES + " lines");
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).length() > MAX_IMPORT_LINE) throw bad("Line " + (i + 1) + " is too long to be a card");
        }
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
        int suggested = 0;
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
                // Is the whole line a card's name? Only a match matters here, so no suggestions.
                CardNameIndex.Resolution whole = names.resolve(new CardRef(l.text(), null), false);
                if (whole instanceof CardNameIndex.Matched) copies = 1;   // the line is a card's whole name
                CardNameIndex.Resolution split = whole instanceof CardNameIndex.Matched ? whole
                        : names.resolve(new CardRef(l.name(), null), suggested < MAX_SUGGESTED);
                if (!(split instanceof CardNameIndex.Matched m)) {
                    CardNameIndex.Unmatched u = (CardNameIndex.Unmatched) split;
                    suggested++;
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

    /** The catalog's cards by id (unknown ids left out). */
    Map<Long, DeckCard> cards(Collection<Long> cardIds) {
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

    /** {@code ace}: the chosen ace, or while none was chosen the chosen cover if that card is a monster (YGO-243). */
    private record DeckRow(long id, long variantId, String name, Long folderId, Long coverCard, Long coverPasscode,
                           int version, Long formatList, LocalDate formatCutoff, Long formatSeason, Instant createdAt,
                           Instant updatedAt, Ace ace, boolean aceChosen) {}

    /** The caller's (not deleted) deck's row id, or 404: for the deck's other parts' services (DeckCombos). */
    long ownedDeck(String deckId, CurrentUser user) {
        return require(deckId, user, false).id;
    }

    /** The caller's deck, or 404; a deleted one only when {@code deletedToo}. */
    private DeckRow require(String deckId, CurrentUser user, boolean deletedToo) {
        long id = ids.decode(PublicIdType.DECK, deckId).orElseThrow(DeckService::notFound);
        return requireRow(id, user.userId(), deletedToo);
    }

    private DeckRow requireRow(long id, long userId, boolean deletedToo) {
        return jdbc.sql("""
                        select d.id, v.id, d.name, d.folder_id, d.cover_card_id, d.cover_passcode, d.version,
                               d.format_ban_list_id, d.format_tcg_cutoff, d.format_season_id, d.created_at, d.updated_at,
                               d.ace_card_id, d.ace_passcode, d.ace_chosen,
                               coalesce((select (c.card_type like '%Monster%') from card c where c.id = d.cover_card_id), false)
                        from deck d join deck_variant v on v.deck_id = d.id and v.is_base
                        where d.id = :d and d.user_id = :u and (:all or d.deleted_at is null)""")
                .param("d", id).param("u", userId).param("all", deletedToo)
                .query((rs, n) -> {
                    Long coverCard = rs.getObject(5, Long.class), coverPasscode = rs.getObject(6, Long.class);
                    Long aceCard = rs.getObject(13, Long.class);
                    boolean aceChosen = rs.getBoolean(15);
                    Ace ace = aceChosen ? (aceCard == null ? null : new Ace(aceCard, rs.getLong(14)))
                            : coverCard != null && rs.getBoolean(16) ? new Ace(coverCard, coverPasscode) : null;
                    return new DeckRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getObject(4, Long.class),
                            coverCard, coverPasscode, rs.getInt(7), rs.getObject(8, Long.class),
                            rs.getObject(9, LocalDate.class), rs.getObject(10, Long.class), instant(rs, 11), instant(rs, 12),
                            ace, aceChosen);
                })
                .optional().orElseThrow(DeckService::notFound);
    }

    private long requireFolder(String folderId, CurrentUser user) {
        Long id = folder(folderId, user);
        if (id == null) throw notFound();
        return id;
    }

    /** The caller's folder's id, null for none (the top level), or 404 for a folder that isn't theirs. */
    /**
     * Sets a top-level folder's ban list (YGO-153; null: none): the format of every deck in it and its subfolders, the
     * list with its date as the card cutoff. Official lists only. 400 for a subfolder.
     */
    @Transactional
    public void setFolderBanList(String folderId, Long banListId, CurrentUser user) {
        Long id = folder(folderId, user);
        if (id == null) throw notFound();
        if (jdbc.sql("select parent_id is not null from deck_folder where id = :f").param("f", id).query(Boolean.class).single()) {
            throw bad("Only a top-level folder has a ban list; its subfolders share it");
        }
        if (banListId != null && !jdbc.sql("select exists (select 1 from ban_list where id = :l and official_key is not null)")
                .param("l", banListId).query(Boolean.class).single()) {
            throw bad("Choose an official ban list");
        }
        jdbc.sql("update deck_folder set ban_list_id = :l where id = :f").param("l", banListId, java.sql.Types.BIGINT).param("f", id).update();
        syncFolderFormats(user.userId());
    }

    /**
     * Gives every deck of the user's under a top-level folder with a ban list that folder's format (the folder decides: a
     * format picked on such a deck goes back to the folder's). Run around every deck request (api/deck/BotLibraryFilter);
     * touches nothing when all agree.
     */
    @Transactional
    public void syncFolderFormats(long userId) {
        jdbc.sql("""
                        with recursive up(id, top) as (
                            select id, id from deck_folder where user_id = :u and parent_id is null
                            union all
                            select f.id, up.top from deck_folder f join up on f.parent_id = up.id
                        )
                        update deck d set format_ban_list_id = t.ban_list_id, format_tcg_cutoff = l.effective_date, format_season_id = null
                        from up join deck_folder t on t.id = up.top join ban_list l on l.id = t.ban_list_id
                        where d.folder_id = up.id and d.user_id = :u
                          and (d.format_ban_list_id is distinct from t.ban_list_id or d.format_tcg_cutoff is distinct from l.effective_date
                               or d.format_season_id is not null)""")
                .param("u", userId).update();
    }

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
