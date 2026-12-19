package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.ygoleague.duel.bot.BothSides.*;
import static com.ygoleague.duel.bot.NoPeekingEngineTest.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The second no-peeking test (YGO-234; design doc "No peeking, enforced"): the same visible position with different
 * hidden cards gives every candidate of a learned-search decision the same chance. A difference means a try showed a
 * hidden card, or let one act (the opponent's Set Trap Hole answering the summon), and must stop earlier. Needs the
 * native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class LearnedNoPeekingEngineTest {

    /** Every option tried, no time limit: the test compares them all. */
    static final LearnedSearch.Settings ALL = new LearnedSearch.Settings(99, 0.03, 0.10, 0, "tcg-2008-03");

    @Test
    void hiddenCardsDontChangeAnyCandidatesChance() {
        // Set Mirror Force, Trap Hole in hand, Shrink and Torrential in the deck; then every other way round. The bot can
        // summon Sangan into the Set card: Trap Hole or Torrential Tribute would answer it at the table, not in a try.
        Map<String, Double> a = decided(List.of(set(MIRROR, 0), hand(TRAP_HOLE), monster(GEMINI, 0)), SHRINK, TORRENTIAL);
        Map<String, Double> b = decided(List.of(set(TRAP_HOLE, 0), hand(SHRINK), monster(GEMINI, 0)), TORRENTIAL, MIRROR);
        Map<String, Double> c = decided(List.of(set(TORRENTIAL, 0), hand(MIRROR), monster(GEMINI, 0)), TRAP_HOLE, SHRINK);
        assertThat(a).containsKey("summon Sangan").hasSizeGreaterThanOrEqualTo(3);
        assertThat(a.values()).doesNotContainNull();
        assertThat(b).isEqualTo(a);
        assertThat(c).isEqualTo(a);
    }

    @Test
    void aShownCardChangesTheChances() {
        // The control: Mirror Force in the Graveyard instead, where the bot can see it.
        Map<String, Double> hidden = decided(List.of(set(MIRROR, 0), hand(TRAP_HOLE), monster(GEMINI, 0)), SHRINK, TORRENTIAL);
        Map<String, Double> shown = decided(List.of(grave(MIRROR), hand(TRAP_HOLE), monster(GEMINI, 0)), SHRINK, TORRENTIAL);
        assertThat(shown).isNotEqualTo(hidden);
    }

    /**
     * Every judged candidate's chance at the bot's first learned decision (its first Main Phase), with the opponent's starting
     * board {@code theirs} and their deck with {@code first} on top (the rest of their list fills it, so every variant
     * holds the same cards).
     */
    static Map<String, Double> decided(List<BoardCard> theirs, int... first) {
        List<Integer> deck = new ArrayList<>(THEIR_LIST);
        for (BoardCard c : theirs) deck.remove(Integer.valueOf(c.card()));
        for (int f : first) deck.remove(Integer.valueOf(f));
        for (int i = first.length - 1; i >= 0; i--) deck.addFirst(first[i]);
        List<BoardCard> mine = List.of(hand(SANGAN), monster(MOKEY, 0));
        Player p0 = new Player(DuelSpec.Controller.BOT, null, new Deck(BothSides.deck(MOKEY), null), 8000, 0, null, null, mine, null);
        Player p1 = new Player(DuelSpec.Controller.BOT, null, new Deck(deck, null), 8000, 0, null, null, theirs, null);
        DuelSpec spec = new DuelSpec(7L, null, List.of(p0, p1), 0);
        LearnedSearch.Decision d = firstDecision(spec, ALL);
        Map<String, Double> out = new LinkedHashMap<>();
        // Battle and end are judged only as the rules' own pick (phase 3 doc, technical call 2): left out here.
        for (LearnedSearch.Choice c : d.choices())
            if (c.stop() == null || !c.stop().startsWith("not judged")) out.put(c.option(), c.chance());
        return out;
    }

    /** Plays {@code spec} with the learned bot as player 0 until its first searched decision, and returns it. */
    static LearnedSearch.Decision firstDecision(DuelSpec spec, LearnedSearch.Settings settings) {
        Cards cards = TestEngine.cards();
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            int seat = duel.seatOf(0);
            List<byte[]> history = new ArrayList<>();
            List<LearnedSearch.Decision> decisions = new ArrayList<>();
            SearchBot bot = (SearchBot) Bots.learned(null, null, 1, cards, settings);
            Bot.knowDeck(bot, spec, 0);
            bot.attach(TestEngine.get(), spec, history, 0);
            bot.listen(decisions::add);
            Bot opponent = Bots.create(null, null, 2, cards);
            duel.advance();
            for (int n = 0; n < 300 && !duel.finished(); n++) {
                Prompt p = duel.prompt().orElseThrow();
                Board board = duel.board(p.player());
                byte[] answer = p.player() == seat ? bot.answer(p, board) : opponent.answer(p, board);
                if (!decisions.isEmpty()) return decisions.getFirst();
                history.add(answer);
                duel.answer(answer);
            }
        }
        throw new AssertionError("the learned bot never searched a decision");
    }
}
