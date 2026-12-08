import { useEffect, useState } from "react";
import type { BanStatus } from "../../../api/client";
import { deckApi } from "../../../api/decks";

// A ban list's statuses by card id (YGO-130), fetched once per list per page load and shared, so switching "Check
// against" back and forth costs nothing after the first time. Null list: an empty map (nothing is restricted).

const cache = new Map<number, Promise<Map<number, BanStatus>>>();
const EMPTY = new Map<number, BanStatus>();

function load(listId: number): Promise<Map<number, BanStatus>> {
  let p = cache.get(listId);
  if (!p) {
    p = deckApi.banListRules(listId).then((r) => new Map(Object.entries(r.statuses).map(([id, s]) => [Number(id), s])));
    p.catch(() => cache.delete(listId));
    cache.set(listId, p);
  }
  return p;
}

export function useListStatuses(listId: number | null): Map<number, BanStatus> {
  const [statuses, setStatuses] = useState<{ id: number | null; map: Map<number, BanStatus> }>({ id: null, map: EMPTY });
  useEffect(() => {
    if (listId === null) return;
    let live = true;
    load(listId).then((map) => live && setStatuses({ id: listId, map }), () => {});
    return () => { live = false; };
  }, [listId]);
  return listId !== null && statuses.id === listId ? statuses.map : EMPTY;
}
