import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "../api/client";
import { fetchShared, peek, takeAhead } from "../api/cache";
import { checkFetchedAhead } from "../api/prefetch";

// Fetches `path` on mount and whenever it (or `refetchKey`) changes. Pass null to skip fetching
// (e.g. while signed out). `refetchKey` is for things that change the answer without changing
// the URL, like which user is signed in. `status` is the HTTP status of a failed request, so pages can tell a 404 from
// an outage. `reload()` refetches the same path.
//
// Answers are kept for the tab (api/cache.ts, YGO-214). Opening a path shows its last answer at once and asks again in
// the background (an unchanged answer keeps the same object, so nothing re-renders); one fetched ahead moments ago
// (api/prefetch.ts) is used as it is. A changed `refetchKey` or reload() always asks the backend.
export function useApi<T>(path: string | null, refetchKey?: string) {
  const [data, setData] = useState<T | null>(() => (path === null ? null : peek<T>(path)));
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<number | null>(null);
  const [version, setVersion] = useState(0);
  /** The path of the last fetch: the same path again means refetchKey or reload() asked for a fresh answer. */
  const fetched = useRef<string | null>(null);

  useEffect(() => {
    if (path === null) return;
    let cancelled = false;
    setError(null);
    setStatus(null);
    const opening = fetched.current !== path;
    fetched.current = path;
    if (opening) {
      checkFetchedAhead(path);   // dev builds: warns about a league page call api/prefetch.ts doesn't know
      const kept = peek<T>(path);
      if (kept !== null) setData(kept);
      if (kept !== null && takeAhead(path)) return;
    }
    fetchShared<T>(path, !opening)
      .then((d) => {
        if (cancelled) return;
        takeAhead(path);   // a fetch-ahead this one joined counts as used
        setData(d);
      })
      .catch((e: Error) => {
        if (cancelled) return;
        setData(null);
        setError(e.message);
        setStatus(e instanceof ApiError ? e.status : null);
      });
    return () => {
      cancelled = true;
    };
  }, [path, refetchKey, version]);

  const reload = useCallback(() => setVersion((v) => v + 1), []);

  return { data, error, status, loading: path !== null && data === null && error === null, reload };
}
