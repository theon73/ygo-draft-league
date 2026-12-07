package com.ygoleague.duel.engine;

import com.ygoleague.duel.bot.Cards;

import java.util.List;
import java.util.Optional;

/** The spike's runners drive {@link Duel} directly, without a {@link DuelEngine}: card lookups straight from the database. */
final class SpikeCards {

    private SpikeCards() {}

    static Cards of(CardDb db) {
        return new Cards() {
            public Optional<DuelEngine.CardData> card(int code) {
                CardDb.Card c = db.get(code);
                return c == null ? Optional.empty() : Optional.of(new DuelEngine.CardData(c.code(), c.name(), c.type(),
                        c.level(), c.attribute(), c.race(), c.attack(), c.defense()));
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return Declarable.candidates(db, opcodes);
            }
        };
    }
}
