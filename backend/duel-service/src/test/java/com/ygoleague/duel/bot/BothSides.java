package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.TestEngine;

import java.util.ArrayList;
import java.util.List;

/**
 * A few turns in the real engine from set boards, the bot under test (player 0, with a game plan or none) against a
 * generic bot that plays its own cards (YGO-162: the opponent summons and attacks, so the bot's answers on the
 * opponent's turn can be checked, unlike {@code PlanTurns}, whose opponent passes).
 */
final class BothSides {

    static final int MOKEY = 27288416, GEMINI = 69140098, BLUE_EYES = 89631139;

    private BothSides() {}

    /**
     * One side's set-up: its starting board (hand included), deck, LP, game plan (or null) and Extra Deck (YGO-220). The
     * bot's side's {@code ruleset} is the duel's (null: the default).
     */
    record Side(List<BoardCard> board, List<Integer> deck, int lp, String plan, List<Integer> extra, DuelSpec.Ruleset ruleset) {
        Side(List<BoardCard> board) {
            this(board, BothSides.deck(MOKEY), 8000, null, List.of(), null);
        }

        Side withDeck(Integer... first) {
            return new Side(board, BothSides.deck(MOKEY, first), lp, plan, extra, ruleset);
        }

        Side withFiller(int filler) {
            List<Integer> d = new ArrayList<>(deck);
            d.replaceAll(c -> c == MOKEY ? filler : c);
            return new Side(board, d, lp, plan, extra, ruleset);
        }

        Side withLp(int lp) {
            return new Side(board, deck, lp, plan, extra, ruleset);
        }

        Side withPlan(String plan) {
            return new Side(board, deck, lp, plan, extra, ruleset);
        }

        Side withExtra(Integer... cards) {
            return new Side(board, deck, lp, plan, List.of(cards), ruleset);
        }

        /** Master Rule 3, the March 2017 league's: Pendulum Zones of their own. */
        Side masterRule3() {
            return new Side(board, deck, lp, plan, extra, DuelSpec.Ruleset.MR3);
        }
    }

    /** What happened: every message, and the bot's side and the opponent's at the end. */
    record Duel(List<Message> messages, int seat, Board.Side me, Board.Side them, int myLp, int theirLp) {
        /** The bot's activations, in order. */
        List<Integer> chained() {
            return messages.stream().filter(m -> m instanceof Message.Chaining c && c.player() == seat)
                    .map(m -> ((Message.Chaining) m).card().code()).toList();
        }

        /** The bot's summons (Normal, Tribute and Special), in order. */
        List<Integer> summoned() {
            return messages.stream().filter(m -> m instanceof Message.Summoning s && s.card().controller() == seat)
                    .map(m -> ((Message.Summoning) m).card().code()).toList();
        }

        List<Integer> field() {
            return me.fieldMonsters().map(Board.Card::code).toList();
        }

        List<Integer> theirField() {
            return them.fieldMonsters().map(Board.Card::code).toList();
        }

        List<Integer> theirGrave() {
            return them.graveyard().stream().map(Board.Card::code).toList();
        }

        Board.Card onField(int code) {
            return me.fieldMonsters().filter(c -> c.code() == code).findFirst().orElse(null);
        }
    }

    /**
     * Plays from the start until {@code turns} have ended. {@code botFirst}: the bot takes turn 1 (and the opponent turn
     * 2); else the opponent goes first.
     */
    static Duel play(Side bot, Side opponent, boolean botFirst, int turns) {
        return play(bot, opponent, botFirst, turns, false);
    }

    /** {@link #play}, each bot told both decklists first as in a real duel ({@link Bot#knowDeck(Bot, DuelSpec, int)}). */
    static Duel play(Side bot, Side opponent, boolean botFirst, int turns, boolean knowDecks) {
        Player p0 = new Player(DuelSpec.Controller.BOT, null, new Deck(bot.deck(), extra(bot)), bot.lp(), 0, null, null, bot.board(), bot.plan());
        Player p1 = new Player(DuelSpec.Controller.BOT, null, new Deck(opponent.deck(), extra(opponent)), opponent.lp(), 0, null, null,
                opponent.board(), opponent.plan());
        DuelSpec.Rules rules = bot.ruleset() == null ? null : new DuelSpec.Rules(bot.ruleset(), null, null, null);
        DuelSpec spec = new DuelSpec(7L, rules, List.of(p0, p1), botFirst ? 0 : 1);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            Bot[] bots = {Bots.create(null, bot.plan(), 1, TestEngine.cards()), Bots.create(null, opponent.plan(), 2, TestEngine.cards())};
            if (knowDecks) for (int p = 0; p < 2; p++) Bot.knowDeck(bots[p], spec, p);
            List<Message> all = new ArrayList<>(duel.advance());
            int n = 0;
            while (!duel.finished() && duel.turn() <= turns && n++ < 1000) {
                Prompt p = duel.prompt().orElseThrow();
                all.addAll(duel.answer(bots[duel.playerAt(p.player())].answer(p, duel.board(p.player()))));
            }
            Board b = duel.board(duel.seatOf(0));
            return new Duel(all, duel.seatOf(0), b.me(), b.opponent(), b.myLp(), b.opponentLp());
        }
    }

    private static List<Integer> extra(Side side) {
        return side.extra().isEmpty() ? null : side.extra();
    }

    static BoardCard hand(int code) {
        return new BoardCard(code, Zone.HAND, null, null, null);
    }

    static BoardCard grave(int code) {
        return new BoardCard(code, Zone.GRAVEYARD, null, null, null);
    }

    static BoardCard monster(int code, int zone) {
        return new BoardCard(code, Zone.MONSTER, zone, null, null);
    }

    static BoardCard defense(int code, int zone) {
        return new BoardCard(code, Zone.MONSTER, zone, null, true);
    }

    static BoardCard setMonster(int code, int zone) {
        return new BoardCard(code, Zone.MONSTER, zone, true, true);
    }

    static BoardCard set(int code, int zone) {
        return new BoardCard(code, Zone.SPELL_TRAP, zone, true, null);
    }

    /** A Deck with {@code first} on top, filled up to 40 with {@code filler}. */
    static List<Integer> deck(int filler, Integer... first) {
        List<Integer> d = new ArrayList<>(List.of(first));
        while (d.size() < 40) d.add(filler);
        return d;
    }
}
