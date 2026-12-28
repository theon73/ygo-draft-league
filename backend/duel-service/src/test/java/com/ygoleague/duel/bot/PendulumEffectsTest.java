package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.Activatable;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** A Scale's own effects and what a Pendulum monster's destruction costs (YGO-274). */
class PendulumEffectsTest {

    static final int SILVERD = 7868571, IGKNIGHT_SQUIRE = 24131534, FLASH_KNIGHT = 17390179;
    static final int PENDULUM = TYPE_MONSTER | 0x10 | ExtraDeckRules.TYPE_PENDULUM;

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
    final ExtraDeckRules extraDeck = new ExtraDeckRules(rules, CARDS, CardTags.shipped());

    private static Card scale(int code, int seq) {
        return card(code, ME, LOCATION_SZONE, seq, POS_FACEUP, 0, 0, PENDULUM);
    }

    @Test
    void theIgknightsAndTheMetalfoesTakeScalesAway() {
        Card squire = scale(IGKNIGHT_SQUIRE, 0), silverd = scale(SILVERD, 4);
        Board board = board(ME, MAIN1, List.of(squire, silverd), List.of(), List.of(), List.of());
        assertThat(extraDeck.leavesScales(new Activatable(squire.ref(), 0, 0), board)).isTrue();
        assertThat(extraDeck.leavesScales(new Activatable(silverd.ref(), 0, 0), board)).isTrue();
        assertThat(extraDeck.targetsOwnCard(new Activatable(silverd.ref(), 0, 0), board)).isTrue();
    }

    @Test
    void metalfoesDestroysTheOtherScaleAndNeverAMonsterForGood() {
        Card silverd = scale(SILVERD, 0), knight = scale(FLASH_KNIGHT, 4);
        Card gemini = monster(ME, 0, 1900, 900, POS_FACEUP_ATTACK);
        Activatable effect = new Activatable(silverd.ref(), 0, 0);
        Board alone = board(ME, MAIN2, List.of(silverd, gemini), List.of(), List.of(), List.of());
        assertThat(extraDeck.ownTarget(effect, alone)).isNull();
        Board paired = board(ME, MAIN2, List.of(silverd, knight, gemini), List.of(), List.of(), List.of());
        assertThat(extraDeck.ownTarget(effect, paired)).isEqualTo(knight.ref());
    }

    @Test
    void aDestroyedPendulumMonsterIsWorthHalf() {
        // It goes to the Extra Deck face-up, to be Pendulum Summoned again; banished, it's gone like any monster.
        CardTags.Effect destroy = CardTags.shipped().effects(DARK_HOLE).getFirst();
        Card pendulum = card(FLASH_KNIGHT, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 600, PENDULUM);
        Card plain = card(VANILLA, THEM, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1800, 600, TYPE_MONSTER);
        Board board = board(ME, MAIN1, List.of(), List.of(pendulum, plain), List.of(), List.of());
        assertThat(rules.worthToRemove(destroy, pendulum, board)).isEqualTo(rules.worthToRemove(destroy, plain, board) - 900);
        assertThat(CardRules.toExtraDeck(destroy, pendulum)).isTrue();
        assertThat(CardRules.toExtraDeck(destroy, plain)).isFalse();
    }
}
