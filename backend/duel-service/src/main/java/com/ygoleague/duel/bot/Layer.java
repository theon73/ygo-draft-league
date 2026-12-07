package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;

import java.util.Optional;

/**
 * Knowledge that answers only the prompts it knows about, over a bot that answers everything ({@link LayeredBot}):
 * a card's own rule ("Dark Hole only when behind on board"), or an NPC's deck plan. Empty means "not mine, ask the
 * next one".
 */
public interface Layer {

    Optional<byte[]> answer(Prompt prompt, Board board);
}
