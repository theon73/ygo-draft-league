// Offer odds (YGO-55): how often one card of each tier is offered, by kind, under the default power-tier settings.
// Mirrors the draft (GauntletService / OfferGenerator) closely enough to compare tiers, not to the decimal:
// - each offer is one kind (a balanced Gauntlet), 3 cards, from one tier group;
// - a top offer (tiers 4-6) comes every `topEvery` picks for certain, up to `topTimes` times, otherwise the group is drawn by the odds;
// - inside a top offer tiers 4-6 are one pool and each card is drawn by its tier's weight (YGO-56);
// - a card's chance is its group's chance times its share of the group's places (in a top offer, its share of the weight).
// Ignores bundles taking a place, the opening package, copy limits, synergy weighting and unlocked cards.

export interface OddsDefaults {
  filler: number; playable: number; strong: number; top: number; // % of offers not forced top
  topEvery: number; // a top offer for certain every N picks (0: never)
  topTimes: number; // at most this many of them a draft
  deckSize: number;
  weights: [number, number, number]; // per-card weight of tiers 4, 5, 6 inside a top offer
  offerSize: number;
  offers: Record<string, number>; // offers of each kind in a draft
}

/** The draft's defaults (GauntletSettings.TierMix.BALANCED; 40 cards: 22 monsters, 10 spells, 8 traps). */
export const DEFAULT_ODDS: OddsDefaults = {
  filler: 5, playable: 45, strong: 40, top: 10, topEvery: 10, topTimes: 3, deckSize: 40, weights: [6, 3, 2], offerSize: 3,
  offers: { Monster: 22, Spell: 10, Trap: 8 },
};

export interface TierOdds { cards: number; perOffer: number; perDraft: number }

/** By kind, then tier (1-6): how many cards can be offered loose, and one card's chance per offer of its kind and per draft. */
export function offerOdds(counts: Record<string, Record<number, number>>, d: OddsDefaults = DEFAULT_ODDS): Record<string, Record<number, TierOdds>> {
  // The share of offers that are guaranteed top ones (3 of 40 by default).
  const forced = d.topEvery > 0 ? Math.min(d.topTimes, Math.floor(d.deckSize / d.topEvery)) / d.deckSize : 0;
  const topChance = forced + (1 - forced) * (d.top / 100);
  const groupChance: Record<number, number> = {
    1: (1 - forced) * (d.filler / 100), 2: (1 - forced) * (d.playable / 100), 3: (1 - forced) * (d.strong / 100),
  };
  const out: Record<string, Record<number, TierOdds>> = {};
  for (const [kind, byTier] of Object.entries(counts)) {
    const n = (t: number) => byTier[t] ?? 0;
    const topCards = n(4) + n(5) + n(6);
    // The top pool's total weight; when it's all 0, its cards come evenly.
    const totalWeight = [4, 5, 6].reduce((s, t) => s + n(t) * d.weights[t - 4], 0);
    const weightOf = (t: number) => (totalWeight > 0 ? d.weights[t - 4] / totalWeight : 1 / topCards);
    const offers = d.offers[kind] ?? 0;
    out[kind] = {};
    for (let t = 1; t <= 6; t++) {
      let p = 0;
      if (n(t) > 0) {
        if (t <= 3) p = groupChance[t] * Math.min(1, d.offerSize / n(t));
        else if (topCards <= d.offerSize) p = topChance;
        else p = topChance * Math.min(1, d.offerSize * weightOf(t));
      }
      out[kind][t] = { cards: n(t), perOffer: p, perDraft: 1 - Math.pow(1 - p, offers) };
    }
  }
  return out;
}

export const pct = (p: number) => (p === 0 ? "–" : p < 0.001 ? "<0.1%" : p < 0.1 ? `${(p * 100).toFixed(p < 0.01 ? 2 : 1)}%` : `${Math.round(p * 100)}%`);
