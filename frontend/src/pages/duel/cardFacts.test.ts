import { describe, expect, it } from "vitest";
import { chipsOf, frameOf, statsOf } from "./cardFacts";

const card = (over: Partial<Parameters<typeof chipsOf>[0]>) => ({
  cardType: "Effect Monster", attribute: "DARK", race: "Spellcaster", level: 4, rank: null, linkRating: null,
  pendulumScale: null, atk: 1600, def: 1000, ...over,
});

describe("frameOf", () => {
  it("names the frame of each card type the catalog holds", () => {
    expect(frameOf("Effect Monster")).toBe("effect");
    expect(frameOf("Flip Effect Monster")).toBe("effect");
    expect(frameOf("Normal Monster")).toBe("normal");
    expect(frameOf("Normal Tuner Monster")).toBe("normal");
    expect(frameOf("Spell Card")).toBe("spell");
    expect(frameOf("Trap Card")).toBe("trap");
    expect(frameOf("Token")).toBe("token");
  });

  it("lets an Extra Deck or Ritual frame win over Effect, Tuner and Pendulum", () => {
    expect(frameOf("Synchro Tuner Monster")).toBe("synchro");
    expect(frameOf("Pendulum Effect Fusion Monster")).toBe("fusion");
    expect(frameOf("XYZ Pendulum Effect Monster")).toBe("xyz");
    expect(frameOf("Ritual Effect Monster")).toBe("ritual");
    expect(frameOf("Link Monster")).toBe("link");
  });
});

describe("chipsOf", () => {
  it("lists Attribute, Type and Level; Rank or LINK in the Level's place; the Pendulum Scale last", () => {
    expect(chipsOf(card({}))).toEqual(["DARK", "Spellcaster", "Level 4"]);
    expect(chipsOf(card({ cardType: "XYZ Monster", level: null, rank: 4 }))).toEqual(["DARK", "Spellcaster", "Rank 4"]);
    expect(chipsOf(card({ cardType: "Link Monster", level: null, linkRating: 3, def: null }))).toEqual(["DARK", "Spellcaster", "LINK-3"]);
    expect(chipsOf(card({ cardType: "Pendulum Effect Monster", level: 7, pendulumScale: 0 }))).toEqual(["DARK", "Spellcaster", "Level 7", "Scale 0"]);
  });

  it("gives a Spell or Trap its kind only", () => {
    expect(chipsOf(card({ cardType: "Spell Card", attribute: null, race: "Quick-Play", level: null, atk: null, def: null })))
      .toEqual(["Quick-Play"]);
  });
});

describe("statsOf", () => {
  it("shows the printed ATK and DEF, and no DEF for a Link Monster", () => {
    expect(statsOf(card({}))).toEqual([{ label: "ATK", value: "1600" }, { label: "DEF", value: "1000" }]);
    expect(statsOf(card({ cardType: "Link Monster", linkRating: 3, def: null }))).toEqual([{ label: "ATK", value: "1600" }]);
  });

  it("shows ? for a monster that prints none, and nothing for a Spell or Trap", () => {
    expect(statsOf(card({ atk: null, def: null }))).toEqual([{ label: "ATK", value: "?" }, { label: "DEF", value: "?" }]);
    expect(statsOf(card({ cardType: "Trap Card", atk: null, def: null }))).toEqual([]);
  });

  it("shows the values now for a monster on the field, marked when they differ from the printed ones", () => {
    expect(statsOf(card({}), { attack: 2100, defense: 1000 })).toEqual([
      { label: "ATK", value: "2100", change: "up", printed: 1600 }, { label: "DEF", value: "1000" },
    ]);
    expect(statsOf(card({}), { attack: 0, defense: 1000 })[0]).toEqual({ label: "ATK", value: "0", change: "down", printed: 1600 });
    // A "?" monster has a value on the field and nothing printed to compare it with.
    expect(statsOf(card({ atk: null, def: null }), { attack: 3000, defense: 3000 })[0]).toEqual({ label: "ATK", value: "3000" });
  });
});
