import { describe, expect, it } from "vitest";
import { cracks, fracture } from "./fracture";

/** The same "random" numbers every run. */
function seeded(seed: number) {
  let s = seed;
  return () => ((s = (s * 1103515245 + 12345) % 2147483648) / 2147483648);
}

describe("fracture", () => {
  const w = 60, h = 88;

  it("covers the whole card with the pieces, no more", () => {
    for (const seed of [1, 7, 42, 999]) {
      const pieces = fracture(w, h, { x: 30, y: 10 }, 16, seeded(seed));
      expect(pieces.length).toBeGreaterThanOrEqual(10);
      const total = pieces.reduce((t, p) => t + p.share, 0);
      expect(total).toBeCloseTo(1, 5);
      for (const p of pieces) for (const q of p.poly) {
        expect(q.x).toBeGreaterThanOrEqual(-1e-9); expect(q.x).toBeLessThanOrEqual(w + 1e-9);
        expect(q.y).toBeGreaterThanOrEqual(-1e-9); expect(q.y).toBeLessThanOrEqual(h + 1e-9);
      }
    }
  });

  it("breaks small near the impact and large far from it", () => {
    let near = 0, far = 0, nNear = 0, nFar = 0;
    for (let seed = 1; seed <= 30; seed++) {
      for (const p of fracture(w, h, { x: 30, y: 6 }, 16, seeded(seed))) {
        if (p.d < 0.3) { near += p.share; nNear++; } else if (p.d > 0.6) { far += p.share; nFar++; }
      }
    }
    expect(far / nFar).toBeGreaterThan(2 * (near / nNear));
  });

  it("finds the cracks between pieces but not the card's border", () => {
    const pieces = fracture(w, h, { x: 30, y: 44 }, 12, seeded(3));
    const lines = cracks(pieces, w, h);
    expect(lines.length).toBeGreaterThan(pieces.length);
    for (const [a, b] of lines) {
      const alongBorder = (a.x === b.x && (a.x === 0 || a.x === w)) || (a.y === b.y && (a.y === 0 || a.y === h));
      expect(alongBorder).toBe(false);
    }
  });
});
