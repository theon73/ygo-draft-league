package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.Attacker;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectCard;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.ygoleague.duel.bot.GenericBotTest.CARDS;
import static com.ygoleague.duel.bot.GenericBotTest.ME;
import static com.ygoleague.duel.bot.GenericBotTest.THEM;
import static com.ygoleague.duel.bot.GenericBotTest.monster;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-261: the bot weighs what the opponent's card does when it acts on it. Theo's playtest notes: Zach's Pyramid
 * Turtle, attacked for a small gain, Special Summoned Ryu Kokki from the deck; Owen's Superancient Deepsea King
 * Coelacanth negated and destroyed every card that targeted it.
 */
class OpponentCardConsequencesTest {

    static final int PYRAMID_TURTLE = 77044671, RYU_KOKKI = 57281778, MYSTIC_TOMATO = 83011277, COELACANTH = 88307361, SPIRIT_REAPER = 23205979, REFLECT_BOUNDER = 2851070, ZOMA = 79852326;
    static final int RACE_ZOMBIE = 0x10, RACE_FISH = 0x20000;
    static final int ATTACK = 1, TO_MAIN2 = 2;

    static Card theirs(int code, int seq, int position, int race, int attack, int defense) {
        return new Card(code, THEM, LOCATION_MZONE, seq, position, true, TYPE_MONSTER | 0x20, 4, 0, race, attack, defense);
    }

    static Card grave(int code, int seq, int race, int attack, int defense) {
        return new Card(code, THEM, LOCATION_GRAVE, seq, POS_FACEUP_ATTACK, true, TYPE_MONSTER | 0x20, 6, 0, race, attack, defense);
    }

    static Board board(List<Card> mine, List<Card> theirs, List<Card> theirGrave, int theirDeck) {
        return new Board(ME, ME, MAIN1, 5, new int[]{8000, 8000}, side(mine, List.of(), 30), side(theirs, theirGrave, theirDeck),
                List.of(), List.of());
    }

    static Side side(List<Card> monsters, List<Card> grave, int deck) {
        List<Card> zones = new ArrayList<>(Arrays.asList(new Card[7]));
        for (Card c : monsters) zones.set(c.sequence(), c);
        return new Side(zones, Arrays.asList(new Card[8]), List.of(), 0, grave, List.of(), deck, 0);
    }

    static byte[] battle(GenericBot bot, Card attacker, Board board) {
        return bot.answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(attacker.ref(), false)), true, true), board);
    }

    @Test
    void doesNotAttackPyramidTurtleForLessThanWhatItBrings() {
        Card knight = monster(ME, 0, 1900, 1500, POS_FACEUP_ATTACK);   // Zach's duel: Insect Knight, 700 damage, then Ryu Kokki
        Card turtle = theirs(PYRAMID_TURTLE, 0, POS_FACEUP_ATTACK, RACE_ZOMBIE, 1200, 1400);
        assertThat(battle(new GenericBot(1, CARDS), knight, board(List.of(knight), List.of(turtle), List.of(), 30)))
                .isEqualTo(Answers.command(TO_MAIN2, 0));

        Card plain = monster(THEM, 0, 1200, 1400, POS_FACEUP_ATTACK);   // the same stats without the effect: attacked
        assertThat(battle(new GenericBot(1, CARDS), knight, board(List.of(knight), List.of(plain), List.of(), 30)))
                .isEqualTo(Answers.command(ATTACK, 0));
    }

    @Test
    void attacksAFloaterWhenASecondAttackerBeatsWhatItBrings() {
        // Mystic Tomato in Defense: one attacker destroys it, the other takes the 1500 ATK it brings (BotMisplaysEngineTest).
        Card orc = monster(ME, 0, 2200, 0, POS_FACEUP_ATTACK);
        Card elf = monster(ME, 1, 1900, 900, POS_FACEUP_ATTACK);
        Card tomato = theirs(MYSTIC_TOMATO, 0, POS_FACEUP_DEFENSE, 0, 1400, 1100);
        assertThat(battle(new GenericBot(1, CARDS), orc, board(List.of(orc, elf), List.of(tomato), List.of(), 30)))
                .isEqualTo(Answers.command(ATTACK, 0));
        assertThat(battle(new GenericBot(1, CARDS), orc, board(List.of(orc), List.of(tomato), List.of(), 30)))
                .as("alone, it gains 1100 for 1500").isEqualTo(Answers.command(TO_MAIN2, 0));
    }

    @Test
    void attacksTheMonsterThatDoesntBurnBack() {
        // FLYINGMANTA's duel: Giga Gagagigo attacked Reflect Bounder (2650 back) when Amethyst Cat dealt 1450 for free.
        Card giga = monster(ME, 0, 2650, 1500, POS_FACEUP_ATTACK);
        Card bounder = theirs(REFLECT_BOUNDER, 0, POS_FACEUP_ATTACK, 0, 1700, 1000);
        Card cat = monster(THEM, 1, 1200, 400, POS_FACEUP_ATTACK);
        GenericBot bot = new GenericBot(1, CARDS);
        Board board = board(List.of(giga), List.of(bounder, cat), List.of(), 30);
        assertThat(battle(bot, giga, board)).isEqualTo(Answers.command(ATTACK, 0));
        assertThat(bot.answer(new SelectCard(ME, true, 1, 1, List.of(bounder.ref(), cat.ref())), board)).isEqualTo(Answers.cards(List.of(1)));

        Card alone = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(battle(new GenericBot(1, CARDS), alone, board(List.of(alone), List.of(bounder), List.of(), 30)))
                .as("Mobius into Reflect Bounder alone: 700 dealt, 2400 taken").isEqualTo(Answers.command(TO_MAIN2, 0));
        Card zoma = theirs(ZOMA, 0, POS_FACEUP_DEFENSE, RACE_ZOMBIE, 1800, 500);
        assertThat(battle(new GenericBot(1, CARDS), giga, board(List.of(giga), List.of(zoma), List.of(), 30)))
                .as("Zoma the Spirit burns the ATK that destroys it").isEqualTo(Answers.command(TO_MAIN2, 0));
    }

    @Test
    void doesNotTurnToABattleProofMonsterInstead() {
        // Zach's duel: with Pyramid Turtle ruled out, the next target was a Defense Position Spirit Reaper.
        Card big = monster(ME, 0, 2450, 1500, POS_FACEUP_ATTACK);
        Card turtle = theirs(PYRAMID_TURTLE, 0, POS_FACEUP_DEFENSE, RACE_ZOMBIE, 1200, 1400);
        Card reaper = theirs(SPIRIT_REAPER, 1, POS_FACEUP_DEFENSE, RACE_ZOMBIE, 300, 200);
        assertThat(battle(new GenericBot(1, CARDS), big, board(List.of(big), List.of(turtle, reaper), List.of(), 30)))
                .isEqualTo(Answers.command(TO_MAIN2, 0));
    }

    @Test
    void attacksPyramidTurtleWhenTheirDeckIsEmpty() {
        Card knight = monster(ME, 0, 1900, 1500, POS_FACEUP_ATTACK);
        Card turtle = theirs(PYRAMID_TURTLE, 0, POS_FACEUP_ATTACK, RACE_ZOMBIE, 1200, 1400);
        assertThat(battle(new GenericBot(1, CARDS), knight, board(List.of(knight), List.of(turtle), List.of(), 0)))
                .isEqualTo(Answers.command(ATTACK, 0));
    }

    @Test
    void stillAttacksAFloaterWhenTheGainIsBigger() {
        // Mystic Tomato brings at most 1500 ATK; a 2400 attacker gains its 1400 and 1000 damage.
        Card big = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card tomato = theirs(MYSTIC_TOMATO, 0, POS_FACEUP_ATTACK, 0, 1400, 1100);
        assertThat(battle(new GenericBot(1, CARDS), big, board(List.of(big), List.of(tomato), List.of(), 30)))
                .isEqualTo(Answers.command(ATTACK, 0));
    }

    @Test
    void guessesTheReplacementFromTheTextAndWhatItHasSeen() {
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        Card turtle = theirs(PYRAMID_TURTLE, 0, POS_FACEUP_ATTACK, RACE_ZOMBIE, 1200, 1400);
        assertThat(rules.battleReplacement(turtle, board(List.of(), List.of(turtle), List.of(), 30)))
                .as("nothing seen: a strong Zombie that fits").isEqualTo(CardRules.UNSEEN_REPLACEMENT);
        Card kokki = grave(RYU_KOKKI, 0, RACE_ZOMBIE, 2400, 2000);
        assertThat(rules.battleReplacement(turtle, board(List.of(), List.of(turtle), List.of(kokki), 30)))
                .as("a Ryu Kokki seen").isEqualTo(2400);
        Card tomato = theirs(MYSTIC_TOMATO, 0, POS_FACEUP_ATTACK, 0, 1400, 1100);
        assertThat(rules.battleReplacement(tomato, board(List.of(), List.of(tomato), List.of(), 30)))
                .as("the text's ATK limit").isEqualTo(1500);
        Card plain = monster(THEM, 1, 1200, 1400, POS_FACEUP_ATTACK);
        assertThat(rules.battleReplacement(plain, board(List.of(), List.of(plain), List.of(), 30))).isZero();
        Card hidden = new Card(0, THEM, LOCATION_MZONE, 2, POS_FACEDOWN_DEFENSE, false, TYPE_MONSTER, 0, 0, 0, 0, 0);
        assertThat(rules.battleReplacement(hidden, board(List.of(), List.of(hidden), List.of(), 30)))
                .as("a Set monster it hasn't seen: no guess").isZero();
    }

    // ---- their decklist (Theo, 2026-12-26): what a floater brings, and Ordeal of a Traveler's call

    static final int ZOMBIE_MASTER = 17259470, SPIRIT_ZOMBIE = 1002, TRAP_CARD = 1003, SPELL_CARD = 1004, BEAST = 1005;

    /** A card catalog with the decklist tests' cards. */
    static final Cards DECK_CARDS = new Cards() {
        final java.util.Map<Integer, com.ygoleague.duel.engine.DuelEngine.CardData> data = java.util.Map.of(
                RYU_KOKKI, new com.ygoleague.duel.engine.DuelEngine.CardData(RYU_KOKKI, "Ryu Kokki", TYPE_MONSTER | 0x1, 6, 0x20, RACE_ZOMBIE, 2400, 2000),
                ZOMBIE_MASTER, new com.ygoleague.duel.engine.DuelEngine.CardData(ZOMBIE_MASTER, "Zombie Master", TYPE_MONSTER | 0x20, 4, 0x20, RACE_ZOMBIE, 1800, 0),
                SPIRIT_ZOMBIE, new com.ygoleague.duel.engine.DuelEngine.CardData(SPIRIT_ZOMBIE, "a big Zombie with too much DEF", TYPE_MONSTER | 0x1, 7, 0x20, RACE_ZOMBIE, 2600, 2400),
                BEAST, new com.ygoleague.duel.engine.DuelEngine.CardData(BEAST, "a Beast", TYPE_MONSTER | 0x1, 4, 0x10, 0x4000, 2000, 1000),
                PYRAMID_TURTLE, new com.ygoleague.duel.engine.DuelEngine.CardData(PYRAMID_TURTLE, "Pyramid Turtle", TYPE_MONSTER | 0x20, 4, 0x10, RACE_ZOMBIE, 1200, 1400),
                TRAP_CARD, new com.ygoleague.duel.engine.DuelEngine.CardData(TRAP_CARD, "a Trap", TYPE_TRAP, 0, 0, 0, 0, 0),
                SPELL_CARD, new com.ygoleague.duel.engine.DuelEngine.CardData(SPELL_CARD, "a Spell", TYPE_SPELL, 0, 0, 0, 0, 0));

        public java.util.Optional<com.ygoleague.duel.engine.DuelEngine.CardData> card(int code) {
            return java.util.Optional.ofNullable(data.get(code));
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of();
        }
    };

    @Test
    void guessesTheReplacementFromTheirDecklist() {
        Memory memory = new Memory();
        memory.knowOpponentDeck(List.of(RYU_KOKKI, ZOMBIE_MASTER, SPIRIT_ZOMBIE, BEAST, PYRAMID_TURTLE, TRAP_CARD));
        CardRules rules = new CardRules(new Values(CardTags.shipped(), memory), DECK_CARDS);
        Card turtle = theirs(PYRAMID_TURTLE, 0, POS_FACEUP_ATTACK, RACE_ZOMBIE, 1200, 1400);
        assertThat(rules.battleReplacement(turtle, board(List.of(), List.of(turtle), List.of(), 30)))
                .as("duel 27: Ryu Kokki is in their deck, the strongest Zombie with 2000 DEF or less").isEqualTo(2400);
        Card kokki = grave(RYU_KOKKI, 0, RACE_ZOMBIE, 2400, 2000);
        assertThat(rules.battleReplacement(turtle, board(List.of(), List.of(turtle), List.of(kokki), 30)))
                .as("their one Ryu Kokki is in the Graveyard: Zombie Master next").isEqualTo(1800);

        Memory none = new Memory();
        none.knowOpponentDeck(List.of(SPIRIT_ZOMBIE, BEAST, PYRAMID_TURTLE, TRAP_CARD));
        CardRules noFit = new CardRules(new Values(CardTags.shipped(), none), DECK_CARDS);
        assertThat(noFit.battleReplacement(turtle, board(List.of(), List.of(turtle), List.of(), 30)))
                .as("nothing in their deck fits: it brings nothing").isZero();
    }

    @Test
    void attacksPyramidTurtleWhenTheirDeckHoldsNothingStrong() {
        // Duel 27 the other way: Mother Grizzly (1400) on a Turtle whose deck holds only Zombie Master.
        Card grizzly = monster(ME, 0, 2100, 1000, POS_FACEUP_ATTACK);
        Card turtle = theirs(PYRAMID_TURTLE, 0, POS_FACEUP_ATTACK, RACE_ZOMBIE, 1200, 1400);
        Board board = board(List.of(grizzly), List.of(turtle), List.of(), 30);
        GenericBot kokki = new GenericBot(1, DECK_CARDS);
        kokki.knowOpponentDeck(List.of(RYU_KOKKI, PYRAMID_TURTLE));
        assertThat(battle(kokki, grizzly, board)).as("900 damage and the Turtle for a 2400 Ryu Kokki").isEqualTo(Answers.command(TO_MAIN2, 0));
        GenericBot none = new GenericBot(1, DECK_CARDS);
        none.knowOpponentDeck(List.of(BEAST, SPIRIT_ZOMBIE, PYRAMID_TURTLE));
        assertThat(battle(none, grizzly, board)).as("no Zombie in their deck it could bring").isEqualTo(Answers.command(ATTACK, 0));
    }

    static Board withHand(int handCount) {
        Side me = side(List.of(), List.of(), 30);
        List<Card> zones = new ArrayList<>(Arrays.asList(new Card[7]));
        Side them = new Side(zones, Arrays.asList(new Card[8]), List.of(), handCount, List.of(), List.of(), 30, 0);
        return new Board(ME, ME, BATTLE, 5, new int[]{8000, 8000}, me, them, List.of(), List.of());
    }

    @Test
    void callsOrdealOfATravelersTypeFromTheirDecklist() {
        // Theo's duel 24: the bot called Monster four times into a Trap.
        GenericBot traps = new GenericBot(1, DECK_CARDS);
        traps.knowOpponentDeck(List.of(TRAP_CARD, TRAP_CARD, TRAP_CARD, SPELL_CARD, BEAST));
        assertThat(traps.cardTypeGuess(withHand(1))).as("most of their deck is Traps").isEqualTo(2);
        GenericBot monsters = new GenericBot(1, DECK_CARDS);
        monsters.knowOpponentDeck(List.of(BEAST, BEAST, ZOMBIE_MASTER, SPELL_CARD, TRAP_CARD));
        assertThat(monsters.cardTypeGuess(withHand(1))).isEqualTo(0);
        assertThat(new GenericBot(1, DECK_CARDS).cardTypeGuess(withHand(1))).as("knowing nothing: Monster").isEqualTo(0);
    }

    @Test
    void targetsAnotherMonsterThanACoelacanthThatCanPayToNegate() {
        Card king = theirs(COELACANTH, 0, POS_FACEUP_ATTACK, RACE_FISH, 2800, 2200);
        Card fish = theirs(1999, 1, POS_FACEUP_ATTACK, RACE_FISH, 1000, 1000);
        Board board = board(List.of(), List.of(king, fish), List.of(), 30);
        byte[] pick = new GenericBot(1, CARDS).answer(new SelectCard(ME, false, 1, 1, List.of(king.ref(), fish.ref())), board);
        assertThat(pick).as("the other monster").isEqualTo(Answers.cards(List.of(1)));

        Board alone = board(List.of(), List.of(king), List.of(), 30);
        Values values = new Values(CardTags.shipped());
        assertThat(values.refusesTargeting(king, alone.opponent())).as("nothing to Tribute: it can't negate").isFalse();
        assertThat(values.refusesTargeting(king, board.opponent())).isTrue();
    }
}
