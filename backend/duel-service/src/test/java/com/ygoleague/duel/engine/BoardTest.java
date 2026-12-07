package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.RandomBot;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.engine.EngineDuelTest.*;
import static org.assertj.core.api.Assertions.assertThat;

/** What each seat sees of a duel (YGO-109). Needs the native core: ./gradlew :duel-service:engineTest */
@Tag("engine")
class BoardTest {

    @Test
    void eachSeatSeesItsOwnCardsAndOnlyTheOpponentsFaceUpOnes() {
        List<BoardCard> board = List.of(
                new BoardCard(BLUE_EYES, Zone.MONSTER, 2, null, null),
                new BoardCard(MIRROR_FORCE, Zone.SPELL_TRAP, 0, true, null),
                new BoardCard(GEMINI_ELF, Zone.MONSTER, 0, true, null),
                new BoardCard(MYSTICAL_ELF, Zone.GRAVEYARD, null, null, null));
        Player boss = new Player(null, null, deck(MYSTICAL_ELF), 16000, null, null, null, board);
        DuelSpec spec = new DuelSpec(4L, null, List.of(player(deck(GEMINI_ELF)), boss), 0);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            Board challenger = duel.board(duel.seatOf(0)), bossView = duel.board(duel.seatOf(1));

            assertThat(challenger.myLp()).isEqualTo(8000);
            assertThat(challenger.opponentLp()).isEqualTo(16000);
            assertThat(challenger.myTurn()).isTrue();
            assertThat(challenger.phase()).isEqualTo(Board.MAIN1);
            assertThat(challenger.me().hand()).hasSize(5).allSatisfy(c -> assertThat(c.code()).isEqualTo(GEMINI_ELF));

            Board.Side theirs = challenger.opponent();
            assertThat(theirs.hand()).isEmpty();
            assertThat(theirs.handCount()).isEqualTo(5);
            Board.Card blueEyes = theirs.monsters().get(2);
            assertThat(blueEyes.code()).isEqualTo(BLUE_EYES);
            assertThat(blueEyes.attack()).isEqualTo(3000);
            assertThat(blueEyes.inAttack()).isTrue();
            assertThat(theirs.monsters().get(0).known()).isFalse();
            assertThat(theirs.monsters().get(0).code()).isZero();
            assertThat(theirs.monsters().get(0).isMonster()).isTrue();
            assertThat(theirs.spells().get(0).known()).isFalse();
            assertThat(theirs.graveyard()).singleElement().satisfies(c -> assertThat(c.code()).isEqualTo(MYSTICAL_ELF));

            // The boss sees its own face-down cards.
            assertThat(bossView.me().monsters().get(0).code()).isEqualTo(GEMINI_ELF);
            assertThat(bossView.me().spells().get(0).code()).isEqualTo(MIRROR_FORCE);
            assertThat(bossView.myTurn()).isFalse();
        }
    }

    @Test
    void recentEventsAreThoseSinceTheSeatLastAnswered() {
        try (EngineDuel duel = TestEngine.get().start(spec(player(deck(GEMINI_ELF))))) {
            duel.advance();
            duel.answer(Answers.command(0, 0));   // seat 0 Normal Summons Gemini Elf
            // Run to seat 1's first prompt after it (its chance to respond), or back to seat 0's Main Phase.
            RandomBot random = new RandomBot(1, null);
            while (duel.prompt().orElseThrow().player() == 0 && !(duel.prompt().orElseThrow() instanceof Message.SelectIdleCmd))
                duel.answer(random.answer(duel.prompt().orElseThrow(), null));
            assertThat(duel.board(1).recent()).anySatisfy(m ->
                    assertThat(m).isInstanceOfSatisfying(Message.Summoning.class, s -> {
                        assertThat(s.card().code()).isEqualTo(GEMINI_ELF);
                        assertThat(s.card().controller()).isZero();
                    }));
            assertThat(duel.board(0).recent()).noneMatch(m -> m instanceof Message.Summoning);   // seat 0 answered since
        }
    }
}
