package com.ygoleague.auth;

import com.ygoleague.league.AvatarService;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the frontend needs to render the header: who's signed in and which ways to sign in exist. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /**
     * @param identity the login identity in {@code provider:subject} form, i.e. what to put in
     *                 {@code APP_ADMINS} to make this user a site admin
     * @param avatar   their profile avatar's artwork (a passcode, YGO-30), or null
     * @param usernameChosen false until a player who signed up picks their username (YGO-83): the app asks first
     * @param userId   their public user id (YGO-83), for links to their own profile
     */
    public record SessionUser(String displayName, String avatarUrl, boolean admin, String identity, Long avatar, boolean usernameChosen,
                              String userId) {}

    /**
     * @param providers sign-in providers that are configured, e.g. {@code ["google"]}
     * @param devLogin  whether the dev "log in as…" switcher is available
     * @param cardImages false in text-only mode (YGO-88): show cards by name, load no images
     */
    public record Session(SessionUser user, List<String> providers, boolean devLogin, boolean cardImages) {}

    private final boolean googleEnabled;
    private final boolean devLogin;
    private final AvatarService avatars;
    private final com.ygoleague.user.Profiles profiles;
    private final com.ygoleague.common.PublicIds ids;
    private final boolean cardImages;

    public AuthController(ObjectProvider<ClientRegistrationRepository> clientRegistrations, Environment env, AvatarService avatars,
                          com.ygoleague.user.Profiles profiles, com.ygoleague.common.PublicIds ids,
                          com.ygoleague.image.CardImageService images) {
        this.cardImages = images.enabled();
        this.avatars = avatars;
        this.profiles = profiles;
        this.ids = ids;
        this.googleEnabled = clientRegistrations.getIfAvailable() != null;
        this.devLogin = env.matchesProfiles(DevLoginController.PROFILE);
    }

    @GetMapping("/session")
    public Session session(@AuthenticationPrincipal CurrentUser user) {
        com.ygoleague.user.Profiles.MyProfile me = user == null ? null : profiles.find(user)
                .orElse(new com.ygoleague.user.Profiles.MyProfile(user.displayName(), null, null, true));
        SessionUser u = user == null ? null : new SessionUser(me.username(), user.avatarUrl(), user.admin(),
                user.provider() + ":" + user.subject(), avatars.profileAvatar(user.userId()), me.usernameChosen(),
                ids.encode(com.ygoleague.common.PublicIdType.USER, user.userId()));
        return new Session(u, googleEnabled ? List.of(GoogleLogin.REGISTRATION_ID) : List.of(), devLogin, cardImages);
    }
}
