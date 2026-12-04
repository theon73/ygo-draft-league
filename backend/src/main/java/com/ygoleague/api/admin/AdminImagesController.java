package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.image.CardImageService;
import com.ygoleague.image.ImageWarmer;
import com.ygoleague.image.ImageVariant;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The image cache for site admins: how warm it is, and a manual warm-up of a whole format (every artwork, not just
 * the pools' first ones). Production warms every card's first artwork itself ({@link ImageWarmer}); this one also takes alternate artworks. Idempotent: cached
 * images are skipped.
 */
@RestController
@RequestMapping("/api/admin/card-images")
public class AdminImagesController {

    private static final Logger log = LoggerFactory.getLogger(AdminImagesController.class);

    public record Queued(int queued) {}

    private final CardImageService images;
    private final ImageWarmer warmer;

    public AdminImagesController(CardImageService images, ImageWarmer warmer) {
        this.images = images;
        this.warmer = warmer;
    }

    /** How much of the catalog's images are stored (YGO-90): one listing of the store per size. */
    @GetMapping("/status")
    public ImageWarmer.Status status() {
        return warmer.status();
    }

    @PostMapping("/prefetch")
    public ResponseEntity<Queued> prefetch(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tcgCutoff,
                                           @RequestParam(defaultValue = "small") String size,
                                           @AuthenticationPrincipal CurrentUser admin) {
        ImageVariant variant = ImageVariant.fromPath(size).orElse(null);
        if (variant == null) return ResponseEntity.badRequest().build();
        int queued = images.prefetchUpTo(tcgCutoff, variant);
        log.info("Image prefetch requested by {}: {} {} images up to {}", admin, queued, size, tcgCutoff);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new Queued(queued));
    }
}
