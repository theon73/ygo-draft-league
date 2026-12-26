import { useEffect, useSyncExternalStore } from "react";

// Whether you're playing a duel on this page right now (YGO-260), so a challenge's pop-up waits until you're out of it
// instead of landing over the board, where a tap could hit it by mistake. A count, not a flag: a screen that mounts
// before the last one unmounts doesn't clear it early.

let playing = 0;
const listeners = new Set<() => void>();
const notify = () => listeners.forEach((l) => l());

/** While {@code on}, you count as being in a duel. */
export function usePlayingDuel(on: boolean) {
  useEffect(() => {
    if (!on) return;
    playing++;
    notify();
    return () => { playing--; notify(); };
  }, [on]);
}

/** True while you're playing a duel somewhere on the page. */
export function useInDuel(): boolean {
  return useSyncExternalStore(
    (l) => { listeners.add(l); return () => { listeners.delete(l); }; },
    () => playing > 0,
  );
}
