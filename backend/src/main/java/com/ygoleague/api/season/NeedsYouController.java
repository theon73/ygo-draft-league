package com.ygoleague.api.season;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletResults;
import com.ygoleague.season.overview.NeedsYouService;
import com.ygoleague.season.overview.NeedsYouService.Item;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** "Needs you" (YGO-31): for the Home dashboard (every league, and since YGO-76 Gauntlet results) and a season's Overview. */
@RestController
public class NeedsYouController {

    private final NeedsYouService needsYou;
    private final GauntletResults gauntletResults;

    public NeedsYouController(NeedsYouService needsYou, GauntletResults gauntletResults) {
        this.needsYou = needsYou;
        this.gauntletResults = gauntletResults;
    }

    @GetMapping("/api/me/needs-you")
    public List<Item> mine(@AuthenticationPrincipal CurrentUser user) {
        List<Item> out = new ArrayList<>(needsYou.forUser(user));
        for (GauntletResults.Waiting w : gauntletResults.waiting(user)) {
            out.add(new Item("GAUNTLET_" + w.kind(), null, w.gauntlet(), null, null, w.title(), w.detail(), null, w.due(), w.matchId(),
                    w.kind().equals("SETTLE"), w.gauntletId()));
        }
        out.sort(NeedsYouService.ORDER);
        return out;
    }

    @GetMapping("/api/leagues/{leagueId}/seasons/{seasonId}/needs-you")
    public List<Item> season(@PathVariable String leagueId, @PathVariable String seasonId, @AuthenticationPrincipal CurrentUser user) {
        return needsYou.forSeason(leagueId, seasonId, user);
    }
}
