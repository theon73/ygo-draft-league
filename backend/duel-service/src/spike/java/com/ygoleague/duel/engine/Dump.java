package com.ygoleague.duel.engine;

import com.ygoleague.duel.bot.RandomBot;

import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;

/** Debug: prints the messages of one duel's first steps. Usage: {@code Dump [steps]}. */
public final class Dump {
    public static void main(String[] args) throws Exception {
        boolean mac = System.getProperty("os.name").toLowerCase().contains("mac");
        Ocg ocg = new Ocg(Path.of("build/native", mac ? "libocgcore.dylib" : "libocgcore.so").toAbsolutePath());
        CardDb db = new CardDb(CardDb.standard(Path.of("vendor/BabelCDB")));
        Scripts scripts = new Scripts(Path.of("vendor/CardScripts"));
        Spike.Deck a = Spike.Deck.read(Path.of("src/spike/decks/gauntlet-player-19.ydk")), b = Spike.Deck.read(Path.of("src/spike/decks/gauntlet-player-20.ydk"));
        RandomBot bot = new RandomBot(1, SpikeCards.of(db));
        int limit = Integer.parseInt(args.length > 0 ? args[0] : "40");
        try (Duel d = new Duel(ocg, db, scripts, 7, Ocg.DUEL_MODE_MR5, 8000, a.main(), a.extra(), b.main(), b.extra())) {
            d.start();
            for (int step = 0; step < limit; step++) {
                int status = d.process();
                Duel.Message prompt = null;
                for (Duel.Message m : d.messages()) {
                    byte[] body = new byte[m.body().remaining()];
                    m.body().duplicate().get(body);
                    System.out.printf("  msg %3d %s%n", m.type(), HexFormat.of().formatHex(body, 0, Math.min(body.length, 40)));
                    if (MessageParser.isPrompt(m.type())) prompt = m;
                }
                System.out.println("status " + status + " errors " + d.errors);
                if (status == Ocg.STATUS_END) break;
                if (status == Ocg.STATUS_AWAITING && prompt != null) {
                    byte[] ans = bot.answer((Message.Prompt) MessageParser.parse(prompt.type(), prompt.body()), null);
                    System.out.println("  -> " + HexFormat.of().formatHex(ans));
                    d.respond(ans);
                }
            }
        }
    }
}
