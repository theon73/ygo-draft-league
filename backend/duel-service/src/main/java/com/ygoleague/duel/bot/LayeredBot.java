package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;

import java.util.List;
import java.util.Optional;

/**
 * Layers asked in order, most specific first (an NPC's plan, then card rules), and a bot that answers whatever none
 * of them do (normally {@link GenericBot}).
 * <p>
 * The fallback only sees the prompts it answers, so its own per-turn bookkeeping (how often it activated a card)
 * misses what the layers did; layers that take over a whole decision (a main phase) should answer all of it.
 */
public final class LayeredBot implements Bot {

    private final List<Layer> layers;
    private final Bot fallback;

    public LayeredBot(List<Layer> layers, Bot fallback) {
        this.layers = List.copyOf(layers);
        this.fallback = fallback;
    }

    @Override
    public byte[] answer(Prompt prompt, Board board) {
        for (Layer layer : layers) {
            Optional<byte[]> a = layer.answer(prompt, board);
            if (a.isPresent()) return a.get();
        }
        return fallback.answer(prompt, board);
    }
}
