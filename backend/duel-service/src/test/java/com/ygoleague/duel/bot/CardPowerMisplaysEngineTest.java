package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.BothSides.Duel;
import com.ygoleague.duel.bot.BothSides.Side;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-217's rules in the real engine, where their prompts come from the card scripts: Grinder Golem's summon to the
 * opponent's field, and Mystik Wok's Tribute and its ATK-or-DEF choice. Needs the native core:
 * ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class CardPowerMisplaysEngineTest {

    static final int GOLEM = CardPowerRules.GRINDER_GOLEM, SNATCH_STEAL = 45986603, WOK = CardPowerRules.MYSTIK_WOK,
            BIG_SHIELD_GARDNA = 65240384;

    @Test
    void grinderGolemStaysInHandWithNothingToTakeItBack() {
        Duel d = play(new Side(List.of(hand(GOLEM))), new Side(List.of(monster(GEMINI, 0))), true, 1);
        assertThat(d.theirField()).doesNotContain(GOLEM);
        assertThat(d.me().hand()).extracting(com.ygoleague.duel.engine.Board.Card::code).contains(GOLEM);
    }

    @Test
    void grinderGolemThenSnatchStealKeepsIt() {
        Duel d = play(new Side(List.of(hand(GOLEM), hand(SNATCH_STEAL))), new Side(List.of(monster(GEMINI, 0))), true, 1);
        assertThat(d.chained()).contains(SNATCH_STEAL);
        assertThat(d.field()).as("taken back, not Gemini Elf").contains(GOLEM);
        assertThat(d.theirField()).contains(GEMINI);
    }

    @Test
    void mystikWokTributesForItsDefToLeaveLethalRange() {
        // Two Gemini Elves get 1900 past Big Shield Gardna: lethal at 1500. Its 2600 DEF takes the bot to 4100, out of
        // range of their 3800. No attacker of its own, so the bot doesn't wait for Main Phase 2.
        Duel d = play(new Side(List.of(defense(BIG_SHIELD_GARDNA, 0), hand(WOK))).withLp(1500),
                new Side(List.of(monster(GEMINI, 0), monster(GEMINI, 1))), true, 1);
        assertThat(d.chained()).contains(WOK);
        assertThat(d.myLp()).as("its DEF, not its 100 ATK").isEqualTo(1500 + 2600);
    }
}
