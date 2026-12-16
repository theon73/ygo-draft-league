package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectChain;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectUnselectCard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The tag audit (YGO-199): the real engine as the judge of the card tags' targets. Each tagged card with a targeting
 * effect the bot can start on its own (a Spell, a Trap, an ignition or quick effect) is activated on a set of boards
 * full of Normal Monsters of every Type, Attribute, Level and position, Set and face-up Spells and Traps, and cards
 * in both Graveyards and banished; the cards the engine offers as its targets are compared with the cards the tag
 * admits, read the way the bot reads it ({@link Values#passes(CardTags.Effect, Card, Card)}). A difference is a tag
 * the bot misreads, whatever deck the card is in. Triggered effects and cards the boards can't activate are listed.
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:tagAudit --args="pool=pools/tcg-2008-03-01.tsv out=pools/tag-audit.md"}.
 */
public final class TagAudit {

    static final int MIRROR_FORCE = 44095762, MST = 5318639, BANNER = 10012614, ULTIMATE_OFFERING = 80604091,
            MOUNTAIN = 50913601, POT_OF_GREED = 55144522, TRAP_HOLE = 4206964, MOKEY = 27288416;

    /** Where the probed card starts: Spells in hand, Traps Set, monsters on the field, then in hand, then in the Graveyard. */
    enum Start { HAND, SET, FIELD, GRAVE }

    /** One target prompt: what the engine offered, and what the best-fitting tag effect admits on the same board. */
    record Prompted(List<CardRef> offered, List<Card> admitted, CardTags.Effect effect, List<Card> universe, int seat, int probed) {}

    /** A card's result: the prompts compared, or why it wasn't probed. */
    record Result(CardTags.Card card, List<Prompted> prompts, String skipped) {
        boolean mismatched() {
            return prompts.stream().anyMatch(p -> !missing(p).isEmpty() || !extra(p).isEmpty());
        }
    }

    static final boolean DEBUG = Boolean.getBoolean("tagaudit.debug");

    private TagAudit() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        Path pool = Path.of(opts.getOrDefault("pool", "pools/tcg-2008-03-01.tsv"));
        CardTags tags = CardTags.shipped();
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        Set<Integer> inPool = poolCodes(pool);
        List<Result> results = audit(engine, pool, tags, c -> inPool.contains(c.code())
                && (!opts.containsKey("cards") || List.of(opts.get("cards").split(",")).contains(String.valueOf(c.code()))), threads);
        List<CardTags.Card> triggerOnly = tags.all().stream().filter(c -> inPool.contains(c.code()) && !targets(c) && c.effects().stream()
                .anyMatch(e -> "target".equals(e.scope()))).sorted(Comparator.comparing(CardTags.Card::name)).toList();
        Set<Integer> corrected = corrected(Path.of("pools/tag-overrides.jsonl"));
        String report = report(pool, results, triggerOnly, corrected);
        System.out.print(report);
        if (opts.containsKey("out")) Files.writeString(Path.of(opts.get("out")), report);
    }

    /** The passcodes in a pool's card list (YGO-200: the tags cover every pool, the audit one at a time). */
    static Set<Integer> poolCodes(Path pool) throws java.io.IOException {
        return Files.readAllLines(pool).stream().map(l -> l.split("\t")[0]).filter(c -> c.matches("\\d+"))
                .map(Integer::valueOf).collect(Collectors.toSet());
    }

    /** Probes every tagged card with a targeting effect the bot starts itself, that {@code which} lets through. */
    static List<Result> audit(DuelEngine engine, Path pool, CardTags tags, java.util.function.Predicate<CardTags.Card> which,
                              int threads) throws Exception {
        List<List<Integer>> monsters = monsterSets(engine, pool);
        List<CardTags.Card> probed = tags.all().stream().filter(TagAudit::targets).filter(which)
                .sorted(Comparator.comparing(CardTags.Card::name)).toList();
        ExecutorService exec = Executors.newFixedThreadPool(Math.max(1, threads));
        List<Result> results = new ArrayList<>();
        try {
            List<Future<Result>> futures = new ArrayList<>();
            for (CardTags.Card c : probed) futures.add(exec.submit(() -> probe(engine, c, monsters)));
            for (Future<Result> f : futures) results.add(f.get());
        } finally {
            exec.shutdownNow();
        }
        return results;
    }

    /** A targeting effect the bot can start itself (not a trigger, a flip or a continuous effect). */
    static boolean targets(CardTags.Card c) {
        return c.effects().stream().anyMatch(TagAudit::probeable);
    }

    static boolean probeable(CardTags.Effect e) {
        return "target".equals(e.scope()) && (e.when().startsWith("activate") || e.when().startsWith("ignition")
                || e.when().startsWith("quick")) && e.zone() != null;
    }

    // ---- the boards

    /**
     * The pool's Normal Monsters in groups of ten, chosen so the boards between them hold every Type and Attribute the
     * pool's Normal Monsters have and Levels and ATK from low to high.
     */
    static List<List<Integer>> monsterSets(DuelEngine engine, Path pool) throws Exception {
        List<CardData> normals = new ArrayList<>();
        for (String line : Files.readAllLines(pool)) {
            String[] f = line.split("\t");
            if (f.length < 2 || !"normal".equals(f[1])) continue;
            engine.card(Integer.parseInt(f[0])).ifPresent(normals::add);
        }
        normals.sort(Comparator.comparingInt(CardData::code));
        List<CardData> chosen = new ArrayList<>();
        Set<Long> races = new HashSet<>();
        Set<Integer> attributes = new HashSet<>(), levels = new HashSet<>();
        for (CardData d : normals) {
            boolean adds = races.add(d.race()) | attributes.add(d.attribute()) | levels.add(d.level());
            if (adds) chosen.add(d);
        }
        // ATK from 0 to the top, every 300.
        for (int atk = 0; atk <= 3000; atk += 300) {
            final int a = atk;
            normals.stream().filter(d -> !chosen.contains(d)).min(Comparator.comparingInt(d -> Math.abs(d.attack() - a)))
                    .ifPresent(chosen::add);
        }
        List<List<Integer>> sets = new ArrayList<>();
        for (int i = 0; i < chosen.size(); i += 10)
            sets.add(chosen.subList(i, Math.min(chosen.size(), i + 10)).stream().map(CardData::code).toList());
        // The last set filled up so every board has ten.
        List<Integer> last = new ArrayList<>(sets.getLast());
        for (int i = 0; last.size() < 10; i++) last.add(chosen.get(i).code());
        sets.set(sets.size() - 1, last);
        return sets;
    }

    /**
     * One side of a board: four monsters on the field (face-up Attack, face-up Defense, Set, face-up Attack; three
     * when the probed monster takes a zone), two in the Graveyard and one banished, with Spells and Traps Set, face-up
     * and in the Graveyard and banished. The bot's own side keeps two Spell/Trap Zones free for the probed card.
     */
    static List<BoardCard> side(List<Integer> m, boolean probeSide, boolean monsterProbe) {
        List<BoardCard> out = new ArrayList<>();
        int fieldCount = probeSide && monsterProbe ? 3 : 4;
        for (int i = 0; i < fieldCount; i++) {
            boolean faceDown = i == 2, defense = i == 1 || i == 2;
            out.add(new BoardCard(m.get(i), Zone.MONSTER, i, faceDown, defense));
        }
        out.add(new BoardCard(m.get(4), Zone.GRAVEYARD, null, null, null));
        out.add(new BoardCard(m.get(5), Zone.GRAVEYARD, null, null, null));
        out.add(new BoardCard(m.get(6), Zone.BANISHED, null, null, null));
        out.add(new BoardCard(MIRROR_FORCE, Zone.SPELL_TRAP, 0, true, null));
        out.add(new BoardCard(ULTIMATE_OFFERING, Zone.SPELL_TRAP, 1, false, null));
        if (!probeSide) {
            out.add(new BoardCard(MST, Zone.SPELL_TRAP, 2, true, null));
            out.add(new BoardCard(BANNER, Zone.SPELL_TRAP, 3, false, null));
            out.add(new BoardCard(MOUNTAIN, Zone.FIELD, null, false, null));
        }
        out.add(new BoardCard(POT_OF_GREED, Zone.GRAVEYARD, null, null, null));
        out.add(new BoardCard(TRAP_HOLE, Zone.BANISHED, null, null, null));
        return out;
    }

    // ---- probing one card

    static Result probe(DuelEngine engine, CardTags.Card card, List<List<Integer>> monsterSets) {
        boolean monster = !"spell".equals(card.kind()) && !"trap".equals(card.kind());
        List<Start> starts = monster ? List.of(Start.FIELD, Start.HAND, Start.GRAVE)
                : "trap".equals(card.kind()) ? List.of(Start.SET) : List.of(Start.HAND);
        List<Prompted> prompts = new ArrayList<>();
        String why = "never offered to activate on these boards";
        for (int b = 0; b < monsterSets.size(); b++) {
            List<Integer> mine = monsterSets.get(b), theirs = monsterSets.get((b + 1) % monsterSets.size());
            for (Start start : starts) {
                try {
                    Optional<List<Prompted>> got = activate(engine, card, start, mine, theirs, b);
                    if (got.isPresent()) {
                        prompts.addAll(got.get());
                        if (got.get().isEmpty()) why = "activated, but no target prompt";
                        break;
                    }
                } catch (RuntimeException e) {
                    why = "error: " + e.getMessage();
                }
            }
        }
        return new Result(card, prompts, prompts.isEmpty() ? why : null);
    }

    /**
     * Plays the opponent's passive first turn, then activates the card in the bot's Main Phase 1 and records the
     * selections that come before its chain link. Empty when the card isn't offered; an empty list when it activated
     * without a target.
     */
    static Optional<List<Prompted>> activate(DuelEngine engine, CardTags.Card card, Start start, List<Integer> mine,
                                             List<Integer> theirs, long seed) {
        int code = engine.catalogCode(card.code());
        List<BoardCard> me = new ArrayList<>(side(mine, true, start == Start.FIELD));
        for (int i = 0; i < 3; i++) me.add(new BoardCard(mine.get(7 + i), Zone.HAND, null, null, null));   // for discard costs
        switch (start) {
            case HAND -> me.add(new BoardCard(code, Zone.HAND, null, null, null));
            case SET -> me.add(new BoardCard(code, Zone.SPELL_TRAP, 2, true, null));
            case FIELD -> me.add(new BoardCard(code, Zone.MONSTER, 3, false, false));
            case GRAVE -> me.add(new BoardCard(code, Zone.GRAVEYARD, null, null, null));
        }
        Player bot = new Player(DuelSpec.Controller.BOT, null, new Deck(Collections.nCopies(40, MOKEY), null), null, 0, 0, null, me);
        Player them = new Player(DuelSpec.Controller.BOT, Bots.PASSIVE, new Deck(Collections.nCopies(40, MOKEY), null), null, 0, 0,
                null, side(theirs, false, false));
        DuelSpec spec = new DuelSpec(seed + 1, null, List.of(bot, them), 1);
        try (EngineDuel duel = engine.start(spec)) {
            int seat = duel.seatOf(0);
            Bot passive = Bots.create(Bots.PASSIVE, null, 2, Cards.of(engine));
            Bot answers = new RandomBot(seed, null);
            List<Message> out = duel.advance();
            boolean activating = false;
            List<List<CardRef>> selections = new ArrayList<>();
            Set<CardRef> chosen = new HashSet<>();
            boolean linked = false;   // the card's chain link is out; its target may still be asked after it
            Map<CardRef, Card> universe = null;
            for (int n = 0; n < 400 && !duel.finished(); n++) {
                Prompt p = duel.prompt().orElseThrow();
                Board board = duel.board(p.player());
                if (p.player() != seat) {
                    out = duel.answer(passive.answer(p, board));
                } else if (!activating) {
                    if (!(p instanceof SelectIdleCmd idle)) {
                        out = duel.answer(p instanceof SelectChain ? Answers.none() : answers.answer(p, board));
                        continue;
                    }
                    if (duel.turn() < 2) {
                        out = duel.answer(Answers.command(7, 0));
                        continue;
                    }
                    int i = activation(idle, card.code(), start);
                    if (i < 0) return Optional.empty();
                    universe = universe(duel, seat);
                    activating = true;
                    out = duel.answer(Answers.command(5, i));
                } else {
                    if (linked && (p instanceof SelectChain || p instanceof SelectIdleCmd)) return Optional.of(prompts(card, selections, chosen, universe, seat, start));
                    if (p instanceof SelectIdleCmd) return Optional.empty();   // backed out
                    if (p instanceof SelectCard sc) selections.add(sc.cards());
                    if (p instanceof SelectUnselectCard su) selections.add(su.select());
                    out = duel.answer(p instanceof SelectChain ? Answers.none() : answers.answer(p, board));
                }
                if (activating && DEBUG) {
                    System.err.println("PROMPT " + p);
                    for (Message m : out) System.err.println("  MSG " + m);
                }
                if (activating) for (Message m : out) if (m instanceof Message.BecomeTarget b) b.cards().forEach(c -> chosen.add(at(c)));
                if (activating && chained(out, seat, card.code())) linked = true;
            }
            return Optional.empty();
        }
    }

    /** The selections that picked a target (a cost or a placement picks none), each compared with the tag. */
    static List<Prompted> prompts(CardTags.Card card, List<List<CardRef>> selections, Set<CardRef> chosen,
                                  Map<CardRef, Card> universe, int seat, Start start) {
        List<Prompted> prompts = new ArrayList<>();
        for (List<CardRef> s : selections) {
            if (s.stream().noneMatch(r -> chosen.contains(at(r)))) continue;
            prompts.add(compare(card, s, universe, seat, start));
        }
        return prompts;
    }

    static int activation(SelectIdleCmd idle, int code, Start start) {
        int want = switch (start) {
            case HAND -> LOCATION_HAND;
            case SET -> LOCATION_SZONE;
            case FIELD -> LOCATION_MZONE;
            case GRAVE -> LOCATION_GRAVE;
        };
        for (int i = 0; i < idle.activatable().size(); i++) {
            CardRef c = idle.activatable().get(i).card();
            if (c.code() == code && c.location() == want) return i;
        }
        return -1;
    }

    static boolean chained(List<Message> out, int seat, int code) {
        return out.stream().anyMatch(m -> m instanceof Message.Chaining c && c.player() == seat && c.card().code() == code);
    }

    /**
     * Every card on the field, in the Graveyards and banished, each as its owner sees it (so face-down cards are
     * known), keyed by where it is.
     */
    static Map<CardRef, Card> universe(EngineDuel duel, int seat) {
        Map<CardRef, Card> all = new LinkedHashMap<>();
        for (int s : List.of(seat, 1 - seat)) {
            Board.Side own = duel.board(s).me();
            Stream.of(own.fieldMonsters(), own.fieldSpells(), own.graveyard().stream(), own.banished().stream())
                    .flatMap(x -> x).forEach(c -> all.put(at(c), c));
        }
        return all;
    }

    static CardRef at(Card c) {
        return new CardRef(0, c.controller(), c.location(), c.sequence(), 0);
    }

    static CardRef at(CardRef c) {
        return new CardRef(0, c.controller(), c.location(), c.sequence(), 0);
    }

    /** The tag effect that best fits one target prompt, and what it admits. */
    static Prompted compare(CardTags.Card card, List<CardRef> offered, Map<CardRef, Card> universe, int seat, Start start) {
        Prompted best = null;
        int bestDiff = Integer.MAX_VALUE;
        List<Card> cards = new ArrayList<>(universe.values());
        List<CardTags.Effect> candidates = new ArrayList<>();
        for (CardTags.Effect e : card.effects()) {
            if (!probeable(e)) continue;
            candidates.add(e);
            for (CardTags.Target t : e.also()) candidates.add(e.on(t));   // a further target's own prompt
        }
        if (card.equip() != null) {   // an Equip Spell's activation targets the monster it equips (YGO-200)
            List<String> fit = new ArrayList<>(card.equipFilter());
            if (!fit.contains("faceup")) fit.add("faceup");
            String side = switch (card.equip()) { case "own" -> "own"; case "opp" -> "opp"; default -> "both"; };
            candidates.add(new CardTags.Effect("activate", List.of("equip"), side, "monster", "target", 1, null, fit,
                    List.of(), null, null, false, false, false, List.of(), false, false, null, false, List.of()));
        }
        for (CardTags.Effect e : candidates) {
            List<Card> admitted = cards.stream().filter(c -> admits(e, c, seat, card.code(), start)).toList();
            Prompted p = new Prompted(offered, admitted, e, cards, seat, card.code());
            int diff = missing(p).size() + extra(p).size();
            if (diff < bestDiff) {
                best = p;
                bestDiff = diff;
            }
        }
        return best;
    }

    /** Whether the tag lets the bot target {@code c}: its side, its zone and its filters, the bot's reading. */
    static boolean admits(CardTags.Effect e, Card c, int seat, int probed, Start start) {
        boolean own = c.controller() == seat;
        String side = e.side() == null ? "both" : e.side();
        if (side.equals("own") && !own || side.equals("opp") && own) return false;
        String zone = e.zone();
        boolean inZone = switch (c.location()) {
            case LOCATION_MZONE -> zone.contains("monster") || zone.equals("field");
            case LOCATION_SZONE -> zone.contains("spelltrap") || zone.equals("field") || zone.contains("fieldzone") && c.sequence() == 5;
            case LOCATION_GRAVE -> zone.contains("grave");
            case LOCATION_REMOVED -> zone.contains("banished");
            default -> false;
        };
        if (!inZone) return false;
        return Values.passes(e, c, c);
    }

    /** The cards the engine offered that the tag rules out. */
    static List<CardRef> missing(Prompted p) {
        Set<CardRef> admitted = p.admitted().stream().map(TagAudit::at).collect(Collectors.toSet());
        Set<CardRef> known = p.universe().stream().map(TagAudit::at).collect(Collectors.toSet());
        return p.offered().stream().filter(r -> !admitted.contains(at(r)) && known.contains(at(r)) && r.code() != p.probed()).toList();
    }

    /** The cards the tag admits that the engine didn't offer. */
    static List<Card> extra(Prompted p) {
        Set<CardRef> offered = p.offered().stream().map(TagAudit::at).collect(Collectors.toSet());
        return p.admitted().stream().filter(c -> !offered.contains(at(c)) && c.code() != p.probed()).toList();
    }

    // ---- the report

    /** The cards corrected by hand in pools/tag-overrides.jsonl: their differences are known and meant. */
    static Set<Integer> corrected(Path overrides) throws java.io.IOException {
        Set<Integer> out = new HashSet<>();
        if (!Files.exists(overrides)) return out;
        for (String line : Files.readAllLines(overrides)) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\{\"code\":(\\d+)").matcher(line);
            if (m.find()) out.add(Integer.parseInt(m.group(1)));
        }
        return out;
    }

    /** The cards whose engine targets and tag targets differ, hand-corrected ones left out. */
    static List<Result> differences(List<Result> results, Set<Integer> corrected) {
        return results.stream().filter(r -> r.skipped() == null && r.mismatched() && !corrected.contains(r.card().code())).toList();
    }

    static String report(Path pool, List<Result> results, List<CardTags.Card> triggerOnly, Set<Integer> corrected) {
        StringBuilder out = new StringBuilder("# Tag audit (YGO-199)\n\n");
        List<Result> probed = results.stream().filter(r -> r.skipped() == null).toList();
        List<Result> wrong = differences(results, corrected);
        List<Result> meant = probed.stream().filter(r -> r.mismatched() && corrected.contains(r.card().code())).toList();
        out.append("Pool `").append(pool).append("`. ").append(results.size()).append(" cards with a targeting effect the bot ")
                .append("starts itself; ").append(probed.size()).append(" activated on the audit's boards; ").append(wrong.size())
                .append(" where the engine's targets and the tag's differ.\n\n")
                .append("Regenerate from `backend/`: `./gradlew :duel-service:tagAudit --args=\"out=pools/tag-audit.md\"`.\n\n");
        out.append("## Differences\n\n");
        for (Result r : wrong) {
            out.append("### ").append(r.card().name()).append(" (").append(r.card().code()).append(")\n\n");
            for (Prompted p : r.prompts()) {
                if (missing(p).isEmpty() && extra(p).isEmpty()) continue;
                CardTags.Effect e = p.effect();
                out.append("- tag: ").append(e.when()).append(" ").append(e.actions()).append(", side ").append(e.side())
                        .append(", zone ").append(e.zone()).append(", filter ").append(e.filter()).append('\n');
                Map<CardRef, Card> byPlace = p.universe().stream().collect(Collectors.toMap(TagAudit::at, c -> c, (a, b) -> a));
                if (!missing(p).isEmpty()) out.append("  - the engine offers, the tag rules out: ")
                        .append(missing(p).stream().map(r2 -> describe(byPlace.get(at(r2)), r2, p.seat())).collect(Collectors.joining("; "))).append('\n');
                if (!extra(p).isEmpty()) out.append("  - the tag admits, the engine doesn't offer: ")
                        .append(extra(p).stream().map(c -> describe(c, null, p.seat())).collect(Collectors.joining("; "))).append('\n');
            }
            out.append('\n');
        }
        if (!meant.isEmpty()) out.append("Hand-corrected in `pools/tag-overrides.jsonl`, so the difference is meant: ")
                .append(meant.stream().map(r -> r.card().name()).collect(Collectors.joining(", "))).append(".\n\n");
        out.append("## Not probed\n\nThe card never activated on the audit's boards (a condition, a cost or a timing they don't meet):\n\n");
        for (Result r : results) if (r.skipped() != null)
            out.append("- ").append(r.card().name()).append(" (").append(r.card().code()).append("): ").append(r.skipped()).append('\n');
        out.append("\nTargeting only from a trigger or a flip (not probed here):\n\n");
        out.append(triggerOnly.stream().map(CardTags.Card::name).collect(Collectors.joining(", "))).append("\n");
        return out.toString();
    }

    static String describe(Card c, CardRef r, int seat) {
        if (c == null) return String.valueOf(r);
        String where = switch (c.location()) {
            case LOCATION_MZONE -> (c.faceUp() ? "face-up " : "Set ") + (c.inAttack() ? "Attack" : "Defense") + " monster";
            case LOCATION_SZONE -> c.sequence() == 5 ? "Field Spell" : (c.faceUp() ? "face-up " : "Set ") + (c.isTrap() ? "Trap" : "Spell");
            case LOCATION_GRAVE -> "in the Graveyard";
            case LOCATION_REMOVED -> "banished";
            default -> "somewhere";
        };
        String stats = c.isMonster() ? String.format(" L%d %d/%d race 0x%x attr 0x%x", c.level(), c.attack(), c.defense(), c.race(), c.attribute()) : "";
        return (c.controller() == seat ? "mine: " : "theirs: ") + c.code() + " " + where + stats;
    }
}
