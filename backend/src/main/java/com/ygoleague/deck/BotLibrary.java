package com.ygoleague.deck;

import com.ygoleague.auth.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The shared [Bot Decks] library (YGO-153): editor decks every site admin can edit, the source of truth for bot decks.
 * They belong to a system user (V68); admins act as it in the deck editor (api/deck/BotLibraryFilter).
 */
@Component
public class BotLibrary {

    public static final String NAME = "[Bot Decks]";

    private final JdbcClient db;
    private final TransactionTemplate own;

    public BotLibrary(JdbcClient db, PlatformTransactionManager tx) {
        this.db = db;
        this.own = new TransactionTemplate(tx);
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW); // callers' may be read-only
    }

    /** The library's owner, made on first use (and again after tests empty the users, so not cached). */
    public long userId() {
        return db.sql("select id from app_user where system_key = 'bot-decks'").query(Long.class).optional().orElseGet(() -> {
            own.executeWithoutResult(t -> db.sql(
                    "insert into app_user (display_name, system_key) values (:n, 'bot-decks') on conflict (system_key) do nothing")
                    .param("n", NAME).update());
            return db.sql("select id from app_user where system_key = 'bot-decks'").query(Long.class).single();
        });
    }

    /** The library's owner as a signed-in user, for the deck editor's calls. */
    public CurrentUser asUser() {
        return new CurrentUser(userId(), NAME, null, "system", "bot-decks", true);
    }

    /**
     * The library's decks the lobby offers everyone (bot_shown); the others (new ones, unfiled ones, those an admin
     * hid) only site admins see, here as in the lobby (YGO-227).
     */
    public java.util.Set<Long> shownDecks() {
        return new java.util.HashSet<>(db.sql("select id from deck where user_id = ? and bot_shown and deleted_at is null")
                .params(userId()).query(Long.class).list());
    }

    /** Whether the deck (by internal id) is in the library, deleted or not; empty for no such deck. */
    public java.util.Optional<Boolean> owns(long deckId) {
        return db.sql("select user_id = ? from deck where id = ?").params(userId(), deckId).query(Boolean.class).optional();
    }
}
