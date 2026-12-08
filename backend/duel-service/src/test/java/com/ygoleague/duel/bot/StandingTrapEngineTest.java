package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fairy Box in the real engine (YGO-123): the bot gets a window at the start of the opponent's Battle Phase and uses it,
 * not the end of their turn. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class StandingTrapEngineTest {

    static final int FAIRY_BOX = 21598948, GEMINI = 69140098, ELF = 15025844;

    @Test
    void fairyBoxGoesOnAtTheStartOfTheOpponentsBattlePhase() {
        // The bot (player 0) goes first with Fairy Box Set; the opponent's first Battle Phase is turn 2, with Gemini Elf.
        Player bot = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(FAIRY_BOX, Zone.SPELL_TRAP, 0, true, null)));
        Player them = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(3L, null, List.of(bot, them), 0))) {
            GenericBot[] bots = {new GenericBot(1, TestEngine.cards()), new GenericBot(2, TestEngine.cards())};
            duel.advance();
            int activatedIn = -1, turn = -1;
            while (!duel.finished() && duel.turn() <= 2 && activatedIn < 0) {
                Prompt p = duel.prompt().orElseThrow();
                int phase = duel.board(p.player()).phase();
                for (Message m : duel.answer(bots[duel.playerAt(p.player())].answer(p, duel.board(p.player())))) {
                    if (m instanceof Chaining c && c.card().code() == FAIRY_BOX) {
                        activatedIn = phase;
                        turn = duel.turn();
                    }
                }
            }
            assertThat(turn).isEqualTo(2);
            assertThat(activatedIn).isEqualTo(Board.BATTLE_START);
        }
    }
}
