package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.DuelEngine.CardData;

import java.util.List;
import java.util.Optional;

/** The card data bots look up: a card's printed stats, and which cards may be declared. {@link DuelEngine} in a duel. */
public interface Cards {

    Optional<CardData> card(int code);

    /** For an announce-card prompt: the declarable cards, always in the same order. */
    List<Integer> declarable(List<Long> opcodes);

    static Cards of(DuelEngine engine) {
        return new Cards() {
            public Optional<CardData> card(int code) {
                return engine.card(code);
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return engine.declarable(opcodes);
            }
        };
    }
}
