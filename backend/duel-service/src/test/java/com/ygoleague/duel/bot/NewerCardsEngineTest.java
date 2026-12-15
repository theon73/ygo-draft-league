package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The duel board for the March 2017 pool's mechanics (YGO-188): real duels between Pendulum decks with Xyz Extra Decks,
 * checking what each player's board shows: Xyz materials, Pendulum Scales, and the opponent's face-up Extra Deck.
 */
@Tag("engine")
class NewerCardsEngineTest {

    /** What the boards showed over a run, as either player saw them. */
    static final class Seen {
        int materials, unknownMaterials, scales, theirFaceUpExtra, theirHiddenExtra, separatePendulumZones;
    }

    @Test
    void theBoardShowsXyzMaterialsScalesAndTheOpponentsFaceUpExtraDeck() throws Exception {
        Seen seen = play(DuelSpec.Ruleset.MR5, 30);
        assertThat(seen.materials).as("monsters with Xyz materials").isPositive();
        assertThat(seen.unknownMaterials).as("materials without a code").isZero();
        assertThat(seen.scales).as("Pendulum cards with their Scale").isPositive();
        assertThat(seen.theirFaceUpExtra).as("the opponent's face-up Extra Deck cards").isPositive();
        assertThat(seen.theirHiddenExtra).as("face-down Extra Deck cards of the opponent's shown").isZero();
        assertThat(seen.separatePendulumZones).as("MR5: Pendulum Zones are Spell & Trap Zones").isZero();
    }

    @Test
    void masterRule3HasItsOwnPendulumZones() throws Exception {
        // Zones 6 and 7 of the Spell & Trap row (YGO-189 draws them on the screen).
        assertThat(play(DuelSpec.Ruleset.MR3, 20).separatePendulumZones).isPositive();
    }

    private static Seen play(DuelSpec.Ruleset ruleset, int duels) throws Exception {
        List<Integer> pendulums = new ArrayList<>(), xyz = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("pools/tcg-2017-03-31.tsv"))) {
            String[] f = line.split("\t");
            if (f[1].equals("effect_pendulum") || f[1].equals("normal_pendulum")) pendulums.add(Integer.parseInt(f[0]));
            if (f[1].equals("xyz")) xyz.add(Integer.parseInt(f[0]));
        }
        PoolDecks pool = new PoolDecks(pendulums, xyz);
        Random rng = new Random(188);
        Seen seen = new Seen();
        for (int i = 0; i < duels; i++) {
            Deck a = pool.random(rng), b = pool.random(rng);
            DuelSpec spec = new DuelSpec((long) i, new DuelSpec.Rules(ruleset, null, null, null),
                    List.of(BotDuelTest.bot(a), BotDuelTest.bot(b)), i % 2);
            Bot[] bots = {watching(Bots.create(Bots.GENERIC, null, i, TestEngine.cards()), seen),
                    watching(Bots.create(Bots.GENERIC, null, i + 1000, TestEngine.cards()), seen)};
            BotDuel.play(TestEngine.get(), spec, bots[0], bots[1]);
        }
        return seen;
    }

    private static Bot watching(Bot inner, Seen seen) {
        return new Bot() {
            @Override
            public byte[] answer(Prompt p, Board board) {
                for (Board.Side side : List.of(board.me(), board.opponent())) {
                    for (Board.Card c : side.monsters()) {
                        if (c == null || c.materials().isEmpty()) continue;
                        seen.materials++;
                        seen.unknownMaterials += (int) c.materials().stream().filter(m -> m.code() == 0).count();
                    }
                    for (Board.Card c : side.spells()) {
                        if (c == null || !c.faceUp() || (c.type() & 0x1000000) == 0) continue;
                        if (c.lscale() > 0 || c.rscale() > 0) seen.scales++;
                        if (c.sequence() >= 6) seen.separatePendulumZones++;
                    }
                }
                for (Board.Card c : board.opponent().extra()) {
                    if (c.known() && c.faceUp()) seen.theirFaceUpExtra++;
                    else seen.theirHiddenExtra++;
                }
                return inner.answer(p, board);
            }

            @Override
            public void knowDeck(List<Integer> main) {
                inner.knowDeck(main);
            }
        };
    }
}
