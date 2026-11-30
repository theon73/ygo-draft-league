// Card value tiers (YGO-44), shown as coloured borders like rarity. Rated within each kind of card.
// Shared by the draft (GauntletPage) and the rating page (RatingsPage).
export const TIER_LABEL: Record<number, string> = {
  6: "Forbidden in this format", 5: "Limited in this format", 4: "Semi-Limited in this format",
  3: "Strong", 2: "Playable", 1: "Filler",
};

/** Short names, for the rating buttons. */
export const TIER_SHORT: Record<number, string> = {
  6: "Forbidden", 5: "Limited", 4: "Semi-Limited", 3: "Strong", 2: "Playable", 1: "Filler",
};

export const tierClass = (tier?: number | null) => (tier ? ` tier-${tier}` : "");

export function TierLegend() {
  return (
    <span className="tier-legend">
      {[6, 5, 4, 3, 2, 1].map((t) => <span key={t}><span className={`tier-dot tier-${t}`} />{t} {TIER_LABEL[t]}</span>)}
    </span>
  );
}
