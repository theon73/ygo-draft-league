package com.ygoleague.api.duel;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.duels.Duels;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * A player's own duels (YGO-111). The duel screen (YGO-112) asks for a connection, then talks to the duel service
 * over the socket it names.
 */
@RestController
@RequestMapping("/api/duels")
public class DuelController {

    private final Duels duels;

    public DuelController(Duels duels) {
        this.duels = duels;
    }

    @GetMapping("/{id}")
    public Duels.View get(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return duels.view(id, user.userId());
    }

    /** A token for the duel's socket, good for a few minutes; ask again to reconnect. */
    @PostMapping("/{id}/connection")
    public Duels.Connection connect(@PathVariable UUID id, @AuthenticationPrincipal CurrentUser user) {
        return duels.connect(id, user.userId());
    }
}
