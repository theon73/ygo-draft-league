package com.ygoleague.deck;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.deck.DeckService.DeckCard;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * A deck's combos and draw cards (YGO-135, docs/deck-editor-plan.md): what the Stats panel's combo odds are worked out
 * from. The odds themselves are the editor's (a simulation over the list on screen), so this only keeps the setup: one
 * JSON document per deck, shared by its variants, replaced whole on each save. Cards are by id (arts together), and they
 * needn't be in the deck: a variant may hold a card the base doesn't.
 */
@Service
public class DeckCombos {

    static final int MAX_COMBOS = 20;
    static final int MAX_SLOTS = 8;
    static final int MAX_SLOT_CARDS = 30;
    static final int MAX_DRAW_CARDS = 30;
    static final int MAX_NAME = 60;
    static final int MAX_DRAWS = 5;
    static final int MAX_NORMAL_SUMMONS = 60;
    static final int MAX_COST_LEVELS = 24;
    static final int MAX_ID = 40;

    /**
     * A combo: its slots, each filled by any one of its cards. {@code extra} slots are the optional extras ("with an
     * extra"); the combo is hit when every other slot is filled, each by a different card.
     */
    public record Combo(String id, String name, List<Slot> slots) {
        public Combo {
            id = id == null || id.isBlank() ? null : id;   // missing in combos saved before groups; the editor gives one
            name = name == null ? "" : name.strip();
            slots = slots == null ? List.of() : slots.stream().filter(Objects::nonNull).toList();
        }
    }

    public record Slot(List<Long> cardIds, Boolean extra) {
        public Slot {
            cardIds = cardIds == null ? List.of() : cardIds.stream().filter(Objects::nonNull).distinct().toList();
            extra = Boolean.TRUE.equals(extra);
        }
    }

    /**
     * A card that draws {@code draws} more cards when it's seen, then discards {@code discards} (Graceful Charity: 3, 2).
     * {@code needs}: when not empty, it's only played while the hand holds one of these cards, which it uses up (Trade-In
     * discards a Level 8 monster; Common Charity banishes a Normal Monster). Missing in documents saved before it.
     * {@code needsAfterDraw}: the need is paid after drawing (Common Charity, Allure of Darkness), so a drawn card can pay;
     * false (and missing) means before, as a cost (Trade-In).
     */
    public record DrawCard(Long cardId, Integer draws, Integer discards, List<Long> needs, Boolean needsAfterDraw) {
        public DrawCard {
            draws = draws == null ? 0 : draws;
            discards = discards == null ? 0 : discards;
            needsAfterDraw = Boolean.TRUE.equals(needsAfterDraw);
            needs = needs == null ? List.of() : needs.stream().filter(Objects::nonNull).distinct().toList();
        }
    }

    /** A named "any of" group: the chance of hitting at least one of its combos (by combo id), e.g. two ways to Demise. */
    public record Group(String name, List<String> comboIds) {
        public Group {
            name = name == null ? "" : name.strip();
            comboIds = comboIds == null ? List.of() : comboIds.stream().filter(Objects::nonNull).distinct().toList();
        }
    }

    /**
     * A card that, to fill a slot, also tributes monsters from hand or field whose Levels total {@code levels} or more
     * (End of the World: 8).
     */
    public record LevelCost(Long cardId, Integer levels) {
        public LevelCost {
            levels = levels == null ? 0 : levels;
        }
    }

    /**
     * What's stored (and saved): every field may be missing from older or hand-written documents. {@code normalSummons}:
     * the cards that use your Normal Summon (Senju, Manju); a combo can use at most one of them, since it's one turn.
     * {@code levelCosts}: cards that tribute Levels to be played (YGO-135, Theo: End of the World).
     */
    public record Setup(List<Combo> combos, List<DrawCard> draws, List<Long> normalSummons, List<LevelCost> levelCosts,
                        List<Group> groups) {
        public Setup {
            groups = groups == null ? List.of() : groups.stream().filter(Objects::nonNull).toList();
            combos = combos == null ? List.of() : combos.stream().filter(Objects::nonNull).toList();
            draws = draws == null ? List.of() : draws.stream().filter(Objects::nonNull).toList();
            normalSummons = normalSummons == null ? List.of() : normalSummons.stream().filter(Objects::nonNull).distinct().toList();
            levelCosts = levelCosts == null ? List.of() : levelCosts.stream().filter(Objects::nonNull).toList();
        }

        static final Setup NONE = new Setup(List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /** The setup with every card it names, for the editor to show cards that aren't in the list on screen. */
    public record CombosView(List<Combo> combos, List<DrawCard> draws, List<Long> normalSummons, List<LevelCost> levelCosts,
                             List<Group> groups, List<DeckCard> cards) {}

    private final DeckService decks;
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public DeckCombos(DeckService decks, JdbcClient jdbc, ObjectMapper json) {
        this.decks = decks;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public CombosView combos(String deckId, CurrentUser user) {
        long id = decks.ownedDeck(deckId, user);
        // A list, since single() refuses the null that means "none yet".
        String stored = jdbc.sql("select combo_odds::text from deck where id = :d").param("d", id)
                .query((rs, n) -> rs.getString(1)).list().getFirst();
        Setup setup = read(stored);
        // A card gone from the catalog (it never is, but ids are just numbers here) drops out rather than breaking the page.
        Map<Long, DeckCard> cards = decks.cards(cardIds(setup));
        Setup known = new Setup(
                setup.combos().stream().map(c -> new Combo(c.id(), c.name(), c.slots().stream()
                        .map(s -> new Slot(s.cardIds().stream().filter(cards::containsKey).toList(), s.extra())).toList())).toList(),
                setup.draws().stream().filter(d -> cards.containsKey(d.cardId()))
                        .map(d -> new DrawCard(d.cardId(), d.draws(), d.discards(), d.needs().stream().filter(cards::containsKey).toList(), d.needsAfterDraw()))
                        .toList(),
                setup.normalSummons().stream().filter(cards::containsKey).toList(),
                setup.levelCosts().stream().filter(c -> cards.containsKey(c.cardId())).toList(),
                setup.groups());
        return new CombosView(known.combos(), known.draws(), known.normalSummons(), known.levelCosts(), known.groups(),
                List.copyOf(cards.values()));
    }

    @Transactional
    public void save(String deckId, Setup setup, CurrentUser user) {
        long id = decks.ownedDeck(deckId, user);
        Setup clean = validate(setup == null ? Setup.NONE : setup);
        Set<Long> ids = cardIds(clean);
        Map<Long, DeckCard> cards = decks.cards(ids);
        if (cards.size() != ids.size()) throw bad("No such card");
        boolean empty = clean.combos().isEmpty() && clean.draws().isEmpty() && clean.normalSummons().isEmpty()
                && clean.levelCosts().isEmpty() && clean.groups().isEmpty();
        jdbc.sql("update deck set combo_odds = cast(:j as jsonb) where id = :d")
                .param("j", empty ? null : json.writeValueAsString(clean)).param("d", id).update();
    }

    Setup read(String stored) {
        return stored == null ? Setup.NONE : json.readValue(stored, Setup.class);
    }

    /** The setup within its limits, or 400. Slots with no cards and combos with no slots are kept: they're being built. */
    static Setup validate(Setup setup) {
        if (setup.combos().size() > MAX_COMBOS) throw bad("A deck can have at most " + MAX_COMBOS + " combos");
        List<Combo> combos = new ArrayList<>();
        Set<String> comboIds = new HashSet<>();
        for (Combo c : setup.combos()) {
            if (c.id() != null && (c.id().length() > MAX_ID || !comboIds.add(c.id()))) throw bad("Each combo needs its own short id");
            if (c.name().length() > MAX_NAME) throw bad("A combo's name can be at most " + MAX_NAME + " characters");
            if (c.slots().size() > MAX_SLOTS) throw bad("A combo can have at most " + MAX_SLOTS + " slots");
            for (Slot s : c.slots()) {
                if (s.cardIds().size() > MAX_SLOT_CARDS) throw bad("A slot can list at most " + MAX_SLOT_CARDS + " cards");
            }
            combos.add(c);
        }
        if (setup.draws().size() > MAX_DRAW_CARDS) throw bad("At most " + MAX_DRAW_CARDS + " draw cards");
        Set<Long> seen = new HashSet<>();
        for (DrawCard d : setup.draws()) {
            if (d.cardId() == null) throw bad("A draw card is missing its card");
            if (!seen.add(d.cardId())) throw bad("A card is marked as a draw card twice");
            if (d.draws() < 1 || d.draws() > MAX_DRAWS) throw bad("A draw card draws 1 to " + MAX_DRAWS + " cards");
            if (d.discards() < 0 || d.discards() > MAX_DRAWS) throw bad("A draw card discards 0 to " + MAX_DRAWS + " cards");
            if (d.needs().size() > MAX_SLOT_CARDS) throw bad("A draw card can need at most " + MAX_SLOT_CARDS + " cards");
        }
        if (setup.normalSummons().size() > MAX_NORMAL_SUMMONS) throw bad("At most " + MAX_NORMAL_SUMMONS + " Normal Summon cards");
        if (setup.levelCosts().size() > MAX_DRAW_CARDS) throw bad("At most " + MAX_DRAW_CARDS + " cards with a Level cost");
        Set<Long> costed = new HashSet<>();
        for (LevelCost c : setup.levelCosts()) {
            if (c.cardId() == null) throw bad("A Level cost is missing its card");
            if (!costed.add(c.cardId())) throw bad("A card has two Level costs");
            if (c.levels() < 1 || c.levels() > MAX_COST_LEVELS) throw bad("A Level cost is 1 to " + MAX_COST_LEVELS + " Levels");
        }
        if (setup.groups().size() > MAX_COMBOS) throw bad("A deck can have at most " + MAX_COMBOS + " groups");
        for (Group g : setup.groups()) {
            if (g.name().length() > MAX_NAME) throw bad("A group's name can be at most " + MAX_NAME + " characters");
            if (!comboIds.containsAll(g.comboIds())) throw bad("A group names a combo the deck doesn't have");
        }
        return new Setup(combos, setup.draws(), setup.normalSummons(), setup.levelCosts(), setup.groups());
    }

    private static Set<Long> cardIds(Setup setup) {
        Set<Long> ids = new LinkedHashSet<>();
        setup.combos().forEach(c -> c.slots().forEach(s -> ids.addAll(s.cardIds())));
        setup.draws().forEach(d -> { ids.add(d.cardId()); ids.addAll(d.needs()); });
        ids.addAll(setup.normalSummons());
        setup.levelCosts().forEach(c -> ids.add(c.cardId()));
        return ids;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
