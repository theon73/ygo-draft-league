package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectChain;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Our own card scripts (YGO-168, {@code src/main/resources/card-scripts/}). Last Turn activated in answer to an attack
 * crashed the core (its forced battle during a battle), killing the whole duel service: our copy can't be activated
 * during the Battle Phase. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class ScriptOverrideEngineTest {

    static final int LAST_TURN = 28566710, HERCULES_BEETLE = 52584282, GEMINI = 69140098, ELF = 15025844;

    @Test
    void ourLastTurnIsLoadedInsteadOfTheVendoredOne() {
        String script = new String(new Scripts(java.nio.file.Path.of(System.getProperty("duel.engine.vendor"), "CardScripts")).read("c" + LAST_TURN + ".lua").orElseThrow());
        assertThat(script).contains("YGO-168").contains("not Duel.IsBattlePhase()");
    }

    @Test
    void lastTurnIsOfferedOnTheOpponentsTurnButNeverInTheirBattlePhase() {
        // Player 0 at 1000 LP with Hercules Beetle and Last Turn Set goes first; on turn 2 the opponent's Gemini Elf
        // (1900) attacks the Beetle (1500).
        Player holder = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), 1000, 0, null, null,
                List.of(new BoardCard(HERCULES_BEETLE, Zone.MONSTER, 0, null, null),
                        new BoardCard(LAST_TURN, Zone.SPELL_TRAP, 0, true, null)));
        Player attacker = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(GEMINI, Zone.MONSTER, 0, null, null)));
        Set<Integer> offeredIn = new HashSet<>();
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(5L, null, List.of(holder, attacker), 0))) {
            // The holder never activates anything, so the duel reaches the attack; the opponent plays as the bot.
            Bot passive = Bots.create(Bots.PASSIVE, 1, TestEngine.cards()), bot = Bots.create(Bots.GENERIC, 2, TestEngine.cards());
            duel.advance();
            while (!duel.finished() && duel.turn() <= 2) {
                Prompt p = duel.prompt().orElseThrow();
                Board board = duel.board(p.player());
                if (p instanceof SelectChain c && duel.playerAt(p.player()) == 0
                        && c.chains().stream().map(Activatable::card).anyMatch(r -> r.code() == LAST_TURN))
                    offeredIn.add(board.phase());
                duel.answer((duel.playerAt(p.player()) == 0 ? passive : bot).answer(p, board));
            }
            assertThat(duel.turn()).isGreaterThanOrEqualTo(2);
        }
        assertThat(offeredIn).isNotEmpty();   // on the opponent's turn, outside the Battle Phase
        assertThat(offeredIn).noneMatch(phase -> phase >= Board.BATTLE_START && phase <= Board.BATTLE);
    }
}
