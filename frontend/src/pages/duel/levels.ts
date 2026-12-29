import type { SoundName } from "./sound";

/**
 * How loud the duel's sounds are to each other (YGO-304). Not all alike: a phase tick or a card drawn happens all the
 * time and sits under a summon or a hit. Each sound has a tier, and each tier a loudness:
 * - `moment`: something happens to a card or the Life Points (a hit, a summon, a card breaking);
 * - `small`: the frequent ones (a draw, a Set, a flip, the attack's swing, a phase);
 * - `tune`: the stingers, under their own slider (a turn starting, an ace, the end of the duel).
 *
 * Loudness is the loudest 100 ms, K-weighted (as LUFS is, over a short window, which suits short sounds), at the
 * default volume (50). `npm run sound-levels` measures every sound against its tier and says what to change: a
 * recording's `gain` in recordings.ts, a made sound's level in MADE_LEVEL below. Two limits: no sound is raised more
 * than RAISE_AT_MOST_DB in one go, and the HELD ones aren't raised at all (lowering is still suggested): those Theo
 * turned down by ear, and those raised partway, so the next one is by ear too.
 */
export type Tier = "moment" | "small" | "tune";

export const TIER_LOUDNESS: Record<Tier, number> = { moment: -27, small: -35, tune: -29 };

/** The duel's sounds by tier (the draft room's rumble, shimmer, reveal and whoosh aren't levelled). */
export const TIER: Partial<Record<SoundName, Tier>> = {
  hit: "moment", summon: "moment", spell: "moment", trap: "moment", shatter: "moment", tribute: "moment",
  negate: "moment", damage: "moment", gain: "moment", land: "moment",
  draw: "small", set: "small", flip: "small", attack: "small", toGrave: "small", shuffle: "small", dice: "small",
  coin: "small", chain: "small", phase: "small", turn: "small",
  yourTurn: "tune", theirTurn: "tune", ace: "tune", victory: "tune", defeat: "tune",
};

export const RAISE_AT_MOST_DB = 6;

/** Not raised to their tier, and why. */
export const HELD: Partial<Record<SoundName, string>> = {
  land: "turned down by ear (YGO-248)", damage: "turned down by ear (YGO-248)", yourTurn: "turned down by ear (YGO-248)",
  ...Object.fromEntries(["trap", "tribute", "attack", "toGrave", "shuffle", "dice", "phase", "turn"]
    .map((s) => [s, "raised 6 dB, partway (YGO-304)"])),
};

/** The made sounds' levels (those without a recording), each a factor on the whole sound. */
export const MADE_LEVEL: Partial<Record<SoundName, number>> = { tribute: 1.9953, toGrave: 1.9953, chain: 0.9347, turn: 1.9953 };
