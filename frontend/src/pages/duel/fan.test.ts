import { describe, expect, it } from "vitest";
import { fanOf } from "./fan";

describe("fanOf", () => {
  it("leaves a single card upright", () => {
    expect(fanOf(0, 1)).toEqual({ turn: 0, drop: 0 });
  });

  it("mirrors the two halves of the hand around an upright middle card", () => {
    const hand = [0, 1, 2, 3, 4].map((i) => fanOf(i, 5));
    expect(hand[2]).toEqual({ turn: 0, drop: 0 });
    expect(hand[0].turn).toBe(-hand[4].turn);
    expect(hand[1].turn).toBe(-hand[3].turn);
    expect(hand[0].drop).toBe(hand[4].drop);
    expect(hand[0].turn).toBe(-10);
    expect(hand[0].drop).toBeGreaterThan(hand[1].drop);
  });

  it("never opens the fan past 28 degrees or drops a card past 0.3 of its width, however long the hand", () => {
    for (const count of [6, 7, 10, 15, 30]) {
      const first = fanOf(0, count), last = fanOf(count - 1, count);
      expect(last.turn - first.turn).toBeLessThanOrEqual(28.001);
      for (let i = 0; i < count; i++) expect(fanOf(i, count).drop).toBeLessThanOrEqual(0.3);
    }
  });
});
