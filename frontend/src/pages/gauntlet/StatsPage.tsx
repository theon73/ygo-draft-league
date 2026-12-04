import { useMemo, useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router-dom";
import type { CardKind, GauntletRates, GauntletStatsView } from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import { Loading } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import PlayerAvatar from "../../components/PlayerAvatar";
import { useApi } from "../../hooks/useApi";
import { TIER_LABEL, tierClass } from "./tiers";

// Gauntlet stats (YGO-77): how often each card and bundle is offered and taken, how decks holding it do, and how players
// do, across every Gauntlet or those made from one preset. Each rate also shows over its latest uses, so a card that was
// re-rated shows whether it plays differently now. The tab and preset live in the URL (?tab=bundles&preset=standard), so
// a view can be shared or bookmarked.

type Tab = "cards" | "bundles" | "players" | "tiers";
const TABS: { id: Tab; label: string }[] = [
  { id: "cards", label: "Cards" }, { id: "bundles", label: "Bundles" }, { id: "players", label: "Players" }, { id: "tiers", label: "By tier" },
];
const KIND_LABEL: Record<CardKind, string> = { MONSTER: "Monster", SPELL: "Spell", TRAP: "Trap" };
const PAGE = 100;

/** "45%", or a dash with why when below the sample. */
function pct(v: number | null, why?: string): ReactNode {
  return v === null ? <span className="muted" title={why}>–</span> : `${Math.round(v * 100)}%`;
}

/** The recent rate beside the all-time one, with an arrow when it's 10 points or more away. */
function Recent({ recent, all, why }: { recent: number | null; all: number | null; why: string }) {
  if (recent === null || all === null) return <>{pct(recent, why)}</>;
  const d = recent - all;
  if (Math.abs(d) < 0.1) return <>{pct(recent)}</>;
  return <span className={d > 0 ? "trend up" : "trend down"} title={`${d > 0 ? "Up" : "Down"} ${Math.round(Math.abs(d) * 100)} points on all-time`}>
    {pct(recent)} {d > 0 ? "↑" : "↓"}
  </span>;
}

type Sort = { key: string; desc: boolean };

/** A sortable column header: click to sort by it, again to flip. */
function Th({ k, sort, setSort, children, title, className }: {
  k: string; sort: Sort; setSort: (s: Sort) => void; children: ReactNode; title?: string; className?: string;
}) {
  const on = sort.key === k;
  return (
    <th className={className} title={title} aria-sort={on ? (sort.desc ? "descending" : "ascending") : undefined}>
      <button className="sort-head" onClick={() => setSort({ key: k, desc: on ? !sort.desc : k !== "name" })}>
        {children}{on && <span aria-hidden="true">{sort.desc ? " ▾" : " ▴"}</span>}
      </button>
    </th>
  );
}

/** Sorts rows by a key; missing values (rates below the sample) always go last. */
function sortRows<T>(rows: T[], sort: Sort, value: (row: T, key: string) => number | string | null): T[] {
  return [...rows].sort((a, b) => {
    const x = value(a, sort.key), y = value(b, sort.key);
    if (x === null && y === null) return 0;
    if (x === null) return 1;
    if (y === null) return -1;
    const c = typeof x === "string" ? x.localeCompare(y as string) : (x as number) - (y as number);
    return sort.desc ? -c : c;
  });
}

function rateValue(r: GauntletRates, key: string): number | null {
  switch (key) {
    case "offered": return r.offered;
    case "picked": return r.picked;
    case "pickRate": return r.pickRate;
    case "recentPick": return r.recentPickRate;
    case "decks": return r.decks;
    case "games": return r.gamesWon + r.gamesLost;
    case "winRate": return r.winRate;
    case "recentWin": return r.recentWinRate;
    default: return null;
  }
}

/** The rate columns shared by cards and bundles. */
function RateHeads({ sort, setSort, recent }: { sort: Sort; setSort: (s: Sort) => void; recent: number }) {
  return (
    <>
      <Th k="offered" sort={sort} setSort={setSort} title="Times it was in an offer">Offered</Th>
      <Th k="picked" sort={sort} setSort={setSort} title="Times it was taken" className="hide-phone">Picked</Th>
      <Th k="pickRate" sort={sort} setSort={setSort} title="Taken ÷ offered">Pick rate</Th>
      <Th k="recentPick" sort={sort} setSort={setSort} title={`Pick rate over its last ${recent} offers`} className="hide-phone">Last {recent}</Th>
      <Th k="decks" sort={sort} setSort={setSort} title="Decks holding it" className="hide-phone">Decks</Th>
      <Th k="games" sort={sort} setSort={setSort} title="Games won – lost by decks holding it, in confirmed matches" className="hide-phone">Games</Th>
      <Th k="winRate" sort={sort} setSort={setSort} title="Share of games won by decks holding it">Win rate</Th>
      <Th k="recentWin" sort={sort} setSort={setSort} title={`Win rate over its last ${recent} matches`} className="hide-phone">Last {recent}</Th>
    </>
  );
}

function RateCells({ r, minOffers, minMatches }: { r: GauntletRates; minOffers: number; minMatches: number }) {
  const offers = `Shows after ${minOffers} offers`;
  const matches = `Shows after ${minMatches} matches`;
  return (
    <>
      <td>{r.offered}</td>
      <td className="hide-phone">{r.picked}</td>
      <td><strong>{pct(r.pickRate, offers)}</strong></td>
      <td className="hide-phone"><Recent recent={r.recentPickRate} all={r.pickRate} why={offers} /></td>
      <td className="hide-phone">{r.decks}</td>
      <td className="hide-phone">{r.matches > 0 ? `${r.gamesWon}–${r.gamesLost}` : <span className="muted">–</span>}</td>
      <td><strong>{pct(r.winRate, matches)}</strong></td>
      <td className="hide-phone"><Recent recent={r.recentWinRate} all={r.winRate} why={matches} /></td>
    </>
  );
}

function TierCell({ tier }: { tier: number | null }) {
  return tier ? <span className={`tier-label${tierClass(tier)}`} title={TIER_LABEL[tier]}>{tier}</span> : <span className="muted">–</span>;
}

export default function StatsPage() {
  const { session } = useSession();
  const user = session?.user;
  const [params, setParams] = useSearchParams();
  const tab = (TABS.find((t) => t.id === params.get("tab"))?.id ?? "cards") as Tab;
  const preset = params.get("preset") ?? "all";
  const stats = useApi<GauntletStatsView>(user ? `/gauntlet-stats?preset=${encodeURIComponent(preset)}` : null, `${user?.identity}-${preset}`);
  const [search, setSearch] = useState("");
  const [kind, setKind] = useState<CardKind | "">("");
  const [bundleKind, setBundleKind] = useState<"" | "starter" | "mid">("");
  const [enough, setEnough] = useState(false);
  const [shown, setShown] = useState(PAGE);
  const [sort, setSort] = useState<Sort>({ key: "offered", desc: true });
  const set = (key: string, value: string | null) => {
    const next = new URLSearchParams(params);
    if (value === null) next.delete(key); else next.set(key, value);
    setParams(next, { replace: true });
    setShown(PAGE);
  };
  const s = stats.data;
  const q = search.trim().toLowerCase();

  const cards = useMemo(() => !s ? [] : sortRows(
    s.cards.filter((c) => (!q || c.name.toLowerCase().includes(q)) && (!kind || c.kind === kind) && (!enough || c.rates.pickRate !== null)),
    sort, (c, k) => k === "name" ? c.name : k === "tier" ? c.tier : rateValue(c.rates, k)), [s, q, kind, enough, sort]);
  const bundles = useMemo(() => !s ? [] : sortRows(
    s.bundles.filter((b) => (!q || b.name.toLowerCase().includes(q)) && (!bundleKind || (bundleKind === "starter") === b.starter)
      && (!enough || b.rates.pickRate !== null)),
    sort, (b, k) => k === "name" ? b.name : k === "tier" ? b.tier : rateValue(b.rates, k)), [s, q, bundleKind, enough, sort]);
  const players = useMemo(() => !s ? [] : sortRows(s.players.filter((p) => !q || p.name.toLowerCase().includes(q)), sort, (p, k) => {
    switch (k) {
      case "name": return p.name;
      case "gauntlets": return p.gauntlets;
      case "decks": return p.decks;
      case "matches": return p.matches;
      case "games": return p.gamesWon + p.gamesLost;
      case "winRate": return p.winRate;
      case "recentWin": return p.recentWinRate;
      case "score": return p.averageScore;
      default: return p.matches;
    }
  }), [s, q, sort]);

  if (!session) return <Loading />;
  if (!user) return <section><h1>Gauntlet stats</h1><p>Sign in to see the stats.</p></section>;

  return (
    <section className="gauntlet-stats">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link></p>
      <div className="section-head page-head">
        <h1>Stats</h1>
        <label className="stats-preset">
          <span className="muted small">Gauntlets</span>
          <select value={preset} onChange={(e) => set("preset", e.target.value === "all" ? null : e.target.value)}>
            {(s?.presets ?? [{ id: preset, name: preset === "all" ? "All Gauntlets" : preset, gauntlets: 0 }]).map((p) => (
              <option key={p.id} value={p.id}>{p.name}{s ? ` (${p.gauntlets})` : ""}</option>
            ))}
          </select>
        </label>
      </div>
      {s && (
        <p className="muted lead small">
          {s.totals.gauntlets} {s.totals.gauntlets === 1 ? "Gauntlet" : "Gauntlets"}, {s.totals.decks} finished {s.totals.decks === 1 ? "deck" : "decks"},{" "}
          {s.totals.offers} offers answered, {s.totals.matches} confirmed {s.totals.matches === 1 ? "match" : "matches"}.
          <InfoTip label="About these stats">
            Offered counts each time a card was one of the choices on its own (not inside a bundle or package); picked, each time it
            was taken. Win rate is the share of games won by decks holding it, in confirmed matches. A pick rate shows after
            {" "}{s.minOffers} offers and a win rate after {s.minMatches} matches; "Last {s.recent}" is the same rate over the latest
            {" "}{s.recent}, with an arrow when it's 10 points or more from all-time (after a card is re-rated, say). Drafts whose picks
            are still private add nothing until their drafting ends. Archived Gauntlets count.
          </InfoTip>
        </p>
      )}

      <nav className="tabs small" aria-label="Stats">
        {TABS.map((t) => (
          <button key={t.id} className={t.id === tab ? "active" : ""} onClick={() => {
            set("tab", t.id === "cards" ? null : t.id);
            setSort({ key: t.id === "players" ? "matches" : "offered", desc: true });
          }}>{t.label}</button>
        ))}
      </nav>

      {stats.error ? <p className="bad">Couldn't load the stats ({stats.error})</p> : !s ? <Loading /> : (
        <>
          {tab !== "tiers" && (
            <div className="stats-filters">
              <input type="search" placeholder={tab === "players" ? "Find a player" : tab === "cards" ? "Find a card" : "Find a bundle"}
                     value={search} onChange={(e) => { setSearch(e.target.value); setShown(PAGE); }} aria-label="Search" />
              {tab === "cards" && (
                <select value={kind} onChange={(e) => setKind(e.target.value as CardKind | "")} aria-label="Kind">
                  <option value="">All kinds</option>
                  {(["MONSTER", "SPELL", "TRAP"] as CardKind[]).map((k) => <option key={k} value={k}>{KIND_LABEL[k]}s</option>)}
                </select>
              )}
              {tab === "bundles" && (
                <select value={bundleKind} onChange={(e) => setBundleKind(e.target.value as "" | "starter" | "mid")} aria-label="Kind of bundle">
                  <option value="">Starters and mid-draft</option>
                  <option value="starter">Starters</option>
                  <option value="mid">Mid-draft</option>
                </select>
              )}
              {tab !== "players" && (
                <label className="check small"><input type="checkbox" checked={enough} onChange={(e) => setEnough(e.target.checked)} />
                  <span>Only with a pick rate ({s.minOffers}+ offers)</span></label>
              )}
            </div>
          )}

          {tab === "cards" && (cards.length === 0 ? <p className="muted">No cards to show yet.</p> : (
            <>
              <div className="table-scroll">
                <table className="standings stats-table">
                  <thead><tr>
                    <Th k="name" sort={sort} setSort={setSort}>Card</Th>
                    <Th k="tier" sort={sort} setSort={setSort} title="Its tier now" className="hide-phone">Tier</Th>
                    <RateHeads sort={sort} setSort={setSort} recent={s.recent} />
                  </tr></thead>
                  <tbody>
                    {cards.slice(0, shown).map((c) => (
                      <tr key={c.cardId}>
                        <td><div className="stats-name">
                          <CardPreview cardId={c.cardId}>
                            <CardImage passcode={c.passcode ?? 0} size="small" alt="" className={`deck-thumb${tierClass(c.tier)}`} />
                          </CardPreview>
                          <span title={c.name}>{c.name}</span>
                        </div></td>
                        <td className="hide-phone"><TierCell tier={c.tier} /></td>
                        <RateCells r={c.rates} minOffers={s.minOffers} minMatches={s.minMatches} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <More shown={shown} total={cards.length} onMore={() => setShown((n) => n + PAGE)} />
            </>
          ))}

          {tab === "bundles" && (bundles.length === 0 ? <p className="muted">No bundles to show yet.</p> : (
            <>
              <div className="table-scroll">
                <table className="standings stats-table">
                  <thead><tr>
                    <Th k="name" sort={sort} setSort={setSort}>Bundle</Th>
                    <Th k="tier" sort={sort} setSort={setSort} title="Its tier now" className="hide-phone">Tier</Th>
                    <RateHeads sort={sort} setSort={setSort} recent={s.recent} />
                  </tr></thead>
                  <tbody>
                    {bundles.slice(0, shown).map((b) => (
                      <tr key={`${b.id ?? ""}-${b.name}`}>
                        <td><div className="stats-name">
                          <span title={b.name}>{b.name}</span>
                          {b.starter && <span className="badge neutral">starter</span>}
                          {b.id === null && <span className="badge neutral" title="No longer in the bundle files">removed</span>}
                        </div></td>
                        <td className="hide-phone"><TierCell tier={b.tier} /></td>
                        <RateCells r={b.rates} minOffers={s.minOffers} minMatches={s.minMatches} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <More shown={shown} total={bundles.length} onMore={() => setShown((n) => n + PAGE)} />
            </>
          ))}

          {tab === "players" && (players.length === 0 ? <p className="muted">Nobody has drafted yet.</p> : (
            <div className="table-scroll">
              <table className="standings stats-table">
                <thead><tr>
                  <Th k="name" sort={sort} setSort={setSort}>Player</Th>
                  <Th k="gauntlets" sort={sort} setSort={setSort} title="Gauntlets they've drafted in" className="hide-phone">Gauntlets</Th>
                  <Th k="decks" sort={sort} setSort={setSort} title="Finished decks" className="hide-phone">Decks</Th>
                  <Th k="matches" sort={sort} setSort={setSort} title="Confirmed matches: won – drawn – lost">Matches</Th>
                  <Th k="games" sort={sort} setSort={setSort} title="Games won – lost" className="hide-phone">Games</Th>
                  <Th k="winRate" sort={sort} setSort={setSort} title="Share of games won">Win rate</Th>
                  <Th k="recentWin" sort={sort} setSort={setSort} title={`Win rate over their last ${s.recent} matches`} className="hide-phone">Last {s.recent}</Th>
                  <Th k="score" sort={sort} setSort={setSort} title="Average score of their finished decks">Deck score</Th>
                </tr></thead>
                <tbody>
                  {players.map((p) => (
                    <tr key={p.name} className={p.you ? "mine" : undefined}>
                      <td className="standings-player">
                        <PlayerAvatar name={p.name} passcode={p.avatarPasscode} size="sm" />
                        {p.name}{p.you && <span className="badge">you</span>}
                      </td>
                      <td className="hide-phone">{p.gauntlets}</td>
                      <td className="hide-phone">{p.decks}</td>
                      <td>{p.matches > 0 ? `${p.wins}–${p.draws}–${p.losses}` : <span className="muted">–</span>}</td>
                      <td className="hide-phone">{p.matches > 0 ? `${p.gamesWon}–${p.gamesLost}` : <span className="muted">–</span>}</td>
                      <td><strong>{pct(p.winRate, `Shows after ${s.minMatches} matches`)}</strong></td>
                      <td className="hide-phone"><Recent recent={p.recentWinRate} all={p.winRate} why={`Shows after ${s.minMatches} matches`} /></td>
                      <td>{p.averageScore !== null ? p.averageScore.toFixed(1) : <span className="muted">–</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ))}

          {tab === "tiers" && (s.tiers.length === 0 ? <p className="muted">No offers answered yet.</p> : (
            <>
              <p className="muted small">How often a card is taken, by the tier it had when it was offered (offers from before these stats use its tier now).</p>
              <div className="table-scroll">
                <table className="standings stats-table">
                  <thead><tr><th>Tier</th><th>Offered</th><th>Picked</th><th>Pick rate</th></tr></thead>
                  <tbody>
                    {s.tiers.map((t) => (
                      <tr key={t.tier ?? 0}>
                        <td><div className="stats-name">{t.tier ? <><TierCell tier={t.tier} /> {TIER_LABEL[t.tier]}</> : <span className="muted">Unrated</span>}</div></td>
                        <td>{t.offered}</td><td>{t.picked}</td><td><strong>{pct(t.pickRate)}</strong></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          ))}
        </>
      )}
    </section>
  );
}

function More({ shown, total, onMore }: { shown: number; total: number; onMore: () => void }) {
  if (total <= shown) return <p className="muted small stats-count">{total} shown</p>;
  return (
    <p className="stats-count small">
      <span className="muted">{shown} of {total} shown</span> <button className="sm" onClick={onMore}>Show more</button>
    </p>
  );
}
