package com.ygoleague.api.league;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.league.LeagueService;
import com.ygoleague.league.LeagueService.LeagueDetail;
import com.ygoleague.league.LeagueService.LeagueSummary;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import com.ygoleague.league.LeagueDeletion;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Leagues the caller belongs to. Everything here needs a signed-in user (enforced by
 * {@code SecurityConfig}); per-league access is checked by {@code LeagueAccess}.
 */
@RestController
@RequestMapping("/api/leagues")
public class LeagueController {

    public record CreateLeagueRequest(String name, String timeZone) {}



    public record ErrorBody(String message) {}

    private final LeagueService leagues;
    private final LeagueDeletion deletion;

    public LeagueController(LeagueService leagues, LeagueDeletion deletion) {
        this.leagues = leagues;
        this.deletion = deletion;
    }

    @GetMapping
    public List<LeagueSummary> myLeagues(@AuthenticationPrincipal CurrentUser user) {
        return leagues.myLeagues(user);
    }

    @PostMapping
    public ResponseEntity<LeagueSummary> create(@RequestBody CreateLeagueRequest body, @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(leagues.create(body.name(), body.timeZone(), user));
    }

    @GetMapping("/{leagueId}")
    public LeagueDetail league(@PathVariable String leagueId, @AuthenticationPrincipal CurrentUser user) {
        return leagues.detail(leagueId, user);
    }

    /** League settings (commissioners): time zone and week start. Fields left out are unchanged. */
    @PatchMapping("/{leagueId}")
    public LeagueDetail update(@PathVariable String leagueId, @RequestBody LeagueService.SettingsUpdate body,
                               @AuthenticationPrincipal CurrentUser user) {
        return leagues.updateSettings(leagueId, body, user);
    }

    /**
     * Deletes the league (the owner only, YGO-103): outright when no result was ever reported, otherwise it's archived,
     * read-only for its members. Returns which.
     */
    @DeleteMapping("/{leagueId}")
    public DeleteResult delete(@PathVariable String leagueId, @AuthenticationPrincipal CurrentUser user) {
        return new DeleteResult(deletion.delete(leagueId, user));
    }

    public record DeleteResult(LeagueDeletion.Outcome outcome) {}

    /** Validation failures from the service (e.g. a blank name) become 400 with a readable message. */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorBody> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(new ErrorBody(e.getMessage()));
    }
}
