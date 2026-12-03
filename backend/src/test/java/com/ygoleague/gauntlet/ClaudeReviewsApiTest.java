package com.ygoleague.gauntlet;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** The review modes' endpoints (YGO-61, YGO-64): site admins only, verdicts round-trip through the files. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class ClaudeReviewsApiTest {

    @TempDir static Path dir;

    @DynamicPropertySource
    static void files(DynamicPropertyRegistry registry) {
        registry.add("app.gauntlet.unlock-review-file", () -> dir.resolve("unlock-review.csv").toString());
        registry.add("app.gauntlet.bundle-review-file", () -> dir.resolve("bundle-review.csv").toString());
        registry.add("app.gauntlet.review-feedback-dir", () -> dir.resolve("feedback").toString());
    }

    @BeforeAll
    static void reviewFile() throws Exception {
        Files.writeString(dir.resolve("unlock-review.csv"), """
                card,kind,tier,group,action,rule,confidence,reason,bundle_idea
                Thousand Knives,Spell,1,Dark Magician,raise,any of Dark Magician -> tier 3,sure,Theo's example,
                """);
        Files.writeString(dir.resolve("bundle-review.csv"), """
                bundle,source,tier,confidence,reason
                Neo Bubbleman,Claude (new),1,judgment,Bubbleman and Metamorphosis
                """);
    }

    @Autowired MockMvc mvc;

    @Test
    void onlySiteAdminsCanReadOrWrite() throws Exception {
        mvc.perform(get("/api/admin/card-review/tcg-2008-03/claude-pass").with(as(false))).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/card-review/tcg-2008-03/claude-pass/feedback").with(csrf()).with(as(false))
                .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"Thousand Knives\",\"verdict\":\"agree\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void verdictsRoundTrip() throws Exception {
        mvc.perform(put("/api/admin/card-review/tcg-2008-03/claude-pass/feedback").with(csrf()).with(as(true))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"Thousand Knives\",\"verdict\":\"disagree\",\"note\":\"should be 2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['Thousand Knives'].verdict").value("disagree"));
        mvc.perform(get("/api/admin/card-review/tcg-2008-03/claude-pass").with(as(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].card").value("Thousand Knives"))
                .andExpect(jsonPath("$.rows[0].rule").value("any of Dark Magician -> tier 3"))
                .andExpect(jsonPath("$.feedback['Thousand Knives'].note").value("should be 2"));
    }

    @Test
    void bundleVerdictsRoundTripOnTheBundleRatingEndpoints() throws Exception {
        mvc.perform(put("/api/admin/bundle-ratings/tcg-2008-03/claude-pass/feedback").with(csrf()).with(as(true))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"Neo Bubbleman\",\"verdict\":\"agree\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/bundle-ratings/tcg-2008-03/claude-pass").with(as(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].bundle").value("Neo Bubbleman"))
                .andExpect(jsonPath("$.feedback['Neo Bubbleman'].verdict").value("agree"));
        mvc.perform(get("/api/admin/bundle-ratings/tcg-2008-03/claude-pass").with(as(false))).andExpect(status().isForbidden());
    }

    @Test
    void anUnknownVerdictIsABadRequest() throws Exception {
        mvc.perform(put("/api/admin/card-review/tcg-2008-03/claude-pass/feedback").with(csrf()).with(as(true))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"Thousand Knives\",\"verdict\":\"maybe\"}"))
                .andExpect(status().isBadRequest());
    }

    private static RequestPostProcessor as(boolean admin) {
        CurrentUser user = new CurrentUser(1L, "Admin", null, "dev", "admin", admin);
        return authentication(new OAuth2AuthenticationToken(user, user.getAuthorities(), "dev"));
    }
}
