package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec.Deck;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Random decks from a card pool (a {@code pools/*.tsv}: passcode, kind, name): 40 Main Deck cards drawn with
 * replacement and 15 Fusions. Stand-ins for drafted decks: every kind of card and prompt, no synergy. Used by the
 * engine tests and the branch-point test (YGO-167).
 */
public record PoolDecks(List<Integer> main, List<Integer> extra) {

    public static PoolDecks read(Path tsv) throws IOException {
        List<Integer> main = new ArrayList<>(), extra = new ArrayList<>();
        for (String line : Files.readAllLines(tsv)) {
            String[] f = line.split("\t");
            (f[1].equals("fusion") ? extra : main).add(Integer.parseInt(f[0]));
        }
        return new PoolDecks(List.copyOf(main), List.copyOf(extra));
    }

    public Deck random(Random rng) {
        List<Integer> m = new ArrayList<>();
        for (int i = 0; i < 40; i++) m.add(main.get(rng.nextInt(main.size())));
        List<Integer> e = new ArrayList<>(extra);
        Collections.shuffle(e, rng);
        return new Deck(m, e.subList(0, Math.min(15, e.size())));
    }
}
