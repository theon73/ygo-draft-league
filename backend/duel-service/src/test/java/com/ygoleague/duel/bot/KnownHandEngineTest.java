package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message.*;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A search in the real engine (YGO-184): the core shows the searched card to the other player, so the bot knows it's in
 * the opponent's hand. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class KnownHandEngineTest {

    static final int REINFORCEMENT = 32807846, GOBLIN = 78658564, ELF = 15025844;
    static final int ACTIVATE = 5, END_TURN = 7;

    @Test
    void theBotKnowsTheWarriorTheOpponentSearched() {
        List<Integer> deck = new ArrayList<>(Collections.nCopies(39, ELF));
        deck.add(GOBLIN);
        Player me = new Player(null, null, new Deck(deck, null), null, 0, null, null,
                List.of(new BoardCard(REINFORCEMENT, Zone.HAND, null, null, null)));
        Player bot = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null, List.of());
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(6L, null, List.of(me, bot), 0))) {
            int mine = duel.seatOf(0);
            GenericBot mySide = new GenericBot(1, TestEngine.cards()), them = new GenericBot(2, TestEngine.cards());
            duel.advance();
            int theirAnswers = 0;
            while (theirAnswers < 3 && !duel.finished()) {
                Prompt p = duel.prompt().orElseThrow();
                byte[] a;
                if (p.player() != mine) {
                    a = them.answer(p, duel.board(p.player()));
                    if (duel.turn() >= 2) theirAnswers++;
                } else if (p instanceof SelectIdleCmd idle) {
                    int r = -1;
                    for (int i = 0; i < idle.activatable().size(); i++) if (idle.activatable().get(i).card().code() == REINFORCEMENT) r = i;
                    a = r >= 0 ? Answers.command(ACTIVATE, r) : Answers.command(END_TURN, 0);
                } else if (p instanceof SelectCard pick) {
                    int g = 0;
                    for (int i = 0; i < pick.cards().size(); i++) if (pick.cards().get(i).code() == GOBLIN) g = i;
                    a = Answers.cards(List.of(g));
                } else {
                    a = mySide.answer(p, duel.board(p.player()));
                }
                duel.answer(a);
            }
            assertThat(them.memory().opponentHand()).containsEntry(GOBLIN, 1);
        }
    }
}
