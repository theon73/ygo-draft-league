import { describe, expect, it } from "vitest";
import type { DeckCard, DeckEntry } from "../../../api/decks";
import type { DeckList } from "./deckState";
import { listFor, withList, type DeckState } from "./variants";

// YGO-267: a pasted list put into a variant (a new one, or one replaced) becomes exactly that list, as changes from the
// base, and leaves the base and the other variants as they were.

const card = (cardId: number, cardType = "Effect Monster"): DeckCard => ({ cardId, name: `Card ${cardId}`, cardType } as DeckCard);
const entry = (cardId: number, copies: number, cardType?: string): DeckEntry => ({ card: card(cardId, cardType), passcode: cardId, copies });
const list = (main: DeckEntry[], extra: DeckEntry[] = [], side: DeckEntry[] = []): DeckList => ({ main, extra, side });

/** A section as card id → copies, order aside. */
const counts = (entries: DeckEntry[]) => Object.fromEntries(entries.map((e) => [e.card.cardId, e.copies]));

const base = list([entry(1, 3), entry(2, 2), entry(10, 1, "Spell Card")], [entry(50, 1, "XYZ Monster")], [entry(60, 2)]);

describe("a pasted list into a variant", () => {
  it("makes a new variant exactly the pasted list, the base untouched", () => {
    const state: DeckState = { base, variants: [{ id: "v", name: "Imported", changes: [] }, { id: "w", name: "Other", changes: [] }] };
    const pasted = list([entry(1, 1), entry(3, 3), entry(11, 2, "Spell Card")], [entry(50, 2, "XYZ Monster"), entry(51, 1, "XYZ Monster")]);
    const next = withList(state, "v", pasted);
    const shown = listFor(next, "v");
    expect(counts(shown.main)).toEqual(counts(pasted.main));
    expect(counts(shown.extra)).toEqual(counts(pasted.extra));
    expect(shown.side).toEqual([]);   // the base's Side Deck isn't in the pasted list, so the variant takes it out
    expect(next.base).toBe(base);
    expect(next.variants[1]).toBe(state.variants[1]);
  });

  it("replaces a variant's earlier changes", () => {
    const state: DeckState = { base, variants: [{ id: "v", name: "Old", changes: [
      { section: "main", card: card(7), passcode: 7, copies: 3 }, { section: "main", card: card(1), passcode: 1, copies: -3 },
    ] }] };
    const pasted = list([entry(1, 2), entry(2, 2), entry(10, 1, "Spell Card")], [entry(50, 1, "XYZ Monster")], [entry(60, 2)]);
    const shown = listFor(withList(state, "v", pasted), "v");
    expect(counts(shown.main)).toEqual({ 1: 2, 2: 2, 10: 1 });
    expect(withList(state, "v", pasted).variants[0].changes).toEqual([{ section: "main", card: card(1), passcode: 1, copies: -1 }]);
  });
});

// YGO-268: Sort on a variant tab sorts the base; a section the base keeps sorted shows sorted in every variant.
describe("a sorted base", () => {
  const lvl = (cardId: number, level: number, cardType = "Effect Monster"): DeckEntry =>
    ({ card: { ...card(cardId, cardType), level } as DeckCard, passcode: cardId, copies: 1 });

  it("shows a variant's added cards in their sorted places", () => {
    const sortedBase = list([lvl(1, 8), lvl(2, 4), entry(10, 1, "Spell Card")]);
    const state: DeckState = { base: sortedBase, variants: [{ id: "v", name: "V", changes: [
      { section: "main", card: { ...card(3), level: 6 } as DeckCard, passcode: 3, copies: 2 },
      { section: "main", card: card(11, "Spell Card"), passcode: 11, copies: 1 },
    ] }] };
    expect(listFor(state, "v").main.map((e) => e.card.cardId)).toEqual([1, 3, 2, 10, 11]);
  });

  it("leaves a base in your own order, and its variants, as they are", () => {
    const ownOrder = list([lvl(2, 4), lvl(1, 8)]);
    const state: DeckState = { base: ownOrder, variants: [{ id: "v", name: "V", changes: [
      { section: "main", card: { ...card(3), level: 6 } as DeckCard, passcode: 3, copies: 1 },
    ] }] };
    expect(listFor(state, "v").main.map((e) => e.card.cardId)).toEqual([2, 1, 3]);   // added: the end of its kind
  });
});
