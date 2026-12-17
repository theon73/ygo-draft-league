import { apiGetText, onApiChange, requestKey } from "./client";

// The answers to GETs that pages show, kept in memory for the tab (YGO-214). Three things come out of it:
//
//   - Pages open with what they showed last time. Going back, or switching league tabs, no longer shows "Loading":
//     useApi shows the kept answer at once and asks the backend again in the background.
//   - Requests for the same path at the same time share one. Two components that need the league make one call.
//   - A request can start before the page that needs it exists (api/prefetch.ts). A league page used to make four
//     calls one after another (session, league, season, the tab's data); now they start together, and the page picks
//     up the answer, or the request still on its way, when it mounts.
//
// The kept answers belong to whoever is signed in: clearApiCache() runs when that changes (auth/session.tsx). After
// any change the site sends (POST, PUT, PATCH, DELETE), every kept answer is asked for again before it's next shown.
//
// Rules for pages, also in CLAUDE.md: never change an answer in place (copy it first; dev builds freeze answers, so
// it throws there), and reload() what a page shows after changing it. Tests: cache.test.ts (npm test).

interface Entry {
  text: string;     // the body as sent: a new answer with the same text keeps `data`, so pages see no change
  data: unknown;
  at: number;       // when it arrived (ms)
  /** Fetched ahead (prefetch) and not yet shown: a page opening it takes it as fresh, without asking again. */
  ahead: boolean;
  /** The changeEpoch it arrived in: from an earlier one, the site has changed something since. */
  epoch: number;
}

const MAX_ENTRIES = 200;
/** How long a fetched-ahead answer counts as the page's own fetch. Older, the page asks again. */
const AHEAD_FOR_MS = 15_000;

const entries = new Map<string, Entry>();
const inFlight = new Map<string, { seq: number; promise: Promise<unknown> }>();
let seq = 0;
/** The newest request whose answer was stored, by key: an older one that arrives later doesn't overwrite it. */
const storedSeq = new Map<string, number>();
/** Bumped by clearApiCache, so answers to requests made before it aren't stored. */
let generation = 0;
/** Bumped after every change sent to the backend: answers from before it are never used without asking again. */
let changeEpoch = 0;

onApiChange(markAllStale);

/** The kept answer for a path, if any. */
export function peek<T>(path: string): T | null {
  return (entries.get(requestKey(path))?.data as T | undefined) ?? null;
}

/**
 * The answer for a path. `fresh`: always ask the backend (a live update or a reload said it changed); otherwise share
 * a request already on its way. Resolves to the newest stored answer, which keeps its object when unchanged.
 */
export function fetchShared<T>(path: string, fresh = false, ahead = false): Promise<T> {
  const key = requestKey(path);
  const running = inFlight.get(key);
  if (running && !fresh) return running.promise as Promise<T>;
  const mine = ++seq;
  const gen = generation;
  const epoch = changeEpoch;
  const promise = apiGetText(path)
    .then((text) => {
      if (gen !== generation) return JSON.parse(text) as T;   // asked for the previous user
      if (mine > (storedSeq.get(key) ?? 0)) {
        storedSeq.set(key, mine);
        store(key, text, ahead && epoch === changeEpoch, epoch);
      }
      return entries.get(key)!.data as T;
    })
    .finally(() => {
      if (inFlight.get(key)?.seq === mine) inFlight.delete(key);
    });
  inFlight.set(key, { seq: mine, promise });
  return promise;
}

/**
 * Whether a page opening this path can skip its own request: the answer was fetched ahead for it moments ago
 * (prefetch) and is still fresh. Marks it as used, so later pages ask again.
 */
export function takeAhead(path: string): boolean {
  const e = entries.get(requestKey(path));
  if (!e?.ahead || Date.now() - e.at >= AHEAD_FOR_MS) return false;
  e.ahead = false;
  return true;
}

/** Starts fetching a path the next page will need, unless it's already kept or on its way. Never throws. */
export function prefetch<T = unknown>(path: string): Promise<T | null> {
  const key = requestKey(path);
  const running = inFlight.get(key);
  if (running) return (running.promise as Promise<T>).catch(() => null);
  const e = entries.get(key);
  if (e && e.epoch === changeEpoch && Date.now() - e.at < AHEAD_FOR_MS) return Promise.resolve(e.data as T);
  return fetchShared<T>(path, false, true).catch(() => null);
}

/**
 * Something changed on the backend (a change this tab sent): no kept answer is used again without asking, and requests
 * already on their way aren't shared any more (they may have been answered before the change).
 */
export function markAllStale() {
  changeEpoch++;
  inFlight.clear();
  for (const e of entries.values()) e.ahead = false;
}

/** Forgets everything: the signed-in user changed. */
export function clearApiCache() {
  generation++;
  entries.clear();
  inFlight.clear();
  storedSeq.clear();
}

function store(key: string, text: string, ahead: boolean, epoch: number) {
  const old = entries.get(key);
  entries.delete(key);   // re-inserted below: the Map's order is then oldest-used first
  const entry: Entry = old && old.text === text
    ? { ...old, at: Date.now(), ahead, epoch }
    : { text, data: freezeInDev(JSON.parse(text)), at: Date.now(), ahead, epoch };
  entries.set(key, entry);
  if (entries.size > MAX_ENTRIES) entries.delete(entries.keys().next().value!);
}

/**
 * Dev builds freeze every kept answer, all the way down: pages share them, so a page that sorted or edited one in place
 * would change what other pages show. Frozen, that mistake throws at once where it's made. Production skips it.
 */
function freezeInDev<T>(value: T): T {
  if (!import.meta.env.DEV) return value;
  const freeze = (v: unknown) => {
    if (v === null || typeof v !== "object" || Object.isFrozen(v)) return;
    Object.freeze(v);
    for (const child of Object.values(v)) freeze(child);
  };
  freeze(value);
  return value;
}
