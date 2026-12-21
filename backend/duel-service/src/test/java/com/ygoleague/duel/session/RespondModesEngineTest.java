package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.PassiveBot;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** How a person is asked "respond?" (YGO-235), in the real engine. Needs the native core. */
@Tag("engine")
class RespondModesEngineTest {

    static final int ROAR = 36361633, GOBLIN = 88279736, GEMINI = 69140098, ELF = 15025844, BLUE_EYES = 89631139;

    @Test
    void threateningRoarIsOfferedAtTheStartOfTheirBattlePhaseUnlessNever() {
        // You (player 0) go first with Threatening Roar Set; the bot's Gemini Elf attacks on turn 2.
        assertThat(roarAsked(LiveDuel.Respond.AUTOMATIC)).as("Automatic").isNotEmpty().allMatch(phase -> phase == 0x8);
        assertThat(roarAsked(LiveDuel.Respond.EVERY)).as("Always").contains(0x8);
        assertThat(roarAsked(LiveDuel.Respond.NEVER)).as("Never").isEmpty();
    }

    /** The phases of turn 2 in which you were asked "respond?" with Threatening Roar on offer. */
    static List<Integer> roarAsked(LiveDuel.Respond mode) {
        Player you = new Player(DuelSpec.Controller.HUMAN, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(ROAR, Zone.SPELL_TRAP, 0, true, null)));
        Player bot = new Player(DuelSpec.Controller.BOT, "generic", new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        List<Integer> asked = new ArrayList<>();
        try (LiveDuel live = LiveDuel.start(new DuelSpec(3L, null, List.of(you, bot), 0), TestEngine.get())) {
            live.respond(0, mode);
            PassiveBot me = new PassiveBot(1, TestEngine.cards());
            live.runBots();
            for (int i = 0; i < 300 && !live.finished() && live.turn() <= 2; i++) {
                Prompt p = live.promptFor(0).orElseThrow();
                if (live.turn() == 2 && p instanceof SelectChain c && c.chains().stream().anyMatch(a -> a.card().code() == ROAR))
                    asked.add(live.board(0).phase());
                live.answer(0, me.answer(p, live.board(0)));
            }
        }
        return asked;
    }

    @Test
    void identicalMandatoryEffectsAreChainedForYou() throws Exception {
        // Three face-up Robbin' Goblins: a direct attack triggers all three, and which goes first can't matter. The bot
        // holds Blue-Eyes it can't summon, to discard.
        Player you = new Player(DuelSpec.Controller.HUMAN, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(GOBLIN, Zone.SPELL_TRAP, 0, false, null), new BoardCard(GOBLIN, Zone.SPELL_TRAP, 1, false, null),
                        new BoardCard(GOBLIN, Zone.SPELL_TRAP, 2, false, null), new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        Player bot = new Player(DuelSpec.Controller.BOT, "generic", new Deck(Collections.nCopies(40, BLUE_EYES), null), null, null, null, null, null);
        DuelSpec spec = new DuelSpec(3L, null, List.of(you, bot), 1);
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            PassiveBot me = new PassiveBot(1, TestEngine.cards());
            List<LiveDuel.Logged> log = new ArrayList<>(live.runBots());
            int handBefore = -1;
            boolean attacked = false;
            for (int i = 0; i < 100 && !live.finished() && live.turn() <= 2 && !(attacked && live.promptFor(0).orElseThrow() instanceof SelectBattleCmd); i++) {
                Prompt p = live.promptFor(0).orElseThrow();
                assertThat(p).as("no forced pick between identical Goblins reaches you").isNotInstanceOf(SelectChain.class);
                byte[] a = switch (p) {
                    case SelectIdleCmd m when m.canBattle() -> Answers.command(6, 0);
                    case SelectBattleCmd m when !m.attackers().isEmpty() -> Answers.command(1, 0);
                    default -> me.answer(p, live.board(0));
                };
                if (p instanceof SelectBattleCmd m && !m.attackers().isEmpty()) {
                    handBefore = live.board(0).opponent().handCount();
                    attacked = true;
                }
                log.addAll(live.answer(0, a));
            }
            assertThat(attacked).isTrue();
            assertThat(live.board(0).opponent().handCount()).as("three Goblins, three discards").isEqualTo(handBefore - 3);
            // The picks given for you are logged, so a replay is the same duel.
            try (LiveDuel replayed = LiveDuel.replay(spec, log, TestEngine.get())) {
                assertThat(replayed.answers()).isEqualTo(live.answers());
            }
        }
    }
}
