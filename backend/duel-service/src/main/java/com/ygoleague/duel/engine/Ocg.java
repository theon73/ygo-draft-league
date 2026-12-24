package com.ygoleague.duel.engine;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * Hand-written FFM binding for the EDOPro core's C API ({@code ocgapi.h}, API 11.0): 15 functions and 7 structs, small
 * enough that jextract would add a build tool for little gain. Struct layouts follow C's natural alignment, which is
 * the same on macOS arm64 and Linux x64.
 */
final class Ocg {

    static final Linker LINKER = Linker.nativeLinker();

    /** OCG_CardData: what the core asks for each passcode. */
    static final StructLayout CARD_DATA = MemoryLayout.structLayout(
            JAVA_INT.withName("code"), JAVA_INT.withName("alias"),
            ADDRESS.withName("setcodes"),                      // uint16_t*, zero-terminated; copied by the core
            JAVA_INT.withName("type"), JAVA_INT.withName("level"), JAVA_INT.withName("attribute"),
            MemoryLayout.paddingLayout(4),
            JAVA_LONG.withName("race"),
            JAVA_INT.withName("attack"), JAVA_INT.withName("defense"),
            JAVA_INT.withName("lscale"), JAVA_INT.withName("rscale"), JAVA_INT.withName("link_marker"),
            MemoryLayout.paddingLayout(4));

    static final StructLayout PLAYER = MemoryLayout.structLayout(
            JAVA_INT.withName("startingLP"), JAVA_INT.withName("startingDrawCount"), JAVA_INT.withName("drawCountPerTurn"));

    static final StructLayout DUEL_OPTIONS = MemoryLayout.structLayout(
            MemoryLayout.sequenceLayout(4, JAVA_LONG).withName("seed"),
            JAVA_LONG.withName("flags"),
            PLAYER.withName("team1"), PLAYER.withName("team2"),
            ADDRESS.withName("cardReader"), ADDRESS.withName("payload1"),
            ADDRESS.withName("scriptReader"), ADDRESS.withName("payload2"),
            ADDRESS.withName("logHandler"), ADDRESS.withName("payload3"),
            ADDRESS.withName("cardReaderDone"), ADDRESS.withName("payload4"),
            JAVA_BYTE.withName("enableUnsafeLibraries"),
            MemoryLayout.paddingLayout(7));

    static final StructLayout NEW_CARD_INFO = MemoryLayout.structLayout(
            JAVA_BYTE.withName("team"), JAVA_BYTE.withName("duelist"), MemoryLayout.paddingLayout(2),
            JAVA_INT.withName("code"),
            JAVA_BYTE.withName("con"), MemoryLayout.paddingLayout(3),
            JAVA_INT.withName("loc"), JAVA_INT.withName("seq"), JAVA_INT.withName("pos"));

    /** OCG_QueryInfo: which cards a query reads, and which of their properties ({@code QUERY_*} flags). */
    static final StructLayout QUERY_INFO = MemoryLayout.structLayout(
            JAVA_INT.withName("flags"),
            JAVA_BYTE.withName("con"), MemoryLayout.paddingLayout(3),
            JAVA_INT.withName("loc"), JAVA_INT.withName("seq"), JAVA_INT.withName("overlay_seq"));

    // Callback signatures
    static final FunctionDescriptor DATA_READER = FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, ADDRESS);
    static final FunctionDescriptor DATA_READER_DONE = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
    static final FunctionDescriptor SCRIPT_READER = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    static final FunctionDescriptor LOG_HANDLER = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_INT);

    // Statuses and constants (ocgapi_types.h, ocgapi_constants.h)
    static final int STATUS_END = 0, STATUS_AWAITING = 1, STATUS_CONTINUE = 2;
    static final int LOCATION_DECK = 0x01, LOCATION_HAND = 0x02, LOCATION_MZONE = 0x04, LOCATION_SZONE = 0x08,
            LOCATION_GRAVE = 0x10, LOCATION_REMOVED = 0x20, LOCATION_EXTRA = 0x40;
    static final int QUERY_CODE = 0x1, QUERY_POSITION = 0x2, QUERY_TYPE = 0x8, QUERY_LEVEL = 0x10, QUERY_RANK = 0x20,
            QUERY_ATTRIBUTE = 0x40, QUERY_RACE = 0x80, QUERY_ATTACK = 0x100, QUERY_DEFENSE = 0x200,
            QUERY_EQUIP_CARD = 0x4000, QUERY_OWNER = 0x40000, QUERY_TARGET_CARD = 0x8000, QUERY_OVERLAY_CARD = 0x10000, QUERY_COUNTERS = 0x20000,
            QUERY_LSCALE = 0x200000, QUERY_RSCALE = 0x400000, QUERY_END = 0x80000000;
    static final int POS_FACEUP_ATTACK = 0x1, POS_FACEDOWN_ATTACK = 0x2, POS_FACEUP_DEFENSE = 0x4,
            POS_FACEDOWN_DEFENSE = 0x8, POS_FACEUP = 0x5, POS_FACEDOWN = 0xa;

    // The rule presets (DUEL_MODE_*) and the flags they're made of
    private static final long DUEL_USE_TRAPS_IN_NEW_CHAIN = 0x4, DUEL_6_STEP_BATLLE_STEP = 0x8,
            DUEL_TRIGGER_WHEN_PRIVATE_KNOWLEDGE = 0x20, DUEL_OCG_OBSOLETE_IGNITION = 0x100, DUEL_1ST_TURN_DRAW = 0x200,
            DUEL_1_FACEUP_FIELD = 0x400, DUEL_PZONE = 0x800, DUEL_SEPARATE_PZONE = 0x1000, DUEL_EMZONE = 0x2000,
            DUEL_FSX_MMZONE = 0x4000, DUEL_TRAP_MONSTERS_NOT_USE_ZONE = 0x8000, DUEL_RETURN_TO_DECK_TRIGGERS = 0x10000,
            DUEL_TRIGGER_ONLY_IN_LOCATION = 0x20000, DUEL_SPSUMMON_ONCE_OLD_NEGATE = 0x40000,
            DUEL_CANNOT_SUMMON_OATH_OLD = 0x80000, DUEL_EQUIP_NOT_SENT_IF_MISSING_TARGET = 0x8000000L,
            DUEL_0_ATK_DESTROYED = 0x10000000L, DUEL_STORE_ATTACK_REPLAYS = 0x20000000L,
            DUEL_SINGLE_CHAIN_IN_DAMAGE_SUBSTEP = 0x40000000L, DUEL_CAN_REPOS_IF_NON_SUMPLAYER = 0x80000000L,
            DUEL_TCG_SEGOC_NONPUBLIC = 0x100000000L, DUEL_TCG_SEGOC_FIRSTTRIGGER = 0x200000000L,
            DUEL_TCG_FAST_EFFECT_IGNITION = 0x400000000L;
    static final long DUEL_MODE_MR1 = DUEL_OCG_OBSOLETE_IGNITION | DUEL_1ST_TURN_DRAW | DUEL_1_FACEUP_FIELD
            | DUEL_SPSUMMON_ONCE_OLD_NEGATE | DUEL_RETURN_TO_DECK_TRIGGERS | DUEL_CANNOT_SUMMON_OATH_OLD;
    static final long DUEL_MODE_GOAT = DUEL_MODE_MR1 | DUEL_TCG_FAST_EFFECT_IGNITION | DUEL_USE_TRAPS_IN_NEW_CHAIN
            | DUEL_6_STEP_BATLLE_STEP | DUEL_TRIGGER_WHEN_PRIVATE_KNOWLEDGE | DUEL_EQUIP_NOT_SENT_IF_MISSING_TARGET
            | DUEL_0_ATK_DESTROYED | DUEL_STORE_ATTACK_REPLAYS | DUEL_SINGLE_CHAIN_IN_DAMAGE_SUBSTEP
            | DUEL_CAN_REPOS_IF_NON_SUMPLAYER | DUEL_TCG_SEGOC_NONPUBLIC | DUEL_TCG_SEGOC_FIRSTTRIGGER;
    static final long DUEL_MODE_MR2 = DUEL_1ST_TURN_DRAW | DUEL_1_FACEUP_FIELD | DUEL_SPSUMMON_ONCE_OLD_NEGATE
            | DUEL_RETURN_TO_DECK_TRIGGERS | DUEL_CANNOT_SUMMON_OATH_OLD;
    static final long DUEL_MODE_MR3 = DUEL_PZONE | DUEL_SEPARATE_PZONE | DUEL_SPSUMMON_ONCE_OLD_NEGATE
            | DUEL_RETURN_TO_DECK_TRIGGERS | DUEL_CANNOT_SUMMON_OATH_OLD;
    static final long DUEL_MODE_MR4 = DUEL_PZONE | DUEL_EMZONE | DUEL_SPSUMMON_ONCE_OLD_NEGATE
            | DUEL_RETURN_TO_DECK_TRIGGERS | DUEL_CANNOT_SUMMON_OATH_OLD;
    static final long DUEL_MODE_MR5 = DUEL_PZONE | DUEL_EMZONE | DUEL_FSX_MMZONE | DUEL_TRAP_MONSTERS_NOT_USE_ZONE
            | DUEL_TRIGGER_ONLY_IN_LOCATION;

    final MethodHandle getVersion, createDuel, destroyDuel, duelNewCard, startDuel, duelProcess, duelGetMessage,
            duelSetResponse, loadScript, duelQueryCount, duelQueryLocation, duelQueryField;

    Ocg(Path library) {
        SymbolLookup lib = SymbolLookup.libraryLookup(library, Arena.global());
        getVersion = fn(lib, "OCG_GetVersion", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        createDuel = fn(lib, "OCG_CreateDuel", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        destroyDuel = fn(lib, "OCG_DestroyDuel", FunctionDescriptor.ofVoid(ADDRESS));
        duelNewCard = fn(lib, "OCG_DuelNewCard", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        startDuel = fn(lib, "OCG_StartDuel", FunctionDescriptor.ofVoid(ADDRESS));
        duelProcess = fn(lib, "OCG_DuelProcess", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        duelGetMessage = fn(lib, "OCG_DuelGetMessage", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        duelSetResponse = fn(lib, "OCG_DuelSetResponse", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_INT));
        loadScript = fn(lib, "OCG_LoadScript", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
        duelQueryCount = fn(lib, "OCG_DuelQueryCount", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_BYTE, JAVA_INT));
        duelQueryLocation = fn(lib, "OCG_DuelQueryLocation", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        duelQueryField = fn(lib, "OCG_DuelQueryField", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
    }

    private static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor fd) {
        return LINKER.downcallHandle(lib.find(name).orElseThrow(() -> new IllegalStateException("missing " + name)), fd);
    }

    int[] version() {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment major = a.allocate(JAVA_INT), minor = a.allocate(JAVA_INT);
            getVersion.invokeExact(major, minor);
            return new int[]{major.get(JAVA_INT, 0), minor.get(JAVA_INT, 0)};
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
