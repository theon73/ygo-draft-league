import { createContext, useContext } from "react";
import { Link, NavLink, Outlet, useLocation, useParams } from "react-router-dom";
import type { LeagueDetail, LeagueSummary } from "../../api/client";
import { peek } from "../../api/cache";
import { useSession } from "../../auth/session";
import { useApi } from "../../hooks/useApi";
import { signedInHint } from "../../auth/signedInHint";
import { EmptyState, Loading, Skeleton } from "../../components/Feedback";
import { OverviewSkeleton, SeasonHeadSkeleton, opensOverview } from "./LeagueSkeletons";

// The shell for everything under /leagues/:leagueId. It loads the league once and renders the
// league-level tabs; the pages below it get the loaded league, plus a reload() to call after
// changing it, from useLeague(), so they don't refetch it themselves.
//
// This uses a React context rather than React Router's outlet context on purpose: outlet context
// only reaches the *direct* child route, and season pages sit two levels down (league → season →
// setup), where they'd get the season layout's context instead.
//
// Underneath, a league holds seasons (League → Season), but since YGO-140 the app shows only leagues: a league is one
// run of play, and playing again means a new league. The league opens on its season, whose layout (SeasonLayout)
// carries the tabs; this bar is just the league's name and, for its owner, Settings. Old leagues with several seasons
// (from before YGO-140) get a small season switcher in the season's header.

interface LeagueContext {
  league: LeagueDetail;
  reload: () => void;
}

const LeagueCtx = createContext<LeagueContext | null>(null);

export function useLeague(): LeagueContext {
  const ctx = useContext(LeagueCtx);
  if (!ctx) throw new Error("useLeague must be used inside a league page");
  return ctx;
}

const fmtDate = (iso: string) => new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });

export default function LeagueLayout() {
  const { leagueId } = useParams();
  const { session } = useSession();
  const { pathname } = useLocation();
  const user = session?.user;
  const league = useApi<LeagueDetail>(user && leagueId ? `/leagues/${encodeURIComponent(leagueId)}` : null, user?.identity);

  // Until the session and the league answer, the league's outline (YGO-278): for a browser that was signed in last
  // time (signedInHint), like Home's dashboard; otherwise "Loading…", since the answer may be "sign in".
  if (!session && !signedInHint()) return <Loading />;
  if (session && !user) {
    return <EmptyState title="Sign in to see this league"><p>Leagues are private to their members.</p></EmptyState>;
  }
  if (league.status === 404) {
    return (
      <EmptyState title="League not found" actions={<Link className="button" to="/leagues">Back to my leagues</Link>}>
        <p>It doesn't exist, or you're not a member.</p>
      </EmptyState>
    );
  }
  if (league.error) return <p className="bad">Couldn't load the league ({league.error})</p>;

  const l = league.data;
  // Coming from Home or My leagues, the list kept from there already has the league's name and its season's status:
  // the bar shows the name at once, and the outline takes the season's shape.
  const listed = l ? null : peek<LeagueSummary[]>("/leagues")?.find((x) => x.id === leagueId) ?? null;
  // One tree while it loads and once it has, so the bar is updated in place rather than drawn again.
  return (
    <section>
      <LeagueBar league={l ?? listed} />
      {l?.archivedAt && (
        // Kept for its results (YGO-103, like a deleted Gauntlet): members can look back, nobody can change anything.
        <p className="panel archived-note small">
          This league was deleted on {fmtDate(l.archivedAt)}. It's kept read-only so its members can look back at its
          seasons, drafts and results; nothing in it can be changed.
        </p>
      )}
      {l ? (
        <LeagueCtx.Provider value={{ league: l, reload: league.reload }}>
          <Outlet />
        </LeagueCtx.Provider>
      ) : (
        <>
          <SeasonHeadSkeleton />
          {opensOverview(pathname) && <OverviewSkeleton status={listed?.currentSeason?.status ?? null} manages={listed?.myRole === "OWNER"} />}
        </>
      )}
    </section>
  );
}

/**
 * The league's name, leading back to its current season, and its own pages on the right. A summary (from the kept
 * list of your leagues) while the league loads; null when not even that is known.
 */
function LeagueBar({ league: l }: { league: LeagueDetail | LeagueSummary | null }) {
  return (
    <div className="league-bar">
      <div className="league-name">
        <Link to="/leagues" className="crumb">Leagues</Link>
        <span className="sep" aria-hidden="true">/</span>
        <h1>{l ? <Link to={`/leagues/${l.id}`}>{l.name}</Link> : <Skeleton className="skeleton-title" />}</h1>
      </div>
      {l?.myRole === "OWNER" && !l.archivedAt && (
        <NavLink to="settings" className="button sm ghost league-settings-link"><GearIcon /> Settings</NavLink>
      )}
    </div>
  );
}

function GearIcon() {
  return (
    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <circle cx="12" cy="12" r="3" />
      <path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1Z" />
    </svg>
  );
}
