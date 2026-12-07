import BundleWorkshopPage from "./pages/gauntlet/BundleWorkshopPage";
import CardReviewPage from "./pages/gauntlet/CardReviewPage";
import { Link, Navigate, NavLink, Route, Routes, useLocation } from "react-router-dom";
import Home from "./pages/Home";
import Placeholder from "./pages/Placeholder";
import AccountMenu from "./auth/AccountMenu";
import Explore from "./pages/explore/Explore";
import CardView from "./pages/explore/CardView";
import BanListView from "./pages/explore/BanListView";
import MyLeagues from "./pages/leagues/MyLeagues";
import LeagueLayout from "./pages/leagues/LeagueLayout";
import LeagueHome from "./pages/leagues/LeagueHome";
import MembersPage from "./pages/leagues/MembersPage";
import SeasonsPage from "./pages/leagues/SeasonsPage";
import LeagueSettings from "./pages/leagues/LeagueSettings";
import SeasonLayout, { SeasonIndex } from "./pages/leagues/SeasonLayout";
import SeasonSetup from "./pages/leagues/SeasonSetup";
import SeasonRulesPage from "./pages/leagues/SeasonRulesPage";
import SeasonPoolPage from "./pages/leagues/SeasonPoolPage";
import SeasonDraftPage from "./pages/leagues/SeasonDraftPage";
import OverviewPage from "./pages/leagues/OverviewPage";
import SetupWizard from "./pages/leagues/SetupWizard";
import NewSeasonPage from "./pages/leagues/NewSeasonPage";
import NewLeagueWizard from "./pages/leagues/NewLeagueWizard";
import RostersPage from "./pages/leagues/RostersPage";
import RosterPage from "./pages/leagues/RosterPage";
import FreeAgentsPage from "./pages/leagues/FreeAgentsPage";
import SeasonCardPage from "./pages/leagues/SeasonCardPage";
import TransactionsPage from "./pages/leagues/TransactionsPage";
import MessagesPage, { TradesRedirect } from "./pages/leagues/MessagesPage";
import SchedulePage from "./pages/leagues/SchedulePage";
import StandingsPage from "./pages/leagues/StandingsPage";
import PlayoffsRedirect from "./pages/leagues/PlayoffsPage";
import InvitePage, { PendingInviteRedirect } from "./pages/InvitePage";
import GauntletsPage from "./pages/gauntlet/GauntletsPage";
import StatsPage from "./pages/gauntlet/StatsPage";
import PlayerHistoryPage from "./pages/gauntlet/PlayerHistoryPage";
import NewGauntletPage from "./pages/gauntlet/NewGauntletPage";
import GauntletPage from "./pages/gauntlet/GauntletPage";
import GauntletInvitePage from "./pages/gauntlet/GauntletInvitePage";
import RatingsPage, { BundleRatingsPage, RatingSetsPage } from "./pages/gauntlet/RatingsPage";
import FriendsPage, { FriendLinkPage } from "./pages/FriendsPage";
import AccountPage, { ChooseUsername } from "./pages/AccountPage";
import ProfilePage from "./pages/ProfilePage";
import PrivacyPage from "./pages/PrivacyPage";
import SiteFooter from "./components/SiteFooter";
import DuelsPage from "./pages/duel/DuelsPage";
import DuelPage from "./pages/duel/DuelPage";
import { useSession } from "./auth/session";
import Bell from "./components/Bell";

const NAV = [
  { to: "/", label: "Home" },
  { to: "/leagues", label: "Leagues" },
  { to: "/gauntlets", label: "Gauntlet" },
  { to: "/duels", label: "Duels", signedIn: true, admin: true },   // YGO-112: site admins only while it's built
  { to: "/cards", label: "Cards" },
  { to: "/friends", label: "Friends", signedIn: true },   // YGO-81
];

export default function App() {
  const { session } = useSession();
  const { pathname } = useLocation();
  // The privacy page is readable before anything else, even by a new player who hasn't picked a username yet.
  const mustChooseUsername = session?.user && session.user.usernameChosen === false && pathname !== "/privacy";
  return (
    <>
      <header className="topbar">
        <div className="wrap">
          <Link to="/" className="brand"><span className="brand-mark" aria-hidden="true" />YGO Draft Duel</Link>
          <nav className="topnav" aria-label="Main">
            {NAV.filter((n) => (!n.signedIn || session?.user) && (!n.admin || session?.user?.admin)).map((n) => (
              <NavLink key={n.to} to={n.to} end={n.to === "/"}>
                {n.label}
              </NavLink>
            ))}
          </nav>
          {session?.user && <Bell identity={session.user.identity} />}
          <AccountMenu />
        </div>
      </header>
      <main className="wrap">
        <PendingInviteRedirect />
        {/* A new player picks a username before anything else (YGO-83). */}
        {mustChooseUsername && session?.user ? <ChooseUsername suggested={session.user.displayName} /> : (
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/leagues" element={<MyLeagues />} />
          <Route path="/leagues/new" element={<NewLeagueWizard />} />
          {/* League pages share LeagueLayout (loads the league, shows the tabs); children render inside it. */}
          <Route path="/leagues/:leagueId" element={<LeagueLayout />}>
            <Route index element={<LeagueHome />} />
            <Route path="members" element={<MembersPage />} />
            <Route path="seasons" element={<SeasonsPage />} />
            <Route path="seasons/new" element={<NewSeasonPage />} />
            <Route path="settings" element={<LeagueSettings />} />
            {/* A season's own pages. The index opens the tab that fits the season's state (see SeasonIndex). */}
            <Route path="seasons/:seasonId" element={<SeasonLayout />}>
              <Route index element={<SeasonIndex />} />
              <Route path="players" element={<SeasonSetup />} />
              <Route path="rules" element={<SeasonRulesPage />} />
              <Route path="pool" element={<SeasonPoolPage />} />
              <Route path="draft" element={<SeasonDraftPage />} />
              <Route path="rosters" element={<RostersPage />} />
              {/* "free-agents" is a fixed path, so React Router prefers it over the :memberId pattern. */}
              <Route path="rosters/free-agents" element={<FreeAgentsPage />} />
              <Route path="rosters/:memberId" element={<RosterPage />} />
              <Route path="cards/:cardId" element={<SeasonCardPage />} />
              <Route path="standings" element={<StandingsPage />} />
              <Route path="playoffs" element={<PlayoffsRedirect />} />
              <Route path="messages" element={<MessagesPage />} />
              {/* The tab was "Trades" until YGO-35; old links (and Needs-you items) still land. */}
              <Route path="trades" element={<TradesRedirect />} />
              <Route path="overview" element={<OverviewPage />} />
              <Route path="setup" element={<SetupWizard />} />
              <Route path="setup/:step" element={<SetupWizard />} />
              <Route path="schedule" element={<SchedulePage />} />
              <Route path="transactions" element={<TransactionsPage />} />
            </Route>
          </Route>
          <Route path="/cards" element={<Explore />} />
          <Route path="/cards/:id" element={<CardView />} />
          <Route path="/cards/banlists/:id" element={<BanListView />} />
          {/* The Explorer became Cards (YGO-38); old links keep working. */}
          <Route path="/explore" element={<OldExploreLink />} />
          <Route path="/explore/cards/:id" element={<OldExploreLink />} />
          <Route path="/explore/banlists/:id" element={<OldExploreLink />} />
          <Route path="/invite/:code" element={<InvitePage />} />
          <Route path="/gauntlets" element={<GauntletsPage />} />
          <Route path="/gauntlets/new" element={<NewGauntletPage />} />
          <Route path="/gauntlets/stats" element={<StatsPage />} />
          <Route path="/gauntlets/players/:userId" element={<PlayerHistoryPage />} />
          <Route path="/gauntlets/ratings" element={<RatingSetsPage />} />
          <Route path="/gauntlets/ratings/:set" element={<RatingsPage />} />
          <Route path="/gauntlets/ratings/bundles/:set" element={<BundleRatingsPage />} />
          <Route path="/gauntlets/ratings/workshop/:set" element={<BundleWorkshopPage />} />
          <Route path="/gauntlets/ratings/review/:set" element={<CardReviewPage />} />
          <Route path="/gauntlets/:id" element={<GauntletPage />} />
          <Route path="/gauntlet-invite/:code" element={<GauntletInvitePage />} />
          <Route path="/duels" element={<AdminOnly><DuelsPage /></AdminOnly>} />
          <Route path="/duels/:duelId" element={<AdminOnly><DuelPage /></AdminOnly>} />
          <Route path="/friends" element={<FriendsPage />} />
          <Route path="/friend/:code" element={<FriendLinkPage />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/players/:userId" element={<ProfilePage />} />
          <Route path="/privacy" element={<PrivacyPage />} />
          <Route path="*" element={<Placeholder title="Not found" />} />
        </Routes>
        )}
      </main>
      <SiteFooter />
    </>
  );
}

/** An Explorer link from before YGO-38: the same page under /cards (search and filters kept). */
function OldExploreLink() {
  const { pathname, search } = useLocation();
  const to = pathname.replace(/^\/explore\/cards\//, "/cards/").replace(/^\/explore/, "/cards");
  return <Navigate to={to + search} replace />;
}

/** Pages only site admins see for now (duels, while they're built: YGO-112); anyone else gets "Not found". */
function AdminOnly({ children }: { children: React.ReactNode }) {
  const { session } = useSession();
  if (!session) return null; // still loading
  return session.user?.admin ? <>{children}</> : <Placeholder title="Not found" />;
}
