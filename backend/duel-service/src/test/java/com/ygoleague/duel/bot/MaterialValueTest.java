package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board.Card;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a monster is worth as a Tribute or material (YGO-272; Theo, 2026-12-27): a Pendulum monster at half, since it
 * goes to the Extra Deck face-up to be Pendulum Summoned again; a material kept for a Synchro or Xyz this turn is worth
 * that monster's ATK more, so it's Tributed last.
 */
class MaterialValueTest {

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);

    @Test
    void aPendulumMonsterIsWorthHalf() {
        Card plain = card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER);
        Card pendulum = card(VANILLA, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER | ExtraDeckRules.TYPE_PENDULUM);
        assertThat(rules.tributeValue(plain)).isEqualTo(1800);
        assertThat(rules.tributeValue(pendulum)).isEqualTo(900);
    }

    @Test
    void aKeptMaterialIsTributedLastThisTurnOnly() {
        Card kept = card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1000, 1000, TYPE_MONSTER);
        Card other = card(VANILLA, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER);
        rules.reserveMaterials(List.of(kept), 2600);
        assertThat(rules.tributeValue(kept)).isEqualTo(3600).isGreaterThan(rules.tributeValue(other));
        rules.reserveMaterials(List.of(), 0);
        assertThat(rules.tributeValue(kept)).isEqualTo(1000);
    }
}
