// The duel protocol (YGO-112): what the duel service sends over a duel's socket, and the league app's duel endpoints.
// The shapes mirror backend/duel-service (session.Views, engine.Board, engine.Message); its README describes them.
// Players in a board and in prompts are seats: 0 took the first turn. `seat` in the state says which one is you.

import { apiDelete, apiGet, apiPost } from "./client";

// ---- the league app's endpoints

export interface DuelResult {
  winner: number | null; // the spec's player (`player` in your state and summary); null for a draw
  /** TIMEOUT: the loser's turn clock ran out; ABANDONED: the loser left a duel against a person (both YGO-148). */
  reason: "LP" | "DECK_OUT" | "CARD_EFFECT" | "DRAW" | "CONCEDED" | "TIMEOUT" | "ABANDONED";
  coreReason: number | null;
  turns: number;
  lp: number[];
}

export interface DuelSummary {
  id: string;
  player: number;
  purpose: string; // PRACTICE, HAND_TEST (YGO-137), TEST, PERSON (a game against a person, YGO-148)
  opponent: string | null;
  status: "ACTIVE" | "FINISHED" | "VOID";
  result: DuelResult | null;
  createdAt: string;
  match: string | null; // a game of a match against a person: the match's lobby code
  opponentAvatar?: number | null; // YGO-259: against a person, their avatar's artwork (absent: none, or the bot)
  team?: string | null; // YGO-260: in a league match, your roster name there (absent elsewhere)
  opponentTeam?: string | null; // and your opponent's
  hardBot?: boolean; // YGO-269: against the hard bot (YGO-263); absent or false for duels from before it was kept
}

/**
 * Where a deck comes from: a Gauntlet draft, the deck editor (YGO-132; `id` is then a variant's, the base's included), or
 * the site's bot decks (YGO-150; `folders` is then its folder's name, `banListId` the folder's list).
 */
export type DeckSource = "GAUNTLET" | "EDITOR" | "BOT";

/** A folder of bot decks (YGO-150): its ban list is the lobby's default for its decks. */
export interface BotFolder { id: string; name: string; banListId: number | null; banList: string | null; decks: number }

/** A deck (YGO-127): one of yours, or one the bot can play. */
export interface PracticeDeck {
  id: string;
  name: string;                  // an editor variant: "Deck › Variant"
  owner: string | null;          // null for your editor decks
  mine: boolean;
  source: DeckSource;
  gauntlet: string | null;       // a Gauntlet deck's Gauntlet
  deckId: string | null;         // an editor deck's deck: its variants share it
  variant: string | null;        // an editor deck's variant (null: the base)
  folders: string[];             // an editor deck's folder path, outermost first
  tcgCutoff: string | null;      // a Gauntlet's pool; an editor deck's format cutoff, if any
  cards: number;                 // Main Deck
  banListId: number | null;      // the official list it's built for, if any (the lobby's default)
  view?: string | null;          // a bot deck's page in the deck editor, to look at its cards (YGO-227)
  draftedAt: string | null;      // a Gauntlet deck: when it was finished
}

/** The duel lobby's settings (YGO-127); everything but `deck` is optional. No `opponent`: a random deck of the pool. */
export interface PracticeSettings {
  deck: string;
  opponent?: string | null;
  random?: DeckSource | null;    // no opponent: the category to draw from (absent: the default for your deck)
  botFolder?: string | null;     // random bot decks: from this folder (absent: all of them)
  botFormat?: boolean;           // YGO-159: random bot decks from the folders of `banList`, in place of botFolder
  banList?: number | null;
  startingLp?: number;
  botLp?: number;
  startingHand?: number;
  drawPerTurn?: number;
  firstPlayer?: "COIN" | "ME" | "BOT";
  reveal?: boolean;              // site admins (YGO-151): see the bot's hand and Set cards
  masterRule?: number;           // YGO-189: 1 to 5; absent: the current one (5)
  hardBot?: boolean;             // YGO-263: the hard bot, which plays its options out before choosing; absent: today's bot
}

/**
 * The duel lobbies' last settings (YGO-270): the last bot duel's as it started, and the last match's (deck and rules)
 * as its lobby opened. Any field can be missing in settings kept before it existed.
 */
export interface LobbySettings {
  bot: Partial<PracticeSettings> | null;
  player: { deck?: string | null; settings?: MatchSettings | null } | null;
}

export interface BanViolation {
  card: string;
  status: "FORBIDDEN" | "LIMITED" | "SEMI_LIMITED";
  copies: number;
  allowed: number;
}

/** Both decks against a ban list; `opponent` is null for a random deck, then `randomDecks` counts the legal ones. */
export interface PracticeCheck {
  deck: BanViolation[];
  opponent: BanViolation[] | null;
  randomDecks: number;
  /** Cards the engine can't play (the duel is refused) and those outside its tested pools; null if the duel service can't say. */
  deckCards: CardNotes | null;
  opponentCards: CardNotes | null;
  /** The pools the engine is tested against, as the duel service names them (e.g. "tcg-2008-03-01"). */
  testedPools: string[];
}

export interface CardNotes { unplayable: string[]; untested: string[] }

export const duelApi = {
  list: () => apiGet<DuelSummary[]>("/duels"),
  remove: (id: string) => apiDelete(`/duels/${id}`),
  get: (id: string) => apiGet<DuelSummary>(`/duels/${id}`),
  practiceDecks: () => apiGet<PracticeDeck[]>("/duels/practice/decks"),
  practiceOpponents: (deck: string) => apiGet<PracticeDeck[]>(`/duels/practice/opponents?deck=${encodeURIComponent(deck)}`),
  botFolders: () => apiGet<BotFolder[]>("/duels/practice/bot-folders"),
  /** The decks you last duelled with, most recent first (YGO-159): bot duels and games against people. */
  recentDecks: () => apiGet<string[]>("/duels/practice/recent"),
  /** YGO-270: the lobbies' last settings, which they open on (null: none started from yet). */
  lobbySettings: () => apiGet<LobbySettings>("/duels/lobby-settings"),
  checkPractice: (deck: string, opponent: string | null, random: DeckSource | null, banList: number | null, botFolder: string | null = null,
                  botFormat = false) => {
    const q = new URLSearchParams({ deck });
    if (opponent) q.set("opponent", opponent);
    if (random) q.set("random", random);
    if (random === "BOT" && botFolder) q.set("botFolder", botFolder);
    if (random === "BOT" && botFormat) q.set("botFormat", "true");
    if (banList != null) q.set("banList", String(banList));
    return apiGet<PracticeCheck>(`/duels/practice/check?${q}`);
  },
  startPractice: (settings: PracticeSettings) => apiPost<{ id: string }>("/duels/practice", settings),
  /**
   * A hand test (YGO-137): your deck (a variant's id) against an opponent that does nothing, with chosen Main Deck cards
   * (card ids; one per copy) in your opening hand and the rest drawn; going second is 6 cards. It replaces your earlier
   * hand tests.
   */
  startHandTest: (deck: string, hand: number[] = [], second = false) => apiPost<{ id: string }>("/duels/hand-test", { deck, hand, second }),
  /** A new deal of a hand test, as a new duel (this one is deleted): the same settings, or with the hand or turn order changed. */
  newHand: (id: string, deal: { hand?: number[]; second?: boolean } = {}) => apiPost<{ id: string }>(`/duels/${id}/new-hand`, deal),
  /** A hand test's settings and its deck's Main Deck cards, for the duel page's hand slots. */
  handTest: (id: string) => apiGet<HandTestView>(`/duels/${id}/hand-test`),
  /** One turn of a finished duel of yours as you saw it (YGO-125). */
  replay: (id: string, turn: number) => apiGet<Replay>(`/duels/${id}/replay?turn=${turn}`),
  /**
   * What you may watch of a duel that isn't yours (YGO-194): its match (a game of one), or its player and the bot's deck
   * (a practice duel). 404 for any other duel.
   */
  watchable: (id: string) => apiGet<{ match: string | null; player: string | null; opponent: string | null; playerAvatar?: number | null }>(`/duels/${id}/watchable`),
  /** A spectator's connection to a practice duel against the bot (YGO-194): anyone signed in with its link. */
  watch: (id: string) => apiPost<{ socketPath: string; token: string; expiresAt: string }>(`/duels/${id}/watch`),
  connection: (id: string) => apiPost<{ socketPath: string; token: string; expiresAt: string }>(`/duels/${id}/connection`),
};

// ---- matches against a person (YGO-148)

export type FirstTurnMethod = "RPS" | "COIN" | "CHOICE";
export type Hand = "ROCK" | "PAPER" | "SCISSORS";

/** The Master Rules a duel can play (YGO-189), newest first: the current one is every duel's default. */
export const CURRENT_MASTER_RULE = 5;
export const MASTER_RULES: { value: number; label: string; hint: string }[] = [
  { value: 5, label: "Master Rule 5 (current)", hint: "2020 on" },
  { value: 4, label: "Master Rule 4", hint: "2017 to 2020: Link Monsters; Extra Deck summons go to an Extra Monster Zone" },
  { value: 3, label: "Master Rule 3", hint: "2014 to 2017: Pendulum Zones of their own, no Extra Monster Zones" },
  { value: 2, label: "Master Rule 2", hint: "2011 to 2014" },
  { value: 1, label: "Master Rule 1", hint: "before 2011" },
];

/** A match's rules, set by the host; all optional. */
export interface MatchSettings {
  banList?: number | null;
  startingLp?: number | null;
  startingHand?: number | null;
  drawPerTurn?: number | null;
  bestOf?: number;              // 1 or 3; a league match (YGO-192): the league's
  turnSeconds?: number | null;  // the turn clock; null: none
  firstTurn?: "RPS" | "COIN";
  masterRule?: number;          // YGO-189: 1 to 5; absent: the current one (5)
  playAll?: boolean;            // YGO-192, league matches: every game of the best-of is played
}

export interface MatchPerson { userId: string; name: string; avatarPasscode: number | null; team?: string | null } // team: roster name, league matches only (YGO-260)

/** Who goes first: being decided, or how the current or last game's first player was. Players: 0 the host, 1 the guest. */
export interface MatchDecision {
  method: FirstTurnMethod;
  yours: Hand | null;            // your hand this round of rock-paper-scissors
  opponentPlayed: boolean;
  host: Hand | null;             // both hands, once the round is decided
  guest: Hand | null;
  ties: { host: Hand; guest: Hand }[];
  heads: boolean | null;         // a coin toss: how it landed, once the host called (null until then)
  call: boolean | null;          // the host's call: true heads (null for a coin tossed before calls: heads)
  chooser: number | null;        // who chooses first or second: the winner of the hands or the toss, or the last game's loser
  first: number | null;          // who goes first, once decided
}

export interface MatchView {
  code: string;
  status: "OPEN" | "DECIDING" | "PLAYING" | "FINISHED" | "CANCELLED";
  host: MatchPerson;
  guest: MatchPerson | null;
  you: number | null;            // 0 the host, 1 the guest, null someone with the link
  settings: Required<Pick<MatchSettings, "bestOf" | "firstTurn">> & MatchSettings;
  banListName: string | null;
  yourDeck: string | null;
  hostWins: number;
  guestWins: number;
  decision: MatchDecision | null;
  duelId: string | null;         // the game being played
  // replayed (YGO-192): both agreed to replay it, so it doesn't count
  games: { duelId: string; status: string; winner: number | null; reason: DuelResult["reason"] | null; replayed?: boolean }[];
  winner: number | null;
  forfeitedBy: number | null;
  createdAt: string;
  gauntlet: { id: string; name: string } | null;   // a Gauntlet duel (YGO-149): its games count in the Gauntlet's results
  challenge: boolean;            // OPEN and reserved for the guest, who accepts or declines
  declined: boolean;             // the guest turned the challenge down
  rematch: string | null;        // a finished match's "Play again" match, once either player asked for it
  // YGO-192: the league match it plays (absent from older servers)
  league?: { leagueId: string; seasonId: string; matchId: string; league: string; where: string } | null;
  replay?: { by: number; duel: string } | null;   // a request to replay a game, waiting for the other player's answer
  canReplay?: boolean;           // a game can be asked to be replayed now (the one being played, or the last one)
  yourDeckId?: string | null;    // your deck, to change it between games (YGO-192)
  // YGO-205: closed because nobody accepted it within a day (CANCELLED) or no game was played in 7 days (FINISHED, no winner)
  expired?: boolean;
  gameDeletedBy?: number | null; // YGO-269: the player who deleted its unfinished game, which closed it (expired too)
}

export const matchApi = {
  mine: () => apiGet<MatchView[]>("/duels/matches"),
  get: (code: string) => apiGet<MatchView>(`/duels/matches/${encodeURIComponent(code)}`),
  /** A spectator's connection to one of the match's games (YGO-193): anyone signed in with the link. */
  watch: (code: string, duelId: string) =>
    apiPost<{ socketPath: string; token: string; expiresAt: string }>(
      `/duels/matches/${encodeURIComponent(code)}/games/${encodeURIComponent(duelId)}/watch`),
  create: (deck: string, settings: MatchSettings) => apiPost<MatchView>("/duels/matches", { deck, settings }),
  /** A Gauntlet duel (YGO-149): {@code opponent} is their Gauntlet player id. */
  challenge: (gauntlet: string, opponent: string, settings: MatchSettings) =>
    apiPost<MatchView>("/duels/matches/challenge", { gauntlet, opponent, settings }),
  rematch: (code: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/rematch`),
  decline: (code: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/decline`),
  people: () => apiGet<MatchPerson[]>("/duels/matches/people"),
  join: (code: string, deck?: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/join`, { deck }),
  play: (code: string, hand: Hand) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/play`, { hand }),
  call: (code: string, heads: boolean) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/call`, { heads }),
  choose: (code: string, goFirst: boolean) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/choose`, { goFirst }),
  start: (code: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/start`),
  /** YGO-260: {@code joinInstead}, when they'd already invited you to their open lobby: nothing sent, join theirs. */
  invite: (code: string, userId: string) =>
    apiPost<{ joinInstead?: string | null }>(`/duels/matches/${encodeURIComponent(code)}/invite`, { userId }),
  cancel: (code: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/cancel`),
  forfeit: (code: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/forfeit`),
  /** YGO-269: deletes a casual match's unfinished game, for both players; {@code match} is null when the match went too. */
  deleteGame: (code: string) => apiDelete<{ match: MatchView | null }>(`/duels/matches/${encodeURIComponent(code)}/game`),
  /** YGO-192: a league match on the site, the one already started for it or a new one with your deck. */
  league: (leagueId: string, seasonId: string, matchId: string, body: { deck?: string; turnSeconds?: number | null; firstTurn?: "RPS" | "COIN" }) =>
    apiPost<MatchView>(`/duels/matches/league/${leagueId}/${seasonId}/${matchId}`, body),
  leagueCheck: (leagueId: string, seasonId: string, matchId: string, deck: string) =>
    apiGet<string[]>(`/duels/matches/league/${leagueId}/${seasonId}/${matchId}/check?deck=${encodeURIComponent(deck)}`),
  changeDeck: (code: string, deck: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/deck`, { deck }),
  askReplay: (code: string) => apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/replay`),
  answerReplay: (code: string, accept: boolean) =>
    apiPost<MatchView>(`/duels/matches/${encodeURIComponent(code)}/replay/answer`, { accept }),
};

/** A hand test as its duel page shows it (YGO-137). */
export interface HandTestView {
  deck: string;
  hand: number[];      // the chosen cards, by card id, one per copy
  second: boolean;     // 6 cards instead of 5
  cards: { cardId: number; name: string; passcode: number; copies: number }[];   // the Main Deck
}

// ---- the socket's messages

export interface CardRef {
  code: number; // the catalog passcode; 0 when you can't see the card
  name?: string;
  /** The card's type bits (TYPE), on a prompt's cards since YGO-201; absent from older duel services. */
  type?: number;
  controller: number;
  location: number;
  sequence: number;
  position: number;
}

export interface BoardCard extends CardRef {
  known: boolean;
  type: number;
  level: number;
  attribute: number;
  race: number;
  attack: number;
  defense: number;
  monster: boolean;
  spell: boolean;
  trap: boolean;
  // YGO-123: what's on and around the card. Places only (code 0): find the card on the board by its place.
  counters?: Counter[];
  equippedTo?: CardRef | null; // an Equip Card's monster
  targets?: CardRef[]; // a card's continuing targets (Call of the Haunted's monster, Spellbinding Circle's)
  turnCounter?: number; // turns counted on the card (Wave-Motion Cannon's charge)
  // YGO-188: an Xyz Monster's materials (top first; public to both players) and a Pendulum card's Scales.
  materials?: { code: number; name?: string }[];
  lscale?: number;
  rscale?: number;
  /** Whose card it is (YGO-254): differs from `controller` for a card taken (Creature Swap, Snatch Steal); absent from older duel services. */
  owner?: number;
}

/** Counters of one kind on a card: `type` is the script's counter number (0x1 Spell Counter). */
export interface Counter {
  type: number;
  count: number;
}

/**
 * What counters are called, by number (without the 0x1000 "no permit" flag), for the ones the March 2008 pool uses;
 * the card's text names the rest. EDOPro's strings.conf isn't vendored.
 */
const COUNTER_NAMES: Record<number, string> = {
  0x1: "Spell Counter", 0x3: "Bushido Counter", 0x9: "Venom Counter", 0xe: "A-Counter", 0x19: "Fog Counter",
  0x1b: "Clock Counter", 0x25: "Chronicle Counter",
};

export function counterLabel(c: Counter): string {
  const name = COUNTER_NAMES[c.type & 0xfff] ?? "Counter";
  return `${c.count} ${name}${c.count === 1 ? "" : "s"}`;
}

export interface Side {
  monsters: (BoardCard | null)[]; // by zone: 5 Main Monster Zones, then the 2 Extra Monster Zones
  spells: (BoardCard | null)[]; // by zone: 5 Spell & Trap Zones, the Field Zone, 2 Pendulum Zones
  hand: BoardCard[]; // empty for the opponent: see handCount
  handCount: number;
  graveyard: BoardCard[];
  banished: BoardCard[];
  deckCount: number;
  extraCount: number;
  extra?: BoardCard[]; // your own Extra Deck (YGO-123); of the opponent's, its face-up cards (YGO-188: Pendulums)
  /** Replays only (YGO-154): the Main Deck in order, catalog passcodes, bottom first (the last is drawn next). */
  deck?: number[];
  /**
   * Live, your own side only (YGO-305): what's left of your Main Deck, every card, sorted by the server so it never says
   * where one lies (sequences are its own numbering). Not in a replay (which has `deck`) or a spectator's view.
   */
  deckCards?: BoardCard[];
  deckTop?: BoardCard | null; // the Main Deck's top card while face-up (YGO-183: Convulsion of Nature)
}

/** A deck as a player brought it to the duel: catalog passcodes. */
export interface BroughtDeck { main: number[]; extra: number[] }

/** One turn of a finished duel's replay (YGO-125). */
export interface Replay {
  turns: number;
  turn: number;
  steps: DuelState[];
  /**
   * YGO-154; absent from duel services before it: both decks as brought, and the names of their cards by passcode. A
   * sealed replay (YGO-291) has only your own.
   */
  decks?: { me: BroughtDeck; opponent?: BroughtDeck };
  /**
   * YGO-291 (Theo): the game's match, or its Gauntlet, isn't over, so the replay shows only what you saw live and only
   * your own deck. Absent once it's over.
   */
  sealed?: "match" | "gauntlet";
  names?: Record<string, string>;
}

export type DuelEvent =
  | { kind: "NewTurn"; player: number }
  | { kind: "NewPhase"; phase: number }
  // `ace` (YGO-243): this player's first face-up summon of their deck's ace in this duel; absent in older duels.
  | { kind: "Summoning"; type: number; card: CardRef; ace?: boolean }
  | { kind: "Chaining"; card: CardRef; player: number; description: number; descriptionText?: string; link: number }
  | { kind: "Attack"; attacker: CardRef; target: CardRef | null }
  | { kind: "Win"; player: number; reason: number }
  // YGO-115, for the animations. Codes are 0 where you can't see the card (the opponent's draws, searches and Sets).
  | { kind: "Move"; from: CardRef; to: CardRef; reason: number }
  // YGO-254: the face-up card whose effect moves the next Move's card without a chain link of its own (Meltiel).
  | { kind: "Cause"; by: CardRef }
  | { kind: "PosChange"; card: CardRef; previousPosition: number }
  | { kind: "Draw"; player: number; cards: CardRef[] }
  | { kind: "LifePoints"; type: number; player: number; amount: number } // type 91 damage, 92 recover, 100 a cost
  | { kind: "ChainLink"; type: number; link: number } // type 72 resolving, 73 resolved, 75 negated, 76 effect negated
  | { kind: "ChainEnd" }
  // YGO-116: coins (1 heads, 0 tails; type 130) or dice (1-6; type 131), and a Deck shuffled.
  | { kind: "Toss"; type: number; player: number; results: number[] }
  | { kind: "ShuffleDeck"; player: number }
  // YGO-183: cards an effect showed `player` (Mind Haxorz, Seal of the Ancients, a revealed hand card). Codes are 0
  // where the cards were shown to the other player and you can't see them.
  | { kind: "Confirm"; player: number; cards: CardRef[] }
  // YGO-121: a declaration (hint 6 a Type, 7 an Attribute: value is the bits; 8 a card: code and name; 9 a number).
  | { kind: "Hint"; hint: number; player: number; value: number; code: number; name?: string }
  // YGO-255: an option a player picked for an effect (the Type an Ordeal of a Traveler's attacker calls); the text is
  // absent for an option the duel service has no words for.
  | { kind: "Chose"; player: number; description: number; descriptionText?: string }
  // YGO-255: cards `player` picked at random (Ordeal of a Traveler, from the defender's hand), where they were then.
  // Codes are 0 for cards you can't see.
  | { kind: "RandomPick"; player: number; cards: CardRef[] };

export interface Board {
  seat: number;
  turnPlayer: number;
  phase: number;
  turn: number;
  lp: number[]; // by seat
  me: Side;
  opponent: Side;
  chain: { code: number; name?: string; player: number; description: number; descriptionText?: string; targets?: CardRef[] }[];
  recent: DuelEvent[];
}

export interface Activatable {
  card: CardRef;
  description: number;
  descriptionText?: string;
  clientMode: number;
}

export type Prompt =
  | { kind: "SelectIdleCmd"; player: number; summonable: CardRef[]; specialSummonable: CardRef[]; repositionable: CardRef[];
      monsterSettable: CardRef[]; spellSettable: CardRef[]; activatable: Activatable[]; canBattle: boolean; canEnd: boolean;
      canShuffle: boolean }
  | { kind: "SelectBattleCmd"; player: number; activatable: Activatable[]; attackers: { card: CardRef; canAttackDirectly: boolean }[];
      canMain2: boolean; canEnd: boolean }
  | { kind: "SelectEffectYesNo"; player: number; card: CardRef; description: number; descriptionText?: string }
  | { kind: "SelectYesNo"; player: number; description: number; descriptionText?: string }
  | { kind: "SelectOption"; player: number; options: number[]; optionTexts: (string | null)[] }
  | { kind: "SelectCard"; player: number; cancelable: boolean; min: number; max: number; cards: CardRef[]; selectHint?: number }
  | { kind: "SelectUnselectCard"; player: number; finishable: boolean; cancelable: boolean; min: number; max: number; selectHint?: number;
      select: CardRef[]; unselect: CardRef[] }
  | { kind: "SelectChain"; player: number; specialCount: number; forced: boolean; hintTiming: number;
      opponentHintTiming: number; chains: Activatable[] }
  | { kind: "SelectPlace"; player: number; count: number; blockedZones: number; disableField: boolean }
  | { kind: "SelectPosition"; player: number; code: number; name?: string; positions: number }
  | { kind: "SelectTribute"; player: number; cancelable: boolean; min: number; max: number;
      cards: { card: CardRef; releaseParam: number }[] }
  | { kind: "SelectCounter"; player: number; counterType: number; count: number; cards: { card: CardRef; counters: number }[] }
  | { kind: "SelectSum"; player: number; atLeast: boolean; target: number; min: number; max: number;
      mustSelect: { card: CardRef; param: number }[]; cards: { card: CardRef; param: number }[] }
  | { kind: "SortCards"; player: number; chain: boolean; cards: CardRef[] }
  | { kind: "AnnounceRace"; player: number; count: number; available: number }
  | { kind: "AnnounceAttribute"; player: number; count: number; available: number }
  | { kind: "AnnounceCard"; player: number; opcodes: number[] }
  | { kind: "AnnounceNumber"; player: number; options: number[] }
  | { kind: "RockPaperScissors"; player: number };

export interface DuelState {
  type: "state";
  duel: string;
  seat: number;
  /** Your player in the duel (whose result is whose); absent from duel services before YGO-148, when it was always 0. */
  player?: number;
  seq: number;
  status: "ACTIVE" | "FINISHED" | "VOID";
  board: Board;
  prompt: Prompt | null;
  waitingFor: "you" | "opponent" | null;
  result: DuelResult | null;
  /** The opponent's hand, Set cards and Extra Deck are shown (YGO-151): a revealed bot duel (admins), or any replay. */
  revealed?: boolean;
  /** The rules preset (YGO-189): "MR1".."MR5" or "GOAT"; absent from duel services before it (Master Rule 5). */
  ruleset?: string;
  // Live duels only (YGO-148), absent in replays:
  /** Your opponent is a person, not a bot. */
  opponentHuman?: boolean;
  /** The turn clock: its limit (seconds), each side's time left this turn (ms, when sent), and whose is running. */
  clock?: { limit: number; me: number; opponent: number; running: "you" | "opponent" | null };
  /** How long a person opponent has been away (ms, when sent); null while they're connected. */
  opponentAway?: number | null;
  /** How long they must be away before you can claim the win (seconds). */
  claimAfter?: number;
  /** The prompt is a "respond?" that Automatic would pass: your Bluff setting passes it after a pause. */
  passable?: boolean;
  /**
   * A spectator's state (YGO-193): from player 0's side (a match's host), only what's public, never a prompt. "you" and
   * "me" in `waitingFor` and `clock` are player 0, "opponent" player 1.
   */
  spectator?: boolean;
  /** For a spectator: by player, how long each has been away (ms, when sent); null while connected. */
  away?: (number | null)[];
}

/** The opponent's moves, your view after each, to play back before the state that follows (YGO-112). */
export interface Declarable {
  query: string;
  cards: { code: number; name: string }[];
}

export type ServerMessage =
  | DuelState
  | { type: "steps"; steps: DuelState[] }
  | ({ type: "declarable" } & Declarable) // the answer to a card-name search for an AnnounceCard prompt
  | { type: "error"; message: string };

/** An answer's JSON (its shape per prompt: the duel service's AnswerCodec). */
export type Answer = Record<string, unknown>;

// ---- the core's numbers (ocgapi_constants.h)

export const LOCATION = { DECK: 0x01, HAND: 0x02, MZONE: 0x04, SZONE: 0x08, GRAVE: 0x10, REMOVED: 0x20, EXTRA: 0x40 } as const;
export const POS = { FACEUP_ATTACK: 0x1, FACEDOWN_ATTACK: 0x2, FACEUP_DEFENSE: 0x4, FACEDOWN_DEFENSE: 0x8 } as const;
export const TYPE = {
  MONSTER: 0x1, SPELL: 0x2, TRAP: 0x4, FUSION: 0x40, RITUAL: 0x80, SYNCHRO: 0x2000, QUICKPLAY: 0x10000, FIELD: 0x80000,
  XYZ: 0x800000, PENDULUM: 0x1000000, LINK: 0x4000000,
} as const;

/** A Pendulum card's Scale as it reads: one number, or "left / right" for the rare card whose two differ (YGO-188). */
export function scaleLabel(c: { lscale?: number; rscale?: number }): string {
  const l = c.lscale ?? 0, r = c.rscale ?? 0;
  return l === r ? `${l}` : `${l} / ${r}`;
}

/** The names of an Xyz Monster's materials, for a tooltip or the card panel (YGO-188). */
export function materialNames(c: { materials?: { name?: string }[] }): string {
  return (c.materials ?? []).map((m) => m.name ?? "a card").join(", ");
}

export const REASON = { DESTROY: 0x1, RELEASE: 0x2, BATTLE: 0x20, SPSUMMON: 0x800 } as const; // RELEASE: Tributed
export const MSG = { SUMMONING: 60, DAMAGE: 91, RECOVER: 92, PAY_LPCOST: 100, TOSS_COIN: 130, TOSS_DICE: 131, CHAIN_SOLVING: 72, CHAIN_SOLVED: 73, CHAIN_NEGATED: 75, CHAIN_DISABLED: 76 } as const;

export function isFaceDown(position: number): boolean {
  return (position & (POS.FACEDOWN_ATTACK | POS.FACEDOWN_DEFENSE)) !== 0;
}

export function isDefense(position: number): boolean {
  return (position & (POS.FACEUP_DEFENSE | POS.FACEDOWN_DEFENSE)) !== 0;
}

export function phaseName(phase: number): string {
  if (phase === 0x1) return "Draw Phase";
  if (phase === 0x2) return "Standby Phase";
  if (phase === 0x4) return "Main Phase 1";
  if (phase >= 0x8 && phase <= 0x80) return "Battle Phase";
  if (phase === 0x100) return "Main Phase 2";
  if (phase === 0x200) return "End Phase";
  return "";
}

export const LOCATION_NAMES: Record<number, string> = {
  [LOCATION.DECK]: "Deck", [LOCATION.HAND]: "hand", [LOCATION.MZONE]: "Monster Zone", [LOCATION.SZONE]: "Spell & Trap Zone",
  [LOCATION.GRAVE]: "Graveyard", [LOCATION.REMOVED]: "banished", [LOCATION.EXTRA]: "Extra Deck",
};

export const ATTRIBUTES: [number, string][] = [
  [0x01, "EARTH"], [0x02, "WATER"], [0x04, "FIRE"], [0x08, "WIND"], [0x10, "LIGHT"], [0x20, "DARK"], [0x40, "DIVINE"],
];

/** The names of the bits set in {@code value}, from a table like ATTRIBUTES or RACES. */
/** What a player declared or chose (YGO-121, YGO-255), in words: "Spell Cards", "Dragon", "DARK", "Mirror Force", "4". */
export function declared(e: Extract<DuelEvent, { kind: "Hint" | "Chose" }>): string {
  if (e.kind === "Chose") return e.descriptionText ?? "an option";
  return e.hint === 6 ? bitNames(RACES, e.value) : e.hint === 7 ? bitNames(ATTRIBUTES, e.value)
    : e.hint === 8 ? (e.name ?? "a card") : String(e.value);
}

export function bitNames(table: [number, string][], value: number): string {
  return table.filter(([bit]) => (value & bit) !== 0).map(([, name]) => name).join(", ") || String(value);
}

export const RACES: [number, string][] = [
  [0x1, "Warrior"], [0x2, "Spellcaster"], [0x4, "Fairy"], [0x8, "Fiend"], [0x10, "Zombie"], [0x20, "Machine"],
  [0x40, "Aqua"], [0x80, "Pyro"], [0x100, "Rock"], [0x200, "Winged Beast"], [0x400, "Plant"], [0x800, "Insect"],
  [0x1000, "Thunder"], [0x2000, "Dragon"], [0x4000, "Beast"], [0x8000, "Beast-Warrior"], [0x10000, "Dinosaur"],
  [0x20000, "Fish"], [0x40000, "Sea Serpent"], [0x80000, "Reptile"], [0x100000, "Psychic"], [0x200000, "Divine-Beast"],
  [0x400000, "Creator God"], [0x800000, "Wyrm"], [0x1000000, "Cyberse"], [0x2000000, "Illusion"],
];

/** The same card in a prompt and on the board: same controller, place and zone. */
export function sameCard(a: CardRef, b: CardRef): boolean {
  return a.controller === b.controller && a.location === b.location && a.sequence === b.sequence;
}
