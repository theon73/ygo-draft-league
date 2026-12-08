package com.ygoleague.duels;

import com.ygoleague.banlist.BanStatus;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Practice duels (YGO-112, Theo's call): one of your finished Gauntlet decks against the generic bot playing a finished
 * Gauntlet deck from the same card pool (the same TCG cutoff), yours or someone else's.
 * <p>
 * Someone else's deck is only used once its Gauntlet has ended: until then their picks are private, and a duel would
 * show them card by card.
 * <p>
 * The duel lobby (YGO-127, Theo's choices): the bot's deck is a random one of the pool or one you pick; a ban list (none,
 * or any official one) that both decks must keep to, checked here since the engine doesn't; Life Points, with a
 * separate value for the bot as a handicap; starting hand and draws per turn; who goes first. Every setting is optional
 * and defaults to what a practice duel was before the lobby.
 */
@Service
public class Practice {

    /** Where a deck came from: a Gauntlet draft, or (YGO-128) the deck editor. */
    public enum Source { GAUNTLET }

    /**
     * A finished deck: one of yours that can start a practice duel, or one the bot can play. {@code id} is the Gauntlet
     * player's public id; {@code banListId} the ban list its Gauntlet was drafted under, if any (the lobby's default).
     */
    public record Deck(String id, String name, String owner, boolean mine, Source source, String gauntlet,
                       LocalDate tcgCutoff, int cards, Long banListId) {}

    /** What the lobby sends; everything but {@code deck} is optional. {@code opponent} absent: a random deck of the pool. */
    public record Settings(String deck, String opponent, Long banList, Integer startingLp, Integer botLp,
                           Integer startingHand, Integer drawPerTurn, FirstPlayer firstPlayer) {

        public Settings {
            firstPlayer = firstPlayer == null ? FirstPlayer.COIN : firstPlayer;
        }
    }

    public enum FirstPlayer { COIN, ME, BOT }

    /** A card a deck has more copies of than the ban list allows. */
    public record Violation(String card, String status, int copies, int allowed) {}

    /**
     * The decks against a ban list. {@code opponent} is null for a random deck; then {@code randomDecks} counts the decks
     * of the pool the bot could draw (only those that keep to the list; with none, it plays a copy of yours).
     */
    public record Check(List<Violation> deck, List<Violation> opponent, int randomDecks) {}

    /** Limits on the lobby's numbers: anything in them makes a duel that works. */
    static final int MAX_LP = 100_000, MAX_HAND = 20, MAX_DRAW = 5;

    private record DeckRow(long playerId, String deckName, String owner, String gauntlet, LocalDate tcgCutoff) {}

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String DECK_COLUMNS = """
            select p.id, p.deck_name, u.display_name, p.user_id, g.name, g.tcg_cutoff,
                   (select count(*) from gauntlet_offer o where o.player_id = p.id and o.chosen_card_id is not null),
                   (select r.ban_list_id from ban_list_revision r where r.id = g.ban_list_revision_id)
            from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
            """;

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
        return db.sql(DECK_COLUMNS + " where p.user_id = ? and p.finished_at is not null order by p.finished_at desc")
                .param(userId).query((rs, n) -> deckOf(rs, userId)).list();
    }

    /**
     * The decks the bot can play against your deck {@code deckId}: finished decks of the same pool whose picks are
     * public (their Gauntlet ended) or that are yours, yours first, then newest first. Includes the deck itself.
     */
    public List<Deck> opponents(long userId, String deckId) {
        DeckRow mine = myDeck(userId, deckId);
        return db.sql(DECK_COLUMNS + """
                         where p.finished_at is not null and g.tcg_cutoff = ? and (g.status = 'ENDED' or p.user_id = ?)
                        order by (p.user_id = ?) desc, p.finished_at desc""")
                .params(mine.tcgCutoff(), userId, userId).query((rs, n) -> deckOf(rs, userId)).list();
    }

    /** The lobby's check: your deck and the bot's (or the pool's, for a random one) against the ban list {@code banListId}. */
    public Check check(long userId, String deckId, String opponentId, Long banListId) {
        DeckRow mine = myDeck(userId, deckId);
        Map<Long, BanStatus> list = banList(banListId);
        if (opponentId == null) {
            int legal = (int) randomCandidates(userId, mine).stream().filter(p -> violations(p, list).isEmpty()).count();
            return new Check(violations(mine.playerId(), list), null, legal);
        }
        long theirs = opponentDeck(userId, mine, opponentId);
        return new Check(violations(mine.playerId(), list), violations(theirs, list), 0);
    }

    /** Starts a practice duel from the lobby's settings. 400 for a setting out of range or a deck that breaks the ban list. */
    public UUID start(long userId, Settings s) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        DeckRow mine = myDeck(userId, s.deck());
        long playerId = mine.playerId();
        range("Life Points", s.startingLp(), 1, MAX_LP);
        range("The bot's Life Points", s.botLp(), 1, MAX_LP);
        range("The starting hand", s.startingHand(), 0, MAX_HAND);
        range("Cards drawn per turn", s.drawPerTurn(), 0, MAX_DRAW);
        Map<Long, BanStatus> list = banList(s.banList());

        List<Violation> yours = violations(playerId, list);
        if (!yours.isEmpty()) throw bad("Your deck breaks the ban list: " + describe(yours));
        long theirs;
        if (s.opponent() != null) {
            theirs = opponentDeck(userId, mine, s.opponent());
            List<Violation> broken = violations(theirs, list);
            if (!broken.isEmpty()) throw bad("The bot's deck breaks the ban list: " + describe(broken));
        } else {
            // Any deck of the pool that keeps to the list, not the one you're playing; failing that, a mirror match.
            List<Long> candidates = randomCandidates(userId, mine).stream().filter(p -> violations(p, list).isEmpty()).toList();
            theirs = candidates.isEmpty() ? playerId : candidates.get(RANDOM.nextInt(candidates.size()));
        }
        DeckRow opponent = deckRow(theirs).orElseThrow();

        DuelSpec.Rules rules = new DuelSpec.Rules(null, s.startingLp(), s.startingHand(), s.drawPerTurn());
        Integer botLp = s.botLp() != null && !s.botLp().equals(rules.startingLp()) ? s.botLp() : null;
        Integer first = switch (s.firstPlayer()) {
            case COIN -> null;
            case ME -> 0;
            case BOT -> 1;
        };
        DuelSpec spec = new DuelSpec(RANDOM.nextLong(), rules, List.of(
                new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, deck(playerId), null, null, null, null, null),
                new DuelSpec.Player(DuelSpec.Controller.BOT, null, deck(theirs), botLp, null, null, null, null)), first);
        String label = deckName(opponent.deckName(), opponent.owner(), theirs) + " (" + opponent.gauntlet() + ")";
        return duels.start(userId, spec, Duels.PRACTICE, label);
    }

    // ---- decks

    private DeckRow myDeck(long userId, String deckId) {
        long playerId = ids.decode(PublicIdType.GAUNTLET_PLAYER, deckId).orElseThrow(Practice::noDeck);
        return deckRow(playerId).filter(d -> owns(userId, d.playerId())).orElseThrow(Practice::noDeck);
    }

    /** A deck the bot may play against {@code mine}: same pool, finished, and public or yours. 404 otherwise. */
    private long opponentDeck(long userId, DeckRow mine, String opponentId) {
        long theirs = ids.decode(PublicIdType.GAUNTLET_PLAYER, opponentId).orElseThrow(Practice::noOpponent);
        int ok = db.sql("""
                        select count(*) from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                        where p.id = ? and p.finished_at is not null and g.tcg_cutoff = ? and (g.status = 'ENDED' or p.user_id = ?)""")
                .params(theirs, mine.tcgCutoff(), userId).query(Integer.class).single();
        if (ok == 0) throw noOpponent();
        return theirs;
    }

    /** The decks a random opponent is drawn from: as {@link #opponents} but not the deck you're playing. */
    private List<Long> randomCandidates(long userId, DeckRow mine) {
        return db.sql("""
                        select p.id from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                        where p.finished_at is not null and g.tcg_cutoff = ? and p.id <> ?
                          and (g.status = 'ENDED' or p.user_id = ?)""")
                .params(mine.tcgCutoff(), mine.playerId(), userId).query(Long.class).list();
    }

    private boolean owns(long userId, long playerId) {
        return db.sql("select count(*) from gauntlet_player where id = ? and user_id = ? and finished_at is not null")
                .params(playerId, userId).query(Integer.class).single() > 0;
    }

    private Optional<DeckRow> deckRow(long playerId) {
        return db.sql("""
                        select p.id, p.deck_name, u.display_name, g.name, g.tcg_cutoff
                        from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
                        where p.id = ?""").param(playerId)
                .query((rs, n) -> new DeckRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getDate(5).toLocalDate())).optional();
    }

    private Deck deckOf(java.sql.ResultSet rs, long userId) throws java.sql.SQLException {
        long pid = rs.getLong(1);
        return new Deck(ids.encode(PublicIdType.GAUNTLET_PLAYER, pid), deckName(rs.getString(2), rs.getString(3), pid),
                rs.getString(3), rs.getLong(4) == userId, Source.GAUNTLET, rs.getString(5), rs.getDate(6).toLocalDate(),
                rs.getInt(7), (Long) rs.getObject(8));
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

    // ---- the ban list

    /** An official ban list's latest revision, card id to status; empty for none. 400 for a list that isn't official. */
    private Map<Long, BanStatus> banList(Long banListId) {
        if (banListId == null) return Map.of();
        Optional<Long> revision = db.sql("""
                        select r.id from ban_list l join ban_list_revision r on r.ban_list_id = l.id
                        where l.id = ? and l.official_key is not null order by r.revision desc limit 1""")
                .param(banListId).query(Long.class).optional();
        if (revision.isEmpty()) throw bad("No such ban list");
        Map<Long, BanStatus> entries = new LinkedHashMap<>();
        db.sql("select card_id, status from ban_list_entry where revision_id = ?").param(revision.get())
                .query((rs, n) -> entries.put(rs.getLong(1), BanStatus.valueOf(rs.getString(2)))).list();
        return entries;
    }

    /** The cards of the deck (Main and Extra) with more copies than {@code list} allows, by name. */
    private List<Violation> violations(long playerId, Map<Long, BanStatus> list) {
        if (list.isEmpty()) return List.of();
        record Count(long card, String name, int copies) {}
        List<Count> counts = db.sql("""
                        select c.id, c.name, count(*) from (
                            select chosen_card_id as card_id from gauntlet_offer where player_id = ? and chosen_card_id is not null
                            union all
                            select card_id from gauntlet_extra_card where player_id = ?) d
                        join card c on c.id = d.card_id group by c.id, c.name order by c.name""")
                .params(playerId, playerId).query((rs, n) -> new Count(rs.getLong(1), rs.getString(2), rs.getInt(3))).list();
        List<Violation> out = new ArrayList<>();
        for (Count c : counts) {
            BanStatus status = list.get(c.card());
            if (status != null && c.copies() > status.maxCopies())
                out.add(new Violation(c.name(), status.name(), c.copies(), status.maxCopies()));
        }
        return out;
    }

    private static String describe(List<Violation> violations) {
        return String.join(", ", violations.stream().map(v -> v.card() + " (" + v.copies() + ", "
                + (v.allowed() == 0 ? "Forbidden" : v.allowed() + " allowed") + ")").toList());
    }

    private static void range(String what, Integer value, int min, int max) {
        if (value != null && (value < min || value > max))
            throw bad(what + " must be " + min + " to " + max + ", not " + value);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException noDeck() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck of yours");
    }

    private static ResponseStatusException noOpponent() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck for the bot");
    }
}
