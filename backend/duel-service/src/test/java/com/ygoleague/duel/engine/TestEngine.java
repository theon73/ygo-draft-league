package com.ygoleague.duel.engine;

import java.nio.file.Path;

/** The one engine the engine tests share (loading the card data takes a second); paths come from Gradle's engineTest. */
final class TestEngine {

    private static DuelEngine engine;
    private static CardDb db;

    private TestEngine() {}

    static synchronized DuelEngine get() {
        if (engine == null) engine = DuelEngine.load(Path.of(property("duel.engine.library")),
                vendor().resolve("BabelCDB"), vendor().resolve("CardScripts"));
        return engine;
    }

    /** The card data on its own, for bots that need it (RandomPlayer declares card names from it). */
    static synchronized CardDb cards() throws Exception {
        if (db == null) db = new CardDb(CardDb.standard(vendor().resolve("BabelCDB")));
        return db;
    }

    private static Path vendor() {
        return Path.of(property("duel.engine.vendor"));
    }

    private static String property(String name) {
        String value = System.getProperty(name);
        if (value == null) throw new IllegalStateException(name + " is not set: run engine tests with ./gradlew :duel-service:engineTest");
        return value;
    }
}
