package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.BothSides.Duel;
import com.ygoleague.duel.bot.BothSides.Side;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hand traps used on purpose, in the real engine (YGO-273, Theo's answers of 2026-12-27): kept in hand unless the
 * opponent's attacks would be lethal; Maxx "C" after their first Special Summon; Effect Veiler on an effect worth
 * stopping; Droll & Lock Bird in their Main Phase. The generic fallback used each at its first chance. Needs the
 * native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class HandTrapEngineTest {

    static final int VEILER = HandTraps.EFFECT_VEILER, MAXX = HandTraps.MAXX_C, DROLL = HandTraps.DROLL_AND_LOCK_BIRD,
            GHOST_OGRE = 59438930, KURIBOH = 40640057, DD_CROW = 24508238, ALEISTER = 86120751, TOMATO = 83011277,
            STRATOS = 40044918, NINE_VOLT = 60549248, CYBER_DRAGON = 70095154, ROTA = 32807846;

    @Test
    void theScriptsSayWhichMonstersAreHandTraps() {
        HandTraps traps = new HandTraps(TestEngine.cards(), CardTags.shipped());
        for (int code : List.of(VEILER, MAXX, DROLL, GHOST_OGRE, KURIBOH, DD_CROW)) assertThat(traps.is(code)).as("%d", code).isTrue();
        for (int code : List.of(ALEISTER, TOMATO, STRATOS, MOKEY)) assertThat(traps.is(code)).as("%d", code).isFalse();
    }

    @Test
    void aHandTrapIsntSummonedOrSet() {
        Duel duel = play(new Side(List.of(hand(VEILER), hand(MAXX))), new Side(List.of()), true, 1);
        assertThat(duel.summoned()).doesNotContain(VEILER, MAXX);
        assertThat(duel.field()).isEmpty();
    }

    @Test
    void itsSetWhenTheirAttacksWouldBeLethal() {
        Duel duel = play(new Side(List.of(hand(VEILER))).withLp(1000), new Side(List.of(monster(BLUE_EYES, 0))), true, 1);
        assertThat(duel.field()).containsExactly(VEILER);
    }

    @Test
    void maxxCWaitsForTheirSpecialSummon() {
        // Their turn: a Normal Summon only. Maxx "C" stays in hand (the fallback used it at the first window).
        Duel quiet = play(new Side(List.of(hand(MAXX), monster(MOKEY, 0))), new Side(List.of(hand(GEMINI))), false, 1);
        assertThat(quiet.chained()).doesNotContain(MAXX);
        // Cyber Dragon comes out of their hand: Maxx "C" right after.
        Duel summoning = play(new Side(List.of(hand(MAXX), monster(MOKEY, 0))), new Side(List.of(hand(CYBER_DRAGON))), false, 1);
        assertThat(summoning.chained()).contains(MAXX);
    }

    @Test
    void veilerIsKeptForAnEffectWorthStopping() {
        // Their face-up Mystic Tomato does nothing on the field, and they summon a vanilla: Veiler stays in hand.
        Duel quiet = play(new Side(List.of(hand(VEILER))), new Side(List.of(monster(TOMATO, 0), hand(GEMINI))), false, 1);
        assertThat(quiet.chained()).doesNotContain(VEILER);
        // Batteryman 9-Volt's search on its summon: Veiler goes on it, chained to it.
        Duel stopping = play(new Side(List.of(hand(VEILER))), new Side(List.of(monster(TOMATO, 0), hand(NINE_VOLT))).withDeck(NINE_VOLT), false, 1);
        int search = indexOf(stopping, NINE_VOLT, stopping.seat() ^ 1), veiler = indexOf(stopping, VEILER, stopping.seat());
        assertThat(search).isPositive();
        assertThat(veiler).isGreaterThan(search);
    }

    @Test
    void drollGoesOnTheirSearch() {
        Duel duel = play(new Side(List.of(hand(DROLL))), new Side(List.of(hand(ROTA))).withDeck(STRATOS), false, 1);
        assertThat(duel.chained()).contains(DROLL);
    }

    /** Where {@code player}'s activation of {@code code} is in the duel's messages, or -1. */
    private static int indexOf(Duel duel, int code, int player) {
        for (int i = 0; i < duel.messages().size(); i++)
            if (duel.messages().get(i) instanceof Message.Chaining c && c.player() == player && c.card().code() == code) return i;
        return -1;
    }
}
