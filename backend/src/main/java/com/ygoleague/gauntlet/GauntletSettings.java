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
 *                       follow-ups, and related cards are more likely. Missing reads as false
 *                       (Gauntlets created before it, or with it off); since YGO-59 the New Gauntlet
 *                       form sends true (Theo, 2026-12-01).
 * @param synergyWeight  how many times as likely a related card is (1 to 10, default 3)
 * @param packages       start with a package: the first pick is a choice of 3 packages of 5 cards
 *                       ({@link GauntletPackages}, YGO-44). Missing reads as false, so Gauntlets
 *                       created before packages draft as they did; the New Gauntlet form sends true.
 * @param bundles        bundles mid-draft ({@link GauntletBundles}, YGO-47): an offer can hold a bundle
 *                       of 2 to 7 cards that only work together, taking one pick per card. Missing
 *                       reads as false (Gauntlets created before bundles); the New Gauntlet form sends true.
 * @param bundleOdds     about 1 in this many offers holds a bundle, when one fits (2 to 20, default 8)
 * @param synergyAttributes whether Attribute links (WATER support, a WATER monster) count for synergy and
 *                       its chips. YGO-59 turned them off for new Gauntlets: by pick 30 they marked about
 *                       half the monsters, so they said nothing (Theo, 2026-12-01). Missing reads as true,
 *                       so Gauntlets created before keep them; the New Gauntlet form sends false.
 * @param tierMix        power-tier offers ({@link TierMix}, YGO-49): each offer's cards come from one
 *                       tier group, by these odds, with a guaranteed premium offer every so many picks.
 *                       Missing reads as null, offers drawn from the whole pool as before (Gauntlets
 *                       created before it); the New Gauntlet form sends one.
 * @param starterFairness fair starters ({@link StarterChoice}, YGO-72): the Gauntlet draws one starter tier for
 *                       everyone, and each player's three starters come from it (at least one at it, the rest from
 *                       it or the tiers either side). Missing reads as false: each player's starters follow their
 *                       own first one, as before; the New Gauntlet form sends true (Theo, 2026-12-03).
 * @param starterTierMin  the lowest starter tier offered (1 to 6), or null for no lower bound (YGO-72)
 * @param starterTierMax  the highest starter tier offered (1 to 6), or null for no upper bound (YGO-72)
 * @param starterOdds     a fair Gauntlet's odds of drawing each starter tier group ({@link StarterOdds}); null reads as
 *                       {@link StarterOdds#STANDARD} (YGO-72)
 * @param unlocks         unlock rules ({@link UnlockRules}, YGO-54): picks unlock locked cards, raise tiers and guarantee
 *                       cards. Missing reads as true, so every Gauntlet created before YGO-73 keeps them; the Pure random
 *                       preset turns them off (Theo, 2026-12-03), and then locked cards stay out for the whole draft.
 * @param bestOf          how many games a match between two players is (YGO-76): 1, 3 or 5. Missing reads as 3, the
 *                       default for every Gauntlet, including those created before results (Theo, 2026-12-03).
 */
public record GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced,
                               Proportions proportions, Integer extraDeckPicks, Boolean picksPublic,
                               Boolean synergy, Integer synergyWeight, Boolean packages, Boolean bundles,
                               Integer bundleOdds, TierMix tierMix, Boolean synergyAttributes,
                               Boolean starterFairness, Integer starterTierMin, Integer starterTierMax, StarterOdds starterOdds,
                               Boolean unlocks, Integer bestOf) {

    public static final int DEFAULT_BEST_OF = 3;

    /** The settings without the match length (best of 3). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages,
                            Boolean bundles, Integer bundleOdds, TierMix tierMix, Boolean synergyAttributes,
                            Boolean starterFairness, Integer starterTierMin, Integer starterTierMax, StarterOdds starterOdds,
                            Boolean unlocks) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, bundles, bundleOdds,
                tierMix, synergyAttributes, starterFairness, starterTierMin, starterTierMax, starterOdds, unlocks, null);
    }

    /** The settings without the unlocks switch (on). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages,
                            Boolean bundles, Integer bundleOdds, TierMix tierMix, Boolean synergyAttributes,
                            Boolean starterFairness, Integer starterTierMin, Integer starterTierMax, StarterOdds starterOdds) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, bundles, bundleOdds,
                tierMix, synergyAttributes, starterFairness, starterTierMin, starterTierMax, starterOdds, null);
    }

    /** The settings without custom starter odds (the standard ones). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages,
                            Boolean bundles, Integer bundleOdds, TierMix tierMix, Boolean synergyAttributes,
                            Boolean starterFairness, Integer starterTierMin, Integer starterTierMax) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, bundles, bundleOdds,
                tierMix, synergyAttributes, starterFairness, starterTierMin, starterTierMax, null);
    }

    /**
     * How likely a fair Gauntlet is to draw each starter tier group, in percent adding up to 100 (YGO-72): tiers 1, 2, 3
     * and 4, and {@code top} for tiers 5 and 6 together. Fixed per Gauntlet rather than following how many starters each
     * tier has, so adding bundles doesn't shift them (Theo, 2026-12-03). Missing fields read as {@link #STANDARD}'s.
     */
    public record StarterOdds(Integer tier1, Integer tier2, Integer tier3, Integer tier4, Integer top) {
        public static final StarterOdds STANDARD = new StarterOdds(5, 25, 40, 20, 10);

        public StarterOdds {
            tier1 = tier1 == null ? 5 : tier1;
            tier2 = tier2 == null ? 25 : tier2;
            tier3 = tier3 == null ? 40 : tier3;
            tier4 = tier4 == null ? 20 : tier4;
            top = top == null ? 10 : top;
            for (int w : new int[] {tier1, tier2, tier3, tier4, top}) {
                if (w < 0 || w > 100) throw new IllegalArgumentException("Starter tier odds must be 0 to 100%");
            }
            if (tier1 + tier2 + tier3 + tier4 + top != 100) throw new IllegalArgumentException("Starter tier odds must add up to 100%");
        }

        /** The odds by group: tier 1, 2, 3, 4, then 5-6. */
        public int[] weights() { return new int[] {tier1, tier2, tier3, tier4, top}; }
    }

    /** A fair Gauntlet's starter odds by group, the standard ones unless it set its own. */
    public int[] starterWeights() { return (starterOdds == null ? StarterOdds.STANDARD : starterOdds).weights(); }

    /** The settings without the starter fields (YGO-72): per-player starters, any tier. */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages,
                            Boolean bundles, Integer bundleOdds, TierMix tierMix, Boolean synergyAttributes) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, bundles, bundleOdds,
                tierMix, synergyAttributes, null, null, null, null);
    }

    /** The settings without {@code synergyAttributes} (on, as before YGO-59). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages,
                            Boolean bundles, Integer bundleOdds, TierMix tierMix) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, bundles, bundleOdds,
                tierMix, null);
    }

    public static final int DEFAULT_BUNDLE_ODDS = 8;

    /** The settings without the tier mix (offers from the whole pool). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages,
                            Boolean bundles, Integer bundleOdds) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, bundles, bundleOdds, null);
    }

    /**
     * How often each tier group fills an offer, in percent (adding up to 100), by the card's value tier
     * ({@link CardRatings}, rated within its kind): filler is tier 1, playable 2, strong 3, premium 4 to 6
     * (shown to players as the "top" group since YGO-53, so it isn't confused with tier 5, Premium; the
     * JSON keeps {@code premium} and {@code premiumEvery} for stored settings).
     * Every {@code premiumEvery} picks (0 for never) the offer is premium for certain, at most
     * {@code premiumTimes} times a draft (YGO-58: picks 10, 20 and 30 of 40, not 40; Theo, 2026-12-01). The
     * first offer to reach a multiple gets it, so a bundle taken across pick 10 makes the next offer top.
     * {@code premiumTimes} null means no limit, which is how mixes stored before YGO-58 read, so their
     * drafts keep the guaranteed offer at pick 40. Other missing fields read as the Balanced preset:
     * 5 / 45 / 40 / 10 (15 / 45 / 30 / 10 before YGO-58; stored mixes always hold their odds).
     *
     * <p>Inside a top (premium) offer, since YGO-56 the tiers 4 to 6 are one pool and each card is drawn
     * by its tier's weight, {@code weight4} / {@code weight5} / {@code weight6} (Elite / Premium /
     * Broken; default 6 / 3 / 2, i.e. 1, 1/2 and 1/3): a Broken card is a third as likely as an Elite
     * one, however many cards each tier holds (Theo, 2026-12-01).
     *
     * <p>Before that (YGO-53), each card's tier was drawn by {@code tier4} / {@code tier5} / {@code tier6},
     * in percent adding up to 100. Gauntlets whose stored settings hold that split keep it; one with
     * neither (older still, or new) gets the weights. Exactly one of the two is set after construction.
     */
    public record TierMix(Integer filler, Integer playable, Integer strong, Integer premium, Integer premiumEvery,
                          Integer tier4, Integer tier5, Integer tier6, Integer weight4, Integer weight5, Integer weight6,
                          Integer premiumTimes) {
        public static final TierMix BALANCED = new TierMix(5, 45, 40, 10, 10, null, null, null, null, null, null, 3);
        /** The most a top tier's weight can be. */
        public static final int MAX_WEIGHT = 100;

        public TierMix(Integer filler, Integer playable, Integer strong, Integer premium, Integer premiumEvery) {
            this(filler, playable, strong, premium, premiumEvery, null, null, null, null, null, null, null);
        }

        /** A mix with the YGO-53 Elite / Premium / Broken split, as Gauntlets created before YGO-56 store it. */
        public static TierMix withSplit(int filler, int playable, int strong, int premium, int premiumEvery, int tier4, int tier5, int tier6) {
            return new TierMix(filler, playable, strong, premium, premiumEvery, tier4, tier5, tier6, null, null, null, null);
        }

        /** A mix with these per-card weights for tiers 4 to 6 inside a top offer. */
        public static TierMix withWeights(int filler, int playable, int strong, int premium, int premiumEvery, int weight4, int weight5, int weight6) {
            return new TierMix(filler, playable, strong, premium, premiumEvery, null, null, null, weight4, weight5, weight6, null);
        }

        public TierMix {
            filler = filler == null ? 5 : filler;
            playable = playable == null ? 45 : playable;
            strong = strong == null ? 40 : strong;
            premium = premium == null ? 10 : premium;
            premiumEvery = premiumEvery == null ? 10 : premiumEvery;
            for (int w : new int[] {filler, playable, strong, premium}) {
                if (w < 0 || w > 100) throw new IllegalArgumentException("Tier odds must be 0 to 100%");
            }
            if (filler + playable + strong + premium != 100) throw new IllegalArgumentException("Tier odds must add up to 100%");
            if (premiumEvery != 0 && (premiumEvery < 2 || premiumEvery > MAX_DECK_SIZE)) {
                throw new IllegalArgumentException("A guaranteed top offer comes every 2 to " + MAX_DECK_SIZE + " picks, or never");
            }
            if (premiumTimes != null && (premiumTimes < 1 || premiumTimes > MAX_DECK_SIZE)) {
                throw new IllegalArgumentException("Guaranteed top offers come 1 to " + MAX_DECK_SIZE + " times a draft");
            }
            boolean split = weight4 == null && weight5 == null && weight6 == null && (tier4 != null || tier5 != null || tier6 != null);
            if (split) {
                tier4 = tier4 == null ? 50 : tier4;
                tier5 = tier5 == null ? 35 : tier5;
                tier6 = tier6 == null ? 15 : tier6;
                for (int w : new int[] {tier4, tier5, tier6}) {
                    if (w < 0 || w > 100) throw new IllegalArgumentException("Top offer tier odds must be 0 to 100%");
                }
                if (tier4 + tier5 + tier6 != 100) throw new IllegalArgumentException("Top offer tier odds (Elite / Premium / Broken) must add up to 100%");
            } else {
                tier4 = tier5 = tier6 = null;
                weight4 = weight4 == null ? 6 : weight4;
                weight5 = weight5 == null ? 3 : weight5;
                weight6 = weight6 == null ? 2 : weight6;
                for (int w : new int[] {weight4, weight5, weight6}) {
                    if (w < 0 || w > MAX_WEIGHT) throw new IllegalArgumentException("Top offer weights must be 0 to " + MAX_WEIGHT);
                }
                if (weight4 + weight5 + weight6 == 0) throw new IllegalArgumentException("At least one top offer weight must be above 0");
            }
        }

        /** Whether top offers draw each card by its tier's weight (YGO-56), rather than a tier by the split (YGO-53). */
        public boolean weighted() { return weight4 != null; }

        /** The per-card weight of tiers 4, 5 and 6 in a top offer; null for a mix with the old split. */
        public int[] topWeights() { return weighted() ? new int[] {weight4, weight5, weight6} : null; }

        /** The odds by group, filler first. */
        public int[] weights() { return new int[] {filler, playable, strong, premium}; }

        /** The odds of each tier inside a premium offer (tier 4, 5, 6) for a mix with the old split; null for a weighted one. */
        public int[] premiumShares() { return weighted() ? null : new int[] {tier4, tier5, tier6}; }
    }

    /** The settings without the bundle fields (no bundles). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight, Boolean packages) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages, null, null, null);
    }

    public static final int DEFAULT_SYNERGY_WEIGHT = 3;

    /** The settings without the synergy fields (their defaults). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, null, null, null, null, null, null);
    }

    /** The settings without the packages field (no package). */
    public GauntletSettings(Integer deckSize, Integer offerSize, Boolean balanced, Proportions proportions,
                            Integer extraDeckPicks, Boolean picksPublic, Boolean synergy, Integer synergyWeight) {
        this(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, null, null, null, null);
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
        synergyAttributes = synergyAttributes == null || synergyAttributes;
        synergyWeight = synergyWeight == null ? DEFAULT_SYNERGY_WEIGHT : synergyWeight;
        if (synergyWeight < 1 || synergyWeight > 10) throw new IllegalArgumentException("Synergy weight must be 1 to 10");
        packages = packages != null && packages;
        bundles = bundles != null && bundles;
        bundleOdds = bundleOdds == null ? DEFAULT_BUNDLE_ODDS : bundleOdds;
        if (bundleOdds < 2 || bundleOdds > 20) throw new IllegalArgumentException("Bundle odds must be 1 in 2 to 1 in 20");
        starterFairness = starterFairness != null && starterFairness;
        unlocks = unlocks == null || unlocks;
        bestOf = bestOf == null ? DEFAULT_BEST_OF : bestOf;
        if (bestOf != 1 && bestOf != 3 && bestOf != 5) throw new IllegalArgumentException("Matches are best of 1, 3 or 5");
        for (Integer t : new Integer[] {starterTierMin, starterTierMax}) {
            if (t != null && (t < StarterChoice.MIN_TIER || t > StarterChoice.MAX_TIER)) {
                throw new IllegalArgumentException("Starter tiers are " + StarterChoice.MIN_TIER + " to " + StarterChoice.MAX_TIER);
            }
        }
        if (starterTierMin != null && starterTierMax != null && starterTierMin > starterTierMax) {
            throw new IllegalArgumentException("The lowest starter tier can't be above the highest");
        }
    }

    /** These settings with unlock rules off (YGO-73). */
    public GauntletSettings withoutUnlocks() {
        return new GauntletSettings(deckSize, offerSize, balanced, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages,
                bundles, bundleOdds, tierMix, synergyAttributes, starterFairness, starterTierMin, starterTierMax, starterOdds, false, bestOf);
    }

    /** These settings with offers of one kind each (balanced) or any kind; Pure random's switch (YGO-73). */
    public GauntletSettings withBalanced(boolean value) {
        return new GauntletSettings(deckSize, offerSize, value, proportions, extraDeckPicks, picksPublic, synergy, synergyWeight, packages,
                bundles, bundleOdds, tierMix, synergyAttributes, starterFairness, starterTierMin, starterTierMax, starterOdds, unlocks, bestOf);
    }

    /** Whether starters are limited to a range of tiers (YGO-72). */
    public boolean starterRange() { return starterTierMin != null || starterTierMax != null; }

    /** All defaults. */
    public static GauntletSettings defaults() {
        return new GauntletSettings(null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
