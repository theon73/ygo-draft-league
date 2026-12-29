package com.ygoleague.api.league;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.auth.UserAccounts;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Usernames and names (YGO-83): unique and chosen, first sign-in asks, first / last name optional. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class ProfileApiTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired UserAccounts accounts;
    @Autowired JdbcTemplate jdbc;

    AppUser yugi, kaiba;

    @BeforeEach
    void reset() {
        jdbc.execute("truncate user_identity, app_user restart identity cascade");
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
    }

    @Test
    void aUsernameIsYoursOnceNobodyElseHasIt() throws Exception {
        mvc.perform(get("/api/me/profile").with(as(yugi))).andExpect(jsonPath("$.username").value("Yugi"))
                .andExpect(jsonPath("$.usernameChosen").value(true));
        mvc.perform(get("/api/me/username-check").param("name", "kaiba").with(as(yugi)))
                .andExpect(jsonPath("$.problem").value("That username is taken"));
        mvc.perform(get("/api/me/username-check").param("name", "YUGI").with(as(yugi)))
                .andExpect(jsonPath("$.problem").doesNotExist());   // your own, in another case
        update(yugi, "{\"username\":\"Kaiba\"}").andExpect(status().isConflict());
        update(yugi, "{\"username\":\"Yu!\"}").andExpect(status().isBadRequest());
        update(yugi, "{\"username\":\"  King of Games \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("King of Games"));
        update(yugi, "{\"firstName\":\"Yugi\",\"lastName\":\"Muto\"}").andExpect(jsonPath("$.lastName").value("Muto"))
                .andExpect(jsonPath("$.username").value("King of Games"));
        update(yugi, "{\"lastName\":\"\"}").andExpect(jsonPath("$.lastName").doesNotExist()).andExpect(jsonPath("$.firstName").value("Yugi"));
        update(yugi, "{\"firstName\":\"" + "x".repeat(41) + "\"}").andExpect(status().isBadRequest());
        // YGO-295: nothing invisible, nor text that flips direction.
        update(yugi, "{\"firstName\":\"Yu\u200Bgi\"}").andExpect(status().isBadRequest());
        update(yugi, "{\"lastName\":\"\u202Eotum\"}").andExpect(status().isBadRequest());
    }

    @Test
    void aNewAccountStartsFromItsSignInNameAndAsksForAUsername() {
        CurrentUser fresh = accounts.login(new UserAccounts.LoginProfile("google", "g-1", "y@example.com", "yugi", null));
        Assertions.assertEquals("yugi 2", fresh.displayName(), "made unique, ignoring case");
        Assertions.assertFalse(jdbc.queryForObject("select username_chosen from app_user where id = ?", Boolean.class, fresh.userId()));
        Assertions.assertTrue(jdbc.queryForObject("select username_chosen from app_user where id = ?", Boolean.class, yugi.getId()),
                "existing accounts count as chosen");
    }

    @Test
    void theDatabaseRefusesTwoOfTheSameName() {
        Assertions.assertThrows(Exception.class, () -> jdbc.update("insert into app_user (display_name) values ('KAIBA')"));
    }

    private ResultActions update(AppUser who, String body) throws Exception {
        return mvc.perform(put("/api/me/profile").with(csrf()).with(as(who)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static RequestPostProcessor as(AppUser user) {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), false);
        return authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev"));
    }
}
