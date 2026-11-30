import { useEffect, useRef, useState } from "react";

// The rating pages' shared behaviour (YGO-46 cards, YGO-47 bundles): a queue of items to go
// through one at a time, keys 1-6 to rate and move on, ← back, → skip, and optimistic saves
// (the screen moves on at once; a failed save puts the item back and says so).
//
// The queue is a snapshot taken when the filters change (filterKey), not a live filter: an item
// you've just rated stays in it, so Back works, even though it no longer matches "not reviewed".

export interface Rateable {
  tier: number;
  reviewed: boolean;
  ratedBy: string | null;
  ratedAt: string | null;
}

export function useRatingQueue<T extends Rateable>({ items, keyOf, nameOf, matches, filterKey, save, cleared, remove, userName, onError, preload }: {
  items: T[] | null;
  keyOf: (t: T) => string;
  nameOf: (t: T) => string;
  /** Whether an item belongs in the queue, for the current filters. */
  matches: (t: T) => boolean;
  /** Changes whenever the filters do; the queue is rebuilt then. */
  filterKey: string;
  save: (t: T, tier: number) => Promise<T>;
  /** The item as it is once its stored rating is cleared. */
  cleared: (t: T) => T;
  remove: (t: T) => Promise<void>;
  userName: string;
  onError: (message: string) => void;
  /** Image URLs to warm for an item coming up. */
  preload: (t: T) => string[];
}) {
  const [byKey, setByKey] = useState<Map<string, T> | null>(null);
  useEffect(() => {
    if (items) setByKey(new Map(items.map((t) => [keyOf(t), t])));
  }, [items]);   // eslint-disable-line react-hooks/exhaustive-deps
  const ref = useRef(byKey);
  ref.current = byKey;
  const matchesRef = useRef(matches);
  matchesRef.current = matches;

  const [queue, setQueue] = useState<string[]>([]);
  const [pos, setPos] = useState(0);
  const loaded = byKey !== null;
  useEffect(() => {
    const all = ref.current;
    if (!all) return;
    setQueue([...all.values()].filter((t) => matchesRef.current(t)).map(keyOf));
    setPos(0);
  }, [loaded, filterKey]);   // eslint-disable-line react-hooks/exhaustive-deps

  const [recent, setRecent] = useState<string[]>([]);
  const current = byKey && pos < queue.length ? byKey.get(queue[pos]) ?? null : null;

  useEffect(() => {
    const all = ref.current;
    if (!all) return;
    for (const k of queue.slice(pos + 1, pos + 4)) {
      const t = all.get(k);
      if (t) for (const url of preload(t)) new Image().src = url;
    }
  }, [queue, pos]);   // eslint-disable-line react-hooks/exhaustive-deps

  const put = (t: T) => setByKey((m) => (m ? new Map(m).set(keyOf(t), t) : m));

  const rate = (tier: number) => {
    if (!current) return;
    const before = current;
    put({ ...before, tier, reviewed: true, ratedBy: userName, ratedAt: new Date().toISOString() });
    setRecent((r) => [keyOf(before), ...r.filter((k) => k !== keyOf(before))].slice(0, 12));
    setPos((p) => p + 1);
    save(before, tier).then(put).catch((e: Error) => {
      put(before);
      onError(`Couldn't save ${nameOf(before)}: ${e.message}`);
    });
  };

  const clear = async () => {
    if (!current) return;
    const t = current;
    try {
      await remove(t);
      put(cleared(t));
    } catch (e) {
      onError(`Couldn't clear ${nameOf(t)}: ${(e as Error).message}`);
    }
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey) return;
      if (e.target instanceof HTMLElement && e.target.closest("input, textarea, select")) return;
      const n = Number(e.key);
      if (n >= 1 && n <= 6) rate(n);
      else if (e.key === "ArrowLeft") setPos((p) => Math.max(0, p - 1));
      else if (e.key === "ArrowRight") setPos((p) => Math.min(queue.length, p + 1));
      else return;
      e.preventDefault();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  return { byKey, queue, pos, setPos, current, rate, clear, recent, put };
}
