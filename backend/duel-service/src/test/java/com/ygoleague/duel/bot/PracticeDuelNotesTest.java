package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.bot.LaterCardRulesTest.with;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Theo's YGO-141 cases from practice Gauntlet duels: a second Skill Drain held while one is up; After the Struggle
 * played only to trade a weaker monster for a stronger one; Injection Fairy Lily's boost; Metalmorph. Boards and helpers
 * from {@link CardRulesTest} and {@link LaterCardRulesTest}.
 */
class PracticeDuelNotesTest {

    static final int SKILL_DRAIN = 82732705, SPELLBINDING = 18807108, AFTER_THE_STRUGGLE = CardRules.AFTER_THE_STRUGGLE;
    static final int ATTACK = 1, TO_MAIN2 = 2, LILY = 79575620, METALMORPH = 68540058, REPOSITION = 2;

    static {
        DATA.put(SKILL_DRAIN, new CardData(SKILL_DRAIN, "Skill Drain", TYPE_TRAP | CardRules.TYPE_CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(SPELLBINDING, new CardData(SPELLBINDING, "Spellbinding Circle", TYPE_TRAP | CardRules.TYPE_CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(LILY, new CardData(LILY, "Injection Fairy Lily", TYPE_MONSTER | 0x20, 3, 0, 0, 400, 1500));
        DATA.put(METALMORPH, new CardData(METALMORPH, "Metalmorph", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(AFTER_THE_STRUGGLE, new CardData(AFTER_THE_STRUGGLE, "After the Struggle", TYPE_SPELL, 0, 0, 0, 0, 0));
    }

    // ---- a second copy of a Continuous Trap

    @Test
    void aSecondSkillDrainWaitsWhileTheFirstIsUp() {
        Card set = card(SKILL_DRAIN, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card up = card(SKILL_DRAIN, ME, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_TRAP);
        // An Effect Monster: Skill Drain is a lock played only when it negates more of theirs (YGO-145).
        Card summoned = card(VANILLA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1900, 1000, TYPE_MONSTER | 0x20);
        List<Message> summon = List.of(new Summoning(Message.MSG_SUMMONING, summoned.ref()));
        // Alone, the Set Skill Drain answers the opponent's summon.
        Board alone = with(THEM, MAIN1, List.of(set), List.of(summoned), List.of(), summon, 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(set), alone)).isEqualTo(Answers.index(0));
        // With one face-up, it stays Set.
        Board withOne = with(THEM, MAIN1, List.of(set, up), List.of(summoned), List.of(), summon, 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(set), withOne)).isEqualTo(Answers.none());
        // Theo's case: the first one is on the chain already (the opponent chained to it).
        List<Board.Link> chain = List.of(new Board.Link(SKILL_DRAIN, ME, 0), new Board.Link(VANILLA, THEM, 0));
        Board onChain = with(THEM, MAIN1, List.of(set), List.of(summoned), List.of(), summon, 8000, 8000, List.of(), List.of(), chain, 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(set), onChain)).isEqualTo(Answers.none());
    }

    @Test
    void redundantCopyOnlyForUntargetedCardsThatDontStack() {
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        Card set = card(SPELLBINDING, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card bound = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card up = new Card(SPELLBINDING, ME, LOCATION_SZONE, 0, POS_FACEUP, true, TYPE_TRAP, 0, 0, 0, 0, 0, List.of(),
                null, List.of(bound.ref()), 1);
        Board board = with(THEM, MAIN1, List.of(set, up), List.of(bound), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        // A second Spellbinding Circle goes on another monster.
        assertThat(rules.redundantCopy(new Activatable(set.ref(), 0, 0), board)).isFalse();
        Card drain = card(SKILL_DRAIN, ME, LOCATION_SZONE, 2, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card drainUp = card(SKILL_DRAIN, ME, LOCATION_SZONE, 3, POS_FACEUP, 0, 0, TYPE_TRAP);
        Board drains = with(ME, MAIN1, List.of(drain, drainUp), List.of(), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(rules.redundantCopy(new Activatable(drain.ref(), 0, 0), drains)).isTrue();
        // The face-up card's own effects aren't a second copy.
        assertThat(rules.redundantCopy(new Activatable(drainUp.ref(), 0, 0), drains)).isFalse();
    }

    // ---- After the Struggle

    @Test
    void afterTheStruggleTradesAWeakerMonsterForAStrongerOne() {
        Card spell = inHand(AFTER_THE_STRUGGLE, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 1200, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(mine), List.of(theirs), List.of(spell), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(idle(List.of(spell)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        // Then that monster attacks the 2400 (and isn't switched to Defense Position first).
        Board after = with(ME, MAIN1, List.of(mine), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(mine.ref()), List.of(), List.of(), List.of(), true, true, false);
        assertThat(bot.answer(idle, after)).isEqualTo(Answers.command(TO_BATTLE, 0));
        Board battle = with(ME, BATTLE_STEP, List.of(mine), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectBattleCmd cmd = new SelectBattleCmd(ME, List.of(), List.of(new Attacker(mine.ref(), false)), true, true);
        assertThat(bot.answer(cmd, battle)).isEqualTo(Answers.command(ATTACK, 0));
        SelectCard target = new SelectCard(ME, true, 1, 1, List.of(theirs.ref()));
        assertThat(bot.answer(target, battle)).isEqualTo(Answers.cards(List.of(0)));
    }

    @Test
    void afterTheStruggleNeverOnTheFirstTurnOrWhenBattleWinsAnyway() {
        Card spell = inHand(AFTER_THE_STRUGGLE, 0, TYPE_SPELL);
        Card mine = monster(ME, 0, 1200, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Board first = with(ME, MAIN1, List.of(), List.of(), List.of(spell), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 1);
        for (int seed = 0; seed < 20; seed++)   // was played at random on the first turn
            assertThat(new GenericBot(seed, CARDS).answer(idle(List.of(spell)), first)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Card big = monster(ME, 0, 2600, 1000, POS_FACEUP_ATTACK);
        Board ahead = with(ME, MAIN1, List.of(big), List.of(theirs), List.of(spell), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(spell)), ahead)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board empty = with(ME, MAIN1, List.of(mine), List.of(), List.of(spell), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(spell)), empty)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void afterTheStruggleKeepsTheOtherMonstersHome() {
        Card spell = inHand(AFTER_THE_STRUGGLE, 0, TYPE_SPELL);
        Card weak = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK), other = monster(ME, 1, 1500, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 2600, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(weak, other), List.of(theirs), List.of(spell), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(idle(List.of(spell)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        // The weaker monster is the one traded: it attacks; once it has, the 1500 stays home.
        Board battle = with(ME, BATTLE_STEP, List.of(weak, other), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectBattleCmd cmd = new SelectBattleCmd(ME, List.of(), List.of(new Attacker(weak.ref(), false), new Attacker(other.ref(), false)), true, true);
        assertThat(bot.answer(cmd, battle)).isEqualTo(Answers.command(ATTACK, 0));
        bot.answer(new SelectCard(ME, true, 1, 1, List.of(theirs.ref())), battle);
        SelectBattleCmd rest = new SelectBattleCmd(ME, List.of(), List.of(new Attacker(other.ref(), false)), true, true);
        assertThat(bot.answer(rest, battle)).isEqualTo(Answers.command(TO_MAIN2, 0));
    }

    // ---- Injection Fairy Lily: 2000 LP for +3000 ATK in damage calculation

    static Card lily(int position) {
        return card(LILY, ME, LOCATION_MZONE, 0, position, 400, 1500, TYPE_MONSTER);
    }

    @Test
    void lilyAttacksAGreenBaboonAndPaysForIt() {
        // Theo's case: she went to Defense Position instead of destroying his 2600 Green Baboon.
        Card lily = lily(POS_FACEUP_ATTACK);
        Card baboon = monster(THEM, 0, 2600, 1800, POS_FACEUP_ATTACK);
        Board main = with(ME, MAIN1, List.of(lily), List.of(baboon), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(lily.ref()), List.of(), List.of(), List.of(), true, true, false);
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(idle, main)).isEqualTo(Answers.command(TO_BATTLE, 0));
        Board battle = with(ME, BATTLE_STEP, List.of(lily), List.of(baboon), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(lily.ref(), false)), true, true), battle))
                .isEqualTo(Answers.command(ATTACK, 0));
        assertThat(bot.answer(new SelectCard(ME, true, 1, 1, List.of(baboon.ref())), battle)).isEqualTo(Answers.cards(List.of(0)));
        Board damage = with(ME, DAMAGE_CALCULATION, List.of(lily), List.of(baboon), List.of(), List.of(new Attack(lily.ref(), baboon.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(bot.answer(chain(lily), damage)).isEqualTo(Answers.index(0));
    }

    @Test
    void lilyDoesntPayForAMonsterWorthLessThan2000() {
        Card lily = lily(POS_FACEUP_ATTACK);
        Card small = monster(THEM, 0, 1200, 1000, POS_FACEUP_ATTACK);
        Board battle = with(ME, BATTLE_STEP, List.of(lily), List.of(small), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(lily.ref(), false)), true, true), battle))
                .isEqualTo(Answers.command(TO_MAIN2, 0));
        // Nor when the battle is won without it.
        Card tiny = monster(THEM, 0, 300, 100, POS_FACEUP_ATTACK);
        Board won = with(ME, DAMAGE_CALCULATION, List.of(lily), List.of(tiny), List.of(), List.of(new Attack(lily.ref(), tiny.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(chain(lily), won)).isEqualTo(Answers.none());
    }

    @Test
    void lilyPaysWhenAttackedInAttackPositionButNeverInDefense() {
        Card baboon = monster(THEM, 0, 2600, 1800, POS_FACEUP_ATTACK);
        Card up = lily(POS_FACEUP_ATTACK);
        Board attacked = with(THEM, DAMAGE_CALCULATION, List.of(up), List.of(baboon), List.of(), List.of(new Attack(baboon.ref(), up.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(up), attacked)).isEqualTo(Answers.index(0));
        // Theo: she paid in Defense Position, where ATK does nothing.
        Card down = lily(POS_FACEUP_DEFENSE);
        Board defending = with(THEM, DAMAGE_CALCULATION, List.of(down), List.of(baboon), List.of(), List.of(new Attack(baboon.ref(), down.ref())),
                8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(down), defending)).isEqualTo(Answers.none());
    }

    @Test
    void lilyGoesToDefenseOnlyWhenPayingWouldPutTheBotInLethalRange() {
        Card lily = lily(POS_FACEUP_ATTACK);
        Card baboon = monster(THEM, 0, 2600, 1800, POS_FACEUP_ATTACK);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(lily.ref()), List.of(), List.of(), List.of(), false, true, false);
        Board main2 = with(ME, MAIN2, List.of(lily), List.of(baboon), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle, main2)).isNotEqualTo(Answers.command(REPOSITION, 0));
        // At 2500 LP with a second attacker on their side, paying leaves 500 and the attacker Lily doesn't block is lethal.
        Card second = monster(THEM, 1, 1800, 1000, POS_FACEUP_ATTACK);
        Board dire = with(ME, MAIN2, List.of(lily), List.of(baboon, second), List.of(), List.of(), 2500, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle, dire)).isEqualTo(Answers.command(REPOSITION, 0));
    }

    // ---- Metalmorph

    @Test
    void metalmorphGoesOnTheBotsOwnMonster() {
        // Theo's case: the bot put it on his monster.
        Card trap = card(METALMORPH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1700, 1000, POS_FACEUP_ATTACK);
        Board board = with(ME, MAIN1, List.of(trap, mine), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(idle(List.of(trap)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(theirs.ref(), mine.ref())), board)).isEqualTo(Answers.cards(List.of(1)));
        // With only the opponent's monster to equip, it stays Set.
        Board none = with(ME, MAIN1, List.of(trap), List.of(theirs), List.of(), List.of(), 8000, 8000, List.of(), List.of(), List.of(), 3);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(trap)), none)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- equip Traps as battle tricks (YGO-147)

    @Test
    void metalmorphSavesTheBotsMonsterFromAnAttack() {
        Card trap = card(METALMORPH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        // 1600 + 300 beats the 1800 attacker: on the opponent's turn, on the bot's monster.
        Board board = with(THEM, BATTLE_STEP, List.of(trap, mine), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), mine.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(chain(trap), board)).isEqualTo(Answers.index(0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(attacker.ref(), mine.ref())), board))
                .isEqualTo(Answers.cards(List.of(1)));
        // Against a 2200 attacker, +300 isn't enough: it stays Set.
        Card big = monster(THEM, 0, 2200, 1000, POS_FACEUP_ATTACK);
        Board tooBig = with(THEM, BATTLE_STEP, List.of(trap, mine), List.of(big), List.of(),
                List.of(new Attack(big.ref(), mine.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(trap), tooBig)).isEqualTo(Answers.none());
    }

    @Test
    void metalmorphsDefBoostHoldsADefender() {
        Card trap = card(METALMORPH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card wall = monster(ME, 0, 500, 1800, POS_FACEUP_DEFENSE);
        Card attacker = monster(THEM, 0, 1900, 1000, POS_FACEUP_ATTACK);
        Board board = with(THEM, BATTLE_STEP, List.of(trap, wall), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), wall.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(trap), board)).isEqualTo(Answers.index(0));
    }

    @Test
    void metalmorphWinsTheBotsOwnAttack() {
        Card trap = card(METALMORPH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board losing = with(ME, BATTLE_STEP, List.of(trap, mine), List.of(theirs), List.of(),
                List.of(new Attack(mine.ref(), theirs.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(trap), losing)).isEqualTo(Answers.index(0));
        // Already winning: it's kept.
        Card weak = monster(THEM, 0, 1200, 1000, POS_FACEUP_ATTACK);
        Board winning = with(ME, BATTLE_STEP, List.of(trap, mine), List.of(weak), List.of(),
                List.of(new Attack(mine.ref(), weak.ref())), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(trap), winning)).isEqualTo(Answers.none());
    }

    @Test
    void metalmorphStaysSetOnADirectAttack() {
        Card trap = card(METALMORPH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board direct = with(THEM, BATTLE_STEP, List.of(trap, mine), List.of(attacker), List.of(),
                List.of(new Attack(attacker.ref(), null)), 8000, 8000, List.of(), List.of(), List.of(), 4);
        assertThat(new GenericBot(1, CARDS).answer(chain(trap), direct)).isEqualTo(Answers.none());
    }
}
