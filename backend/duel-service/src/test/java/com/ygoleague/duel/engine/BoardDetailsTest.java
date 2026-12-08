package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.GenericBot;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the board tells the duel screen beyond stats (YGO-123): counters, equip targets, turn counts, a chain link's
 * targets, your Extra Deck. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class BoardDetailsTest {

    static final int BREAKER = 71413901, AXE = 40619825, WAVE_MOTION = 38992735, MST = 5318639, MIRROR_FORCE = 44095762,
            ELF = 15025844, GAIA = 66889139;
    static final int SUMMON = 0, ACTIVATE = 5, END_TURN = 7;

    @Test
    void countersEquipsTurnCountsAndYourExtraDeck() {
        Player me = new Player(null, null, new Deck(Collections.nCopies(40, ELF), List.of(GAIA)), null, 0, null, null,
                List.of(new BoardCard(BREAKER, Zone.HAND, null, null, null), new BoardCard(AXE, Zone.HAND, null, null, null),
                        new BoardCard(WAVE_MOTION, Zone.HAND, null, null, null)));
        Player them = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null, List.of());
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(1L, null, List.of(me, them), 0))) {
            int mine = duel.seatOf(0);
            GenericBot[] bots = {new GenericBot(1, TestEngine.cards()), new GenericBot(2, TestEngine.cards())};
            duel.advance();
            // Turn 1: summon Breaker, equip it with Axe of Despair, activate Wave-Motion Cannon; the bots answer the rest.
            while (duel.turn() < 3 || duel.board(mine).phase() < 0x4) {
                Prompt p = duel.prompt().orElseThrow();
                byte[] a = null;
                if (p instanceof SelectIdleCmd idle && p.player() == mine && duel.turn() == 1) {
                    int summon = index(idle.summonable(), r -> r.code() == BREAKER);
                    int axe = index(idle.activatable().stream().map(Activatable::card).toList(), r -> r.code() == AXE);
                    int cannon = index(idle.activatable().stream().map(Activatable::card).toList(), r -> r.code() == WAVE_MOTION);
                    a = summon >= 0 ? Answers.command(SUMMON, summon) : axe >= 0 ? Answers.command(ACTIVATE, axe)
                            : cannon >= 0 ? Answers.command(ACTIVATE, cannon) : Answers.command(END_TURN, 0);
                } else if (p instanceof SelectIdleCmd && p.player() == mine) {
                    a = Answers.command(END_TURN, 0);
                }
                duel.answer(a != null ? a : bots[p.player()].answer(p, duel.board(p.player())));
            }
            Board board = duel.board(mine);
            Board.Card breaker = board.me().fieldMonsters().filter(c -> c.code() == BREAKER).findFirst().orElseThrow();
            assertThat(breaker.counters()).containsExactly(new Board.Counter(0x1, 1));
            Board.Card axe = board.me().fieldSpells().filter(c -> c.code() == AXE).findFirst().orElseThrow();
            assertThat(axe.equippedTo()).isNotNull();
            assertThat(axe.equippedTo().sequence()).isEqualTo(breaker.sequence());
            assertThat(axe.equippedTo().location()).isEqualTo(Board.LOCATION_MZONE);
            Board.Card cannon = board.me().fieldSpells().filter(c -> c.code() == WAVE_MOTION).findFirst().orElseThrow();
            assertThat(cannon.turnCounter()).isEqualTo(1);   // one Standby Phase of yours since it was activated
            assertThat(board.me().extra()).extracting(Board.Card::code).containsExactly(GAIA);
            assertThat(duel.board(1 - mine).opponent().extra()).isEmpty();   // the opponent never sees your Extra Deck
        }
    }

    @Test
    void aChainLinkKnowsItsTargets() {
        Player me = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(MST, Zone.HAND, null, null, null)));
        Player them = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(MIRROR_FORCE, Zone.SPELL_TRAP, 2, true, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(2L, null, List.of(me, them), 0))) {
            int mine = duel.seatOf(0);
            GenericBot bot = new GenericBot(1, TestEngine.cards());
            duel.advance();
            duel.answer(Answers.index(0));   // the Draw Phase: chain MST
            while (duel.prompt().orElseThrow().player() == mine) duel.answer(bot.answer(duel.prompt().get(), duel.board(mine)));
            Board theirs = duel.board(1 - mine);
            assertThat(theirs.chain()).hasSize(1);
            assertThat(theirs.chain().getFirst().targets()).singleElement()
                    .satisfies(t -> {
                        assertThat(t.location()).isEqualTo(Board.LOCATION_SZONE);
                        assertThat(t.sequence()).isEqualTo(2);
                        assertThat(t.controller()).isEqualTo(1 - mine);
                    });
        }
    }

    static int index(List<CardRef> refs, Predicate<CardRef> p) {
        for (int i = 0; i < refs.size(); i++) if (p.test(refs.get(i))) return i;
        return -1;
    }
}
