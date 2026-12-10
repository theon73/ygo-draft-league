package com.ygoleague.duels;

import com.ygoleague.duels.FirstTurn.Decision;
import com.ygoleague.duels.FirstTurn.Hand;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Who goes first against a person (YGO-148): rock-paper-scissors, ties replayed; the coin; the winner's or loser's choice. */
class FirstTurnTest {

    @Test
    void rockPaperScissors() {
        assertThat(FirstTurn.winner(Hand.ROCK, Hand.SCISSORS)).isZero();
        assertThat(FirstTurn.winner(Hand.ROCK, Hand.PAPER)).isOne();
        assertThat(FirstTurn.winner(Hand.SCISSORS, Hand.PAPER)).isZero();
        assertThat(FirstTurn.winner(Hand.PAPER, Hand.PAPER)).isNull();
    }

    @Test
    void aTieGoesToTheTiesAndARoundStartsAgain() {
        Decision d = Decision.rps().play(1, Hand.ROCK);
        assertThat(d.first()).isNull();
        assertThatThrownBy(() -> Decision.rps().play(1, Hand.ROCK).play(1, Hand.PAPER)).isInstanceOf(IllegalStateException.class);
        d = d.play(0, Hand.ROCK);
        assertThat(d.ties()).hasSize(1);
        assertThat(d.host()).isNull();
        d = d.play(0, Hand.PAPER).play(1, Hand.SCISSORS);
        assertThat(d.first()).isNull();
        assertThat(d.chooser()).as("the winner chooses").isOne();
        assertThat(d.host()).isEqualTo(Hand.PAPER);
        Decision won = d;
        assertThatThrownBy(() -> won.play(0, Hand.ROCK)).isInstanceOf(IllegalStateException.class);
        assertThat(d.choose(1, false).first()).as("the winner may go second").isZero();
        assertThat(d.choose(1, false).guest()).as("the hands stay for the reveal").isEqualTo(Hand.SCISSORS);
    }

    @Test
    void theLoserChooses() {
        assertThat(Decision.choice(1).choose(1, false).first()).isZero();
        assertThatThrownBy(() -> Decision.choice(1).choose(0, true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theHostCallsTheCoinAndItsWinnerChooses() {
        Decision coin = Decision.coin();
        assertThat(coin.calling()).isTrue();
        assertThatThrownBy(() -> coin.call(1, true, true)).as("the host calls").isInstanceOf(IllegalStateException.class);
        assertThat(coin.call(0, true, true).chooser()).isZero();
        assertThat(coin.call(0, false, true).chooser()).isOne();
        Decision tails = coin.call(0, false, false);
        assertThat(tails.chooser()).isZero();
        assertThat(tails.call()).isFalse();
        assertThatThrownBy(() -> tails.call(0, true, true)).isInstanceOf(IllegalStateException.class);
        assertThat(tails.choose(0, false).first()).isOne();
    }

    @Test
    void readsADecisionStoredBeforeTheWinnerChose() {
        // YGO-148's first version: the toss decided first at once (the host called heads), no call or chooser stored.
        Decision old = JsonMapper.builder().build().readValue(
                "{\"method\":\"COIN\",\"ties\":[],\"heads\":true,\"first\":0}", Decision.class);
        assertThat(old.call()).isNull();
        assertThat(old.choosing()).isFalse();
        assertThat(old.calling()).isFalse();
        Decision rps = JsonMapper.builder().build().readValue(
                "{\"method\":\"RPS\",\"host\":\"ROCK\",\"guest\":\"SCISSORS\",\"ties\":[],\"first\":0}", Decision.class);
        assertThat(rps.playing()).isFalse();
        assertThat(rps.choosing()).isFalse();
    }
}
