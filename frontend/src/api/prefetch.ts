import type { LeagueDetail, SeasonDetail, SeasonStatus } from "./client";
import { peek, prefetch } from "./cache";
import { signedInHint } from "../auth/signedInHint";

// Starts the API calls a page will make, from its address alone (YGO-214), so they run side by side instead of each
// waiting for the one before. A league page nests: the session, then the league (LeagueLayout), then the season
// (SeasonLayout), then the tab's own data, and each part only renders once the part above has its answer. From the
// address all of them are known at once; useApi then finds the answers (or the requests on their way) in api/cache.ts.
// Runs before React (main.tsx) and on every navigation (App.tsx).
//
// A NEW LEAGUE TAB (or a new call on one): list its calls in TAB_CALLS, with exactly the paths the page asks for, or
// in NOT_AHEAD if it shouldn't start early. Then open the tab in dev: a "prefetch missed" warning in the console names
// any call that's in neither (checkFetchedAhead). A path that drifts only loses the head start; nothing breaks.

type Calls = (base: string, status: SeasonStatus | null, leagueBase: string, rest: string | null) => string[];

/**
 * The season pages' calls, by the address's segment after the season (`overview`, `rosters`, ...). `base` is
 * `/leagues/<id>/seasons/<id>`, `status` the season's status (null: not known yet), `rest` what follows the tab in the
 * address (a member, a card), if anything.
 */
const TAB_CALLS: Record<string, Calls> = {
  // OverviewPage: one view per status. With the status unknown (a first visit straight to a season), start every
  // view's calls: a few small extra requests beat waiting a round trip for the season.
  overview: (b, s) => [
    `${b}/needs-you`,
    ...(s === null || s === "SETUP" || s === "DRAFTING" ? [`${b}/draft`] : []),
    ...(s === null || s === "SETUP" ? [`${b}/rules`] : []),
    ...(started(s) ? [`${b}/schedule`, `${b}/playoffs`, `${b}/standings`, `${b}/transactions`] : []),
  ],
  schedule: (b, s) => [`${b}/schedule`, ...(started(s) ? [`${b}/playoffs`] : [])],
  standings: (b, s) => [`${b}/standings`, `${b}/schedule`, ...(started(s) ? [`${b}/playoffs`] : [])],
  transactions: (b, s) => [`${b}/transactions`, ...(started(s) ? [`${b}/schedule`] : [])],
  // RostersPage and RosterPage (rosters/<member>) share one call; FreeAgentsPage is rosters/free-agents.
  rosters: (b, _s, _l, rest) => rest === "free-agents"
    ? [`${b}/free-agency`, `${b}/pool`, `${b}/pool/facets`, `${b}/rosters`]
    : [`${b}/rosters`],
  // SeasonDraftPage: the board, and before the draft is over the picker's pool (summary and filters).
  draft: (b, s) => [`${b}/draft`, ...(s === "ACTIVE" || s === "COMPLETE" ? [] : [`${b}/pool`, `${b}/pool/facets`])],
  pool: (b) => [`${b}/pool`, `${b}/pool/facets`],
  rules: (b, _s, l) => [`${b}/rules`, `${l}/ban-lists`],
  // SeasonCardPage: the card in this season, and its catalog entry.
  cards: (b, _s, _l, rest) => rest ? [`${b}/cards/${rest}`, `/explore/cards/${rest}`] : [],
};

/**
 * Calls league pages make that deliberately don't start early: they depend on what's on screen or on who you are, so
 * the address alone can't say. Listed so the dev check (checkFetchedAhead) stays quiet about them.
 */
const NOT_AHEAD: RegExp[] = [
  /\/pool\/cards\?/,              // the pool's card list: its filters and page live in the query string
  /\/draft\/queue$/,              // only for a player of the draft
  /\/pool\/(archetypes|changes)$/, // pool tab sections a commissioner opens
  /\/trades(\/|\?|$)/,            // the messages drawer: which conversation is open
  /^\/leagues\/[^/]+\/invites$/,  // the Players tab's invites: owners only
  /\/pings$|\/notifications$/,    // league settings
];

/** Only an active or finished season has playoffs; unknown yet, ask anyway. */
const started = (s: SeasonStatus | null) => s === null || s === "ACTIVE" || s === "COMPLETE";

export function prefetchFor(pathname: string) {
  void prefetch("/auth/session");
  // Home's dashboard (YGO-216), for a browser that was signed in last time: a wrong guess costs two refused requests.
  if (pathname === "/" && signedInHint()) {
    void prefetch("/me/needs-you");
    void prefetch("/leagues");
  }
  const m = pathname.match(/^\/leagues\/([^/]+)(?:\/seasons\/([^/]+)(?:\/([^/]+)(?:\/([^/]+))?)?)?\/?$/);
  ahead = import.meta.env.DEV && m && m[1] !== "new" ? { at: Date.now(), paths: new Set() } : null;
  if (!m || m[1] === "new") return;
  const leagueId = decodeURIComponent(m[1]);
  const leagueBase = `/leagues/${encodeURIComponent(leagueId)}`;
  const league = start<LeagueDetail>(leagueBase);
  if (m[2]) {
    // A season's page: its tab, or Overview, where the season's own address leads (SeasonIndex).
    prefetchSeason(leagueId, decodeURIComponent(m[2]), m[3] ?? "overview", m[4] ?? null);
  } else {
    // The league's address opens its season on Overview (LeagueHome, SeasonIndex): once the league says which.
    void league.then((l) => l?.currentSeasonId && prefetchSeason(l.id, l.currentSeasonId, "overview", null));
  }
}

function prefetchSeason(leagueId: string, seasonId: string, tab: string, rest: string | null) {
  // SeasonLayout asks for the season as /leagues/<league.id>/seasons/<seasonId, encoded>, the tabs for
  // /leagues/<league.id>/seasons/<season.id>: the same for the ids the site makes (letters and digits).
  const base = `/leagues/${leagueId}/seasons/${encodeURIComponent(seasonId)}`;
  void start(base);
  const calls = TAB_CALLS[tab];
  if (!calls) return;
  // The season's status picks Overview's view: from the kept season or league (an earlier page of the league, or the
  // league just loaded for its address), else unknown (a first visit straight to a season).
  const status = peek<SeasonDetail>(base)?.status
    ?? peek<LeagueDetail>(`/leagues/${encodeURIComponent(leagueId)}`)?.seasons.find((x) => x.id === seasonId)?.status
    ?? null;
  calls(base, status, `/leagues/${leagueId}`, rest).forEach((p) => void start(p));
}

function start<T>(path: string): Promise<T | null> {
  ahead?.paths.add(path);
  return prefetch<T>(path);
}

// ---- dev check ----------------------------------------------------------------------------------------------------

/** Dev builds: what the last league address started early, so useApi can tell when a page asks for something else. */
let ahead: { at: number; paths: Set<string> } | null = null;
const warned = new Set<string>();

/**
 * Dev builds: warns when a league page, opening within a few seconds of its address, asks for a path that wasn't
 * started early and isn't in NOT_AHEAD: a new tab or call missing from TAB_CALLS, or a path that drifted from it.
 * Called by useApi.
 */
export function checkFetchedAhead(path: string) {
  if (!import.meta.env.DEV || !ahead || Date.now() - ahead.at > 3000) return;
  if (!path.startsWith("/leagues/") || ahead.paths.has(path) || NOT_AHEAD.some((re) => re.test(path))) return;
  if (warned.has(path)) return;
  warned.add(path);
  console.warn(`prefetch missed: ${path} on ${location.pathname}. Add it to TAB_CALLS (or NOT_AHEAD) in api/prefetch.ts.`);
}
