package com.ygoleague.api.admin;

import com.ygoleague.duels.BotDecks;
import com.ygoleague.duels.DuelServiceClient;
import com.ygoleague.duels.Practice;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The site's bot decks, site admins only (all of {@code /api/admin}). Since YGO-153 they're the [Bot Decks] library's
 * decks, edited in the deck editor; these calls take the deck editor's ids and set what only the bot needs.
 */
@RestController
@RequestMapping("/api/admin/bot-decks")
public class AdminBotDeckController {

    /** A library deck's bot settings, and what keeps it out of duels (null: not a bot deck yet, or nothing to say). */
    public record DeckBot(BotDecks.Settings settings, Practice.BotDeckNotes notes) {}

    public record PlanBody(String plan) {}

    public record HiddenBody(boolean hidden) {}

    /** {@code problem}: why the list is empty when the duel service couldn't be asked, for the page to say. */
    public record PlanList(List<DuelServiceClient.Plan> plans, String problem) {}

    private final BotDecks bots;
    private final Practice practice;
    private final DuelServiceClient service;

    public AdminBotDeckController(BotDecks bots, Practice practice, DuelServiceClient service) {
        this.bots = bots;
        this.practice = practice;
        this.service = service;
    }

    /** The game plans the duel service has (YGO-152); with a problem instead when it can't be asked. */
    @GetMapping("/plans")
    public PlanList plans() {
        if (!service.configured()) return new PlanList(List.of(), "No duel service is configured");
        try {
            return new PlanList(service.plans(), null);
        } catch (RuntimeException e) {
            return new PlanList(List.of(), "The duel service didn't answer: is it running, and restarted since YGO-152?");
        }
    }

    /** A library deck's bot settings; 404 for a deck not in the library. */
    @GetMapping("/decks/{deckId}")
    public DeckBot deck(@PathVariable String deckId) {
        BotDecks.Settings s = bots.settings(deckId);
        return new DeckBot(s, s.botDeckId() == null ? null : practice.botDeckNotes().get(s.botDeckId()));
    }

    /** Sets a library deck's game plan (YGO-152); {@code plan} null or blank: none. */
    @PutMapping("/decks/{deckId}/plan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPlan(@PathVariable String deckId, @RequestBody PlanBody body) {
        bots.setPlan(deckId, body.plan());
    }

    /** Hides a library deck from random draws and non-admins' lobbies, or shows it. */
    @PutMapping("/decks/{deckId}/hidden")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setHidden(@PathVariable String deckId, @RequestBody HiddenBody body) {
        bots.setHidden(deckId, body.hidden());
    }
}
