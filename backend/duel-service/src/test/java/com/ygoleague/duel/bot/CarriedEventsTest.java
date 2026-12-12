package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.Summoning;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** YGO-162: the summon or attack the bot answers survives the empty "respond?" windows before it. */
class CarriedEventsTest {

    final List<List<Message>> seen = new ArrayList<>();
    final Bot below = (p, b) -> {
        seen.add(b.recent());
        return Answers.none();
    };

    static Board at(int turn, List<Message> recent) {
        return new Board(ME, THEM, MAIN1, turn, new int[]{8000, 8000}, side(List.of(), List.of(), 30), side(List.of(), List.of(), 30),
                List.of(), recent);
    }

    static final SelectChain EMPTY = new SelectChain(ME, 0, false, 0, 0, List.of());

    @Test
    void aSummonSeenInAnEmptyWindowIsShownAgainWithTheNextChoice() {
        Card summoned = monster(THEM, 0, 2500, 1000, POS_FACEUP_ATTACK);
        Card trap = card(VANILLA, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Message summon = new Summoning(Message.MSG_SUMMONING, summoned.ref());
        Message move = new Message.Move(summoned.ref(), summoned.ref(), 0);
        CarriedEvents bot = new CarriedEvents(below);
        bot.answer(EMPTY, at(3, List.of(move, summon)));   // the window for negating the summon: nothing to chain
        bot.answer(chain(trap), at(3, List.of()));          // Trap Hole's window
        // The bot below saw each message once, and the summon again with the choice.
        assertThat(seen.get(0)).containsExactly(move, summon);
        assertThat(seen.get(1)).containsExactly(summon);
        // Once answered, it's gone.
        bot.answer(chain(trap), at(3, List.of()));
        assertThat(seen.get(2)).isEmpty();
    }

    @Test
    void nothingIsCarriedIntoTheNextTurn() {
        Card summoned = monster(THEM, 0, 2500, 1000, POS_FACEUP_ATTACK);
        Card trap = card(VANILLA, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        CarriedEvents bot = new CarriedEvents(below);
        bot.answer(EMPTY, at(3, List.of(new Summoning(Message.MSG_SUMMONING, summoned.ref()))));
        bot.answer(chain(trap), at(4, List.of()));
        assertThat(seen.get(1)).isEmpty();
    }
}
