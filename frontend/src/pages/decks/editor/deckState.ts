import type { BanStatus } from "../../../api/client";
import type { DeckCard, DeckEntry, DeckRules, LimitWhy } from "../../../api/decks";

// The deck editor's list and every edit to it (YGO-129), as plain functions: no React here. The page keeps one of these
// lists in a reducer with an undo history (below), and autosaves the whole list after each change.
//
// An edit either returns the new list or refuses with a reason the page shows ("3 copies at most"). Refusals only cover
// what a deck can never hold while you build it (a 4th copy, a 61st Main Deck card, a Spell in the Extra Deck). Anything
// else that's wrong with a deck is a problem listed by `check`, and the deck still saves (docs/deck-editor-plan.md §3).

export type Section = "main" | "extra" | "side";
export const SECTIONS: Section[] = ["main", "extra", "side"];
export const SECTION_TITLE: Record<Section, string> = { main: "Main Deck", extra: "Extra Deck", side: "Side Deck" };

export type DeckList = Record<Section, DeckEntry[]>;

/** Section sizes and copies per card. The format will set these (YGO-130); these are today's TCG defaults. */
export interface Limits { main: [number, number]; extra: [number, number]; side: [number, number]; copies: number }
export const DEFAULT_LIMITS: Limits = { main: [40, 60], extra: [0, 15], side: [0, 15], copies: 3 };

export const entryKey = (e: { card: { cardId: number }; passcode: number }) => `${e.card.cardId}:${e.passcode}`;

export type Kind = 0 | 1 | 2;   // monsters, spells, traps: the order a section is shown in
export function kind(card: Pick<DeckCard, "cardType">): Kind {
  if (card.cardType.startsWith("Spell")) return 1;
  if (card.cardType.startsWith("Trap")) return 2;
  return 0;
}

/** Fusion, Synchro, Xyz and Link monsters (Pendulum ones included) live in the Extra Deck; the backend's rule too. */
export function isExtraDeck(card: Pick<DeckCard, "cardType">): boolean {
  const t = card.cardType;
  return t.includes("Fusion") || t.includes("Synchro") || t.includes("XYZ") || t.includes("Link");
}

/** Where a card goes when it's added "to the deck": Extra Deck monsters to the Extra Deck, anything else to the Main. */
export const home = (card: Pick<DeckCard, "cardType">): Section => (isExtraDeck(card) ? "extra" : "main");

export const sectionTotal = (entries: DeckEntry[]) => entries.reduce((s, e) => s + e.copies, 0);

/** Copies of a card across every section and artwork: what the 3-copy rule counts. */
export function copiesOf(list: DeckList, cardId: number): number {
  let n = 0;
  for (const s of SECTIONS) for (const e of list[s]) if (e.card.cardId === cardId) n += e.copies;
  return n;
}

/** Copies of a card per section, for "2 Main · 1 Side". */
export function placesOf(list: DeckList, cardId: number): Record<Section, number> {
  const out = { main: 0, extra: 0, side: 0 };
  for (const s of SECTIONS) for (const e of list[s]) if (e.card.cardId === cardId) out[s] += e.copies;
  return out;
}

export type Edit = { list: DeckList; section?: Section } | { refused: string };

const full = (s: Section, limits: Limits) => `The ${SECTION_TITLE[s]} is full (${limits[s][1]} cards)`;

/**
 * One copy of a card into a section. Main and Extra sort themselves out: an Extra Deck monster dropped on the Main Deck
 * goes to the Extra Deck. A new card goes at the end of its kind (monsters, spells, traps), so an unsorted deck stays
 * grouped. `section` in the result is where it went.
 */
export function add(list: DeckList, card: DeckCard, passcode: number, to: Section, limits = DEFAULT_LIMITS): Edit {
  const section: Section = to === "side" ? "side" : home(card);
  if (to === "extra" && section === "main") return { refused: "Only Fusion, Synchro, Xyz and Link monsters go in the Extra Deck" };
  if (copiesOf(list, card.cardId) >= limits.copies) return { refused: `${limits.copies} copies of a card at most` };
  if (sectionTotal(list[section]) >= limits[section][1]) return { refused: full(section, limits) };
  const entries = list[section];
  const at = entries.findIndex((e) => e.card.cardId === card.cardId && e.passcode === passcode);
  let next: DeckEntry[];
  if (at >= 0) {
    next = entries.map((e, i) => (i === at ? { ...e, copies: e.copies + 1 } : e));
  } else {
    const k = kind(card);
    let insert = entries.length;
    for (let i = entries.length - 1; i >= -1; i--) {
      if (i === -1 || kind(entries[i].card) <= k) { insert = i + 1; break; }
    }
    next = [...entries.slice(0, insert), { card, passcode, copies: 1 }, ...entries.slice(insert)];
  }
  return { list: { ...list, [section]: next }, section };
}

/** Takes `n` copies of an entry out of a section (all of them with Infinity). */
export function remove(list: DeckList, section: Section, key: string, n = 1): DeckList {
  return {
    ...list,
    [section]: list[section].flatMap((e) => {
      if (entryKey(e) !== key) return [e];
      return e.copies > n ? [{ ...e, copies: e.copies - n }] : [];
    }),
  };
}

/** Moves one copy between the deck and the Side Deck (the Side Deck's card goes back to Main or Extra). */
export function toggleSide(list: DeckList, section: Section, key: string, limits = DEFAULT_LIMITS): Edit {
  const e = list[section].find((x) => entryKey(x) === key);
  if (!e) return { list };
  return moveOne(list, section, key, section === "side" ? home(e.card) : "side", limits);
}

/** Moves one copy of an entry to another section (Main and Extra sort themselves out, as in `add`). */
export function moveOne(list: DeckList, from: Section, key: string, to: Section, limits = DEFAULT_LIMITS): Edit {
  const e = list[from].find((x) => entryKey(x) === key);
  if (!e) return { list };
  const target: Section = to === "side" ? "side" : home(e.card);
  if (target === from) return { list };
  if (to === "extra" && target === "main") return { refused: "Only Fusion, Synchro, Xyz and Link monsters go in the Extra Deck" };
  // Taking the copy out first means the copy limit can't refuse a move.
  return add(remove(list, from, key), e.card, e.passcode, target, { ...limits, copies: Infinity });
}

/**
 * Switches an entry, all its copies, to another artwork of its card (YGO-136), in place. When the section already has the
 * card in that artwork, the two entries become one, where the switched one was.
 */
export function setArt(list: DeckList, section: Section, key: string, passcode: number): DeckList {
  const e = list[section].find((x) => entryKey(x) === key);
  // Not checked against `card.passcodes`: a card added from a search carries only its first art there. The server checks
  // every art is its card's when the deck is saved.
  if (!e || e.passcode === passcode) return list;
  const target = entryKey({ card: e.card, passcode });
  const merged = list[section].find((x) => entryKey(x) === target);
  return {
    ...list,
    [section]: list[section].flatMap((x) => {
      if (entryKey(x) === target) return [];
      if (x === e) return [{ ...e, passcode, copies: e.copies + (merged?.copies ?? 0) }];
      return [x];
    }),
  };
}

/** Puts an entry before another in its section (at the end with null): your own order. */
export function reorder(list: DeckList, section: Section, key: string, beforeKey: string | null): DeckList {
  const entries = list[section];
  const moving = entries.find((e) => entryKey(e) === key);
  if (!moving || key === beforeKey) return list;
  const rest = entries.filter((e) => entryKey(e) !== key);
  const at = beforeKey === null ? rest.length : rest.findIndex((e) => entryKey(e) === beforeKey);
  return { ...list, [section]: [...rest.slice(0, at < 0 ? rest.length : at), moving, ...rest.slice(at < 0 ? rest.length : at)] };
}

/** Monsters, spells, traps; monsters by Level (or Rank, or Link rating), highest first; then by name. */
export function sorted(entries: DeckEntry[]): DeckEntry[] {
  const level = (c: DeckCard) => c.level ?? c.rank ?? c.linkRating ?? 0;
  return [...entries].sort((a, b) => kind(a.card) - kind(b.card) || level(b.card) - level(a.card)
    || a.card.name.localeCompare(b.card.name) || a.passcode - b.passcode);
}

export const sortAll = (list: DeckList): DeckList => ({ main: sorted(list.main), extra: sorted(list.extra), side: sorted(list.side) });

export function isSorted(entries: DeckEntry[]): boolean {
  const s = sorted(entries);
  return s.every((e, i) => e === entries[i]);
}

// ---- Checks ---------------------------------------------------------------------------------------------------------
// The same rules as the backend's DeckCheck (YGO-130), run here on every change so the list never waits on the server.

export type ProblemKind = "SIZE" | "COPIES" | "BAN_LIST" | "RELEASE" | "SECTION" | "POOL" | "OWNERSHIP";
export interface Problem { kind: ProblemKind; message: string; cardIds?: number[] }

/**
 * A ban list's statuses (cards not on it are unlimited) and a release cutoff ("YYYY-MM-DD"); either may be empty. Or a
 * league season's rules (YGO-133), which replace both: then `statuses` holds the season's list, for the badges only.
 */
export interface CheckRules { statuses: Map<number, BanStatus>; cutoff: string | null; season?: SeasonCheck | null }
export const NO_RULES: CheckRules = { statuses: new Map(), cutoff: null };

/**
 * A season's rules for the check (YGO-133, the backend's DeckCheck.SeasonRules): the valid cards are its pool, copies
 * come from `limits` (others: 3), and every card should be on your roster. `mine` null: you don't play in the season,
 * so ownership isn't checked. `others`: cards on other players' rosters, with their names.
 */
export interface SeasonCheck {
  name: string;
  pool: Set<number>;
  limits: Map<number, { max: number; why: LimitWhy }>;
  mine: Set<number> | null;
  others: Map<number, string>;
}

export function seasonCheck(r: DeckRules): SeasonCheck {
  const ids = <T,>(o: Record<string, T>) => new Map(Object.entries(o).map(([k, v]) => [Number(k), v]));
  return { name: r.season, pool: new Set(r.pool), limits: ids(r.limits), mine: r.player ? new Set(r.mine) : null, others: ids(r.others) };
}

/** Where a card stands in a season: on your roster, a free agent, on someone else's, or not in the pool at all. */
export type Holding = "mine" | "free" | "other" | "outside";
export function holding(season: SeasonCheck, cardId: number): Holding {
  if (!season.pool.has(cardId)) return "outside";
  if (season.mine?.has(cardId)) return "mine";
  return season.others.has(cardId) ? "other" : "free";
}

/** Copies a card may have: the season's limit, else the checked list's, else the format's. */
export function maxCopies(rules: CheckRules, cardId: number, limits: Limits): number {
  if (rules.season) return rules.season.limits.get(cardId)?.max ?? limits.copies;
  const status = rules.statuses.get(cardId);
  return status ? MAX_COPIES[status] : limits.copies;
}

export const MAX_COPIES: Record<BanStatus, number> = { FORBIDDEN: 0, LIMITED: 1, SEMI_LIMITED: 2 };

/** Whether a card was released in the TCG by the cutoff (never released: no). */
export const releasedBy = (card: Pick<DeckCard, "tcgDate">, cutoff: string | null) =>
  cutoff === null || (card.tcgDate !== null && card.tcgDate <= cutoff);

/** What's wrong with the list: advice shown under the deck, never a reason not to save. */
export function check(list: DeckList, limits = DEFAULT_LIMITS, rules: CheckRules = NO_RULES): Problem[] {
  const out: Problem[] = [];
  for (const s of SECTIONS) {
    const n = sectionTotal(list[s]);
    const [min, max] = limits[s];
    if (n < min) out.push({ kind: "SIZE", message: `The ${SECTION_TITLE[s]} has ${n} card${n === 1 ? "" : "s"}; it needs at least ${min}` });
    if (n > max) out.push({ kind: "SIZE", message: `The ${SECTION_TITLE[s]} has ${n} cards; it can have at most ${max}` });
  }
  const counts = new Map<number, { card: DeckCard; n: number }>();
  for (const s of SECTIONS) for (const e of list[s]) {
    const c = counts.get(e.card.cardId) ?? { card: e.card, n: 0 };
    c.n += e.copies;
    counts.set(e.card.cardId, c);
  }
  if (rules.season) seasonProblems(out, rules.season, counts);
  else for (const [cardId, { card, n }] of counts) {
    const status = rules.statuses.get(cardId);
    if (status === "FORBIDDEN") out.push({ kind: "BAN_LIST", message: `${card.name} is Forbidden`, cardIds: [cardId] });
    else if (status && n > MAX_COPIES[status]) {
      out.push({ kind: "BAN_LIST", message: `${n} copies of ${card.name}; it's ${status === "LIMITED" ? "Limited (1)" : "Semi-Limited (2)"}`, cardIds: [cardId] });
    } else if (n > limits.copies) out.push({ kind: "COPIES", message: `${n} copies of ${card.name}; at most ${limits.copies}`, cardIds: [cardId] });
  }
  if (rules.cutoff) {
    const late = [...counts.values()].filter(({ card }) => !releasedBy(card, rules.cutoff));
    if (late.length) {
      out.push({ kind: "RELEASE", message: `${late.map((c) => c.card.name).join(", ")} ${late.length === 1 ? "wasn't" : "weren't"} released in the TCG by ${rules.cutoff}`,
        cardIds: late.map((c) => c.card.cardId) });
    }
  }
  const wrongMain = list.main.filter((e) => isExtraDeck(e.card));
  if (wrongMain.length) out.push({ kind: "SECTION", message: `${names(wrongMain)} belong${wrongMain.length === 1 ? "s" : ""} in the Extra Deck`, cardIds: wrongMain.map((e) => e.card.cardId) });
  const wrongExtra = list.extra.filter((e) => !isExtraDeck(e.card));
  if (wrongExtra.length) out.push({ kind: "SECTION", message: `${names(wrongExtra)} can't be in the Extra Deck`, cardIds: wrongExtra.map((e) => e.card.cardId) });
  return out;
}

/** A season's copies, pool and ownership problems, in the deck's order (as the backend's DeckCheck words them). */
function seasonProblems(out: Problem[], season: SeasonCheck, counts: Map<number, { card: DeckCard; n: number }>) {
  for (const [cardId, { card, n }] of counts) {
    const limit = season.limits.get(cardId);
    if (!limit) { if (n > 3) out.push({ kind: "COPIES", message: `${n} copies of ${card.name}; at most 3`, cardIds: [cardId] }); continue; }
    switch (limit.why) {
      case "SOFT_BANNED": out.push({ kind: "BAN_LIST", message: `${card.name} is soft-banned in ${season.name}`, cardIds: [cardId] }); break;
      case "FORBIDDEN": out.push({ kind: "BAN_LIST", message: `${card.name} is Forbidden`, cardIds: [cardId] }); break;
      case "LIMITED": case "SEMI_LIMITED":
        if (n > limit.max) out.push({ kind: "BAN_LIST", message: `${n} copies of ${card.name}; it's ${limit.why === "LIMITED" ? "Limited (1)" : "Semi-Limited (2)"}`, cardIds: [cardId] });
        break;
      case "LEAGUE_LIMIT":
        if (n > limit.max) out.push({ kind: "COPIES", message: `${n} copies of ${card.name}; the league allows ${limit.max === 0 ? "none" : limit.max}`, cardIds: [cardId] });
        break;
    }
  }
  const nameOf = (ids: number[]) => ids.map((id) => counts.get(id)!.card.name).join(", ");
  const outside = [...counts.keys()].filter((id) => !season.pool.has(id));
  if (outside.length) out.push({ kind: "POOL", message: `${nameOf(outside)} ${outside.length === 1 ? "isn't" : "aren't"} in the ${season.name} pool`, cardIds: outside });
  if (!season.mine) return;
  const byOwner = new Map<string, number[]>();
  const free: number[] = [];
  for (const id of counts.keys()) {
    const h = holding(season, id);
    if (h === "other") byOwner.set(season.others.get(id)!, [...(byOwner.get(season.others.get(id)!) ?? []), id]);
    else if (h === "free") free.push(id);
  }
  for (const owner of [...byOwner.keys()].sort()) {
    const ids = byOwner.get(owner)!;
    out.push({ kind: "OWNERSHIP", message: `${nameOf(ids)} ${ids.length === 1 ? "is" : "are"} on ${owner}'s roster`, cardIds: ids });
  }
  if (free.length) {
    const one = free.length === 1;
    out.push({ kind: "OWNERSHIP", message: `Not on your roster: ${nameOf(free)} (free agent${one ? "" : "s"}: claim ${one ? "it" : "them"} to play ${one ? "it" : "them"} in league matches)`, cardIds: free });
  }
}

const names = (entries: DeckEntry[]) => [...new Set(entries.map((e) => e.card.name))].join(", ");

// ---- History --------------------------------------------------------------------------------------------------------

/** A value with its undo and redo stacks. `rev` counts changes (undo and redo included): autosave watches it. */
export interface History<T> { value: T; past: T[]; future: T[]; rev: number }

export type HistoryAction<T> = { type: "set"; value: T } | { type: "undo" } | { type: "redo" } | { type: "load"; value: T };

const MAX_UNDO = 300;

export function history<T>(state: History<T>, action: HistoryAction<T>): History<T> {
  switch (action.type) {
    case "set":
      if (action.value === state.value) return state;
      return { value: action.value, past: [...state.past, state.value].slice(-MAX_UNDO), future: [], rev: state.rev + 1 };
    case "undo": {
      const prev = state.past.at(-1);
      if (prev === undefined) return state;
      return { value: prev, past: state.past.slice(0, -1), future: [state.value, ...state.future], rev: state.rev + 1 };
    }
    case "redo": {
      const [next, ...rest] = state.future;
      if (next === undefined) return state;
      return { value: next, past: [...state.past, state.value], future: rest, rev: state.rev + 1 };
    }
    case "load":   // a fresh copy from the server: nothing to save, nothing to undo
      return { value: action.value, past: [], future: [], rev: 0 };
  }
}
