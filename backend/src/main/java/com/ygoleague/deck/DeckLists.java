package com.ygoleague.deck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deck lists as text (YGO-128): reading a pasted or uploaded deck, a {@code .ydk} file or a list of names, and writing
 * both shapes back out. Pure logic, no Spring and no catalog: lines come back with names or passcodes, and the service
 * resolves them to cards.
 *
 * <p>The text list reads what people paste from Dueling Nexus, wikis, Discord and this site's own export:
 * <pre>
 * Main Deck:
 * 3x Des Frog
 * Mother Grizzly x2
 * 1 Sangan
 * Polymerization
 * ---------
 * Extra Deck:
 * 3x D.3.S. Frog
 * </pre>
 * Section headers ("Main", "Extra Deck (3)", "Side:", "Fusion Deck"), counts before or after the name ("3x", "3 ",
 * "x3"), separator lines and "//" comments. Headers such as "Monsters (20)" or "Spells:" are skipped without changing
 * the section. A line that is a card's whole name (e.g. "7 Colored Fish") is kept whole as well as split, so the
 * resolver can try it first.
 */
public final class DeckLists {

    public enum Section { MAIN, EXTRA, SIDE }

    /**
     * One card line. {@code text} is the trimmed line (a whole-name candidate); {@code name} and {@code copies} are
     * what a count prefix or suffix leaves; {@code passcode} is set for {@code .ydk} lines (and then name is null).
     */
    public record Line(int number, String text, Section section, String name, Long passcode, int copies) {}

    /** A parsed list. {@code ydk}: read as a .ydk file. {@code junk}: lines that aren't cards (in a .ydk, non-numbers). */
    public record Parsed(boolean ydk, List<Line> cards, List<Line> junk) {}

    /** One row of an exported list. */
    public record Row(String name, long passcode, int copies) {}

    static final int MAX_COPIES_PER_LINE = 99;

    private static final Pattern SEPARATOR = Pattern.compile("^[-=_*~#\\s]{3,}$");
    private static final Pattern SECTION = Pattern.compile(
            "^(main|extra|side|fusion)(\\s+deck)?\\s*(\\(\\s*\\d+\\s*\\)|\\d+)?\\s*:?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern KIND_HEADER = Pattern.compile(
            "^(monsters?|spells?|traps?)(\\s+cards?)?\\s*(\\(\\s*\\d+\\s*\\)|\\d+)?\\s*:?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COUNT_FIRST = Pattern.compile("^(\\d{1,2})\\s*(?:[x×]\\s*|\\s+)(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COUNT_LAST = Pattern.compile("^(.+?)\\s+[x×]\\s*(\\d{1,2})$", Pattern.CASE_INSENSITIVE);
    private static final Pattern BULLET = Pattern.compile("^[-*•·]\\s+");
    private static final Pattern DIGITS = Pattern.compile("^\\d{1,10}$");

    private DeckLists() {}

    /** Reads either shape; a {@code .ydk} is recognised by its section markers, or by every line being a passcode. */
    public static Parsed parse(String content) {
        List<String> lines = (content == null ? "" : content).lines().map(String::strip).toList();
        return looksLikeYdk(lines) ? parseYdk(lines) : parseText(lines);
    }

    private static boolean looksLikeYdk(List<String> lines) {
        boolean any = false;
        for (String l : lines) {
            String lower = l.toLowerCase(Locale.ROOT);
            if (lower.equals("#main") || lower.equals("#extra") || lower.equals("!side")) return true;
            if (l.isEmpty() || l.startsWith("#")) continue;
            if (!DIGITS.matcher(l).matches()) return false;
            any = true;
        }
        return any;
    }

    private static Parsed parseYdk(List<String> lines) {
        List<Line> cards = new ArrayList<>();
        List<Line> junk = new ArrayList<>();
        Section section = Section.MAIN;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            String lower = l.toLowerCase(Locale.ROOT);
            if (lower.equals("#main")) section = Section.MAIN;
            else if (lower.equals("#extra")) section = Section.EXTRA;
            else if (lower.equals("!side")) section = Section.SIDE;
            else if (l.isEmpty() || l.startsWith("#")) continue;
            else if (DIGITS.matcher(l).matches()) cards.add(new Line(i + 1, l, section, null, Long.parseLong(l), 1));
            else junk.add(new Line(i + 1, l, section, null, null, 0));
        }
        return new Parsed(true, cards, junk);
    }

    private static Parsed parseText(List<String> lines) {
        List<Line> cards = new ArrayList<>();
        Section section = Section.MAIN;
        for (int i = 0; i < lines.size(); i++) {
            String l = BULLET.matcher(lines.get(i)).replaceFirst("").strip();
            if (l.isEmpty() || l.startsWith("//") || SEPARATOR.matcher(l).matches() || KIND_HEADER.matcher(l).matches()) continue;
            Matcher header = SECTION.matcher(l);
            if (header.matches()) {
                section = switch (header.group(1).toLowerCase(Locale.ROOT)) {
                    case "extra", "fusion" -> Section.EXTRA;
                    case "side" -> Section.SIDE;
                    default -> Section.MAIN;
                };
                continue;
            }
            String name = l;
            int copies = 1;
            Matcher m = COUNT_FIRST.matcher(l);
            if (m.matches()) {
                copies = Integer.parseInt(m.group(1));
                name = m.group(2).strip();
            } else if ((m = COUNT_LAST.matcher(l)).matches()) {
                name = m.group(1).strip();
                copies = Integer.parseInt(m.group(2));
            }
            cards.add(new Line(i + 1, l, section, name, null, Math.clamp(copies, 0, MAX_COPIES_PER_LINE)));
        }
        return new Parsed(false, cards, List.of());
    }

    /**
     * The list in Theo's shape: each non-empty section under its heading, {@code Nx Name} per row, and a line of
     * dashes after each section.
     */
    public static String text(List<Row> main, List<Row> extra, List<Row> side) {
        StringBuilder out = new StringBuilder();
        section(out, "Main Deck", main);
        section(out, "Extra Deck", extra);
        section(out, "Side Deck", side);
        return out.toString();
    }

    private static void section(StringBuilder out, String title, List<Row> rows) {
        if (rows.isEmpty()) return;
        out.append(title).append(":\n");
        for (Row r : rows) out.append(r.copies()).append("x ").append(r.name()).append('\n');
        out.append("---------\n");
    }

    /** A {@code .ydk}: one passcode per copy under {@code #main}, {@code #extra} and {@code !side}. */
    public static String ydk(List<Row> main, List<Row> extra, List<Row> side) {
        StringBuilder out = new StringBuilder("#created by YGO Draft League\n#main\n");
        passcodes(out, main);
        out.append("#extra\n");
        passcodes(out, extra);
        out.append("!side\n");
        passcodes(out, side);
        return out.toString();
    }

    private static void passcodes(StringBuilder out, List<Row> rows) {
        for (Row r : rows) for (int i = 0; i < r.copies(); i++) out.append(r.passcode()).append('\n');
    }
}
