package com.ygoleague.api.duel;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.Duels;
import com.ygoleague.duels.LobbyMemory;
import com.ygoleague.duels.Practice;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * A player's own duels (YGO-111) and practice duels (YGO-112). The duel screen asks for a connection, then talks to
 * the duel service over the socket it names.
 */
@RestController
@RequestMapping("/api/duels")
public class DuelController {

    public record Started(UUID id) {}

    private final Duels duels;
    private final com.ygoleague.duels.GauntletBotDuels botDuels;
    private final Practice practice;
    private final LobbyMemory lobbies;

    public DuelController(Duels duels, Practice practice, LobbyMemory lobbies, com.ygoleague.duels.GauntletBotDuels botDuels) {
        this.botDuels = botDuels;
        this.duels = duels;
        this.practice = practice;
        this.lobbies = lobbies;
    }

    /** Your duels, newest first. */
    @GetMapping
    public java.util.List<Duels.View> list(@AuthenticationPrincipal CurrentUser user) {
        return duels.list(user.userId());
    }

    /** Deletes a duel of yours, finished or not, with its saved moves (YGO-113). Can't be undone. */
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        botDuels.delete(id, user.userId());   // a Gauntlet bot duel unfinished is a loss (YGO-292)
    }

    /** Your decks to practice with: finished Gauntlet decks, and your editor decks and their variants (YGO-132). */
    @GetMapping("/practice/decks")
    public java.util.List<Practice.Deck> practiceDecks(@AuthenticationPrincipal CurrentUser user) {
        return practice.decks(user.userId());
    }

    /** The decks you last duelled with, most recent first (YGO-159): the lobby preselects the latest it lists. */
    @GetMapping("/practice/recent")
    public java.util.List<String> recentDecks(@AuthenticationPrincipal CurrentUser user) {
        return duels.recentDecks(user.userId());
    }

    /** The decks the bot can play against your deck {@code deck} (YGO-127, YGO-132): Gauntlet decks, your editor decks, bot decks. */
    @GetMapping("/practice/opponents")
    public java.util.List<Practice.Deck> practiceOpponents(@org.springframework.web.bind.annotation.RequestParam String deck,
                                                           @AuthenticationPrincipal CurrentUser user) {
        return practice.opponents(user.userId(), deck, user.admin());
    }

    /** The bot decks' folders (YGO-150), for "a random bot deck from…"; each with its ban list, the lobby's default. */
    @GetMapping("/practice/bot-folders")
    public java.util.List<com.ygoleague.duels.BotDecks.Folder> botFolders() {
        return practice.botFolders();
    }

    /**
     * The lobby's ban list check (YGO-127): both decks' cards over the list's limits; no {@code opponent}: a random deck
     * of {@code random}, bot decks from {@code botFolder} (absent: all of them), or with {@code botFormat} from the
     * folders whose ban list is {@code banList} (YGO-159).
     */
    @GetMapping("/practice/check")
    public Practice.Check checkPractice(@org.springframework.web.bind.annotation.RequestParam String deck,
                                        @org.springframework.web.bind.annotation.RequestParam(required = false) String opponent,
                                        @org.springframework.web.bind.annotation.RequestParam(required = false) Practice.Source random,
                                        @org.springframework.web.bind.annotation.RequestParam(required = false) String botFolder,
                                        @org.springframework.web.bind.annotation.RequestParam(required = false) Long banList,
                                        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean botFormat,
                                        @AuthenticationPrincipal CurrentUser user) {
        return practice.check(user.userId(), deck, opponent, random, botFolder, banList, botFormat, user.admin());
    }

    /**
     * A practice duel: your deck against the bot, with the lobby's settings (YGO-127). Only {@code deck} is required; with
     * nothing else, the bot plays a random deck of the same pool under the default rules.
     */
    @PostMapping("/practice")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Started startPractice(@org.springframework.web.bind.annotation.RequestBody Practice.Settings body,
                                 @AuthenticationPrincipal CurrentUser user) {
        Started started = new Started(practice.start(user.userId(), body, user.admin()));
        lobbies.bot(user.userId(), body);   // YGO-270: the lobby opens on these next time
        return started;
    }

    /** The duel lobbies' last settings (YGO-270), which they open on: a bot duel's, and a match's against a person. */
    @GetMapping("/lobby-settings")
    public LobbyMemory.Remembered lobbySettings(@AuthenticationPrincipal CurrentUser user) {
        return lobbies.recall(user.userId());
    }

    /** A hand test (YGO-137): your deck against an opponent that does nothing, replacing your earlier hand tests. */
    @PostMapping("/hand-test")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Started startHandTest(@org.springframework.web.bind.annotation.RequestBody Practice.HandTest body,
                                 @AuthenticationPrincipal CurrentUser user) {
        return new Started(practice.handTest(user.userId(), body));
    }

    /**
     * "New hand": the hand test dealt again (a new duel, this one deleted). The body may change the chosen cards or the
     * turn order; without one, the same settings.
     */
    @PostMapping("/{id}/new-hand")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Started newHand(@PathVariable UUID id, @org.springframework.web.bind.annotation.RequestBody(required = false) Practice.Deal body,
                           @AuthenticationPrincipal CurrentUser user) {
        return new Started(practice.newHand(user.userId(), id, body));
    }

    /** A hand test's settings and its deck's Main Deck cards, for the duel page's hand slots. */
    @GetMapping("/{id}/hand-test")
    public Practice.HandTestView handTest(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return practice.handTestView(user.userId(), id);
    }

    @GetMapping("/{id}")
    public Duels.View get(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return duels.view(id, user.userId());
    }

    /** A token for the duel's socket, good for a few minutes; ask again to reconnect. */
    /** One turn of a finished duel of yours, as you saw it (YGO-125). */
    @GetMapping(value = "/{id}/replay", produces = org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
    public String replay(@PathVariable UUID id, @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") int turn,
                         @AuthenticationPrincipal CurrentUser user) {
        return duels.replay(id, user.userId(), turn);
    }

    /** The match a duel is a game of (YGO-193): anyone signed in; 404 unless it's a match's game. */
    @GetMapping("/{id}/match")
    public Duels.MatchOf match(@PathVariable UUID id) {
        return duels.matchOf(id);
    }

    /**
     * What anyone signed in may watch of a duel that isn't theirs (YGO-194): its match (a match's game), or its player
     * and the bot's deck (a practice duel). 404 for any other duel.
     */
    @GetMapping("/{id}/watchable")
    public Duels.Watchable watchable(@PathVariable UUID id) {
        return duels.watchable(id);
    }

    /** A spectator's token for a practice duel's socket (YGO-194): anyone signed in with its link; 404 for any other duel. */
    @PostMapping("/{id}/watch")
    public Duels.Connection watch(@PathVariable UUID id) {
        return duels.watchPractice(id);
    }

    @PostMapping("/{id}/connection")
    public Duels.Connection connect(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return duels.connect(id, user.userId());
    }
}
