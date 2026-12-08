package com.ygoleague.api.deck;

import com.ygoleague.api.gauntlet.GauntletController;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.deck.DeckService;
import com.ygoleague.deck.DeckService.CardHit;
import com.ygoleague.deck.DeckService.CardList;
import com.ygoleague.deck.DeckService.Cover;
import com.ygoleague.deck.DeckService.Created;
import com.ygoleague.deck.DeckService.DeckView;
import com.ygoleague.deck.DeckService.Folder;
import com.ygoleague.deck.DeckService.ImportPreview;
import com.ygoleague.deck.DeckService.Library;
import com.ygoleague.deck.DeckService.ListEntry;
import com.ygoleague.deck.DeckService.Saved;
import java.util.List;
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

    public record NewDeck(String name, String folderId) {}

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

    /** The editor's autosave: the whole list, and the {@code version} it was edited from. */
    public record SaveCards(Integer version, List<ListEntry> main, List<ListEntry> extra, List<ListEntry> side) {}

    public record NewFolder(String name, String parentId) {}

    public record Parent(String parentId) {}

    private final DeckService decks;

    public DeckController(DeckService decks) {
        this.decks = decks;
    }

    @GetMapping("/api/decks")
    public Library library(@AuthenticationPrincipal CurrentUser user) {
        return decks.library(user);
    }

    /** Your decks holding a card whose name contains {@code q}. */
    @GetMapping("/api/decks/with-card")
    public List<CardHit> withCard(@RequestParam String q, @AuthenticationPrincipal CurrentUser user) {
        return decks.withCard(q, user);
    }

    @PostMapping("/api/decks")
    public Created create(@RequestBody NewDeck body, @AuthenticationPrincipal CurrentUser user) {
        return decks.create(body.name(), body.folderId(), user);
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
    public DeckView deck(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return decks.deck(id, user);
    }

    @PutMapping("/api/decks/{id}/name")
    public void rename(@PathVariable String id, @RequestBody Name body, @AuthenticationPrincipal CurrentUser user) {
        decks.rename(id, body.name(), user);
    }

    /** Replaces the deck's list; 409 when the deck has been saved elsewhere since {@code version}. */
    @PutMapping("/api/decks/{id}/cards")
    public Saved saveCards(@PathVariable String id, @RequestBody SaveCards body, @AuthenticationPrincipal CurrentUser user) {
        if (body.version() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "version is required");
        return decks.saveCards(id, body.version(), new CardList(body.main(), body.extra(), body.side()), user);
    }

    @PutMapping("/api/decks/{id}/cover")
    public void cover(@PathVariable String id, @RequestBody CoverChoice body, @AuthenticationPrincipal CurrentUser user) {
        decks.cover(id, body.cardId() == null || body.passcode() == null ? null : new Cover(body.cardId(), body.passcode()), user);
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
    public ResponseEntity<String> ydk(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        DeckView deck = decks.deck(id, user);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .header(HttpHeaders.CONTENT_DISPOSITION, GauntletController.contentDisposition(GauntletController.ydkFileName(deck.name())))
                .body(decks.ydk(id, user));
    }

    /** The list as text ("3x Des Frog"), for reading and copying. */
    @GetMapping(value = "/api/decks/{id}/deck.txt", produces = "text/plain;charset=UTF-8")
    public String text(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return decks.text(id, user);
    }

    @PostMapping("/api/deck-folders")
    public Folder createFolder(@RequestBody NewFolder body, @AuthenticationPrincipal CurrentUser user) {
        return decks.createFolder(body.name(), body.parentId(), user);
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
