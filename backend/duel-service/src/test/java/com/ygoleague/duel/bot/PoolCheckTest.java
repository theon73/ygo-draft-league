package com.ygoleague.duel.bot;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** The pool check's parts (YGO-187): random decks that put every Extra Deck kind in the Extra Deck, and summon kinds. */
class PoolCheckTest {

    @Test
    void synchroXyzAndLinkMonstersGoToTheExtraDeck() {
        for (String frame : List.of("fusion", "synchro", "xyz", "link", "xyz_pendulum", "synchro_pendulum", "fusion_pendulum"))
            assertThat(PoolDecks.extraDeck(frame)).as(frame).isTrue();
        for (String frame : List.of("effect", "normal", "effect_pendulum", "normal_pendulum", "ritual", "spell", "trap"))
            assertThat(PoolDecks.extraDeck(frame)).as(frame).isFalse();
    }

    @Test
    void theMarch2017PoolsRandomDecksHaveFortyMainAndFifteenExtra() throws Exception {
        PoolDecks pool = PoolDecks.read(Path.of("pools/tcg-2017-03-31.tsv"));
        var deck = pool.random(new Random(1));
        assertThat(deck.main()).hasSize(40);
        assertThat(deck.extra()).hasSize(15);
        assertThat(pool.extra()).hasSizeGreaterThan(800);   // Fusions, Synchros and Xyz
    }

    @Test
    void aSpecialSummonIsCountedByTheMonstersKind() {
        assertThat(BotDuel.summonKind(0x1 | 0x800000)).isEqualTo("xyz");
        assertThat(BotDuel.summonKind(0x1 | 0x800000 | 0x1000000)).isEqualTo("xyz");   // an Xyz Pendulum is an Xyz first
        assertThat(BotDuel.summonKind(0x1 | 0x2000)).isEqualTo("synchro");
        assertThat(BotDuel.summonKind(0x1 | 0x20 | 0x1000000)).isEqualTo("pendulum");
        assertThat(BotDuel.summonKind(0x1 | 0x20)).isEqualTo("other");
    }
}
