package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Level 1's rules of thumb on hand-made boards: no engine needed. */
class GenericBotTest {

    static final int ME = 0, THEM = 1;
    static final int TRAP_HOLE = 4206964, GEMINI_ELF = 69140098, SUMMONED_SKULL = 70781052, DARK_EYES_ILLUSIONIST = 38247752;
    static final Map<Integer, CardData> DATA = Map.of(
            TRAP_HOLE, new CardData(TRAP_HOLE, "Trap Hole", TYPE_TRAP, 0, 0, 0, 0, 0),
            GEMINI_ELF, new CardData(GEMINI_ELF, "Gemini Elf", TYPE_MONSTER, 4, 0, 0, 1900, 900),
            SUMMONED_SKULL, new CardData(SUMMONED_SKULL, "Summoned Skull", TYPE_MONSTER, 6, 0, 0, 2500, 1200),
            DARK_EYES_ILLUSIONIST, new CardData(DARK_EYES_ILLUSIONIST, "Dark-Eyes Illusionist", TYPE_MONSTER | 0x20 | 0x200000, 2, 0, 0, 0, 1400));
    static final Cards CARDS = new Cards() {
        public Optional<CardData> card(int code) {
            return Optional.ofNullable(DATA.get(code));
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of();
        }
    };

    final GenericBot bot = new GenericBot(1, CARDS);

    @Test
    void attacksTheMostValuableMonsterItDestroysAndSurvives() {
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card weak = monster(THEM, 0, 1500, 1200, POS_FACEUP_ATTACK);
        Card strong = monster(THEM, 1, 2000, 1500, POS_FACEUP_ATTACK);
        Card wall = monster(THEM, 2, 1200, 1000, POS_FACEUP_DEFENSE);
        Board board = board(MAIN1, List.of(mine), List.of(weak, strong, wall), List.of());

        byte[] attack = bot.answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(mine.ref(), false)), true, true), board);
        assertThat(attack).isEqualTo(Answers.command(1, 0));

        byte[] target = bot.answer(new SelectCard(ME, true, 1, 1, List.of(wall.ref(), strong.ref(), weak.ref())), board);
        assertThat(target).isEqualTo(Answers.cards(List.of(2)));
    }

    @Test
    void attacksAFaceDownMonsterOnlyWhenStrongEnough() {
        Card hidden = new Card(0, THEM, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, false, TYPE_MONSTER, 0, 0, 0, 0, 0);
        Card small = monster(ME, 0, 1400, 1000, POS_FACEUP_ATTACK);
        Board board = board(MAIN1, List.of(small), List.of(hidden), List.of());
        assertThat(bot.answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(small.ref(), false)), true, true), board))
                .isEqualTo(Answers.command(2, 0));   // to Main Phase 2

        Card big = monster(ME, 1, 1600, 1000, POS_FACEUP_ATTACK);
        board = board(MAIN1, List.of(small, big), List.of(hidden), List.of());
        assertThat(bot.answer(new SelectBattleCmd(ME, List.of(),
                List.of(new Attacker(small.ref(), false), new Attacker(big.ref(), false)), true, true), board))
                .isEqualTo(Answers.command(1, 1));
    }

    @Test
    void attacksDirectlyWhenTheOpponentHasNoMonsters() {
        Card mine = monster(ME, 0, 500, 500, POS_FACEUP_ATTACK);
        Board board = board(MAIN1, List.of(mine), List.of(), List.of());
        assertThat(bot.answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(mine.ref(), true)), true, true), board))
                .isEqualTo(Answers.command(1, 0));
    }

    @Test
    void setsInsteadOfSummoningIntoABiggerMonster() {
        Board board = board(MAIN1, List.of(), List.of(monster(THEM, 0, 2500, 1200, POS_FACEUP_ATTACK)), List.of());
        CardRef elf = new CardRef(GEMINI_ELF, ME, LOCATION_HAND, 0, 0);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(elf), List.of(), List.of(), List.of(elf), List.of(), List.of(),
                true, true, false);
        assertThat(bot.answer(idle, board)).isEqualTo(Answers.command(3, 0));   // Set

        Board empty = board(MAIN1, List.of(), List.of(), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle, empty)).isEqualTo(Answers.command(0, 0));   // Normal Summon
    }

    @Test
    void tributesOnlyForAStrongerMonster() {
        CardRef skull = new CardRef(SUMMONED_SKULL, ME, LOCATION_HAND, 0, 0);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(skull), List.of(), List.of(), List.of(), List.of(), List.of(),
                false, true, false);
        Board cheap = board(MAIN1, List.of(monster(ME, 0, 1000, 800, POS_FACEUP_ATTACK)), List.of(), List.of());
        assertThat(bot.answer(idle, cheap)).isEqualTo(Answers.command(0, 0));
        Board dear = board(MAIN1, List.of(monster(ME, 0, 2600, 800, POS_FACEUP_ATTACK)), List.of(), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle, dear)).isEqualTo(Answers.command(7, 0));   // ends the turn
    }

    @Test
    void paysCostsWithItsLeastValuableCardsAndTargetsTheOpponentsBest() {
        Card cheap = handMonster(0, 300), dear = handMonster(1, 2400);
        Board board = board(MAIN1, List.of(), List.of(monster(THEM, 0, 1000, 0, POS_FACEUP_ATTACK),
                monster(THEM, 1, 3000, 0, POS_FACEUP_ATTACK)), List.of(dear, cheap));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(dear.ref(), cheap.ref())), board))
                .isEqualTo(Answers.cards(List.of(1)));
        List<CardRef> theirs = board.opponent().fieldMonsters().map(Card::ref).toList();
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, theirs), board)).isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void chainsTrapsOnlyInAnswerToTheOpponent() {
        CardRef trap = new CardRef(TRAP_HOLE, ME, LOCATION_SZONE, 0, POS_FACEDOWN);
        SelectChain prompt = new SelectChain(ME, 0, false, 0, 0, List.of(new Activatable(trap, 0, 0)));
        Board quiet = board(MAIN1, List.of(), List.of(), List.of());
        assertThat(bot.answer(prompt, quiet)).isEqualTo(Answers.none());

        Message summon = new Summoning(Message.MSG_SUMMONING, new CardRef(SUMMONED_SKULL, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK));
        Card skull = new Card(SUMMONED_SKULL, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 6, 0, 0, 2500, 1200);
        Board summoned = new Board(ME, THEM, MAIN1, 2, new int[]{8000, 8000}, side(List.of(), List.of()),
                side(List.of(skull), List.of()), List.of(), List.of(summon));   // the summoned monster is on the field
        assertThat(bot.answer(prompt, summoned)).isEqualTo(Answers.index(0));

        Board ownChain = new Board(ME, ME, MAIN1, 2, new int[]{8000, 8000}, side(List.of(), List.of()),
                side(List.of(), List.of()), List.of(new Link(GEMINI_ELF, ME, 0)), List.of());
        assertThat(bot.answer(prompt, ownChain)).isEqualTo(Answers.none());
    }

    @Test
    void setsAWeakMonsterFaceDown() {
        Board board = board(MAIN1, List.of(), List.of(monster(THEM, 0, 2500, 1200, POS_FACEUP_ATTACK)), List.of());
        int all = POS_FACEUP_ATTACK | POS_FACEUP_DEFENSE | POS_FACEDOWN_DEFENSE;
        assertThat(bot.answer(new SelectPosition(ME, GEMINI_ELF, all), board)).isEqualTo(Answers.index(POS_FACEDOWN_DEFENSE));
        assertThat(bot.answer(new SelectPosition(ME, SUMMONED_SKULL, all), board)).isEqualTo(Answers.index(POS_FACEUP_ATTACK));
    }

    /** YGO-224, from player testing after Cyber Jar: Grave Protector (0/2000), Obsidian Dragon (800/2100). */
    @Test
    void picksAttackOnlyForAMonsterWorthAttackingWith() {
        Card hidden = new Card(0, THEM, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, false, 0, 0, 0, 0, 0, 0);
        Board vsFaceDown = board(MAIN1, List.of(), List.of(hidden), List.of());
        assertThat(GenericBot.attackPosition(0, 2000, vsFaceDown)).as("never at 0 ATK").isFalse();
        assertThat(GenericBot.attackPosition(800, 2100, vsFaceDown)).as("a face-down monster is a threat").isFalse();
        assertThat(GenericBot.attackPosition(1900, 1000, vsFaceDown)).isTrue();

        Board theirTurnEmpty = new Board(ME, THEM, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), List.of()),
                side(List.of(), List.of()), List.of(), List.of());
        assertThat(GenericBot.attackPosition(800, 2100, theirTurnEmpty)).as("no attack to make this turn").isFalse();
        assertThat(GenericBot.attackPosition(1800, 1000, theirTurnEmpty)).isTrue();
        Board myTurnEmpty = board(MAIN1, List.of(), List.of(), List.of());
        assertThat(GenericBot.attackPosition(800, 2100, myTurnEmpty)).as("an open field to attack into").isTrue();
        assertThat(GenericBot.attackPosition(0, 2100, myTurnEmpty)).isFalse();
    }

    @Test
    void setsAFlipMonsterFaceDown() {
        Board board = board(MAIN1, List.of(), List.of(), List.of());
        int jar = POS_FACEUP_ATTACK | POS_FACEDOWN_DEFENSE;   // Cyber Jar's choice
        assertThat(bot.answer(new SelectPosition(ME, DARK_EYES_ILLUSIONIST, jar), board)).isEqualTo(Answers.index(POS_FACEDOWN_DEFENSE));
    }

    // ---- boards

    static Card monster(int controller, int seq, int attack, int defense, int position) {
        return new Card(1000 + controller * 10 + seq, controller, LOCATION_MZONE, seq, position, true, TYPE_MONSTER, 4, 0,
                0, attack, defense);
    }

    static Card handMonster(int seq, int attack) {
        return new Card(2000 + seq, ME, LOCATION_HAND, seq, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, attack, 0);
    }

    static Board board(int phase, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return new Board(ME, ME, phase, 3, new int[]{8000, 8000}, side(mine, hand), side(theirs, List.of()), List.of(), List.of());
    }

    static Side side(List<Card> monsters, List<Card> hand) {
        List<Card> zones = new ArrayList<>(Arrays.asList(new Card[7]));
        for (Card c : monsters) zones.set(c.sequence(), c);
        return new Side(zones, Arrays.asList(new Card[8]), hand, hand.size(), List.of(), List.of(), 30, 0);
    }
}
