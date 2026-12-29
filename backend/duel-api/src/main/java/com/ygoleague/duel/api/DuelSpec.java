package com.ygoleague.duel.api;

import java.util.List;
import java.util.Objects;

/**
 * Everything a duel is, as data (docs/duel-sim-plan.md, "DuelSpec"): modes describe a duel with this and never touch the
 * engine. The spec plus the answers given is the whole duel, so a duel replays from them.
 * <p>
 * Stored and sent as JSON. Every field but {@code seed} and {@code players} is optional and gets its default in the
 * compact constructors, and any field added later must be too, so old specs still replay.
 *
 * @param seed        all of the duel's randomness: deck shuffles, the core's own random choices, a coin toss for
 *                    {@code firstPlayer}. Chosen by the caller, so the caller can replay the duel.
 * @param rules       defaults for both players
 * @param players     exactly two; index 0 and 1 are how results and answers name them, whoever goes first
 * @param firstPlayer 0 or 1: who takes the first turn; {@code null} tosses a coin from the seed
 * @param reveal      a human facing a bot sees what the bot knows (YGO-151, site admins checking the bot's plays): its
 *                    hand, face-down cards and Extra Deck, never its deck. Absent: false. Replays always show this.
 * @param shuffle     how the seed becomes the duel's randomness (YGO-291). {@value #LEGACY_SHUFFLE} (absent, every spec
 *                    before it): the Main Decks shuffled by one {@code java.util.Random} from the seed, whose state a
 *                    player could work out from their own draws, and with it both decks' order. {@value #SECURE_SHUFFLE}:
 *                    each deck shuffled, and the core seeded, from HMAC-SHA256 of the seed, so nothing seen reveals it.
 *                    A spec keeps its own, so old duels replay as they were played; duels against people use the second.
 */
public record DuelSpec(Long seed, Rules rules, List<Player> players, Integer firstPlayer, Boolean reveal, Integer shuffle) {

    public static final int LEGACY_SHUFFLE = 1, SECURE_SHUFFLE = 2;
    /**
     * The most cards a saved duel takes in a Main and an Extra Deck (YGO-293): the rules' 60, and twice the modern 15,
     * for old formats' Fusion Decks. A deck can hold thousands; the duel service refuses more than these.
     */
    public static final int MAX_MAIN = 60, MAX_EXTRA = 30;

    /** A duel without the reveal. */
    public DuelSpec(Long seed, Rules rules, List<Player> players, Integer firstPlayer) {
        this(seed, rules, players, firstPlayer, null, null);
    }

    /** A duel with the legacy shuffle (bot benches and tests: their seeds deal as they always have). */
    public DuelSpec(Long seed, Rules rules, List<Player> players, Integer firstPlayer, Boolean reveal) {
        this(seed, rules, players, firstPlayer, reveal, null);
    }

    public DuelSpec {
        reveal = Boolean.TRUE.equals(reveal);
        shuffle = shuffle == null ? LEGACY_SHUFFLE : shuffle;
        if (shuffle != LEGACY_SHUFFLE && shuffle != SECURE_SHUFFLE)
            throw new IllegalArgumentException("shuffle must be " + LEGACY_SHUFFLE + ", " + SECURE_SHUFFLE + " or absent, got " + shuffle);
        Objects.requireNonNull(seed, "seed is required");
        rules = rules == null ? Rules.DEFAULT : rules;
        players = players == null ? List.of() : List.copyOf(players);
        if (players.size() != 2) throw new IllegalArgumentException("a duel needs exactly 2 players, got " + players.size());
        if (firstPlayer != null && firstPlayer != 0 && firstPlayer != 1)
            throw new IllegalArgumentException("firstPlayer must be 0, 1 or absent (a coin toss), got " + firstPlayer);
    }

    /**
     * @param ruleset      the core's rule preset; MR5 (modern rules) unless a mode says otherwise
     * @param startingLp   Life Points at the start
     * @param startingHand cards drawn at the start
     * @param drawPerTurn  cards drawn in each Draw Phase
     * @param turnSeconds  the turn clock (YGO-148): how long each human player may spend deciding in each turn, from
     *                     {@value #MIN_TURN_SECONDS} to {@value #MAX_TURN_SECONDS}; running out loses the duel. {@code
     *                     null}: no clock (bot duels, and specs from before it)
     */
    public record Rules(Ruleset ruleset, Integer startingLp, Integer startingHand, Integer drawPerTurn, Integer turnSeconds) {

        public static final Rules DEFAULT = new Rules(null, null, null, null, null);
        public static final int MIN_TURN_SECONDS = 30, MAX_TURN_SECONDS = 3600;

        public Rules {
            ruleset = ruleset == null ? Ruleset.MR5 : ruleset;
            startingLp = positive("startingLp", startingLp == null ? 8000 : startingLp);
            startingHand = notNegative("startingHand", startingHand == null ? 5 : startingHand);
            drawPerTurn = notNegative("drawPerTurn", drawPerTurn == null ? 1 : drawPerTurn);
            if (turnSeconds != null && (turnSeconds < MIN_TURN_SECONDS || turnSeconds > MAX_TURN_SECONDS))
                throw new IllegalArgumentException("turnSeconds must be " + MIN_TURN_SECONDS + " to " + MAX_TURN_SECONDS
                        + " or absent, got " + turnSeconds);
        }

        /** Rules without a turn clock. */
        public Rules(Ruleset ruleset, Integer startingLp, Integer startingHand, Integer drawPerTurn) {
            this(ruleset, startingLp, startingHand, drawPerTurn, null);
        }
    }

    /** The engine's rule presets (the core's {@code DUEL_MODE_*}): Master Rules 1 to 5, and the 2005 GOAT format. */
    public enum Ruleset {
        MR1, MR2, MR3, MR4, MR5, GOAT;

        /** The newest Master Rule, a duel's default (YGO-189). */
        public static final int CURRENT_MASTER_RULE = 5;

        /** Master Rule {@code n}, 1 to {@value #CURRENT_MASTER_RULE} (YGO-189). */
        public static Ruleset masterRule(int n) {
            if (n < 1 || n > CURRENT_MASTER_RULE)
                throw new IllegalArgumentException("Master Rule is 1 to " + CURRENT_MASTER_RULE + ", got " + n);
            return values()[n - 1];
        }
    }

    /**
     * One side of the duel. {@code startingLp}, {@code startingHand} and {@code drawPerTurn} override the rules for this
     * player only: difficulty dials, like a boss with 16000 LP.
     *
     * @param controller    who answers this player's prompts
     * @param bot           the bot profile for a bot: "generic" (level 1, the default when absent) or "random" (level 0);
     *                      ignored for a human
     * @param deck          catalog passcodes, as the league app knows them
     * @param effects       effects from the effects library attached to this player; none exist yet, so any is refused
     * @param startingBoard cards on the field (or in the hand, Graveyard, banished) before the duel starts
     * @param plan          a bot's game plan for its deck (YGO-152), by the duel service's id, over its profile; absent:
     *                      none. An id the duel service doesn't know plays without one, so old duels still replay.
     * @param personality   a generic bot's personality preset (YGO-186: "aggressive", "cautious"...), by the duel
     *                      service's id; absent or unknown: balanced, the bot as it played before personalities.
     */
    public record Player(Controller controller, String bot, Deck deck, Integer startingLp, Integer startingHand,
                         Integer drawPerTurn, List<String> effects, List<BoardCard> startingBoard, String plan,
                         String personality) {

        /** A player with the balanced personality. */
        public Player(Controller controller, String bot, Deck deck, Integer startingLp, Integer startingHand,
                      Integer drawPerTurn, List<String> effects, List<BoardCard> startingBoard, String plan) {
            this(controller, bot, deck, startingLp, startingHand, drawPerTurn, effects, startingBoard, plan, null);
        }

        /** A player without a game plan. */
        public Player(Controller controller, String bot, Deck deck, Integer startingLp, Integer startingHand,
                      Integer drawPerTurn, List<String> effects, List<BoardCard> startingBoard) {
            this(controller, bot, deck, startingLp, startingHand, drawPerTurn, effects, startingBoard, null, null);
        }

        public Player {
            controller = controller == null ? Controller.BOT : controller;
            deck = deck == null ? Deck.EMPTY : deck;
            if (startingLp != null) positive("startingLp", startingLp);
            if (startingHand != null) notNegative("startingHand", startingHand);
            if (drawPerTurn != null) notNegative("drawPerTurn", drawPerTurn);
            effects = effects == null ? List.of() : List.copyOf(effects);
            startingBoard = startingBoard == null ? List.of() : List.copyOf(startingBoard);
            plan = plan == null || plan.isBlank() ? null : plan;
            personality = personality == null || personality.isBlank() ? null : personality;
        }

        public int startingLp(Rules rules) {
            return startingLp != null ? startingLp : rules.startingLp();
        }

        public int startingHand(Rules rules) {
            return startingHand != null ? startingHand : rules.startingHand();
        }

        public int drawPerTurn(Rules rules) {
            return drawPerTurn != null ? drawPerTurn : rules.drawPerTurn();
        }
    }

    public enum Controller { HUMAN, BOT }

    /**
     * Catalog passcodes. The Main Deck is shuffled from the seed; the Extra Deck keeps its order.
     *
     * @param ace the deck's ace monster (YGO-243), as the passcodes its copies have in {@code main} and {@code extra}
     *            (more than one when the deck holds it in several artworks). The first time this player summons one
     *            face-up, the duel says so, and the duel screen plays an intro; it changes nothing in the duel itself.
     *            Absent or empty: no ace, as in every spec from before it.
     */
    public record Deck(List<Integer> main, List<Integer> extra, List<Integer> ace) {

        public static final Deck EMPTY = new Deck(null, null, null);

        /** A deck without an ace. */
        public Deck(List<Integer> main, List<Integer> extra) {
            this(main, extra, null);
        }

        public Deck {
            main = main == null ? List.of() : List.copyOf(main);
            extra = extra == null ? List.of() : List.copyOf(extra);
            ace = ace == null ? List.of() : List.copyOf(ace);
        }
    }

    /**
     * A card placed before the duel starts.
     *
     * @param card     catalog passcode
     * @param zone     where it goes
     * @param sequence the zone's column, 0 to 4 from the owner's left (Monster and Spell & Trap Zones only); absent:
     *                 the leftmost free one
     * @param faceDown face-down (Set) instead of face-up
     * @param defense  a monster in Defense Position instead of Attack Position (face-down monsters always are)
     */
    public record BoardCard(Integer card, Zone zone, Integer sequence, Boolean faceDown, Boolean defense) {

        public BoardCard {
            Objects.requireNonNull(card, "a board card needs a card");
            Objects.requireNonNull(zone, "a board card needs a zone");
            if (sequence != null && (zone != Zone.MONSTER && zone != Zone.SPELL_TRAP))
                throw new IllegalArgumentException("only Monster and Spell & Trap Zones take a sequence, not " + zone);
            if (sequence != null && (sequence < 0 || sequence > 4))
                throw new IllegalArgumentException("sequence must be 0 to 4, got " + sequence);
            faceDown = faceDown != null && faceDown;
            defense = faceDown || (defense != null && defense);
        }
    }

    public enum Zone { HAND, MONSTER, SPELL_TRAP, FIELD, GRAVEYARD, BANISHED }

    private static int positive(String name, int value) {
        if (value <= 0) throw new IllegalArgumentException(name + " must be positive, got " + value);
        return value;
    }

    private static int notNegative(String name, int value) {
        if (value < 0) throw new IllegalArgumentException(name + " can't be negative, got " + value);
        return value;
    }
}
