package com.ygoleague.auth;

import com.ygoleague.user.Profiles;
import com.ygoleague.user.Profiles.Check;
import com.ygoleague.user.Profiles.MyProfile;
import com.ygoleague.user.Profiles.Update;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Your username and name (YGO-83). Changing the username also updates the signed-in session, whose principal carries
 * the name (it's used in notifications and messages), so it takes effect without signing in again.
 */
@RestController
public class ProfileController {

    private final Profiles profiles;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public ProfileController(Profiles profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/api/me/profile")
    public MyProfile mine(@AuthenticationPrincipal CurrentUser user) {
        return profiles.mine(user);
    }

    @GetMapping("/api/me/username-check")
    public Check check(@RequestParam String name, @AuthenticationPrincipal CurrentUser user) {
        return profiles.check(name, user);
    }

    @PutMapping("/api/me/profile")
    public MyProfile update(@RequestBody Update body, @AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
                            HttpServletResponse response) {
        MyProfile p = profiles.update(body, user);
        if (!p.username().equals(user.displayName())) refreshSession(user, p.username(), request, response);
        return p;
    }

    /** Puts a principal with the new name into the session, keeping the same login. */
    private void refreshSession(CurrentUser user, String name, HttpServletRequest request, HttpServletResponse response) {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (!(current instanceof OAuth2AuthenticationToken token)) return;   // e.g. a test's mock login
        CurrentUser renamed = new CurrentUser(user.userId(), name, user.avatarUrl(), user.provider(), user.subject(), user.admin());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new OAuth2AuthenticationToken(renamed, renamed.getAuthorities(), token.getAuthorizedClientRegistrationId()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
}
