package com.ygoleague.duel.bot;

import com.ygoleague.duel.bot.BothSides.Duel;
import com.ygoleague.duel.bot.BothSides.Side;
import com.ygoleague.duel.engine.Message;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Scale's own effects in the real engine, Master Rule 3 (YGO-274): one that destroys the Scales waits for the turn's
 * Pendulum Summon (the fallback used it first, and the summon never came), and one that destroys a face-up card the
 * bot picks takes the Scale, not a monster. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class PendulumEffectsEngineTest {

    static final int IGKNIGHT_SQUIRE = 24131534, IGKNIGHT_CRUSADER = 61639289, IGKNIGHT_TEMPLAR = 97024987,
            SILVERD = 7868571, METALFOES_FUSION = 73594093, FLASH_KNIGHT = 17390179, WARWOLF = 69247929, MYSTICAL_ELF = 15025844,
            SKULL = 70781052;
    static final long SET_AS_SCALE = 1160;   // the core's string for activating a Pendulum monster as a Scale

    @Test
    void theIgknightsDestroyTheirScalesAfterThePendulumSummon() {
        // Scales 7 and 2 bring the two Level 4s; the Igknights' effect (destroy both, add a FIRE Warrior) comes after.
        Duel duel = play(new Side(List.of(hand(IGKNIGHT_SQUIRE), hand(IGKNIGHT_CRUSADER), hand(WARWOLF), hand(MYSTICAL_ELF)))
                .withDeck(IGKNIGHT_TEMPLAR).masterRule3(), new Side(List.of(monster(SKULL, 0))), true, 1);
        int pendulum = firstSpecialSummon(duel), igknight = activation(duel, IGKNIGHT_SQUIRE, IGKNIGHT_CRUSADER);
        assertThat(specialSummoned(duel)).contains(WARWOLF, MYSTICAL_ELF);
        assertThat(igknight).isGreaterThan(pendulum);
    }

    @Test
    void metalfoesDestroysItsOwnScaleNotAMonster() {
        // Silverd: "destroy another face-up card you control, then Set a Metalfoes Spell/Trap". It waits for Flash Knight
        // (Scale 7) and the Pendulum Summon, then destroys Flash Knight (back to the Extra Deck), not Gemini Elf.
        Duel duel = play(new Side(List.of(monster(GEMINI, 0), hand(SILVERD), hand(FLASH_KNIGHT), hand(WARWOLF), hand(MYSTICAL_ELF)))
                .withDeck(METALFOES_FUSION).masterRule3(), new Side(List.of(monster(SKULL, 0))), true, 1);
        assertThat(specialSummoned(duel)).contains(WARWOLF, MYSTICAL_ELF);
        assertThat(activation(duel, SILVERD)).isGreaterThan(firstSpecialSummon(duel));
        assertThat(duel.field()).contains(GEMINI);
    }

    private static List<Integer> specialSummoned(Duel duel) {
        return duel.messages().stream().filter(m -> m instanceof Message.Summoning s && s.type() == Message.MSG_SPSUMMONING
                && s.card().controller() == duel.seat()).map(m -> ((Message.Summoning) m).card().code()).toList();
    }

    private static int firstSpecialSummon(Duel duel) {
        for (int i = 0; i < duel.messages().size(); i++)
            if (duel.messages().get(i) instanceof Message.Summoning s && s.type() == Message.MSG_SPSUMMONING && s.card().controller() == duel.seat())
                return i;
        return -1;
    }

    /** The first of the bot's activations of any of {@code codes}' effects (not setting it as a Scale), or -1. */
    private static int activation(Duel duel, int... codes) {
        for (int i = 0; i < duel.messages().size(); i++)
            if (duel.messages().get(i) instanceof Message.Chaining c && c.player() == duel.seat()
                    && c.description() != SET_AS_SCALE)
                for (int code : codes) if (c.card().code() == code) return i;
        return -1;
    }
}
