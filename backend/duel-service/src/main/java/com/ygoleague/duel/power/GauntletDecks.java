package com.ygoleague.duel.power;

import com.ygoleague.duel.api.DuelSpec.Deck;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Decks the way a Gauntlet draft deals them (YGO-207), from a ratings file ({@code gauntlet/ratings/<set>.csv}): 40
 * Main Deck cards in the default proportions (22 monsters, 10 spells, 8 traps), each slot's card from a tier group
 * drawn by the Balanced odds (filler 5, playable 45, strong 40, premium 10, out of 100), three slots guaranteed premium
 * (the offers at picks 10, 20 and 30), up to 3 copies of a card, no ban list. Undraftable cards never come; Extra Deck
 * cards neither, since a Gauntlet deals them only inside bundles, which this leaves out.
 * <p>
 * A stand-in, not a draft: the cards come at random within their group, where a player picks the one that suits their
 * deck. That is what the card-power run wants: every card meets every kind of deck.
 */
public final class GauntletDecks {

    public enum Kind { MONSTER, SPELL, TRAP }

    /** Filler (tier 1), playable (2), strong (3), premium (4 to 6). */
    public enum Group {
        FILLER, PLAYABLE, STRONG, PREMIUM;

        public static Group of(int tier) {
            return tier <= 1 ? FILLER : tier == 2 ? PLAYABLE : tier == 3 ? STRONG : PREMIUM;
        }
    }

    /** A card the ratings file rates. */
    public record Rated(int code, String name, Kind kind, int tier) {}

    public static final Map<Kind, Integer> PROPORTIONS = Map.of(Kind.MONSTER, 22, Kind.SPELL, 10, Kind.TRAP, 8);
    /** The Balanced tier mix (YGO-58), by group, out of 100. */
    public static final int[] ODDS = {5, 45, 40, 10};
    public static final int GUARANTEED_PREMIUM = 3, MAX_COPIES = 3;

    private final Map<Integer, Rated> cards;
    private final Map<Kind, Map<Group, List<Rated>>> byGroup = new EnumMap<>(Kind.class);

    public GauntletDecks(List<Rated> rated) {
        Map<Integer, Rated> all = new LinkedHashMap<>();
        for (Rated r : rated) all.put(r.code(), r);
        this.cards = Map.copyOf(all);
        for (Kind k : Kind.values()) {
            Map<Group, List<Rated>> groups = new EnumMap<>(Group.class);
            for (Group g : Group.values()) groups.put(g, new ArrayList<>());
            byGroup.put(k, groups);
        }
        for (Rated r : all.values()) byGroup.get(r.kind()).get(Group.of(r.tier())).add(r);
    }

    /** Every card a deck can hold, by passcode. */
    public Map<Integer, Rated> cards() {
        return cards;
    }

    /**
     * Reads a ratings file: its draftable Main Deck cards (columns {@code kind}, {@code tier}, {@code undraftable},
     * {@code name}, {@code passcode}).
     */
    public static GauntletDecks read(Path csv) throws IOException {
        List<List<String>> rows = Csv.parse(Files.readString(csv));
        List<String> header = rows.getFirst();
        int kind = header.indexOf("kind"), tier = header.indexOf("tier"), undraftable = header.indexOf("undraftable"),
                name = header.indexOf("name"), passcode = header.indexOf("passcode");
        List<Rated> out = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() <= passcode || !row.get(undraftable).isBlank()) continue;
            Kind k = switch (row.get(kind)) {
                case "Monster" -> Kind.MONSTER;
                case "Spell" -> Kind.SPELL;
                case "Trap" -> Kind.TRAP;
                default -> null;   // Extra Deck: only in bundles
            };
            if (k == null) continue;
            out.add(new Rated(Integer.parseInt(row.get(passcode)), row.get(name), k, Integer.parseInt(row.get(tier))));
        }
        return new GauntletDecks(out);
    }

    /** A random deck: 40 Main Deck cards, no Extra Deck. */
    public Deck random(Random rng) {
        List<Kind> slots = new ArrayList<>();
        for (Kind k : Kind.values()) for (int i = 0; i < PROPORTIONS.get(k); i++) slots.add(k);
        java.util.Collections.shuffle(slots, rng);
        Map<Integer, Integer> copies = new HashMap<>();
        List<Integer> main = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            Kind k = slots.get(i);
            Group g = i < GUARANTEED_PREMIUM ? Group.PREMIUM : group(rng);
            main.add(pick(k, g, copies, rng).code());
        }
        return new Deck(main, List.of());
    }

    private static Group group(Random rng) {
        int roll = rng.nextInt(100);
        for (Group g : Group.values()) {
            roll -= ODDS[g.ordinal()];
            if (roll < 0) return g;
        }
        return Group.PLAYABLE;
    }

    /** A card of the kind from the group (the nearest group with one left, if it has none under the copy limit). */
    private Rated pick(Kind k, Group g, Map<Integer, Integer> copies, Random rng) {
        Group[] order = nearest(g);
        for (Group tryGroup : order) {
            List<Rated> pool = byGroup.get(k).get(tryGroup);
            for (int attempt = 0; attempt < 20 && !pool.isEmpty(); attempt++) {
                Rated r = pool.get(rng.nextInt(pool.size()));
                if (copies.merge(r.code(), 1, Integer::sum) <= MAX_COPIES) return r;
                copies.merge(r.code(), -1, Integer::sum);
            }
        }
        throw new IllegalStateException("No " + k + " card left to deal");
    }

    private static Group[] nearest(Group g) {
        List<Group> out = new ArrayList<>(List.of(Group.values()));
        out.sort(java.util.Comparator.comparingInt(o -> Math.abs(o.ordinal() - g.ordinal())));
        return out.toArray(Group[]::new);
    }

    /** A small CSV reader: quoted fields with commas, doubled quotes and line breaks. */
    static final class Csv {
        static List<List<String>> parse(String text) {
            List<List<String>> rows = new ArrayList<>();
            List<String> row = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            boolean quoted = false;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (quoted) {
                    if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') { field.append('"'); i++; }
                    else if (c == '"') quoted = false;
                    else field.append(c);
                } else if (c == '"') quoted = true;
                else if (c == ',') { row.add(field.toString()); field.setLength(0); }
                else if (c == '\n' || c == '\r') {
                    if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    row.add(field.toString()); field.setLength(0);
                    if (!(row.size() == 1 && row.getFirst().isEmpty())) rows.add(row);
                    row = new ArrayList<>();
                } else field.append(c);
            }
            if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); rows.add(row); }
            return rows;
        }
    }
}
