package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Message.SelectSum;
import com.ygoleague.duel.engine.Message.SumCard;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Answers to a sum selection (Synchro and Ritual materials, …) that pass the core's checks ({@code playerop.cpp}). */
final class Sums {

    private Sums() {}

    /**
     * The first legal choice found, searching depth-first over the cards in {@code order} (indices into the prompt's
     * cards), so a caller that orders by preference gets a preferred answer. {@code null} if there is none within a
     * node budget.
     */
    static List<Integer> find(SelectSum m, List<Integer> order) {
        List<Integer> mustParams = m.mustSelect().stream().map(SumCard::param).toList();
        int[] params = m.cards().stream().mapToInt(SumCard::param).toArray();
        Deque<Integer> chosen = new ArrayDeque<>();
        int[] budget = {200_000};
        if (search(order, 0, chosen, mustParams, params, m.target(), m.min(), m.max(), m.atLeast(), budget))
            return new ArrayList<>(chosen);
        return null;
    }

    private static boolean search(List<Integer> order, int from, Deque<Integer> chosen, List<Integer> must, int[] params,
                                  int acc, int min, int max, boolean atLeast, int[] budget) {
        if (--budget[0] < 0) return false;
        if (!chosen.isEmpty() && ok(chosen, must, params, acc, min, max, atLeast)) return true;
        if (!atLeast && chosen.size() >= max) return false;
        for (int k = from; k < order.size(); k++) {
            chosen.addLast(order.get(k));
            if (search(order, k + 1, chosen, must, params, acc, min, max, atLeast, budget)) return true;
            chosen.removeLast();
        }
        return false;
    }

    private static boolean ok(Deque<Integer> chosen, List<Integer> must, int[] params, int acc, int min, int max, boolean atLeast) {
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
}
