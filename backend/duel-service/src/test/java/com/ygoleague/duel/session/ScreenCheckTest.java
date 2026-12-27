package com.ygoleague.duel.session;

import static org.assertj.core.api.Assertions.assertThat;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.*;
import java.util.List;
import org.junit.jupiter.api.Test;

/** YGO-266: the bot's answers said in the page's words, and encoded back the way a player's are. */
class ScreenCheckTest {

    private static final CardRef A = new CardRef(100, 0, 0x02, 0, 0), B = new CardRef(200, 0, 0x02, 1, 0);

    private static final Views.Texts TEXTS = new Views.Texts() {
        public int catalogCode(int engineCode) { return engineCode; }
        public String name(int engineCode) { return "Card " + engineCode; }
        public String describe(long description) { return description == 0 ? null : "Effect " + description; }
    };

    private final ScreenCheck check = new ScreenCheck(TEXTS, null);

    private void roundTrip(Prompt prompt, byte[] answer) throws Exception {
        assertThat(AnswerCodec.encode(prompt, check.say(prompt, answer), null)).as(prompt.toString()).isEqualTo(answer);
    }

    @Test
    void everyKindOfAnswerSaysTheSameOnTheScreen() throws Exception {
        var idle = new SelectIdleCmd(0, List.of(A), List.of(), List.of(), List.of(), List.of(B),
                List.of(new Activatable(A, 0, 0), new Activatable(B, 5, 0)), true, true, false);
        roundTrip(idle, Answers.command(5, 1));
        roundTrip(idle, Answers.command(4, 0));
        roundTrip(idle, Answers.command(6, 0));
        var battle = new SelectBattleCmd(0, List.of(), List.of(new Attacker(A, true), new Attacker(B, false)), true, true);
        roundTrip(battle, Answers.command(1, 1));
        roundTrip(battle, Answers.command(2, 0));
        var chain = new SelectChain(0, 1, false, 0, 0, List.of(new Activatable(A, 0, 0)));
        roundTrip(chain, Answers.none());
        roundTrip(chain, Answers.index(0));
        var pick = new SelectCard(0, true, 1, 2, List.of(A, B));
        roundTrip(pick, Answers.cards(List.of(1, 0)));
        roundTrip(pick, Answers.none());
        var unselect = new SelectUnselectCard(0, true, false, 1, 2, List.of(A), List.of(B));
        roundTrip(unselect, Answers.pickOne(1));
        roundTrip(unselect, Answers.none());
        roundTrip(new SelectPlace(0, 1, ~(1 << 2), false), new byte[]{0, 0x04, 2});
        roundTrip(new SelectPosition(0, 100, 0x1 | 0x4), Answers.index(0x4));
        roundTrip(new SelectCounter(0, 1, 2, List.of(new CounterCard(A, 1), new CounterCard(B, 3))), Answers.counters(new int[]{0, 2}));
        var sort = new SortCards(0, false, List.of(A, B));
        roundTrip(sort, Answers.defaultOrder());
        roundTrip(sort, Answers.order(new int[]{1, 0}));
        roundTrip(new AnnounceRace(0, 1, 0b110), Answers.race(0b100));
        roundTrip(new SelectEffectYesNo(0, A, 0), Answers.yesNo(true));
    }

    @Test
    void anEffectWithNoTextIsCountedByCard() {
        var empty = new Board.Side(List.of(), List.of(), List.of(), 0, List.of(), List.of(), 30, 0);
        Board board = new Board(0, 0, 0x4, 1, new int[]{8000, 8000}, empty, empty, List.of(), List.of());
        var idle = new SelectIdleCmd(0, List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new Activatable(A, 0, 0), new Activatable(B, 5, 0)), true, true, false);
        check.check(idle, board, Answers.command(7, 0));
        assertThat(check.report()).contains("an effect with no text (idle)**: 1 cards").contains("Card 100 (100): 1")
                .doesNotContain("Card 200").contains("### Problems\n\nNone.");
    }
}
