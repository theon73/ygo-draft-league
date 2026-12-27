import { type BotFolder, CURRENT_MASTER_RULE, type DeckSource, type LobbySettings, type MatchSettings } from "../../api/duel";

/**
 * What a duel lobby opens on (YGO-270; Theo: "my next bot game should have those selected again"): the settings of the
 * last bot duel or match you started, kept by the server so every device agrees. The rules come back whichever deck
 * is preselected; the ban list and the bot's deck only with the same deck of yours, since another deck brings its
 * own list (a 2017 deck shouldn't keep a 2008 one). Every field may be missing in settings kept before it existed:
 * missing ones keep the lobby's default.
 */

const SOURCES: DeckSource[] = ["GAUNTLET", "EDITOR", "BOT"];
const FIRST = ["COIN", "ME", "BOT"] as const;

/** A whole number as the lobby's fields keep it (text), or the field's default. */
const text = (n: unknown, fallback: string) => (typeof n === "number" && Number.isFinite(n) ? String(n) : fallback);
const masterRule = (n: unknown) => (typeof n === "number" && n >= 1 && n <= CURRENT_MASTER_RULE ? n : CURRENT_MASTER_RULE);

export interface BotRules {
  lp: string; botLp: string; hand: string; draw: string;
  first: (typeof FIRST)[number]; masterRule: number; hardBot: boolean; reveal: boolean;
}

/** The bot lobby's rules from its last duel, else the defaults. */
export function botRules(b: LobbySettings["bot"], defaultLp: number): BotRules {
  const lp = String(defaultLp);
  return {
    lp: text(b?.startingLp, lp), botLp: text(b?.botLp, lp), hand: text(b?.startingHand, "5"), draw: text(b?.drawPerTurn, "1"),
    first: FIRST.find((f) => f === b?.firstPlayer) ?? "COIN",
    masterRule: masterRule(b?.masterRule),
    hardBot: b?.hardBot === true,
    reveal: b?.reveal === true,
  };
}

/** The bot's side as it was: a deck it played (to find among its decks once they load), or what it drew from. */
export interface BotChoice {
  banList: number | null;
  opponent: string | null;       // look for it among the bot's decks; gone: random
  random: DeckSource | null;     // null: the lobby's default for your deck
  botFolder: string | null;
  botFormat: boolean;
}

/**
 * The bot's side and the ban list of the last duel, when {@code deck} (the deck the lobby preselected) is the one it
 * was played with; else null, and your deck's own choices stand. A folder that's gone, or bot decks when there are
 * none now, fall back to the default.
 */
export function botChoice(b: LobbySettings["bot"], deck: string, folders: BotFolder[]): BotChoice | null {
  if (!b || b.deck !== deck) return null;
  const botDecks = folders.some((f) => f.decks > 0);
  let random = SOURCES.find((s) => s === b.random) ?? null;
  if (random === "BOT" && !botDecks) random = null;
  const botFolder = random === "BOT" && folders.some((f) => f.id === b.botFolder && f.decks > 0) ? b.botFolder! : null;
  return {
    banList: b.banList ?? null,
    opponent: b.opponent ?? null,
    random,
    botFolder,
    // Drawing by the ban list's format is the bot lobby's default; it was off only for a folder or any format.
    botFormat: random !== "BOT" || (b.botFormat ?? !b.botFolder),
  };
}

export interface MatchRules {
  lp: string; hand: string; draw: string; bestOf: number; clock: boolean; clockSeconds: number;
  firstTurn: "RPS" | "COIN"; masterRule: number;
}

/** The match lobby's rules from its last match, else the defaults (the clock on, at its length, if that match had one). */
export function matchRules(p: LobbySettings["player"], defaultLp: number, clockChoices: number[]): MatchRules {
  const s: MatchSettings = p?.settings ?? {};
  const seconds = s.turnSeconds;
  return {
    lp: text(s.startingLp, String(defaultLp)), hand: text(s.startingHand, "5"), draw: text(s.drawPerTurn, "1"),
    bestOf: s.bestOf === 3 ? 3 : 1,
    clock: typeof seconds === "number" && clockChoices.includes(seconds),
    clockSeconds: typeof seconds === "number" && clockChoices.includes(seconds) ? seconds : 180,
    firstTurn: s.firstTurn === "COIN" ? "COIN" : "RPS",
    masterRule: masterRule(s.masterRule),
  };
}

/** The last match's ban list, when {@code deck} is the deck it was opened with; else undefined (your deck's own list). */
export function matchBanList(p: LobbySettings["player"], deck: string): number | null | undefined {
  return p && p.deck === deck ? p.settings?.banList ?? null : undefined;
}
