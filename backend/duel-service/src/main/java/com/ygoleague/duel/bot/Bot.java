package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;

/**
 * Answers one player's prompts: a bot. It sees what its seat may see ({@link Board}) and must answer every prompt
 * type, encoded with {@link com.ygoleague.duel.engine.Answers}.
 * <p>
 * Bots are deterministic: any randomness comes from the seed they were made with, so a duel replays exactly. A bot
 * belongs to one seat of one duel, and may keep state between prompts.
 * <p>
 * The levels (docs/duel-sim-plan.md, "Bots"): {@link RandomBot} is level 0, {@link GenericBot} level 1, the
 * fallback under everything smarter. Smarter knowledge (per-card rules, an NPC's deck plan) comes as {@link Layer}s
 * over it ({@link LayeredBot}).
 */
public interface Bot {

    byte[] answer(Prompt prompt, Board board);
}
