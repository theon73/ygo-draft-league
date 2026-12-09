import { useState } from "react";
import { Navigate, useNavigate } from "react-router-dom";
import { apiPost, type SeasonSummary } from "../../api/client";
import { EmptyState } from "../../components/Feedback";
import { useLeague } from "./LeagueLayout";

// /leagues/:id opens the league's season (the newest, for an old league with several). Since YGO-140 a new league gets
// its season as it's created; one made before that, or left half-way through the wizard, has none yet, and its owner
// sets it up from here.
export default function LeagueHome() {
  const { league, reload } = useLeague();
  const navigate = useNavigate();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  if (league.currentSeasonId) return <Navigate to={`seasons/${league.currentSeasonId}`} replace />;
  if (league.myRole !== "OWNER" || league.archivedAt) {
    return <EmptyState title="Not set up yet"><p>The league owner hasn't set up the league's rules and draft yet.</p></EmptyState>;
  }
  const setUp = async () => {
    setBusy(true);
    setError(null);
    try {
      const s = await createLeagueSeason(league.id, league.name);
      reload();
      navigate(`/leagues/${league.id}/seasons/${s.id}/setup/1`);
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  return (
    <EmptyState title="Set up your league" actions={<button className="primary" disabled={busy} onClick={() => void setUp()}>Set it up</button>}>
      <p>A short guided setup: who plays, the format, the card pool and the draft. Invite people from its Players tab.</p>
      {error && <p className="bad">{error}</p>}
    </EmptyState>
  );
}

/** The league's one season (YGO-140), named after the league, started in the guided setup. */
export function createLeagueSeason(leagueId: string, name: string): Promise<SeasonSummary> {
  return apiPost<SeasonSummary>(`/leagues/${leagueId}/seasons`, { name, guided: true });
}

/** Old league-level pages (Seasons, New season, Members): to the league's season, on `tab` if given. */
export function LeagueRedirect({ tab }: { tab?: string }) {
  const { league } = useLeague();
  if (!league.currentSeasonId) return <Navigate to={`/leagues/${league.id}`} replace />;
  return <Navigate to={`/leagues/${league.id}/seasons/${league.currentSeasonId}${tab ? `/${tab}` : ""}`} replace />;
}
