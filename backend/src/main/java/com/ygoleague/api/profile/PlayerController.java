package com.ygoleague.api.profile;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.profile.PlayerProfiles;
import com.ygoleague.profile.PlayerProfiles.ProfileView;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** A player's profile page (YGO-84), by their public user id. */
@RestController
public class PlayerController {

    private final PlayerProfiles profiles;

    public PlayerController(PlayerProfiles profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/api/players/{userId}")
    public ProfileView profile(@PathVariable String userId, @AuthenticationPrincipal CurrentUser user) {
        return profiles.view(userId, user);
    }
}
