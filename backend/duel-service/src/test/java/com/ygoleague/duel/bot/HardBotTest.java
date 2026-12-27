package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.ygoleague.duel.bot.GenericBotTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The hard bot's choice of options to play out (YGO-263, YGO-264), on hand-made boards: no engine needed. */
class HardBotTest {

    /**
     * YGO-264, Khuf's duel of 2026-12-26: the Harpies, with no monster on the field, went to battle and summoned two
     * monsters in Main Phase 2 instead of attacking an empty field with them. With nothing that can attack, going to
     * battle isn't tried; with an attacker it is.
     */
    @Test
    void goingToBattleIsTriedOnlyWithSomethingThatCanAttack() {
        HardBot hard = new HardBot(new GenericBot(1, CARDS), CARDS, 1);
        CardRef elf = new CardRef(GEMINI_ELF, ME, LOCATION_HAND, 0, 0);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(elf), List.of(), List.of(), List.of(elf), List.of(), List.of(),
                true, true, false);
        byte[] summon = Answers.command(0, 0), toBattle = Answers.command(6, 0);

        Board empty = board(MAIN1, List.of(), List.of(), List.of());
        assertThat(hard.candidates(idle, summon, empty)).as("no attacker").noneMatch(o -> java.util.Arrays.equals(o, toBattle));

        Card defender = monster(ME, 1, 1200, 1500, POS_FACEUP_DEFENSE);
        Board defending = board(MAIN1, List.of(defender), List.of(), List.of());
        assertThat(hard.candidates(idle, summon, defending)).as("only a Defense Position monster")
                .noneMatch(o -> java.util.Arrays.equals(o, toBattle));

        Card attacker = monster(ME, 1, 1800, 1000, POS_FACEUP_ATTACK);
        Board attacking = board(MAIN1, List.of(attacker), List.of(), List.of());
        assertThat(hard.candidates(idle, summon, attacking)).as("an attacker").anyMatch(o -> java.util.Arrays.equals(o, toBattle));
    }

    static final int SHRINK = 55713623;

    /**
     * YGO-264 (Theo): Shrink went on a face-up Defense Position Marshmallon in the hard bot's Main Phase 2, where halving
     * its ATK did nothing. A battle trick that can wait (a Quick-Play Spell or a Trap) isn't tried in the Main Phase;
     * the rules use it mid-battle.
     */
    @Test
    void aBattleTrickIsNotTriedInTheMainPhase() {
        Cards cards = new Cards() {
            public Optional<CardData> card(int code) {
                return code == SHRINK ? Optional.of(new CardData(SHRINK, "Shrink", TYPE_SPELL | TYPE_QUICKPLAY, 0, 0, 0, 0, 0))
                        : CARDS.card(code);
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return List.of();
            }
        };
        HardBot hard = new HardBot(new GenericBot(1, cards), cards, 1);
        CardRef elf = new CardRef(GEMINI_ELF, ME, LOCATION_HAND, 0, 0);
        CardRef shrink = new CardRef(SHRINK, ME, LOCATION_SZONE, 0, 0);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(elf), List.of(), List.of(), List.of(elf), List.of(),
                List.of(new Activatable(shrink, 0, 0)), false, true, false);
        Card defender = monster(THEM, 0, 300, 500, POS_FACEUP_DEFENSE);
        Board board = board(MAIN2, List.of(), List.of(defender), List.of());
        byte[] activate = Answers.command(5, 0);
        assertThat(hard.candidates(idle, Answers.command(0, 0), board)).noneMatch(o -> java.util.Arrays.equals(o, activate));
    }
}
