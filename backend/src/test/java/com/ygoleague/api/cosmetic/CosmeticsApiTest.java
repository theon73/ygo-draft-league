package com.ygoleague.api.cosmetic;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.support.PostgresTestConfig;
import com.ygoleague.user.AppUser;
import com.ygoleague.user.AppUserRepository;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Card sleeves and duel mats (YGO-279): uploads, choosing, a duel's looks, reports and their takedown. */
@SpringBootTest(properties = {"app.catalog.sync.scheduled=false", "app.banlists.import-on-startup=false", "app.draft.timer.enabled=false",
        "app.cosmetics.local-dir=build/test-cosmetics"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class CosmeticsApiTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;

    AppUser yugi, kaiba, pegasus;

    @BeforeEach
    void reset() {
        jdbc.execute("truncate user_identity, app_user restart identity cascade");
        yugi = users.save(new AppUser("Yugi"));
        kaiba = users.save(new AppUser("Kaiba"));
        pegasus = users.save(new AppUser("Pegasus"));
    }

    @Test
    void everyAccountStartsOnTheStandardLook() throws Exception {
        // Accounts from before YGO-279 have nothing stored: the standard look.
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(status().isOk())
                .andExpect(jsonPath("$.sleeve").doesNotExist()).andExpect(jsonPath("$.mat").doesNotExist())
                .andExpect(jsonPath("$.sleeves.length()").value(0)).andExpect(jsonPath("$.uploadsEach").value(6))
                .andExpect(jsonPath("$.designs[0]").value("arena"));
    }

    @Test
    void anUploadIsCutToShapeAndShownOnceChosen() throws Exception {
        String key = upload(yugi, "sleeve", png(1000, 1000));
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.sleeves[0].key").value(key))
                .andExpect(jsonPath("$.sleeve").doesNotExist());   // not shown until chosen
        byte[] file = mvc.perform(get("/api/cosmetic-files/" + key)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/webp"))
                .andExpect(header().string("Cache-Control", "max-age=86400, public"))
                .andReturn().getResponse().getContentAsByteArray();
        BufferedImage stored = ImageIO.read(new ByteArrayInputStream(file));
        Assertions.assertEquals(240, stored.getWidth());
        Assertions.assertEquals(350, stored.getHeight());

        choose(yugi, "sleeve", "{\"kind\":\"upload\",\"key\":\"" + key + "\"}").andExpect(jsonPath("$.kind").value("upload"))
                .andExpect(jsonPath("$.url").value("/api/cosmetic-files/" + key));
        // Not as a mat: it's a sleeve. And not someone else's.
        choose(yugi, "mat", "{\"kind\":\"upload\",\"key\":\"" + key + "\"}").andExpect(status().isBadRequest());
        choose(kaiba, "sleeve", "{\"kind\":\"upload\",\"key\":\"" + key + "\"}").andExpect(status().isBadRequest());
    }

    @Test
    void sixOfEachKindAndOnlyPictures() throws Exception {
        for (int i = 0; i < 6; i++) upload(yugi, "mat", png(2000, 600));
        mvc.perform(multipart("/api/me/cosmetics/mat/uploads").file(file(png(2000, 600))).with(csrf()).with(as(yugi, false)))
                .andExpect(status().isConflict());
        // YGO-289: full slots are refused before the file is even read, a picture or not.
        mvc.perform(multipart("/api/me/cosmetics/mat/uploads").file(new MockMultipartFile("file", "x.txt", "text/plain", "hello".getBytes()))
                .with(csrf()).with(as(yugi, false))).andExpect(status().isConflict());
        upload(yugi, "sleeve", png(300, 440));   // the other kind has its own six
        mvc.perform(multipart("/api/me/cosmetics/sleeve/uploads").file(new MockMultipartFile("file", "x.txt", "text/plain", "hello".getBytes()))
                .with(csrf()).with(as(yugi, false))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/me/cosmetics/hat/uploads").file(file(png(10, 10))).with(csrf()).with(as(yugi, false)))
                .andExpect(status().isNotFound());
    }

    @Test
    void anUploadCanBeNamedAndRenamed() throws Exception {
        String body = mvc.perform(multipart("/api/me/cosmetics/sleeve/uploads").file(file(png(300, 440))).param("name", "  Dark   Magician ")
                        .with(csrf()).with(as(yugi, false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Dark Magician")).andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(body, "$.key");
        String unnamed = upload(yugi, "sleeve", png(300, 440));   // no name (as every upload from before names)
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false)))
                .andExpect(jsonPath("$.sleeves[0].name").doesNotExist()).andExpect(jsonPath("$.sleeves[1].name").value("Dark Magician"));

        rename(yugi, key, "Black Magic").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Black Magic"));
        rename(yugi, unnamed, "x".repeat(41)).andExpect(status().isBadRequest());
        rename(kaiba, key, "Mine now").andExpect(status().isNotFound());   // only your own
        rename(yugi, key, "   ").andExpect(status().isOk()).andExpect(jsonPath("$.name").doesNotExist());   // blank: no name
    }

    @Test
    void deletingAnUploadFreesItsSlotAndPutsYouBackOnTheStandardLook() throws Exception {
        String key = upload(yugi, "sleeve", png(300, 440));
        choose(yugi, "sleeve", "{\"kind\":\"upload\",\"key\":\"" + key + "\"}").andExpect(status().isOk());
        mvc.perform(delete("/api/me/cosmetics/uploads/" + key).with(csrf()).with(as(kaiba, false))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/me/cosmetics/uploads/" + key).with(csrf()).with(as(yugi, false))).andExpect(status().isNoContent());
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.sleeve").doesNotExist())
                .andExpect(jsonPath("$.sleeves.length()").value(0));
        mvc.perform(get("/api/cosmetic-files/" + key)).andExpect(status().isNotFound());
    }

    @Test
    void aFileIsServedOnlyWhileItsUploadIsListed() throws Exception {
        // YGO-289: the store's copy is deleted after the row; if that delete failed, the file was still served.
        String key = upload(yugi, "sleeve", png(240, 350));
        mvc.perform(get("/api/cosmetic-files/" + key)).andExpect(status().isOk());
        jdbc.update("delete from cosmetic_upload where file_key = ?", key);   // the row gone, the file left behind
        mvc.perform(get("/api/cosmetic-files/" + key)).andExpect(status().isNotFound());
    }

    @Test
    void aCardsArtOrADesignOrTheStandardLook() throws Exception {
        long passcode = jdbc.queryForObject("""
                insert into card (passcodes, name, card_type, frame_type, race, description, tcg_date, raw, content_hash)
                values (array[(select coalesce(max(id), 0) + 777000 from card)]::bigint[], 'Dark Magician', 'Normal Monster', 'normal', 'Spellcaster', 'text', '2002-03-08', '{}', 'h')
                returning passcodes[1]""", Long.class);
        choose(yugi, "sleeve", "{\"kind\":\"card\",\"passcode\":" + passcode + "}").andExpect(jsonPath("$.passcode").value(passcode));
        choose(yugi, "sleeve", "{\"kind\":\"card\",\"passcode\":1}").andExpect(status().isBadRequest());
        // Framed (Theo: the art fills the sleeve, the player picks what's cut off), and a framing off the art refused.
        choose(yugi, "sleeve", "{\"kind\":\"card\",\"passcode\":" + passcode + ",\"frame\":{\"x\":0.1,\"y\":0,\"w\":0.6}}")
                .andExpect(jsonPath("$.frame.x").value(0.1)).andExpect(jsonPath("$.frame.w").value(0.6));
        choose(yugi, "sleeve", "{\"kind\":\"card\",\"passcode\":" + passcode + ",\"frame\":{\"x\":0.7,\"y\":0,\"w\":0.6}}")
                .andExpect(status().isBadRequest());
        // Flush with an edge, as a browser's floating point sends it: kept, at the edge.
        choose(yugi, "sleeve", "{\"kind\":\"card\",\"passcode\":" + passcode + ",\"frame\":{\"x\":0.4,\"y\":-1.0E-17,\"w\":0.6000000000000001}}")
                .andExpect(jsonPath("$.frame.y").value(0.0)).andExpect(jsonPath("$.frame.w").value(0.6));
        // Chosen before framing existed: the whole of it, from the middle.
        jdbc.update("update app_user set sleeve = ? where id = ?", "card:" + passcode, yugi.getId());
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.sleeve.passcode").value(passcode))
                .andExpect(jsonPath("$.sleeve.frame").doesNotExist());
        choose(yugi, "mat", "{\"kind\":\"design\",\"design\":\"tide\"}").andExpect(jsonPath("$.design").value("tide"));
        choose(yugi, "mat", "{\"kind\":\"design\",\"design\":\"plaid\"}").andExpect(status().isBadRequest());
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.sleeve.kind").value("card"))
                .andExpect(jsonPath("$.mat.design").value("tide"));
        choose(yugi, "mat", "{\"kind\":\"standard\"}").andExpect(status().isOk());
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.mat").doesNotExist());
    }

    @Test
    void eachLookHasItsOwnColourStandardLookIncluded() throws Exception {
        // YGO-280: accounts from before have no colours (the site's own).
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false)))
                .andExpect(jsonPath("$.sleeveColour").doesNotExist()).andExpect(jsonPath("$.matColour").doesNotExist());
        choose(yugi, "sleeve", "{\"kind\":\"design\",\"design\":\"royal\",\"colour\":\"#FFD84A\"}").andExpect(status().isOk());
        choose(yugi, "mat", "{\"kind\":\"standard\",\"colour\":\"#ff5533\"}").andExpect(status().isOk());
        choose(yugi, "mat", "{\"kind\":\"standard\",\"colour\":\"red\"}").andExpect(status().isBadRequest());
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false)))
                .andExpect(jsonPath("$.sleeveColour").value("#ffd84a")).andExpect(jsonPath("$.matColour").value("#ff5533"))
                .andExpect(jsonPath("$.mat").doesNotExist());

        UUID duel = UUID.randomUUID();
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose) values (?, 0, ?, 'PRACTICE')", duel, yugi.getId());
        mvc.perform(get("/api/duels/" + duel + "/looks").with(as(kaiba, false)))
                .andExpect(jsonPath("$['0'].sleeveColour").value("#ffd84a")).andExpect(jsonPath("$['0'].matColour").value("#ff5533"));

        // Saving a look without a colour puts back the site's own.
        choose(yugi, "sleeve", "{\"kind\":\"design\",\"design\":\"royal\"}").andExpect(status().isOk());
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.sleeveColour").doesNotExist());
    }

    @Test
    void aDuelShowsEachPersonsLookBySeat() throws Exception {
        choose(yugi, "sleeve", "{\"kind\":\"design\",\"design\":\"nebula\"}").andExpect(status().isOk());
        UUID pvp = UUID.randomUUID(), practice = UUID.randomUUID();
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose) values (?, 0, ?, 'PERSON'), (?, 1, ?, 'PERSON')",
                pvp, yugi.getId(), pvp, kaiba.getId());
        jdbc.update("insert into player_duel (duel_id, player, user_id, purpose) values (?, 1, ?, 'PRACTICE')", practice, yugi.getId());
        // Anyone signed in may ask: spectators see what the players do.
        mvc.perform(get("/api/duels/" + pvp + "/looks").with(as(pegasus, false))).andExpect(status().isOk())
                .andExpect(jsonPath("$['0'].sleeve.design").value("nebula")).andExpect(jsonPath("$['0'].mat").doesNotExist())
                .andExpect(jsonPath("$['1'].sleeve").doesNotExist());
        // Against the bot, its seat isn't there: the standard look.
        mvc.perform(get("/api/duels/" + practice + "/looks").with(as(yugi, false)))
                .andExpect(jsonPath("$['1'].sleeve.design").value("nebula")).andExpect(jsonPath("$['0']").doesNotExist());
    }

    @Test
    void aReportedUploadIsRemovedByASiteAdmin() throws Exception {
        String key = upload(yugi, "mat", png(1600, 450));
        choose(yugi, "mat", "{\"kind\":\"upload\",\"key\":\"" + key + "\"}").andExpect(status().isOk());
        report(yugi, key).andExpect(status().isBadRequest());   // not your own
        report(kaiba, key).andExpect(status().isNoContent());
        report(kaiba, key).andExpect(status().isNoContent());   // again: still one report
        report(pegasus, key).andExpect(status().isNoContent());

        mvc.perform(get("/api/admin/cosmetics/reports").with(as(kaiba, false))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/cosmetics/reports").with(as(pegasus, true))).andExpect(jsonPath("$[0].key").value(key))
                .andExpect(jsonPath("$[0].reports").value(2)).andExpect(jsonPath("$[0].owner").value("Yugi"))
                .andExpect(jsonPath("$[0].inUse").value(true)).andExpect(jsonPath("$[0].kind").value("MAT"));

        mvc.perform(post("/api/admin/cosmetics/reports/" + key + "/remove").with(csrf()).with(as(pegasus, true))).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/cosmetics/reports").with(as(pegasus, true))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/me/cosmetics").with(as(yugi, false))).andExpect(jsonPath("$.mat").doesNotExist())
                .andExpect(jsonPath("$.mats.length()").value(0));
        mvc.perform(get("/api/cosmetic-files/" + key)).andExpect(status().isNotFound());
        Assertions.assertEquals(2, jdbc.queryForObject("select count(*) from cosmetic_report where resolution = 'REMOVED'", Integer.class),
                "the reports stay, resolved");
    }

    @Test
    void aDismissedReportLeavesTheUpload() throws Exception {
        String key = upload(yugi, "sleeve", png(300, 440));
        report(kaiba, key).andExpect(status().isNoContent());
        mvc.perform(post("/api/admin/cosmetics/reports/" + key + "/dismiss").with(csrf()).with(as(pegasus, true))).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/cosmetics/reports").with(as(pegasus, true))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/cosmetic-files/" + key)).andExpect(status().isOk());
    }

    // ---- helpers

    private String upload(AppUser who, String kind, byte[] png) throws Exception {
        String body = mvc.perform(multipart("/api/me/cosmetics/" + kind + "/uploads").file(file(png)).with(csrf()).with(as(who, false)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.key");
    }

    private ResultActions choose(AppUser who, String kind, String body) throws Exception {
        return mvc.perform(put("/api/me/cosmetics/" + kind).with(csrf()).with(as(who, false)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions rename(AppUser who, String key, String name) throws Exception {
        return mvc.perform(patch("/api/me/cosmetics/uploads/" + key).with(csrf()).with(as(who, false)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"));
    }

    private ResultActions report(AppUser who, String key) throws Exception {
        return mvc.perform(post("/api/cosmetics/reports").with(csrf()).with(as(who, false)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"" + key + "\"}"));
    }

    private static MockMultipartFile file(byte[] png) {
        return new MockMultipartFile("file", "picture.png", "image/png", png);
    }

    /** A picture of the given size: two colours, so it isn't blank. */
    static byte[] png(int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.MAGENTA);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.CYAN);
        g.fillRect(w / 4, h / 4, w / 2, h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static RequestPostProcessor as(AppUser user, boolean admin) {
        CurrentUser principal = new CurrentUser(user.getId(), user.getDisplayName(), null, "dev", "u" + user.getId(), admin);
        return authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "dev"));
    }
}
