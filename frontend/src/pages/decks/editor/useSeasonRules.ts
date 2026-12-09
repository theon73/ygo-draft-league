import { useCallback, useEffect, useState } from "react";
import type { BanStatus } from "../../../api/client";
import { deckApi, type DeckRules, type SeasonFormat } from "../../../api/decks";
import { seasonCheck, type SeasonCheck } from "./deckState";

// A season deck's rules (YGO-133): the season's pool, copy limits and rosters, fetched when the editor opens and again on
// `reload` and whenever the window regains focus (a trade or claim elsewhere changes the roster). Null until loaded, and
// for decks without a season.

export interface SeasonRules {
  raw: DeckRules;
  check: SeasonCheck;
  statuses: Map<number, BanStatus>;   // the season's list, for the badges
}

export function useSeasonRules(season: SeasonFormat | null): { rules: SeasonRules | null; error: string | null; reload: () => void } {
  const leagueId = season?.leagueId ?? null;
  const seasonId = season?.seasonId ?? null;
  const [state, setState] = useState<{ key: string; rules: SeasonRules | null; error: string | null } | null>(null);
  const [tick, setTick] = useState(0);
  const key = leagueId && seasonId ? `${leagueId}/${seasonId}` : null;
  useEffect(() => {
    if (!leagueId || !seasonId) return;
    let live = true;
    deckApi.deckRules(leagueId, seasonId).then(
      (r) => live && setState({
        key: `${leagueId}/${seasonId}`, error: null,
        rules: { raw: r, check: seasonCheck(r), statuses: new Map(Object.entries(r.banStatuses).map(([id, s]) => [Number(id), s])) },
      }),
      (e: Error) => live && setState({ key: `${leagueId}/${seasonId}`, rules: null, error: e.message }));
    return () => { live = false; };
  }, [leagueId, seasonId, tick]);
  const reload = useCallback(() => setTick((t) => t + 1), []);
  // Coming back to the tab (after a claim or trade on the league's pages) picks up the roster as it is now.
  useEffect(() => {
    if (!key) return;
    window.addEventListener("focus", reload);
    return () => window.removeEventListener("focus", reload);
  }, [key, reload]);
  const current = state && state.key === key ? state : null;
  return { rules: current?.rules ?? null, error: current?.error ?? null, reload };
}
