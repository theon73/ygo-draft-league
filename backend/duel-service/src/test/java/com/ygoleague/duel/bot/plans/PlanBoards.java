package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.SelectChain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;

/** Hand-built boards for the plans' unit tests (YGO-158): the bot is seat 0, the opponent seat 1. */
final class PlanBoards {

    static final int ME = 0, THEM = 1;

    private PlanBoards() {}

    /** Card data by passcode; anything unlisted is a vanilla Level 4 with no stats. */
    static Cards cards(CardData... data) {
        Map<Integer, CardData> byCode = new HashMap<>();
        for (CardData d : data) byCode.put(d.code(), d);
        return new Cards() {
            public Optional<CardData> card(int code) {
                return Optional.of(byCode.getOrDefault(code, new CardData(code, "vanilla", TYPE_MONSTER | 0x10, 4, 0, 0, 0, 0)));
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return List.of();
            }
        };
    }

    static CardData monster(int code, int level, int attribute, long race, int atk, int def, boolean effect) {
        return new CardData(code, "monster " + code, TYPE_MONSTER | (effect ? 0x20 : 0x10), level, attribute, race, atk, def);
    }

    static CardData trap(int code) {
        return new CardData(code, "trap " + code, TYPE_TRAP, 0, 0, 0, 0, 0);
    }

    static Card mon(int code, int controller, int seq, int atk, int def, int position) {
        return new Card(code, controller, LOCATION_MZONE, seq, position, true, TYPE_MONSTER | 0x20, 4, 0x20, 0x8, atk, def);
    }

    static Card setTrap(int code, int seq) {
        return new Card(code, ME, LOCATION_SZONE, seq, POS_FACEDOWN_DEFENSE, true, TYPE_TRAP, 0, 0, 0, 0, 0);
    }

    static Card inHand(int code, int seq) {
        return new Card(code, ME, LOCATION_HAND, seq, 0, true, TYPE_MONSTER, 4, 0x20, 0x8, 0, 0);
    }

    static Board.Side side(List<Card> monsters, List<Card> spells, List<Card> hand) {
        Card[] m = new Card[7], s = new Card[8];
        for (Card c : monsters) m[c.sequence()] = c;
        for (Card c : spells) s[c.sequence()] = c;
        return new Board.Side(Arrays.asList(m), Arrays.asList(s), hand, hand.size(), List.of(), List.of(), 30, 0);
    }

    static Board board(int turnPlayer, int phase, Board.Side me, Board.Side them, List<Board.Link> chain, List<Message> recent) {
        return new Board(ME, turnPlayer, phase, 5, new int[]{8000, 8000}, me, them, chain, recent);
    }

    static SelectChain chain(Card... cards) {
        List<Activatable> chains = new ArrayList<>();
        for (Card c : cards) chains.add(new Activatable(c.ref(), 0, 0));
        return new SelectChain(ME, 0, false, 0, 0, chains);
    }

    /** The bot below: passes on every chain, takes the first card, ends phases. */
    static final Bot PASS = (p, b) -> switch (p) {
        case SelectChain m -> Answers.none();
        default -> Answers.index(0);
    };

    /** The bot below: chains the first thing offered. */
    static final Bot FIRST = (p, b) -> switch (p) {
        case SelectChain m -> m.chains().isEmpty() ? Answers.none() : Answers.index(0);
        default -> Answers.index(0);
    };
}
