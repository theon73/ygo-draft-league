import { beforeAll, describe, expect, it, vi } from "vitest";
import type { DuelEvent, DuelState } from "../../api/duel";
import type { Cue } from "./animations";

// The plan is pure, but its module reaches the API client (through the field's place keys), which reads the tab's
// storage as it loads: there is none under the test runner, so it gets an empty one first.
let plan: typeof import("./animations").plan;
let MSG: typeof import("../../api/duel").MSG;
beforeAll(async () => {
  vi.stubGlobal("sessionStorage", { getItem: () => null, setItem: () => {}, removeItem: () => {} });
  ({ plan } = await import("./animations"));
  ({ MSG } = await import("../../api/duel"));
});

const side = () => ({ monsters: [null, null, null, null, null, null, null], spells: [null, null, null, null, null, null, null, null],
  hand: [], handCount: 0, graveyard: [], banished: [], deckCount: 30, extraCount: 0 });
function state(recent: DuelEvent[], lp = [8000, 8000]): DuelState {
  return { type: "state", duel: "d", seat: 0, seq: recent.length, status: "ACTIVE", prompt: null, waitingFor: "you", result: null,
    board: { seat: 0, turnPlayer: 0, phase: 4, turn: 3, lp, me: side(), opponent: side(), chain: [], recent } } as unknown as DuelState;
}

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
