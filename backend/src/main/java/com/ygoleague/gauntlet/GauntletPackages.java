package com.ygoleague.gauntlet;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Gauntlet packages (YGO-44): 5 cards that open a draft, as a choice of 3. Since YGO-51 they're
 * <b>starter bundles</b>: bundles marked {@code starter: true} (with a {@code strategy}) in
 * {@code gauntlet/bundles/*.yaml}, edited in the bundle workshop like any bundle, rated like any
 * bundle, and never offered mid-draft. This is the draft's view of them; which fit a given Gauntlet
 * (cutoff, ban list, proportions) is {@link GauntletService}'s call.
 */
@Component
public class GauntletPackages {

    /** A starter bundle as written. */
    public record Definition(String name, String strategy, String why, List<String> cards, Set<String> exclusive) {}

    /**
     * A starter bundle resolved against the catalog: its card ids in order (repeats for copies), each
     * card's kind, the latest release date among them (the earliest cutoff it can be offered at), and
     * its rating set and passcodes (for its tier).
     */
    public record Resolved(String name, String strategy, String why, List<Long> cardIds, List<CardKind> kinds,
                           LocalDate latestRelease, String set, List<Long> passcodes) {}

    private final GauntletBundles bundles;

    GauntletPackages(GauntletBundles bundles) {
        this.bundles = bundles;
    }

    /** The starter bundles as written. */
    public List<Definition> definitions() {
        return bundles.definitions().stream().filter(GauntletBundles.Definition::starter)
                .map(d -> new Definition(d.name(), d.strategy(), d.why(), d.cards(), d.exclusive())).toList();
    }

    /** Every starter bundle whose cards the catalog has (Main Deck cards only). */
    public List<Resolved> all() {
        return bundles.all().stream().filter(GauntletBundles.Resolved::starter)
                .map(b -> new Resolved(b.name(), b.strategy(), b.why(), b.cardIds(), b.kinds(), b.latestRelease(), b.set(), b.passcodes()))
                .toList();
    }

    /**
     * Cards never offered on their own while the opening offers starter bundles: those a starter
     * bundle marks exclusive, and every Ritual Monster and Ritual Spell.
     */
    public Set<Long> exclusive() {
        return bundles.starterExclusive();
    }
}
