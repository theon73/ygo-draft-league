import type { DeckCard, DeckEntry } from "../../../api/decks";
import { kind } from "./deckState";

// Deck stats and test hands (YGO-134), as plain functions: what the Stats panel under the deck shows. No React here.

/** One row of a count: a label and how many copies. */
export type Count = [label: string, n: number];

const copiesIn = (entries: DeckEntry[]) => entries.reduce((s, e) => s + e.copies, 0);

/** Counts by label, most first (ties by label), copies counted. */
export function tally(entries: DeckEntry[], label: (c: DeckCard) => string): Count[] {
  const m = new Map<string, number>();
  for (const e of entries) m.set(label(e.card), (m.get(label(e.card)) ?? 0) + e.copies);
  return [...m.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
}

/** A monster's frame as a word: "Effect", "Normal", "Ritual", "Fusion"; Pendulum ones say so ("Effect Pendulum"). */
export function monsterKind(card: Pick<DeckCard, "frameType">): string {
  const [base, pendulum] = card.frameType.split("_");
  const word = base === "xyz" ? "Xyz" : base.charAt(0).toUpperCase() + base.slice(1);
  return pendulum ? `${word} Pendulum` : word;
}

/** Monsters, spells and traps in a section, each split by sort (Effect / Normal; Quick-Play / Continuous; Counter...). */
export interface KindCounts { monsters: number; spells: number; traps: number; monsterKinds: Count[]; spellKinds: Count[]; trapKinds: Count[] }

export function kindCounts(entries: DeckEntry[]): KindCounts {
  const of = (k: 0 | 1 | 2) => entries.filter((e) => kind(e.card) === k);
  const [m, s, t] = [of(0), of(1), of(2)];
  return {
    monsters: copiesIn(m), spells: copiesIn(s), traps: copiesIn(t),
    monsterKinds: tally(m, monsterKind),
    spellKinds: tally(s, (c) => c.race),   // the catalog keeps a spell's or trap's sort in `race`
    trapKinds: tally(t, (c) => c.race),
  };
}

/**
 * Main Deck monsters by Level, 1 to the highest held (gaps kept, so the curve reads as one), and how many need no
 * Tribute (Level 4 or lower), one (5-6) or two (7+). Monsters without a Level aren't counted.
 */
export interface LevelCurve { levels: { level: number; n: number }[]; noTribute: number; oneTribute: number; twoTributes: number }

export function levelCurve(entries: DeckEntry[]): LevelCurve {
  const byLevel = new Map<number, number>();
  for (const e of entries) {
    if (kind(e.card) !== 0 || e.card.level === null) continue;
    byLevel.set(e.card.level, (byLevel.get(e.card.level) ?? 0) + e.copies);
  }
  const top = Math.max(0, ...byLevel.keys());
  const levels = Array.from({ length: top }, (_, i) => ({ level: i + 1, n: byLevel.get(i + 1) ?? 0 }));
  const sum = (from: number, to: number) => levels.filter((l) => l.level >= from && l.level <= to).reduce((s, l) => s + l.n, 0);
  return { levels, noTribute: sum(0, 4), oneTribute: sum(5, 6), twoTributes: sum(7, 99) };
}

/**
 * The chance of at least one of `hits` cards among the first `seen` of a shuffled deck of `deck` cards (hypergeometric):
 * 1 − C(deck − hits, seen) / C(deck, seen), worked out as a product so it never overflows. "At least one Des Frog in 5
 * cards" from 3 in 40 is 0.338.
 */
export function chanceOfAtLeastOne(deck: number, hits: number, seen: number): number {
  if (hits <= 0 || seen <= 0 || deck <= 0) return 0;
  if (hits >= deck || seen > deck - hits) return 1;
  let none = 1;
  for (let i = 0; i < seen; i++) none *= (deck - hits - i) / (deck - i);
  return 1 - none;
}

/** "33.8%"; "100%" and "0%" when it's certain, "<0.1%" when it's tiny but possible. */
export function percent(p: number): string {
  if (p >= 1) return "100%";
  if (p <= 0) return "0%";
  if (p < 0.001) return "<0.1%";
  return `${(p * 100).toFixed(1)}%`;
}

/** The Main Deck by card (arts together), most copies first: the rows of the odds table. */
export function cardsByCopies(entries: DeckEntry[]): { card: DeckCard; passcode: number; copies: number }[] {
  const m = new Map<number, { card: DeckCard; passcode: number; copies: number }>();
  for (const e of entries) {
    const c = m.get(e.card.cardId) ?? { card: e.card, passcode: e.passcode, copies: 0 };
    c.copies += e.copies;
    m.set(e.card.cardId, c);
  }
  return [...m.values()].sort((a, b) => b.copies - a.copies || kind(a.card) - kind(b.card) || a.card.name.localeCompare(b.card.name));
}

/** Every copy in the Main Deck as its own card, in deck order: what a test hand shuffles. */
export const copiesOf = (entries: DeckEntry[]): DeckEntry[] => entries.flatMap((e) => Array.from({ length: e.copies }, () => ({ ...e, copies: 1 })));

/** A shuffled copy (Fisher-Yates); `random` is replaceable for tests. */
export function shuffled<T>(items: T[], random: () => number = Math.random): T[] {
  const out = [...items];
  for (let i = out.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}
