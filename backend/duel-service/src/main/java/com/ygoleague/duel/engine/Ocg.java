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
 * Hand-written FFM binding for the EDOPro core's C API ({@code ocgapi.h}, API 11.0): 13 functions and 6 structs, small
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

    // Callback signatures
    static final FunctionDescriptor DATA_READER = FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, ADDRESS);
    static final FunctionDescriptor DATA_READER_DONE = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
    static final FunctionDescriptor SCRIPT_READER = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    static final FunctionDescriptor LOG_HANDLER = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_INT);

    // Statuses and constants used by the spike (ocgapi_types.h, ocgapi_constants.h)
    static final int STATUS_END = 0, STATUS_AWAITING = 1, STATUS_CONTINUE = 2;
    static final int LOCATION_DECK = 0x01, LOCATION_EXTRA = 0x40;
    static final int POS_FACEDOWN_DEFENSE = 0x8;
    static final long DUEL_PZONE = 0x800, DUEL_EMZONE = 0x2000, DUEL_FSX_MMZONE = 0x4000,
            DUEL_TRAP_MONSTERS_NOT_USE_ZONE = 0x8000, DUEL_TRIGGER_ONLY_IN_LOCATION = 0x20000;
    static final long DUEL_MODE_MR5 = DUEL_PZONE | DUEL_EMZONE | DUEL_FSX_MMZONE | DUEL_TRAP_MONSTERS_NOT_USE_ZONE
            | DUEL_TRIGGER_ONLY_IN_LOCATION;

    final MethodHandle getVersion, createDuel, destroyDuel, duelNewCard, startDuel, duelProcess, duelGetMessage,
            duelSetResponse, loadScript, duelQueryCount;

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
