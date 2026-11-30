package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.CardRatings;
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

    public record SetView(String name, List<CardRatings.RatedCard> cards) {}

    public record RateRequest(Integer tier) {}

    private final CardRatings ratings;

    public AdminCardRatingsController(CardRatings ratings) {
        this.ratings = ratings;
    }

    @GetMapping
    public List<CardRatings.SetSummary> sets() {
        return ratings.sets();
    }

    @GetMapping("/{set}")
    public SetView set(@PathVariable String set) {
        return new SetView(set, ratings.cards(set));
    }

    @PutMapping("/{set}/cards/{passcode}")
    public CardRatings.RatedCard rate(@PathVariable String set, @PathVariable long passcode, @RequestBody RateRequest body,
                                      @AuthenticationPrincipal CurrentUser admin) {
        return ratings.rate(set, passcode, body == null ? null : body.tier(), admin);
    }

    public record FlagRequest(Boolean flagged) {}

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
