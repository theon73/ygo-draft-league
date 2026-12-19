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
     * The learned search (YGO-234, {@link LearnedSearch}): the generic bot with its plan, trying its best Main Phase
     * options in a copy of the duel and judging them with the learned model. Only in {@link BotDuel} (simulations): its
     * gates failed (docs/learned-bot/phase3-learned-search.md), so live duels don't offer it; anywhere else it plays as
     * the generic bot.
     */
    public static final String LEARNED = "learned";

    public static final List<String> PROFILES = List.of(GENERIC, RANDOM, GENERIC_PLAIN, PASSIVE, SEARCH, LEARNED);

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
        if (SEARCH.equals(profile))
            return new SearchBot(create(GENERIC, plan, personality, seed, cards),
                    s -> create(GENERIC, plan, personality, s, cards), cards, seed);
        if (LEARNED.equals(profile)) return learned(plan, personality, seed, cards, LearnedSearch.defaults);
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
     * The learned search bot (YGO-234) with {@code settings}: its rules are the generic bot with the plan, the plan
     * watched ({@link PlanWatch}) so the search knows which candidates break a plan rule, and the generic bot's hard card
     * rules ({@link GenericBot#hardRule}). Without the model it plays as the generic bot.
     */
    public static Bot learned(String plan, String personality, long seed, Cards cards, LearnedSearch.Settings settings) {
        LearnedModel model = LearnedSearch.model(settings.model());
        if (model == null) {
            LOG.warn("No learned model '{}': the learned bot plays as the generic bot", settings.model());
            return create(GENERIC, plan, personality, seed, cards);
        }
        GenericBot generic = new GenericBot(seed, cards);
        generic.personality(Personality.of(personality));
        PlanWatch watch = plan == null ? null : com.ygoleague.duel.bot.plans.Plans.layer(plan, cards).map(PlanWatch::new).orElse(null);
        Bot rules = new CarriedEvents(watch == null ? generic : new LayeredBot(List.of(watch), generic));
        java.util.function.LongFunction<Bot> fresh = s -> create(GENERIC, plan, personality, s, cards);
        return new SearchBot(rules, fresh, cards, seed, new LearnedSearch(settings, model, cards, fresh, generic::hardRule, watch));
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
            case LEARNED -> create(LEARNED, null, seed, cards);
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
