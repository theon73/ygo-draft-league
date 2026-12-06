package com.ygoleague.league;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.server.ResponseStatusException;

/**
 * An archived league is read-only (YGO-103): every request that would change something under
 * {@code /api/leagues/{leagueId}/**} (anything but GET) is refused with 409, in one place rather than in each of the
 * league's services. Reads (pages, live streams, marking trade threads read on GET) still work. Access itself is still
 * checked by the endpoint: this only adds a refusal, so outsiders learn nothing (an unknown id passes through to the
 * endpoint's own 404).
 */
@Component
public class ArchivedLeagueGuard implements HandlerInterceptor {

    static final String MESSAGE = "This league was deleted. It's kept read-only, so nothing in it can be changed.";

    private final PublicIds publicIds;
    private final JdbcClient jdbc;

    public ArchivedLeagueGuard(PublicIds publicIds, JdbcClient jdbc) {
        this.publicIds = publicIds;
        this.jdbc = jdbc;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) return true;
        @SuppressWarnings("unchecked")
        Map<String, String> vars = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars == null) return true;
        String publicId = vars.containsKey("leagueId") ? vars.get("leagueId") : vars.get("id");
        if (publicId == null || !request.getRequestURI().startsWith("/api/leagues/")) return true;
        Long leagueId = publicIds.decode(PublicIdType.LEAGUE, publicId).orElse(null);
        if (leagueId == null) return true;
        boolean archived = jdbc.sql("select archived_at is not null from league where id = :l").param("l", leagueId)
                .query(Boolean.class).optional().orElse(false);
        if (archived) throw new ResponseStatusException(HttpStatus.CONFLICT, MESSAGE);
        return true;
    }
}
