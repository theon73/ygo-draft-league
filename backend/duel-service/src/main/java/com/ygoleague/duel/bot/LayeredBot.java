package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;

import java.util.List;
import java.util.Optional;

/**
 * Layers asked in order, most specific first (a deck's game plan, YGO-152), and a bot that answers whatever none of
 * them do (normally {@link GenericBot}). Each layer is given the rest of the stack, to answer by asking it a narrower
 * question ({@link Layer}).
 * <p>
 * The fallback only sees the prompts it answers, so its own per-turn bookkeeping (how often it activated a card)
 * misses what the layers did; a layer that starts something (an activation) should answer what follows from it (the
 * card the effect picks).
 */
public final class LayeredBot implements Bot {

    private final List<Layer> layers;
    private final Bot fallback;

    public LayeredBot(List<Layer> layers, Bot fallback) {
        this.layers = List.copyOf(layers);
        this.fallback = fallback;
    }

    @Override
    public void knowDeck(java.util.List<Integer> main) {
        fallback.knowDeck(main);
    }

    @Override
    public void knowOpponentDeck(java.util.List<Integer> main) {
        fallback.knowOpponentDeck(main);
    }

    @Override
    public byte[] answer(Prompt prompt, Board board) {
        return answer(0, prompt, board);
    }

    private byte[] answer(int from, Prompt prompt, Board board) {
        if (from == layers.size()) return fallback.answer(prompt, board);
        Bot below = (p, b) -> answer(from + 1, p, b);
        Optional<byte[]> a = layers.get(from).answer(prompt, board, below);
        return a.orElseGet(() -> below.answer(prompt, board));
    }
}
