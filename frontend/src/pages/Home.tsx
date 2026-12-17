import type { ReactNode } from "react";
import { Link, useSearchParams } from "react-router-dom";
import type { LeagueSummary, NeedsYouItem } from "../api/client";
import { useSession } from "../auth/session";
import { EmptyState, Skeleton } from "../components/Feedback";
import { firstName, signedInHint } from "../auth/signedInHint";
import NeedsYou from "../components/NeedsYou";
import { useApi } from "../hooks/useApi";
import LeagueCards from "./leagues/LeagueCards";

// The landing page: signed out, what the site is; signed in, a dashboard (YGO-31) of what needs
// you across your leagues, then the leagues themselves.
//
// Until the session answers (YGO-216), a browser that was signed in last time gets the dashboard's outline rather than
// the signed-out page for a moment; one that wasn't gets the signed-out page at once.
export default function Home() {
  const { session } = useSession();
  const [params] = useSearchParams();
  const user = session?.user;
  // One Dashboard for both, so the session's answer updates it in place rather than drawing it again.
  if (user) return <Dashboard first={firstName(user.displayName)} identity={user.identity} />;
  const hint = session === null ? signedInHint() : null;
  if (hint) return <Dashboard first={hint.firstName} identity={null} />;

  return (
    <section>
      {params.get("login") === "failed" && <p className="bad">Sign-in didn't work. Please try again.</p>}
      <div className="hero">
        <h1>Draft a format. <em>Play the season.</em></h1>
        <p>
          Run your own Yu-Gi-Oh draft league: pick a format and card pool, draft it with your friends, then trade, claim free
          agents and play it out to a champion.
        </p>
        <div className="hero-actions">
          {user ? (
            <Link className="button primary" to="/leagues">Go to my leagues</Link>
          ) : session?.providers.includes("google") ? (
            <a className="button primary" href="/api/oauth2/authorization/google">Sign in with Google</a>
          ) : null}
          <Link className="button" to="/cards">Browse the cards</Link>
        </div>
      </div>
      <div className="features">
        <div className="panel"><h4>Any format</h4><p>Choose a TCG date and ban list; the card pool and copy limits follow from it.</p></div>
        <div className="panel"><h4>A live draft</h4><p>Snake or linear, with pick timers, draft plans and Discord pings when you're on the clock.</p></div>
        <div className="panel"><h4>A full season</h4><p>Trades, free agency, a round-robin schedule, standings and playoffs to crown a champion.</p></div>
      </div>
    </section>
  );
}

/** `identity` null: the session hasn't answered yet (only a hint says who), so just the outline. */
function Dashboard({ first, identity }: { first: string; identity: string | null }) {
  // Keyed on the identity so the dev switcher's "log in as…" refetches.
  const needs = useApi<NeedsYouItem[]>(identity && "/me/needs-you", identity ?? undefined);
  const leagues = useApi<LeagueSummary[]>(identity && "/leagues", identity ?? undefined);
  // Both sections appear together (YGO-216): they load side by side, so waiting for the slower one costs little, and
  // the page fills in once instead of section by section.
  if (identity === null || needs.loading || leagues.loading) return <DashboardFrame first={first}><DashboardSkeleton /></DashboardFrame>;
  return (
    <DashboardFrame first={first}>
      <div className="appear">
        <h4>Needs you</h4>
        {needs.error ? <p className="bad">Couldn't load what needs you ({needs.error})</p>
          : needs.data!.length === 0 ? <p className="muted all-clear">Nothing needs you right now.</p>
          : <NeedsYouSections items={needs.data!} onChanged={needs.reload} />}

        <LeaguesHead />
        {leagues.error ? <p className="bad">Couldn't load your leagues ({leagues.error})</p>
          : leagues.data!.every((l) => l.archivedAt) ? (
            <EmptyState title="No leagues yet" actions={<Link className="button primary" to="/leagues/new">Create a league</Link>}>
              <p>Create one, or ask a league owner for an invite link.</p>
            </EmptyState>
          ) : <LeagueCards leagues={leagues.data!.filter((l) => !l.archivedAt)} />}
      </div>
    </DashboardFrame>
  );
}

/** The dashboard's heading, the same while it loads and once it has, so nothing above the content moves. */
function DashboardFrame({ first, children }: { first: string; children: ReactNode }) {
  return (
    <section className="dashboard">
      <h1>Welcome back, {first}</h1>
      {children}
    </section>
  );
}

function LeaguesHead() {
  return (
    <div className="section-head">
      <h4>Your leagues</h4>
      <Link className="button sm" to="/leagues/new">Create a league</Link>
    </div>
  );
}

/** The dashboard's outline while it loads: two Needs you rows and two league cards. */
function DashboardSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading your dashboard">
      <h4>Needs you</h4>
      <div className="skeleton-list">
        <Skeleton className="skeleton-row" />
        <Skeleton className="skeleton-row" />
      </div>
      <LeaguesHead />
      <ul className="league-cards">
        <li><Skeleton className="skeleton-card" /></li>
        <li><Skeleton className="skeleton-card" /></li>
      </ul>
    </div>
  );
}

/**
 * Home's Needs you, in sections (YGO-81): leagues, Gauntlet and friends, each only when it has something. Headings rather
 * than colours, to keep to the one gold accent. Order within a section is the server's (your own things, then by deadline).
 */
const NEEDS_SECTIONS: { label: string; test: (i: NeedsYouItem) => boolean }[] = [
  { label: "Leagues", test: (i) => !i.gauntletId && !["FRIEND_REQUEST", "GAUNTLET_INVITE"].includes(i.kind) },
  { label: "Gauntlet", test: (i) => !!i.gauntletId || i.kind === "GAUNTLET_INVITE" },
  { label: "Friends", test: (i) => i.kind === "FRIEND_REQUEST" },
];

function NeedsYouSections({ items, onChanged }: { items: NeedsYouItem[]; onChanged: () => void }) {
  return (
    <div className="needs-sections">
      {NEEDS_SECTIONS.map(({ label, test }) => {
        const mine = items.filter(test);
        if (mine.length === 0) return null;
        return (
          <section key={label} className="needs-section" aria-label={label}>
            <h5>{label} <span className="muted">{mine.length}</span></h5>
            <NeedsYou items={mine} showWhere onChanged={onChanged} />
          </section>
        );
      })}
    </div>
  );
}
