package com.ygoleague.duel.review;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Bots;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.PositionWriter;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.session.LiveDuel;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads duels people played, as the admin page's duel export downloads them (YGO-228), and writes each one out as a
 * readable log (YGO-230, the learned search bot's Phase 0: why people beat the bots). Each duel is replayed in the engine
 * from its spec and every answer, so the log shows everything, hidden cards included: the boards at the start of each
 * turn, what each player's answer led to, and the bot's options at each of its real decisions.
 * <p>
 * {@code in=<the unzipped export folder> out=<folder> [passes=all] [check=true] [positions=<file>]}: writes {@code index.md} (one line per duel) and one
 * {@code <n>.md} per duel. The bot's chain passes are listed only where the person had just summoned, attacked,
 * activated something or begun their Battle Phase, unless {@code passes=all}. {@code check=true} (YGO-231) also asks
 * today's bot, built as the duel built it (profile, plan, personality, seed), at each of the bot's decisions, and marks
 * where it would answer differently: what's fixed since the duel, or what a rule change does at the real moment.
 * {@code why=true} (YGO-275) lists, before each of the bot's Main Phase answers, the cards today's bot passed over and
 * its reason for each. {@code a=<deck.ydk> b=<deck.ydk>} plays bot against bot instead of reading an export
 * ({@link #botDuels}). {@code positions=<file>} (YGO-232) writes the learned bot's training data from these duels, both seats, as
 * {@code duelSim} does ({@link PositionWriter}; {@code sample=1} keeps every position). The exports hold people's games,
 * so keep every folder and file this writes out of the repository.
 */
public final class HumanDuels {

    private HumanDuels() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        Path in = opts.containsKey("a") ? null : Path.of(Objects.requireNonNull(opts.get("in"), "in=<unzipped export folder>"));
        Path out = Path.of(opts.getOrDefault("out", "build/human-duels"));
        Files.createDirectories(out);
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        JsonMapper json = JsonMapper.builder().build();
        Review.allPasses = "all".equals(opts.get("passes"));
        if ("true".equals(opts.get("check"))) Review.cards = Cards.of(engine);
        if ("true".equals(opts.get("why"))) {   // YGO-275: the bot's own reasons for what it passed over
            Review.cards = Cards.of(engine);
            Review.why = true;
        }
        if (opts.containsKey("a")) {
            botDuels(opts, engine, out, json);
            return;
        }
        PositionWriter positions = opts.containsKey("positions")
                ? new PositionWriter(Path.of(opts.get("positions")), Integer.parseInt(opts.getOrDefault("sample", "1"))) : null;
        Cards engineCards = Cards.of(engine);

        List<Path> files;
        try (Stream<Path> s = Files.list(in.resolve("duels"))) {
            files = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        StringBuilder index = new StringBuilder("# Duels people played\n\n| # | When | Person | Bot deck | First | Winner | How | Turns | LP at the end |"
                + (Review.cards != null ? " Today's bot differs |\n|---|---|---|---|---|---|---|---|---|---|\n" : "\n|---|---|---|---|---|---|---|---|---|\n"));
        int n = 0;
        for (Path f : files) {
            n++;
            JsonNode root = json.readTree(Files.readString(f));
            JsonNode log = root.get("log");
            if (log == null || log.isNull()) {
                index.append("| ").append(n).append(" | ").append(root.at("/duel/createdAt").asString()).append(" | | | | | no log | | |\n");
                continue;
            }
            DuelSpec spec = json.treeToValue(log.get("spec"), DuelSpec.class);
            Review r = new Review(engine, spec, answers(log.get("answers")), root.get("duel"));
            if (positions != null) r.positions = positions.duel(n, spec, engineCards, PositionWriter.GROUPS.indexOf("people"), new int[]{-1, -1});
            String text = r.write();
            if (positions != null) positions.write(r.positions, r.finished, r.winnerPlayer);
            Files.writeString(out.resolve(n + ".md"), "# Duel " + n + "\n\n" + text);
            index.append("| [").append(n).append("](").append(n).append(".md) | ").append(root.at("/duel/createdAt").asString(), 0, 16)
                    .append(" | ").append(r.name(r.human)).append(" | ").append(r.botDeck).append(" | ").append(r.name(r.firstPlayer))
                    .append(" | ").append(r.winner).append(" | ").append(r.how).append(" | ").append(r.turns).append(" | ")
                    .append(r.endLp).append(" |").append(Review.cards != null ? " " + r.differs + " |" : "").append("\n");
            System.out.println(n + ": " + f.getFileName() + " -> " + r.winner + " (" + r.how + ", " + r.turns + " turns)");
        }
        Files.writeString(out.resolve("index.md"), index.toString());
        if (positions != null) {   // training data for the learned bot (YGO-232): both seats, the person's too
            positions.close();
            System.out.println("Positions: " + positions.written() + " rows -> " + opts.get("positions") + ".f32 (+ .json)");
        }
        System.out.println("Wrote " + n + " duels to " + out.toAbsolutePath());
    }

    /**
     * {@code a=<deck.ydk> b=<deck.ydk> [duels=10] [seed=1] [ruleset=MR5] [botA=generic] [botB=generic] [planA=] [planB=]}
     * (YGO-275, the misplay sweep): bot against bot, written out as the people's duels are, deck A's seat as "the bot"
     * (its options at each decision) and deck B's as the other player. A goes first in even duels.
     */
    private static void botDuels(Map<String, String> opts, DuelEngine engine, Path out, JsonMapper json) throws Exception {
        Path a = Path.of(opts.get("a")), b = Path.of(Objects.requireNonNull(opts.get("b"), "b=<deck.ydk>"));
        String nameA = a.getFileName().toString().replace(".ydk", ""), nameB = b.getFileName().toString().replace(".ydk", "");
        int duels = Integer.parseInt(opts.getOrDefault("duels", "10"));
        long seed = Long.parseLong(opts.getOrDefault("seed", "1"));
        DuelSpec.Rules rules = new DuelSpec.Rules(DuelSpec.Ruleset.valueOf(opts.getOrDefault("ruleset", "MR5")), null, null, null);
        DuelSpec.Player pa = new DuelSpec.Player(DuelSpec.Controller.BOT, opts.getOrDefault("botA", Bots.GENERIC),
                com.ygoleague.duel.bot.Ydk.read(a), null, null, null, null, null, opts.get("planA"));
        DuelSpec.Player pb = new DuelSpec.Player(DuelSpec.Controller.BOT, opts.getOrDefault("botB", Bots.GENERIC),
                com.ygoleague.duel.bot.Ydk.read(b), null, null, null, null, null, opts.get("planB"));
        JsonNode seats = json.readTree("{\"seats\":[{\"player\":0,\"bot\":true,\"deck\":" + json.writeValueAsString(nameA)
                + "},{\"player\":1,\"bot\":false,\"name\":" + json.writeValueAsString(nameB) + "}]}");
        StringBuilder index = new StringBuilder("# Bot duels: " + nameA + " (the bot) against " + nameB + "\n\n"
                + "| # | First | Winner | How | Turns | LP at the end |\n|---|---|---|---|---|---|\n");
        for (int i = 0; i < duels; i++) {
            DuelSpec spec = new DuelSpec(seed + i, rules, List.of(pa, pb), i % 2);
            List<LiveDuel.Logged> log;
            LiveDuel live = LiveDuel.start(spec, engine);
            try {
                log = live.runBots();
            } finally {
                live.close();
            }
            Review r = new Review(engine, spec, log, seats);
            String text = r.write();
            int n = i + 1;
            Files.writeString(out.resolve(n + ".md"), "# Duel " + n + " (seed " + (seed + i) + ")\n\n" + text);
            index.append("| [").append(n).append("](").append(n).append(".md) | ").append(r.name(r.firstPlayer)).append(" | ")
                    .append(r.winner).append(" | ").append(r.how).append(" | ").append(r.turns).append(" | ").append(r.endLp).append(" |\n");
            System.out.println(n + ": " + r.winner + " (" + r.how + ", " + r.turns + " turns)");
        }
        Files.writeString(out.resolve("index.md"), index.toString());
        System.out.println("Wrote " + duels + " duels to " + out.toAbsolutePath());
    }

    private static List<LiveDuel.Logged> answers(JsonNode list) {
        List<LiveDuel.Logged> out = new ArrayList<>();
        for (JsonNode a : list)
            out.add(new LiveDuel.Logged(a.get("seq").intValue(), a.get("player").intValue(), Base64.getDecoder().decode(a.get("answer").asString())));
        return out;
    }

    /** One duel's replay, written as it goes. */
    private static final class Review {
        final DuelEngine engine;
        final DuelSpec spec;
        final List<LiveDuel.Logged> log;
        final String[] names = new String[2];
        final int human;
        final String botDeck;
        final StringBuilder text = new StringBuilder();
        int firstPlayer = -1, lastTurn = -1, turns;
        String winner = "unfinished", how = "", endLp = "";
        /** positions=: the learned bot's training data from this duel (YGO-232); null without it. */
        PositionWriter.Duel positions;
        boolean finished;
        int winnerPlayer = -1;
        Prompt pending;
        Board board;
        int pendingPlayer = -1, seen;
        boolean responseWindow;
        static boolean allPasses;
        static Cards cards;   // check=true
        static boolean why;   // why=true
        Bot shadow;
        /** why=true: the shadow's reasons for the cards it passed over at the prompt being asked. */
        final List<String> reasons = new ArrayList<>();
        String whyNote;
        String note;
        int differs;

        Review(DuelEngine engine, DuelSpec spec, List<LiveDuel.Logged> log, JsonNode duel) {
            this.engine = engine;
            this.spec = spec;
            this.log = log;
            int h = 0;
            String deck = "?";
            for (JsonNode s : duel.get("seats")) {
                int p = s.get("player").intValue();
                if (s.get("bot").booleanValue()) {
                    deck = s.path("deck").asString("?");
                    names[p] = "Bot";
                } else {
                    names[p] = s.path("name").asString("Person");
                    h = p;
                }
            }
            for (int p = 0; p < 2; p++) if (names[p] == null) names[p] = "Player " + p;
            human = h;
            botDeck = deck;
            int bot = 1 - h;
            shadow = cards != null ? shadow() : null;
        }

        /** Today's bot for the bot seat, knowing its decklist as a live bot does. */
        private Bot shadow() {
            int bot = 1 - human;
            DuelSpec.Player p = spec.players().get(bot);
            Bot b = why && p.plan() == null && (p.bot() == null || Bots.GENERIC.equals(p.bot()))
                    ? Bots.generic(Bots.seed(spec, bot), cards, (code, reason) -> reasons.add(card(code) + ": " + reason))
                    : Bots.create(p.bot(), p.plan(), p.personality(), Bots.seed(spec, bot), cards);
            Bot.knowDeck(b, spec, bot);
            return b;
        }

        String name(int player) {
            return player < 0 ? "?" : names[player];
        }

        String write() throws Exception {
            int[] k = {0};
            LiveDuel d = LiveDuel.replay(spec, log, engine, live -> step(live, k[0]++));
            try {
                Board b = d.view(0, true);
                for (Message m : b.recent()) if (m instanceof Message.Win w) {
                    winnerPlayer = w.draw() ? -1 : playerOf(d, w.player());
                    winner = w.draw() ? "draw" : name(winnerPlayer);
                    how = winReason(w.reason());
                }
                if (d.finished() && "unfinished".equals(winner)) {
                    winnerPlayer = d.result().map(r -> r.winner() == null ? -1 : r.winner()).orElse(-1);
                    winner = d.result().map(r -> r.winner() == null ? "draw" : name(r.winner())).orElse("?");
                    how = d.result().map(r -> r.reason().name().toLowerCase()).orElse("");
                }
                finished = d.finished();
                if (!d.finished()) how = "left unfinished after " + log.size() + " answers";
                turns = d.turn();
                Board end = d.view(human, true);
                endLp = name(human) + " " + end.myLp() + ", Bot " + end.opponentLp();
                text.append("\n**Result:** ").append(winner).append(" (").append(how).append("), turn ").append(turns)
                        .append(". ").append(endLp).append(".\n");
            } finally {
                d.close();
            }
            String head = "**" + name(human) + "** against the bot playing **" + botDeck + "**. " + name(firstPlayer)
                    + " went first.\n\n" + deckLine(human) + "\n" + deckLine(1 - human) + "\n";
            return head + text;
        }

        private String deckLine(int p) {
            DuelSpec.Deck deck = spec.players().get(p).deck();
            Map<String, Long> count = deck.main().stream().map(c -> card(engine.engineCode(c)))
                    .collect(Collectors.groupingBy(s -> s, TreeMap::new, Collectors.counting()));
            String main = count.entrySet().stream().map(e -> e.getValue() > 1 ? e.getKey() + " x" + e.getValue() : e.getKey())
                    .collect(Collectors.joining(", "));
            String extra = deck.extra().isEmpty() ? "" : "; Extra: " + deck.extra().stream().map(c -> card(engine.engineCode(c)))
                    .collect(Collectors.joining(", "));
            return "- " + name(p) + "'s deck (" + deck.main().size() + "): " + main + extra;
        }

        /**
         * Called at the start ({@code k} 0) and after each answer ({@code k} answers given). Events come from the bot's
         * seat only, each once: its {@code recent} restarts when the bot answers and grows while the person does.
         */
        private void step(LiveDuel d, int k) {
            if (firstPlayer < 0) firstPlayer = playerOf(d, 0);
            int bot = 1 - human;
            Board view = d.view(bot, true);
            List<Message> recent = view.recent();
            if (k > 0) {
                LiveDuel.Logged a = log.get(k - 1);
                if (note != null) {
                    text.append("- **Today's bot** (").append(promptName(pending)).append(") would ").append(note).append("\n");
                    note = null;
                }
                if (whyNote != null) {
                    text.append("- *").append(name(1 - human)).append(" passed over:* ").append(whyNote).append("\n");
                    whyNote = null;
                }
                List<Message> fresh = a.player() == bot || recent.size() < seen ? recent : recent.subList(seen, recent.size());
                List<String> events = events(d, view, fresh);
                String options = pending == null ? null : options(d, pending, a.player());
                boolean chainPass = pending instanceof Message.SelectChain
                        && java.util.Arrays.equals(a.answer(), com.ygoleague.duel.engine.Answers.none());
                if (chainPass && options != null) {
                    // Only where the person had just done something the bot could answer.
                    if (responseWindow || allPasses) text.append("- **Bot** passes; it could have chained: ").append(options).append("\n");
                    options = null;
                }
                if (!events.isEmpty() || options != null) {
                    text.append("- **").append(name(a.player())).append("**");
                    if (options != null) text.append(" (").append(promptName(pending)).append("; could: ").append(options).append(")");
                    text.append(": ").append(events.isEmpty() ? "nothing" : String.join("; ", events)).append("\n");
                }
            }
            seen = recent.size();
            if (d.turn() != lastTurn && d.turn() > 0) {
                lastTurn = d.turn();
                Board b = d.view(human, true);
                int turnPlayer = playerOf(d, b.turnPlayer());
                text.append("\n## Turn ").append(d.turn()).append(": ").append(name(turnPlayer)).append("\n\n")
                        .append(side(name(human), b.myLp(), b.me())).append(side("Bot", b.opponentLp(), b.opponent())).append("\n");
            }
            if (k < log.size()) {
                pendingPlayer = log.get(k).player();
                pending = d.promptFor(pendingPlayer).orElse(null);
                if (positions != null && pending != null) positions.asked(pendingPlayer, pending, d.board(pendingPlayer));
                if (shadow != null && pendingPlayer == bot && pending != null) ask(d, view, log.get(k).answer());
                // The bot's recent is what happened since it last answered: did the person do something to answer?
                int seat = d.seatOf(human);
                responseWindow = pendingPlayer == bot && recent.stream().anyMatch(m -> switch (m) {
                    case Message.Summoning x -> x.card().controller() == seat;
                    case Message.Attack x -> x.attacker().controller() == seat;
                    case Message.Chaining x -> x.player() == seat;
                    case Message.NewPhase x -> x.phase() == Board.BATTLE_START && d.view(human, true).turnPlayer() == seat;
                    default -> false;
                });
            } else {
                pending = null;
            }
        }

        /**
         * Asks today's bot the prompt the duel's bot answered with {@code then}; a different answer becomes the
         * {@link #note} printed with that answer's line. After a different answer today's bot starts afresh: it counts
         * what it answered as done (uses per turn, planned tributes), and the duel went the other way.
         */
        private void ask(LiveDuel d, Board view, byte[] then) {
            byte[] now;
            reasons.clear();
            try {
                now = shadow.answer(pending, d.board(1 - human));
                if (why && pending instanceof Message.SelectIdleCmd && !reasons.isEmpty())
                    whyNote = String.join("; ", new java.util.LinkedHashSet<>(reasons));
            } catch (RuntimeException e) {
                note = "fail: " + e;
                differs++;
                shadow = shadow();
                return;
            }
            if (java.util.Arrays.equals(now, then)) return;
            board = view;
            String was = describe(pending, then), is = describe(pending, now);
            if (was == null || is == null || was.equals(is)) return;
            note = is + " (then: " + was + ")";
            differs++;
            shadow = shadow();
        }

        /** An answer to {@code p} in words, or null for the kinds of prompt not compared. */
        private String describe(Prompt p, byte[] answer) {
            java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(answer).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            try {
                return switch (p) {
                    case Message.SelectIdleCmd m -> {
                        int v = b.getInt(), t = v & 0xffff, i = v >>> 16;
                        yield switch (t) {
                            case 0 -> "summon " + card(m.summonable().get(i));
                            case 1 -> "Special Summon " + card(m.specialSummonable().get(i));
                            case 2 -> "change the position of " + card(m.repositionable().get(i));
                            case 3 -> "Set " + card(m.monsterSettable().get(i));
                            case 4 -> "Set " + card(m.spellSettable().get(i));
                            case 5 -> "activate " + card(m.activatable().get(i).card());
                            case 6 -> "go to battle";
                            case 7 -> "end the turn";
                            default -> "command " + t;
                        };
                    }
                    case Message.SelectBattleCmd m -> {
                        int v = b.getInt(), t = v & 0xffff, i = v >>> 16;
                        yield switch (t) {
                            case 0 -> "activate " + card(m.activatable().get(i).card());
                            case 1 -> "attack with " + card(m.attackers().get(i).card());
                            case 2 -> "go to Main Phase 2";
                            case 3 -> "end the turn";
                            default -> "command " + t;
                        };
                    }
                    case Message.SelectChain m -> {
                        int i = b.getInt();
                        yield i < 0 ? "pass" : "chain " + card(m.chains().get(i).card());
                    }
                    case Message.SelectEffectYesNo m -> b.getInt() != 0 ? "use " + card(m.card()) + "'s effect" : "not use " + card(m.card()) + "'s effect";
                    case Message.SelectYesNo m -> b.getInt() != 0 ? "say yes" : "say no";
                    case Message.SelectPosition m -> "pick " + position(b.getInt());
                    case Message.SelectCard m -> {
                        b.getInt();
                        int n = b.getInt();
                        List<String> picked = new ArrayList<>();
                        for (int i = 0; i < n; i++) picked.add(card(m.cards().get(b.getInt())));
                        yield "pick " + String.join(", ", picked);
                    }
                    case Message.SelectTribute m -> {
                        b.getInt();
                        int n = b.getInt();
                        List<String> picked = new ArrayList<>();
                        for (int i = 0; i < n; i++) picked.add(card(m.cards().get(b.getInt()).card()));
                        yield "tribute " + String.join(", ", picked);
                    }
                    default -> null;
                };
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** The spec's player at a seat. */
        private int playerOf(LiveDuel d, int seat) {
            return d.seatOf(0) == seat ? 0 : 1;
        }

        private String side(String who, int lp, Board.Side s) {
            return "- " + who + ": " + lp + " LP. Hand: " + list(s.hand()) + ". Monsters: " + monsters(s) + ". Spells/Traps: "
                    + spells(s) + ". GY (" + s.graveyard().size() + "): " + list(s.graveyard()) + ". Deck " + s.deckCount() + ".\n";
        }

        private String monsters(Board.Side s) {
            String m = s.fieldMonsters().map(c -> card(c.code()) + " " + (c.inAttack() ? "ATK " : "DEF ") + (c.faceUp() ? "" : "set ")
                    + c.attack() + "/" + c.defense()).collect(Collectors.joining(", "));
            return m.isEmpty() ? "none" : m;
        }

        private String spells(Board.Side s) {
            String m = s.fieldSpells().map(c -> card(c.code()) + (c.faceUp() ? "" : " (set)")).collect(Collectors.joining(", "));
            return m.isEmpty() ? "none" : m;
        }

        private String list(List<Board.Card> cards) {
            return cards.isEmpty() ? "none" : cards.stream().map(c -> card(c.code())).collect(Collectors.joining(", "));
        }

        /** The bot's options at its real decisions; null for anything else (a person's prompts, forced picks). */
        private String options(LiveDuel d, Prompt p, int player) {
            if (!d.isBot(player)) return null;
            List<String> o = new ArrayList<>();
            switch (p) {
                case Message.SelectIdleCmd m -> {
                    m.summonable().forEach(c -> o.add("summon " + card(c.code())));
                    m.specialSummonable().forEach(c -> o.add("special " + card(c.code())));
                    m.monsterSettable().forEach(c -> o.add("set " + card(c.code())));
                    m.spellSettable().forEach(c -> o.add("set " + card(c.code())));
                    m.repositionable().forEach(c -> o.add("flip/position " + card(c.code())));
                    m.activatable().forEach(a -> o.add("activate " + card(a.card().code())));
                    if (m.canBattle()) o.add("battle");
                    if (m.canEnd()) o.add("end turn");
                }
                case Message.SelectBattleCmd m -> {
                    m.attackers().forEach(a -> o.add("attack with " + card(a.card().code()) + (a.canAttackDirectly() ? " (direct ok)" : "")));
                    m.activatable().forEach(a -> o.add("activate " + card(a.card().code())));
                    if (m.canMain2()) o.add("Main Phase 2");
                    if (m.canEnd()) o.add("end turn");
                }
                case Message.SelectChain m -> {
                    if (m.chains().isEmpty()) return null;
                    m.chains().forEach(a -> o.add(card(a.card().code())));
                }
                case Message.SelectEffectYesNo m -> o.add("use " + card(m.card().code()) + "'s effect, or not");
                case Message.SelectCard m -> {
                    if (m.cards().size() <= m.min()) return null;
                    m.cards().forEach(c -> o.add(card(c.code()) + where(c)));
                }
                case Message.SelectTribute m -> m.cards().forEach(c -> o.add("tribute " + card(c.card().code())));
                default -> {
                    return null;
                }
            }
            return o.isEmpty() || o.size() == 1 && !(p instanceof Message.SelectChain) ? null : String.join(" | ", o);
        }

        private String promptName(Prompt p) {
            return switch (p) {
                case Message.SelectIdleCmd m -> "main phase";
                case Message.SelectBattleCmd m -> "battle";
                case Message.SelectChain m -> "chain";
                case Message.SelectEffectYesNo m -> "use effect?";
                case Message.SelectYesNo m -> "yes/no";
                case Message.SelectCard m -> "choose cards";
                case Message.SelectTribute m -> "tributes";
                case Message.SelectPosition m -> "position";
                case Message.SelectPlace m -> "zone";
                case Message.SelectOption m -> "option";
                default -> p.getClass().getSimpleName();
            };
        }

        private List<String> events(LiveDuel d, Board board, List<Message> messages) {
            this.board = board;
            List<String> out = new ArrayList<>();
            for (Message m : messages) {
                String e = switch (m) {
                    case Message.NewTurn nt -> null;
                    case Message.NewPhase np -> phase(np.phase());
                    case Message.Summoning s -> (s.type() == Message.MSG_SPSUMMONING ? "Special Summons " : s.type() == Message.MSG_FLIPSUMMONING ? "Flip Summons " : "Normal Summons ")
                            + card(s.card()) + " (" + name(playerOf(d, s.card().controller())) + ")";
                    case Message.Chaining c -> name(playerOf(d, c.player())) + " activates " + card(c.card()) + where(c.card())
                            + (c.link() > 1 ? " (chain link " + c.link() + ")" : "");
                    case Message.BecomeTarget t -> "targeting " + t.cards().stream().map(c -> card(c) + where(c)).collect(Collectors.joining(", "));
                    case Message.Attack a -> card(a.attacker()) + " attacks " + (a.target() == null ? "directly" : card(a.target())
                            + (a.target().position() != 0 && (a.target().position() & Board.POS_FACEDOWN) != 0 ? " (set)" : ""));
                    case Message.Move mv -> move(mv);
                    case Message.PosChange pc -> card(pc.card()) + " changes to " + position(pc.card().position());
                    case Message.Draw dr -> name(playerOf(d, dr.player())) + " draws " + dr.cards().stream().map(c -> card(c)).collect(Collectors.joining(", "));
                    case Message.LifePoints lp -> name(playerOf(d, lp.player())) + (lp.change() < 0 ? " loses " : " gains ") + Math.abs(lp.change()) + " LP";
                    case Message.Toss t -> (t.coins() ? "coin " : "die ") + t.results();
                    case Message.Win w -> "**" + (w.draw() ? "draw" : name(playerOf(d, w.player())) + " wins") + "** (" + winReason(w.reason()) + ")";
                    default -> null;
                };
                if (e != null) out.add(e);
            }
            return out;
        }

        private String move(Message.Move mv) {
            CardRef from = mv.from(), to = mv.to();
            if (from.location() == Board.LOCATION_DECK && to.location() == Board.LOCATION_HAND) return null;   // a draw says it
            if (from.location() == to.location() && from.location() != Board.LOCATION_DECK) return null;   // a zone shuffle
            String what = to.code() != 0 ? card(to.code()) : from.code() != 0 ? card(from.code()) : card(to);
            if (to.location() == Board.LOCATION_SZONE && from.location() == Board.LOCATION_HAND && (to.position() & Board.POS_FACEDOWN) != 0)
                return "sets " + what;
            if (to.location() == Board.LOCATION_MZONE && from.location() == Board.LOCATION_HAND)
                return (to.position() & Board.POS_FACEDOWN) != 0 ? "sets " + what + " (monster)" : null;   // a summon says it
            return what + ": " + place(from.location()) + " -> " + place(to.location());
        }

        private String where(CardRef c) {
            return c.location() == Board.LOCATION_HAND ? " (hand)" : c.location() == Board.LOCATION_GRAVE ? " (GY)" : "";
        }

        private static String place(int location) {
            if ((location & Board.LOCATION_OVERLAY) != 0) return "material";
            return switch (location) {
                case Board.LOCATION_DECK -> "deck";
                case Board.LOCATION_HAND -> "hand";
                case Board.LOCATION_MZONE -> "monster zone";
                case Board.LOCATION_SZONE -> "spell/trap zone";
                case Board.LOCATION_GRAVE -> "GY";
                case Board.LOCATION_REMOVED -> "banished";
                case Board.LOCATION_EXTRA -> "Extra Deck";
                default -> "?" + location;
            };
        }

        private static String position(int pos) {
            if ((pos & Board.POS_FACEUP_ATTACK) != 0) return "attack";
            if ((pos & Board.POS_FACEUP_DEFENSE) != 0) return "defense";
            return "face-down";
        }

        private static String phase(int phase) {
            return switch (phase) {
                case Board.BATTLE_START -> "→ Battle Phase";
                case Board.MAIN2 -> "→ Main Phase 2";
                case Board.END -> "→ End Phase";
                default -> null;
            };
        }

        private static String winReason(int reason) {
            return switch (reason) {
                case 1 -> "Life Points";
                case 2 -> "deck out";
                case 4 -> "surrender";
                case 3 -> "timeout";
                default -> "reason " + reason;
            };
        }

        /** A card in a message, by name: messages to the bot's seat leave the person's hidden cards' codes out. */
        private String card(CardRef ref) {
            if (ref.code() != 0 || board == null) return card(ref.code());
            Board.Card c = board.find(ref);
            return card(c == null ? 0 : c.code());
        }

        private String card(int code) {
            return code == 0 ? "a face-down card" : engine.name(code).orElse("#" + code);
        }
    }
}
