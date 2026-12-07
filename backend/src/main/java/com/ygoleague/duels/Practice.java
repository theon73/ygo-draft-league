package com.ygoleague.duels;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Practice duels (YGO-112, Theo's call): one of your finished Gauntlet decks against the generic bot playing a random
 * finished Gauntlet deck from the same card pool (the same TCG cutoff), yours or someone else's.
 * <p>
 * Someone else's deck is only used once its Gauntlet has ended: until then their picks are private, and a duel would
 * show them card by card.
 */
@Service
public class Practice {

    /** A finished deck of yours that can start a practice duel. {@code id} is the Gauntlet player's public id. */
    public record Deck(String id, String name, String gauntlet, LocalDate tcgCutoff, int cards) {}

    private record DeckRow(long playerId, String deckName, String owner, String gauntlet, LocalDate tcgCutoff) {}

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient db;
    private final PublicIds ids;
    private final Duels duels;
    private final DuelServiceClient service;

    public Practice(JdbcClient db, PublicIds ids, Duels duels, DuelServiceClient service) {
        this.db = db;
        this.ids = ids;
        this.duels = duels;
        this.service = service;
    }

    /** Your finished Gauntlet decks, newest first. */
    public List<Deck> decks(long userId) {
        return db.sql("""
                        select p.id, p.deck_name, u.display_name, g.name, g.tcg_cutoff,
                               (select count(*) from gauntlet_offer o where o.player_id = p.id and o.chosen_card_id is not null)
                        from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
                        where p.user_id = ? and p.finished_at is not null
                        order by p.finished_at desc""").param(userId)
                .query((rs, n) -> {
                    long pid = rs.getLong(1);
                    return new Deck(ids.encode(PublicIdType.GAUNTLET_PLAYER, pid), deckName(rs.getString(2), rs.getString(3), pid),
                            rs.getString(4), rs.getDate(5).toLocalDate(), rs.getInt(6));
                }).list();
    }

    /** Starts a practice duel with your deck {@code deckId} against a random deck of its pool; who goes first is a coin toss. */
    public UUID start(long userId, String deckId) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        long playerId = ids.decode(PublicIdType.GAUNTLET_PLAYER, deckId).orElseThrow(Practice::noDeck);
        DeckRow mine = deckRow(playerId).filter(d -> owns(userId, d.playerId())).orElseThrow(Practice::noDeck);

        // Any finished deck of the same pool whose picks are public, or that's yours; not the deck you're playing.
        List<Long> candidates = db.sql("""
                        select p.id from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                        where p.finished_at is not null and g.tcg_cutoff = ? and p.id <> ?
                          and (g.status = 'ENDED' or p.user_id = ?)""")
                .params(mine.tcgCutoff(), playerId, userId).query(Long.class).list();
        long theirs = candidates.isEmpty() ? playerId : candidates.get(RANDOM.nextInt(candidates.size()));
        DeckRow opponent = deckRow(theirs).orElseThrow();

        DuelSpec spec = new DuelSpec(RANDOM.nextLong(), null, List.of(
                new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, deck(playerId), null, null, null, null, null),
                new DuelSpec.Player(DuelSpec.Controller.BOT, null, deck(theirs), null, null, null, null, null)), null);
        String label = deckName(opponent.deckName(), opponent.owner(), theirs) + " (" + opponent.gauntlet() + ")";
        return duels.start(userId, spec, Duels.PRACTICE, label);
    }

    private boolean owns(long userId, long playerId) {
        return db.sql("select count(*) from gauntlet_player where id = ? and user_id = ? and finished_at is not null")
                .params(playerId, userId).query(Integer.class).single() > 0;
    }

    private java.util.Optional<DeckRow> deckRow(long playerId) {
        return db.sql("""
                        select p.id, p.deck_name, u.display_name, g.name, g.tcg_cutoff
                        from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
                        where p.id = ?""").param(playerId)
                .query((rs, n) -> new DeckRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getDate(5).toLocalDate())).optional();
    }

    /** A Gauntlet deck as passcodes: its picks in order (Main Deck), and the Extra Deck cards its bundles gave. */
    private DuelSpec.Deck deck(long playerId) {
        List<Integer> main = db.sql("""
                        select c.passcodes[1] from gauntlet_offer o join card c on c.id = o.chosen_card_id
                        where o.player_id = ? order by o.pick_number""").param(playerId).query(Integer.class).list();
        List<Integer> extra = db.sql("""
                        select c.passcodes[1] from gauntlet_extra_card x join card c on c.id = x.card_id
                        where x.player_id = ? order by x.pick_number, x.id""").param(playerId).query(Integer.class).list();
        return new DuelSpec.Deck(main, extra);
    }

    /** The deck's name as the Gauntlet shows it (GauntletService: its own, or "<player> - Gauntlet <id>"). */
    private String deckName(String chosen, String owner, long playerId) {
        return chosen != null ? chosen : owner + " - Gauntlet " + ids.encode(PublicIdType.GAUNTLET_PLAYER, playerId);
    }

    private static ResponseStatusException noDeck() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck of yours");
    }
}
