package com.ygoleague.duel.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Encodes answers to prompts in the core's format ({@code playerop.cpp}, little-endian). Which encoder fits which
 * prompt is noted on each; the core checks the answer and replies {@link Message.Retry} if it breaks the prompt's rules.
 */
public final class Answers {

    private Answers() {}

    /** Battle and idle commands: {@code t} is the kind of action, {@code s} the index in that kind's list. */
    public static byte[] command(int t, int s) {
        return int32((s << 16) | t);
    }

    /** Effect yes/no, yes/no. */
    public static byte[] yesNo(boolean yes) {
        return int32(yes ? 1 : 0);
    }

    /**
     * One number: an option's index (select option, announce number, chain), a position bit (select position), a
     * card code (announce card), rock-paper-scissors (1 to 3).
     */
    public static byte[] index(int i) {
        return int32(i);
    }

    /** Cancel, or don't chain, or finish a select-unselect. */
    public static byte[] none() {
        return int32(-1);
    }

    /** Select card, tribute, sum: indices into the prompt's list. */
    public static byte[] cards(List<Integer> indices) {
        ByteBuffer out = buffer(8 + 4 * indices.size());
        out.putInt(0).putInt(indices.size());
        indices.forEach(out::putInt);
        return out.array();
    }

    /** Select-unselect: one card, an index into {@code select} followed by {@code unselect}. */
    public static byte[] pickOne(int index) {
        return buffer(8).putInt(1).putInt(index).array();
    }

    /** Select counter: how many to remove from each card, in the prompt's order. */
    public static byte[] counters(int[] take) {
        ByteBuffer out = buffer(2 * take.length);
        for (int t : take) out.putShort((short) t);
        return out.array();
    }

    /** Sort cards or chain: keep the order the core proposed. */
    public static byte[] defaultOrder() {
        return new byte[]{-1};
    }

    /** Sort cards: each card's new place, in the order the prompt listed them (0 first: the top of the Deck). */
    public static byte[] order(int[] places) {
        byte[] out = new byte[places.length];
        for (int i = 0; i < places.length; i++) out[i] = (byte) places[i];
        return out;
    }

    /** Announce race: the chosen {@code RACE_*} bits. */
    public static byte[] race(long bits) {
        return buffer(8).putLong(bits).array();
    }

    /** Announce attribute: the chosen {@code ATTRIBUTE_*} bits. */
    public static byte[] attribute(int bits) {
        return int32(bits);
    }

    private static byte[] int32(int v) {
        return buffer(4).putInt(v).array();
    }

    private static ByteBuffer buffer(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }
}
