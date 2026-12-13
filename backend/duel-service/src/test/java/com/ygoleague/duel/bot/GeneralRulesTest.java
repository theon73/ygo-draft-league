package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.SelectCard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * General rules from YGO-167's branch-point test on the Gauntlet decks: burn whose damage depends on the board
 * ({@link BoardBurn}) when it's lethal, and a both-sides wipe that "opens lethal" only with the attackers it leaves.
 */
class GeneralRulesTest {

    static final int ACTIVATE = 5, LIGHT = 0x10;
    static final int SOLAR_RAY = BoardBurn.SOLAR_RAY, MISFORTUNE = BoardBurn.MISFORTUNE, DEMISE = 72426662,
            ORC = 5_000_001, BIG = 5_000_002, SMALL = 5_000_003, KNIGHT = 5_000_004, WARRIOR = 5_000_005,
            HORN = 64047146, SNIPE_HUNTER = 84290642, COMMAND_KNIGHT = 10375182, GOLEM_SENTRY = 52323207,
            SLATE_WARRIOR = 78636495, CURSE = CardRules.CURSE_OF_DARKNESS, POT_OF_GREED = 55144522, SET_TRAP = 5_000_006;
    static final int SUMMON = 0, REPOSITION = 2, SET = 3, EQUIP_SPELL = 0x40000, CONTINUOUS = 0x20000;

    static {
        DATA.put(SOLAR_RAY, new CardData(SOLAR_RAY, "Solar Ray", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(MISFORTUNE, new CardData(MISFORTUNE, "Misfortune", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(DEMISE, new CardData(DEMISE, "Demise, King of Armageddon", TYPE_MONSTER | 0x20 | 0x80, 8, 0x20, 0x10, 2400, 2000));
        DATA.put(ORC, new CardData(ORC, "vanilla 2200", TYPE_MONSTER, 4, LIGHT, 0, 2200, 0));
        DATA.put(BIG, new CardData(BIG, "vanilla 2400", TYPE_MONSTER, 6, 0x20, 0, 2400, 1000));
        DATA.put(SMALL, new CardData(SMALL, "vanilla 1000", TYPE_MONSTER, 4, 0x20, 0, 1000, 1000));
        DATA.put(KNIGHT, new CardData(KNIGHT, "vanilla 1900", TYPE_MONSTER, 4, 0x20, 0, 1900, 1500));
        DATA.put(WARRIOR, new CardData(WARRIOR, "vanilla 1800", TYPE_MONSTER, 4, 0x20, 0, 1800, 1000));
        DATA.put(HORN, new CardData(HORN, "Horn of the Unicorn", TYPE_SPELL | EQUIP_SPELL, 0, 0, 0, 0, 0));
        DATA.put(SNIPE_HUNTER, new CardData(SNIPE_HUNTER, "Snipe Hunter", TYPE_MONSTER | 0x20, 4, 0x20, 0, 1500, 600));
        DATA.put(COMMAND_KNIGHT, new CardData(COMMAND_KNIGHT, "Command Knight", TYPE_MONSTER | 0x20, 4, 0x4, 0x1, 1200, 1900));
        DATA.put(GOLEM_SENTRY, new CardData(GOLEM_SENTRY, "Golem Sentry", TYPE_MONSTER | 0x20, 3, 0x10, 0, 800, 1800));
        DATA.put(SLATE_WARRIOR, new CardData(SLATE_WARRIOR, "Slate Warrior", TYPE_MONSTER | 0x20, 4, 0x2, 0, 1900, 400));
        DATA.put(CURSE, new CardData(CURSE, "Curse of Darkness", TYPE_TRAP | CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(POT_OF_GREED, new CardData(POT_OF_GREED, "Pot of Greed", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(UPSTART, new CardData(UPSTART, "Upstart Goblin", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(SET_TRAP, new CardData(SET_TRAP, "a Trap", TYPE_TRAP, 0, 0, 0, 0, 0));
    }

    @Test
    void solarRayGoesOffInMainPhaseOneWhenItsLethal() {
        // 600 per face-up LIGHT monster: one LIGHT 2200 makes 600 against their 500 LP. The tags read the amount as "?".
        Card light = new Card(ORC, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, LIGHT, 0, 2200, 0);
        Card ray = card(SOLAR_RAY, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card wall = monster(THEM, 0, 2500, 2500, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ray)), at(500, List.of(light, ray), List.of(wall))))
                .isEqualTo(Answers.command(ACTIVATE, 0));
        // At 8000 it isn't lethal: attacks first, burn after.
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ray)), at(8000, List.of(light, ray), List.of(wall))))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void boardDependentBurnIsPlayedLikeFlatBurn() {
        // YGO-169 (Theo: a thousand cuts): Solar Ray's 600 against 8000 goes off in Main Phase 2, after the attacks;
        // in Main Phase 1 it waits for them.
        Card light = new Card(ORC, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, LIGHT, 0, 2200, 0);
        Card ray = card(SOLAR_RAY, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card wall = monster(THEM, 0, 2500, 2500, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ray)), phase(MAIN2, 8000, 8000, List.of(light, ray), List.of(wall), List.of())))
                .isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ray)), phase(MAIN1, 8000, 8000, List.of(light, ray), List.of(wall), List.of())))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void burnThatAddsUpToLethalFiresInMainPhaseOne() {
        // Two Solar Rays with one LIGHT monster: 600 each, neither lethal alone, 1200 together against 1000 LP.
        Card light = new Card(ORC, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, LIGHT, 0, 2200, 0);
        Card ray1 = card(SOLAR_RAY, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card ray2 = card(SOLAR_RAY, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card wall = monster(THEM, 0, 2500, 2500, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ray1, ray2)), phase(MAIN1, 8000, 1000, List.of(light, ray1, ray2), List.of(wall), List.of())))
                .isEqualTo(Answers.command(ACTIVATE, 0));
        // 1200 against 1300: it doesn't add up, so they wait for the attacks.
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(ray1, ray2)), phase(MAIN1, 8000, 1300, List.of(light, ray1, ray2), List.of(wall), List.of())))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void magicalBlastComesBackInsteadOfTheDrawOnlyWhenItsWorthACard() {
        var offer = new com.ygoleague.duel.engine.Message.SelectEffectYesNo(ME,
                new com.ygoleague.duel.engine.Message.CardRef(BoardBurn.MAGICAL_BLAST, ME, LOCATION_GRAVE, 0, 0), 0);
        // One Spellcaster: 200. The draw is worth more.
        assertThat(new GenericBot(1, CARDS).answer(offer, phase(DRAW, 8000, 8000, spellcasters(1), List.of(), List.of())))
                .isEqualTo(Answers.yesNo(false));
        // Five: 1000, a card's worth.
        assertThat(new GenericBot(1, CARDS).answer(offer, phase(DRAW, 8000, 8000, spellcasters(5), List.of(), List.of())))
                .isEqualTo(Answers.yesNo(true));
        // One against 200 LP: lethal.
        assertThat(new GenericBot(1, CARDS).answer(offer, phase(DRAW, 8000, 200, spellcasters(1), List.of(), List.of())))
                .isEqualTo(Answers.yesNo(true));
    }

    @Test
    void aDeadBattleTrickFreesAFullSpellTrapZone() {
        // All five zones taken, a Trap in hand to Set: the Set Rush Recklessly (nothing to boost a battle with in Main
        // Phase 2) is activated on the bot's own monster to make room. With a zone free, it stays.
        Card rush = card(CardRulesTest.RUSH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL | TYPE_QUICKPLAY);
        List<Card> zones = new java.util.ArrayList<>(List.of(rush));
        for (int seq = 1; seq < 5; seq++) zones.add(card(SET_TRAP, ME, LOCATION_SZONE, seq, POS_FACEDOWN, 0, 0, TYPE_TRAP));
        Card mine = card(KNIGHT, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1900, 1500, TYPE_MONSTER);
        Card trap = inHand(SET_TRAP, 0, TYPE_TRAP);
        List<Card> full = new java.util.ArrayList<>(zones);
        full.add(mine);
        GenericBot bot = new GenericBot(1, CARDS);
        Board board = phase(MAIN2, 8000, 8000, full, List.of(), List.of(trap));
        assertThat(bot.answer(idle(List.of(rush)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot.answer(new com.ygoleague.duel.engine.Message.SelectCard(ME, false, 1, 1, List.of(mine.ref())), board))
                .isEqualTo(Answers.cards(List.of(0)));
        List<Card> roomy = new java.util.ArrayList<>(full);
        roomy.remove(4);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(rush)), phase(MAIN2, 8000, 8000, roomy, List.of(), List.of(trap))))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    private static List<Card> spellcasters(int n) {
        List<Card> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Card(SMALL, ME, LOCATION_MZONE, i, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, 0x20, 0x2, 1000, 1000));
        return out;
    }

    /** The bot's turn 3 in {@code phase}. */
    private static Board phase(int phase, int myLp, int theirLp, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return new Board(ME, ME, phase, 3, new int[]{myLp, theirLp}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), List.of());
    }

    @Test
    void misfortuneTargetsTheMonsterWhoseHalfIsLethal() {
        // Half the original ATK: their 2400 makes 1200 against 1100 LP; their 1000 wouldn't.
        Card misfortune = inHand(MISFORTUNE, 0, TYPE_SPELL);
        Card small = card(SMALL, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1000, 1000, TYPE_MONSTER);
        Card big = card(BIG, THEM, LOCATION_MZONE, 1, POS_FACEUP_DEFENSE, 2400, 1000, TYPE_MONSTER);
        Board board = at(1100, List.of(), List.of(small, big), List.of(misfortune));
        GenericBot bot = new GenericBot(1, CARDS);
        assertThat(bot.answer(idle(List.of(misfortune)), board)).isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(bot.answer(new SelectCard(ME, false, 1, 1, List.of(small.ref(), big.ref())), board))
                .isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void aWipeOpensLethalOnlyWithTheAttackersItLeaves() {
        // Demise 2400 and a 2200 against one Set monster at 3700 LP: together lethal, but the wipe destroys the 2200,
        // and Demise alone isn't. Before YGO-167 it wiped anyway ("opens lethal").
        Card demise = card(DEMISE, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 2000, TYPE_MONSTER | 0x20 | 0x80);
        Card effigy = card(ORC, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 2200, 0, TYPE_MONSTER);
        Card set = new Card(0, THEM, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, false, TYPE_MONSTER, 0, 0, 0, 0, 0);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(demise)), at(3700, List.of(demise, effigy), List.of(set))))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
        // At 2000 LP Demise alone is lethal once their field is clear: wipe.
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(demise)), at(2000, List.of(demise, effigy), List.of(set))))
                .isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- general rules approved by Theo, 2026-12-12

    @Test
    void anEquipInHandLetsABeaterBeSummonedIntoABiggerMonster() {
        // A 1900 against their 2400: Set. With Horn of the Unicorn in hand (+700) it holds the field: summoned.
        Card knight = inHand(KNIGHT, 0, TYPE_MONSTER);
        Card horn = inHand(HORN, 1, TYPE_SPELL | EQUIP_SPELL);
        Card kuraz = card(BIG, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 1000, TYPE_MONSTER);
        assertThat(new GenericBot(1, CARDS).answer(summonOrSet(knight), at(8000, List.of(), List.of(kuraz), List.of(knight))))
                .isEqualTo(Answers.command(SET, 0));
        assertThat(new GenericBot(1, CARDS).answer(summonOrSet(knight), at(8000, List.of(), List.of(kuraz), List.of(knight, horn))))
                .isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void aMonsterWhoseEffectWorksNowIsSummonedWhateverItsAttack() {
        // Snipe Hunter (1500) against their 2400: its ignition destroys it for a discard, so it's summoned, not Set.
        // With no card to discard, the effect can't be paid for: Set.
        Card hunter = inHand(SNIPE_HUNTER, 0, TYPE_MONSTER | 0x20);
        Card spare = inHand(SMALL, 1, TYPE_MONSTER);
        Card kuraz = card(BIG, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 1000, TYPE_MONSTER);
        assertThat(new GenericBot(1, CARDS).answer(summonOrSet(hunter), at(8000, List.of(), List.of(kuraz), List.of(hunter, spare))))
                .isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void supportIsSummonedOnlyWhenItsBoostWinsABattle() {
        // Command Knight (+400) alone against their 2000: Set. Beside the bot's 1800 it makes 2200, which beats it.
        Card knight = inHand(COMMAND_KNIGHT, 0, TYPE_MONSTER | 0x20);
        Card theirs = card(SMALL, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2000, 1000, TYPE_MONSTER);
        Card mine = card(WARRIOR, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1800, 1000, TYPE_MONSTER);
        assertThat(new GenericBot(1, CARDS).answer(summonOrSet(knight), at(8000, List.of(), List.of(theirs), List.of(knight))))
                .isEqualTo(Answers.command(SET, 0));
        assertThat(new GenericBot(1, CARDS).answer(summonOrSet(knight), at(8000, List.of(mine), List.of(theirs), List.of(knight))))
                .isEqualTo(Answers.command(SUMMON, 0));
    }

    @Test
    void golemSentryGoesBackFaceDownInMainPhaseOneWhenItWontAttack() {
        // Face-up in Defense Position, no attackers: the bot ends its turn from Main Phase 1, so it turns face-down there.
        Card golem = card(GOLEM_SENTRY, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, 800, 1800, TYPE_MONSTER | 0x20);
        Card theirs = card(BIG, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2400, 1000, TYPE_MONSTER);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(golem)), at(8000, List.of(golem), List.of(theirs))))
                .isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void slateWarriorIsFlippedToAttackByItsFlippedAttack() {
        // Face-down 1900 against their face-up 1900: a tie face-down, but its flip makes it 2400.
        Card slate = card(SLATE_WARRIOR, ME, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, 1900, 400, TYPE_MONSTER | 0x20);
        Card theirs = card(KNIGHT, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1900, 1500, TYPE_MONSTER);
        var prompt = new com.ygoleague.duel.engine.Message.SelectIdleCmd(ME, List.of(), List.of(), List.of(slate.ref()), List.of(),
                List.of(), List.of(), true, true, false);
        assertThat(new GenericBot(1, CARDS).answer(prompt, at(8000, List.of(slate), List.of(theirs))))
                .isEqualTo(Answers.command(REPOSITION, 0));
    }

    @Test
    void curseOfDarknessCostsEverySpellAThousand() {
        // Their Curse of Darkness: Pot of Greed (two cards) is still worth it, Upstart Goblin (one) isn't; at 1000 LP,
        // nothing is.
        Card curse = card(CURSE, THEM, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_TRAP | CONTINUOUS);
        Card pot = inHand(POT_OF_GREED, 0, TYPE_SPELL);
        Card upstart = inHand(UPSTART, 1, TYPE_SPELL);
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(pot)), cursed(8000, curse, pot)))
                .isEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(upstart)), cursed(8000, curse, upstart)))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(pot)), cursed(1000, curse, pot)))
                .isNotEqualTo(Answers.command(ACTIVATE, 0));
        // Without the Curse, Upstart Goblin is played.
        Board free = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), List.of(upstart), 30),
                side(List.of(), List.of(), 30), List.of(), List.of());
        assertThat(new GenericBot(1, CARDS).answer(idle(List.of(upstart)), free)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- YGO-170: general rules from the deck plans

    static final int WABOKU = 12607053, FACE_UP_SPELL = 5_000_007;   // MST, Dust Tornado, Rush: CardRulesTest's

    static {
        DATA.put(WABOKU, new CardData(WABOKU, "Waboku", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(FACE_UP_SPELL, new CardData(FACE_UP_SPELL, "a Continuous Spell", TYPE_SPELL | CONTINUOUS, 0, 0, 0, 0, 0));
    }

    @Test
    void aSetBurnCardGoesOffWhenMysticalSpaceTyphoonTargetsIt() {
        // Their Main Phase 1: Solar Ray would normally wait for the bot's attacks, but MST is about to destroy it.
        Card light = new Card(ORC, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 4, LIGHT, 0, 2200, 0);
        Card ray = card(SOLAR_RAY, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card other = card(SET_TRAP, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(new GenericBot(1, CARDS).answer(chain(ray), theirMst(List.of(light, ray, other), List.of(), ray)))
                .isEqualTo(Answers.index(0));
        // MST on the other Set card: Solar Ray keeps waiting.
        assertThat(new GenericBot(1, CARDS).answer(chain(ray), theirMst(List.of(light, ray, other), List.of(), other)))
                .isEqualTo(Answers.none());
    }

    @Test
    void aSetDustTornadoTakesTheirCardBeforeItsDestroyed() {
        Card dust = card(DUST_TORNADO, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card theirs = card(FACE_UP_SPELL, THEM, LOCATION_SZONE, 1, POS_FACEUP, 0, 0, TYPE_SPELL | CONTINUOUS);
        assertThat(new GenericBot(1, CARDS).answer(chain(dust), theirMst(List.of(dust), List.of(theirs), dust)))
                .isEqualTo(Answers.index(0));
    }

    @Test
    void wabokuAndRushRecklesslyGoOffBeforeTheirAttacksWhenTargeted() {
        Card mine = monster(ME, 0, 1800, 1000, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        Card waboku = card(WABOKU, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(new GenericBot(1, CARDS).answer(chain(waboku), theirMst(List.of(mine, waboku), List.of(attacker), waboku)))
                .isEqualTo(Answers.index(0));
        Card rush = card(RUSH, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_SPELL | TYPE_QUICKPLAY);
        assertThat(new GenericBot(1, CARDS).answer(chain(rush), theirMst(List.of(mine, rush), List.of(attacker), rush)))
                .isEqualTo(Answers.index(0));
        // Nothing of theirs to attack with: Waboku would do nothing, so it goes down with MST.
        assertThat(new GenericBot(1, CARDS).answer(chain(waboku), theirMst(List.of(mine, waboku), List.of(), waboku)))
                .isEqualTo(Answers.none());
    }

    @Test
    void aContinuousTrapIsNotFlippedJustBeforeItsDestroyed() {
        // Curse of Darkness would be destroyed face-up all the same.
        Card curse = card(CURSE, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP | CONTINUOUS);
        Card attacker = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        Board b = theirMst(List.of(curse), List.of(attacker), curse);
        var a = new com.ygoleague.duel.engine.Message.Activatable(curse.ref(), 0, 0);
        assertThat(rules.lastChance(a, rules.family(a, b), b).use()).isFalse();
    }

    static final int KARMA_CUT = 71587526, COMMON_CHARITY = CardRules.COMMON_CHARITY, SEVEN_TOOLS = 3819470,
            NORMAL_MONSTER = 5_000_008, SET_SPELL = 4;

    static {
        DATA.put(KARMA_CUT, new CardData(KARMA_CUT, "Karma Cut", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(COMMON_CHARITY, new CardData(COMMON_CHARITY, "Common Charity", TYPE_TRAP, 0, 0, 0, 0, 0));
        DATA.put(SEVEN_TOOLS, new CardData(SEVEN_TOOLS, "Seven Tools of the Bandit", TYPE_TRAP | 0x100000, 0, 0, 0, 0, 0));
        DATA.put(NORMAL_MONSTER, new CardData(NORMAL_MONSTER, "a Normal monster", TYPE_MONSTER | 0x10, 4, 0x20, 0, 1500, 1000));
    }

    @Test
    void karmaCutIsSetOnlyWithACardToDiscard() {
        Card karmaCut = inHand(KARMA_CUT, 0, TYPE_TRAP);
        Card other = inHand(POT_OF_GREED, 1, TYPE_SPELL);
        assertThat(new GenericBot(1, CARDS).answer(setOnly(karmaCut), mainTwo(8000, List.of(karmaCut))))
                .isNotEqualTo(Answers.command(SET_SPELL, 0));
        assertThat(new GenericBot(1, CARDS).answer(setOnly(karmaCut), mainTwo(8000, List.of(karmaCut, other))))
                .isEqualTo(Answers.command(SET_SPELL, 0));
    }

    @Test
    void commonCharityIsSetOnlyWithANormalMonsterInHand() {
        Card charity = inHand(COMMON_CHARITY, 0, TYPE_TRAP);
        Card effectMonster = inHand(SNIPE_HUNTER, 1, TYPE_MONSTER | 0x20);
        Card normal = inHand(NORMAL_MONSTER, 2, TYPE_MONSTER | 0x10);
        assertThat(new GenericBot(1, CARDS).answer(setOnly(charity), mainTwo(8000, List.of(charity, effectMonster))))
                .isNotEqualTo(Answers.command(SET_SPELL, 0));
        assertThat(new GenericBot(1, CARDS).answer(setOnly(charity), mainTwo(8000, List.of(charity, effectMonster, normal))))
                .isEqualTo(Answers.command(SET_SPELL, 0));
    }

    @Test
    void sevenToolsWaitsAtOneThousandLpUnlessTheHandIsOverTheLimit() {
        Card tools = inHand(SEVEN_TOOLS, 0, TYPE_TRAP);
        assertThat(new GenericBot(1, CARDS).answer(setOnly(tools), mainTwo(1000, List.of(tools))))
                .isNotEqualTo(Answers.command(SET_SPELL, 0));
        assertThat(new GenericBot(1, CARDS).answer(setOnly(tools), mainTwo(1001, List.of(tools))))
                .isEqualTo(Answers.command(SET_SPELL, 0));
        // Seven cards in hand: Set rather than discarded at the End Phase.
        List<Card> full = new java.util.ArrayList<>(List.of(tools));
        for (int i = 1; i < 7; i++) full.add(inHand(NORMAL_MONSTER, i, TYPE_MONSTER | 0x10));
        assertThat(new GenericBot(1, CARDS).answer(setOnly(tools), mainTwo(1000, full)))
                .isEqualTo(Answers.command(SET_SPELL, 0));
    }

    static final int SKILL_DRAIN = 82732705, BIG_2000 = 5_000_009;

    static {
        DATA.put(SKILL_DRAIN, new CardData(SKILL_DRAIN, "Skill Drain", TYPE_TRAP | CONTINUOUS, 0, 0, 0, 0, 0));
        DATA.put(BIG_2000, new CardData(BIG_2000, "vanilla 2000, Level 6", TYPE_MONSTER, 6, 0x20, 0, 2000, 1000));
    }

    @Test
    void aTributeMonsterWithNoFodderLeftIsDiscardedFirst() {
        // One Tribute (next turn's Level 4) covers the 2400; the second Level 6 is the spare, not the cheaper Level 4.
        Card big = inHand(BIG, 0, TYPE_MONSTER), second = inHand(BIG_2000, 1, TYPE_MONSTER),
                small = inHand(SMALL, 2, TYPE_MONSTER), pot = inHand(POT_OF_GREED, 3, TYPE_SPELL);
        assertThat(discardOne(List.of(big, second, small, pot))).isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void aSecondSkillDrainIsDiscardedFirst() {
        Card drain = inHand(SKILL_DRAIN, 0, TYPE_TRAP), copy = inHand(SKILL_DRAIN, 1, TYPE_TRAP),
                small = inHand(SMALL, 2, TYPE_MONSTER), pot = inHand(POT_OF_GREED, 3, TYPE_SPELL);
        assertThat(discardOne(List.of(drain, copy, small, pot))).isEqualTo(Answers.cards(List.of(1)));
    }

    @Test
    void anEquipWithNoMonsterToEquipIsDiscardedFirst() {
        // Upstart Goblin is worth less by value; with no monster of the bot's anywhere, Horn of the Unicorn is dead.
        Card horn = inHand(HORN, 0, TYPE_SPELL | EQUIP_SPELL), upstart = inHand(UPSTART, 1, TYPE_SPELL);
        assertThat(discardOne(List.of(horn, upstart))).isEqualTo(Answers.cards(List.of(0)));
    }

    static final int GOLD = 75500286, FOOLISH_BURIAL = 81439173, END_OF_THE_WORLD = 8198712, RITUAL = 0x80;

    static {
        DATA.put(GOLD, new CardData(GOLD, "Gold Sarcophagus", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(FOOLISH_BURIAL, new CardData(FOOLISH_BURIAL, "Foolish Burial", TYPE_SPELL, 0, 0, 0, 0, 0));
        DATA.put(END_OF_THE_WORLD, new CardData(END_OF_THE_WORLD, "End of the World", TYPE_SPELL | RITUAL, 0, 0, 0, 0, 0));
    }

    @Test
    void aSearchTakesTheRitualSpellForTheRitualMonsterInHand() {
        Card demise = inHand(DEMISE, 0, TYPE_MONSTER | 0x20 | RITUAL);
        List<Integer> deck = List.of(BIG, END_OF_THE_WORLD, POT_OF_GREED);
        assertThat(deckPick(GOLD, List.of(demise), deck)).isEqualTo(Answers.cards(List.of(1)));
        // Without Demise in hand the 2400 is still the pick; and Foolish Burial (to the Graveyard) isn't a search.
        assertThat(deckPick(GOLD, List.of(), deck)).isEqualTo(Answers.cards(List.of(0)));
        assertThat(deckPick(FOOLISH_BURIAL, List.of(demise), deck)).isEqualTo(Answers.cards(List.of(0)));
    }

    @Test
    void aSearchTakesFodderForATributeMonsterStuckInHand() {
        // A Level 6 in hand, no monster on the field and none to summon: the Level 4 1900 over the Level 6 2000.
        Card big = inHand(BIG, 0, TYPE_MONSTER);
        List<Integer> deck = List.of(BIG_2000, KNIGHT);
        assertThat(deckPick(GOLD, List.of(big), deck)).isEqualTo(Answers.cards(List.of(1)));
        Card small = inHand(SMALL, 1, TYPE_MONSTER);
        assertThat(deckPick(GOLD, List.of(big, small), deck)).isEqualTo(Answers.cards(List.of(0)));
    }

    /** The pick of one Deck card for the bot's own {@code searcher} on the chain, with {@code hand} in hand. */
    private static byte[] deckPick(int searcher, List<Card> hand, List<Integer> deck) {
        Board board = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), hand, 30),
                side(List.of(), List.of(), 30), List.of(new Board.Link(searcher, ME, 0)), List.of());
        List<com.ygoleague.duel.engine.Message.CardRef> refs = new java.util.ArrayList<>();
        for (int i = 0; i < deck.size(); i++)
            refs.add(new com.ygoleague.duel.engine.Message.CardRef(deck.get(i), ME, LOCATION_DECK, i, POS_FACEDOWN));
        return new GenericBot(1, CARDS).answer(new com.ygoleague.duel.engine.Message.SelectCard(ME, false, 1, 1, refs), board);
    }

    /** A discard of one card from {@code hand} (Lightning Vortex's cost), on the bot's Main Phase 1 with an empty field. */
    private static byte[] discardOne(List<Card> hand) {
        Board board = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), hand, 30),
                side(List.of(), List.of(), 30), List.of(), List.of());
        return new GenericBot(1, CARDS).answer(new com.ygoleague.duel.engine.Message.SelectCard(ME, false, 1, 1,
                hand.stream().map(Card::ref).toList()), board);
    }

    /** The bot's Main Phase 2 with {@code card} as the only card it can Set. */
    private static com.ygoleague.duel.engine.Message.SelectIdleCmd setOnly(Card card) {
        return new com.ygoleague.duel.engine.Message.SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(),
                List.of(card.ref()), List.of(), false, true, false);
    }

    private static Board mainTwo(int myLp, List<Card> hand) {
        return new Board(ME, ME, MAIN2, 3, new int[]{myLp, 8000}, side(List.of(), hand, 30),
                side(List.of(monster(THEM, 0, 1800, 1000, POS_FACEUP_ATTACK)), List.of(), 30), List.of(), List.of());
    }

    /** The opponent's Main Phase 1, their Mystical Space Typhoon on the chain targeting {@code target}. */
    private static Board theirMst(List<Card> mine, List<Card> theirs, Card target) {
        Card mst = card(MST, THEM, LOCATION_SZONE, 4, POS_FACEUP, 0, 0, TYPE_SPELL | TYPE_QUICKPLAY);
        List<Card> theirField = new java.util.ArrayList<>(theirs);
        theirField.add(mst);
        return new Board(ME, THEM, MAIN1, 4, new int[]{8000, 8000}, side(mine, List.of(), 30), side(theirField, List.of(), 30),
                List.of(new Board.Link(MST, THEM, 0)),
                List.of(new com.ygoleague.duel.engine.Message.Chaining(mst.ref(), THEM, 0, 1),
                        new com.ygoleague.duel.engine.Message.BecomeTarget(List.of(target.ref()))));
    }

    private static Board cursed(int myLp, Card curse, Card spell) {
        return new Board(ME, ME, MAIN1, 3, new int[]{myLp, 8000}, side(List.of(), List.of(spell), 30),
                side(List.of(curse), List.of(), 30), List.of(), List.of());
    }

    // ---- YGO-171: Flip Summons that open battles or steal, and low-DEF monsters left in Attack Position

    static final int PENGUIN = 93920745, INVADER = CardRules.INVADER_OF_THE_THRONE, MANIPULATOR = 63018132, LEI_LEI = 84173492,
            DRAGON = 0x2000;

    @Test
    void penguinSoldierIsFlippedToBounceTheBlockersBeforeTheAttacks() {
        // The branch-point board: two big attackers, three Set monsters in the way, the opponent at 1650.
        Card big = monster(ME, 0, 2400, 1000, POS_FACEUP_ATTACK), orc = monster(ME, 1, 2300, 1600, POS_FACEUP_ATTACK);
        Card penguin = card(PENGUIN, ME, LOCATION_MZONE, 2, POS_FACEDOWN_DEFENSE, 750, 500, TYPE_MONSTER | 0x20);
        List<Card> sets = List.of(monster(THEM, 0, 0, 0, POS_FACEDOWN_DEFENSE), monster(THEM, 1, 0, 0, POS_FACEDOWN_DEFENSE),
                monster(THEM, 2, 0, 0, POS_FACEDOWN_DEFENSE));
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(penguin), true),
                phase(MAIN1, 8000, 1650, List.of(big, orc, penguin), sets, List.of()))).isEqualTo(Answers.command(REPOSITION, 0));
        // With nothing of theirs to bounce, it stays Set for later.
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(penguin), true),
                phase(MAIN1, 8000, 8000, List.of(penguin), List.of(), List.of())))
                .isNotEqualTo(Answers.command(REPOSITION, 0));
    }

    @Test
    void invaderOfTheThroneSwapsItselfForABetterMonster() {
        Card invader = card(INVADER, ME, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, 1350, 1700, TYPE_MONSTER | 0x20);
        Card tyranno = monster(THEM, 0, 2600, 1800, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(invader), true),
                phase(MAIN1, 8000, 8000, List.of(invader), List.of(tyranno), List.of()))).isEqualTo(Answers.command(REPOSITION, 0));
        // Not for something worse than itself.
        Card small = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(invader), true),
                phase(MAIN1, 8000, 8000, List.of(invader), List.of(small), List.of()))).isNotEqualTo(Answers.command(REPOSITION, 0));
    }

    @Test
    void dragonManipulatorTakesTheirDragonToAttackWith() {
        Card manipulator = card(MANIPULATOR, ME, LOCATION_MZONE, 0, POS_FACEDOWN_DEFENSE, 900, 600, TYPE_MONSTER | 0x20);
        Card dragon = new Card(BIG, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 6, 0, DRAGON, 2400, 1000);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(manipulator), true),
                phase(MAIN1, 8000, 8000, List.of(manipulator), List.of(dragon), List.of()))).isEqualTo(Answers.command(REPOSITION, 0));
        // Only a face-up Dragon can be taken.
        Card warrior = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(manipulator), true),
                phase(MAIN1, 8000, 8000, List.of(manipulator), List.of(warrior), List.of()))).isNotEqualTo(Answers.command(REPOSITION, 0));
    }

    @Test
    void aZeroDefMonsterEndsTheTurnInAttackPositionUnlessOutclassed() {
        Card leiLei = card(LEI_LEI, ME, LOCATION_MZONE, 0, POS_FACEUP_DEFENSE, 2300, 0, TYPE_MONSTER | 0x20);
        Card orc = monster(THEM, 0, 2200, 0, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(leiLei), false),
                phase(MAIN2, 8000, 8000, List.of(leiLei), List.of(orc), List.of()))).isEqualTo(Answers.command(REPOSITION, 0));
        // A 2400 of theirs would beat it either way: it stays.
        Card big = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(leiLei), false),
                phase(MAIN2, 8000, 8000, List.of(leiLei), List.of(big), List.of()))).isNotEqualTo(Answers.command(REPOSITION, 0));
        // A monster whose DEF is worth having stays in Defense Position.
        Card wall = monster(ME, 0, 1800, 1500, POS_FACEUP_DEFENSE);
        assertThat(new GenericBot(1, CARDS).answer(repositions(List.of(wall), false),
                phase(MAIN2, 8000, 8000, List.of(wall), List.of(orc), List.of()))).isNotEqualTo(Answers.command(REPOSITION, 0));
    }

    /** The bot's Main Phase with only position changes (command 2) on offer. */
    private static com.ygoleague.duel.engine.Message.SelectIdleCmd repositions(List<Card> cards, boolean canBattle) {
        return new com.ygoleague.duel.engine.Message.SelectIdleCmd(ME, List.of(), List.of(), cards.stream().map(Card::ref).toList(),
                List.of(), List.of(), List.of(), canBattle, true, false);
    }

    /** The bot's Main Phase 1 with one monster in hand it can Normal Summon (command 0) or Set (command 3). */
    private static com.ygoleague.duel.engine.Message.SelectIdleCmd summonOrSet(Card monster) {
        return new com.ygoleague.duel.engine.Message.SelectIdleCmd(ME, List.of(monster.ref()), List.of(), List.of(),
                List.of(monster.ref()), List.of(), List.of(), true, true, false);
    }

    /** The bot's Main Phase 1 on turn 3, at 8000 LP, the opponent at {@code theirLp}. */
    static Board at(int theirLp, List<Card> mine, List<Card> theirs) {
        return at(theirLp, mine, theirs, List.of());
    }

    static Board at(int theirLp, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, theirLp}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), List.of());
    }
}
