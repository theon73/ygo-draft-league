package com.ygoleague.auth;

import static com.ygoleague.auth.AuthTestSupport.signedIn;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ygoleague.catalog.CatalogSync;
import com.ygoleague.catalog.CatalogSyncService;
import com.ygoleague.catalog.SyncTrigger;
import com.ygoleague.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * YGO-292: a session's admin flag counts only while the allowlist still names its identity. Here the allowlist is
 * {@code google:sub-1} (AuthTestSupport's user); a session made when someone else was an admin is an ordinary user's.
 */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false",
        "app.auth.recheck-admins=true", "app.auth.admins=google:sub-1"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AdminRecheckTest {

    @Autowired MockMvc mvc;
    @MockitoBean CatalogSyncService catalogSync;

    @Test
    void anAdminTakenOffTheAllowlistIsNoAdminInTheirOldSession() throws Exception {
        when(catalogSync.sync(any(), anyBoolean())).thenReturn(new CatalogSync(SyncTrigger.MANUAL));
        mvc.perform(post("/api/admin/catalog/sync").with(csrf()).with(signedIn(true))).andExpect(status().isOk());

        CurrentUser former = new CurrentUser(2L, "Former", null, "google", "sub-2", true);
        var session = authentication(new OAuth2AuthenticationToken(former, former.getAuthorities(), "google"));
        mvc.perform(post("/api/admin/catalog/sync").with(csrf()).with(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/session").with(session)).andExpect(jsonPath("$.user.admin").value(false))
                .andExpect(jsonPath("$.user.displayName").value("Former"));
    }
}
