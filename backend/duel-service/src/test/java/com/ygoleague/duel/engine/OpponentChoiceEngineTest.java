package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.engine.Message.Prompt;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the opponent picks and calls for an effect reaches the other seat (YGO-255), in the real engine: Ordeal of a
 * Traveler has the attacker pick a card from the defender's hand at random and call its type.
 * Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class OpponentChoiceEngineTest {

    static final int ORDEAL = 39537362, MIRROR_FORCE = 44095762, MYSTICAL_ELF = 15025844;

    @Test
    void anOrdealOfATravelersPickAndCallAreSentWithTheCardNamedForItsOwnerOnly() {
        // Player 0 goes first with Ordeal face-up and a hand of Traps; player 1, a bot, attacks with a Mystical Elf.
        Player defender = new Player(null, null, new Deck(Collections.nCopies(40, MIRROR_FORCE), null), null, null, null, null,
                List.of(new BoardCard(ORDEAL, Zone.SPELL_TRAP, null, false, null)));
        Player attacker = new Player(null, null, new Deck(Collections.nCopies(40, MYSTICAL_ELF), null), null, null, null, null,
                List.of(new BoardCard(MYSTICAL_ELF, Zone.MONSTER, null, null, null)));
        DuelSpec spec = new DuelSpec(7L, null, List.of(defender, attacker), 0);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            Bot passive = Bots.create(Bots.PASSIVE, null, 1, TestEngine.cards());
            Bot bot = Bots.create(Bots.GENERIC, null, 2, TestEngine.cards());
            List<Message> all = new ArrayList<>(duel.advance());
            for (int n = 0; n < 300 && !duel.finished() && duel.turn() <= 2; n++) {
                Prompt p = duel.prompt().orElseThrow();
                int player = duel.playerAt(p.player());
                byte[] answer;
                if (player == 0 && p instanceof Message.SelectEffectYesNo) {
                    answer = Answers.yesNo(true);
                } else if (player == 0 && p instanceof Message.SelectChain chain
                        && chain.chains().stream().anyMatch(a -> a.card().code() == ORDEAL)) {
                    int i = 0;
                    while (chain.chains().get(i).card().code() != ORDEAL) i++;
                    answer = Answers.index(i);
                } else {
                    answer = (player == 0 ? passive : bot).answer(p, duel.board(p.player()));
                }
                all.addAll(duel.answer(answer));
                if (all.stream().anyMatch(m -> m instanceof Message.Chose)) break;
            }
            Message.RandomPick pick = all.stream().filter(m -> m instanceof Message.RandomPick)
                    .map(m -> (Message.RandomPick) m).findFirst().orElseThrow(() -> new AssertionError("no random pick"));
            assertThat(pick.player()).as("the attacker picks").isEqualTo(1);
            assertThat(pick.cards()).singleElement().satisfies(c -> {
                assertThat(c.controller()).isZero();
                assertThat(c.location()).isEqualTo(Board.LOCATION_HAND);
                assertThat(c.code()).as("named from the hand").isEqualTo(MIRROR_FORCE);
            });
            Message.Chose chose = all.stream().filter(m -> m instanceof Message.Chose)
                    .map(m -> (Message.Chose) m).findFirst().orElseThrow(() -> new AssertionError("no call"));
            assertThat(chose.player()).isEqualTo(1);
            assertThat(chose.description()).as("Monster, Spell or Trap Cards").isBetween(70L, 72L);
            // The picker learns only where the card was; its owner sees which.
            assertThat(((Message.RandomPick) Sight.of(pick, 1)).cards().getFirst().code()).isZero();
            assertThat(((Message.RandomPick) Sight.of(pick, 0)).cards().getFirst().code()).isEqualTo(MIRROR_FORCE);
        }
    }
}
