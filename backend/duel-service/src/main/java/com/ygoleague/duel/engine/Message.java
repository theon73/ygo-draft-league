package com.ygoleague.duel.engine;

import java.util.List;

/**
 * A message from the core, parsed ({@link MessageParser}). Players are <b>seats</b>: 0 takes the first turn, 1 the
 * second ({@link EngineDuel#seatOf} maps them to the spec's players). Locations, positions, phases and descriptions
 * are the core's own numbers ({@code ocgapi_constants.h}).
 * <p>
 * Every prompt (what a player must answer) is parsed in full, plus the events the host, the bots and the duel screen's
 * log and animations (YGO-115) need; everything else arrives as {@link Other} with its raw body.
 */
public sealed interface Message {

    int MSG_RETRY = 1, MSG_HINT = 2, MSG_WIN = 5, MSG_SELECT_BATTLECMD = 10, MSG_SELECT_IDLECMD = 11, MSG_SELECT_EFFECTYN = 12,
            MSG_SELECT_YESNO = 13, MSG_SELECT_OPTION = 14, MSG_SELECT_CARD = 15, MSG_SELECT_CHAIN = 16,
            MSG_SELECT_PLACE = 18, MSG_SELECT_POSITION = 19, MSG_SELECT_TRIBUTE = 20, MSG_SORT_CHAIN = 21,
            MSG_SELECT_COUNTER = 22, MSG_SELECT_SUM = 23, MSG_SELECT_DISFIELD = 24, MSG_SORT_CARD = 25,
            MSG_SELECT_UNSELECT_CARD = 26, MSG_CONFIRM_CARDS = 31, MSG_SHUFFLE_DECK = 32, MSG_REVERSE_DECK = 37, MSG_NEW_TURN = 40, MSG_NEW_PHASE = 41, MSG_MOVE = 50, MSG_POS_CHANGE = 53,
            MSG_SUMMONING = 60, MSG_SPSUMMONING = 62, MSG_FLIPSUMMONING = 64, MSG_CHAINING = 70, MSG_CHAIN_SOLVING = 72,
            MSG_CHAIN_SOLVED = 73, MSG_BECOME_TARGET = 83, MSG_CHAIN_END = 74, MSG_CHAIN_NEGATED = 75, MSG_CHAIN_DISABLED = 76, MSG_DRAW = 90,
            MSG_DAMAGE = 91, MSG_RECOVER = 92, MSG_PAY_LPCOST = 100, MSG_ATTACK = 110, MSG_TOSS_COIN = 130, MSG_TOSS_DICE = 131,
            MSG_ROCK_PAPER_SCISSORS = 132,
            MSG_ANNOUNCE_RACE = 140, MSG_ANNOUNCE_ATTRIB = 141, MSG_ANNOUNCE_CARD = 142, MSG_ANNOUNCE_NUMBER = 143, MSG_CARD_HINT = 160;
    /** The core's swap of two cards' places (Creature Swap): parsed into two {@link Move}s (YGO-254). */
    int MSG_SWAP = 55, MSG_RANDOM_SELECTED = 81;
    /** Not the core's: the duel service's own {@link Cause} (YGO-254). */
    int MSG_CAUSE = -2;

    /** The core's message type ({@code MSG_*}). */
    int type();

    // ---- events

    /** The last answer broke the prompt's rules; the prompt stands and needs another answer. */
    record Retry() implements Message {
        public int type() { return MSG_RETRY; }
    }

    /** The duel is over. {@code player} 2 is a draw. {@code reason} is the core's {@code WIN_REASON_*}, e.g. 1 for LP 0. */
    record Win(int player, int reason) implements Message {
        public int type() { return MSG_WIN; }

        public boolean draw() { return player == 2; }
    }

    record NewTurn(int player) implements Message {
        public int type() { return MSG_NEW_TURN; }
    }

    /** {@code phase} is the core's {@code PHASE_*} bit, e.g. 0x4 Main Phase 1, 0x8 Battle Start. */
    record NewPhase(int phase) implements Message {
        public int type() { return MSG_NEW_PHASE; }
    }

    /**
     * A monster is being summoned ({@code type} {@link #MSG_SUMMONING}, {@link #MSG_SPSUMMONING} or
     * {@link #MSG_FLIPSUMMONING}): the moment the opponent can respond to it. {@code card.code()} is 0 when it's
     * Special Summoned face-down.
     * <p>
     * {@code ace} isn't the core's: {@link EngineDuel} sets it in what the seats see ({@link Board#recent()}) on the first
     * face-up summon of its deck's ace by each player (YGO-243), for the duel screen's intro.
     */
    record Summoning(int type, CardRef card, boolean ace) implements Message {

        /** A summon as the core reports it. */
        public Summoning(int type, CardRef card) {
            this(type, card, false);
        }
    }

    /** A card or effect is activated: link {@code link} of the chain, by {@code player}. */
    record Chaining(CardRef card, int player, long description, int link) implements Message {
        public int type() { return MSG_CHAINING; }
    }

    /**
     * A note the core puts on a card on the field (YGO-123): {@code hint} {@link #CHINT_TURN} is a turn count
     * (Wave-Motion Cannon's charge), the others a declared Type, Attribute, card or number. Places only, no codes.
     */
    record CardHint(CardRef card, int hint, long value) implements Message {
        public int type() { return MSG_CARD_HINT; }
    }

    int CHINT_TURN = 1;

    /**
     * Cards became the targets of the chain link being activated (YGO-122: the bot's dodges read them). Places only,
     * no codes.
     */
    record BecomeTarget(List<CardRef> cards) implements Message {
        public int type() { return MSG_BECOME_TARGET; }
    }

    /** An attack is declared; {@code target} is {@code null} for a direct attack. Neither has a code. */
    record Attack(CardRef attacker, CardRef target) implements Message {
        public int type() { return MSG_ATTACK; }
    }

    /**
     * A card moved: drawn by effect, summoned, Set, sent to the Graveyard, banished, returned, or moved between zones.
     * Both places carry the card's code (0 where the seat can't see it: {@link Sight}). {@code reason} is the core's
     * {@code REASON_*} bits, e.g. {@link #REASON_BATTLE} with {@link #REASON_DESTROY} for a monster destroyed by battle.
     */
    record Move(CardRef from, CardRef to, long reason) implements Message {
        public int type() { return MSG_MOVE; }
    }

    /**
     * A face-up card on the field whose effect moved the next {@link Move}'s card without a chain link of its own
     * (YGO-254): Meltiel, Sage of the Sky destroying a card as a Counter Trap resolves. Not from the core: the duel
     * service asks the core (in Lua: the moved card's reason effect) and says so just before the move.
     */
    record Cause(CardRef by) implements Message {
        public int type() { return MSG_CAUSE; }
    }

    long REASON_DESTROY = 0x1, REASON_BATTLE = 0x20, REASON_SPSUMMON = 0x800;

    /** A card on the field changed position (flipped, or between Attack and Defense): {@code card.position()} is the new one. */
    record PosChange(CardRef card, int previousPosition) implements Message {
        public int type() { return MSG_POS_CHANGE; }
    }

    /** {@code player} drew {@code cards} (in their hand, without sequences; a code is 0 where the seat can't see it). */
    record Draw(int player, List<CardRef> cards) implements Message {
        public int type() { return MSG_DRAW; }
    }

    /** {@code player}'s Life Points went down by damage ({@link #MSG_DAMAGE}) or a cost ({@link #MSG_PAY_LPCOST}), or up ({@link #MSG_RECOVER}). */
    record LifePoints(int type, int player, int amount) implements Message {
        /** The change, signed: negative for damage and costs. */
        public int change() { return type == MSG_RECOVER ? amount : -amount; }
    }

    /**
     * A chain link: starts to resolve ({@link #MSG_CHAIN_SOLVING}), has resolved ({@link #MSG_CHAIN_SOLVED}), had its
     * activation negated ({@link #MSG_CHAIN_NEGATED}) or its effect negated ({@link #MSG_CHAIN_DISABLED}).
     */
    record ChainLink(int type, int link) implements Message {}

    /** The chain has fully resolved. */
    record ChainEnd() implements Message {
        public int type() { return MSG_CHAIN_END; }
    }

    /**
     * Coins tossed ({@link #MSG_TOSS_COIN}: each result 1 heads, 0 tails) or dice rolled ({@link #MSG_TOSS_DICE}: 1-6)
     * for {@code player}, before the effect uses them (YGO-116).
     */
    record Toss(int type, int player, List<Integer> results) implements Message {
        public boolean coins() { return type == MSG_TOSS_COIN; }
    }

    /**
     * Cards shown to {@code player} alone (YGO-182: Mind Haxorz and Seal of the Ancients show the opponent's Set cards;
     * a revealed hand card). Other seats see only the places ({@link Sight}).
     */
    record Confirm(int player, List<CardRef> cards) implements Message {
        public Confirm {
            cards = List.copyOf(cards);
        }

        public int type() { return MSG_CONFIRM_CARDS; }
    }

    /** {@code player}'s Deck was shuffled. */
    record ShuffleDeck(int player) implements Message {
        public int type() { return MSG_SHUFFLE_DECK; }
    }

    /** Any message not parsed yet: its type and its body as the core sent it (little-endian). */
    /**
     * A player's declaration, which the core tells the duel about (YGO-121): {@code hint} {@link #HINT_RACE} or
     * {@link #HINT_ATTRIB} ({@code value} the bits declared), {@link #HINT_CODE} (a card's name: {@code code}), or
     * {@link #HINT_NUMBER} (a number or Level). {@code player} is who declared. Public: both players see it.
     */
    record Hint(int hint, int player, long value, int code) implements Message {
        public int type() { return MSG_HINT; }
    }

    /**
     * An option a player picked when an effect asked them to choose (YGO-255: the Type an Ordeal of a Traveler's attacker
     * calls; a coin's call): {@code description} is the option's string, as the prompt's options carry them. Public.
     */
    record Chose(int player, long description) implements Message {
        public int type() { return MSG_HINT; }
    }

    /**
     * Cards {@code player} picked at random (YGO-255: Ordeal of a Traveler picks one from the defender's hand), at their
     * places then. The core sends no codes: {@link EngineDuel} fills them in, and {@link Sight} blanks them for a seat
     * that can't see the cards.
     */
    record RandomPick(int player, List<CardRef> cards) implements Message {
        public int type() { return MSG_RANDOM_SELECTED; }
    }

    int HINT_SELECTMSG = 3, HINT_OPSELECTED = 4, HINT_RACE = 6, HINT_ATTRIB = 7, HINT_CODE = 8, HINT_NUMBER = 9;

    /**
     * What the card pick about to be asked of {@code player} (a seat) is for (YGO-121): the scripts' {@code HINTMSG_*}
     * number, e.g. 501 discard, 509 Special Summon. Not an event: {@link EngineDuel} hands it to the prompt it precedes.
     */
    record SelectHint(int player, long message) implements Message {
        public int type() { return MSG_HINT; }
    }

    record Other(int type, byte[] body) implements Message {}

    // ---- what the prompts list

    /** A card where it is now. {@code position} is 0 where the core doesn't send one. */
    record CardRef(int code, int controller, int location, int sequence, int position) {}

    /** An effect that can be activated: the card, which of its effects ({@code description}), and how the client shows it. */
    record Activatable(CardRef card, long description, int clientMode) {}

    record Attacker(CardRef card, boolean canAttackDirectly) {}

    /** A card in a tribute: {@code releaseParam} is how many tributes it counts as. */
    record TributeCard(CardRef card, int releaseParam) {}

    /** A card with counters on it. */
    record CounterCard(CardRef card, int counters) {}

    /** A card in a sum selection: its value is the low 16 bits of {@code param}, a second possible value the high 16. */
    record SumCard(CardRef card, int param) {}

    // ---- prompts: the duel waits until {@code player} answers

    sealed interface Prompt extends Message {
        int player();
    }

    record SelectBattleCmd(int player, List<Activatable> activatable, List<Attacker> attackers, boolean canMain2,
                           boolean canEnd) implements Prompt {
        public int type() { return MSG_SELECT_BATTLECMD; }
    }

    record SelectIdleCmd(int player, List<CardRef> summonable, List<CardRef> specialSummonable,
                         List<CardRef> repositionable, List<CardRef> monsterSettable, List<CardRef> spellSettable,
                         List<Activatable> activatable, boolean canBattle, boolean canEnd, boolean canShuffle)
            implements Prompt {
        public int type() { return MSG_SELECT_IDLECMD; }
    }

    record SelectEffectYesNo(int player, CardRef card, long description) implements Prompt {
        public int type() { return MSG_SELECT_EFFECTYN; }
    }

    record SelectYesNo(int player, long description) implements Prompt {
        public int type() { return MSG_SELECT_YESNO; }
    }

    record SelectOption(int player, List<Long> options) implements Prompt {
        public int type() { return MSG_SELECT_OPTION; }
    }

    record SelectCard(int player, boolean cancelable, int min, int max, List<CardRef> cards) implements Prompt {
        public int type() { return MSG_SELECT_CARD; }
    }

    /** Pick cards one at a time; {@code unselect} are the ones already picked, which can be taken back. */
    record SelectUnselectCard(int player, boolean finishable, boolean cancelable, int min, int max,
                              List<CardRef> select, List<CardRef> unselect) implements Prompt {
        public int type() { return MSG_SELECT_UNSELECT_CARD; }
    }

    record SelectChain(int player, int specialCount, boolean forced, int hintTiming, int opponentHintTiming,
                       List<Activatable> chains) implements Prompt {
        public int type() { return MSG_SELECT_CHAIN; }
    }

    /**
     * Pick {@code count} zones. {@code blockedZones} has a bit set for each zone that can't be picked: bits 0-6 the
     * player's Monster Zones (5 and 6 the Extra Monster Zones), 8-15 their Spell & Trap Zones (13 the Field Zone),
     * plus 16 for the opponent's. {@code disableField}: picking zones to disable (MSG_SELECT_DISFIELD).
     */
    record SelectPlace(int player, int count, int blockedZones, boolean disableField) implements Prompt {
        public int type() { return disableField ? MSG_SELECT_DISFIELD : MSG_SELECT_PLACE; }
    }

    /** {@code positions}: the allowed positions as {@code POS_*} bits. */
    record SelectPosition(int player, int code, int positions) implements Prompt {
        public int type() { return MSG_SELECT_POSITION; }
    }

    record SelectTribute(int player, boolean cancelable, int min, int max, List<TributeCard> cards) implements Prompt {
        public int type() { return MSG_SELECT_TRIBUTE; }
    }

    /** Remove {@code count} counters of {@code counterType} in total from these cards. */
    record SelectCounter(int player, int counterType, int count, List<CounterCard> cards) implements Prompt {
        public int type() { return MSG_SELECT_COUNTER; }
    }

    /**
     * Pick cards whose values add up to {@code target}: exactly, with {@code min} to {@code max} cards; or, when
     * {@code atLeast}, reaching it with no card to spare. {@code mustSelect} are in the sum already.
     */
    record SelectSum(int player, boolean atLeast, int target, int min, int max, List<SumCard> mustSelect,
                     List<SumCard> cards) implements Prompt {
        public int type() { return MSG_SELECT_SUM; }
    }

    /** Order cards (or, when {@code chain}, simultaneous effects in a chain). */
    record SortCards(int player, boolean chain, List<CardRef> cards) implements Prompt {
        public int type() { return chain ? MSG_SORT_CHAIN : MSG_SORT_CARD; }
    }

    /** Declare {@code count} Monster Types from {@code available} ({@code RACE_*} bits). */
    record AnnounceRace(int player, int count, long available) implements Prompt {
        public int type() { return MSG_ANNOUNCE_RACE; }
    }

    /** Declare {@code count} Attributes from {@code available} ({@code ATTRIBUTE_*} bits). */
    record AnnounceAttribute(int player, int count, int available) implements Prompt {
        public int type() { return MSG_ANNOUNCE_ATTRIB; }
    }

    /** Declare a card name; the card must pass {@code opcodes}, a stack program over its data ({@link Declarable}). */
    record AnnounceCard(int player, List<Long> opcodes) implements Prompt {
        public int type() { return MSG_ANNOUNCE_CARD; }
    }

    record AnnounceNumber(int player, List<Long> options) implements Prompt {
        public int type() { return MSG_ANNOUNCE_NUMBER; }
    }

    record RockPaperScissors(int player) implements Prompt {
        public int type() { return MSG_ROCK_PAPER_SCISSORS; }
    }
}
