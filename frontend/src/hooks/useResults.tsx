import { useCallback, useEffect, useRef, useState, type RefObject } from "react";
import { apiGet } from "../api/client";
import Select from "../components/Select";
import { useApi } from "./useApi";

// Long card lists, the same in the deck editor's search and the draft's pool (YGO-176, YGO-177): 25, 50, 100 (the
// default) or all of them per page, as in Dueling Nexus. "All" fetches 100 at a time as the list nears its end.

export type PerPage = 25 | 50 | 100 | "all";
const FETCH_SIZE = 100;   // the server's largest page

/** The per-page choice, remembered in the browser under {@code key}. */
export function usePerPage(key: string): [PerPage, (p: PerPage) => void] {
  const [per, setPer] = useState<PerPage>(() => {
    try {
      const v = localStorage.getItem(key);
      return v === "all" ? "all" : v === "25" ? 25 : v === "50" ? 50 : 100;
    } catch { return 100; }
  });
  return [per, (p) => { setPer(p); try { localStorage.setItem(key, String(p)); } catch { /* private mode */ } }];
}

interface ResultPage<T> { total: number; page: number; pageSize: number; items: T[] }

/**
 * A search's results: one page of {@code per}, or with "all" every page fetched so far, {@code more()} asking for the next.
 * {@code urlFor} builds the request for a page; its first page's URL is the query, so a new search starts over.
 * {@code version} refetches a page when it changes (a pick made); "all" keeps what it has (the caller drops what's gone).
 */
export function useResults<T>(urlFor: (page: number, size: number) => string, page: number, per: PerPage, version?: string) {
  const all = per === "all";
  const paged = useApi<ResultPage<T>>(all ? null : urlFor(page, per), version);
  const query = all ? urlFor(0, FETCH_SIZE) : null;
  const [acc, setAcc] = useState<{ query: string | null; items: T[]; total: number | null; error: string | null; loading: boolean }>(
    { query: null, items: [], total: null, error: null, loading: false });
  const latest = useRef(urlFor);
  latest.current = urlFor;
  useEffect(() => {
    if (query === null) return;
    let cancelled = false;
    setAcc({ query, items: [], total: null, error: null, loading: true });
    apiGet<ResultPage<T>>(query)
      .then((r) => { if (!cancelled) setAcc({ query, items: r.items, total: r.total, error: null, loading: false }); })
      .catch((e: Error) => { if (!cancelled) setAcc({ query, items: [], total: null, error: e.message, loading: false }); });
    return () => { cancelled = true; };
  }, [query]);
  const now = useRef(acc);
  now.current = acc;
  const more = useCallback(() => {
    const a = now.current;
    if (a.loading || a.total === null || a.items.length >= a.total || a.query !== query) return;
    const next = Math.floor(a.items.length / FETCH_SIZE);
    now.current = { ...a, loading: true };
    setAcc(now.current);
    apiGet<ResultPage<T>>(latest.current(next, FETCH_SIZE))
      .then((r) => setAcc((b) => (b.query === query ? { ...b, items: [...b.items, ...r.items], loading: false } : b)))
      .catch((e: Error) => setAcc((b) => (b.query === query ? { ...b, error: e.message, loading: false } : b)));
  }, [query]);
  if (all) {
    return { items: acc.items, total: acc.total, error: acc.error, pageSize: FETCH_SIZE, lastPage: 0, more };
  }
  const d = paged.data;
  return { items: d?.items ?? [], total: d?.total ?? null, error: paged.error, pageSize: d?.pageSize ?? per,
           lastPage: d ? Math.max(0, Math.ceil(d.total / d.pageSize) - 1) : 0, more: undefined };
}

/** The per-page picker. */
export function PerPageSelect({ value, onChange }: { value: PerPage; onChange: (p: PerPage) => void }) {
  return (
    <Select className="compact sm result-per" value={String(value)} onChange={(v) => onChange(v === "all" ? "all" : Number(v) as PerPage)}
            ariaLabel="Results per page"
            options={[{ value: "25", label: "25" }, { value: "50", label: "50" }, { value: "100", label: "100" }, { value: "all", label: "All" }]} />
  );
}

/** "All": asks for the next hundred when this comes into view inside {@code root} (the list's scroller). */
export function LoadMore({ more, shown, total, root }: { more: () => void; shown: number; total: number; root: RefObject<HTMLElement | null> }) {
  const end = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = end.current;
    if (!el) return;
    const seen = new IntersectionObserver((es) => { if (es.some((e) => e.isIntersecting)) more(); },
      { root: root.current, rootMargin: "600px 0px" });
    seen.observe(el);
    return () => seen.disconnect();
  }, [more, shown, total, root]);
  if (shown >= total) return null;
  return <div ref={end} className="results-more muted small">Loading more… ({shown.toLocaleString()} of {total.toLocaleString()})</div>;
}
