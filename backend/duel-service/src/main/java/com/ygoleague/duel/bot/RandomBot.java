package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.*;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Bot level 0: a random legal answer to every prompt the core can ask. Answer formats come from the core's
 * {@code playerop.cpp}; each answer passes the same checks the core makes, so a {@link Retry} means a bug here.
 * Slightly biased towards moving the duel on (attacking, ending phases) so random duels finish.
 * <p>
 * Its random draws are in a fixed order per prompt: changing that order changes every random duel's digest (the
 * spike's determinism check, {@code engineSpike}, prints it). It ignores the board.
 */
public final class RandomBot implements Bot {

    private static final int LOCATION_MZONE = 0x04, LOCATION_SZONE = 0x08;

    private final Random rng;
    private final Cards cards;

    /** {@code cards} is only asked which cards may be declared; it may be {@code null} if no prompt will ask. */
    public RandomBot(long seed, Cards cards) {
        this.rng = new Random(seed);
        this.cards = cards;
    }

    @Override
    public byte[] answer(Prompt p, Board board) {
        return switch (p) {
            case SelectBattleCmd m -> battle(m);
            case SelectIdleCmd m -> idle(m);
            case SelectEffectYesNo m -> Answers.yesNo(rng.nextInt(4) != 0);
            case SelectYesNo m -> Answers.yesNo(rng.nextInt(4) != 0);
            case SelectOption m -> Answers.index(rng.nextInt(m.options().size()));
            case SelectCard m -> selectCard(m);
            case SelectTribute m -> tribute(m);
            case SelectUnselectCard m -> unselect(m);
            case SelectChain m -> chain(m);
            case SelectPlace m -> place(m);
            case SelectPosition m -> position(m);
            case SelectCounter m -> counter(m);
            case SelectSum m -> sum(m);
            case SortCards m -> Answers.defaultOrder();
            case RockPaperScissors m -> Answers.index(1 + rng.nextInt(3));
            case AnnounceRace m -> Answers.race(randomBits(m.count(), m.available()));
            case AnnounceAttribute m -> Answers.attribute((int) randomBits(m.count(), Integer.toUnsignedLong(m.available())));
            case AnnounceCard m -> announceCard(m);
            case AnnounceNumber m -> Answers.index(rng.nextInt(m.options().size()));
        };
    }

    // ---- battle and main phase

    private byte[] battle(SelectBattleCmd m) {
        int attacks = m.attackers().size(), chains = m.activatable().size();
        List<int[]> options = new ArrayList<>();   // {t, s}
        for (int i = 0; i < attacks; i++) options.add(new int[]{1, i});
        if (attacks > 0) options.addAll(List.copyOf(options));   // attacking is twice as likely as anything else
        for (int i = 0; i < chains; i++) options.add(new int[]{0, i});
        if (m.canMain2()) options.add(new int[]{2, 0});
        if (m.canEnd()) options.add(new int[]{3, 0});
        int[] o = options.get(rng.nextInt(options.size()));
        return Answers.command(o[0], o[1]);
    }

    private byte[] idle(SelectIdleCmd m) {
        int[] counts = {m.summonable().size(), m.specialSummonable().size(), m.repositionable().size(),
                m.monsterSettable().size(), m.spellSettable().size(), m.activatable().size()};
        List<int[]> options = new ArrayList<>();
        for (int t = 0; t < 6; t++) for (int i = 0; i < counts[t]; i++) options.add(new int[]{t, i});
        // Moving on is as likely as one action, so a turn does a few things on average and always ends.
        if (m.canBattle()) options.add(new int[]{6, 0});
        if (m.canEnd()) options.add(new int[]{7, 0});
        int[] o = options.get(rng.nextInt(options.size()));
        return Answers.command(o[0], o[1]);
    }

    private byte[] chain(SelectChain m) {
        int count = m.chains().size();
        if (count == 0) return Answers.none();
        if (!m.forced() && rng.nextInt(2) == 0) return Answers.none();
        return Answers.index(rng.nextInt(count));
    }

    // ---- card selections

    private byte[] selectCard(SelectCard m) {
        int min = m.min(), max = m.max(), count = m.cards().size();
        if (m.cancelable() && min == 0 && rng.nextInt(4) == 0) return Answers.none();
        return Answers.cards(pick(count, Math.max(min, 1) + rng.nextInt(Math.max(1, max - Math.max(min, 1) + 1))));
    }

    private byte[] tribute(SelectTribute m) {
        int min = m.min(), max = m.max(), count = m.cards().size();
        int[] release = m.cards().stream().mapToInt(TributeCard::releaseParam).toArray();
        // The core checks: at most max cards, and their tribute values add up to at least min.
        for (int attempt = 0; attempt < 200; attempt++) {
            List<Integer> order = pick(count, count);
            List<Integer> chosen = new ArrayList<>();
            int total = 0;
            for (int i : order) {
                if (total >= min || chosen.size() >= max) break;
                chosen.add(i);
                total += release[i];
            }
            if (total >= min && chosen.size() <= max && !chosen.isEmpty()) return Answers.cards(chosen);
        }
        if (m.cancelable()) return Answers.none();
        throw new IllegalStateException("no legal tribute");
    }

    private byte[] unselect(SelectUnselectCard m) {
        int select = m.select().size(), unselect = m.unselect().size();
        // Finishing or cancelling when allowed; otherwise add a card. Never take a card back out, which could loop.
        if ((m.finishable() || m.cancelable()) && (select == 0 || rng.nextInt(3) == 0)) return Answers.none();
        return Answers.pickOne(select > 0 ? rng.nextInt(select) : select + rng.nextInt(unselect));
    }

    private byte[] counter(SelectCounter m) {
        int need = m.count(), count = m.cards().size();
        int[] has = m.cards().stream().mapToInt(CounterCard::counters).toArray();
        int[] take = new int[count];
        while (need > 0) {
            int i = rng.nextInt(count);
            if (take[i] < has[i]) {
                take[i]++;
                need--;
            }
        }
        return Answers.counters(take);
    }

    private byte[] sum(SelectSum m) {
        // Random orders of the cards, searched depth-first: hands are small, so this finds an answer.
        List<Integer> chosen = Sums.find(m, pick(m.cards().size(), m.cards().size()));
        if (chosen == null) throw new IllegalStateException("no legal sum for target=" + m.target());
        return Answers.cards(chosen);
    }

    // ---- zones, positions, declarations

    private byte[] place(SelectPlace m) {
        int player = m.player(), flag = m.blockedZones();
        List<byte[]> free = new ArrayList<>();
        for (int bit = 0; bit < 32; bit++) {
            if ((flag & (1 << bit)) != 0) continue;
            // Bits 0-6 own Monster Zones, 8-15 own Spell & Trap Zones (incl. Field and Pendulum), +16 for the opponent's.
            int local = bit % 16;
            if (local == 7) continue;
            boolean mine = bit < 16, mzone = local < 7;
            int seq = mzone ? local : local - 8;
            free.add(new byte[]{(byte) (mine ? player : 1 - player), (byte) (mzone ? LOCATION_MZONE : LOCATION_SZONE), (byte) seq});
        }
        Collections.shuffle(free, rng);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < m.count(); i++) out.writeBytes(free.get(i));
        return out.toByteArray();
    }

    private byte[] position(SelectPosition m) {
        List<Integer> options = new ArrayList<>();
        for (int p : new int[]{0x1, 0x2, 0x4, 0x8}) if ((m.positions() & p) != 0) options.add(p);
        return Answers.index(options.get(rng.nextInt(options.size())));
    }

    private long randomBits(int count, long available) {
        List<Long> bits = new ArrayList<>();
        for (int i = 0; i < 64; i++) if ((available & (1L << i)) != 0) bits.add(1L << i);
        Collections.shuffle(bits, rng);
        long chosen = 0;
        for (int i = 0; i < count; i++) chosen |= bits.get(i);
        return chosen;
    }

    private byte[] announceCard(AnnounceCard m) {
        List<Integer> ok = cards.declarable(m.opcodes());
        if (ok.isEmpty()) throw new IllegalStateException("no declarable card");
        return Answers.index(ok.get(rng.nextInt(ok.size())));
    }

    private List<Integer> pick(int n, int k) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < n; i++) all.add(i);
        Collections.shuffle(all, rng);
        return new ArrayList<>(all.subList(0, Math.min(k, n)));
    }
}
