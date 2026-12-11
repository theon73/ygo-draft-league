package com.ygoleague.duels;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.BotLibrary;
import com.ygoleague.deck.DeckService;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The site's bot decks (YGO-150), since YGO-153 simply the shared [Bot Decks] library: every library deck inside a
 * top-level library folder is a bot deck, played as it is now (its base list). That folder is its format, with the duel
 * lobby's default ban list. Site admins edit the decks in the deck editor (deck.BotLibrary); here only what the bot
 * needs: each deck's game plan (YGO-152) and whether the lobby offers it (new decks start hidden).
 *
 * <p>Ids: the lobby's bot deck and folder ids are the library deck's and folder's own, encoded as BOT_DECK and
 * BOT_DECK_FOLDER. The admin calls take the deck editor's ids (DECK, DECK_FOLDER).
 */
@Service
public class BotDecks {

    /** A format folder: its official ban list (the lobby's default; null for none), and how many decks it offers. */
    public record Folder(String id, String name, Long banListId, String banList, int decks) {}

    /** A bot deck. {@code plan}: its game plan's id, or null. {@code hidden}: out of random draws and non-admins' lobbies. */
    public record BotDeck(String id, String name, String folderId, String folder, Long banListId, int main, int extra,
                          String plan, boolean hidden) {}

    /** A library deck's bot settings, for its page in the deck editor. {@code folder} null: not in a format folder yet. */
    public record Settings(String folder, String banList, String plan, boolean hidden, String botDeckId) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final DeckService decks;
    private final BotLibrary library;

    public BotDecks(JdbcClient db, PublicIds ids, DeckService decks, BotLibrary library) {
        this.db = db;
        this.ids = ids;
        this.decks = decks;
        this.library = library;
    }

    // Every library folder with its top-level ancestor (the format).
    private static final String TOPS = """
            with recursive up(id, top) as (
                select id, id from deck_folder where user_id = :lib and parent_id is null
                union all
                select f.id, up.top from deck_folder f join up on f.parent_id = up.id
            )
            """;

    private record Row(long deck, String name, long folder, String folderName, Long banListId, String plan, boolean shown, long variant) {}

    private List<Row> rows(Long deckId) {
        return db.sql(TOPS + """
                        select d.id, d.name, t.id, t.name, t.ban_list_id, d.bot_plan, d.bot_shown, v.id
                        from deck d join up on up.id = d.folder_id join deck_folder t on t.id = up.top
                        join deck_variant v on v.deck_id = d.id and v.is_base
                        where d.user_id = :lib and d.deleted_at is null and (cast(:d as bigint) is null or d.id = :d)
                        order by lower(t.name), t.id, lower(d.name), d.id""")
                .param("lib", library.userId()).param("d", deckId, java.sql.Types.BIGINT)
                .query((rs, n) -> new Row(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getObject(5, Long.class),
                        rs.getString(6), rs.getBoolean(7), rs.getLong(8)))
                .list();
    }

    private Optional<DeckService.DuelList> cards(Row r) {
        return decks.duelList(library.userId(), ids.encode(PublicIdType.DECK_VARIANT, r.variant()));
    }

    // ---- reading (the lobby)

    /** Every format folder, by name. */
    @Transactional(readOnly = true)
    public List<Folder> folders() {
        return db.sql(TOPS + """
                        select f.id, f.name, f.ban_list_id, l.name,
                               (select count(*) from deck d join up on up.id = d.folder_id
                                where up.top = f.id and d.deleted_at is null and d.bot_shown)
                        from deck_folder f left join ban_list l on l.id = f.ban_list_id
                        where f.user_id = :lib and f.parent_id is null
                        order by lower(f.name), f.id""")
                .param("lib", library.userId())
                .query((rs, n) -> new Folder(ids.encode(PublicIdType.BOT_DECK_FOLDER, rs.getLong(1)), rs.getString(2),
                        rs.getObject(3, Long.class), rs.getString(4), rs.getInt(5)))
                .list();
    }

    /** Every bot deck, by folder then name. */
    @Transactional(readOnly = true)
    public List<BotDeck> decks() {
        return rows(null).stream().map(r -> {
            Optional<DeckService.DuelList> l = cards(r);
            return new BotDeck(ids.encode(PublicIdType.BOT_DECK, r.deck()), r.name(), ids.encode(PublicIdType.BOT_DECK_FOLDER, r.folder()),
                    r.folderName(), r.banListId(), l.map(x -> x.main().size()).orElse(0), l.map(x -> x.extra().size()).orElse(0),
                    r.plan(), !r.shown());
        }).toList();
    }

    /** A bot deck's cards, one per copy in order (no Side Deck); empty for no such deck. The name is "Deck (Folder)". */
    @Transactional(readOnly = true)
    public Optional<DeckService.DuelList> list(String botDeckId) {
        return row(botDeckId).flatMap(r -> cards(r)
                .map(l -> new DeckService.DuelList(r.name() + " (" + r.folderName() + ")", l.main(), l.extra(), List.of())));
    }

    /** A bot deck's game plan (YGO-152), or null for none or no such deck. */
    @Transactional(readOnly = true)
    public String plan(String botDeckId) {
        return row(botDeckId).map(Row::plan).orElse(null);
    }

    /** The bot decks of a folder (null: all of them) a random draw may pick (shown), by public id. 404 for no such folder. */
    @Transactional(readOnly = true)
    public List<String> ids(String folderId) {
        Long folder = folderId == null ? null : folder(folderId);
        return rows(null).stream().filter(r -> r.shown() && (folder == null || r.folder() == folder))
                .map(r -> ids.encode(PublicIdType.BOT_DECK, r.deck())).toList();
    }

    /** A folder's ban list (the lobby's default); null for none. 404 for no such folder. */
    @Transactional(readOnly = true)
    public Long folderBanList(String folderId) {
        long folder = folder(folderId);
        return db.sql("select ban_list_id from deck_folder where id = ?").param(folder).query((rs, n) -> rs.getObject(1, Long.class)).single();
    }

    // ---- admins (deck editor ids)

    /** A library deck's bot settings; 404 for a deck that isn't in the library. */
    @Transactional(readOnly = true)
    public Settings settings(String deckId) {
        long id = libraryDeck(deckId);
        Optional<Row> r = rows(id).stream().findFirst();
        String banList = r.map(Row::banListId).map(l -> db.sql("select name from ban_list where id = ?").param(l).query(String.class).single())
                .orElse(null);
        return db.sql("select bot_plan, bot_shown from deck where id = ?").param(id)
                .query((rs, n) -> new Settings(r.map(Row::folderName).orElse(null), banList, rs.getString(1), !rs.getBoolean(2),
                        r.map(x -> ids.encode(PublicIdType.BOT_DECK, x.deck())).orElse(null)))
                .single();
    }

    /**
     * Sets a library deck's game plan: a plan's id as the duel service names it, or null/blank for none. Not checked
     * against the duel service's list: an id it doesn't know plays without a plan.
     */
    @Transactional
    public void setPlan(String deckId, String plan) {
        long id = libraryDeck(deckId);
        String p = plan == null || plan.isBlank() ? null : plan.strip();
        if (p != null && (p.length() > 60 || !p.matches("[a-z0-9-]+"))) throw bad("No such game plan");
        db.sql("update deck set bot_plan = :p where id = :id").param("p", p, java.sql.Types.VARCHAR).param("id", id).update();
    }

    /** Hides a library deck from random draws and non-admins' lobbies, or shows it. */
    @Transactional
    public void setHidden(String deckId, boolean hidden) {
        db.sql("update deck set bot_shown = ? where id = ?").params(!hidden, libraryDeck(deckId)).update();
    }

    // ----

    private Optional<Row> row(String botDeckId) {
        return ids.decode(PublicIdType.BOT_DECK, botDeckId).flatMap(id -> rows(id).stream().findFirst());
    }

    private long libraryDeck(String deckId) {
        return ids.decode(PublicIdType.DECK, deckId).filter(id -> library.owns(id).orElse(false))
                .orElseThrow(() -> notFound("No such deck in [Bot Decks]"));
    }

    private long folder(String folderId) {
        return ids.decode(PublicIdType.BOT_DECK_FOLDER, folderId).filter(f -> db.sql(
                        "select count(*) from deck_folder where id = ? and user_id = ? and parent_id is null")
                .params(f, library.userId()).query(Integer.class).single() > 0).orElseThrow(() -> notFound("No such folder"));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
