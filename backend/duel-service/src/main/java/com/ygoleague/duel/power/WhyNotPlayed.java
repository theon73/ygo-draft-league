package com.ygoleague.duel.power;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.BotDuel;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.power.GauntletDecks.Kind;
import com.ygoleague.duel.power.GauntletDecks.Rated;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Why the cards the bots draw but hardly ever play aren't played (YGO-207). Each target card goes into Gauntlet-style
 * decks three times, and at every Main Phase prompt of its player the run notes whether it was in hand, whether the
 * engine offered it (to activate, summon, Set or Special Summon), whether the bot took it, and if not, why: the bot's
 * own reason for an activation it passed over ({@link com.ygoleague.duel.bot.GenericBot.Explain}), what it did
 * instead, and for a monster in hand the engine didn't offer, what was missing (Tributes, the turn's Normal Summon).
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:whyNotPlayed --args="from=pools/card-power-2008.csv
 * per=200 out=pools/why-not-played-2008.md"}: the targets are the card-power report's "drawn, hardly ever played"
 * cards (tier 2 and up, drawn in 200 duels or more, played in under a tenth), each in about {@code per} decks.
 * {@code cards=Name;Name} picks targets by name instead.
 */
public final class WhyNotPlayed {

    private static final int SUMMON = 0, SPECIAL_SUMMON = 1, REPOSITION = 2, SET_MONSTER = 3, SET_SPELL = 4, ACTIVATE = 5,
            TO_BATTLE = 6, END_TURN = 7;

    private WhyNotPlayed() {}

    /** One target card's counts over the duels it was in. */
    static final class Tally {
        final Rated card;
        int decks, inHandDuels, offeredDuels, playedDuels, handPrompts, offeredPrompts, playedPrompts;
        final Map<String, Integer> declined = new TreeMap<>(), instead = new TreeMap<>(), notOffered = new TreeMap<>();

        Tally(Rated card) {
            this.card = card;
        }

        synchronized void add(Tally t) {
            decks += t.decks;
            inHandDuels += t.inHandDuels;
            offeredDuels += t.offeredDuels;
            playedDuels += t.playedDuels;
            handPrompts += t.handPrompts;
            offeredPrompts += t.offeredPrompts;
            playedPrompts += t.playedPrompts;
            t.declined.forEach((k, v) -> declined.merge(k, v, Integer::sum));
            t.instead.forEach((k, v) -> instead.merge(k, v, Integer::sum));
            t.notOffered.forEach((k, v) -> notOffered.merge(k, v, Integer::sum));
        }
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        GauntletDecks decks = GauntletDecks.read(Path.of(opts.getOrDefault("ratings", "../src/main/resources/gauntlet/ratings/tcg-2008-03.csv")));
        List<Rated> targets = targets(opts, decks);
        int per = Integer.parseInt(opts.getOrDefault("per", "200"));
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        long firstSeed = Long.parseLong(opts.getOrDefault("seed", "1"));

        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        Cards cards = Cards.of(engine);
        Map<Integer, Tally> tallies = new LinkedHashMap<>();
        for (Rated t : targets) tallies.put(t.code(), new Tally(t));
        int n = targets.size(), duels = (per * n + 1) / 2;
        long start = System.currentTimeMillis();
        ExecutorService exec = Executors.newFixedThreadPool(Math.max(1, threads));
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < duels; i++) {
                long seed = firstSeed + i;
                // Every target meets every other over the run: player 0's is the i-th, player 1's half the list on.
                Rated a = targets.get(i % n), b = targets.get((i + Math.max(1, n / 2)) % n);
                futures.add(exec.submit(() -> {
                    duel(engine, cards, decks, seed, a, b, tallies);
                    return null;
                }));
            }
            int done = 0;
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (Exception e) {
                    System.err.println("a duel failed: " + e.getCause());
                }
                if (++done % 1000 == 0) System.out.printf(Locale.ROOT, "%d / %d duels, %.0f s%n", done, duels, (System.currentTimeMillis() - start) / 1000.0);
            }
        } finally {
            exec.shutdownNow();
        }
        String report = report(new ArrayList<>(tallies.values()), cards, duels);
        if (opts.containsKey("out")) Files.writeString(Path.of(opts.get("out")), report);
        else System.out.print(report);
    }

    /** The targets: by name ({@code cards=A;B}), or the card-power CSV's never-played cards ({@code from=}). */
    static List<Rated> targets(Map<String, String> opts, GauntletDecks decks) throws Exception {
        Map<String, Rated> byName = new HashMap<>();
        for (Rated r : decks.cards().values()) byName.put(r.name(), r);
        List<Rated> out = new ArrayList<>();
        if (opts.containsKey("cards")) {
            for (String name : opts.get("cards").split(";")) {
                Rated r = byName.get(name.trim());
                if (r == null) throw new IllegalArgumentException("no draftable card named " + name);
                out.add(r);
            }
            return out;
        }
        List<List<String>> rows = GauntletDecks.Csv.parse(Files.readString(Path.of(opts.getOrDefault("from", "pools/card-power-2008.csv"))));
        List<String> h = rows.getFirst();
        int code = h.indexOf("passcode"), tier = h.indexOf("tier"), drawn = h.indexOf("drawn"), played = h.indexOf("played");
        for (List<String> row : rows.subList(1, rows.size())) {
            if (Integer.parseInt(row.get(tier)) >= 2 && Integer.parseInt(row.get(drawn)) >= 200 && Double.parseDouble(row.get(played)) < 0.10) {
                Rated r = decks.cards().get(Integer.parseInt(row.get(code)));
                if (r != null) out.add(r);
            }
        }
        return out;
    }

    /** A Gauntlet-style deck with three copies of {@code target}, in place of other cards of its kind. */
    static DuelSpec.Deck withTarget(GauntletDecks decks, Rated target, Random rng) {
        List<Integer> main = new ArrayList<>(decks.random(rng).main());
        int have = (int) main.stream().filter(c -> c == target.code()).count();
        for (int i = 0; i < main.size() && have < 3; i++) {
            Rated r = decks.cards().get(main.get(i));
            if (r.code() != target.code() && r.kind() == target.kind()) {
                main.set(i, target.code());
                have++;
            }
        }
        return new DuelSpec.Deck(main, List.of());
    }

    static void duel(DuelEngine engine, Cards cards, GauntletDecks decks, long seed, Rated a, Rated b, Map<Integer, Tally> tallies) {
        Random rng = new Random(seed * 1_000_003L);
        DuelSpec.Deck deckA = withTarget(decks, a, rng), deckB = withTarget(decks, b, rng);
        DuelSpec spec = new DuelSpec(seed, DuelSpec.Rules.DEFAULT,
                List.of(new Player(DuelSpec.Controller.BOT, Bots.GENERIC, deckA, null, null, null, null, null),
                        new Player(DuelSpec.Controller.BOT, Bots.GENERIC, deckB, null, null, null, null, null)), (int) (seed % 2));
        Tracking t0 = new Tracking(a, cards), t1 = new Tracking(b, cards);
        t0.bot = Bots.generic(Bots.seed(spec, 0), cards, t0::declined);
        t1.bot = Bots.generic(Bots.seed(spec, 1), cards, t1::declined);
        BotDuel.play(engine, spec, t0, t1);
        for (Tracking t : List.of(t0, t1)) {
            t.tally.decks = 1;
            if (t.tally.handPrompts > 0) t.tally.inHandDuels = 1;
            if (t.tally.offeredPrompts > 0) t.tally.offeredDuels = 1;
            if (t.tally.playedPrompts > 0) t.tally.playedDuels = 1;
            tallies.get(t.tally.card.code()).add(t.tally);
        }
    }

    /** Wraps a player's bot: at each of its Main Phase prompts, notes the target card's fate. */
    static final class Tracking implements Bot {
        final Tally tally;
        final Cards cards;
        Bot bot;
        private boolean inPrompt, reasoned;

        Tracking(Rated target, Cards cards) {
            this.tally = new Tally(target);
            this.cards = cards;
        }

        void declined(int code, String reason) {
            if (inPrompt && code == tally.card.code()) {
                tally.declined.merge(reason, 1, Integer::sum);
                reasoned = true;
            }
        }

        @Override
        public void knowDeck(List<Integer> main) {
            bot.knowDeck(main);
        }

        @Override
        public void knowOpponentDeck(List<Integer> main) {
            bot.knowOpponentDeck(main);
        }

        @Override
        public byte[] answer(Prompt prompt, Board board) {
            if (!(prompt instanceof SelectIdleCmd m) || !board.myTurn()) return bot.answer(prompt, board);
            int code = tally.card.code();
            boolean inHand = board.me().hand().stream().anyMatch(c -> c.code() == code);
            boolean offered = has(m.summonable(), code) || has(m.specialSummonable(), code) || has(m.monsterSettable(), code)
                    || m.activatable().stream().anyMatch(x -> x.card().code() == code);
            if (inHand) tally.handPrompts++;
            if (offered) tally.offeredPrompts++;
            else if (inHand) {
                String why = notOffered(m, board);
                if (why != null) tally.notOffered.merge(why, 1, Integer::sum);
            }
            inPrompt = offered;
            reasoned = false;
            byte[] answer = bot.answer(prompt, board);
            inPrompt = false;
            if (!offered) return answer;
            int v = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt(), cmd = v & 0xffff, index = v >>> 16;
            Integer chosen = switch (cmd) {
                case SUMMON -> code(m.summonable(), index);
                case SPECIAL_SUMMON -> code(m.specialSummonable(), index);
                case SET_MONSTER -> code(m.monsterSettable(), index);
                case ACTIVATE -> index < m.activatable().size() ? m.activatable().get(index).card().code() : null;
                default -> null;
            };
            if (chosen != null && chosen == code) tally.playedPrompts++;
            else {
                tally.instead.merge(instead(cmd, chosen), 1, Integer::sum);
                // An activation no rule weighed at this prompt (the bot did something else first, or its family is
                // judged elsewhere): said so, so it isn't mistaken for one the rules turned down.
                boolean activation = m.activatable().stream().anyMatch(x -> x.card().code() == code);
                if (activation && !reasoned) tally.declined.merge("no rule weighed it at this prompt", 1, Integer::sum);
            }
            return answer;
        }

        /**
         * Why a card in hand wasn't offered, as far as the board shows; null for a monster once the turn's Normal Summon
         * is used (most of a turn's prompts come after it, so counting them would say nothing about the card).
         */
        private String notOffered(SelectIdleCmd m, Board board) {
            var data = cards.card(tally.card.code()).orElse(null);
            if (tally.card.kind() != Kind.MONSTER || data == null) return "its activation's conditions weren't met";
            boolean normalSummonLeft = !m.summonable().isEmpty() || !m.monsterSettable().isEmpty();
            int tributes = data.level() >= 7 ? 2 : data.level() >= 5 ? 1 : 0;
            long monsters = board.me().fieldMonsters().count();
            if (!normalSummonLeft) return null;
            if (tributes > monsters) return "too few monsters to Tribute (" + tributes + " needed)";
            return "no summon offered (it can't be Normal Summoned, or its own condition wasn't met)";
        }

        private static String instead(int cmd, Integer chosen) {
            return switch (cmd) {
                case SUMMON -> "summoned another monster";
                case SPECIAL_SUMMON -> "Special Summoned another monster";
                case SET_MONSTER -> "Set another monster";
                case SET_SPELL -> "Set a Spell or Trap";
                case ACTIVATE -> "activated another card";
                case REPOSITION -> "changed a position";
                case TO_BATTLE -> "went to the Battle Phase";
                case END_TURN -> "ended the turn";
                default -> "other";
            };
        }

        private static boolean has(List<CardRef> refs, int code) {
            return refs.stream().anyMatch(r -> r.code() == code);
        }

        private static Integer code(List<CardRef> refs, int index) {
            return index < refs.size() ? refs.get(index).code() : null;
        }
    }

    // ---- the report

    static String report(List<Tally> tallies, Cards cards, int duels) {
        StringBuilder s = new StringBuilder("# Why the bots don't play these cards\n\n");
        s.append(String.format(Locale.ROOT, """
                %d cards the card-power run found drawn but hardly ever played (tier 2 and up, drawn in 200 duels or more, \
                played in under a tenth), each put three times into Gauntlet-style decks: %d duels between generic bots. \
                Written by `whyNotPlayed` (YGO-207); the reading is in `docs/card-power.md`.

                At every Main Phase prompt of the card's player: was it **in hand**, did the engine **offer** it (to \
                activate, summon, Set or Special Summon), did the bot **play** it, and if not, why. **Bot's reasons** are \
                the bot's own words for passing over the card when it was offered (an activation, a summon or a \
                Set), with how often each came up; **instead** is what it did at the prompts it was offered but not taken.

                """, tallies.size(), duels));
        List<Tally> never = new ArrayList<>(), declined = new ArrayList<>(), played = new ArrayList<>();
        for (Tally t : tallies) {
            double offered = rate(t.offeredDuels, t.inHandDuels), playedRate = rate(t.playedDuels, t.offeredDuels);
            if (offered < 0.05) never.add(t);
            else if (playedRate >= 0.5) played.add(t);
            else declined.add(t);
        }
        Comparator<Tally> byKindName = Comparator.comparing((Tally t) -> t.card.kind()).thenComparing(t -> t.card.name());
        never.sort(byKindName);
        declined.sort(Comparator.comparing((Tally t) -> t.card.kind()).thenComparingDouble(t -> rate(t.playedDuels, t.offeredDuels)));
        played.sort(byKindName);

        s.append("## The engine doesn't offer them (").append(never.size()).append(")\n\n")
                .append("In hand, but offered in under 5% of those duels: the card's condition is rarely met in these decks. ")
                .append("Not the bot's doing; what's missing is in the last column, or in the card's text.\n\n");
        s.append("| Card | Kind | Tier | In hand (duels) | Offered | Why not offered (prompts) |\n|---|---|---|---|---|---|\n");
        for (Tally t : never)
            s.append(String.format(Locale.ROOT, "| %s | %s | %d | %d | %.0f%% | %s |%n", t.card.name(), kind(t.card.kind()), t.card.tier(),
                    t.inHandDuels, 100 * rate(t.offeredDuels, t.inHandDuels), top(t.notOffered, 2)));

        s.append("\n## Offered, and the bot passes (").append(declined.size()).append(")\n\n")
                .append("The engine offered them, and the bot played them in under half of those duels. The leads for the ")
                .append("card rules: the reasons say which rule held the card back.\n\n");
        s.append("| Card | Kind | Tier | Offered (duels) | Played | Bot's reasons | Instead |\n|---|---|---|---|---|---|---|\n");
        for (Tally t : declined)
            s.append(String.format(Locale.ROOT, "| %s | %s | %d | %d | %.0f%% | %s | %s |%n", t.card.name(), kind(t.card.kind()), t.card.tier(),
                    t.offeredDuels, 100 * rate(t.playedDuels, t.offeredDuels), top(t.declined, 3), top(t.instead, 2)));

        s.append("\n## Played when offered (").append(played.size()).append(")\n\n")
                .append("With three copies the bot plays these in half or more of the duels they're offered: rarely played ")
                .append("before because they were rarely offered (see the in-hand and offered columns).\n\n");
        s.append("| Card | Kind | Tier | In hand (duels) | Offered | Played when offered |\n|---|---|---|---|---|---|\n");
        for (Tally t : played)
            s.append(String.format(Locale.ROOT, "| %s | %s | %d | %d | %.0f%% | %.0f%% |%n", t.card.name(), kind(t.card.kind()), t.card.tier(),
                    t.inHandDuels, 100 * rate(t.offeredDuels, t.inHandDuels), 100 * rate(t.playedDuels, t.offeredDuels)));
        return s.toString();
    }

    /** The most frequent entries, each with its share: "a (60%), b (25%)". */
    static String top(Map<String, Integer> counts, int n) {
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0) return "–";
        return String.join("; ", counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(n)
                .map(e -> e.getKey().replace("|", "/") + String.format(Locale.ROOT, " (%.0f%%)", 100.0 * e.getValue() / total)).toList());
    }

    private static double rate(int part, int whole) {
        return whole == 0 ? 0 : (double) part / whole;
    }

    private static String kind(Kind k) {
        return switch (k) {
            case MONSTER -> "Monster";
            case SPELL -> "Spell";
            case TRAP -> "Trap";
        };
    }
}
