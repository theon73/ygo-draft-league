package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The learned bot's description of a board (YGO-232, Phase 1; design doc "What it reads"): a few hundred numbers, each
 * with a name, that the model reads to judge the chance this seat wins. One per seat of a duel, shown every board that
 * seat is shown ({@link #see}), so it remembers what the bot remembers ({@link Memory}: cards seen face-up, the
 * opponent's hand cards it was shown) and no more.
 * <p>
 * <b>Fair information</b> (docs/bot-card-rules.md, Theo's decisions): it knows its own decklist, unordered; the
 * opponent's decklist, Main and Extra Deck, as they entered the duel; every card shown so far; and counts (cards in each
 * hand, Set cards, cards left in each deck). Never the order of a deck, or which listed card is in a hand or face-down.
 * {@code NoPeekingEngineTest} builds the same position with different hidden cards and checks the numbers match.
 * <p>
 * The same code describes a board when the simulations write training data and when the bot plays, so the model never
 * sees a different world in a live duel.
 */
final class BoardFeatures {

    /** The zones each side is described by, pooled over their cards. */
    private static final List<String> ZONES = List.of("monsters", "spelltraps", "hand", "grave", "banished");
    /** What each card in a zone adds to its pool besides its printed description. */
    private static final List<String> DYNAMIC = List.of("atk", "def", "faceup", "attack-position");

    /** Card descriptions by tag set, shared by every seat of every duel: a card's printed description never changes. */
    private static final Map<CardTags, CardKinds> KINDS = new java.util.concurrent.ConcurrentHashMap<>();

    private final CardTags tags;
    private final Cards cards;
    private final CardKinds kinds;
    private final Memory memory = new Memory();
    private final Values values;
    private final Map<Integer, Integer> theirMain, theirExtra;
    private int turn = -1;
    private boolean normalSummonUsed;

    /**
     * @param ownMain    the seat's own Main Deck as built (null: unknown)
     * @param theirMain  the opponent's Main Deck as they entered the duel (null: unknown)
     * @param theirExtra the opponent's Extra Deck (null: none or unknown)
     */
    BoardFeatures(CardTags tags, Cards cards, List<Integer> ownMain, List<Integer> theirMain, List<Integer> theirExtra) {
        this.tags = tags;
        this.cards = cards;
        this.kinds = KINDS.computeIfAbsent(tags, t -> new CardKinds(t, cards));
        this.values = new Values(tags, memory);
        if (ownMain != null) memory.knowDeck(ownMain);
        this.theirMain = theirMain == null ? null : counts(theirMain);
        this.theirExtra = counts(theirExtra == null ? List.of() : theirExtra);
    }

    /**
     * One seat of a duel, its own and its opponent's decklists from the spec: the Main Deck plus any cards the spec
     * places on the board or in a hand at the start (a hand test's; YGO-234), which entered the duel with it.
     */
    static BoardFeatures forSeat(com.ygoleague.duel.api.DuelSpec spec, int player, CardTags tags, Cards cards) {
        var theirs = spec.players().get(1 - player).deck();
        return new BoardFeatures(tags, cards, entered(spec.players().get(player)), entered(spec.players().get(1 - player)),
                theirs == null ? null : theirs.extra());
    }

    /** A player's Main Deck as they entered the duel, with the cards placed at the start; null without a deck. */
    private static List<Integer> entered(com.ygoleague.duel.api.DuelSpec.Player p) {
        if (p.deck() == null || p.deck().main() == null) return null;
        if (p.startingBoard() == null || p.startingBoard().isEmpty()) return p.deck().main();
        List<Integer> all = new ArrayList<>(p.deck().main());
        p.startingBoard().forEach(c -> all.add(c.card()));
        return all;
    }

    private static Map<Integer, Integer> counts(List<Integer> codes) {
        Map<Integer, Integer> m = new HashMap<>();
        for (int c : codes) m.merge(c, 1, Integer::sum);
        return m;
    }

    /** A board this seat is shown, in order: what it remembers comes from these alone. */
    void see(Board board) {
        if (board.turn() != turn) {
            turn = board.turn();
            normalSummonUsed = false;
        }
        memory.update(board, tags, cards);
        if (board.myTurn() && GenericBot.normalSummonSeen(board)) normalSummonUsed = true;
    }

    /** The names of the numbers {@link #describe} gives, in order. */
    static List<String> names() {
        return NAMES;
    }

    private static final List<String> NAMES = namesOf();

    private static List<String> namesOf() {
        Board.Side empty = new Board.Side(List.of(), List.of(), List.of(), 0, List.of(), List.of(), 0, 0);
        Board blank = new Board(0, 0, MAIN1, 1, new int[]{8000, 8000}, empty, empty, List.of(), List.of());
        Cards none = new Cards() {
            public Optional<com.ygoleague.duel.engine.DuelEngine.CardData> card(int code) {
                return Optional.empty();
            }

            public List<Integer> declarable(List<Long> opcodes) {
                return List.of();
            }
        };
        Row row = new Row(true);
        new BoardFeatures(CardTags.none(), none, null, null, null).describe(blank, row);
        return List.copyOf(row.names);
    }

    /** The board as the model reads it, from this seat's side; {@link #names} says what each number is. */
    float[] describe(Board board) {
        Row row = new Row(false);
        describe(board, row);
        if (row.size() != NAMES.size()) throw new IllegalStateException("described " + row.size() + " numbers, named " + NAMES.size());
        return row.values();
    }

    /**
     * A board from a try in a copy of the duel (YGO-234, the learned search), described with what the real duel's
     * memory holds ({@link #see} is never called for a try's boards, so nothing a try shows is remembered), with whether
     * the turn's Normal Summon is used by then.
     */
    float[] describeTry(Board board, boolean normalSummonUsed) {
        boolean real = this.normalSummonUsed;
        this.normalSummonUsed = normalSummonUsed;
        try {
            return describe(board);
        } finally {
            this.normalSummonUsed = real;
        }
    }

    /** Whether the bot's seat has used this turn's Normal Summon, from the boards it was shown. */
    boolean normalSummonUsed() {
        return normalSummonUsed;
    }

    private void describe(Board b, Row row) {
        duel(b, row);
        for (String zone : ZONES) zone(row, "mine." + zone, mine(b, zone), 0);
        for (String zone : ZONES) {
            Hidden h = theirs(b, zone);
            zone(row, "theirs." + zone, h.known, h.hidden);
        }
        unseen(b, row);
        deck(b, row);
        values(b, row);
    }

    // ---- the duel

    private void duel(Board b, Row row) {
        row.add("lp.mine", b.myLp() / 8000f);
        row.add("lp.theirs", b.opponentLp() / 8000f);
        row.add("lp.diff", (b.myLp() - b.opponentLp()) / 8000f);
        row.add("turn", Math.min(b.turn(), 40) / 20f);
        row.add("my-turn", b.myTurn());
        row.add("went-first", b.myTurn() == (b.turn() % 2 == 1));
        int p = b.phase();
        row.add("phase.draw", p == DRAW);
        row.add("phase.standby", p == STANDBY);
        row.add("phase.main1", p == MAIN1);
        row.add("phase.battle", (p & (BATTLE_START | BATTLE_STEP | DAMAGE | DAMAGE_CALCULATION | BATTLE)) != 0);
        row.add("phase.main2", p == MAIN2);
        row.add("phase.end", p == END);
        row.add("normal-summon-used", b.myTurn() && normalSummonUsed);
        row.add("chain", Math.min(b.chain().size(), 5) / 5f);
        row.add("hand.mine", b.me().handCount() / 10f);
        row.add("hand.theirs", b.opponent().handCount() / 10f);
        row.add("deck.mine", b.me().deckCount() / 40f);
        row.add("deck.theirs", b.opponent().deckCount() / 40f);
        row.add("extra.mine", b.me().extraCount() / 15f);
        row.add("extra.theirs", b.opponent().extraCount() / 15f);
    }

    // ---- the zones

    /** A card in a zone as the description pools it: its code, and its stats now when it's on the field. */
    private record Seen(int code, Card onField) {}

    /** The opponent's cards in a zone the seat knows, and how many more are there it can't see. */
    private record Hidden(List<Seen> known, int hidden) {}

    private List<Seen> mine(Board b, String zone) {
        Board.Side me = b.me();
        List<Seen> out = new ArrayList<>();
        switch (zone) {
            case "monsters" -> me.fieldMonsters().forEach(c -> out.add(new Seen(c.code(), c)));
            case "spelltraps" -> me.fieldSpells().forEach(c -> out.add(new Seen(c.code(), c)));
            case "hand" -> me.hand().stream().filter(c -> c != null && c.code() != 0).forEach(c -> out.add(new Seen(c.code(), null)));
            case "grave" -> me.graveyard().forEach(c -> out.add(new Seen(c.code(), null)));
            default -> me.banished().stream().filter(c -> c.code() != 0).forEach(c -> out.add(new Seen(c.code(), null)));
        }
        return out;
    }

    private Hidden theirs(Board b, String zone) {
        Board.Side them = b.opponent();
        List<Seen> known = new ArrayList<>();
        int hidden = 0;
        switch (zone) {
            case "monsters", "spelltraps" -> {
                for (Card c : (zone.equals("monsters") ? them.fieldMonsters() : them.fieldSpells()).toList()) {
                    Card seen = memory.recall(c);
                    if (seen == null || seen.code() == 0) hidden++;
                    else known.add(new Seen(seen.code(), c.faceUp() ? c : null));   // remembered face-down: its printed stats
                }
            }
            case "hand" -> {
                int n = 0;
                for (var e : memory.opponentHand().entrySet())
                    for (int i = 0; i < e.getValue(); i++, n++) known.add(new Seen(e.getKey(), null));
                hidden = Math.max(0, them.handCount() - n);
            }
            case "grave" -> them.graveyard().forEach(c -> known.add(new Seen(c.code(), null)));
            default -> {
                for (Card c : them.banished()) {
                    if (c.code() == 0 || !c.known()) hidden++;
                    else known.add(new Seen(c.code(), null));
                }
            }
        }
        return new Hidden(known, hidden);
    }

    /** A zone's pool: how many cards, the sum of their descriptions, the highest ATK and DEF, and the hidden count. */
    private void zone(Row row, String prefix, List<Seen> seen, int hidden) {
        int width = CardKinds.STATIC.size();
        float[] sum = new float[width + DYNAMIC.size()];
        float maxAtk = 0, maxDef = 0;
        for (Seen s : seen) {
            float[] d = row.naming ? new float[width] : kinds.of(s.code());
            for (int i = 0; i < width; i++) sum[i] += d[i];
            float atk, def;
            if (s.onField() != null && s.onField().isMonster()) {
                Card c = s.onField();
                atk = Math.max(0, c.attack()) / 3000f;
                def = Math.max(0, c.defense()) / 3000f;
                sum[width] += atk;
                sum[width + 1] += def;
                sum[width + 2] += c.faceUp() ? 1 : 0;
                sum[width + 3] += c.inAttack() ? 1 : 0;
            } else {
                atk = d[CardKinds.STATIC.indexOf("base-atk")];
                def = d[CardKinds.STATIC.indexOf("base-def")];
                if (s.onField() != null) sum[width + 2] += s.onField().faceUp() ? 1 : 0;
            }
            maxAtk = Math.max(maxAtk, atk);
            maxDef = Math.max(maxDef, def);
        }
        row.add(prefix + ".count", seen.size() / 5f);
        row.add(prefix + ".hidden", hidden / 5f);
        for (int i = 0; i < width; i++) row.add(prefix + "." + CardKinds.STATIC.get(i), sum[i]);
        for (int i = 0; i < DYNAMIC.size(); i++) row.add(prefix + "." + DYNAMIC.get(i), sum[width + i]);
        row.add(prefix + ".max-atk", maxAtk);
        row.add(prefix + ".max-def", maxDef);
    }

    // ---- what could be hidden

    /**
     * The opponent's unseen pool and the odds of each kind of card among their hidden ones: their Set Spells and Traps
     * (drawn from the pool's Spells and Traps), their Set monsters (from its monsters) and the hand cards the bot doesn't
     * know (from all of it).
     */
    private void unseen(Board b, Row row) {
        boolean known = theirMain != null;
        UnseenPool pool = new UnseenPool(known ? theirMain : Map.of(), theirExtra);
        Board.Side them = b.opponent();
        int setSpells = 0, setMonsters = 0;
        for (Card c : them.fieldMonsters().toList()) {
            Card s = memory.recall(c);
            if (s == null || s.code() == 0) setMonsters++;
            else pool.seen(s.code());
        }
        for (Card c : them.fieldSpells().toList()) {
            Card s = memory.recall(c);
            if (s == null || s.code() == 0) setSpells++;
            else pool.seen(s.code());
        }
        them.graveyard().forEach(c -> pool.seen(c.code()));
        them.banished().forEach(c -> pool.seen(c.code()));
        int knownHand = 0;
        for (var e : memory.opponentHand().entrySet()) {
            for (int i = 0; i < e.getValue(); i++) pool.seen(e.getKey());
            knownHand += e.getValue();
        }
        b.me().fieldMonsters().filter(memory::borrowed).forEach(c -> pool.seen(c.code()));   // theirs, in the bot's zone
        int hiddenHand = Math.max(0, them.handCount() - knownHand);

        int n = 0, spells = 0, monsters = 0;
        int[] all = new int[CardKinds.KINDS.size()], inSpells = new int[all.length], inMonsters = new int[all.length];
        for (var e : pool.main().entrySet()) {
            int copies = e.getValue();
            boolean monster = kinds.isMonster(e.getKey());
            boolean[] k = row.naming ? new boolean[all.length] : kinds.kinds(e.getKey());
            n += copies;
            if (monster) monsters += copies;
            else spells += copies;
            for (int i = 0; i < all.length; i++) {
                if (!k[i]) continue;
                all[i] += copies;
                if (monster) inMonsters[i] += copies;
                else inSpells[i] += copies;
            }
        }
        row.add("pool.known", known);
        row.add("pool.size", n / 40f);
        row.add("pool.spelltraps", spells / 40f);
        row.add("pool.monsters", monsters / 40f);
        row.add("pool.extra", pool.extraSize() / 15f);
        row.add("pool.set-spelltraps", setSpells / 5f);
        row.add("pool.set-monsters", setMonsters / 5f);
        row.add("pool.hidden-hand", hiddenHand / 10f);
        for (int i = 0; i < all.length; i++) {
            String k = CardKinds.KINDS.get(i);
            row.add("pool.count:" + k, all[i] / 10f);
            row.add("pool.set:" + k, (float) UnseenPool.atLeastOne(spells, inSpells[i], setSpells));
            row.add("pool.set-monster:" + k, (float) UnseenPool.atLeastOne(monsters, inMonsters[i], setMonsters));
            row.add("pool.hand:" + k, (float) UnseenPool.atLeastOne(n, all[i], hiddenHand));
        }
    }

    // ---- the seat's own deck

    /** What the seat's own deck still holds, unordered (its decklist less what it can see of its own): its next draws. */
    private void deck(Board b, Row row) {
        Map<Integer, Integer> left = memory.knowsDeck() ? memory.deckLeft(b) : Map.of();
        int n = 0, monsters = 0, maxAtk = 0;
        long atk = 0;
        int[] k = new int[CardKinds.KINDS.size()];
        for (var e : left.entrySet()) {
            int copies = e.getValue();
            n += copies;
            if (kinds.isMonster(e.getKey())) {
                monsters += copies;
                int a = kinds.baseAttack(e.getKey());
                atk += (long) a * copies;
                maxAtk = Math.max(maxAtk, a);
            }
            boolean[] ks = kinds.kinds(e.getKey());
            for (int i = 0; i < k.length; i++) if (ks[i]) k[i] += copies;
        }
        row.add("own-deck.known", memory.knowsDeck());
        row.add("own-deck.size", n / 40f);
        row.add("own-deck.monsters", n == 0 ? 0 : (float) monsters / n);
        row.add("own-deck.mean-atk", monsters == 0 ? 0 : atk / (float) monsters / 3000f);
        row.add("own-deck.max-atk", maxAtk / 3000f);
        for (int i = 0; i < k.length; i++) row.add("own-deck:" + CardKinds.KINDS.get(i), n == 0 ? 0 : (float) k[i] / n);
    }

    // ---- today's judge

    /**
     * The hand-tuned value model's own terms ({@link Values}): a head start, the model learns how far to trust each.
     */
    private void values(Board b, Row row) {
        List<Card> mine = new ArrayList<>(b.me().fieldMonsters().toList());
        mine.addAll(b.me().fieldSpells().toList());
        List<Card> theirs = new ArrayList<>(b.opponent().fieldMonsters().toList());
        theirs.addAll(b.opponent().fieldSpells().toList());
        int mineValue = mine.stream().mapToInt(values::value).sum();
        int theirValue = theirs.stream().mapToInt(values::value).sum();
        int threat = theirs.stream().mapToInt(c -> values.threat(c, b)).sum();
        row.add("values.mine", mineValue / 8000f);
        row.add("values.theirs", theirValue / 8000f);
        row.add("values.threat", threat / 8000f);
        row.add("values.lethal-next-turn", values.lethalNextTurn(b));
        int damage = Values.damageNextTurn(b.opponent().fieldMonsters().toList(), b.me().fieldMonsters().toList());
        row.add("values.damage-next-turn", b.myLp() <= 0 ? 2 : Math.min(2f, damage / (float) b.myLp()));
        int cost = values.attacksCost(b.opponent().fieldMonsters().toList(), b.me().fieldMonsters().toList(), b.myLp());
        row.add("values.attacks-cost", cost >= Values.LETHAL ? 0 : cost / 8000f);
        row.add("values.attacks-lethal", cost >= Values.LETHAL);
        boolean canAttack = b.myTurn() && b.turn() > 1 && b.phase() < MAIN2;
        int gain = canAttack ? values.battleGain(b.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                .map(Card::attack).toList(), b.opponent().fieldMonsters().toList(), b, c -> false) : 0;
        row.add("values.battle-gain", gain >= Values.LETHAL ? 0 : gain / 8000f);
        row.add("values.battle-lethal", gain >= Values.LETHAL);
    }

    /**
     * The search spike's score of this board ({@link SearchBot#score}, YGO-165): the hand-tuned judge the learned model
     * must beat (gate G1, YGO-233). LP difference, a card per card in hand, both fields' value (theirs with its threat),
     * and the battles ahead, in {@link Values}' units; {@link Values#LETHAL} when the duel is decided.
     */
    int valuesScore(Board b) {
        int lp = b.myLp() - b.opponentLp();
        int hand = Values.CARD * b.me().handCount();
        int mine = java.util.stream.Stream.concat(b.me().fieldMonsters(), b.me().fieldSpells()).mapToInt(values::value).sum();
        int theirs = java.util.stream.Stream.concat(b.opponent().fieldMonsters(), b.opponent().fieldSpells())
                .mapToInt(c -> values.value(c) + values.threat(c, b)).sum();
        boolean canAttack = b.myTurn() && b.phase() < MAIN2 && b.turn() > 1;
        return lp + hand + mine - theirs + SearchBot.battle(values, b, canAttack);
    }

    // ---- the numbers, with their names

    /** The numbers as they're written, with their names the first time ({@link #NAMES}). */
    private static final class Row {
        final boolean naming;
        final List<String> names = new ArrayList<>();
        private float[] v = new float[640];
        private int n;

        Row(boolean naming) {
            this.naming = naming;
        }

        void add(String name, float value) {
            if (naming) names.add(name);
            if (n == v.length) v = java.util.Arrays.copyOf(v, n * 2);
            v[n++] = Float.isFinite(value) ? value : 0;
        }

        void add(String name, boolean value) {
            add(name, value ? 1f : 0f);
        }

        int size() {
            return n;
        }

        float[] values() {
            return java.util.Arrays.copyOf(v, n);
        }
    }
}
