package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** What the March 2017 misplay sweep found and fixed (YGO-275). */
class SweepFixesTest {

    static final int ORICHALC = 28016193, MAXX_C = HandTraps.MAXX_C, MONSTER_REBORN = 83764718, SHURA = 58820853,
            GALE = 2009101;
    static final int FUSION = TYPE_MONSTER | 0x40;

    final CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);

    private static Board withGrave(int turnPlayer, int phase, List<Card> mine, List<Card> theirs, List<Card> grave, List<Message> recent) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7])), theirMonsters = new ArrayList<>(Arrays.asList(new Card[7]));
        for (Card c : mine) monsters.set(c.sequence(), c);
        for (Card c : theirs) theirMonsters.set(c.sequence(), c);
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        Side me = new Side(monsters, spells, List.of(), 0, grave, List.of(), 30, 0, List.of(), null);
        Side them = new Side(theirMonsters, new ArrayList<>(Arrays.asList(new Card[8])), List.of(), 0, List.of(), List.of(), 30, 0, List.of(), null);
        return new Board(ME, turnPlayer, phase, 5, new int[]{8000, 8000}, me, them, List.of(), recent);
    }

    @Test
    void monsterRebornTakesAFusionMonsterThatWasSummonedProperly() {
        // Metalfoes Orichalc (2600) was Fusion Summoned, then destroyed: Monster Reborn brings it back, not Maxx "C".
        Card orichalc = card(ORICHALC, ME, LOCATION_GRAVE, 0, POS_FACEUP, 2600, 2500, FUSION);
        Card maxx = card(MAXX_C, ME, LOCATION_GRAVE, 1, POS_FACEUP, 500, 200, TYPE_MONSTER);
        Message summoned = new Message.Move(new CardRef(ORICHALC, ME, LOCATION_EXTRA, 0, POS_FACEDOWN),
                new CardRef(ORICHALC, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK), 0);
        rules.values().memory().update(withGrave(ME, MAIN1, List.of(), List.of(), List.of(), List.of(summoned)), CardTags.shipped());
        Board board = withGrave(ME, MAIN2, List.of(), List.of(), List.of(orichalc, maxx), List.of());
        CardTags.Effect reborn = CardTags.shipped().effects(MONSTER_REBORN).getFirst();
        assertThat(rules.revival(reborn, true, null, board).target()).isEqualTo(orichalc.ref());
    }

    @Test
    void oneNeverSeenSummonedIsLeftAlone() {
        // It may have been sent from the Extra Deck, which a revival can't bring back.
        Card orichalc = card(ORICHALC, ME, LOCATION_GRAVE, 0, POS_FACEUP, 2600, 2500, FUSION);
        Board board = withGrave(ME, MAIN2, List.of(), List.of(), List.of(orichalc), List.of());
        CardTags.Effect reborn = CardTags.shipped().effects(MONSTER_REBORN).getFirst();
        assertThat(rules.revival(reborn, true, null, board).use()).isFalse();
    }

    @Test
    void siroccoPutsTheBlackwingsTogetherWhenThatWinsABattle() {
        // Sirocco 2000 + Shura 1800: one 3800 attack destroys their 3000, which neither can alone.
        Card sirocco = card(CardRules.SIROCCO, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2000, 900, TYPE_MONSTER);
        Card shura = card(SHURA, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1800, 1200, TYPE_MONSTER);
        Card big = card(VANILLA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 3000, 2500, TYPE_MONSTER);
        Board board = withGrave(ME, MAIN1, List.of(sirocco, shura), List.of(big), List.of(), List.of());
        assertThat(rules.mainPhaseTrick(CardRules.SIROCCO, board).use()).isTrue();
    }

    @Test
    void siroccoIsKeptWhenEachAttackingAloneDoesMore() {
        // Their 1000 falls to either alone, and then the other attacks directly: more than one 3800 attack.
        Card sirocco = card(CardRules.SIROCCO, ME, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 2000, 900, TYPE_MONSTER);
        Card shura = card(SHURA, ME, LOCATION_MZONE, 1, POS_FACEUP_ATTACK, 1800, 1200, TYPE_MONSTER);
        Card weak = card(VANILLA, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, 1000, 1000, TYPE_MONSTER);
        Board board = withGrave(ME, MAIN1, List.of(sirocco, shura), List.of(weak), List.of(), List.of());
        assertThat(rules.mainPhaseTrick(CardRules.SIROCCO, board).use()).isFalse();
    }

    @Test
    void twoScalesAreSetForASingleMonster() {
        // Igknight Squire (Scale 2) and Flash Knight (Scale 7) bring the one Level 4 in hand: worth setting now.
        ExtraDeckRules extraDeck = new ExtraDeckRules(rules, CARDS, CardTags.shipped());
        int pendulum = TYPE_MONSTER | 0x10 | ExtraDeckRules.TYPE_PENDULUM;
        Card squire = scaleInHand(PendulumEffectsTest.IGKNIGHT_SQUIRE, 0, pendulum, 3, 2);
        Card knight = scaleInHand(PendulumEffectsTest.FLASH_KNIGHT, 1, pendulum, 4, 7);
        Card four = card(VANILLA, ME, LOCATION_HAND, 2, POS_FACEDOWN, 1800, 1000, TYPE_MONSTER);
        Board one = board(ME, MAIN1, List.of(), List.of(), List.of(squire, knight, four), List.of());
        assertThat(extraDeck.scaleVerdict(squire, one)).isNull();
        Board none = board(ME, MAIN1, List.of(), List.of(), List.of(squire, knight), List.of());
        assertThat(extraDeck.scaleVerdict(squire, none)).isEqualTo("two Scales would bring nothing");
    }

    private static Card scaleInHand(int code, int seq, int type, int level, int scale) {
        return new Card(code, ME, LOCATION_HAND, seq, POS_FACEDOWN, true, type, level, 0, 0, 1000, 1000, List.of(), null,
                List.of(), 0, List.of(), scale, scale, ME);
    }
}
