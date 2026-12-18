package com.ygoleague.duel.bot;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What each pool card's effects do, read from its script by {@code tools/card_tags.py} (YGO-119): the bot's card rules
 * (docs/bot-card-rules.md) work on these families (a wipe that hits both sides, removal that targets one monster, an
 * equip worth +1000 ATK) instead of on card names. Loaded once from {@code bot/card-tags.jsonl}; a card that isn't in
 * it has no tags, and the bot falls back to judging it by the board alone.
 */
public final class CardTags {

    /**
     * One effect of a card.
     *
     * @param when    its timing: {@code activate} (a Spell or Trap; {@code activate:summon} on a summon, {@code
     *                activate:attack} on an attack), {@code ignition}, {@code quick}, {@code flip}, {@code
     *                trigger:destroyed-by-battle}, {@code equip}, {@code continuous}...
     * @param actions what it does: destroy, banish, bounce, todeck, tograve, position, control, stat, cannot-attack,
     *                draw, search, damage, recover, specialsummon, negate, discard...
     * @param side    whose cards: opp, own, both, event (the cards the event is about: the summoned monster, the
     *                attacker)
     * @param zone    monster, spelltrap, field, hand, grave, deck, self
     * @param scope   all, target (the player picks, {@code count} of them), choose (picks without targeting), pick (the
     *                card decides: {@code pick}), event, attacker, self
     * @param pick    how a {@code pick} effect chooses: lowest-atk, highest-atk, highest-def, lowest-def, random
     * @param filter  what a card must be: faceup, facedown, attack, defense, spelltrap, monster, specialsummoned,
     *                equipped, token, race:MACHINE, attribute:DARK, level<=4, atk>=1500...
     * @param cost    lp:800, lp:half, discard:1, tribute:1, banish, counters...
     * @param atk     its ATK change, if it's a fixed number (equips, tricks)
     * @param def     its DEF change, if fixed
     * @param noAttackAfter using it stops the monster attacking this turn, and it can't be used after an attack (Black
     *                Luster Soldier - Envoy, Chaos Sorcerer: rule 26)
     * @param statVaries a stat change that isn't a fixed number, as the script writes it (Card Trooper: {@code ct*500})
     * @param forced  a mandatory trigger (Zaborg the Thunder Monarch must destroy a monster, its controller's if need be)
     * @param desc    which of the card's texts the effect shows (YGO-221): the engine names it in an activation, so a card
     *                with two effects of one timing (Castel's) is told apart; null on a card with one effect
     */
    /**
     * One more group of cards an effect targets besides its main one (YGO-199): Mystic Box destroys one of the
     * opponent's monsters (the effect's own side, zone and filter) and gives one of yours away (a Target: own monster,
     * control).
     */
    public record Target(List<String> actions, String side, String zone, Integer count, List<String> filter) {
        public boolean does(String action) {
            return actions.contains(action);
        }
    }

    public record Effect(String when, List<String> actions, String side, String zone, String scope, Integer count,
                         String pick, List<String> filter, List<String> cost, Integer atk, Integer def,
                         boolean untilEndOfTurn, boolean oncePerTurn, boolean conditional, List<Amount> amounts,
                         boolean doubtful, boolean noAttackAfter, String statVaries, boolean forced, List<Target> also,
                         Integer desc) {

        public Effect {
            also = also == null ? List.of() : List.copyOf(also);
        }

        public Effect(String when, List<String> actions, String side, String zone, String scope, Integer count,
                      String pick, List<String> filter, List<String> cost, Integer atk, Integer def,
                      boolean untilEndOfTurn, boolean oncePerTurn, boolean conditional, List<Amount> amounts,
                      boolean doubtful, boolean noAttackAfter, String statVaries, boolean forced, List<Target> also) {
            this(when, actions, side, zone, scope, count, pick, filter, cost, atk, def, untilEndOfTurn, oncePerTurn,
                    conditional, amounts, doubtful, noAttackAfter, statVaries, forced, also, null);
        }

        /** The effect as it acts on one of its further targets: that group's actions, side, zone, count and filter. */
        public Effect on(Target t) {
            return new Effect(when, t.actions(), t.side(), t.zone(), "target", t.count(), null, t.filter(), List.of(),
                    null, null, untilEndOfTurn, oncePerTurn, conditional, List.of(), doubtful, false, null, forced, List.of());
        }

        public boolean does(String action) {
            return actions.contains(action);
        }

        public boolean removes() {
            return actions.stream().anyMatch(REMOVAL::contains);
        }

        public boolean hasFilter(String f) {
            return filter.contains(f);
        }

        /** The LP it costs: a fixed amount, half the LP (-1), or none (0). */
        public int lpCost() {
            for (String c : cost) {
                if (c.equals("lp:half")) return -1;
                if (c.startsWith("lp:")) {
                    try {
                        return Integer.parseInt(c.substring(3));
                    } catch (NumberFormatException e) {
                        return 0;
                    }
                }
            }
            return 0;
        }

        /** Cards it discards from the hand as a cost. */
        public int discards() {
            int n = 0;
            for (String c : cost) if (c.startsWith("discard:")) n += parse(c.substring(8), 1);
            return n;
        }

        /** The damage it deals to {@code to} (opp or own), or null when the amount isn't fixed. */
        public Amount amount(String kind, String to) {
            for (Amount a : amounts) if (kind.equals(a.kind()) && to.equals(a.to())) return a;
            return null;
        }

        /** Whether it's one of the timings in {@code when} (activate:summon...), so a card with several is matched. */
        public boolean on(String event) {
            return when.equals(event) || when.endsWith(":" + event);
        }

        /** Xyz materials it detaches as a cost (YGO-221): Castel's 1 or 2. */
        public int detaches() {
            int n = 0;
            for (String c : cost) if (c.startsWith("detach:")) n += parse(c.substring(7), 1);
            return n;
        }

        /** Monsters it Tributes as a cost. */
        public int tributes() {
            int n = 0;
            for (String c : cost) if (c.startsWith("tribute:")) n += parse(c.substring(8), 1);
            return n;
        }
    }

    /**
     * An amount an effect deals, gains or draws: {@code kind} damage, recover or draw, {@code to} opp or own. {@code
     * value} when it's fixed; otherwise {@code each} per {@code per} when the reader followed it (YGO-120): per
     * opp-monster (Just Desserts), turn (Wave-Motion Cannon's turn counter), attacker-atk (Magic Cylinder), target-atk.
     */
    public record Amount(String kind, Integer value, String to, Integer each, String per) {
        public Amount(String kind, Integer value, String to) {
            this(kind, value, to, null, null);
        }
    }

    /**
     * A Tribute Summon a monster's script adds beside its Level's (rule 23): {@code tributes} of them; {@code effect}
     * when its summon effect needs this way (Gilford the Lightning's 3), {@code only} when it replaces the Level's way
     * (the Wicked Gods' 3). A way with no Tributes for a Level 5+ monster (YGO-178): {@code atk} the ATK it's set to
     * (Fusilier Dragon's 1400) or null, {@code leaves} when it's sent away at the End Phase (Majestic Mech - Ohka),
     * {@code selfDamage} what that deals the bot (Mist Archfiend's 1000), {@code alone} when it must be the only card in
     * the hand (Swift Gaia).
     */
    public record TributeSummon(int tributes, boolean effect, boolean only, Integer atk, boolean leaves, int selfDamage, boolean alone) {
        public TributeSummon(int tributes, boolean effect, boolean only) {
            this(tributes, effect, only, null, false, 0, false);
        }
    }

    /**
     * How a monster answers being targeted (YGO-232): {@code kind} untargetable, negates-targeting (Superancient Deepsea
     * King Coelacanth, the Archfiends), destroyed-when-targeted (Spirit Reaper) or grants-untargetable (Lord of D.: other
     * monsters); {@code by} whose effects it refuses (opp, any); {@code types} the cards it answers (spell, trap,
     * monster; empty: any); {@code chance} a die's odds (null: always); {@code cost} what it costs (tribute:1).
     */
    public record Protection(String kind, String by, List<String> types, Double chance, List<String> cost) {
        public Protection {
            types = types == null ? List.of() : List.copyOf(types);
            cost = cost == null ? List.of() : List.copyOf(cost);
        }

        /** Whether it answers a card of this kind (spell, trap, monster). */
        public boolean answers(String type) {
            return types.isEmpty() || types.contains(type);
        }
    }

    /**
     * A card's tags: its kind (spell, trap, effect...), whom it can be equipped to, its effects, and its own Tribute
     * Summons. {@code needsMaterial} (YGO-221): an Xyz Monster that loses something with no material left (Number 39:
     * Utopia is destroyed when attacked, Tiras loses its protection). {@code protect} (YGO-232): how it answers being
     * targeted.
     */
    public record Card(int code, String name, String kind, String equip, List<Effect> effects, List<TributeSummon> tributeSummons,
                       List<String> sets, List<String> equipFilter, boolean needsMaterial, List<Protection> protect) {
        public Card {
            sets = sets == null ? List.of() : List.copyOf(sets);
            equipFilter = equipFilter == null ? List.of() : List.copyOf(equipFilter);
            protect = protect == null ? List.of() : List.copyOf(protect);
        }

        public Card(int code, String name, String kind, String equip, List<Effect> effects, List<TributeSummon> tributeSummons,
                    List<String> sets, List<String> equipFilter, boolean needsMaterial) {
            this(code, name, kind, equip, effects, tributeSummons, sets, equipFilter, needsMaterial, List.of());
        }

        public Card(int code, String name, String kind, String equip, List<Effect> effects, List<TributeSummon> tributeSummons,
                    List<String> sets, List<String> equipFilter) {
            this(code, name, kind, equip, effects, tributeSummons, sets, equipFilter, false);
        }

        public Card(int code, String name, String kind, String equip, List<Effect> effects, List<TributeSummon> tributeSummons) {
            this(code, name, kind, equip, effects, tributeSummons, List.of(), List.of());
        }

        public Card(int code, String name, String kind, String equip, List<Effect> effects) {
            this(code, name, kind, equip, effects, List.of(), List.of(), List.of());
        }
    }

    static final Set<String> REMOVAL = Set.of("destroy", "banish", "bounce", "todeck", "tograve");

    private static final String RESOURCE = "/bot/card-tags.jsonl";
    private static volatile CardTags shared;

    private final Map<Integer, Card> cards;
    private final int nextTurnBaseline;

    CardTags(Map<Integer, Card> cards, int nextTurnBaseline) {
        this.cards = Map.copyOf(cards);
        this.nextTurnBaseline = nextTurnBaseline;
    }

    /** The tags shipped with the service, loaded once. */
    public static CardTags shipped() {
        CardTags t = shared;
        if (t == null) {
            synchronized (CardTags.class) {
                if (shared == null) shared = load();
                t = shared;
            }
        }
        return t;
    }

    /** No tags at all: the bot judges every card by the board alone. */
    public static CardTags none() {
        return new CardTags(Map.of(), 1900);
    }

    public Optional<Card> card(int code) {
        return Optional.ofNullable(cards.get(code));
    }

    /**
     * Whether the card with {@code code} belongs to one of the archetypes in {@code names} ("SET_BLACKWING", or
     * "SET_PHOTON|SET_GALAXY"), sub-archetypes resolved by card_tags.py (YGO-200); empty for a card not in the pools.
     */
    public Optional<Boolean> inArchetype(int code, String names) {
        Card c = cards.get(code);
        if (c == null) return Optional.empty();
        for (String n : names.split("\\|")) if (c.sets().contains(n.trim())) return Optional.of(true);
        return Optional.of(false);
    }

    /** Every tagged card (the tag audit, YGO-199). */
    public java.util.Collection<Card> all() {
        return cards.values();
    }

    /** A card's effects, or none. */
    public List<Effect> effects(int code) {
        Card c = cards.get(code);
        return c == null ? List.of() : c.effects();
    }

    /**
     * The ATK that beats 95% of the pool's Level 1-4 monsters: what the opponent can likely summon next turn without a
     * Tribute (rule 5). 1900 for the March 2008 pool.
     */
    public int nextTurnBaseline() {
        return nextTurnBaseline;
    }

    private static CardTags load() {
        try (InputStream in = CardTags.class.getResourceAsStream(RESOURCE)) {
            if (in == null) return none();
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static CardTags parse(String jsonl) {
        JsonMapper json = JsonMapper.builder().build();
        Map<Integer, Card> cards = new HashMap<>();
        int baseline = 1900;
        for (String line : jsonl.split("\n")) {
            if (line.isBlank()) continue;
            JsonNode n = json.readTree(line);
            if (n.has("meta")) {
                baseline = n.get("meta").path("nextTurnBaseline").asInt(baseline);
                continue;
            }
            List<Effect> effects = new ArrayList<>();
            for (JsonNode e : n.path("effects")) effects.add(effect(e));
            int code = n.get("code").asInt();
            List<TributeSummon> summons = new ArrayList<>();
            for (JsonNode t : n.path("tributeSummons"))
                summons.add(new TributeSummon(t.path("tributes").asInt(), t.path("effect").asBoolean(false), t.path("only").asBoolean(false),
                        t.has("atk") ? t.path("atk").asInt() : null, t.path("leaves").asBoolean(false), t.path("selfDamage").asInt(0),
                        t.path("alone").asBoolean(false)));
            cards.put(code, new Card(code, n.path("name").asString(""), n.path("kind").asString(""),
                    n.path("equip").asString(null), List.copyOf(effects), List.copyOf(summons), strings(n.path("sets")),
                    strings(n.path("equipFilter")), n.path("needsMaterial").asBoolean(false), protections(n.path("protect"))));
        }
        return new CardTags(cards, baseline);
    }

    private static Effect effect(JsonNode e) {
        JsonNode stat = e.path("stat");
        List<Amount> amounts = new ArrayList<>();
        for (JsonNode a : e.path("amounts")) {
            for (String kind : List.of("damage", "recover", "draw")) {
                if (a.has(kind)) {
                    JsonNode v = a.get(kind);
                    amounts.add(new Amount(kind, v.isInt() ? v.asInt() : null, a.path("to").asString("?"),
                            a.has("each") ? a.get("each").asInt() : null, a.path("per").asString(null)));
                }
            }
        }
        return new Effect(e.path("when").asString(""), strings(e.path("actions")), e.path("side").asString(null),
                e.path("zone").asString(null), e.path("scope").asString(null),
                e.has("count") && e.get("count").isInt() ? e.get("count").asInt() : null, e.path("pick").asString(null),
                strings(e.path("filter")), strings(e.path("cost")),
                stat.has("atk") ? stat.get("atk").asInt() : null, stat.has("def") ? stat.get("def").asInt() : null,
                e.path("untilEndOfTurn").asBoolean(false), e.path("oncePerTurn").asBoolean(false),
                e.path("conditional").asBoolean(false), List.copyOf(amounts), e.has("review"),
                e.path("noAttackAfter").asBoolean(false), e.path("statVaries").asString(null),
                e.path("forced").asBoolean(false), targets(e.path("also")), e.has("desc") ? e.get("desc").asInt() : null);
    }

    private static List<Protection> protections(JsonNode protect) {
        List<Protection> out = new ArrayList<>();
        for (JsonNode p : protect)
            out.add(new Protection(p.path("kind").asString(""), p.path("by").asString("any"), strings(p.path("types")),
                    p.has("chance") ? p.get("chance").asDouble() : null, strings(p.path("cost"))));
        return List.copyOf(out);
    }

    /** How the card with {@code code} answers being targeted (YGO-232); empty for most cards. */
    public List<Protection> protection(int code) {
        Card c = cards.get(code);
        return c == null ? List.of() : c.protect();
    }

    private static List<Target> targets(JsonNode also) {
        List<Target> out = new ArrayList<>();
        for (JsonNode t : also) {
            out.add(new Target(strings(t.path("actions")), t.path("side").asString(null), t.path("zone").asString(null),
                    t.has("count") && t.get("count").isInt() ? t.get("count").asInt() : null, strings(t.path("filter"))));
        }
        return out;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode s : array) out.add(s.asString());
        return List.copyOf(out);
    }

    private static int parse(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
