package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.Attacker;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.SelectBattleCmd;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.function.Predicate;

/**
 * Asks the bot below a {@link Layer} the same question without some options (YGO-152: a game plan's "don't Set Karma
 * Cut with fewer than 2 cards in hand"), and turns its answer back into one for the full prompt: commands and chain
 * answers are indices into the prompt's lists, so they're mapped back to the same card.
 */
public final class Narrow {

    private Narrow() {}

    /** The idle command without the cards {@code banned} rejects (in every list) and activations {@code bannedEffect} rejects. */
    public static byte[] idle(SelectIdleCmd m, Board board, Bot below, Predicate<CardRef> banned, Predicate<Activatable> bannedEffect) {
        List<List<?>> full = List.of(m.summonable(), m.specialSummonable(), m.repositionable(), m.monsterSettable(), m.spellSettable(), m.activatable());
        SelectIdleCmd narrow = new SelectIdleCmd(m.player(), keep(m.summonable(), banned), keep(m.specialSummonable(), banned),
                keep(m.repositionable(), banned), keep(m.monsterSettable(), banned), keep(m.spellSettable(), banned),
                m.activatable().stream().filter(a -> !banned.test(a.card()) && !bannedEffect.test(a)).toList(),
                m.canBattle(), m.canEnd(), m.canShuffle());
        List<List<?>> shown = List.of(narrow.summonable(), narrow.specialSummonable(), narrow.repositionable(), narrow.monsterSettable(),
                narrow.spellSettable(), narrow.activatable());
        return command(below.answer(narrow, board), full, shown);
    }

    /** The battle command without the activations {@code bannedEffect} rejects and the attackers {@code bannedAttacker} rejects. */
    public static byte[] battle(SelectBattleCmd m, Board board, Bot below, Predicate<Activatable> bannedEffect, Predicate<Attacker> bannedAttacker) {
        SelectBattleCmd narrow = new SelectBattleCmd(m.player(), m.activatable().stream().filter(a -> !bannedEffect.test(a)).toList(),
                m.attackers().stream().filter(a -> !bannedAttacker.test(a)).toList(), m.canMain2(), m.canEnd());
        return command(below.answer(narrow, board), List.of(m.activatable(), m.attackers()), List.of(narrow.activatable(), narrow.attackers()));
    }

    /** The chain prompt without the activations {@code banned} rejects. A forced chain is passed on whole. */
    public static byte[] chain(SelectChain m, Board board, Bot below, Predicate<Activatable> banned) {
        if (m.forced()) return below.answer(m, board);
        List<Activatable> kept = m.chains().stream().filter(a -> !banned.test(a)).toList();
        SelectChain narrow = new SelectChain(m.player(), m.specialCount(), m.forced(), m.hintTiming(), m.opponentHintTiming(), kept);
        if (kept.isEmpty()) return Answers.none();
        int i = int32(below.answer(narrow, board));
        return i < 0 ? Answers.none() : Answers.index(m.chains().indexOf(kept.get(i)));
    }

    /**
     * The card pick without the options {@code banned} rejects (YGO-158: the Skill Drain plan's Gold Sarcophagus never
     * takes Heavy Storm while its Skill Drain is out). If that leaves too few to pick, the full prompt is passed on.
     */
    public static byte[] card(SelectCard m, Board board, Bot below, Predicate<CardRef> banned) {
        List<CardRef> kept = m.cards().stream().filter(r -> !banned.test(r)).toList();
        if (kept.size() < Math.max(m.min(), 1)) return below.answer(m, board);
        byte[] answer = below.answer(new SelectCard(m.player(), m.cancelable(), m.min(), m.max(), kept), board);
        if (answer.length < 8) return answer;   // cancelled
        ByteBuffer in = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN);
        in.getInt();
        int n = in.getInt();
        List<Integer> chosen = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) chosen.add(m.cards().indexOf(kept.get(in.getInt())));
        return Answers.cards(chosen);
    }

    private static <T> List<T> keep(List<T> refs, Predicate<CardRef> banned) {
        return refs.stream().filter(r -> !banned.test((CardRef) r)).toList();
    }

    /** A command (kind in the low 16 bits, index in the high ones) for the narrow lists, as one for the full ones. */
    private static byte[] command(byte[] answer, List<List<?>> full, List<List<?>> shown) {
        int v = int32(answer), kind = v & 0xffff, index = v >>> 16;
        if (kind >= shown.size()) return answer;   // to battle, end, shuffle: no list
        return Answers.command(kind, full.get(kind).indexOf(shown.get(kind).get(index)));
    }

    private static int int32(byte[] answer) {
        return ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }
}
