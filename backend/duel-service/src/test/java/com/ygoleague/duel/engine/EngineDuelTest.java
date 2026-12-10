package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.RandomBot;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Rules;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.Message.Other;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Duels in the real engine, started from specs alone (YGO-108). Needs the native core: ./gradlew :duel-service:engineTest */
@Tag("engine")
class EngineDuelTest {

    static final int MYSTICAL_ELF = 15025844, GEMINI_ELF = 69140098, BLUE_EYES = 89631139, MIRROR_FORCE = 44095762,
            YAMI = 59197169, BLUE_EYES_ULTIMATE = 23995346, GET_YOUR_GAME_ON_CATALOG = 111000561;

    @Test
    void playsADuelFromAJsonSpecToTheEnd() throws Exception {
        DuelSpec spec = gauntletSpec();
        Played played = play(spec);
        assertThat(played.result).isNotNull();
        assertThat(played.retries).isZero();
        assertThat(played.prompts).isGreaterThan(10);
    }

    @Test
    void theSameSpecAndAnswersGiveTheSameDuel() throws Exception {
        DuelSpec spec = gauntletSpec();
        assertThat(play(spec).fingerprint).isEqualTo(play(spec).fingerprint);
        DuelSpec other = new DuelSpec(spec.seed() + 1, spec.rules(), spec.players(), spec.firstPlayer());
        assertThat(play(other).fingerprint).isNotEqualTo(play(spec).fingerprint);
    }

    @Test
    void firstPlayerTakesTheFirstTurn() {
        for (int first : new int[]{0, 1}) {
            DuelSpec spec = new DuelSpec(1L, null, List.of(player(deck(GEMINI_ELF)), player(deck(MYSTICAL_ELF))), first);
            try (EngineDuel duel = TestEngine.get().start(spec)) {
                duel.advance();
                assertThat(duel.seatOf(first)).isZero();
                assertThat(duel.playerAt(0)).isEqualTo(first);
                SelectIdleCmd idle = (SelectIdleCmd) duel.prompt().orElseThrow();
                assertThat(idle.player()).isZero();
                int expected = first == 0 ? GEMINI_ELF : MYSTICAL_ELF;
                assertThat(idle.summonable()).isNotEmpty().allSatisfy(c -> assertThat(c.code()).isEqualTo(expected));
            }
        }
    }

    @Test
    void noFirstPlayerTossesACoinFromTheSeed() {
        Set<Integer> firsts = new HashSet<>();
        for (long seed = 0; seed < 20; seed++) {
            DuelSpec spec = new DuelSpec(seed, null, List.of(player(deck(GEMINI_ELF)), player(deck(MYSTICAL_ELF))), null);
            int first;
            try (EngineDuel duel = TestEngine.get().start(spec)) {
                first = duel.playerAt(0);
            }
            try (EngineDuel again = TestEngine.get().start(spec)) {
                assertThat(again.playerAt(0)).isEqualTo(first);
            }
            firsts.add(first);
        }
        assertThat(firsts).containsExactlyInAnyOrder(0, 1);
    }

    @Test
    void playersCanOverrideTheRules() {
        Player boss = new Player(null, null, deck(MYSTICAL_ELF), 16000, 7, 2, null, null);
        DuelSpec spec = new DuelSpec(3L, new Rules(null, null, 4, null), List.of(player(deck(GEMINI_ELF)), boss), 0);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            assertThat(duel.count(duel.seatOf(0), Ocg.LOCATION_HAND)).isEqualTo(4);   // the rules' starting hand
            assertThat(duel.count(duel.seatOf(1), Ocg.LOCATION_HAND)).isEqualTo(7);   // the boss's own
            // Player 0 ends their turn; the boss draws 2 in their Draw Phase.
            duel.answer(Answers.command(7, 0));
            while (duel.prompt().filter(p -> p instanceof SelectIdleCmd && p.player() == duel.seatOf(1)).isEmpty())
                duel.answer(new RandomBot(1, null).answer(duel.prompt().orElseThrow(), null));
            assertThat(duel.count(duel.seatOf(1), Ocg.LOCATION_HAND)).isEqualTo(9);
        }
    }

    @Test
    void startsWithTheStartingBoard() {
        List<BoardCard> board = List.of(
                new BoardCard(BLUE_EYES, Zone.MONSTER, 2, null, null),
                new BoardCard(MIRROR_FORCE, Zone.SPELL_TRAP, null, true, null),
                new BoardCard(YAMI, Zone.FIELD, null, null, null),
                new BoardCard(BLUE_EYES_ULTIMATE, Zone.MONSTER, null, null, true),
                new BoardCard(MYSTICAL_ELF, Zone.GRAVEYARD, null, null, null));
        Player boss = new Player(null, null, deck(MYSTICAL_ELF), null, null, null, null, board);
        DuelSpec spec = new DuelSpec(4L, null, List.of(player(deck(GEMINI_ELF)), boss), 0);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            int seat = duel.seatOf(1);
            assertThat(duel.count(seat, Ocg.LOCATION_MZONE)).isEqualTo(2);
            assertThat(duel.count(seat, Ocg.LOCATION_SZONE)).isEqualTo(2);   // the Field Zone is a Spell & Trap Zone
            assertThat(duel.count(seat, Ocg.LOCATION_GRAVE)).isEqualTo(1);
            assertThat(duel.count(duel.seatOf(0), Ocg.LOCATION_MZONE)).isZero();
        }
    }

    @Test
    void cardsTheCatalogNumbersDifferentlyArePlayable() {
        Player p = player(new Deck(Collections.nCopies(40, GET_YOUR_GAME_ON_CATALOG), null));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(5L, null, List.of(p, player(deck(MYSTICAL_ELF))), 0))) {
            duel.advance();
            assertThat(duel.scriptErrors()).isEmpty();
        }
    }

    @Test
    void refusesSpecsThatCantBePlayed() {
        DuelEngine engine = TestEngine.get();
        Player unknown = player(new Deck(List.of(MYSTICAL_ELF, 12345), null));
        assertThatThrownBy(() -> engine.start(spec(unknown))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no engine data for passcode 12345");
        Player fusionInMain = player(new Deck(List.of(BLUE_EYES_ULTIMATE), null));
        assertThatThrownBy(() -> engine.start(spec(fusionInMain))).hasMessageContaining("is an Extra Deck monster");
        Player effects = new Player(null, null, deck(MYSTICAL_ELF), null, null, null, List.of("relic.extra-draw"), null);
        assertThatThrownBy(() -> engine.start(spec(effects))).hasMessageContaining("unknown effects");
        Player crowded = new Player(null, null, deck(MYSTICAL_ELF), null, null, null, null, List.of(
                new BoardCard(BLUE_EYES, Zone.MONSTER, 1, null, null), new BoardCard(BLUE_EYES, Zone.MONSTER, 1, null, null)));
        assertThatThrownBy(() -> engine.start(spec(crowded))).hasMessageContaining("Monster Zone 1 has two cards");
        Player trapAsMonster = new Player(null, null, deck(MYSTICAL_ELF), null, null, null, null,
                List.of(new BoardCard(MIRROR_FORCE, Zone.MONSTER, null, null, null)));
        assertThatThrownBy(() -> engine.start(spec(trapAsMonster))).hasMessageContaining("isn't a monster");
    }

    @Test
    void aRefusedAnswerLeavesThePromptWaiting() {
        try (EngineDuel duel = TestEngine.get().start(spec(player(deck(MYSTICAL_ELF))))) {
            duel.advance();
            Prompt before = duel.prompt().orElseThrow();
            List<Message> messages = duel.answer(Answers.command(0, 99));   // summon the 100th summonable card
            assertThat(messages).hasSize(1).first().isInstanceOf(Retry.class);
            assertThat(duel.prompt()).contains(before);
            assertThat(duel.advance()).isEmpty();
        }
    }

    // ---- helpers

    /**
     * YGO-115: a whole duel's events reach each seat's board, and none names a card the seat couldn't see (the
     * opponent's draws, searches, hand or Set cards).
     */
    @Test
    void eventsNeverShowTheOpponentsHiddenCards() throws Exception {
        DuelSpec spec = gauntletSpec();
        RandomBot[] bots = {new RandomBot(spec.seed(), TestEngine.cards()), new RandomBot(spec.seed() + 1, TestEngine.cards())};
        Set<String> kinds = new HashSet<>();
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            while (!duel.finished() && duel.turn() <= 200) {
                for (int seat = 0; seat < 2; seat++) {
                    for (Message e : duel.board(seat).recent()) {
                        kinds.add(e.getClass().getSimpleName());
                        for (Message.CardRef c : refs(e)) {
                            if (c.controller() != seat && !Sight.isPublic(c) && !(e instanceof Message.Move v
                                    && (v.from().controller() == seat || v.to().controller() == seat || Sight.isPublic(v.from()) || Sight.isPublic(v.to()))))
                                assertThat(c.code()).as("%s seen by seat %d", e, seat).isZero();
                        }
                    }
                }
                Prompt p = duel.prompt().orElseThrow();
                duel.answer(bots[p.player()].answer(p, null));
            }
        }
        assertThat(kinds).contains("Move", "Draw", "LifePoints", "ChainLink", "ChainEnd");
    }

    /**
     * YGO-151: the revealed board shows a seat what its opponent knows (their hand, Set cards and Extra Deck, as they see
     * them) and never a deck; the ordinary board, which the bots play from, still hides all of it.
     */
    @Test
    void theRevealedBoardShowsWhatTheOpponentKnowsAndNeverADeck() throws Exception {
        DuelSpec spec = gauntletSpec();
        RandomBot[] bots = {new RandomBot(spec.seed(), TestEngine.cards()), new RandomBot(spec.seed() + 1, TestEngine.cards())};
        boolean sawSetCard = false, sawHand = false;
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            duel.advance();
            while (!duel.finished() && duel.turn() <= 30) {
                for (int seat = 0; seat < 2; seat++) {
                    Board hidden = duel.board(seat), revealed = duel.revealedBoard(seat), theirs = duel.board(1 - seat);
                    assertThat(hidden.opponent().hand()).isEmpty();
                    assertThat(revealed.me()).isEqualTo(hidden.me());
                    assertThat(revealed.opponent()).isEqualTo(theirs.me());   // exactly what the opponent sees of its side
                    assertThat(revealed.opponent().hand()).hasSize(theirs.me().handCount());
                    sawHand |= !revealed.opponent().hand().isEmpty();
                    sawSetCard |= revealed.opponent().fieldSpells().anyMatch(c -> !c.faceUp() && c.known())
                            || revealed.opponent().fieldMonsters().anyMatch(c -> !c.faceUp() && c.known());
                    assertThat(hidden.opponent().fieldSpells()).allSatisfy(c -> assertThat(c.faceUp() || !c.known()).isTrue());
                }
                Prompt p = duel.prompt().orElseThrow();
                duel.answer(bots[p.player()].answer(p, null));
            }
        }
        assertThat(sawHand).isTrue();
        assertThat(sawSetCard).isTrue();
    }

    private static List<Message.CardRef> refs(Message e) {
        return switch (e) {
            case Message.Move v -> List.of(v.from(), v.to());
            case Message.PosChange p -> List.of(p.card());
            case Message.Draw d -> d.cards();
            default -> List.of();
        };
    }

    record Played(Message.Win result, int prompts, int retries, List<String> fingerprint) {}

    /** Plays a duel to the end with a random bot on each seat, seeded from the spec. */
    static Played play(DuelSpec spec) throws Exception {
        RandomBot[] bots = {new RandomBot(spec.seed(), TestEngine.cards()), new RandomBot(spec.seed() + 1, TestEngine.cards())};
        List<String> fingerprint = new ArrayList<>();
        int prompts = 0, retries = 0;
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            List<Message> messages = duel.advance();
            while (true) {
                for (Message m : messages) {
                    fingerprint.add(m instanceof Other o ? o.type() + Arrays.toString(o.body()) : m.toString());
                    if (m instanceof Retry) retries++;
                }
                if (duel.finished() || duel.turn() > 200) break;
                Prompt p = duel.prompt().orElseThrow();
                prompts++;
                messages = duel.answer(bots[p.player()].answer(p, null));
            }
            return new Played(duel.result().orElse(null), prompts, retries, fingerprint);
        }
    }

    static DuelSpec gauntletSpec() throws Exception {
        try (InputStream in = EngineDuelTest.class.getResourceAsStream("/specs/gauntlet-decks.json")) {
            return JsonMapper.builder().build().readValue(in, DuelSpec.class);
        }
    }

    static DuelSpec spec(Player p0) {
        return new DuelSpec(1L, null, List.of(p0, player(deck(MYSTICAL_ELF))), 0);
    }

    static Player player(Deck deck) {
        return new Player(null, null, deck, null, null, null, null, null);
    }

    static Deck deck(int card) {
        return new Deck(Collections.nCopies(40, card), null);
    }
}
