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

    static final int ROAR = 36361633, GOBLIN = 88279736, GEMINI = 69140098, ELF = 15025844, BLUE_EYES = 89631139,
            VENOM_SWAMP = 54306223;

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
        // Three face-up Robbin' Goblins: a direct attack triggers all three, and which goes first can't matter.
        assertThat(goblinsAttack(3)).as("three Goblins, three discards").isEqualTo(3);
        // One is chained by the engine itself.
        assertThat(goblinsAttack(1)).as("one Goblin, one discard").isEqualTo(1);
    }

    @Test
    void aLoneMandatoryEffectIsChainedForYou() throws Exception {
        // YGO-303: Venom Swamp's End Phase counters waited for a click. At a phase the engine asks for a mandatory
        // effect even when it's the only one (after a battle it chains a lone one itself), though it takes no other answer.
        Player you = new Player(DuelSpec.Controller.HUMAN, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(VENOM_SWAMP, Zone.FIELD, null, false, null)));
        Player bot = new Player(DuelSpec.Controller.BOT, "generic", new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        DuelSpec spec = new DuelSpec(3L, null, List.of(you, bot), 0);
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            PassiveBot me = new PassiveBot(1, TestEngine.cards());
            List<LiveDuel.Logged> log = new ArrayList<>(live.runBots());
            for (int i = 0; i < 100 && !live.finished() && live.turn() <= 1; i++) {
                Prompt p = live.promptFor(0).orElseThrow();
                assertThat(p).as("no mandatory pick without a choice reaches you").isNotInstanceOf(SelectChain.class);
                log.addAll(live.answer(0, me.answer(p, live.board(0))));
            }
            // Ending your turn plays the bot's too: Venom Swamp counts at both End Phases, for you each time.
            assertThat(live.turn()).isGreaterThan(1);
            assertThat(live.board(0).opponent().fieldMonsters().filter(c -> c.code() == GEMINI).toList()).singleElement()
                    .satisfies(c -> assertThat(c.attack()).as("Venom Counters: 500 less each").isLessThanOrEqualTo(1900 - 500));
            try (LiveDuel replayed = LiveDuel.replay(spec, log, TestEngine.get())) {
                assertThat(replayed.answers()).isEqualTo(live.answers());
            }
        }
    }

    /**
     * {@code goblins} face-up Robbin' Goblins and a Gemini Elf that attacks directly; no mandatory pick may reach you.
     * The bot holds Blue-Eyes it can't summon, to discard. The cards it discarded; a replay of the log is the same duel.
     */
    static int goblinsAttack(int goblins) throws Exception {
        List<BoardCard> cards = new ArrayList<>();
        for (int i = 0; i < goblins; i++) cards.add(new BoardCard(GOBLIN, Zone.SPELL_TRAP, i, false, null));
        cards.add(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null));
        Player you = new Player(DuelSpec.Controller.HUMAN, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null, cards);
        Player bot = new Player(DuelSpec.Controller.BOT, "generic", new Deck(Collections.nCopies(40, BLUE_EYES), null), null, null, null, null, null);
        DuelSpec spec = new DuelSpec(3L, null, List.of(you, bot), 1);
        try (LiveDuel live = LiveDuel.start(spec, TestEngine.get())) {
            PassiveBot me = new PassiveBot(1, TestEngine.cards());
            List<LiveDuel.Logged> log = new ArrayList<>(live.runBots());
            int handBefore = -1;
            boolean attacked = false;
            for (int i = 0; i < 100 && !live.finished() && live.turn() <= 2 && !(attacked && live.promptFor(0).orElseThrow() instanceof SelectBattleCmd); i++) {
                Prompt p = live.promptFor(0).orElseThrow();
                assertThat(p).as("no mandatory pick without a choice reaches you").isNotInstanceOf(SelectChain.class);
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
            // The picks given for you are logged, so a replay is the same duel.
            try (LiveDuel replayed = LiveDuel.replay(spec, log, TestEngine.get())) {
                assertThat(replayed.answers()).isEqualTo(live.answers());
            }
            return handBefore - live.board(0).opponent().handCount();
        }
    }
}
