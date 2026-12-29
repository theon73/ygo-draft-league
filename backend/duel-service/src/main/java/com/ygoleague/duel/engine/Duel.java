package com.ygoleague.duel.engine;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * One duel in the core, at the level of its C API: created with options, given cards, then stepped with
 * {@link #process()} and answered with {@link #respond(byte[])}. {@link EngineDuel} is the host's view on top.
 * Not thread-safe: one thread at a time (any thread; the core calls back into this object on the calling thread).
 */
final class Duel implements AutoCloseable {

    /** A message from the core: its type ({@code MSG_*}) and its body, little-endian. */
    record Message(int type, ByteBuffer body) {}

    private final Ocg ocg;
    private final CardDb db;
    private final Scripts scripts;
    // Shared, not confined: a duel is stepped by whichever thread handles its player's answer (one at a time).
    private final Arena arena = Arena.ofShared();
    private final MemorySegment handle;

    final Set<Integer> missingData = new LinkedHashSet<>();
    final Set<String> missingScripts = new LinkedHashSet<>();
    final List<String> errors = new ArrayList<>();
    /** What a script run by {@link #ask} printed with Debug.Message; null while none runs. */
    private List<String> said;

    /** The core's per-player options ({@code OCG_Player}). */
    record Team(int startingLp, int startingHand, int drawPerTurn) {}

    /** The spike's duel: both players with {@code lp}, 5 cards, 1 a turn; decks shuffled from the seed. */
    Duel(Ocg ocg, CardDb db, Scripts scripts, long seed, long flags, int lp, List<Integer> deck0, List<Integer> extra0,
         List<Integer> deck1, List<Integer> extra1) {
        this(ocg, db, scripts, seed, flags, new Team(lp, 5, 1), new Team(lp, 5, 1));
        var rng = new java.util.Random(seed);   // the host shuffles the starting deck; the core doesn't
        addCards(0, shuffled(deck0, rng), Ocg.LOCATION_DECK);
        addCards(0, extra0, Ocg.LOCATION_EXTRA);
        addCards(1, shuffled(deck1, rng), Ocg.LOCATION_DECK);
        addCards(1, extra1, Ocg.LOCATION_EXTRA);
    }

    /** An empty duel: add cards with {@link #addCard}, then {@link #start()}. */
    Duel(Ocg ocg, CardDb db, Scripts scripts, long seed, long flags, Team team0, Team team1) {
        this(ocg, db, scripts, legacySeed(seed), flags, team0, team1);
    }

    /** The core's RNG wants 256 bits of seed: the legacy way spreads one long with SplitMix64, so neighbouring seeds differ. */
    static long[] legacySeed(long seed) {
        long[] out = new long[4];
        long s = seed;
        for (int i = 0; i < 4; i++) {
            s += 0x9E3779B97F4A7C15L;
            long z = s;
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            out[i] = z ^ (z >>> 31);
        }
        return out;
    }

    /** An empty duel with the core seeded by these 256 bits ({@link #legacySeed}, or YGO-291's {@link SeedStream#core}). */
    Duel(Ocg ocg, CardDb db, Scripts scripts, long[] seed, long flags, Team team0, Team team1) {
        this.ocg = ocg;
        this.db = db;
        this.scripts = scripts;
        try {
            var lookup = MethodHandles.lookup();
            MemorySegment cardReader = Ocg.LINKER.upcallStub(lookup.findVirtual(Duel.class, "readCard",
                    MethodType.methodType(void.class, MemorySegment.class, int.class, MemorySegment.class)).bindTo(this), Ocg.DATA_READER, arena);
            MemorySegment cardReaderDone = Ocg.LINKER.upcallStub(lookup.findStatic(Duel.class, "readCardDone",
                    MethodType.methodType(void.class, MemorySegment.class, MemorySegment.class)), Ocg.DATA_READER_DONE, arena);
            MemorySegment scriptReader = Ocg.LINKER.upcallStub(lookup.findVirtual(Duel.class, "readScript",
                    MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class, MemorySegment.class)).bindTo(this), Ocg.SCRIPT_READER, arena);
            MemorySegment logHandler = Ocg.LINKER.upcallStub(lookup.findVirtual(Duel.class, "log",
                    MethodType.methodType(void.class, MemorySegment.class, MemorySegment.class, int.class)).bindTo(this), Ocg.LOG_HANDLER, arena);

            MemorySegment opts = arena.allocate(Ocg.DUEL_OPTIONS);
            for (int i = 0; i < 4; i++) opts.set(JAVA_LONG, 8L * i, seed[i]);
            opts.set(JAVA_LONG, off("flags"), flags);
            Team[] teams = {team0, team1};
            for (int t = 0; t < 2; t++) {
                long base = off(t == 0 ? "team1" : "team2");
                opts.set(JAVA_INT, base, teams[t].startingLp());
                opts.set(JAVA_INT, base + 4, teams[t].startingHand());
                opts.set(JAVA_INT, base + 8, teams[t].drawPerTurn());
            }
            opts.set(ADDRESS, off("cardReader"), cardReader);
            opts.set(ADDRESS, off("scriptReader"), scriptReader);
            opts.set(ADDRESS, off("logHandler"), logHandler);
            opts.set(ADDRESS, off("cardReaderDone"), cardReaderDone);
            opts.set(JAVA_BYTE, off("enableUnsafeLibraries"), (byte) 0);

            MemorySegment out = arena.allocate(ADDRESS);
            int status = (int) ocg.createDuel.invokeExact(out, opts);
            if (status != 0) throw new IllegalStateException("OCG_CreateDuel failed with status " + status);
            handle = out.get(ADDRESS, 0);

            for (String global : List.of("constant.lua", "utility.lua")) {
                if (readScript(MemorySegment.NULL, handle, arena.allocateFrom(global)) == 0)
                    throw new IllegalStateException("could not load " + global);
            }
        } catch (RuntimeException e) {
            arena.close();
            throw e;
        } catch (Throwable t) {
            arena.close();
            throw new IllegalStateException(t);
        }
    }

    private static List<Integer> shuffled(List<Integer> deck, java.util.Random rng) {
        List<Integer> copy = new ArrayList<>(deck);
        java.util.Collections.shuffle(copy, rng);
        return copy;
    }

    private static long off(String name) {
        return Ocg.DUEL_OPTIONS.byteOffset(java.lang.foreign.MemoryLayout.PathElement.groupElement(name));
    }

    private void addCards(int team, List<Integer> codes, int location) {
        for (int code : codes) addCard(team, code, location, 0, Ocg.POS_FACEDOWN_DEFENSE);
    }

    /** Puts a card in a location before the duel starts ({@code OCG_DuelNewCard}). */
    void addCard(int team, int code, int location, int sequence, int position) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment info = a.allocate(Ocg.NEW_CARD_INFO);
            info.set(JAVA_BYTE, 0, (byte) team);
            info.set(JAVA_BYTE, 1, (byte) 0);   // duelist: the tag partner's index; 0 is the team's only duelist
            info.set(JAVA_INT, 4, code);
            info.set(JAVA_BYTE, 8, (byte) team);
            info.set(JAVA_INT, 12, location);
            info.set(JAVA_INT, 16, sequence);
            info.set(JAVA_INT, 20, position);
            ocg.duelNewCard.invokeExact(handle, info);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** How many cards a player has in a location ({@code OCG_DuelQueryCount}). */
    int count(int team, int location) {
        try {
            return (int) ocg.duelQueryCount.invokeExact(handle, (byte) team, location);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** A card as a query read it: {@code null} fields weren't asked for. Stats are current (after effects). */
    record Queried(int code, int position, int type, int level, int rank, int attribute, long race, int attack,
                   int defense, List<Board.Counter> counters, com.ygoleague.duel.engine.Message.CardRef equippedTo,
                   List<com.ygoleague.duel.engine.Message.CardRef> targets, List<Integer> materials, int lscale, int rscale,
                   int owner) {}

    /** The properties the board view reads. */
    static final int BOARD_QUERY = Ocg.QUERY_CODE | Ocg.QUERY_POSITION | Ocg.QUERY_TYPE | Ocg.QUERY_LEVEL
            | Ocg.QUERY_RANK | Ocg.QUERY_ATTRIBUTE | Ocg.QUERY_RACE | Ocg.QUERY_ATTACK | Ocg.QUERY_DEFENSE
            | Ocg.QUERY_EQUIP_CARD | Ocg.QUERY_TARGET_CARD | Ocg.QUERY_COUNTERS
            | Ocg.QUERY_OVERLAY_CARD | Ocg.QUERY_LSCALE | Ocg.QUERY_RSCALE   // YGO-188: Xyz materials, Pendulum Scales
            | Ocg.QUERY_OWNER;   // YGO-254: a card controlled by the other player shows whose it is

    /**
     * Every card in one of a player's locations ({@code OCG_DuelQueryLocation}), in sequence order; for the Monster and
     * Spell &amp; Trap Zones, an empty zone is {@code null}. Reads the duel, never changes it.
     */
    List<Queried> query(int team, int location) {
        return query(team, location, BOARD_QUERY);
    }

    /** The same, reading the properties in {@code flags}. */
    List<Queried> query(int team, int location, int flags) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment info = a.allocate(Ocg.QUERY_INFO);
            info.set(JAVA_INT, 0, flags);
            info.set(JAVA_BYTE, 4, (byte) team);
            info.set(JAVA_INT, 8, location);
            MemorySegment len = a.allocate(JAVA_INT);
            MemorySegment buf = (MemorySegment) ocg.duelQueryLocation.invokeExact(handle, len, info);
            ByteBuffer b = ByteBuffer.wrap(buf.reinterpret(len.get(JAVA_INT, 0)).toArray(JAVA_BYTE)).order(ByteOrder.LITTLE_ENDIAN);
            List<Queried> out = new ArrayList<>();
            if (b.remaining() < 4) return out;
            int end = 4 + b.getInt();
            while (b.position() < end) out.add(queried(b));
            return out;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** One card's records ({@code card::get_infos}): {@code [u16 size][u32 flag][value]} until QUERY_END; size 0 is no card. */
    private static Queried queried(ByteBuffer b) {
        int size = Short.toUnsignedInt(b.getShort());
        if (size == 0) return null;
        int code = 0, position = 0, type = 0, level = 0, rank = 0, attribute = 0, attack = 0, defense = 0;
        long race = 0;
        List<Board.Counter> counters = List.of();
        com.ygoleague.duel.engine.Message.CardRef equippedTo = null;
        List<com.ygoleague.duel.engine.Message.CardRef> targets = List.of();
        List<Integer> materials = List.of();
        int lscale = 0, rscale = 0, owner = -1;
        while (true) {
            int flag = b.getInt();
            if (flag == Ocg.QUERY_END)
                return new Queried(code, position, type, level, rank, attribute, race, attack, defense, counters, equippedTo,
                        targets, materials, lscale, rscale, owner);
            int next = b.position() + size - 4;
            switch (flag) {
                case Ocg.QUERY_CODE -> code = b.getInt();
                case Ocg.QUERY_POSITION -> position = b.getInt();
                case Ocg.QUERY_TYPE -> type = b.getInt();
                case Ocg.QUERY_LEVEL -> level = b.getInt();
                case Ocg.QUERY_RANK -> rank = b.getInt();
                case Ocg.QUERY_ATTRIBUTE -> attribute = b.getInt();
                case Ocg.QUERY_RACE -> race = b.getLong();
                case Ocg.QUERY_ATTACK -> attack = b.getInt();
                case Ocg.QUERY_DEFENSE -> defense = b.getInt();
                case Ocg.QUERY_EQUIP_CARD -> {
                    com.ygoleague.duel.engine.Message.CardRef r = place(b);
                    equippedTo = r.location() == 0 ? null : r;
                }
                case Ocg.QUERY_TARGET_CARD -> {
                    int n = b.getInt();
                    List<com.ygoleague.duel.engine.Message.CardRef> list = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) list.add(place(b));
                    targets = List.copyOf(list);
                }
                case Ocg.QUERY_OVERLAY_CARD -> {
                    int n = b.getInt();
                    List<Integer> list = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) list.add(b.getInt());
                    materials = List.copyOf(list);
                }
                case Ocg.QUERY_OWNER -> owner = Byte.toUnsignedInt(b.get());
                case Ocg.QUERY_LSCALE -> lscale = b.getInt();
                case Ocg.QUERY_RSCALE -> rscale = b.getInt();
                case Ocg.QUERY_COUNTERS -> {
                    int n = b.getInt();
                    List<Board.Counter> list = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        int v = b.getInt();
                        list.add(new Board.Counter(v & 0xffff, v >>> 16));
                    }
                    counters = List.copyOf(list);
                }
                default -> {}
            }
            b.position(next);
            size = Short.toUnsignedInt(b.getShort());
        }
    }

    /** A card's place as the core writes it ({@code loc_info}): controller, location, sequence (32), position (32). */
    private static com.ygoleague.duel.engine.Message.CardRef place(ByteBuffer b) {
        return new com.ygoleague.duel.engine.Message.CardRef(0, Byte.toUnsignedInt(b.get()), Byte.toUnsignedInt(b.get()), b.getInt(), b.getInt());
    }

    /** A link of the chain being built: the card, and who activated it. */
    record Link(int code, int controller, int location, int sequence, long description) {}

    /** Life Points and the current chain ({@code OCG_DuelQueryField}). */
    record Field(int[] lp, List<Link> chain) {}

    Field field() {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment len = a.allocate(JAVA_INT);
            MemorySegment buf = (MemorySegment) ocg.duelQueryField.invokeExact(handle, len);
            ByteBuffer b = ByteBuffer.wrap(buf.reinterpret(len.get(JAVA_INT, 0)).toArray(JAVA_BYTE)).order(ByteOrder.LITTLE_ENDIAN);
            b.getInt();   // the duel's options
            int[] lp = new int[2];
            for (int p = 0; p < 2; p++) {
                lp[p] = b.getInt();
                for (int zone = 0; zone < 7 + 8; zone++) {   // Monster Zones (5 + 2 Extra), Spell & Trap Zones (5 + Field + 2 Pendulum)
                    if (b.get() != 0) {
                        b.get();       // position
                        b.getInt();    // Xyz materials
                    }
                }
                for (int i = 0; i < 6; i++) b.getInt();   // deck, hand, Graveyard, banished, Extra Deck, face-up Pendulums
            }
            int links = b.getInt();
            List<Link> chain = new ArrayList<>(links);
            for (int i = 0; i < links; i++) {
                int code = b.getInt();
                b.get(); b.get(); b.getInt(); b.getInt();   // where the card is now
                int controller = Byte.toUnsignedInt(b.get()), location = Byte.toUnsignedInt(b.get()), sequence = b.getInt();
                chain.add(new Link(code, controller, location, sequence, b.getLong()));
            }
            return new Field(lp, List.copyOf(chain));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    void start() {
        try {
            ocg.startDuel.invokeExact(handle);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    int process() {
        try {
            return (int) ocg.duelProcess.invokeExact(handle);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** Messages since the last call to {@link #process()}, copied out of the core's buffer. */
    List<Message> messages() {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment len = a.allocate(JAVA_INT);
            MemorySegment buf = (MemorySegment) ocg.duelGetMessage.invokeExact(handle, len);
            int n = len.get(JAVA_INT, 0);
            ByteBuffer all = ByteBuffer.wrap(buf.reinterpret(n).toArray(JAVA_BYTE)).order(ByteOrder.LITTLE_ENDIAN);
            List<Message> out = new ArrayList<>();
            while (all.remaining() >= 4) {
                int size = all.getInt();
                ByteBuffer m = all.slice(all.position(), size).order(ByteOrder.LITTLE_ENDIAN);
                all.position(all.position() + size);
                int type = Byte.toUnsignedInt(m.get());
                out.add(new Message(type, m.slice().order(ByteOrder.LITTLE_ENDIAN)));
            }
            return out;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    void respond(byte[] answer) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment buf = a.allocate(Math.max(answer.length, 1));
            MemorySegment.copy(answer, 0, buf, JAVA_BYTE, 0, answer.length);
            ocg.duelSetResponse.invokeExact(handle, buf, answer.length);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // ---- callbacks from the core. They must never throw: an exception in an upcall kills the JVM.

    @SuppressWarnings("unused")
    private void readCard(MemorySegment payload, int code, MemorySegment data) {
        try {
            data = data.reinterpret(Ocg.CARD_DATA.byteSize());
            CardDb.Card c = db.get(code);
            if (c == null) {
                missingData.add(code);
                return;   // the core keeps the zeroed struct: a card with no type, which can't do anything
            }
            MemorySegment setcodes = arena.allocate(JAVA_SHORT, c.setcodes().length + 1);
            for (int i = 0; i < c.setcodes().length; i++) setcodes.setAtIndex(JAVA_SHORT, i, (short) c.setcodes()[i]);
            data.set(JAVA_INT, 0, c.code());
            data.set(JAVA_INT, 4, c.alias());
            data.set(ADDRESS, 8, setcodes);
            data.set(JAVA_INT, 16, c.type());
            data.set(JAVA_INT, 20, c.level());
            data.set(JAVA_INT, 24, c.attribute());
            data.set(JAVA_LONG, 32, c.race());
            data.set(JAVA_INT, 40, c.attack());
            data.set(JAVA_INT, 44, c.defense());
            data.set(JAVA_INT, 48, c.lscale());
            data.set(JAVA_INT, 52, c.rscale());
            data.set(JAVA_INT, 56, c.linkMarker());
        } catch (Throwable t) {
            errors.add("readCard " + code + ": " + t);
        }
    }

    @SuppressWarnings("unused")
    private static void readCardDone(MemorySegment payload, MemorySegment data) {
        // setcodes live in the duel's arena and are freed with it; nothing to do per card
    }

    @SuppressWarnings("unused")
    private int readScript(MemorySegment payload, MemorySegment duel, MemorySegment namePtr) {
        try {
            String name = namePtr.reinterpret(Integer.MAX_VALUE).getString(0);
            Optional<byte[]> script = scripts.read(name);
            if (script.isEmpty()) {
                missingScripts.add(name);
                return 0;
            }
            byte[] bytes = script.get();
            try (Arena a = Arena.ofConfined()) {
                MemorySegment buf = a.allocate(bytes.length);
                MemorySegment.copy(bytes, 0, buf, JAVA_BYTE, 0, bytes.length);
                return (int) ocg.loadScript.invokeExact(duel, buf, bytes.length, a.allocateFrom(name));
            }
        } catch (Throwable t) {
            errors.add("readScript: " + t);
            return 0;
        }
    }

    /**
     * Runs a snippet of the core's Lua in this duel; whether it ran without an error. Any error it logs is left out of
     * {@link #errors}: the caller decides what an error means.
     */
    boolean runScript(String name, String lua) {
        byte[] bytes = lua.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int before = errors.size();
        try (Arena a = Arena.ofConfined()) {
            MemorySegment buf = a.allocate(bytes.length);
            MemorySegment.copy(bytes, 0, buf, JAVA_BYTE, 0, bytes.length);
            return (int) ocg.loadScript.invokeExact(handle, buf, bytes.length, a.allocateFrom(name)) != 0;
        } catch (Throwable t) {
            throw new IllegalStateException("runScript " + name, t);
        } finally {
            while (errors.size() > before) errors.removeLast();
        }
    }

    /**
     * Runs a Lua chunk in the duel and returns the lines it printed with {@code Debug.Message} (YGO-254: questions the
     * query API can't answer, such as which card's effect moved a card). The chunk must only read: it runs between
     * {@code process} calls, and anything it changed would differ from a replay that doesn't ask.
     */
    List<String> ask(String lua) {
        byte[] bytes = lua.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        said = new ArrayList<>();
        try (Arena a = Arena.ofConfined()) {
            MemorySegment buf = a.allocate(bytes.length);
            MemorySegment.copy(bytes, 0, buf, JAVA_BYTE, 0, bytes.length);
            int ok = (int) ocg.loadScript.invokeExact(handle, buf, bytes.length, a.allocateFrom("ask.lua"));
            return ok == 0 ? List.of() : List.copyOf(said);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        } finally {
            said = null;
        }
    }

    @SuppressWarnings("unused")
    private void log(MemorySegment payload, MemorySegment text, int type) {
        try {
            String s = text.reinterpret(Integer.MAX_VALUE).getString(0);
            if (type == 1 && said != null) said.add(s);   // OCG_LOG_TYPE_FROM_SCRIPT, from ask's script
            else if (type == 0 || type == 3) errors.add(s);   // OCG_LOG_TYPE_ERROR, OCG_LOG_TYPE_UNDEFINED
        } catch (Throwable t) {
            errors.add("log: " + t);
        }
    }

    @Override
    public void close() {
        try {
            ocg.destroyDuel.invokeExact(handle);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        } finally {
            arena.close();
        }
    }
}
