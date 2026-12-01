import { useState } from "react";

// Card value tiers (YGO-44), shown as coloured borders like rarity. Rated within each kind of card.
// Shared by the draft (GauntletPage) and the rating page (RatingsPage).
// Tiers 4-6 were seeded from the March 2008 list's Semi-Limited / Limited / Forbidden; since Gauntlet has no
// ban list (YGO-53) they're plain power: Elite, Premium, Broken.
export const TIER_LABEL: Record<number, string> = {
  6: "Broken", 5: "Premium", 4: "Elite", 3: "Strong", 2: "Playable", 1: "Filler",
};

/** Short names, for the rating buttons. */
export const TIER_SHORT: Record<number, string> = {
  6: "Broken", 5: "Premium", 4: "Elite", 3: "Strong", 2: "Playable", 1: "Filler",
};

export const tierClass = (tier?: number | null) => (tier ? ` tier-${tier}` : "");

export function TierLegend() {
  return (
    <span className="tier-legend">
      {[6, 5, 4, 3, 2, 1].map((t) => <span key={t}><span className={`tier-dot tier-${t}`} />{t} {TIER_LABEL[t]}</span>)}
    </span>
  );
}

/**
 * A segmented bar of how a group's items split across tiers (YGO-48), 1 on the left to 6 on the right, each
 * segment as wide as its share. Hovering (or tapping) a segment shows its exact count and percentage below.
 */
export function TierMixBar({ tiers }: { tiers: number[] }) {
  const [hover, setHover] = useState<number | null>(null);
  const total = tiers.length;
  if (total === 0) return null;
  const counts = [1, 2, 3, 4, 5, 6].map((t) => ({ t, n: tiers.filter((x) => x === t).length })).filter((c) => c.n > 0);
  const pct = (n: number) => `${((n / total) * 100).toFixed(1)}%`;
  const describe = (t: number, n: number) => `${t} ${TIER_SHORT[t]}: ${n} (${pct(n)})`;
  const shown = counts.find((c) => c.t === hover);
  return (
    <div className="tier-mix" onMouseLeave={() => setHover(null)}>
      <div className="tier-mix-bar" role="img" aria-label={`Tiers: ${counts.map((c) => describe(c.t, c.n)).join(", ")}`}>
        {counts.map((c) => (
          <span key={c.t} className={`tier-${c.t}${hover === c.t ? " on" : ""}`} style={{ flexGrow: c.n }}
                title={describe(c.t, c.n)} onMouseEnter={() => setHover(c.t)} onClick={() => setHover(c.t)} />
        ))}
      </div>
      <div className="stat-sub tier-mix-label">{shown ? describe(shown.t, shown.n) : "Tier mix (hover for %)"}</div>
    </div>
  );
}
