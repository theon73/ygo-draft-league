package com.ygoleague.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ygoleague.support.PostgresTestConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * The SESSION cookie as a browser gets it, from a real server: since Spring Boot 4.0.x a MockMvc test counts as a
 * WAR deployment and takes the cookie's attributes from the mock servlet context, not from
 * {@code server.servlet.session.cookie}, so only a running server shows what production sends.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.banlists.import-on-startup=false"})
@ActiveProfiles("dev")
@Import(PostgresTestConfig.class)
class SessionCookieTest {

    @Value("${local.server.port}") int port;

    @Test
    void signingInGivesALongLivedLockedDownCookie() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        String base = "http://localhost:" + port;
        HttpResponse<Void> first = http.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/session")).build(),
                HttpResponse.BodyHandlers.discarding());
        String xsrf = cookie(first.headers().allValues("Set-Cookie"), "XSRF-TOKEN");

        HttpResponse<Void> login = http.send(HttpRequest.newBuilder(URI.create(base + "/api/dev/login"))
                        .header("Content-Type", "application/json")
                        .header("Cookie", "XSRF-TOKEN=" + xsrf)
                        .header("X-XSRF-TOKEN", xsrf)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"subject\":\"carol\"}"))
                        .build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(200, login.statusCode());

        String session = login.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("SESSION=")).findFirst().orElseThrow();
        assertTrue(session.contains("Max-Age=7776000"), session);   // 90 days
        assertTrue(session.contains("HttpOnly"), session);
        assertTrue(session.contains("SameSite=Lax"), session);
    }

    private static String cookie(List<String> setCookies, String name) {
        return setCookies.stream().filter(c -> c.startsWith(name + "="))
                .map(c -> c.substring(name.length() + 1, c.indexOf(';') < 0 ? c.length() : c.indexOf(';')))
                .findFirst().orElseThrow(() -> new AssertionError("no " + name + " cookie in " + setCookies));
    }
}
