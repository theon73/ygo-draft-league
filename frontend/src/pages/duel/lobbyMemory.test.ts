import { describe, expect, it, vi } from "vitest";

// api/duel's modules read the browser's storage as they load; the tests run without a browser.
vi.hoisted(() => {
  const store = () => { const m = new Map<string, string>(); return { getItem: (k: string) => m.get(k) ?? null,
    setItem: (k: string, v: string) => void m.set(k, v), removeItem: (k: string) => void m.delete(k), clear: () => m.clear() }; };
  Object.assign(globalThis, { sessionStorage: store(), localStorage: store() });
});
import { CURRENT_MASTER_RULE, type BotFolder } from "../../api/duel";
import { botChoice, botRules, matchBanList, matchRules } from "./lobbyMemory";

const folders: BotFolder[] = [
  { id: "f2008", name: "March 2008", banListId: 7, banList: "March 2008", decks: 4 },
  { id: "fempty", name: "Empty", banListId: null, banList: null, decks: 0 },
];

describe("the bot lobby's last duel (YGO-270)", () => {
  it("opens on the defaults before any duel", () => {
    expect(botRules(null, 8000)).toEqual({ lp: "8000", botLp: "8000", hand: "5", draw: "1", first: "COIN",
      masterRule: CURRENT_MASTER_RULE, hardBot: false, reveal: false });
    expect(botChoice(null, "d1", folders)).toBeNull();
  });

  it("brings back the rules whatever deck is preselected", () => {
    const r = botRules({ deck: "other", startingLp: 4000, botLp: 16000, startingHand: 6, drawPerTurn: 2, firstPlayer: "BOT",
      masterRule: 3, hardBot: true }, 8000);
    expect(r).toMatchObject({ lp: "4000", botLp: "16000", hand: "6", draw: "2", first: "BOT", masterRule: 3, hardBot: true });
  });

  it("reads settings kept before a field existed as its default", () => {
    // A duel from before YGO-263 and YGO-189: no hardBot or masterRule.
    expect(botRules({ deck: "d1", startingLp: 8000 }, 8000)).toMatchObject({ hardBot: false, masterRule: CURRENT_MASTER_RULE, first: "COIN" });
    expect(botRules({ deck: "d1", masterRule: 9, firstPlayer: "NOBODY" as never }, 8000)).toMatchObject({ masterRule: CURRENT_MASTER_RULE, first: "COIN" });
  });

  it("brings back the bot's deck and the ban list only with the same deck of yours", () => {
    const b = { deck: "d1", opponent: "zombies", banList: 7, random: null, botFormat: false };
    expect(botChoice(b, "d1", folders)).toMatchObject({ opponent: "zombies", banList: 7 });
    expect(botChoice(b, "d2", folders)).toBeNull();
    // No ban list is a choice too.
    expect(botChoice({ deck: "d1", banList: null }, "d1", folders)?.banList).toBeNull();
  });

  it("brings back what a random bot deck was drawn from, unless it's gone", () => {
    expect(botChoice({ deck: "d1", random: "BOT", botFolder: "f2008", botFormat: false }, "d1", folders))
      .toMatchObject({ random: "BOT", botFolder: "f2008", botFormat: false, opponent: null });
    expect(botChoice({ deck: "d1", random: "BOT", botFormat: true }, "d1", folders)).toMatchObject({ botFolder: null, botFormat: true });
    // A folder deleted or emptied since: any bot deck, not a folder that isn't there.
    expect(botChoice({ deck: "d1", random: "BOT", botFolder: "fempty", botFormat: false }, "d1", folders)).toMatchObject({ botFolder: null });
    // No bot decks at all now: the lobby's default category.
    expect(botChoice({ deck: "d1", random: "BOT" }, "d1", [])?.random).toBeNull();
    expect(botChoice({ deck: "d1", random: "GAUNTLET" }, "d1", folders)?.random).toBe("GAUNTLET");
  });
});

describe("the match lobby's last match (YGO-270)", () => {
  it("opens on the defaults before any match", () => {
    expect(matchRules(null, 8000, [60, 180])).toEqual({ lp: "8000", hand: "5", draw: "1", bestOf: 1, clock: false, clockSeconds: 180,
      firstTurn: "RPS", masterRule: CURRENT_MASTER_RULE });
    expect(matchBanList(null, "d1")).toBeUndefined();
  });

  it("brings back the rules, the clock among the lobby's choices", () => {
    const p = { deck: "d1", settings: { banList: 7, startingLp: 4000, bestOf: 3, turnSeconds: 60, firstTurn: "COIN" as const, masterRule: 2 } };
    expect(matchRules(p, 8000, [60, 180])).toMatchObject({ lp: "4000", bestOf: 3, clock: true, clockSeconds: 60, firstTurn: "COIN", masterRule: 2 });
    expect(matchRules({ deck: "d1", settings: { bestOf: 1, turnSeconds: 45 } }, 8000, [60, 180])).toMatchObject({ clock: false, clockSeconds: 180 });
    expect(matchRules({ deck: "d1", settings: null }, 8000, [60])).toMatchObject({ bestOf: 1, lp: "8000" });
  });

  it("brings back the ban list only with the same deck", () => {
    const p = { deck: "d1", settings: { bestOf: 1, banList: null } };
    expect(matchBanList(p, "d1")).toBeNull();
    expect(matchBanList(p, "d2")).toBeUndefined();
  });
});
