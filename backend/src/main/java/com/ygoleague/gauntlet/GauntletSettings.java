package com.ygoleague.gauntlet;

/**
 * A Gauntlet's settings, stored as JSON. Every field is boxed and optional, so a document written
 * before a field existed still reads (see CLAUDE.md "Backwards compatible by default"); the compact
 * constructor fills the defaults.
 *
 * @param deckSize       Main Deck picks, i.e. the deck's size (default 40)
 * @param offerSize      cards per offer (default 3)
 * @param balanced       true: each offer is one kind, following {@link #proportions}; false: any
 *                       Main Deck card (default true)
 * @param proportions    monsters / spells / traps for a balanced Gauntlet; must add up to the deck
 *                       size (default about 55% / 25% / 20%, i.e. 22 / 10 / 8 for 40)
 * @param extraDeckPicks Extra Deck picks after the Main Deck (default 0; not offered yet, but kept
 *                       so they can be added without a new document shape)
 * @param picksPublic    true: each pick is visible to the Gauntlet as it's made; false: hidden until
 *                       the drafting ends (default false)
 * @param synergy        card synergy ({@link SynergyIndex}): partners and copies come back as
 *                       follow-ups, and related cards are more likely (default false: experimental
 *                       until packages replace it, see docs/gauntlet-design.md)
 * @param synergyWeight  how many times as likely a related card is (1 to 10, default 3)
 * @param packages       start with a package: the first pick is a choice of 3 packages of 5 cards
 *                       ({@link GauntletPackages}, YGO-44). Missing reads as false, so Gauntlets
 *                       created before packages draft as they did; the New Gauntlet form sends true.
 * @param bundles        bundles mid-draft ({@link GauntletBundles}, YGO-47): an offer can hold a bundle
 *                       of 2 to 5 cards that only work together, taking one pick per card. Missing
 *                       reads as false (Gauntlets created before bundles); the New Gauntlet form sends true.
 * @param bundleOdds     about 1 in this many offers holds a bundle, when one fits (2 to 20, default 8)
 */
public record GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced,
                               Proportions proportions, Integer extraDeckPicks, Boolean picksPublic,
                               Boolean synergy, Integer synergyWeight, Boolean packages, Boolean bundles,
                               Integer bundleOdds) {

    public static final int DEFAULT_BUNDLE_ODDS = 8;

    /** The settings without the bundle fields (no bundles). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, null, null);
    }

    public static final int DEFAULT_SYNERGY_WEIGHT = 3;

    /** The settings without the synergy fields (their defaults). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, null, null, null, null, null);
    }

    /** The settings without the packages field (no package). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, null, null, null);
    }

    public static final int DEFAULT_DECK_SIZE = 40;
    public static final int MIN_DECK_SIZE = 20;
    public static final int MAX_DECK_SIZE = 60;
    public static final int DEFAULT_OFFER_SIZE = 3;

    /** How many offers of each kind a balanced Gauntlet makes. */
    public record Proportions(int monsters, int spells, int traps) {
        public Proportions {
            if (monsters < 0 || spells < 0 || traps < 0) throw new IllegalArgumentException("Proportions can't be negative");
        }

        public int total() { return monsters + spells + traps; }

        /** About 55% monsters, 25% spells and the rest traps: 22 / 10 / 8 for 40 cards. */
        public static Proportions defaultFor(int deckSize) {
            int monsters = Math.round(deckSize * 0.55f);
            int spells = Math.round(deckSize * 0.25f);
            return new Proportions(monsters, spells, deckSize - monsters - spells);
        }
    }

    public GauntletSettings {
        deckSize = deckSize == null ? DEFAULT_DECK_SIZE : deckSize;
        if (deckSize < MIN_DECK_SIZE || deckSize > MAX_DECK_SIZE) {
            throw new IllegalArgumentException("Deck size must be " + MIN_DECK_SIZE + " to " + MAX_DECK_SIZE);
        }
        offerSize = offerSize == null ? DEFAULT_OFFER_SIZE : offerSize;
        if (offerSize < 2 || offerSize > 5) throw new IllegalArgumentException("Offers must have 2 to 5 cards");
        balanced = balanced == null || balanced;
        proportions = proportions == null ? Proportions.defaultFor(deckSize) : proportions;
        if (balanced && proportions.total() != deckSize) {
            throw new IllegalArgumentException("Monsters, spells and traps must add up to the deck size (" + deckSize + ")");
        }
        extraDeckPicks = extraDeckPicks == null ? 0 : extraDeckPicks;
        if (extraDeckPicks != 0) throw new IllegalArgumentException("Extra Deck picks aren't supported yet");
        picksPublic = picksPublic != null && picksPublic;
        synergy = synergy != null && synergy;
        synergyWeight = synergyWeight == null ? DEFAULT_SYNERGY_WEIGHT : synergyWeight;
        if (synergyWeight < 1 || synergyWeight > 10) throw new IllegalArgumentException("Synergy weight must be 1 to 10");
        packages = packages != null && packages;
        bundles = bundles != null && bundles;
        bundleOdds = bundleOdds == null ? DEFAULT_BUNDLE_ODDS : bundleOdds;
        if (bundleOdds < 2 || bundleOdds > 20) throw new IllegalArgumentException("Bundle odds must be 1 in 2 to 1 in 20");
    }

    /** All defaults. */
    public static GauntletSettings defaults() {
        return new GauntletSettings(null, null, null, null, null, null, null, null, null, null, null);
    }
}
