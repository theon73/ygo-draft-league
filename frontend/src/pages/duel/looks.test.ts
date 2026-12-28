import { describe, expect, it } from "vitest";
import type { DuelLooks } from "../../api/cosmetics";
import { seenLooks } from "./seenLooks";

// YGO-279: what each viewer sees of a duel's sleeves and mats.
const raw: DuelLooks = {
  "0": { sleeve: { kind: "upload", key: "mine", url: "/api/cosmetic-files/mine" }, mat: { kind: "design", design: "waves" } },
  "1": { sleeve: { kind: "upload", key: "theirs", url: "/api/cosmetic-files/theirs" }, mat: { kind: "card", passcode: 46986414 } },
};

const AT0 = { player: 0, seat: 0 };

describe("seenLooks", () => {
  it("puts each player's looks on their own seat when player 1 goes first (the engine seats them at 0)", () => {
    // Theo's bug: player 0 (the person, in a duel against the bot) at seat 1, the bot going first at seat 0.
    const [first, second] = seenLooks(raw, { player: 0, seat: 1 }, 1, "show", []);
    expect(second?.mat?.design).toBe("waves");
    expect(second?.sleeve?.key).toBe("mine");
    expect(first?.sleeve?.key).toBe("theirs");
    // And from player 1's side (a person's opponent), going second.
    const [p0, p1] = seenLooks(raw, { player: 1, seat: 1 }, 1, "standard", []);
    expect(p0?.mat?.design).toBe("waves");
    expect(p0?.sleeve).toBeNull();
    expect(p1?.sleeve?.key).toBe("theirs");
  });

  it("keeps each player's colours, whatever the uploads setting (YGO-280)", () => {
    const withColours: DuelLooks = { ...raw, "1": { ...raw["1"]!, sleeveColour: "#ffd84a", matColour: "#ff4d5e" } };
    const [, b] = seenLooks(withColours, AT0, 0, "standard", []);
    expect(b?.sleeveColour).toBe("#ffd84a");
    expect(b?.matColour).toBe("#ff4d5e");
  });

  it("shows everyone's uploads by default", () => {
    const [a, b] = seenLooks(raw, AT0, 0, "show", []);
    expect(a?.sleeve?.key).toBe("mine");
    expect(b?.sleeve?.key).toBe("theirs");
  });

  it("puts the standard look in place of other players' uploads when asked, never your own", () => {
    const [a, b] = seenLooks(raw, AT0, 0, "standard", []);
    expect(a?.sleeve?.key).toBe("mine");
    expect(b?.sleeve).toBeNull();
    expect(b?.mat?.passcode).toBe(46986414);   // card art and designs aren't uploads: they stay
  });

  it("hides an upload you reported", () => {
    const [, b] = seenLooks(raw, AT0, 0, "show", ["theirs"]);
    expect(b?.sleeve).toBeNull();
    // A spectator has no seat of their own: a report hides either player's.
    const [a] = seenLooks(raw, AT0, null, "show", ["mine"]);
    expect(a?.sleeve).toBeNull();
  });

  it("gives a seat without looks (a bot's, a duel from before sleeves) the standard look", () => {
    expect(seenLooks({}, AT0, 0, "show", [])).toEqual([null, null]);
  });
});
