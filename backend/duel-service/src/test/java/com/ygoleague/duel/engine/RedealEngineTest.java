package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.Ydk;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The hard bot's re-deals (YGO-262, YGO-263): the opponent's hand and face-down cards dealt anew from their own deck,
 * keeping the cards the bot knows (searched, shown). Needs the native core.
 */
@Tag("engine")
class RedealEngineTest {

    static final int TRAP_HOLE = 4206964, TORRENTIAL = 53582587;

    static DuelSpec gauntletDecks() throws Exception {
        Path decks = Path.of("src/spike/decks");
        return new DuelSpec(31L, null, List.of(
                new DuelSpec.Player(DuelSpec.Controller.BOT, null, Ydk.read(decks.resolve("gauntlet-player-19.ydk")), null, null, null, null, null),
                new DuelSpec.Player(DuelSpec.Controller.BOT, null, Ydk.read(decks.resolve("gauntlet-player-20.ydk")), null, null, null, null, null)),
                0);
    }

    static List<Integer> hand(EngineDuel duel, int seat) {
        List<Integer> out = new ArrayList<>(duel.board(seat).me().hand().stream().map(Board.Card::code).toList());
        Collections.sort(out);
        return out;
    }

    static List<Integer> handAndDeck(EngineDuel duel, int seat) {
        List<Integer> out = new ArrayList<>(hand(duel, seat));
        out.addAll(duel.deckOrder(seat));
        Collections.sort(out);
        return out;
    }

    @Test
    void aRedealKeepsTheKnownHandCardsAndTheCardsInAll() throws Exception {
        try (EngineDuel duel = TestEngine.get().start(gauntletDecks())) {
            duel.advance();
            List<Integer> before = hand(duel, 0), all = handAndDeck(duel, 0);
            assertThat(duel.redealHand(0, Map.of(before.getFirst(), 1))).isTrue();
            assertThat(hand(duel, 0)).as("the known card stays").contains(before.getFirst());
            assertThat(handAndDeck(duel, 0)).as("hand and deck hold the same cards").isEqualTo(all);
        }
        try (EngineDuel duel = TestEngine.get().start(gauntletDecks())) {
            duel.advance();
            List<Integer> before = hand(duel, 0);
            Map<Integer, Integer> everything = new HashMap<>();
            for (int c : before) everything.merge(c, 1, Integer::sum);
            assertThat(duel.redealHand(0, everything)).isTrue();
            assertThat(hand(duel, 0)).as("every card known: nothing dealt anew").isEqualTo(before);
        }
        try (EngineDuel duel = TestEngine.get().start(gauntletDecks())) {
            duel.advance();
            List<Integer> before = hand(duel, 0);
            assertThat(duel.redealHand(0)).isTrue();
            assertThat(hand(duel, 0)).as("nothing known: a different hand").isNotEqualTo(before);
        }
    }

    @Test
    void aRedealKeepsTheSetCardTheBotWasShown() {
        // Two Set Trap Holes over a deck of Torrential Tributes: the one in zone 0 was shown, so only zone 1 changes.
        List<Integer> deck = new ArrayList<>(Collections.nCopies(40, TORRENTIAL));
        List<BoardCard> board = List.of(new BoardCard(TRAP_HOLE, Zone.SPELL_TRAP, 0, true, null), new BoardCard(TRAP_HOLE, Zone.SPELL_TRAP, 1, true, null));
        DuelSpec spec = new DuelSpec(5L, null, List.of(
                new DuelSpec.Player(DuelSpec.Controller.BOT, null, new DuelSpec.Deck(deck, null), null, null, null, null, board),
                new DuelSpec.Player(DuelSpec.Controller.BOT, null, new DuelSpec.Deck(deck, null), null, null, null, null, null)),
                1);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            int seat = duel.seatOf(0);
            assertThat(duel.redealSetCards(seat, Set.of(Board.LOCATION_SZONE * 100))).isTrue();
            Map<Integer, Integer> bySequence = new HashMap<>();
            duel.board(seat).me().fieldSpells().forEach(c -> bySequence.put(c.sequence(), c.code()));
            assertThat(bySequence).containsEntry(0, TRAP_HOLE).containsEntry(1, TORRENTIAL);
        }
    }
}
