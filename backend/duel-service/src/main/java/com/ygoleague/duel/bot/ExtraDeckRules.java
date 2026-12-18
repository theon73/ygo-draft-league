package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The Extra Deck and Pendulum decisions (YGO-220, Theo 2026-12-17: "pretty eager"; the Pendulum rules as proposed).
 * Before this the bot made the first Synchro or Xyz the engine offered (Abyss Dweller over Utopia), Pendulum Summoned
 * one monster of three in range, and put Odd-Eyes in a Scale with nothing to summon. docs/bot-card-rules.md,
 * "Extra Deck and Pendulum".
 *
 * <ul>
 *   <li><b>Synchro and Xyz:</b> made when the monster is stronger than each of the materials it would take (the least
 *       valuable that fit), or (YGO-221) when its removal effect would be worth a card now, materials paid. The best of
 *       those offered: one that beats their strongest monster first (the next one if its effect removes that), then
 *       ATK plus what its effect gains.
 *   <li><b>Scales:</b> a Pendulum monster goes to a Scale only when the range then lets the bot Pendulum Summon: with
 *       the other Scale already set, one monster in range is enough; setting both now, the pair has to bring two, and
 *       the two Scales are the pair that brings the most (the weaker monsters, on ties). A Pendulum monster the bot
 *       could summon that's stronger than anything the range brings is summoned, not set.
 *   <li><b>Pendulum Summon:</b> every monster in range except a hand trap, the strongest first, up to the free zones.
 * </ul>
 */
final class ExtraDeckRules {

    static final int TYPE_TUNER = 0x1000, TYPE_SYNCHRO = 0x2000, TYPE_XYZ = 0x800000, TYPE_PENDULUM = 0x1000000,
            TYPE_TOKEN = 0x4000, TYPE_MONSTER = 0x1;
    private static final Pattern XYZ_PROCEDURE = Pattern.compile("Xyz\\.AddProcedure\\(c,[^,]*,\\s*(\\d+)\\s*,\\s*(\\d+)");

    private final CardRules rules;
    private final Cards cards;
    private final CardTags tags;

    ExtraDeckRules(CardRules rules, Cards cards, CardTags tags) {
        this.rules = rules;
        this.cards = cards;
        this.tags = tags;
    }

    // ---- Synchro and Xyz

    /** A Synchro or Xyz worth making: its index among the special summons, and why. */
    record Pick(int index, String why) {}

    /** Whether the special summon offered is a Synchro or Xyz Summon from the Extra Deck. */
    boolean isExtraDeckSummon(CardRef ref) {
        return ref.location() == LOCATION_EXTRA && (data(ref.code()).type() & (TYPE_SYNCHRO | TYPE_XYZ)) != 0;
    }

    /**
     * The best Synchro or Xyz Summon worth making among {@code specials} (the idle prompt's special summons), or null.
     * {@code rejected} hears each one turned down, with why.
     */
    Pick bestExtraDeck(List<CardRef> specials, Board board, java.util.function.BiConsumer<Integer, String> rejected) {
        Pick best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < specials.size(); i++) {
            CardRef ref = specials.get(i);
            if (!isExtraDeckSummon(ref)) continue;
            CardData d = data(ref.code());
            int attack = rules.stats().attack(d.code(), board.seat(), board);
            List<Card> materials = materials(d, board);
            int strongest = materials.stream().mapToInt(Card::attack).max().orElse(0);
            CardRules.Verdict effect = effectNow(d.code(), board, specials);
            boolean stronger = attack > strongest;
            // For its effect, the monsters that go into it count: what it removes and the monster left must outweigh them.
            // (by their better stat: a monster in Defense Position isn't worth less as a material)
            int materialValue = materials.stream().mapToInt(c -> Math.max(Values.CARD, Math.max(c.attack(), c.defense()))).sum();
            int net = effect == null ? 0 : effect.gain() + attack - materialValue;
            boolean worthIt = effect != null && net > 0;
            if (!stronger && !worthIt) {
                rejected.accept(i, "not stronger than its materials (" + attack + " against " + strongest + ")"
                        + (effect == null ? "" : ", and its effect doesn't make up for them (" + effect.why()
                        + "; materials " + materialValue + ")"));
                continue;
            }
            // The monster to beat: their strongest face-up one, the next if its effect removes that one.
            CardRef removed = worthIt ? effect.target() : null;
            int threat = board.opponent().fieldMonsters().filter(c -> c.faceUp() && (removed == null || !c.ref().equals(removed)))
                    .mapToInt(Card::attack).max().orElse(0);
            int gain = worthIt ? effect.gain() : 0;
            int score = attack + gain + (attack > threat ? 10_000 : 0);
            String why = (stronger ? attack + " ATK over materials of at most " + strongest : attack + " ATK")
                    + (worthIt ? "; its effect " + effect.why() : "");
            if (score > bestScore) {
                if (best != null) rejected.accept(best.index(), "a better Synchro or Xyz was offered");
                bestScore = score;
                best = new Pick(i, why);
            } else rejected.accept(i, "a better Synchro or Xyz was offered");
        }
        return best;
    }

    /**
     * What the best of the monster's own removal effects would do now (YGO-221), as the removal rules judge it with its
     * materials as the cost: an Ignition or Quick Effect usable once it's summoned (Castel, Diamond Dire Wolf, Gauntlet
     * Launcher). Null when it has none that would be used.
     */
    CardRules.Verdict effectNow(int code, Board board, List<CardRef> specials) {
        // Battle first (rules 2-3): a monster that one of the Synchros or Xyz offered beats in battle this turn needs no
        // effect. Not on the first turn, when nothing attacks.
        boolean canAttack = board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
        int strongestBody = !canAttack ? 0 : specials.stream().filter(this::isExtraDeckSummon)
                .mapToInt(r -> rules.stats().attack(r.code(), board.seat(), board)).max().orElse(0);
        CardRules.Verdict best = null;
        for (CardTags.Effect e : tags.effects(code)) {
            if (!e.when().equals("ignition") && !e.when().startsWith("quick")) continue;
            if (CardRules.family(e, "xyz") != CardRules.Family.REMOVAL) continue;
            CardRules.Verdict v = rules.removal(e, null, false, null, board);
            if (!v.use()) continue;
            Card target = v.target() == null ? null : board.find(v.target());
            if (target != null && target.isMonster() && target.faceUp() && target.inAttack() && target.attack() < strongestBody) continue;
            if (best == null || v.gain() > best.gain()) best = v;
        }
        return best;
    }

    /**
     * The materials the bot would use (the least valuable that fit, as it picks them): for an Xyz, the cheapest of its
     * face-up monsters of the Rank's Level, as many as its procedure asks (2 when the script doesn't say); for a Synchro,
     * the cheapest Tuner and non-Tuners whose Levels add up to its Level. Card-specific material conditions aren't
     * read; the engine only offers a summon it has materials for.
     */
    List<Card> materials(CardData d, Board board) {
        List<Card> mine = board.me().fieldMonsters().filter(c -> c.faceUp() && c.known()).sorted(Comparator.comparingInt(rules::tributeValue)).toList();
        int level = d.level() & 0xff;
        if ((d.type() & TYPE_XYZ) != 0) {
            int count = xyzCount(d.code());
            List<Card> fit = mine.stream().filter(c -> (c.type() & TYPE_XYZ) == 0 && (c.level() & 0xff) == level).toList();
            return fit.subList(0, Math.min(count, fit.size()));
        }
        List<Card> tuners = mine.stream().filter(c -> (c.type() & TYPE_TUNER) != 0).toList();
        List<Card> others = mine.stream().filter(c -> (c.type() & TYPE_TUNER) == 0 && (c.type() & TYPE_XYZ) == 0).toList();
        List<Card> best = List.of();
        int bestCost = Integer.MAX_VALUE;
        for (Card tuner : tuners) {
            int need = level - (tuner.level() & 0xff);
            for (int mask = 0; mask < (1 << Math.min(others.size(), 10)); mask++) {
                int sum = 0, cost = rules.tributeValue(tuner);
                List<Card> set = new ArrayList<>(List.of(tuner));
                for (int j = 0; j < others.size() && j < 10; j++) {
                    if ((mask & (1 << j)) == 0) continue;
                    sum += others.get(j).level() & 0xff;
                    cost += rules.tributeValue(others.get(j));
                    set.add(others.get(j));
                }
                if (sum == need && need > 0 && cost < bestCost) {
                    bestCost = cost;
                    best = set;
                }
            }
        }
        return best;
    }

    /** How many materials an Xyz's procedure asks for (its script's {@code Xyz.AddProcedure}); 2 when it doesn't say. */
    int xyzCount(int code) {
        Matcher m = XYZ_PROCEDURE.matcher(cards.script(code).orElse(""));
        return m.find() ? Integer.parseInt(m.group(2)) : 2;
    }

    // ---- Pendulum

    /** Whether the special summon offered is a Pendulum Summon (offered on a Scale). */
    boolean isPendulumSummon(CardRef ref) {
        return ref.location() == LOCATION_SZONE && (data(ref.code()).type() & TYPE_PENDULUM) != 0;
    }

    /** Whether the activation is a Pendulum monster in hand going to a Scale. */
    boolean isScaleActivation(Activatable a) {
        return a.card().location() == LOCATION_HAND && (data(a.card().code()).type() & TYPE_PENDULUM) != 0
                && (data(a.card().code()).type() & TYPE_MONSTER) != 0;
    }

    /** The bot's Scales set now. */
    List<Card> scales(Board board) {
        return board.me().fieldSpells().filter(c -> c.faceUp() && (c.type() & TYPE_PENDULUM) != 0).toList();
    }

    /**
     * Whether to set the Pendulum monster in hand as a Scale (the rules above); null when it should, else why not.
     */
    String scaleVerdict(Card card, Board board) {
        List<Card> set = scales(board);
        if (set.size() >= 2) return "both Scales are set";
        if (set.size() == 1) {
            List<Card> brings = inRange(scale(set.getFirst()), scale(card), List.of(card), board);
            if (brings.isEmpty()) return "the range would bring nothing the bot has";
            if (betterAsMonster(card, brings, board)) return "it's stronger summoned than what the range brings";
            return null;
        }
        // Neither set: the pair of Pendulum monsters in hand that brings the most, the weaker monsters on ties.
        List<Card> pendulums = board.me().hand().stream().filter(c -> c.known() && (c.type() & TYPE_PENDULUM) != 0).toList();
        Card[] bestPair = null;
        int bestCount = 0, bestCost = Integer.MAX_VALUE;
        for (int i = 0; i < pendulums.size(); i++) {
            for (int j = i + 1; j < pendulums.size(); j++) {
                Card a = pendulums.get(i), b = pendulums.get(j);
                List<Card> brings = inRange(scale(a), scale(b), List.of(a, b), board);
                int cost = value(a) + value(b);
                if (brings.size() > bestCount || brings.size() == bestCount && cost < bestCost) {
                    bestPair = new Card[] {a, b};
                    bestCount = brings.size();
                    bestCost = cost;
                }
            }
        }
        if (bestPair == null || bestCount < 2) return "two Scales would bring fewer than two monsters";
        if (!same(bestPair[0], card) && !same(bestPair[1], card)) return "another pair of Scales brings more";
        return null;
    }

    /** The monsters the bot could Pendulum Summon with Scales {@code a} and {@code b}: hand (but {@code not}) and face-up Extra Deck. */
    List<Card> inRange(int a, int b, List<Card> not, Board board) {
        int low = Math.min(a, b), high = Math.max(a, b);
        List<Card> out = new ArrayList<>();
        for (Card c : board.me().hand()) {
            if (!c.known() || !c.isMonster() || not.stream().anyMatch(n -> same(n, c)) || handTrap(c.code())) continue;
            int level = c.level() & 0xff;
            if ((c.type() & (TYPE_XYZ | TYPE_TOKEN)) == 0 && level > low && level < high) out.add(c);
        }
        for (Card c : board.me().extra()) {
            int level = c.level() & 0xff;
            if (c.faceUp() && (c.type() & TYPE_PENDULUM) != 0 && (c.type() & TYPE_XYZ) == 0 && level > low && level < high) out.add(c);
        }
        return out;
    }

    /** Whether the Scales set now (as they read on the field) let the bot Pendulum Summon something it wants. */
    boolean pendulumWorthIt(Board board) {
        List<Card> set = scales(board);
        return set.size() == 2 && !inRange(set.get(0).lscale(), set.get(1).rscale(), List.of(), board).isEmpty();
    }

    /**
     * The Pendulum Summon's picks among {@code offered} (the cards the engine lets it choose still): every one but a
     * hand trap, the strongest first.
     */
    List<Integer> pendulumPicks(List<CardRef> offered, Board board) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < offered.size(); i++) if (!handTrap(offered.get(i).code())) order.add(i);
        order.sort(Comparator.comparingInt((Integer i) -> rules.stats().better(offered.get(i).code(), board.seat(), board)).reversed());
        return order;
    }

    /**
     * A monster that does its work from the hand (Effect Veiler): an effect activated by sending or discarding itself,
     * as a quick effect or a trigger. It stays in hand.
     */
    boolean handTrap(int code) {
        return tags.effects(code).stream().anyMatch(e -> (e.when().startsWith("quick") || e.when().startsWith("trigger"))
                && (e.cost().contains("send-self") || e.cost().contains("discard-self")));
    }

    /**
     * Whether the Pendulum monster is worth more summoned now than set: the bot can summon it (Level 4 or lower, or the
     * monsters to Tribute) and it's stronger than everything the range would bring.
     */
    private boolean betterAsMonster(Card card, List<Card> brings, Board board) {
        int level = card.level() & 0xff;
        int tributes = level <= 4 ? 0 : level <= 6 ? 1 : 2;
        if (board.me().fieldMonsters().count() < tributes) return false;
        int attack = card.attack();
        return brings.stream().allMatch(c -> c.attack() < attack);
    }

    /**
     * A Scale for planning a pair: the printed one (Stargazer Magician reads 4 while alone in a Pendulum Zone, its own
     * effect, and is back to 1 once Timegazer Magician joins it), else what the board shows.
     */
    private int scale(Card c) {
        int printed = cards.scale(c.code());
        return printed > 0 ? printed : c.lscale();
    }

    private static int value(Card c) {
        return Math.max(c.attack(), c.defense());
    }

    private static boolean same(Card a, Card b) {
        return a.controller() == b.controller() && a.location() == b.location() && a.sequence() == b.sequence();
    }

    private CardData data(int code) {
        return cards.card(code).orElse(new CardData(code, null, 0, 0, 0, 0, 0, 0));
    }
}
