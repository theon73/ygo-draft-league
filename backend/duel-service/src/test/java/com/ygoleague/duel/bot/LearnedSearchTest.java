package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectEffectYesNo;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The learned search's parts that need no engine (YGO-234): which candidates break a deck plan, what the opponent may
 * answer with inside a try, the quick score past K, and its settings.
 */
class LearnedSearchTest {

    static final CardRef A = new CardRef(1, 0, LOCATION_HAND, 0, POS_FACEDOWN), B = new CardRef(2, 0, LOCATION_HAND, 1, POS_FACEDOWN);
    static final SelectIdleCmd IDLE = new SelectIdleCmd(0, List.of(A, B), List.of(), List.of(), List.of(A, B), List.of(),
            List.of(), true, true, false);
    static final byte[] SUMMON_A = Answers.command(SearchBot.SUMMON, 0), SUMMON_B = Answers.command(SearchBot.SUMMON, 1),
            SET_A = Answers.command(SearchBot.SET_MONSTER, 0), BATTLE = Answers.command(SearchBot.TO_BATTLE, 0);

    /** The rules below a plan: always summon the first card offered. */
    static final Bot RULES = (p, b) -> Answers.command(SearchBot.SUMMON, 0);

    private static PlanWatch watched(Layer plan) {
        PlanWatch w = new PlanWatch(plan);
        new LayeredBot(List.of(w), RULES).answer(IDLE, null);
        return w;
    }

    @Test
    void aPlanThatPassesBreaksNothing() {
        PlanWatch w = watched((p, b, below) -> Optional.empty());
        for (byte[] o : SearchBot.options(IDLE)) assertThat(w.breaks(IDLE, o)).isFalse();
    }

    @Test
    void aPlanThatPicksIsBrokenByEveryOtherOption() {
        PlanWatch w = watched((p, b, below) -> Optional.of(SET_A));
        assertThat(w.breaks(IDLE, SET_A)).isFalse();
        assertThat(w.breaks(IDLE, SUMMON_A)).isTrue();
        assertThat(w.breaks(IDLE, BATTLE)).isTrue();
    }

    @Test
    void aPlanThatAsksTheRulesAndAgreesIsPassing() {
        PlanWatch w = watched((p, b, below) -> Optional.of(below.answer(p, b)));
        assertThat(w.breaks(IDLE, SUMMON_B)).isFalse();
        assertThat(w.breaks(IDLE, SET_A)).isFalse();
    }

    @Test
    void aPlanThatNarrowsIsBrokenOnlyByWhatItTookAway() {
        // "Never card 1": the plan asks the rules without it.
        PlanWatch w = watched((p, b, below) -> Optional.of(Narrow.idle((SelectIdleCmd) p, b, below, r -> r.code() == 1, a -> false)));
        assertThat(w.breaks(IDLE, SUMMON_A)).isTrue();
        assertThat(w.breaks(IDLE, SET_A)).isTrue();
        assertThat(w.breaks(IDLE, SUMMON_B)).isFalse();
        assertThat(w.breaks(IDLE, BATTLE)).isFalse();
    }

    @Test
    void theOpponentAnswersOnlyWithFaceUpCardsAndCardsThatLeftTheField() {
        CardRef faceUp = new CardRef(10, 1, LOCATION_MZONE, 0, 0), set = new CardRef(11, 1, LOCATION_SZONE, 0, 0),
                inHand = new CardRef(12, 1, LOCATION_HAND, 0, 0), tomato = new CardRef(13, 1, LOCATION_GRAVE, 2, 0),
                oldGrave = new CardRef(14, 1, LOCATION_GRAVE, 1, 0);
        Board board = opponentBoard(new Card(10, 1, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, 0, 0, 1800, 1000),
                new Card(11, 1, LOCATION_SZONE, 0, POS_FACEDOWN, true, TYPE_TRAP, 0, 0, 0, 0, 0));
        List<Activatable> asked = new ArrayList<>();
        Bot rules = (p, b) -> {
            if (p instanceof SelectChain c) asked.addAll(c.chains());
            return p instanceof SelectChain ? Answers.index(0) : Answers.yesNo(true);
        };
        Set<String> left = new HashSet<>(Set.of(FaceUpOnly.place(tomato)));
        FaceUpOnly bot = new FaceUpOnly(rules, left);
        SelectChain chain = new SelectChain(1, 0, false, 0, 0, List.of(new Activatable(set, 0, 0), new Activatable(inHand, 0, 0),
                new Activatable(faceUp, 0, 0), new Activatable(tomato, 0, 0), new Activatable(oldGrave, 0, 0)));
        assertThat(bot.answer(chain, board)).isEqualTo(Answers.index(2));   // the face-up monster, in the full list
        assertThat(asked).extracting(Activatable::card).containsExactly(faceUp, tomato);
        assertThat(bot.answer(new SelectEffectYesNo(1, set, 0), board)).isEqualTo(Answers.yesNo(false));
        assertThat(bot.answer(new SelectEffectYesNo(1, tomato, 0), board)).isEqualTo(Answers.yesNo(true));
    }

    /** A board seen by the opponent (seat 1), with their cards on the field. */
    private static Board opponentBoard(Card monster, Card spell) {
        List<Card> monsters = new ArrayList<>(java.util.Collections.nCopies(5, (Card) null));
        List<Card> spells = new ArrayList<>(java.util.Collections.nCopies(5, (Card) null));
        monsters.set(0, monster);
        spells.set(0, spell);
        Side them = new Side(monsters, spells, List.of(), 1, List.of(), List.of(), 30, 0);
        Side bot = new Side(List.of(), List.of(), List.of(), 5, List.of(), List.of(), 30, 0);
        return new Board(1, 0, MAIN1, 3, new int[]{8000, 8000}, them, bot, List.of(), List.of());
    }

    @Test
    void pastKTheQuickScoreGoesForBattleThenWhatTheCardsPutOnTheBoard() {
        Card big = new Card(1, 0, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 1900, 300);
        Card wall = new Card(2, 0, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 100, 2000);
        Side me = new Side(List.of(), List.of(), List.of(big, wall), 2, List.of(), List.of(), 30, 0);
        Side them = new Side(List.of(), List.of(), List.of(), 5, List.of(), List.of(), 30, 0);
        Board board = new Board(0, 0, MAIN1, 3, new int[]{8000, 8000}, me, them, List.of(), List.of());
        int battle = LearnedSearch.prior(IDLE, BATTLE, board), summonBig = LearnedSearch.prior(IDLE, SUMMON_A, board),
                summonWall = LearnedSearch.prior(IDLE, SUMMON_B, board), setWall = LearnedSearch.prior(IDLE,
                Answers.command(SearchBot.SET_MONSTER, 1), board), end = LearnedSearch.prior(IDLE, Answers.command(SearchBot.TO_END, 0), board);
        assertThat(battle).isGreaterThan(summonBig);
        assertThat(summonBig).isGreaterThan(setWall);
        assertThat(setWall).isGreaterThan(summonWall);
        assertThat(end).isLessThan(summonWall);   // ending Main Phase 1 with a battle on offer: last
    }

    @Test
    void settingsLiveTrainingAndARunsOwn() {
        LearnedSearch.Settings live = LearnedSearch.Settings.LIVE;
        assertThat(live.candidates()).isEqualTo(6);
        assertThat(live.margin()).isEqualTo(0.03);
        assertThat(live.planMargin()).isEqualTo(0.10);
        assertThat(live.budgetMillis()).isEqualTo(1000);
        assertThat(live.training().planMargin()).isEqualTo(0.03);
        LearnedSearch.Settings run = live.with(Map.of("k", "4", "planMargin", "0.05", "budget", "0"));
        assertThat(run).isEqualTo(new LearnedSearch.Settings(4, 0.03, 0.05, 0, "tcg-2008-03"));
    }

    @Test
    void theShippedModelIsTheLearnedBotsJudge() {
        assertThat(LearnedSearch.model("tcg-2008-03")).isNotNull();
        assertThat(LearnedSearch.model("no-such-model")).isNull();
    }

    @Test
    void aDecisionSaysWhatItCompared() {
        LearnedSearch.Decision d = new LearnedSearch.Decision(1, 0, 42, 3, MAIN1, "override", "summon Sangan", 120, List.of(
                new LearnedSearch.Choice("summon Sangan", 0.61, false, false, null, null),
                new LearnedSearch.Choice("set Sangan", 0.54, true, false, null, null),
                new LearnedSearch.Choice("activate Cyber Valley", null, false, false, "rule 25", null)));
        assertThat(d.override()).isTrue();
        assertThat(d.summary()).isEqualTo("summon Sangan 61%, set Sangan 54% (rules)");
    }
}
