package com.ygoleague.auth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

/**
 * Session-cookie auth for the SPA.
 *
 * <ul>
 *   <li>Signed-out API calls get 401 (never a redirect to a login page); the frontend decides
 *       what to show.
 *   <li>CSRF uses Spring's SPA mode: the {@code XSRF-TOKEN} cookie is readable by JavaScript and
 *       every POST/PUT/DELETE echoes it in the {@code X-XSRF-TOKEN} header (see
 *       {@code frontend/src/api/client.ts}).
 *   <li>{@code /api/admin/**} needs {@code ROLE_ADMIN}, which only {@link AdminAllowlist} grants.
 *   <li>After a Google login nothing Google-issued is kept: the access token is discarded
 *       ({@link DiscardGoogleTokens}) and the session holds only our {@link CurrentUser}.
 * </ul>
 *
 * <p>Only for the web app: the CLI tasks (syncCatalog, importBanLists) run without a web server.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication
public class SecurityConfig {

    /**
     * Card images: public catalog art, served to anyone, cacheable for a year. A separate chain so
     * these responses never touch the session or set the CSRF cookie: a {@code Set-Cookie} would
     * stop a CDN from caching them, and a page of thumbnails shouldn't mean a session lookup each.
     */
    @Bean
    @Order(1)
    SecurityFilterChain cardImages(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/api/card-images/**", "/api/cosmetic-files/**")
                .authorizeHttpRequests(auth -> auth
                        // Players' sleeve and mat files (YGO-279) too: shown to spectators, reached only by random key.
                        .requestMatchers(HttpMethod.GET, "/api/card-images/**", "/api/cosmetic-files/**").permitAll()
                        .anyRequest().denyAll())
                .csrf(csrf -> csrf.disable())            // read-only: nothing to forge
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(c -> c.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .requestCache(c -> c.disable())
                .headers(h -> h.cacheControl(c -> c.disable()));   // keep the controller's one-year Cache-Control
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            ObjectProvider<ClientRegistrationRepository> clientRegistrations,
                                            ObjectProvider<GoogleLogin.GoogleUserService> googleUsers,
                                            AdminAllowlist admins,
                                            @Value("${app.auth.recheck-admins:true}") boolean recheckAdmins) throws Exception {
        // YGO-292: the session's admin flag, checked against the allowlist on each request. Tests sign in made-up
        // admins, so they turn it off (test application.properties) except where it's what's tested.
        if (recheckAdmins) http.addFilterBefore(new AdminRecheck(admins), AuthorizationFilter.class);
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        // Invite previews work signed out (the code itself is the secret); accepting needs a login.
                        .requestMatchers(HttpMethod.GET, "/api/invites/*", "/api/gauntlet-invites/*", "/api/friend-links/*").permitAll()
                        .requestMatchers("/api/health", "/api/auth/session", "/api/explore/**", "/api/dev/**",
                                "/actuator/health", "/error").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.spa())
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));

        if (clientRegistrations.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth
                    .authorizationEndpoint(a -> a.baseUri("/api/oauth2/authorization"))
                    .redirectionEndpoint(r -> r.baseUri("/api/login/oauth2/code/*"))
                    .userInfoEndpoint(u -> u.oidcUserService(googleUsers.getObject()))
                    .authorizedClientRepository(new DiscardGoogleTokens())
                    .defaultSuccessUrl("/", true)
                    .failureUrl("/?login=failed"));
        }
        return http.build();
    }
}
