package com.ygoleague.duels;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.DeckService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The site's bot decks (YGO-150, Theo's call): site admins publish frozen copies of their deck-editor decks into folders
 * named by format ("March 2008", "GOAT", "Edison"); anyone can have the bot play one in the duel lobby, chosen or drawn at
 * random from a folder or from them all. A folder's ban list is the lobby's default for its decks.
 * <p>
 * A copy keeps its cards when the editor deck changes; an admin updates it from there on purpose. Who may change them is
 * the controllers' business (admin endpoints live under {@code /api/admin}); reading them here is open to every user,
 * though the lobby never sends a deck's cards.
 */
@Service
public class BotDecks {

    static final int MAX_NAME = 60;
    static final int MAX_FOLDERS = 200;
    static final int MAX_DECKS = 2000;

    /** A folder: its official ban list (the lobby's default; null for none), and how many decks it holds. */
    public record Folder(String id, String name, Long banListId, String banList, int decks) {}

    /**
     * A bot deck as the admin page lists it. {@code sourceVariantId}/{@code sourceDeckId}: the editor deck it was copied
     * from, while that exists (null after it's deleted for good). {@code plan}: its game plan's id (YGO-152), or null.
     */
    public record BotDeck(String id, String name, String folderId, String folder, Long banListId, int main, int extra,
                          Instant publishedAt, String publishedBy, String sourceVariantId, String sourceDeckId, String plan) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final DeckService decks;

    public BotDecks(JdbcClient db, PublicIds ids, DeckService decks) {
        this.db = db;
        this.ids = ids;
        this.decks = decks;
    }

    // ---- reading

    /** Every folder, by name. */
    @Transactional(readOnly = true)
    public List<Folder> folders() {
        return db.sql("""
                        select f.id, f.name, f.ban_list_id, l.name, (select count(*) from bot_deck d where d.folder_id = f.id)
                        from bot_deck_folder f left join ban_list l on l.id = f.ban_list_id
                        order by lower(f.name), f.id""")
                .query((rs, n) -> new Folder(ids.encode(PublicIdType.BOT_DECK_FOLDER, rs.getLong(1)), rs.getString(2),
                        rs.getObject(3, Long.class), rs.getString(4), rs.getInt(5)))
                .list();
    }

    /** Every bot deck, by folder then name. */
    @Transactional(readOnly = true)
    public List<BotDeck> decks() {
        return db.sql("""
                        select d.id, d.name, f.id, f.name, f.ban_list_id,
                               (select count(*) from bot_deck_card c where c.bot_deck_id = d.id and c.section = 'MAIN'),
                               (select count(*) from bot_deck_card c where c.bot_deck_id = d.id and c.section = 'EXTRA'),
                               d.published_at, u.display_name, d.source_variant_id, v.deck_id, d.plan
                        from bot_deck d join bot_deck_folder f on f.id = d.folder_id
                        left join app_user u on u.id = d.published_by
                        left join deck_variant v on v.id = d.source_variant_id
                        order by lower(f.name), f.id, lower(d.name), d.id""")
                .query((rs, n) -> new BotDeck(ids.encode(PublicIdType.BOT_DECK, rs.getLong(1)), rs.getString(2),
                        ids.encode(PublicIdType.BOT_DECK_FOLDER, rs.getLong(3)), rs.getString(4), rs.getObject(5, Long.class),
                        rs.getInt(6), rs.getInt(7), rs.getTimestamp(8).toInstant(), rs.getString(9),
                        rs.getObject(10) == null ? null : ids.encode(PublicIdType.DECK_VARIANT, rs.getLong(10)),
                        rs.getObject(11) == null ? null : ids.encode(PublicIdType.DECK, rs.getLong(11)), rs.getString(12)))
                .list();
    }

    /** A bot deck's cards, one per copy in order (no Side Deck); empty for no such deck. The name is "Deck (Folder)". */
    @Transactional(readOnly = true)
    public Optional<DeckService.DuelList> list(String botDeckId) {
        Optional<Long> id = ids.decode(PublicIdType.BOT_DECK, botDeckId);
        if (id.isEmpty()) return Optional.empty();
        Optional<String> label = db.sql("""
                        select d.name || ' (' || f.name || ')' from bot_deck d join bot_deck_folder f on f.id = d.folder_id
                        where d.id = ?""").param(id.get()).query(String.class).optional();
        if (label.isEmpty()) return Optional.empty();
        List<DeckService.DuelCard> main = new ArrayList<>(), extra = new ArrayList<>();
        db.sql("""
                        select b.section, c.id, c.name, b.passcode, c.passcodes[1] from bot_deck_card b join card c on c.id = b.card_id
                        where b.bot_deck_id = ? order by b.section, b.position""").param(id.get())
                .query((rs, n) -> ("MAIN".equals(rs.getString(1)) ? main : extra)
                        .add(new DeckService.DuelCard(rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getLong(5))))
                .list();
        return Optional.of(new DeckService.DuelList(label.get(), main, extra, List.of()));
    }

    /** A bot deck's game plan (YGO-152), or null for none or no such deck. */
    @Transactional(readOnly = true)
    public String plan(String botDeckId) {
        Optional<Long> id = ids.decode(PublicIdType.BOT_DECK, botDeckId);
        if (id.isEmpty()) return null;
        return db.sql("select plan from bot_deck where id = ?").param(id.get()).query(String.class).optional().orElse(null);
    }

    /** The bot decks of a folder (null: all of them), by public id. 404 for no such folder. */
    @Transactional(readOnly = true)
    public List<String> ids(String folderId) {
        if (folderId == null) {
            return db.sql("select id from bot_deck order by id").query(Long.class).list().stream()
                    .map(id -> ids.encode(PublicIdType.BOT_DECK, id)).toList();
        }
        long folder = folder(folderId);
        return db.sql("select id from bot_deck where folder_id = ? order by id").param(folder).query(Long.class).list().stream()
                .map(id -> ids.encode(PublicIdType.BOT_DECK, id)).toList();
    }

    /** A folder's ban list (the lobby's default); null for none. 404 for no such folder. */
    @Transactional(readOnly = true)
    public Long folderBanList(String folderId) {
        long folder = folder(folderId);
        return db.sql("select ban_list_id from bot_deck_folder where id = ?").param(folder)
                .query((rs, n) -> rs.getObject(1, Long.class)).single();
    }

    // ---- folders (admins)

    @Transactional
    public Folder createFolder(String name, Long banListId) {
        String n = name(name, "folder");
        if (db.sql("select count(*) from bot_deck_folder").query(Integer.class).single() >= MAX_FOLDERS) throw bad("Too many folders");
        requireOfficial(banListId);
        if (nameTaken(n, null)) throw bad("There's already a folder named " + n);
        long id = db.sql("insert into bot_deck_folder (name, ban_list_id) values (:n, :l) returning id")
                .param("n", n).param("l", banListId, java.sql.Types.BIGINT).query(Long.class).single();
        return folders().stream().filter(f -> f.id().equals(ids.encode(PublicIdType.BOT_DECK_FOLDER, id))).findFirst().orElseThrow();
    }

    /** Renames a folder and sets its ban list (null: none). */
    @Transactional
    public void updateFolder(String folderId, String name, Long banListId) {
        long id = folder(folderId);
        String n = name(name, "folder");
        requireOfficial(banListId);
        if (nameTaken(n, id)) throw bad("There's already a folder named " + n);
        db.sql("update bot_deck_folder set name = :n, ban_list_id = :l where id = :id")
                .param("n", n).param("l", banListId, java.sql.Types.BIGINT).param("id", id).update();
    }

    /** Deletes an empty folder; 400 while it holds decks. */
    @Transactional
    public void deleteFolder(String folderId) {
        long id = folder(folderId);
        if (db.sql("select count(*) from bot_deck where folder_id = ?").param(id).query(Integer.class).single() > 0) {
            throw bad("Move or delete the folder's decks first");
        }
        db.sql("delete from bot_deck_folder where id = ?").param(id).update();
    }

    // ---- decks (admins)

    /**
     * Publishes a copy of one of the user's editor decks (a variant's public id; the base has one) into a folder. A blank
     * name takes the deck's ("Deck › Variant" for a variant). 404 for a deck that isn't theirs or a missing folder; 400
     * for a deck without Main Deck cards.
     */
    @Transactional
    public BotDeck publish(long userId, String variantId, String folderId, String name) {
        long folder = folder(folderId);
        DeckService.DuelList list = decks.duelList(userId, variantId).orElseThrow(BotDecks::noSource);
        if (list.main().isEmpty()) throw bad("The deck has no Main Deck cards");
        if (db.sql("select count(*) from bot_deck").query(Integer.class).single() >= MAX_DECKS) throw bad("Too many bot decks");
        String n = name == null || name.isBlank() ? clip(list.name()) : name(name, "deck");
        long variant = ids.decode(PublicIdType.DECK_VARIANT, variantId).orElseThrow();
        long id = db.sql("""
                        insert into bot_deck (folder_id, name, source_variant_id, published_by) values (?, ?, ?, ?) returning id""")
                .params(folder, n, variant, userId).query(Long.class).single();
        writeCards(id, list);
        return find(id);
    }

    /** Renames a bot deck and moves it to a folder. */
    @Transactional
    public void update(String botDeckId, String name, String folderId) {
        long id = deck(botDeckId);
        db.sql("update bot_deck set name = ?, folder_id = ? where id = ?").params(name(name, "deck"), folder(folderId), id).update();
    }

    /**
     * Copies the editor deck the bot deck came from again (its cards now). 400 once that deck is deleted for good; 404 when
     * it's someone else's (another admin updates it).
     */
    @Transactional
    public BotDeck refresh(long userId, String botDeckId) {
        long id = deck(botDeckId);
        Long variant = db.sql("select source_variant_id from bot_deck where id = ?").param(id)
                .query((rs, n) -> rs.getObject(1, Long.class)).single();
        if (variant == null) throw bad("The deck it was published from is gone");
        DeckService.DuelList list = decks.duelList(userId, ids.encode(PublicIdType.DECK_VARIANT, variant)).orElseThrow(BotDecks::noSource);
        if (list.main().isEmpty()) throw bad("The deck has no Main Deck cards");
        db.sql("delete from bot_deck_card where bot_deck_id = ?").param(id).update();
        writeCards(id, list);
        db.sql("update bot_deck set published_at = now(), published_by = ? where id = ?").params(userId, id).update();
        return find(id);
    }

    /**
     * Sets a bot deck's game plan (YGO-152): a plan's id as the duel service names it, or null/blank for none. Not
     * checked against the duel service's list: an id it doesn't know plays without a plan.
     */
    @Transactional
    public void setPlan(String botDeckId, String plan) {
        long id = deck(botDeckId);
        String p = plan == null || plan.isBlank() ? null : plan.strip();
        if (p != null && (p.length() > MAX_NAME || !p.matches("[a-z0-9-]+"))) throw bad("No such game plan");
        db.sql("update bot_deck set plan = :p where id = :id").param("p", p, java.sql.Types.VARCHAR).param("id", id).update();
    }

    @Transactional
    public void delete(String botDeckId) {
        db.sql("delete from bot_deck where id = ?").param(deck(botDeckId)).update();
    }

    // ----

    private void writeCards(long id, DeckService.DuelList list) {
        int pos = 0;
        for (DeckService.DuelCard c : list.main()) insertCard(id, "MAIN", pos++, c);
        pos = 0;
        for (DeckService.DuelCard c : list.extra()) insertCard(id, "EXTRA", pos++, c);
    }

    private void insertCard(long id, String section, int position, DeckService.DuelCard c) {
        db.sql("insert into bot_deck_card (bot_deck_id, section, position, card_id, passcode) values (?, ?, ?, ?, ?)")
                .params(id, section, position, c.cardId(), c.passcode()).update();
    }

    private BotDeck find(long id) {
        String publicId = ids.encode(PublicIdType.BOT_DECK, id);
        return decks().stream().filter(d -> d.id().equals(publicId)).findFirst().orElseThrow();
    }

    private long folder(String folderId) {
        Optional<Long> id = folderId == null ? Optional.empty() : ids.decode(PublicIdType.BOT_DECK_FOLDER, folderId);
        if (id.isPresent() && db.sql("select count(*) from bot_deck_folder where id = ?").param(id.get()).query(Integer.class).single() > 0) {
            return id.get();
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such folder");
    }

    private long deck(String botDeckId) {
        Optional<Long> id = botDeckId == null ? Optional.empty() : ids.decode(PublicIdType.BOT_DECK, botDeckId);
        if (id.isPresent() && db.sql("select count(*) from bot_deck where id = ?").param(id.get()).query(Integer.class).single() > 0) {
            return id.get();
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such bot deck");
    }

    private boolean nameTaken(String name, Long except) {
        return db.sql("select count(*) from bot_deck_folder where lower(name) = lower(?) and id <> ?")
                .params(name, except == null ? -1L : except).query(Integer.class).single() > 0;
    }

    /** The lobby only takes official lists, so a folder's must be one. */
    private void requireOfficial(Long banListId) {
        if (banListId == null) return;
        if (db.sql("select count(*) from ban_list where id = ? and official_key is not null").param(banListId).query(Integer.class).single() == 0) {
            throw bad("Choose an official ban list");
        }
    }

    private static String name(String name, String what) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) throw bad("Give the " + what + " a name");
        if (n.length() > MAX_NAME) throw bad("Names are at most " + MAX_NAME + " characters");
        return n;
    }

    private static String clip(String name) {
        return name.length() <= MAX_NAME ? name : name.substring(0, MAX_NAME);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException noSource() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck of yours");
    }
}
