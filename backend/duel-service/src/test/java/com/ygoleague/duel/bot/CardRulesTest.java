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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The card rules (docs/bot-card-rules.md, decided with Theo 2026-12-07; YGO-119) on the scenarios agreed for them,
 * with the real card tags: each test is a board, a prompt, and the answer Theo would give. No engine needed.
 */
class CardRulesTest {

    static final int ME = 0, THEM = 1;
    static final int ACTIVATE = 5, SUMMON = 0, SET_SPELL = 4, TO_BATTLE = 6, END = 7;
    static final int DARK_HOLE = 53129443, RAIGEKI = 12580477, TORRENTIAL = 53582587, DEMISE = 72426662,
            FISSURE = 66788016, MST = 5318639, SWORDS = 72302403, AXE = 40619825, RUSH = 70046172, NEWDORIA = 4335645,
            CED = 94192409, HEAVY_STORM = 19613556, MIRROR_FORCE = 44095762, UPSTART = 70368879,
            PARALYZING = 50152549, VORTEX = 69162969, DUST_TORNADO = 60082869;
    static final int VANILLA = 1_000_000;   // untagged monsters: no effects

    static final Map<Integer, CardData> DATA = new HashMap<>();
    static {
        for (int code : List.of(DARK_HOLE, RAIGEKI, FISSURE, MST, SWORDS, AXE, RUSH, HEAVY_STORM, UPSTART, PARALYZING, VORTEX))
            DATA.put(code, new CardData(code, "spell " + code, TYPE_SPELL, 0, 0, 0, 0, 0));
        for (int code : List.of(TORRENTIAL, CED, MIRROR_FORCE, DUST_TORNADO))
            DATA.put(code, new CardData(code, "trap " + code, TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(DEMISE, new CardData(DEMISE, "Demise, King of Armageddon", TYPE_MONSTER | 0x80, 8, 0x20, 0x8, 2400, 2000));
        DATA.put(NEWDORIA, new CardData(NEWDORIA, "Newdoria", TYPE_MONSTER | 0x20, 4, 0x20, 0x8, 1200, 800));
    }
    static final Cards CARDS = new Cards() {
        public Optional<CardData> card(int code) {
            return Optional.ofNullable(DATA.get(code))
                    .or(() -> Optional.of(new CardData(code, "vanilla", TYPE_MONSTER, 4, 0, 0, 0, 0)));
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of();
        }
    };

    final GenericBot bot = new GenericBot(1, CARDS);

    // ---- rule 1: wipes that hit both sides

    @Test
    void torrentialTributeAnswersADemiseEvenWithTheStrongerBoard() {
        // Theo's example: unless something cheaper deals with it, Demise would wipe everything and stay.
        Card mine1 = monster(ME, 0, 2400, 2000, POS_FACEUP_ATTACK), mine2 = monster(ME, 1, 2300, 2000, POS_FACEUP_ATTACK);
        Card demise = card(DEMISE, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 2000, TYPE_MONSTER);
        Card torrential = card(TORRENTIAL, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board board = board(THEM, MAIN1, List.of(mine1, mine2, torrential), List.of(demise), List.of(),
                List.of(new Summoning(62, demise.ref())));
        assertThat(bot.answer(chain(torrential), board)).isEqualTo(Answers.index(0));
    }

    @Test
    void darkHoleIsKeptOnANearEvenBoardWithNoThreat() {
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1700, 1000, POS_FACEUP_ATTACK);
        Card hole = inHand(DARK_HOLE, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(hole), List.of());
        assertThat(bot.answer(idle(List.of(hole)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void darkHoleGoesBeforeTheBotsOwnSummon() {
        Card theirs = monster(THEM, 0, 2500, 2000, POS_FACEUP_ATTACK), theirs2 = monster(THEM, 1, 2400, 2000, POS_FACEUP_ATTACK);
        Card hole = inHand(DARK_HOLE, 0, TYPE_SPELL), summonable = inHand(VANILLA + 1, 1, TYPE_MONSTER);
        DATA.put(VANILLA + 1, new CardData(VANILLA + 1, "vanilla", TYPE_MONSTER, 4, 0, 0, 1800, 1000));
        Board board = board(ME, MAIN1, List.of(), List.of(theirs, theirs2), List.of(hole, summonable), List.of());
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(summonable.ref()), List.of(), List.of(), List.of(), List.of(),
                List.of(new Activatable(hole.ref(), 0, 0)), true, true, false);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 2: one-sided wipes

    @Test
    void raigekiHoldsAgainstOneWeakMonsterAndFiresAgainstAStrongOne() {
        Card raigeki = inHand(RAIGEKI, 0, TYPE_SPELL);
        Board weak = board(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 500, 300, POS_FACEUP_ATTACK)), List.of(raigeki), List.of());
        assertThat(bot.answer(idle(List.of(raigeki)), weak)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board strong = board(ME, MAIN1, List.of(), List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK)), List.of(raigeki), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(raigeki)), strong)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void raigekiOverAttackingANewdoria() {
        // Theo: some monsters you don't want to attack into: Newdoria takes the attacker down with it.
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card newdoria = card(NEWDORIA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1200, 800, TYPE_MONSTER);
        Card raigeki = inHand(RAIGEKI, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(newdoria), List.of(raigeki), List.of());
        assertThat(bot.answer(idle(List.of(raigeki)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void battleFirstWhenItsOwnMonstersWinAnyway() {
        Card mine = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card raigeki = inHand(RAIGEKI, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(theirs), List.of(raigeki), List.of());
        assertThat(bot.answer(idle(List.of(raigeki)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void scapegoatSheepAreWorthNothing() {
        List<Card> sheep = new ArrayList<>();
        for (int i = 0; i < 4; i++)
            sheep.add(new Card(73915052, THEM, LOCATION_MZONE, i, POS_FACEUP_DEFENSE, true, TYPE_MONSTER | 0x4000, 1, 0, 0, 0, 0));
        Card raigeki = inHand(RAIGEKI, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(), sheep, List.of(raigeki), List.of());
        assertThat(bot.answer(idle(List.of(raigeki)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void lightningVortexCountsItsDiscard() {
        Card theirs = monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK);
        Card vortex = inHand(VORTEX, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(), List.of(theirs), List.of(vortex, inHand(VANILLA, 1, TYPE_MONSTER)), List.of());
        assertThat(bot.answer(idle(List.of(vortex)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 3: targeted removal

    @Test
    void fissureIsJudgedOnTheMonsterItReallyHits() {
        // Theo: the turn player can't choose: Fissure takes the lowest-ATK monster.
        Card big = monster(THEM, 0, 2400, 2000, POS_FACEUP_ATTACK), small = monster(THEM, 1, 300, 200, POS_FACEUP_ATTACK);
        Card fissure = inHand(FISSURE, 0, TYPE_SPELL);
        Board board = board(ME, MAIN2, List.of(), List.of(big, small), List.of(fissure), List.of());
        assertThat(bot.answer(idle(List.of(fissure)), board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void compulsoryEvacuationDeviceSendsAJustSummonedDemiseBack() {
        Card demise = card(DEMISE, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 2000, TYPE_MONSTER);
        Card ced = card(CED, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board board = board(THEM, MAIN1, List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK), ced), List.of(demise),
                List.of(), List.of(new Summoning(62, demise.ref())));
        assertThat(bot.answer(chain(ced), board)).isEqualTo(Answers.index(0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK).ref(), demise.ref())), board))
                .isEqualTo(Answers.cards(List.of(1)));
    }

    // ---- rule 4: Spell/Trap removal

    @Test
    void mstHitsSwordsOfRevealingLightBeforeASetCard() {
        Card mine = monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Card swords = card(SWORDS, THEM, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_SPELL | 0x20000);
        Card set = new Card(0, THEM, LOCATION_SZONE, 1, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Card mst = inHand(MST, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(mine), List.of(swords, set), List.of(mst), List.of());
        assertThat(bot.answer(idle(List.of(mst)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(set.ref(), swords.ref())), board)).isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void mstOnASetCardBeforeAttackingButNotWhenNotAttacking() {
        Card set = new Card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Card mst = inHand(MST, 0, TYPE_SPELL);
        Board attacking = board(ME, MAIN1, List.of(monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(set), List.of(mst), List.of());
        assertThat(bot.answer(idle(List.of(mst)), attacking)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board quiet = board(ME, MAIN2, List.of(monster(ME, 0, 2000, 1000, POS_FACEUP_ATTACK)), List.of(set), List.of(mst), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(mst)), quiet)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void mstIsChainedToAnAxeOfDespairButNotToAMirrorForce() {
        Card mst = card(MST, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL | 0x10000);
        Card axe = card(AXE, THEM, LOCATION_SZONE, 1, POS_FACEUP, 0, 0, TYPE_SPELL | 0x40000);
        Board equipping = new Board(ME, THEM, MAIN1, 3, new int[]{8000, 8000}, side(List.of(mst), List.of(), 30),
                side(List.of(monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK), axe), List.of(), 30),
                List.of(new Board.Link(AXE, THEM, 0)), List.of());
        assertThat(bot.answer(chain(mst), equipping)).isEqualTo(Answers.index(0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(axe.ref())), equipping)).isEqualTo(Answers.cards(List.of(0)));
        Card mirror = card(MIRROR_FORCE, THEM, LOCATION_SZONE, 1, POS_FACEUP, 0, 0, TYPE_TRAP);
        Board trapping = new Board(ME, ME, BATTLE_STEP, 3, new int[]{8000, 8000}, side(List.of(mst), List.of(), 30),
                side(List.of(mirror), List.of(), 30), List.of(new Board.Link(MIRROR_FORCE, THEM, 0)), List.of());
        assertThat(new GenericBot(1, CARDS).answer(chain(mst), trapping)).isEqualTo(Answers.none());
    }

    // ---- rules 5 and 6: equips

    @Test
    void aLoneMonsterGetsAxeOfDespairToBeSafeButAStrongOneKeepsIt() {
        Card axe = inHand(AXE, 0, TYPE_SPELL);
        Board lone = board(ME, MAIN2, List.of(monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(axe), List.of());
        assertThat(bot.answer(idle(List.of(axe)), lone)).isEqualTo(Answers.command(ACTIVATE, 0));
        Board strong = board(ME, MAIN2, List.of(monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK)), List.of(), List.of(axe), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(axe)), strong)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void paralyzingPotionOnAnAttackerTheBotCantBeat() {
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card potion = inHand(PARALYZING, 0, TYPE_SPELL);
        Board board = board(ME, MAIN2, List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK)), List.of(theirs), List.of(potion), List.of());
        assertThat(bot.answer(idle(List.of(potion)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK).ref(), theirs.ref())), board))
                .isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void aCantAttackEquipWaitsForMainPhaseTwoWhileTheBotHasAnAttacker() {
        // Theo (2026-12-10, Masked Beast plan): removal, steals and battles first; the lock goes on what's left.
        Card theirs = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card potion = inHand(PARALYZING, 0, TYPE_SPELL);
        Board main1 = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_ATTACK)),
                List.of(potion), 30), side(List.of(theirs), List.of(), 30), List.of(), List.of());
        assertThat(bot.answer(idle(List.of(potion)), main1)).isNotEqualTo(Answers.command(ACTIVATE, 0));
        Board nothingToBattle = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(monster(ME, 0, 1500, 1000, POS_FACEUP_DEFENSE)),
                List.of(potion), 30), side(List.of(theirs), List.of(), 30), List.of(), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(potion)), nothingToBattle)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 7: battle tricks

    @Test
    void rushRecklesslyOnlyWhenItFlipsTheBattle() {
        Card rush = card(RUSH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL | 0x10000);
        Card mine = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK), theirs = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        Board losing = board(ME, BATTLE_STEP, List.of(mine, rush), List.of(theirs), List.of(), List.of(new Attack(mine.ref(), theirs.ref())));
        assertThat(bot.answer(chain(rush), losing)).isEqualTo(Answers.index(0));
        Card big = monster(ME, 0, 2100, 1000, POS_FACEUP_ATTACK);
        Board winning = board(ME, BATTLE_STEP, List.of(big, rush), List.of(theirs), List.of(), List.of(new Attack(big.ref(), theirs.ref())));
        assertThat(new GenericBot(1, CARDS).answer(chain(rush), winning)).isEqualTo(Answers.none());
    }

    // ---- rule 8: draw and search

    @Test
    void upstartGoblinHeldWhenTheAttacksAreLethal() {
        Card upstart = inHand(UPSTART, 0, TYPE_SPELL);
        Board lethal = new Board(ME, ME, MAIN1, 3, new int[]{8000, 1500}, side(List.of(monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK)),
                List.of(upstart), 30), side(List.of(), List.of(), 30), List.of(), List.of());
        assertThat(bot.answer(idle(List.of(upstart)), lethal)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void neverDrawsItselfOut() {
        Card upstart = inHand(UPSTART, 0, TYPE_SPELL);
        Board lastCard = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), List.of(upstart), 1),
                side(List.of(), List.of(), 30), List.of(), List.of());
        assertThat(bot.answer(idle(List.of(upstart)), lastCard)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- rule 20: turn order

    @Test
    void leadsWithTheWeakestAttackerIntoSetCards() {
        Card a = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK), b = monster(ME, 1, 1900, 1000, POS_FACEUP_ATTACK);
        Card theirs = monster(THEM, 0, 1500, 1000, POS_FACEUP_ATTACK);
        Card set = new Card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Board board = board(ME, BATTLE_STEP, List.of(a, b), List.of(theirs, set), List.of(), List.of());
        byte[] attack = bot.answer(new SelectBattleCmd(ME, List.of(), List.of(new Attacker(a.ref(), false), new Attacker(b.ref(), false)), true, true), board);
        assertThat(attack).isEqualTo(Answers.command(1, 1));
    }

    @Test
    void withHeavyStormInHandOnlyTheNeededTrapIsSet() {
        Card storm = inHand(HEAVY_STORM, 0, TYPE_SPELL), mirror = inHand(MIRROR_FORCE, 1, TYPE_TRAP), dust = inHand(DUST_TORNADO, 2, TYPE_TRAP);
        Card theirSet = new Card(0, THEM, LOCATION_SZONE, 0, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
        Board board = board(ME, MAIN2, List.of(), List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK), theirSet),
                List.of(storm, mirror, dust), List.of());
        SelectIdleCmd prompt = new SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(dust.ref(), mirror.ref()),
                List.of(), false, true, false);
        assertThat(bot.answer(prompt, board)).isEqualTo(Answers.command(SET_SPELL, 1));
        // YGO-170: with no Spell or Trap of theirs for Heavy Storm to hit, the bot Sets as usual (Dust Tornado first).
        Board nothingToHit = board(ME, MAIN2, List.of(), List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK)),
                List.of(storm, mirror, dust), List.of());
        assertThat(new GenericBot(1, CARDS).answer(prompt, nothingToHit)).isEqualTo(Answers.command(SET_SPELL, 0));
    }

    @Test
    void recklessGreedWaitsForTheBotsOwnMainPhaseNotTheEndOfTheOpponentsTurn() {
        // Theo (YGO-123): fired at the end of the opponent's turn, it skips the draw the bot is about to make.
        int reckless = 37576645;
        DATA.put(reckless, new CardData(reckless, "Reckless Greed", TYPE_TRAP, 0, 0, 0, 0, 0));
        Card set = card(reckless, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Board theirEnd = board(THEM, Board.END, List.of(set), List.of(), List.of(), List.of());
        assertThat(bot.answer(chain(set), theirEnd)).isEqualTo(Answers.none());
        Board myMain = board(ME, MAIN1, List.of(set), List.of(), List.of(), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(set)), myMain)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void fairyBoxGoesOnAtTheStartOfTheirBattlePhaseNeverAtTheEndOfTheirTurn() {
        // Theo (YGO-123): at the end of his turn it only paid 500 LP at the bot's Standby Phase before doing anything.
        int fairyBox = 21598948, mirage = 15960641;
        DATA.put(fairyBox, new CardData(fairyBox, "Fairy Box", TYPE_TRAP, 0, 0, 0, 0, 0));
        Card set = card(fairyBox, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        assertThat(bot.answer(chain(set), board(THEM, Board.END, List.of(set), List.of(attacker), List.of(), List.of())))
                .isEqualTo(Answers.none());
        assertThat(new GenericBot(1, CARDS).answer(chain(set), board(THEM, MAIN1, List.of(set), List.of(attacker), List.of(), List.of())))
                .isEqualTo(Answers.none());
        assertThat(new GenericBot(1, CARDS).answer(chain(set), board(THEM, BATTLE_START, List.of(set), List.of(attacker), List.of(), List.of())))
                .isEqualTo(Answers.index(0));
        // Mirage Dragon stops Traps in the Battle Phase: then it goes on in their Main Phase 1.
        Card dragon = card(mirage, THEM, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1600, 600, TYPE_MONSTER);
        assertThat(new GenericBot(1, CARDS).answer(chain(set), board(THEM, MAIN1, List.of(set), List.of(attacker, dragon), List.of(), List.of())))
                .isEqualTo(Answers.index(0));
        // Never in the bot's own Main Phase.
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(set)), board(ME, MAIN1, List.of(set), List.of(attacker), List.of(), List.of())))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void aStealWithNoTaggedEffectIsWeighedWithoutOne() {
        // YGO-207: Brainwashing Beam asks for a steal with no effect (seed 92560 of the card-power run crashed on its cost).
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        Card theirs = monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Board board = board(ME, MAIN1, List.of(), List.of(theirs), List.of(), List.of());
        assertThat(rules.steal(null, false, true, board).gain()).isPositive();
    }

    // ---- boards

    static Card monster(int controller, int seq, int attack, int defense, int position) {
        return card(VANILLA, controller, LOCATION_MZONE, seq, position, attack, defense, TYPE_MONSTER);
    }

    static Card card(int code, int controller, int location, int seq, int position, int attack, int defense, int type) {
        return new Card(code, controller, location, seq, position, true, type, 4, 0, 0, attack, defense);
    }

    static Card inHand(int code, int seq, int type) {
        return new Card(code, ME, LOCATION_HAND, seq, POS_FACEDOWN, true, type, 0, 0, 0, 0, 0);
    }

    static SelectIdleCmd idle(List<Card> activatable) {
        return new SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(),
                activatable.stream().map(c -> new Activatable(c.ref(), 0, 0)).toList(), true, true, false);
    }

    static SelectChain chain(Card card) {
        return new SelectChain(ME, 1, false, 0, 0, List.of(new Activatable(card.ref(), 0, 0)));
    }

    static Board board(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand, List<Message> recent) {
        return new Board(ME, turnPlayer, phase, 3, new int[]{8000, 8000}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), recent);
    }

    static Side side(List<Card> cards, List<Card> hand, int deck) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : cards) (c.location() == LOCATION_MZONE ? monsters : spells).set(c.sequence(), c);
        return new Side(monsters, spells, hand, hand.size(), List.of(), List.of(), deck, 0);
    }
}
