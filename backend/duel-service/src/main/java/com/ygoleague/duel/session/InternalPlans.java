package com.ygoleague.duel.session;

import com.ygoleague.duel.bot.plans.Plans;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The bots' game plans (YGO-152), for the league app's Bot Decks page: {@code GET /internal/plans} lists each plan's
 * id (what a {@code DuelSpec.Player.plan} names), name and a line on what it knows. Behind {@link InternalAuth}.
 */
@RestController
@RequestMapping("/internal/plans")
public class InternalPlans {

    @GetMapping
    public List<Plans.Info> plans() {
        return Plans.all();
    }
}
