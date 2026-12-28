import type { SeasonStatus } from "../../api/client";
import { Skeleton } from "../../components/Feedback";

// A league's outline while it loads (YGO-278, docs/ux-guidelines.md "Loading smoothly"). A league page waits on three
// answers in turn before it draws: the league (LeagueLayout), then its season (SeasonLayout), then the tab's own data.
// They're requested side by side (api/prefetch.ts), but each layout used to show "Loading…" until its own came. Now
// each draws the outline of what's below it, in the real layout's classes, so the page fills in rather than
// replacing one spinner with the next.

/** The season's pills and the tab row, while the season loads. */
export function SeasonHeadSkeleton() {
  return (
    <>
      <div className="season-head" aria-hidden="true">
        <Skeleton className="skeleton-pill" />
        <Skeleton className="skeleton-pill" />
        <Skeleton className="skeleton-pill" />
      </div>
      <nav className="tabs" aria-hidden="true">
        {[0, 1, 2, 3, 4, 5].map((i) => <Skeleton key={i} className="skeleton-tab" />)}
      </nav>
    </>
  );
}

/**
 * The Overview tab's outline, by the season's status: setup's checklist (for whoever manages it) and three tiles; the
 * draft's callout, tiles and latest picks; or a season's matches with standings and pickups beside each other. `null`:
 * the status isn't known yet (a first visit straight to a league), so a season in play, the commonest landing.
 */
export function OverviewSkeleton({ status, manages = false }: { status: SeasonStatus | null; manages?: boolean }) {
  return (
    <div className="overview" aria-busy="true" aria-label="Loading the league">
      {status === "SETUP" ? (
        <>
          {manages && (
            <section className="overview-section">
              <Skeleton className="skeleton-heading" />
              <div className="skeleton-list">
                <Skeleton className="skeleton-row" />
                <Skeleton className="skeleton-row" />
                <Skeleton className="skeleton-row" />
              </div>
            </section>
          )}
          <section className="overview-section">
            <Skeleton className="skeleton-heading" />
            <div className="stat-tiles">
              {[0, 1, 2].map((i) => <Skeleton key={i} className="skeleton-tile" />)}
            </div>
            <Skeleton className="skeleton-heading" />
            <div className="skeleton-chips">
              {[0, 1, 2, 3, 4, 5].map((i) => <Skeleton key={i} className="skeleton-chip" />)}
            </div>
          </section>
        </>
      ) : status === "DRAFTING" ? (
        <section className="overview-section">
          <Skeleton className="skeleton-row" />
          <div className="stat-tiles skeleton-after">
            {[0, 1, 2, 3, 4].map((i) => <Skeleton key={i} className="skeleton-tile" />)}
          </div>
          <Skeleton className="skeleton-strip" />
        </section>
      ) : (
        <>
          <section className="overview-section">
            <Skeleton className="skeleton-heading" />
            <div className="skeleton-matchups">
              {[0, 1, 2, 3].map((i) => <Skeleton key={i} className="skeleton-row" />)}
            </div>
          </section>
          <div className="overview-grid">
            <section className="overview-section">
              <Skeleton className="skeleton-heading" />
              <Skeleton className="skeleton-table" />
            </section>
            <section className="overview-section">
              <Skeleton className="skeleton-heading" />
              <Skeleton className="skeleton-table" />
            </section>
          </div>
        </>
      )}
    </div>
  );
}

/** Whether an address opens a league's Overview: the league's own, a season's, or the tab itself. */
export function opensOverview(pathname: string): boolean {
  return /^\/leagues\/[^/]+(?:\/seasons\/[^/]+(?:\/overview)?)?\/?$/.test(pathname) && !pathname.startsWith("/leagues/new");
}
