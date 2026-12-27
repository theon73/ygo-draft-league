import { beforeAll, describe, expect, it, vi } from "vitest";
import type { DuelState } from "../../api/duel";

// The module reaches the API client, which reads the tab's storage as it loads: an empty one under the test runner.
let soundsFor: typeof import("./useBoardAnimations").soundsFor;
beforeAll(async () => {
  vi.stubGlobal("sessionStorage", { getItem: () => null, setItem: () => {}, removeItem: () => {} });
  ({ soundsFor } = await import("./useBoardAnimations"));
});

const finished = (player: number | undefined, winner: number | null): DuelState => ({
  type: "state", duel: "d", seat: 0, player, seq: 1, status: "FINISHED", prompt: null, waitingFor: null,
  result: { winner, reason: "CONCEDED" },
} as unknown as DuelState);

const endSound = (s: DuelState) => soundsFor([{ kind: "end", at: 0, dur: 1 }], s).map(([, name]) => name);

describe("the end of a duel's sound (YGO-265)", () => {
  it("is yours: victory when your player wins, whichever player you are", () => {
    expect(endSound(finished(0, 0))).toEqual(["victory"]);
    expect(endSound(finished(1, 1))).toEqual(["victory"]);
  });

  it("is defeat when you concede as player 1 (it was victory: the sound took player 0 for you)", () => {
    expect(endSound(finished(1, 0))).toEqual(["defeat"]);
    expect(endSound(finished(0, 1))).toEqual(["defeat"]);
  });

  it("takes player 0 for you from a duel service that doesn't say, and plays nothing for a draw", () => {
    expect(endSound(finished(undefined, 1))).toEqual(["defeat"]);
    expect(endSound(finished(1, null))).toEqual([]);
  });
});
