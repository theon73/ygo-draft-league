package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** Bot-vs-bot duels in the real engine (YGO-109). Needs the native core: ./gradlew :duel-service:engineTest */
@Tag("engine")
class BotDuelTest {

    static final Path DECKS = Path.of("src/spike/decks");

    @Test
    void genericBotsPlayGauntletDecksToTheEndWithNoRefusedAnswer() throws Exception {
        Simulation.Report r = Simulation.run(TestEngine.get(), config("generic", "generic", 40, 2));
        assertThat(r.unfinished()).isZero();
        assertThat(r.refused()).isZero();
        assertThat(r.winsA() + r.winsB() + r.draws()).isEqualTo(40);
    }

    @Test
    void levelOneClearlyBeatsLevelZero() throws Exception {
        // Each bot plays each deck, so the result is about the bot, not the deck.
        Simulation.Report genericFirst = Simulation.run(TestEngine.get(), config("generic", "random", 40, 2));
        Simulation.Report randomFirst = Simulation.run(TestEngine.get(), config("random", "generic", 40, 2));
        long genericWins = genericFirst.winsA() + randomFirst.winsB();
        assertThat(genericWins).isGreaterThanOrEqualTo(64);   // at least 80% of 80; measured: about 94%
    }

    @Test
    void aRunReplaysExactlyWhateverTheThreads() throws Exception {
        Simulation.Report one = Simulation.run(TestEngine.get(), config("generic", "generic", 8, 1));
        Simulation.Report four = Simulation.run(TestEngine.get(), config("generic", "generic", 8, 4));
        assertThat(four.outcomes()).usingRecursiveFieldByFieldElementComparator().isEqualTo(one.outcomes());
    }

    @Test
    void searchBotsCopiesOfTheDuelMatchTheRealOneAndItReplaysExactly() throws Exception {
        // YGO-165 spike: every try replays the duel so far; a copy out of step would mean the engine isn't deterministic.
        long mismatches = SearchBot.MISMATCHES.get(), searches = SearchBot.SEARCHES.get();
        Simulation.Report one = Simulation.run(TestEngine.get(), config("search", "generic", 4, 1));
        Simulation.Report two = Simulation.run(TestEngine.get(), config("search", "generic", 4, 2));
        assertThat(one.unfinished()).isZero();
        assertThat(one.refused()).isZero();
        assertThat(SearchBot.SEARCHES.get()).isGreaterThan(searches);
        assertThat(SearchBot.MISMATCHES.get()).isEqualTo(mismatches);
        assertThat(two.outcomes()).usingRecursiveFieldByFieldElementComparator().isEqualTo(one.outcomes());
    }

    @Test
    void branchBenchRebuildsTheDuelExactlyAtEveryBranchPoint() throws Exception {
        // YGO-166: each branch point is replayed with rebuilt bots; they must answer as the log did, and playing on
        // with the generic bot's own pick must end as the real duel did.
        BranchBench.Side side = new BranchBench.Side("19", Ydk.read(DECKS.resolve("gauntlet-player-19.ydk")), null);
        BranchBench.Report r = BranchBench.run(TestEngine.get(), new BranchBench.Config(side, side, 4, 1, 2));
        assertThat(r.branches()).isNotEmpty();
        assertThat(r.warmMismatches()).isZero();
        assertThat(r.replayMismatches()).isZero();
    }

    @Test
    void genericBotHandlesRandomDecksFromTheWholePool() throws Exception {
        // Random 40-card decks from the March 2008 pool: every kind of prompt a classic card can raise.
        List<Integer> main = new ArrayList<>(), extra = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("pools/tcg-2008-03-01.tsv"))) {
            String[] f = line.split("\t");
            (f[1].equals("fusion") ? extra : main).add(Integer.parseInt(f[0]));
        }
        Random rng = new Random(109);
        int refused = 0, unfinished = 0;
        for (int i = 0; i < 60; i++) {
            DuelSpec spec = new DuelSpec((long) i, null, List.of(bot(randomDeck(rng, main, extra)), bot(randomDeck(rng, main, extra))), i % 2);
            BotDuel.Outcome o = BotDuel.play(TestEngine.get(), spec);
            refused += o.refused();
            if (!o.finished()) unfinished++;
        }
        assertThat(refused).isZero();
        assertThat(unfinished).isLessThanOrEqualTo(1);
    }

    static Simulation.Config config(String botA, String botB, int duels, int threads) throws Exception {
        return new Simulation.Config(
                new Simulation.Side("19", Ydk.read(DECKS.resolve("gauntlet-player-19.ydk")), botA),
                new Simulation.Side("20", Ydk.read(DECKS.resolve("gauntlet-player-20.ydk")), botB),
                duels, 1, threads, DuelSpec.Rules.DEFAULT);
    }

    static Player bot(Deck deck) {
        return new Player(DuelSpec.Controller.BOT, Bots.GENERIC, deck, null, null, null, null, null);
    }

    static Deck randomDeck(Random rng, List<Integer> main, List<Integer> extra) {
        List<Integer> m = new ArrayList<>();
        for (int i = 0; i < 40; i++) m.add(main.get(rng.nextInt(main.size())));
        List<Integer> e = new ArrayList<>(extra);
        Collections.shuffle(e, rng);
        return new Deck(m, e.subList(0, 15));
    }
}
