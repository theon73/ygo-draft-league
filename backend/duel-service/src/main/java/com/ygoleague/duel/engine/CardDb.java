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
                int defense, int lscale, int rscale, int linkMarker, String name) {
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
                         select d.id, d.alias, d.setcode, d.type, d.atk, d.def, d.level, d.race, d.attribute, t.name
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
                    cards.putIfAbsent(rs.getInt(1), new Card(rs.getInt(1), rs.getInt(2), java.util.Arrays.copyOf(setcodes, n), type,
                            (int) (level & 0xff), rs.getInt(9), rs.getLong(8), rs.getInt(5), link ? 0 : def,
                            (int) ((level >> 24) & 0xff), (int) ((level >> 16) & 0xff), link ? def : 0, rs.getString(10)));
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

    String name(int code) {
        Card c = cards.get(code);
        return c == null || c.name() == null ? String.valueOf(code) : c.name();
    }
}
