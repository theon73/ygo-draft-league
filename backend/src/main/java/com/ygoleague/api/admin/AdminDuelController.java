package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duels.Duels;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Test duels for site admins (YGO-111): start any DuelSpec with yourself at player 0, then connect through
 * {@code /api/duels/{id}/connection}. Checks duels work end to end in production before a mode uses them.
 */
@RestController
@RequestMapping("/api/admin/duels")
public class AdminDuelController {

    public record Started(UUID id) {}

    private final Duels duels;

    public AdminDuelController(Duels duels) {
        this.duels = duels;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Started start(@RequestBody DuelSpec spec, @AuthenticationPrincipal CurrentUser user) {
        return new Started(duels.startTest(user.userId(), spec));
    }
}
