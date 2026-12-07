package com.ygoleague.duel.session;

import com.ygoleague.duel.engine.DuelEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * The engine, loaded at the first duel (a second or two: card data and the native core) or at startup with
 * {@code app.engine.preload}. Lazy so the service starts, and answers its health check, without the native core.
 */
@Component
public class EngineHolder {

    private static final Logger log = LoggerFactory.getLogger(EngineHolder.class);

    private final Path library, vendor;
    private final boolean preload;
    private volatile DuelEngine engine;

    public EngineHolder(@Value("${app.engine.library}") String library, @Value("${app.engine.vendor}") String vendor,
                        @Value("${app.engine.preload}") boolean preload) {
        String lib = library.isBlank()
                ? "build/native/" + (System.getProperty("os.name").toLowerCase().contains("mac") ? "libocgcore.dylib" : "libocgcore.so")
                : library;
        this.library = Path.of(lib);
        this.vendor = Path.of(vendor);
        this.preload = preload;
    }

    public DuelEngine get() {
        DuelEngine e = engine;
        if (e == null) {
            synchronized (this) {
                if (engine == null) {
                    long start = System.currentTimeMillis();
                    engine = DuelEngine.load(library, vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
                    log.info("Duel engine loaded from {} in {} ms", library, System.currentTimeMillis() - start);
                }
                e = engine;
            }
        }
        return e;
    }

    @EventListener(ApplicationReadyEvent.class)
    void preload() {
        if (preload) get();
    }
}
