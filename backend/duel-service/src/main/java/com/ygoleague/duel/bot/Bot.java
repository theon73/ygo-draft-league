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

    /**
     * The bot's own Main Deck as it was built, before the duel starts (YGO-185): a player knows their decklist, never
     * its order. Bots that don't use it ignore it; wrappers hand it to the bot they wrap.
     */
    default void knowDeck(java.util.List<Integer> main) {}

    /**
     * The opponent's Main Deck as they entered the duel (YGO-261; Theo, 2026-12-26): what a player who knows the format
     * would expect from it, e.g. what Pyramid Turtle can bring out. Never its order, nor which cards are in hand.
     */
    default void knowOpponentDeck(java.util.List<Integer> main) {}

    /** {@link #knowDeck} and {@link #knowOpponentDeck} from a spec's players, for those with a deck. */
    static void knowDeck(Bot bot, com.ygoleague.duel.api.DuelSpec spec, int player) {
        var deck = spec.players().get(player).deck();
        if (deck != null && deck.main() != null) bot.knowDeck(deck.main());
        if (spec.players().size() == 2) {
            var theirs = spec.players().get(1 - player).deck();
            if (theirs != null && theirs.main() != null) bot.knowOpponentDeck(theirs.main());
        }
    }
}
