package com.ygoleague.duel.engine;

import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The card data bots look up, read straight from the card databases without the native core (YGO-143: the bot's
 * rule-coverage report). Nothing can be declared.
 */
public final class CdbCards {

    private CdbCards() {}

    public static Cards open(Path babelCdb) throws Exception {
        CardDb db = new CardDb(CardDb.standard(babelCdb));
        return new Cards() {
            public Optional<CardData> card(int code) {
                CardDb.Card c = db.get(code);
                return c == null ? Optional.empty() : Optional.of(new CardData(c.code(), c.name(), c.type(), c.level(),
                        c.attribute(), c.race(), c.attack(), c.defense()));
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return List.of();
            }
        };
    }
}
