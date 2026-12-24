import { beforeAll, describe, expect, it, vi } from "vitest";
import type { CardRef, DuelEvent, DuelState } from "../../api/duel";
import type { Cue } from "./animations";

// The plan is pure, but its module reaches the API client (through the field's place keys), which reads the tab's
// storage as it loads: there is none under the test runner, so it gets an empty one first.
let plan: typeof import("./animations").plan;
let LOCATION: typeof import("../../api/duel").LOCATION, POS: typeof import("../../api/duel").POS, REASON: typeof import("../../api/duel").REASON;
let MSG: typeof import("../../api/duel").MSG;
beforeAll(async () => {
  vi.stubGlobal("sessionStorage", { getItem: () => null, setItem: () => {}, removeItem: () => {} });
  ({ plan } = await import("./animations"));
  ({ LOCATION, POS, REASON, MSG } = await import("../../api/duel"));
});

const side = () => ({ monsters: [null, null, null, null, null, null, null], spells: [null, null, null, null, null, null, null, null],
  hand: [], handCount: 0, graveyard: [], banished: [], deckCount: 30, extraCount: 0 });
function state(recent: DuelEvent[], lp = [8000, 8000]): DuelState {
  return { type: "state", duel: "d", seat: 0, seq: recent.length, status: "ACTIVE", prompt: null, waitingFor: "you", result: null,
    board: { seat: 0, turnPlayer: 0, phase: 4, turn: 3, lp, me: side(), opponent: side(), chain: [], recent } } as unknown as DuelState;
}
const ref = (location: number, sequence = 0, controller = 1): CardRef =>
  ({ code: 70095154, name: "Cyber Dragon", controller, location, sequence, position: POS.FACEUP_ATTACK });
const moved = (from: CardRef, to: CardRef, reason: number): Extract<Cue, { kind: "move" }> => {
  const cues = plan(state([]), state([{ kind: "Move", from, to, reason }]), 1).cues;
  expect(cues).toHaveLength(1);
  return cues[0] as Extract<Cue, { kind: "move" }>;
};

describe("plan: how a card leaves the field (YGO-242)", () => {
  it("marks a card destroyed by an effect, and one destroyed by battle (which also shudders first)", () => {
    const byEffect = moved(ref(LOCATION.MZONE, 2), ref(LOCATION.GRAVE), REASON.DESTROY | 0x40);
    expect(byEffect.leave).toBe("destroy");
    expect(byEffect.shake).toBe(0);
    const byBattle = moved(ref(LOCATION.MZONE, 2), ref(LOCATION.GRAVE), REASON.DESTROY | REASON.BATTLE);
    expect(byBattle.leave).toBe("destroy");
    expect(byBattle.shake).toBeGreaterThan(0);
  });

  it("marks a Tributed monster", () => {
    expect(moved(ref(LOCATION.MZONE, 2), ref(LOCATION.GRAVE), REASON.RELEASE | 0x80).leave).toBe("tribute");
  });

  it("leaves a card that only moved as a plain flight", () => {
    // Sent to the Graveyard as a cost, returned to the hand, and a monster that changed sides.
    expect(moved(ref(LOCATION.MZONE, 2), ref(LOCATION.GRAVE), 0x80).leave).toBeUndefined();
    expect(moved(ref(LOCATION.MZONE, 2), ref(LOCATION.HAND), 0x40).leave).toBeUndefined();
    expect(moved(ref(LOCATION.MZONE, 2), ref(LOCATION.MZONE, 1, 0), 0x40).leave).toBeUndefined();
  });

  it("doesn't mark a card destroyed from somewhere the board doesn't hold it (a hand, the Deck)", () => {
    expect(moved(ref(LOCATION.HAND), ref(LOCATION.GRAVE), REASON.DESTROY | 0x40).leave).toBeUndefined();
  });
});

describe("plan: Life Points (YGO-244)", () => {
  const lpCues = (cues: Cue[]) => cues.filter((c): c is Extract<Cue, { kind: "lp" }> => c.kind === "lp");

  it("shows a hit that ends the duel as one change with the overkill in it, and counts down to 0", () => {
    // 6200 damage on 4100 Life Points: the engine reports -2100 afterwards.
    const hit: DuelEvent = { kind: "LifePoints", type: MSG.DAMAGE, player: 1, amount: 6200 };
    const cues = lpCues(plan(state([], [8000, 4100]), state([hit], [8000, -2100]), 1).cues);
    expect(cues).toHaveLength(1);
    expect(cues[0]).toMatchObject({ seat: 1, change: -6200, lp: 0 });
  });

  it("plays nothing more when the board before was already below 0", () => {
    expect(lpCues(plan(state([], [8000, -2100]), state([], [8000, -2100]), 1).cues)).toHaveLength(0);
  });

  it("still counts to Life Points an effect set outright", () => {
    const cues = lpCues(plan(state([], [8000, 8000]), state([], [8000, 4000]), 1).cues);
    expect(cues).toHaveLength(1);
    expect(cues[0]).toMatchObject({ seat: 1, change: -4000, lp: 4000 });
  });
});

describe("plan: an ace's intro (YGO-243)", () => {
  const dragon = (): CardRef => ({ ...ref(LOCATION.MZONE, 2, 0), position: POS.FACEUP_ATTACK });
  const summoned = (ace?: boolean): DuelState => {
    const card = dragon();
    const s = state([{ kind: "Move", from: ref(LOCATION.HAND, 0, 0), to: card, reason: 0x10 }, { kind: "Summoning", type: MSG.SUMMONING, card, ace }]);
    (s.board.me.monsters as unknown[])[2] = { ...card, attack: 2100, defense: 1600 };
    return s;
  };
  const aces = (cues: Cue[]) => cues.filter((c): c is Extract<Cue, { kind: "ace" }> => c.kind === "ace");

  it("follows the card's landing, names it with its ATK, and holds everything after it", () => {
    const p = plan(state([]), summoned(true), 1);
    const [ace] = aces(p.cues);
    const move = p.cues.find((c) => c.kind === "move")!;
    expect(ace).toMatchObject({ seat: 0, code: 70095154, name: "Cyber Dragon", atk: 2100 });
    expect(ace.at).toBeGreaterThanOrEqual(move.at + move.dur);
    expect(p.duration).toBeGreaterThanOrEqual(ace.at + ace.dur);
  });

  it("plays for no other summon: one not marked (older duels have no mark at all), or with intros switched off", () => {
    expect(aces(plan(state([]), summoned(false), 1).cues)).toHaveLength(0);
    expect(aces(plan(state([]), summoned(undefined), 1).cues)).toHaveLength(0);
    const off = plan(state([]), summoned(true), 1, false);
    expect(aces(off.cues)).toHaveLength(0);
    expect(off.duration).toBeLessThan(plan(state([]), summoned(true), 1).duration);
  });
});

describe("plan: a card's effect without a chain link (YGO-254)", () => {
  it("lights the card up before the move it causes, which starts as the light fades", () => {
    const meltiel: CardRef = { code: 49905576, name: "Meltiel, Sage of the Sky", controller: 1, location: LOCATION.MZONE, sequence: 0, position: POS.FACEUP_ATTACK };
    const solemn = ref(LOCATION.SZONE, 1, 0);
    const cues = plan(state([]), state([{ kind: "Cause", by: meltiel },
      { kind: "Move", from: solemn, to: ref(LOCATION.GRAVE, 6, 0), reason: REASON.DESTROY | 0x40 }]), 1).cues;
    expect(cues.map((c) => c.kind)).toEqual(["cause", "move"]);
    const [cause, move] = cues as [Extract<Cue, { kind: "cause" }>, Extract<Cue, { kind: "move" }>];
    expect(cause.anchor).toBe("1:4:0");
    expect(move.at).toBeGreaterThan(cause.at);
    expect(move.at).toBeLessThan(cause.at + cause.dur);
    expect(move.leave).toBe("destroy");
  });

  it("plays Creature Swap's two moves as monsters crossing the field, neither leaving it", () => {
    const mine = { ...ref(LOCATION.MZONE, 2, 0), code: 49905576 }, theirs = { ...ref(LOCATION.MZONE, 0, 1), code: 73001017 };
    const cues = plan(state([]), state([
      { kind: "Move", from: theirs, to: { ...theirs, controller: 0, sequence: 3 }, reason: 0 },
      { kind: "Move", from: mine, to: { ...mine, controller: 1, sequence: 0 }, reason: 0 }]), 1).cues as Extract<Cue, { kind: "move" }>[];
    expect(cues.map((c) => [c.from, c.to, c.land, c.leave])).toEqual([["1:4:0", "0:4:3", "field", undefined], ["0:4:2", "1:4:0", "field", undefined]]);
  });
});

describe("plan: what the opponent picks and calls (YGO-255)", () => {
  it("lifts your picked card out of your hand, found by name after the shuffle, then shows their call", () => {
    const mirror = (sequence: number): CardRef => ({ code: 44095762, name: "Mirror Force", controller: 0, location: LOCATION.HAND, sequence, position: 0 });
    const next = state([
      { kind: "RandomPick", player: 1, cards: [mirror(0)] },
      { kind: "Chose", player: 1, description: 70, descriptionText: "Monster Cards" },
    ]);
    // The hand as it is now: shuffled, the Mirror Force second.
    next.board.me.hand = [{ code: 5318639, name: "Mystical Space Typhoon" }, { code: 44095762, name: "Mirror Force" }] as never;
    const cues = plan(state([]), next, 1).cues;
    expect(cues.map((c) => c.kind)).toEqual(["pick", "call"]);
    const [pick, call] = cues as [Extract<Cue, { kind: "pick" }>, Extract<Cue, { kind: "call" }>];
    expect([pick.anchor, pick.slot, pick.player]).toEqual(["hand:0", 1, 1]);
    expect([call.text, call.declared]).toEqual(["Monster Cards", false]);
    expect(call.at).toBeGreaterThanOrEqual(pick.at + pick.dur);
  });

  it("shows the opponent's declarations, but not your own choices", () => {
    const cues = (e: DuelEvent) => plan(state([]), state([e]), 1).cues;
    expect(cues({ kind: "Hint", hint: 6, player: 1, value: 0x2000, code: 0 })).toMatchObject([{ kind: "call", text: "Dragon", declared: true }]);
    expect(cues({ kind: "Chose", player: 0, description: 70, descriptionText: "Monster Cards" })).toEqual([]);
  });
});
