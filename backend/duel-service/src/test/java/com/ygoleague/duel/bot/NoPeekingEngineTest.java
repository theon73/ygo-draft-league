package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.TestEngine;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.ygoleague.duel.bot.BothSides.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The learned bot's inputs never show a hidden card (YGO-232; design doc "No peeking, enforced"): the same visible
 * position built with different cards in the opponent's hand, face-down zones and deck gives the same numbers. Needs
 * the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class NoPeekingEngineTest {

    static final int MIRROR = 44095762, TRAP_HOLE = 4206964, SHRINK = 55713623, SANGAN = 26202165, TORRENTIAL = 53582587;

    /** The opponent's whole decklist in every variant: the same cards, placed differently. */
    static final List<Integer> THEIR_LIST = theirList();

    private static List<Integer> theirList() {
        List<Integer> l = new ArrayList<>(List.of(MIRROR, TRAP_HOLE, SHRINK, TORRENTIAL, GEMINI));
        while (l.size() < 42) l.add(MOKEY);
        return l;
    }

    @Test
    void hiddenCardsDontChangeTheNumbers() {
        // Set Mirror Force, Trap Hole in hand, Shrink and Torrential in the deck; then every other way round.
        float[] a = described(List.of(set(MIRROR, 0), hand(TRAP_HOLE), monster(GEMINI, 0)), SHRINK, TORRENTIAL);
        float[] b = described(List.of(set(TRAP_HOLE, 0), hand(SHRINK), monster(GEMINI, 0)), TORRENTIAL, MIRROR);
        float[] c = described(List.of(set(TORRENTIAL, 0), hand(MIRROR), monster(GEMINI, 0)), TRAP_HOLE, SHRINK);
        assertThat(b).containsExactly(a);
        assertThat(c).containsExactly(a);
    }

    @Test
    void aShownCardChangesTheNumbers() {
        // The control: the same cards, but a Set card in the Graveyard instead, where the bot can see it.
        float[] hidden = described(List.of(set(MIRROR, 0), hand(TRAP_HOLE), monster(GEMINI, 0)), SHRINK, TORRENTIAL);
        float[] shown = described(List.of(grave(MIRROR), hand(TRAP_HOLE), monster(GEMINI, 0)), SHRINK, TORRENTIAL);
        assertThat(shown).isNotEqualTo(hidden);
        List<String> names = BoardFeatures.names();
        int mirrorKnown = names.indexOf("theirs.grave.count");
        assertThat(shown[mirrorKnown]).isGreaterThan(hidden[mirrorKnown]);
    }

    /**
     * The bot's description of its first Main Phase, the opponent's starting board {@code theirs} and their deck with
     * {@code first} on top (the rest of their list fills it, so every variant holds the same cards).
     */
    private static float[] described(List<BoardCard> theirs, int... first) {
        List<Integer> deck = new ArrayList<>(THEIR_LIST);
        for (BoardCard c : theirs) deck.remove(Integer.valueOf(c.card()));
        for (int f : first) {
            deck.remove(Integer.valueOf(f));
        }
        for (int i = first.length - 1; i >= 0; i--) deck.addFirst(first[i]);
        List<BoardCard> mine = List.of(hand(SANGAN), monster(MOKEY, 0));
        List<Integer> myDeck = BothSides.deck(MOKEY);
        Player p0 = new Player(DuelSpec.Controller.BOT, null, new Deck(myDeck, null), 8000, 0, null, null, mine, null);
        Player p1 = new Player(DuelSpec.Controller.BOT, null, new Deck(deck, null), 8000, 0, null, null, theirs, null);
        DuelSpec spec = new DuelSpec(7L, null, List.of(p0, p1), 0);
        List<Integer> myList = new ArrayList<>(myDeck);
        myList.addAll(List.of(SANGAN, MOKEY));
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            int seat = duel.seatOf(0);
            BoardFeatures features = new BoardFeatures(CardTags.shipped(), TestEngine.cards(), myList, THEIR_LIST, List.of());
            Bot opponent = Bots.create(null, null, 2, TestEngine.cards()), bot = Bots.create(null, null, 1, TestEngine.cards());
            duel.advance();
            for (int n = 0; n < 200 && !duel.finished(); n++) {
                Prompt p = duel.prompt().orElseThrow();
                Board board = duel.board(p.player());
                if (p.player() != seat) {
                    duel.answer(opponent.answer(p, board));
                    continue;
                }
                features.see(board);
                if (p instanceof SelectIdleCmd) return features.describe(board);
                duel.answer(bot.answer(p, board));
            }
        }
        throw new AssertionError("the bot never reached its Main Phase");
    }
}
