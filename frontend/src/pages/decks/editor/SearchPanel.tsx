import { createContext, memo, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from "react";
import { apiGet } from "../../../api/client";
import Select from "../../../components/Select";
import type { BanStatus, CatalogCard, PoolCard, PoolFacets } from "../../../api/client";
import type { DeckCard } from "../../../api/decks";
import CardImage from "../../../components/CardImage";
import { cardStats } from "../../../components/cardStats";
import { Loading } from "../../../components/Feedback";
import { useApi } from "../../../hooks/useApi";
import PoolFilters from "../../leagues/PoolFilters";
import { poolQueryString } from "../../leagues/poolQuery";
import { usePoolParams } from "../../leagues/usePoolParams";
import { fmtDay } from "../../explore/Explore";
import { statusLabel } from "../../explore/banStatus";
import { copiesOf, holding, MAX_COPIES, type DeckList, type Limits, type SeasonCheck } from "./deckState";

// The editor's left column (YGO-129): the whole catalog, searched as you type with the Cards page's filters, a page at a
// time from the server. Click a card to add a copy to the deck, shift-click (or "Side") for the Side Deck, or drag it
// onto a section. Cards dragged out of the deck and dropped here are taken out. The search lives in the URL like the
// Cards page's, so reloading keeps it.
//
// A deck built for a league season (YGO-133) searches that season's pool instead: your roster and the free agents by
// default (Theo: free agents are for planning, and flagged), or either alone. Cards on other rosters aren't offered.

/**
 * Results per page (YGO-176), as in Dueling Nexus: 25, 50, 100 (the default), or all of them, fetched 100 at a time as
 * the list nears its end. Remembered in the browser.
 */
type PerPage = 25 | 50 | 100 | "all";
const PER_PAGE_KEY = "deckEditor.perPage";
const FETCH_SIZE = 100;   // the server's largest page
function usePerPage(): [PerPage, (p: PerPage) => void] {
  const [per, setPer] = useState<PerPage>(() => {
    try {
      const v = localStorage.getItem(PER_PAGE_KEY);
      return v === "all" ? "all" : v === "25" ? 25 : v === "50" ? 50 : 100;
    } catch { return 100; }
  });
  return [per, (p) => { setPer(p); try { localStorage.setItem(PER_PAGE_KEY, String(p)); } catch { /* private mode */ } }];
}

interface ResultPage<T> { total: number; page: number; pageSize: number; items: T[] }

/**
 * A search's results: one page of {@code per}, or with "all" every page fetched so far, {@code more()} asking for the next.
 * {@code urlFor} builds the request for a page; its first page's URL is the query, so a new search starts over.
 */
function useResults<T>(urlFor: (page: number, size: number) => string, page: number, per: PerPage) {
  const all = per === "all";
  const paged = useApi<ResultPage<T>>(all ? null : urlFor(page, per));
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

/**
 * The deck's handlers, behind stable functions: a result tile redraws only when its own card, count or badge changes
 * (YGO-176), not every time the deck does, which matters with hundreds of results on screen.
 */
function useStable<A extends unknown[]>(fn: (...args: A) => void): (...args: A) => void {
  const ref = useRef(fn);
  ref.current = fn;
  return useCallback((...args: A) => ref.current(...args), []);
}

/**
 * How results show (YGO-176): card art in a grid (the default: cards are recognised by their art, as in Dueling Nexus),
 * or the compact list with each card's stats. Remembered in the browser.
 */
type ResultView = "cards" | "list";
const VIEW_KEY = "deckEditor.resultView";
const ViewContext = createContext<ResultView>("cards");
function useResultView(): [ResultView, (v: ResultView) => void] {
  const [view, setView] = useState<ResultView>(() => { try { return localStorage.getItem(VIEW_KEY) === "list" ? "list" : "cards"; } catch { return "cards"; } });
  return [view, (v) => { setView(v); try { localStorage.setItem(VIEW_KEY, v); } catch { /* private mode */ } }];
}

/** A catalog row as the deck's card type (the catalog sends one artwork; the editor uses the card's first). */
export function deckCard(c: CatalogCard): DeckCard {
  return {
    cardId: c.cardId, name: c.name, cardType: c.cardType, frameType: "", race: c.race, attribute: c.attribute, level: c.level,
    rank: c.rank, linkRating: c.linkRating, atk: c.atk, def: c.def, passcodes: [c.passcode], tcgDate: c.tcgDate,
  };
}

/** A pool row as the deck's card type. */
export function poolDeckCard(c: PoolCard): DeckCard {
  return {
    cardId: c.cardId, name: c.name, cardType: c.cardType, frameType: "", race: c.race, attribute: c.attribute, level: c.level,
    rank: c.rank, linkRating: c.linkRating, atk: c.atk, def: c.def, passcodes: [c.passcode], tcgDate: c.tcgDate,
  };
}

/** A season deck's search: the season, whether it has a ban list (for the filter), and its rules once loaded. */
export interface SeasonSource { leagueId: string; seasonId: string; banList: boolean; player: boolean; check: SeasonCheck | null }

type Holder = "MINE_OR_FREE" | "MINE" | "FREE" | "ALL";
const HOLDERS: Record<"player" | "watcher", { value: Holder; label: string; title: string }[]> = {
  player: [
    { value: "MINE_OR_FREE", label: "Mine + free agents", title: "Your roster and the cards nobody holds" },
    { value: "MINE", label: "My roster", title: "Only the cards you hold" },
    { value: "FREE", label: "Free agents", title: "Cards nobody holds: claim them to play them in league matches" },
  ],
  watcher: [
    { value: "ALL", label: "Whole pool", title: "Every card in the league's pool" },
    { value: "FREE", label: "Free agents", title: "Cards nobody holds" },
  ],
};

export default function SearchPanel({ season, ...rest }: SearchProps & { season: SeasonSource | null }) {
  // Keyed on the season, so switching formats starts the holder choice afresh.
  return season ? <PoolSearch key={`${season.leagueId}/${season.seasonId}`} season={season} {...rest} /> : <CatalogSearch {...rest} />;
}

interface SearchProps {
  list: DeckList;
  limits: Limits;
  formatCutoff: string | null;          // the deck's format's release cutoff: the search shows cards to it (unless unticked)
  statuses: Map<number, BanStatus>;     // the checked list's, for the badges
  maxOf: (cardId: number) => number;    // copies the checks allow
  officialList: number | null;          // the checked list when it's official: the server adds statuses and the filter
  onAdd: (card: DeckCard, side: boolean) => void;
  onFocus: (card: DeckCard, open: boolean) => void;   // open: show the card panel (a tap on phones)
  onDragCard: (card: DeckCard | null) => void;
  onDropOut: () => void;                                // a deck card dropped here
  dropping: boolean;                                    // a deck card is being dragged
  onCollapse?: () => void;                              // fold the panel away (wide screens)
}

/** The whole catalog (YGO-129), to the format's cutoff. */
function CatalogSearch({ list, formatCutoff, statuses, maxOf, officialList, onAdd, onFocus, onDragCard, onDropOut, dropping, onCollapse }: SearchProps) {
  const { params, setParam, setParams, setList, clearFilters } = usePoolParams();
  const page = Number(params.get("page") ?? 0);
  const [inFormat, setInFormat] = useState(true);
  const [per, setPer] = usePerPage();
  const cutoff = inFormat ? formatCutoff : null;
  const urlFor = (p: number, size: number) => {
    const query = new URLSearchParams(poolQueryString(params, p, size));
    if (cutoff) query.set("cutoff", cutoff);
    if (officialList !== null) query.set("banList", String(officialList));
    else query.delete("banStatus");
    return `/explore/catalog?${query.toString()}`;
  };
  const facets = useApi<PoolFacets>(`/explore/catalog/facets${cutoff ? `?cutoff=${cutoff}` : ""}`);
  const r = useResults<CatalogCard>(urlFor, page, per);
  const add = useStable(onAdd), show = useStable(onFocus), dragged = useStable(onDragCard);

  return (
    <Shell dropping={dropping} onDropOut={onDropOut} onCollapse={onCollapse}
           filters={<PoolFilters live params={params} setOne={setParam} setSome={setParams} setList={setList} clear={clearFilters}
                                 facets={facets.data} hasBanList={officialList !== null} drawer={{ total: r.total }} />}
           scope={formatCutoff && (
             <label className="check small format-only">
               <input type="checkbox" checked={inFormat} onChange={(e) => setInFormat(e.target.checked)} />{" "}
               Only cards released by {fmtDay(formatCutoff)} <span className="muted">(the deck's format)</span>
             </label>
           )}
           error={r.error} total={r.total} shown={r.items.length} pageSize={r.pageSize} page={page} lastPage={r.lastPage}
           onPage={(p) => setParam("page", String(p))} per={per} onPer={(v) => { setPer(v); if (page) setParam("page", "0"); }} more={r.more}>
      {r.items.map((item) => (
        <Result key={item.cardId} card={deckCard(item)} item={item} passcode={item.passcode} n={copiesOf(list, item.cardId)} max={maxOf(item.cardId)}
                status={statuses.get(item.cardId)} onAdd={add} onFocus={show} onDragCard={dragged} />
      ))}
    </Shell>
  );
}

/** A season's pool (YGO-133): your roster and the free agents, or either alone. */
function PoolSearch({ season, list, maxOf, statuses, onAdd, onFocus, onDragCard, onDropOut, dropping, onCollapse }: SearchProps & { season: SeasonSource }) {
  const { params, setParam, setParams, setList, clearFilters } = usePoolParams();
  const page = Number(params.get("page") ?? 0);
  const choices = HOLDERS[season.player ? "player" : "watcher"];
  const [holder, setHolder] = useState<Holder>(choices[0].value);
  const [per, setPer] = usePerPage();
  const base = `/leagues/${season.leagueId}/seasons/${season.seasonId}/pool`;
  const urlFor = (p: number, size: number) => {
    const query = new URLSearchParams(poolQueryString(params, p, size));
    if (holder !== "ALL") query.set("holder", holder);
    if (!season.banList) query.delete("banStatus");
    return `${base}/cards?${query.toString()}`;
  };
  const facets = useApi<PoolFacets>(`${base}/facets`);
  const r = useResults<PoolCard>(urlFor, page, per);
  const add = useStable(onAdd), show = useStable(onFocus), dragged = useStable(onDragCard);
  return (
    <Shell dropping={dropping} onDropOut={onDropOut} onCollapse={onCollapse}
           filters={<PoolFilters live params={params} setOne={setParam} setSome={setParams} setList={setList} clear={clearFilters}
                                 facets={facets.data} hasBanList={season.banList} drawer={{ total: r.total }} />}
           scope={(
             <>
               <span className="layout-toggle holder-toggle" role="group" aria-label="Whose cards">
                 {choices.map((h) => (
                   <button key={h.value} type="button" className={holder === h.value ? "on" : ""} aria-pressed={holder === h.value} title={h.title}
                           onClick={() => { setHolder(h.value); if (page) setParam("page", "0"); }}>{h.label}</button>
                 ))}
               </span>
               {season.player && holder !== "MINE" && (
                 <p className="muted small holder-note">
                   {holder === "MINE_OR_FREE" ? "Your cards first, then free agents. " : ""}
                   Free agents are flagged in the deck until you claim them.
                 </p>
               )}
             </>
           )}
           error={r.error} total={r.total} shown={r.items.length} pageSize={r.pageSize} page={page} lastPage={r.lastPage}
           onPage={(p) => setParam("page", String(p))} per={per} onPer={(v) => { setPer(v); if (page) setParam("page", "0"); }} more={r.more}>
      {r.items.map((item) => {
        const h = season.check ? holding(season.check, item.cardId) : null;
        const tag = item.softBanned ? <span className="badge ban-forbidden" title="Soft-banned in this league">Soft-banned</span>
          : item.shared ? <span className="badge" title="Shared in this league: everyone may play it">Shared</span>
          : h === "mine" ? <span className="badge holder-mine" title="On your roster">Yours</span>
          : h === "free" && season.player && holder === "FREE" ? null
          : h === "free" && season.player ? <span className="badge holder-free" title="Nobody holds it: claim it to play it in league matches">FA</span>
          : h === "other" ? <span className="badge" title="On another player's roster">{item.ownedBy}</span>
          : null;
        return (
          <Result key={item.cardId} card={poolDeckCard(item)} item={item} passcode={item.passcode} n={copiesOf(list, item.cardId)} max={maxOf(item.cardId)}
                  status={statuses.get(item.cardId) ?? item.banStatus ?? undefined} tag={tag} tagKey={`${h}:${item.softBanned}:${item.shared}`}
                  onAdd={add} onFocus={show} onDragCard={dragged} />
        );
      })}
    </Shell>
  );
}

/** The panel around a search: heading, filters, what's searched, the results and paging. */
function Shell({ dropping, onDropOut, onCollapse, filters, scope, error, total, shown, pageSize, page, lastPage, onPage, per, onPer, more, children }: {
  dropping: boolean; onDropOut: () => void; onCollapse?: () => void; filters: ReactNode; scope: ReactNode;
  error: string | null | undefined; total: number | null; shown: number; pageSize: number; page: number; lastPage: number; onPage: (p: number) => void;
  per: PerPage; onPer: (p: PerPage) => void; more?: () => void; children: ReactNode;
}) {
  // The results scroll on their own between the filters and the pager (YGO-161); a new page starts at its top.
  const results = useRef<HTMLDivElement>(null);
  useEffect(() => { results.current?.scrollTo({ top: 0 }); }, [page, total]);
  const [view, setView] = useResultView();
  // "All": the next hundred when the end of the list comes into view.
  const end = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = end.current;
    if (!more || !el) return;
    const seen = new IntersectionObserver((es) => { if (es.some((e) => e.isIntersecting)) more(); },
      { root: results.current, rootMargin: "600px 0px" });
    seen.observe(el);
    return () => seen.disconnect();
  }, [more, shown, total]);
  return (
    <section className={`editor-search${dropping ? " drop-out" : ""}`} aria-label="Add cards"
             onDragOver={(e) => { if (dropping) { e.preventDefault(); e.dataTransfer.dropEffect = "move"; } }}
             onDrop={(e) => { if (dropping) { e.preventDefault(); onDropOut(); } }}>
      {onCollapse && (
        <div className="panel-head">
          <h2>Add cards</h2>
          <button type="button" className="ghost sm" onClick={onCollapse} title="Hide the card search" aria-label="Hide the card search">«</button>
        </div>
      )}
      {filters}
      {scope}
      {dropping && <p className="drop-out-note">Drop here to take it out of the deck</p>}
      {error && <p className="bad small">Couldn't load cards ({error})</p>}
      {total === null ? <Loading /> : total === 0 ? <p className="muted small">No cards match.</p> : (
        <>
          <p className="muted small editor-search-count">
            {total.toLocaleString()} card{total === 1 ? "" : "s"}
            <span className="hint-mouse"> · click to add, shift-click for the Side Deck, or drag</span>
            <span className="hint-touch"> · tap to add, or Side for the Side Deck</span>
            <Select className="compact sm result-per" value={String(per)} onChange={(v) => onPer(v === "all" ? "all" : Number(v) as PerPage)}
                    ariaLabel="Results per page"
                    options={[{ value: "25", label: "25" }, { value: "50", label: "50" }, { value: "100", label: "100" }, { value: "all", label: "All" }]} />
            <span className="layout-toggle result-view" role="group" aria-label="Show results as">
              <button type="button" className={view === "cards" ? "on" : ""} aria-pressed={view === "cards"} onClick={() => setView("cards")} title="Card art in a grid">Cards</button>
              <button type="button" className={view === "list" ? "on" : ""} aria-pressed={view === "list"} onClick={() => setView("list")} title="A compact list with each card's stats">List</button>
            </span>
          </p>
          <div className="editor-results-scroll" ref={results}>
            <ViewContext.Provider value={view}>
              <ul className={`editor-results${view === "cards" ? " as-cards" : ""}`}>{children}</ul>
            </ViewContext.Provider>
            {more && shown < total && <div ref={end} className="results-more muted small">Loading more… ({shown.toLocaleString()} of {total.toLocaleString()})</div>}
          </div>
          {!more && total > pageSize && (
            <p className="pager">
              <button disabled={page === 0} onClick={() => onPage(page - 1)}>Previous</button>
              <span className="muted">Page {page + 1} of {lastPage + 1}</span>
              <button disabled={page >= lastPage} onClick={() => onPage(page + 1)}>Next</button>
            </p>
          )}
        </>
      )}
    </section>
  );
}

/** One search result: the card, its badges, "n/max" once it's in the deck, Side and info buttons. */
/**
 * One result. Memoised on what it shows (YGO-176): the card, its copies in the deck, its limit and badges. The handlers
 * are stable (useStable), and {@code tagKey} stands for the tag, which is a fresh element every render.
 */
const Result = memo(ResultTile, (a, b) => a.card.cardId === b.card.cardId && a.passcode === b.passcode && a.n === b.n
  && a.max === b.max && a.status === b.status && a.tagKey === b.tagKey);

function ResultTile({ card, item, passcode, n, max, status, tag, onAdd, onFocus, onDragCard }: {
  card: DeckCard; item: Parameters<typeof cardStats>[0]; passcode: number; n: number; max: number; status: BanStatus | undefined;
  tag?: ReactNode; tagKey?: string; onAdd: SearchProps["onAdd"]; onFocus: SearchProps["onFocus"]; onDragCard: SearchProps["onDragCard"];
}) {
  const view = useContext(ViewContext);
  if (view === "cards") {
    return (
      <li draggable className="result-card"
          onDragStart={(e) => { e.dataTransfer.effectAllowed = "copy"; e.dataTransfer.setData("text/plain", card.name); onDragCard(card); }}
          onDragEnd={() => onDragCard(null)}
          onMouseEnter={() => onFocus(card, false)}>
        <button type="button" className="result-art" title={`Add ${card.name} (shift-click: Side Deck)`} aria-label={`Add ${card.name}`}
                onClick={(e) => onAdd(card, e.shiftKey)}>
          <CardImage passcode={passcode} size="small" alt="" />
          {status && <span className={`ban-mark ban-${status.toLowerCase()}`} title={statusLabel[status]}>{MAX_COPIES[status]}</span>}
          {n > 0 && <span className={`in-deck${n > max ? " over" : n >= max ? " at-limit" : ""}`} title="Copies in the deck">{n}/{max}</span>}
        </button>
        <span className="result-card-controls">
          <button type="button" className="sm" onClick={() => onAdd(card, true)} aria-label={`Add ${card.name} to the Side Deck`} title="Side Deck">S</button>
          <button type="button" className="sm info" onClick={() => onFocus(card, true)} aria-label={`About ${card.name}`}>i</button>
        </span>
        <span className="result-card-name" title={card.name}>{card.name}</span>
        {tag && <span className="result-card-tag">{tag}</span>}
      </li>
    );
  }
  return (
    <li draggable
        onDragStart={(e) => { e.dataTransfer.effectAllowed = "copy"; e.dataTransfer.setData("text/plain", card.name); onDragCard(card); }}
        onDragEnd={() => onDragCard(null)}
        onMouseEnter={() => onFocus(card, false)}>
      <button type="button" className="result-main" title={`Add ${card.name} (shift-click: Side Deck)`}
              onClick={(e) => onAdd(card, e.shiftKey)}>
        <CardImage passcode={passcode} size="small" alt="" />
        <span className="result-text">
          <span className="result-name">
            {status && <span className={`badge ban-${status.toLowerCase()}`}>{statusLabel[status]}</span>}{card.name}
          </span>
          <span className="muted small">{tag}{cardStats(item)}</span>
        </span>
      </button>
      <span className="result-side">
        {n > 0 && <span className={`in-deck${n > max ? " over" : n >= max ? " at-limit" : ""}`} title="Copies in the deck">{n}/{max}</span>}
        <button type="button" className="ghost sm" onClick={() => onAdd(card, true)} aria-label={`Add ${card.name} to the Side Deck`}>Side</button>
        <button type="button" className="ghost sm info" onClick={() => onFocus(card, true)} aria-label={`About ${card.name}`}>i</button>
      </span>
    </li>
  );
}
