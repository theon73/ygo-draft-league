package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Ydk;
import com.ygoleague.duel.engine.Message.Prompt;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link EngineDuel#reshuffleDecks} (YGO-234, the paired-branch training data): from one position, each playout gets
 * its own cards to come, the same for the same count, and the duel plays on. Needs the native core.
 */
@Tag("engine")
class ReshuffleEngineTest {

    @Test
    void reshufflingGivesEachCountItsOwnDeckOrderAndLeavesTheRestAlone() throws Exception {
        DuelSpec spec = spec();
        List<List<Integer>> orders = new ArrayList<>();
        for (int times = 0; times <= 2; times++) {
            try (EngineDuel duel = TestEngine.get().start(spec)) {
                playTo(duel, 6);
                Board before = duel.board(0);
                List<Integer> deck0 = duel.deckOrder(0);
                duel.reshuffleDecks(times);
                List<Integer> after = duel.deckOrder(0);
                assertThat(after).containsExactlyInAnyOrderElementsOf(deck0);
                assertThat(duel.board(0).me().hand()).isEqualTo(before.me().hand());
                assertThat(duel.scriptErrors()).isEmpty();
                orders.add(after);
                playTo(duel, 400);   // and the duel plays on
                assertThat(duel.scriptErrors()).isEmpty();
            }
        }
        assertThat(orders.get(1)).isNotEqualTo(orders.get(0));
        assertThat(orders.get(2)).isNotEqualTo(orders.get(1));
        try (EngineDuel again = TestEngine.get().start(spec)) {   // the same count, the same order
            playTo(again, 6);
            again.reshuffleDecks(1);
            assertThat(again.deckOrder(0)).isEqualTo(orders.get(1));
        }
    }

    private static DuelSpec spec() throws Exception {
        Deck demise = Ydk.read(Path.of("src/spike/decks/demise-koa.ydk"));
        Player p = new Player(DuelSpec.Controller.BOT, Bots.GENERIC, demise, null, null, null, null, null, null);
        return new DuelSpec(5L, null, List.of(p, p), 0);
    }

    /** Plays {@code answers} answers with generic bots (or until the duel ends). */
    private static void playTo(EngineDuel duel, int answers) {
        Cards cards = Cards.of(TestEngine.get());
        Bot[] bots = {Bots.create(Bots.GENERIC, null, 1L, cards), Bots.create(Bots.GENERIC, null, 2L, cards)};
        duel.advance();
        for (int i = 0; i < answers && !duel.finished(); i++) {
            Prompt p = duel.prompt().orElseThrow();
            duel.answer(bots[p.player()].answer(p, duel.board(p.player())));
        }
    }
}
