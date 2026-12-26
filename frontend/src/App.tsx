import { Suspense, useLayoutEffect, useState } from "react";
import { Link, Navigate, NavLink, Route, Routes, useLocation } from "react-router-dom";
import Home from "./pages/Home";
import Placeholder from "./pages/Placeholder";
import AccountMenu from "./auth/AccountMenu";
import { PendingInviteRedirect } from "./auth/pendingPath";
import AccountPage, { ChooseUsername } from "./pages/AccountPage";
import SiteFooter from "./components/SiteFooter";
import { useSession } from "./auth/session";
import Bell from "./components/Bell";
import ChallengeToasts from "./components/ChallengeToasts";
import HeaderMenu from "./components/HeaderMenu";
import {
  AdminPage, BundleWorkshopPage, CardReviewPage, DevBoardPage, Explore, CardView, BanListView,
  MyLeagues, LeagueLayout, LeagueHome, LeagueRedirect, LeagueSettings, SeasonLayout,
  SeasonIndex, SeasonSetup, SeasonRulesPage, SeasonPoolPage, SeasonDraftPage, OverviewPage,
  SetupWizard, NewLeagueWizard, RostersPage, RosterPage, FreeAgentsPage, SeasonCardPage,
  TransactionsPage, MessagesRedirect, SchedulePage, StandingsPage, PlayoffsRedirect, GauntletsPage,
  StatsPage, PlayerHistoryPage, NewGauntletPage, GauntletPage, GauntletInvitePage, RatingsPage,
  BundleRatingsPage, RatingSetsPage, FriendsPage, FriendLinkPage, ProfilePage, PrivacyPage,
  DuelsPage, DuelPage, PlayerDuelPage, MatchPage, WatchRedirect, DecksPage,
  DeckPage, InvitePage,
} from "./lazyPages";
import { Loading } from "./components/Feedback";
import { prefetchFor } from "./api/prefetch";
import { signedInHint } from "./auth/signedInHint";

// The main nav (YGO-144): "Play" (the game modes besides leagues, in a drop-down) first, then Leagues, then your tools. Home is the
// logo; Friends, your account and Sign out are in the avatar menu (AccountMenu).
const PLAY = [
  { to: "/gauntlets", label: "Gauntlet", hint: "Draft a deck one pick of three at a time, then play it out" },
  { to: "/duels", label: "Bot Duel", hint: "Practice against the bot with one of your decks", signedIn: true },   // YGO-124
  { to: "/duels/players", label: "Player Duel", hint: "Challenge a friend, or anyone you send a link to", signedIn: true },   // YGO-148
];
const NAV = [
  { to: "/decks", label: "Decks", signedIn: true },   // YGO-128
  { to: "/cards", label: "Card Database" },
];

/**
 * The logo (YGO-257, "clean cut"): a card split by one slash, the top half in your colour, the bottom in the
 * opponent's. Its colours come from the theme (.brand-mark in styles.css); public/favicon.svg is the same drawing.
 */
function BrandMark() {
  return (
    <svg className="brand-mark" viewBox="0 0 64 64" aria-hidden="true">
      <path className="brand-you" transform="translate(-2.4 -2.4)" d="M20 8 H44 A4 4 0 0 1 48 12 V21 L16 45 V12 A4 4 0 0 1 20 8 Z" />
      <path className="brand-opp" transform="translate(2.4 2.4)" d="M48 21 V52 A4 4 0 0 1 44 56 H20 A4 4 0 0 1 16 52 V45 Z" />
      <path className="brand-slash" d="M9 50 L55 16" />
    </svg>
  );
}

export default function App() {
  const { session } = useSession();
  const { pathname } = useLocation();
  // Until the session answers, the nav guesses from the last visit (YGO-216), so a returning player's links don't pop in.
  const [wasSignedIn] = useState(() => signedInHint() !== null);
  const signedIn = session ? !!session.user : wasSignedIn;
  // Each page's API calls start together, as soon as its address is known (api/prefetch.ts, YGO-214). A layout effect
  // runs before the pages' own effects, so their useApi calls find these requests already on their way.
  useLayoutEffect(() => prefetchFor(pathname), [pathname]);
  // The privacy page is readable before anything else, even by a new player who hasn't picked a username yet.
  const mustChooseUsername = session?.user && session.user.usernameChosen === false && pathname !== "/privacy";
  return (
    <>
      <header className="topbar">
        <div className="wrap">
          <Link to="/" className="brand"><BrandMark />YGO Draft Duel</Link>
          <nav className="topnav" aria-label="Main">
            <HeaderMenu label="Play" trigger={<>Play <span className="menu-caret" aria-hidden="true" /></>}
                        active={PLAY.some((p) => pathname.startsWith(p.to))}
                        items={PLAY.filter((p) => !p.signedIn || signedIn)
                          .map((p) => ({ kind: "link" as const, to: p.to, label: p.label, hint: p.hint, active: pathname.startsWith(p.to) }))} />
            <NavLink to="/leagues">Leagues</NavLink>
            {NAV.filter((n) => !n.signedIn || signedIn).map((n) => (
              <NavLink key={n.to} to={n.to}>{n.label}</NavLink>
            ))}
            {/* YGO-228: site admins' tools, for them alone. */}
            {session?.user?.admin && <NavLink to="/admin">Admin</NavLink>}
          </nav>
          {session?.user && <Bell identity={session.user.identity} />}
          {session?.user && <ChallengeToasts identity={session.user.identity} />}
          <AccountMenu />
        </div>
      </header>
      <main className="wrap">
        <PendingInviteRedirect />
        {/* A new player picks a username before anything else (YGO-83). */}
        {mustChooseUsername && session?.user ? <ChooseUsername suggested={session.user.displayName} /> : (
        // Shown while the first page of a visit loads its code (lazyPages); later navigations keep the old page up instead.
        <Suspense fallback={<Loading />}>
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/leagues" element={<MyLeagues />} />
          <Route path="/leagues/new" element={<NewLeagueWizard />} />
          {/* League pages share LeagueLayout (loads the league, shows the tabs); children render inside it. */}
          <Route path="/leagues/:leagueId" element={<LeagueLayout />}>
            <Route index element={<LeagueHome />} />
            {/* Seasons are out of sight since YGO-140 and Members is part of the Players tab: old links land in the league. */}
            <Route path="members" element={<LeagueRedirect tab="players" />} />
            <Route path="seasons" element={<LeagueRedirect />} />
            <Route path="seasons/new" element={<LeagueRedirect />} />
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
              <Route path="messages" element={<MessagesRedirect />} />
              {/* The tab was "Trades" until YGO-35; old links (and Needs-you items) still land. */}
              <Route path="trades" element={<MessagesRedirect />} />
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
          <Route path="/duels" element={<DuelsPage />} />
          <Route path="/duels/players" element={<PlayerDuelPage />} />
          <Route path="/duels/match/:code" element={<MatchPage />} />
          <Route path="/duels/match/:code/watch" element={<WatchRedirect />} />
          <Route path="/decks" element={<DecksPage />} />
          <Route path="/decks/:deckId" element={<DeckPage />} />
          <Route path="/admin" element={<AdminPage />} />
          <Route path="/duels/:duelId" element={<DuelPage />} />
          <Route path="/duels/:duelId/replay" element={<DuelPage replay />} />
          <Route path="/friends" element={<FriendsPage />} />
          <Route path="/friend/:code" element={<FriendLinkPage />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/players/:userId" element={<ProfilePage />} />
          <Route path="/privacy" element={<PrivacyPage />} />
          <Route path="/dev/board" element={<DevBoardPage />} />
          <Route path="*" element={<Placeholder title="Not found" />} />
        </Routes>
        </Suspense>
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

