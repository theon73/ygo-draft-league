package com.ygoleague.duel.engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * EDOPro's card databases (BabelCDB, SQLite), read once into memory. When files share a code, the first one wins.
 */
final class CardDb {

    static final int TYPE_MONSTER = 0x1, TYPE_SPELL = 0x2, TYPE_TRAP = 0x4, TYPE_FUSION = 0x40, TYPE_RITUAL = 0x80,
            TYPE_SYNCHRO = 0x2000, TYPE_TOKEN = 0x4000, TYPE_XYZ = 0x800000, TYPE_LINK = 0x4000000;
    static final int EXTRA_TYPES = TYPE_FUSION | TYPE_SYNCHRO | TYPE_XYZ | TYPE_LINK;

    /** One row of {@code datas}, decoded the way EDOPro's client does it. */
    record Card(int code, int alias, int[] setcodes, int type, int level, int attribute, long race, int attack,
                int defense, int lscale, int rscale, int linkMarker, String name, String[] strings) {
        boolean isExtra() {
            return (type & TYPE_MONSTER) != 0 && (type & EXTRA_TYPES) != 0;
        }
    }

    /**
     * The databases duels load, in order: the official cards, then the unofficial ones for the World Championship
     * prize cards our TCG pools include (Ulevo, Meteo the Matchless, …; Theo's call, YGO-107). The two share no code.
     */
    static List<Path> standard(Path babelCdb) {
        return List.of(babelCdb.resolve("cards.cdb"), babelCdb.resolve("cards-unofficial.cdb"));
    }

    private final Map<Integer, Card> cards = new HashMap<>();

    CardDb(List<Path> files) throws Exception {
        for (Path file : files) {
            if (!Files.exists(file)) throw new IllegalArgumentException("no card database at " + file);
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
                 Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery("""
                         select d.id, d.alias, d.setcode, d.type, d.atk, d.def, d.level, d.race, d.attribute, t.name,
                                t.str1, t.str2, t.str3, t.str4, t.str5, t.str6, t.str7, t.str8, t.str9, t.str10, t.str11,
                                t.str12, t.str13, t.str14, t.str15, t.str16
                         from datas d left join texts t on t.id = d.id""")) {
                while (rs.next()) {
                    int type = rs.getInt(4);
                    long setcode = rs.getLong(3);
                    int[] setcodes = new int[4];
                    int n = 0;
                    for (int i = 0; i < 4; i++) {
                        int sc = (int) ((setcode >>> (16 * i)) & 0xffff);
                        if (sc != 0) setcodes[n++] = sc;
                    }
                    long level = rs.getLong(7);
                    boolean link = (type & TYPE_LINK) != 0;
                    int def = rs.getInt(6);
                    String[] strings = null;   // the card's effect descriptions (str1..str16), when it has any
                    for (int i = 0; i < 16; i++) {
                        String str = rs.getString(11 + i);
                        if (str == null || str.isBlank()) continue;
                        if (strings == null) strings = new String[16];
                        strings[i] = str;
                    }
                    cards.putIfAbsent(rs.getInt(1), new Card(rs.getInt(1), rs.getInt(2), java.util.Arrays.copyOf(setcodes, n), type,
                            (int) (level & 0xff), rs.getInt(9), rs.getLong(8), rs.getInt(5), link ? 0 : def,
                            (int) ((level >> 24) & 0xff), (int) ((level >> 16) & 0xff), link ? def : 0, rs.getString(10), strings));
                }
            }
        }
    }

    Card get(int code) {
        return cards.get(code);
    }

    java.util.Collection<Card> all() {
        return cards.values();
    }

    /**
     * An effect description's text: scripts number them {@code code << 20 | index} ({@code aux.Stringid}), the card's
     * {@code str1..str16}; code 0 is one of the core's own system strings, of which only {@link #SYSTEM} are known.
     * Null for anything unknown.
     */
    String describe(long description) {
        int code = (int) (description >>> 20), index = (int) (description & 0xfffff);
        if (code == 0) return SYSTEM.get(index);
        if (index >= 16) return null;
        Card c = cards.get(code);
        return c == null || c.strings() == null ? null : c.strings()[index];
    }

    /**
     * The core's system strings (code 0) that scripts in our pools show as options or descriptions, worded as EDOPro's
     * {@code config/strings.conf} has them (Project Ignis; not vendored): calling a coin (YGO-116), calling Monster /
     * Spell / Trap (Ominous Fortunetelling, YGO-117), summon methods, and the "cannot ..." notes effects carry. 96's
     * card name placeholder is left out. Found by scanning the pool's scripts for numeric {@code SelectOption},
     * {@code SelectYesNo} and {@code SetDescription} arguments; add more as new pools need them.
     */
    static final java.util.Map<Integer, String> SYSTEM = java.util.Map.ofEntries(
            // YGO-226: the core's own options, not from any script. 1 is the usual way when a card also has its own way to
            // be Normal Summoned or Set (Cyber Shark's "Normal Summon without Tribute" showed beside "Option 1"); 10-12
            // are a cost's alternatives (remove counters, pay LP, detach a material) beside an effect that replaces it.
            java.util.Map.entry(1, "The usual way (with Tributes)"),
            java.util.Map.entry(10, "Remove counters"),
            java.util.Map.entry(11, "Pay LP"),
            java.util.Map.entry(12, "Detach material"),
            java.util.Map.entry(5, "Special Summoned"),
            java.util.Map.entry(6, "Flip Summoned"),
            java.util.Map.entry(60, "Heads"),
            // YGO-266, the 2017 pool: the core asks 80 or 81 when a card skips your Main Phase; Dimensional Barrier
            // declares one of the Extra Deck and Ritual types (1057, 1056, 1063, 1073, 1074).
            java.util.Map.entry(80, "Enter the Battle Phase"),
            java.util.Map.entry(81, "Go to the End Phase"),
            // A monster that may be Normal Summoned or Set without Tributes, with Tributes on the field: yes skips them.
            java.util.Map.entry(90, "Summon it without Tributing?"),
            java.util.Map.entry(1056, "Fusion"),
            java.util.Map.entry(1057, "Ritual"),
            java.util.Map.entry(1063, "Synchro"),
            java.util.Map.entry(1073, "Xyz"),
            java.util.Map.entry(1074, "Pendulum"),
            java.util.Map.entry(61, "Tails"),
            java.util.Map.entry(65, "Use Effect"),
            java.util.Map.entry(70, "Monster Cards"),
            java.util.Map.entry(71, "Spell Cards"),
            java.util.Map.entry(72, "Trap Cards"),
            java.util.Map.entry(94, "Activate this card's effect now?"),
            java.util.Map.entry(96, "Use an effect to avoid destruction?"),
            java.util.Map.entry(98, "Apply a cost replacing effect?"),
            java.util.Map.entry(573, "Add the card(s) to your hand"),
            java.util.Map.entry(1068, "Equip"),
            java.util.Map.entry(1105, "Send to Hand"),
            java.util.Map.entry(1160, "Activate it as a Pendulum Spell"),
            java.util.Map.entry(1163, "Pendulum Summon"),
            java.util.Map.entry(1170, "Fusion Summon"),
            java.util.Map.entry(1171, "Ritual Summon"),
            java.util.Map.entry(1172, "Synchro Summon"),
            java.util.Map.entry(1173, "Xyz Summon"),
            java.util.Map.entry(1174, "Link Summon"),
            java.util.Map.entry(1213, "Yes"),
            java.util.Map.entry(1214, "No"),
            java.util.Map.entry(3001, "Cannot be destroyed by card effects"),
            java.util.Map.entry(3061, "Cannot be targeted by opponent's card effects"),
            java.util.Map.entry(3205, "Can attack directly"),
            java.util.Map.entry(3206, "Cannot attack"),
            java.util.Map.entry(3207, "Cannot attack directly"),
            java.util.Map.entry(3208, "Inflicts piercing battle damage"),
            java.util.Map.entry(3302, "Cannot activate its effects"),
            java.util.Map.entry(3303, "Cannot be Tributed"),
            java.util.Map.entry(3304, "Cannot be Tributed for a Tribute Summon"),
            java.util.Map.entry(3308, "Cannot be negated"),
            java.util.Map.entry(3313, "Cannot change its battle position"),
            java.util.Map.entry(3314, "Cannot apply its effects"));

    String name(int code) {
        Card c = cards.get(code);
        return c == null || c.name() == null ? String.valueOf(code) : c.name();
    }
}
