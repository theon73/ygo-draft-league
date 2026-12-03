// Gauntlet presets on the client (YGO-73, YGO-75): the backend's built-in ids, the card pool built-ins start on, and the
// name a new Gauntlet starts with. Shared by the quick start page and the New Gauntlet page.

export const STANDARD_PRESET = "standard";
export const PURE_RANDOM_PRESET = "pure-random";

/** The card pool new Gauntlets start on: cards to March 1, 2008 (the March 2008 list's date). */
export const DEFAULT_LIST_DATE = "2008-03-01";

/** "Theo - 4821": the player's name and a short random number, renamable from the Gauntlet page. */
export function newGauntletName(displayName: string) {
  return `${displayName} - ${1000 + Math.floor(Math.random() * 9000)}`;
}
