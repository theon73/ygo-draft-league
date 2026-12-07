package com.ygoleague.duels;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * The league app's side of duels (YGO-111): it starts them on the duel service, remembers which user plays which
 * player ({@code player_duel}), hands a player a token for their socket, and reads results back. Only the duel
 * service decides results, and only this app can ask it (shared secret), so a browser can't forge one.
 * <p>
 * A user only ever sees their own duels: anyone else's answer 404, like leagues they aren't in.
 */
@Service
public class Duels {

    /** Purposes: what a duel is for. Modes (practice, runs) add theirs. */
    public static final String TEST = "TEST";

    /** Where the browser connects (same origin: the site's Worker forwards it, Vite does locally) and with what. */
    public record Connection(String socketPath, String token, Instant expiresAt) {}

    public record View(UUID id, int player, String purpose, String status, DuelResult result, Instant createdAt) {}

    private final DuelServiceClient service;
    private final JdbcClient db;
    private final JsonMapper json;

    public Duels(DuelServiceClient service, JdbcClient db, JsonMapper json) {
        this.service = service;
        this.db = db;
        this.json = json;
    }

    /**
     * A site admin's check that duels work end to end: any spec, the admin at player 0 (who must be a human).
     *
     * @throws ResponseStatusException 400 if the spec has no human at player 0 or can't be played
     */
    public UUID startTest(long userId, DuelSpec spec) {
        if (spec.players().getFirst().controller() != DuelSpec.Controller.HUMAN)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Player 0 is you, so must be HUMAN");
        UUID id = service.start(spec);
        db.sql("insert into player_duel (duel_id, player, user_id, purpose) values (?, 0, ?, ?)")
                .params(id, userId, TEST).update();
        return id;
    }

    /** A fresh token for the user's socket to one of their duels. */
    public Connection connect(UUID duel, long userId) {
        int player = seat(duel, userId).player();
        DuelServiceClient.Token t = service.token(duel, player);
        return new Connection("/duel-socket", t.token(), t.expiresAt());
    }

    /** The user's duel, with its status and result as the duel service reports them (and remembered here). */
    public View view(UUID duel, long userId) {
        View v = seat(duel, userId);
        if (!"ACTIVE".equals(v.status())) return v;
        DuelServiceClient.Summary s = service.get(duel);
        if (s.status().equals(v.status())) return v;
        db.sql("update player_duel set status = ?, result = ?::jsonb where duel_id = ?")
                .params(s.status(), s.result() == null ? null : json.writeValueAsString(s.result()), duel).update();
        return new View(v.id(), v.player(), v.purpose(), s.status(), s.result(), v.createdAt());
    }

    private View seat(UUID duel, long userId) {
        return db.sql("""
                        select duel_id, player, purpose, status, result::text, created_at from player_duel
                        where duel_id = ? and user_id = ?""").params(duel, userId)
                .query((rs, n) -> new View(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getString(5) == null ? null : json.readValue(rs.getString(5), DuelResult.class),
                        rs.getTimestamp(6).toInstant()))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such duel"));
    }
}
