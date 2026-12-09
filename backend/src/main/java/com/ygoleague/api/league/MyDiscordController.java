package com.ygoleague.api.league;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.notify.LeagueNotifications;
import com.ygoleague.notify.LeagueNotifications.MyDiscord;
import com.ygoleague.notify.LeagueNotifications.MyDiscordUpdate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Your Discord user id and pings, on your profile (YGO-139). The per-league opt-in is still saved through
 * {@code PUT /api/leagues/{id}/notifications/me}.
 */
@RestController
public class MyDiscordController {

    private final LeagueNotifications notifications;

    public MyDiscordController(LeagueNotifications notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/api/me/discord")
    public MyDiscord mine(@AuthenticationPrincipal CurrentUser user) {
        return notifications.myDiscord(user);
    }

    @PutMapping("/api/me/discord")
    public MyDiscord update(@RequestBody MyDiscordUpdate body, @AuthenticationPrincipal CurrentUser user) {
        return notifications.updateMyDiscord(body, user);
    }
}
