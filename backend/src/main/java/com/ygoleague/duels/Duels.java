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
 * A user only ever plays and replays their own duels: anyone else's answer 404, like leagues they aren't in. Others may
 * only watch: a match's games (YGO-193) and practice duels against the bot (YGO-194), never hand tests or test duels.
 */
@Service
public class Duels {

    /** Purposes: what a duel is for. Modes (runs) add theirs. */
    public static final String TEST = "TEST", PRACTICE = "PRACTICE";
    /** A hand test (YGO-137): your deck against an opponent that does nothing. One at a time; settings in {@code hand_test}. */
    public static final String HAND_TEST = "HAND_TEST";
    /** A game of a match against a person (YGO-148): both players have a row, {@code match_id} names the match. */
    public static final String PERSON = "PERSON";

    /** Where the browser connects (same origin: the site's Worker forwards it, Vite does locally) and with what. */
    public record Connection(String socketPath, String token, Instant expiresAt) {}

    /**
     * {@code match}: the lobby code of the match against a person this duel is a game of (YGO-148), else null.
     * {@code opponentAvatar}: against a person, their profile avatar's artwork (a passcode), shown on the duel screen
     * (YGO-259); null against the bot or when they have none.
     * {@code team} / {@code opponentTeam}: in a game of a league match, each player's roster name in that league
     * (YGO-260), shown under their names; null elsewhere, or for a player who hasn't named their roster. Player Duels
     * never show a deck's name, so a deck's theme can stay a surprise.
     * {@code hardBot}: against the hard bot (YGO-263); false for duels from before YGO-269, which didn't keep it.
     */
    public record View(UUID id, int player, String purpose, String opponent, String status, DuelResult result,
                       Instant createdAt, String match, Long opponentAvatar, String team, String opponentTeam, boolean hardBot) {}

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
        return start(userId, spec, TEST, null, null);
    }

    /**
     * How many unfinished duels a user may have (YGO-124, duels open to everyone): each live duel holds a running engine
     * in the duel service's memory. Site admins' test duels don't count and aren't capped.
     */
    public static final int MAX_UNFINISHED = 3;

    /**
     * Starts {@code spec} on the duel service with the user at player 0, and remembers it as theirs, played with their
     * deck {@code deck} (a lobby deck id; null for none of theirs).
     *
     * @throws ResponseStatusException 409 when the user already has {@link #MAX_UNFINISHED} unfinished duels (not for
     *                                 test duels)
     */
    UUID start(long userId, DuelSpec spec, String purpose, String opponent, String deck) {
        // YGO-293: one start at a time per user, so a burst of them can't all pass the count below before any is
        // recorded. The league app runs as one instance, so a lock here is enough.
        java.util.concurrent.locks.ReentrantLock lock = STARTING[(int) Math.floorMod(userId, (long) STARTING.length)];
        lock.lock();
        try {
            if (!TEST.equals(purpose)) {
                long unfinished = list(userId).stream()
                        .filter(v -> "ACTIVE".equals(v.status()) && !TEST.equals(v.purpose())).count();
                if (unfinished >= MAX_UNFINISHED)
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "You have " + unfinished
                            + " unfinished duels. Finish or delete one to start another: in Duels, or in Player Duel for a game against a person.");
            }
            UUID id = service.start(spec);
            // YGO-269: against the hard bot, so lists and replays can say so.
            boolean hard = spec.players().stream().anyMatch(p -> p.controller() == DuelSpec.Controller.BOT && Practice.HARD_BOT.equals(p.bot()));
            db.sql("insert into player_duel (duel_id, player, user_id, purpose, opponent, deck, hard_bot) values (?, 0, ?, ?, ?, ?, ?)")
                    .params(id, userId, purpose, opponent, deck, hard).update();
            return id;
        } finally {
            lock.unlock();
        }
    }

    private static final java.util.concurrent.locks.ReentrantLock[] STARTING = java.util.stream.IntStream.range(0, 64)
            .mapToObj(i -> new java.util.concurrent.locks.ReentrantLock()).toArray(java.util.concurrent.locks.ReentrantLock[]::new);

    /**
     * A game of a match against a person (YGO-148): the spec's player 0 is {@code hostId}, player 1 {@code guestId}; each
     * gets a row naming the other as their opponent, and their own deck. Not capped like practice duels: a match's games
     * must start.
     */
    UUID startMatchGame(DuelSpec spec, long matchId, long hostId, String hostName, String hostDeck,
                        long guestId, String guestName, String guestDeck) {
        UUID id = service.start(spec);
        db.sql("""
                        insert into player_duel (duel_id, player, user_id, purpose, opponent, match_id, deck)
                        values (?, 0, ?, ?, ?, ?, ?), (?, 1, ?, ?, ?, ?, ?)""")
                .params(id, hostId, PERSON, guestName, matchId, hostDeck, id, guestId, PERSON, hostName, matchId, guestDeck).update();
        return id;
    }

    /** A duel's status and result as the duel service reports them now (remembered here), whoever asks; null if unknown. */
    View refresh(UUID duel) {
        View v = db.sql(SELECT + " where duel_id = ? order by player limit 1").param(duel).query(this::row).optional().orElse(null);
        if (v == null || !"ACTIVE".equals(v.status())) return v;
        DuelServiceClient.Summary s = service.get(duel);
        if (s == null || s.status().equals(v.status())) return v;
        db.sql("update player_duel set status = ?, result = ?::jsonb where duel_id = ?")
                .params(s.status(), s.result() == null ? null : json.writeValueAsString(s.result()), duel).update();
        return new View(v.id(), v.player(), v.purpose(), v.opponent(), s.status(), s.result(), v.createdAt(), v.match(), v.opponentAvatar(), v.team(), v.opponentTeam(), v.hardBot());
    }

    /**
     * The user's duels, newest first. Duels last seen in progress are checked with the duel
     * service (a duel can end while no one asks the league app: a concession, the last attack); if it can't be reached,
     * their last known status stands.
     */
    public java.util.List<View> list(long userId) {
        // YGO-124: archiving is gone (replays come instead); duels archived before it show again. archived_at stays unused.
        java.util.List<View> rows = db.sql(SELECT + " where user_id = ? order by created_at desc limit 100")
                .params(userId).query(this::row).list();
        if (!service.configured()) return rows;
        return rows.stream().map(v -> {
            if (!"ACTIVE".equals(v.status())) return v;
            try {
                return view(v.id(), userId);
            } catch (ResponseStatusException e) {
                return v;
            }
        }).toList();
    }

    /**
     * The decks the user last duelled with (YGO-159), most recent first, each once: practice duels against the bot and
     * games against a person (not hand tests). Lobby deck ids; a deck since deleted may still be among them.
     */
    public java.util.List<String> recentDecks(long userId) {
        return db.sql("""
                        select deck from player_duel where user_id = ? and deck is not null and purpose in (?, ?)
                        group by deck order by max(created_at) desc limit 50""")
                .params(userId, PRACTICE, PERSON).query(String.class).list();
    }

    /**
     * Deletes the user's duel (YGO-113), finished or not. When no other player still has it, the duel service erases
     * it too, its saved answers included; until then it stays for them.
     */
    @org.springframework.transaction.annotation.Transactional
    public void delete(UUID duel, long userId) {
        seat(duel, userId);   // 404 unless it's theirs
        // YGO-292: a game against a person belongs to its match: deleting a seat dropped it from the match's games and
        // its wins, and both seats of an unfinished game voided it unnoticed. A casual match's unfinished game is
        // deleted through the match (Matches.deleteGame); a league or Gauntlet match's is conceded.
        if (db.sql("select match_id is not null from player_duel where duel_id = ? and user_id = ?").params(duel, userId)
                .query(Boolean.class).single())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A game against a person stays with its match");
        boolean others = db.sql("select count(*) from player_duel where duel_id = ? and user_id <> ?")
                .params(duel, userId).query(Integer.class).single() > 0;
        if (!others) service.delete(duel);   // first: if the duel service can't be reached, nothing is deleted
        db.sql("delete from player_duel where duel_id = ? and user_id = ?").params(duel, userId).update();
    }

    /** Keeps a hand test's settings with its duel (JSON), for "New hand". */
    void rememberHandTest(UUID duel, long userId, String settings) {
        db.sql("update player_duel set hand_test = cast(? as jsonb) where duel_id = ? and user_id = ?")
                .params(settings, duel, userId).update();
    }

    /** A hand test's settings (JSON), or 404 unless the duel is the user's hand test. */
    String handTest(UUID duel, long userId) {
        return db.sql("select hand_test::text from player_duel where duel_id = ? and user_id = ? and purpose = ? and hand_test is not null")
                .params(duel, userId, HAND_TEST).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such hand test"));
    }

    /** The user's hand tests, finished or not: a new one replaces them, since they're throwaway. */
    java.util.List<UUID> handTests(long userId) {
        return db.sql("select duel_id from player_duel where user_id = ? and purpose = ?").params(userId, HAND_TEST)
                .query(UUID.class).list();
    }

    /** A fresh token for the user's socket to one of their duels. */
    public Connection connect(UUID duel, long userId) {
        int player = seat(duel, userId).player();
        DuelServiceClient.Token t = service.token(duel, player);
        return new Connection("/duel-socket", t.token(), t.expiresAt());
    }

    /** The match a duel is a game of (YGO-193). */
    public record MatchOf(String code) {}

    /**
     * The match a duel is a game of, for anyone signed in (YGO-193): a game's link opened by someone who isn't one of its
     * players leads to the match, which anyone with the link may watch. 404 for a duel that isn't a match's game
     * (practice duels stay private).
     */
    public MatchOf matchOf(UUID duel) {
        return db.sql("""
                        select m.code from player_duel d join duel_match m on m.id = d.match_id where d.duel_id = ? limit 1""")
                .param(duel).query(String.class).optional().map(MatchOf::new)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such duel"));
    }

    /**
     * What someone opening a duel that isn't theirs may watch (YGO-194), for anyone signed in: a game of a match leads to
     * the match ({@code match}, YGO-193); a practice duel against the bot is watched on its own link, with its player's
     * name and the bot's deck ({@code player}, {@code opponent}). 404 for any other duel: hand tests and site admins' test
     * duels stay private.
     */
    public record Watchable(String match, String player, String opponent, Long playerAvatar) {}

    public Watchable watchable(UUID duel) {
        var match = db.sql("""
                        select m.code from player_duel d join duel_match m on m.id = d.match_id where d.duel_id = ? limit 1""")
                .param(duel).query(String.class).optional();
        if (match.isPresent()) return new Watchable(match.get(), null, null, null);
        return practiceDuel(duel).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such duel"));
    }

    /** A spectator's connection to a practice duel against the bot (YGO-194): anyone signed in with its link. */
    public Connection watchPractice(UUID duel) {
        if (practiceDuel(duel).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such duel");
        return watch(duel);
    }

    private java.util.Optional<Watchable> practiceDuel(UUID duel) {
        return db.sql("""
                        select u.display_name, d.opponent, u.avatar_passcode from player_duel d join app_user u on u.id = d.user_id
                        where d.duel_id = ? and d.purpose = ? limit 1""")
                .params(duel, PRACTICE).query((rs, n) -> new Watchable(null, rs.getString(1), rs.getString(2), (Long) rs.getObject(3))).optional();
    }

    /** A spectator's token for a duel's socket (YGO-193); the caller checks they may watch it. */
    Connection watch(UUID duel) {
        DuelServiceClient.Token t = service.spectatorToken(duel);
        return new Connection("/duel-socket", t.token(), t.expiresAt());
    }

    /**
     * One turn of a finished duel of the user's, as they saw it (YGO-125): the duel service's replay JSON.
     *
     * @throws ResponseStatusException 404 unless it's theirs, 409 while it's being played
     */
    public String replay(UUID duel, long userId, int turn) {
        View v = view(duel, userId);   // refreshes the status from the duel service
        if ("VOID".equals(v.status()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This duel didn't finish: it was stopped to be played again, or the duel engine changed since");
        if (!"FINISHED".equals(v.status()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This duel can't be replayed until it's over");
        String sealed = sealedUntil(duel);
        String replay = service.replay(duel, v.player(), turn, sealed != null);
        if (sealed == null) return replay;
        tools.jackson.databind.node.ObjectNode out = (tools.jackson.databind.node.ObjectNode) json.readTree(replay);
        out.put("sealed", sealed);
        return json.writeValueAsString(out);
    }

    /**
     * Why a finished game's replay shows only what its player saw live, and only their own deck (YGO-291, Theo), or null
     * when it shows everything: {@code "match"} while the game's match (a best-of-3, a league match) is still being
     * played, {@code "gauntlet"} while the game's Gauntlet keeps its picks private. Game 1's replay used to hand over the
     * opponent's whole deck before game 2, and a Gauntlet duel conceded on turn 1 a rival's private picks.
     */
    String sealedUntil(UUID duel) {
        return db.sql("""
                        select case
                          when exists (select 1 from player_duel d join duel_match m on m.id = d.match_id
                                       where d.duel_id = :d and m.status not in ('FINISHED', 'CANCELLED')) then 'match'
                          when exists (select 1 from gauntlet g where g.status <> 'ENDED'
                                         and coalesce((g.settings ->> 'picksPublic')::boolean, false) = false
                                         and (g.id in (select m.gauntlet_id from player_duel d join duel_match m on m.id = d.match_id
                                                       where d.duel_id = :d)
                                              or g.id in (select b.gauntlet_id from gauntlet_bot_duel b where b.duel_id = :d))) then 'gauntlet'
                        end""")
                .param("d", duel).query(String.class).optional().orElse(null);
    }

    /** The user's duel, with its status and result as the duel service reports them (and remembered here). */
    public View view(UUID duel, long userId) {
        View v = seat(duel, userId);
        if (!"ACTIVE".equals(v.status())) return v;
        DuelServiceClient.Summary s = service.get(duel);
        if (s == null || s.status().equals(v.status())) return v;
        db.sql("update player_duel set status = ?, result = ?::jsonb where duel_id = ?")
                .params(s.status(), s.result() == null ? null : json.writeValueAsString(s.result()), duel).update();
        return new View(v.id(), v.player(), v.purpose(), v.opponent(), s.status(), s.result(), v.createdAt(), v.match(), v.opponentAvatar(), v.team(), v.opponentTeam(), v.hardBot());
    }

    private static final String SELECT = """
            select duel_id, player, purpose, opponent, status, result::text, created_at,
                   (select m.code from duel_match m where m.id = player_duel.match_id),
                   (select u.avatar_passcode from player_duel o join app_user u on u.id = o.user_id
                    where o.duel_id = player_duel.duel_id and o.player <> player_duel.player limit 1),
                   (select sp.team_name from %1$s and lm.user_id = player_duel.user_id),
                   (select sp.team_name from %1$s and lm.user_id <> player_duel.user_id), hard_bot from player_duel""".formatted("""
                    duel_match m join season_match sm on sm.id = m.season_match_id
                    join season_player sp on sp.id in (sm.player_a_id, sm.player_b_id)
                    join league_member lm on lm.id = sp.league_member_id where m.id = player_duel.match_id""");

    private View seat(UUID duel, long userId) {
        return db.sql(SELECT + " where duel_id = ? and user_id = ?").params(duel, userId).query(this::row)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such duel"));
    }

    private View row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new View(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6) == null ? null : json.readValue(rs.getString(6), DuelResult.class), rs.getTimestamp(7).toInstant(),
                rs.getString(8), (Long) rs.getObject(9), rs.getString(10), rs.getString(11), rs.getBoolean(12));
    }
}
