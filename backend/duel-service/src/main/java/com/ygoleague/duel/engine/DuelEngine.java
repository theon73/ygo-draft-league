package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Player;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.TreeSet;

/**
 * The engine host: loads the native core, the card databases and the scripts once, then starts duels from
 * {@link DuelSpec}s. Everything above it (bots, sessions, the headless runner) goes through this and
 * {@link EngineDuel}, never the binding, so the binding can change underneath.
 * <p>
 * Thread-safe: duels share the read-only card data, and each duel is its own object.
 * <p>
 * <b>Replay contract:</b> a spec must give the same duel forever, so how a spec becomes a duel (the coin toss, the
 * shuffle, the order cards are added in) can't change once duels are saved (YGO-110), except behind a new spec field.
 */
public final class DuelEngine {

    private static final int TYPE_MONSTER = 0x1, TYPE_SPELL = 0x2, TYPE_TRAP = 0x4, TYPE_FIELD = 0x80000;

    private final Ocg ocg;
    private final CardDb db;
    private final Scripts scripts;
    private final Passcodes passcodes;

    private DuelEngine(Ocg ocg, CardDb db, Scripts scripts, Passcodes passcodes) {
        this.ocg = ocg;
        this.db = db;
        this.scripts = scripts;
        this.passcodes = passcodes;
    }

    /**
     * @param library     the native core ({@code libocgcore.dylib} or {@code .so}, built by {@code buildEngineCore})
     * @param babelCdb    the BabelCDB checkout (card databases)
     * @param cardScripts the CardScripts checkout
     */
    public static DuelEngine load(Path library, Path babelCdb, Path cardScripts) {
        try {
            return new DuelEngine(new Ocg(library.toAbsolutePath()), new CardDb(CardDb.standard(babelCdb)),
                    new Scripts(cardScripts), Passcodes.load());
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("could not load the duel engine: " + e.getMessage(), e);
        }
    }

    /**
     * Whether the engine can play a card (by catalog passcode, any artwork): it has the card's data and either a script
     * or the card is a Normal Monster (no effect to script). Doesn't load the script; the coverage gate does that for the
     * tested pools (YGO-107), and an editor deck's other cards are checked this far (YGO-132).
     */
    public boolean playable(int catalogPasscode) {
        CardDb.Card c = db.get(passcodes.engineCode(catalogPasscode));
        if (c == null) return false;
        boolean normal = (c.type() & 0x10) != 0 && (c.type() & 0x20) == 0;   // TYPE_NORMAL without TYPE_EFFECT
        return normal || scripts.hasCardScript(c.code());
    }

    /** A card's printed data, as the engine knows it (engine codes, which a duel's messages use). */
    public record CardData(int code, String name, int type, int level, int attribute, long race, int attack, int defense) {}

    /** A card by its engine code, e.g. one a prompt names. */
    public Optional<CardData> card(int code) {
        CardDb.Card c = db.get(code);
        return c == null ? Optional.empty() : Optional.of(new CardData(c.code(), c.name(), c.type(), c.level(),
                c.attribute(), c.race(), c.attack(), c.defense()));
    }

    /** A Pendulum card's printed left Scale (YGO-220); 0 for any other card. */
    public int scale(int code) {
        CardDb.Card c = db.get(code);
        return c == null ? 0 : c.lscale();
    }

    /**
     * The cards that may be declared for an {@link Message.AnnounceCard} prompt (its {@code opcodes}), by engine code.
     * Always in the same order, so a bot picking from it stays deterministic.
     */
    public List<Integer> declarable(List<Long> opcodes) {
        return Declarable.candidates(db, opcodes);
    }

    /** The text of an effect description a prompt names (an activatable effect, an option), when the card has one. */
    public java.util.Optional<String> describe(long description) {
        return java.util.Optional.ofNullable(db.describe(description));
    }

    /** A card's Lua script, by engine code (for reading what an effect does: YGO-167's chance check). */
    public Optional<String> script(int code) {
        return scripts.read("c" + code + ".lua").map(b -> new String(b, java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The engine's code for a catalog passcode; usually the same number. */
    public int engineCode(int catalogPasscode) {
        return passcodes.engineCode(catalogPasscode);
    }

    /** The catalog passcode (the league app's numbering) of a card the engine names; usually the same number. */
    public int catalogCode(int engineCode) {
        return passcodes.catalogCode(engineCode);
    }

    /** A card's name, by engine code. */
    public java.util.Optional<String> name(int code) {
        CardDb.Card c = db.get(code);
        return c == null ? java.util.Optional.empty() : java.util.Optional.ofNullable(c.name());
    }

    /** The core's API version, e.g. {11, 0}. */
    public int[] version() {
        return ocg.version();
    }

    /**
     * Creates the duel a spec describes and starts it; {@link EngineDuel#advance()} runs it to the first prompt.
     *
     * @throws IllegalArgumentException if the spec can't be played: an unknown card, an Extra Deck monster in the Main
     *                                  Deck, a full zone, an effect that doesn't exist
     */
    public EngineDuel start(DuelSpec spec) {
        // Seat 0 takes the first turn: the core always starts with its first player, so the spec's players are seated.
        int first = spec.firstPlayer() != null ? spec.firstPlayer() : new SplittableRandom(spec.seed()).nextInt(2);
        int[] playerAt = {first, 1 - first};
        List<Placed> cards = new ArrayList<>();
        // The host shuffles the Main Decks; the core doesn't. YGO-291: from the seed's HMAC streams, one per deck, unless
        // the spec is from before them (it replays as it was played).
        boolean secure = spec.shuffle() == DuelSpec.SECURE_SHUFFLE;
        Random legacy = new Random(spec.seed());
        for (int seat = 0; seat < 2; seat++) {
            int player = playerAt[seat];
            cards.addAll(place(spec.players().get(player), player, seat, secure ? SeedStream.deck(spec.seed(), player) : legacy));
        }

        Player p0 = spec.players().get(playerAt[0]), p1 = spec.players().get(playerAt[1]);
        long[] coreSeed = secure ? SeedStream.core(spec.seed()) : Duel.legacySeed(spec.seed());
        Duel duel = new Duel(ocg, db, scripts, coreSeed, flags(spec.rules().ruleset()), team(p0, spec), team(p1, spec));
        try {
            for (Placed c : cards) duel.addCard(c.seat, c.code, c.location, c.sequence, c.position);
            duel.start();
            return new EngineDuel(duel, playerAt, List.of(aces(p0), aces(p1)));
        } catch (RuntimeException e) {
            duel.close();
            throw e;
        }
    }

    private record Placed(int seat, int code, int location, int sequence, int position) {}

    /** A player's ace (YGO-243) as the core names its copies; a passcode the engine doesn't know is left out. */
    private java.util.Set<Integer> aces(Player p) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        for (int passcode : p.deck().ace()) {
            CardDb.Card c = db.get(passcodes.engineCode(passcode));
            if (c != null) out.add(c.code());
        }
        return out;
    }

    /** One player's cards, checked and in the order they're added: Main Deck (shuffled), Extra Deck, starting board. */
    private List<Placed> place(Player p, int index, int seat, Random shuffle) {
        String who = "player " + index;
        if (!p.effects().isEmpty())
            throw new IllegalArgumentException(who + ": unknown effects " + p.effects() + " (the effects library is empty so far)");
        List<String> problems = new ArrayList<>();
        List<Placed> out = new ArrayList<>();

        List<Integer> main = new ArrayList<>();
        for (int passcode : p.deck().main()) {
            CardDb.Card c = card(passcode, who + " Main Deck", problems);
            if (c == null) continue;
            if (c.isExtra()) problems.add(who + " Main Deck: " + label(c) + " is an Extra Deck monster");
            main.add(c.code());
        }
        Collections.shuffle(main, shuffle);
        main.forEach(code -> out.add(new Placed(seat, code, Ocg.LOCATION_DECK, 0, Ocg.POS_FACEDOWN_DEFENSE)));
        for (int passcode : p.deck().extra()) {
            CardDb.Card c = card(passcode, who + " Extra Deck", problems);
            if (c == null) continue;
            if (!c.isExtra()) problems.add(who + " Extra Deck: " + label(c) + " isn't an Extra Deck monster");
            out.add(new Placed(seat, c.code(), Ocg.LOCATION_EXTRA, 0, Ocg.POS_FACEDOWN_DEFENSE));
        }

        TreeSet<Integer> monsterZones = new TreeSet<>(List.of(0, 1, 2, 3, 4)), spellZones = new TreeSet<>(List.of(0, 1, 2, 3, 4));
        boolean fieldTaken = false;
        for (BoardCard b : p.startingBoard()) {
            String where = who + " starting board";
            CardDb.Card c = card(b.card(), where, problems);
            if (c == null) continue;
            boolean monster = (c.type() & TYPE_MONSTER) != 0, field = (c.type() & TYPE_FIELD) != 0;
            switch (b.zone()) {
                case MONSTER -> {
                    if (!monster) problems.add(where + ": " + label(c) + " isn't a monster");
                    Integer seq = zone(monsterZones, b.sequence(), where + ": Monster Zone", problems);
                    int pos = b.faceDown() ? Ocg.POS_FACEDOWN_DEFENSE : b.defense() ? Ocg.POS_FACEUP_DEFENSE : Ocg.POS_FACEUP_ATTACK;
                    if (seq != null) out.add(new Placed(seat, c.code(), Ocg.LOCATION_MZONE, seq, pos));
                }
                case SPELL_TRAP -> {
                    if ((c.type() & (TYPE_SPELL | TYPE_TRAP)) == 0 || field)
                        problems.add(where + ": " + label(c) + " doesn't go in a Spell & Trap Zone");
                    Integer seq = zone(spellZones, b.sequence(), where + ": Spell & Trap Zone", problems);
                    if (seq != null) out.add(new Placed(seat, c.code(), Ocg.LOCATION_SZONE, seq, faceUpOrDown(b)));
                }
                case FIELD -> {
                    if (!field) problems.add(where + ": " + label(c) + " isn't a Field Spell");
                    if (fieldTaken) problems.add(where + ": the Field Zone has two cards");
                    fieldTaken = true;
                    out.add(new Placed(seat, c.code(), Ocg.LOCATION_SZONE, 5, faceUpOrDown(b)));
                }
                case HAND -> {
                    if (c.isExtra()) problems.add(where + ": " + label(c) + " can't be in the hand");
                    out.add(new Placed(seat, c.code(), Ocg.LOCATION_HAND, 0, Ocg.POS_FACEDOWN));
                }
                case GRAVEYARD -> out.add(new Placed(seat, c.code(), Ocg.LOCATION_GRAVE, 0, Ocg.POS_FACEUP));
                case BANISHED -> out.add(new Placed(seat, c.code(), Ocg.LOCATION_REMOVED, 0, faceUpOrDown(b)));
            }
        }
        if (!problems.isEmpty()) throw new IllegalArgumentException("the duel can't be played: " + String.join("; ", problems));
        return out;
    }

    private CardDb.Card card(int passcode, String where, List<String> problems) {
        CardDb.Card c = db.get(passcodes.engineCode(passcode));
        if (c == null) problems.add(where + ": no engine data for passcode " + passcode);
        return c;
    }

    private static Integer zone(TreeSet<Integer> free, Integer wanted, String where, List<String> problems) {
        if (wanted != null) {
            if (free.remove(wanted)) return wanted;
            problems.add(where + " " + wanted + " has two cards");
            return null;
        }
        if (free.isEmpty()) {
            problems.add(where + "s are full");
            return null;
        }
        return free.pollFirst();
    }

    private static int faceUpOrDown(BoardCard b) {
        return b.faceDown() ? Ocg.POS_FACEDOWN : Ocg.POS_FACEUP;
    }

    private static String label(CardDb.Card c) {
        return (c.name() == null ? "card" : c.name()) + " (" + c.code() + ")";
    }

    private static Duel.Team team(Player p, DuelSpec spec) {
        return new Duel.Team(p.startingLp(spec.rules()), p.startingHand(spec.rules()), p.drawPerTurn(spec.rules()));
    }

    static long flags(DuelSpec.Ruleset ruleset) {
        return switch (ruleset) {
            case MR1 -> Ocg.DUEL_MODE_MR1;
            case MR2 -> Ocg.DUEL_MODE_MR2;
            case MR3 -> Ocg.DUEL_MODE_MR3;
            case MR4 -> Ocg.DUEL_MODE_MR4;
            case MR5 -> Ocg.DUEL_MODE_MR5;
            case GOAT -> Ocg.DUEL_MODE_GOAT;
        };
    }
}
