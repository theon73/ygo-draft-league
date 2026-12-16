package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec.BoardCard;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static com.ygoleague.duel.bot.plans.ZombiesPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Zombies plan in the real engine (YGO-197, docs/deck-plans/zombies.md), on the plan's turn. Needs the native
 * core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class ZombiesPlanEngineTest {

    static Turn play(List<BoardCard> mine, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, PlanTurns.deck(MOKEY), theirs);
    }

    @Test
    void zombieMasterSendsRyuKokkiFromTheHandAndRevivesPyramidTurtle() {
        Turn t = play(List.of(monster(ZOMBIE_MASTER, 0), grave(PYRAMID_TURTLE), grave(GOBLIN_ZOMBIE), hand(RYU_KOKKI)),
                List.of());
        assertThat(t.chained()).contains(ZOMBIE_MASTER);
        assertThat(t.field()).contains(PYRAMID_TURTLE);
        assertThat(t.grave()).contains(RYU_KOKKI);
    }

    @Test
    void spiritReaperIsSet() {
        Turn t = play(List.of(hand(SPIRIT_REAPER)), List.of());
        assertThat(t.onField(SPIRIT_REAPER)).isNotNull();
        assertThat(t.onField(SPIRIT_REAPER).faceUp()).isFalse();
    }
}
