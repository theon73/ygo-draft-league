import { describe, expect, it, vi } from "vitest";

// The duel page's modules read the browser's storage as they load; the tests run without a browser.
vi.hoisted(() => {
  const store = () => { const m = new Map<string, string>(); return { getItem: (k: string) => m.get(k) ?? null,
    setItem: (k: string, v: string) => void m.set(k, v), removeItem: (k: string) => void m.delete(k), clear: () => m.clear() }; };
  Object.assign(globalThis, { sessionStorage: store(), localStorage: store() });
});
import { type Board, type BoardCard, type CardRef, LOCATION, type Prompt, TYPE } from "../../api/duel";
import { cardActions, setZones } from "./prompts";

// YGO-225, player feedback: a card's Activate comes before its Set, and a Set waits for its zone so it can be cancelled.

const inHand = (sequence: number, type: number): BoardCard => ({
  code: 1000 + sequence, name: `Card ${sequence}`, controller: 0, location: LOCATION.HAND, sequence, position: 0, known: true,
  type, level: 0, attribute: 0, race: 0, attack: 0, defense: 0,
} as BoardCard);

const side = (hand: BoardCard[], monsters: (BoardCard | null)[] = [], spells: (BoardCard | null)[] = []) => ({
  monsters: [...monsters, ...Array(7 - monsters.length).fill(null)],
  spells: [...spells, ...Array(8 - spells.length).fill(null)],
  hand, handCount: hand.length, graveyard: [], banished: [], deckCount: 30, extraCount: 0,
});

const board = (hand: BoardCard[], spells: (BoardCard | null)[] = []): Board => ({
  seat: 0, turnPlayer: 0, phase: 0x4, turn: 1, lp: [8000, 8000], me: side(hand, [], spells), opponent: side([]), chain: [], recent: [],
});

const idle = (spell: CardRef, monster: CardRef): Prompt => ({
  kind: "SelectIdleCmd", player: 0, summonable: [monster], specialSummonable: [], repositionable: [], monsterSettable: [monster],
  spellSettable: [spell], activatable: [{ card: spell, description: 0, clientMode: 0 }],
} as unknown as Prompt);

describe("a card's actions", () => {
  it("lists Activate before Set", () => {
    const spell = inHand(0, TYPE.SPELL), monster = inHand(1, TYPE.MONSTER);
    const labels = cardActions(idle(spell, monster)).filter((a) => a.card === spell).map((a) => a.label);
    expect(labels).toEqual(["Activate", "Set"]);
  });
});

describe("the zones a Set can go to", () => {
  const spell = inHand(0, TYPE.SPELL), monster = inHand(1, TYPE.MONSTER), field = inHand(2, TYPE.SPELL | TYPE.FIELD);
  const prompt = idle(spell, monster);
  const set = (card: CardRef) => cardActions(prompt).find((a) => a.card === card && a.label === "Set")!;

  it("are your empty Spell & Trap Zones for a Spell", () => {
    const taken = { ...inHand(3, TYPE.TRAP), location: LOCATION.SZONE, sequence: 1 };
    expect([...setZones(set(spell), board([spell, monster], [null, taken]))!]).toEqual(["0:8:0", "0:8:2", "0:8:3", "0:8:4"]);
  });

  it("are your Main Monster Zones for a monster", () => {
    expect(setZones(set(monster), board([spell, monster]))!.size).toBe(5);
  });

  it("aren't asked for a Field Spell, or for anything that isn't a Set", () => {
    const withField = cardActions({ ...prompt, spellSettable: [field] } as Prompt).find((a) => a.card === field)!;
    expect(setZones(withField, board([field]))).toBeNull();
    expect(setZones(cardActions(prompt).find((a) => a.label === "Activate")!, board([spell]))).toBeNull();
  });
});
