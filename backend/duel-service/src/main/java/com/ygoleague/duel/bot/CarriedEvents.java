package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectChain;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the summons and attacks a bot is answering in front of it (YGO-162). {@link Board#recent()} is what happened
 * since the seat last answered, and the core asks "respond?" at moments where the bot has nothing to chain: after a
 * Normal or Tribute Summon it first opens the window for negating the summon, and only then the one for Trap Hole; an
 * attack passes through several damage-step windows before Rope of Life's. Passing on those empty windows cleared the
 * summon or the attack, so the bot then saw its Trap Hole offered with nothing summoned (Theo: no Trap Hole on Vanity's
 * Fiend, no Bottomless Trap Hole on Mobius).
 * <p>
 * The bot below still answers every prompt and sees every message once, as before; this only repeats the turn's
 * {@link Message.Summoning}s and {@link Message.Attack}s from its empty windows at the front of the next prompt that
 * offers it a choice. Both are idempotent for the bot's memory (sets and flags), and they never outlive the turn.
 */
final class CarriedEvents implements Bot {

    private final Bot bot;
    private final List<Message> carried = new ArrayList<>();
    private int turn = -1;

    CarriedEvents(Bot bot) {
        this.bot = bot;
    }

    @Override
    public void knowDeck(List<Integer> main) {
        bot.knowDeck(main);
    }

    @Override
    public void knowOpponentDeck(List<Integer> main) {
        bot.knowOpponentDeck(main);
    }

    @Override
    public byte[] answer(Prompt prompt, Board board) {
        if (board.turn() != turn) {
            turn = board.turn();
            carried.clear();
        }
        boolean empty = prompt instanceof SelectChain c && c.chains().isEmpty();
        Board shown = carried.isEmpty() || empty ? board : withEarlier(board, carried);
        if (empty) {
            for (Message m : board.recent())
                if (m instanceof Message.Summoning || m instanceof Message.Attack) carried.add(m);
        } else {
            carried.clear();
        }
        return bot.answer(prompt, shown);
    }

    /** The board with {@code earlier} before what it says just happened. */
    static Board withEarlier(Board board, List<Message> earlier) {
        List<Message> recent = new ArrayList<>(earlier);
        recent.addAll(board.recent());
        return new Board(board.seat(), board.turnPlayer(), board.phase(), board.turn(), board.lp(), board.me(),
                board.opponent(), board.chain(), recent);
    }
}
