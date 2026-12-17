package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardPowerRules.*;
import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * YGO-217: what the card-power run found the bots doing at a loss (docs/bot-card-rules.md, "Cards played at a loss"),
 * and the effect-led cards it found drawn but hardly ever played.
 */
class CardPowerMisplaysTest {

    static final int BEATER = VANILLA + 217, WALL = VANILLA + 218, BIG = VANILLA + 219, PYRO = VANILLA + 220, SMALL_PYRO = VANILLA + 221,
            CHANGE_OF_HEART = 4031928, SNATCH_STEAL = 45986603, CREATURE_SWAP = 31036355, SATELLITE_CANNON = 50400231, SOUL = CardRules.SOUL_OF_FIRE, DARKBLAZE = CardRules.DARKBLAZE_DRAGON,
            TRAP_HOLE = 4206964;
    static final int SPECIAL_SUMMON = 1, SET_MONSTER = 3;
    static final long RACE_PYRO_BIT = CardRules.RACE_PYRO;

    static {
        DATA.put(BEATER, new CardData(BEATER, "a beater", TYPE_MONSTER | 0x10, 4, 0, 0, 1800, 500));
        DATA.put(WALL, new CardData(WALL, "a wall", TYPE_MONSTER | 0x10, 4, 0, 0, 1000, 2500));
        DATA.put(BIG, new CardData(BIG, "a Level 8", TYPE_MONSTER | 0x10, 8, 0, 0, 2800, 2000));
        DATA.put(PYRO, new CardData(PYRO, "a big Pyro", TYPE_MONSTER | 0x10, 6, 0, RACE_PYRO_BIT, 2400, 1000));
        DATA.put(SMALL_PYRO, new CardData(SMALL_PYRO, "a small Pyro", TYPE_MONSTER | 0x10, 4, 0, RACE_PYRO_BIT, 1500, 1000));
        for (int code : List.of(MYSTIK_WOK, CARD_OF_SANCTITY, CHANGE_OF_HEART, SNATCH_STEAL, CREATURE_SWAP, SOUL))
            DATA.put(code, new CardData(code, "spell " + code, TYPE_SPELL, 0, 0, 0, 0, 0));
        for (int code : List.of(ALTAR_FOR_TRIBUTE, DESTRUCTION_RING, TRAP_HOLE))
            DATA.put(code, new CardData(code, "trap " + code, TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(GRINDER_GOLEM, new CardData(GRINDER_GOLEM, "Grinder Golem", TYPE_MONSTER | 0x20, 8, 0x20, 0x8, 3000, 300));
        DATA.put(SATELLITE_CANNON, new CardData(SATELLITE_CANNON, "Satellite Cannon", TYPE_MONSTER | 0x20, 5, 0x20, 0x20, 0, 0));
        DATA.put(DARKBLAZE, new CardData(DARKBLAZE, "Darkblaze Dragon", TYPE_MONSTER | 0x20, 7, 0x4, 0x2000, 1200, 1000));
    }

    final Memory memory = new Memory();
    final CardRules rules = new CardRules(new Values(CardTags.shipped(), memory), CARDS);
    final CoverageRules coverage = new CoverageRules(rules, CARDS);

    // ---- Mystik Wok, Altar for Tribute

    @Test
    void mystikWokWaitsWhileTheBotIsSafe() {
        Card wok = inHand(MYSTIK_WOK, 0, TYPE_SPELL);
        Card beater = mine(BEATER, 0, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN2, List.of(beater), List.of(theirs(0, 1000)), List.of(wok), 8000, 8000, List.of());
        assertThat(verdict(wok, board, false).use()).isFalse();
    }

    @Test
    void mystikWokTakesTheBotOutOfLethalRangeAfterTheAttacks() {
        Card wok = inHand(MYSTIK_WOK, 0, TYPE_SPELL);
        Card wall = mine(WALL, 0, POS_FACEUP_DEFENSE);
        Card beater = mine(BEATER, 1, POS_FACEUP_ATTACK);
        // Two blockers leave their 1800 to get through: lethal at 1500. The wall's 2500 LP takes the bot out of range
        // (3700 through, 4000 LP); the beater's 1800 wouldn't.
        List<Card> theirs = List.of(theirs(0, 2000), theirs(1, 1900), theirs(2, 1800));
        assertThat(verdict(wok, board(ME, MAIN1, List.of(wall, beater), theirs, List.of(wok), 1500, 8000, List.of()), false).use())
                .as("before the beater's attack").isFalse();
        CardRules.Verdict v = verdict(wok, board(ME, MAIN2, List.of(wall, beater), theirs, List.of(wok), 1500, 8000, List.of()), false);
        assertThat(v.use()).isTrue();
        coverage.commit(new Activatable(wok.ref(), 0, 0), null);
        assertThat(coverage.tier3.costPick).isEqualTo(wall.ref());
        assertThat(coverage.cardPower.wokStat).as("its DEF, the higher").isEqualTo(2);
    }

    @Test
    void mystikWokDoesntWaitForAttacksTheBotWontMake() {
        Card wok = inHand(MYSTIK_WOK, 0, TYPE_SPELL);
        Card wall = mine(WALL, 0, POS_FACEUP_DEFENSE);
        List<Card> theirs = List.of(theirs(0, 2000), theirs(1, 1900));   // 1900 gets past the wall: lethal at 1500
        assertThat(verdict(wok, board(ME, MAIN1, List.of(wall), theirs, List.of(wok), 1500, 8000, List.of()), false).use()).isTrue();
    }

    @Test
    void mystikWokDoesntSpendAMonsterThatCantSaveTheBot() {
        Card wok = inHand(MYSTIK_WOK, 0, TYPE_SPELL);
        Card beater = mine(BEATER, 0, POS_FACEUP_ATTACK);
        List<Card> theirs = List.of(theirs(0, 3000), theirs(1, 3000), theirs(2, 3000));
        assertThat(verdict(wok, board(ME, MAIN2, List.of(beater), theirs, List.of(wok), 1500, 8000, List.of()), false).use()).isFalse();
    }

    @Test
    void altarForTributeTakesLpForAMonsterAnAttackDestroys() {
        Card altar = card(ALTAR_FOR_TRIBUTE, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card beater = mine(BEATER, 0, POS_FACEUP_ATTACK);
        Card attacker = theirs(0, 2400);
        List<Message> attack = List.of(new Message.Attack(attacker.ref(), beater.ref()));
        CardRules.Verdict v = verdict(altar, board(THEM, BATTLE_STEP, List.of(beater, altar), List.of(attacker), List.of(), 8000, 8000, attack), true);
        assertThat(v.use()).isTrue();
        coverage.commit(new Activatable(altar.ref(), 0, 0), null);
        assertThat(coverage.tier3.costPick).isEqualTo(beater.ref());
        // The same attack on a monster that survives it: kept.
        Card weak = theirs(0, 1200);
        List<Message> harmless = List.of(new Message.Attack(weak.ref(), beater.ref()));
        assertThat(verdict(altar, board(THEM, BATTLE_STEP, List.of(beater, altar), List.of(weak), List.of(), 8000, 8000, harmless), true).use())
                .isFalse();
    }

    // ---- Destruction Ring

    @Test
    void destructionRingWinsWhenTheirLpAreAThousandOrLess() {
        Card ring = card(DESTRUCTION_RING, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card beater = mine(BEATER, 0, POS_FACEUP_ATTACK);
        CardRules.Verdict v = verdict(ring, board(ME, MAIN1, List.of(beater, ring), List.of(), List.of(), 3000, 900, List.of()), false);
        assertThat(v.gain()).isEqualTo(Values.LETHAL);
        assertThat(v.target()).isEqualTo(beater.ref());
        assertThat(verdict(ring, board(ME, MAIN1, List.of(beater, ring), List.of(), List.of(), 900, 900, List.of()), false).use())
                .as("it would end the bot too").isFalse();
    }

    @Test
    void destructionRingIsHeldOtherwiseButSpendsAMonsterLostAnyway() {
        Card ring = card(DESTRUCTION_RING, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card beater = mine(BEATER, 0, POS_FACEUP_ATTACK);
        assertThat(verdict(ring, board(ME, MAIN2, List.of(beater, ring), List.of(), List.of(), 8000, 8000, List.of()), false).use()).isFalse();
        Card attacker = theirs(0, 2400);
        List<Message> attack = List.of(new Message.Attack(attacker.ref(), beater.ref()));
        CardRules.Verdict v = verdict(ring, board(THEM, BATTLE_STEP, List.of(beater, ring), List.of(attacker), List.of(), 8000, 8000, attack), true);
        assertThat(v.use()).isTrue();
        assertThat(v.target()).isEqualTo(beater.ref());
        assertThat(verdict(ring, board(THEM, BATTLE_STEP, List.of(beater, ring), List.of(attacker), List.of(), 1000, 8000, attack), true).use())
                .as("not with 1000 LP left").isFalse();
    }

    @Test
    void destructionRingIsJudgedByItsOwnRuleNotTheBurnRule() {
        Card ring = card(DESTRUCTION_RING, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board board = board(ME, MAIN2, List.of(ring), List.of(), List.of(), 8000, 8000, List.of());
        assertThat(rules.family(new Activatable(ring.ref(), 0, 0), board)).isEqualTo(CardRules.Family.OTHER);
    }

    // ---- Card of Sanctity

    @Test
    void cardOfSanctityOnlyBanishesOneCard() {
        Card sanctity = inHand(CARD_OF_SANCTITY, 0, TYPE_SPELL);
        Card other = inHand(BEATER, 1, TYPE_MONSTER);
        Card third = inHand(TRAP_HOLE, 2, TYPE_TRAP);
        assertThat(verdict(sanctity, board(ME, MAIN1, List.of(), List.of(), List.of(sanctity, other), 8000, 8000, List.of()), false).use()).isTrue();
        assertThat(verdict(sanctity, board(ME, MAIN1, List.of(), List.of(), List.of(sanctity, other, third), 8000, 8000, List.of()), false).use())
                .isFalse();
        Card onField = mine(BEATER, 0, POS_FACEUP_ATTACK);
        assertThat(verdict(sanctity, board(ME, MAIN1, List.of(onField), List.of(), List.of(sanctity), 8000, 8000, List.of()), false).use())
                .as("never the bot's monster").isFalse();
    }

    // ---- Grinder Golem

    @Test
    void grinderGolemOnlyWithASpellThatTakesItBack() {
        Card golem = inHand(GRINDER_GOLEM, 0, TYPE_MONSTER);
        Board empty = board(ME, MAIN1, List.of(), List.of(), List.of(golem), 8000, 8000, List.of());
        assertThat(coverage.cardPower.takesBackGolem(empty)).isFalse();
        Card snatch = inHand(SNATCH_STEAL, 1, TYPE_SPELL);
        assertThat(coverage.cardPower.takesBackGolem(board(ME, MAIN1, List.of(), List.of(theirs(0, 1000)), List.of(golem, snatch), 8000, 8000, List.of())))
                .as("Snatch Steal keeps it").isTrue();
        Card swap = inHand(CREATURE_SWAP, 1, TYPE_SPELL);
        assertThat(coverage.cardPower.takesBackGolem(board(ME, MAIN1, List.of(), List.of(), List.of(golem, swap), 8000, 8000, List.of())))
                .as("Creature Swap, the Golem their only monster").isTrue();
        assertThat(coverage.cardPower.takesBackGolem(board(ME, MAIN1, List.of(), List.of(theirs(0, 1000)), List.of(golem, swap), 8000, 8000, List.of())))
                .as("they'd give the other monster").isFalse();
        Card heart = inHand(CHANGE_OF_HEART, 1, TYPE_SPELL);
        assertThat(coverage.cardPower.takesBackGolem(board(ME, MAIN1, List.of(), List.of(), List.of(golem, heart), 8000, 8000, List.of())))
                .as("back to them at the End Phase").isFalse();
        assertThat(coverage.cardPower.takesBackGolem(board(ME, MAIN1, List.of(), List.of(), List.of(golem, heart), 8000, 3000, List.of())))
                .as("its direct attack wins").isTrue();

        GenericBot bot = new GenericBot(ME, CARDS);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(golem.ref()), List.of(), List.of(), List.of(), List.of(), true, true, false);
        assertThat(bot.answer(idle, empty)).isNotEqualTo(Answers.command(SPECIAL_SUMMON, 0));
    }

    // ---- Darkblaze Dragon, Satellite Cannon, Soul of Fire

    @Test
    void darkblazeDragonIsRevivedAtDoubleItsAtk() {
        Card inGrave = card(DARKBLAZE, ME, LOCATION_GRAVE, 0, POS_FACEUP, 1200, 1000, TYPE_MONSTER);
        assertThat(rules.revivedAttack(inGrave)).isEqualTo(2400);
        Card onField = card(DARKBLAZE, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1200, 1000, TYPE_MONSTER);
        assertThat(rules.revivedAttack(onField)).isEqualTo(1200);
    }

    @Test
    void satelliteCannonIsSetAsAWallAgainstWhatCantDestroyIt() {
        Card cannon = inHand(SATELLITE_CANNON, 0, TYPE_MONSTER);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        GenericBot bot = new GenericBot(ME, CARDS);
        Board level4 = board(ME, MAIN1, List.of(mine), List.of(theirs(0, 2400)), List.of(cannon), 8000, 8000, List.of());
        assertThat(bot.answer(setPrompt(cannon), level4)).isEqualTo(Answers.command(SET_MONSTER, 0));
        Card level8 = new Card(BIG, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 8, 0, 0, 2800, 2000);
        Board big = board(ME, MAIN1, List.of(mine), List.of(level8), List.of(cannon), 8000, 8000, List.of());
        assertThat(new GenericBot(ME, CARDS).answer(setPrompt(cannon), big)).as("a Level 8 destroys it")
                .isNotEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void soulOfFireDealsHalfTheStrongestPyroInTheDeck() {
        Card soul = inHand(SOUL, 0, TYPE_SPELL);
        assertThat(soul(soul, MAIN2, 8000).use()).as("no decklist: no damage it can count").isFalse();
        memory.knowDeck(List.of(PYRO, SMALL_PYRO, BEATER));
        CardRules.Verdict v = soul(soul, MAIN2, 8000);
        assertThat(v.gain()).isEqualTo(1200 - Values.CARD);
        assertThat(soul(soul, MAIN1, 8000).use()).as("attacks first").isFalse();
        assertThat(soul(soul, MAIN1, 1200).gain()).isEqualTo(Values.LETHAL);
        memory.knowDeck(List.of(SMALL_PYRO, BEATER));
        assertThat(soul(soul, MAIN2, 8000).use()).as("750 isn't worth the card they draw").isFalse();
    }

    // ---- helpers

    private CardRules.Verdict verdict(Card card, Board board, boolean response) {
        return coverage.verdict(new Activatable(card.ref(), 0, 0), board, response);
    }

    private CardRules.Verdict soul(Card soul, int phase, int theirLp) {
        CardTags.Effect e = CardTags.shipped().effects(SOUL).stream().filter(x -> x.does("damage")).findFirst().orElseThrow();
        return rules.burn(e, soul, true, board(ME, phase, List.of(), List.of(), List.of(soul), 8000, theirLp, List.of()));
    }

    private static Card mine(int code, int seq, int position) {
        CardData d = DATA.get(code);
        return card(code, ME, LOCATION_MZONE, seq, position, d.attack(), d.defense(), TYPE_MONSTER);
    }

    private static Card theirs(int seq, int attack) {
        return card(VANILLA, THEM, LOCATION_MZONE, seq, POS_FACEUP_ATTACK, attack, 1000, TYPE_MONSTER);
    }

    private static Board board(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand, int myLp, int theirLp,
                               List<Message> recent) {
        return new Board(ME, turnPlayer, phase, 3, new int[]{myLp, theirLp}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), recent);
    }

    private static SelectIdleCmd setPrompt(Card monster) {
        return new SelectIdleCmd(ME, List.of(monster.ref()), List.of(), List.of(), List.of(monster.ref()), List.of(),
                List.<Activatable>of(), true, true, false);
    }
}
