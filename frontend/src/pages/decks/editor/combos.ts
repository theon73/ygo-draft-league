// Combo odds (YGO-135): how often a deck sees each of its combos in the first 5 to 10 cards, by simulation. Plain
// functions, no React: the Stats panel's Combos tab runs `simulate` in a Web Worker (comboWorker.ts) so a big run never
// freezes the editor.
//
// A combo is a few slots, each filled by any one of its cards; one card fills one slot, so two Manju fill two slots.
// Extra slots are optional: "with an extra" is the combo plus at least one of them. Marked draw cards (Pot of Greed:
// draws 2; Graceful Charity: draws 3, discards 2) are played as soon as they're seen, chaining, and their discards go to
// the cards the combo needs least. A draw card that needs something (Trade-In: a Level 8 monster to discard) is played
// only while the hand holds one of those cards, and uses one up (after drawing, for cards like Common Charity). Cards marked as using your Normal Summon (Senju, Manju)
// fill at most one slot of a combo between them, extras included: a combo is one turn, and you get one Normal Summon. Costs, timing and once-per-turn limits are ignored, so with draw cards the numbers
// are an upper bound.

import type { Combo, ComboSlot, DrawMark, LevelCost } from "../../../api/decks";

/** One combo's chances, by cards seen (SEEN order): of the combo, and of the combo with an extra (null: no extras). */
export interface ComboOdds { hit: number[]; withExtra: number[] | null }

export const SEEN = [5, 6, 7, 8, 9, 10];
export const SHUFFLES = 100_000;

/** A small, seedable random number generator (mulberry32), so the same deck always shows the same numbers. */
export function seeded(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * The Main Deck's copies as card ids, and the combos and draw cards to try on it. Cards are worked with as small
 * numbers: 0 for every card nothing names, 1.. for the rest, so a hand is a short array of counts.
 */
/** A combo, ready to search: its slots as numbers, and the deck-wide marks the search needs. */
interface PreparedCombo {
  required: number[][]; extras: number[][]; inCombo: Uint8Array;
  ns: Uint8Array;              // per number: 1 when it uses the Normal Summon
  level: Int32Array;           // per number: a monster's Level, what it's worth as a tribute (0: can't be one)
  cost: Int32Array;            // per number: Levels it tributes from hand or field to fill a slot (End of the World: 8)
}

interface Prepared {
  deck: Int32Array;            // one entry per copy: its card's number
  size: number;                // how many numbers (0 included)
  draws: Int32Array;           // per number: cards it draws (0: not a draw card)
  discards: Int32Array;        // per number: cards it then discards
  needs: number[][];           // per number: the cards it needs one of to be played (empty: none)
  after: Uint8Array;           // per number: 1 when the need is paid after drawing (Common Charity), so a drawn card can pay
  all: number[];               // every number, for discards from the whole hand
  combos: PreparedCombo[];
}

/** A Main Deck card for the simulation: `level` only matters for tributes (a spell or trap has none). */
export interface SimCard { cardId: number; copies: number; level?: number | null }

function prepare(main: SimCard[], combos: Combo[], marks: DrawMark[], normalSummons: number[], levelCosts: LevelCost[]): Prepared {
  const index = new Map<number, number>();
  const number = (id: number) => {
    let n = index.get(id);
    if (n === undefined) { n = index.size + 1; index.set(id, n); }
    return n;
  };
  const marked = marks.filter((m) => m.draws > 0);
  marked.forEach((m) => { number(m.cardId); (m.needs ?? []).forEach(number); });
  combos.forEach((c) => c.slots.forEach((s) => s.cardIds.forEach(number)));
  const costs = levelCosts.filter((c) => c.levels > 0);
  // With Level costs, any card can be a tribute, so every card gets its own number (and its Level).
  if (costs.length) main.forEach((e) => number(e.cardId));
  const size = index.size + 1;
  const draws = new Int32Array(size), discards = new Int32Array(size), after = new Uint8Array(size);
  const needs: number[][] = Array.from({ length: size }, () => []);
  for (const m of marked) {
    const n = number(m.cardId);
    draws[n] = m.draws; discards[n] = m.discards; needs[n] = (m.needs ?? []).map(number); after[n] = m.needsAfterDraw ? 1 : 0;
  }
  const ns = new Uint8Array(size);
  for (const id of normalSummons) { const n = index.get(id); if (n !== undefined) ns[n] = 1; }   // only cards something else names matter
  const level = new Int32Array(size), cost = new Int32Array(size);
  for (const e of main) { const n = index.get(e.cardId); if (n !== undefined) level[n] = e.level ?? 0; }
  for (const c of costs) { const n = index.get(c.cardId); if (n !== undefined) cost[n] = c.levels; }
  const deck: number[] = [];
  for (const e of main) for (let i = 0; i < e.copies; i++) deck.push(index.get(e.cardId) ?? 0);
  return {
    deck: Int32Array.from(deck), size, draws, discards, needs, after, all: Array.from({ length: size }, (_, n) => n),
    combos: combos.map((c) => {
      const slot = (s: ComboSlot) => s.cardIds.map((id) => index.get(id)!);
      const inCombo = new Uint8Array(size);
      c.slots.forEach((s) => s.cardIds.forEach((id) => { inCombo[index.get(id)!] = 1; }));
      return { required: c.slots.filter((s) => !s.extra).map(slot), extras: c.slots.filter((s) => s.extra).map(slot), inCombo, ns, level, cost };
    }),
  };
}

/**
 * The most of `slots` that `hand` (counts by number) can fill, one card per slot, with `marks` (the combo's, optional):
 * at most one card that uses the Normal Summon, and every Level cost of the cards used paid by tributes from what's left
 * in hand plus that one summoned monster on the field (nothing else is counted on the field: pessimistic, Theo
 * 2026-12-08). A small search, since a combo has a handful of slots; stops early once every slot is filled.
 */
export function filled(slots: number[][], hand: Int32Array, marks?: Pick<PreparedCombo, "ns" | "level" | "cost">): number {
  let best = 0;
  const go = (i: number, got: number, summoned: number, owed: number) => {   // summoned: the summoned card's number, or -1
    if (got + (slots.length - i) <= best) return;
    if (i === slots.length) {
      if (owed > 0 && tributes(hand, marks!.level, summoned) < owed) return;   // can't pay: try leaving a slot empty
      best = got;
      return;
    }
    for (const n of slots[i]) {
      const summon = !!marks && marks.ns[n] === 1;
      if (hand[n] > 0 && !(summon && summoned >= 0)) {
        hand[n]--;
        go(i + 1, got + 1, summon ? n : summoned, owed + (marks ? marks.cost[n] : 0));
        hand[n]++;
        if (best === slots.length) return;
      }
    }
    go(i + 1, got, summoned, owed);   // leave this slot empty
  };
  go(0, 0, -1, 0);
  return best;
}

/** The Levels on offer as tributes: every monster left in hand, and the Normal Summoned one on the field. */
function tributes(hand: Int32Array, level: Int32Array, summoned: number): number {
  let sum = summoned >= 0 ? level[summoned] : 0;
  for (let n = 0; n < hand.length; n++) sum += hand[n] * level[n];
  return sum;
}

/** How well a hand does for a combo, best first when compared: required slots filled, then an extra on top. */
function score(c: PreparedCombo, hand: Int32Array): number {
  const got = filled(c.required, hand, c);
  if (got < c.required.length || c.extras.length === 0) return got * 2;
  return got * 2 + (c.extras.some((x) => filled([...c.required, x], hand, c) > got) ? 1 : 0);
}

/** The card among `from` whose loss hurts the combo least (a card it doesn't use, then a draw card still to play, then a
 * combo piece), or -1 when the hand holds none of them. */
function cheapest(p: Prepared, c: PreparedCombo, hand: Int32Array, from: Iterable<number>): number {
  let best = -1, bestScore = -1, bestRank = 9;
  for (const n of from) {
    if (hand[n] === 0) continue;
    hand[n]--;
    const s = score(c, hand);
    hand[n]++;
    const rank = c.inCombo[n] ? 2 : p.draws[n] > 0 ? 1 : 0;
    if (s > bestScore || (s === bestScore && rank < bestRank)) { best = n; bestScore = s; bestRank = rank; }
  }
  return best;
}

/**
 * Whether held draw card `n` is worth playing: it needs nothing, or the hand holds one of its needs (besides itself) that
 * it can spend without losing a piece the combo is using: nobody discards their only Demise to Trade-In. The same goes for
 * a card that pays after drawing (Common Charity): playing it holding only a combo piece, hoping to draw a spare, costs
 * the piece often enough to lower the odds overall, so it waits too; its gain is that a drawn card can pay.
 */
function playable(p: Prepared, c: PreparedCombo, hand: Int32Array, n: number): boolean {
  if (p.needs[n].length === 0) return true;
  hand[n]--;
  const before = score(c, hand);
  const spend = cheapest(p, c, hand, p.needs[n]);
  let ok = false;
  if (spend >= 0) { hand[spend]--; ok = score(c, hand) >= before; hand[spend]++; }
  hand[n]++;
  return ok;
}

/**
 * Plays the draw cards in `hand` (counts), drawing from the shuffled `deck` at `next`; returns where the deck now starts.
 * Cards that need nothing go first, then those that only draw, then the rest; a card's need and its discards are each
 * the card whose loss hurts the combo least. A draw card whose need isn't held, or would cost a combo piece in use, stays
 * in hand (a later draw may change that).
 */
function playDraws(p: Prepared, c: PreparedCombo, deck: Int32Array, hand: Int32Array, next: number): number {
  for (;;) {
    let pick = -1;
    const cost = (n: number) => (p.needs[n].length ? 10 : 0) + p.discards[n];
    for (let n = 1; n < p.size; n++) {
      if (hand[n] > 0 && p.draws[n] > 0 && playable(p, c, hand, n) && (pick < 0 || cost(n) < cost(pick))) pick = n;
    }
    if (pick < 0) return next;
    hand[pick]--;
    const pays = p.needs[pick].length > 0;
    if (pays && !p.after[pick]) hand[cheapest(p, c, hand, p.needs[pick])]--;   // the same card playable() spent
    for (let i = 0; i < p.draws[pick] && next < deck.length; i++) hand[deck[next++]]++;
    if (pays && p.after[pick]) hand[cheapest(p, c, hand, p.needs[pick])]--;    // the spare is still held, so never -1
    for (let d = 0; d < p.discards[pick]; d++) {
      const best = cheapest(p, c, hand, p.all);
      if (best < 0) break;   // nothing left in hand to discard
      hand[best]--;
    }
  }
}

/**
 * Each combo's chances in the first 5 to 10 cards of `main`, from `shuffles` shuffles. Without draw cards a combo seen
 * by 6 cards is seen by 7 too, so each shuffle stops at its first hit; with them, each count of cards is played out on
 * its own, since what's discarded depends on what's held.
 */
export function simulate(main: SimCard[], combos: Combo[], marks: DrawMark[], normalSummons: number[] = [],
                         levelCosts: LevelCost[] = [], shuffles = SHUFFLES, random: () => number = seeded(135)): ComboOdds[] {
  return simulateAll(main, combos, [], marks, normalSummons, levelCosts, shuffles, random).combos;
}

/**
 * `simulate`, and the chance of each "any of" group in `groups` (indices into `combos`): at least one of its combos hit
 * in the same shuffle, so overlapping combos aren't double counted. "With an extra" is any member hit with an extra (null
 * when no member has extras). With draw cards, each combo's discards are chosen for that combo, so a group is slightly
 * generous: it's as if you knew which line you'd end up on.
 */
export function simulateAll(main: SimCard[], combos: Combo[], groups: number[][], marks: DrawMark[], normalSummons: number[] = [],
                            levelCosts: LevelCost[] = [], shuffles = SHUFFLES,
                            random: () => number = seeded(135)): { combos: ComboOdds[]; groups: ComboOdds[] } {
  const p = prepare(main, combos, marks, normalSummons, levelCosts);
  const total = p.deck.length;
  const all = SEEN.map(() => 0);
  const ALL = (1 << SEEN.length) - 1;
  const from = (si: number) => ALL & ~((1 << si) - 1);   // bits si.. : hit from this count of cards on
  // Per shuffle, which counts of cards each combo is hit at (bit si), plain and with an extra; then tallied per bit.
  const hitMask = new Int32Array(p.combos.length), extraMask = new Int32Array(p.combos.length);
  const hits = p.combos.map(() => new Float64Array(SEEN.length));
  const extras = p.combos.map(() => new Float64Array(SEEN.length));
  const groupHits = groups.map(() => new Float64Array(SEEN.length));
  const groupExtras = groups.map(() => new Float64Array(SEEN.length));
  const anyDraws = p.draws.some((d) => d > 0) && p.deck.some((n) => p.draws[n] > 0);
  const deck = Int32Array.from(p.deck);
  const hand = new Int32Array(p.size);
  const need = p.combos.map((c) => c.required.length * 2 + (c.extras.length ? 1 : 0));
  // Only the first 10 cards and what draw cards pull in are ever looked at, so a partial shuffle of the top is enough
  // without draw cards; with them, the whole deck.
  const top = anyDraws ? total : Math.min(total, SEEN[SEEN.length - 1]);
  const tally = (mask: number, into: Float64Array) => { for (let si = 0; si < SEEN.length; si++) if (mask & (1 << si)) into[si]++; };
  const hasExtras = (ci: number) => p.combos[ci].extras.length > 0;

  if (total === 0 || p.combos.length === 0) {
    const none = (extra: boolean): ComboOdds => ({ hit: [...all], withExtra: extra ? [...all] : null });
    return { combos: p.combos.map((c) => none(c.extras.length > 0)), groups: groups.map((g) => none(g.some(hasExtras))) };
  }
  for (let t = 0; t < shuffles; t++) {
    for (let i = 0; i < top; i++) {
      const j = i + Math.floor(random() * (total - i));
      const x = deck[i]; deck[i] = deck[j]; deck[j] = x;
    }
    p.combos.forEach((c, ci) => {
      let hm = 0, xm = 0;
      if (!anyDraws) {
        hand.fill(0);
        let k = 0;
        for (let si = 0; si < SEEN.length; si++) {
          const seen = Math.min(SEEN[si], total);
          while (k < seen) hand[deck[k++]]++;
          const s = score(c, hand);
          if (!hm && s >= c.required.length * 2) hm = from(si);
          if (c.extras.length && s >= need[ci]) { xm = from(si); break; }
          if (hm && !c.extras.length) break;
        }
      } else {
        for (let si = 0; si < SEEN.length; si++) {
          hand.fill(0);
          const seen = Math.min(SEEN[si], total);
          for (let k = 0; k < seen; k++) hand[deck[k]]++;
          playDraws(p, c, deck, hand, seen);
          const s = score(c, hand);
          if (s >= c.required.length * 2) hm |= 1 << si;
          if (c.extras.length && s >= need[ci]) xm |= 1 << si;
        }
      }
      hitMask[ci] = hm; extraMask[ci] = xm;
      tally(hm, hits[ci]);
      tally(xm, extras[ci]);
    });
    groups.forEach((g, gi) => {
      let hm = 0, xm = 0;
      for (const ci of g) { hm |= hitMask[ci]; xm |= extraMask[ci]; }
      tally(hm, groupHits[gi]);
      tally(xm, groupExtras[gi]);
    });
  }
  const odds = (h: Float64Array, x: Float64Array, extra: boolean): ComboOdds =>
    ({ hit: [...h].map((n) => n / shuffles), withExtra: extra ? [...x].map((n) => n / shuffles) : null });
  return {
    combos: p.combos.map((c, ci) => odds(hits[ci], extras[ci], c.extras.length > 0)),
    groups: groups.map((g, gi) => odds(groupHits[gi], groupExtras[gi], g.some(hasExtras))),
  };
}
