package com.ygoleague.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Checks a session's admin flag against {@link AdminAllowlist} on every request (YGO-292, from the security review). The
 * flag is set at sign-in and kept with the session (up to 90 days), so someone taken off {@code APP_ADMINS} stayed an
 * admin until they signed out. Now a session the allowlist no longer backs is an ordinary user's for the request, before
 * {@code /api/admin/**} is authorized. In the security chain (not a servlet filter bean, which runs after it).
 */
final class AdminRecheck extends OncePerRequestFilter {

    private final AdminAllowlist admins;

    AdminRecheck(AdminAllowlist admins) {
        this.admins = admins;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentUser u && u.admin() && !admins.isAdmin(u.provider(), u.subject())) {
            CurrentUser user = new CurrentUser(u.userId(), u.displayName(), u.avatarUrl(), u.provider(), u.subject(), false);
            SecurityContext demoted = SecurityContextHolder.createEmptyContext();
            demoted.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
            SecurityContextHolder.setContext(demoted);   // this request only: the session isn't saved back, so each is checked
        }
        chain.doFilter(request, response);
    }
}
