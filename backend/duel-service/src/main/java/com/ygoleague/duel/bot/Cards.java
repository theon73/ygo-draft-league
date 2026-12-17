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

    /** A card's script, when the engine is there to read it (none in unit tests). */
    default Optional<String> script(int code) {
        return Optional.empty();
    }

    /**
     * A Pendulum card's printed Scale (YGO-220: Stargazer Magician's is 1, though it reads 4 alone in a Pendulum Zone);
     * 0 when unknown.
     */
    default int scale(int code) {
        return 0;
    }

    /** The engine's code for a catalog passcode (they differ for a few prize cards); the same number otherwise. */
    default int engineCode(int catalogPasscode) {
        return catalogPasscode;
    }

    public static Cards of(DuelEngine engine) {
        return new Cards() {
            public Optional<CardData> card(int code) {
                return engine.card(code);
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return engine.declarable(opcodes);
            }

            public int engineCode(int catalogPasscode) {
                return engine.engineCode(catalogPasscode);
            }

            public Optional<String> script(int code) {
                return engine.script(code);
            }

            public int scale(int code) {
                return engine.scale(code);
            }
        };
    }
}
