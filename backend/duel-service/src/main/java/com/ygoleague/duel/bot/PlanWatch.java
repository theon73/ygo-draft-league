package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A deck's game plan, watched (YGO-234, the learned search): it answers exactly as the plan does, and remembers what
 * the plan decided at the last Main Phase prompt, so the search can tell which of its candidates break a plan rule.
 * Plan rules are weighted, not hard (Theo, design doc "Rules, deck plans and the search: who decides"): a candidate
 * that breaks one must beat the rules' pick by the wider plan margin.
 * <p>
 * A plan decides a Main Phase prompt in one of three ways:
 * <ul>
 *   <li>it passes (empty): no plan rule applies, nothing breaks one;</li>
 *   <li>it narrows (asks the bots below the same prompt without some options, {@link Narrow}): the options it took
 *       away break it;</li>
 *   <li>it picks: every other option breaks it. Asking the bots below the full prompt and returning their answer
 *       unchanged is passing, not picking.</li>
 * </ul>
 */
final class PlanWatch implements Layer {

    private final Layer plan;
    /** At the last Main Phase prompt: the plan's own pick, or null. */
    private byte[] picked;
    /** At the last Main Phase prompt: the options the plan left when it narrowed, or null. */
    private Set<String> allowed;

    PlanWatch(Layer plan) {
        this.plan = plan;
    }

    @Override
    public Optional<byte[]> answer(Prompt prompt, Board board, Bot below) {
        if (!(prompt instanceof SelectIdleCmd m)) return plan.answer(prompt, board, below);
        picked = null;
        allowed = null;
        SelectIdleCmd[] asked = {null};
        byte[][] belowSaid = {null};
        Bot spy = (p, b) -> {
            byte[] a = below.answer(p, b);
            if (p instanceof SelectIdleCmd n && asked[0] == null) {
                asked[0] = n;
                belowSaid[0] = a;
            }
            return a;
        };
        Optional<byte[]> out = plan.answer(m, board, spy);
        if (out.isEmpty()) return out;
        Set<String> full = Set.copyOf(keys(m));
        if (asked[0] != null && !Set.copyOf(keys(asked[0])).equals(full)) {
            allowed = Set.copyOf(keys(asked[0]));
        } else if (asked[0] == null || !Arrays.equals(out.get(), belowSaid[0])) {
            picked = out.get();
        }
        return out;
    }

    /** Whether answering {@code m} (the last Main Phase prompt the plan saw) with {@code option} breaks a plan rule. */
    boolean breaks(SelectIdleCmd m, byte[] option) {
        if (picked != null) return !Arrays.equals(picked, option);
        if (allowed != null) return !allowed.contains(key(m, option));
        return false;
    }

    /** Each option of a Main Phase prompt as a key that names its card, not its place in the lists. */
    static List<String> keys(SelectIdleCmd m) {
        return SearchBot.options(m).stream().map(o -> key(m, o)).toList();
    }

    static String key(SelectIdleCmd m, byte[] option) {
        int v = java.nio.ByteBuffer.wrap(option).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(), t = v & 0xffff, i = v >>> 16;
        return switch (t) {
            case SearchBot.SUMMON -> "summon " + m.summonable().get(i);
            case SearchBot.SPECIAL_SUMMON -> "special " + m.specialSummonable().get(i);
            case SearchBot.REPOSITION -> "reposition " + m.repositionable().get(i);
            case SearchBot.SET_MONSTER -> "set " + m.monsterSettable().get(i);
            case SearchBot.SET_SPELL -> "set-spell " + m.spellSettable().get(i);
            case SearchBot.ACTIVATE -> "activate " + m.activatable().get(i);
            default -> "cmd " + t;
        };
    }
}
