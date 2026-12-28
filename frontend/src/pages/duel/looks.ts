import { useCallback, useEffect, useMemo, useState } from "react";
import { cosmeticsApi, type DuelLooks } from "../../api/cosmetics";
import type { Looks } from "../../components/Look";
import { type OthersUploads, type Seated, seenLooks } from "./seenLooks";

// A duel's sleeves and mats (YGO-279, docs/cosmetics.md), as this viewer sees them. Everyone sees players' uploads
// unless they've turned that off (the duel's Settings: "standard look only") or reported that upload: a report hides it
// for the reporter at once, on this browser, before any site admin looks at it.

const OTHERS_KEY = "ygo.duel.othersUploads";
const HIDDEN_KEY = "ygo.duel.hiddenUploads";

export type { OthersUploads };

function readOthers(): OthersUploads {
  try { return localStorage.getItem(OTHERS_KEY) === "standard" ? "standard" : "show"; } catch { return "show"; }
}

function readHidden(): string[] {
  try {
    const stored = JSON.parse(localStorage.getItem(HIDDEN_KEY) ?? "[]");
    return Array.isArray(stored) ? stored.filter((k): k is string => typeof k === "string") : [];
  } catch {
    return [];
  }
}

/** The Settings tab's switch: show other players' uploads, or the standard look in their place. */
export function useOthersUploadsSetting(): [OthersUploads, (v: OthersUploads) => void] {
  const [value, setValue] = useState(readOthers);
  const set = useCallback((v: OthersUploads) => {
    setValue(v);
    try { localStorage.setItem(OTHERS_KEY, v); } catch { /* fine: not remembered */ }
  }, []);
  return [value, set];
}

/**
 * `at`: where the viewer sits (seenLooks). `ownSeat`: the viewer's own seat (a player, a replay of their duel), whose
 * uploads always show; none for a spectator. Seats are the engine's, as the board's.
 */
export function useDuelLooks(duelId: string, at: Seated, ownSeat: number | null, others: OthersUploads) {
  const [raw, setRaw] = useState<DuelLooks>({});
  const [hidden, setHidden] = useState(readHidden);

  useEffect(() => {
    let live = true;
    // Looks are decoration: a failure leaves the standard look, and the duel goes on.
    cosmeticsApi.duel(duelId).then((l) => live && setRaw(l), () => {});
    return () => { live = false; };
  }, [duelId]);

  const { player, seat } = at;
  const looks: Looks = useMemo(() => ({ seats: seenLooks(raw, { player, seat }, ownSeat, others, hidden), me: seat }),
    [raw, player, seat, ownSeat, others, hidden]);

  /** The other seats' uploads you can report: the key and whether it's their sleeve or mat. */
  const reportable = useMemo(() => {
    const keys: { seat: number; key: string; what: string }[] = [];
    for (const s of [0, 1] as const) {
      if (s === ownSeat) continue;
      const l = looks.seats[s];
      if (l?.sleeve?.kind === "upload" && l.sleeve.key) keys.push({ seat: s, key: l.sleeve.key, what: "sleeve" });
      if (l?.mat?.kind === "upload" && l.mat.key) keys.push({ seat: s, key: l.mat.key, what: "mat" });
    }
    return keys;
  }, [looks, ownSeat]);

  /** Reports an upload and hides it here at once (the report itself may fail: it stays hidden). */
  const report = useCallback(async (key: string) => {
    const next = [...new Set([...readHidden(), key])].slice(-200);
    try { localStorage.setItem(HIDDEN_KEY, JSON.stringify(next)); } catch { /* fine: hidden till the page closes */ }
    setHidden(next);
    await cosmeticsApi.report(key);
  }, []);

  return { looks, reportable, report };
}
