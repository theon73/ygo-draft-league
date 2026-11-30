import { useEffect, useMemo, useRef, useState } from "react";
import { Link, Navigate, useParams } from "react-router-dom";
import { apiDelete, apiPut, type RatedCard, type RatingSetSummary, type RatingSetView } from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import ChipGroup from "../../components/ChipGroup";
import { EmptyState, Loading, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import StatTile, { ProgressBar } from "../../components/StatTile";
import { useApi } from "../../hooks/useApi";
import { TIER_SHORT, TierLegend, tierClass } from "./tiers";

// The Gauntlet rating page (YGO-46, site admins): go through a ratings file one card at a time and
// press 1-6 to set its value tier. Ratings save as you go; Export writes them into the CSV to commit.

const KINDS = ["Monster", "Spell", "Trap", "Extra Deck"];
const TIERS = [1, 2, 3, 4, 5, 6];

/** /gauntlets/ratings: the rating sets (straight to the only one, while there's one). */
export function RatingSetsPage() {
  const { session } = useSession();
  const admin = !!session?.user?.admin;
  const sets = useApi<RatingSetSummary[]>(admin ? "/admin/card-ratings" : null, session?.user?.identity);

  if (!session) return <Loading />;
  if (!admin) return <NotAdmin />;
  if (sets.error) return <p className="bad">Couldn't load the rating sets ({sets.error})</p>;
  if (!sets.data) return <Loading />;
  if (sets.data.length === 1) return <Navigate to={`/gauntlets/ratings/${sets.data[0].name}`} replace />;
  return (
    <section>
      <h1>Card ratings</h1>
      {sets.data.length === 0 ? <EmptyState title="No rating files" /> : (
        <ul className="gauntlet-list">
          {sets.data.map((s) => (
            <li key={s.name} className="panel">
              <Link to={`/gauntlets/ratings/${s.name}`} className="gauntlet-name">{s.name}</Link>
              <div className="muted small">{s.reviewed} of {s.cards} reviewed</div>
              <ProgressBar done={s.reviewed} total={s.cards} />
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function NotAdmin() {
  return <section><h1>Card ratings</h1><p>Only site admins can rate cards.</p></section>;
}

export default function RatingsPage() {
  const { set = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const toast = useToast();
  const view = useApi<RatingSetView>(user?.admin ? `/admin/card-ratings/${encodeURIComponent(set)}` : null, user?.identity);

  // Every card in the set, by passcode, updated as you rate (the server's answer replaces the guess).
  const [cards, setCards] = useState<Map<number, RatedCard> | null>(null);
  useEffect(() => {
    if (view.data) setCards(new Map(view.data.cards.map((c) => [c.passcode, c])));
  }, [view.data]);
  const cardsRef = useRef(cards);
  cardsRef.current = cards;

  const [kinds, setKinds] = useState<string[]>([]);
  const [tiers, setTiers] = useState<string[]>([]);
  const [onlyUnreviewed, setOnlyUnreviewed] = useState(true);
  const [search, setSearch] = useState("");

  // The queue is a snapshot taken when the filters change, not live: a card you've just rated stays
  // in it (so Back works) even though it no longer matches "not reviewed yet".
  const [queue, setQueue] = useState<number[]>([]);
  const [pos, setPos] = useState(0);
  const loaded = cards !== null;
  useEffect(() => {
    const all = cardsRef.current;
    if (!all) return;
    const q = search.trim().toLowerCase();
    setQueue([...all.values()]
      .filter((c) => (kinds.length === 0 || kinds.includes(c.kind))
        && (tiers.length === 0 || tiers.includes(String(c.tier)))
        && (!onlyUnreviewed || !c.reviewed)
        && (!q || c.name.toLowerCase().includes(q)))
      .map((c) => c.passcode));
    setPos(0);
  }, [loaded, kinds, tiers, onlyUnreviewed, search]);

  const [recent, setRecent] = useState<number[]>([]);
  const current = cards && pos < queue.length ? cards.get(queue[pos]) ?? null : null;

  // Warm the next few images, so the backend has fetched them from YGOPRODeck by the time you get there.
  useEffect(() => {
    for (const p of queue.slice(pos + 1, pos + 4)) new Image().src = cardImageUrl(p, "full");
  }, [queue, pos]);

  const put = (c: RatedCard) => setCards((m) => (m ? new Map(m).set(c.passcode, c) : m));

  const rate = (tier: number) => {
    if (!current || !user) return;
    const before = current;
    put({ ...before, tier, reviewed: true, ratedBy: user.displayName, ratedAt: new Date().toISOString() });
    setRecent((r) => [before.passcode, ...r.filter((p) => p !== before.passcode)].slice(0, 12));
    setPos((p) => p + 1);
    apiPut<RatedCard>(`/admin/card-ratings/${encodeURIComponent(set)}/cards/${before.passcode}`, { tier })
      .then(put)
      .catch((e: Error) => {
        put(before);
        toast(`Couldn't save ${before.name}: ${e.message}`, "bad");
      });
  };

  const clear = async () => {
    if (!current) return;
    const c = current;
    try {
      await apiDelete(`/admin/card-ratings/${encodeURIComponent(set)}/cards/${c.passcode}`);
      put({ ...c, tier: c.fileTier, reviewed: c.fileReviewed, ratedBy: null, ratedAt: null });
    } catch (e) {
      toast(`Couldn't clear ${c.name}: ${(e as Error).message}`, "bad");
    }
  };

  // Keys: 1-6 rate and move on, ← goes back, → skips.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey) return;
      if (e.target instanceof HTMLElement && e.target.closest("input, textarea, select")) return;
      const n = Number(e.key);
      if (n >= 1 && n <= 6) rate(n);
      else if (e.key === "ArrowLeft") setPos((p) => Math.max(0, p - 1));
      else if (e.key === "ArrowRight") setPos((p) => Math.min(queue.length, p + 1));
      else return;
      e.preventDefault();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  const stats = useMemo(() => {
    const all = cards ? [...cards.values()] : [];
    return {
      byKind: KINDS.map((k) => {
        const of = all.filter((c) => c.kind === k);
        return { kind: k, total: of.length, reviewed: of.filter((c) => c.reviewed).length };
      }).filter((s) => s.total > 0),
      unexported: all.filter((c) => c.ratedBy !== null).length,
    };
  }, [cards]);

  if (!session) return <Loading />;
  if (!user?.admin) return <NotAdmin />;
  if (view.status === 404) return <section><h1>Card ratings</h1><p>There's no rating set called {set}.</p></section>;
  if (view.error) return <p className="bad">Couldn't load the ratings ({view.error})</p>;
  if (!cards) return <Loading />;

  return (
    <section className="ratings">
      <div className="section-head page-head">
        <h1>Card ratings <span className="muted">{set}</span></h1>
        <a className="button" href={`/api/admin/card-ratings/${encodeURIComponent(set)}/export.csv`} download>
          Export CSV{stats.unexported > 0 && ` (${stats.unexported} new)`}
        </a>
        <InfoTip label="About exporting">
          Ratings save as you go, in this database only. To keep them, export the file, replace
          {" "}<code>backend/src/main/resources/gauntlet/ratings/{set}.csv</code> with it and commit. After the next
          restart, ratings the file already has are dropped from the database, so the file is the source again.
        </InfoTip>
      </div>
      <p className="muted lead">
        Press <kbd>1</kbd>–<kbd>6</kbd> to rate the card and move on (pressing its current tier confirms it),
        {" "}<kbd>←</kbd> to go back and <kbd>→</kbd> to skip. Tiers compare cards of the same kind.
        <InfoTip label="About the tiers"><TierLegend /></InfoTip>
      </p>

      <div className="stat-tiles">
        {stats.byKind.map((s) => (
          <StatTile key={s.kind} label={s.kind} value={`${s.reviewed} / ${s.total}`} sub="reviewed">
            <ProgressBar done={s.reviewed} total={s.total} />
          </StatTile>
        ))}
      </div>

      <div className="panel ratings-filters">
        <ChipGroup label="Kind" options={KINDS.map((k) => ({ value: k, label: k }))} selected={kinds} onChange={setKinds} />
        <ChipGroup label="Tier" options={TIERS.map((t) => ({ value: String(t), label: `${t} ${TIER_SHORT[t]}` }))}
                   selected={tiers} onChange={setTiers} />
        <div className="ratings-filter-row">
          <label><input type="checkbox" checked={onlyUnreviewed} onChange={(e) => setOnlyUnreviewed(e.target.checked)} /> Only cards not reviewed yet</label>
          <input type="search" placeholder="Card name" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search by card name" />
        </div>
      </div>

      {queue.length === 0 ? (
        <EmptyState title="No cards match">
          <p>{onlyUnreviewed ? "Every card matching these filters has been reviewed." : "Try different filters."}</p>
        </EmptyState>
      ) : !current ? (
        <EmptyState title="That's all of them" actions={<button onClick={() => setPos(0)}>Back to the first</button>}>
          <p>You've been through all {queue.length} cards matching these filters.</p>
        </EmptyState>
      ) : (
        <div className="rate-layout">
          <CardImage passcode={current.passcode} size="full" alt={current.name} className={`offer-art rate-art${tierClass(current.tier)}`} />
          <div className="panel rate-main">
            <div className="muted small">{pos + 1} of {queue.length}</div>
            <h2 className="rate-name">{current.name}</h2>
            <div className="muted">{current.kind}{current.line && ` · ${current.line}`}</div>
            <p className="rate-text">{current.text}</p>
            <div className="muted small">
              Seed: {current.seed || "none"} · The file says tier {current.fileTier}{current.fileReviewed && " (reviewed)"}
              {current.ratedBy && <> · You rated it {current.tier}{current.ratedBy !== user.displayName && ` (${current.ratedBy})`}, not exported yet</>}
            </div>
            <div className="tier-buttons" role="group" aria-label="Rate this card">
              {TIERS.map((t) => (
                <button key={t} type="button" onClick={() => rate(t)} aria-pressed={current.tier === t}
                        className={`tier-button${tierClass(t)}${current.tier === t ? (current.reviewed ? " on" : " seed") : ""}`}
                        title={current.tier === t && !current.reviewed ? "The current tier, not reviewed yet: press to confirm" : undefined}>
                  <kbd>{t}</kbd> {TIER_SHORT[t]}
                </button>
              ))}
            </div>
            <div className="rate-nav">
              <button className="ghost sm" disabled={pos === 0} onClick={() => setPos((p) => p - 1)}>← Back</button>
              <button className="ghost sm" onClick={() => setPos((p) => p + 1)}>Skip →</button>
              {current.ratedBy && <button className="ghost sm" onClick={() => void clear()}>Undo my rating (back to the file's {current.fileTier})</button>}
            </div>
          </div>
          {recent.length > 0 && (
            <aside className="panel rate-recent">
              <h4>Just rated</h4>
              <ul>
                {recent.map((p) => {
                  const c = cards.get(p);
                  const at = queue.indexOf(p);
                  if (!c) return null;
                  return (
                    <li key={p}>
                      <button className="link" disabled={at < 0} onClick={() => setPos(at)} title={at < 0 ? "Not in the current filters" : "Go back to it"}>
                        <span className={`tier-dot${tierClass(c.tier)}`} /> {c.name}
                      </button>
                      <span className="muted small"> {c.tier}</span>
                    </li>
                  );
                })}
              </ul>
            </aside>
          )}
        </div>
      )}
    </section>
  );
}
