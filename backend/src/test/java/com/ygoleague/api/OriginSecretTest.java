package com.ygoleague.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ygoleague.support.PostgresTestConfig;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** Only the site's Worker reaches the backend (YGO-296): requests without its secret header get a bare 404. */
class OriginSecretTest {

    @Test
    void withNoSecretSetEverythingPasses() throws Exception {
        assertPasses(new OriginSecret(""), request("/api/auth/session", null));
        assertPasses(new OriginSecret(" , "), request("/api/auth/session", null));
    }

    @Test
    void aRequestWithoutTheRightSecretIsNotFound() throws Exception {
        OriginSecret filter = new OriginSecret("s3cret");
        assertRefused(filter, request("/api/auth/session", null));
        assertRefused(filter, request("/api/auth/session", "wrong"));
        assertRefused(filter, request("/api/auth/session", "s3cre"));
        assertRefused(filter, request("/", ""));
        assertPasses(filter, request("/api/auth/session", "s3cret"));
    }

    @Test
    void eitherOfTwoSecretsPassesSoOneCanBeChangedWithoutAGap() throws Exception {
        OriginSecret filter = new OriginSecret("old-one, new-one");
        assertPasses(filter, request("/api/leagues", "old-one"));
        assertPasses(filter, request("/api/leagues", "new-one"));
        assertRefused(filter, request("/api/leagues", "old-one, new-one"));
    }

    @Test
    void railwaysHealthCheckNeedsNoSecret() throws Exception {
        OriginSecret filter = new OriginSecret("s3cret");
        assertPasses(filter, request("/actuator/health", null));
        assertPasses(filter, request("/actuator/health/liveness", null));
        assertRefused(filter, request("/actuator/info", null));
        assertRefused(filter, request("/actuator/healthz", null));
    }

    /** Registered with the app and run before sign-in and everything else. */
    @Nested
    @SpringBootTest(properties = {"app.banlists.import-on-startup=false", "app.origin-secret=s3cret"})
    @AutoConfigureMockMvc
    @Import(PostgresTestConfig.class)
    class InTheApp {

        @Autowired MockMvc mvc;

        @Test
        void theApiAnswersOnlyWithTheSecret() throws Exception {
            mvc.perform(get("/api/auth/session")).andExpect(status().isNotFound());
            mvc.perform(get("/api/auth/session").header(OriginSecret.HEADER, "s3cret")).andExpect(status().isOk());
            mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        }
    }

    private static MockHttpServletRequest request(String path, String secret) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", path);
        if (secret != null) req.addHeader(OriginSecret.HEADER, secret);
        return req;
    }

    private static void assertPasses(OriginSecret filter, MockHttpServletRequest req) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest(), "should reach the app: " + req.getRequestURI());
    }

    private static void assertRefused(OriginSecret filter, MockHttpServletRequest req) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, chain);
        assertNull(chain.getRequest(), "shouldn't reach the app: " + req.getRequestURI());
        assertEquals(404, res.getStatus());
    }
}
