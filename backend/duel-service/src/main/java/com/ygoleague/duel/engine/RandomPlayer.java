package com.ygoleague.duel.engine;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * Bot level 0: a random legal answer to every prompt the core can ask. Message layouts and answer formats come from
 * the core's {@code playerop.cpp}; each prompt's answer passes the same checks the core makes, so a MSG_RETRY means a
 * bug here. Slightly biased towards moving the duel on (attacking, ending phases) so random duels finish.
 */
final class RandomPlayer {

    static final int MSG_SELECT_BATTLECMD = 10, MSG_SELECT_IDLECMD = 11, MSG_SELECT_EFFECTYN = 12, MSG_SELECT_YESNO = 13,
            MSG_SELECT_OPTION = 14, MSG_SELECT_CARD = 15, MSG_SELECT_CHAIN = 16, MSG_SELECT_PLACE = 18,
            MSG_SELECT_POSITION = 19, MSG_SELECT_TRIBUTE = 20, MSG_SORT_CHAIN = 21, MSG_SELECT_COUNTER = 22,
            MSG_SELECT_SUM = 23, MSG_SELECT_DISFIELD = 24, MSG_SORT_CARD = 25, MSG_SELECT_UNSELECT_CARD = 26,
            MSG_ROCK_PAPER_SCISSORS = 132, MSG_ANNOUNCE_RACE = 140, MSG_ANNOUNCE_ATTRIB = 141, MSG_ANNOUNCE_CARD = 142,
            MSG_ANNOUNCE_NUMBER = 143;

    private static final int LOCATION_MZONE = 0x04, LOCATION_SZONE = 0x08;

    private final Random rng;
    private final CardDb db;

    RandomPlayer(long seed, CardDb db) {
        this.rng = new Random(seed);
        this.db = db;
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

    byte[] answer(Duel.Message m) {
        ByteBuffer b = m.body().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int player = u8(b);
        return switch (m.type()) {
            case MSG_SELECT_BATTLECMD -> battle(b);
            case MSG_SELECT_IDLECMD -> idle(b);
            case MSG_SELECT_EFFECTYN, MSG_SELECT_YESNO -> int32(rng.nextInt(4) == 0 ? 0 : 1);
            case MSG_SELECT_OPTION -> int32(rng.nextInt(u8(b)));
            case MSG_SELECT_CARD -> selectCard(b);
            case MSG_SELECT_TRIBUTE -> tribute(b);
            case MSG_SELECT_UNSELECT_CARD -> unselect(b);
            case MSG_SELECT_CHAIN -> chain(b);
            case MSG_SELECT_PLACE, MSG_SELECT_DISFIELD -> place(b, player);
            case MSG_SELECT_POSITION -> position(b);
            case MSG_SELECT_COUNTER -> counter(b);
            case MSG_SELECT_SUM -> sum(b);
            case MSG_SORT_CARD, MSG_SORT_CHAIN -> new byte[]{-1};   // keep the default order
            case MSG_ROCK_PAPER_SCISSORS -> int32(1 + rng.nextInt(3));
            case MSG_ANNOUNCE_RACE -> announceBits(b, true);
            case MSG_ANNOUNCE_ATTRIB -> announceBits(b, false);
            case MSG_ANNOUNCE_CARD -> announceCard(b);
            case MSG_ANNOUNCE_NUMBER -> int32(rng.nextInt(u8(b)));
            default -> throw new IllegalArgumentException("not a prompt: " + m.type());
        };
    }

    // ---- battle and main phase

    private byte[] battle(ByteBuffer b) {
        int chains = b.getInt();
        skip(b, chains * 19);
        int attacks = b.getInt();
        skip(b, attacks * 8);
        boolean m2 = u8(b) != 0, ep = u8(b) != 0;
        List<int[]> options = new ArrayList<>();   // {t, s}
        for (int i = 0; i < attacks; i++) options.add(new int[]{1, i});
        if (attacks > 0) options.addAll(List.copyOf(options));   // attacking is twice as likely as anything else
        for (int i = 0; i < chains; i++) options.add(new int[]{0, i});
        if (m2) options.add(new int[]{2, 0});
        if (ep) options.add(new int[]{3, 0});
        int[] o = options.get(rng.nextInt(options.size()));
        return int32((o[1] << 16) | o[0]);
    }

    private byte[] idle(ByteBuffer b) {
        int[] sizes = {10, 10, 7, 10, 10, 19};   // summon, special summon, reposition, monster set, spell/trap set, activate
        int[] counts = new int[6];
        for (int t = 0; t < 6; t++) {
            counts[t] = b.getInt();
            skip(b, counts[t] * sizes[t]);
        }
        boolean bp = u8(b) != 0, ep = u8(b) != 0;
        List<int[]> options = new ArrayList<>();
        for (int t = 0; t < 6; t++) for (int i = 0; i < counts[t]; i++) options.add(new int[]{t, i});
        // Moving on is as likely as one action, so a turn does a few things on average and always ends.
        if (bp) options.add(new int[]{6, 0});
        if (ep) options.add(new int[]{7, 0});
        int[] o = options.get(rng.nextInt(options.size()));
        return int32((o[1] << 16) | o[0]);
    }

    private byte[] chain(ByteBuffer b) {
        u8(b);   // spe_count
        boolean forced = u8(b) != 0;
        b.getInt();
        b.getInt();
        int count = b.getInt();
        if (count == 0) return int32(-1);
        if (!forced && rng.nextInt(2) == 0) return int32(-1);
        return int32(rng.nextInt(count));
    }

    // ---- card selections

    private byte[] selectCard(ByteBuffer b) {
        boolean cancelable = u8(b) != 0;
        int min = b.getInt(), max = b.getInt(), count = b.getInt();
        if (cancelable && min == 0 && rng.nextInt(4) == 0) return int32(-1);
        return indices(pick(count, Math.max(min, 1) + rng.nextInt(Math.max(1, max - Math.max(min, 1) + 1))));
    }

    private byte[] tribute(ByteBuffer b) {
        boolean cancelable = u8(b) != 0;
        int min = b.getInt(), max = b.getInt(), count = b.getInt();
        int[] release = new int[count];
        for (int i = 0; i < count; i++) {
            skip(b, 10);
            release[i] = u8(b);
        }
        // The core checks: at most max cards, and their tribute values add up to at least min.
        for (int attempt = 0; attempt < 200; attempt++) {
            List<Integer> order = pick(count, count);
            List<Integer> chosen = new ArrayList<>();
            int total = 0;
            for (int i : order) {
                if (total >= min || chosen.size() >= max) break;
                chosen.add(i);
                total += release[i];
            }
            if (total >= min && chosen.size() <= max && !chosen.isEmpty()) return indices(chosen);
        }
        if (cancelable) return int32(-1);
        throw new IllegalStateException("no legal tribute");
    }

    private byte[] unselect(ByteBuffer b) {
        boolean finishable = u8(b) != 0, cancelable = u8(b) != 0;
        b.getInt();
        b.getInt();
        int select = b.getInt();
        skip(b, select * 14);
        int unselect = b.getInt();
        // Finishing or cancelling when allowed; otherwise add a card. Never take a card back out, which could loop.
        if ((finishable || cancelable) && (select == 0 || rng.nextInt(3) == 0)) return int32(-1);
        int idx = select > 0 ? rng.nextInt(select) : select + rng.nextInt(unselect);
        return concat(int32(1), int32(idx));
    }

    private byte[] counter(ByteBuffer b) {
        b.getShort();
        int need = Short.toUnsignedInt(b.getShort());
        int count = b.getInt();
        int[] has = new int[count];
        for (int i = 0; i < count; i++) {
            skip(b, 7);
            has[i] = Short.toUnsignedInt(b.getShort());
        }
        int[] take = new int[count];
        while (need > 0) {
            int i = rng.nextInt(count);
            if (take[i] < has[i]) {
                take[i]++;
                need--;
            }
        }
        ByteBuffer out = ByteBuffer.allocate(2 * count).order(ByteOrder.LITTLE_ENDIAN);
        for (int t : take) out.putShort((short) t);
        return out.array();
    }

    private byte[] sum(ByteBuffer b) {
        boolean atLeast = u8(b) != 0;   // 0: the sum must be exact (with min..max cards); 1: reach acc with no spare card
        int acc = b.getInt(), min = b.getInt(), max = b.getInt();
        int must = b.getInt();
        List<Integer> mustParams = new ArrayList<>();
        for (int i = 0; i < must; i++) {
            skip(b, 14);
            mustParams.add(b.getInt());
        }
        int count = b.getInt();
        int[] params = new int[count];
        for (int i = 0; i < count; i++) {
            skip(b, 14);
            params[i] = b.getInt();
        }
        // Depth-first over random orders of the cards, with a node budget: hands are small, so this finds an answer.
        List<Integer> order = pick(count, count);
        Deque<Integer> chosen = new ArrayDeque<>();
        int[] budget = {200_000};
        if (searchSum(order, 0, chosen, mustParams, params, acc, min, max, atLeast, budget)) return indices(new ArrayList<>(chosen));
        throw new IllegalStateException("no legal sum for acc=" + acc);
    }

    private boolean searchSum(List<Integer> order, int from, Deque<Integer> chosen, List<Integer> must, int[] params, int acc,
                              int min, int max, boolean atLeast, int[] budget) {
        if (--budget[0] < 0) return false;
        if (!chosen.isEmpty() && sumOk(chosen, must, params, acc, min, max, atLeast)) return true;
        if (!atLeast && chosen.size() >= max) return false;
        for (int k = from; k < order.size(); k++) {
            chosen.addLast(order.get(k));
            if (searchSum(order, k + 1, chosen, must, params, acc, min, max, atLeast, budget)) return true;
            chosen.removeLast();
        }
        return false;
    }

    private static boolean sumOk(Deque<Integer> chosen, List<Integer> must, int[] params, int acc, int min, int max, boolean atLeast) {
        List<Integer> all = new ArrayList<>(must);
        for (int i : chosen) all.add(params[i]);
        if (!atLeast) {
            if (chosen.size() < min || chosen.size() > max) return false;
            return check1(all, 0, acc);
        }
        int sum = 0, mx = 0, mn = Integer.MAX_VALUE;
        for (int op : all) {
            int o1 = op & 0xffff, o2 = op >>> 16;
            int ms = (o2 != 0 && o2 < o1) ? o2 : o1;
            sum += ms;
            mx += Math.max(o1, o2);
            mn = Math.min(mn, ms);
        }
        return !(mx < acc || sum - mn >= acc);
    }

    /** The core's select_sum_check1: each card counts as its first or (if set) second value, and they add up to acc. */
    private static boolean check1(List<Integer> p, int index, int acc) {
        if (acc == 0 || index == p.size()) return false;
        int o1 = p.get(index) & 0xffff, o2 = p.get(index) >>> 16;
        if (index == p.size() - 1) return acc == o1 || acc == o2;
        return (acc > o1 && check1(p, index + 1, acc - o1)) || (o2 > 0 && acc > o2 && check1(p, index + 1, acc - o2));
    }

    // ---- zones, positions, declarations

    private byte[] place(ByteBuffer b, int player) {
        int count = u8(b);
        int flag = b.getInt();   // a set bit is a zone that can't be chosen
        List<byte[]> free = new ArrayList<>();
        for (int bit = 0; bit < 32; bit++) {
            if ((flag & (1 << bit)) != 0) continue;
            // Bits 0-6 own Monster Zones, 8-15 own Spell & Trap Zones (incl. Field and Pendulum), +16 for the opponent's.
            int local = bit % 16;
            if (local == 7) continue;
            boolean mine = bit < 16, mzone = local < 7;
            int seq = mzone ? local : local - 8;
            free.add(new byte[]{(byte) (mine ? player : 1 - player), (byte) (mzone ? LOCATION_MZONE : LOCATION_SZONE), (byte) seq});
        }
        Collections.shuffle(free, rng);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < count; i++) out.writeBytes(free.get(i));
        return out.toByteArray();
    }

    private byte[] position(ByteBuffer b) {
        b.getInt();
        int positions = u8(b);
        List<Integer> options = new ArrayList<>();
        for (int p : new int[]{0x1, 0x2, 0x4, 0x8}) if ((positions & p) != 0) options.add(p);
        return int32(options.get(rng.nextInt(options.size())));
    }

    private byte[] announceBits(ByteBuffer b, boolean race) {
        int count = u8(b);
        long available = race ? b.getLong() : Integer.toUnsignedLong(b.getInt());
        List<Long> bits = new ArrayList<>();
        for (int i = 0; i < 64; i++) if ((available & (1L << i)) != 0) bits.add(1L << i);
        Collections.shuffle(bits, rng);
        long chosen = 0;
        for (int i = 0; i < count; i++) chosen |= bits.get(i);
        if (race) return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(chosen).array();
        return int32((int) chosen);
    }

    private byte[] announceCard(ByteBuffer b) {
        int count = u8(b);
        long[] ops = new long[count];
        for (int i = 0; i < count; i++) ops[i] = b.getLong();
        List<CardDb.Card> ok = db.all().stream().filter(c -> Declarable.test(c, ops)).toList();
        if (ok.isEmpty()) throw new IllegalStateException("no declarable card");
        return int32(ok.get(rng.nextInt(ok.size())).code());
    }

    // ---- helpers

    private List<Integer> pick(int n, int k) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < n; i++) all.add(i);
        Collections.shuffle(all, rng);
        return new ArrayList<>(all.subList(0, Math.min(k, n)));
    }

    /** The core's card-list answer: type 0, a count, then 32-bit indices. */
    private static byte[] indices(List<Integer> idx) {
        ByteBuffer out = ByteBuffer.allocate(8 + 4 * idx.size()).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0).putInt(idx.size());
        idx.forEach(out::putInt);
        return out.array();
    }

    static byte[] int32(int v) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static int u8(ByteBuffer b) {
        return Byte.toUnsignedInt(b.get());
    }

    private static void skip(ByteBuffer b, int n) {
        b.position(b.position() + n);
    }
}
