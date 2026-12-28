import { describe, expect, it } from "vitest";
import { opensOverview } from "./LeagueSkeletons";

describe("opensOverview", () => {
  it("is true for the addresses that land on a league's Overview", () => {
    expect(opensOverview("/leagues/KYLedZBY")).toBe(true);
    expect(opensOverview("/leagues/KYLedZBY/")).toBe(true);
    expect(opensOverview("/leagues/KYLedZBY/seasons/ZWDWqOeG")).toBe(true);
    expect(opensOverview("/leagues/KYLedZBY/seasons/ZWDWqOeG/overview")).toBe(true);
  });

  it("is false for a league's other pages, the new-league wizard and the list", () => {
    expect(opensOverview("/leagues/KYLedZBY/seasons/ZWDWqOeG/rosters")).toBe(false);
    expect(opensOverview("/leagues/KYLedZBY/seasons/ZWDWqOeG/overview/x")).toBe(false);
    expect(opensOverview("/leagues/KYLedZBY/settings")).toBe(false);
    expect(opensOverview("/leagues/new")).toBe(false);
    expect(opensOverview("/leagues")).toBe(false);
  });
});
