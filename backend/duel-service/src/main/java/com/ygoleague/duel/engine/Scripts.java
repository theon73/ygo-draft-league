package com.ygoleague.duel.engine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds the Lua scripts the core asks for by name ({@code c89631139.lua}, {@code utility.lua}, …) in a CardScripts
 * checkout, the way EDOPro does: the root for shared scripts, then the folders that hold card scripts.
 * <p>
 * Our own copies in the classpath's {@code card-scripts/} come first (YGO-168): fixes for scripts that crash the core,
 * each with a header saying what changed and when to drop it. They ship in the jar, so production gets them too.
 */
final class Scripts {

    static final String OVERRIDES = "/card-scripts/";
    private static final List<String> FOLDERS = List.of("", "official", "pre-release", "unofficial", "goat", "pre-errata", "skill");

    private final Path root;
    private final Map<String, Optional<byte[]>> cache = new ConcurrentHashMap<>();

    Scripts(Path root) {
        if (!Files.isDirectory(root)) throw new IllegalArgumentException("no CardScripts at " + root);
        this.root = root;
    }

    Optional<byte[]> read(String name) {
        // The core may ask for "./script/c123.lua"-style paths in old scripts; only the file name matters here.
        String file = name.substring(name.lastIndexOf('/') + 1);
        return cache.computeIfAbsent(file, f -> {
            try (java.io.InputStream own = Scripts.class.getResourceAsStream(OVERRIDES + f)) {
                if (own != null) return Optional.of(own.readAllBytes());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            for (String folder : FOLDERS) {
                Path p = folder.isEmpty() ? root.resolve(f) : root.resolve(folder).resolve(f);
                if (Files.isRegularFile(p)) {
                    try {
                        return Optional.of(Files.readAllBytes(p));
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            return Optional.empty();
        });
    }

    boolean hasCardScript(int code) {
        return read("c" + code + ".lua").isPresent();
    }
}
