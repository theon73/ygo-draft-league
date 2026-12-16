package com.ygoleague.duel.power;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.power.CardPowerStats.Analysis;
import com.ygoleague.duel.power.CardPowerStats.Game;
import com.ygoleague.duel.power.CardPowerStats.Judged;
import com.ygoleague.duel.power.CardPowerStats.Side;
import com.ygoleague.duel.power.GauntletDecks.Kind;
import com.ygoleague.duel.power.GauntletDecks.Rated;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The card-power run's parts (YGO-207): Gauntlet-style decks, the games file, and the statistics. */
class CardPowerTest {

    @Test
    void decksAreDealtLikeAGauntletDraft() throws Exception {
        GauntletDecks decks = GauntletDecks.read(Path.of("../src/main/resources/gauntlet/ratings/tcg-2008-03.csv"));
        Map<Integer, Rated> cards = decks.cards();
        // Draftable Main Deck cards only: no Extra Deck, nothing undraftable (Thousand-Eyes Restrict is a fusion).
        assertThat(cards.values()).noneMatch(r -> r.name().equals("Thousand-Eyes Restrict"));
        assertThat(cards).hasSizeGreaterThan(2000);
        Random rng = new Random(7);
        int premium = 0, filler = 0, total = 0;
        for (int d = 0; d < 200; d++) {
            DuelSpec.Deck deck = decks.random(rng);
            assertThat(deck.main()).hasSize(40);
            assertThat(deck.extra()).isEmpty();
            Map<Kind, Integer> kinds = new HashMap<>();
            Map<Integer, Integer> copies = new HashMap<>();
            for (int code : deck.main()) {
                Rated r = cards.get(code);
                kinds.merge(r.kind(), 1, Integer::sum);
                copies.merge(code, 1, Integer::sum);
                if (r.tier() >= 4) premium++;
                if (r.tier() <= 1) filler++;
                total++;
            }
            assertThat(kinds).isEqualTo(Map.of(Kind.MONSTER, 22, Kind.SPELL, 10, Kind.TRAP, 8));
            assertThat(copies.values()).allMatch(n -> n <= 3);
        }
        // Balanced odds plus three guaranteed premium slots: about 10% + 3/40 premium, about 5% filler.
        assertThat((double) premium / total).isBetween(0.13, 0.21);
        assertThat((double) filler / total).isBetween(0.02, 0.08);
    }

    @Test
    void quotedFieldsReadWhole() {
        List<List<String>> rows = GauntletDecks.Csv.parse("a,b,c\n1,\"x, \"\"y\"\"\nz\",3\n");
        assertThat(rows).containsExactly(List.of("a", "b", "c"), List.of("1", "x, \"y\"\nz", "3"));
    }

    @Test
    void aGameLineReadsBack() {
        Game g = new Game(42, 1, 9, List.of(side(Set.of(1, 2), Set.of(1), Set.of()), side(Set.of(3), Set.of(), Set.of())));
        assertThat(Game.parse(g.line())).isEqualTo(g);
    }

    @Test
    void aCardThatWinsWhenDrawnIsFlaggedAboveItsTier() {
        // Twelve tier-2 monsters that change nothing, and "Ace", rated 2, whose player wins 80% of the duels it's drawn in.
        // Six tier-3 monsters worth +15 points when drawn: the tier Ace belongs with.
        Map<Integer, Rated> cards = new HashMap<>();
        for (int c = 1; c <= 12; c++) cards.put(c, new Rated(c, "Filler " + c, Kind.MONSTER, 2));
        for (int c = 20; c < 26; c++) cards.put(c, new Rated(c, "Strong " + c, Kind.MONSTER, 3));
        cards.put(99, new Rated(99, "Ace", Kind.MONSTER, 2));
        Random rng = new Random(1);
        List<Game> games = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            Set<Integer> deck = new LinkedHashSet<>(List.of(1 + rng.nextInt(12), 1 + rng.nextInt(12), 20 + rng.nextInt(6), 99));
            Set<Integer> drawn = new LinkedHashSet<>();
            double p = 0.5;
            for (int code : deck) {
                if (!rng.nextBoolean()) continue;
                drawn.add(code);
                if (code == 99) p += 0.3;
                else if (code >= 20) p += 0.15;
            }
            p = Math.min(0.95, p) - 0.1 * drawn.size() / 4;
            int winner = rng.nextDouble() < p ? 0 : 1;
            games.add(new Game(i, winner, 10, List.of(side(deck, drawn, drawn), side(Set.of(), Set.of(), Set.of()))));
        }
        Analysis a = CardPowerStats.analyze(games, cards);
        Judged ace = a.judged().stream().filter(j -> j.row().card().code() == 99).findFirst().orElseThrow();
        assertThat(ace.row().iwd()).isGreaterThan(0.15);
        assertThat(ace.suggestedTier()).isEqualTo(3);
        assertThat(ace.flagged()).isTrue();
        assertThat(a.judged()).filteredOn(Judged::flagged).extracting(j -> j.row().card().name()).containsExactly("Ace");
        // The tiers order the cards: tier 3's average is above tier 2's.
        double[] line = CardPowerStats.tierLine(a, Kind.MONSTER);
        assertThat(line[1]).isGreaterThan(line[0]);
        // The report and CSV write.
        assertThat(CardPower.report(a, Path.of("test.csv"))).contains("Tiers 1 to 3: maybe underrated (1)").contains("| Ace | Monster | 2 | 3 |");
        assertThat(CardPower.csv(a)).contains("99,Ace,Monster,2,3,yes,");
    }

    private static Side side(Set<Integer> deck, Set<Integer> drawn, Set<Integer> played) {
        return new Side(new LinkedHashSet<>(deck), new LinkedHashSet<>(drawn), new LinkedHashSet<>(played));
    }
}
