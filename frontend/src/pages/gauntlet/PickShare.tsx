import type { PickVsTier } from "../../api/client";

/**
 * A card's picks against its tier (YGO-219): how many times its share it's taken ("×1.8": nearly twice as often as its
 * tier would be in the same offers, which are mostly its tier-mates), with an arrow when that's far off.
 */
export default function PickShare({ v, why }: { v: PickVsTier | null; why?: string }) {
  if (!v) return <span className="muted" title={why}>–</span>;
  const label = `×${v.share.toFixed(1)}`;
  const expected = `Its tier would be taken ${Math.round(v.expectedPickRate * 100)}% of the time in the same offers`;
  if (!v.flag) return <span title={expected}>{label}</span>;
  return <span className={v.flag === "above" ? "trend up" : "trend down"}
               title={`${expected}: taken ${v.flag === "above" ? "far more" : "far less"} often than that`}>
    {label} {v.flag === "above" ? "↑" : "↓"}
  </span>;
}
