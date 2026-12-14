package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-122's rules in the real engine: the core's prompts are what the bot expects (Gilford the Lightning's way offered as
 * an option, a target message after the activation it belongs to). Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class SummonRulesEngineTest {

    static final int GILFORD = 36354007, GEMINI = 69140098, ELF = 15025844, MST = 5318639, MIRROR_FORCE = 44095762, SOUL_EXCHANGE = 68005187,
            SUMMONED_SKULL = 70781052, PENGUIN = 93920745, OHKA = 69303178, BLUE_EYES = 89631139;

    @Test
    void theGenericBotTributesThreeForGilfordAndWipesTheirField() {
        Player me = player(List.of(new BoardCard(GILFORD, Zone.HAND, null, null, null),
                new BoardCard(GEMINI, Zone.MONSTER, 0, null, null), new BoardCard(GEMINI, Zone.MONSTER, 1, null, null),
                new BoardCard(GEMINI, Zone.MONSTER, 2, null, null)));
        Player them = player(List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null), new BoardCard(GEMINI, Zone.MONSTER, 1, null, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(1L, null, List.of(me, them), 0))) {
            playTurnOne(duel);
            assertThat(duel.board(duel.seatOf(1)).me().fieldMonsters().count()).isZero();
            assertThat(duel.board(duel.seatOf(0)).me().fieldMonsters().map(c -> c.code()).toList()).containsExactly(GILFORD);
        }
    }

    @Test
    void soulExchangeTributesTheirMonsterForATributeSummon() {
        // YGO-126: Soul Exchange, then Summoned Skull with the opponent's Gemini Elf as its Tribute.
        Player me = player(List.of(new BoardCard(SOUL_EXCHANGE, Zone.HAND, null, null, null),
                new BoardCard(SUMMONED_SKULL, Zone.HAND, null, null, null)));
        Player them = player(List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(4L, null, List.of(me, them), 0))) {
            playTurnOne(duel);
            assertThat(duel.board(duel.seatOf(0)).me().fieldMonsters().map(c -> c.code()).toList()).containsExactly(SUMMONED_SKULL);
            assertThat(duel.board(duel.seatOf(1)).me().fieldMonsters().count()).isZero();
        }
    }

    @Test
    void soulExchangeTributesTheirMonsterThoughTheBotHasItsOwn() {
        // YGO-170: Mystical Elf could be Summoned Skull's Tribute; their Gemini Elf goes instead and the Elf stays.
        Player me = player(List.of(new BoardCard(SOUL_EXCHANGE, Zone.HAND, null, null, null),
                new BoardCard(SUMMONED_SKULL, Zone.HAND, null, null, null), new BoardCard(ELF, Zone.MONSTER, 0, null, null)));
        Player them = player(List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(4L, null, List.of(me, them), 0))) {
            playTurnOne(duel);
            assertThat(duel.board(duel.seatOf(0)).me().fieldMonsters().map(c -> c.code()).toList())
                    .containsExactlyInAnyOrder(SUMMONED_SKULL, ELF);
            assertThat(duel.board(duel.seatOf(1)).me().fieldMonsters().count()).isZero();
        }
    }

    @Test
    void penguinSoldierIsFlippedAndBouncesTheirMonstersNotTheBots() {
        // YGO-171: two Set monsters of theirs in the way of Summoned Skull and Gemini Elf; Penguin Soldier's flip may
        // return monsters of either side, and takes theirs. The bot goes second (turn 2: its first Battle Phase).
        Player me = player(List.of(new BoardCard(SUMMONED_SKULL, Zone.MONSTER, 0, null, null),
                new BoardCard(GEMINI, Zone.MONSTER, 1, null, null), new BoardCard(PENGUIN, Zone.MONSTER, 2, true, true)));
        Player them = player(List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, true, true), new BoardCard(GEMINI, Zone.MONSTER, 1, true, true)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(5L, null, List.of(me, them), 1))) {
            GenericBot[] bots = {new GenericBot(1, TestEngine.cards()), new GenericBot(2, TestEngine.cards())};
            if (duel.prompt().isEmpty()) duel.advance();
            while (!duel.finished() && duel.turn() < 3) {
                Prompt p = duel.prompt().orElseThrow();
                duel.answer(bots[p.player()].answer(p, duel.board(p.player())));
            }
            assertThat(duel.board(duel.seatOf(0)).me().fieldMonsters().map(c -> c.code()).toList())
                    .contains(SUMMONED_SKULL, GEMINI, PENGUIN);
            assertThat(duel.board(duel.seatOf(1)).me().hand().stream().map(c -> c.code()).toList()).contains(GEMINI);
        }
    }

    @Test
    void aTargetMessageFollowsTheActivationItBelongsTo() {
        Player me = player(List.of(new BoardCard(MST, Zone.HAND, null, null, null)));
        Player them = player(List.of(new BoardCard(MIRROR_FORCE, Zone.SPELL_TRAP, 0, true, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(2L, null, List.of(me, them), 0))) {
            // The bot holds MST on turn 1 (rule 4), so it's activated here; the bots answer the rest.
            List<Message> all = new ArrayList<>(duel.advance());
            Prompt first = duel.prompt().orElseThrow();
            assertThat(first).isInstanceOf(SelectChain.class);   // the Draw Phase: MST can be chained
            all.addAll(duel.answer(com.ygoleague.duel.engine.Answers.index(0)));
            all.addAll(playTurnOne(duel));
            int activated = -1, targeted = -1;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i) instanceof Chaining c && c.card().code() == MST) activated = i;
                if (all.get(i) instanceof BecomeTarget && targeted < 0) targeted = i;
            }
            assertThat(activated).isNotNegative();
            assertThat(targeted).isGreaterThan(activated);
        }
    }

    @Test
    void ohkaIsSummonedWithoutATributeForADirectAttack() {
        // YGO-178 (Theo, 2026-12-14): nothing to Tribute and an empty field of theirs. Majestic Mech - Ohka's own way
        // (no Tribute, sent to the Graveyard at the End Phase) is worth its 2400 of damage, more than the card. (Its deck
        // is Spells: a drawn Mystical Elf would be the better summon, 800 damage and a monster that stays.)
        Player me = new Player(null, null, new Deck(Collections.nCopies(40, MST), null), null, 0, null, null,
                List.of(new BoardCard(OHKA, Zone.HAND, null, null, null)));
        Player them = player(List.of());
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(6L, null, List.of(me, them), 1))) {
            playUntilTurn(duel, 3);
            assertThat(duel.board(duel.seatOf(0)).opponentLp()).isEqualTo(8000 - 2400);
            assertThat(duel.board(duel.seatOf(0)).me().graveyard().stream().map(c -> c.code()).toList()).contains(OHKA);
        }
    }

    @Test
    void ohkaStaysInHandWhenItWinsNothingThisTurn() {
        // Their Blue-Eyes (3000) beats Ohka: a monster gone at the End Phase is only worth this turn's battles.
        Player me = player(List.of(new BoardCard(OHKA, Zone.HAND, null, null, null)));
        Player them = player(List.of(new BoardCard(BLUE_EYES, Zone.MONSTER, 0, null, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(6L, null, List.of(me, them), 1))) {
            playUntilTurn(duel, 3);
            assertThat(duel.board(duel.seatOf(0)).me().hand().stream().map(c -> c.code()).toList()).contains(OHKA);
        }
    }

    /** Plays with a generic bot on each seat until turn {@code turn} begins. */
    static void playUntilTurn(EngineDuel duel, int turn) {
        GenericBot[] bots = {new GenericBot(1, TestEngine.cards()), new GenericBot(2, TestEngine.cards())};
        if (duel.prompt().isEmpty()) duel.advance();
        while (!duel.finished() && duel.turn() < turn) {
            Prompt p = duel.prompt().orElseThrow();
            duel.answer(bots[p.player()].answer(p, duel.board(p.player())));
        }
    }

    /** Plays the first turn with a generic bot on each seat; every message, in order. */
    static List<Message> playTurnOne(EngineDuel duel) {
        GenericBot[] bots = {new GenericBot(1, TestEngine.cards()), new GenericBot(2, TestEngine.cards())};
        List<Message> all = new ArrayList<>(duel.prompt().isPresent() ? List.of() : duel.advance());
        while (!duel.finished() && duel.turn() < 2) {
            Prompt p = duel.prompt().orElseThrow();
            all.addAll(duel.answer(bots[p.player()].answer(p, duel.board(p.player()))));
        }
        return all;
    }

    static Player player(List<BoardCard> board) {
        return new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null, board);
    }
}
