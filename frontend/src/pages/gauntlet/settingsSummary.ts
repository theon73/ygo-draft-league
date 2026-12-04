import type { GauntletSettings, TierMix } from "../../api/client";

/**
 * A Gauntlet's rules in short phrases (YGO-74), the same wherever they're shown: the pills on the Gauntlet page, the
 * invite page's sentence and saved presets' cards. Missing fields read as the backend does (GauntletSettings).
 */
export function ruleParts(s: GauntletSettings): string[] {
  const parts: string[] = [];
  parts.push(s.balanced
    ? `${s.deckSize} picks, one kind per offer (${s.proportions.monsters} / ${s.proportions.spells} / ${s.proportions.traps})`
    : `${s.deckSize} picks, any kind in any offer`);
  if (s.packages) {
    const range = s.starterTierMin != null || s.starterTierMax != null ? `, tiers ${s.starterTierMin ?? 1}–${s.starterTierMax ?? 6}` : "";
    parts.push(`starts with a package${s.starterFairness ? `, same tier for everyone${s.starterOdds ? " (custom odds)" : ""}` : ""}${range}`);
  } else {
    parts.push("no package");
  }
  parts.push(s.tierMix ? `card power tiers (${mixName(s.tierMix)})${topOffers(s.tierMix, s.deckSize)}` : "no card power tiers");
  if (s.unlocks === false) parts.push("no unlocks");
  if (s.bundles) parts.push(`bundles about 1 offer in ${s.bundleOdds}`);
  parts.push(s.synergy ? `synergy ×${s.synergyWeight}` : "no synergy");
  parts.push(s.picksPublic ? "picks public" : "picks private until the end");
  parts.push(`matches best of ${s.bestOf ?? 3}`);
  return parts;
}

/** The parts as one sentence, for running text. */
export function rulesSentence(s: GauntletSettings): string {
  const text = ruleParts(s).join("; ");
  return text.charAt(0).toUpperCase() + text.slice(1) + ".";
}

/** The New Gauntlet page's name for a card power mix: Balanced, High power, or Custom. */
export function mixName(m: TierMix): string {
  const top = m.weight4 == null || (m.weight4 === 6 && m.weight5 === 3 && m.weight6 === 2);
  if (top && m.filler === 5 && m.playable === 45 && m.strong === 40 && m.premium === 10) return "Balanced";
  if (top && m.filler === 5 && m.playable === 30 && m.strong === 45 && m.premium === 20) return "High power";
  return "Custom";
}

/** ", a top offer at picks 10, 20 and 30", or "" when there's none guaranteed. */
function topOffers(m: TierMix, deckSize: number): string {
  if (!m.premiumEvery) return "";
  if (m.premiumTimes == null) return `, a top offer every ${m.premiumEvery} picks`;
  const picks = Array.from({ length: m.premiumTimes }, (_, i) => (i + 1) * m.premiumEvery).filter((p) => p <= deckSize);
  if (picks.length === 0) return "";
  const list = picks.length === 1 ? `${picks[0]}` : `${picks.slice(0, -1).join(", ")} and ${picks[picks.length - 1]}`;
  return `, a top offer at pick${picks.length === 1 ? "" : "s"} ${list}`;
}
