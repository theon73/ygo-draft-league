package com.ygoleague.duel.review;

import com.ygoleague.duel.api.DuelSpec;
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
 * {@code in=<the unzipped export folder> out=<folder> [passes=all]}: writes {@code index.md} (one line per duel) and one
 * {@code <n>.md} per duel. The bot's chain passes are listed only where the person had just summoned, attacked,
 * activated something or begun their Battle Phase, unless {@code passes=all}. The exports hold people's games, so keep both folders out of the repository.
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
        Path in = Path.of(Objects.requireNonNull(opts.get("in"), "in=<unzipped export folder>"));
        Path out = Path.of(opts.getOrDefault("out", "build/human-duels"));
        Files.createDirectories(out);
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        JsonMapper json = JsonMapper.builder().build();
        Review.allPasses = "all".equals(opts.get("passes"));

        List<Path> files;
        try (Stream<Path> s = Files.list(in.resolve("duels"))) {
            files = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        StringBuilder index = new StringBuilder("# Duels people played\n\n| # | When | Person | Bot deck | First | Winner | How | Turns | LP at the end |\n|---|---|---|---|---|---|---|---|---|\n");
        int n = 0;
        for (Path f : files) {
            n++;
            JsonNode root = json.readTree(Files.readString(f));
            JsonNode log = root.get("log");
            if (log == null || log.isNull()) {
                index.append("| ").append(n).append(" | ").append(root.at("/duel/createdAt").asString()).append(" | | | | | no log | | |\n");
                continue;
            }
            Review r = new Review(engine, json.treeToValue(log.get("spec"), DuelSpec.class), answers(log.get("answers")),
                    root.get("duel"));
            String text = r.write();
            Files.writeString(out.resolve(n + ".md"), "# Duel " + n + "\n\n" + text);
            index.append("| [").append(n).append("](").append(n).append(".md) | ").append(root.at("/duel/createdAt").asString(), 0, 16)
                    .append(" | ").append(r.name(r.human)).append(" | ").append(r.botDeck).append(" | ").append(r.name(r.firstPlayer))
                    .append(" | ").append(r.winner).append(" | ").append(r.how).append(" | ").append(r.turns).append(" | ")
                    .append(r.endLp).append(" |\n");
            System.out.println(n + ": " + f.getFileName() + " -> " + r.winner + " (" + r.how + ", " + r.turns + " turns)");
        }
        Files.writeString(out.resolve("index.md"), index.toString());
        System.out.println("Wrote " + n + " duels to " + out.toAbsolutePath());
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
        Prompt pending;
        Board board;
        int pendingPlayer = -1, seen;
        boolean responseWindow;
        static boolean allPasses;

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
                    winner = w.draw() ? "draw" : name(playerOf(d, w.player()));
                    how = winReason(w.reason());
                }
                if (d.finished() && "unfinished".equals(winner)) {
                    winner = d.result().map(r -> r.winner() == null ? "draw" : name(r.winner())).orElse("?");
                    how = d.result().map(r -> r.reason().name().toLowerCase()).orElse("");
                }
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
