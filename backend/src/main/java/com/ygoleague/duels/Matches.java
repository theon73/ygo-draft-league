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
import com.ygoleague.deck.DeckService;
import com.ygoleague.deck.SeasonDecks;
import com.ygoleague.league.InviteCodes;
import com.ygoleague.season.schedule.ResultService;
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
 * <b>League matches</b> (YGO-192; Theo, 2026-12-15): either player of a league match starts it from the schedule; the
 * match is reserved for the other, who joins with a deck of their choice. Both decks must pass the league's deck check
 * (roster, pool, limits) when chosen and again before every game, since a trade can change a roster mid-match. The
 * league's rules set the length (best of, or every game played) and the Master Rule. Games may be played in separate
 * sittings; when the match is decided its result is recorded in the league, final at once
 * ({@link ResultService#recordPlayed}).
 * <p>
 * <b>Replaying a game</b> (YGO-192): either player may ask to replay the game being played, or the last one if it
 * counted (a disconnect, a crash, a misclick both agree on); if the other accepts, the game is void (it doesn't count,
 * and a game in progress is stopped) and the next one's first player is decided afresh. A league match the replayed
 * game had decided is reopened and its result withdrawn. Not in Gauntlet duels, whose games are recorded as they end.
 * <p>
 * Statuses: OPEN (waiting for a guest; with {@code guest_id} set, a challenge waiting for that player), DECIDING (who goes first in the next game), PLAYING (a game is on: {@code
 * duel_id}), FINISHED, CANCELLED (the host closed the lobby before anyone joined, or the challenged player declined:
 * {@code forfeited_by} is then the guest).
 * <p>
 * <b>Old matches close on their own</b> (YGO-205; Theo, 2026-12-15), so open lists don't fill with matches nobody will
 * play: a lobby or challenge nobody accepted in {@link #OPEN_DAYS} days is closed (CANCELLED), and a match with no game
 * for {@link #IDLE_DAYS} days is closed between games (FINISHED with no winner; its games and replays stay, and in a
 * Gauntlet the games played count as recorded). Both players are told. A league match never expires: its result belongs
 * to the league. {@code expired_at} marks a match closed this way ({@link MatchSweeper} runs {@link #expire}).
 */
@Service
public class Matches {

    /** Open lobbies a user may have at once. */
    static final int MAX_OPEN = 10;
    /** YGO-205: days a lobby or challenge waits for someone to accept, and days a match may go without a game. */
    static final int OPEN_DAYS = 1, IDLE_DAYS = 7;   // Theo, 2026-12-16
    /**
     * The matches that have gone stale (YGO-205): open for {@link #OPEN_DAYS} days, or between games with nothing done
     * for {@link #IDLE_DAYS} days (a game ending, a hand played, a deck changed all count). Never a league match's.
     */
    private static final String STALE = """
            season_match_id is null and ((status = 'OPEN' and created_at < now() - make_interval(days => %d))
                                         or (status = 'DECIDING' and updated_at < now() - make_interval(days => %d)))"""
            .formatted(OPEN_DAYS, IDLE_DAYS);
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
    /**
     * {@code playAll} (YGO-192, from a league's rules): every game of the best-of is played, rather than stopping at a
     * majority; missing reads as false.
     */
    public record Settings(Long banList, Integer startingLp, Integer startingHand, Integer drawPerTurn, Integer bestOf,
                           Integer turnSeconds, Method firstTurn, Integer masterRule, Boolean playAll) {
        public Settings {
            playAll = Boolean.TRUE.equals(playAll);
            bestOf = bestOf == null ? 1 : bestOf;
            masterRule = masterRule == null ? DuelSpec.Ruleset.CURRENT_MASTER_RULE : masterRule;
            firstTurn = firstTurn == null || firstTurn == Method.CHOICE ? Method.RPS : firstTurn;
        }

        int winsNeeded() {
            return bestOf / 2 + 1;
        }

        /** The match is decided: someone has a majority, or with every game played, all have been. */
        boolean over(int hostWins, int guestWins) {
            return playAll ? hostWins + guestWins >= bestOf : hostWins >= winsNeeded() || guestWins >= winsNeeded();
        }

        static Settings defaults() {
            return new Settings(null, null, null, null, null, null, null, null, null);
        }
    }

    public record CreateRequest(String deck, Settings settings) {}

    /** A Gauntlet duel: the Gauntlet's and the opponent's player's public ids, and the match's rules. */
    public record ChallengeRequest(String gauntlet, String opponent, Settings settings) {}

    /** The Gauntlet a match is played in. */
    public record GauntletRef(String id, String name) {}

    public record JoinRequest(String deck) {}

    /** Starting a league match (YGO-192): your deck, and the turn clock and first-turn method (the rest is the league's). */
    public record LeagueRequest(String deck, Integer turnSeconds, Method firstTurn) {}

    /** The league match a match plays (YGO-192): ids for its schedule's link, the league's name and the match's week or round. */
    public record LeagueRef(String leagueId, String seasonId, String matchId, String league, String where) {}

    /** A player's request to replay a game (YGO-192): who asked (0 the host, 1 the guest), and the game's duel. */
    public record ReplayRequest(int by, UUID duel) {}

    public record AnswerRequest(Boolean accept) {}

    public record PlayRequest(Hand hand) {}

    public record CallRequest(Boolean heads) {}

    public record ChooseRequest(Boolean goFirst) {}

    public record InviteRequest(String userId) {}

    /**
     * {@code joinInstead}: the invite wasn't sent because the person already invited you to an open lobby of theirs
     * (YGO-260, two people inviting each other at once): its code, to join that one instead. Null when it was sent.
     */
    public record InviteResult(String joinInstead) {}

    /** {@code team}: in a league match, the player's roster name in that league (YGO-260); else null. */
    public record Person(String userId, String name, Long avatarPasscode, String team) {}

    /**
     * A game of the match: its duel, and once over, the winner (0 the host, 1 the guest, null a draw) and how.
     * {@code replayed}: both players agreed to replay it, so it doesn't count (YGO-192).
     */
    public record Game(UUID duelId, String status, Integer winner, DuelResult.Reason reason, boolean replayed) {}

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
     * {@code league}: the league match it plays (YGO-192). {@code replay}: a request to replay a game, waiting for an
     * answer. {@code canReplay}: a game can be asked to be replayed now. {@code yourDeckId}: your deck (as decks are
     * chosen; a Gauntlet player in a Gauntlet duel), for changing it between games. {@code expired} (YGO-205): closed
     * because nobody accepted it in time (CANCELLED) or no game was played for too long (FINISHED, no winner).
     * {@code gameDeletedBy} (YGO-269): the player who deleted its unfinished game, which closed it (expired too).
     */
    public record View(String code, String status, Person host, Person guest, Integer you, Settings settings,
                       String banListName, String yourDeck, int hostWins, int guestWins, DecisionView decision,
                       UUID duelId, List<Game> games, Integer winner, Integer forfeitedBy, Instant createdAt,
                       GauntletRef gauntlet, boolean challenge, boolean declined, String rematch, LeagueRef league,
                       ReplayRequest replay, boolean canReplay, String yourDeckId, boolean expired,
                       Integer gameDeletedBy) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final Practice practice;
    private final Duels duels;
    private final DuelServiceClient service;
    private final Friends friends;
    private final Inbox inbox;
    private final JsonMapper json;
    private final GauntletResults results;
    private final ResultService leagueResults;
    private final SeasonDecks seasonDecks;
    private final DeckService decks;

    public Matches(JdbcClient db, PublicIds ids, Practice practice, Duels duels, DuelServiceClient service, Friends friends,
                   Inbox inbox, JsonMapper json, GauntletResults results, ResultService leagueResults, SeasonDecks seasonDecks,
                   DeckService decks) {
        this.results = results;
        this.leagueResults = leagueResults;
        this.seasonDecks = seasonDecks;
        this.decks = decks;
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
    public List<View> mine(CurrentUser user) {
        return mine(user, false);
    }

    /**
     * {@link #mine(CurrentUser)}, or with {@code openOnly} just the unfinished ones (YGO-271: Player Duel lists only
     * those, and the list came back slowly with 30 matches built one by one). Only a match with a game in progress is
     * brought up to date (the duel service asked whether it ended) under its lock; the others are read as they are,
     * since nothing changes them without a player's move.
     */
    @Transactional
    public List<View> mine(CurrentUser user, boolean openOnly) {
        List<String> codes = db.sql("""
                        select code from duel_match where (host_id = :me or guest_id = :me) and status <> 'CANCELLED'
                          and (not :open or status in ('OPEN', 'DECIDING', 'PLAYING'))
                        order by created_at desc limit 30""")
                .param("me", user.userId()).param("open", openOnly).query(String.class).list();
        List<View> out = new ArrayList<>();
        for (String code : codes) {
            M m = load(code, false);
            View v = "PLAYING".equals(m.status) ? view(code, user) : view(m, seat(m, user.userId()));
            // A game that turned out to have ended can finish its match as it's brought up to date.
            if (!openOnly || !"FINISHED".equals(v.status())) out.add(v);
        }
        return out;
    }

    /**
     * A match by its lobby code, brought up to date (a game that ended is counted). 404 for an unknown code. Anyone
     * signed in with the link sees it (YGO-193, Theo: anyone with the link can watch): someone not in it ({@code you}
     * null) as a spectator, who sees no deck, and no rock-paper-scissors hand until both are shown. Only the player a
     * challenge is for can accept it ({@link #join}).
     */
    @Transactional
    public View view(String code, CurrentUser user) {
        M m = refresh(lock(code));
        return view(m, seat(m, user.userId()));
    }

    /**
     * A spectator's connection to a game of the match (YGO-193): anyone signed in with the link, players included. 404
     * unless {@code duelId} is one of the match's games.
     */
    @Transactional(readOnly = true)
    public Duels.Connection watch(String code, UUID duelId, CurrentUser user) {
        boolean game = db.sql("""
                        select count(*) from player_duel d join duel_match m on m.id = d.match_id
                        where m.code = ? and d.duel_id = ?""")
                .params(code, duelId).query(Integer.class).single() > 0;
        if (!game) throw notFound();
        return duels.watch(duelId);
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

    /** The codes of matches gone stale (YGO-205), oldest first, for {@link MatchSweeper} to {@link #expire}. */
    @Transactional(readOnly = true)
    public List<String> stale() {
        return db.sql("select code from duel_match where " + STALE + " order by updated_at").query(String.class).list();
    }

    /**
     * Closes a match gone stale (YGO-205), checked again under its lock (someone may have just joined or played): an open
     * lobby or challenge is cancelled, a match between games finished with no winner. Both players are told. False if it
     * wasn't stale after all.
     */
    @Transactional
    public boolean expire(String code) {
        M m = lock(code);
        boolean stale = db.sql("select exists (select 1 from duel_match where id = ? and " + STALE + ")")
                .param(m.id).query(Boolean.class).single();
        if (!stale) return false;
        boolean open = "OPEN".equals(m.status);
        m.status = open ? "CANCELLED" : "FINISHED";
        m.replay = null;
        m.expired = true;
        save(m);
        db.sql("update duel_match set expired_at = now() where id = ?").param(m.id).update();
        String where = m.gauntletId != null ? gauntletName(m.gauntletId) + ": " : "";
        if (open && m.guestId == null) {
            inbox.send(m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, null, "Your duel lobby closed",
                    "Nobody joined it within " + days(OPEN_DAYS) + ".", link(m)));
        } else if (open) {
            String host = name(m.hostId), guest = name(m.guestId);
            inbox.send(m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, null, "Your challenge to " + guest + " closed",
                    where + guest + " didn't accept it within " + days(OPEN_DAYS) + ".", link(m)));
            inbox.send(m.guestId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, null, host + "'s challenge closed",
                    where + "You didn't accept it within " + days(OPEN_DAYS) + ".", link(m)));
        } else {
            String host = name(m.hostId), guest = name(m.guestId);
            boolean played = m.hostWins + m.guestWins > 0;
            String detail = where + "No game in " + days(IDLE_DAYS) + (played ? "; it stopped at " + host + " " + m.hostWins + ", "
                    + guest + " " + m.guestWins + (m.gauntletId != null ? " (those games count in the Gauntlet)" : "") : "") + ".";
            inbox.send(m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, null, "Your match with " + guest + " closed", detail, link(m)));
            inbox.send(m.guestId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, null, "Your match with " + host + " closed", detail, link(m)));
        }
        return true;
    }

    /** People you can invite: your friends, then people you share a Gauntlet or league with. */
    @Transactional
    public List<Person> people(CurrentUser user) {
        Friends.FriendsView f = friends.view(user);
        List<Person> out = new ArrayList<>();
        for (Friends.Person p : f.friends()) out.add(new Person(p.userId(), p.name(), p.avatarPasscode(), null));
        for (Friends.Suggestion s : f.suggestions()) out.add(new Person(s.userId(), s.name(), s.avatarPasscode(), null));
        return out;
    }

    // ---- the lobby

    /** A new lobby, hosted by the user with their deck {@code deck}. 400 for rules out of range or a deck that can't play. */
    @Transactional
    public View create(CreateRequest req, CurrentUser user) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        if (req == null || req.deck() == null) throw bad("Choose a deck");
        Settings s = req.settings() == null ? Settings.defaults() : req.settings();
        if (s.playAll()) throw bad("Every game played is for league matches");
        check(s);
        practice.personDeck(user.userId(), req.deck(), s.banList(), "Your");
        return view(open(user.userId(), req.deck(), null, null, s, null, null, null), user);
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
        Settings asked = req.settings() == null ? Settings.defaults() : req.settings();
        Settings s = new Settings(null, null, null, null, asked.bestOf(), asked.turnSeconds(), asked.firstTurn(), asked.masterRule(), null);
        check(s);
        // Crossed challenges (YGO-260): if they challenged you first, in this Gauntlet, you land in theirs (under its
        // rules) rather than in a second match. The pair's lock makes two challenges sent at the same moment line up.
        lockPair(user.userId(), p.opponentUserId());
        String crossed = db.sql("select code from duel_match where host_id = ? and guest_id = ? and gauntlet_id = ? and status = 'OPEN' and not ("
                        + STALE + ") order by id desc limit 1")
                .params(p.opponentUserId(), user.userId(), p.gauntletId()).query(String.class).optional().orElse(null);
        if (crossed != null) return view(crossed, user);
        String mine = ids.encode(PublicIdType.GAUNTLET_PLAYER, p.me()), theirs = ids.encode(PublicIdType.GAUNTLET_PLAYER, p.opponent());
        practice.personDeck(user.userId(), mine, null, "Your");
        String code = open(user.userId(), mine, p.opponentUserId(), theirs, s, p.gauntletId(), null, null);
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
        if (m.seasonMatchId != null) throw conflict("A league match is played once");
        String existing = rematchOf(m.id);
        if (existing != null) return view(existing, user);
        if (m.gauntletId != null) requireGauntlet(m);
        long other = you == 0 ? m.guestId : m.hostId;
        String again = open(user.userId(), you == 0 ? m.hostDeck : m.guestDeck, other, you == 0 ? m.guestDeck : m.hostDeck,
                m.settings, m.gauntletId, m.id, null);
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

    /**
     * Plays a league match on the site (YGO-192): the match already started for it (by either player), or a new one,
     * hosted by the caller with their deck and reserved for their opponent, who joins with a deck of theirs. The league
     * sets the length and the Master Rule; the caller sets the turn clock and how the first player is decided. 403 / 409
     * when the match can't be played (see {@link ResultService#playable}); 400 for a deck that fails the league's check.
     */
    @Transactional
    public View league(String leagueId, String seasonId, String matchId, LeagueRequest req, CurrentUser user) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        ResultService.SiteMatch site = leagueResults.playable(leagueId, seasonId, matchId, user);
        // One match per league match: lock the league match so two players starting at once land in the same one.
        db.sql("select id from season_match where id = ? for update").param(site.id()).query(Long.class).single();
        String existing = liveFor(site.id());
        if (existing != null) return view(existing, user);
        if (req == null || req.deck() == null) throw bad("Choose a deck");
        Settings s = new Settings(null, null, null, null, site.bestOf(), req.turnSeconds(), req.firstTurn(), site.masterRule(),
                site.playAll());
        check(s, true);
        leagueDeck(site.seasonId(), user.userId(), req.deck(), "Your");
        practice.personDeck(user.userId(), req.deck(), null, "Your");
        long opponent = site.opponentOf(user.userId());
        String code = open(user.userId(), req.deck(), opponent, null, s, null, null, site.id());
        inbox.send(opponent, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(),
                user.displayName() + " wants to play your league match", site.league() + ", " + site.where() + ": " + describe(s),
                "/duels/match/" + code));
        return view(code, user);
    }

    /**
     * Your deck against a league match's deck check, as the play form shows it while you choose (YGO-192): the problems,
     * empty when it passes. The same check {@link #league} and every game's start make.
     */
    @Transactional(readOnly = true)
    public List<String> leagueCheck(String leagueId, String seasonId, String matchId, String deck, CurrentUser user) {
        ResultService.SiteMatch site = leagueResults.playable(leagueId, seasonId, matchId, user);
        var rules = seasonDecks.rulesFor(site.seasonId(), user.userId()).orElseThrow(Matches::notFound);
        return decks.seasonCheck(user.userId(), deck, rules)
                .map(ps -> ps.stream().map(com.ygoleague.deck.DeckCheck.Problem::message).toList())
                .orElse(List.of("Choose one of your editor decks: a league game is played with a deck built for the league"));
    }

    /** The code of the unfinished match playing a league match, if there is one. */
    private String liveFor(long seasonMatchId) {
        return db.sql("select code from duel_match where season_match_id = ? and status in ('OPEN', 'DECIDING', 'PLAYING')")
                .param(seasonMatchId).query(String.class).optional().orElse(null);
    }

    /** 400 unless the user's deck passes the league's deck check as they play in it (their roster, the pool, the limits). */
    private void leagueDeck(long seasonId, long userId, String deckId, String whose) {
        var rules = seasonDecks.rulesFor(seasonId, userId).orElseThrow(() -> conflict("Both players must still be in the league"));
        List<com.ygoleague.deck.DeckCheck.Problem> problems = decks.seasonCheck(userId, deckId, rules)
                .orElseThrow(() -> bad(("Your".equals(whose) ? "Choose one of your editor decks" : whose + " deck is gone")
                        + ": a league game is played with a deck built for the league"));
        if (!problems.isEmpty()) {
            List<String> lines = problems.stream().map(com.ygoleague.deck.DeckCheck.Problem::message).limit(5).toList();
            throw bad(whose + " deck doesn't pass the league's deck check: " + String.join("; ", lines)
                    + (problems.size() > lines.size() ? "; and " + (problems.size() - lines.size()) + " more" : ""));
        }
    }

    /** A new OPEN match: a lobby ({@code guest} null), or a challenge reserved for {@code guest} and their deck. */
    private String open(long host, String hostDeck, Long guest, String guestDeck, Settings s, Long gauntletId, Long rematchOf,
                        Long seasonMatchId) {
        int open = db.sql("select count(*) from duel_match where host_id = ? and status = 'OPEN'")
                .param(host).query(Integer.class).single();
        if (open >= MAX_OPEN) throw conflict("You have " + open + " open lobbies or challenges. Close one before opening another.");
        String code = InviteCodes.next();
        db.sql("""
                        insert into duel_match (code, host_id, host_deck, guest_id, guest_deck, settings, gauntlet_id, rematch_of,
                                                season_match_id)
                        values (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)""")
                .params(code, host, hostDeck, guest, guestDeck, json.writeValueAsString(s), gauntletId, rematchOf, seasonMatchId).update();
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
        if (m.seasonMatchId != null) {
            // A league match: the guest chooses their deck, which must pass the league's check.
            requireLeague(m);
            if (req == null || req.deck() == null) throw bad("Choose a deck");
            leagueDeck(leagueSeason(m), user.userId(), req.deck(), "Your");
            practice.personDeck(user.userId(), req.deck(), null, "Your");
            m.guestDeck = req.deck();
        } else if (challenge) {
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

    /**
     * Changes your deck between games (YGO-192): any deck of yours that could start the match, checked the same way (the
     * league's deck check in a league match, the match's ban list otherwise). Not in a Gauntlet duel, whose decks are the
     * Gauntlet's. Your opponent isn't told, as with side-decking; edits to the deck you have count anyway, since every
     * game loads the deck as it is then.
     */
    @Transactional
    public View changeDeck(String code, JoinRequest req, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (m.gauntletId != null) throw bad("A Gauntlet duel is played with your Gauntlet deck");
        if (!"DECIDING".equals(m.status)) throw conflict("You can change your deck between games");
        if (req == null || req.deck() == null) throw bad("Choose a deck");
        if (m.seasonMatchId != null) {
            requireLeague(m);
            leagueDeck(leagueSeason(m), user.userId(), req.deck(), "Your");
            practice.personDeck(user.userId(), req.deck(), null, "Your");
        } else {
            practice.personDeck(user.userId(), req.deck(), m.settings.banList(), "Your");
        }
        if (you == 0) m.hostDeck = req.deck();
        else m.guestDeck = req.deck();
        save(m);
        return view(m, you);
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

    /**
     * Invites someone to an open lobby of yours: a friend, or someone you share a Gauntlet or league with. If they've
     * already invited you to an open lobby of theirs (YGO-260), nothing is sent and you're pointed at theirs.
     */
    @Transactional
    public InviteResult invite(String code, InviteRequest req, CurrentUser user) {
        M m = lock(code);
        if (m.hostId != user.userId()) throw notFound();
        if (!"OPEN".equals(m.status)) throw conflict("This lobby is no longer open");
        if (m.guestId != null) throw conflict("This challenge is for " + name(m.guestId) + " only");
        String target = req == null ? null : req.userId();
        if (target == null || people(user).stream().noneMatch(p -> p.userId().equals(target)))
            throw bad("You can invite your friends and people you share a Gauntlet or league with");
        long to = ids.decode(PublicIdType.USER, target).orElseThrow(Matches::notFound);
        lockPair(user.userId(), to);
        // An invite is only a notification, so theirs is found by its link.
        String theirs = db.sql("""
                        select code from duel_match m where host_id = ? and guest_id is null and status = 'OPEN' and not (%s)
                        and exists (select 1 from notification n where n.user_id = ? and n.actor_id = m.host_id
                                    and n.kind = 'DUEL_INVITE' and n.link = '/duels/match/' || m.code)
                        order by id desc limit 1""".formatted(STALE))
                .params(to, user.userId()).query(String.class).optional().orElse(null);
        if (theirs != null) return new InviteResult(theirs);
        inbox.send(to, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(), user.displayName() + " challenged you to a duel",
                describe(m.settings), link(m)));
        return new InviteResult(null);
    }

    /**
     * Serialises challenges and invites between two people (two sent at the same moment would otherwise both be made):
     * a transaction advisory lock on the pair, released at commit. The same key as {@code Friends}' pair lock, which
     * only means the two wait for each other.
     */
    private void lockPair(long a, long b) {
        db.sql("select pg_advisory_xact_lock(cast(? as int), cast(? as int))")
                .params((int) Math.min(a, b), (int) Math.max(a, b)).query((rs, n) -> 1).single();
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

    /** What deleting a game left (YGO-269): the match, closed, or null when it had no other game and went with it. */
    public record Deleted(View match) {}

    /**
     * Deletes the unfinished game of a casual match (YGO-269; Theo, 2026-12-26: games left on turn 1 for another lobby
     * filled the unfinished duels cap). Either player may, on their own: the game goes for both and counts for nothing,
     * and its moves are erased. A match with no other game goes with it; one with games played before closes with no
     * winner (those games and their replays stay). The other player is told. Not in a Gauntlet or league match, where
     * every game counts: concede it instead.
     */
    @Transactional
    public Deleted deleteGame(String code, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (m.gauntletId != null || m.seasonMatchId != null)
            throw conflict("Every game of a " + (m.gauntletId != null ? "Gauntlet" : "league") + " match counts: concede it from the duel instead");
        if (!"PLAYING".equals(m.status) || m.duelId == null) throw conflict("There's no unfinished game to delete");
        UUID game = m.duelId;
        boolean others = db.sql("select exists (select 1 from player_duel where match_id = ? and duel_id <> ?)")
                .params(m.id, game).query(Boolean.class).single();
        db.sql("delete from player_duel where duel_id = ?").param(game).update();
        long otherId = you == 0 ? m.guestId : m.hostId;
        View left = null;
        if (others) {
            m.status = "FINISHED";
            m.duelId = null;
            m.decision = null;
            m.replay = null;
            m.expired = true;   // closed with no winner, as an idle match closes (its list shows "Closed")
            m.gameDeletedBy = you;
            save(m);
            db.sql("update duel_match set expired_at = now(), game_deleted_by = ? where id = ?").params(user.userId(), m.id).update();
            left = view(m, you);
        } else {
            db.sql("delete from duel_match where id = ?").param(m.id).update();
        }
        inbox.send(otherId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(), user.displayName() + " deleted your unfinished game",
                others ? "It doesn't count. The match is closed; the games before it stay." : "It doesn't count.",
                others ? link(m) : "/duels/players"));
        // Last, so a duel service that can't be reached undoes it all.
        service.delete(game);
        return new Deleted(left);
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
        m.replay = null;
        save(m);
        // In a Gauntlet, the games the opponent still needed count as theirs (walkovers): no dodging a loss.
        if (m.gauntletId != null) {
            int needed = m.settings.winsNeeded() - (you == 0 ? m.guestWins : m.hostWins);
            for (int i = 0; i < needed; i++) recordGauntletGame(m, 1 - you, null, true);
        }
        // In a league, the same (YGO-192): the games the opponent still needed, or every game left when all are played.
        if (m.seasonMatchId != null) {
            int needed = m.settings.playAll() ? m.settings.bestOf() - m.hostWins - m.guestWins
                    : m.settings.winsNeeded() - (you == 0 ? m.guestWins : m.hostWins);
            recordLeague(m, you == 0 ? 0 : Math.max(needed, 0), you == 0 ? Math.max(needed, 0) : 0);
        }
        return view(m, you);
    }

    // ---- games

    /**
     * The first player is decided: the game starts, both decks checked again (an editor deck may have changed, or in a
     * league, a roster).
     */
    private void startGame(M m, CurrentUser user) {
        String hostName = name(m.hostId), guestName = name(m.guestId);
        boolean host = m.hostId == user.userId();
        if (m.seasonMatchId != null) {
            requireLeague(m);
            long season = leagueSeason(m);
            leagueDeck(season, m.hostId, m.hostDeck, host ? "Your" : hostName + "'s");
            leagueDeck(season, m.guestId, m.guestDeck, host ? guestName + "'s" : "Your");
        }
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
        m.replay = null;   // a request about the last game lapses once the next one starts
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
        if (m.settings.over(m.hostWins, m.guestWins)) {
            m.status = "FINISHED";
            if (m.seasonMatchId != null) recordLeague(m, 0, 0);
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

    /**
     * Records a league match's result (YGO-192): the games each won, plus {@code hostExtra} / {@code guestExtra} games
     * a forfeit gave away. Skipped when the league has a final result already (see {@link ResultService#recordPlayed}).
     */
    private void recordLeague(M m, int hostExtra, int guestExtra) {
        leagueResults.recordPlayed(m.seasonMatchId, m.id, m.hostId,
                java.util.Map.of(m.hostId, m.hostWins + hostExtra, m.guestId, m.guestWins + guestExtra));
    }

    /** 409 unless the match's league match can still be played (no final result, the league under way). */
    private void requireLeague(M m) {
        if (leagueResults.siteMatch(m.seasonMatchId).isEmpty())
            throw conflict("This league match can't be played any more: it has a final result, or the league has moved on");
        boolean decided = db.sql("""
                        select exists (select 1 from match_report where match_id = ? and status = 'CONFIRMED'
                                       and duel_match_id is distinct from ?)""")
                .params(m.seasonMatchId, m.id).query(Boolean.class).single();
        if (decided) throw conflict("This league match's result is final: it was reported or entered meanwhile");
    }

    private long leagueSeason(M m) {
        return db.sql("select season_id from season_match where id = ?").param(m.seasonMatchId).query(Long.class).single();
    }

    // ---- replaying a game (YGO-192)

    /**
     * Asks to replay a game: the one being played, or the last one if it counted. The opponent accepts or declines
     * ({@link #answerReplay}). 409 when there's no such game, or in a Gauntlet duel.
     */
    @Transactional
    public View askReplay(String code, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        UUID game = replayable(m);
        if (game == null) throw conflict(m.gauntletId != null
                ? "Gauntlet games count as they end, so they can't be replayed" : "There's no game to replay now");
        if (m.replay != null && m.replay.duel().equals(game)) throw conflict(m.replay.by() == you
                ? "You've asked already: waiting for your opponent" : "Your opponent asked already: answer them");
        m.replay = new ReplayRequest(you, game);
        save(m);
        inbox.send(you == 0 ? m.guestId : m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(),
                user.displayName() + " asks to replay a game", "If you both agree, the game doesn't count and is played again.", link(m)));
        return view(m, you);
    }

    /**
     * Answers the opponent's request to replay a game. Accepted, the game is void: a game being played is stopped, a
     * finished one no longer counts (and a league result it decided is withdrawn); the next game's first player is
     * decided afresh. Declined, nothing changes.
     */
    @Transactional
    public View answerReplay(String code, AnswerRequest req, CurrentUser user) {
        M m = refresh(lock(code));
        int you = player(m, user);
        if (req == null || req.accept() == null) throw bad("Accept or decline");
        if (m.replay == null) throw conflict("There's no request to replay a game");
        if (m.replay.by() == you) throw conflict("Your opponent answers your request");
        UUID game = m.replay.duel();
        m.replay = null;
        if (!req.accept()) {
            save(m);
            inbox.send(you == 0 ? m.guestId : m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(),
                    user.displayName() + " declined to replay the game", null, link(m)));
            return view(m, you);
        }
        if (!game.equals(replayable(m))) {
            save(m);
            throw conflict("That game can't be replayed any more: another game has started");
        }
        boolean playing = "PLAYING".equals(m.status);
        if (!playing) {
            Integer winner = gameWinner(game);
            if (winner != null && winner == 0) m.hostWins--;
            else if (winner != null) m.guestWins--;
            if ("FINISHED".equals(m.status) && m.seasonMatchId != null) leagueResults.withdrawPlayed(m.seasonMatchId, m.id);
        }
        db.sql("update player_duel set replayed = true" + (playing ? ", status = 'VOID'" : "") + " where duel_id = ?")
                .param(game).update();
        m.status = "DECIDING";
        m.duelId = null;
        m.decision = fresh(m.settings);
        save(m);
        // Last, so a duel service that can't be reached undoes it all: the game being played is stopped and erased.
        if (playing) service.delete(game);
        inbox.send(you == 0 ? m.guestId : m.hostId, Inbox.Note.of(Inbox.Kind.DUEL_INVITE, user.userId(),
                user.displayName() + " agreed to replay the game", "It doesn't count: decide who goes first and play it again.", link(m)));
        return view(m, you);
    }

    /**
     * The game that can be asked to be replayed now: the one being played, or the last one if it counted and nothing
     * came after it (a forfeit isn't a game). Null in a Gauntlet duel, whose games are recorded as they end.
     */
    private UUID replayable(M m) {
        if (m.gauntletId != null || m.guestId == null || m.expired) return null;
        if ("PLAYING".equals(m.status)) return m.duelId;
        if (!"DECIDING".equals(m.status) && !"FINISHED".equals(m.status)) return null;
        if (m.forfeitedBy != null) return null;
        return db.sql("""
                        select duel_id from player_duel where match_id = ? and player = 0 and not replayed
                        order by created_at desc limit 1""")
                .param(m.id).query(UUID.class).optional()
                .filter(g -> gameWinner(g) != null)
                .orElse(null);
    }

    /** A finished game's winner (0 the host, 1 the guest); null for a draw, a void game or one still being played. */
    private Integer gameWinner(UUID game) {
        String result = db.sql("select result::text from player_duel where duel_id = ? and player = 0 and status = 'FINISHED'")
                .param(game).query(String.class).optional().orElse(null);
        return result == null ? null : json.readValue(result, DuelResult.class).winner();
    }

    /** How the first player is decided when no loser chooses: rock-paper-scissors, or a coin toss. */
    private static Decision fresh(Settings s) {
        return s.firstTurn() == Method.COIN ? Decision.coin() : Decision.rps();
    }

    // ---- views

    private View view(M m, Integer you) {
        List<Game> games = db.sql("""
                        select duel_id, status, result::text, replayed from player_duel where match_id = ? and player = 0
                        order by created_at""")
                .param(m.id)
                .query((rs, n) -> {
                    DuelResult r = rs.getString(3) == null ? null : json.readValue(rs.getString(3), DuelResult.class);
                    return new Game(rs.getObject(1, UUID.class), rs.getString(2), r == null ? null : r.winner(),
                            r == null ? null : r.reason(), rs.getBoolean(4));
                }).list();
        String banListName = m.settings.banList() == null ? null
                : db.sql("select name from ban_list where id = ?").param(m.settings.banList()).query(String.class).optional().orElse(null);
        String yourDeck = you == null ? null
                : you == 0 ? practice.deckLabel(m.hostId, m.hostDeck) : practice.deckLabel(m.guestId, m.guestDeck);
        Integer winner = null;
        if ("FINISHED".equals(m.status) && !m.expired) {
            winner = m.forfeitedBy != null ? 1 - m.forfeitedBy : m.hostWins > m.guestWins ? 0 : 1;
        }
        GauntletRef gauntlet = m.gauntletId == null ? null
                : new GauntletRef(ids.encode(PublicIdType.GAUNTLET, m.gauntletId), gauntletName(m.gauntletId));
        boolean declined = "CANCELLED".equals(m.status) && m.forfeitedBy != null;
        LeagueRef league = m.seasonMatchId == null ? null : leagueRef(m.seasonMatchId);
        return new View(m.code, m.status, person(m.hostId, m.seasonMatchId), m.guestId == null ? null : person(m.guestId, m.seasonMatchId), you, m.settings,
                banListName, yourDeck, m.hostWins, m.guestWins, decisionView(m.decision, you), m.duelId, games, winner,
                declined ? null : m.forfeitedBy, m.createdAt, gauntlet, "OPEN".equals(m.status) && m.guestId != null, declined,
                "FINISHED".equals(m.status) ? rematchOf(m.id) : null, league, m.replay,
                you != null && replayable(m) != null, you == null ? null : you == 0 ? m.hostDeck : m.guestDeck, m.expired,
                m.gameDeletedBy);
    }

    /** The league match's ids and labels, for the match page's link back to the schedule. */
    private LeagueRef leagueRef(long seasonMatchId) {
        return db.sql("""
                        select s.league_id, s.id, m.week, m.label, g.name, s.name from season_match m join season s on s.id = m.season_id
                        join league g on g.id = s.league_id where m.id = ?""")
                .param(seasonMatchId)
                .query((rs, n) -> new LeagueRef(ids.encode(PublicIdType.LEAGUE, rs.getLong(1)), ids.encode(PublicIdType.SEASON, rs.getLong(2)),
                        ids.encode(PublicIdType.MATCH, seasonMatchId), rs.getString(5),
                        rs.getString(4) != null ? rs.getString(4) : "Week " + rs.getInt(3)))
                .single();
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

    private Person person(long userId, Long seasonMatchId) {
        return db.sql("""
                        select u.display_name, u.avatar_passcode,
                               (select sp.team_name from season_match sm
                                join season_player sp on sp.id in (sm.player_a_id, sm.player_b_id)
                                join league_member lm on lm.id = sp.league_member_id
                                where sm.id = ? and lm.user_id = u.id)
                        from app_user u where u.id = ?""").params(seasonMatchId, userId)
                .query((rs, n) -> new Person(ids.encode(PublicIdType.USER, userId), rs.getString(1), (Long) rs.getObject(2), rs.getString(3)))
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

    /** "a day", "7 days". */
    private static String days(int n) {
        return n == 1 ? "a day" : n + " days";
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
        Long seasonMatchId;
        ReplayRequest replay;
        boolean expired;
        Integer gameDeletedBy;
    }

    private M lock(String code) {
        return load(code, true);
    }

    /** A match by its code; {@code forUpdate}: locked until the transaction ends, for a change. */
    private M load(String code, boolean forUpdate) {
        return db.sql("""
                        select id, code, host_id, guest_id, host_deck, guest_deck, settings::text, status, host_wins, guest_wins,
                               decision::text, duel_id, forfeited_by, created_at, gauntlet_id, season_match_id, replay_request::text,
                               expired_at is not null, game_deleted_by
                        from duel_match where code = ?""" + (forUpdate ? " for update" : ""))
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
                    m.seasonMatchId = (Long) rs.getObject(16);
                    m.replay = rs.getString(17) == null ? null : json.readValue(rs.getString(17), ReplayRequest.class);
                    m.expired = rs.getBoolean(18);
                    Long deleter = (Long) rs.getObject(19);
                    m.gameDeletedBy = deleter == null ? null : deleter == m.hostId ? 0 : 1;
                    return m;
                })
                .optional().orElseThrow(Matches::notFound);
    }

    private void save(M m) {
        Long forfeiter = m.forfeitedBy == null ? null : m.forfeitedBy == 0 ? m.hostId : m.guestId;
        db.sql("""
                        update duel_match set guest_id = ?, guest_deck = ?, status = ?, host_wins = ?, guest_wins = ?,
                               decision = ?::jsonb, duel_id = ?, forfeited_by = ?, replay_request = ?::jsonb, updated_at = now()
                        where id = ?""")
                .params(m.guestId, m.guestDeck, m.status, m.hostWins, m.guestWins,
                        m.decision == null ? null : json.writeValueAsString(m.decision), m.duelId, forfeiter,
                        m.replay == null ? null : json.writeValueAsString(m.replay), m.id)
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
        check(s, false);
    }

    private static void check(Settings s, boolean league) {
        range("Life Points", s.startingLp(), 1, MAX_LP);
        range("The starting hand", s.startingHand(), 0, MAX_HAND);
        range("Cards drawn per turn", s.drawPerTurn(), 0, MAX_DRAW);
        // A league match's length (YGO-192) is its rules', set by the server; others are best of 1 or 3.
        if (!league && s.bestOf() != 1 && s.bestOf() != 3) throw bad("A match is best of 1 or 3");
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
