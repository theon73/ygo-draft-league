package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** The learned bot's board description (YGO-232) and its unseen-pool odds, on boards built by hand. */
class BoardFeaturesTest {

    static final int ME = 0, THEM = 1, MIRROR = 44095762, SHRINK = 55713623, COELACANTH = 88307361;
    /** Made-up codes with no tags: plain Traps and plain monsters. */
    static final int TRAP = 900_000, MONSTER = 910_000;

    static final Map<Integer, CardData> DATA = data();

    private static Map<Integer, CardData> data() {
        Map<Integer, CardData> m = new HashMap<>();
        m.put(MIRROR, new CardData(MIRROR, "Mirror Force", TYPE_TRAP, 0, 0, 0, 0, 0));
        m.put(SHRINK, new CardData(SHRINK, "Shrink", TYPE_SPELL | 0x10000, 0, 0, 0, 0, 0));
        m.put(COELACANTH, new CardData(COELACANTH, "Superancient Deepsea King Coelacanth", TYPE_MONSTER | 0x20, 7, 2, 1L << 17, 2800, 2200));
        for (int i = 0; i < 40; i++) {
            m.put(TRAP + i, new CardData(TRAP + i, "Trap " + i, TYPE_TRAP, 0, 0, 0, 0, 0));
            m.put(MONSTER + i, new CardData(MONSTER + i, "Monster " + i, TYPE_MONSTER | 0x10, 4, 1, 1, 1500, 1000));
        }
        return m;
    }

    static final Cards CARDS = new Cards() {
        public Optional<CardData> card(int code) {
            return Optional.ofNullable(DATA.get(code));
        }

        public List<Integer> declarable(List<Long> opcodes) {
            return List.of();
        }
    };

    /** Their list: 2 Mirror Force among 10 Traps, and 30 monsters. */
    static List<Integer> theirList() {
        List<Integer> l = new ArrayList<>(List.of(MIRROR, MIRROR));
        for (int i = 0; i < 8; i++) l.add(TRAP + i);
        for (int i = 0; i < 30; i++) l.add(MONSTER + i);
        return l;
    }

    @Test
    void everyNumberHasOneUniqueName() {
        List<String> names = BoardFeatures.names();
        assertThat(new HashSet<>(names)).hasSameSizeAs(names);
        assertThat(names).contains("lp.mine", "theirs.monsters.protect:negates-targeting", "pool.set:stops-attack",
                "own-deck:removal", "values.lethal-next-turn");
        float[] v = new BoardFeatures(CardTags.shipped(), CARDS, List.of(), theirList(), List.of()).describe(board(List.of(), List.of()));
        assertThat(v).hasSize(names.size());
    }

    @Test
    void aSetCardTakesTheOddsOfTheirSpellsAndTraps() {
        // One Set card among their 10 unseen Spells and Traps, 2 of them Mirror Force: a 1 in 5 chance it stops an attack.
        BoardFeatures f = new BoardFeatures(CardTags.shipped(), CARDS, List.of(), theirList(), List.of());
        Board b = board(List.of(), List.of(setCard(THEM, 0)));
        f.see(b);
        float[] v = f.describe(b);
        assertThat(v[index("pool.set:stops-attack")]).isCloseTo(0.2f, within(1e-6f));
        assertThat(v[index("theirs.spelltraps.hidden")]).isEqualTo(1 / 5f);
        assertThat(v[index("theirs.spelltraps.count")]).isZero();
    }

    @Test
    void aShownMirrorForceLeavesThePool() {
        // One Mirror Force face-up: one left among 9, and a second Set card sees 1 in 9.
        BoardFeatures f = new BoardFeatures(CardTags.shipped(), CARDS, List.of(), theirList(), List.of());
        Board b = board(List.of(), List.of(faceUp(MIRROR, THEM, 0), setCard(THEM, 1)));
        f.see(b);
        float[] v = f.describe(b);
        assertThat(v[index("pool.set:stops-attack")]).isCloseTo(1 / 9f, within(1e-6f));
        assertThat(v[index("theirs.spelltraps.count")]).isEqualTo(1 / 5f);
        assertThat(v[index("theirs.spelltraps.does:stops-attack")]).isEqualTo(1f);
    }

    @Test
    void coelacanthIsDescribedByItsProtection() {
        BoardFeatures f = new BoardFeatures(CardTags.shipped(), CARDS, List.of(), theirList(), List.of());
        Card fish = new Card(COELACANTH, THEM, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, TYPE_MONSTER | 0x20, 7, 2, 1L << 17, 2800, 2200);
        Board b = board(List.of(fish), List.of());
        f.see(b);
        float[] v = f.describe(b);
        assertThat(v[index("theirs.monsters.protect:negates-targeting")]).isEqualTo(1f);
        assertThat(v[index("theirs.monsters.max-atk")]).isCloseTo(2800 / 3000f, within(1e-6f));
    }

    @Test
    void anUnknownDecklistSaysSo() {
        BoardFeatures f = new BoardFeatures(CardTags.shipped(), CARDS, null, null, null);
        Board b = board(List.of(), List.of(setCard(THEM, 0)));
        f.see(b);
        float[] v = f.describe(b);
        assertThat(v[index("pool.known")]).isZero();
        assertThat(v[index("own-deck.known")]).isZero();
        assertThat(v[index("pool.set:stops-attack")]).isZero();
    }

    @Test
    void aTrysBoardIsDescribedWithTheRealMemory() {
        // YGO-234: a try's board is scored with the try's Normal Summon; the memory isn't touched.
        BoardFeatures f = new BoardFeatures(CardTags.shipped(), CARDS, List.of(), theirList(), List.of());
        Board b = board(List.of(), List.of(setCard(THEM, 0)));
        f.see(b);
        float[] before = f.describe(b);
        float[] tried = f.describeTry(b, true);
        assertThat(tried[index("normal-summon-used")]).isEqualTo(1f);
        assertThat(f.normalSummonUsed()).isFalse();
        assertThat(f.describe(b)).containsExactly(before);
    }

    @Test
    void poolOdds() {
        assertThat(UnseenPool.atLeastOne(10, 1, 1)).isCloseTo(0.1, within(1e-9));
        assertThat(UnseenPool.atLeastOne(10, 2, 2)).isCloseTo(1 - 8.0 / 10 * 7 / 9, within(1e-9));
        assertThat(UnseenPool.atLeastOne(10, 0, 3)).isZero();
        assertThat(UnseenPool.atLeastOne(5, 5, 1)).isEqualTo(1);
        assertThat(UnseenPool.atLeastOne(3, 1, 9)).isEqualTo(1);   // more drawn than the pool holds: all of it
        assertThat(UnseenPool.atLeastOne(0, 0, 2)).isZero();
    }

    @Test
    void aSeenCardLeavesTheMainDeckFirst() {
        UnseenPool pool = new UnseenPool(Map.of(1, 2), Map.of(1, 1, 2, 1));
        pool.seen(1);
        pool.seen(2);
        pool.seen(3);   // not on their list: nothing to take
        assertThat(pool.main()).containsEntry(1, 1);
        assertThat(pool.extra()).containsEntry(1, 1).doesNotContainKey(2);
        assertThat(pool.mainSize()).isEqualTo(1);
    }

    static int index(String name) {
        int i = BoardFeatures.names().indexOf(name);
        assertThat(i).as(name).isNotNegative();
        return i;
    }

    static Card setCard(int controller, int seq) {
        return new Card(0, controller, LOCATION_SZONE, seq, POS_FACEDOWN, false, 0, 0, 0, 0, 0, 0);
    }

    static Card faceUp(int code, int controller, int seq) {
        CardData d = DATA.get(code);
        return new Card(code, controller, LOCATION_SZONE, seq, POS_FACEUP, true, d.type(), 0, 0, 0, 0, 0);
    }

    /** The bot's Main Phase 1 on turn 3, its side empty, the opponent's monsters and Spell/Trap cards as given. */
    static Board board(List<Card> theirMonsters, List<Card> theirSpells) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        for (Card c : theirMonsters) monsters.set(c.sequence(), c);
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : theirSpells) spells.set(c.sequence(), c);
        Side empty = new Side(Arrays.asList(new Card[7]), Arrays.asList(new Card[8]), List.of(), 0, List.of(), List.of(), 30, 0);
        Side them = new Side(monsters, spells, List.of(), 4, List.of(), List.of(), 30, 0);
        return new Board(ME, ME, MAIN1, 3, new int[]{8000, 8000}, empty, them, List.of(), List.of());
    }
}
