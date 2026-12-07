package com.ygoleague.duel.engine;

import java.util.ArrayDeque;
import java.util.Deque;

/** The core's {@code is_declarable} (playerop.cpp): a stack program over a card's data that a declared card must pass. */
final class Declarable {

    private static final long ADD = 0x4000000000000000L, SUB = 0x4000000100000000L, MUL = 0x4000000200000000L,
            DIV = 0x4000000300000000L, AND = 0x4000000400000000L, OR = 0x4000000500000000L, NEG = 0x4000000600000000L,
            NOT = 0x4000000700000000L, BAND = 0x4000000800000000L, BOR = 0x4000000900000000L,
            BNOT = 0x4000001000000000L, BXOR = 0x4000001100000000L, LSHIFT = 0x4000001200000000L,
            RSHIFT = 0x4000001300000000L, ALLOW_ALIASES = 0x4000001400000000L, ALLOW_TOKENS = 0x4000001500000000L,
            ISCODE = 0x4000010000000000L, ISSETCARD = 0x4000010100000000L, ISTYPE = 0x4000010200000000L,
            ISRACE = 0x4000010300000000L, ISATTRIBUTE = 0x4000010400000000L, GETCODE = 0x4000010500000000L,
            GETTYPE = 0x4000010700000000L, GETRACE = 0x4000010800000000L, GETATTRIBUTE = 0x4000010900000000L;
    private static final int MARINE_DOLPHIN = 78734254, TWINKLE_MOSS = 13857930;

    /** Every card that passes, in the card database's order. */
    static java.util.List<Integer> candidates(CardDb db, java.util.List<Long> opcodes) {
        long[] ops = opcodes.stream().mapToLong(Long::longValue).toArray();
        return db.all().stream().filter(c -> test(c, ops)).map(CardDb.Card::code).toList();
    }

    static boolean test(CardDb.Card cd, long[] ops) {
        Deque<Long> st = new ArrayDeque<>();
        boolean alias = false, token = false;
        for (long op : ops) {
            if (op == ADD || op == SUB || op == MUL || op == DIV || op == AND || op == OR || op == BAND || op == BOR
                    || op == BXOR || op == LSHIFT || op == RSHIFT) {
                if (st.size() >= 2) {
                    long r = st.pop(), l = st.pop();
                    st.push(op == ADD ? l + r : op == SUB ? l - r : op == MUL ? l * r : op == DIV ? (r == 0 ? 0 : l / r)
                            : op == AND ? b(l != 0 && r != 0) : op == OR ? b(l != 0 || r != 0) : op == BAND ? l & r
                            : op == BOR ? l | r : op == BXOR ? l ^ r : op == LSHIFT ? l << r : l >> r);
                }
            } else if (op == NEG || op == NOT || op == BNOT) {
                if (!st.isEmpty()) {
                    long v = st.pop();
                    st.push(op == NEG ? -v : op == NOT ? b(v == 0) : ~v);
                }
            } else if (op == ISCODE || op == ISTYPE || op == ISRACE || op == ISATTRIBUTE) {
                if (!st.isEmpty()) {
                    long v = st.pop();
                    st.push(op == ISCODE ? b(Integer.toUnsignedLong(cd.code()) == (v & 0xffffffffL))
                            : op == ISTYPE ? Integer.toUnsignedLong(cd.type()) & v
                            : op == ISRACE ? cd.race() & v : Integer.toUnsignedLong(cd.attribute()) & v);
                }
            } else if (op == GETCODE) st.push(Integer.toUnsignedLong(cd.code()));
            else if (op == GETTYPE) st.push(Integer.toUnsignedLong(cd.type()));
            else if (op == GETRACE) st.push(cd.race());
            else if (op == GETATTRIBUTE) st.push(Integer.toUnsignedLong(cd.attribute()));
            else if (op == ISSETCARD) {
                if (!st.isEmpty()) {
                    int set = (int) (long) st.pop();
                    int type = set & 0xfff, sub = set & 0xf000;
                    boolean res = false;
                    for (int sc : cd.setcodes()) if ((sc & 0xfff) == type && (sc & 0xf000 & sub) == sub) res = true;
                    st.push(b(res));
                }
            } else if (op == ALLOW_ALIASES) alias = true;
            else if (op == ALLOW_TOKENS) token = true;
            else st.push(op);
        }
        if (st.size() != 1 || st.peek() == 0) return false;
        int monsterToken = CardDb.TYPE_MONSTER | CardDb.TYPE_TOKEN;
        return cd.code() == MARINE_DOLPHIN || cd.code() == TWINKLE_MOSS
                || ((alias || cd.alias() == 0) && (token || (cd.type() & monsterToken) != monsterToken));
    }

    private static long b(boolean v) {
        return v ? 1 : 0;
    }
}
