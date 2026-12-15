package com.ygoleague.devboard;

import com.ygoleague.auth.DevLoginController;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The local sprint board (YGO-142), {@code GET /api/dev/board}. Only exists under the {@code dev} profile, like the
 * "log in as…" switcher: never on the live site. Reads {@code docs/board.yaml} and the checkout's git refs (as of the
 * last fetch; it never fetches), so the board is current on every load. See {@link DevBoard}.
 */
@RestController
@RequestMapping("/api/dev/board")
@Profile(DevLoginController.PROFILE)
public class DevBoardController {

    /** The board. {@code warning}: what couldn't be read (no git, no board file), shown on the page. */
    public record Board(List<DevBoard.Item> items, List<DevBoard.Epic> epics, String currentBranch, String warning) {}

    private final Path repo;

    /** {@code app.dev-board.repo}: the repository's root; bootRun runs in {@code backend/}, so its parent. */
    public DevBoardController(@Value("${app.dev-board.repo:..}") String repo) {
        this.repo = Path.of(repo).toAbsolutePath().normalize();
    }

    @GetMapping
    public Board board() {
        List<String> warnings = new ArrayList<>();
        String yaml = null;
        Path file = repo.resolve("docs/board.yaml");
        try {
            yaml = Files.readString(file);
        } catch (IOException e) {
            warnings.add("No board file at " + file);
        }
        Map<Integer, DevBoard.GitTicket> merged = Map.of();
        Map<Integer, DevBoard.GitTicket> unmerged = new LinkedHashMap<>();
        String current = null;
        try {
            merged = DevBoard.ticketsInLog(git("log", "origin/main", "--format=%s%x1f%cI"), null);
            for (String branch : git("branch", "-r", "--no-merged", "origin/main", "--format=%(refname:short)").split("\n")) {
                if (branch.isBlank() || DevBoard.ticketOfBranch(branch) == null) continue;
                String log = git("log", "origin/main.." + branch.strip(), "--format=%s%x1f%cI");
                DevBoard.ticketsInLog(log, branch.strip().replaceFirst("^origin/", "")).forEach(unmerged::putIfAbsent);
            }
            current = git("rev-parse", "--abbrev-ref", "HEAD").strip();
            if (current.equals("HEAD")) current = null;   // a detached checkout
        } catch (IOException e) {
            warnings.add("Git couldn't be read: " + e.getMessage());
        }
        List<DevBoard.Item> fileItems;
        List<DevBoard.Epic> epics;
        try {
            fileItems = DevBoard.fileItems(yaml);
            epics = DevBoard.fileEpics(yaml);
        } catch (RuntimeException e) {
            warnings.add("The board file isn't valid YAML: " + e.getMessage());
            fileItems = List.of();
            epics = List.of();
        }
        return new Board(DevBoard.merge(fileItems, merged, unmerged, current), epics, current,
                warnings.isEmpty() ? null : String.join(" ", warnings));
    }

    private String git(String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of("git", "-C", repo.toString()));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!p.waitFor(10, TimeUnit.SECONDS) || p.exitValue() != 0)
                throw new IOException("git " + String.join(" ", args) + ": " + out.strip());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
        return out;
    }
}
