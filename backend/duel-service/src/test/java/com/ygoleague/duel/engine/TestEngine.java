package com.ygoleague.duel.engine;

import com.ygoleague.duel.bot.Cards;

import java.nio.file.Path;

/** The one engine the engine tests share (loading the card data takes a second); paths come from Gradle's engineTest. */
public final class TestEngine {

    private static DuelEngine engine;

    private TestEngine() {}

    public static synchronized DuelEngine get() {
        if (engine == null) engine = DuelEngine.load(Path.of(property("duel.engine.library")),
                vendor().resolve("BabelCDB"), vendor().resolve("CardScripts"));
        return engine;
    }

    /** The card lookups bots need, from the shared engine. */
    public static Cards cards() {
        return Cards.of(get());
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
