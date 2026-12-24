import { apiDelete, apiGet, apiPost, apiPut, type BanStatus, inOwnLibrary } from "./client";

// Your decks and deck folders (YGO-128, docs/deck-editor-plan.md). All private to you.

export interface DeckCard {
  cardId: number;
  name: string;
  cardType: string;
  frameType: string;
  race: string;
  attribute: string | null;
  level: number | null;
  rank: number | null;
  linkRating: number | null;
  atk: number | null;
  def: number | null;
  passcodes: number[];
  /** First TCG release (null: never released in the TCG), for the release-date check (YGO-130). */
  tcgDate: string | null;
}

/** One card in one artwork, with its copies. */
export interface DeckEntry { card: DeckCard; passcode: number; copies: number }

export interface DeckSummary {
  id: string;
  name: string;
  folderId: string | null;
  coverPasscode: number | null;
  coverChosen: boolean;
  main: number;
  extra: number;
  side: number;
  variants: number;
  createdAt: string;
  updatedAt: string;
  deletedAt: string | null;
  /** Where the deck shows when the library is divided by ban list (YGO-223): the base (`variantId` null) under the deck's
   * format, then each variant with a ban list of its own under that list. `group` is a `FormatGroup.key`. */
  formats: { group: string; variantId: string | null; variantName: string | null }[];
}

/** A group of the by-ban-list view (YGO-223): `list:<id>`, `season:<id>` (named after its league) or `none`; lists newest
 * first, then leagues, then none. `date`: the list's. */
export interface FormatGroup { key: string; name: string; date: string | null; official: boolean; league: string | null }

export interface DeckFolder { id: string; parentId: string | null; name: string; banListId: number | null } // banListId: a top-level folder's ban list, its decks' format (YGO-153)

export interface DeckLibrary { folders: DeckFolder[]; decks: DeckSummary[]; deleted: DeckSummary[]; formats: FormatGroup[] }

export interface DeckView {
  id: string;
  name: string;
  folderId: string | null;
  cover: { cardId: number; passcode: number } | null;
  coverPasscode: number | null;
  /**
   * The deck's ace (YGO-243): the monster whose first summon in a duel gets an intro on the duel screen. Until you
   * choose (`aceChosen`), it is the chosen cover when that card is a monster.
   */
  ace?: { cardId: number; passcode: number } | null;
  aceChosen?: boolean;
  main: DeckEntry[];
  extra: DeckEntry[];
  side: DeckEntry[];
  /** The base first, then the named variants (YGO-131). */
  variants: DeckVariantView[];
  /** How many times the list has been saved; the editor sends it back with its next save (YGO-129). */
  version: number;
  /** What the deck is built for (YGO-130); null: no format. */
  format: DeckFormat | null;
  createdAt: string;
  updatedAt: string;
  /** YGO-227: a [Bot Decks] deck shown to a player who isn't a site admin: look, export and copy, no changes. */
  readOnly?: boolean;
}

/**
 * A deck's format: a ban list and a release cutoff (`tcgCutoff` its own, `cutoff` the one that applies: its own, else the
 * list's date). `unavailable`: a league's list (or season) you're no longer in. Or a league season (YGO-133): `season`
 * set and the rest empty, since the season's pool and rules take the list's and cutoff's place.
 */
export interface DeckFormat {
  banListId: number | null;
  banList: string | null;
  listDate: string | null;
  official: boolean;
  league: string | null;
  tcgCutoff: string | null;
  cutoff: string | null;
  unavailable: boolean;
  season: SeasonFormat | null;
}

export type SeasonStatus = "SETUP" | "DRAFTING" | "ACTIVE" | "COMPLETE";

/**
 * The season a deck is built for (pinned: it never moves on its own). `player`: you play in it, so your roster counts.
 * `newerSeasonId` / `newerSeason`: the season the league now opens on, when it's newer (the editor offers to move).
 */
export interface SeasonFormat {
  leagueId: string;
  league: string;
  seasonId: string;
  name: string;
  status: SeasonStatus;
  player: boolean;
  newerSeasonId: string | null;
  newerSeason: string | null;
}

/** A season you can build a deck for: every season of your leagues. `current`: the one its league opens on. */
export interface SeasonChoice {
  leagueId: string;
  league: string;
  seasonId: string;
  name: string;
  status: SeasonStatus;
  player: boolean;
  current: boolean;
}

/** Why a season allows other than 3 copies of a card. */
export type LimitWhy = "FORBIDDEN" | "LIMITED" | "SEMI_LIMITED" | "SOFT_BANNED" | "LEAGUE_LIMIT";

/**
 * A season's rules as a deck sees them (YGO-133). Keys of the maps are card ids (strings in JSON). `pool`: the cards in
 * the season's pool now; `limits`: pool cards allowed other than 3 copies; `mine`: your roster (empty when you don't
 * play); `others`: cards on other players' rosters, with their names.
 */
export interface DeckRules {
  leagueId: string;
  league: string;
  seasonId: string;
  season: string;
  status: SeasonStatus;
  banList: string | null;
  player: boolean;
  pool: number[];
  limits: Record<string, { max: number; why: LimitWhy }>;
  banStatuses: Record<string, BanStatus>;
  mine: number[];
  others: Record<string, string>;
}

/** A list you can check against: official ones, and your leagues' own (`league` names it). */
export interface BanListChoice { id: number; name: string; effectiveDate: string | null; official: boolean; league: string | null }

/** A list's statuses by card id (as JSON, the keys are strings). */
export interface BanListRules { id: number; name: string; effectiveDate: string | null; statuses: Record<string, BanStatus> }

export interface LegalIn { banListId: number; name: string; effectiveDate: string; legal: boolean }

/** A variant: the base (no changes) or its changes; section in capitals as the server sends it. */
export interface DeckVariantView {
  id: string;
  name: string;
  base: boolean;
  changes: { section: "MAIN" | "EXTRA" | "SIDE"; card: DeckCard; passcode: number; copies: number; stale: boolean }[];
  /** The variant's own ban list (YGO-222), its cutoff the list's date; null: it follows the deck's format (the base always). */
  format: DeckFormat | null;
}

export interface Saved { version: number; updatedAt: string }

const listEntry = (e: DeckEntry) => ({ cardId: e.card.cardId, passcode: e.passcode, copies: e.copies });

/** One variant's whole set of changes, as saved (YGO-131). */
export interface VariantChanges { id: string; changes: { section: string; cardId: number; passcode: number; copies: number }[] }

export interface ImportProblem { line: number; text: string; reason: string; suggestions: string[] }
export interface ImportPreview { format: "ydk" | "text"; main: DeckEntry[]; extra: DeckEntry[]; side: DeckEntry[]; problems: ImportProblem[] }
export interface Created { id: string; problems: ImportProblem[] }
export interface CardHit { deckId: string; cards: string[] }

/** How many days a deleted deck can be restored for. */
/** A combo (YGO-135): slots, each filled by any one of its cards; extra slots are optional ("with an extra"). */
export interface ComboSlot { cardIds: number[]; extra: boolean }
/** `id`: the combo's own, so groups can name it whatever its place or name. */
export interface Combo { id: string; name: string; slots: ComboSlot[] }
/** An "any of" group: the chance of hitting at least one of its combos (by id). */
export interface ComboGroup { name: string; comboIds: string[] }
/**
 * A card that draws `draws` more when it's seen, then discards `discards` (Graceful Charity: 3, 2). `needs`: when not
 * empty, it's only played while the hand holds one of these, which it uses up (Trade-In: a Level 8 monster);
 * `discards` are on top of that.
 */
export interface DrawMark {
  cardId: number; draws: number; discards: number; needs: number[];
  /** The need is paid after drawing (Common Charity, Allure of Darkness), so a drawn card can pay; else before (Trade-In). */
  needsAfterDraw: boolean;
}
/**
 * A deck's combos and draw cards, shared by its variants. `normalSummons`: cards that use your Normal Summon (Senju,
 * Manju); a combo can use at most one of them.
 */
export interface ComboSetup { combos: Combo[]; draws: DrawMark[]; normalSummons: number[]; levelCosts: LevelCost[]; groups: ComboGroup[] }
/** A card that, to fill a slot, tributes monsters from hand or field whose Levels total `levels` or more (End of the World: 8). */
export interface LevelCost { cardId: number; levels: number }
/** The setup with every card it names, including cards that aren't in the list on screen. */
export interface CombosView extends Omit<ComboSetup, "combos"> {
  /** `id` is null for combos saved before groups; the editor gives them one. */
  combos: (Omit<Combo, "id"> & { id: string | null })[];
  cards: DeckCard[];
}

export const KEEP_DELETED_DAYS = 30;

export const deckApi = {
  library: () => apiGet<DeckLibrary>("/decks"),
  get: (id: string) => apiGet<DeckView>(`/decks/${id}`),
  withCard: (q: string) => apiGet<CardHit[]>(`/decks/with-card?q=${encodeURIComponent(q)}`),
  create: (name: string, folderId: string | null, season: { leagueId: string; seasonId: string } | null = null) =>
    apiPost<Created>("/decks", { name, folderId, ...season }),
  preview: (content: string) => apiPost<ImportPreview>("/decks/import/preview", { content }),
  importDeck: (name: string, folderId: string | null, content: string) => apiPost<Created>("/decks/import", { name, folderId, content }),
  fromGauntlet: (playerId: string, folderId: string | null) => apiPost<Created>("/decks/from-gauntlet", { playerId, folderId }),
  /** The editor's autosave: the whole list; a 409 when the deck was saved elsewhere since `version`. */
  saveCards: (id: string, version: number, list: { main: DeckEntry[]; extra: DeckEntry[]; side: DeckEntry[] },
               variants: VariantChanges[] = [], keepalive = false) =>
    apiPut<Saved>(`/decks/${id}/cards`, {
      version, main: list.main.map(listEntry), extra: list.extra.map(listEntry), side: list.side.map(listEntry), variants,
    }, keepalive),
  createVariant: (id: string, name: string, from: string | null) =>
    apiPost<{ id: string; version: number }>(`/decks/${id}/variants`, { name, from }),
  renameVariant: (id: string, variantId: string, name: string) => apiPut(`/decks/${id}/variants/${variantId}/name`, { name }),
  deleteVariant: (id: string, variantId: string) => apiDelete(`/decks/${id}/variants/${variantId}`),
  orderVariants: (id: string, variantIds: string[]) => apiPut(`/decks/${id}/variants/order`, { variantIds }),
  copyOut: (id: string, variantId: string) => apiPost<Created>(`/decks/${id}/variants/${variantId}/copy-out`),
  setFormat: (id: string, banListId: number | null, tcgCutoff: string | null) => apiPut(`/decks/${id}/format`, { banListId, tcgCutoff }),
  /** Builds a variant for its own ban list (YGO-222); null: back to the deck's format. */
  setVariantFormat: (id: string, variantId: string, banListId: number | null) =>
    apiPut(`/decks/${id}/variants/${variantId}/format`, { banListId }),
  /** Builds the deck for a league season (YGO-133), in place of a list and cutoff. */
  setSeason: (id: string, leagueId: string, seasonId: string) => apiPut(`/decks/${id}/format`, { leagueId, seasonId }),
  seasons: () => apiGet<SeasonChoice[]>("/decks/seasons"),
  deckRules: (leagueId: string, seasonId: string) => apiGet<DeckRules>(`/leagues/${leagueId}/seasons/${seasonId}/deck-rules`),
  banLists: () => apiGet<BanListChoice[]>("/decks/ban-lists"),
  banListRules: (listId: number) => apiGet<BanListRules>(`/decks/ban-lists/${listId}`),
  legalIn: (id: string, variant: string | null = null) =>
    apiGet<LegalIn[]>(`/decks/${id}/legal-in${variant ? `?variant=${variant}` : ""}`),
  combos: (id: string) => apiGet<CombosView>(`/decks/${id}/combos`),
  saveCombos: (id: string, setup: ComboSetup, keepalive = false) => apiPut(`/decks/${id}/combos`, setup, keepalive),
  rename: (id: string, name: string) => apiPut(`/decks/${id}/name`, { name }),
  cover: (id: string, cover: { cardId: number; passcode: number } | null) =>
    apiPut(`/decks/${id}/cover`, cover ?? { cardId: null, passcode: null }),
  /** The deck's ace (YGO-243): a monster and which artwork; null for no ace. */
  ace: (id: string, ace: { cardId: number; passcode: number } | null) =>
    apiPut(`/decks/${id}/ace`, ace ?? { cardId: null, passcode: null }),
  duplicate: (id: string) => apiPost<Created>(`/decks/${id}/duplicate`),
  move: (deckIds: string[], folderId: string | null) => apiPut("/decks/folder", { deckIds, folderId }),
  remove: (deckIds: string[]) => apiPost("/decks/delete", { deckIds }),
  restore: (deckIds: string[]) => apiPost("/decks/restore", { deckIds }),
  text: async (id: string, variant: string | null = null) => {
    const res = await fetch(`/api/decks/${id}/deck.txt${variant ? `?variant=${variant}` : ""}`, { credentials: "include" });
    if (!res.ok) throw new Error(`${res.status} ${res.statusText}`);
    return res.text();
  },
  /**
   * A copy of a deck (or the variant on screen) in your own decks, unfiled (YGO-227: a [Bot Decks] deck you can only
   * look at): its .ydk, imported.
   */
  copyToMine: async (id: string, name: string, variant: string | null = null) => {
    const res = await fetch(`/api/decks/${id}/deck.ydk${variant ? `?variant=${variant}` : ""}`, { credentials: "include" });
    if (!res.ok) throw new Error(`${res.status} ${res.statusText}`);
    const ydk = await res.text();
    return inOwnLibrary(() => apiPost<Created>("/decks/import", { name: name.slice(0, 60), folderId: null, content: ydk }));
  },
  ydkUrl: (id: string, variant: string | null = null) => `/api/decks/${id}/deck.ydk${variant ? `?variant=${variant}` : ""}`,
  createFolder: (name: string, parentId: string | null) => apiPost<DeckFolder>("/deck-folders", { name, parentId }),
  /** A top-level folder's ban list (YGO-153): its decks' format, subfolders included; null: none. */
  setFolderBanList: (id: string, banListId: number | null) => apiPut(`/deck-folders/${id}/ban-list`, { banListId }),
  renameFolder: (id: string, name: string) => apiPut(`/deck-folders/${id}/name`, { name }),
  moveFolder: (id: string, parentId: string | null) => apiPut(`/deck-folders/${id}/parent`, { parentId }),
  removeFolder: (id: string) => apiDelete(`/deck-folders/${id}`),
};

export type Kind = "MONSTER" | "SPELL" | "TRAP";
export function kindOfType(cardType: string): Kind {
  if (cardType.startsWith("Spell")) return "SPELL";
  if (cardType.startsWith("Trap")) return "TRAP";
  return "MONSTER";
}

export const total = (entries: DeckEntry[]) => entries.reduce((s, e) => s + e.copies, 0);

/** Folders as a tree, children sorted by name; `depth` for indenting. */
export interface FolderNode extends DeckFolder { depth: number; children: FolderNode[] }
export function folderTree(folders: DeckFolder[]): FolderNode[] {
  const nodes = new Map<string, FolderNode>(folders.map((f) => [f.id, { ...f, depth: 0, children: [] }]));
  const roots: FolderNode[] = [];
  for (const n of nodes.values()) {
    const parent = n.parentId ? nodes.get(n.parentId) : undefined;
    (parent ? parent.children : roots).push(n);
  }
  const sort = (list: FolderNode[], depth: number) => {
    list.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: "base" }));
    for (const n of list) { n.depth = depth; sort(n.children, depth + 1); }
  };
  sort(roots, 0);
  return roots;
}

/** Depth-first, for flat lists such as a folder picker. */
export function flatten(tree: FolderNode[]): FolderNode[] {
  return tree.flatMap((n) => [n, ...flatten(n.children)]);
}

/** A folder and its ancestors' names, outermost first. */
export function folderPath(folders: DeckFolder[], id: string | null): DeckFolder[] {
  const byId = new Map(folders.map((f) => [f.id, f]));
  const out: DeckFolder[] = [];
  for (let f = id ? byId.get(id) : undefined; f; f = f.parentId ? byId.get(f.parentId) : undefined) out.unshift(f);
  return out;
}
