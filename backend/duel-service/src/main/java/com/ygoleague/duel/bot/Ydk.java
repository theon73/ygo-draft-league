package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Reads a {@code .ydk} deck file (EDOPro, Dueling Nexus): passcodes under {@code #main} and {@code #extra}; the side deck is ignored. */
public final class Ydk {

    private Ydk() {}

    public static DuelSpec.Deck read(Path file) throws IOException {
        return parse(Files.readAllLines(file));
    }

    public static DuelSpec.Deck parse(List<String> lines) {
        List<Integer> main = new ArrayList<>(), extra = new ArrayList<>();
        List<Integer> into = null;
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty()) continue;
            if (line.startsWith("#main")) into = main;
            else if (line.startsWith("#extra")) into = extra;
            else if (line.startsWith("!side")) into = null;
            else if (!line.startsWith("#") && into != null) into.add(Integer.parseInt(line));
        }
        return new DuelSpec.Deck(main, extra);
    }
}
