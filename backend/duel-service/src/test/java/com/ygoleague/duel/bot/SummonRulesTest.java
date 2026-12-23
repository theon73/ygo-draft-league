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

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Card rules 23-26 (docs/bot-card-rules.md, decided with Theo 2026-12-07; YGO-122): summon effects, floaters, Card
 * Trooper and Cyber Valley, effects instead of attacking; and dodges that read the chain's targets. Boards and helpers
 * from {@link CardRulesTest}, the real card tags.
 */
class SummonRulesTest {

    static final int GILFORD = 36354007, ZABORG = 51945556, SANGAN = 26202165, TROOPER = 85087012, VALLEY = 3657444,
            ENVOY = 72989439, RHYNOS = 18430390, MICHIZURE = 37580756, SOUL_EXCHANGE = 68005187;
    static final int SET_MONSTER = 3;
    /** Vanilla monsters: a 2400 Level 6, a Level 4 with 1400 DEF, a Level 4 with 2000 DEF, a 1500 Level 4. */
    static final int L6_2400 = 3_000_001, DEF_1400 = 3_000_002, DEF_2000 = 3_000_003, ATK_1500 = 3_000_004;

    static {
        DATA.put(GILFORD, new CardData(GILFORD, "Gilford the Lightning", TYPE_MONSTER | 0x20, 8, 0, 0, 2800, 1400));
        DATA.put(ZABORG, new CardData(ZABORG, "Zaborg the Thunder Monarch", TYPE_MONSTER | 0x20, 5, 0, 0, 2400, 1000));
        DATA.put(SANGAN, new CardData(SANGAN, "Sangan", TYPE_MONSTER | 0x20, 3, 0, 0, 1000, 600));
        DATA.put(TROOPER, new CardData(TROOPER, "Card Trooper", TYPE_MONSTER | 0x20, 3, 0, 0, 400, 400));
        DATA.put(VALLEY, new CardData(VALLEY, "Cyber Valley", TYPE_MONSTER | 0x20, 1, 0, 0, 0, 0));
        DATA.put(ENVOY, new CardData(ENVOY, "Black Luster Soldier - Envoy of the Beginning", TYPE_MONSTER | 0x20, 8, 0, 0, 3000, 2500));
        DATA.put(RHYNOS, new CardData(RHYNOS, "Winged Rhynos", TYPE_MONSTER | 0x20, 4, 0, 0, 1800, 500));
        DATA.put(MICHIZURE, new CardData(MICHIZURE, "Michizure", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(SOUL_EXCHANGE, new CardData(SOUL_EXCHANGE, "Soul Exchange", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(L6_2400, new CardData(L6_2400, "vanilla 6", TYPE_MONSTER, 6, 0, 0, 2400, 1000));
        DATA.put(DEF_1400, new CardData(DEF_1400, "vanilla 1400 DEF", TYPE_MONSTER, 4, 0, 0, 1000, 1400));
        DATA.put(DEF_2000, new CardData(DEF_2000, "vanilla 2000 DEF", TYPE_MONSTER, 4, 0, 0, 500, 2000));
        DATA.put(ATK_1500, new CardData(ATK_1500, "vanilla 1500", TYPE_MONSTER, 4, 0, 0, 1500, 1000));
    }

    final GenericBot bot = new GenericBot(1, CARDS);

    // ---- rule 23: summon effects

    @Test
    void gilfordTakesThreeTributesToWipeTheirField() {
        List<Card> mine = List.of(monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK), monster(ME, 1, 1000, 1000, POS_FACEUP_ATTACK),
                monster(ME, 2, 1000, 1000, POS_FACEUP_ATTACK));
        List<Card> theirs = List.of(monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK), monster(THEM, 1, 2000, 1000, POS_FACEUP_ATTACK),
                monster(THEM, 2, 1800, 1000, POS_FACEUP_ATTACK));
        Card gilford = inHand(GILFORD, 0, TYPE_MONSTER);
        Board board = at(MAIN1, mine, theirs, List.of(gilford), List.of(), 30);
        assertThat(bot.answer(summoning(gilford), board)).isEqualTo(Answers.command(SUMMON, 0));
        // The core asks which way: the Level's (2 Tributes) first, then Gilford's own (3, its effect) under its description.
        SelectOption way = new SelectOption(ME, List.of(1L, (long) GILFORD << 20));
        assertThat(bot.answer(way, board)).isEqualTo(Answers.index(1));
    }

    @Test
    void gilfordTakesTwoTributesWhenTheirFieldIsEmpty() {
        List<Card> mine = List.of(monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK), monster(ME, 1, 1000, 1000, POS_FACEUP_ATTACK),
                monster(ME, 2, 1000, 1000, POS_FACEUP_ATTACK));
        Card gilford = inHand(GILFORD, 0, TYPE_MONSTER);
        Board board = at(MAIN1, mine, List.of(), List.of(gilford), List.of(), 30);
        assertThat(bot.answer(summoning(gilford), board)).isEqualTo(Answers.command(SUMMON, 0));
        assertThat(bot.answer(new SelectOption(ME, List.of(1L, (long) GILFORD << 20)), board)).isEqualTo(Answers.index(0));
    }

    @Test
    void zaborgIsSummonedOverAStrongerVanillaToDestroyWhatNeitherBeats() {
        List<Card> mine = List.of(monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK));
        List<Card> theirs = List.of(monster(THEM, 0, 2600, 1000, POS_FACEUP_ATTACK));
        Card vanilla = inHand(L6_2400, 0, TYPE_MONSTER), zaborg = inHand(ZABORG, 1, TYPE_MONSTER);
        Board board = at(MAIN1, mine, theirs, List.of(vanilla, zaborg), List.of(), 30);
        assertThat(bot.answer(summoning(vanilla, zaborg), board)).isEqualTo(Answers.command(SUMMON, 1));
    }

    @Test
    void zaborgIsHeldWhenItsEffectWouldHaveToDestroyItself() {
        // Zaborg's effect is mandatory: with no monster of the opponent's, it destroys the bot's own (here, itself).
        List<Card> mine = List.of(monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK));
        Card zaborg = inHand(ZABORG, 0, TYPE_MONSTER), vanilla = inHand(L6_2400, 1, TYPE_MONSTER);
        Board board = at(MAIN1, mine, List.of(), List.of(zaborg, vanilla), List.of(), 30);
        assertThat(bot.answer(summoning(zaborg, vanilla), board)).isEqualTo(Answers.command(SUMMON, 1));
    }

    @Test
    void zaborgIsHeldWhenHeIsTheOnlySummonAndTheirFieldIsEmpty() {
        // YGO-237 (Lance, 2026-12-23: a bot Tribute Summoned Zaborg into an empty field and he destroyed himself). The
        // summon was scored with his 2400 attacking directly, though his own effect destroys him first.
        Card zaborg = inHand(ZABORG, 0, TYPE_MONSTER);
        Board attacker = at(MAIN1, List.of(monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(zaborg), List.of(), 30);
        assertThat(bot.answer(summoning(zaborg), attacker)).isNotEqualTo(Answers.command(SUMMON, 0));
        Board set = at(MAIN1, List.of(monster(ME, 0, 1000, 1000, POS_FACEDOWN_DEFENSE)), List.of(), List.of(zaborg), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(summoning(zaborg), set)).isNotEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void zaborgIsHeldWhenHisAttackOnlyLooksLethal() {
        // Their LP is within his 2400, but alone on the field he destroys himself and never attacks.
        Card zaborg = inHand(ZABORG, 0, TYPE_MONSTER);
        Board alone = lowLp(List.of(monster(ME, 0, 300, 300, POS_FACEUP_ATTACK)), zaborg);
        assertThat(bot.answer(summoning(zaborg), alone)).isNotEqualTo(Answers.command(SUMMON, 0));
        // With a second monster his effect can take that one instead, and his attack does end the duel.
        Board spare = lowLp(List.of(monster(ME, 0, 300, 300, POS_FACEUP_ATTACK), monster(ME, 1, 1500, 1000, POS_FACEUP_ATTACK)), zaborg);
        assertThat(new GenericBot(1, CARDS).answer(summoning(zaborg), spare)).isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void zaborgIsHeldWhenHeWouldTakeAnotherOfTheBotsMonstersWithoutWinning() {
        // Theo, 2026-12-23: not a trade to weigh. Their field is empty and their LP out of reach, so he waits for a
        // monster of theirs rather than destroy the bot's 1500.
        Card zaborg = inHand(ZABORG, 0, TYPE_MONSTER);
        List<Card> mine = List.of(monster(ME, 0, 300, 300, POS_FACEUP_ATTACK), monster(ME, 1, 1500, 1000, POS_FACEUP_ATTACK));
        Board board = at(MAIN1, mine, List.of(), List.of(zaborg), List.of(), 30);
        assertThat(bot.answer(summoning(zaborg), board)).isNotEqualTo(Answers.command(SUMMON, 0));
    }

    /** Main Phase 1 against an empty field, the opponent at 2000 LP. */
    static Board lowLp(List<Card> mine, Card inHand) {
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, 2000}, side(mine, List.of(inHand), 30),
                side(List.of(), List.of(), 30), List.of(), List.of());
    }

    // ---- Great Maju Garzett (YGO-157)

    static final int GARZETT = CardRules.GARZETT, SNIPE_HUNTER = 84290642, DOOMSDAY_TOKEN = 46173680,
            ATK_2200 = 3_000_005, ATK_1000 = 3_000_006;

    static {
        DATA.put(GARZETT, new CardData(GARZETT, "Great Maju Garzett", TYPE_MONSTER | 0x20, 6, 0x20, 0, 0, 0));
        DATA.put(SNIPE_HUNTER, new CardData(SNIPE_HUNTER, "Snipe Hunter", TYPE_MONSTER | 0x20, 4, 0x20, 0, 1500, 600));
        DATA.put(DOOMSDAY_TOKEN, new CardData(DOOMSDAY_TOKEN, "Doomsday Token", TYPE_MONSTER | 0x4000, 1, 0x20, 0, 0, 0));
        DATA.put(ATK_2200, new CardData(ATK_2200, "vanilla 2200", TYPE_MONSTER, 4, 0x20, 0, 2200, 0));
        DATA.put(ATK_1000, new CardData(ATK_1000, "vanilla 1000", TYPE_MONSTER, 4, 0x20, 0, 1000, 1000));
    }

    @Test
    void garzettTributesTheHighestOriginalAtkNotTheCheapest() {
        // Theo, 2026-12-10: Garzett is double his Tribute's original ATK. The cheapest Tribute (the Token) would make him 0.
        Card token = card(DOOMSDAY_TOKEN, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, 0, 0, TYPE_MONSTER | 0x4000);
        Card weak = card(ATK_1000, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1000, 1000, TYPE_MONSTER);
        Card orc = card(ATK_2200, ME, LOCATION_MZONE, 2, POS_FACEUP_DEFENSE, 2200, 0, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 2600, 1000, POS_FACEUP_ATTACK);
        Card garzett = inHand(GARZETT, 0, TYPE_MONSTER | 0x20);
        Board board = at(MAIN1, List.of(token, weak, orc), List.of(theirs), List.of(garzett), List.of(), 30);
        assertThat(bot.answer(summoning(garzett), board)).isEqualTo(Answers.command(SUMMON, 0));
        SelectTribute prompt = new SelectTribute(ME, false, 1, 1, List.of(new TributeCard(token.ref(), 1),
                new TributeCard(weak.ref(), 1), new TributeCard(orc.ref(), 1)));
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.cards(List.of(2)));   // 4400 off the 2200
    }

    @Test
    void garzettStaysInHandWithoutA1400Tribute() {
        Card token = card(DOOMSDAY_TOKEN, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, 0, 0, TYPE_MONSTER | 0x4000);
        Card weak = card(ATK_1000, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1000, 1000, TYPE_MONSTER);
        Card garzett = inHand(GARZETT, 0, TYPE_MONSTER | 0x20);
        Board board = at(MAIN1, List.of(token, weak), List.of(), List.of(garzett), List.of(), 30);
        assertThat(bot.answer(summoning(garzett), board)).isNotEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void garzettTributesSnipeHunterOnlyWhenNothingElseFitsAndHeBeatsTheirBest() {
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        Card snipe = card(SNIPE_HUNTER, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1500, 600, TYPE_MONSTER | 0x20);
        Card orc = card(ATK_2200, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 2200, 0, TYPE_MONSTER);
        Card their2600 = monster(THEM, 0, 2600, 1000, POS_FACEUP_ATTACK), their3200 = monster(THEM, 0, 3200, 1000, POS_FACEUP_ATTACK);
        assertThat(rules.garzettTributes(at(MAIN1, List.of(snipe, orc), List.of(their2600), List.of(), List.of(), 30)))
                .extracting(Card::code).containsExactly(ATK_2200);
        assertThat(rules.garzettTributes(at(MAIN1, List.of(snipe), List.of(their2600), List.of(), List.of(), 30)))
                .extracting(Card::code).containsExactly(SNIPE_HUNTER);   // 3000 beats their 2600
        assertThat(rules.garzettTributes(at(MAIN1, List.of(snipe), List.of(their3200), List.of(), List.of(), 30))).isEmpty();
    }

    @Test
    void majuGarzettTributesTheTwoHighestOriginalAtks() {
        // Maju Garzett: the two Tributes' original ATK combined. The two cheapest (Token and 1000) would make him 1000.
        int maju = CardRules.MAJU_GARZETT;
        DATA.put(maju, new CardData(maju, "Maju Garzett", TYPE_MONSTER | 0x20, 7, 0x20, 0, 0, 0));
        Card token = card(DOOMSDAY_TOKEN, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, 0, 0, TYPE_MONSTER | 0x4000);
        Card weak = card(ATK_1000, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1000, 1000, TYPE_MONSTER);
        Card orc = card(ATK_2200, ME, LOCATION_MZONE, 2, POS_FACEUP_DEFENSE, 2200, 0, TYPE_MONSTER);
        Card l6 = card(L6_2400, ME, LOCATION_MZONE, 3, POS_FACEUP_DEFENSE, 2400, 1000, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 3000, 1000, POS_FACEUP_ATTACK);
        Card hand = inHand(maju, 0, TYPE_MONSTER | 0x20);
        Board board = at(MAIN1, List.of(token, weak, orc, l6), List.of(theirs), List.of(hand), List.of(), 30);
        assertThat(bot.answer(summoning(hand), board)).isEqualTo(Answers.command(SUMMON, 0));
        SelectTribute prompt = new SelectTribute(ME, false, 2, 2, List.of(new TributeCard(token.ref(), 1),
                new TributeCard(weak.ref(), 1), new TributeCard(orc.ref(), 1), new TributeCard(l6.ref(), 1)));
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.cards(List.of(2, 3)));   // 4600 off the 2200 and 2400
        // Under 2800 combined (Token and 1000, or 1000 and a 1500), he stays in hand.
        Board small = at(MAIN1, List.of(token, weak), List.of(), List.of(hand), List.of(), 30);
        assertThat(bot.answer(summoning(hand), small)).isNotEqualTo(Answers.command(SUMMON, 0));
    }

    // ---- Soul Exchange (YGO-126)

    @Test
    void soulExchangeOnlyForATributeSummonItMakesPossible() {
        Card soul = inHand(SOUL_EXCHANGE, 0, TYPE_SPELL);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        // Theo's case: nothing to Tribute Summon, so it would do nothing.
        Board alone = at(MAIN1, List.of(), List.of(theirs), List.of(soul), List.of(), 30);
        assertThat(bot.answer(idle(List.of(soul)), alone)).isNotEqualTo(Answers.command(ACTIVATE, 0));

        // With a Level 6 in hand and no monster of its own: Soul Exchange, then the Tribute Summon with their monster.
        GenericBot fresh = new GenericBot(1, CARDS);
        Card big = inHand(L6_2400, 1, TYPE_MONSTER);
        Board ready = at(MAIN1, List.of(), List.of(theirs), List.of(soul, big), List.of(), 30);
        assertThat(fresh.answer(idle(List.of(soul)), ready)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(fresh.answer(new SelectCard(ME, false, 1, 1, List.of(theirs.ref())), ready)).isEqualTo(Answers.cards(List.of(0)));
        Board after = at(MAIN1, List.of(), List.of(theirs), List.of(big), List.of(), 30);
        assertThat(fresh.answer(summoning(big), after)).isEqualTo(Answers.command(SUMMON, 0));
        SelectTribute tribute = new SelectTribute(ME, true, 1, 1, List.of(new TributeCard(theirs.ref(), 1)));
        assertThat(fresh.answer(tribute, after)).isEqualTo(Answers.cards(List.of(0)));
    }

    @Test
    void soulExchangeAlsoWithFodderOfTheBotsOwn() {
        // YGO-170 (from the Monarchs plan): the Level 6 could Tribute the bot's 1000 anyway; Soul Exchange takes their
        // 1800 instead, and the 1000 (which can't get past the 1800) stays.
        Card soul = inHand(SOUL_EXCHANGE, 0, TYPE_SPELL);
        Card big = inHand(L6_2400, 1, TYPE_MONSTER);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = at(MAIN1, List.of(mine), List.of(theirs), List.of(soul, big), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(soul)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        // Without a Tribute monster in hand it still does nothing.
        Board noSummon = at(MAIN1, List.of(mine), List.of(theirs), List.of(soul), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(soul)), noSummon)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void soulExchangeOnlyForAMonarchWithSomethingOfTheirsLeftToHit() {
        // YGO-170 (rule 6): their lone monster is the Tribute, so Zaborg would destroy himself. With a second monster
        // of theirs, he has a target.
        Card soul = inHand(SOUL_EXCHANGE, 0, TYPE_SPELL);
        Card zaborg = inHand(ZABORG, 1, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board lone = at(MAIN1, List.of(), List.of(theirs), List.of(soul, zaborg), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(soul)), lone)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Card second = monster(THEM, 1, 1500, 1000, POS_FACEUP_ATTACK);
        Board two = at(MAIN1, List.of(), List.of(theirs, second), List.of(soul, zaborg), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(soul)), two)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 24: floaters

    @Test
    void sanganIsSetOverABare1400DefButNotOverA2000Wall() {
        List<Card> theirs = List.of(monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK));
        Card sangan = inHand(SANGAN, 1, TYPE_MONSTER);
        Card bare = inHand(DEF_1400, 0, TYPE_MONSTER), wall = inHand(DEF_2000, 0, TYPE_MONSTER);
        Board one = at(MAIN1, List.of(), theirs, List.of(bare, sangan), List.of(), 30);
        assertThat(bot.answer(setting(bare, sangan), one)).isEqualTo(Answers.command(SET_MONSTER, 1));
        Board other = at(MAIN1, List.of(), theirs, List.of(wall, sangan), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(setting(wall, sangan), other)).isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    // ---- rule 25: Card Trooper and Cyber Valley

    @Test
    void cardTrooperIsSummonedAsA1900AttackerAndMillsThree() {
        List<Card> theirs = List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK));
        Card vanilla = inHand(ATK_1500, 0, TYPE_MONSTER), trooper = inHand(TROOPER, 1, TYPE_MONSTER);
        Board board = at(MAIN1, List.of(), theirs, List.of(vanilla, trooper), List.of(), 30);
        assertThat(bot.answer(summoning(vanilla, trooper), board)).isEqualTo(Answers.command(SUMMON, 1));

        Card onField = card(TROOPER, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 400, 400, TYPE_MONSTER);
        Board summoned = at(MAIN1, List.of(onField), theirs, List.of(vanilla), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(onField)), summoned)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot.answer(mill(), milling(onField, theirs, 30))).isEqualTo(Answers.index(0));   // 3
    }

    @Test
    void cardTrooperMillsOnlyWhatWinsABattleWhenTheDeckIsLow() {
        Card trooper = card(TROOPER, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 400, 400, TYPE_MONSTER);
        List<Card> weak = List.of(monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK));
        assertThat(bot.answer(mill(), milling(trooper, weak, 6))).isEqualTo(Answers.index(1));   // 2: 1400 beats 1000
        // Nothing to beat: no mill at all with 6 cards left.
        Board open = at(MAIN1, List.of(trooper), List.of(), List.of(), List.of(), 6);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(trooper)), open)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void cyberValleyIsSummonedFaceUpAsAWallOnlyWhenOutclassed() {
        Card valley = inHand(VALLEY, 0, TYPE_MONSTER), vanilla = inHand(DEF_1400, 1, TYPE_MONSTER);
        List<Card> theirs = List.of(monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK));
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(valley.ref(), vanilla.ref()), List.of(), List.of(),
                List.of(valley.ref(), vanilla.ref()), List.of(), List.of(), true, true, false);
        Board outclassed = at(MAIN1, List.of(), theirs, List.of(valley, vanilla), List.of(), 30);
        assertThat(bot.answer(prompt, outclassed)).isEqualTo(Answers.command(SUMMON, 0));
        // With a 2500 of its own that holds the 2400, the bot doesn't need the wall: it Sets the vanilla.
        Board holding = at(MAIN1, List.of(monster(ME, 0, 2500, 1000, POS_FACEUP_ATTACK)), theirs, List.of(valley, vanilla), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(prompt, holding)).isEqualTo(Answers.command(SET_MONSTER, 1));
    }

    @Test
    void cyberValleysOwnEffectsAreNeverUsed() {
        Card valley = card(VALLEY, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 0, 0, TYPE_MONSTER);
        Card other = monster(ME, 1, 1000, 1000, POS_FACEUP_ATTACK);
        Board board = at(MAIN2, List.of(valley, other), List.of(), List.of(inHand(DEF_1400, 0, TYPE_MONSTER)), List.of(), 30);
        assertThat(bot.answer(idle(List.of(valley)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 26: effects instead of attacking

    @Test
    void envoyBanishesInsteadOfAttackingIntoSetCardsButAttacksAnOpenField() {
        Card envoy = card(ENVOY, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 3000, 2500, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 2500, 1000, POS_FACEUP_ATTACK);
        Card set1 = new Card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Card set2 = new Card(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Board risky = at(MAIN1, List.of(envoy), List.of(theirs, set1, set2), List.of(), List.of(), 30);
        assertThat(bot.answer(idle(List.of(envoy)), risky)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board open = at(MAIN1, List.of(envoy), List.of(theirs), List.of(), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(envoy)), open)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- dodges read the chain's targets

    @Test
    void wingedRhynosStaysWhenTheTrapTargetsAnotherMonster() {
        Card rhynos = card(RHYNOS, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 500, TYPE_MONSTER);
        Card other = monster(ME, 1, 1500, 1000, POS_FACEUP_ATTACK);
        Card michizure = card(MICHIZURE, THEM, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_TRAP);
        List<Board.Link> chain = List.of(new Board.Link(MICHIZURE, THEM, 0));
        Message activated = new Chaining(michizure.ref(), THEM, 0, 1);
        SelectChain prompt = new SelectChain(ME, 1, false, 0, 0, List.of(new Activatable(rhynos.ref(), 0, 0)));

        Board elsewhere = withChain(List.of(rhynos, other), michizure, chain, List.of(activated, new BecomeTarget(List.of(other.ref()))));
        assertThat(bot.answer(prompt, elsewhere)).isEqualTo(Answers.none());
        Board atRhynos = withChain(List.of(rhynos, other), michizure, chain, List.of(activated, new BecomeTarget(List.of(rhynos.ref()))));
        assertThat(new GenericBot(1, CARDS).answer(prompt, atRhynos)).isEqualTo(Answers.index(0));
        // Without the target message (an activation the bot didn't see), any monster the Trap could choose may dodge.
        Board unseen = withChain(List.of(rhynos, other), michizure, chain, List.of());
        assertThat(new GenericBot(1, CARDS).answer(prompt, unseen)).isEqualTo(Answers.index(0));
    }

    // ---- YGO-166: from the branch-point test

    static final int SONIC_BIRD = 57617178, ATK_2200_L4 = 3_000_007;

    static {
        DATA.put(SONIC_BIRD, new CardData(SONIC_BIRD, "Sonic Bird", TYPE_MONSTER | 0x20, 4, 0x10, 0, 1400, 1000));
        DATA.put(ATK_2200_L4, new CardData(ATK_2200_L4, "vanilla 2200", TYPE_MONSTER, 4, 0x20, 0, 2200, 0));
    }

    @Test
    void aBeaterIsSummonedWhenTheStrongerMonsterIsStuckInDefenseWithLessDef() {
        // Their Goblin Attack Force at 2300/0 in Defense Position: a 2200 destroys it this turn, so it holds the field.
        Card stuck = monster(THEM, 0, 2300, 0, POS_FACEUP_DEFENSE);
        Card beater = inHand(ATK_2200_L4, 0, TYPE_MONSTER);
        Board board = at(MAIN1, List.of(), List.of(stuck), List.of(beater), List.of(), 30);
        SelectIdleCmd m = new SelectIdleCmd(ME, List.of(beater.ref()), List.of(), List.of(), List.of(beater.ref()), List.of(),
                List.of(), true, true, false);
        assertThat(bot.answer(m, board)).isEqualTo(Answers.command(SUMMON, 0));
        // In Attack Position at 2300 it would win the battle: Set.
        Card attacking = monster(THEM, 0, 2300, 0, POS_FACEUP_ATTACK);
        Board against = at(MAIN1, List.of(), List.of(attacking), List.of(beater), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, against)).isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void aSearcherIsSummonedNotSetEvenWhenOutclassed() {
        // Sonic Bird Set searches nothing; summoned, it fetches a Ritual Spell even in front of a 2400.
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card bird = inHand(SONIC_BIRD, 0, TYPE_MONSTER | 0x20);
        Board board = at(MAIN1, List.of(), List.of(theirs), List.of(bird), List.of(), 30);
        SelectIdleCmd m = new SelectIdleCmd(ME, List.of(bird.ref()), List.of(), List.of(), List.of(bird.ref()), List.of(),
                List.of(), true, true, false);
        assertThat(bot.answer(m, board)).isEqualTo(Answers.command(SUMMON, 0));
    }

    // ---- boards

    static SelectIdleCmd summoning(Card... hand) {
        List<CardRef> refs = Arrays.stream(hand).map(Card::ref).toList();
        return new SelectIdleCmd(ME, refs, List.of(), List.of(), List.of(), List.of(), List.of(), true, true, false);
    }

    static SelectIdleCmd setting(Card... hand) {
        List<CardRef> refs = Arrays.stream(hand).map(Card::ref).toList();
        return new SelectIdleCmd(ME, List.of(), List.of(), List.of(), refs, List.of(), List.of(), true, true, false);
    }

    /** Card Trooper's cost: how many to mill. */
    static AnnounceNumber mill() {
        return new AnnounceNumber(ME, List.of(3L, 2L, 1L));
    }

    /** The bot's Main Phase 1 just after activating {@code trooper}, with {@code deck} cards left. */
    static Board milling(Card trooper, List<Card> theirs, int deck) {
        return at(MAIN1, List.of(trooper), theirs, List.of(), List.of(new Chaining(trooper.ref(), ME, 0, 1)), deck);
    }

    /** The bot's turn 3 in {@code phase}, 8000 LP each. */
    static Board at(int phase, List<Card> mine, List<Card> theirs, List<Card> hand, List<Message> recent, int deck) {
        return new Board(ME, ME, phase, 3, new int[]{8000, 8000}, side(mine, hand, deck), side(theirs, List.of(), 30),
                List.of(), recent);
    }

    /** The opponent's Battle Phase with their Trap on the chain. */
    static Board withChain(List<Card> mine, Card trap, List<Board.Link> chain, List<Message> recent) {
        return new Board(ME, THEM, BATTLE_STEP, 4, new int[]{8000, 8000}, side(mine, List.of(), 30),
                side(List.of(trap), List.of(), 30), chain, recent);
    }

    static Side side(List<Card> cards, List<Card> hand, int deck) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : cards) (c.location() == LOCATION_MZONE ? monsters : spells).set(c.sequence(), c);
        return new Side(monsters, spells, hand, hand.size(), List.of(), List.of(), deck, 0);
    }
}
