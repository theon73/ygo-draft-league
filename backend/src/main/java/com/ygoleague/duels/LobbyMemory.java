package com.ygoleague.duels;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

/**
 * The duel lobbies' last settings (YGO-270; Theo: "my next bot game should have those selected again"). A bot duel's
 * settings are kept as it starts, a match's as its lobby opens, so a lobby opens on the last ones a player actually
 * played with (on any device), not on whatever they last clicked. Read back through the request records, so a field
 * added later reads as its default in settings kept before it.
 */
@Service
public class LobbyMemory {

    private static final Logger log = LoggerFactory.getLogger(LobbyMemory.class);

    /** A player's last settings in each lobby: null for one they haven't started anything from yet. */
    public record Remembered(Practice.Settings bot, Matches.CreateRequest player) {}

    private final JdbcClient db;
    private final JsonMapper json;

    public LobbyMemory(JdbcClient db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    /** Keeps a bot duel's settings, as it started. */
    public void bot(long userId, Practice.Settings settings) {
        keep(userId, "BOT", settings);
    }

    /** Keeps a match's deck and rules, as its lobby opened. */
    public void player(long userId, Matches.CreateRequest request) {
        keep(userId, "PLAYER", request);
    }

    public Remembered recall(long userId) {
        return new Remembered(read(userId, "BOT", Practice.Settings.class).orElse(null),
                read(userId, "PLAYER", Matches.CreateRequest.class).orElse(null));
    }

    private void keep(long userId, String lobby, Object settings) {
        db.sql("""
                        insert into lobby_settings (user_id, lobby, settings) values (?, ?, ?::jsonb)
                        on conflict (user_id, lobby) do update set settings = excluded.settings, updated_at = now()""")
                .params(userId, lobby, json.writeValueAsString(settings))
                .update();
    }

    private <T> Optional<T> read(long userId, String lobby, Class<T> type) {
        return db.sql("select settings::text from lobby_settings where user_id = ? and lobby = ?")
                .params(userId, lobby).query(String.class).optional()
                .flatMap(text -> {
                    try {
                        return Optional.of(json.readValue(text, type));
                    } catch (RuntimeException e) {
                        // Kept settings that no longer read are only a convenience lost: the lobby opens on its defaults.
                        log.warn("Lobby settings for user {} ({}) don't read: {}", userId, lobby, e.getMessage());
                        return Optional.empty();
                    }
                });
    }
}
