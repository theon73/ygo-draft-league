package com.ygoleague.duel.bot;

import java.util.HashMap;
import java.util.Map;

/**
 * The opponent's unseen pool (YGO-232, design doc "The unseen pool"): their decklist minus every copy of a card the bot
 * can see or knows about now. Their hand, their face-down cards and their deck are all drawn from it, so the chance
 * that a hidden card is of some kind follows from the pool's make-up alone (exact odds, drawing without replacement).
 * The pool knows nothing the bot can't: it is built from the decklist and from what is shown.
 */
final class UnseenPool {

    private final Map<Integer, Integer> main = new HashMap<>();
    private final Map<Integer, Integer> extra = new HashMap<>();

    /**
     * @param main  their Main Deck as listed, by code with copies
     * @param extra their Extra Deck as listed
     */
    UnseenPool(Map<Integer, Integer> main, Map<Integer, Integer> extra) {
        this.main.putAll(main);
        this.extra.putAll(extra);
    }

    /** A copy of {@code code} the bot has seen: out of the Main Deck's count if it's there, else the Extra Deck's. */
    void seen(int code) {
        if (code == 0) return;
        Map<Integer, Integer> from = main.containsKey(code) ? main : extra;
        from.computeIfPresent(code, (k, n) -> n > 1 ? n - 1 : null);
    }

    Map<Integer, Integer> main() {
        return Map.copyOf(main);
    }

    Map<Integer, Integer> extra() {
        return Map.copyOf(extra);
    }

    int mainSize() {
        return main.values().stream().mapToInt(Integer::intValue).sum();
    }

    int extraSize() {
        return extra.values().stream().mapToInt(Integer::intValue).sum();
    }

    /**
     * The chance that at least one of {@code drawn} cards, drawn without replacement from {@code pool} cards of which
     * {@code hits} are of a kind, is of that kind: 1 - C(pool - hits, drawn) / C(pool, drawn). More cards drawn than the
     * pool holds (the pool ran short: a card seen twice, a card taken from the bot) draws the whole pool.
     */
    static double atLeastOne(int pool, int hits, int drawn) {
        if (drawn <= 0 || hits <= 0 || pool <= 0) return 0;
        hits = Math.min(hits, pool);
        drawn = Math.min(drawn, pool);
        double none = 1;
        for (int i = 0; i < drawn; i++) {
            if (pool - hits - i <= 0) return 1;
            none *= (double) (pool - hits - i) / (pool - i);
        }
        return 1 - none;
    }
}
