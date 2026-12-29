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
                    DemisePlan::new),
            new Entry(new Info(MaskedBeastPlan.ID, "Masked Beast",
                    "Summons Masked Beast Des Gardius before The Masked Beast, Tributes spent monsters for it, uses Brain "
                            + "Control for a Tribute or a big swing, and trades Newdoria, Mystic Tomato and Gardius into "
                            + "bigger monsters (docs/deck-plans/masked-beast.md)", "deck"),
                    MaskedBeastPlan::new),
            new Entry(new Info(SkillDrainPlan.ID, "Skill Drain",
                    "Beaters whose drawbacks Skill Drain negates: keeps Heavy Storm and Giant Trunade off its own Skill "
                            + "Drain, summons Fusilier Dragon without Tributes under it, attacks with every beater that "
                            + "wins something, plays Zero Gravity and Double Summon (docs/deck-plans/skill-drain.md)", "deck"),
                    SkillDrainPlan::new),
            new Entry(new Info(FiendsPlan.ID, "Fiends",
                    "DARK Fiend beatdown: Snipe Hunter on what the bot can't beat, Great Maju Garzett off the biggest "
                            + "1400+ monster, the Level 6s off Doomsday Tokens, Vanity's Fiend held while its own Special "
                            + "Summons matter (docs/deck-plans/fiends.md)", "deck"),
                    FiendsPlan::new),
            new Entry(new Info(MonarchsPlan.ID, "Monarchs",
                    "A Monarch every turn off cheap Tributes: Sets Gravekeeper's Spy and floats it into another, Instant "
                            + "Fusion only as a Tribute, Soul Exchange to Tribute the opponent's best monster "
                            + "(docs/deck-plans/monarchs.md)", "deck"),
                    MonarchsPlan::new),
            new Entry(new Info(HarpiesPlan.ID, "Harpies",
                    "Creature Swap on Flying Kamakiri #1, then attacks it to float a Hunter Owl; Icarus Attack on two of "
                            + "the opponent's cards at the first chance on their turn; Harpies' Hunting Ground after the "
                            + "Harpie's summon unless they have a Spell or Trap to hit (docs/deck-plans/harpies.md)", "deck"),
                    HarpiesPlan::new),
            new Entry(new Info(ZombiesPlan.ID, "Zombies",
                    "Pyramid Turtle into Ryu Kokki; Zombie Master sends the Level 5+ Zombies stuck in hand for Book of "
                            + "Life and Il Blud and revives Pyramid Turtle or Spirit Reaper; Goblin Zombie fetches Zombie "
                            + "Master; Spirit Reaper always Set; under Patrician the attacks go to Spirit Reaper or Pyramid "
                            + "Turtle (docs/deck-plans/zombies.md)", "deck"),
                    ZombiesPlan::new),
            new Entry(new Info(LegendaryOceanPlan.ID, "Legendary Ocean",
                    "A Legendary Ocean first so the Level 5s come out without Tributes; Levia-Dragon - Daedalus wipes the "
                            + "field unless the bot is ahead; Fenrir and Mother Grizzly as Tributes; Nobleman of "
                            + "Extermination on any Set card (docs/deck-plans/legendary-ocean.md)", "deck"),
                    LegendaryOceanPlan::new),
            new Entry(new Info(CrystalBeastsPlan.ID, "Crystal Beasts",
                    "Sapphire Pegasus first, placing the Crystal Beast it lacks without filling the last Spell/Trap Zone; "
                            + "Crystal Promise on Ruby Carbuncle; Crystal Tree at 2 counters; Crystal Beacon, Abundance and "
                            + "Shield Crush when they pay; Rainbow Ruins halves only the biggest hit "
                            + "(docs/deck-plans/crystal-beasts.md)", "deck"),
                    CrystalBeastsPlan::new),
            new Entry(new Info(MachinesPlan.ID, "Machines",
                    "Power Bond only when its monster attacks and the bot survives the damage; Chimeratech Overdragon only "
                            + "when it's worth what it sends away; Future Fusion for Cyber Twin Dragon or as a mill for "
                            + "Overload Fusion; Limiter Removal for lethal or with Cyber Valley; Frontline Base completes "
                            + "XYZ-Dragon Cannon (docs/deck-plans/machines.md)", "deck"),
                    MachinesPlan::new));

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
