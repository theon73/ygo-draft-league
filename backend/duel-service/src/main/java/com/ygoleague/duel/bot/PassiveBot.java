package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.*;

/**
 * The opponent of a hand-test duel (YGO-137, Theo): it does nothing and lets you play. It ends every turn and phase,
 * never chains, says no to every optional prompt and picks the first option. Where the rules make it choose (a card for
 * your effect, a position, a zone), it gives a legal answer ({@link RandomBot}'s, from its seed), so the duel goes on.
 * <p>
 * A hand test gives it no cards (no deck, no hand, no draws), so those forced choices are rare.
 */
public final class PassiveBot implements Bot {

    private final RandomBot forced;

    public PassiveBot(long seed, Cards cards) {
        this.forced = new RandomBot(seed, cards);
    }

    @Override
    public byte[] answer(Prompt p, Board board) {
        return switch (p) {
            case SelectIdleCmd m -> m.canEnd() ? Answers.command(7, 0) : m.canBattle() ? Answers.command(6, 0) : forced.answer(p, board);
            case SelectBattleCmd m -> m.canEnd() ? Answers.command(3, 0) : m.canMain2() ? Answers.command(2, 0) : forced.answer(p, board);
            case SelectChain m -> m.forced() && !m.chains().isEmpty() ? Answers.index(0) : Answers.none();
            case SelectEffectYesNo m -> Answers.yesNo(false);
            case SelectYesNo m -> Answers.yesNo(false);
            case SelectOption m -> Answers.index(0);
            case SelectCard m -> m.cancelable() && m.min() == 0 ? Answers.none() : forced.answer(p, board);
            case SelectUnselectCard m -> m.finishable() || m.cancelable() ? Answers.none() : forced.answer(p, board);
            default -> forced.answer(p, board);
        };
    }
}
