package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.DuelExport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The admin page's duel export (YGO-228): how many duels a time range holds, then the download. {@code from} and
 * {@code to} are instants ({@code [from, to)}); {@code kinds} defaults to the duels against a bot; {@code player} is a
 * public user id.
 */
@RestController
@RequestMapping("/api/admin/duel-export")
public class AdminDuelExportController {

    private static final Logger log = LoggerFactory.getLogger(AdminDuelExportController.class);

    private final DuelExport export;

    public AdminDuelExportController(DuelExport export) {
        this.export = export;
    }

    @GetMapping("/preview")
    public DuelExport.Preview preview(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                      @RequestParam(required = false) List<DuelExport.Kind> kinds,
                                      @RequestParam(required = false) String player) {
        return export.preview(new DuelExport.Filter(from, to, kinds(kinds), player));
    }

    @GetMapping(value = "/duels.zip", produces = "application/zip")
    public ResponseEntity<byte[]> download(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                           @RequestParam(required = false) List<DuelExport.Kind> kinds,
                                           @RequestParam(required = false) String player,
                                           @AuthenticationPrincipal CurrentUser admin) {
        DuelExport.Filter filter = new DuelExport.Filter(from, to, kinds(kinds), player);
        byte[] zip = export.zip(filter);
        log.info("Duel export by {}: {}", admin, filter);
        String name = "duels-" + day(from) + "-to-" + day(to) + ".zip";
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"").body(zip);
    }

    private static Set<DuelExport.Kind> kinds(List<DuelExport.Kind> kinds) {
        return kinds == null || kinds.isEmpty() ? EnumSet.of(DuelExport.Kind.BOT, DuelExport.Kind.GAUNTLET_BOT) : EnumSet.copyOf(kinds);
    }

    private static String day(Instant i) {
        return i.toString().substring(0, 10);
    }
}
