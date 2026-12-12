package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.bot.EffectStats.*;
import static com.ygoleague.duel.bot.SummonRulesTest.summoning;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Monsters whose stats come from their effect (YGO-164, docs/bot-card-rules.md "Stats from effects"): what they'd have
 * on the field, and the bot summoning by it rather than by the printed 0 or ?.
 */
class EffectStatsTest {

    static final int ROCK = 4_000_001, DINO = 4_000_002, REPTILE = 4_000_003, FIEND = 4_000_004, DARK = 4_000_005,
            ATK_1500 = 4_000_006;

    static {
        DATA.put(CHAOS_NECROMANCER, new CardData(CHAOS_NECROMANCER, "Chaos Necromancer", TYPE_MONSTER | 0x20, 1, 0x20, 0x10, 0, 0));
        DATA.put(DOOMSDAY_HORROR, new CardData(DOOMSDAY_HORROR, "Doomsday Horror", TYPE_MONSTER | 0x20, 7, 0x20, 0x10, -2, -2));
        DATA.put(HELIOS, new CardData(HELIOS, "Helios - The Primordial Sun", TYPE_MONSTER | 0x20, 4, 0x10, 0x80, -2, -2));
        DATA.put(TYRANNO_INFINITY, new CardData(TYRANNO_INFINITY, "Tyranno Infinity", TYPE_MONSTER | 0x20, 4, 0x20, RACE_DINOSAUR, -2, 0));
        DATA.put(LOST_GUARDIAN, new CardData(LOST_GUARDIAN, "Lost Guardian", TYPE_MONSTER | 0x20, 4, 0x10, RACE_ROCK, 100, -2));
        DATA.put(CALCULATOR, new CardData(CALCULATOR, "The Calculator", TYPE_MONSTER | 0x20, 2, 0x10, 0x1000, -2, 0));
        DATA.put(WICKED_AVATAR, new CardData(WICKED_AVATAR, "The Wicked Avatar", TYPE_MONSTER | 0x20, 10, 0x20, 0x8, -2, -2));
        DATA.put(WICKED_ERASER, new CardData(WICKED_ERASER, "The Wicked Eraser", TYPE_MONSTER | 0x20, 10, 0x20, 0x8, -2, -2));
        DATA.put(GOBLIN_KING, new CardData(GOBLIN_KING, "Goblin King", TYPE_MONSTER | 0x20, 4, 0x20, RACE_FIEND, 0, 0));
        DATA.put(VENNOMINON, new CardData(VENNOMINON, "Vennominon the King of Poisonous Snakes", TYPE_MONSTER | 0x20, 6, 0x20, RACE_REPTILE, 0, 0));
        DATA.put(COPYCAT, new CardData(COPYCAT, "Copycat", TYPE_MONSTER | 0x20, 1, 0x20, 0x2, 0, 0));
        DATA.put(KING_OF_SKULL_SERVANTS, new CardData(KING_OF_SKULL_SERVANTS, "King of the Skull Servants", TYPE_MONSTER | 0x20, 1, 0x20, 0x10, -2, 0));
        DATA.put(32274490, new CardData(32274490, "Skull Servant", TYPE_MONSTER, 1, 0x20, 0x10, 300, 200));
        DATA.put(32274491, new CardData(32274491, "Skull Servant", TYPE_MONSTER, 1, 0x20, 0x10, 300, 200));
        DATA.put(ATK_1500, new CardData(ATK_1500, "vanilla 1500", TYPE_MONSTER, 4, 0x10, 0x1, 1500, 1000));
        DATA.put(ROCK, new CardData(ROCK, "a Rock", TYPE_MONSTER, 4, 0x10, RACE_ROCK, 1300, 2000));
        DATA.put(DINO, new CardData(DINO, "a Dinosaur", TYPE_MONSTER, 4, 0x10, RACE_DINOSAUR, 1700, 1000));
        DATA.put(REPTILE, new CardData(REPTILE, "a Reptile", TYPE_MONSTER, 4, 0x20, RACE_REPTILE, 1200, 1000));
        DATA.put(FIEND, new CardData(FIEND, "a Fiend", TYPE_MONSTER, 4, 0x20, RACE_FIEND, 1600, 1000));
        DATA.put(DARK, new CardData(DARK, "a DARK", TYPE_MONSTER, 4, ATTRIBUTE_DARK, 0x1, 1800, 1000));
    }

    final EffectStats stats = new EffectStats(CARDS);

    @Test
    void countsTheGraveyardAndTheBanishedCards() {
        Board board = board(List.of(), List.of(), List.of(gy(ROCK, ME, 0), gy(DINO, ME, 1), gy(REPTILE, ME, 2), gy(32274491, ME, 3),
                        gy(KING_OF_SKULL_SERVANTS, ME, 4), spell(ME, 5)),
                List.of(gy(DINO, ME, 0), gy(DINO, ME, 1), gy(ROCK, ME, 2), gy(DARK, THEM, 0), gy(FIEND, THEM, 1)));
        // 5 monsters in the bot's Graveyard (the Spell doesn't count) x 300.
        assertThat(stats.of(CHAOS_NECROMANCER, ME, board)).isEqualTo(new Stats(1500, 0));
        // Banished DARK monsters on both sides: the opponent's DARK and Fiend (DARK attribute) x 300.
        assertThat(stats.of(DOOMSDAY_HORROR, ME, board)).isEqualTo(new Stats(600, 600));
        // 5 banished monsters x 100, both sides.
        assertThat(stats.of(HELIOS, ME, board)).isEqualTo(new Stats(500, 500));
        // Only the bot's own banished Dinosaurs (2) x 1000; ? DEF read as 0.
        assertThat(stats.of(TYRANNO_INFINITY, ME, board)).isEqualTo(new Stats(2000, 0));
        assertThat(stats.of(LOST_GUARDIAN, ME, board)).isEqualTo(new Stats(100, 700));
        // Skull Servant (alternate art too) and the King in the Graveyard x 1000.
        assertThat(stats.of(KING_OF_SKULL_SERVANTS, ME, board)).isEqualTo(new Stats(2000, 0));
        assertThat(stats.of(VENNOMINON, ME, board)).isEqualTo(new Stats(500, 0));
        // For the opponent: their Graveyard is empty.
        assertThat(stats.of(CHAOS_NECROMANCER, THEM, board)).isEqualTo(new Stats(0, 0));
    }

    @Test
    void readsTheField() {
        Card fiend = card(FIEND, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1600, 1000, TYPE_MONSTER);
        Card strong = card(DARK, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2600, 1000, TYPE_MONSTER);
        Card setSpell = card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, 0);
        Board board = board(List.of(fiend), List.of(strong, setSpell), List.of(), List.of());
        assertThat(stats.attack(WICKED_AVATAR, ME, board)).isEqualTo(2700);   // the highest ATK + 100
        assertThat(stats.attack(WICKED_ERASER, ME, board)).isEqualTo(2000);   // the opponent's 2 cards x 1000
        assertThat(stats.attack(GOBLIN_KING, ME, board)).isEqualTo(1000);     // 1 other Fiend x 1000
        assertThat(stats.attack(CALCULATOR, ME, board)).isEqualTo(1800);      // Levels 4 + its own 2, x 300
        assertThat(stats.attack(COPYCAT, ME, board)).isEqualTo(1800);         // their monster's original ATK
    }

    @Test
    void printedStatsForEveryOtherCardWithQuestionMarksAsZero() {
        Board board = board(List.of(), List.of(), List.of(), List.of());
        assertThat(stats.of(ATK_1500, ME, board)).isEqualTo(new Stats(1500, 1000));
        assertThat(EffectStats.fromEffect(ATK_1500)).isFalse();
        // A monster on the field keeps the engine's stats.
        Card onField = card(CHAOS_NECROMANCER, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2100, 0, TYPE_MONSTER | 0x20);
        assertThat(stats.of(onField, board)).isEqualTo(new Stats(2100, 0));
    }

    @Test
    void chaosNecromancerIsSummonedOverAVanillaWhenTheGraveyardIsFull() {
        // Printed 0 ATK, the bot used to Set or skip him; with 8 monsters in the Graveyard he's a 2400 attacker.
        List<Card> grave = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) grave.add(gy(ATK_1500, ME, i));
        Card necro = inHand(CHAOS_NECROMANCER, 0, TYPE_MONSTER | 0x20), vanilla = inHand(ATK_1500, 1, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Board full = board(List.of(), List.of(theirs), grave, List.of(), List.of(necro, vanilla));
        assertThat(new GenericBot(1, CARDS).answer(summoning(necro, vanilla), full)).isEqualTo(Answers.command(SUMMON, 0));
        // With an empty Graveyard he's 0: the vanilla goes instead.
        Board empty = board(List.of(), List.of(), List.of(), List.of(), List.of(necro, vanilla));
        assertThat(new GenericBot(1, CARDS).answer(summoning(necro, vanilla), empty)).isEqualTo(Answers.command(SUMMON, 1));
    }

    // ---- boards

    static Card gy(int code, int owner, int seq) {
        CardData d = DATA.get(code);
        return new Card(code, owner, LOCATION_GRAVE, seq, POS_FACEUP_ATTACK, true, d.type(), d.level(), d.attribute(),
                d.race(), d.attack(), d.defense());
    }

    static Card spell(int owner, int seq) {
        return new Card(9_999_999, owner, LOCATION_GRAVE, seq, POS_FACEUP_ATTACK, true, TYPE_SPELL, 0, 0, 0, 0, 0);
    }

    static Board board(List<Card> mine, List<Card> theirs, List<Card> grave, List<Card> banished) {
        return board(mine, theirs, grave, banished, List.of());
    }

    /** Graveyard and banished cards go to their owner's side. */
    static Board board(List<Card> mine, List<Card> theirs, List<Card> grave, List<Card> banished, List<Card> hand) {
        Side me = with(side(mine, hand, 30), grave, banished, ME), them = with(side(theirs, List.of(), 30), grave, banished, THEM);
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, me, them, List.of(), List.of());
    }

    private static Side with(Side s, List<Card> grave, List<Card> banished, int owner) {
        return new Side(s.monsters(), s.spells(), s.hand(), s.handCount(),
                grave.stream().filter(c -> c.controller() == owner).toList(),
                banished.stream().filter(c -> c.controller() == owner).toList(), s.deckCount(), s.extraCount());
    }
}
