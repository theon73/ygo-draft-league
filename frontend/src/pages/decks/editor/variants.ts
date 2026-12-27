import type { DeckCard, DeckEntry } from "../../../api/decks";
import { entryKey, isSorted, kind, SECTIONS, sorted, type DeckList, type Section } from "./deckState";

// Deck variants (YGO-131, docs/deck-editor-plan.md decisions 1 and 10-12): a variant is the base plus changes. These are
// the backend's rules (deck.DeckVariants) in the browser, so switching tabs and editing a variant never wait on the
// server, plus the other direction: an edited list back into changes.

/** Copies of a card (in one artwork) added to a section, or taken out (negative). */
export interface Change { section: Section; card: DeckCard; passcode: number; copies: number }

export interface Variant { id: string; name: string; changes: Change[] }

/** The whole deck as the editor holds it: the base's list and each variant's changes. Undo and autosave work on this. */
export interface DeckState { base: DeckList; variants: Variant[] }

const sectionKey = (section: Section, e: { card: { cardId: number }; passcode: number }) => `${section}:${entryKey(e)}`;

/**
 * The variant's list: the base's entries in the base's order with each change applied (an entry taken down to nothing
 * goes), then added cards the base doesn't have, each at the end of its kind, in the order they were added. A section
 * the base keeps in the Sort order is shown in that order, added cards in their places too (YGO-268: Sort on a
 * variant sorts the base).
 */
export function resolve(base: DeckList, changes: Change[]): DeckList {
  const delta = new Map<string, number>();
  for (const c of changes) delta.set(sectionKey(c.section, c), (delta.get(sectionKey(c.section, c)) ?? 0) + c.copies);
  const out = { main: [], extra: [], side: [] } as DeckList;
  for (const s of SECTIONS) {
    const inBase = new Set(base[s].map((e) => entryKey(e)));
    const list: DeckEntry[] = [];
    for (const e of base[s]) {
      const n = e.copies + (delta.get(sectionKey(s, e)) ?? 0);
      if (n > 0) list.push(n === e.copies ? e : { ...e, copies: n });
    }
    for (const c of changes) {
      if (c.section !== s || c.copies <= 0 || inBase.has(entryKey(c))) continue;
      let at = list.length;
      for (let i = list.length - 1; i >= -1; i--) {
        if (i === -1 || kind(list[i].card) <= kind(c.card)) { at = i + 1; break; }
      }
      list.splice(at, 0, { card: c.card, passcode: c.passcode, copies: c.copies });
    }
    out[s] = isSorted(base[s]) ? sorted(list) : list;
  }
  return out;
}

/** A change that takes out more copies than the base has (decision 10: kept and flagged, not dropped). */
export function isStale(change: Change, base: DeckList): boolean {
  if (change.copies >= 0) return false;
  const have = base[change.section].find((e) => entryKey(e) === entryKey(change))?.copies ?? 0;
  return have + change.copies < 0;
}

/**
 * The changes that turn `base` into `list`, keeping `old`'s order and keeping a stale removal: if the variant took out
 * more than the base has and the list still has none, the old change stays as it was rather than shrinking to fit.
 */
export function diff(base: DeckList, list: DeckList, old: Change[]): Change[] {
  const out: Change[] = [];
  for (const s of SECTIONS) {
    const b = new Map(base[s].map((e) => [entryKey(e), e]));
    const r = new Map(list[s].map((e) => [entryKey(e), e]));
    const o = new Map(old.filter((c) => c.section === s).map((c) => [entryKey(c), c]));
    const keys = [...new Set([...o.keys(), ...r.keys(), ...b.keys()])];
    for (const key of keys) {
      const bc = b.get(key)?.copies ?? 0;
      const rc = r.get(key)?.copies ?? 0;
      const oc = o.get(key)?.copies ?? 0;
      let d = rc - bc;
      if (rc === 0 && oc < 0 && bc + oc <= 0) d = oc;
      if (d === 0) continue;
      const from = r.get(key) ?? b.get(key) ?? o.get(key)!;
      out.push({ section: s, card: from.card, passcode: from.passcode, copies: d });
    }
  }
  return out;
}

/** The list a tab shows: the base, or a variant's resolved list. */
export function listFor(state: DeckState, variantId: string | null): DeckList {
  const v = variantId ? state.variants.find((x) => x.id === variantId) : undefined;
  return v ? resolve(state.base, v.changes) : state.base;
}

/** The deck with a tab's list replaced: the base itself, or the variant's changes worked out again. */
export function withList(state: DeckState, variantId: string | null, list: DeckList): DeckState {
  const v = variantId ? state.variants.find((x) => x.id === variantId) : undefined;
  if (!v) return { ...state, base: list };
  return { ...state, variants: state.variants.map((x) => (x === v ? { ...x, changes: diff(state.base, list, x.changes) } : x)) };
}

/** Moves one change into the base (the base gains or loses those copies) and out of the variant. */
export function applyToBase(state: DeckState, variantId: string, change: Change): DeckState {
  const s = change.section;
  const key = entryKey(change);
  const entries = state.base[s];
  const at = entries.findIndex((e) => entryKey(e) === key);
  let next: DeckEntry[];
  if (at >= 0) {
    const n = entries[at].copies + change.copies;
    next = n > 0 ? entries.map((e, i) => (i === at ? { ...e, copies: n } : e)) : entries.filter((_, i) => i !== at);
  } else if (change.copies > 0) {
    next = resolve({ ...state.base, [s]: entries }, [change])[s];
  } else {
    next = entries;
  }
  const base = { ...state.base, [s]: next };
  return {
    base,
    variants: state.variants.map((v) => (v.id === variantId
      ? { ...v, changes: v.changes.filter((c) => !(c.section === s && entryKey(c) === key)) } : v)),
  };
}

export function dropChange(state: DeckState, variantId: string, change: Change): DeckState {
  return {
    ...state,
    variants: state.variants.map((v) => (v.id === variantId
      ? { ...v, changes: v.changes.filter((c) => !(c.section === change.section && entryKey(c) === entryKey(change))) } : v)),
  };
}
