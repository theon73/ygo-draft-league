package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.BundleWorkshop;
import com.ygoleague.gauntlet.CardRatings;
import java.util.stream.Collectors;
import java.util.Set;
import com.ygoleague.gauntlet.GauntletBundles;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Gauntlet rating page (YGO-46): site admins go through a ratings file's cards and set each
 * one's value tier. Ratings are stored, and the export writes them into the file so they can be
 * committed (see {@link CardRatings}).
 */
@RestController
@RequestMapping("/api/admin/card-ratings")
public class AdminCardRatingsController {

    /** The set's cards, and the names of those any bundle holds (they can't be marked undraftable). */
    public record SetView(String name, List<CardRatings.RatedCard> cards, List<String> bundled, List<String> onlyInBundles) {}

    public record RateRequest(Integer tier) {}

    private final CardRatings ratings;
    private final GauntletBundles bundles;
    private final BundleWorkshop workshop;

    public AdminCardRatingsController(CardRatings ratings, GauntletBundles bundles, BundleWorkshop workshop) {
        this.ratings = ratings;
        this.bundles = bundles;
        this.workshop = workshop;
    }

    @GetMapping
    public List<CardRatings.SetSummary> sets() {
        return ratings.sets();
    }

    @GetMapping("/{set}")
    public SetView set(@PathVariable String set) {
        return new SetView(set, ratings.cards(set), bundled(set).stream().sorted().toList(),
                workshop.onlyInBundles(set).stream().sorted().toList());
    }

    @PutMapping("/{set}/cards/{passcode}")
    public CardRatings.RatedCard rate(@PathVariable String set, @PathVariable long passcode, @RequestBody RateRequest body,
                                      @AuthenticationPrincipal CurrentUser admin) {
        return ratings.rate(set, passcode, body == null ? null : body.tier(), admin);
    }

    public record FlagRequest(Boolean flagged) {}

    public record UndraftableRequest(Boolean undraftable) {}

    /** Marks (or clears) a card as undraftable: the Gauntlet never offers it, on its own or in a bundle (YGO-51). */
    @PutMapping("/{set}/cards/{passcode}/undraftable")
    public CardRatings.RatedCard undraftable(@PathVariable String set, @PathVariable long passcode, @RequestBody UndraftableRequest body,
                                             @AuthenticationPrincipal CurrentUser admin) {
        return workshop.markUndraftable(set, passcode, body != null && Boolean.TRUE.equals(body.undraftable()), admin);
    }

    public record DoneRequest(Boolean done) {}

    /** Marks (or clears) a card as done on the card review page (YGO-55): every decision about it is made. */
    @PutMapping("/{set}/cards/{passcode}/done")
    public CardRatings.RatedCard done(@PathVariable String set, @PathVariable long passcode, @RequestBody DoneRequest body,
                                      @AuthenticationPrincipal CurrentUser admin) {
        return ratings.markDone(set, passcode, body != null && Boolean.TRUE.equals(body.done()), admin);
    }

    public record CoreRequest(Boolean core) {}

    /** Puts a card in (or takes it out of) the core pool (YGO-85). */
    @PutMapping("/{set}/cards/{passcode}/core")
    public CardRatings.RatedCard core(@PathVariable String set, @PathVariable long passcode, @RequestBody CoreRequest body,
                                      @AuthenticationPrincipal CurrentUser admin) {
        return ratings.markCore(set, passcode, body != null && Boolean.TRUE.equals(body.core()), admin);
    }

    public record LockedRequest(Boolean locked) {}

    /** Locks (or unlocks) a card (YGO-54): not offered on its own until an unlock rule is met; bundles still offer it. */
    @PutMapping("/{set}/cards/{passcode}/locked")
    public CardRatings.RatedCard locked(@PathVariable String set, @PathVariable long passcode, @RequestBody LockedRequest body,
                                        @AuthenticationPrincipal CurrentUser admin) {
        return ratings.markLocked(set, passcode, body != null && Boolean.TRUE.equals(body.locked()), admin);
    }

    /** Names of the cards any bundle (starter or not) in the set holds. */
    private Set<String> bundled(String set) {
        return bundles.definitions().stream().filter(d -> d.set().equals(set)).flatMap(d -> d.cards().stream()).collect(Collectors.toSet());
    }

    /** Flags a card for a package (YGO-47): it probably belongs with other cards. Separate from its tier. */
    @PutMapping("/{set}/cards/{passcode}/flag")
    public CardRatings.RatedCard flag(@PathVariable String set, @PathVariable long passcode, @RequestBody FlagRequest body,
                                      @AuthenticationPrincipal CurrentUser admin) {
        return ratings.flag(set, passcode, body != null && Boolean.TRUE.equals(body.flagged()), admin);
    }

    @DeleteMapping("/{set}/cards/{passcode}")
    public CardRatings.RatedCard clear(@PathVariable String set, @PathVariable long passcode) {
        return ratings.clear(set, passcode);
    }

    /** The file with the stored ratings written in, to replace {@code gauntlet/ratings/{set}.csv}. */
    @GetMapping(value = "/{set}/export.csv", produces = "text/csv")
    public ResponseEntity<String> export(@PathVariable String set) {
        String csv = ratings.export(set);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(set + ".csv").build().toString())
                .body(csv);
    }
}
