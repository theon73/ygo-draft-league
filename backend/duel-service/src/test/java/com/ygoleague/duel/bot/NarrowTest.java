package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A layer's narrower question (YGO-152): the bot below sees fewer options, and its answer comes back for the full prompt. */
class NarrowTest {

    static final CardRef A = new CardRef(1, 0, 2, 0, 0), B = new CardRef(2, 0, 2, 1, 0), C = new CardRef(3, 0, 2, 2, 0);

    @Test
    void anIdleCommandIsMappedBackToTheSameCard() {
        SelectIdleCmd m = new SelectIdleCmd(0, List.of(A, B), List.of(), List.of(), List.of(), List.of(A, B, C),
                List.of(new Activatable(A, 0, 0), new Activatable(B, 0, 0), new Activatable(C, 0, 0)), true, true, false);
        List<Prompt> seen = new ArrayList<>();
        Bot below = (p, b) -> {
            seen.add(p);
            return Answers.command(5, 1);   // the second activation it's shown
        };
        byte[] answer = Narrow.idle(m, null, below, r -> r.code() == 1, a -> false);
        SelectIdleCmd narrow = (SelectIdleCmd) seen.getFirst();
        assertThat(narrow.activatable()).extracting(a -> a.card().code()).containsExactly(2, 3);
        assertThat(narrow.summonable()).containsExactly(B);
        assertThat(answer).isEqualTo(Answers.command(5, 2));   // C, the third in the full list
        assertThat(Narrow.idle(m, null, (p, b) -> Answers.command(7, 0), r -> true, a -> true)).isEqualTo(Answers.command(7, 0));
    }

    @Test
    void aChainWithEverythingBannedPasses() {
        SelectChain m = new SelectChain(0, 0, false, 0, 0, List.of(new Activatable(A, 0, 0), new Activatable(B, 0, 0)));
        assertThat(Narrow.chain(m, null, (p, b) -> Answers.index(0), a -> true)).isEqualTo(Answers.none());
        assertThat(Narrow.chain(m, null, (p, b) -> Answers.index(0), a -> a.card().code() == 1)).isEqualTo(Answers.index(1));
    }
}
