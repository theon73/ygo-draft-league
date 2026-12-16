package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.bot.SummonRulesTest.SET_MONSTER;
import static com.ygoleague.duel.bot.SummonRulesTest.at;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two general rules from Theo's March 2008 league decks (YGO-195, agreed 2026-12-15), found by the branch-point test on
 * Harpies, Legendary Ocean and Crystal Beasts: a card isn't discarded to search a card the bot already has, and a
 * monster about to be summoned counts the boosts the field gives it (so it isn't Set where summoning it wins).
 * Real card tags.
 */
class BotDecks2008Test {

    static final int HARPIE_QUEEN = 75064463, HUNTING_GROUND = 75782277, CYBER_HARPIE = 80316585,
            WARRIOR_OF_ATLANTIS = 43797906, LEGENDARY_OCEAN = 295517, HYDROGEDDON = 22587018;
    static final int FIELD = 0x80000;
    static final long WINGED_BEAST = 0x200, DINOSAUR = 0x10000;
    static final int WIND = 0x8, WATER = 0x2;

    static {
        DATA.put(HARPIE_QUEEN, new CardData(HARPIE_QUEEN, "Harpie Queen", TYPE_MONSTER | 0x20, 4, WIND, WINGED_BEAST, 1900, 1200));
        DATA.put(CYBER_HARPIE, new CardData(CYBER_HARPIE, "Cyber Harpie Lady", TYPE_MONSTER | 0x20, 4, WIND, WINGED_BEAST, 1800, 1300));
        DATA.put(HUNTING_GROUND, new CardData(HUNTING_GROUND, "Harpies' Hunting Ground", TYPE_SPELL | FIELD, 0, 0, 0, 0, 0));
        DATA.put(WARRIOR_OF_ATLANTIS, new CardData(WARRIOR_OF_ATLANTIS, "Warrior of Atlantis", TYPE_MONSTER | 0x20, 4, WATER, 0x40, 1900, 1200));
        DATA.put(LEGENDARY_OCEAN, new CardData(LEGENDARY_OCEAN, "A Legendary Ocean", TYPE_SPELL | FIELD, 0, 0, 0, 0, 0));
        DATA.put(HYDROGEDDON, new CardData(HYDROGEDDON, "Hydrogeddon", TYPE_MONSTER | 0x20, 4, WATER, DINOSAUR, 1600, 1000));
    }

    static Card field(int code, int controller) {
        return new Card(code, controller, LOCATION_SZONE, 5, POS_FACEUP, true, TYPE_SPELL | FIELD, 0, 0, 0, 0, 0);
    }

    /** The bot's Main Phase 1 with {@code hand}: each can be Normal Summoned, Set, or its hand effect activated. */
    static SelectIdleCmd offered(List<Card> hand, List<Card> activatable) {
        var refs = hand.stream().map(Card::ref).toList();
        return new SelectIdleCmd(ME, refs, List.of(), List.of(), refs, List.of(),
                activatable.stream().map(c -> new Activatable(c.ref(), 0, 0)).toList(), true, true, false);
    }

    // ---- a search for a card the bot already has

    @Test
    void harpieQueenIsSummonedNotDiscardedWhenHuntingGroundIsAlreadyOut() {
        Card queen = inHand(HARPIE_QUEEN, 0, TYPE_MONSTER | 0x20);
        SelectIdleCmd m = offered(List.of(queen), List.of(queen));
        Board withField = at(MAIN1, List.of(field(HUNTING_GROUND, ME)), List.of(), List.of(queen), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, withField)).isEqualTo(Answers.command(SUMMON, 0));
        // Without one anywhere, the search is worth her: Hunting Ground from the Deck (rule 8, search first).
        Board without = at(MAIN1, List.of(), List.of(), List.of(queen), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, without)).isEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void warriorOfAtlantisIsKeptWhenALegendaryOceanIsInHand() {
        Card warrior = inHand(WARRIOR_OF_ATLANTIS, 0, TYPE_MONSTER | 0x20);
        Card ocean = inHand(LEGENDARY_OCEAN, 1, TYPE_SPELL | FIELD);
        SelectIdleCmd m = offered(List.of(warrior), List.of(warrior));
        Board board = at(MAIN1, List.of(), List.of(), List.of(warrior, ocean), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, board)).isNotEqualTo(Answers.command(ACTIVATE, 0));
    }

    @Test
    void theOpponentsCopyDoesntCountAsTheBots() {
        // Their Hunting Ground boosts her too, but it's theirs: a Field Spell of the bot's own still needs searching.
        Card queen = inHand(HARPIE_QUEEN, 0, TYPE_MONSTER | 0x20);
        Board board = at(MAIN1, List.of(), List.of(field(HUNTING_GROUND, THEM)), List.of(queen), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(offered(List.of(queen), List.of(queen)), board))
                .isEqualTo(Answers.command(ACTIVATE, 0));
    }

    // ---- the field's boosts on a monster about to be summoned

    @Test
    void cyberHarpieLadyCountsHuntingGroundsBoostAgainstA1900() {
        Card harpie = inHand(CYBER_HARPIE, 0, TYPE_MONSTER | 0x20);
        Card theirs = monster(THEM, 0, 1900, 400, POS_FACEUP_ATTACK);
        SelectIdleCmd m = offered(List.of(harpie), List.of());
        // 1800 printed, 2000 under either player's Hunting Ground: she beats their 1900, so she's summoned.
        Board boosted = at(MAIN1, List.of(field(HUNTING_GROUND, ME)), List.of(theirs), List.of(harpie), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, boosted)).isEqualTo(Answers.command(SUMMON, 0));
        Board theirField = at(MAIN1, List.of(), List.of(theirs, field(HUNTING_GROUND, THEM)), List.of(harpie), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, theirField)).isEqualTo(Answers.command(SUMMON, 0));
        // With no Field Spell she's outclassed: Set, as before.
        Board bare = at(MAIN1, List.of(), List.of(theirs), List.of(harpie), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(m, bare)).isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void aBoostOnlyCountsForTheMonstersItNames() {
        // A Legendary Ocean boosts WATER: Hydrogeddon (1600) reaches 1800 against a 1700; a Winged Beast doesn't.
        Card hydro = inHand(HYDROGEDDON, 0, TYPE_MONSTER | 0x20);
        Card theirs = monster(THEM, 0, 1700, 400, POS_FACEUP_ATTACK);
        Board ocean = at(MAIN1, List.of(field(LEGENDARY_OCEAN, ME)), List.of(theirs), List.of(hydro), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(offered(List.of(hydro), List.of()), ocean)).isEqualTo(Answers.command(SUMMON, 0));
        Card harpie = inHand(CYBER_HARPIE, 0, TYPE_MONSTER | 0x20);
        Card big = monster(THEM, 0, 1900, 400, POS_FACEUP_ATTACK);
        Board wrongField = at(MAIN1, List.of(field(LEGENDARY_OCEAN, ME)), List.of(big), List.of(harpie), List.of(), 30);
        assertThat(new GenericBot(1, CARDS).answer(offered(List.of(harpie), List.of()), wrongField))
                .isEqualTo(Answers.command(SET_MONSTER, 0));
    }

    @Test
    void severalRacesInOneFilterAreRead() {
        // Mountain's DRAGON|WINGEDBEAST|THUNDER: before YGO-195 "race:A|RACE_B" matched nothing and passed every card.
        assertThat(Values.raceBit("DRAGON|WINGEDBEAST|THUNDER")).contains((1L << 13) | (1L << 9) | (1L << 12));
        assertThat(Values.raceBit("DRAGON|NOTARACE")).isEmpty();
        assertThat(Values.attributeBit("WATER")).contains(0x2);
    }
}
