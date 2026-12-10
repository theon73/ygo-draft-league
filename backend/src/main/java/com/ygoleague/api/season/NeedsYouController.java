package com.ygoleague.api.season;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.friend.Friends;
import com.ygoleague.inbox.SiteInvites;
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
    private final Friends friends;
    private final SiteInvites invites;

    public NeedsYouController(NeedsYouService needsYou, GauntletResults gauntletResults, Friends friends, SiteInvites invites) {
        this.needsYou = needsYou;
        this.gauntletResults = gauntletResults;
        this.friends = friends;
        this.invites = invites;
    }

    @GetMapping("/api/me/needs-you")
    public List<Item> mine(@AuthenticationPrincipal CurrentUser user) {
        List<Item> out = new ArrayList<>(needsYou.forUser(user));
        for (GauntletResults.Waiting w : gauntletResults.waiting(user)) {
            out.add(new Item("GAUNTLET_" + w.kind(), null, w.gauntlet(), null, null, w.title(), w.detail(), null, w.due(), w.matchId(),
                    w.kind().equals("SETTLE"), w.gauntletId()));
        }
        // Friend requests (YGO-81): the person's user id rides in matchId, for the one-press Accept.
        for (Friends.Person p : friends.incoming(user)) {
            out.add(new Item("FRIEND_REQUEST", null, null, null, null, p.name() + " wants to be friends",
                    "Accept, or see who it is on your Friends page.", null, null, p.userId(), false, null));
        }
        // Invites from friends (YGO-82): the invite's id rides in matchId, for one-press Join; GAUNTLET_INVITE files under
        // Gauntlet and LEAGUE_INVITE under Leagues on Home, by kind.
        for (SiteInvites.Pending p : invites.pending(user)) {
            boolean g = p.kind().equals("GAUNTLET");
            out.add(new Item(g ? "GAUNTLET_INVITE" : "LEAGUE_INVITE", null, p.name(), null, null,
                    p.from() + " invited you to " + (g ? "the Gauntlet " : "the league ") + p.name(),
                    g ? "Join and draft at your own pace." : "Join to draft a team and play.", null, null, p.id(), false, null));
        }
        out.sort(NeedsYouService.ORDER);
        return out;
    }

    @GetMapping("/api/leagues/{leagueId}/seasons/{seasonId}/needs-you")
    public List<Item> season(@PathVariable String leagueId, @PathVariable String seasonId, @AuthenticationPrincipal CurrentUser user) {
        return needsYou.forSeason(leagueId, seasonId, user);
    }
}
