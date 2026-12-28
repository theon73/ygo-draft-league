package com.ygoleague.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Only the site's Worker may talk to the backend (YGO-296, security review finding 26). The backend's Railway address
 * is public, and a request sent there straight skips Cloudflare: its rules, and the Worker, which alone sets the
 * forwarded headers Spring trusts (where the browser was, for redirects and Google's sign-in). The Worker adds
 * {@value #HEADER} with a secret both sides know; without it, a request gets a bare 404.
 *
 * <p>Off while {@code app.origin-secret} is empty: locally, in tests, and in production until the secret is set (set
 * it on the Worker first, then here, docs/deploy.md section 4). Several values, comma-separated, are all accepted, so
 * the secret can be changed without a gap. Railway's health check calls {@code /actuator/health} directly, so that
 * stays open; it says only UP or DOWN.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class OriginSecret extends OncePerRequestFilter {

    public static final String HEADER = "X-Origin-Secret";

    private final List<byte[]> accepted;

    public OriginSecret(@Value("${app.origin-secret:}") String secrets) {
        this.accepted = Arrays.stream(secrets.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .map(s -> s.getBytes(StandardCharsets.UTF_8))
                .toList();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (accepted.isEmpty()) return true;
        String path = request.getRequestURI();
        return path.equals("/actuator/health") || path.startsWith("/actuator/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!matches(request.getHeader(HEADER))) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean matches(String given) {
        if (given == null) return false;
        byte[] bytes = given.getBytes(StandardCharsets.UTF_8);
        boolean ok = false;
        for (byte[] secret : accepted) ok |= MessageDigest.isEqual(secret, bytes);   // compares in constant time
        return ok;
    }
}
