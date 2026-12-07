package com.ygoleague.api.duel;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.Duels;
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

    public record StartPractice(String deck) {}

    public record Started(UUID id) {}

    private final Duels duels;
    private final Practice practice;

    public DuelController(Duels duels, Practice practice) {
        this.duels = duels;
        this.practice = practice;
    }

    /** Your duels, newest first: the archived ones with {@code ?archived=true}, the rest otherwise. */
    @GetMapping
    public java.util.List<Duels.View> list(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean archived,
                                           @AuthenticationPrincipal CurrentUser user) {
        return duels.list(user.userId(), archived);
    }

    /** Archives a finished duel of yours (YGO-113); DELETE on the same path brings it back. */
    @PostMapping("/{id}/archive")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void archive(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        duels.archive(id, user.userId(), true);
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/{id}/archive")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void unarchive(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        duels.archive(id, user.userId(), false);
    }

    /** Deletes a duel of yours, finished or not, with its saved moves (YGO-113). Can't be undone. */
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        duels.delete(id, user.userId());
    }

    /** Your finished Gauntlet decks, to practice with. */
    @GetMapping("/practice/decks")
    public java.util.List<Practice.Deck> practiceDecks(@AuthenticationPrincipal CurrentUser user) {
        return practice.decks(user.userId());
    }

    /** A practice duel: your deck against the bot playing a random deck of the same pool. */
    @PostMapping("/practice")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Started startPractice(@org.springframework.web.bind.annotation.RequestBody StartPractice body,
                                 @AuthenticationPrincipal CurrentUser user) {
        return new Started(practice.start(user.userId(), body.deck()));
    }

    @GetMapping("/{id}")
    public Duels.View get(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return duels.view(id, user.userId());
    }

    /** A token for the duel's socket, good for a few minutes; ask again to reconnect. */
    @PostMapping("/{id}/connection")
    public Duels.Connection connect(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return duels.connect(id, user.userId());
    }
}
