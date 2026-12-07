package com.ygoleague.duel.session;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Only the league app may call {@code /internal/**}: it sends the shared secret ({@code DUEL_SERVICE_SECRET}) as
 * {@code Authorization: Bearer ...}. With no secret configured, every call is refused.
 */
public class InternalAuth implements HandlerInterceptor {

    private final byte[] expected;

    public InternalAuth(String secret) {
        this.expected = secret == null || secret.isBlank() ? null : ("Bearer " + secret).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String header = request.getHeader("Authorization");
        if (expected != null && header != null && MessageDigest.isEqual(expected, header.getBytes(StandardCharsets.UTF_8)))
            return true;
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }
}
