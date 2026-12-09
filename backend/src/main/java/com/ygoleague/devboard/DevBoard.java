package com.ygoleague.devboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The local sprint board (YGO-142): our tickets and ideas, from two sources. Git knows what's finished: a ticket with a
 * commit on {@code main} is done, and one on a pushed {@code ygo-<n>-...} branch that isn't merged is awaiting merge.
 * {@code docs/board.yaml} holds the rest: ideas, what's next and in progress, and notes on any ticket. Git's facts win
 * over the file's status, so a merged ticket never sits in the wrong column. No Spring here: unit-testable.
 */
public final class DevBoard {

    /** The columns, in order. */
    public enum Status { IDEA, NEXT, DOING, REVIEW, DONE }

    /**
     * One card. {@code id} is "YGO-142" for a ticket, or any short key for an idea without a number yet; {@code date}
     * is the latest commit's (ISO), if git has one.
     */
    public record Item(String id, String title, Status status, String notes, List<String> links, String branch,
                       String date) {}

    /** A ticket as git sees it: its first commit's summary, latest commit date, and branch if unmerged. */
    record GitTicket(int number, String title, String date, String branch) {}

    private static final Pattern TICKET = Pattern.compile("^YGO-(\\d+):\\s*(.*)$");
    private static final Pattern BRANCH = Pattern.compile("^(?:origin/)?ygo-(\\d+)-.*$");

    private DevBoard() {}

    /**
     * The tickets in a {@code git log --format=%s%x1f%cI} listing (newest first): each YGO-n's title from its first
     * (oldest) commit, its date from its latest. Other commits (merges) are skipped.
     */
    static Map<Integer, GitTicket> ticketsInLog(String log, String branch) {
        Map<Integer, GitTicket> out = new LinkedHashMap<>();
        for (String line : log.split("\n")) {
            String[] parts = line.split("\u001f", 2);
            Matcher m = TICKET.matcher(parts[0].trim());
            if (!m.matches()) continue;
            int n = Integer.parseInt(m.group(1));
            String date = parts.length > 1 ? parts[1].trim() : null;
            GitTicket seen = out.get(n);
            // Newest first: keep the first date seen, and let older commits replace the title.
            out.put(n, new GitTicket(n, m.group(2).trim(), seen == null ? date : seen.date(), branch));
        }
        return out;
    }

    /** The ticket number in a branch name ({@code ygo-142-dev-board}, or with {@code origin/}), or null. */
    static Integer ticketOfBranch(String branch) {
        Matcher m = BRANCH.matcher(branch.trim());
        return m.matches() ? Integer.parseInt(m.group(1)) : null;
    }

    /** The board file's items: a YAML list under {@code items}, each with id, title, status, notes, links, branch. */
    @SuppressWarnings("unchecked")
    static List<Item> fileItems(String yaml) {
        if (yaml == null || yaml.isBlank()) return List.of();
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        if (!(doc instanceof Map<?, ?> map) || !(map.get("items") instanceof List<?> list)) return List.of();
        List<Item> out = new ArrayList<>();
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> raw)) continue;
            Map<String, Object> m = (Map<String, Object>) raw;
            String id = text(m.get("id"));
            if (id == null) continue;
            List<String> links = m.get("links") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
            out.add(new Item(id, text(m.get("title")), status(text(m.get("status"))), text(m.get("notes")), links,
                    text(m.get("branch")), null));
        }
        return out;
    }

    private static String text(Object o) {
        return o == null ? null : String.valueOf(o).strip();
    }

    /** A status as written in the file: idea, next, doing (or "in progress"), review, done; anything else is an idea. */
    static Status status(String s) {
        if (s == null) return Status.IDEA;
        return switch (s.toLowerCase().replace(' ', '-')) {
            case "next", "todo" -> Status.NEXT;
            case "doing", "in-progress" -> Status.DOING;
            case "review", "awaiting-merge" -> Status.REVIEW;
            case "done", "merged" -> Status.DONE;
            default -> Status.IDEA;
        };
    }

    /**
     * The board: the file's items, with git's facts laid over them (merged: done; pushed and unmerged: awaiting
     * merge; the checked-out ticket branch: in progress, if the file says nothing further along), and every ticket git
     * knows that the file doesn't list. Within a column, the newest ticket first.
     */
    static List<Item> merge(List<Item> file, Map<Integer, GitTicket> merged, Map<Integer, GitTicket> unmerged,
                            String currentBranch) {
        Map<String, Item> byId = new LinkedHashMap<>();
        for (Item i : file) byId.put(i.id().toUpperCase(), i);
        Integer current = currentBranch == null ? null : ticketOfBranch(currentBranch);
        if (current != null && !merged.containsKey(current) && !unmerged.containsKey(current)) {
            String id = "YGO-" + current;
            Item i = byId.get(id);
            if (i == null) byId.put(id, new Item(id, slug(currentBranch), Status.DOING, null, List.of(), currentBranch, null));
            else if (i.status().ordinal() < Status.DOING.ordinal())
                byId.put(id, new Item(i.id(), i.title(), Status.DOING, i.notes(), i.links(), currentBranch, null));
        }
        overlay(byId, unmerged, Status.REVIEW);
        overlay(byId, merged, Status.DONE);
        List<Item> out = new ArrayList<>(byId.values());
        out.sort(Comparator.comparing(Item::status).thenComparing(DevBoard::number, Comparator.reverseOrder()));
        return out;
    }

    private static void overlay(Map<String, Item> byId, Map<Integer, GitTicket> tickets, Status status) {
        for (GitTicket t : tickets.values()) {
            String id = "YGO-" + t.number();
            Item i = byId.get(id);
            byId.put(id, new Item(id, i != null && i.title() != null ? i.title() : t.title(), status,
                    i == null ? null : i.notes(), i == null ? List.of() : i.links(),
                    status == Status.DONE ? null : t.branch(), t.date()));
        }
    }

    /** A ticket's number for sorting (newest first); ideas without one come after, in file order. */
    private static int number(Item i) {
        Matcher m = Pattern.compile("^YGO-(\\d+)$", Pattern.CASE_INSENSITIVE).matcher(i.id());
        return m.matches() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** "ygo-142-dev-board" as a title until the file gives one: "dev board". */
    private static String slug(String branch) {
        return branch.replaceFirst("^(?:origin/)?ygo-\\d+-", "").replace('-', ' ');
    }
}
