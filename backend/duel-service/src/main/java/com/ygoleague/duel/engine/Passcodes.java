package com.ygoleague.duel.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Translates the catalog's passcodes (YGOPRODeck, what the league app sends) into the engine's card codes (BabelCDB).
 * They're the same number except for a few prize and promo cards, listed in {@code engine/passcodes.tsv}.
 */
final class Passcodes {

    private final Map<Integer, Integer> engineByCatalog, catalogByEngine = new HashMap<>();

    private Passcodes(Map<Integer, Integer> engineByCatalog) {
        this.engineByCatalog = engineByCatalog;
        engineByCatalog.forEach((catalog, engine) -> catalogByEngine.put(engine, catalog));
    }

    static Passcodes load() {
        Map<Integer, Integer> map = new HashMap<>();
        try (InputStream in = Passcodes.class.getResourceAsStream("/engine/passcodes.tsv")) {
            if (in == null) throw new IllegalStateException("engine/passcodes.tsv is missing");
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] f = line.split("\t");
                if (map.put(Integer.parseInt(f[0].strip()), Integer.parseInt(f[1].strip())) != null)
                    throw new IllegalStateException("engine/passcodes.tsv lists " + f[0] + " twice");
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return new Passcodes(Map.copyOf(map));
    }

    int engineCode(int catalogPasscode) {
        return engineByCatalog.getOrDefault(catalogPasscode, catalogPasscode);
    }

    /** The other way: what the league app calls a card the engine names. */
    int catalogCode(int engineCode) {
        return catalogByEngine.getOrDefault(engineCode, engineCode);
    }
}
