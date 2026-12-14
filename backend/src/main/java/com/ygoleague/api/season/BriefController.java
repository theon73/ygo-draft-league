package com.ygoleague.api.season;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.season.brief.BriefService;
import com.ygoleague.season.brief.BriefService.Download;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Downloads for AI tools and Dueling Nexus (YGO-173); what's in them is in {@link BriefService}. Any member. */
@RestController
@RequestMapping("/api/leagues/{leagueId}/seasons/{seasonId}")
public class BriefController {

    private final BriefService briefs;

    public BriefController(BriefService briefs) {
        this.briefs = briefs;
    }

    @GetMapping("/brief")
    public ResponseEntity<String> brief(@PathVariable String leagueId, @PathVariable String seasonId, @AuthenticationPrincipal CurrentUser user) {
        return file(briefs.brief(leagueId, seasonId, user));
    }

    @GetMapping("/brief/pool")
    public ResponseEntity<String> pool(@PathVariable String leagueId, @PathVariable String seasonId, @AuthenticationPrincipal CurrentUser user) {
        return file(briefs.poolCsv(leagueId, seasonId, user));
    }

    @GetMapping("/rosters/{memberId}/ydk")
    public ResponseEntity<String> ydk(@PathVariable String leagueId, @PathVariable String seasonId, @PathVariable String memberId,
                                      @AuthenticationPrincipal CurrentUser user) {
        return file(briefs.ydk(leagueId, seasonId, memberId, user));
    }

    private static ResponseEntity<String> file(Download d) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(d.filename()).build().toString())
                .contentType(MediaType.parseMediaType(d.contentType()))
                .body(d.content());
    }
}
