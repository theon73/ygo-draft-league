import { describe, expect, it } from "vitest";
import { backingFor, parseHex, rgbTriple } from "./ColourChoice";

// YGO-280: the hex box, and the colour as the stylesheet's "r, g, b".
describe("colours", () => {
  it("reads a hex code, with or without its #, in any case", () => {
    expect(parseHex("#FFD84A")).toBe("#ffd84a");
    expect(parseHex(" ff4d5e ")).toBe("#ff4d5e");
    expect(parseHex("#fff")).toBeNull();
    expect(parseHex("red")).toBeNull();
  });

  it("turns it into r, g, b", () => {
    expect(rgbTriple("#4de8ff")).toBe("77, 232, 255");
  });

  it("puts light colours on a dark backing and dark ones on a light backing", () => {
    expect(backingFor("#ffd84a")).toMatch(/^rgba\(14/);
    expect(backingFor("#f5f2ff")).toMatch(/^rgba\(14/);
    expect(backingFor("#101018")).toMatch(/^rgba\(255/);
    expect(backingFor("#2a1a73")).toMatch(/^rgba\(255/);
  });
});
