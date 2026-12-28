package com.ygoleague.duels;

import com.ygoleague.banlist.BanStatus;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.DeckService;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Practice duels (YGO-112, Theo's call): one of your decks against the generic bot playing another deck.
 * <p>
 * Decks come from two places (YGO-132): finished Gauntlet decks (yours, and others' once their Gauntlet has ended: until
 * then their picks are private, and a duel would show them card by card), and your own decks from the deck editor, each
 * variant a deck of its own. The bot's deck is one you choose, or a random one of a category: Gauntlet decks (the same
 * card pool as yours, for a Gauntlet deck; any, for an editor deck), your decks, or the site's bot decks (YGO-150: all
 * of them, or one folder's), which editor decks default to once there are any.
 * <p>
 * The duel lobby (YGO-127, Theo's choices): a ban list (none, or any official one) that both decks must keep to, checked
 * here since the engine doesn't; Life Points, with a separate value for the bot as a handicap; starting hand and draws per
 * turn; who goes first. Every setting is optional and defaults to what a practice duel was before the lobby.
 * <p>
 * Editor decks can hold any card. The duel service says which ones the engine can't play (refused) and which are outside
 * the pools it's tested against (allowed, with a note naming the tested pools: the service's list, never one kept here).
 */
@Service
public class Practice {

    /** Where a deck came from: a Gauntlet draft, the deck editor (YGO-132), or the site's bot decks (YGO-150). */
    public enum Source { GAUNTLET, EDITOR, BOT }

    /**
     * A deck: one of yours that can start a practice duel, or one the bot can play. {@code id} is the Gauntlet player's
     * public id, or an editor deck's variant's (its base has one too). {@code gauntlet} the Gauntlet's name. For an editor
     * deck: {@code deckId} its deck (variants of one deck share it), {@code variant} the variant's name (null: the base),
     * {@code folders} its folder path, outermost first (the lobby's deck picker builds its tree from these); for a bot
     * deck, its folder's name. A bot deck's {@code banListId} is its folder's list.
     * {@code banListId} the list the deck is built for, if official (the lobby's default). {@code tcgCutoff} null for an
     * editor deck without a format. {@code draftedAt}: when a Gauntlet deck was finished (null for editor decks).
     * {@code view}: a bot deck's page in the deck editor, which everyone may look at (YGO-227); null for the others.
     */
    public record Deck(String id, String name, String owner, boolean mine, Source source, String gauntlet, String deckId,
                       String variant, List<String> folders, LocalDate tcgCutoff, int cards, Long banListId,
                       java.time.Instant draftedAt, String view) {}

    /**
     * What the lobby sends; everything but {@code deck} is optional. {@code opponent} absent: a random deck of the
     * category {@code random} (absent: the default for your deck), and for bot decks of the folder {@code botFolder}
     * (absent: any bot deck). {@code reveal}: show the bot's hand and face-down cards (YGO-151, site admins only).
     * {@code botFormat} (YGO-159): random bot decks from the folders whose ban list is {@code banList}, in place of
     * {@code botFolder}.
     */
    public record Settings(String deck, String opponent, Source random, Long banList, Integer startingLp, Integer botLp,
                           Integer startingHand, Integer drawPerTurn, FirstPlayer firstPlayer, String botFolder, Boolean reveal,
                           Boolean botFormat, Integer masterRule, Boolean hardBot) {

        public Settings {
            // YGO-263: the hard bot, opted in to; missing (older pages) reads as today's bot.
            hardBot = Boolean.TRUE.equals(hardBot);
            // YGO-189: the Master Rule the duel plays, 1 to 5; missing reads as the current one.
            masterRule = masterRule == null ? DuelSpec.Ruleset.CURRENT_MASTER_RULE : masterRule;
            firstPlayer = firstPlayer == null ? FirstPlayer.COIN : firstPlayer;
            reveal = Boolean.TRUE.equals(reveal);
            botFormat = Boolean.TRUE.equals(botFormat);
        }
    }

    public enum FirstPlayer { COIN, ME, BOT }

    /** A card a deck has more copies of than the ban list allows. */
    public record Violation(String card, String status, int copies, int allowed) {}

    /** A deck's cards the engine can't play (a duel is refused), and those outside the tested pools (allowed). */
    public record CardNotes(List<String> unplayable, List<String> untested) {}

    /**
     * The lobby's check. {@code opponent} is null for a random deck; then {@code randomDecks} counts the decks of the
     * category the bot could draw (those that keep to the list and that the engine can play; with none, a copy of yours).
     * {@code deckCards} and {@code opponentCards} are null when the duel service can't be asked; {@code testedPools} the
     * pools the engine is tested against, as the duel service names them.
     */
    public record Check(List<Violation> deck, List<Violation> opponent, int randomDecks, CardNotes deckCards,
                        CardNotes opponentCards, List<String> testedPools) {}

    /** Limits on the lobby's numbers: anything in them makes a duel that works. */
    static final int MAX_LP = 100_000, MAX_HAND = 20, MAX_DRAW = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String DECK_COLUMNS = """
            select p.id, p.deck_name, u.display_name, p.user_id, g.name, g.tcg_cutoff,
                   (select count(*) from gauntlet_offer o where o.player_id = p.id and o.chosen_card_id is not null),
                   (select r.ban_list_id from ban_list_revision r where r.id = g.ban_list_revision_id), p.finished_at
            from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
            """;

    /** A card of a loaded deck, one per copy: the artwork's passcode and the card's first (what the engine surely has). */
    private record Card(long cardId, String name, int passcode, int firstPasscode) {}

    /**
     * A deck ready for a duel. {@code all}: every card the ban list counts (an editor deck's Side Deck too).
     * {@code cutoff}: a Gauntlet deck's pool, or an editor deck's format cutoff (may be null). {@code ace}: the card id
     * of an editor or bot deck's ace (YGO-243), null for none.
     */
    private record Loaded(String id, Source source, String label, List<Card> main, List<Card> extra, List<Card> all,
                          LocalDate cutoff, Long ace) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final Duels duels;
    private final DuelServiceClient service;
    private final DeckService decks;
    private final tools.jackson.databind.json.JsonMapper json;
    private final BotDecks bots;

    public Practice(JdbcClient db, PublicIds ids, Duels duels, DuelServiceClient service, DeckService decks,
                    tools.jackson.databind.json.JsonMapper json, BotDecks bots) {
        this.json = json;
        this.bots = bots;
        this.db = db;
        this.ids = ids;
        this.duels = duels;
        this.service = service;
        this.decks = decks;
    }

    /** Your decks: finished Gauntlet decks, newest first, then your editor decks and their variants. */
    public List<Deck> decks(long userId) {
        List<Deck> out = new ArrayList<>(db.sql(DECK_COLUMNS + " where p.user_id = ? and p.finished_at is not null order by p.finished_at desc")
                .param(userId).query((rs, n) -> deckOf(rs, userId)).list());
        out.addAll(editorDecks(userId));
        return out;
    }

    /**
     * The decks the bot can play against your deck {@code deckId}: finished Gauntlet decks whose picks are public (their
     * Gauntlet ended) or that are yours (of the same pool, for a Gauntlet deck of yours; any, for an editor deck), then
     * your editor decks, then the site's bot decks (hidden ones only for admins, marked; YGO-153). Includes the deck itself.
     */
    public List<Deck> opponents(long userId, String deckId) {
        return opponents(userId, deckId, false);
    }

    public List<Deck> opponents(long userId, String deckId, boolean admin) {
        Loaded mine = load(userId, deckId).orElseThrow(Practice::noDeck);
        List<Deck> out = new ArrayList<>(gauntletOpponents(userId, mine));
        out.addAll(editorDecks(userId));
        out.addAll(botDecks(admin));
        return out;
    }

    /** The bot decks' folders, for the lobby's "a random bot deck from…" (YGO-150). */
    public List<BotDecks.Folder> botFolders() {
        return bots.folders();
    }

    /**
     * What keeps a bot deck out of duels, for the admin page (YGO-150): cards over its folder's ban list (a random draw
     * under that list skips it), and cards the engine can't play (null when the duel service can't say).
     */
    public record BotDeckNotes(List<Violation> banList, List<String> unplayable) {}

    /** Every bot deck's notes, by its public id. */
    public Map<String, BotDeckNotes> botDeckNotes() {
        List<BotDecks.BotDeck> all = bots.decks();
        Map<String, Loaded> loaded = new LinkedHashMap<>();
        for (BotDecks.BotDeck b : all) bots.list(b.id()).ifPresent(l -> loaded.put(b.id(), listed(b.id(), Source.BOT, l, null)));
        Optional<Map<Integer, DuelServiceClient.CardSupport>> support = support(List.copyOf(loaded.values()));
        Map<Long, Map<Long, BanStatus>> lists = new HashMap<>();
        Map<String, BotDeckNotes> out = new LinkedHashMap<>();
        for (BotDecks.BotDeck b : all) {
            Loaded l = loaded.get(b.id());
            if (l == null) continue;
            Map<Long, BanStatus> list = b.banListId() == null ? Map.of() : lists.computeIfAbsent(b.banListId(), this::banList);
            out.put(b.id(), new BotDeckNotes(violations(l, list), support.map(s -> notes(l, s).unplayable()).orElse(null)));
        }
        return out;
    }

    /** The lobby's check: your deck and the bot's (or the random category's) against the ban list {@code banListId}. */
    public Check check(long userId, String deckId, String opponentId, Source random, Long banListId) {
        return check(userId, deckId, opponentId, random, null, banListId, false, false);
    }

    /**
     * The lobby's check, the random bot decks drawn from the folder {@code botFolder} (null: all of them), or with
     * {@code botFormat} from the folders whose ban list is {@code banListId} (YGO-159).
     */
    public Check check(long userId, String deckId, String opponentId, Source random, String botFolder, Long banListId, boolean botFormat,
                       boolean admin) {
        Loaded mine = load(userId, deckId).orElseThrow(Practice::noDeck);
        Map<Long, BanStatus> list = banList(banListId);
        Loaded theirs = opponentId == null ? null : opponent(userId, mine, opponentId, admin);
        Optional<Map<Integer, DuelServiceClient.CardSupport>> support = support(theirs == null ? List.of(mine) : List.of(mine, theirs));
        List<String> pools = support.isPresent() ? testedPools : List.of();
        if (theirs == null) {
            List<Loaded> candidates = randomCandidates(userId, mine, categoryFor(mine, random), botFolders(botFolder, botFormat, banListId), list);
            return new Check(violations(mine, list), null, candidates.size(), support.map(s -> notes(mine, s)).orElse(null), null, pools);
        }
        return new Check(violations(mine, list), violations(theirs, list), 0, support.map(s -> notes(mine, s)).orElse(null),
                support.map(s -> notes(theirs, s)).orElse(null), pools);
    }

    /**
     * Starts a practice duel from the lobby's settings. 400 for a setting out of range, a deck that breaks the ban list,
     * or a card the engine can't play.
     */
    public UUID start(long userId, Settings s) {
        return start(userId, s, false);
    }

    /**
     * {@link #start(long, Settings)} for a user who may be a site admin: only they may duel with the bot's cards shown
     * (YGO-151, to check its plays); 403 for anyone else asking.
     */
    public UUID start(long userId, Settings s, boolean admin) {
        if (s.reveal() && !admin) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only site admins can see the bot's cards");
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        Loaded mine = load(userId, s.deck()).orElseThrow(Practice::noDeck);
        range("Life Points", s.startingLp(), 1, MAX_LP);
        range("The bot's Life Points", s.botLp(), 1, MAX_LP);
        range("The Master Rule", s.masterRule(), 1, DuelSpec.Ruleset.CURRENT_MASTER_RULE);
        range("The starting hand", s.startingHand(), 0, MAX_HAND);
        range("Cards drawn per turn", s.drawPerTurn(), 0, MAX_DRAW);
        if (mine.main().isEmpty()) throw bad("Your deck has no Main Deck cards");
        fits("Your", mine);
        Map<Long, BanStatus> list = banList(s.banList());

        List<Violation> yours = violations(mine, list);
        if (!yours.isEmpty()) throw bad("Your deck breaks the ban list: " + describe(yours));
        Loaded theirs;
        if (s.opponent() != null) {
            theirs = opponent(userId, mine, s.opponent(), admin);
            if (theirs.main().isEmpty()) throw bad("The bot's deck has no Main Deck cards");
            fits("The bot's", theirs);
            List<Violation> broken = violations(theirs, list);
            if (!broken.isEmpty()) throw bad("The bot's deck breaks the ban list: " + describe(broken));
        } else {
            // Any deck of the category that keeps to the list and that the engine can play; failing that, a mirror match.
            List<Loaded> candidates = randomCandidates(userId, mine, categoryFor(mine, s.random()),
                    botFolders(s.botFolder(), s.botFormat(), s.banList()), list);
            theirs = candidates.isEmpty() ? mine : candidates.get(RANDOM.nextInt(candidates.size()));
        }
        // An older duel service (deployed before YGO-132) can't say which cards it plays: duel as before, first passcodes.
        Map<Integer, DuelServiceClient.CardSupport> support = support(List.of(mine, theirs)).orElse(null);
        if (support != null) {
            List<String> cant = notes(mine, support).unplayable();
            if (!cant.isEmpty()) throw bad("The duel engine can't play these cards in your deck yet: " + String.join(", ", cant));
            cant = notes(theirs, support).unplayable();
            if (!cant.isEmpty()) throw bad("The duel engine can't play these cards in the bot's deck yet: " + String.join(", ", cant));
        }

        DuelSpec.Rules rules = new DuelSpec.Rules(DuelSpec.Ruleset.masterRule(s.masterRule()), s.startingLp(), s.startingHand(),
                s.drawPerTurn());
        Integer botLp = s.botLp() != null && !s.botLp().equals(rules.startingLp()) ? s.botLp() : null;
        Integer first = switch (s.firstPlayer()) {
            case COIN -> null;
            case ME -> 0;
            case BOT -> 1;
        };
        // A bot deck's game plan (YGO-152) goes with it; other decks play the generic bot alone.
        String plan = theirs.source() == Source.BOT ? bots.plan(theirs.id()) : null;
        DuelSpec spec = new DuelSpec(RANDOM.nextLong(), rules, List.of(
                new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, duelDeck(mine, support), null, null, null, null, null),
                new DuelSpec.Player(DuelSpec.Controller.BOT, s.hardBot() ? HARD_BOT : null, duelDeck(theirs, support), botLp, null, null,
                        null, null, plan)), first,
                s.reveal(), DuelSpec.SECURE_SHUFFLE);   // YGO-291
        return duels.start(userId, spec, Duels.PRACTICE, theirs.label(), s.deck());
    }

    // ---- duels against a person (YGO-148)

    /**
     * A user's deck for a duel against a person, checked as the practice lobby checks yours: Main Deck cards, the ban
     * list {@code banListId} (null: none), cards the engine can play. {@code whose} begins the errors ("Your", "Alex's").
     *
     * @throws ResponseStatusException 404 for a deck that isn't the user's, 400 for one that can't be played
     */
    public DuelSpec.Deck personDeck(long userId, String deckId, Long banListId, String whose) {
        Loaded d = load(userId, deckId).orElseThrow(Practice::noDeck);
        if (d.main().isEmpty()) throw bad(whose + " deck has no Main Deck cards");
        fits(whose, d);
        List<Violation> broken = violations(d, banList(banListId));
        if (!broken.isEmpty()) throw bad(whose + " deck breaks the ban list: " + describe(broken));
        Map<Integer, DuelServiceClient.CardSupport> support = support(List.of(d)).orElse(null);
        if (support != null) {
            List<String> cant = notes(d, support).unplayable();
            if (!cant.isEmpty()) throw bad("The duel engine can't play these cards in " + ("Your".equals(whose) ? "your" : whose)
                    + " deck yet: " + String.join(", ", cant));
        }
        return duelDeck(d, support);
    }

    /** A deck of the user's by name, as the lobby shows it; null if it's gone. */
    public String deckLabel(long userId, String deckId) {
        return load(userId, deckId).map(Loaded::label).orElse(null);
    }

    // ---- hand tests (YGO-137)

    /**
     * A hand test's settings: your deck (a variant's id, or a finished Gauntlet deck's), cards of its Main Deck to start
     * in the hand (card ids, a card twice for two copies; the rest of the hand is drawn), and whether you go second (you
     * start with 6 cards instead of 5). Everything but {@code deck} is optional: a random hand, going first.
     */
    public record HandTest(String deck, List<Long> hand, Boolean second) {
        public HandTest {
            hand = hand == null ? List.of() : hand.stream().filter(java.util.Objects::nonNull).toList();
            second = Boolean.TRUE.equals(second);
        }

        int handSize() {
            return second ? 6 : 5;
        }
    }

    /** A new deal of a hand test: either setting absent keeps the duel's. */
    public record Deal(List<Long> hand, Boolean second) {}

    /** A hand test as its duel page shows it: the settings, and the Main Deck's cards to choose the hand from. */
    public record HandTestView(String deck, List<Long> hand, boolean second, List<HandCard> cards) {}

    /** A Main Deck card: its id, name, the artwork it's played in, and how many copies. */
    public record HandCard(long cardId, String name, long passcode, int copies) {}

    /**
     * The opponent's deck in a hand test (Theo, 2026-12-08): 40 copies of a vanilla it never plays, with a hand and a
     * draw each turn as usual, so your cards that hit the opponent's hand or deck (Hand Destruction, Delinquent Duo,
     * Confiscation) have something to hit. Mokey Mokey: Level 1, 300 ATK, no effect.
     */
    static final int FODDER = 27288416, FODDER_COPIES = 40;

    /**
     * Starts a hand test (Theo, 2026-12-08): your deck against an opponent that does nothing (the duel service's passive
     * bot with a deck of {@link #FODDER}), with the chosen cards in your opening hand and the rest drawn. Going second is
     * modelled as 6 cards in hand on turn 1 (no waiting for the opponent's turn; the engine still counts it as turn 1, so
     * no attacks). It replaces your earlier hand tests, so there's only ever one. No ban list: it's for trying starts. 400
     * for a chosen card the Main Deck doesn't have (enough copies of) or one the engine can't play.
     */
    public UUID handTest(long userId, HandTest t) {
        if (!service.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        Loaded mine = load(userId, t.deck()).orElseThrow(Practice::noDeck);
        if (mine.main().isEmpty()) throw bad("Your deck has no Main Deck cards");
        fits("Your", mine);
        if (t.hand().size() > t.handSize()) throw bad("Choose at most " + t.handSize() + " cards for your opening hand");
        // The chosen copies leave the deck for the hand.
        List<Card> rest = new ArrayList<>(mine.main()), chosen = new ArrayList<>();
        for (long cardId : t.hand()) {
            Card c = rest.stream().filter(x -> x.cardId() == cardId).findFirst()
                    .orElseThrow(() -> bad("Your Main Deck doesn't have that many copies of a card you chose"));
            rest.remove(c);
            chosen.add(c);
        }
        Map<Integer, DuelServiceClient.CardSupport> support = support(List.of(mine)).orElse(null);
        if (support != null) {
            List<String> cant = notes(mine, support).unplayable();
            if (!cant.isEmpty()) throw bad("The duel engine can't play these cards in your deck yet: " + String.join(", ", cant));
        }
        Loaded deck = new Loaded(mine.id(), mine.source(), mine.label(), rest, mine.extra(), mine.all(), mine.cutoff(), mine.ace());
        List<DuelSpec.BoardCard> hand = chosen.stream()
                .map(c -> new DuelSpec.BoardCard(code(c, support), DuelSpec.Zone.HAND, null, null, null)).toList();
        DuelSpec spec = new DuelSpec(RANDOM.nextLong(), null, List.of(
                new DuelSpec.Player(DuelSpec.Controller.HUMAN, null, duelDeck(deck, support), null,
                        t.handSize() - chosen.size(), null, null, hand),
                new DuelSpec.Player(DuelSpec.Controller.BOT, PASSIVE_BOT,
                        new DuelSpec.Deck(java.util.Collections.nCopies(FODDER_COPIES, FODDER), List.of()), null, null, null, null, null)),
                0, null, DuelSpec.SECURE_SHUFFLE);   // YGO-291
        // The earlier hand tests go first, so the cap on unfinished duels never counts them.
        for (UUID old : duels.handTests(userId)) duels.delete(old, userId);
        UUID id = duels.start(userId, spec, Duels.HAND_TEST, mine.label(), t.deck());
        duels.rememberHandTest(id, userId, json.writeValueAsString(t));
        return id;
    }

    /** A new deal of a hand test, replacing it: its settings, with whatever {@code deal} changes (chosen cards, turn order). */
    public UUID newHand(long userId, UUID duel, Deal deal) {
        HandTest t = settings(userId, duel);
        return handTest(userId, new HandTest(t.deck(),
                deal != null && deal.hand() != null ? deal.hand() : t.hand(),
                deal != null && deal.second() != null ? deal.second() : t.second()));
    }

    /** A hand test's settings and its deck's Main Deck cards, for the duel page's hand slots. 404 unless it's yours. */
    public HandTestView handTestView(long userId, UUID duel) {
        HandTest t = settings(userId, duel);
        Loaded mine = load(userId, t.deck()).orElseThrow(Practice::noDeck);
        Map<Long, HandCard> cards = new LinkedHashMap<>();
        for (Card c : mine.main()) {
            HandCard h = cards.get(c.cardId());
            cards.put(c.cardId(), new HandCard(c.cardId(), c.name(), c.passcode(), h == null ? 1 : h.copies() + 1));
        }
        return new HandTestView(mine.label(), t.hand(), t.second(), List.copyOf(cards.values()));
    }

    private HandTest settings(long userId, UUID duel) {
        return json.readValue(duels.handTest(duel, userId), HandTest.class);
    }

    /**
     * The duel service's hard bot (its {@code Bots.HARD}, YGO-263): it plays its options out before choosing, seconds a
     * turn. A duel service older than YGO-263 refuses the profile, so it must be deployed first.
     */
    static final String HARD_BOT = "hard";

    /** The duel service's bot that does nothing (its {@code Bots.PASSIVE}). */
    static final String PASSIVE_BOT = "passive";

    // ---- decks

    /** Your deck by id: a finished Gauntlet deck of yours, or one of your editor decks' variants. */
    private Optional<Loaded> load(long userId, String deckId) {
        Optional<Long> player = ids.decode(PublicIdType.GAUNTLET_PLAYER, deckId);
        if (player.isPresent()) return owns(userId, player.get()) ? Optional.of(gauntlet(player.get())) : Optional.empty();
        return decks.duelList(userId, deckId).map(l -> editor(deckId, l, editorCutoff(userId, deckId)));
    }

    /** A deck the bot may play against {@code mine}: one of {@link #opponents}. 404 otherwise. */
    private Loaded opponent(long userId, Loaded mine, String opponentId, boolean admin) {
        Optional<Long> player = ids.decode(PublicIdType.GAUNTLET_PLAYER, opponentId);
        if (player.isPresent()) {
            // YGO-212: a Gauntlet's own bots, for its players whose decks are done (as two players may duel then).
            boolean ok = db.sql("""
                            select count(*) from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                            where p.id = ? and p.finished_at is not null
                              and (g.status = 'ENDED' or p.user_id = ?
                                   or p.user_id in (select id from app_user where system_key like 'gauntlet-bot%')
                                      and exists (select 1 from gauntlet_player me where me.gauntlet_id = g.id and me.user_id = ?
                                                  and me.finished_at is not null))
                              and (? or g.tcg_cutoff = ?)""")
                    .params(player.get(), userId, userId, mine.source() == Source.EDITOR, mine.cutoff()).query(Integer.class).single() > 0;
            if (!ok) throw noOpponent();
            return gauntlet(player.get());
        }
        if (bots.isBotDeckId(opponentId)) {
            // YGO-291: a hidden one (new, or kept out of the lobby) only for site admins, as the lobby lists them; its id
            // alone was enough before.
            if (!admin && bots.hidden(opponentId)) throw noOpponent();
            return bots.list(opponentId).map(l -> listed(opponentId, Source.BOT, l, null)).orElseThrow(Practice::noOpponent);
        }
        return decks.duelList(userId, opponentId).map(l -> editor(opponentId, l, null)).orElseThrow(Practice::noOpponent);
    }

    /** Theo: an editor deck defaults to the site's bot decks once there are any; otherwise (and for Gauntlet decks) Gauntlet decks. */
    private Source categoryFor(Loaded mine, Source chosen) {
        if (chosen != null) return chosen;
        return mine.source() == Source.EDITOR && !bots.ids(null).isEmpty() ? Source.BOT : Source.GAUNTLET;
    }

    /** The decks a random opponent is drawn from: the category's, not the one you're playing, keeping to the list and playable. */
    /**
     * The folders random bot decks come from: {@code botFolder}, or with {@code botFormat} those whose ban list is
     * {@code banListId} (YGO-159: maybe none); null for all of them.
     */
    private List<String> botFolders(String botFolder, boolean botFormat, Long banListId) {
        if (botFormat) return bots.folders().stream().filter(f -> java.util.Objects.equals(f.banListId(), banListId))
                .map(BotDecks.Folder::id).toList();
        return botFolder == null ? null : List.of(botFolder);
    }

    /** {@code botFolders}: where random bot decks come from (null: every folder). */
    private List<Loaded> randomCandidates(long userId, Loaded mine, Source category, List<String> botFolders, Map<Long, BanStatus> list) {
        List<Loaded> all = new ArrayList<>();
        if (category == Source.GAUNTLET) {
            db.sql("""
                            select p.id from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                            where p.finished_at is not null and (g.status = 'ENDED' or p.user_id = ?) and (? or g.tcg_cutoff = ?)""")
                    .params(userId, mine.source() == Source.EDITOR, mine.cutoff()).query(Long.class).list()
                    .forEach(p -> all.add(gauntlet(p)));
        } else if (category == Source.BOT) {
            List<String> deckIds = botFolders == null ? bots.ids(null) : botFolders.stream().flatMap(f -> bots.ids(f).stream()).toList();
            for (String id : deckIds) bots.list(id).ifPresent(l -> all.add(listed(id, Source.BOT, l, null)));
        } else {
            for (DeckService.DuelDeck d : decks.duelDecks(userId)) {
                if (d.main() > 0) decks.duelList(userId, d.variantId()).ifPresent(l -> all.add(editor(d.variantId(), l, d.cutoff())));
            }
        }
        List<Loaded> legal = all.stream().filter(l -> !l.id().equals(mine.id()) && !l.main().isEmpty() && violations(l, list).isEmpty()).toList();
        Optional<Map<Integer, DuelServiceClient.CardSupport>> support = support(legal);
        return support.map(s -> legal.stream().filter(l -> notes(l, s).unplayable().isEmpty()).toList()).orElse(legal);
    }

    private List<Deck> gauntletOpponents(long userId, Loaded mine) {
        return db.sql(DECK_COLUMNS + """
                         where p.finished_at is not null and (g.status = 'ENDED' or p.user_id = ?) and (? or g.tcg_cutoff = ?)
                        order by (p.user_id = ?) desc, p.finished_at desc""")
                .params(userId, mine.source() == Source.EDITOR, mine.cutoff(), userId).query((rs, n) -> deckOf(rs, userId)).list();
    }

    private List<Deck> editorDecks(long userId) {
        return decks.duelDecks(userId).stream()
                .map(d -> new Deck(d.variantId(), d.variant() == null ? d.deck() : d.deck() + " › " + d.variant(), null, true,
                        Source.EDITOR, null, d.deckId(), d.variant(), d.folders(), d.cutoff(), d.main(), d.officialList(), null, null))
                .toList();
    }

    private List<Deck> botDecks(boolean admin) {
        return bots.decks().stream()
                .filter(b -> admin || !b.hidden())
                .map(b -> new Deck(b.id(), b.hidden() ? b.name() + " (hidden)" : b.name(), null, false, Source.BOT, null, null, null, List.of(b.folder()), null,
                        b.main(), b.banListId(), null, b.view()))
                .toList();
    }

    private LocalDate editorCutoff(long userId, String variantId) {
        return decks.duelDecks(userId).stream().filter(d -> d.variantId().equals(variantId)).findFirst()
                .map(DeckService.DuelDeck::cutoff).orElse(null);
    }

    /**
     * The user's own playable Gauntlet deck: finished, or (once the drafting has ended) any deck with picks, as Gauntlet
     * results count it (YGO-149: a Gauntlet duel plays the deck the results would).
     */
    private boolean owns(long userId, long playerId) {
        return db.sql("""
                        select count(*) from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id
                        where p.id = ? and p.user_id = ?
                          and (p.finished_at is not null
                               or g.status = 'ENDED' and exists (select 1 from gauntlet_offer f where f.player_id = p.id and f.chosen_card_id is not null))""")
                .params(playerId, userId).query(Integer.class).single() > 0;
    }

    /** A Gauntlet deck: its picks in order (Main Deck) and the Extra Deck cards its bundles gave. */
    private Loaded gauntlet(long playerId) {
        record Row(String deckName, String owner, String gauntlet, LocalDate cutoff) {}
        Row r = db.sql("""
                        select p.deck_name, u.display_name, g.name, g.tcg_cutoff
                        from gauntlet_player p join gauntlet g on g.id = p.gauntlet_id join app_user u on u.id = p.user_id
                        where p.id = ?""").param(playerId)
                .query((rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getDate(4).toLocalDate())).single();
        List<Card> main = db.sql("""
                        select c.id, c.name, c.passcodes[1] from gauntlet_offer o join card c on c.id = o.chosen_card_id
                        where o.player_id = ? order by o.pick_number""").param(playerId)
                .query((rs, n) -> new Card(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getInt(3))).list();
        List<Card> extra = db.sql("""
                        select c.id, c.name, c.passcodes[1] from gauntlet_extra_card x join card c on c.id = x.card_id
                        where x.player_id = ? order by x.pick_number, x.id""").param(playerId)
                .query((rs, n) -> new Card(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getInt(3))).list();
        List<Card> all = new ArrayList<>(main);
        all.addAll(extra);
        String label = deckName(r.deckName(), r.owner(), playerId) + " (" + r.gauntlet() + ")";
        return new Loaded(ids.encode(PublicIdType.GAUNTLET_PLAYER, playerId), Source.GAUNTLET, label, main, extra, all, r.cutoff(), null);
    }

    /** An editor deck's variant: its Main and Extra Deck for the duel; the Side Deck counts for the ban list only. */
    private static Loaded editor(String id, DeckService.DuelList l, LocalDate cutoff) {
        return listed(id, Source.EDITOR, l, cutoff);
    }

    /** A deck given as a list of cards: an editor deck's variant, or a bot deck (YGO-150, no Side Deck). */
    private static Loaded listed(String id, Source source, DeckService.DuelList l, LocalDate cutoff) {
        java.util.function.Function<List<DeckService.DuelCard>, List<Card>> cards = list -> list.stream()
                .map(c -> new Card(c.cardId(), c.name(), (int) c.passcode(), (int) c.firstPasscode())).toList();
        List<Card> main = cards.apply(l.main()), extra = cards.apply(l.extra());
        List<Card> all = new ArrayList<>(main);
        all.addAll(extra);
        all.addAll(cards.apply(l.side()));
        return new Loaded(id, source, l.name(), main, extra, all, cutoff, l.aceCardId());
    }

    private Deck deckOf(java.sql.ResultSet rs, long userId) throws java.sql.SQLException {
        long pid = rs.getLong(1);
        return new Deck(ids.encode(PublicIdType.GAUNTLET_PLAYER, pid), deckName(rs.getString(2), rs.getString(3), pid),
                rs.getString(3), rs.getLong(4) == userId, Source.GAUNTLET, rs.getString(5), null, null, List.of(), rs.getDate(6).toLocalDate(),
                rs.getInt(7), (Long) rs.getObject(8), rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant(), null);
    }

    /** The deck's name as the Gauntlet shows it (GauntletService: its own, or "<player> - Gauntlet <id>"). */
    private String deckName(String chosen, String owner, long playerId) {
        return chosen != null ? chosen : owner + " - Gauntlet " + ids.encode(PublicIdType.GAUNTLET_PLAYER, playerId);
    }

    // ---- the engine's cards

    private volatile List<String> testedPools = List.of();

    /** What the duel service says about the decks' cards (every artwork's passcode, and each card's first); empty if it can't be asked. */
    private Optional<Map<Integer, DuelServiceClient.CardSupport>> support(List<Loaded> loaded) {
        if (!service.configured()) return Optional.empty();
        Set<Integer> passcodes = new HashSet<>();
        for (Loaded l : loaded) for (Card c : l.all()) { passcodes.add(c.passcode()); passcodes.add(c.firstPasscode()); }
        if (passcodes.isEmpty()) return Optional.of(Map.of());
        try {
            DuelServiceClient.Support s = service.support(passcodes);
            testedPools = s.testedPools();
            Map<Integer, DuelServiceClient.CardSupport> out = new HashMap<>();
            s.cards().forEach(c -> out.put(c.passcode(), c));
            return Optional.of(out);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** A card plays if its artwork or (failing that) its first passcode does. */
    private static boolean playable(Card c, Map<Integer, DuelServiceClient.CardSupport> s) {
        return ok(s.get(c.passcode()), true) || ok(s.get(c.firstPasscode()), true);
    }

    private static boolean ok(DuelServiceClient.CardSupport c, boolean playable) {
        return c != null && (playable ? c.playable() : c.tested());
    }

    /** The deck's cards the engine can't play, and those outside the tested pools (each name once, Main and Extra only). */
    private static CardNotes notes(Loaded l, Map<Integer, DuelServiceClient.CardSupport> s) {
        Set<String> unplayable = new java.util.TreeSet<>(), untested = new java.util.TreeSet<>();
        List<Card> dueled = new ArrayList<>(l.main());
        dueled.addAll(l.extra());
        for (Card c : dueled) {
            if (!playable(c, s)) unplayable.add(c.name());
            else if (!ok(s.get(c.passcode()), false) && !ok(s.get(c.firstPasscode()), false)) untested.add(c.name());
        }
        return new CardNotes(List.copyOf(unplayable), List.copyOf(untested));
    }

    /**
     * The deck as the engine takes it: each card's artwork passcode, or its first when the engine lacks that artwork.
     * Its ace (YGO-243) goes along as the codes its copies have here: none when this list doesn't hold the card.
     */
    private static DuelSpec.Deck duelDeck(Loaded l, Map<Integer, DuelServiceClient.CardSupport> s) {
        java.util.function.Function<List<Card>, List<Integer>> codes = cards -> cards.stream().map(c -> code(c, s)).toList();
        List<Integer> ace = l.ace() == null ? List.of() : java.util.stream.Stream.concat(l.main().stream(), l.extra().stream())
                .filter(c -> c.cardId() == l.ace()).map(c -> code(c, s)).distinct().toList();
        return new DuelSpec.Deck(codes.apply(l.main()), codes.apply(l.extra()), ace);
    }

    /** One card as the engine takes it: its artwork's passcode, or its first when the engine lacks that artwork. */
    private static int code(Card c, Map<Integer, DuelServiceClient.CardSupport> s) {
        return s != null && ok(s.get(c.passcode()), true) ? c.passcode() : c.firstPasscode();
    }

    // ---- the ban list

    /** An official ban list's latest revision, card id to status; empty for none. 400 for a list that isn't official. */
    private Map<Long, BanStatus> banList(Long banListId) {
        if (banListId == null) return Map.of();
        Optional<Long> revision = db.sql("""
                        select r.id from ban_list l join ban_list_revision r on r.ban_list_id = l.id
                        where l.id = ? and l.official_key is not null order by r.revision desc limit 1""")
                .param(banListId).query(Long.class).optional();
        if (revision.isEmpty()) throw bad("No such ban list");
        Map<Long, BanStatus> entries = new LinkedHashMap<>();
        db.sql("select card_id, status from ban_list_entry where revision_id = ?").param(revision.get())
                .query((rs, n) -> entries.put(rs.getLong(1), BanStatus.valueOf(rs.getString(2)))).list();
        return entries;
    }

    /** The deck's cards with more copies than {@code list} allows, by name. */
    private static List<Violation> violations(Loaded deck, Map<Long, BanStatus> list) {
        if (list.isEmpty()) return List.of();
        Map<Long, Integer> copies = new LinkedHashMap<>();
        Map<Long, String> names = new HashMap<>();
        for (Card c : deck.all()) {
            copies.merge(c.cardId(), 1, Integer::sum);
            names.put(c.cardId(), c.name());
        }
        List<Violation> out = new ArrayList<>();
        copies.forEach((card, n) -> {
            BanStatus status = list.get(card);
            if (status != null && n > status.maxCopies()) out.add(new Violation(names.get(card), status.name(), n, status.maxCopies()));
        });
        out.sort(java.util.Comparator.comparing(Violation::card));
        return out;
    }

    private static String describe(List<Violation> violations) {
        return String.join(", ", violations.stream().map(v -> v.card() + " (" + v.copies() + ", "
                + (v.allowed() == 0 ? "Forbidden" : v.allowed() + " allowed") + ")").toList());
    }

    private static void range(String what, Integer value, int min, int max) {
        if (value != null && (value < min || value > max))
            throw bad(what + " must be " + min + " to " + max + ", not " + value);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException noDeck() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck of yours");
    }

    /** 400 for a deck bigger than a duel takes (YGO-293; the duel service refuses one too). */
    private static void fits(String whose, Loaded d) {
        if (d.main().size() > DuelSpec.MAX_MAIN)
            throw bad(whose + " deck has " + d.main().size() + " Main Deck cards: a duel takes at most " + DuelSpec.MAX_MAIN);
        if (d.extra().size() > DuelSpec.MAX_EXTRA)
            throw bad(whose + " deck has " + d.extra().size() + " Extra Deck cards: a duel takes at most " + DuelSpec.MAX_EXTRA);
    }

    private static ResponseStatusException noOpponent() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such deck for the bot");
    }
}
