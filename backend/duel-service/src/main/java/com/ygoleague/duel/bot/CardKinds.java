package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.DuelEngine.CardData;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a card does, as a few numbers the learned bot's model reads (YGO-232, design doc "What it reads"): its kind of
 * card, its printed stats, the kinds of effect its tags describe and how it answers being targeted. Every card is
 * described this way, so a card the model never saw is never a blank. One instance per pool's tags; the description of
 * a code is worked out once.
 */
final class CardKinds {

    /**
     * The kinds of effect, in order: each is a number in a card's description, and the unseen pool counts each
     * ({@link UnseenPool}).
     */
    static final List<String> KINDS = List.of("stops-attack", "on-summon", "wipe", "removal", "spelltrap-removal",
            "negate", "burn", "special-summon", "draw-search", "control", "stat-trick", "hand-disruption", "lp-gain");

    /** The printed part of a card's description, by name in order. */
    static final List<String> STATIC = staticNames();

    static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_FUSION = 0x40, TYPE_RITUAL = 0x80, TYPE_FLIP = 0x200000,
            TYPE_TUNER = 0x1000, TYPE_SYNCHRO = 0x2000, TYPE_TOKEN = 0x4000, TYPE_XYZ = 0x800000,
            TYPE_PENDULUM = 0x1000000, TYPE_LINK = 0x4000000, TYPE_QUICKPLAY = 0x10000, TYPE_CONTINUOUS = 0x20000,
            TYPE_EQUIP = 0x40000, TYPE_FIELD = 0x80000, TYPE_COUNTER = 0x100000;

    private final CardTags tags;
    private final Cards cards;
    private final Map<Integer, float[]> described = new ConcurrentHashMap<>();
    private final Map<Integer, boolean[]> kinds = new ConcurrentHashMap<>();

    CardKinds(CardTags tags, Cards cards) {
        this.tags = tags;
        this.cards = cards;
    }

    private static List<String> staticNames() {
        List<String> n = new java.util.ArrayList<>(List.of("monster", "spell", "trap", "normal", "effect", "extra-deck",
                "ritual", "flip", "tuner", "pendulum", "token", "quickplay", "continuous", "equip", "field", "counter",
                "level", "base-atk", "base-def"));
        for (String k : KINDS) n.add("does:" + k);
        n.addAll(List.of("when:ignition", "when:quick", "when:trigger", "when:continuous", "when:flip",
                "protect:untargetable", "protect:negates-targeting", "protect:destroyed-when-targeted",
                "protect:grants-untargetable"));
        return List.copyOf(n);
    }

    /** The card's printed description (the {@link #STATIC} numbers); all zero for a code the engine doesn't know. */
    float[] of(int code) {
        return described.computeIfAbsent(code, this::describe);
    }

    /** Which of the {@link #KINDS} the card's effects are. */
    boolean[] kinds(int code) {
        return kinds.computeIfAbsent(code, this::kindsOf);
    }

    /** Whether the card is a Monster (by the engine's data; false for an unknown code). */
    boolean isMonster(int code) {
        return cards.card(code).map(d -> (d.type() & 0x1) != 0).orElse(false);
    }

    /** The card's printed ATK, or 0. */
    int baseAttack(int code) {
        return cards.card(code).map(CardData::attack).orElse(0);
    }

    private float[] describe(int code) {
        float[] v = new float[STATIC.size()];
        CardData d = cards.card(code).orElse(null);
        if (d == null) return v;
        int t = d.type(), i = 0;
        boolean monster = (t & 0x1) != 0;
        v[i++] = flag(monster);
        v[i++] = flag((t & 0x2) != 0);
        v[i++] = flag((t & 0x4) != 0);
        v[i++] = flag(monster && (t & TYPE_NORMAL) != 0);
        v[i++] = flag(monster && (t & TYPE_EFFECT) != 0);
        v[i++] = flag(monster && (t & (TYPE_FUSION | TYPE_SYNCHRO | TYPE_XYZ | TYPE_LINK)) != 0);
        v[i++] = flag((t & TYPE_RITUAL) != 0);
        v[i++] = flag(monster && (t & TYPE_FLIP) != 0);
        v[i++] = flag(monster && (t & TYPE_TUNER) != 0);
        v[i++] = flag(monster && (t & TYPE_PENDULUM) != 0);
        v[i++] = flag((t & TYPE_TOKEN) != 0);
        v[i++] = flag(!monster && (t & TYPE_QUICKPLAY) != 0);
        v[i++] = flag(!monster && (t & TYPE_CONTINUOUS) != 0);
        v[i++] = flag(!monster && (t & TYPE_EQUIP) != 0);
        v[i++] = flag(!monster && (t & TYPE_FIELD) != 0);
        v[i++] = flag(!monster && (t & TYPE_COUNTER) != 0);
        v[i++] = monster ? (d.level() & 0xff) / 12f : 0;
        v[i++] = monster ? Math.max(0, d.attack()) / 3000f : 0;
        v[i++] = monster ? Math.max(0, d.defense()) / 3000f : 0;
        for (boolean k : kinds(code)) v[i++] = flag(k);
        List<CardTags.Effect> effects = tags.effects(code);
        v[i++] = flag(effects.stream().anyMatch(e -> e.when().equals("ignition")));
        v[i++] = flag(effects.stream().anyMatch(e -> e.when().startsWith("quick")));
        v[i++] = flag(effects.stream().anyMatch(e -> e.when().startsWith("trigger")));
        v[i++] = flag(effects.stream().anyMatch(e -> e.when().equals("continuous")));
        v[i++] = flag(effects.stream().anyMatch(e -> e.when().equals("flip")));
        for (String p : List.of("untargetable", "negates-targeting", "destroyed-when-targeted", "grants-untargetable")) {
            double strength = 0;
            for (CardTags.Protection pr : tags.protection(code)) {
                if (!pr.kind().equals(p)) continue;
                double s = pr.chance() == null ? 1 : pr.chance();
                if (!pr.types().isEmpty() && pr.types().size() < 3) s *= pr.types().size() / 3.0;   // answers only some cards
                strength = Math.max(strength, s);
            }
            v[i++] = (float) strength;
        }
        return v;
    }

    private boolean[] kindsOf(int code) {
        boolean[] k = new boolean[KINDS.size()];
        for (CardTags.Effect e : tags.effects(code)) {
            boolean atThem = "opp".equals(e.side()) || "both".equals(e.side()) || "event".equals(e.side());
            String zone = e.zone() == null ? "" : e.zone();
            boolean monsters = zone.contains("monster") || zone.equals("field");
            boolean spellTraps = zone.contains("spelltrap") || zone.equals("field") || zone.contains("fieldzone")
                    || e.hasFilter("spelltrap");
            boolean answer = e.removes() || e.does("negate") || e.does("position") || e.does("cannot-attack");
            if (e.on("attack") && answer || e.does("cannot-attack") && "continuous".equals(e.when()) && !"own".equals(e.side()))
                k[0] = true;
            if (e.on("summon") && (e.removes() || e.does("negate"))) k[1] = true;
            if (e.removes() && atThem && monsters && "all".equals(e.scope())) k[2] = true;
            if (e.removes() && atThem && monsters && !"all".equals(e.scope())) k[3] = true;
            if (e.removes() && atThem && spellTraps) k[4] = true;
            if (e.does("negate")) k[5] = true;
            if (e.does("damage") && e.amounts().stream().anyMatch(a -> "opp".equals(a.to()))) k[6] = true;
            if (e.does("specialsummon")) k[7] = true;
            if (e.does("draw") || e.does("search")) k[8] = true;
            if (e.does("control")) k[9] = true;
            if (e.does("stat") && e.untilEndOfTurn()) k[10] = true;
            if (e.does("discard") && "opp".equals(e.side())) k[11] = true;
            if (e.does("recover")) k[12] = true;
        }
        return k;
    }

    private static float flag(boolean b) {
        return b ? 1f : 0f;
    }
}
