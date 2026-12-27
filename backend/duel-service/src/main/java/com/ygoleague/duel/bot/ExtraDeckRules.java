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
 *       the other Scale already set, one monster in range is enough; setting both now, the pair has to bring one
 *       (YGO-275; two before), and the two Scales are the pair that brings the most (the weaker monsters, on ties). A Pendulum monster the bot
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
            Judged j = judge(data(ref.code()), materials(data(ref.code()), board), board, specials);
            if (j.score() == null) {
                rejected.accept(i, j.why());
                continue;
            }
            int score = j.score();
            String why = j.why();
            if (score > bestScore) {
                if (best != null) rejected.accept(best.index(), "a better Synchro or Xyz was offered");
                bestScore = score;
                best = new Pick(i, why);
            } else rejected.accept(i, "a better Synchro or Xyz was offered");
        }
        return best;
    }

    /**
     * Whether a Synchro or Xyz is worth making from {@code materials}, and how good it is: {@code score} null when it
     * isn't (then {@code why} says why not). Worth it when it's stronger (ATK) than each material, or (YGO-221) when its
     * removal effect, plus the monster left, outweighs the materials. The score: ATK plus the effect's gain, and 10,000
     * more when it beats their strongest monster (the next one if its effect removes that one).
     */
    record Judged(Integer score, String why) {}

    Judged judge(CardData d, List<Card> materials, Board board, List<CardRef> specials) {
        int attack = rules.stats().attack(d.code(), board.seat(), board);
        int strongest = materials.stream().mapToInt(Card::attack).max().orElse(0);
        CardRules.Verdict effect = effectNow(d.code(), board, specials);
        boolean stronger = attack > strongest;
        // For its effect, the monsters that go into it count: what it removes and the monster left must outweigh them.
        // (by their better stat: a monster in Defense Position isn't worth less as a material)
        int materialValue = materials.stream().mapToInt(c -> Math.max(Values.CARD, Math.max(c.attack(), c.defense()))).sum();
        int net = effect == null ? 0 : effect.gain() + attack - materialValue;
        boolean worthIt = effect != null && net > 0;
        if (!stronger && !worthIt) {
            return new Judged(null, "not stronger than its materials (" + attack + " against " + strongest + ")"
                    + (effect == null ? "" : ", and its effect doesn't make up for them (" + effect.why()
                    + "; materials " + materialValue + ")"));
        }
        // The monster to beat: their strongest face-up one, the next if its effect removes that one.
        CardRef removed = worthIt ? effect.target() : null;
        int threat = board.opponent().fieldMonsters().filter(c -> c.faceUp() && (removed == null || !c.ref().equals(removed)))
                .mapToInt(Card::attack).max().orElse(0);
        int gain = worthIt ? effect.gain() : 0;
        return new Judged(attack + gain + (attack > threat ? 10_000 : 0),
                (stronger ? attack + " ATK over materials of at most " + strongest : attack + " ATK")
                        + (worthIt ? "; its effect " + effect.why() : ""));
    }

    // ---- Summoning toward a Synchro or Xyz (YGO-272)

    /**
     * A Normal Summon that completes a Synchro or Xyz worth making this turn: the monster's index among the idle
     * prompt's summonable ones, the Extra Deck monster it's for, the bot's monsters already on the field that go with
     * it, and why.
     */
    record Setup(int index, CardData target, List<Card> fieldMaterials, String why) {}

    /**
     * The Normal Summon to make for a Synchro or Xyz this turn (YGO-272; Theo, 2026-12-27: yes, over the strongest
     * summon; the weakest monster that works; deck plans may say otherwise), or null. Only the monsters
     * {@code withoutTribute} says can be summoned without a Tribute are tried. Of the Synchros and Xyz in the bot's own
     * Extra Deck that the summon completes with its face-up monsters, the best that {@link #judge} finds worth making;
     * on ties, the summon that costs least. An Extra Deck monster whose materials the script names in a way not read
     * ({@link #spec}) isn't planned for: the engine might not offer it.
     */
    Setup setup(List<CardRef> summonable, Board board, java.util.function.IntPredicate withoutTribute) {
        List<Card> field = board.me().fieldMonsters().filter(c -> c.faceUp() && c.known()).toList();
        Setup best = null;
        int bestScore = Integer.MIN_VALUE, bestCost = Integer.MAX_VALUE;
        for (int i = 0; i < summonable.size(); i++) {
            if (!withoutTribute.test(i) || rules.keptInHand(summonable.get(i).code(), board)) continue;   // YGO-273
            Card inHand = board.find(summonable.get(i));
            if (inHand == null || !inHand.known()) continue;
            Card summoned = onField(inHand);
            List<Card> mine = new ArrayList<>(field);
            mine.add(summoned);
            for (Card e : board.me().extra()) {
                if ((e.type() & (TYPE_SYNCHRO | TYPE_XYZ)) == 0 || e.faceUp()) continue;
                CardData d = data(e.code());
                Spec spec = spec(d);
                if (spec == null) continue;
                List<Card> materials = materialsWith(spec, mine, summoned);
                if (materials == null) continue;
                Judged j = judge(d, materials, board, List.of());
                if (j.score() == null) continue;
                int cost = rules.tributeValue(summoned);
                if (j.score() > bestScore || j.score() == bestScore && cost < bestCost) {
                    bestScore = j.score();
                    bestCost = cost;
                    List<Card> already = materials.stream().filter(c -> !same(c, summoned)).toList();
                    best = new Setup(i, d, already, "for " + d.name() + ": " + j.why());
                }
            }
        }
        return best;
    }

    /** The monster in hand as it would be once Normal Summoned: face-up in Attack Position, in no zone yet. */
    private static Card onField(Card c) {
        return new Card(c.code(), c.controller(), LOCATION_MZONE, -1, POS_FACEUP_ATTACK, true, c.type(), c.level(),
                c.attribute(), c.race(), c.attack(), c.defense(), List.of(), null, List.of(), 0, List.of(), c.lscale(),
                c.rscale(), c.owner());
    }

    /**
     * What a Synchro or Xyz needs (YGO-272), read from its script's procedure: an Xyz, {@code count} monsters of its
     * Rank's Level passing {@code material}; a Synchro, one Tuner passing {@code tuner} and between {@code min} and
     * {@code max} non-Tuners passing {@code material}, their Levels adding up to its own. The filters read are none,
     * a Type, an Attribute or a Race ({@code aux.FilterBoolFunctionEx(Card.IsRace,RACE_DRAGON)}); anything else
     * (an archetype, a card's own function, an alternative procedure) reads as null.
     */
    record Spec(boolean xyz, int level, int count, java.util.function.Predicate<Card> tuner,
                java.util.function.Predicate<Card> material, int min, int max) {}

    private static final String FILTER = "nil|aux\\.FilterBoolFunctionEx\\(Card\\.Is(?:Race|Attribute|Type),\\s*[A-Z_|]+\\)";
    private static final Pattern XYZ_SPEC = Pattern.compile(
            "Xyz\\.AddProcedure\\(c,\\s*(" + FILTER + "),\\s*(\\d+),\\s*(\\d+)\\s*[,)]");
    private static final Pattern SYNCHRO_SPEC = Pattern.compile(
            "Synchro\\.AddProcedure\\(c,\\s*(" + FILTER + "),\\s*1,\\s*1,\\s*(Synchro\\.NonTuner\\(nil\\)|Synchro\\.NonTunerEx\\("
                    + "Card\\.Is(?:Race|Attribute|Type),\\s*[A-Z_|]+\\)),\\s*(\\d+),\\s*(\\d+)\\s*\\)");
    private static final Pattern FILTER_PARTS = Pattern.compile("Card\\.Is(Race|Attribute|Type),\\s*([A-Z_|]+)");

    /** Each Extra Deck monster's procedure, read once (the hard bot asks at every decision of its playouts). */
    private final java.util.Map<Integer, java.util.Optional<Spec>> specs = new java.util.HashMap<>();

    Spec spec(CardData d) {
        return specs.computeIfAbsent(d.code(), code -> java.util.Optional.ofNullable(readSpec(d))).orElse(null);
    }

    private Spec readSpec(CardData d) {
        String script = cards.script(d.code()).orElse("");
        int level = d.level() & 0xff;
        if ((d.type() & TYPE_XYZ) != 0) {
            Matcher m = XYZ_SPEC.matcher(script);
            if (!m.find() || Integer.parseInt(m.group(2)) != level) return null;
            var material = filter(m.group(1));
            return material == null ? null : new Spec(true, level, Integer.parseInt(m.group(3)), c -> false, material, 0, 0);
        }
        Matcher m = SYNCHRO_SPEC.matcher(script);
        if (!m.find()) return null;
        var tuner = filter(m.group(1));
        var material = filter(m.group(2).equals("Synchro.NonTuner(nil)") ? "nil" : m.group(2));
        if (tuner == null || material == null) return null;
        return new Spec(false, level, 0, tuner, material, Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
    }

    /** A material filter as the script writes it: always true for nil; null for one that isn't read. */
    private static java.util.function.Predicate<Card> filter(String text) {
        if (text.equals("nil")) return c -> true;
        Matcher m = FILTER_PARTS.matcher(text);
        if (!m.find()) return null;
        long mask = 0;
        for (String name : m.group(2).split("\\|")) {
            Long v = CONSTANTS.get(name.trim());
            if (v == null) return null;
            mask |= v;
        }
        long bits = mask;
        return switch (m.group(1)) {
            case "Race" -> c -> (c.race() & bits) != 0;
            case "Attribute" -> c -> (c.attribute() & bits) != 0;
            default -> c -> (c.type() & bits) != 0;
        };
    }

    /** The script constants the filters use (the card scripts' constant.lua). */
    private static final java.util.Map<String, Long> CONSTANTS = java.util.Map.ofEntries(
            java.util.Map.entry("ATTRIBUTE_EARTH", 0x1L), java.util.Map.entry("ATTRIBUTE_WATER", 0x2L),
            java.util.Map.entry("ATTRIBUTE_FIRE", 0x4L), java.util.Map.entry("ATTRIBUTE_WIND", 0x8L),
            java.util.Map.entry("ATTRIBUTE_LIGHT", 0x10L), java.util.Map.entry("ATTRIBUTE_DARK", 0x20L),
            java.util.Map.entry("ATTRIBUTE_DIVINE", 0x40L),
            java.util.Map.entry("RACE_WARRIOR", 0x1L), java.util.Map.entry("RACE_SPELLCASTER", 0x2L),
            java.util.Map.entry("RACE_FAIRY", 0x4L), java.util.Map.entry("RACE_FIEND", 0x8L),
            java.util.Map.entry("RACE_ZOMBIE", 0x10L), java.util.Map.entry("RACE_MACHINE", 0x20L),
            java.util.Map.entry("RACE_AQUA", 0x40L), java.util.Map.entry("RACE_PYRO", 0x80L),
            java.util.Map.entry("RACE_ROCK", 0x100L), java.util.Map.entry("RACE_WINGEDBEAST", 0x200L),
            java.util.Map.entry("RACE_PLANT", 0x400L), java.util.Map.entry("RACE_INSECT", 0x800L),
            java.util.Map.entry("RACE_THUNDER", 0x1000L), java.util.Map.entry("RACE_DRAGON", 0x2000L),
            java.util.Map.entry("RACE_BEAST", 0x4000L), java.util.Map.entry("RACE_BEASTWARRIOR", 0x8000L),
            java.util.Map.entry("RACE_DINOSAUR", 0x10000L), java.util.Map.entry("RACE_FISH", 0x20000L),
            java.util.Map.entry("RACE_SEASERPENT", 0x40000L), java.util.Map.entry("RACE_REPTILE", 0x80000L),
            java.util.Map.entry("RACE_PSYCHIC", 0x100000L), java.util.Map.entry("RACE_DIVINE", 0x200000L),
            java.util.Map.entry("RACE_WYRM", 0x800000L),
            java.util.Map.entry("TYPE_NORMAL", 0x10L), java.util.Map.entry("TYPE_EFFECT", 0x20L),
            java.util.Map.entry("TYPE_TUNER", (long) TYPE_TUNER), java.util.Map.entry("TYPE_SYNCHRO", (long) TYPE_SYNCHRO),
            java.util.Map.entry("TYPE_XYZ", (long) TYPE_XYZ), java.util.Map.entry("TYPE_PENDULUM", (long) TYPE_PENDULUM));

    /**
     * The least valuable materials for {@code spec} among {@code mine} that include {@code must} (the monster about to be
     * summoned), or null when there are none. Tokens are never an Xyz's material; an Xyz is never a Synchro's.
     */
    List<Card> materialsWith(Spec spec, List<Card> mine, Card must) {
        if (spec.xyz()) {
            List<Card> fit = mine.stream().filter(c -> (c.type() & (TYPE_XYZ | TYPE_TOKEN)) == 0 && (c.level() & 0xff) == spec.level()
                    && spec.material().test(c)).sorted(Comparator.comparingInt(rules::tributeValue)).toList();
            if (fit.stream().noneMatch(c -> same(c, must)) || fit.size() < spec.count()) return null;
            List<Card> out = new ArrayList<>(List.of(must));
            for (Card c : fit) if (out.size() < spec.count() && !same(c, must)) out.add(c);
            return out;
        }
        List<Card> usable = mine.stream().filter(c -> (c.type() & TYPE_XYZ) == 0 && (c.level() & 0xff) > 0).toList();
        List<Card> tuners = usable.stream().filter(c -> (c.type() & TYPE_TUNER) != 0 && spec.tuner().test(c)).toList();
        List<Card> others = usable.stream().filter(c -> (c.type() & TYPE_TUNER) == 0 && spec.material().test(c)).toList();
        List<Card> best = null;
        int bestCost = Integer.MAX_VALUE;
        for (Card tuner : tuners) {
            int need = spec.level() - (tuner.level() & 0xff);
            int n = Math.min(others.size(), 10);
            for (int mask = 1; mask < (1 << n); mask++) {
                int count = Integer.bitCount(mask);
                if (count < spec.min() || count > spec.max()) continue;
                int sum = 0, cost = rules.tributeValue(tuner);
                List<Card> set = new ArrayList<>(List.of(tuner));
                for (int j = 0; j < n; j++) {
                    if ((mask & (1 << j)) == 0) continue;
                    sum += others.get(j).level() & 0xff;
                    cost += rules.tributeValue(others.get(j));
                    set.add(others.get(j));
                }
                if (sum != need || set.stream().noneMatch(c -> same(c, must)) || cost >= bestCost) continue;
                bestCost = cost;
                best = set;
            }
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

    /** Whether {@code a} is a Scale's own effect: activated from a face-up Pendulum card in the bot's Spell & Trap Zone. */
    boolean isScaleEffect(Activatable a, Board board) {
        if (a.card().location() != LOCATION_SZONE) return false;
        Card c = board.find(a.card());
        return c != null && c.faceUp() && (c.type() & TYPE_PENDULUM) != 0;
    }

    /**
     * Whether the Scale's effect takes Scales out of their zones (YGO-274): it destroys the bot's own cards (the
     * Igknights destroy both Scales, Lizardraw and Wisdom-Eye Magician themselves, Luster Pendulum the other one,
     * the Metalfoes a face-up card the bot picks), or Special Summons the Scale itself (Performapal Whim Witch).
     */
    boolean leavesScales(Activatable a, Board board) {
        return rules.effectOf(a, board).map(e -> e.does("destroy") && "own".equals(e.side())
                || e.does("specialsummon") && "self".equals(e.zone())).orElse(false);
    }

    /**
     * Whether the Scale's effect picks one of the bot's own face-up cards to destroy (the Metalfoes: "another" face-up
     * card, never itself).
     */
    boolean targetsOwnCard(Activatable a, Board board) {
        return rules.effectOf(a, board).map(e -> e.does("destroy") && "own".equals(e.side()) && "target".equals(e.scope()))
                .orElse(false);
    }

    /**
     * What a Scale's effect that {@link #targetsOwnCard picks a card of the bot's} destroys (YGO-274): a Pendulum card,
     * which goes to the Extra Deck face-up: the other Scale first, then the weakest face-up Pendulum monster. Null when
     * there's none: it would destroy a card that's gone for good (a monster, a Spell), so it isn't used.
     */
    CardRef ownTarget(Activatable a, Board board) {
        Card self = board.find(a.card());
        for (Card c : scales(board)) if (self == null || !same(c, self)) return c.ref();
        return board.me().fieldMonsters().filter(c -> c.faceUp() && (c.type() & TYPE_PENDULUM) != 0)
                .min(Comparator.comparingInt(ExtraDeckRules::value)).map(Card::ref).orElse(null);
    }

    /**
     * When a Scale's effect that {@link #leavesScales takes Scales away} waits (YGO-274): null to use it now, else why
     * not. It waits for this turn's Pendulum Summon while the Scales set bring something (or would, with the other
     * Scale in hand set first); once the bot has Pendulum Summoned (or the Scales bring nothing, so a better one can
     * take the zone) it's used, as the fallback did. The
     * Pendulum monsters it destroys go to the Extra Deck face-up, to be Pendulum Summoned again.
     */
    String scaleEffectWaits(Board board, boolean pendulumSummoned) {
        if (pendulumSummoned) return null;
        if (pendulumWorthIt(board)) return "waits for this turn's Pendulum Summon";
        for (Card c : board.me().hand())   // the other Scale is in hand, to be set first
            if (c.known() && (c.type() & TYPE_PENDULUM) != 0 && scales(board).size() == 1 && scaleVerdict(c, board) == null)
                return "waits for the other Scale and this turn's Pendulum Summon";
        return null;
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
        // YGO-275: a pair that brings one monster now is set too. The Scales stay for the turns after, when the Extra
        // Deck's Pendulum monsters come back with what's drawn (2,000 paired duels per matchup: +1 to +2 points in three
        // of four, the fourth even, against two then).
        if (bestPair == null || bestCount < 1) return "two Scales would bring nothing";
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

    /** A monster that does its work from the hand (Effect Veiler, {@link HandTraps}): it stays in hand. */
    boolean handTrap(int code) {
        return rules.handTraps().is(code);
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
