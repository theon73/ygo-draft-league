package com.ygoleague.duels;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.gauntlet.GauntletResults;
import com.ygoleague.gauntlet.GauntletResults.ResultsView;
import com.ygoleague.gauntlet.GauntletService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Duels against a Gauntlet's bot (YGO-212, Theo 2026-12-16: "duel it from results"). A player whose deck is done duels
 * the generic bot playing the bot's Gauntlet deck, as a practice duel: no ban list, the Gauntlet's standard rules, any
 * lobby setting the player chooses. Each game is recorded in the Gauntlet as it ends ({@link #settle}: when the results
 * are read, and by the match sweeper), marked as against the bot, so it never counts for standings, the ladder or card
 * stats.
 */
@Service
public class GauntletBotDuels {

    private static final Logger log = LoggerFactory.getLogger(GauntletBotDuels.class);

    /**
     * Which bot, and the lobby's settings for the duel; each optional, as in a practice duel. {@code botId}: the bot's
     * player id; missing means the Gauntlet's first bot.
     */
    /** {@code hardBot}: the hard bot (YGO-263), opted in to; missing reads as today's bot. */
    public record Start(String botId, Integer startingLp, Integer botLp, Integer startingHand, Integer drawPerTurn,
                        Practice.FirstPlayer firstPlayer, Integer masterRule, Boolean hardBot) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final Practice practice;
    private final Duels duels;
    private final GauntletService gauntlets;
    private final GauntletResults results;

    GauntletBotDuels(JdbcClient db, PublicIds ids, Practice practice, Duels duels, GauntletService gauntlets, GauntletResults results) {
        this.db = db;
        this.ids = ids;
        this.practice = practice;
        this.duels = duels;
        this.gauntlets = gauntlets;
        this.results = results;
    }

    /**
     * Starts a duel against one of the Gauntlet's bots: the caller's Gauntlet deck against the bot's. 404 when there's no
     * such bot (or the Gauntlet isn't the caller's), 409 when the caller's deck isn't done; otherwise as a practice duel
     * starts.
     */
    public UUID start(String gauntletId, Start s, CurrentUser user) {
        settle();
        ResultsView view = results.results(gauntletId, user);
        Start x = s == null ? new Start(null, null, null, null, null, null, null, null) : s;
        GauntletResults.PlayerRef bot = view.bots().stream().filter(b -> x.botId() == null || b.playerId().equals(x.botId()))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This Gauntlet has no such bot"));
        if (view.cantDuelBot() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, view.cantDuelBot());
        GauntletService.PlayerView me = gauntlets.view(gauntletId, user).you();
        Practice.Settings settings = new Practice.Settings(me.playerId(), bot.playerId(), null, null, x.startingLp(),
                x.botLp(), x.startingHand(), x.drawPerTurn(), x.firstPlayer(), null, false, false, x.masterRule(), x.hardBot());
        UUID duel = practice.start(user.userId(), settings);
        long gauntlet = ids.decode(PublicIdType.GAUNTLET, gauntletId).orElseThrow();
        db.sql("""
                        insert into gauntlet_bot_duel (duel_id, gauntlet_id, player_id, bot_player_id, user_id)
                        values (?, ?, ?, ?, ?)""")
                .params(duel, gauntlet, ids.decode(PublicIdType.GAUNTLET_PLAYER, me.playerId()).orElseThrow(),
                        ids.decode(PublicIdType.GAUNTLET_PLAYER, bot.playerId()).orElseThrow(), user.userId())
                .update();
        return duel;
    }

    private record Open(UUID duel, long gauntlet, long player, long bot, long user) {}

    /**
     * Deletes a duel of the user's (as {@link Duels#delete}); one against a Gauntlet's bot not yet recorded is recorded
     * first. YGO-292 (Theo, 28 Dec): unfinished, it's a loss, as conceding is. Deleting it before the bot's last hit
     * used to record nothing, so a player could try again until they won.
     */
    @Transactional
    public void delete(UUID duel, long userId) {
        Open o = db.sql("""
                        select duel_id, gauntlet_id, player_id, bot_player_id, user_id from gauntlet_bot_duel
                        where duel_id = ? and user_id = ? and recorded_at is null for update""")
                .params(duel, userId)
                .query((rs, n) -> new Open(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)))
                .optional().orElse(null);
        if (o != null) {
            Duels.View v = duels.refresh(duel);
            boolean playing = v == null || "ACTIVE".equals(v.status());
            Integer winner = playing ? Integer.valueOf(1)   // the bot's seat
                    : "FINISHED".equals(v.status()) && v.result() != null ? v.result().winner() : null;
            if (winner != null) results.recordBotGame(o.gauntlet(), o.player(), o.bot(), winner == 0, duel, userId);
            db.sql("update gauntlet_bot_duel set recorded_at = now() where duel_id = ?").params(duel).update();
        }
        duels.delete(duel, userId);
    }

    /**
     * Records every duel against a bot that has ended since it was last looked at: a win or a loss as a game in its
     * Gauntlet; a draw, or a duel deleted unfinished, records nothing. Returns how many were settled.
     */
    public int settle() {
        List<Open> open = db.sql("""
                        select duel_id, gauntlet_id, player_id, bot_player_id, user_id from gauntlet_bot_duel
                        where recorded_at is null order by created_at""")
                .query((rs, n) -> new Open(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)))
                .list();
        int settled = 0;
        for (Open o : open) {
            try {
                Duels.View v = duels.refresh(o.duel());
                if (v != null && "ACTIVE".equals(v.status())) continue;
                Integer winner = v != null && "FINISHED".equals(v.status()) && v.result() != null ? v.result().winner() : null;
                if (winner != null) results.recordBotGame(o.gauntlet(), o.player(), o.bot(), winner == 0, o.duel(), o.user());
                db.sql("update gauntlet_bot_duel set recorded_at = now() where duel_id = ?").params(o.duel()).update();
                settled++;
            } catch (RuntimeException e) {
                log.warn("Couldn't record bot duel {}", o.duel(), e);   // tried again next time
            }
        }
        return settled;
    }
}
