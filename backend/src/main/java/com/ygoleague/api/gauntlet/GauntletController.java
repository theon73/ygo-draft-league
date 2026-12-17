package com.ygoleague.api.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletPresets;
import com.ygoleague.gauntlet.GauntletResults;
import com.ygoleague.gauntlet.GauntletResults.ResultsView;
import com.ygoleague.gauntlet.GauntletLadder;
import com.ygoleague.gauntlet.GauntletStats;
import com.ygoleague.gauntlet.GauntletService;
import com.ygoleague.gauntlet.GauntletService.CreateRequest;
import com.ygoleague.gauntlet.GauntletService.DeckView;
import com.ygoleague.gauntlet.GauntletService.GauntletSummary;
import com.ygoleague.gauntlet.GauntletService.GauntletView;
import com.ygoleague.gauntlet.GauntletService.InvitePreview;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Gauntlet (YGO-43), a standalone pick-one-of-three deck draft. Everything is per player; see
 * {@link GauntletService} for the rules. The invite preview works signed out (the code is the secret).
 */
@RestController
public class GauntletController {

    public record Created(String id) {}

    /** The next offer after a pick; {@code offer} is null when the deck is complete. */
    public record Picked(OfferView offer) {}

    /** Takes a card ({@code cardId}) or the offer's bundle ({@code bundle}, its name; YGO-47). */
    public record PickRequest(int pickNumber, Long cardId, String bundle) {}

    private final GauntletService gauntlets;
    private final GauntletPresets presets;
    private final GauntletResults results;
    private final GauntletStats stats;
    private final GauntletLadder ladder;
    private final com.ygoleague.duels.GauntletBotDuels botDuels;

    public GauntletController(GauntletService gauntlets, GauntletPresets presets, GauntletResults results, GauntletStats stats,
                              GauntletLadder ladder, com.ygoleague.duels.GauntletBotDuels botDuels) {
        this.ladder = ladder;
        this.botDuels = botDuels;
        this.gauntlets = gauntlets;
        this.presets = presets;
        this.results = results;
        this.stats = stats;
    }

    /** The Elo ladder (YGO-78), for anyone signed in. */
    @GetMapping("/api/gauntlet-ladder")
    public GauntletLadder.LadderView ladder(@AuthenticationPrincipal CurrentUser user) {
        return ladder.ladder(user);
    }

    /** A player's ladder history (YGO-79): every result that moved their rating. */
    @GetMapping("/api/gauntlet-ladder/players/{userId}")
    public GauntletLadder.HistoryView history(@PathVariable String userId, @AuthenticationPrincipal CurrentUser user) {
        return ladder.history(userId, user);
    }

    /** Card, bundle and player stats across Gauntlets (YGO-77), for anyone signed in; {@code preset} narrows them to one. */
    @GetMapping("/api/gauntlet-stats")
    public GauntletStats.StatsView stats(@RequestParam(required = false) String preset, @AuthenticationPrincipal CurrentUser user) {
        return stats.stats(preset, user);
    }

    // ---- Results (YGO-76): every call returns the Results section as it now stands ----------------------------------

    @GetMapping("/api/gauntlets/{id}/results")
    public ResultsView results(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        botDuels.settle();   // games against the bot that ended since (YGO-212)
        return results.results(id, user);
    }

    /** The duel started against the Gauntlet's bot (YGO-212). */
    public record BotDuel(java.util.UUID id) {}

    /**
     * Adds a bot to the Gauntlet (YGO-212): any player, until it's deleted; the bot drafts its whole deck at once.
     * Returns the Gauntlet as it now stands.
     */
    @PostMapping("/api/gauntlets/{id}/bots")
    public GauntletService.GauntletView addBot(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.addBot(id, user);
    }

    /** Starts a duel against one of the Gauntlet's bots, your deck against its; the body (which bot, lobby settings) is optional. */
    @PostMapping("/api/gauntlets/{id}/bot-duel")
    public BotDuel duelBot(@PathVariable String id, @RequestBody(required = false) com.ygoleague.duels.GauntletBotDuels.Start body,
                           @AuthenticationPrincipal CurrentUser user) {
        return new BotDuel(botDuels.start(id, body, user));
    }

    /** Records a new match against an opponent, from your side. */
    @PostMapping("/api/gauntlets/{id}/matches")
    public ResultsView report(@PathVariable String id, @RequestBody GauntletResults.ReportRequest body, @AuthenticationPrincipal CurrentUser user) {
        return results.report(id, body, user);
    }

    /** Reports a match again: after a dispute, or to change your own pending report. */
    @PostMapping("/api/gauntlets/{id}/matches/{matchId}/report")
    public ResultsView reportAgain(@PathVariable String id, @PathVariable String matchId, @RequestBody GauntletResults.ScoreRequest body,
                                   @AuthenticationPrincipal CurrentUser user) {
        return results.reportAgain(id, matchId, body, user);
    }

    @PostMapping("/api/gauntlets/{id}/matches/{matchId}/confirm")
    public ResultsView confirm(@PathVariable String id, @PathVariable String matchId, @AuthenticationPrincipal CurrentUser user) {
        return results.confirm(id, matchId, user);
    }

    @PostMapping("/api/gauntlets/{id}/matches/{matchId}/dispute")
    public ResultsView dispute(@PathVariable String id, @PathVariable String matchId,
                               @RequestBody(required = false) GauntletResults.DisputeRequest body, @AuthenticationPrincipal CurrentUser user) {
        return results.dispute(id, matchId, body, user);
    }

    @PostMapping("/api/gauntlets/{id}/matches/{matchId}/withdraw")
    public ResultsView withdraw(@PathVariable String id, @PathVariable String matchId, @AuthenticationPrincipal CurrentUser user) {
        return results.withdraw(id, matchId, user);
    }

    /** The creator enters or corrects a result (final at once). */
    @PutMapping("/api/gauntlets/{id}/matches/{matchId}")
    public ResultsView correct(@PathVariable String id, @PathVariable String matchId, @RequestBody GauntletResults.CorrectRequest body,
                               @AuthenticationPrincipal CurrentUser user) {
        return results.correct(id, matchId, body, user);
    }

    /** The creator removes a match. */
    @DeleteMapping("/api/gauntlets/{id}/matches/{matchId}")
    public ResultsView removeMatch(@PathVariable String id, @PathVariable String matchId, @AuthenticationPrincipal CurrentUser user) {
        return results.remove(id, matchId, user);
    }

    // ---- Presets (YGO-73): the built-in ones, then the player's own -------------------------------------------------

    @GetMapping("/api/gauntlet-presets")
    public List<GauntletPresets.Preset> presets(@AuthenticationPrincipal CurrentUser user) {
        return presets.list(user);
    }

    @PostMapping("/api/gauntlet-presets")
    public GauntletPresets.Preset savePreset(@RequestBody GauntletPresets.SaveRequest body, @AuthenticationPrincipal CurrentUser user) {
        return presets.save(body, user);
    }

    @PutMapping("/api/gauntlet-presets/{id}")
    public GauntletPresets.Preset updatePreset(@PathVariable String id, @RequestBody GauntletPresets.SaveRequest body,
                                               @AuthenticationPrincipal CurrentUser user) {
        return presets.update(id, body, user);
    }

    @DeleteMapping("/api/gauntlet-presets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePreset(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        presets.delete(id, user);
    }

    @GetMapping("/api/gauntlets")
    public List<GauntletSummary> mine(@AuthenticationPrincipal CurrentUser user) {
        return gauntlets.mine(user);
    }

    @PostMapping("/api/gauntlets")
    public Created create(@RequestBody CreateRequest body, @AuthenticationPrincipal CurrentUser user) {
        return new Created(gauntlets.create(body, user));
    }

    @GetMapping("/api/gauntlets/{id}")
    public GauntletView view(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.view(id, user);
    }

    /** Your current offer; 204 when your deck is complete or the Gauntlet has ended. */
    @GetMapping("/api/gauntlets/{id}/offer")
    public ResponseEntity<OfferView> offer(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.offer(id, user).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * The images the next offer will show, whatever you choose (YGO-95): the page loads them while you decide, so the
     * next offer appears at once. Nothing is picked or saved.
     */
    @GetMapping("/api/gauntlets/{id}/offer/upcoming")
    public GauntletService.Upcoming upcoming(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.upcoming(id, user);
    }

    @PostMapping("/api/gauntlets/{id}/picks")
    public Picked pick(@PathVariable String id, @RequestBody PickRequest body, @AuthenticationPrincipal CurrentUser user) {
        if (body.bundle() != null) return new Picked(gauntlets.pickBundle(id, body.pickNumber(), body.bundle(), user).orElse(null));
        if (body.cardId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a card or the bundle");
        return new Picked(gauntlets.pick(id, body.pickNumber(), body.cardId(), user).orElse(null));
    }

    public record PackageChoice(String name) {}

    /** Renaming a Gauntlet (YGO-75). */
    public record Rename(String name) {}

    @PatchMapping("/api/gauntlets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rename(@PathVariable String id, @RequestBody Rename body, @AuthenticationPrincipal CurrentUser user) {
        gauntlets.rename(id, body.name(), user);
    }

    /** Takes one of the packages offered at the start of the draft; returns the next offer. */
    @PostMapping("/api/gauntlets/{id}/package")
    public Picked choosePackage(@PathVariable String id, @RequestBody PackageChoice body, @AuthenticationPrincipal CurrentUser user) {
        return new Picked(gauntlets.choosePackage(id, body.name(), user).orElse(null));
    }

    @PostMapping("/api/gauntlets/{id}/end")
    public GauntletView end(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.end(id, user);
    }

    /** The creator deletes the Gauntlet (YGO-49). */
    @DeleteMapping("/api/gauntlets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        gauntlets.delete(id, user);
    }

    @GetMapping("/api/gauntlets/{id}/players/{playerId}/deck")
    public DeckView deck(@PathVariable String id, @PathVariable String playerId, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.deck(id, playerId, user);
    }

    /** The deck as a {@code .ydk} file for Dueling Nexus (Deck Builder → Import). */
    @GetMapping("/api/gauntlets/{id}/players/{playerId}/deck.ydk")
    public ResponseEntity<String> ydk(@PathVariable String id, @PathVariable String playerId, @AuthenticationPrincipal CurrentUser user) {
        DeckView deck = gauntlets.deck(id, playerId, user);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(ydkFileName(deck.deckName())))
                .body(gauntlets.ydk(id, playerId, user));
    }

    /**
     * The deck's name as the file name (YGO-100). A chosen name is already valid; the default holds the player's display
     * name, which may have characters a file name can't, so those are dropped here. UTF-8, so names in any script work.
     */
    public static String ydkFileName(String deckName) {
        String file = GauntletService.NOT_IN_FILE_NAMES.matcher(deckName).replaceAll("").strip().replaceFirst("^\\.+", "");
        return (file.isEmpty() ? "deck" : file) + ".ydk";
    }

    /** A plain {@code filename} for an ASCII name; with UTF-8 ({@code filename*}, which browsers prefer) otherwise. */
    public static String contentDisposition(String file) {
        var d = ContentDisposition.attachment();
        boolean ascii = file.chars().allMatch(c -> c >= 0x20 && c < 0x7f);
        return (ascii ? d.filename(file) : d.filename(file, StandardCharsets.UTF_8)).build().toString();
    }

        public record DeckName(String name) {}

    /** Names your own deck (YGO-100), which also names its .ydk file; blank goes back to the default. */
    @PutMapping("/api/gauntlets/{id}/deck-name")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void renameDeck(@PathVariable String id, @RequestBody DeckName body, @AuthenticationPrincipal CurrentUser user) {
        gauntlets.renameDeck(id, body.name(), user);
    }

    @GetMapping("/api/gauntlet-invites/{code}")
    public InvitePreview preview(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return gauntlets.preview(code, user);
    }

    @PostMapping("/api/gauntlet-invites/{code}/join")
    public Created join(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return new Created(gauntlets.join(code, user));
    }
}
