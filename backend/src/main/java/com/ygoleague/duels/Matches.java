package com.ygoleague.duels;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duels.FirstTurn.Decision;
import com.ygoleague.duels.FirstTurn.Hand;
import com.ygoleague.duels.FirstTurn.Method;
import com.ygoleague.friend.Friends;
import com.ygoleague.gauntlet.GauntletResults;
import com.ygoleague.inbox.Inbox;
import com.ygoleague.league.InviteCodes;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Duels against a person (YGO-148): a match between two users, best of 1 or 3, played on the duel service with both
 * seats human. Not tied to Gauntlets or leagues yet: those come later (Theo, 2026-12-09).
 * <p>
 * The host sets the match up in a lobby (their deck, the rules, the clock, how the first player is decided) and
 * shares its link, or invites friends and people they share a Gauntlet or league with. Anyone signed in who opens the
 * link may join with one of their decks; from then on the match is the two of theirs (anyone else gets 404).
 * <p>
 * Who goes first ({@link FirstTurn}): the winner of rock-paper-scissors, or of a coin toss the host calls, chooses to go
 * first or second; in a best-of-3, the loser of the last game chooses. A drawn or void game doesn't count and is decided afresh. A game's result is read from
 * the duel service whenever the match is looked at, so nothing has to report it.
 * <p>
 * <b>Gauntlet duels</b> (YGO-149; Theo, 2026-12-10): a player challenges another player of a Gauntlet; the match is
 * reserved for them (they accept or decline, nobody else can join) and both play their Gauntlet decks under standard
 * rules. Each game is recorded as a Gauntlet result as it ends ({@link GauntletResults#recordGame}); a game won because
 * the opponent left, or given up by forfeiting, counts as a walkover. Best of 1 unless the challenger asks for best of
 * 3; "Play again" ({@link #rematch}) challenges the same opponent again, for as many games as they like. Any match can be
 * played again that way.
 * <p>
 * Statuses: OPEN (waiting for a guest; with {@code guest_id} set, a challenge waiting for that player), DECIDING (who goes first in the next game), PLAYING (a game is on: {@code
 * duel_id}), FINISHED, CANCELLED (the host closed the lobby before anyone joined, or the challenged player declined:
 * {@code forfeited_by} is then the guest).
 */
@Service
public class Matches {

    /** Open lobbies a user may have at once. */
    static final int MAX_OPEN = 10;
    static final int MAX_LP = 100_000, MAX_HAND = 20, MAX_DRAW = 5;
    /** The turn clock's choices are free within these (DuelSpec.Rules checks the same). */
    static final int MIN_TURN_SECONDS = DuelSpec.Rules.MIN_TURN_SECONDS, MAX_TURN_SECONDS = DuelSpec.Rules.MAX_TURN_SECONDS;

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * A match's rules, set by the host. Everything is optional: no ban list, the duel defaults (8000 LP, 5 cards, 1 per
     * draw), best of 1, no clock, rock-paper-scissors. Stored as JSON, so fields added later must read when missing.
     *
     * @param turnSeconds the turn clock: how long each player may spend deciding in each turn (running out loses); null
     *                    for none
     * @param firstTurn   RPS or COIN (CHOICE is only for later games)
     */
    /**
     * A match's rules. {@code masterRule} (YGO-189): the Master Rule its games play, 1 to 5; missing (matches from before,
     * or not chosen) reads as the current one.
     */
    public record Settings(Long banList, Integer startingLp, Integer startingHand, Integer drawPerTurn, Integer bestOf,
                           Integer turnSeconds, Method firstTurn, Integer masterRule) {
        public Settings {
            bestOf = bestOf == null ? 1 : bestOf;
            masterRule = masterRule == null ? DuelSpec.Ruleset.CURRENT_MASTER_RULE : masterRule;
            firstTurn = firstTurn == null || firstTurn == Method.CHOICE ? Method.RPS : firstTurn;
        }

        int winsNeeded() {
            return bestOf / 2 + 1;
        }
    }

    public record CreateRequest(String deck, Settings settings) {}

    /** A Gauntlet duel: the Gauntlet's and the opponent's player's public ids, and the match's rules. */
    public record ChallengeRequest(String gauntlet, String opponent, Settings settings) {}

    /** The Gauntlet a match is played in. */
    public record GauntletRef(String id, String name) {}

    public record JoinRequest(String deck) {}

    public record PlayRequest(Hand hand) {}

    public record CallRequest(Boolean heads) {}

    public record ChooseRequest(Boolean goFirst) {}

    public record InviteRequest(String userId) {}

    public record Person(String userId, String name, Long avatarPasscode) {}

    /** A game of the match: its duel, and once over, the winner (0 the host, 1 the guest, null a draw) and how. */
    public record Game(UUID duelId, String status, Integer winner, DuelResult.Reason reason) {}

    /**
     * Who goes first, as a player sees it: in a round of rock-paper-scissors still being played, only their own hand
     * ({@code yours}) and whether the opponent has played; once someone won, both hands. The rest as {@link Decision}
     * ({@code call} null for a coin tossed before the host called: they called heads).
     */
    public record DecisionView(Method method, Hand yours, boolean opponentPlayed, Hand host, Hand guest,
                               List<FirstTurn.Round> ties, Boolean heads, Boolean call, Integer chooser, Integer first) {}

    /**
     * A match as one player (or someone with the link, while it's open) sees it. {@code you}: 0 the host, 1 the guest,
     * null someone else. {@code yourDeck}: your deck's name. {@code decision}: deciding the next game's first player, or
     * how the current or last game's was decided (for the coin's animation). {@code winner}: the match's (0 or 1) once
     * finished; {@code forfeitedBy} the player who gave it up, if one did. {@code gauntlet}: the Gauntlet it's played in
     * (YGO-149), null for any other. {@code challenge}: reserved for its guest, who accepts or declines. {@code declined}:
     * the guest declined it. {@code rematch}: the code of the match asked for from this one with "Play again", if any.
     */
    public record View(String code, String status, Person host, Person guest, Integer you, Settings settings,
                       String banListName, String yourDeck, int hostWins, int guestWins, DecisionView decision,
                       UUID duelId, List<Game> games, Integer winner, Integer forfeitedBy, Instant createdAt,
                       GauntletRef gauntlet, boolean challenge, boolean declined, String rematch) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final Practice practice;
    private final Duels duels;
    private final DuelServiceClient service;
    private final Friends friends;
    private final Inbox inbox;
    private final JsonMapper json;
    private final GauntletResults results;

    public Matches(JdbcClient db, PublicIds ids, Practice practice, Duels duels, DuelServiceClient service, Friends friends,
                   Inbox inbox, JsonMapper json, GauntletResults results) {
        this.results = results;
        this.db = db;
        this.ids = ids;
        this.practice = practice;
        this.duels = duels;
        this.service = service;
        this.friends = friends;
        this.inbox = inbox;
        this.json = json;
    }

    // ---- reading

    /** Your matches (hosted or joined), newest first; closed lobbies left out. */
    @Transactional
    public List<View> mine(CurrentUser user) {
        List<String> codes = db.sql("""
                        select code from duel_match where (host_id = :me or guest_id = :me) and status <> 'CANCELLED'
                        order by created_at desc limit 30""")
                .param("me", user.userId()).query(String.class).list();
        List<View> out = new ArrayList<>();
        for (String code : codes) out.add(view(code, user));
        return out;
    }

    /**
     * A match by its lobby code, brought up to date (a game that ended is counted). 404 for an unknown code, or one
     * the user isn't in once a guest has joined.
     */
    @Transactional
    public View view(String code, CurrentUser user) {
        M m = refresh(lock(code));
        Integer you = seat(m, user.userId());
        // A lobby is open to anyone with its link; a challenge only to the player it's for.
        if (you == null && (!"OPEN".equals(m.status) || m.guestId != null)) throw notFound();
        return view(m, you);
    }

    /** The codes of matches with a game on, for {@link MatchSweeper}. */
    @Transactional(readOnly = true)
    public List<String> playing() {
        return db.sql("select code from duel_match where status = 'PLAYING' order by updated_at").query(String.class).list();
    }

    /**
     * Brings a match up to date if its game ended (counting it, and recording it in its Gauntlet), so a game is counted
     * even if neither player opens the match again.
     */
    @Transactional
    public void sweep(String code) {
        if (service.configured()) refresh(lock(code));
    }

    /** People you can invite: your friends, then people you share a Gauntlet or league with. */
    @Transactional
    public List<Person> people(CurrentUser user) {
        Friends.FriendsView f = friends.view(user);
        List<Person> out = new ArrayList<>();
        for (Friends.Person p : f.friends()) out.add(new Person(p.userId(), p.name(), p.avatarPasscode()));
        for (Friends.Suggestion s : f.suggestions()) out.add(new Person(s.userId(), s.name(), s.avatarPasscode()));
        return out;
    }

    // ---- the lobby

    /** A new lobby, hosted by the user with their deck {@code deck}. 400 for rules out of range or a deck that can't play. */
    @Transactional
    public View create(CreateRequest req, CurrentUser user) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        if (req == null || req.deck() == null) throw bad("Choose a deck");
        Settings s = req.settings() == null ? new Settings(null, null, null, null, null, null, null, null) : req.settings();
        check(s);
        practice.personDeck(user.userId(), req.deck(), s.banList(), "Your");
        return view(open(user.userId(), req.deck(), null, null, s, null, null), user);
    }

    /**
     * A Gauntlet duel (YGO-149): challenges another player of the Gauntlet, both with their Gauntlet decks, under
     * standard rules (no ban list, the duel's own LP, hand and draws: everyone's games count the same). Best of 1 unless
     * {@code bestOf} 3; the turn clock and the first-turn method as the challenger sets them. 400 / 409 if either deck
     * isn't done or can't be played.
     */
    @Transactional
    public View challenge(ChallengeRequest req, CurrentUser user) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        if (req == null) throw bad("Choose your opponent");
        GauntletResults.Pairing p = results.pairing(req.gauntlet(), req.opponent(), user);
        Settings asked = req.settings() == null ? new Settings(null, null, null, null, null, null, null, null) : req.settings();
        Settings s = new Settings(null, null, null, null, asked.bestOf(), asked.turnSeconds(), asked.firstTurn(), asked.masterRule());
        check(s);
        String mine = ids.encode(PublicIdType.GAUNTLET_PLAYER, p.me()), theirs = ids.encode(PublicIdType.GAUNTLET_PLAYER, p.opponent());
        practice.personDeck(user.userId(), mine, null, "Your");
        String code = open(user.userId(), mine, p.opponentUserId(), theirs, s, p.gauntletId(), null);
        inbox.send(p.opponentUserId(), Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(),
                user.displayName() + " challenged you to a Gauntlet duel", p.gauntletName() + ": " + describe(s), "/duels/match/" + code));
        return view(code, user);
    }

    /**
     * "Play again": a new match against the same opponent with the same decks and rules, reserved for them, from a
     * finished match. If either player asked already, that match is the one (both find it here).
     */
    @Transactional
    public View rematch(String code, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (!"FINISHED".equals(m.status)) throw conflict("Finish this match first");
        String existing = rematchOf(m.id);
        if (existing != null) return view(existing, user);
        if (m.gauntletId != null) requireGauntlet(m);
        long other = you == 0 ? m.guestId : m.hostId;
        String again = open(user.userId(), you == 0 ? m.hostDeck : m.guestDeck, other, you == 0 ? m.guestDeck : m.hostDeck,
                m.settings, m.gauntletId, m.id);
        inbox.send(other, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(), user.displayName() + " wants a rematch",
                (m.gauntletId != null ? gauntletName(m.gauntletId) + ": " : "") + describe(m.settings), "/duels/match/" + again));
        return view(again, user);
    }

    /** The challenged player turns a challenge down. */
    @Transactional
    public View decline(String code, CurrentUser user) {
        M m = lock(code);
        if (m.guestId == null || m.guestId != user.userId()) throw notFound();
        if (!"OPEN".equals(m.status)) throw conflict("This challenge is no longer open");
        m.status = "CANCELLED";
        m.forfeitedBy = 1;
        save(m);
        return view(m, 1);
    }

    /** A new OPEN match: a lobby ({@code guest} null), or a challenge reserved for {@code guest} and their deck. */
    private String open(long host, String hostDeck, Long guest, String guestDeck, Settings s, Long gauntletId, Long rematchOf) {
        int open = db.sql("select count(*) from duel_match where host_id = ? and status = 'OPEN'")
                .param(host).query(Integer.class).single();
        if (open >= MAX_OPEN) throw conflict("You have " + open + " open lobbies or challenges. Close one before opening another.");
        String code = InviteCodes.next();
        db.sql("""
                        insert into duel_match (code, host_id, host_deck, guest_id, guest_deck, settings, gauntlet_id, rematch_of)
                        values (?, ?, ?, ?, ?, ?::jsonb, ?, ?)""")
                .params(code, host, hostDeck, guest, guestDeck, json.writeValueAsString(s), gauntletId, rematchOf).update();
        return code;
    }

    private String rematchOf(long matchId) {
        return db.sql("select code from duel_match where rematch_of = ? order by id limit 1").param(matchId)
                .query(String.class).optional().orElse(null);
    }

    /** 409 if the match's Gauntlet was deleted since. */
    private void requireGauntlet(M m) {
        boolean live = db.sql("select archived_at is null from gauntlet where id = ?").param(m.gauntletId)
                .query(Boolean.class).optional().orElse(false);
        if (!live) throw conflict("This Gauntlet was deleted, so no more games can be played in it");
    }

    private String gauntletName(long gauntletId) {
        return db.sql("select name from gauntlet where id = ?").param(gauntletId).query(String.class).single();
    }

    /**
     * Joins an open lobby with your deck {@code deck}: the match starts deciding who goes first. 409 if someone joined first or it's closed; 400 for your own lobby or a deck that can't
     * play under its rules.
     */
    @Transactional
    public View join(String code, JoinRequest req, CurrentUser user) {
        M m = lock(code);
        // A challenge: still open and reserved for its guest (once joined, any match has a guest).
        boolean challenge = "OPEN".equals(m.status) && m.guestId != null;
        if (challenge && m.guestId != user.userId()) throw notFound();
        if (!"OPEN".equals(m.status)) throw conflict(challenge ? "This challenge is no longer open" : "This lobby is no longer open");
        if (m.hostId == user.userId()) throw bad("This is your own lobby: share its link with your opponent");
        if (challenge) {
            // A challenge's deck is set: the guest's Gauntlet deck, or their deck from the match played again.
            if (m.gauntletId != null) requireGauntlet(m);
            practice.personDeck(user.userId(), m.guestDeck, m.settings.banList(), "Your");
        } else {
            if (req == null || req.deck() == null) throw bad("Choose a deck");
            practice.personDeck(user.userId(), req.deck(), m.settings.banList(), "Your");
            m.guestId = user.userId();
            m.guestDeck = req.deck();
        }
        m.status = "DECIDING";
        m.decision = fresh(m.settings);
        save(m);
        inbox.send(m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_JOINED, user.userId(),
                user.displayName() + (challenge ? " accepted your challenge" : " joined your duel"), null, link(m)));
        return view(m, 1);
    }

    /** Plays a hand of rock-paper-scissors; once both have, the winner chooses who goes first (a tie plays again). */
    @Transactional
    public View play(String code, PlayRequest req, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (req == null || req.hand() == null) throw bad("Choose rock, paper or scissors");
        if (!"DECIDING".equals(m.status) || !m.decision.playing()) throw conflict("Not playing rock-paper-scissors now");
        if ((you == 0 ? m.decision.host() : m.decision.guest()) != null) throw conflict("You've played this round");
        m.decision = m.decision.play(you, req.hand());
        save(m);
        return view(m, you);
    }

    /** The host calls the coin, which is tossed: whoever won the toss chooses who goes first. */
    @Transactional
    public View call(String code, CallRequest req, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (req == null || req.heads() == null) throw bad("Call heads or tails");
        if (!"DECIDING".equals(m.status) || !m.decision.calling()) throw conflict("Not tossing a coin now");
        if (you != 0) throw conflict("Your opponent calls the coin");
        m.decision = m.decision.call(you, req.heads(), RANDOM.nextBoolean());
        save(m);
        return view(m, you);
    }

    /**
     * The player who chooses (the winner of rock-paper-scissors or the toss, or the last game's loser) goes first or
     * second; the game starts.
     */
    @Transactional
    public View choose(String code, ChooseRequest req, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (req == null || req.goFirst() == null) throw bad("Choose to go first or second");
        if (!"DECIDING".equals(m.status) || !m.decision.choosing()) throw conflict("Not choosing now");
        if (m.decision.chooser() != you) throw conflict("Your opponent chooses who goes first");
        m.decision = m.decision.choose(you, req.goFirst());
        save(m);
        startGame(m, user);
        return view(m, you);
    }

    /**
     * Starts the next game once its first player is decided but it didn't start (a coin tossed after a drawn game before
     * the winner chose, YGO-148's first version).
     */
    @Transactional
    public View start(String code, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (!"DECIDING".equals(m.status) || m.decision.first() == null) throw conflict("The next game isn't ready to start");
        startGame(m, user);
        return view(m, you);
    }

    /** Invites someone to an open lobby of yours: a friend, or someone you share a Gauntlet or league with. */
    @Transactional
    public void invite(String code, InviteRequest req, CurrentUser user) {
        M m = lock(code);
        if (m.hostId != user.userId()) throw notFound();
        if (!"OPEN".equals(m.status)) throw conflict("This lobby is no longer open");
        if (m.guestId != null) throw conflict("This challenge is for " + name(m.guestId) + " only");
        String target = req == null ? null : req.userId();
        if (target == null || people(user).stream().noneMatch(p -> p.userId().equals(target)))
            throw bad("You can invite your friends and people you share a Gauntlet or league with");
        long to = ids.decode(PublicIdType.USER, target).orElseThrow(Matches::notFound);
        inbox.send(to, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(), user.displayName() + " challenged you to a duel",
                describe(m.settings), link(m)));
    }

    /** Closes your open lobby (no one joined yet). */
    @Transactional
    public View cancel(String code, CurrentUser user) {
        M m = lock(code);
        if (m.hostId != user.userId()) throw notFound();
        if (!"OPEN".equals(m.status)) throw conflict("Someone has joined: forfeit the match instead");
        m.status = "CANCELLED";
        save(m);
        return view(m, 0);
    }

    /** Gives up the match between games; the opponent wins it. During a game, concede the duel instead. */
    @Transactional
    public View forfeit(String code, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (!"DECIDING".equals(m.status)) throw conflict("PLAYING".equals(m.status)
                ? "A game is on: concede it from the duel" : "The match is over");
        m.status = "FINISHED";
        m.forfeitedBy = you;
        save(m);
        // In a Gauntlet, the games the opponent still needed count as theirs (walkovers): no dodging a loss.
        if (m.gauntletId != null) {
            int needed = m.settings.winsNeeded() - (you == 0 ? m.guestWins : m.hostWins);
            for (int i = 0; i < needed; i++) recordGauntletGame(m, 1 - you, null, true);
        }
        return view(m, you);
    }

    // ---- games

    /** The first player is decided: the game starts, both decks checked again (an editor deck may have changed). */
    private void startGame(M m, CurrentUser user) {
        String hostName = name(m.hostId), guestName = name(m.guestId);
        boolean host = m.hostId == user.userId();
        DuelSpec.Deck hostDeck = practice.personDeck(m.hostId, m.hostDeck, m.settings.banList(), host ? "Your" : hostName + "'s");
        DuelSpec.Deck guestDeck = practice.personDeck(m.guestId, m.guestDeck, m.settings.banList(), host ? guestName + "'s" : "Your");
        Settings s = m.settings;
        DuelSpec.Rules rules = new DuelSpec.Rules(DuelSpec.Ruleset.masterRule(s.masterRule()), s.startingLp(), s.startingHand(),
                s.drawPerTurn(), s.turnSeconds());
        DuelSpec spec = new DuelSpec(RANDOM.nextLong(), rules, List.of(
                new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, hostDeck, null, null, null, null, null),
                new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, guestDeck, null, null, null, null, null)),
                m.decision.first());
        m.duelId = duels.startMatchGame(spec, m.id, m.hostId, hostName, m.hostDeck, m.guestId, guestName, m.guestDeck);
        m.status = "PLAYING";
        save(m);
    }

    /**
     * Counts the game being played if it has ended: a win to its winner, and the match is over once someone has enough;
     * otherwise the loser chooses who goes first next, or after a draw (or a void game) it's decided afresh.
     */
    private M refresh(M m) {
        if (!"PLAYING".equals(m.status)) return m;
        Duels.View game = duels.refresh(m.duelId);
        if (game != null && "ACTIVE".equals(game.status())) return m;
        Integer winner = game != null && "FINISHED".equals(game.status()) && game.result() != null ? game.result().winner() : null;
        if (winner != null) {
            if (winner == 0) m.hostWins++;
            else m.guestWins++;
            // A Gauntlet game counts as it ends; won because the other player left: a walkover (not in card stats).
            if (m.gauntletId != null) recordGauntletGame(m, winner, m.duelId, game.result().reason() == DuelResult.Reason.ABANDONED);
        }
        int needed = m.settings.winsNeeded();
        if (m.hostWins >= needed || m.guestWins >= needed) {
            m.status = "FINISHED";
        } else {
            m.status = "DECIDING";
            m.decision = winner == null ? fresh(m.settings) : Decision.choice(1 - winner);
        }
        m.duelId = null;
        save(m);
        return m;
    }

    /** Records a game of a Gauntlet match, won by {@code winner} (0 the host, 1 the guest); see GauntletResults#recordGame. */
    private void recordGauntletGame(M m, int winner, UUID duelId, boolean walkover) {
        long hostPlayer = ids.decode(PublicIdType.GAUNTLET_PLAYER, m.hostDeck).orElseThrow();
        long guestPlayer = ids.decode(PublicIdType.GAUNTLET_PLAYER, m.guestDeck).orElseThrow();
        results.recordGame(m.gauntletId, hostPlayer, guestPlayer, winner == 0, m.id, duelId, walkover, m.hostId);
    }

    /** How the first player is decided when no loser chooses: rock-paper-scissors, or a coin toss. */
    private static Decision fresh(Settings s) {
        return s.firstTurn() == Method.COIN ? Decision.coin() : Decision.rps();
    }

    // ---- views

    private View view(M m, Integer you) {
        List<Game> games = db.sql("""
                        select duel_id, status, result::text from player_duel where match_id = ? and player = 0
                        order by created_at""")
                .param(m.id)
                .query((rs, n) -> {
                    DuelResult r = rs.getString(3) == null ? null : json.readValue(rs.getString(3), DuelResult.class);
                    return new Game(rs.getObject(1, UUID.class), rs.getString(2), r == null ? null : r.winner(),
                            r == null ? null : r.reason());
                }).list();
        String banListName = m.settings.banList() == null ? null
                : db.sql("select name from ban_list where id = ?").param(m.settings.banList()).query(String.class).optional().orElse(null);
        String yourDeck = you == null ? null
                : you == 0 ? practice.deckLabel(m.hostId, m.hostDeck) : practice.deckLabel(m.guestId, m.guestDeck);
        Integer winner = null;
        if ("FINISHED".equals(m.status)) {
            winner = m.forfeitedBy != null ? 1 - m.forfeitedBy : m.hostWins > m.guestWins ? 0 : 1;
        }
        GauntletRef gauntlet = m.gauntletId == null ? null
                : new GauntletRef(ids.encode(PublicIdType.GAUNTLET, m.gauntletId), gauntletName(m.gauntletId));
        boolean declined = "CANCELLED".equals(m.status) && m.forfeitedBy != null;
        return new View(m.code, m.status, person(m.hostId), m.guestId == null ? null : person(m.guestId), you, m.settings,
                banListName, yourDeck, m.hostWins, m.guestWins, decisionView(m.decision, you), m.duelId, games, winner,
                declined ? null : m.forfeitedBy, m.createdAt, gauntlet, "OPEN".equals(m.status) && m.guestId != null, declined,
                "FINISHED".equals(m.status) ? rematchOf(m.id) : null);
    }

    /** The decision as {@code you} may see it: the opponent's hand stays hidden until both have played. */
    private static DecisionView decisionView(Decision d, Integer you) {
        if (d == null) return null;
        boolean open = d.playing();
        Hand yours = you == null ? null : you == 0 ? d.host() : d.guest();
        Hand theirs = you == null ? null : you == 0 ? d.guest() : d.host();
        return new DecisionView(d.method(), yours, open && theirs != null,
                open ? null : d.host(), open ? null : d.guest(), d.ties(), d.heads(), d.call(), d.chooser(), d.first());
    }

    private Person person(long userId) {
        return db.sql("select display_name, avatar_passcode from app_user where id = ?").param(userId)
                .query((rs, n) -> new Person(ids.encode(PublicIdType.USER, userId), rs.getString(1), (Long) rs.getObject(2)))
                .single();
    }

    private String name(long userId) {
        return db.sql("select display_name from app_user where id = ?").param(userId).query(String.class).single();
    }

    private static String link(M m) {
        return "/duels/match/" + m.code;
    }

    /** The rules in a line, for an invite. */
    static String describe(Settings s) {
        List<String> parts = new ArrayList<>();
        parts.add(s.bestOf() == 1 ? "Best of 1" : "Best of " + s.bestOf());
        if (s.turnSeconds() != null) parts.add(clock(s.turnSeconds()) + " per turn");
        if (s.masterRule() != DuelSpec.Ruleset.CURRENT_MASTER_RULE) parts.add("Master Rule " + s.masterRule());
        parts.add(s.firstTurn() == Method.COIN ? "coin toss" : "rock-paper-scissors");
        return String.join(" · ", parts);
    }

    private static String clock(int seconds) {
        return seconds % 60 == 0 ? seconds / 60 + " min" : seconds + " s";
    }

    // ---- storage

    /** A match row, locked for the transaction. */
    private static final class M {
        long id;
        String code;
        long hostId;
        Long guestId;
        String hostDeck, guestDeck;
        Settings settings;
        String status;
        int hostWins, guestWins;
        Decision decision;
        UUID duelId;
        Integer forfeitedBy;
        Instant createdAt;
        Long gauntletId;
    }

    private M lock(String code) {
        return db.sql("""
                        select id, code, host_id, guest_id, host_deck, guest_deck, settings::text, status, host_wins, guest_wins,
                               decision::text, duel_id, forfeited_by, created_at, gauntlet_id
                        from duel_match where code = ? for update""")
                .param(code)
                .query((rs, n) -> {
                    M m = new M();
                    m.id = rs.getLong(1);
                    m.code = rs.getString(2);
                    m.hostId = rs.getLong(3);
                    m.guestId = (Long) rs.getObject(4);
                    m.hostDeck = rs.getString(5);
                    m.guestDeck = rs.getString(6);
                    m.settings = json.readValue(rs.getString(7), Settings.class);
                    m.status = rs.getString(8);
                    m.hostWins = rs.getInt(9);
                    m.guestWins = rs.getInt(10);
                    m.decision = rs.getString(11) == null ? null : json.readValue(rs.getString(11), Decision.class);
                    m.duelId = rs.getObject(12, UUID.class);
                    Long forfeiter = (Long) rs.getObject(13);
                    m.forfeitedBy = forfeiter == null ? null : forfeiter == m.hostId ? 0 : 1;
                    m.createdAt = rs.getTimestamp(14).toInstant();
                    m.gauntletId = (Long) rs.getObject(15);
                    return m;
                })
                .optional().orElseThrow(Matches::notFound);
    }

    private void save(M m) {
        Long forfeiter = m.forfeitedBy == null ? null : m.forfeitedBy == 0 ? m.hostId : m.guestId;
        db.sql("""
                        update duel_match set guest_id = ?, guest_deck = ?, status = ?, host_wins = ?, guest_wins = ?,
                               decision = ?::jsonb, duel_id = ?, forfeited_by = ?, updated_at = now()
                        where id = ?""")
                .params(m.guestId, m.guestDeck, m.status, m.hostWins, m.guestWins,
                        m.decision == null ? null : json.writeValueAsString(m.decision), m.duelId, forfeiter, m.id)
                .update();
    }

    private static Integer seat(M m, long userId) {
        if (m.hostId == userId) return 0;
        if (m.guestId != null && m.guestId == userId) return 1;
        return null;
    }

    /** The user's player in the match; 404 for anyone else. */
    private static int player(M m, CurrentUser user) {
        Integer you = seat(m, user.userId());
        if (you == null) throw notFound();
        return you;
    }

    private static void check(Settings s) {
        range("Life Points", s.startingLp(), 1, MAX_LP);
        range("The starting hand", s.startingHand(), 0, MAX_HAND);
        range("Cards drawn per turn", s.drawPerTurn(), 0, MAX_DRAW);
        if (s.bestOf() != 1 && s.bestOf() != 3) throw bad("A match is best of 1 or 3");
        range("The Master Rule", s.masterRule(), 1, DuelSpec.Ruleset.CURRENT_MASTER_RULE);
        if (s.turnSeconds() != null && (s.turnSeconds() < MIN_TURN_SECONDS || s.turnSeconds() > MAX_TURN_SECONDS))
            throw bad("The turn clock is " + MIN_TURN_SECONDS + " seconds to " + MAX_TURN_SECONDS / 60 + " minutes");
    }

    private static void range(String what, Integer value, int min, int max) {
        if (value != null && (value < min || value > max)) throw bad(what + " must be " + min + " to " + max);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such match");
    }
}
