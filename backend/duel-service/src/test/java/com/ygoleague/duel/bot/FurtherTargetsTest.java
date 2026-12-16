package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.SelectCard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.bot.LaterCardRulesTest.grave;
import static com.ygoleague.duel.bot.LaterCardRulesTest.with;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Effects with targets in two places (YGO-199): the tag's `also` groups, and the bot weighing what each costs and
 * takes. Mystic Box destroys one of theirs and gives one of yours away; Two-Pronged Attack, Different Dimension Gate
 * and Offering to the Snake Deity cost your own cards; Book of Life also banishes one of theirs from the Graveyard.
 * Boards and helpers from {@link CardRulesTest}; real card tags.
 */
class FurtherTargetsTest {

    static final int MYSTIC_BOX = 25774450, TWO_PRONGED = 83887306, DD_GATE = 56460688, SNAKE_DEITY = 93217231,
            BOOK_OF_LIFE = 2204140, ZOMBIE = 2_000_101;
    static final long RACE_ZOMBIE = 0x10, RACE_REPTILE = 0x80000;

    static {
        for (int code : List.of(MYSTIC_BOX, DD_GATE, BOOK_OF_LIFE))
            DATA.put(code, new CardData(code, "spell " + code, TYPE_SPELL, 0, 0, 0, 0, 0));
        for (int code : List.of(TWO_PRONGED, SNAKE_DEITY))
            DATA.put(code, new CardData(code, "trap " + code, TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(ZOMBIE, new CardData(ZOMBIE, "vanilla zombie", TYPE_MONSTER, 4, 0, RACE_ZOMBIE, 1900, 1000));
    }

    final GenericBot bot = new GenericBot(1, CARDS);

    @Test
    void theTagsHoldBothTargets() {
        CardTags tags = CardTags.shipped();
        CardTags.Effect box = tags.effects(MYSTIC_BOX).getFirst();
        assertThat(box.side()).isEqualTo("opp");
        assertThat(box.actions()).containsExactly("destroy");
        assertThat(box.also()).singleElement().satisfies(t -> {
            assertThat(t.side()).isEqualTo("own");
            assertThat(t.actions()).containsExactly("control");
        });
        CardTags.Effect pronged = tags.effects(TWO_PRONGED).getFirst();
        assertThat(pronged.side()).isEqualTo("opp");
        assertThat(pronged.also()).singleElement().satisfies(t -> assertThat(t.count()).isEqualTo(2));
        assertThat(tags.effects(BOOK_OF_LIFE).getFirst().also()).singleElement()
                .satisfies(t -> assertThat(t.actions()).containsExactly("banish"));
    }

    // ---- Mystic Box: worth their monster, minus yours twice (you lose it, they gain it)

    @Test
    void mysticBoxTradesAWeakMonsterForTheirBoss() {
        // 3500 removed, against the box, the 800 and the 800 they get: each counted as a card (1000)
        Card mine = monster(ME, 0, 800, 600, POS_FACEUP_DEFENSE);
        Card theirs = monster(THEM, 0, 3500, 3000, POS_FACEUP_ATTACK);
        Card box = inHand(MYSTIC_BOX, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(box), List.of());
        assertThat(bot.answer(idle(List.of(box)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void mysticBoxIsntPlainRemovalWhenTheGiftIsTheBetterMonster() {
        // Before YGO-199 this read as Fissure: 1800 gone for one card. It gives them a 2400 for it.
        Card mine = monster(ME, 0, 2400, 2000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card box = inHand(MYSTIC_BOX, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(box), List.of());
        assertThat(bot.answer(idle(List.of(box)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void mysticBoxGivesAwayTheBotsLeastValuableMonster() {
        Card weak = monster(ME, 0, 500, 500, POS_FACEUP_DEFENSE), strong = monster(ME, 1, 2400, 2000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2800, 2000, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN1, List.of(weak, strong), List.of(theirs), List.of(), List.of());
        SelectCard give = new SelectCard(ME, false, 1, 1, List.of(weak.ref(), strong.ref()));
        assertThat(bot.answer(give, board)).isEqualTo(Answers.cards(List.of(0)));
    }

    // ---- the own-side half as a price

    @Test
    void twoProngedAttackSpendsTwoSmallMonstersOnABoss() {
        // three cards for one: only for a monster worth more than three
        Card a = monster(ME, 0, 300, 300, POS_FACEUP_DEFENSE), b = monster(ME, 1, 400, 300, POS_FACEUP_DEFENSE);
        Card theirs = monster(THEM, 0, 3500, 3000, POS_FACEUP_ATTACK);
        Card trap = card(TWO_PRONGED, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board board = board(ME, MAIN1, List.of(a, b, trap), List.of(theirs), List.of(), List.of());
        assertThat(bot.answer(idle(List.of(trap)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void twoProngedAttackKeepsTwoGoodMonstersOverOneOfTheirs() {
        Card a = monster(ME, 0, 2000, 1500, POS_FACEUP_ATTACK), b = monster(ME, 1, 1900, 1500, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2100, 1500, POS_FACEUP_ATTACK);
        Card trap = card(TWO_PRONGED, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board board = board(ME, MAIN1, List.of(a, b, trap), List.of(theirs), List.of(), List.of());
        assertThat(bot.answer(idle(List.of(trap)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void differentDimensionGateTradesDownNotUp() {
        Card gate = inHand(DD_GATE, 0, TYPE_SPELL);
        Card small = monster(ME, 0, 500, 500, POS_FACEUP_DEFENSE), big = monster(THEM, 0, 2800, 2000, POS_FACEUP_ATTACK);
        assertThat(bot.answer(idle(List.of(gate)), board(ME, MAIN1, List.of(small), List.of(big), List.of(gate), List.of())))
                .isEqualTo(Answers.command(ACTIVATE, 0));
        Card myBig = monster(ME, 0, 2800, 2000, POS_FACEUP_ATTACK), theirSmall = monster(THEM, 0, 1000, 800, POS_FACEUP_ATTACK);
        assertThat(bot.answer(idle(List.of(gate)), board(ME, MAIN1, List.of(myBig), List.of(theirSmall), List.of(gate), List.of())))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void offeringToTheSnakeDeityNeedsAFaceUpReptileAndTakesTwo() {
        Card trap = card(SNAKE_DEITY, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card t1 = monster(THEM, 0, 2400, 2000, POS_FACEUP_ATTACK), t2 = monster(THEM, 1, 2200, 1500, POS_FACEUP_ATTACK);
        Card plain = monster(ME, 0, 600, 600, POS_FACEUP_DEFENSE);
        assertThat(bot.answer(idle(List.of(trap)), board(ME, MAIN1, List.of(plain, trap), List.of(t1, t2), List.of(), List.of())))
                .as("no Reptile: nothing to pay with").isNotEqualTo(Answers.command(ACTIVATE, 0));
        Card reptile = new Card(VANILLA, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, true, TYPE_MONSTER, 4, 0, RACE_REPTILE,
                600, 600, List.of(), null, List.of(), 0, List.of(), 0, 0);
        assertThat(bot.answer(idle(List.of(trap)), board(ME, MAIN1, List.of(reptile, trap), List.of(t1, t2), List.of(), List.of())))
                .isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void bookOfLifeStillRevivesAndCountsTheBanish() {
        Card zombie = new Card(ZOMBIE, ME, LOCATION_GRAVE, 0, POS_FACEUP, true, TYPE_MONSTER, 4, 0, RACE_ZOMBIE, 1900, 1000,
                List.of(), null, List.of(), 0, List.of(), 0, 0);
        Card theirDead = grave(VANILLA, THEM, 0, 2000);
        Card book = inHand(BOOK_OF_LIFE, 0, TYPE_SPELL);
        Board board = with(ME, MAIN1, List.of(), List.of(), List.of(book), List.of(), 8000, 8000,
                List.of(zombie), List.of(theirDead), List.of(), 3);
        assertThat(bot.answer(idle(List.of(book)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board none = with(ME, MAIN1, List.of(), List.of(), List.of(book), List.of(), 8000, 8000,
                List.of(zombie), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(book)), none)).as("nothing of theirs to banish: the engine wouldn't offer it")
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- the guard for cards tagged later (Theo, 2026-12-16: keep supporting effects like these as the pools grow)

    /** Families whose rules count an effect's further targets (CardRules.further, steal's swap). */
    static final java.util.Set<CardRules.Family> COUNTED = java.util.EnumSet.of(CardRules.Family.REMOVAL,
            CardRules.Family.REVIVAL, CardRules.Family.STEAL);

    /** Cards with further targets that a rule doesn't weigh, and why that's acceptable. */
    static final java.util.Map<String, String> NOT_COUNTED = java.util.Map.of(
            "Bubble Shuffle", "a Bubbleman combo card, played by the fallback when offered",
            "Tailor of the Fickle", "moves an Equip Spell between monsters; the fallback");

    @Test
    void everyCardWithFurtherTargetsIsWeighedByARuleThatCountsThem() {
        // A newly tagged card with targets in two places fails here until a rule counts both, or a reason is given.
        java.util.List<String> unweighed = new java.util.ArrayList<>();
        for (CardTags.Card c : CardTags.shipped().all()) {
            for (CardTags.Effect e : c.effects()) {
                if (e.also().isEmpty() || NOT_COUNTED.containsKey(c.name())) continue;
                if (!COUNTED.contains(CardRules.family(e, c.kind()))) unweighed.add(c.name() + " (" + CardRules.family(e, c.kind()) + ")");
            }
        }
        assertThat(unweighed).isEmpty();
    }

    @Test
    void interdimensionalWarpIsASwapNotASteal() {
        Card mine = monster(ME, 0, 2500, 2000, POS_FACEUP_ATTACK), theirs = monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK);
        CardTags.Effect warp = CardTags.shipped().effects(57384901).getFirst();
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(), List.of());
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        assertThat(rules.steal(warp, false, true, board).use()).as("their 1500 for the bot's 2500").isFalse();
    }
}

