// Thin fetch wrapper. GETs that pages show go through api/cache.ts (shared requests, last answers kept, YGO-214).

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

// Which deck library the Decks page shows (YGO-153): your own, or (site admins) the shared [Bot Decks] library. The
// backend reads it from a header on deck calls; a deck's own page needs none, since the backend knows whose deck it is.
// Kept for the tab, so coming back to the Decks page shows the same library.
export type LibraryChoice = "mine" | "bots";
let deckLibrary: LibraryChoice = sessionStorage.getItem("deckLibrary") === "bots" ? "bots" : "mine";
export const getDeckLibrary = () => deckLibrary;
export function setDeckLibrary(library: LibraryChoice) {
  deckLibrary = library;
  sessionStorage.setItem("deckLibrary", library);
}
/**
 * Runs {@code send} as a call to your own library, whichever the Decks page shows (YGO-227: copying a [Bot Decks] deck
 * into your decks). The header is read as the request starts, before {@code send}'s first await, so switching back
 * straight after is safe.
 */
export function inOwnLibrary<T>(send: () => Promise<T>): Promise<T> {
  const was = deckLibrary;
  deckLibrary = "mine";
  try {
    return send();
  } finally {
    deckLibrary = was;
  }
}
// YGO-227: the site admins, who edit the library (auth/session.tsx says), send the header on every deck call, so its
// decks' pages and actions work anywhere. Anyone else only looks: theirs carry it only while the Decks page is on
// screen, so a deck made elsewhere (a Gauntlet's copy, a duel's deck, a league's) is always their own.
let libraryEditor: boolean | null = null;   // null until the session is known: as an admin, so a reload of a library deck works
let libraryOnScreen = false;
export function setLibraryEditor(admin: boolean) {
  libraryEditor = admin;
}
export function showingDeckLibrary(on: boolean) {
  libraryOnScreen = on;
}
function libraryHeader(path: string): Record<string, string> {
  return deckLibrary === "bots" && (libraryEditor !== false || libraryOnScreen) && (path.startsWith("/decks") || path.startsWith("/deck-folders")) ? { "X-Deck-Library": "bots" } : {};
}

export async function apiGet<T>(path: string): Promise<T> {
  return JSON.parse(await apiGetText(path)) as T;
}

/** A GET's body as text: api/cache.ts compares it with the last answer, to keep the same object when nothing changed. */
export async function apiGetText(path: string): Promise<string> {
  const res = await fetch(`/api${path}`, { credentials: "include", headers: libraryHeader(path) });
  if (!res.ok) throw new ApiError(res.status, `${res.status} ${res.statusText}`);
  return res.text();
}

/** What identifies a GET's answer: its path, plus the deck library header when the backend reads it. */
export function requestKey(path: string): string {
  return libraryHeader(path)["X-Deck-Library"] ? `${path}#bots` : path;
}

// Spring Security's SPA CSRF mode: the backend sets a readable XSRF-TOKEN cookie, and every
// state-changing request must echo it in the X-XSRF-TOKEN header.
function csrfToken(): string | undefined {
  return document.cookie
    .split("; ")
    .find((c) => c.startsWith("XSRF-TOKEN="))
    ?.slice("XSRF-TOKEN=".length);
}

export async function apiPost<T = void>(path: string, body?: unknown): Promise<T> {
  return apiSend<T>("POST", path, body);
}

/** `keepalive`: the browser finishes the request even if the page is closed meanwhile (the deck editor's last save). */
export async function apiPut<T = void>(path: string, body?: unknown, keepalive = false): Promise<T> {
  return apiSend<T>("PUT", path, body, keepalive);
}

export async function apiPatch<T = void>(path: string, body?: unknown): Promise<T> {
  return apiSend<T>("PATCH", path, body);
}

export async function apiDelete<T = void>(path: string, body?: unknown): Promise<T> {
  return apiSend<T>("DELETE", path, body);
}

/** A file in a multipart POST (YGO-279: a sleeve or mat picture), as the form field `field`. */
export async function apiUpload<T = void>(path: string, file: Blob, filename: string, field = "file",
                                         fields: Record<string, string> = {}): Promise<T> {
  const form = new FormData();
  form.append(field, file, filename);
  for (const [k, v] of Object.entries(fields)) form.append(k, v);
  return apiSend<T>("POST", path, form);
}

// Told after every change (POST, PUT, PATCH, DELETE) the backend answered, whether it worked or not: api/cache.ts
// then refreshes every kept answer before showing it again (YGO-214). A refused change can still mean the page's data
// was out of date.
const changeListeners: Array<() => void> = [];
export function onApiChange(listener: () => void) {
  changeListeners.push(listener);
}

async function apiSend<T>(method: string, path: string, body?: unknown, keepalive = false): Promise<T> {
  try {
    return await apiSendOnce<T>(method, path, body, keepalive);
  } finally {
    changeListeners.forEach((l) => l());
  }
}

async function apiSendOnce<T>(method: string, path: string, body: unknown, keepalive: boolean): Promise<T> {
  const token = csrfToken();
  const res = await fetch(`/api${path}`, {
    method,
    credentials: "include",
    keepalive,
    headers: {
      ...libraryHeader(path),
      // A form sets its own Content-Type (multipart, with its boundary).
      ...(body !== undefined && !(body instanceof FormData) && { "Content-Type": "application/json" }),
      ...(token && { "X-XSRF-TOKEN": decodeURIComponent(token) }),
    },
    body: body === undefined ? undefined : body instanceof FormData ? body : JSON.stringify(body),
  });
  const text = await res.text();
  if (!res.ok) {
    // Our endpoints return {"message": "..."} for validation errors; show that when present.
    let message = `${res.status} ${res.statusText}`;
    try {
      message = (JSON.parse(text) as { message?: string }).message ?? message;
    } catch {
      /* not JSON */
    }
    throw new ApiError(res.status, message);
  }
  return (text ? JSON.parse(text) : undefined) as T;
}

// ---- Types mirroring backend DTOs ----

export interface SessionUser {
  displayName: string;
  avatarUrl: string | null;
  admin: boolean;
  identity: string; // provider:subject, what goes in APP_ADMINS
  avatar?: number | null; // profile avatar (a card art passcode, YGO-30)
  /** False until a player who signed up picks their username (YGO-83): the app asks before anything else. */
  usernameChosen?: boolean;
  /** Their public user id (YGO-83), for links to their own profile. */
  userId?: string | null;
}

/** Your username and name (YGO-83). First and last name are optional and shown only to friends. */
export interface MyProfile { username: string; firstName: string | null; lastName: string | null; usernameChosen: boolean }

export interface Session {
  user: SessionUser | null;
  providers: string[];
  devLogin: boolean;
  /** False in text-only mode (YGO-88): show cards by name and load no images. Older backends don't send it: true. */
  cardImages?: boolean;
}

export interface DevUser {
  subject: string;
  displayName: string;
  admin: boolean;
}

export interface SyncResult {
  status: string;
  startedAt: string;
  finishedAt: string | null;
  sourceVersion: string | null;
  cardsAdded: number | null;
  cardsUpdated: number | null;
  error: string | null;
}

// Explorer (temporary read-only views; see ExploreController)

export interface BanListInfo {
  id: number;
  name: string;
  effectiveDate: string;
  revision: number;
  forbidden: number;
  limited: number;
  semiLimited: number;
}

export interface ExploreSummary {
  cards: number;
  sets: number;
  prints: number;
  lastSync: {
    status: string;
    trigger: string;
    startedAt: string;
    finishedAt: string | null;
    sourceVersion: string | null;
    cardsAdded: number | null;
    cardsUpdated: number | null;
    error: string | null;
  } | null;
  banLists: BanListInfo[];
}

export interface CardPage {
  total: number;
  page: number;
  pageSize: number;
  items: { id: number; name: string; cardType: string; tcgDate: string; passcodes?: number[] }[];
}

export type BanStatus = "FORBIDDEN" | "LIMITED" | "SEMI_LIMITED";

export interface CardDetail {
  id: number;
  name: string;
  cardType: string;
  race: string;
  attribute: string | null;
  level: number | null;
  rank: number | null;
  linkRating: number | null;
  pendulumScale: number | null;
  atk: number | null;
  def: number | null;
  archetype: string | null;
  description: string;
  tcgDate: string;
  passcodes: number[];
  prints: { setName: string; setDate: string | null; printCode: string; rarity: string }[];
  banStatuses: { banListId: number; banList: string; status: BanStatus }[];
}

export interface BanListDetail {
  info: BanListInfo;
  note: string | null;
  entries: { cardId: number; name: string; cardType: string; status: BanStatus; passcode: number }[];
  previous: BanListInfo | null; // the official list in effect just before this one
  changes: BanChange[]; // cards whose status differs from `previous`
}

/** A status change between two lists; null = unlimited. */
export interface BanChange {
  cardId: number;
  name: string;
  cardType: string;
  passcode: number;
  from: BanStatus | null;
  to: BanStatus | null;
}

// The Cards page (YGO-38): the catalog, or one format's pool (a cutoff and an official ban list).

export interface CatalogCard {
  cardId: number;
  name: string;
  cardType: string;
  archetype: string | null;
  tcgDate: string;
  passcode: number;
  banStatus: BanStatus | null;
  race: string;
  attribute: string | null;
  level: number | null;
  rank: number | null;
  linkRating: number | null;
  atk: number | null;
  def: number | null;
}

export interface CatalogPage {
  total: number;
  page: number;
  pageSize: number;
  items: CatalogCard[];
}

export interface FormatSummary {
  cutoff: string | null;
  banListId: number | null;
  banList: string | null;
  cards: number;
  monsters: number;
  extra: number;
  spells: number;
  traps: number;
  forbidden: number; // listed cards in the format (a list can name later cards)
  limited: number;
  semiLimited: number;
}

// Leagues

// A league is a group of people: one owner (who manages it) and members. Commissioner and
// player are per-season roles (see SeasonDetail).
export type LeagueRole = "OWNER" | "MEMBER";

export interface LeagueSummary {
  id: string; // public id, used in URLs
  name: string;
  myRole: LeagueRole;
  memberCount: number;
  currentSeason?: SeasonLink | null; // the season the league opens on (YGO-31)
  unread?: number; // your unread trade messages and offers in the league's seasons (YGO-34)
  archivedAt?: string | null; // its owner deleted it but it was kept, read-only (YGO-103): listed under Past leagues
}

export interface LeagueMember {
  id: string; // public id, for commissioner actions
  displayName: string;
  role: LeagueRole;
  placeholder: boolean; // a seat for someone without an account yet
  you: boolean;
  avatar?: number | null; // shown in this league: the league's own for them, else their profile's (YGO-30)
  ownAvatar?: boolean; // it's this league's own, not the profile's
  userId?: string | null; // their public user id, for their profile (YGO-84); null for a placeholder
}

export interface LeagueDetail {
  id: string;
  name: string;
  myRole: LeagueRole;
  createdAt: string;
  timeZone: string; // IANA zone; weeks, deadlines and draft times use it
  weekStartsOn: Weekday; // each league week starts on this day...
  weekStartsAt: string; // ...at this local time, "HH:mm"
  currentWeek: { start: string; end: string }; // the week containing now (ISO, with offset)
  members: LeagueMember[];
  seasons: SeasonLink[]; // newest first
  currentSeasonId: string | null; // the season the league page opens on
  archivedAt?: string | null; // deleted by its owner but kept, read-only (YGO-103)
  keptOnDelete?: boolean; // deleting it archives it rather than deleting it: a result was reported (YGO-103)
}

export type Weekday = "MONDAY" | "TUESDAY" | "WEDNESDAY" | "THURSDAY" | "FRIDAY" | "SATURDAY" | "SUNDAY";

// Seasons

export type SeasonStatus = "SETUP" | "DRAFTING" | "ACTIVE" | "COMPLETE";

export interface SeasonLink {
  id: string;
  name: string;
  status: SeasonStatus;
  unread?: number; // your unread trade messages and offers in it (YGO-34)
}

export interface SeasonSummary extends SeasonLink {
  createdAt: string;
  playerCount: number;
}

export interface Participant {
  memberId: string;
  displayName: string;
  seat: number;
  teamName: string | null;
  placeholder: boolean;
  you: boolean;
  avatar?: number | null; // shown this season (their own for it, else their default) (YGO-30)
  ownAvatar?: boolean; // this season has its own avatar, not the default
}

export interface Candidate {
  memberId: string;
  displayName: string;
  placeholder: boolean; // no account: can play, can't commission
}

export interface SeasonCommissioner {
  memberId: string;
  displayName: string;
  owner: boolean; // the league owner commissions every season
  you: boolean;
}

export interface SeasonDetail {
  id: string;
  name: string;
  status: SeasonStatus;
  createdAt: string;
  canManage: boolean; // caller commissions this season
  youPlay: boolean; // caller is one of its players
  editable: boolean; // participants and seats can still change (setup)
  commissioners: SeasonCommissioner[]; // owner first
  participants: Participant[]; // in seat order
  candidates: Candidate[]; // commissioners only: every league member
  lastDraw: SeatDrawRecord | null;
  currentWeek?: number | null; // once active: 0 before week 1, past weekCount after the regular season (YGO-31)
  weekCount?: number | null;
  playoffsStarted?: boolean;
  setupStep?: number | null; // the setup wizard's step to resume at (YGO-32); null when not in use
  unreadMessages?: number; // your unread trade messages and offers in this season (YGO-34)
  offWeek?: boolean; // once active: it's an off week now (YGO-180); currentWeek is the week after it
}

/** The latest recorded seat order: a random draw, or on a few old seasons (YGO-39, since removed) the reverse of an earlier one's standings. */
export interface SeatDrawRecord {
  drawnBy: string;
  drawnAt: string;
  order: string[];
  method?: "RANDOM" | "REVERSE_STANDINGS"; // missing before YGO-39 means RANDOM
  basedOn?: string | null; // REVERSE_STANDINGS: the season whose standings were reversed
}

/** Something waiting on the viewer (YGO-31): from /me/needs-you (every league) or a season's /needs-you. */
export interface NeedsYouItem {
  kind: "PICK" | "REPORT" | "CONFIRM" | "TRADE_OFFER" | "MESSAGE" | "DISPUTE" | "TRADE_APPROVAL" | "START_DRAFT" | "FINISH_SETUP"
    | "START_PLAYOFFS" | "COMPLETE_SEASON" | "GAUNTLET_CONFIRM" | "GAUNTLET_SETTLE" | "GAUNTLET_DISPUTED" | "FRIEND_REQUEST"
    | "GAUNTLET_INVITE" | "LEAGUE_INVITE" | "TEAM_SETUP";
  /**
   * For Gauntlet items (YGO-76) the league, season and tab are null, `league` holds the Gauntlet's name, and `gauntletId` is set.
   * For FRIEND_REQUEST (YGO-81) all of them are null and `matchId` holds the asker's user id. For GAUNTLET_INVITE and
   * LEAGUE_INVITE (YGO-82) `league` holds the Gauntlet's or league's name and `matchId` the invite's id.
   */
  leagueId: string;
  league: string;
  seasonId: string;
  season: string;
  gauntletId?: string | null;
  title: string;
  detail: string;
  tab: string; // the season tab where it's done
  due: string | null;
  matchId: string | null;
  commissioner: boolean; // a commissioner's job rather than the viewer's own
}

// Invites

export type InviteKind = "OPEN" | "CLAIM";
export type InviteStatus = "VALID" | "EXPIRED" | "REVOKED" | "USED_UP";

export interface InviteView {
  code: string;
  kind: InviteKind;
  seatName: string | null; // claim invites: the placeholder being claimed
  maxUses: number | null; // null = unlimited
  useCount: number;
  expiresAt: string | null; // null = never
  createdAt: string;
  seatId: string | null; // claim invites: the placeholder's member id
}

export interface InvitePreview {
  leagueName: string;
  kind: InviteKind;
  seatName: string | null;
  status: InviteStatus;
  alreadyMember: boolean;
}

export function inviteLink(code: string): string {
  return `${window.location.origin}/invite/${code}`;
}

// ---- Friends (YGO-81) ------------------------------------------------------------------------------

/** Your relation to someone: friends, a request you sent (OUTGOING) or one they sent you (INCOMING). */
export type FriendRelation = "NONE" | "FRIENDS" | "OUTGOING" | "INCOMING" | "YOU";

export interface FriendPerson { userId: string; name: string; avatarPasscode: number | null; since: string }

export interface FriendsView {
  /** Your friend link's code: whoever opens /friend/<code> becomes your friend. */
  linkCode: string;
  friends: FriendPerson[];
  incoming: FriendPerson[];
  outgoing: FriendPerson[];
  /** People you share Gauntlets or leagues with, not yet friends or asked. */
  suggestions: { userId: string; name: string; avatarPasscode: number | null; gauntlets: number; leagues: number }[];
}

export interface FriendLinkPreview { userId: string; name: string; avatarPasscode: number | null; relation: FriendRelation }

// ---- The bell and site invites (YGO-82) -----------------------------------------------------------

export interface InboxItem {
  id: string;
  kind: string;
  title: string;
  detail: string | null;
  /** A path in the app to open. */
  link: string | null;
  actor: string | null;
  actorAvatar: number | null;
  /** How many folded into it (messages in one conversation). */
  count: number;
  at: string;
  read: boolean;
  /** Who caused it, for their profile (YGO-84). */
  actorId?: string | null;
  /** An invite's Join / Decline, as it stands now. */
  invite: { id: string; status: "PENDING" | "ACCEPTED" | "DECLINED" | "CLOSED" } | null;
}

export interface InboxView { unread: number; items: InboxItem[] }

/** A friend in the invite picker: IN (already playing / a member), INVITED (waiting on them) or CAN_INVITE. */
export interface Invitable { userId: string; name: string; avatarPasscode: number | null; state: "IN" | "INVITED" | "CAN_INVITE" }

export interface InviteJoined { gauntletId: string | null; leagueId: string | null }

export function joinedPath(j: InviteJoined): string {
  return j.gauntletId ? `/gauntlets/${j.gauntletId}` : `/leagues/${j.leagueId}`;
}

export function friendLink(code: string): string {
  return `${window.location.origin}/friend/${code}`;
}

// Season rules (versioned; each save is a new version)

export interface BanListOption {
  listId: number;
  name: string;
  official: boolean;
  effectiveDate: string | null;
  latestRevision: number;
  latestRevisionId: number; // what picking this list pins the season to
}

export interface SeasonRules {
  version: number | null; // null until first saved
  transactions: TransactionRules;
  results: { autoConfirmHours: number | null; confirmHours: number; tiebreakers: Tiebreaker[] };
  playoffs: PlayoffSettings;
  playoffsStarted: boolean; // then the playoff settings are fixed
  effectiveFromWeek: number;
  canManage: boolean;
  started: boolean; // season left setup: changes need effectiveFromWeek
  calendar: {
    startDate: string | null;
    regularWeeks: number | null; // set explicitly, or derived from the competition format
    weeksDerived: boolean; // true for a round-robin: follows its cycles and the player count
    timeZone: string;
    weekStartsOn: Weekday;
    weekStartsAt: string;
    weekStartLocked: boolean; // copied in when the season began; else follows the league
    offWeeks: number[]; // YGO-180: off weeks as saved, each the week it comes before
    startDateFixed: boolean; // week 1 has begun (or the playoffs): the start date can't move
    lengthFixed: boolean; // the playoffs have started (or the league is over): the weeks can't change
  };
  format: {
    tcgCutoff: string | null;
    masterRule?: number; // YGO-192: the Master Rule of the league's matches played on the site; absent from older servers (5)
    banList: { revisionId: number; listId: number; name: string; revision: number; official: boolean; latestRevision: number; latestRevisionId: number } | null;
  };
  competition: {
    format: "ROUND_ROBIN" | null; // other formats (Swiss, weekly H2H, ladder) later
    roundRobinCycles: number | null; // how many times each pair meets
    players: number;
    rounds: number | null;
    matchesPerPlayer: number | null;
    byes: boolean; // odd player count: one player sits out each round
    matchBestOf: number | null; // as set; null = the default
    bestOf: number; // what applies (default 3)
    playAllGames: boolean; // regular-season matches play every game, not first to a majority (YGO-175)
  };
  weeks: { number: number; start: string; end: string }[];
  currentWeek: number | null; // 0 = pre-season; in an off week, the week after it
  minEffectiveWeek: number;
  history: { version: number; effectiveFromWeek: number; by: string | null; at: string }[];
  offWeeks: OffWeek[]; // YGO-180, with dates once the calendar is complete
  offWeekNow: boolean;
}

/** An off week (YGO-180): no matches; it comes just before week `beforeWeek` and has no number of its own. */
export interface OffWeek { beforeWeek: number; start: string; end: string }

// Season card pool

export interface PoolSummary {
  canManage: boolean;
  started: boolean; // mid-season changes need an effective week
  minEffectiveWeek: number;
  rulesCutoff: string | null; // the cutoff in the rules now
  generatedCutoff: string | null; // the cutoff the dated pool was last generated from
  generatedAt: string | null;
  total: number;
  dated: number;
  exceptions: number;
  softBanned: number;
  requiresOwnership: number;
  shared: number; // cards everyone may play without holding them (YGO-174)
  overridden: number; // cards with a house copy limit instead of the ban list's
  removed: number;
  banList: string | null; // the ban list in the season's rules
  forbidden: number; // pool cards by ban list status
  limited: number;
  semiLimited: number;
}

export interface PoolCard {
  cardId: number;
  name: string;
  cardType: string;
  archetype: string | null;
  tcgDate: string;
  passcode: number;
  source: "DATED" | "EXCEPTION";
  softBanned: boolean;
  requiresOwnership: boolean;
  shared: boolean; // everyone may play it; never drafted or claimed (YGO-174)
  maxPlayable: number | null; // this league's override of the copy limit; null = follow the ban list
  reason: string | null;
  addedInWeek: number;
  removedInWeek: number | null;
  banStatus: BanStatus | null; // on the season's ban list
  effectiveMax: number; // override ?? ban list limit (0/1/2) ?? 3
  race: string; // monster type, or a spell/trap's subtype ("Quick-Play", "Continuous", ...)
  attribute: string | null;
  level: number | null;
  rank: number | null;
  linkRating: number | null;
  atk: number | null;
  def: number | null;
  ownedBy: string | null; // who holds it (display names), once the draft has made owners
}

// Rosters (YGO-22): who holds what. Only the draft moves cards so far; free agency and trades join it.

export type OwnershipSource = "DRAFT" | "FREE_AGENCY" | "TRADE";

export type RosterGroup = "MONSTER" | "EXTRA" | "SPELL" | "TRAP"; // main-deck monsters, extra deck, spells, traps

export interface RosterCard {
  card: PoolCard;
  group: RosterGroup;
  quantity: number; // copies held (1 with exclusive ownership)
  acquiredAt: string;
  acquiredWeek: number; // 0 = the draft
  source: OwnershipSource;
  draftPick: number | null;
}

export interface Roster {
  memberId: string;
  displayName: string;
  teamName: string | null;
  seat: number | null;
  placeholder: boolean;
  you: boolean;
  counts: { total: number; monsters: number; extra: number; spells: number; traps: number };
  cards: RosterCard[]; // by group, then name
  avatar?: number | null; // the avatar art's passcode (YGO-30); null/missing: initials
}

export interface Rosters {
  freeAgents: number; // pool cards nobody holds that could be taken
  players: Roster[]; // in seat order
}

export interface OwnershipChange {
  at: string;
  week: number;
  source: OwnershipSource;
  fromMemberId: string | null; // null: from the draft or a free-agent claim
  from: string | null;
  toMemberId: string | null; // null: dropped to free agency
  to: string | null;
  quantity: number;
  draftPick: number | null;
  auto: boolean; // auto-picked from the queue
  onBehalfBy: string | null; // the commissioner who picked for the player
}

export interface SeasonCard {
  card: PoolCard;
  owners: { memberId: string; displayName: string; quantity: number; since: string; week: number }[];
  history: OwnershipChange[]; // oldest first
}

// Free agency (YGO-23): a claim picks up a free agent and drops a card, as one transaction.

export interface Allowance {
  memberId: string;
  displayName: string;
  you: boolean;
  limit: number | null; // claims per week; null = unlimited
  used: number;
  left: number | null;
}

export interface FreeAgency {
  open: boolean;
  closedReason: string | null;
  week: number; // 0 = before week 1
  budgetWeek: number; // the week claims count toward now (week 0 counts as week 1)
  limit: number | null;
  players: Allowance[]; // whom the caller can claim for: themselves, or everyone for a commissioner
}

export interface CardRef {
  cardId: number;
  name: string;
  passcode: number;
}

export interface TransactionRules {
  freeAgencyPerWeek: number | null; // null = unlimited
  tradesPerWeek: number | null; // null = unlimited
  tradeDeadlineWeek: number | null; // last week trades can happen in; null = none
  commissionerApproval: boolean; // accepted trades wait for a commissioner
}

export type AllowanceKind = "FREE_AGENCY" | "TRADE";

// One executed transaction. added/dropped are from `player`'s side: a claim's pick-up and drop, or
// what the trade's proposer received and gave (the counterparty got the reverse).
export interface SeasonTransaction {
  kind: "FREE_AGENCY" | "TRADE";
  week: number;
  at: string;
  memberId: string;
  player: string;
  counterpartyMemberId: string | null;
  counterparty: string | null;
  added: CardRef[];
  dropped: CardRef[];
  allowances: { kind: AllowanceKind; quantity: number; week: number; fromMemberId: string; from: string; toMemberId: string; to: string }[];
  onBehalfBy: string | null; // a commissioner who made it for a player, or approved the trade
}

// Schedule (YGO-25): the regular season's matchups, one round a week.

export interface SchedulePlayer {
  memberId: string;
  name: string;
  teamName: string | null;
  you: boolean;
  avatar?: number | null; // the avatar art's passcode (YGO-30); null/missing: initials
}

export interface ScheduleWeek {
  week: number;
  start: string | null;
  end: string | null;
  bestOf: number; // from the rules in effect that week
  playAllGames: boolean; // the week's matches play every game (YGO-175)
  current: boolean; // this week's matchups (week 1 before the season starts)
  matches: ScheduleMatch[]; // b null = a has a bye
}

// A match's live result (YGO-26). Games follow a / b; tied games are left out, so level games is a draw.
export interface MatchResult {
  gamesA: number;
  gamesB: number;
  forfeit: "A" | "B" | "BOTH" | null; // who forfeited (entered by a commissioner)
  status: "PENDING" | "CONFIRMED" | "DISPUTED";
  autoConfirmed: boolean;
  byCommissioner: boolean;
  reportedBy: string | null; // the player who reported it; null when a commissioner entered it
  games: { game: number; replay: string | null; note: string | null }[]; // only games with a link or a note
  disputeNote: string | null;
  reportedAt: string;
}

export interface ScheduleMatch {
  id: string;
  a: SchedulePlayer;
  b: SchedulePlayer | null;
  mine: boolean;
  result: MatchResult | null;
  overdue: boolean; // its week is over without a final result (still reportable)
  canReport: boolean;
  canConfirm: boolean; // also: can dispute
  canEnter: boolean; // commissioners: enter or correct the result
  site?: SiteMatchRef | null; // YGO-192: the match played on the site, under way or recorded
  canPlay?: boolean; // the viewer can play it on the site (start it, or open the one under way)
}

/** A league match's match on the site (YGO-192): its page is /duels/match/{code}. */
export interface SiteMatchRef { code: string; status: "OPEN" | "DECIDING" | "PLAYING" | "FINISHED" }

export type Tiebreaker = "GAME_DIFF" | "GAMES_WON" | "HEAD_TO_HEAD";

export interface StandingsRow {
  rank: number;
  memberId: string;
  userId?: string | null; // their public user id, for their profile (YGO-84); null for a placeholder
  name: string;
  teamName: string | null;
  you: boolean;
  avatar?: number | null; // the avatar art's passcode (YGO-30); null/missing: initials
  played: number;
  wins: number;
  losses: number;
  draws: number;
  gamesWon: number;
  gamesLost: number;
  gameDiff: number;
}

export interface SeasonStandings {
  tiebreakers: Tiebreaker[];
  showDraws: boolean; // a draw happened this season
  remaining: number; // matches without a final result
  waiting: number; // reported results not final yet
  rows: StandingsRow[];
}

export interface Schedule {
  generated: boolean;
  canManage: boolean;
  canGenerate: boolean; // draw it now (or again, before week 1)
  why: string | null; // why it can't be drawn now (commissioners)
  currentWeek: number; // 0 before week 1
  drawnAt: string | null;
  drawnBy: string | null; // null = automatically when the draft completed
  draws: number;
  weeks: ScheduleWeek[];
  offWeeks: OffWeek[]; // YGO-180
  offWeekNow: boolean; // it's an off week now: currentWeek is the week after it (marked current, as next up)
}

// Playoffs (YGO-27).

export interface PlayoffSettings {
  enabled: boolean;
  directQualifiers: number | null; // the top N go straight into the bracket
  playInTeams: number | null; // null/0 = none, 2 = one match for one spot, 4 = NBA style (two spots)
  bestOf: number | null; // null = the regular season's
  playInBestOf: number | null; // null = the playoffs'
}

// A play-in or playoff match. a / b are null until known; aFrom / bFrom say where they'll come from.
export interface BracketMatch {
  id: string;
  stage: "PLAY_IN" | "PLAYOFFS";
  round: number;
  label: string;
  seedA: number | null;
  seedB: number | null;
  a: SchedulePlayer | null;
  b: SchedulePlayer | null;
  aFrom: string | null;
  bFrom: string | null;
  bestOf: number;
  readyAt: string | null;
  deadline: string | null; // a week after both players are known
  overdue: boolean;
  result: MatchResult | null;
  winner: SchedulePlayer | null;
  mine: boolean;
  canReport: boolean;
  canConfirm: boolean;
  canEnter: boolean;
  aSource: SlotSource | null; // where a / b come from, as data (YGO-30); null only from an older server
  bSource: SlotSource | null;
  site?: SiteMatchRef | null; // YGO-192: the match played on the site, under way or recorded
  canPlay?: boolean;
}

/** A bracket slot's origin: a seed, or the winner / loser of an earlier match. */
export interface SlotSource {
  kind: "SEED" | "WINNER" | "LOSER";
  seed: number | null;
  matchId: string | null;
}

export interface Playoffs {
  enabled: boolean;
  settings: PlayoffSettings;
  shape: string | null; // "Seeds 1-4 qualify directly; 5-8 play in for 2 spots; …"
  playoffBestOf: number;
  playInBestOf: number;
  started: string | null;
  canStart: boolean;
  canComplete: boolean; // no playoffs: a commissioner completes the season
  why: string | null; // why it can't start / complete now (commissioners)
  seeds: { seed: number; player: SchedulePlayer; playIn: boolean }[]; // frozen once started; a preview before
  matches: BracketMatch[];
  champion: SchedulePlayer | null;
  complete: boolean;
  preview?: BracketMatch[]; // before the start: the bracket the previewed seeds would make (YGO-30)
}

// Trades (YGO-24): one private conversation per pair of players.

export type OfferStatus = "OPEN" | "PENDING_APPROVAL" | "EXECUTED" | "WITHDRAWN" | "CANCELLED" | "REJECTED";

export interface TradeAsset {
  kind: "CARD" | AllowanceKind;
  card: CardRef | null;
  quantity: number;
}

export interface TradeOffer {
  id: string;
  fromMemberId: string;
  from: string;
  toMemberId: string;
  to: string;
  status: OfferStatus;
  counterOf: string | null; // the offer this answers
  at: string;
  fromGives: TradeAsset[];
  toGives: TradeAsset[];
  cancelReason: string | null;
  canAccept: boolean;
  canDecline: boolean;
  canWithdraw: boolean;
  canApprove: boolean;
}

export interface TradeLimits {
  tradesLeft: number | null; // null = unlimited
  claimsLeft: number | null;
}

export interface TradeThread {
  withMemberId: string;
  with: string;
  items: { type: "OFFER" | "MESSAGE"; at: string; offer: TradeOffer | null;
           message: { authorMemberId: string; author: string; typedBy: string | null; body: string; at: string } | null }[];
  mine: TradeLimits;
  theirs: TradeLimits;
}

export interface TradesOverview {
  open: boolean;
  closedReason: string | null;
  week: number;
  budgetWeek: number;
  rules: TransactionRules;
  actors: { memberId: string; name: string; you: boolean }[]; // who you can trade as
  as: string | null;
  mine: TradeLimits | null;
  players: { memberId: string; name: string; you: boolean }[]; // everyone else
  threads: { withMemberId: string; with: string; live: number; awaitingYou: number; lastAt: string; unread?: number }[];
  approvals: TradeOffer[]; // commissioners: accepted trades waiting for a decision
}

export interface PoolCardPage {
  total: number;
  page: number;
  pageSize: number;
  items: PoolCard[];
}

export interface PoolCandidate {
  cardId: number;
  name: string;
  cardType: string;
  tcgDate: string;
  passcode: number;
  inPool: boolean;
}

export interface PoolChange {
  kind: "GENERATED" | "ADDED" | "REMOVED" | "FLAGS";
  card: string | null;
  effectiveFromWeek: number;
  detail: Record<string, unknown>;
  reason: string | null;
  by: string | null;
  at: string;
}

export interface PoolFacets {
  attributes: string[];
  monsterTypes: string[];
  spellTypes: string[];
  trapTypes: string[];
  archetypes: string[];
}

// Draft

export interface RoundBlock {
  fromRound: number;
  toRound: number;
  picksPerTurn: number;
}

export interface DraftState {
  status: "NOT_STARTED" | "IN_PROGRESS" | "COMPLETE";
  canManage: boolean;
  timeZone: string; // the league's; scheduledStart is shown in it
  order: "SNAKE" | "LINEAR";
  rounds: RoundBlock[];
  scheduledStart: string | null; // instant
  forbiddenDraftable: boolean;
  timer: PickTimer | null; // null = no pick timer
  roundCount: number;
  picksPerPlayer: number;
  totalPicks: number;
  draftableCards: number;
  availableCards: number; // draftable cards nobody has picked yet
  seats: { seat: number; displayName: string; teamName: string | null; avatar?: number | null }[];
  board: DraftSlot[];
  picksMade: number;
  onTheClock: OnTheClock | null; // while in progress
  deadline: string | null; // when the pick on the clock runs out (with a timer)
  paused: boolean; // the timer is in its overnight pause right now
  held: boolean; // a commissioner has paused the draft
  heldSince: string | null;
  heldBy: string | null;
  undoable: UndoTarget | null; // what "undo last pick" would reverse (commissioners, while it runs)
  canUnstart: boolean; // a commissioner can take it back to setup (no pick in effect: none made, or all undone)
  timerChangedBy: string | null; // who last changed the timer during the draft
  timerChangedAt: string | null;
  owed: OwedPick[]; // skipped picks not yet made up (everyone's)
  pickable: PickableSlot[]; // slots the viewer may fill now: the one on the clock and/or make-ups
  mySeat: number | null; // the viewer's seat, if they play
  away: boolean | null; // the viewer's away mode (null if they don't play)
  canPick: boolean; // pickable isn't empty
  readiness: { item: string; ok: boolean; detail: string }[]; // only before the start
  startedAt: string | null;
  startedBy: string | null;
  completedAt: string | null;
  serverTime: string; // the server's clock when this was sent, to correct a countdown for the browser's
  revealUntil: string | null; // YGO-138: while the latest pick is being revealed, when that ends (nobody picks until then)
}

export type TimerExpiry = "WAIT" | "SKIP" | "AUTO_PICK";

export interface UndoTarget {
  overallPick: number;
  seat: number;
  displayName: string;
  card: string | null; // null for a skip
  kind: "PICK" | "AUTO" | "SKIP";
  makeup: boolean;
}

export interface PickTimer {
  seconds: number; // per pick
  onExpiry: TimerExpiry;
  pauseFrom: string | null; // "23:00:00", in the league's zone; with pauseTo
  pauseTo: string | null;
}

export interface OwedPick {
  overallPick: number;
  round: number;
  seat: number;
  displayName: string;
}

export interface PickableSlot extends OwedPick {
  makeup: boolean; // a skipped pick being made up (else the one on the clock)
}

export interface QueuedCard {
  cardId: number;
  name: string;
  cardType: string;
  passcode: number;
  available: boolean; // can still be drafted
}

export interface DraftQueueState {
  away: boolean;
  cards: QueuedCard[];
}

/** A live draft event: a signal that the draft changed (refetch the draft for the details). */
export interface DraftChanged {
  status: DraftState["status"];
  picksMade: number;
  onTheClockSeat: number | null;
  paused: boolean; // a commissioner has paused the draft
}

export interface DraftSlot {
  overallPick: number;
  round: number;
  pickInRound: number;
  seat: number;
  pick: DraftPick | null; // null while the slot is open (or skipped and not made up)
  skipped: boolean; // the timer ran out on this slot (it may since have been made up)
}

export interface DraftPick {
  cardId: number;
  name: string;
  passcode: number;
  madeBy: string | null; // null for an auto-pick
  onBehalf: boolean; // a commissioner picked for the seat's player
  auto: boolean; // picked from the player's queue (timer or away mode)
  madeUp: boolean; // made later, in place of a skipped pick
  madeAt: string;
}

export interface OnTheClock {
  overallPick: number;
  round: number;
  seat: number;
  displayName: string;
  pickInTurn: number; // e.g. pick 1 of 2 in this turn
  picksInTurn: number;
}

// Notifications (league owner only)

export type NotificationEvent = "DRAFT_PICKS" | "DRAFT_ON_THE_CLOCK" | "TRANSACTIONS" | "RESULTS";

/** Your Discord settings on your profile (YGO-139): your user id, and whether each of your leagues pings you. */
export interface MyDiscord {
  discordUserId: string | null;
  leagues: { leagueId: string; name: string; ping: boolean; postsOnTheClock: boolean }[];
}

export interface MyPings {
  discordUserId: string | null; // the member's Discord user id, for all their leagues
  ping: boolean; // they want to be @mentioned in this league
  leaguePostsOnTheClock: boolean; // pings only come with the league's "on the clock" messages
}

export interface NotificationSettings {
  webhookSet: boolean;
  webhookHint: string | null; // the end of the saved URL ("…AbCd"); the URL itself never comes back
  events: NotificationEvent[];
}

// Gauntlet (YGO-43): a standalone pick-one-of-three deck draft. See GauntletService.
export type CardKind = "MONSTER" | "SPELL" | "TRAP";
export type GauntletStatus = "OPEN" | "ENDED";

/** Odds per tier group in percent: filler is tier 1, playable 2, strong 3, top 4-6 (`premium` in the JSON, shown as "Top"). */
export interface TierMix {
  filler: number; playable: number; strong: number; premium: number; premiumEvery: number;
  /** The most guaranteed top offers a draft (YGO-58; default 3: picks 10, 20, 30). Null: no limit (Gauntlets created before it). */
  premiumTimes?: number | null;
  /**
   * Inside a top offer (YGO-56): each card's weight by tier, 4 (Elite), 5 (Premium), 6 (Broken); default 6 / 3 / 2, so a
   * Broken card is a third as likely as an Elite one. Null on Gauntlets created before YGO-56 that stored a split instead.
   */
  weight4?: number | null; weight5?: number | null; weight6?: number | null;
  /** The YGO-53 split those older Gauntlets keep: odds in percent that a top offer's card is tier 4, 5 or 6. Null otherwise. */
  tier4?: number | null; tier5?: number | null; tier6?: number | null;
}

export interface GauntletSettings {
  deckSize: number;
  offerSize: number;
  balanced: boolean;
  proportions: { monsters: number; spells: number; traps: number };
  extraDeckPicks: number;
  picksPublic: boolean;
  /** Card synergy: partners and copies come back as follow-ups, related cards are likelier. */
  synergy: boolean;
  /** Whether Attribute links count for synergy (YGO-59: false for new Gauntlets; true on older ones). */
  synergyAttributes?: boolean;
  /** How many times as likely a related card is (1 to 10). */
  synergyWeight: number;
  /** Start with a package: the first pick is a choice of 3 packages of 5 cards. */
  packages: boolean;
  /** Bundles mid-draft (YGO-47): an offer can hold 2-7 cards that only work together, one pick per card. */
  bundles: boolean;
  /** About 1 in this many offers holds a bundle, when one fits (2 to 20). */
  bundleOdds: number;
  /**
   * Power-tier offers (YGO-49): every offer's cards come from one tier group, by these odds in percent
   * (adding up to 100), with a guaranteed premium offer every `premiumEvery` picks (0 = never).
   * null: offers come from the whole pool (Gauntlets created before it).
   */
  tierMix: TierMix | null;
  /** Fair starters (YGO-72): one starter tier drawn for the whole Gauntlet; every player gets one at it, the rest near it. Missing: off. */
  starterFairness?: boolean;
  /** Starter tier range (YGO-72), 1 to 6; null for no bound. */
  starterTierMin?: number | null;
  starterTierMax?: number | null;
  /** A fair Gauntlet's odds of each starter tier group, in percent adding up to 100 (YGO-72); missing or null: 5 / 25 / 40 / 20 / 10. */
  starterOdds?: StarterOdds | null;
  /** Unlock rules (YGO-54) on; false since YGO-73 for Pure random. Missing: on. */
  unlocks?: boolean;
  /** Games per match (YGO-76): 1, 3 or 5. Unused since YGO-78 (results are sittings of any number of games); kept for old Gauntlets. */
  bestOf?: number;
}

/** Odds of a fair Gauntlet's shared starter tier: tiers 1 to 4, and `top` for 5 and 6 together (YGO-72). */
export interface StarterOdds { tier1: number; tier2: number; tier3: number; tier4: number; top: number }

/** A package on offer at the start of a draft (YGO-44). */
export interface GauntletPackageOption {
  name: string;
  strategy: string;
  why: string;
  cards: CatalogCard[];
  /** Value tier by card id; absent: unrated. */
  tiers: Record<string, number>;
  /** Average tier of its cards; null when none are rated. */
  score: number | null;
  /** Its Extra Deck cards (YGO-52): free, into the Extra Deck; `cards` are the Main Deck ones. */
  extraDeck: CatalogCard[];
}

export type SynergyChipKind = "PARTNER" | "COPY" | "ARCHETYPE" | "TYPE" | "ATTRIBUTE";
export interface SynergyChip { kind: SynergyChipKind; label: string; detail: string }

export interface GauntletFormat {
  tcgCutoff: string;
  banListId: number | null;
  banList: string | null;
}

/** GET /admin/card-images/status (YGO-90): how much of the catalog's images (first artworks) is in the image store. */
export interface ImageCacheStatus {
  enabled: boolean;
  small: { wanted: number; cached: number };
  full: { wanted: number; cached: number };
  queued: number;
}

/** What a duel was, for the admin duel export (YGO-228): against a bot, or a game between two people. */
export type DuelExportKind = "BOT" | "GAUNTLET_BOT" | "PLAYER" | "GAUNTLET" | "LEAGUE";

/** How many duels a download would hold, by kind, and who played in the range (whoever is chosen). */
export interface DuelExportPreview {
  total: number;
  byKind: Partial<Record<DuelExportKind, number>>;
  players: { id: string; name: string; duels: number }[];
  limit: number;
}

export interface GauntletSummary {
  id: string;
  name: string;
  ownerName: string;
  status: GauntletStatus;
  format: GauntletFormat;
  players: number;
  deckSize: number;
  yourPicks: number;
  youFinished: boolean;
  /** You created it, so you can end or delete it (YGO-49). */
  youOwn: boolean;
  createdAt: string;
  /** Results reported against you, waiting for you to confirm or dispute (YGO-76). */
  toConfirm: number;
  /** A match has been recorded (YGO-76). */
  hasResults: boolean;
  /** Deleting it keeps it, archived: its drafting has ended or a result is recorded (YGO-80). */
  keptOnDelete: boolean;
  /** Deleted by its creator but kept: read-only, under Past (YGO-80). */
  archived: boolean;
  /** Which tab of Your Gauntlets it sits in, for you (YGO-80). */
  tab: GauntletListTab;
}

export type GauntletListTab = "ACTIVE" | "DRAFTED" | "TO_CONFIRM" | "PAST";

export interface GauntletPlayer {
  playerId: string;
  name: string;
  avatarPasscode: number | null;
  picks: number;
  finished: boolean;
  you: boolean;
  /** Their public user id, for their profile (YGO-84). */
  userId?: string;
  /** YGO-100: the deck's name (also its .ydk file's name): the player's own, or "<name> - Gauntlet <deck id>". */
  deckName: string;
  /** The player chose deckName (false: it's the default). */
  deckNameSet: boolean;
  /** When the deck was finished (its last pick); null until then (YGO-132). */
  finishedAt?: string | null;
  /** The Gauntlet's bot (YGO-212): it drafted its whole deck when the Gauntlet was made. */
  bot?: boolean;
}

export interface GauntletView {
  id: string;
  name: string;
  ownerName: string;
  youOwn: boolean;
  status: GauntletStatus;
  format: GauntletFormat;
  settings: GauntletSettings;
  /** Other players' picks can be seen now (public picks, or the Gauntlet has ended). */
  picksVisible: boolean;
  /** The invite link's code; null once ended. */
  joinCode: string | null;
  players: GauntletPlayer[];
  you: GauntletPlayer | null;
  createdAt: string;
  endedAt: string | null;
  /** A match has been recorded (YGO-76). */
  hasResults: boolean;
  /** Deleting it keeps it, archived: its drafting has ended or a result is recorded (YGO-80). */
  keptOnDelete: boolean;
  /** When its creator deleted it, if it was kept: the page is read-only (YGO-80). */
  archivedAt: string | null;
}

export interface GauntletOffer {
  pickNumber: number;
  deckSize: number;
  /** null: an entirely random Gauntlet (any Main Deck card). */
  kind: CardKind | null;
  cards: CatalogCard[];
  /** Card text by card id. */
  texts: Record<string, string>;
  /** Why each card fits what you've drafted, by card id (absent: no link). */
  synergy: Record<string, SynergyChip[]>;
  /** Value tier by card id, 1 (filler) to 6 (Forbidden in the format); absent: unrated. */
  tiers: Record<string, number>;
  /** Set when this is the opening package choice instead of a card offer (cards is then empty). */
  packages: GauntletPackageOption[] | null;
  /** A bundle in one of the offer's places (YGO-47), beside the cards; null when none. */
  bundle: GauntletBundleOption | null;
  /** Offered cards unlocked for you (YGO-54), by card id: why ("Dark Magician", "2 Gladiator Beast monsters"). */
  unlockedBy: Record<string, string>;
  /** What taking each offered card would unlock, by card id (absent: nothing). */
  unlocks: Record<string, string[]>;
  /** Locked cards waiting on an archetype you've started. */
  locks: GauntletLockProgress[];
}

/** Locked cards waiting on an archetype (YGO-54): you have `have` of the `need` monsters. */
export interface GauntletLockProgress { archetype: string; have: number; need: number; cards: string[] }

export interface GauntletBundleOption {
  name: string;
  why: string;
  cards: CatalogCard[]; // repeats for copies; each card's text is in the offer's texts
  /** Value tier by card id; absent: unrated. */
  tiers: Record<string, number>;
  /** The bundle's own value tier. */
  tier: number;
  /** Picks it uses: one per Main Deck card. */
  picks: number;
  /** Its Extra Deck cards (YGO-52): free, without a pick; `cards` are the Main Deck ones. */
  extraDeck: CatalogCard[];
  /** What taking it would unlock (YGO-54). */
  unlocks: string[];
  /** Set for a locked bundle that's now unlocked: why. */
  unlockedBy: string | null;
}

export interface GauntletDeck {
  playerId: string;
  name: string;
  finished: boolean;
  deckSize: number;
  /** bundle: the bundle a card was taken in (its tier is then the bundle's). */
  /** unlockedBy (YGO-54): why the card's tier is its unlocked one (picks before it while drafting; the whole deck once done). */
  /** tributes (YGO-69): how many monsters it takes to summon; null for no Tribute Summon (missing on older servers). */
  picks: { pickNumber: number; card: CatalogCard; tier: number | null; bundle: string | null; unlockedBy: string | null; tributes?: number | null }[];
  /** Average tier of the rated picks (a rough strength score); null when none are rated. */
  score: number | null;
  /** The package the deck opened with, if any. */
  packageName: string | null;
  /** Extra Deck cards (YGO-52), which came free with bundles; not in the score. */
  extraDeck: { card: CatalogCard; bundle: string; pickNumber: number }[];
  /** YGO-100: the deck's name, as in GauntletPlayer. */
  deckName: string;
}

export interface GauntletInvitePreview {
  name: string;
  ownerName: string;
  status: GauntletStatus;
  format: GauntletFormat;
  players: number;
  settings: GauntletSettings;
  /** Set when you've already joined. */
  gauntletId: string | null;
}

// Gauntlet stats (YGO-77): cards, bundles and players across Gauntlets, for everyone signed in.
/** A rate is null below its minimum sample (minOffers / minMatches); the recent ones cover the latest `recent` offers or matches. */
export interface GauntletRates {
  offered: number; picked: number; pickRate: number | null; recentPickRate: number | null;
  decks: number; gamesWon: number; gamesLost: number; winRate: number | null; recentWinRate: number | null;
}
/**
 * A card's pick rate against its tier's (YGO-219): the rate its tier would have had in the same offers, its picks over
 * that ({@code share}: 2 is twice as often), and a flag when it's far off. Null below the sample.
 */
export interface PickVsTier {
  expectedPickRate: number;
  share: number;
  flag: "above" | "below" | null;
}

export interface GauntletStatsView {
  preset: string;
  presets: { id: string; name: string; gauntlets: number }[];
  totals: { gauntlets: number; decks: number; games: number; offers: number };
  tiers: { tier: number | null; offered: number; picked: number; pickRate: number | null }[];
  cards: { cardId: number; name: string; passcode: number | null; kind: CardKind; tier: number | null; rates: GauntletRates;
    pickVsTier: PickVsTier | null }[];
  bundles: { id: number | null; name: string; starter: boolean; tier: number | null; rates: GauntletRates }[];
  players: {
    name: string; avatarPasscode: number | null; you: boolean; gauntlets: number; decks: number; gamesWon: number; gamesLost: number;
    winRate: number | null; recentWinRate: number | null; averageScore: number | null; rating: number | null; provisional: boolean;
    userId?: string;
  }[];
  minOffers: number;
  /** Games before a win rate shows (YGO-78: results are counted in games). */
  minGames: number;
  /** Offers the recent pick rate covers. */
  recent: number;
  /** Games the recent win rate covers. */
  recentGames: number;
}

// Gauntlet results (YGO-76): any two players whose decks are done record matches; one reports, the other confirms.
export interface GauntletPlayerRef { playerId: string; name: string; avatarPasscode: number | null; you: boolean; userId?: string }

export interface GauntletMatch {
  id: string;
  /** a reported it first; games and deck scores follow a and b. */
  a: GauntletPlayerRef;
  b: GauntletPlayerRef;
  /** A YGO-76 best-of match's length; null for a sitting (YGO-78). */
  bestOf: number | null;
  /** Each deck's score when the match was reported. */
  scoreA: number | null;
  scoreB: number | null;
  gamesA: number;
  gamesB: number;
  status: "PENDING" | "CONFIRMED" | "DISPUTED";
  autoConfirmed: boolean;
  byOwner: boolean;
  reportedBy: string;
  reportedAt: string;
  confirmedAt: string | null;
  autoConfirmAt: string | null;
  disputeNote: string | null;
  disputedBy: string | null;
  canConfirm: boolean;
  canDispute: boolean;
  canWithdraw: boolean;
  /** Report it again: it's disputed, or it's your own pending report. */
  canReport: boolean;
  /** You created the Gauntlet: correct or remove it. */
  canCorrect: boolean;
  /** How much a confirmed result moved a's ladder rating, rounded (b moved the opposite); null otherwise (YGO-78). */
  changeA: number | null;
  /** Played in the app (YGO-149): recorded by itself as the game ended. */
  inApp: boolean;
  /** Won without being played out: the opponent left the duel, or forfeited the match. Not in card stats. */
  walkover: boolean;
  /** The game's duel, for its replay: only when you played it. */
  replay: string | null;
  /** A game against the bot (YGO-212): listed, but not in standings, the ladder or card stats. */
  againstBot?: boolean;
}

/** A player's ladder rating across every Gauntlet (YGO-78). */
export interface GauntletRating { rating: number; games: number; provisional: boolean }

export interface GauntletStanding {
  player: GauntletPlayerRef; sittings: number; gamesWon: number; gamesLost: number; rating: GauntletRating | null;
}

export interface GauntletResults {
  /** The most games one report can hold (YGO-78). */
  maxGames: number;
  confirmHours: number;
  /** Who you can record a match against now. */
  opponents: GauntletPlayerRef[];
  /** Why you can't record one yet; null when you can. */
  cantReport: string | null;
  matches: GauntletMatch[];
  standings: GauntletStanding[];
  /** Pairs whose decks are done and who haven't played each other. */
  notPlayed: GauntletPlayerRef[][];
  /** Ladder ratings by player id, for players with a game (YGO-78). */
  ratings: Record<string, GauntletRating>;
  /** The Gauntlet's bots, in the order they were added (YGO-212). */
  bots?: GauntletPlayerRef[];
  /** Why you can't duel a bot now; null when you can (or there are no bots). */
  cantDuelBot?: string | null;
}

/**
 * A player's ladder history (YGO-79): every confirmed result that moved their rating, newest first. A Gauntlet is named
 * and linked only when the viewer plays in it.
 */
export interface GauntletHistory {
  userId: string; name: string; avatarPasscode: number | null; you: boolean; rating: number | null; provisional: boolean;
  games: number; won: number; lost: number; peak: number | null; rank: number | null; start: number;
  entries: {
    at: string; gauntletId: string | null; gauntlet: string | null; opponentId: string; opponent: string; opponentAvatar: number | null;
    won: number; lost: number; deckScore: number | null; opponentDeckScore: number | null; change: number; ratingAfter: number; opponentRatingAfter: number;
  }[];
  /** Your relation to them, and whether you may ask them to be friends (you've played together) (YGO-81). */
  friend: { relation: FriendRelation; canRequest: boolean };
}

// ---- Profiles (YGO-84) ------------------------------------------------------------------------------

/** Won–drawn–lost from one side, with games where known. */
export interface WinRecord { wins: number; draws: number; losses: number; gamesWon: number; gamesLost: number }

export interface PlayerProfile {
  header: {
    userId: string; username: string; avatarPasscode: number | null; memberSince: string;
    /** First and last name: only for their friends and themselves. */
    realName: string | null;
    you: boolean;
    friend: { relation: FriendRelation; canRequest: boolean };
  };
  gauntlet: { ladder: GauntletHistory; gauntlets: number; decks: number; averageScore: number | null };
  topCards: { cardId: number; name: string; passcode: number | null; picks: number }[];
  /** Leagues you share (all of theirs on your own profile). */
  leagues: {
    leagueId: string; league: string; nameThere: string; seasonId: string | null; season: string | null; seasonStatus: string | null;
    rank: number | null; players: number; record: WinRecord;
    /** Latest final results, newest first. */
    form: ("W" | "D" | "L")[];
    /** Your record against them in this league; null on your own profile. */
    headToHead: WinRecord | null;
  }[];
  /** Your record against them; null on your own profile. */
  leagueCount?: number; // every league (shared ones on someone else's profile); `leagues` holds the 3 most recent (YGO-144)
  headToHead: { gauntletGamesWon: number; gauntletGamesLost: number; leagues: WinRecord } | null;
}

/** A player's profile page. */
export const profilePath = (userId: string) => `/players/${userId}`;

/** The Elo ladder (YGO-78). */
export interface GauntletLadder {
  rows: { rank: number; userId: string; name: string; avatarPasscode: number | null; you: boolean; rating: number; games: number; won: number; lost: number; provisional: boolean;
    /** Your friend (YGO-81), for the friends-only view. */
    friend: boolean }[];
  start: number;
  provisionalGames: number;
}

/**
 * A Gauntlet preset (YGO-73): a built-in one (id a fixed key like "standard", with a summary; it keeps the chosen card pool)
 * or one of the player's own (an encoded id, with its card pool).
 */
export interface GauntletPreset {
  id: string; name: string; summary: string | null; builtIn: boolean; tcgCutoff: string | null; settings: GauntletSettings;
  /** YGO-212: the Gauntlet starts with a bot drafting beside you (Bot Gauntlet). */
  bot?: boolean;
}

export interface CreateGauntletRequest {
  name: string;
  tcgCutoff: string;
  settings: Partial<GauntletSettings>;
  /** YGO-212: a bot drafts beside the players. */
  bot?: boolean;
}

// ---- Gauntlet card ratings (YGO-46, site admins) -------------------------------------------

export interface RatingSetSummary {
  name: string; // the ratings file's name, e.g. "tcg-2008-03"
  cards: number;
  reviewed: number;
  flagged: number; // flagged for package (YGO-47)
  undraftable: number; // marked undraftable (YGO-51)
  locked: number; // locked until an unlock rule is met (YGO-54)
  done: number; // marked done on the card review page (YGO-55)
  core: number; // in the core pool (YGO-85)
}

export interface RatedCard {
  passcode: number;
  kind: string; // Monster, Spell, Trap or Extra Deck
  name: string;
  line: string; // type, Attribute, Level, ATK/DEF
  text: string;
  seed: string; // why the file's first tier was given
  tier: number;
  reviewed: boolean;
  fileTier: number; // what the committed file says (what clearing goes back to)
  fileReviewed: boolean;
  ratedBy: string | null; // set when rated on the page and not yet in the committed file
  ratedAt: string | null;
  /** Flagged for package (YGO-47): probably belongs with other cards, to be worked out later. */
  flagged: boolean;
  fileFlagged: boolean;
  /** Undraftable (YGO-51): the Gauntlet never offers it, on its own or in a bundle. */
  undraftable: boolean;
  fileUndraftable: boolean;
  /** Locked (YGO-54): not offered on its own until an unlock rule is met; bundles still offer it. */
  locked: boolean;
  fileLocked: boolean;
  /** Done (YGO-55): every decision about the card made, on the card review page. */
  done: boolean;
  fileDone: boolean;
  /** In the core pool (YGO-85): a smaller pool for simpler drafts, flagged by hand. Nothing draws from it yet. */
  core: boolean;
  fileCore: boolean;
}

/** A card's place in the card review queue (YGO-55): related cards together; group null when it's linked to nothing. */
export interface ReviewQueueCard { passcode: number; cardId: number | null; group: string | null; groupSize: number }

/** One of Claude's unlock-rule decisions (YGO-60): a row of docs/unlock-review.csv, by its column names. */
export interface PassDecision {
  card: string; kind: string; tier: string; group: string;
  action: string; rule: string; confidence: string; reason: string; bundle_idea: string;
  [column: string]: string;
}
/** Claude's note on one bundle (YGO-64): a row of docs/bundle-review.csv. `confidence` is judgment for Claude's new ones, draft or yours otherwise. */
export interface BundlePassRow { bundle: string; source: string; tier: string; confidence: string; reason: string; notes: string; [column: string]: string }
export type Verdict = "agree" | "disagree" | "question";
/** A verdict on one decision (YGO-61); a note can come without a verdict. */
export interface PassFeedback { verdict: Verdict | null; note: string | null; at: string }
export interface ClaudePass<Row = PassDecision> { rows: Row[]; feedback: Record<string, PassFeedback> }

export interface RatingSetView {
  name: string;
  cards: RatedCard[];
  /** Names of the cards a bundle holds: they can't be marked undraftable. */
  bundled: string[];
  /** Names of the cards only ever offered inside bundles (rituals, Extra Deck, marked ones): not in the loose pool. */
  onlyInBundles: string[];
}

export interface BundleRatingSetSummary {
  name: string;
  bundles: number;
  reviewed: number;
}

export interface RatedBundle {
  name: string;
  why: string;
  /** `cardId` is the catalog's, for the card preview on hover (YGO-64). */
  cards: { name: string; passcode: number; type: string; text: string; tier: number | null; cardId: number }[];
  tier: number;
  reviewed: boolean;
  fileTier: number | null; // null: not in the committed file yet (clearing goes back to the seed)
  fileReviewed: boolean;
  seed: number; // its cards' average tier
  ratedBy: string | null;
  ratedAt: string | null;
}

export interface BundleRatingSetView {
  name: string;
  bundles: RatedBundle[];
}

// ---- Bundle workshop (YGO-51, site admins) -----------------------------------------------------

/** A card in a set's pool; passcode and the rest are null for a name the pool doesn't have. */
export interface WorkshopCard {
  name: string;
  passcode: number | null;
  kind: string | null;
  tier: number | null;
  line: string | null;
  text: string | null;
  /** Catalog id, for the hover preview; null when the catalog lacks the card. */
  cardId: number | null;
  /** Marked undraftable on the rating page: never offered, and can't go in a bundle. */
  undraftable: boolean;
  /** Locked (YGO-54): not offered on its own until its unlock rule is met. */
  locked: boolean;
}

/** A bundle as the editor sends it; `starter` (with a strategy) makes it an opening choice. */
export interface WorkshopBundleDef {
  name: string; why: string; cards: string[]; exclusive: string[]; starter: boolean; strategy: string | null;
  /** Locked until (YGO-54): not offered mid-draft until the deck meets any of these; null: not locked. */
  lockedUntil: UnlockCondition | null;
}

/** Conditions, any one of which is enough (YGO-54). */
export interface UnlockCondition {
  cards: string[]; bundles: string[]; archetype: string | null; atLeast: number | null;
  /** YGO-62: at least `monstersAtLeast` monsters of a Type ("Dinosaur"), a kind ("Gemini", "Fusion") or "LV". Missing before YGO-62. */
  monsters?: string | null; monstersAtLeast?: number | null;
  /** YGO-63: the archetype's monsters must have different names. Missing before YGO-63. */
  differentNames?: boolean;
}

export interface WorkshopBundle {
  name: string;
  why: string;
  cards: WorkshopCard[];
  exclusive: string[];
  rating: { tier: number; reviewed: boolean; seed: number; stored: boolean; ratedBy: string | null };
  /** The draft can offer it (every card resolves to a Main Deck card). */
  offered: boolean;
  problems: string[];
  source: "FILE" | "EDITED" | "NEW";
  inFile: boolean;
  /** One of a family grouped with variants in the committed YAML: shown, but edited in the YAML. */
  grouped: boolean;
  /** Only offered as one of the opening choices (exactly 5 cards), with its strategy. */
  starter: boolean;
  strategy: string | null;
  lockedUntil: UnlockCondition | null;
}

export interface WorkshopFlaggedCard {
  passcode: number;
  name: string;
  kind: string;
  tier: number;
  line: string;
  text: string;
  /** Bundles holding it (starter ones too); in none and not undraftable, it's still to do. */
  bundles: string[];
  cardId: number | null;
  undraftable: boolean;
  locked: boolean;
}

export interface WorkshopSetView {
  set: string; banList: string; bundles: WorkshopBundle[]; flagged: WorkshopFlaggedCard[]; unexported: number;
  /** Starter strategies in use, to pick from. */
  strategies: string[];
  /** Cards any bundle marks "only in bundles": the flag belongs to the card. */
  exclusiveCards: string[];
  /** Ritual Monsters and Spells in the pool: always only in bundles. */
  alwaysExclusive: string[];
  /** Unlock rules (YGO-54), one per card. */
  unlocks: WorkshopRule[];
  /** Suggested rules for cards whose text names an archetype or another card. */
  suggestions: WorkshopSuggestion[];
  /** Rules and dismissals changed since the rules file. */
  unexportedUnlocks: number;
}

/**
 * An unlock rule (YGO-54): met by any of `cards` held, any of `bundles` taken, or `atLeast` Main Deck monsters
 * whose name contains `archetype`. `tier` null: the card's own rating.
 */
export interface UnlockRule {
  card: string; tier: number | null; cards: string[]; bundles: string[]; archetype: string | null; atLeast: number | null;
  /** YGO-62: see {@link UnlockCondition}. */
  monsters?: string | null; monstersAtLeast?: number | null;
  /** YGO-63: see {@link UnlockCondition}; `guaranteed`: once met, the card comes in the next offer of its kind. */
  differentNames?: boolean; guaranteed?: boolean;
}

export interface WorkshopRule {
  rule: UnlockRule;
  card: WorkshopCard;
  /** The card's state before the rule: "Locked", "Only in bundles", "Tier 2", "Undraftable". */
  start: string | null;
  source: "FILE" | "EDITED" | "NEW";
  inFile: boolean;
  problems: string[];
}

export interface WorkshopSuggestion { card: WorkshopCard; rule: UnlockRule; why: string }

export interface WorkshopSetSummary { name: string; bundles: number; flagged: number; uncovered: number; unexported: number }
