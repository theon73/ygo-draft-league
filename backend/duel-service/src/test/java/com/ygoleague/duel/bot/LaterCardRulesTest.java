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
 * Card rules 9-19 and the bot's memory (docs/bot-card-rules.md, decided with Theo 2026-12-07; YGO-120) on the scenarios
 * agreed for them, with the real card tags. Boards and helpers from {@link CardRulesTest}.
 */
class LaterCardRulesTest {

    static final int REBORN = 83764718, PREMATURE = 70828912, CALL = 97077563, CHANGE_OF_HEART = 4031928,
            CREATURE_SWAP = 31036355, OOKAZI = 19523799, JUST_DESSERTS = 24068492, WAVE_MOTION = 38992735,
            DIAN_KETO = 84257639, SAKURETSU = 56120475, NEGATE_ATTACK = 14315573, CYLINDER = 62279055,
            TRAP_HOLE = 4206964, BOTTOMLESS = 29401950, SOLEMN = 41420027, SEVEN_TOOLS = 3819470, BOOK_OF_MOON = 14087893,
            MAN_EATER = 54652250, MAGICIAN_OF_FAITH = 31560081, ACID = 41356845, DARK_ELF = 21417692,
            MESSENGER = 44656491, SLATE_WARRIOR = 78636495;
    static final int SET_MONSTER = 3, REPOSITION = 2, TO_MAIN2 = 2;
    /** Vanilla monsters with stats, for hands: 2400 Level 6, 2000 Level 7, 2500 Level 6. */
    static final int L6_2400 = 2_000_001, L7_2000 = 2_000_002, L6_2500 = 2_000_003;

    static {
        for (int code : List.of(REBORN, PREMATURE, CHANGE_OF_HEART, CREATURE_SWAP, OOKAZI, WAVE_MOTION, DIAN_KETO, BOOK_OF_MOON))
            DATA.put(code, new CardData(code, "spell " + code, TYPE_SPELL, 0, 0, 0, 0, 0));
        for (int code : List.of(CALL, JUST_DESSERTS, SAKURETSU, NEGATE_ATTACK, CYLINDER, TRAP_HOLE, BOTTOMLESS, SOLEMN,
                SEVEN_TOOLS, ACID, MESSENGER))
            DATA.put(code, new CardData(code, "trap " + code, TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(L6_2400, new CardData(L6_2400, "vanilla 6", TYPE_MONSTER, 6, 0, 0, 2400, 1000));
        DATA.put(L7_2000, new CardData(L7_2000, "vanilla 7", TYPE_MONSTER, 7, 0, 0, 2000, 1000));
        DATA.put(L6_2500, new CardData(L6_2500, "vanilla 6", TYPE_MONSTER, 6, 0, 0, 2500, 1000));
        DATA.put(MAN_EATER, new CardData(MAN_EATER, "Man-Eater Bug", TYPE_MONSTER | 0x20 | 0x200000, 2, 0, 0, 450, 600));
        DATA.put(MAGICIAN_OF_FAITH, new CardData(MAGICIAN_OF_FAITH, "Magician of Faith", TYPE_MONSTER | 0x20 | 0x200000, 1, 0, 0, 300, 400));
        DATA.put(DARK_ELF, new CardData(DARK_ELF, "Dark Elf", TYPE_MONSTER | 0x20, 4, 0, 0, 2000, 800));
    }

    final GenericBot bot = new GenericBot(1, CARDS);

    // ---- rule 9: revival

    @Test
    void monsterRebornTakesTheOpponentsBetterMonster() {
        Card mine = grave(VANILLA, ME, 0, 1500), theirs = grave(VANILLA, THEM, 0, 2500);
        Card reborn = inHand(REBORN, 0, TYPE_SPELL);
        Board board = with(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(reborn),
                List.of(), 8000, 8000, List.of(mine), List.of(theirs), List.of(), 3);
        assertThat(bot.answer(idle(List.of(reborn)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        SelectCard target = new SelectCard(ME, false, 1, 1, List.of(mine.ref(), theirs.ref()));
        assertThat(bot.answer(target, board)).isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void monsterRebornHeldOnALone1200UnlessItGivesATribute() {
        Card weak = grave(VANILLA, ME, 0, 1200);
        Card reborn = inHand(REBORN, 0, TYPE_SPELL);
        List<Card> theirs = List.of(monster(THEM, 0, 1600, 1000, POS_FACEUP_ATTACK));
        Board held = with(ME, MAIN1, List.of(), theirs, List.of(reborn), List.of(), 8000, 8000, List.of(weak), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(reborn)), held)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        // Theo's principle: a Special Summon is valued with the Tribute Summon it enables.
        Board tribute = with(ME, MAIN1, List.of(), theirs, List.of(reborn, inHand(L6_2400, 1, TYPE_MONSTER)), List.of(),
                8000, 8000, List.of(weak), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(reborn)), tribute)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void callOfTheHauntedBlocksAnAttackItBeats() {
        Card call = card(CALL, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = with(THEM, BATTLE_STEP, List.of(call), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), null)), 8000, 8000, List.of(grave(VANILLA, ME, 0, 2400)), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(call), board)).isEqualTo(Answers.index(0));
    }

    // ---- rule 10: stealing

    @Test
    void changeOfHeartOnTheOpponents2400ThenATributeSummonWithIt() {
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card coh = inHand(CHANGE_OF_HEART, 0, TYPE_SPELL), big = inHand(L6_2500, 1, TYPE_MONSTER);
        Board board = with(ME, MAIN1, List.of(), List.of(theirs), List.of(coh, big), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(coh)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        // Then it's the bot's: Tributed for the 2500, never going back.
        Card stolen = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board after = with(ME, MAIN1, List.of(stolen), List.of(), List.of(big), List.of(new Move(
                theirs.ref(), stolen.ref(), 0)), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd summon = new SelectIdleCmd(ME, List.of(big.ref()), List.of(), List.of(), List.of(), List.of(), List.of(),
                true, true, false);
        assertThat(bot.answer(summon, after)).isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void creatureSwapAgainstALoneMonsterButNotAFullField() {
        Card swap = inHand(CREATURE_SWAP, 0, TYPE_SPELL);
        List<Card> mine = List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK));
        Board lone = with(ME, MAIN1, mine, List.of(monster(THEM, 0, 2400, 2000, POS_FACEUP_ATTACK)), List.of(swap), List.of(),
                8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(swap)), lone)).isEqualTo(Answers.command(ACTIVATE, 0));
        // Theo: the opponent picks what they give: the bot assumes their least valuable.
        Board full = with(ME, MAIN1, mine, List.of(monster(THEM, 0, 2400, 2000, POS_FACEUP_ATTACK),
                monster(THEM, 1, 2000, 1000, POS_FACEUP_ATTACK), monster(THEM, 2, 300, 200, POS_FACEUP_ATTACK)), List.of(swap),
                List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(swap)), full)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 11: burn

    @Test
    void ookaziAfterTheAttacksOrAtOnceWhenLethal() {
        Card ookazi = inHand(OOKAZI, 0, TYPE_SPELL);
        Board main1 = with(ME, MAIN1, List.of(), List.of(), List.of(ookazi), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(ookazi)), main1)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board main2 = with(ME, MAIN2, List.of(), List.of(), List.of(ookazi), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ookazi)), main2)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board lethal = with(ME, MAIN1, List.of(), List.of(), List.of(ookazi), List.of(), 8000, 800, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ookazi)), lethal)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void justDessertsHeldAgainstOneMonsterPlayedAgainstTwo() {
        Card desserts = card(JUST_DESSERTS, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board one = with(THEM, Board.END, List.of(desserts), List.of(monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK)), List.of(),
                List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(desserts), one)).isEqualTo(Answers.none());
        Board two = with(THEM, Board.END, List.of(desserts), List.of(monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK),
                monster(THEM, 1, 1200, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(desserts), two)).isEqualTo(Answers.index(0));
    }

    @Test
    void waveMotionCannonFiredAt2000WhenThatsLethal() {
        Card cannon = card(WAVE_MOTION, ME, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_SPELL);
        Board placed = with(ME, MAIN2, List.of(cannon), List.of(), List.of(), List.of(), 8000, 2000, List.of(), List.of(), List.of(), 3);
        bot.answer(idle(List.of()), placed);
        Board twoTurnsLater = with(ME, MAIN1, List.of(cannon), List.of(), List.of(), List.of(), 8000, 2000, List.of(), List.of(), List.of(), 7);
        assertThat(bot.answer(idle(List.of(cannon)), twoTurnsLater)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 12: LP gain

    @Test
    void dianKetoInMainPhase2NotBefore() {
        Card keto = inHand(DIAN_KETO, 0, TYPE_SPELL);
        Board main1 = with(ME, MAIN1, List.of(), List.of(), List.of(keto), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(keto)), main1)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board main2 = with(ME, MAIN2, List.of(), List.of(), List.of(keto), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(keto)), main2)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 13: LP costs

    @Test
    void prematureBurialAtLowLpOnlyWhenTheMonsterWallsTheOpponent() {
        Card burial = inHand(PREMATURE, 0, TYPE_SPELL), blueEyes = grave(VANILLA, ME, 0, 3000);
        Board walls = with(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(burial),
                List.of(), 1000, 8000, List.of(blueEyes), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(burial)), walls)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board open = with(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK),
                monster(THEM, 1, 1900, 1000, POS_FACEUP_ATTACK)), List.of(burial), List.of(), 1000, 8000, List.of(blueEyes),
                List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(burial)), open)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void darkElfNeverAttacksAScapegoatSheep() {
        Card elf = card(DARK_ELF, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2000, 800, TYPE_MONSTER);
        Card sheep = new Card(73915053, THEM, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, true, TYPE_MONSTER | 0x4000, 1, 0, 0, 0, 0);
        Board board = with(ME, BATTLE_STEP, List.of(elf), List.of(sheep), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectBattleCmd prompt = new SelectBattleCmd(ME, List.of(), List.of(new Attacker(elf.ref(), false)), true, true);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(TO_MAIN2, 0));
    }

    @Test
    void messengerOfPeaceLetGoWhenTheBotsMonstersAreTheBiggerOnes() {
        Card messenger = card(MESSENGER, ME, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_SPELL);
        SelectYesNo pay = new SelectYesNo(ME, (long) MESSENGER << 4);
        Board ahead = with(ME, STANDBY, List.of(messenger, monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK)),
                List.of(monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(pay, ahead)).isEqualTo(Answers.yesNo(false));
        Board behind = with(ME, STANDBY, List.of(messenger, monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK)),
                List.of(monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(pay, behind)).isEqualTo(Answers.yesNo(true));
    }

    // ---- rule 14: attack traps

    @Test
    void sakuretsuArmorWaitsOutA1000AttackWhileA2400HasntAttacked() {
        Card armor = card(SAKURETSU, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK), big = monster(THEM, 1, 2400, 1000, POS_FACEUP_ATTACK);
        Board first = with(THEM, BATTLE_STEP, List.of(armor), List.of(small, big), List.of(), List.of(new Attack(small.ref(), null)),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(armor), first)).isEqualTo(Answers.none());
        Board second = with(THEM, BATTLE_STEP, List.of(armor), List.of(small, big), List.of(), List.of(new Attack(big.ref(), null)),
                7000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(armor), second)).isEqualTo(Answers.index(0));
    }

    @Test
    void mirrorForceOnTheFirstAttack() {
        Card mirror = card(MIRROR_FORCE, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card a = monster(THEM, 0, 1700, 1000, POS_FACEUP_ATTACK), b = monster(THEM, 1, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = with(THEM, BATTLE_STEP, List.of(mirror), List.of(a, b), List.of(), List.of(new Attack(a.ref(), null)),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(mirror), board)).isEqualTo(Answers.index(0));
    }

    @Test
    void negateAttackWhenTheRemainingAttacksAreLethal() {
        Card negate = card(NEGATE_ATTACK, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        List<Card> theirs = List.of(monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK), monster(THEM, 1, 1500, 1000, POS_FACEUP_ATTACK),
                monster(THEM, 2, 1500, 1000, POS_FACEUP_ATTACK));
        Board lethal = with(THEM, BATTLE_STEP, List.of(negate), theirs, List.of(), List.of(new Attack(theirs.get(0).ref(), null)),
                3000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(negate), lethal)).isEqualTo(Answers.index(0));
        Card blocker = monster(ME, 0, 2000, 2000, POS_FACEUP_ATTACK);
        Card weak = monster(THEM, 0, 600, 300, POS_FACEUP_ATTACK);
        Board harmless = with(THEM, BATTLE_STEP, List.of(negate, blocker), List.of(weak), List.of(),
                List.of(new Attack(weak.ref(), blocker.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(negate), harmless)).isEqualTo(Answers.none());
    }

    @Test
    void magicCylinderAtOnceWhenItsDamageIsLethal() {
        Card cylinder = card(CYLINDER, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card small = monster(THEM, 0, 1600, 1000, POS_FACEUP_ATTACK), big = monster(THEM, 1, 2400, 1000, POS_FACEUP_ATTACK);
        Board lethal = with(THEM, BATTLE_STEP, List.of(cylinder), List.of(small, big), List.of(), List.of(new Attack(small.ref(), null)),
                8000, 1500, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(cylinder), lethal)).isEqualTo(Answers.index(0));
        Board waits = with(THEM, BATTLE_STEP, List.of(cylinder), List.of(small, big), List.of(), List.of(new Attack(small.ref(), null)),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(cylinder), waits)).isEqualTo(Answers.none());
    }

    // ---- rule 15: summon responses

    @Test
    void trapHoleKeptOnA1100UsedOnA1900() {
        Card hole = card(TRAP_HOLE, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1500, 1200, POS_FACEUP_ATTACK);
        Card weak = monster(THEM, 0, 1100, 1000, POS_FACEUP_ATTACK);
        Board kept = with(THEM, MAIN1, List.of(hole, mine), List.of(weak), List.of(), List.of(new Summoning(62, weak.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(hole), kept)).isEqualTo(Answers.none());
        Card strong = monster(THEM, 0, 1900, 1000, POS_FACEUP_ATTACK);
        Board used = with(THEM, MAIN1, List.of(hole, mine), List.of(strong), List.of(), List.of(new Summoning(62, strong.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(hole), used)).isEqualTo(Answers.index(0));
    }

    @Test
    void bottomlessKeptForWhatTrapHoleCantTouch() {
        Card bottomless = card(BOTTOMLESS, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card hole = card(TRAP_HOLE, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card strong = monster(THEM, 0, 1900, 1000, POS_FACEUP_ATTACK);
        Board board = with(THEM, MAIN1, List.of(bottomless, hole), List.of(strong), List.of(), List.of(new Summoning(62, strong.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chainOf(bottomless, hole), board)).isEqualTo(Answers.index(1));
    }

    // ---- rule 16: expensive negation

    @Test
    void solemnJudgmentOnADemiseButNotOnA1200() {
        Card solemn = card(SOLEMN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        List<Card> mine = List.of(solemn, monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK));
        Card demise = card(DEMISE, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 2000, TYPE_MONSTER);
        Board onDemise = with(THEM, MAIN1, mine, List.of(demise), List.of(), List.of(new Summoning(62, demise.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(solemn), onDemise)).isEqualTo(Answers.index(0));
        Card weak = monster(THEM, 0, 1200, 1000, POS_FACEUP_ATTACK);
        Board onWeak = with(THEM, MAIN1, mine, List.of(weak), List.of(), List.of(new Summoning(62, weak.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(solemn), onWeak)).isEqualTo(Answers.none());
    }

    @Test
    void solemnJudgmentNeverPaidIntoLethalRange() {
        Card solemn = card(SOLEMN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card other = monster(THEM, 1, 2000, 1000, POS_FACEUP_ATTACK);
        Card summoned = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board board = with(THEM, MAIN1, List.of(solemn), List.of(summoned, other), List.of(), List.of(new Summoning(62, summoned.ref())),
                3000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(solemn), board)).isEqualTo(Answers.none());
    }

    @Test
    void sevenToolsBeforeSolemnAgainstATrap() {
        Card solemn = card(SOLEMN, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card tools = card(SEVEN_TOOLS, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        List<Card> mine = List.of(solemn, tools, monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK), monster(ME, 1, 2000, 1000, POS_FACEUP_ATTACK));
        Board board = with(THEM, MAIN1, mine, List.of(), List.of(), List.of(), 8000, 8000, List.of(), List.of(),
                List.of(new Board.Link(TORRENTIAL, THEM, 0)), 4);
        assertThat(bot.answer(chainOf(solemn, tools), board)).isEqualTo(Answers.index(1));
    }

    // ---- rule 17: battle-position tricks

    @Test
    void bookOfMoonOnAJustSummonedDemise() {
        Card moon = card(BOOK_OF_MOON, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL | TYPE_QUICKPLAY);
        Card demise = card(DEMISE, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 2000, TYPE_MONSTER);
        Board board = with(THEM, MAIN1, List.of(moon, monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK), monster(ME, 1, 1700, 1000, POS_FACEUP_ATTACK)),
                List.of(demise), List.of(), List.of(new Summoning(62, demise.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(moon), board)).isEqualTo(Answers.index(0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(board.me().monsters().get(0).ref(), demise.ref())), board))
                .isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void bookOfMoonOnAnAttackerThatWouldDestroyTheBotsMonster() {
        Card moon = card(BOOK_OF_MOON, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL | TYPE_QUICKPLAY);
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK), attacker = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Board board = with(THEM, BATTLE_STEP, List.of(moon, mine), List.of(attacker), List.of(), List.of(new Attack(attacker.ref(), mine.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(moon), board)).isEqualTo(Answers.index(0));
    }

    @Test
    void swordsOfRevealingLightWhenBehindHeldWhenAhead() {
        Card swords = inHand(SWORDS, 0, TYPE_SPELL);
        Board behind = with(ME, MAIN1, List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK)),
                List.of(monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK), monster(THEM, 1, 1900, 1000, POS_FACEUP_ATTACK)),
                List.of(swords), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(swords)), behind)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board ahead = with(ME, MAIN1, List.of(monster(ME, 0, 2500, 1000, POS_FACEUP_ATTACK)),
                List.of(monster(THEM, 0, 1500, 1000, POS_FACEUP_DEFENSE)), List.of(swords), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(swords)), ahead)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 18: flip-effect monsters

    @Test
    void manEaterBugIsSetNotSummonedFaceUp() {
        Card bug = inHand(MAN_EATER, 0, TYPE_MONSTER);
        Board board = with(ME, MAIN1, List.of(), List.of(), List.of(bug), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(bug.ref()), List.of(), List.of(), List.of(bug.ref()), List.of(), List.of(),
                true, true, false);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void aMonsterWhoseFlipOnlyRaisesItsStatsIsStillSummonedToAttack() {
        // Slate Warrior's flip is +500 ATK/DEF: an ordinary 1900 beater, not a flip-effect monster in rule 18's sense.
        DATA.put(SLATE_WARRIOR, new CardData(SLATE_WARRIOR, "Slate Warrior", TYPE_MONSTER | 0x20 | 0x200000, 4, 0, 0, 1900, 400));
        Card slate = inHand(SLATE_WARRIOR, 0, TYPE_MONSTER);
        Board board = with(ME, MAIN1, List.of(), List.of(), List.of(slate), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(slate.ref()), List.of(), List.of(), List.of(slate.ref()), List.of(), List.of(),
                true, true, false);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void manEaterBugFlipSummonedWhenTheOpponentHasAMonsterWorthDestroying() {
        Card bug = card(MAN_EATER, ME, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, 450, 600, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(bug), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(), List.of(), List.of(bug.ref()), List.of(), List.of(), List.of(),
                true, true, false);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(REPOSITION, 0));
        Board empty = with(ME, MAIN1, List.of(bug), List.of(), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(prompt, empty)).isNotEqualTo(Answers.command(REPOSITION, 0));
    }

    @Test
    void magicianOfFaithTakesBackTheSpellThatWouldDoMost() {
        Card ookazi = grave(OOKAZI, ME, 0, 0), raigeki = grave(RAIGEKI, ME, 1, 0);
        Board board = with(ME, MAIN1, List.of(card(MAGICIAN_OF_FAITH, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, 300, 400, TYPE_MONSTER)),
                List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK), monster(THEM, 1, 1700, 1000, POS_FACEUP_ATTACK)),
                List.of(), List.of(), 8000, 8000, List.of(ookazi, raigeki), List.of(), List.of(), 3);
        SelectCard prompt = new SelectCard(ME, false, 1, 1, List.of(ookazi.ref(), raigeki.ref()));
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.cards(List.of(1)));
    }

    // ---- rule 19: what to Tribute

    @Test
    void two1700sTributedForA2000ThatBeatsThe1800() {
        // Theo's case: 2000 is less than 3400, but the 1700s can't get over the 1800 and the 2000 can.
        Card big = inHand(L7_2000, 0, TYPE_MONSTER);
        Board board = with(ME, MAIN1, List.of(monster(ME, 0, 1700, 1000, POS_FACEUP_ATTACK), monster(ME, 1, 1700, 1000, POS_FACEUP_ATTACK)),
                List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK)), List.of(big), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(big.ref()), List.of(), List.of(), List.of(), List.of(), List.of(),
                true, true, false);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void tokensAreTributedFirst() {
        Card token = new Card(73915052, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, true, TYPE_MONSTER | 0x4000, 1, 0, 0, 0, 0);
        Card weak = monster(ME, 1, 1200, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(weak, token), List.of(), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectTribute prompt = new SelectTribute(ME, false, 1, 1, List.of(new TributeCard(weak.ref(), 1), new TributeCard(token.ref(), 1)));
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.cards(List.of(1)));
    }

    // ---- rule 5, refined (YGO-121)

    @Test
    void aProtectingEquipGoesOnBeforeADirectAttack() {
        // Theo's case: Malevolent Nuzzler played in Main Phase 2 missed 700 damage on his open LP.
        int nuzzler = 99597615;
        DATA.put(nuzzler, new CardData(nuzzler, "Malevolent Nuzzler", TYPE_SPELL, 0, 0, 0, 0, 0));
        Card equip = inHand(nuzzler, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(mine), List.of(), List.of(equip), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(equip)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        // A boost that protects nothing (the monster is safe already) still waits, unless it makes the attacks lethal.
        Card big = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board safe = with(ME, MAIN1, List.of(big), List.of(), List.of(equip), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(equip)), safe)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board lethal = with(ME, MAIN1, List.of(big), List.of(), List.of(equip), List.of(), 8000, 3000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(equip)), lethal)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 3, refined (YGO-121)

    @Test
    void blowbackDragonUsesItsEffectBeforeAttacking() {
        // Theo: a free destruction effect goes first: it may dispatch a threat, and a monster it destroys frees an attacker.
        int blowback = 25551951;
        DATA.put(blowback, new CardData(blowback, "Blowback Dragon", TYPE_MONSTER | 0x20, 6, 0, 0, 2300, 1200));
        Card dragon = card(blowback, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2300, 1200, TYPE_MONSTER);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(dragon), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(idle(List.of(dragon)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- dodging (YGO-121)

    @Test
    void wingedRhynosReturnsOnlyWhenTheTrapThreatensIt() {
        int rhynos = 18430390;
        DATA.put(rhynos, new CardData(rhynos, "Winged Rhynos", TYPE_MONSTER | 0x20, 4, 0, 0, 1800, 500));
        Card mine = card(rhynos, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 500, TYPE_MONSTER);
        Card target = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        List<Message> attack = List.of(new Attack(mine.ref(), target.ref()));
        SelectChain prompt = chainOf(mine);
        // Theo's case: an unrelated Trap (Just Desserts burns) doesn't threaten it.
        Board harmless = with(ME, BATTLE_STEP, List.of(mine), List.of(target), List.of(), attack, 8000, 8000, List.of(), List.of(),
                List.of(new Board.Link(JUST_DESSERTS, THEM, 0)), 3);
        assertThat(bot.answer(prompt, harmless)).isEqualTo(Answers.none());
        Board mirror = with(ME, BATTLE_STEP, List.of(mine), List.of(target), List.of(), attack, 8000, 8000, List.of(), List.of(),
                List.of(new Board.Link(MIRROR_FORCE, THEM, 0)), 3);
        assertThat(new GenericBot(1, CARDS).answer(prompt, mirror)).isEqualTo(Answers.index(0));
    }

    // ---- rule 21: declarations

    @Test
    void reasoningCallsTheLevelItHasSeenMostElseLevel4() {
        List<Long> levels = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L);
        AnnounceNumber prompt = new AnnounceNumber(ME, levels);
        Board nothingSeen = with(THEM, MAIN1, List.of(), List.of(), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(prompt, nothingSeen)).isEqualTo(Answers.index(3));
        Card three = new Card(VANILLA, THEM, LOCATION_GRAVE, 0, POS_FACEUP, true, TYPE_MONSTER, 3, 0, 0, 1200, 1000);
        Card threeMore = new Card(VANILLA, THEM, LOCATION_GRAVE, 1, POS_FACEUP, true, TYPE_MONSTER, 3, 0, 0, 1300, 1000);
        Board seen = with(THEM, MAIN1, List.of(), List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(),
                8000, 8000, List.of(), List.of(three, threeMore), List.of(), 4);
        assertThat(bot.answer(prompt, seen)).isEqualTo(Answers.index(2));
    }

    // ---- memory

    @Test
    void doesntAttackAFaceDownMonsterItSawHad2500Def() {
        Card seen = monster(THEM, 0, 1000, 2500, POS_FACEUP_DEFENSE);
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board before = with(THEM, MAIN1, List.of(mine), List.of(seen), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 2);
        bot.answer(new SelectYesNo(ME, 0), before);
        Card hidden = hidden(THEM, 0);
        Board now = with(ME, BATTLE_STEP, List.of(mine), List.of(hidden), List.of(), List.of(new PosChange(hidden.ref(), POS_FACEUP_DEFENSE)),
                8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectBattleCmd prompt = new SelectBattleCmd(ME, List.of(), List.of(new Attacker(mine.ref(), false)), true, true);
        assertThat(bot.answer(prompt, now)).isEqualTo(Answers.command(TO_MAIN2, 0));
        assertThat(new GenericBot(1, CARDS).answer(prompt, now)).isEqualTo(Answers.command(1, 0));   // without memory: attacks
    }

    @Test
    void acidTrapHoleOnTheFaceDownMonsterItKnowsItDestroys() {
        Card acid = card(ACID, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board before = with(THEM, MAIN1, List.of(acid), List.of(monster(THEM, 0, 1000, 2500, POS_FACEUP_DEFENSE),
                monster(THEM, 1, 1000, 1800, POS_FACEUP_DEFENSE)), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        bot.answer(new SelectYesNo(ME, 0), before);
        Card sturdy = hidden(THEM, 0), soft = hidden(THEM, 1);
        Board now = with(THEM, Board.END, List.of(acid), List.of(sturdy, soft), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(bot.answer(chain(acid), now)).isEqualTo(Answers.index(0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(sturdy.ref(), soft.ref())), now)).isEqualTo(Answers.cards(List.of(1)));
    }

    // ---- boards

    static Card grave(int code, int controller, int seq, int attack) {
        return new Card(code, controller, LOCATION_GRAVE, seq, POS_FACEUP, true,
                code == VANILLA ? TYPE_MONSTER : DATA.containsKey(code) ? DATA.get(code).type() : TYPE_MONSTER, 4, 0, 0, attack, 1000);
    }

    static Card hidden(int controller, int seq) {
        return new Card(0, controller, LOCATION_MZONE, seq, POS_FACEDOWN_DEFENSE, false, 0, 0, 0, 0, 0, 0);
    }

    static SelectChain chainOf(Card... cards) {
        return new SelectChain(ME, 1, false, 0, 0, Arrays.stream(cards).map(c -> new Activatable(c.ref(), 0, 0)).toList());
    }

    static Board with(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand, List<Message> recent,
                      int myLp, int theirLp, List<Card> myGrave, List<Card> theirGrave, List<Board.Link> chain, int turn) {
        return new Board(ME, turnPlayer, phase, turn, new int[]{myLp, theirLp}, side(mine, hand, myGrave),
                side(theirs, List.of(), theirGrave), chain, recent);
    }

    static Side side(List<Card> cards, List<Card> hand, List<Card> grave) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : cards) (c.location() == LOCATION_MZONE ? monsters : spells).set(c.sequence(), c);
        return new Side(monsters, spells, hand, hand.size(), grave, List.of(), 30, 0);
    }
}
