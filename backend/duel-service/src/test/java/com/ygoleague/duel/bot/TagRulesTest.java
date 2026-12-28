package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The card rules read from the tags for the March 2017 fallback (YGO-277, {@link TagRules}). */
class TagRulesTest {

    static final int STARDUST_SPARK_DRAGON = 83994433, BREAKTHROUGH_SKILL = 78474168, BREAKER = 71413901, GRAY_WING = 29618570,
            SASUKE_SAMURAI_2 = 11760174, BARKIONS_BARK = 11813722, POT_OF_GREED = 55144522;
    static final int EFFECT_MONSTER = TYPE_MONSTER | 0x20;

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
    final CoverageRules coverage = new CoverageRules(rules, CARDS);

    static Board board(int turnPlayer, int phase, int theirLp, List<Card> mine, List<Card> theirs, List<Board.Link> chain) {
        return new Board(ME, turnPlayer, phase, 3, new int[]{8000, theirLp}, side(mine, List.of(), 30), side(theirs, List.of(), 30),
                chain, List.<Message>of());
    }

    @Test
    void anXyzTakingTheOpponentsMonsterIsRemoval() {
        CardTags.Effect ark = CardTags.shipped().effects(TagReader2017Test.NUMBER_101).getFirst();
        assertThat(CardRules.family(ark, "xyz")).isEqualTo(CardRules.Family.REMOVAL);
    }

    @Test
    void protectionWaitsForACardAboutToGo() {
        Card spark = card(STARDUST_SPARK_DRAGON, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2500, 2000, TYPE_MONSTER | 0x2000);
        Card other = card(VANILLA, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER);
        Activatable effect = new Activatable(spark.ref(), 0, 0);
        assertThat(coverage.cover(STARDUST_SPARK_DRAGON)).isEqualTo(CoverageRules.Cover.PROTECT);

        Board quiet = board(THEM, MAIN1, 8000, List.of(spark, other), List.of(), List.of());
        assertThat(coverage.verdict(effect, quiet, true).use()).isFalse();
        // Their Dark Hole on the chain: the most valuable of the bot's monsters is kept.
        Board wipe = board(THEM, MAIN1, 8000, List.of(spark, other), List.of(), List.of(new Board.Link(DARK_HOLE, THEM, 0, List.of())));
        CardRules.Verdict v = coverage.verdict(effect, wipe, true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(spark.ref());
        // Never in the bot's own Main Phase.
        assertThat(coverage.verdict(effect, board(ME, MAIN1, 8000, List.of(spark, other), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void aHandTrapKeepsItsOwnRule() {
        // Effect Veiler negates a monster too, but YGO-273's hand-trap rule judges it (Theo's calls), not this one.
        assertThat(coverage.cover(HandTraps.EFFECT_VEILER)).isNull();
    }

    @Test
    void negatingAMonsterWaitsForAnEffectWorthStopping() {
        Card skill = card(BREAKTHROUGH_SKILL, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card breaker = card(BREAKER, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1600, 1000, EFFECT_MONSTER);
        Activatable effect = new Activatable(skill.ref(), 0, 0);
        assertThat(coverage.cover(BREAKTHROUGH_SKILL)).isEqualTo(CoverageRules.Cover.NEGATE_MONSTER);

        assertThat(coverage.verdict(effect, board(THEM, MAIN1, 8000, List.of(skill), List.of(breaker), List.of()), true).use()).isFalse();
        // Breaker's effect on the chain destroys one of the bot's cards: negated, Breaker the target.
        Board breaking = board(THEM, MAIN1, 8000, List.of(skill), List.of(breaker), List.of(new Board.Link(BREAKER, THEM, 0, List.of())));
        CardRules.Verdict v = coverage.verdict(effect, breaking, true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(breaker.ref());
    }

    @Test
    void anExtraAttackIsUsedWhenTheSecondAttackWins() {
        Card wing = card(GRAY_WING, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1300, 700, EFFECT_MONSTER);
        Activatable effect = new Activatable(wing.ref(), 0, 0);
        assertThat(coverage.cover(GRAY_WING)).isEqualTo(CoverageRules.Cover.EXTRA_ATTACK);
        // They're at 2000 with an empty field: two attacks of 1300 win the duel, one doesn't.
        assertThat(coverage.verdict(effect, board(ME, MAIN1, 2000, List.of(wing), List.of(), List.of()), false).use()).isTrue();
        // A 2000 in their Attack Position stops both attacks: not worth the discard.
        Card wall = card(VANILLA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2000, 2000, TYPE_MONSTER);
        assertThat(coverage.verdict(effect, board(ME, MAIN1, 2000, List.of(wing), List.of(wall), List.of()), false).use()).isFalse();
        // Not after the battles.
        assertThat(coverage.verdict(effect, board(ME, MAIN2, 2000, List.of(wing), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void aSpellAndTrapLockIsUsedBeforeAttackingIntoSetCards() {
        // Theo's call (2026-12-27): in the bot's own turn before its attacks, against a face-down Spell or Trap.
        Card sasuke = card(SASUKE_SAMURAI_2, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1000, 1000, EFFECT_MONSTER);
        Card set = card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, 0);
        Activatable effect = new Activatable(sasuke.ref(), 0, 0);
        assertThat(coverage.cover(SASUKE_SAMURAI_2)).isEqualTo(CoverageRules.Cover.SPELL_TRAP_LOCK);

        assertThat(coverage.verdict(effect, board(ME, MAIN1, 8000, List.of(sasuke), List.of(set), List.of()), false).use()).isTrue();
        // Nothing set to stop, or after the battles, or in answer: no.
        assertThat(coverage.verdict(effect, board(ME, MAIN1, 8000, List.of(sasuke), List.of(), List.of()), false).use()).isFalse();
        assertThat(coverage.verdict(effect, board(ME, MAIN2, 8000, List.of(sasuke), List.of(set), List.of()), false).use()).isFalse();
        assertThat(coverage.verdict(effect, board(THEM, MAIN1, 8000, List.of(sasuke), List.of(set), List.of()), true).use()).isFalse();
        // A Spell still in hand comes first: the lock would stop it too.
        Card pot = card(POT_OF_GREED, ME, LOCATION_HAND, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL);
        Board holding = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(sasuke), List.of(pot), 30),
                side(List.of(set), List.of(), 30), List.of(), List.<Message>of());
        assertThat(coverage.verdict(effect, holding, false).use()).isFalse();
    }

    @Test
    void onlyALockOnEverySpellAndTrapCounts() {
        // Barkion's Bark stops only Traps (re:GetHandler():IsTrap() and ...): not this rule's kind.
        assertThat(CardTags.shipped().effects(BARKIONS_BARK).stream().anyMatch(e -> e.does("no-spell-trap"))).isFalse();
        assertThat(coverage.cover(BARKIONS_BARK)).isNotEqualTo(CoverageRules.Cover.SPELL_TRAP_LOCK);
    }
}
