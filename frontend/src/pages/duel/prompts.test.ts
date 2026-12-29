import { describe, expect, it, vi } from "vitest";

// The duel page's modules read the browser's storage as they load; the tests run without a browser.
vi.hoisted(() => {
  const store = () => { const m = new Map<string, string>(); return { getItem: (k: string) => m.get(k) ?? null,
    setItem: (k: string, v: string) => void m.set(k, v), removeItem: (k: string) => void m.delete(k), clear: () => m.clear() }; };
  Object.assign(globalThis, { sessionStorage: store(), localStorage: store() });
});
import { type Board, type BoardCard, type CardRef, LOCATION, type Prompt, TYPE } from "../../api/duel";
import { cardActions, leftmostZone, phaseMoveOf, phaseMoves, setZones, spotOf } from "./prompts";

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

// YGO-240: the phase track's buttons and the two big buttons offer the same moves.
describe("phaseMoves", () => {
  const idle = (canBattle: boolean, canEnd: boolean) => ({ kind: "SelectIdleCmd", player: 0, summonable: [], specialSummonable: [],
    repositionable: [], monsterSettable: [], spellSettable: [], activatable: [], canBattle, canEnd, canShuffle: false }) as Prompt;

  it("offers nothing when nothing is asked, or something else is", () => {
    expect(phaseMoves(null)).toEqual({ BP: null, M2: null, EP: null });
    expect(phaseMoves({ kind: "SelectYesNo" } as unknown as Prompt)).toEqual({ BP: null, M2: null, EP: null });
  });

  it("goes to battle or ends the turn from a Main Phase, as far as the duel allows", () => {
    expect(phaseMoves(idle(true, true))).toEqual({ BP: { action: 6 }, M2: null, EP: { action: 7 } });
    expect(phaseMoves(idle(false, true))).toEqual({ BP: null, M2: null, EP: { action: 7 } });
  });

  it("goes to Main Phase 2 or ends the turn from the Battle Phase", () => {
    const battle = { kind: "SelectBattleCmd", canMain2: true, canEnd: true } as unknown as Prompt;
    expect(phaseMoves(battle)).toEqual({ BP: null, M2: { action: 2 }, EP: { action: 3 } });
  });

  it("tells which phase move an answer sent was (YGO-302), and nothing for any other answer", () => {
    expect(phaseMoveOf(idle(true, true), { action: 7 })).toBe("EP");
    expect(phaseMoveOf(idle(true, true), { action: 6 })).toBe("BP");
    expect(phaseMoveOf(idle(true, true), { action: 2, index: 0 })).toBeNull();   // a position change, not Main Phase 2
    expect(phaseMoveOf(idle(true, false), { action: 7 })).toBeNull();
    const battle = { kind: "SelectBattleCmd", canMain2: true, canEnd: true } as unknown as Prompt;
    expect(phaseMoveOf(battle, { action: 2 })).toBe("M2");
    expect(phaseMoveOf(battle, { action: 3 })).toBe("EP");
    expect(phaseMoveOf(battle, null)).toBeNull();
  });
});

describe("effects with no text (YGO-265)", () => {
  it("numbers a card's alike Activate items and leaves a single one alone", () => {
    const falcon = { ...inHand(0, TYPE.MONSTER), location: LOCATION.MZONE } as BoardCard;
    const other = { ...inHand(1, TYPE.MONSTER), location: LOCATION.MZONE, sequence: 1 } as BoardCard;
    const prompt = {
      kind: "SelectIdleCmd", player: 0, summonable: [], specialSummonable: [], repositionable: [], monsterSettable: [],
      spellSettable: [], activatable: [
        { card: falcon, description: 0, clientMode: 0 }, { card: falcon, description: 0, clientMode: 0 },
        { card: falcon, description: 5, clientMode: 0, descriptionText: "Add 1 card" },
        { card: other, description: 0, clientMode: 0 },
      ],
    } as unknown as Prompt;
    const labels = (c: CardRef) => cardActions(prompt).filter((a) => a.card === c).map((a) => a.label);
    expect(labels(falcon)).toEqual(["Activate (1 of 2)", "Activate (2 of 2)", "Activate: Add 1 card"]);
    expect(labels(other)).toEqual(["Activate"]);
  });
});

describe("leftmostZone (YGO-284)", () => {
  const key = (player: number, location: number, sequence: number) => `${player}:${location}:${sequence}`;
  it("takes your lowest Main Monster Zone", () => {
    expect(leftmostZone([key(0, LOCATION.MZONE, 3), key(0, LOCATION.MZONE, 1), key(0, LOCATION.MZONE, 4)], 0)).toBe(key(0, LOCATION.MZONE, 1));
  });
  it("prefers a Main Monster Zone to an Extra Monster Zone", () => {
    expect(leftmostZone([key(1, LOCATION.MZONE, 5), key(1, LOCATION.MZONE, 2)], 1)).toBe(key(1, LOCATION.MZONE, 2));
  });
  it("prefers your side to the opponent's", () => {
    expect(leftmostZone([key(1, LOCATION.MZONE, 0), key(0, LOCATION.MZONE, 4)], 0)).toBe(key(0, LOCATION.MZONE, 4));
  });
  it("is null with nothing to pick", () => {
    expect(leftmostZone([], 0)).toBeNull();
  });
});

describe("Xyz materials (YGO-300)", () => {
  // Utopia the Lightning detaching 2: both materials sit at its zone, so the board can't tell them apart.
  const material = (i: number): CardRef => ({ code: 2000 + i, controller: 0, location: LOCATION.MZONE | 0x80, sequence: 2, position: i } as CardRef);
  it("are picked from the list, not the board", () => {
    const b = board([]);
    expect(spotOf(material(0), b).kind).toBe("none");
    expect(spotOf(material(1), b).kind).toBe("none");
    expect(spotOf({ ...material(0), location: LOCATION.MZONE } as CardRef, b).kind).toBe("board");
  });
});
