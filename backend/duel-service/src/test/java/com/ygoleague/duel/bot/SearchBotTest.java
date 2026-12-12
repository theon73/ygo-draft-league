package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The search spike (YGO-165): what it tries, and that without a duel attached it's just its fallback. */
class SearchBotTest {

    @Test
    void triesEveryActionTheCoreOffers() {
        CardRef a = new CardRef(1, 0, LOCATION_HAND, 0, POS_FACEDOWN), b = new CardRef(2, 0, LOCATION_HAND, 1, POS_FACEDOWN);
        SelectIdleCmd m = new SelectIdleCmd(0, List.of(a), List.of(), List.of(), List.of(a), List.of(b),
                List.of(new Activatable(b, 0, 0)), true, true, false);
        assertThat(SearchBot.options(m)).containsExactly(Answers.command(SearchBot.SUMMON, 0), Answers.command(SearchBot.SET_MONSTER, 0),
                Answers.command(SearchBot.SET_SPELL, 0), Answers.command(SearchBot.ACTIVATE, 0),
                Answers.command(SearchBot.TO_BATTLE, 0), Answers.command(SearchBot.TO_END, 0));
    }

    @Test
    void withoutADuelItAnswersAsItsFallback() {
        byte[] answer = Answers.command(SearchBot.TO_END, 0);
        SearchBot bot = new SearchBot((p, board) -> answer, s -> null, null, 1);
        SelectIdleCmd m = new SelectIdleCmd(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), true, true, false);
        assertThat(bot.answer(m, null)).isEqualTo(answer);
    }
}
