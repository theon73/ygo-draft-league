package com.ygoleague.api.deck;

import com.ygoleague.api.gauntlet.GauntletController;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.deck.DeckCheck;
import com.ygoleague.deck.DeckCombos;
import com.ygoleague.deck.DeckService;
import com.ygoleague.deck.SeasonDecks;
import com.ygoleague.deck.DeckService.BanListChoice;
import com.ygoleague.deck.DeckService.BanListRules;
import com.ygoleague.deck.DeckService.LegalIn;
import com.ygoleague.deck.DeckService.CardHit;
import com.ygoleague.deck.DeckService.CardList;
import com.ygoleague.deck.DeckService.CreatedVariant;
import com.ygoleague.deck.DeckService.VariantChanges;
import com.ygoleague.deck.DeckService.Cover;
import com.ygoleague.deck.DeckService.Created;
import com.ygoleague.deck.DeckService.DeckView;
import com.ygoleague.deck.DeckService.Folder;
import com.ygoleague.deck.DeckService.ImportPreview;
import com.ygoleague.deck.DeckService.Library;
import com.ygoleague.deck.DeckService.ListEntry;
import com.ygoleague.deck.DeckService.Saved;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Your decks and deck folders (YGO-128, docs/deck-editor-plan.md). Everything is the caller's own: another user's deck
 * or folder is a 404.
 */
@RestController
public class DeckController {

    /** {@code leagueId} and {@code seasonId} (optional): build it for that season (YGO-133). */
    public record NewDeck(String name, String folderId, String leagueId, String seasonId) {}

    /** {@code content}: a .ydk file's text or a pasted list. */
    public record ImportDeck(String name, String folderId, String content) {}

    public record Preview(String content) {}

    public record FromGauntlet(String gauntletId, String playerId, String folderId) {}

    public record Name(String name) {}

    /** {@code folderId} null: the top level. */
    public record Move(List<String> deckIds, String folderId) {}

    public record Decks(List<String> deckIds) {}

    /** Null fields: back to the default cover. */
    public record CoverChoice(Long cardId, Long passcode) {}

    /** The deck's ace (YGO-243): a monster and which artwork. Null fields: no ace. */
    public record AceChoice(Long cardId, Long passcode) {}

    /** The editor's autosave: the whole list, and the {@code version} it was edited from. */
    /** {@code variants} (YGO-131, optional): each named variant's whole set of changes; those left out keep theirs. */
    public record SaveCards(Integer version, List<ListEntry> main, List<ListEntry> extra, List<ListEntry> side,
                            List<VariantChanges> variants) {}

    /** {@code from}: the variant to copy changes from (none: start as the base). */
    public record NewVariant(String name, String from) {}

    public record Order(List<String> variantIds) {}

    public record Version(int version) {}

    /** A deck's format: a list and cutoff (YGO-130), or a league season (YGO-133); all null clears it. */
    public record FormatChoice(Long banListId, LocalDate tcgCutoff, String leagueId, String seasonId) {}

    public record NewFolder(String name, String parentId) {}

    public record Parent(String parentId) {}

    public record FolderBanList(Long banListId) {}

    private final DeckService decks;
    private final SeasonDecks seasons;
    private final DeckCombos combos;
    private final PlayersLibrary players;

    public DeckController(DeckService decks, SeasonDecks seasons, DeckCombos combos, PlayersLibrary players) {
        this.decks = decks;
        this.seasons = seasons;
        this.combos = combos;
        this.players = players;
    }

    @GetMapping("/api/decks")
    public Library library(@AuthenticationPrincipal CurrentUser user, jakarta.servlet.http.HttpServletRequest request) {
        Library all = decks.library(user);
        return BotLibraryFilter.readOnly(request) ? players.of(all) : all;
    }

    /** Your decks holding a card whose name contains {@code q}. */
    @GetMapping("/api/decks/with-card")
    public List<CardHit> withCard(@RequestParam String q, @AuthenticationPrincipal CurrentUser user, jakarta.servlet.http.HttpServletRequest request) {
        List<CardHit> hits = decks.withCard(q, user);
        return BotLibraryFilter.readOnly(request) ? players.of(hits) : hits;
    }

    @PostMapping("/api/decks")
    public Created create(@RequestBody NewDeck body, @AuthenticationPrincipal CurrentUser user) {
        return decks.create(body.name(), body.folderId(), body.leagueId(), body.seasonId(), user);
    }

    @PostMapping("/api/decks/import/preview")
    public ImportPreview preview(@RequestBody Preview body, @AuthenticationPrincipal CurrentUser user) {
        return decks.preview(body.content());
    }

    @PostMapping("/api/decks/import")
    public Created importDeck(@RequestBody ImportDeck body, @AuthenticationPrincipal CurrentUser user) {
        return decks.importDeck(body.name(), body.folderId(), body.content(), user);
    }

    @PostMapping("/api/decks/from-gauntlet")
    public Created fromGauntlet(@RequestBody FromGauntlet body, @AuthenticationPrincipal CurrentUser user) {
        return decks.fromGauntlet(body.gauntletId(), body.playerId(), body.folderId(), user);
    }

    @PutMapping("/api/decks/folder")
    public void move(@RequestBody Move body, @AuthenticationPrincipal CurrentUser user) {
        decks.move(body.deckIds(), body.folderId(), user);
    }

    /** To Recently deleted. */
    @PostMapping("/api/decks/delete")
    public void delete(@RequestBody Decks body, @AuthenticationPrincipal CurrentUser user) {
        decks.delete(body.deckIds(), user);
    }

    @PostMapping("/api/decks/restore")
    public void restore(@RequestBody Decks body, @AuthenticationPrincipal CurrentUser user) {
        decks.restore(body.deckIds(), user);
    }

    @GetMapping("/api/decks/{id}")
    public DeckView deck(@PathVariable String id, @AuthenticationPrincipal CurrentUser user, jakarta.servlet.http.HttpServletRequest request) {
        DeckView view = decks.deck(id, user);
        return BotLibraryFilter.readOnly(request) ? view.asReadOnly() : view;
    }

    @PutMapping("/api/decks/{id}/name")
    public void rename(@PathVariable String id, @RequestBody Name body, @AuthenticationPrincipal CurrentUser user) {
        decks.rename(id, body.name(), user);
    }

    /** Replaces the deck's list; 409 when the deck has been saved elsewhere since {@code version}. */
    @PutMapping("/api/decks/{id}/cards")
    public Saved saveCards(@PathVariable String id, @RequestBody SaveCards body, @AuthenticationPrincipal CurrentUser user) {
        if (body.version() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "version is required");
        return decks.saveCards(id, body.version(), new CardList(body.main(), body.extra(), body.side()), body.variants(), user);
    }

    @PutMapping("/api/decks/{id}/format")
    public void format(@PathVariable String id, @RequestBody FormatChoice body, @AuthenticationPrincipal CurrentUser user) {
        decks.setFormat(id, body.banListId(), body.tcgCutoff(), body.leagueId(), body.seasonId(), user);
    }

    /** The seasons you can build a deck for: every season of every league you're in (YGO-133). */
    @GetMapping("/api/decks/seasons")
    public List<SeasonDecks.SeasonChoice> seasons(@AuthenticationPrincipal CurrentUser user) {
        return seasons.seasons(user);
    }

    /** A season's rules as a deck sees them: its pool, copy limits and rosters (YGO-133). Any member of the league. */
    @GetMapping("/api/leagues/{leagueId}/seasons/{seasonId}/deck-rules")
    public SeasonDecks.DeckRules deckRules(@PathVariable String leagueId, @PathVariable String seasonId,
                                           @AuthenticationPrincipal CurrentUser user) {
        return seasons.rules(leagueId, seasonId, user);
    }

    /** The ban lists you can check decks against: official ones, and your leagues' own. */
    @GetMapping("/api/decks/ban-lists")
    public List<BanListChoice> banLists(@AuthenticationPrincipal CurrentUser user) {
        return decks.banLists(user);
    }

    /** A list's statuses by card id (latest revision), for the editor's live check. */
    @GetMapping("/api/decks/ban-lists/{listId}")
    public BanListRules banList(@PathVariable long listId, @AuthenticationPrincipal CurrentUser user) {
        return decks.banListRules(listId, user);
    }

    /**
     * The saved deck's problems under {@code banList} and {@code cutoff}; with neither, under the deck's format (unless
     * {@code format=false}).
     */
    @GetMapping("/api/decks/{id}/check")
    public List<DeckCheck.Problem> check(@PathVariable String id, @RequestParam(required = false) String variant,
                                         @RequestParam(required = false) Long banList,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate cutoff,
                                         @RequestParam(defaultValue = "true") boolean format,
                                         @AuthenticationPrincipal CurrentUser user) {
        return decks.check(id, variant, banList, cutoff, format, user);
    }

    /** Every official list, oldest first, and whether the saved deck passes it. */
    @GetMapping("/api/decks/{id}/legal-in")
    public List<LegalIn> legalIn(@PathVariable String id, @RequestParam(required = false) String variant,
                                 @AuthenticationPrincipal CurrentUser user) {
        return decks.legalIn(id, variant, user);
    }

    // ---- Variants (YGO-131) ----

    @PostMapping("/api/decks/{id}/variants")
    public CreatedVariant createVariant(@PathVariable String id, @RequestBody NewVariant body, @AuthenticationPrincipal CurrentUser user) {
        return decks.createVariant(id, body.name(), body.from(), user);
    }

    @PutMapping("/api/decks/{id}/variants/{variantId}/name")
    public void renameVariant(@PathVariable String id, @PathVariable String variantId, @RequestBody Name body,
                              @AuthenticationPrincipal CurrentUser user) {
        decks.renameVariant(id, variantId, body.name(), user);
    }

    /** YGO-222: a variant's own ban list ({@code banListId} null: back to the deck's format). */
    public record VariantFormat(Long banListId) {}

    @PutMapping("/api/decks/{id}/variants/{variantId}/format")
    public void variantFormat(@PathVariable String id, @PathVariable String variantId, @RequestBody VariantFormat body,
                              @AuthenticationPrincipal CurrentUser user) {
        decks.setVariantFormat(id, variantId, body.banListId(), user);
    }

    @DeleteMapping("/api/decks/{id}/variants/{variantId}")
    public Version deleteVariant(@PathVariable String id, @PathVariable String variantId, @AuthenticationPrincipal CurrentUser user) {
        return new Version(decks.deleteVariant(id, variantId, user));
    }

    @PutMapping("/api/decks/{id}/variants/order")
    public void orderVariants(@PathVariable String id, @RequestBody Order body, @AuthenticationPrincipal CurrentUser user) {
        decks.orderVariants(id, body.variantIds(), user);
    }

    /** "Make its own deck": a new deck with the variant's whole list. */
    @PostMapping("/api/decks/{id}/variants/{variantId}/copy-out")
    public Created copyOut(@PathVariable String id, @PathVariable String variantId, @AuthenticationPrincipal CurrentUser user) {
        return decks.copyOut(id, variantId, user);
    }

    /** The deck's combos and draw cards, for the Stats panel's combo odds (YGO-135); shared by its variants. */
    @GetMapping("/api/decks/{id}/combos")
    public DeckCombos.CombosView combos(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return combos.combos(id, user);
    }

    /** Replaces the deck's combos and draw cards. */
    @PutMapping("/api/decks/{id}/combos")
    public void saveCombos(@PathVariable String id, @RequestBody DeckCombos.Setup body, @AuthenticationPrincipal CurrentUser user) {
        combos.save(id, body, user);
    }

    @PutMapping("/api/decks/{id}/cover")
    public void cover(@PathVariable String id, @RequestBody CoverChoice body, @AuthenticationPrincipal CurrentUser user) {
        decks.cover(id, body.cardId() == null || body.passcode() == null ? null : new Cover(body.cardId(), body.passcode()), user);
    }

    @PutMapping("/api/decks/{id}/ace")
    public void ace(@PathVariable String id, @RequestBody AceChoice body, @AuthenticationPrincipal CurrentUser user) {
        decks.ace(id, body.cardId() == null || body.passcode() == null ? null : new DeckService.Ace(body.cardId(), body.passcode()), user);
    }

    @PostMapping("/api/decks/{id}/duplicate")
    public Created duplicate(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return decks.duplicate(id, user);
    }

    @DeleteMapping("/api/decks/{id}")
    public void delete(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        decks.delete(List.of(id), user);
    }

    /** The deck as a {@code .ydk} file named after the deck (Dueling Nexus: Deck Builder → Import). */
    @GetMapping("/api/decks/{id}/deck.ydk")
    public ResponseEntity<String> ydk(@PathVariable String id, @RequestParam(required = false) String variant,
                                      @AuthenticationPrincipal CurrentUser user) {
        String name = decks.exportName(id, variant, user);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .header(HttpHeaders.CONTENT_DISPOSITION, GauntletController.contentDisposition(GauntletController.ydkFileName(name)))
                .body(decks.ydk(id, variant, user));
    }

    /** The list as text ("3x Des Frog"), for reading and copying. */
    @GetMapping(value = "/api/decks/{id}/deck.txt", produces = "text/plain;charset=UTF-8")
    public String text(@PathVariable String id, @RequestParam(required = false) String variant,
                       @AuthenticationPrincipal CurrentUser user) {
        return decks.text(id, variant, user);
    }

    @PostMapping("/api/deck-folders")
    public Folder createFolder(@RequestBody NewFolder body, @AuthenticationPrincipal CurrentUser user) {
        return decks.createFolder(body.name(), body.parentId(), user);
    }

    /** A top-level folder's ban list (YGO-153): its decks' format, subfolders included; null: none. */
    @PutMapping("/api/deck-folders/{id}/ban-list")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.NO_CONTENT)
    public void setFolderBanList(@PathVariable String id, @RequestBody FolderBanList body, @AuthenticationPrincipal CurrentUser user) {
        decks.setFolderBanList(id, body.banListId(), user);
    }

    @PutMapping("/api/deck-folders/{id}/name")
    public void renameFolder(@PathVariable String id, @RequestBody Name body, @AuthenticationPrincipal CurrentUser user) {
        decks.renameFolder(id, body.name(), user);
    }

    @PutMapping("/api/deck-folders/{id}/parent")
    public void moveFolder(@PathVariable String id, @RequestBody Parent body, @AuthenticationPrincipal CurrentUser user) {
        decks.moveFolder(id, body.parentId(), user);
    }

    /** Its decks and folders move up a level. */
    @DeleteMapping("/api/deck-folders/{id}")
    public void deleteFolder(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        decks.deleteFolder(id, user);
    }
}
