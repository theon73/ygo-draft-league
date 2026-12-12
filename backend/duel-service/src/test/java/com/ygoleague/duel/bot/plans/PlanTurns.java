package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.TestEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One turn of a game plan in the real engine (YGO-158, after {@link DemisePlanEngineTest}): the plan's bot on player 0,
 * an opponent that does nothing going first, so the plan's turn is turn 2 on the board as set up (no draw for the
 * plan's player).
 */
final class PlanTurns {

    static final int MOKEY = 27288416, GEMINI = 69140098, MIRROR_FORCE = 44095762, BLUE_EYES = 89631139,
            BLUE_EYES_ULTIMATE = 23995346;

    private PlanTurns() {}

    /** What happened on the plan's turn: every message, and its side and the opponent's at the end. */
    record Turn(List<Message> messages, int seat, Board.Side me, Board.Side them, int theirLp) {
        /** The plan's activations, in order. */
        List<Integer> chained() {
            return messages.stream().filter(m -> m instanceof Message.Chaining c && c.player() == seat)
                    .map(m -> ((Message.Chaining) m).card().code()).toList();
        }

        /** The plan's summons (Normal, Tribute and Special), in order. */
        List<Integer> summoned() {
            return messages.stream().filter(m -> m instanceof Message.Summoning s && s.card().controller() == seat)
                    .map(m -> ((Message.Summoning) m).card().code()).toList();
        }

        List<Integer> grave() {
            return me.graveyard().stream().map(Board.Card::code).toList();
        }

        List<Integer> hand() {
            return me.hand().stream().map(Board.Card::code).toList();
        }

        List<Integer> field() {
            return me.fieldMonsters().map(Board.Card::code).toList();
        }

        Board.Card onField(int code) {
            return me.fieldMonsters().filter(c -> c.code() == code).findFirst().orElse(null);
        }
    }

    static Turn play(String plan, List<BoardCard> mine, List<Integer> deck, List<BoardCard> theirs) {
        return play(plan, mine, deck, null, theirs, null);
    }

    /** {@link #play(String, List, List, List)} with an Extra Deck for the plan's side and the opponent's LP (null: 8000). */
    static Turn play(String plan, List<BoardCard> mine, List<Integer> deck, List<Integer> extra, List<BoardCard> theirs, Integer theirLp) {
        Player me = new Player(DuelSpec.Controller.BOT, null, new Deck(deck, extra), null, 0, 0, null, mine, plan);
        Player them = new Player(DuelSpec.Controller.BOT, Bots.PASSIVE, new Deck(Collections.nCopies(40, MOKEY), null), theirLp, 0, 0, null, theirs);
        DuelSpec spec = new DuelSpec(7L, null, List.of(me, them), 1);
        try (EngineDuel duel = TestEngine.get().start(spec)) {
            Bot[] bots = {Bots.create(null, plan, 1, TestEngine.cards()), Bots.create(Bots.PASSIVE, null, 2, TestEngine.cards())};
            List<Message> all = new ArrayList<>(duel.advance());
            int n = 0;
            while (!duel.finished() && duel.turn() <= 2 && n++ < 500) {
                Prompt p = duel.prompt().orElseThrow();
                int player = duel.playerAt(p.player());
                List<Message> out = duel.answer(bots[player].answer(p, duel.board(p.player())));
                if (duel.turn() == 2 || out.stream().anyMatch(m -> m instanceof Message.NewTurn)) all.addAll(out);
            }
            Board b = duel.board(duel.seatOf(0));
            return new Turn(all, duel.seatOf(0), b.me(), b.opponent(), b.opponentLp());
        }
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

    /** A monster Set face-down. */
    static BoardCard setMonster(int code, int zone) {
        return new BoardCard(code, Zone.MONSTER, zone, true, true);
    }

    static BoardCard set(int code, int zone) {
        return new BoardCard(code, Zone.SPELL_TRAP, zone, true, null);
    }

    static BoardCard faceUp(int code, int zone) {
        return new BoardCard(code, Zone.SPELL_TRAP, zone, false, null);
    }

    /** A Deck with {@code first} on top, filled up to 40 with {@code filler}. */
    static List<Integer> deck(int filler, Integer... first) {
        List<Integer> d = new ArrayList<>(List.of(first));
        while (d.size() < 40) d.add(filler);
        return d;
    }
}
