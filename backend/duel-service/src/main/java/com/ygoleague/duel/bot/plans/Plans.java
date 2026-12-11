package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Layer;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The bots' game plans (YGO-152): deck-specific knowledge over the card rules, one per archetype, picked per bot deck
 * on the league app's Bot Decks page and named in a duel by {@link com.ygoleague.duel.api.DuelSpec.Player#plan()}.
 * Each plan's spec is a doc under docs/deck-plans/.
 */
public final class Plans {

    /**
     * A plan as the league app lists it. {@code kind}: {@code "general"} (a play style for any deck: aggressive,
     * cautious, ...; none yet) or {@code "deck"} (one deck's own plan, like Demise's).
     */
    public record Info(String id, String name, String description, String kind) {}

    private record Entry(Info info, Function<Cards, Layer> create) {}

    private static final List<Entry> ALL = List.of(
            new Entry(new Info(DemisePlan.ID, "Demise, King of Armageddon",
                    "Ritual Summons Demise with Advanced Ritual Art or End of the World, searches with Manju, Senju and "
                            + "Sonic Bird, and wipes the field when the opponent has backrow or several monsters "
                            + "(docs/deck-plans/demise.md)", "deck"),
                    DemisePlan::new));

    private static final Map<String, Entry> BY_ID = Map.copyOf(ALL.stream()
            .collect(java.util.stream.Collectors.toMap(e -> e.info().id(), e -> e)));

    private Plans() {}

    public static List<Info> all() {
        return ALL.stream().map(Entry::info).toList();
    }

    /** A new layer of the plan {@code id} for one bot, if there's a plan by that id. */
    public static Optional<Layer> layer(String id, Cards cards) {
        return Optional.ofNullable(BY_ID.get(id)).map(e -> e.create().apply(cards));
    }
}
