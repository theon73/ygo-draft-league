package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.BotDecks;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.duels.Practice;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * The site's bot decks (YGO-150), site admins only (all of {@code /api/admin}): folders with their ban lists, and decks
 * published from the admin's own editor decks.
 */
@RestController
@RequestMapping("/api/admin/bot-decks")
public class AdminBotDeckController {

    /**
     * The admin page: folders, decks, what keeps each deck out of duels, and the game plans the duel service has
     * (YGO-152; empty when it can't be asked).
     */
    public record Overview(List<BotDecks.Folder> folders, List<BotDecks.BotDeck> decks, Map<String, Practice.BotDeckNotes> notes,
                           List<DuelServiceClient.Plan> plans) {}

    public record PlanBody(String plan) {}

    public record FolderBody(String name, Long banListId) {}

    /** {@code variantId}: one of your editor decks' variants (the base has one too); a blank {@code name} takes the deck's. */
    public record PublishBody(String variantId, String folderId, String name) {}

    public record DeckBody(String name, String folderId) {}

    private final BotDecks bots;
    private final Practice practice;
    private final DuelServiceClient service;

    public AdminBotDeckController(BotDecks bots, Practice practice, DuelServiceClient service) {
        this.bots = bots;
        this.practice = practice;
        this.service = service;
    }

    @GetMapping
    public Overview overview() {
        List<DuelServiceClient.Plan> plans;
        try {
            plans = service.configured() ? service.plans() : List.of();
        } catch (RuntimeException e) {
            plans = List.of();   // an older duel service (before YGO-152), or one that's down
        }
        return new Overview(bots.folders(), bots.decks(), practice.botDeckNotes(), plans);
    }

    /** Sets a bot deck's game plan (YGO-152); {@code plan} null or blank: none. */
    @PutMapping("/{id}/plan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPlan(@PathVariable String id, @RequestBody PlanBody body) {
        bots.setPlan(id, body.plan());
    }

    @PostMapping("/folders")
    @ResponseStatus(HttpStatus.CREATED)
    public BotDecks.Folder createFolder(@RequestBody FolderBody body) {
        return bots.createFolder(body.name(), body.banListId());
    }

    @PutMapping("/folders/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateFolder(@PathVariable String id, @RequestBody FolderBody body) {
        bots.updateFolder(id, body.name(), body.banListId());
    }

    @DeleteMapping("/folders/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFolder(@PathVariable String id) {
        bots.deleteFolder(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BotDecks.BotDeck publish(@RequestBody PublishBody body, @AuthenticationPrincipal CurrentUser user) {
        return bots.publish(user.userId(), body.variantId(), body.folderId(), body.name());
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@PathVariable String id, @RequestBody DeckBody body) {
        bots.update(id, body.name(), body.folderId());
    }

    /** Copies the editor deck it came from again (yours). */
    @PostMapping("/{id}/refresh")
    public BotDecks.BotDeck refresh(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return bots.refresh(user.userId(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        bots.delete(id);
    }
}
