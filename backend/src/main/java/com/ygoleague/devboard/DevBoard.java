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
 *
 * <p>Epics (YGO-191) group the work into initiatives: the file's {@code epics} list, each item naming its {@code epic}
 * and the items it {@code needs} first. An item whose needs aren't all done is waiting on them, so the board can tell
 * what's ready to start.
 */
public final class DevBoard {

    /** The columns, in order. */
    public enum Status { IDEA, NEXT, DOING, REVIEW, DONE }

    /**
     * One card. {@code id} is "YGO-142" for a ticket, or any short key for an idea without a number yet; {@code date}
     * is the latest commit's (ISO), if git has one. {@code epic}: the epic's id, if any. {@code needs}: the ids this
     * waits for; {@code waitingOn}: those not done yet (computed).
     */
    public record Item(String id, String title, Status status, String notes, List<String> links, String branch,
                       String date, String epic, List<String> needs, List<String> waitingOn) {

        public Item {
            links = links == null ? List.of() : List.copyOf(links);
            needs = needs == null ? List.of() : List.copyOf(needs);
            waitingOn = waitingOn == null ? List.of() : List.copyOf(waitingOn);
        }

        Item with(Status status, String title, String branch, String date) {
            return new Item(id, title, status, notes, links, branch, date, epic, needs, waitingOn);
        }
    }

    /** When an epic's work is due, in board order. */
    public enum When { NOW, SOON, LATER }

    /**
     * An initiative: what it's for ({@code goal}), when ({@code when}), and the finished tickets that already belong to
     * it ({@code built}, for the record; git has no epics).
     */
    public record Epic(String id, String title, String goal, When when, List<String> built) {
        public Epic {
            built = built == null ? List.of() : List.copyOf(built);
        }
    }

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

    /**
     * The board file's items: a YAML list under {@code items}, each with id, title, status, notes, links, branch, and
     * optionally epic and needs.
     */
    static List<Item> fileItems(String yaml) {
        List<Item> out = new ArrayList<>();
        for (Map<String, Object> m : entries(yaml, "items")) {
            String id = text(m.get("id"));
            if (id == null) continue;
            out.add(new Item(id, text(m.get("title")), status(text(m.get("status"))), text(m.get("notes")),
                    texts(m.get("links")), text(m.get("branch")), null, text(m.get("epic")), texts(m.get("needs")),
                    null));
        }
        return out;
    }

    /** The board file's epics: a YAML list under {@code epics}, each with id, title, goal, when and built. */
    static List<Epic> fileEpics(String yaml) {
        List<Epic> out = new ArrayList<>();
        for (Map<String, Object> m : entries(yaml, "epics")) {
            String id = text(m.get("id"));
            if (id == null) continue;
            out.add(new Epic(id, text(m.get("title")), text(m.get("goal")), when(text(m.get("when"))),
                    texts(m.get("built"))));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> entries(String yaml, String key) {
        if (yaml == null || yaml.isBlank()) return List.of();
        Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        if (!(doc instanceof Map<?, ?> map) || !(map.get(key) instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : list) if (o instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        return out;
    }

    private static String text(Object o) {
        return o == null ? null : String.valueOf(o).strip();
    }

    private static List<String> texts(Object o) {
        return o instanceof List<?> l ? l.stream().map(DevBoard::text).toList() : List.of();
    }

    /** An epic's when: now, soon or later; anything else is later. */
    static When when(String s) {
        if (s == null) return When.LATER;
        return switch (s.toLowerCase()) {
            case "now" -> When.NOW;
            case "soon", "next" -> When.SOON;
            default -> When.LATER;
        };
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
            if (i == null) byId.put(id, new Item(id, slug(currentBranch), Status.DOING, null, null, currentBranch, null,
                    null, null, null));
            else if (i.status().ordinal() < Status.DOING.ordinal())
                byId.put(id, i.with(Status.DOING, i.title(), currentBranch, null));
        }
        overlay(byId, unmerged, Status.REVIEW);
        overlay(byId, merged, Status.DONE);
        List<Item> out = new ArrayList<>();
        for (Item i : byId.values()) {
            // A need is met once it's done; one the board doesn't know at all can't be checked, so it still waits.
            List<String> waiting = i.status() == Status.DONE ? List.of() : i.needs().stream()
                    .filter(n -> { Item need = byId.get(n.toUpperCase()); return need == null || need.status() != Status.DONE; })
                    .toList();
            out.add(new Item(i.id(), i.title(), i.status(), i.notes(), i.links(), i.branch(), i.date(), i.epic(),
                    i.needs(), waiting));
        }
        out.sort(Comparator.comparing(Item::status).thenComparing(DevBoard::number, Comparator.reverseOrder()));
        return out;
    }

    private static void overlay(Map<String, Item> byId, Map<Integer, GitTicket> tickets, Status status) {
        for (GitTicket t : tickets.values()) {
            String id = "YGO-" + t.number();
            Item i = byId.get(id);
            String title = i != null && i.title() != null ? i.title() : t.title();
            String branch = status == Status.DONE ? null : t.branch();
            byId.put(id, i == null ? new Item(id, title, status, null, null, branch, t.date(), null, null, null)
                    : i.with(status, title, branch, t.date()));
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
