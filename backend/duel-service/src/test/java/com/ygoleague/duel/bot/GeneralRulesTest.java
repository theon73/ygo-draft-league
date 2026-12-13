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

    private static Board cursed(int myLp, Card curse, Card spell) {
        return new Board(ME, ME, MAIN1, 3, new int[]{myLp, 8000}, side(List.of(), List.of(spell), 30),
                side(List.of(curse), List.of(), 30), List.of(), List.of());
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
