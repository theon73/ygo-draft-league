package com.ygoleague.api.duel;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.LobbyMemory;
import com.ygoleague.duels.Matches;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Duels against a person (YGO-148): matches set up in a lobby whose link anyone signed in can open. See {@link Matches}.
 */
@RestController
@RequestMapping("/api/duels/matches")
public class MatchController {

    private final Matches matches;
    private final LobbyMemory lobbies;

    public MatchController(Matches matches, LobbyMemory lobbies) {
        this.matches = matches;
        this.lobbies = lobbies;
    }

    /** Your matches, newest first; {@code open}: only the unfinished ones (YGO-271, the Player Duel list). */
    @GetMapping
    public List<Matches.View> mine(@RequestParam(defaultValue = "false") boolean open, @AuthenticationPrincipal CurrentUser user) {
        return matches.mine(user, open);
    }

    /** A new lobby with your deck and the match's rules. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Matches.View create(@RequestBody Matches.CreateRequest body, @AuthenticationPrincipal CurrentUser user) {
        Matches.View created = matches.create(body, user);
        lobbies.player(user.userId(), body);   // YGO-270: the lobby opens on these next time
        return created;
    }

    /** Who you can invite: friends, then people you share a Gauntlet or league with. */
    /** A Gauntlet duel (YGO-149): challenge another player of the Gauntlet. */
    @PostMapping("/challenge")
    @ResponseStatus(HttpStatus.CREATED)
    public Matches.View challenge(@RequestBody Matches.ChallengeRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.challenge(body, user);
    }

    /**
     * A league match played on the site (YGO-192): the match already started for it, or a new one with your deck,
     * reserved for your opponent.
     */
    @PostMapping("/league/{leagueId}/{seasonId}/{matchId}")
    public Matches.View league(@PathVariable String leagueId, @PathVariable String seasonId, @PathVariable String matchId,
                               @RequestBody(required = false) Matches.LeagueRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.league(leagueId, seasonId, matchId, body, user);
    }

    /** Your deck against the league's deck check, for the play form (YGO-192): the problems, empty when it passes. */
    @GetMapping("/league/{leagueId}/{seasonId}/{matchId}/check")
    public List<String> leagueCheck(@PathVariable String leagueId, @PathVariable String seasonId, @PathVariable String matchId,
                                    @org.springframework.web.bind.annotation.RequestParam String deck,
                                    @AuthenticationPrincipal CurrentUser user) {
        return matches.leagueCheck(leagueId, seasonId, matchId, deck, user);
    }

    /** Asks to replay a game: the one being played, or the last one (YGO-192). */
    @PostMapping("/{code}/replay")
    public Matches.View askReplay(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.askReplay(code, user);
    }

    /** Changes your deck between games (YGO-192). */
    @PostMapping("/{code}/deck")
    public Matches.View changeDeck(@PathVariable String code, @RequestBody Matches.JoinRequest body,
                                   @AuthenticationPrincipal CurrentUser user) {
        return matches.changeDeck(code, body, user);
    }

    /** Accepts or declines the opponent's request to replay a game. */
    @PostMapping("/{code}/replay/answer")
    public Matches.View answerReplay(@PathVariable String code, @RequestBody Matches.AnswerRequest body,
                                     @AuthenticationPrincipal CurrentUser user) {
        return matches.answerReplay(code, body, user);
    }

    /** "Play again": the same opponent, decks and rules, from a finished match. */
    @PostMapping("/{code}/rematch")
    public Matches.View rematch(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.rematch(code, user);
    }

    /** The challenged player turns it down. */
    @PostMapping("/{code}/decline")
    public Matches.View decline(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.decline(code, user);
    }

    @GetMapping("/people")
    public List<Matches.Person> people(@AuthenticationPrincipal CurrentUser user) {
        return matches.people(user);
    }

    @GetMapping("/{code}")
    public Matches.View get(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.view(code, user);
    }

    /** A spectator's connection to one of the match's games (YGO-193): anyone signed in with the link. */
    @PostMapping("/{code}/games/{duelId}/watch")
    public com.ygoleague.duels.Duels.Connection watch(@PathVariable String code, @PathVariable java.util.UUID duelId,
                                                      @AuthenticationPrincipal CurrentUser user) {
        return matches.watch(code, duelId, user);
    }

    @PostMapping("/{code}/join")
    public Matches.View join(@PathVariable String code, @RequestBody Matches.JoinRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.join(code, body, user);
    }

    /** A hand of rock-paper-scissors. */
    @PostMapping("/{code}/play")
    public Matches.View play(@PathVariable String code, @RequestBody Matches.PlayRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.play(code, body, user);
    }

    /** The host calls the coin: heads or tails. */
    @PostMapping("/{code}/call")
    public Matches.View call(@PathVariable String code, @RequestBody Matches.CallRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.call(code, body, user);
    }

    /** The winner of rock-paper-scissors or the toss, or the last game's loser: go first or second. */
    @PostMapping("/{code}/choose")
    public Matches.View choose(@PathVariable String code, @RequestBody Matches.ChooseRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.choose(code, body, user);
    }

    @PostMapping("/{code}/start")
    public Matches.View start(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.start(code, user);
    }

    @PostMapping("/{code}/invite")
    public Matches.InviteResult invite(@PathVariable String code, @RequestBody Matches.InviteRequest body, @AuthenticationPrincipal CurrentUser user) {
        return matches.invite(code, body, user);
    }

    @PostMapping("/{code}/cancel")
    public Matches.View cancel(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.cancel(code, user);
    }

    @PostMapping("/{code}/forfeit")
    public Matches.View forfeit(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.forfeit(code, user);
    }

    /** YGO-269: deletes a casual match's unfinished game, for both players. */
    @DeleteMapping("/{code}/game")
    public Matches.Deleted deleteGame(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return matches.deleteGame(code, user);
    }
}
