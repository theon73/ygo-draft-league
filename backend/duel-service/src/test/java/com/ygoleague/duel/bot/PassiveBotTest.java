package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Hand-test duels (YGO-137) in the real engine: the passive opponent with no cards, and a chosen opening hand. */
@Tag("engine")
class PassiveBotTest {

    static final Path DECK = Path.of("src/spike/decks/gauntlet-player-19.ydk");

    /** The opponent of a hand test: 40 Mokey Mokey (a vanilla), a hand and draws as usual, never played. */
    static Player passive() {
        return new Player(DuelSpec.Controller.BOT, Bots.PASSIVE, new Deck(java.util.Collections.nCopies(40, 27288416), List.of()),
                null, null, null, null, null);
    }

    @Test
    void aDeckPlaysAgainstThePassiveBotUntilItWinsOnLifePoints() throws Exception {
        Deck deck = Ydk.read(DECK);
        for (long seed = 0; seed < 10; seed++) {
            DuelSpec spec = new DuelSpec(seed, null, List.of(
                    new Player(DuelSpec.Controller.BOT, Bots.GENERIC, deck, null, null, null, null, null), passive()), 0);
            BotDuel.Outcome o = BotDuel.play(TestEngine.get(), spec);
            assertThat(o.refused()).as("refused answers, seed " + seed).isZero();
            assertThat(o.finished()).as("finished, seed " + seed).isTrue();
            assertThat(o.winner()).isZero();
            assertThat(o.reason()).as("won on Life Points").isEqualTo(1);
            assertThat(o.lp()[0]).as("the passive bot never hurts you").isEqualTo(8000);
        }
    }

    @Test
    void chosenCardsStartInTheHandAndTheRestIsDrawn() throws Exception {
        Deck deck = Ydk.read(DECK);
        List<Integer> chosen = deck.main().subList(0, 3);
        List<Integer> rest = new ArrayList<>(deck.main());
        chosen.forEach(rest::remove);   // the chosen copies leave the deck
        List<BoardCard> hand = chosen.stream().map(c -> new BoardCard(c, DuelSpec.Zone.HAND, null, null, null)).toList();
        DuelSpec spec = new DuelSpec(7L, null, List.of(
                new Player(DuelSpec.Controller.HUMAN, null, new Deck(rest, deck.extra()), null, 3, null, null, hand), passive()), 0);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            List<Integer> codes = duel.board(duel.seatOf(0)).me().hand().stream().map(Board.Card::code).toList();
            assertThat(codes).as("going second: 6 cards on turn 1").hasSize(6).containsAll(chosen);
            assertThat(duel.count(duel.seatOf(0), 0x01)).as("cards left in the deck").isEqualTo(rest.size() - 3);
            assertThat(duel.count(duel.seatOf(1), 0x02)).as("the opponent's hand, for your effects to hit").isEqualTo(5);
        }
    }

    @Test
    void yourHandDestructionMakesTheOpponentDiscard() throws Exception {
        int handDestruction = 74519184;
        Deck deck = Ydk.read(DECK);
        List<BoardCard> hand = List.of(new BoardCard(handDestruction, DuelSpec.Zone.HAND, null, null, null));
        DuelSpec spec = new DuelSpec(11L, null, List.of(
                new Player(DuelSpec.Controller.HUMAN, null, deck, null, 4, null, null, hand), passive()), 0);
        Bot opponent = new PassiveBot(1, TestEngine.cards()), me = new RandomBot(2, TestEngine.cards());
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            int mySeat = duel.seatOf(0);
            // Pass the start-of-turn chain windows until your Main Phase.
            while (!(duel.prompt().orElseThrow() instanceof com.ygoleague.duel.engine.Message.SelectIdleCmd))
                duel.answer(com.ygoleague.duel.engine.Answers.none());
            var idle = (com.ygoleague.duel.engine.Message.SelectIdleCmd) duel.prompt().orElseThrow();
            int at = -1;
            for (int i = 0; i < idle.activatable().size(); i++) if (idle.activatable().get(i).card().code() == handDestruction) at = i;
            assertThat(at).as("Hand Destruction can be activated").isGreaterThanOrEqualTo(0);
            duel.answer(com.ygoleague.duel.engine.Answers.command(5, at));
            // Play on until it has resolved: your discards chosen at random, the opponent's by the passive bot.
            for (int n = 0; n < 50 && duel.count(duel.seatOf(1), 0x10) < 2; n++) {
                var p = duel.prompt().orElseThrow();
                duel.answer((p.player() == mySeat ? me : opponent).answer(p, duel.board(p.player())));
            }
            assertThat(duel.count(duel.seatOf(1), 0x10)).as("the opponent's Graveyard").isEqualTo(2);
            assertThat(duel.count(duel.seatOf(1), 0x02)).as("and it drew 2 back").isEqualTo(5);
        }
    }
}
