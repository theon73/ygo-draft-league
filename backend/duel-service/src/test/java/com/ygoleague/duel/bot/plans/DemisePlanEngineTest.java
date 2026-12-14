package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.ygoleague.duel.bot.plans.DemisePlan.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's Demise plan in the real engine (YGO-152, docs/deck-plans/demise.md): a position per rule, the plan's bot on
 * player 0 and an opponent that does nothing going first, so the plan's turn is turn 2 on the board as set up (no draw
 * for the plan's player). Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class DemisePlanEngineTest {

    static final int GEMINI = 69140098, MIRROR_FORCE = 44095762, MOKEY = 27288416;

    /** What happened on the plan's turn: every message, and its side and the opponent's at the end. */
    record Turn(List<Message> messages, int seat, Board.Side me, Board.Side them, int theirLp, boolean won) {
        /** The plan's activations, in order (chain messages name seats). */
        List<Integer> chained() {
            return messages.stream().filter(m -> m instanceof Message.Chaining c && c.player() == seat)
                    .map(m -> ((Message.Chaining) m).card().code()).toList();
        }

        List<Integer> grave() {
            return me.graveyard().stream().map(Board.Card::code).toList();
        }

        List<Integer> hand() {
            return me.hand().stream().map(Board.Card::code).toList();
        }
    }

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs, boolean planGoesFirst) {
        return play(mine, deck, theirs, planGoesFirst, null);
    }

    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs, boolean planGoesFirst, Integer theirLp) {
        return play(mine, deck, theirs, planGoesFirst, theirLp, null, Bots.PASSIVE);
    }

    /** {@link #play} with the plan's LP and the opponent's bot (the generic one plays its turn 1: Garzett, YGO-178). */
    static Turn play(List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs, boolean planGoesFirst, Integer theirLp,
                     Integer myLp, String theirBot) {
        Player me = new Player(DuelSpec.Controller.BOT, null, new Deck(deck, null), myLp, 0, 0, null, mine, ID);
        Player them = new Player(DuelSpec.Controller.BOT, theirBot, new Deck(Collections.nCopies(40, MOKEY), null), theirLp, 0, 0, null, theirs);
        DuelSpec spec = new DuelSpec(7L, null, List.of(me, them), planGoesFirst ? 0 : 1);
        int planTurn = planGoesFirst ? 1 : 2;
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            Bot[] bots = {Bots.create(null, ID, 1, TestEngine.cards()), Bots.create(theirBot, null, 2, TestEngine.cards())};
            List<Message> all = new ArrayList<>(duel.advance());
            int n = 0;
            while (!duel.finished() && duel.turn() <= planTurn && n++ < 500) {
                Prompt p = duel.prompt().orElseThrow();
                int player = duel.playerAt(p.player());
                List<Message> out = duel.answer(bots[player].answer(p, duel.board(p.player())));
                if (duel.turn() == planTurn || out.stream().anyMatch(m -> m instanceof Message.NewTurn)) all.addAll(out);
            }
            Board b = duel.board(duel.seatOf(0));
            boolean won = duel.result().map(w -> w.player() == duel.seatOf(0)).orElse(false);
            return new Turn(all, duel.seatOf(0), b.me(), b.opponent(), b.opponentLp(), won);
        }
    }

    static BoardCard hand(int code) {
        return new BoardCard(code, Zone.HAND, null, null, null);
    }

    static BoardCard grave(int code) {
        return new BoardCard(code, Zone.GRAVEYARD, null, null, null);
    }

    static BoardCard monster(int code, int zone) {
        return new BoardCard(code, Zone.MONSTER, zone, null, null);
    }

    static BoardCard set(int code, int zone) {
        return new BoardCard(code, Zone.SPELL_TRAP, zone, true, null);
    }

    static List<Integer> deck(Integer... first) {
        List<Integer> d = new ArrayList<>(List.of(first));
        while (d.size() < 40) d.add(KNIGHT);
        return d;
    }

    @Test
    void tradeInPitchesMetalArmoredBugAndKeepsTheOnlyDemise() {
        Turn t = play(List.of(hand(TRADE_IN), hand(MAB), hand(DEMISE)), deck(), List.of(), false);
        assertThat(t.grave()).contains(MAB, TRADE_IN).doesNotContain(DEMISE);
    }

    @Test
    void tradeInWaitsWithNothingSpare() {
        Turn t = play(List.of(hand(TRADE_IN), hand(DOZER), hand(DEMISE), hand(EOTW)), deck(), List.of(), false);
        assertThat(t.chained()).doesNotContain(TRADE_IN);
        assertThat(t.hand()).contains(TRADE_IN);
    }

    @Test
    void goldSarcophagusTakesManjuOnABadHandAndHeavyStormOtherwise() {
        Turn bad = play(List.of(hand(GOLD)), deck(MANJU, HEAVY_STORM, TRUNADE), List.of(), false);
        assertThat(bad.me().banished()).extracting(Board.Card::code).containsExactly(MANJU);
        Turn good = play(List.of(hand(GOLD), hand(DEMISE), hand(EOTW)), deck(MANJU, HEAVY_STORM, TRUNADE), List.of(), false);
        assertThat(good.me().banished()).extracting(Board.Card::code).containsExactly(HEAVY_STORM);
    }

    @Test
    void aMissingPieceIsSearchedAndManjuTakesAdvancedRitualArtByDefault() {
        // Missing both pieces, Senju in hand covers Demise: Manju is summoned first and takes the ritual.
        Turn t = play(List.of(hand(MANJU), hand(SENJU)), deck(DEMISE, ARA, EOTW), List.of(), false);
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).containsExactly(MANJU);
        assertThat(t.hand()).contains(ARA).doesNotContain(EOTW);
    }

    @Test
    void advancedRitualArtSendsNeoBugsAndTheWipeClearsTheirField() {
        Turn t = play(List.of(hand(ARA), hand(DEMISE)), deck(NEO, NEO, MAB),
                List.of(monster(GEMINI, 0), monster(GEMINI, 1)), false);
        assertThat(t.grave()).containsOnlyOnce(ARA).contains(NEO, NEO).doesNotContain(MAB);
        assertThat(t.chained()).containsSubsequence(ARA, DEMISE);
        assertThat(t.them().fieldMonsters().count()).isZero();
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).containsExactly(DEMISE);
    }

    @Test
    void advancedRitualArtSendsMetalArmoredBugWhenHoldingSwingWithoutDozer() {
        Turn t = play(List.of(hand(ARA), hand(DEMISE), hand(SWING)), deck(NEO, NEO, MAB), List.of(), false);
        assertThat(t.grave()).contains(MAB).doesNotContain(NEO);
    }

    @Test
    void endOfTheWorldTributesMetalArmoredBugFromHandWhenWiping() {
        Turn t = play(List.of(hand(EOTW), hand(DEMISE), hand(MAB), hand(NEO)), deck(),
                List.of(monster(GEMINI, 0), set(MIRROR_FORCE, 0)), false);
        assertThat(t.grave()).contains(MAB, EOTW).doesNotContain(NEO);
        assertThat(t.chained()).containsSubsequence(EOTW, DEMISE);
        assertThat(t.them().fieldSpells().count()).isZero();
    }

    @Test
    void noRitualSummonOnTurnOneGoingFirst() {
        Turn t = play(List.of(hand(ARA), hand(DEMISE)), deck(NEO, NEO), List.of(), true);
        assertThat(t.chained()).doesNotContain(ARA);
        assertThat(t.hand()).contains(ARA, DEMISE);
    }

    @Test
    void theirBackrowGoesFirstThenTheRitualThenTheWipe() {
        Turn t = play(List.of(hand(HEAVY_STORM), hand(ARA), hand(DEMISE)), deck(NEO, NEO),
                List.of(monster(GEMINI, 0), set(MIRROR_FORCE, 0)), false);
        assertThat(t.chained()).containsSubsequence(HEAVY_STORM, ARA, DEMISE);
        assertThat(t.them().fieldMonsters().count()).isZero();
    }

    @Test
    void aDemiseAlreadyOutAttacksAWeakBoardInsteadOfWiping() {
        Turn t = play(List.of(monster(DEMISE, 0)), deck(), List.of(monster(GEMINI, 0)), false);
        assertThat(t.chained()).doesNotContain(DEMISE);
        assertThat(t.them().fieldMonsters().count()).as("Demise beat Gemini Elf in battle").isZero();
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).containsExactly(DEMISE);
    }

    @Test
    void doomDozerComesOutWithTwoInsectsInTheGraveyard() {
        Turn t = play(List.of(hand(DOZER), grave(NEO), grave(KNIGHT)), deck(), List.of(), false);
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).contains(DOZER);
    }

    @Test
    void handDestructionDumpsNormalInsectsForDozerAndKeepsTheCombo() {
        Turn t = play(List.of(hand(HAND_DESTRUCTION), hand(DOZER), hand(NEO), hand(KNIGHT), hand(DEMISE), hand(EOTW)), deck(),
                List.of(hand(MOKEY), hand(MOKEY), hand(MOKEY)), false);
        assertThat(t.chained()).contains(HAND_DESTRUCTION);
        // Neo Bug and Insect Knight go; Dozer and Demise stay (End of the World may then be played with what it drew).
        assertThat(t.grave()).contains(NEO, KNIGHT).doesNotContain(DOZER, DEMISE);
    }

    @Test
    void commonCharityIsSetOnlyWithANormalMonsterInHand() {
        Turn without = play(List.of(hand(COMMON_CHARITY), hand(DEMISE)), deck(), List.of(), false);
        assertThat(without.hand()).contains(COMMON_CHARITY);
        assertThat(without.me().fieldSpells().count()).isZero();
    }

    @Test
    void karmaCutIsntSetWithFewerThanTwoOtherCards() {
        Turn t = play(List.of(hand(KARMA_CUT), hand(DEMISE)), deck(), List.of(monster(GEMINI, 0)), false);
        assertThat(t.hand()).contains(KARMA_CUT);
    }

    // ---- Great Maju Garzett (Theo, 2026-12-10: lethal only)

    @Test
    void theDreamTurnDemiseWipesDozerComesOutAndGarzettTributesItForEightThousand() {
        Turn t = play(List.of(hand(DEMISE), hand(ARA), hand(DOZER), hand(GARZETT)), deck(NEO, NEO),
                List.of(monster(GEMINI, 0), monster(GEMINI, 1)), false);
        assertThat(t.chained()).containsSubsequence(ARA, DEMISE);
        assertThat(t.me().banished()).extracting(Board.Card::code).as("Dozer's cost: the two Neo Bugs ARA sent").containsExactly(NEO, NEO);
        assertThat(t.won()).isTrue();
        assertThat(t.theirLp()).isLessThanOrEqualTo(0);
    }

    @Test
    void garzettComesOutWhenHeIsBigEvenWithoutLethal() {
        // Theo, 2026-12-12 (YGO-166; before: lethal only). Insect Knight on the field and an empty board: Garzett off
        // Knight is 3800, not lethal, but bigger than anything they have.
        Turn t = play(List.of(hand(GARZETT), monster(KNIGHT, 0)), deck(), List.of(), false);
        assertThat(t.hand()).doesNotContain(GARZETT);
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).containsExactly(GARZETT);
    }

    @Test
    void megamorphGoesOnDemiseNotGarzettWhenGarzettAloneFallsShort() {
        // They're at 10000: Demise and Garzett (off Dozer) deal 8000; Megamorph on Demise (4800) makes it 10400.
        Turn t = play(List.of(hand(DEMISE), hand(ARA), hand(DOZER), hand(GARZETT), hand(MEGAMORPH)), deck(NEO, NEO),
                List.of(monster(GEMINI, 0), monster(GEMINI, 1)), false, 10000);
        assertThat(t.won()).isTrue();
        assertThat(t.chained()).contains(MEGAMORPH);
    }

    @Test
    void withDozerInHandAdvancedRitualArtStocksTheInsectsEvenWhenEndOfTheWorldCouldUseTheField() {
        // Senju and Sonic Bird on the field could feed End of the World, but they aren't Insects: Advanced Ritual Art.
        Turn t = play(List.of(hand(DEMISE), hand(ARA), hand(EOTW), hand(DOZER), monster(SENJU, 0), monster(SONIC, 1)), deck(NEO, NEO),
                List.of(monster(GEMINI, 0), monster(GEMINI, 1)), false);
        assertThat(t.chained()).contains(ARA).doesNotContain(EOTW);
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).contains(DOZER);
    }

    @Test
    void endOfTheWorldIsFineWhenTheFieldsInsectsGoToTheGraveyard() {
        Turn t = play(List.of(hand(DEMISE), hand(ARA), hand(EOTW), hand(DOZER), monster(NEO, 0), monster(KNIGHT, 1)), deck(NEO, NEO),
                List.of(monster(GEMINI, 0), monster(GEMINI, 1)), false);
        assertThat(t.chained()).contains(EOTW).doesNotContain(ARA);
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).contains(DOZER);
    }

    @Test
    void aMonsterThatWouldDefendAnywayIsSet() {
        // Their 1900 makes the line 2200: Insect Knight (1900) is Set, not summoned in Attack Position.
        Turn t = play(List.of(hand(KNIGHT)), deck(), List.of(monster(GEMINI, 0)), false);
        Board.Card knight = t.me().fieldMonsters().filter(c -> c.code() == KNIGHT).findFirst().orElseThrow();
        assertThat(knight.faceUp()).isFalse();
    }

    @Test
    void neoBugIsSummonedFaceUpWhenNothingOfTheirsBeatsIt() {
        // YGO-171 (Theo, 2026-12-13): 1800 is below the 1900 floor, but their field is empty: summoned, not Set.
        Turn t = play(List.of(hand(NEO)), deck(), List.of(), false);
        Board.Card neo = t.me().fieldMonsters().filter(c -> c.code() == NEO).findFirst().orElseThrow();
        assertThat(neo.faceUp()).isTrue();
    }

    @Test
    void megamorphTurnsTheirGarzettToZero() {
        // YGO-178 (Theo, 2026-12-14): the generic bot Tributes Insect Knight for a 3800 Garzett on turn 1. The plan's bot
        // is behind on LP, so Megamorph doubles his original ATK, 0: he's 0.
        Turn t = play(List.of(hand(MEGAMORPH)), deck(), List.of(hand(GARZETT), monster(KNIGHT, 0)), false, 9000, 8000, Bots.GENERIC);
        assertThat(t.chained()).contains(MEGAMORPH);
        Board.Card garzett = t.them().fieldMonsters().filter(c -> c.code() == GARZETT).findFirst().orElseThrow();
        assertThat(garzett.attack()).isZero();
    }

    @Test
    void megamorphHalvesTheirMonsterWhenTheBotHasMoreLp() {
        // YGO-178 (Theo, 2026-12-14): ahead on LP, Megamorph halves their Gemini Elf (1900) to 950 and Neo Bug beats it.
        Turn t = play(List.of(hand(MEGAMORPH), monster(NEO, 0)), deck(), List.of(monster(GEMINI, 0)), false, 7000, 8000, Bots.PASSIVE);
        assertThat(t.chained()).contains(MEGAMORPH);
        assertThat(t.them().fieldMonsters().count()).isZero();
    }

    @Test
    void megamorphIsHeldWhenTheBotHasFewerLpAndItIsntLethal() {
        // Behind on LP it would double their Gemini Elf: Theo's lethal-only rule holds.
        Turn t = play(List.of(hand(MEGAMORPH), monster(NEO, 0)), deck(), List.of(monster(GEMINI, 0)), false, 9000, 8000, Bots.PASSIVE);
        assertThat(t.chained()).doesNotContain(MEGAMORPH);
    }

    @Test
    void swingOfMemoriesRevivesInsectKnightAsGarzettsTribute() {
        // YGO-178 (Theo, 2026-12-14): their Gemini Elf on the field, nothing on the bot's. Swing brings back Insect Knight,
        // Garzett Tributes it (3800, bigger than their 1900); the Knight would die at the End Phase anyway.
        Turn t = play(List.of(hand(SWING), hand(GARZETT), grave(KNIGHT)), deck(), List.of(monster(GEMINI, 0)), false);
        assertThat(t.chained()).contains(SWING);
        assertThat(t.hand()).doesNotContain(GARZETT);
        assertThat(t.me().fieldMonsters().map(Board.Card::code).toList()).containsExactly(GARZETT);
    }

    @Test
    void swingOfMemoriesWaitsWithoutGarzettAgainstTheirMonster() {
        Turn t = play(List.of(hand(SWING), grave(KNIGHT)), deck(), List.of(monster(GEMINI, 0)), false);
        assertThat(t.chained()).doesNotContain(SWING);
    }
}
