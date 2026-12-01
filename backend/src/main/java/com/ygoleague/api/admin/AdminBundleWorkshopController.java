package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.BundleWorkshop;
import com.ygoleague.gauntlet.Unlocks;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The bundle workshop (YGO-51), site admins only (all of {@code /api/admin}). Bundles are addressed
 * by name in the body or a query parameter, since names have spaces, quotes and slashes.
 */
@RestController
@RequestMapping("/api/admin/bundle-workshop")
public class AdminBundleWorkshopController {

    public record RateRequest(String bundle, Integer tier) {}

    private final BundleWorkshop workshop;

    public AdminBundleWorkshopController(BundleWorkshop workshop) {
        this.workshop = workshop;
    }

    @GetMapping
    public List<BundleWorkshop.SetSummary> sets() {
        return workshop.sets();
    }

    /** The set's bundles (with tiers and problems) and its flagged cards. */
    @GetMapping("/{set}")
    public BundleWorkshop.SetView view(@PathVariable String set) {
        return workshop.view(set);
    }

    /** Cards in the set's pool by name, for adding to a bundle. */
    @GetMapping("/{set}/cards")
    public List<BundleWorkshop.Card> search(@PathVariable String set, @RequestParam(defaultValue = "") String q) {
        return workshop.search(set, q);
    }

    /** Adds or edits a bundle; a rename names the old one in {@code previous}, and its tier moves with it. */
    @PutMapping("/{set}/bundles")
    public BundleWorkshop.BundleView save(@PathVariable String set, @RequestBody BundleWorkshop.SaveRequest body,
                                          @AuthenticationPrincipal CurrentUser admin) {
        return workshop.save(set, body, admin);
    }

    @DeleteMapping("/{set}/bundles")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String set, @RequestParam String name, @AuthenticationPrincipal CurrentUser admin) {
        workshop.delete(set, name, admin);
    }

    /** Drops the workshop's change to a bundle: back to the committed file's (a new bundle is removed). */
    @PostMapping("/{set}/bundles/revert")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revert(@PathVariable String set, @RequestParam String name) {
        workshop.revert(set, name);
    }

    public record ExclusiveRequest(String card, Boolean exclusive) {}

    /** Marks a card "only in bundles", or not, in every bundle that holds it (the flag belongs to the card). */
    @PutMapping("/{set}/exclusive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void exclusive(@PathVariable String set, @RequestBody ExclusiveRequest body, @AuthenticationPrincipal CurrentUser admin) {
        workshop.setExclusive(set, body.card(), Boolean.TRUE.equals(body.exclusive()), admin);
    }

    /** Rates a bundle; a null tier clears the rating. */
    @PutMapping("/{set}/ratings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rate(@PathVariable String set, @RequestBody RateRequest body, @AuthenticationPrincipal CurrentUser admin) {
        workshop.rate(set, body.bundle(), body.tier(), admin);
    }

    // ---- Unlock rules (YGO-54): one per card, addressed by card name ----

    /** Adds or replaces a card's unlock rule. */
    @PutMapping("/{set}/unlocks")
    public BundleWorkshop.RuleView saveRule(@PathVariable String set, @RequestBody Unlocks.Rule rule, @AuthenticationPrincipal CurrentUser admin) {
        return workshop.saveRule(set, rule, admin);
    }

    @DeleteMapping("/{set}/unlocks")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRule(@PathVariable String set, @RequestParam String card, @AuthenticationPrincipal CurrentUser admin) {
        workshop.deleteRule(set, card, admin);
    }

    /** Back to the committed file's rule for a card (a new one is removed). */
    @PostMapping("/{set}/unlocks/revert")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revertRule(@PathVariable String set, @RequestParam String card) {
        workshop.revertRule(set, card);
    }

    public record DismissRequest(String card, Boolean dismissed) {}

    /** Dismisses a suggested rule (or brings it back). */
    @PutMapping("/{set}/unlocks/dismissed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable String set, @RequestBody DismissRequest body, @AuthenticationPrincipal CurrentUser admin) {
        workshop.dismiss(set, body.card(), !Boolean.FALSE.equals(body.dismissed()), admin);
    }

    /** The rules file with the workshop's changes, to save as {@code gauntlet/unlocks/{set}.yaml}. */
    @GetMapping(value = "/{set}/unlocks/export.yaml", produces = "application/yaml")
    public ResponseEntity<byte[]> exportRules(@PathVariable String set) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(set + ".yaml").build().toString())
                .contentType(new MediaType("application", "yaml", StandardCharsets.UTF_8))
                .body(workshop.exportRules(set).getBytes(StandardCharsets.UTF_8));
    }

    /** The bundles file with the workshop's changes, to save as {@code gauntlet/bundles/{set}.yaml}. */
    @GetMapping(value = "/{set}/export.yaml", produces = "application/yaml")
    public ResponseEntity<byte[]> export(@PathVariable String set) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(set + ".yaml").build().toString())
                .contentType(new MediaType("application", "yaml", StandardCharsets.UTF_8))
                .body(workshop.export(set).getBytes(StandardCharsets.UTF_8));
    }
}
