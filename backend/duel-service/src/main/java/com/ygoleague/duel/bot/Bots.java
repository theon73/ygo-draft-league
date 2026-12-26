package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;

import java.util.List;
import java.util.SplittableRandom;

/** The bot profiles a {@link DuelSpec.Player#bot()} can name. */
public final class Bots {

    /** Level 0: a random legal answer to everything. */
    public static final String RANDOM = "random";
    /**
     * The generic bot without its card knowledge (no card tags: judged by the board alone, as before YGO-119): for
     * measuring what the card rules are worth in simulations, not for duels against people.
     */
    public static final String GENERIC_PLAIN = "generic-plain";
    /** Level 1: generic rules of thumb ({@link GenericBot}); the default. */
    public static final String GENERIC = "generic";
    /** Does nothing and lets you play ({@link PassiveBot}): the opponent of a hand-test duel (YGO-137). */
    public static final String PASSIVE = "passive";
    /**
     * The search spike (YGO-165, {@link SearchBot}): the generic bot, trying its Main Phase actions in a copy of the duel.
     * Only in {@link BotDuel} (simulations); anywhere else it plays as the generic bot.
     */
    public static final String SEARCH = "search";

    /**
     * The hard bot (YGO-263, {@link HardBot}): the generic bot, playing its Main Phase options out to the end of the
     * duel a few times and keeping the one that wins most. People opt in to it; it takes seconds a turn. Searches only
     * where a duel attaches it ({@code LiveDuel}, {@link BotDuel}); anywhere else it plays as the generic bot.
     */
    public static final String HARD = "hard";

    public static final List<String> PROFILES = List.of(GENERIC, RANDOM, GENERIC_PLAIN, PASSIVE, SEARCH, HARD);

    private Bots() {}

    /**
     * A new bot for one seat of one duel, with the game plan {@code plan} over it (YGO-152) when there's one by that id
     * (none: null; an unknown id, from a plan since removed, plays without one). It sees the summon or attack it's
     * answering even after passing on an empty "respond?" window ({@link CarriedEvents}, YGO-162).
     */
    public static Bot create(String profile, String plan, long seed, Cards cards) {
        return create(profile, plan, null, seed, cards);
    }

    /**
     * As {@link #create(String, String, long, Cards)}, playing with the personality preset {@code personality} (YGO-186;
     * null or unknown: balanced). Only the generic bot has one; the others ignore it.
     */
    public static Bot create(String profile, String plan, String personality, long seed, Cards cards) {
        if (HARD.equals(profile)) return new HardBot(create(GENERIC, plan, personality, seed, cards), cards, seed);
        if (SEARCH.equals(profile))
            return new SearchBot(create(GENERIC, plan, personality, seed, cards),
                    s -> create(GENERIC, plan, personality, s, cards), cards, seed);
        Bot bot = create(profile, seed, cards);
        if (bot instanceof GenericBot g) g.personality(Personality.of(personality));
        if (plan == null) return new CarriedEvents(bot);
        return new CarriedEvents(com.ygoleague.duel.bot.plans.Plans.layer(plan, cards)
                .<Bot>map(layer -> new LayeredBot(List.of(layer), bot))
                .orElseGet(() -> {
                    LOG.warn("Unknown game plan '{}': the bot plays without one", plan);
                    return bot;
                }));
    }

    /**
     * The generic bot with the balanced personality and no plan, as {@link #create} makes it, reporting why it passes
     * over the cards it's offered to {@code explain} (YGO-207).
     */
    public static Bot generic(long seed, Cards cards, GenericBot.Explain explain) {
        GenericBot g = new GenericBot(seed, cards);
        g.personality(Personality.of(null));
        g.explain(explain);
        return new CarriedEvents(g);
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Bots.class);

    /** A new bot for one seat of one duel. {@code null} is the default profile. */
    public static Bot create(String profile, long seed, Cards cards) {
        return switch (profile == null ? GENERIC : profile) {
            case GENERIC -> new GenericBot(seed, cards);
            case RANDOM -> new RandomBot(seed, cards);
            case GENERIC_PLAIN -> new GenericBot(seed, cards, CardTags.none());
            case PASSIVE -> new PassiveBot(seed, cards);
            case SEARCH -> create(SEARCH, null, seed, cards);
            case HARD -> create(HARD, null, seed, cards);
            default -> throw new IllegalArgumentException("unknown bot profile '" + profile + "'; known: " + PROFILES);
        };
    }

    /**
     * The seed for the bot playing a spec's player: from the duel's seed, so a duel replays exactly, and different per
     * player, so two bots of one profile don't mirror each other.
     */
    public static long seed(DuelSpec spec, int player) {
        return new SplittableRandom(spec.seed() * 2 + player).nextLong();
    }
}
