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
 * The card behind an effect's move when no chain link of its own did it (YGO-254), in the real engine: the case from a
 * prod duel, Meltiel, Sage of the Sky destroying a card as Solemn Judgment resolves with The Sanctuary in the Sky out.
 * Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class CauseEngineTest {

    static final int MYSTICAL_ELF = 15025844, MIRROR_FORCE = 44095762, MELTIEL = 49905576, SANCTUARY = 56433456,
            SOLEMN = 41420027;

    @Test
    void meltielDestroyingACardAsACounterTrapResolvesIsNamedJustBeforeTheMove() {
        // Player 0 goes first with a Set Mirror Force and summons a Mystical Elf; player 1 negates it with Solemn
        // Judgment, and their Meltiel then destroys the Mirror Force.
        Player summoner = new Player(null, null, new Deck(Collections.nCopies(40, MYSTICAL_ELF), null), null, null, null, null,
                List.of(new BoardCard(MIRROR_FORCE, Zone.SPELL_TRAP, null, true, null)));
        Player sage = new Player(null, null, new Deck(Collections.nCopies(40, MYSTICAL_ELF), null), null, null, null, null, List.of(
                new BoardCard(MELTIEL, Zone.MONSTER, null, null, null),
                new BoardCard(SANCTUARY, Zone.FIELD, null, null, null),
                new BoardCard(SOLEMN, Zone.SPELL_TRAP, null, true, null)));
        DuelSpec spec = new DuelSpec(11L, null, List.of(summoner, sage), 0);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            Bot passive = Bots.create(Bots.PASSIVE, null, 1, TestEngine.cards());
            List<Message> all = new ArrayList<>(duel.advance());
            boolean summoned = false;
            for (int n = 0; n < 200 && !duel.finished() && duel.turn() <= 1; n++) {
                Prompt p = duel.prompt().orElseThrow();
                int player = duel.playerAt(p.player());
                byte[] answer;
                if (player == 0 && p instanceof Message.SelectIdleCmd idle && !summoned && !idle.summonable().isEmpty()) {
                    answer = Answers.command(0, 0);   // Normal Summon the Elf
                    summoned = true;
                } else if (player == 1 && p instanceof Message.SelectChain chain
                        && chain.chains().stream().anyMatch(a -> a.card().code() == SOLEMN)) {
                    int i = 0;
                    while (chain.chains().get(i).card().code() != SOLEMN) i++;
                    answer = Answers.index(i);
                } else {
                    answer = passive.answer(p, duel.board(p.player()));
                }
                all.addAll(duel.answer(answer));
                if (all.stream().anyMatch(m -> m instanceof Message.Cause)) break;
            }
            int cause = -1;
            for (int i = 0; i < all.size(); i++) if (all.get(i) instanceof Message.Cause) cause = i;
            assertThat(cause).as("a Cause among the messages").isNotNegative();
            Message.Cause c = (Message.Cause) all.get(cause);
            assertThat(c.by().code()).isEqualTo(MELTIEL);
            assertThat(all.get(cause + 1)).isInstanceOfSatisfying(Message.Move.class, m -> {
                assertThat(m.to().code()).isEqualTo(MIRROR_FORCE);
                assertThat(m.reason() & Message.REASON_DESTROY).isNotZero();
            });
            // Solemn's own destroying of the Elf is its chain link's: no Cause there.
            assertThat(all.stream().filter(m -> m instanceof Message.Cause).count()).isEqualTo(1);
        }
    }
}
