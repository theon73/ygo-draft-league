package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.*;

import static com.ygoleague.duel.engine.Message.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Parses the core's messages into {@link Message}s. Layouts are the core's (API 11.0): prompts in {@code playerop.cpp},
 * events in {@code processor.cpp}. A card's place is either the long form ({@code loc_info}: controller, location,
 * 32-bit sequence, position) or one of several short forms, which differ per message.
 */
final class MessageParser {

    private MessageParser() {}

    /**
     * Every message one of the core's stands for: one, except a swap (YGO-254), which is two moves. The core sends
     * MSG_SWAP for two cards that trade places keeping their zones' numbers (Creature Swap between zones of the same
     * number), and two MSG_MOVEs otherwise; either way, the screen and the bots see two moves.
     */
    static List<Message> parseAll(int type, ByteBuffer body) {
        if (type != MSG_SWAP) return List.of(parse(type, body));
        ByteBuffer b = body.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int code1 = b.getInt();
        CardRef at1 = place(b);
        int code2 = b.getInt();
        CardRef at2 = place(b);
        return List.of(new Move(withCode(at1, code1), new CardRef(code1, at2.controller(), at2.location(), at2.sequence(), at1.position()), 0),
                new Move(withCode(at2, code2), new CardRef(code2, at1.controller(), at1.location(), at1.sequence(), at2.position()), 0));
    }

    static Message parse(int type, ByteBuffer body) {
        ByteBuffer b = body.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        return switch (type) {
            case MSG_RETRY -> new Retry();
            case MSG_WIN -> new Win(u8(b), u8(b));
            case MSG_NEW_TURN -> new NewTurn(u8(b));
            case MSG_NEW_PHASE -> new NewPhase(u16(b));
            case MSG_SUMMONING, MSG_SPSUMMONING, MSG_FLIPSUMMONING -> new Summoning(type, cardLong(b));
            case MSG_CHAINING -> {
                CardRef card = cardLong(b);
                int player = u8(b);
                u8(b);         // where it was activated: location,
                b.getInt();    // sequence
                yield new Chaining(card, player, b.getLong(), b.getInt());
            }
            case MSG_CARD_HINT -> new CardHint(place(b), u8(b), b.getLong());
            case MSG_BECOME_TARGET -> {
                int n = b.getInt();
                List<CardRef> cards = new ArrayList<>(n);
                for (int i = 0; i < n; i++) cards.add(place(b));
                yield new BecomeTarget(List.copyOf(cards));
            }
            case MSG_ATTACK -> {
                CardRef attacker = place(b), target = place(b);
                yield new Attack(attacker, target.location() == 0 ? null : target);
            }
            case MSG_MOVE -> {
                int code = b.getInt();
                CardRef from = place(b), to = place(b);
                long reason = b.remaining() >= 4 ? Integer.toUnsignedLong(b.getInt()) : 0;   // every core path writes one; be safe
                yield new Move(withCode(from, code), withCode(to, code), reason);
            }
            case MSG_POS_CHANGE -> {
                int code = b.getInt(), controller = u8(b), location = u8(b), sequence = u8(b), previous = u8(b);
                yield new PosChange(new CardRef(code, controller, location, sequence, u8(b)), previous);
            }
            case MSG_DRAW -> {
                int player = u8(b);
                int n = b.getInt();
                List<CardRef> cards = new ArrayList<>(n);
                for (int i = 0; i < n; i++) cards.add(new CardRef(b.getInt(), player, Board.LOCATION_HAND, 0, b.getInt()));
                yield new Draw(player, List.copyOf(cards));
            }
            case MSG_DAMAGE, MSG_RECOVER, MSG_PAY_LPCOST -> new LifePoints(type, u8(b), b.getInt());
            case MSG_CHAIN_SOLVING, MSG_CHAIN_SOLVED, MSG_CHAIN_NEGATED, MSG_CHAIN_DISABLED -> new ChainLink(type, u8(b));
            case MSG_CHAIN_END -> new ChainEnd();
            case MSG_TOSS_COIN, MSG_TOSS_DICE -> {
                int player = u8(b), n = u8(b);
                List<Integer> results = new ArrayList<>(n);
                for (int i = 0; i < n; i++) results.add(u8(b));
                yield new Toss(type, player, List.copyOf(results));
            }
            case MSG_SHUFFLE_DECK -> new ShuffleDeck(u8(b));
            case MSG_RANDOM_SELECTED -> {
                int player = u8(b), count = b.getInt();
                List<CardRef> cards = new ArrayList<>(count);
                for (int i = 0; i < count; i++) cards.add(place(b));
                yield new RandomPick(player, List.copyOf(cards));
            }
            case MSG_CONFIRM_CARDS -> new Confirm(u8(b), list(b, MessageParser::cardSeq32));
            case MSG_HINT -> {
                int hint = u8(b), player = u8(b);
                long value = b.getLong();
                if (hint == HINT_SELECTMSG) yield new SelectHint(player, value);
                if (hint == HINT_OPSELECTED) yield new Chose(player, value);
                yield hint >= HINT_RACE && hint <= HINT_NUMBER
                        ? new Hint(hint, player, value, hint == HINT_CODE ? (int) value : 0)
                        : other(type, body);
            }
            case MSG_SELECT_BATTLECMD -> new SelectBattleCmd(u8(b), list(b, MessageParser::activatableShort),
                    list(b, x -> new Attacker(new CardRef(x.getInt(), u8(x), u8(x), u8(x), 0), u8(x) != 0)),
                    u8(b) != 0, u8(b) != 0);
            case MSG_SELECT_IDLECMD -> new SelectIdleCmd(u8(b), list(b, MessageParser::cardSeq32), list(b, MessageParser::cardSeq32),
                    list(b, MessageParser::cardSeq8), list(b, MessageParser::cardSeq32), list(b, MessageParser::cardSeq32),
                    list(b, MessageParser::activatableShort), u8(b) != 0, u8(b) != 0, u8(b) != 0);
            case MSG_SELECT_EFFECTYN -> new SelectEffectYesNo(u8(b), cardLong(b), b.getLong());
            case MSG_SELECT_YESNO -> new SelectYesNo(u8(b), b.getLong());
            case MSG_SELECT_OPTION -> new SelectOption(u8(b), longs(b, u8(b)));
            case MSG_SELECT_CARD -> new SelectCard(u8(b), u8(b) != 0, b.getInt(), b.getInt(), list(b, MessageParser::cardLong));
            case MSG_SELECT_UNSELECT_CARD -> new SelectUnselectCard(u8(b), u8(b) != 0, u8(b) != 0, b.getInt(), b.getInt(),
                    list(b, MessageParser::cardLong), list(b, MessageParser::cardLong));
            case MSG_SELECT_CHAIN -> new SelectChain(u8(b), u8(b), u8(b) != 0, b.getInt(), b.getInt(),
                    list(b, x -> new Activatable(cardLong(x), x.getLong(), u8(x))));
            case MSG_SELECT_PLACE, MSG_SELECT_DISFIELD -> new SelectPlace(u8(b), u8(b), b.getInt(), type == MSG_SELECT_DISFIELD);
            case MSG_SELECT_POSITION -> new SelectPosition(u8(b), b.getInt(), u8(b));
            case MSG_SELECT_TRIBUTE -> new SelectTribute(u8(b), u8(b) != 0, b.getInt(), b.getInt(),
                    list(b, x -> new TributeCard(cardSeq32(x), u8(x))));
            case MSG_SELECT_COUNTER -> new SelectCounter(u8(b), u16(b), u16(b),
                    list(b, x -> new CounterCard(cardSeq8(x), u16(x))));
            case MSG_SELECT_SUM -> new SelectSum(u8(b), u8(b) != 0, b.getInt(), b.getInt(), b.getInt(),
                    list(b, x -> new SumCard(cardLong(x), x.getInt())), list(b, x -> new SumCard(cardLong(x), x.getInt())));
            case MSG_SORT_CARD, MSG_SORT_CHAIN -> new SortCards(u8(b), type == MSG_SORT_CHAIN,
                    list(b, x -> new CardRef(x.getInt(), u8(x), x.getInt(), x.getInt(), 0)));
            case MSG_ANNOUNCE_RACE -> new AnnounceRace(u8(b), u8(b), b.getLong());
            case MSG_ANNOUNCE_ATTRIB -> new AnnounceAttribute(u8(b), u8(b), b.getInt());
            case MSG_ANNOUNCE_CARD -> new AnnounceCard(u8(b), longs(b, u8(b)));
            case MSG_ANNOUNCE_NUMBER -> new AnnounceNumber(u8(b), longs(b, u8(b)));
            case MSG_ROCK_PAPER_SCISSORS -> new RockPaperScissors(u8(b));
            default -> other(type, body);
        };
    }

    /** A message the bots and clients don't read, kept whole. */
    private static Other other(int type, ByteBuffer body) {
        ByteBuffer b = body.duplicate();
        byte[] raw = new byte[b.remaining()];
        b.get(raw);
        return new Other(type, raw);
    }

    static boolean isPrompt(int type) {
        return switch (type) {
            case MSG_SELECT_BATTLECMD, MSG_SELECT_IDLECMD, MSG_SELECT_EFFECTYN, MSG_SELECT_YESNO, MSG_SELECT_OPTION,
                 MSG_SELECT_CARD, MSG_SELECT_CHAIN, MSG_SELECT_PLACE, MSG_SELECT_POSITION, MSG_SELECT_TRIBUTE,
                 MSG_SORT_CHAIN, MSG_SELECT_COUNTER, MSG_SELECT_SUM, MSG_SELECT_DISFIELD, MSG_SORT_CARD,
                 MSG_SELECT_UNSELECT_CARD, MSG_ROCK_PAPER_SCISSORS, MSG_ANNOUNCE_RACE, MSG_ANNOUNCE_ATTRIB,
                 MSG_ANNOUNCE_CARD, MSG_ANNOUNCE_NUMBER -> true;
            default -> false;
        };
    }

    // ---- card forms. Java evaluates arguments left to right, so each reads its fields in order.

    /** {@code loc_info}: code, controller, location, sequence (32), position (32). */
    private static CardRef cardLong(ByteBuffer b) {
        return new CardRef(b.getInt(), u8(b), u8(b), b.getInt(), b.getInt());
    }

    /** {@code loc_info} without a code: controller, location, sequence (32), position (32). All zero is no card. */
    private static CardRef place(ByteBuffer b) {
        return new CardRef(0, u8(b), u8(b), b.getInt(), b.getInt());
    }

    private static CardRef withCode(CardRef c, int code) {
        return new CardRef(code, c.controller(), c.location(), c.sequence(), c.position());
    }

    private static CardRef cardSeq32(ByteBuffer b) {
        return new CardRef(b.getInt(), u8(b), u8(b), b.getInt(), 0);
    }

    private static CardRef cardSeq8(ByteBuffer b) {
        return new CardRef(b.getInt(), u8(b), u8(b), u8(b), 0);
    }

    /** The battle and idle commands' activatable effects: a card without position, the description, the client mode. */
    private static Activatable activatableShort(ByteBuffer b) {
        return new Activatable(cardSeq32(b), b.getLong(), u8(b));
    }

    private static <T> List<T> list(ByteBuffer b, Function<ByteBuffer, T> item) {
        int n = b.getInt();
        List<T> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(item.apply(b));
        return List.copyOf(out);
    }

    private static List<Long> longs(ByteBuffer b, int n) {
        List<Long> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(b.getLong());
        return List.copyOf(out);
    }

    private static int u8(ByteBuffer b) {
        return Byte.toUnsignedInt(b.get());
    }

    private static int u16(ByteBuffer b) {
        return Short.toUnsignedInt(b.getShort());
    }
}
