import { lazy, type ComponentType } from "react";
import { EmptyState } from "./components/Feedback";

// Pages load their code the first time they're shown (YGO-213). Before, every visit downloaded every page's code
// (about 1 MB of script, 317 KB compressed) before showing anything; now the first download is the app's frame and
// the page you opened, and the rest arrives in the background once the page is up (prefetchPages).
//
// Each page is a separate import() that Vite turns into its own file. Navigations are React transitions (React
// Router does that), so while the next page's code loads the current page stays on screen instead of flashing a
// spinner.

// Which part of the site a page belongs to, by the first segment of its address. A league page nests three lazy pieces
// (league frame, season frame, the tab), and each only renders once the one above it has loaded its data; loading
// them one by one would add a round trip each. So the first page of a visit loads its whole area at once
// (preloadArea).
type Area = "leagues" | "cards" | "gauntlets" | "duels" | "other";
const AREA_OF_SEGMENT: Record<string, Area> = {
  leagues: "leagues", cards: "cards", explore: "cards", gauntlets: "gauntlets", "gauntlet-invite": "gauntlets",
  duels: "duels", decks: "duels",
};

const loaders: Array<{ area: Area; load: () => Promise<unknown> }> = [];

/** A page from a module, by export name, loaded on first use. */
function page<M extends Record<K, ComponentType<any>>, K extends keyof M>(area: Area, load: () => Promise<M>, name: K) {
  loaders.push({ area, load });
  return lazy(() =>
    load().then(
      (m) => ({ default: m[name] }),
      // After a deploy, a tab opened before it asks for page files that no longer exist (each build names its files
      // by their contents). The fix is the new version of the app: reload once. If that just happened, show a
      // message instead of reloading in a loop.
      () => (reloadOnce() ? new Promise<never>(() => {}) : { default: LoadFailed as unknown as M[K] }),
    ),
  );
}

const RELOADED_AT = "ygo.pageReloadAt";

function reloadOnce(): boolean {
  const last = Number(sessionStorage.getItem(RELOADED_AT) ?? 0);
  if (Date.now() - last < 30_000) return false;
  sessionStorage.setItem(RELOADED_AT, String(Date.now()));
  window.location.reload();
  return true;
}

function LoadFailed() {
  return (
    <EmptyState title="This page didn't load"
                actions={<button type="button" onClick={() => window.location.reload()}>Reload</button>}>
      <p>Check your connection, then reload. If the site was just updated, a reload picks up the new version.</p>
    </EmptyState>
  );
}

/** Starts loading the code of every page in the area of this address (see Area), alongside the app itself. */
export function preloadArea(pathname: string) {
  const area = AREA_OF_SEGMENT[pathname.split("/")[1] ?? ""];
  if (!area) return;
  loaders.filter((l) => l.area === area).forEach((l) => l.load().catch(() => {}));   // a failure shows on use
}

/**
 * Downloads every page's code in the background, so later navigations don't wait for it. Runs once the first page
 * has loaded and the browser is idle, and not at all with the data saver on.
 */
export function prefetchPages() {
  const saveData = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection?.saveData;
  if (saveData) return;
  const start = () => loaders.forEach((l) => l.load().catch(() => {}));   // a failure here is retried on use
  const whenIdle = () =>
    typeof window.requestIdleCallback === "function" ? window.requestIdleCallback(start, { timeout: 5000 }) : setTimeout(start, 1000);
  const later = () => window.setTimeout(whenIdle, 1500);
  if (document.readyState === "complete") later();
  else window.addEventListener("load", later, { once: true });
}

// Leagues
export const MyLeagues = page("leagues", () => import("./pages/leagues/MyLeagues"), "default");
export const NewLeagueWizard = page("leagues", () => import("./pages/leagues/NewLeagueWizard"), "default");
export const LeagueLayout = page("leagues", () => import("./pages/leagues/LeagueLayout"), "default");
export const LeagueHome = page("leagues", () => import("./pages/leagues/LeagueHome"), "default");
export const LeagueRedirect = page("leagues", () => import("./pages/leagues/LeagueHome"), "LeagueRedirect");
export const LeagueSettings = page("leagues", () => import("./pages/leagues/LeagueSettings"), "default");
export const SeasonLayout = page("leagues", () => import("./pages/leagues/SeasonLayout"), "default");
export const SeasonIndex = page("leagues", () => import("./pages/leagues/SeasonLayout"), "SeasonIndex");
export const SeasonSetup = page("leagues", () => import("./pages/leagues/SeasonSetup"), "default");
export const SeasonRulesPage = page("leagues", () => import("./pages/leagues/SeasonRulesPage"), "default");
export const SeasonPoolPage = page("leagues", () => import("./pages/leagues/SeasonPoolPage"), "default");
export const SeasonDraftPage = page("leagues", () => import("./pages/leagues/SeasonDraftPage"), "default");
export const OverviewPage = page("leagues", () => import("./pages/leagues/OverviewPage"), "default");
export const SetupWizard = page("leagues", () => import("./pages/leagues/SetupWizard"), "default");
export const RostersPage = page("leagues", () => import("./pages/leagues/RostersPage"), "default");
export const RosterPage = page("leagues", () => import("./pages/leagues/RosterPage"), "default");
export const FreeAgentsPage = page("leagues", () => import("./pages/leagues/FreeAgentsPage"), "default");
export const SeasonCardPage = page("leagues", () => import("./pages/leagues/SeasonCardPage"), "default");
export const TransactionsPage = page("leagues", () => import("./pages/leagues/TransactionsPage"), "default");
export const MessagesRedirect = page("leagues", () => import("./pages/leagues/MessagesPage"), "MessagesRedirect");
export const SchedulePage = page("leagues", () => import("./pages/leagues/SchedulePage"), "default");
export const StandingsPage = page("leagues", () => import("./pages/leagues/StandingsPage"), "default");
export const PlayoffsRedirect = page("leagues", () => import("./pages/leagues/PlayoffsPage"), "default");

// Card database
export const Explore = page("cards", () => import("./pages/explore/Explore"), "default");
export const CardView = page("cards", () => import("./pages/explore/CardView"), "default");
export const BanListView = page("cards", () => import("./pages/explore/BanListView"), "default");

// Gauntlets
export const GauntletsPage = page("gauntlets", () => import("./pages/gauntlet/GauntletsPage"), "default");
export const StatsPage = page("gauntlets", () => import("./pages/gauntlet/StatsPage"), "default");
export const PlayerHistoryPage = page("gauntlets", () => import("./pages/gauntlet/PlayerHistoryPage"), "default");
export const NewGauntletPage = page("gauntlets", () => import("./pages/gauntlet/NewGauntletPage"), "default");
export const GauntletPage = page("gauntlets", () => import("./pages/gauntlet/GauntletPage"), "default");
export const GauntletInvitePage = page("gauntlets", () => import("./pages/gauntlet/GauntletInvitePage"), "default");
export const RatingsPage = page("gauntlets", () => import("./pages/gauntlet/RatingsPage"), "default");
export const BundleRatingsPage = page("gauntlets", () => import("./pages/gauntlet/RatingsPage"), "BundleRatingsPage");
export const RatingSetsPage = page("gauntlets", () => import("./pages/gauntlet/RatingsPage"), "RatingSetsPage");
export const BundleWorkshopPage = page("gauntlets", () => import("./pages/gauntlet/BundleWorkshopPage"), "default");
export const CardReviewPage = page("gauntlets", () => import("./pages/gauntlet/CardReviewPage"), "default");

// Duels and decks
export const DuelsPage = page("duels", () => import("./pages/duel/DuelsPage"), "default");
export const DuelPage = page("duels", () => import("./pages/duel/DuelPage"), "default");
export const PlayerDuelPage = page("duels", () => import("./pages/duel/PlayerDuelPage"), "default");
export const MatchPage = page("duels", () => import("./pages/duel/MatchPage"), "default");
export const WatchRedirect = page("duels", () => import("./pages/duel/MatchPage"), "WatchRedirect");
export const DecksPage = page("duels", () => import("./pages/decks/DecksPage"), "default");
export const DeckPage = page("duels", () => import("./pages/decks/DeckPage"), "default");

// The rest
export const InvitePage = page("other", () => import("./pages/InvitePage"), "default");
export const FriendsPage = page("other", () => import("./pages/FriendsPage"), "default");
export const FriendLinkPage = page("other", () => import("./pages/FriendsPage"), "FriendLinkPage");
export const ProfilePage = page("other", () => import("./pages/ProfilePage"), "default");
export const PrivacyPage = page("other", () => import("./pages/PrivacyPage"), "default");
export const DevBoardPage = page("other", () => import("./pages/DevBoardPage"), "default");
export const AdminPage = page("other", () => import("./pages/admin/AdminPage"), "default");   // YGO-228
