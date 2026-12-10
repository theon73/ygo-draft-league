package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;

import java.util.Optional;

/**
 * Knowledge that answers only the prompts it knows about, over a bot that answers everything ({@link LayeredBot}):
 * a card's own rule ("Dark Hole only when behind on board"), or a deck's game plan (YGO-152). Empty means "not mine,
 * ask the next one".
 * <p>
 * {@code below} is the rest of the stack: a layer may also answer by asking it a narrower question, the same prompt
 * without the options the layer forbids ({@link Narrow}), and returning its answer.
 */
public interface Layer {

    Optional<byte[]> answer(Prompt prompt, Board board, Bot below);
}
