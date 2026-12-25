package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.engine.Board;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.plans.HarpiesPlan.*;
import static com.ygoleague.duel.bot.plans.PlanTurns.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Harpies plan in the real engine (YGO-196, docs/deck-plans/harpies.md): a position per rule, on the plan's
 * turn. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class HarpiesPlanEngineTest {

    static final int BIRDFACE = 45547649, SILPHEED = 73001017, DD_ASSAILANT = 70074904, BOTTOMLESS = 29401950;

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs) {
        return PlanTurns.play(ID, mine, deck, theirs);
    }

    static List<Integer> deck(Integer... first) {
        return PlanTurns.deck(MOKEY, first);
    }

    static List<Integer> spells(Board.Side side) {
        return side.fieldSpells().map(Board.Card::code).toList();
    }

    @Test
    void creatureSwapGivesTheKamakiriThenTheBotAttacksItAndItFloatsAHunterOwl() {
        Turn t = play(List.of(monster(KAMAKIRI, 0), monster(CYBER_HARPIE, 1), hand(CREATURE_SWAP)), deck(HUNTER_OWL),
                List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).contains(CREATURE_SWAP);
        assertThat(t.field()).contains(BLUE_EYES, HUNTER_OWL, CYBER_HARPIE).doesNotContain(KAMAKIRI);
        assertThat(t.grave()).contains(KAMAKIRI);
    }

    @Test
    void aMonsterTakenWithCreatureSwapStillSaysWhoseItIs() {
        // YGO-254: the board says who owns a taken card, so the screen can mark it.
        Turn t = play(List.of(monster(KAMAKIRI, 0), monster(CYBER_HARPIE, 1), hand(CREATURE_SWAP)), deck(HUNTER_OWL),
                List.of(monster(BLUE_EYES, 0)));
        Board.Card blueEyes = t.onField(BLUE_EYES);
        assertThat(blueEyes.taken()).isTrue();
        assertThat(blueEyes.owner()).isEqualTo(1 - t.seat());
        assertThat(t.onField(CYBER_HARPIE).taken()).isFalse();
    }

    @Test
    void theSwapWaitsWithoutAMonsterThatBeatsTheKamakiri() {
        Turn t = play(List.of(monster(KAMAKIRI, 0), hand(CREATURE_SWAP)), deck(HUNTER_OWL), List.of(monster(BLUE_EYES, 0)));
        assertThat(t.chained()).doesNotContain(CREATURE_SWAP);
        assertThat(t.hand()).contains(CREATURE_SWAP);
    }

    @Test
    void theSwapSummonsABeaterFirstWhenOneIsInHand() {
        Turn t = play(List.of(monster(KAMAKIRI, 0), hand(CREATURE_SWAP), hand(CYBER_HARPIE)), deck(HUNTER_OWL),
                List.of(monster(BLUE_EYES, 0)));
        assertThat(t.summoned()).startsWith(CYBER_HARPIE);
        assertThat(t.chained()).contains(CREATURE_SWAP);
        assertThat(t.field()).contains(BLUE_EYES, HUNTER_OWL);
    }

    @Test
    void huntingGroundComesAfterTheHarpieWhenTheyHaveNoSpellOrTrap() {
        Turn t = play(List.of(hand(HUNTING_GROUND), hand(CYBER_HARPIE)), deck(), List.of());
        assertThat(t.summoned()).contains(CYBER_HARPIE);
        assertThat(spells(t.me())).contains(HUNTING_GROUND);   // its trigger never had to hit itself
    }

    @Test
    void huntingGroundComesFirstToHitTheirSetCard() {
        Turn t = play(List.of(hand(HUNTING_GROUND), hand(CYBER_HARPIE)), deck(), List.of(set(MIRROR_FORCE, 0)));
        assertThat(t.summoned()).contains(CYBER_HARPIE);
        assertThat(spells(t.them())).doesNotContain(MIRROR_FORCE);
        assertThat(spells(t.me())).contains(HUNTING_GROUND);
    }

    @Test
    void withHuntingGroundUpAHarpieIsSummonedNotSetToHitTheirSpellOrTrap() {
        // YGO-256, Lance's duel: Harpie Lady 1 Set against D.D. Assailant and a Set Bottomless Trap Hole.
        Turn t = play(List.of(new BoardCard(HUNTING_GROUND, DuelSpec.Zone.FIELD, null, false, null), hand(HARPIE_LADY_1)), deck(),
                List.of(monster(DD_ASSAILANT, 0), set(BOTTOMLESS, 0)));
        assertThat(t.summoned()).contains(HARPIE_LADY_1);
        assertThat(spells(t.them())).doesNotContain(BOTTOMLESS);
    }

    @Test
    void theHarpieIsSummonedForTheTriggerEvenIntoABiggerMonster() {
        // Theo: the card it takes matters more to the deck than the LP she may cost against Blue-Eyes.
        Turn t = play(List.of(new BoardCard(HUNTING_GROUND, DuelSpec.Zone.FIELD, null, false, null), hand(HARPIE_LADY_1)), deck(),
                List.of(monster(BLUE_EYES, 0), set(MIRROR_FORCE, 0)));
        assertThat(t.summoned()).contains(HARPIE_LADY_1);
        assertThat(spells(t.them())).doesNotContain(MIRROR_FORCE);
        assertThat(t.them().fieldMonsters().map(Board.Card::code).toList()).contains(BLUE_EYES);   // no attack into it
    }

    @Test
    void harpieLadyOneCountsHerOwnBoostAgainstTheirMonster() {
        // YGO-256: 1300, +300 from her own effect, +200 from Hunting Ground: 1800 beats D.D. Assailant's 1700, so
        // she's summoned (she was judged a 1500 and Set) even with no Spell or Trap of theirs for the trigger.
        Turn t = play(List.of(new BoardCard(HUNTING_GROUND, DuelSpec.Zone.FIELD, null, false, null), hand(HARPIE_LADY_1)), deck(), List.of(monster(DD_ASSAILANT, 0)));
        assertThat(t.summoned()).contains(HARPIE_LADY_1);
    }

    @Test
    void icarusAttackFiresOnTheirTurnTributingTheWeakestWingedBeast() {
        // The opponent's turn comes first here: Icarus Attack goes off in it, at its first chance (their End Phase,
        // where the passive opponent first lets the bot respond), on Blue-Eyes and the Set Mirror Force.
        Turn t = play(List.of(monster(BIRDFACE, 0), monster(SILPHEED, 1), set(ICARUS, 0)), deck(),
                List.of(monster(BLUE_EYES, 0), set(MIRROR_FORCE, 0)));
        assertThat(t.them().fieldMonsters().toList()).isEmpty();
        assertThat(spells(t.them())).doesNotContain(MIRROR_FORCE);
        assertThat(t.grave()).contains(ICARUS, BIRDFACE).doesNotContain(SILPHEED);   // Birdface 1600 before Silpheed 1700
    }

    @Test
    void icarusAttackWaitsWithOnlyOneCardOfTheirs() {
        Turn t = play(List.of(monster(BIRDFACE, 0), set(ICARUS, 0)), deck(), List.of(set(MIRROR_FORCE, 0)));
        assertThat(spells(t.me())).contains(ICARUS);
        assertThat(t.grave()).doesNotContain(BIRDFACE);
    }
}
