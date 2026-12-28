package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Board.Side;
import com.ygoleague.duel.engine.CdbCards;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The bot's rule coverage (YGO-143): for every card of a duel pool, how the bot decides to use each of its effects.
 * Either a card rule judges it (docs/bot-card-rules.md), or it falls through to the generic fallback, which uses it
 * whenever the engine offers it: the cards behind Theo's practice-duel surprises (two Skill Drains, After the Struggle
 * on turn 1, Lily paying in Defense Position, Metalmorph on his monster). The routing is the bot's own ({@link
 * CardRules#family} and the special cases {@link GenericBot} checks), so the report can't drift from what the bot does.
 * Writes {@code pools/rule-coverage.md}: the fallback cards, the most powerful (by Gauntlet tier) first, with what the
 * fallback does with them and what in their tags may go wrong.
 */
public final class RuleCoverage {

    /** Where an effect can be offered to the bot. */
    enum Context { MAIN_PHASE, RESPONSE }

    /** How the bot decides one effect in one context: a rule (named), or the fallback. */
    record Route(Context context, String rule, String does) {
        boolean fallback() {
            return rule == null;
        }
    }

    /** One card's routes and the risks its tags show. */
    record Coverage(int code, String name, String kind, List<Route> routes, List<String> flags) {
        boolean fallback() {
            return routes.stream().anyMatch(Route::fallback);
        }

        boolean activatable() {
            return !routes.isEmpty();
        }
    }

    private static final int TYPE_QUICKPLAY = 0x10000, TYPE_CONTINUOUS = 0x20000;

    private final CardTags tags;
    private final Cards cards;
    private final CardRules rules;
    private final CoverageRules coverage;

    RuleCoverage(CardTags tags, Cards cards) {
        this.tags = tags;
        this.cards = cards;
        this.rules = new CardRules(new Values(tags), cards);
        this.coverage = new CoverageRules(rules, cards);
        this.extraDeck = new ExtraDeckRules(rules, cards, tags);
    }

    private final ExtraDeckRules extraDeck;

    /** How the bot routes each of a card's activations, the way {@link GenericBot#answer} does. */
    Coverage cover(int code, String name) {
        CardData d = cards.card(code).orElse(new CardData(code, name, 0, 0, 0, 0, 0, 0));
        CardTags.Card tagged = tags.card(code).orElse(null);
        List<CardTags.Effect> effects = tagged == null ? List.of() : tagged.effects();
        String kind = tagged != null ? tagged.kind() : (d.type() & TYPE_TRAP) != 0 ? "trap" : (d.type() & TYPE_SPELL) != 0 ? "spell" : "monster";
        List<Route> routes = new ArrayList<>();
        boolean spell = (d.type() & TYPE_SPELL) != 0, trap = (d.type() & TYPE_TRAP) != 0;
        if (spell || trap) {
            // Activating it: a Spell from the hand, a Trap (or Quick-Play Spell) Set on the field.
            int location = spell && (d.type() & TYPE_QUICKPLAY) == 0 ? LOCATION_HAND : LOCATION_SZONE;
            Card card = new Card(code, 0, location, 1, POS_FACEDOWN, true, d.type(), 0, 0, 0, 0, 0);
            routes.add(route(Context.MAIN_PHASE, card));
            if (trap || (d.type() & TYPE_QUICKPLAY) != 0) routes.add(route(Context.RESPONSE, card));
            // A face-up card's own effects (Wave-Motion Cannon, Toon Table of Contents...).
            if (effects.stream().anyMatch(e -> e.when().equals("ignition") || e.when().startsWith("quick"))) {
                Card up = new Card(code, 0, LOCATION_SZONE, 1, POS_FACEUP, true, d.type(), 0, 0, 0, 0, 0);
                if (effects.stream().anyMatch(e -> e.when().equals("ignition"))) routes.add(route(Context.MAIN_PHASE, up));
                if (effects.stream().anyMatch(e -> e.when().startsWith("quick"))) routes.add(route(Context.RESPONSE, up));
            }
        } else {
            Card up = new Card(code, 0, LOCATION_MZONE, 0, POS_FACEUP_ATTACK, true, d.type(), d.level(), d.attribute(),
                    d.race(), d.attack(), d.defense());
            boolean ignition = effects.stream().anyMatch(e -> e.when().equals("ignition"));
            boolean quick = effects.stream().anyMatch(e -> e.when().startsWith("quick"));
            // A Scale's effect (YGO-274): the tags don't tell it from the monster's, so a Pendulum monster whose
            // ignition effect the Scale rule takes is routed there instead of from the Monster Zone.
            Route scale = null;
            if ((d.type() & ExtraDeckRules.TYPE_PENDULUM) != 0 && ignition) {
                Card set = new Card(code, 0, LOCATION_SZONE, 0, POS_FACEUP, true, d.type(), d.level(), d.attribute(),
                        d.race(), d.attack(), d.defense());
                scale = route(Context.MAIN_PHASE, set);
                if (scale.rule() != null) routes.add(scale);
            }
            // YGO-273: a hand trap's quick effect is used from the hand, on a play worth stopping, and kept in the
            // bot's own Main Phase.
            boolean handTrap = quick && rules.handTraps().is(code);
            String quickDoes = effects.stream().filter(e -> e.when().startsWith("quick")).findFirst()
                    .map(e -> String.join(", ", e.actions())).orElse("an untagged effect");
            boolean fromField = ignition || quick && !handTrap;
            if (fromField && (scale == null || scale.rule() == null)) routes.add(route(Context.MAIN_PHASE, up));
            if (handTrap) {
                routes.add(new Route(Context.MAIN_PHASE, "hand trap: kept for the opponent's play (YGO-273)", quickDoes));
                routes.add(new Route(Context.RESPONSE, "hand trap: on a play worth stopping (YGO-273)", quickDoes));
            } else if (quick) routes.add(route(Context.RESPONSE, up));
        }
        return new Coverage(code, name, kind, routes, flags(code, d, tagged, routes));
    }

    private Route route(Context context, Card card) {
        Activatable a = new Activatable(card.ref(), 0, 0);
        Board board = board(card, context == Context.MAIN_PHASE);
        int code = card.code();
        // The special cases GenericBot checks before its fallback (YGO-119..141).
        String does = rules.effectOf(a, board).map(e -> String.join(", ", e.actions()))
                .orElse(card.location() == LOCATION_MZONE || card.faceUp() ? "an untagged effect" : "places itself (no tagged activation)");
        if (rules.neverUsed(a)) return new Route(context, "never used (rule 25)", does);
        if (rules.isStandingTrap(code)) return new Route(context, "standing Trap timing (YGO-123)", does);
        if (code == CardRules.AFTER_THE_STRUGGLE) return new Route(context, "After the Struggle (YGO-141)", does);
        if (code == CardRules.ROPE_OF_LIFE) return new Route(context, "Rope of Life: blocks lethal, or worth the hand (YGO-162)", does);
        if (card.location() == LOCATION_MZONE && rules.battleBoost(code) != null) return new Route(context, "battle boost (YGO-141)", does);
        if (rules.isDodge(a, board)) return new Route(context, "dodge when threatened (YGO-121)", does);
        if (rules.millBoost(code) > 0) return new Route(context, "Card Trooper's mill (rule 25)", does);
        if (extraDeck.isScaleEffect(a, board) && extraDeck.leavesScales(a, board))
            return new Route(context, "Scale effect: after the Pendulum Summon (YGO-274)", does);
        CardRules.Family family = rules.family(a, board);
        if (family == CardRules.Family.OTHER) {
            CoverageRules.Cover cover = coverage.cover(code);   // YGO-145
            return new Route(context, cover == null ? null : cover.label, does);
        }
        return new Route(context, family.name().toLowerCase().replace('_', '/'), does);
    }

    /** What in a card's tags can go wrong when the fallback uses it whenever it's offered. */
    private List<String> flags(int code, CardData d, CardTags.Card tagged, List<Route> routes) {
        Set<String> out = new LinkedHashSet<>();
        if (tagged == null || tagged.effects().isEmpty()) {
            if (!routes.isEmpty()) out.add("no tags: the bot knows nothing of its effects");
            return List.copyOf(out);
        }
        for (CardTags.Effect e : tagged.effects()) {
            boolean activated = e.when().startsWith("activate") || e.when().equals("ignition") || e.when().startsWith("quick");
            if (!activated) continue;
            int lp = e.lpCost();
            if (lp > 0) out.add("pays " + lp + " LP");
            if (lp < 0) out.add("pays half its LP");
            if (e.discards() > 0) out.add("discards");
            if (e.tributes() > 0) out.add("Tributes");
            if ("both".equals(e.side())) out.add("affects both sides");
            boolean helps = (e.atk() != null && e.atk() > 0) || e.does("equip") || e.does("battle-protect");
            if (helps && !"own".equals(e.side()) && ("target".equals(e.scope()) || "choose".equals(e.scope())))
                out.add("its target may be the opponent's");
            if (e.when().contains("damage")) out.add("damage step");
            if (e.doubtful()) out.add("doubtful tags");
        }
        if ((d.type() & TYPE_CONTINUOUS) != 0) {
            Card set = new Card(code, 0, LOCATION_SZONE, 1, POS_FACEDOWN, true, d.type(), 0, 0, 0, 0, 0);
            Card up = new Card(code, 0, LOCATION_SZONE, 0, POS_FACEUP, true, d.type(), 0, 0, 0, 0, 0);
            Board two = new Board(0, 0, MAIN1, 3, new int[]{8000, 8000}, side(List.of(set, up)), side(List.of()), List.of(), List.of());
            out.add(rules.redundantCopy(new Activatable(set.ref(), 0, 0), two)
                    ? "Continuous (a second copy waits, unless it has a target)" : "Continuous (copies stack)");
        }
        return List.copyOf(out);
    }

    /** The bot's board with {@code card} on it: its own Main Phase 1, or the opponent's turn. */
    private static Board board(Card card, boolean myTurn) {
        List<Card> mine = card.location() == LOCATION_HAND ? List.of() : List.of(card);
        Side me = side(mine);
        if (card.location() == LOCATION_HAND)
            me = new Side(me.monsters(), me.spells(), List.of(card), 1, List.of(), List.of(), 30, 0);
        return new Board(0, myTurn ? 0 : 1, MAIN1, 3, new int[]{8000, 8000}, me, side(List.of()), List.of(), List.of());
    }

    private static Side side(List<Card> cards) {
        List<Card> monsters = new ArrayList<>(Arrays.asList(new Card[7]));
        List<Card> spells = new ArrayList<>(Arrays.asList(new Card[8]));
        for (Card c : cards) (c.location() == LOCATION_MZONE ? monsters : spells).set(c.sequence(), c);
        return new Side(monsters, spells, List.of(), 0, List.of(), List.of(), 30, 0);
    }

    // ---- the report

    /** A pool's cards (pools/*.tsv: passcode, kind, name). */
    static Map<Integer, String> pool(Path tsv) throws IOException {
        Map<Integer, String> out = new TreeMap<>();
        for (String line : Files.readAllLines(tsv)) {
            String[] f = line.split("\t");
            if (f.length >= 3 && f[0].matches("\\d+")) out.put(Integer.parseInt(f[0]), f[2]);
        }
        return out;
    }

    /** Gauntlet tiers by passcode (6 Forbidden ... 1), from the ratings CSV; a missing card has none (0). */
    static Map<Integer, Integer> tiers(Path csv) throws IOException {
        Map<Integer, Integer> out = new HashMap<>();
        if (csv == null || !Files.exists(csv)) return out;
        List<String> lines = Files.readAllLines(csv);
        List<String> head = List.of(lines.getFirst().split(","));
        int tier = head.indexOf("tier"), passcode = head.indexOf("passcode");
        for (String line : lines.subList(1, lines.size())) {
            List<String> f = csvFields(line);
            if (f.size() <= Math.max(tier, passcode)) continue;
            try {
                out.put(Integer.parseInt(f.get(passcode).trim()), Integer.parseInt(f.get(tier).trim()));
            } catch (NumberFormatException ignored) {
                // an unrated row
            }
        }
        return out;
    }

    private static List<String> csvFields(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else quoted = !quoted;
            } else if (ch == ',' && !quoted) {
                out.add(cur.toString());
                cur.setLength(0);
            } else cur.append(ch);
        }
        out.add(cur.toString());
        return out;
    }

    String report(String poolName, Map<Integer, String> pool, Map<Integer, Integer> tiers) {
        List<Coverage> all = pool.entrySet().stream().map(e -> cover(e.getKey(), e.getValue())).toList();
        List<Coverage> activatable = all.stream().filter(Coverage::activatable).toList();
        List<Coverage> fallback = new ArrayList<>(activatable.stream().filter(Coverage::fallback).toList());
        fallback.sort(Comparator.comparingInt((Coverage c) -> -tiers.getOrDefault(c.code(), 0)).thenComparing(Coverage::name));
        Map<String, Integer> byRule = new TreeMap<>();
        for (Coverage c : activatable)
            for (Route r : c.routes()) if (!r.fallback()) byRule.merge(r.rule(), 1, Integer::sum);

        StringBuilder s = new StringBuilder();
        s.append("# Bot rule coverage: ").append(poolName).append("\n\n");
        s.append("Generated by `./gradlew :duel-service:botRuleCoverage` (YGO-143); don't edit by hand. Every card of the pool, run\n");
        s.append("through the bot's own routing: either a card rule judges its effect (docs/bot-card-rules.md), or the generic\n");
        s.append("fallback uses it whenever the engine offers it. The fallback cards are listed below, the highest Gauntlet tier\n");
        s.append("first, with what the fallback does and what in their tags may go wrong.\n\n");
        s.append("- Cards in the pool: ").append(all.size()).append("\n");
        s.append("- With an effect the bot activates: ").append(activatable.size()).append("\n");
        s.append("- Judged by a rule everywhere: ").append(activatable.size() - fallback.size()).append("\n");
        s.append("- **Left to the fallback somewhere: ").append(fallback.size()).append("**");
        Map<Integer, Long> byTier = new TreeMap<>(java.util.Collections.reverseOrder());
        for (Coverage c : fallback) byTier.merge(tiers.getOrDefault(c.code(), 0), 1L, Long::sum);
        s.append(" (by Gauntlet tier: ").append(String.join(", ", byTier.entrySet().stream()
                .map(e -> (e.getKey() == 0 ? "unrated" : "tier " + e.getKey()) + " " + e.getValue()).toList())).append(")\n");
        long untagged = fallback.stream().filter(c -> c.flags().stream().anyMatch(f -> f.startsWith("no tags"))).count();
        s.append("- Of those, with no tags at all (the bot can't judge them until they're tagged): ").append(untagged).append("\n\n");
        s.append("The fallback, by where the card is offered:\n\n");
        s.append("- **Main Phase:** used at once, up to twice a turn (a Spell from the hand, a Set Trap, a monster's or a\n");
        s.append("  face-up card's effect).\n");
        s.append("- **Response:** a Trap or Quick-Play Spell is chained in response to any action of the opponent's (a summon,\n");
        s.append("  an attack, a chain link, the end of their turn); a monster's quick effect is used at the first chance.\n\n");
        s.append("Routes judged by rules: ");
        s.append(String.join(", ", byRule.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).toList())).append(".\n\n");
        s.append("| Tier | Card | Kind | Fallback | Does | Flags |\n|---|---|---|---|---|---|\n");
        for (Coverage c : fallback) {
            int tier = tiers.getOrDefault(c.code(), 0);
            String where = String.join(", ", c.routes().stream().filter(Route::fallback)
                    .map(r -> r.context() == Context.MAIN_PHASE ? "Main Phase" : "Response").distinct().toList());
            String does = String.join("; ", c.routes().stream().filter(Route::fallback).map(Route::does).distinct().toList());
            s.append("| ").append(tier == 0 ? "–" : tier).append(" | ").append(c.name()).append(" (").append(c.code()).append(") | ")
                    .append(c.kind()).append(" | ").append(where).append(" | ").append(does).append(" | ")
                    .append(String.join("; ", c.flags())).append(" |\n");
        }
        return s.toString();
    }

    /** {@code args}: the BabelCDB folder, the pools folder, the Gauntlet ratings CSV. Writes pools/rule-coverage.md. */
    public static void main(String[] args) throws Exception {
        Cards cards = CdbCards.open(Path.of(args[0]));
        Path pools = Path.of(args[1]);
        Map<Integer, Integer> tiers = tiers(args.length > 2 ? Path.of(args[2]) : null);
        RuleCoverage coverage = new RuleCoverage(CardTags.shipped(), cards);
        StringBuilder out = new StringBuilder();
        try (var files = Files.list(pools)) {
            for (Path tsv : files.filter(p -> p.toString().endsWith(".tsv")).sorted().toList()) {
                String name = tsv.getFileName().toString().replaceFirst("\\.tsv$", "");
                out.append(coverage.report(name, pool(tsv), tiers)).append("\n");
            }
        }
        Path file = pools.resolve("rule-coverage.md");
        Files.writeString(file, out.toString().stripTrailing() + "\n");
        System.out.println("Wrote " + file);
    }
}
