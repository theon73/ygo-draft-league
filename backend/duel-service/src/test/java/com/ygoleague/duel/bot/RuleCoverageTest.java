package com.ygoleague.duel.bot;

import static com.ygoleague.duel.bot.CardRulesTest.CARDS;
import static com.ygoleague.duel.bot.CardRulesTest.DATA;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.ygoleague.duel.engine.DuelEngine.CardData;
import org.junit.jupiter.api.Test;

/** The rule-coverage report's routing (YGO-143) on cards whose handling we know, with the real tags. */
class RuleCoverageTest {

    static final int CONTINUOUS = 0x20000;
    static final int SKILL_DRAIN = 82732705, POT_OF_GREED = 55144522, MIRROR_FORCE = 44095762, METALMORPH = 68540058,
            LILY = 79575620, AFTER_THE_STRUGGLE = 25345186, VANILLA = 2_100_000;

    static {
        DATA.put(SKILL_DRAIN, new CardData(SKILL_DRAIN, "Skill Drain", TYPE_TRAP | CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(POT_OF_GREED, new CardData(POT_OF_GREED, "Pot of Greed", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(MIRROR_FORCE, new CardData(MIRROR_FORCE, "Mirror Force", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(METALMORPH, new CardData(METALMORPH, "Metalmorph", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(LILY, new CardData(LILY, "Injection Fairy Lily", TYPE_MONSTER | 0x20, 3, 0, 0, 400, 1500));
        DATA.put(AFTER_THE_STRUGGLE, new CardData(AFTER_THE_STRUGGLE, "After the Struggle", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(VANILLA, new CardData(VANILLA, "Vanilla", TYPE_MONSTER | 0x10, 4, 0, 0, 1800, 1000));
    }

    final RuleCoverage coverage = new RuleCoverage(CardTags.shipped(), CARDS);

    @Test
    void cardsTheRulesJudgeAreNotFallback() {
        for (int code : new int[]{POT_OF_GREED, MIRROR_FORCE, METALMORPH, LILY, AFTER_THE_STRUGGLE})
            assertThat(coverage.cover(code, "card " + code).fallback()).as("card %d", code).isFalse();
    }

    @Test
    void skillDrainIsALockAndASecondCopyWaits() {
        RuleCoverage.Coverage c = coverage.cover(SKILL_DRAIN, "Skill Drain");
        assertThat(c.fallback()).isFalse();   // the coverage review's locks (YGO-145)
        assertThat(c.routes()).allMatch(r -> CoverageRules.Cover.LOCK.label.equals(r.rule()));
        assertThat(c.flags()).contains("Continuous (a second copy waits, unless it has a target)");
    }

    @Test
    void aVanillaHasNothingToActivate() {
        assertThat(coverage.cover(VANILLA, "Vanilla").activatable()).isFalse();
    }
}
