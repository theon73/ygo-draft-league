package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static com.ygoleague.duel.bot.LearnedNoPeekingEngineTest.ALL;
import static com.ygoleague.duel.bot.LearnedNoPeekingEngineTest.firstDecision;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The learned search in the real engine (YGO-234): it plays whole duels, explains every decision, and stops a try just
 * before a draw. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class LearnedSearchEngineTest {

    static final int POT_OF_GREED = 55144522, SANGAN = NoPeekingEngineTest.SANGAN;

    @Test
    void aTryThatWouldDrawStopsBeforeTheDraw() {
        // Pot of Greed's two cards would show the bot its next draws: with no quiet board before them, it can't be scored.
        List<BoardCard> mine = List.of(hand(POT_OF_GREED), hand(SANGAN), monster(MOKEY, 0));
        Player p0 = new Player(DuelSpec.Controller.BOT, null, new Deck(BothSides.deck(MOKEY), null), 8000, 0, null, null, mine, null);
        Player p1 = new Player(DuelSpec.Controller.BOT, null, new Deck(BothSides.deck(MOKEY), null), 8000, 0, null, null,
                List.of(monster(GEMINI, 0)), null);
        LearnedSearch.Decision d = firstDecision(new DuelSpec(3L, null, List.of(p0, p1), 0), ALL);
        LearnedSearch.Choice pot = d.choices().stream().filter(c -> c.option().equals("activate Pot of Greed")).findFirst().orElseThrow();
        assertThat(pot.chance()).isNull();
        assertThat(pot.stop()).isEqualTo("shows a draw at once");
        // It's the rules' own pick (draw first, rule 20): with nothing to compare it to, it stands.
        assertThat(pot.rules()).isTrue();
        assertThat(d.outcome()).isEqualTo("unscored");
        assertThat(d.chosen()).isEqualTo("activate Pot of Greed");
    }

    @Test
    void itPlaysWholeDuelsAndExplainsEveryDecision() throws Exception {
        // Demise with its plan against itself, the learned bot on one side: every searched decision is recorded with
        // the rules' pick among its candidates, and every change names a candidate that beat the rules' pick.
        Path decks = Path.of("src/spike/decks");
        DuelSpec.Deck demise = Ydk.read(decks.resolve("demise-koa.ydk"));
        List<LearnedSearch.Decision> decisions = Collections.synchronizedList(new ArrayList<>());
        LearnedSearch.sink = decisions::add;
        try {
            Simulation.Config c = new Simulation.Config(new Simulation.Side("demise", demise, Bots.LEARNED, "demise-koa"),
                    new Simulation.Side("demise", demise, Bots.GENERIC, "demise-koa"), 2, 11, 2, null, true);
            Simulation.Report r = Simulation.run(TestEngine.get(), c);
            assertThat(r.unfinished()).isZero();
            assertThat(r.refused()).isZero();
        } finally {
            LearnedSearch.sink = null;
        }
        assertThat(decisions).isNotEmpty();
        for (LearnedSearch.Decision d : decisions) {
            assertThat(d.choices()).filteredOn(LearnedSearch.Choice::rules).hasSize(1);
            if (!d.override()) continue;
            LearnedSearch.Choice rules = d.choices().stream().filter(LearnedSearch.Choice::rules).findFirst().orElseThrow();
            LearnedSearch.Choice chosen = d.choices().stream().filter(x -> x.option().equals(d.chosen()) && !x.rules() && x.chance() != null)
                    .max(java.util.Comparator.comparingDouble(LearnedSearch.Choice::chance)).orElseThrow();
            assertThat(chosen.chance() - rules.chance()).isGreaterThan(chosen.breaksPlan() ? 0.10 : 0.03);
            assertThat(chosen.hardRule()).isNull();
        }
    }
}
