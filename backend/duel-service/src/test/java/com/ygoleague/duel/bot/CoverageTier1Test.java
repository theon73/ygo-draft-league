package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.bot.CoverageTier1.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tier 1 coverage review (YGO-185): Theo's decisions on the last fallback cards (docs/bot-card-rules.md, "Coverage
 * review: tier 1"), one or more per group, with the real tags. Boards and helpers from {@link CardRulesTest}.
 */
class CoverageTier1Test {

    static final int SET_SPELL = 4, HARPIE_LADY = 76812113, INSECT = 99999001;

    /** The test cards as they are (CardRulesTest's stand-in knows every card as a vanilla 0/0). */
    static final Cards KNOWN = new Cards() {
        public Optional<CardData> card(int code) {
            return switch (code) {
                case BLUE_EYES -> Optional.of(new CardData(code, "Blue-Eyes White Dragon", TYPE_MONSTER | 0x10, 8, 0x10, 0x2000, 3000, 2500));
                case POT_OF_GENEROSITY, ABYSSAL_DESIGNATOR, ELEGANT_EGOTIST -> Optional.of(new CardData(code, "spell", TYPE_SPELL, 0, 0, 0, 0, 0));
                case HARPIE_LADY -> Optional.of(new CardData(code, "Harpie Lady", TYPE_MONSTER | 0x10, 4, 0x8, 0x200, 1300, 1400));
                default -> CARDS.card(code);
            };
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of();
        }
    };

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
    final CoverageRules coverage = new CoverageRules(rules, CARDS);

    // ---- the table

    @Test
    void everyTierOneCardHasARule() {
        RuleCoverage report = new RuleCoverage(CardTags.shipped(), CARDS);
        for (int code : CoverageTier1.TABLE.keySet())
            assertThat(report.cover(code, "card " + code).fallback()).as("card %d", code).isFalse();
        assertThat(CoverageTier1.TABLE).hasSize(268);
    }

    @Test
    void aSetOnlyTrapIsNeverActivated() {
        Card statue = card(STATUE_OF_THE_WICKED, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card attacker = monster(THEM, 0, 2000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(statue, board(THEM, MAIN1, List.of(statue), List.of(attacker), List.of()), true).use()).isFalse();
        assertThat(verdict(statue, board(ME, MAIN1, List.of(statue), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void aBluffSpellIsSetAsTheTurnEnds() {
        Card pot = inHand(POT_OF_GENEROSITY, 0, TYPE_SPELL);
        SelectIdleCmd idle = new SelectIdleCmd(ME, List.of(), List.of(), List.of(), List.of(), List.of(pot.ref()), List.of(), false, true, false);
        assertThat(new GenericBot(ME, KNOWN).answer(idle, board(ME, MAIN2, List.of(), List.of(), List.of(pot))))
                .isEqualTo(Answers.command(SET_SPELL, 0));
    }

    @Test
    void aCardOnlyAnotherCardPlacesIsNeverPlayed() {
        Card message = inHand(SPIRIT_MESSAGE_I, 0, TYPE_SPELL);
        assertThat(verdict(message, board(ME, MAIN1, List.of(), List.of(), List.of(message)), false).use()).isFalse();
    }

    // ---- the bot's own deck

    @Test
    void theDeckHoldsTheDecklistLessWhatTheBotCanSee() {
        Memory memory = new Memory();
        memory.knowDeck(List.of(HARPIE_LADY, HARPIE_LADY, POT_OF_GENEROSITY));
        Card inHand = new Card(HARPIE_LADY, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 1300, 1400);
        Card onField = card(POT_OF_GENEROSITY, ME, LOCATION_SZONE, 0, POS_FACEUP, 0, 0, TYPE_SPELL);
        assertThat(memory.deckLeft(board(ME, MAIN1, List.of(onField), List.of(), List.of(inHand)))).isEqualTo(java.util.Map.of(HARPIE_LADY, 1));
        assertThat(new Memory().deckLeft(board(ME, MAIN1, List.of(), List.of(), List.of()))).isEmpty();
    }

    @Test
    void aDeckSummonOnlyWhenTheDeckStillHoldsWhatItBrings() {
        Card egotist = inHand(ELEGANT_EGOTIST, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, List.of(), List.of(), List.of(egotist));
        Memory memory = new Memory();
        CoverageRules cover = new CoverageRules(new CardRules(new Values(CardTags.shipped(), memory), KNOWN), KNOWN);
        memory.knowDeck(List.of(HARPIE_LADY, POT_OF_GENEROSITY));
        assertThat(cover.verdict(new Activatable(egotist.ref(), 0, 0), board, false).use()).isTrue();
        memory.knowDeck(List.of(POT_OF_GENEROSITY, POT_OF_GENEROSITY));
        assertThat(cover.verdict(new Activatable(egotist.ref(), 0, 0), board, false).use()).isFalse();
    }

    // ---- 2. archetype supports

    @Test
    void aFullFieldWithAnExtraMonsterZoneLeavesNoFreeZone() {
        // The personality bench (YGO-186) crashed here: five monsters plus one in an Extra Monster Zone counted -1 free.
        List<Card> six = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) six.add(monster(ME, i, 1000, 1000, POS_FACEUP_ATTACK));
        Card mustering = inHand(MUSTERING_OF_THE_DARK_SCORPIONS, 0, TYPE_SPELL);
        Board board = board(ME, MAIN1, six, List.of(), List.of(mustering, inHand(HARPIE_LADY, 1, TYPE_MONSTER)));
        assertThat(CoverageRules.freeZones(board.me())).isZero();
        assertThat(verdict(mustering, board, false).use()).isFalse();
    }

    @Test
    void toonWorldOnlyWithAToonToSummon() {
        Card world = inHand(TOON_WORLD, 0, TYPE_SPELL | TYPE_CONTINUOUS);
        Card toon = new Card(BLUE_EYES, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_TOON, 4, 0, 0, 1800, 1000);
        Card plain = new Card(BLUE_EYES, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER, 4, 0, 0, 1800, 1000);
        assertThat(verdict(world, board(ME, MAIN1, List.of(), List.of(), List.of(world, toon)), false).use()).isTrue();
        assertThat(verdict(world, board(ME, MAIN1, List.of(), List.of(), List.of(world, plain)), false).use()).isFalse();
    }

    @Test
    void anArchetypeFieldSpellNeverGoesOverTheBotsOwn() {
        Card neoSpace = new Card(NEO_SPACE, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_SPELL | TYPE_FIELD, 0, 0, 0, 0, 0);
        Card own = new Card(SKYSCRAPER, ME, LOCATION_SZONE, 5, POS_FACEUP, true, TYPE_SPELL | TYPE_FIELD, 0, 0, 0, 0, 0);
        assertThat(verdict(neoSpace, board(ME, MAIN1, List.of(), List.of(), List.of(neoSpace)), false).use()).isTrue();
        assertThat(verdict(neoSpace, board(ME, MAIN1, List.of(own), List.of(), List.of(neoSpace)), false).use()).isFalse();
    }

    // ---- 3. locks

    @Test
    void dragonCaptureJarWhenTheirDragonsOutnumberTheBots() {
        Card jar = card(DRAGON_CAPTURE_JAR, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card theirDragon = new Card(BLUE_EYES, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 8, 0, RACE_DRAGON, 3000, 2500);
        Card myDragon = new Card(BLUE_EYES, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER, 8, 0, RACE_DRAGON, 3000, 2500);
        assertThat(verdict(jar, board(THEM, MAIN1, List.of(jar), List.of(theirDragon), List.of()), true).use()).isTrue();
        assertThat(verdict(jar, board(THEM, MAIN1, List.of(jar, myDragon), List.of(theirDragon), List.of()), true).use()).isFalse();
    }

    @Test
    void abyssalDesignatorNamesAMonsterItKnowsIsInTheirHand() {
        Card designator = inHand(ABYSSAL_DESIGNATOR, 0, TYPE_SPELL);
        Memory memory = new Memory();
        CardRules known = new CardRules(new Values(CardTags.shipped(), memory), KNOWN);
        CoverageRules cover = new CoverageRules(known, KNOWN);
        Board board = handOf(1, List.of(designator));
        assertThat(cover.verdict(new Activatable(designator.ref(), 0, 0), board, false).use()).isFalse();
        Board shown = new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, board.me(), board.opponent(), List.of(),
                List.of(new Message.Confirm(ME, List.of(new CardRef(BLUE_EYES, THEM, LOCATION_HAND, 0, 0)))));
        memory.update(shown, CardTags.shipped(), KNOWN);
        assertThat(cover.verdict(new Activatable(designator.ref(), 0, 0), board, false).use()).isTrue();
        cover.commit(new Activatable(designator.ref(), 0, 0), board);
        assertThat(cover.tier1.declaredRace).isEqualTo(RACE_DRAGON);
        assertThat(cover.tier1.declaredAttribute).isEqualTo(0x10L);
    }

    @Test
    void theirContinuousCardIsNegatedNeverTheBots() {
        Card probe = card(MYSTIC_PROBE, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(verdict(probe, chained(List.of(probe), THEM), true).use()).isTrue();
        assertThat(verdict(probe, chained(List.of(probe), ME), true).use()).isFalse();
    }

    // ---- 4. stoppers and battle responses

    @Test
    void dShieldSavesAMonsterTheAttackWouldDestroy() {
        Card shield = card(D_SHIELD, ME, LOCATION_SZONE, 1, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card hero = monster(ME, 0, 1600, 1000, POS_FACEUP_ATTACK);
        Card attacker = monster(THEM, 0, 2400, 1000, POS_FACEUP_ATTACK), weak = monster(THEM, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(shield, attacked(List.of(hero, shield), attacker, hero), true).use()).isTrue();
        assertThat(verdict(shield, attacked(List.of(hero, shield), weak, hero), true).use()).isFalse();
    }

    // ---- 5. battle tricks

    @Test
    void trianglePowerWhenItsBattlesPay() {
        Card power = inHand(TRIANGLE_POWER, 0, TYPE_SPELL);
        Card one = new Card(BLUE_EYES, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER | TYPE_NORMAL, 1, 0, 0, 300, 300);
        assertThat(verdict(power, board(ME, MAIN1, 8000, 2000, List.of(one), List.of(), List.of(power)), false).use()).isTrue();
        Card wall = monster(THEM, 0, 0, 3000, POS_FACEUP_DEFENSE);
        assertThat(verdict(power, board(ME, MAIN1, 8000, 8000, List.of(one), List.of(wall), List.of(power)), false).use()).isFalse();
    }

    @Test
    void aMonsterThatTurnsItselfFaceDownDoesSoAfterAttacking() {
        Card mummy = card(GIANT_AXE_MUMMY, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1200, 2000, TYPE_MONSTER);
        assertThat(verdict(mummy, board(ME, MAIN2, List.of(mummy), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(mummy, board(ME, MAIN1, List.of(mummy), List.of(), List.of()), false).use()).isFalse();
    }

    // ---- 6. summon cards

    @Test
    void kaibamanOnlyWithBlueEyesInHand() {
        Card kaibaman = card(KAIBAMAN, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 200, 700, TYPE_MONSTER);
        Card blueEyes = new Card(BLUE_EYES, ME, LOCATION_HAND, 0, POS_FACEDOWN, true, TYPE_MONSTER, 8, 0x10, RACE_DRAGON, 3000, 2500);
        assertThat(verdict(kaibaman, board(ME, MAIN1, List.of(kaibaman), List.of(), List.of(blueEyes)), false).use()).isTrue();
        assertThat(verdict(kaibaman, board(ME, MAIN1, List.of(kaibaman), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void aRitualSpellBringsARitualMonsterWorthItsTributes() {
        Card ritual = inHand(BLACK_LUSTER_RITUAL, 0, TYPE_SPELL);
        Card soldier = new Card(BLUE_EYES, ME, LOCATION_HAND, 1, POS_FACEDOWN, true, TYPE_MONSTER | TYPE_RITUAL, 8, 0, 0, 3000, 2500);
        assertThat(verdict(ritual, board(ME, MAIN1, List.of(), List.of(), List.of(ritual, soldier)), false).use()).isTrue();
        Card big = monster(THEM, 0, 3500, 3000, POS_FACEUP_ATTACK);
        assertThat(verdict(ritual, board(ME, MAIN2, List.of(), List.of(big), List.of(ritual, soldier)), false).use()).isFalse();
    }

    // ---- 7. effects with a sacrifice

    @Test
    void wildFireOnlyWhenTheWipeCostsThemMore() {
        Card fire = inHand(WILD_FIRE, 0, TYPE_SPELL);
        Card theirs = monster(THEM, 0, 2500, 2000, POS_FACEUP_ATTACK), theirs2 = monster(THEM, 1, 2000, 1000, POS_FACEUP_ATTACK);
        Card mine = monster(ME, 0, 1000, 1000, POS_FACEUP_ATTACK);
        assertThat(verdict(fire, board(ME, MAIN2, List.of(), List.of(theirs, theirs2), List.of(fire)), false).use()).isTrue();
        Card big = monster(ME, 1, 3000, 2500, POS_FACEUP_ATTACK), big2 = monster(ME, 2, 3000, 2500, POS_FACEUP_ATTACK);
        assertThat(verdict(fire, board(ME, MAIN2, List.of(mine, big, big2), List.of(theirs), List.of(fire)), false).use()).isFalse();
    }

    // ---- 8. narrow use

    @Test
    void giftCardOnlyWithBadReactionToSimochiUp() {
        Card gift = card(GIFT_CARD, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        Card simochi = card(BAD_REACTION_TO_SIMOCHI, ME, LOCATION_SZONE, 1, POS_FACEUP, 0, 0, TYPE_SPELL | TYPE_CONTINUOUS);
        assertThat(verdict(gift, board(ME, MAIN1, List.of(gift, simochi), List.of(), List.of()), false).use()).isTrue();
        assertThat(verdict(gift, board(ME, MAIN1, List.of(gift), List.of(), List.of()), false).use()).isFalse();
    }

    @Test
    void lifeEqualizerOnlyWhileBehind() {
        Card equalizer = card(LIFE_EQUALIZER, ME, LOCATION_SZONE, 0, POS_FACEDOWN, 0, 0, TYPE_TRAP);
        assertThat(verdict(equalizer, board(THEM, MAIN1, 500, 8600, List.of(equalizer), List.of(), List.of()), true).use()).isTrue();
        assertThat(verdict(equalizer, board(THEM, MAIN1, 8600, 500, List.of(equalizer), List.of(), List.of()), true).use()).isFalse();
    }

    // ---- boards

    private CardRules.Verdict verdict(Card c, Board board, boolean response) {
        return coverage.verdict(new Activatable(c.ref(), 0, 0), board, response);
    }

    private static Board board(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return CardRulesTest.board(turnPlayer, phase, mine, theirs, hand, List.of());
    }

    private static Board board(int turnPlayer, int phase, int myLp, int theirLp, List<Card> mine, List<Card> theirs, List<Card> hand) {
        return new Board(ME, turnPlayer, phase, 3, new int[]{myLp, theirLp}, side(mine, hand, 30), side(theirs, List.of(), 30),
                List.of(), List.of());
    }

    /** The bot's Main Phase 1, the opponent holding {@code theirHand} cards. */
    private static Board handOf(int theirHand, List<Card> hand) {
        Board.Side them = new Board.Side(side(List.of(), List.of(), 30).monsters(), side(List.of(), List.of(), 30).spells(), List.of(),
                theirHand, List.of(), List.of(), 30, 0);
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, side(List.of(), hand, 30), them, List.of(), List.of());
    }

    /** The opponent's turn, a chain link of {@code player}'s on it. */
    private static Board chained(List<Card> mine, int player) {
        return new Board(ME, THEM, MAIN1, 3, new int[]{8000, 8000}, side(mine, List.of(), 30), side(List.of(), List.of(), 30),
                List.of(new Board.Link(VANILLA, player, 0, List.of())), List.of());
    }

    /** The opponent's turn, {@code attacker} attacking {@code target} (null: directly). */
    private static Board attacked(List<Card> mine, Card attacker, Card target) {
        return CardRulesTest.board(THEM, BATTLE_STEP, mine, List.of(attacker), List.of(),
                List.of(new Message.Attack(attacker.ref(), target == null ? null : target.ref())));
    }
}
