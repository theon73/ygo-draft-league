package com.ygoleague.api.cosmetic;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.cosmetic.CosmeticKind;
import com.ygoleague.cosmetic.Cosmetics;
import com.ygoleague.cosmetic.Cosmetics.LookRequest;
import com.ygoleague.cosmetic.Cosmetics.LookView;
import com.ygoleague.cosmetic.Cosmetics.Mine;
import com.ygoleague.cosmetic.Cosmetics.SeatLooks;
import com.ygoleague.cosmetic.Cosmetics.UploadView;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Card sleeves and duel mats (YGO-279): your own, a duel's, and an upload's file. Rules are in {@link Cosmetics}. */
@RestController
public class CosmeticsController {

    /**
     * An upload's file is cached for a day, not a year like card art: a removed one is gone from the backend at once,
     * and from browsers that already had it within a day. Its key is never reused, so it never goes stale.
     */
    private static final CacheControl A_DAY = CacheControl.maxAge(Duration.ofDays(1)).cachePublic();

    private final Cosmetics cosmetics;

    public CosmeticsController(Cosmetics cosmetics) {
        this.cosmetics = cosmetics;
    }

    @GetMapping("/api/me/cosmetics")
    public Mine mine(@AuthenticationPrincipal CurrentUser user) {
        return cosmetics.mine(user.userId());
    }

    /**
     * {@code kind}: {@code sleeve} or {@code mat}. The file is a picture, ideally already cut to the kind's shape;
     * {@code name} is optional.
     */
    @PostMapping(path = "/api/me/cosmetics/{kind}/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UploadView upload(@PathVariable String kind, @RequestParam("file") MultipartFile file,
                             @RequestParam(name = "name", required = false) String name,
                             @AuthenticationPrincipal CurrentUser user) throws IOException {
        return cosmetics.upload(user.userId(), kind(kind), file.getBytes(), name);
    }

    public record RenameRequest(String name) {}

    @PatchMapping("/api/me/cosmetics/uploads/{key}")
    public UploadView rename(@PathVariable String key, @RequestBody RenameRequest body, @AuthenticationPrincipal CurrentUser user) {
        return cosmetics.rename(user.userId(), key, body.name());
    }

    @DeleteMapping("/api/me/cosmetics/uploads/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUpload(@PathVariable String key, @AuthenticationPrincipal CurrentUser user) {
        cosmetics.deleteUpload(user.userId(), key);
    }

    @PutMapping("/api/me/cosmetics/{kind}")
    public LookView choose(@PathVariable String kind, @RequestBody(required = false) LookRequest body,
                           @AuthenticationPrincipal CurrentUser user) {
        return cosmetics.choose(user.userId(), kind(kind), body);
    }

    /** Each person's seat's sleeve and mat in a duel, by seat ("0", "1"); a bot's seat is missing (standard). */
    @GetMapping("/api/duels/{duelId}/looks")
    public Map<Integer, SeatLooks> duelLooks(@PathVariable UUID duelId) {
        return cosmetics.duelLooks(duelId);
    }

    public record ReportRequest(String key) {}

    @PostMapping("/api/cosmetics/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void report(@RequestBody ReportRequest body, @AuthenticationPrincipal CurrentUser user) {
        cosmetics.report(user.userId(), body.key());
    }

    /** Public, like card art (on the session-free chain, SecurityConfig): a random key is the only way to it. */
    @GetMapping("/api/cosmetic-files/{key}")
    public ResponseEntity<byte[]> file(@PathVariable String key) {
        return cosmetics.file(key)
                .map(bytes -> ResponseEntity.ok().contentType(MediaType.parseMediaType("image/webp")).cacheControl(A_DAY).body(bytes))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    static CosmeticKind kind(String kind) {
        return switch (kind) {
            case "sleeve" -> CosmeticKind.SLEEVE;
            case "mat" -> CosmeticKind.MAT;
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such kind");
        };
    }
}
