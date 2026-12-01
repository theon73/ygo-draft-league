import { useEffect, useMemo, useState, type ReactNode } from "react";
import { Link, Navigate, useParams } from "react-router-dom";
import {
  apiDelete, apiPut, type BundleRatingSetSummary, type BundleRatingSetView, type RatedBundle, type RatedCard,
  type RatingSetSummary, type RatingSetView,
} from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import ChipGroup from "../../components/ChipGroup";
import { EmptyState, Loading, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import StatTile, { ProgressBar } from "../../components/StatTile";
import { useApi } from "../../hooks/useApi";
import { TIER_SHORT, TierLegend, TierMixBar, tierClass } from "./tiers";
import { useRatingQueue } from "./useRatingQueue";

// The Gauntlet rating pages (site admins): go through a ratings file one card (YGO-46) or one bundle
// (YGO-47) at a time and press 1-6 to set its value tier. Ratings save as you go; Export writes them
// into the CSV to commit.

const KINDS = ["Monster", "Spell", "Trap", "Extra Deck"];
const TIERS = [1, 2, 3, 4, 5, 6];

/** /gauntlets/ratings: the card and bundle rating sets (straight to the only one, while there's just one). */
export function RatingSetsPage() {
  const { session } = useSession();
  const admin = !!session?.user?.admin;
  const cards = useApi<RatingSetSummary[]>(admin ? "/admin/card-ratings" : null, session?.user?.identity);
  const bundles = useApi<BundleRatingSetSummary[]>(admin ? "/admin/bundle-ratings" : null, session?.user?.identity);

  if (!session) return <Loading />;
  if (!admin) return <NotAdmin />;
  if (cards.error || bundles.error) return <p className="bad">Couldn't load the rating sets ({cards.error ?? bundles.error})</p>;
  if (!cards.data || !bundles.data) return <Loading />;
  if (cards.data.length === 1 && bundles.data.length === 0) return <Navigate to={`/gauntlets/ratings/${cards.data[0].name}`} replace />;
  return (
    <section>
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link></p>
      <h1>Card ratings</h1>
      <h3>Cards</h3>
      {cards.data.length === 0 ? <p className="muted">No card rating files.</p> : (
        <ul className="gauntlet-list">
          {cards.data.map((s) => (
            <li key={s.name} className="panel">
              <Link to={`/gauntlets/ratings/${s.name}`} className="gauntlet-name">{s.name}</Link>
              <div className="muted small">{s.reviewed} of {s.cards} cards reviewed{s.flagged > 0 && ` · ${s.flagged} flagged for package`}</div>
              <ProgressBar done={s.reviewed} total={s.cards} />
            </li>
          ))}
        </ul>
      )}
      <h3>Bundle workshop <InfoTip>Build bundles around the cards you've flagged for a package, with variants, and rate them.</InfoTip></h3>
      <ul className="gauntlet-list">
        {bundles.data.map((s) => (
          <li key={s.name} className="panel">
            <Link to={`/gauntlets/ratings/workshop/${s.name}`} className="gauntlet-name">{s.name}</Link>
            <div className="muted small">Flagged cards and bundle families</div>
          </li>
        ))}
      </ul>
      <h3>Bundles <InfoTip>Cards that only work together, offered mid-draft as one option. Each bundle has its own tier.</InfoTip></h3>
      {bundles.data.length === 0 ? <p className="muted">No bundle files.</p> : (
        <ul className="gauntlet-list">
          {bundles.data.map((s) => (
            <li key={s.name} className="panel">
              <Link to={`/gauntlets/ratings/bundles/${s.name}`} className="gauntlet-name">{s.name}</Link>
              <div className="muted small">{s.reviewed} of {s.bundles} bundles reviewed</div>
              <ProgressBar done={s.reviewed} total={s.bundles} />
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

/** The page frame both rating pages share: header with export, the key help, progress tiles, filters, the item and recent list. */
function RatingFrame({ title, set, exportUrl, exportPath, unexported, tiles, filters, keysExtra, children }: {
  title: string; set: string; exportUrl: string; exportPath: string; unexported: number; tiles: ReactNode; filters: ReactNode;
  keysExtra?: ReactNode; children: ReactNode;
}) {
  return (
    <section className="ratings">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link> / <Link to="/gauntlets/ratings">Card ratings</Link></p>
      <div className="section-head page-head">
        <h1>{title} <span className="muted">{set}</span></h1>
        <a className="button" href={exportUrl} download>Export CSV{unexported > 0 && ` (${unexported} new)`}</a>
        <InfoTip label="About exporting">
          Ratings save as you go, in this database only. To keep them, export the file, replace
          {" "}<code>{exportPath}</code> with it and commit. After the next restart, ratings the file already has are
          dropped from the database, so the file is the source again.
        </InfoTip>
      </div>
      <p className="muted lead">
        Press <kbd>1</kbd>–<kbd>6</kbd> to rate and move on (pressing the current tier confirms it),
        {" "}<kbd>←</kbd> to go back and <kbd>→</kbd> to skip.{keysExtra}
        <InfoTip label="About the tiers"><TierLegend /></InfoTip>
      </p>
      <div className="stat-tiles">{tiles}</div>
      <div className="panel ratings-filters">{filters}</div>
      {children}
    </section>
  );
}

export function TierButtons({ tier, reviewed, onRate }: { tier: number; reviewed: boolean; onRate: (t: number) => void }) {
  return (
    <div className="tier-buttons" role="group" aria-label="Rate">
      {TIERS.map((t) => (
        <button key={t} type="button" onClick={() => onRate(t)} aria-pressed={tier === t}
                className={`tier-button${tierClass(t)}${tier === t ? (reviewed ? " on" : " seed") : ""}`}
                title={tier === t && !reviewed ? "The current tier, not reviewed yet: press to confirm" : undefined}>
          <kbd>{t}</kbd> {TIER_SHORT[t]}
        </button>
      ))}
    </div>
  );
}

function QueueState({ queueLength, onlyUnreviewed, onRestart, what }: { queueLength: number; onlyUnreviewed: boolean; onRestart: () => void; what: string }) {
  return queueLength === 0 ? (
    <EmptyState title={`No ${what} match`}>
      <p>{onlyUnreviewed ? `Every ${what.replace(/s$/, "")} matching these filters has been reviewed.` : "Try different filters."}</p>
    </EmptyState>
  ) : (
    <EmptyState title="That's all of them" actions={<button onClick={onRestart}>Back to the first</button>}>
      <p>You've been through all {queueLength} {what} matching these filters.</p>
    </EmptyState>
  );
}

function RecentList<T extends { tier: number }>({ recent, byKey, queue, nameOf, onJump }: {
  recent: string[]; byKey: Map<string, T>; queue: string[]; nameOf: (t: T) => string; onJump: (pos: number) => void;
}) {
  if (recent.length === 0) return null;
  return (
    <aside className="panel rate-recent">
      <h4>Just rated</h4>
      <ul>
        {recent.map((k) => {
          const t = byKey.get(k);
          const at = queue.indexOf(k);
          if (!t) return null;
          return (
            <li key={k}>
              <button className="link" disabled={at < 0} onClick={() => onJump(at)} title={at < 0 ? "Not in the current filters" : "Go back to it"}>
                <span className={`tier-dot${tierClass(t.tier)}`} /> {nameOf(t)}
              </button>
              <span className="muted small"> {t.tier}</span>
            </li>
          );
        })}
      </ul>
    </aside>
  );
}

// ---- Cards (YGO-46) ---------------------------------------------------------------------------

export default function RatingsPage() {
  const { set = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const toast = useToast();
  const base = `/admin/card-ratings/${encodeURIComponent(set)}`;
  const view = useApi<RatingSetView>(user?.admin ? base : null, user?.identity);

  const [kinds, setKinds] = useState<string[]>([]);
  const [tiers, setTiers] = useState<string[]>([]);
  const [onlyUnreviewed, setOnlyUnreviewed] = useState(true);
  const [onlyFlagged, setOnlyFlagged] = useState(false);
  const [onlyUndraftable, setOnlyUndraftable] = useState(false);
  const [onlyLocked, setOnlyLocked] = useState(false);
  // Undraftable cards are decided: out of the queue by default (unless you ask for only them).
  const [hideUndraftable, setHideUndraftable] = useState(true);
  const [search, setSearch] = useState("");
  const q = search.trim().toLowerCase();

  const r = useRatingQueue<RatedCard>({
    items: view.data?.cards ?? null,
    keyOf: (c) => String(c.passcode),
    nameOf: (c) => c.name,
    matches: (c) => (kinds.length === 0 || kinds.includes(c.kind)) && (tiers.length === 0 || tiers.includes(String(c.tier)))
      && (!onlyUnreviewed || !c.reviewed) && (!onlyFlagged || c.flagged) && (onlyUndraftable ? c.undraftable : !hideUndraftable || !c.undraftable)
      && (!onlyLocked || c.locked) && (!q || c.name.toLowerCase().includes(q)),
    filterKey: JSON.stringify([kinds, tiers, onlyUnreviewed, onlyFlagged, onlyUndraftable, hideUndraftable, onlyLocked, q]),
    save: (c, tier) => apiPut<RatedCard>(`${base}/cards/${c.passcode}`, { tier }),
    remove: (c) => apiDelete(`${base}/cards/${c.passcode}`),
    cleared: (c) => ({ ...c, tier: c.fileTier, reviewed: c.fileReviewed, ratedBy: null, ratedAt: null }),
    userName: user?.displayName ?? "",
    onError: (m) => toast(m, "bad"),
    preload: (c) => [cardImageUrl(c.passcode, "full")],
  });

  const stats = useMemo(() => {
    const all = r.byKey ? [...r.byKey.values()] : [];
    return {
      byKind: KINDS.map((k) => {
        const of = all.filter((c) => c.kind === k);
        return { kind: k, total: of.length, reviewed: of.filter((c) => c.reviewed).length, tiers: of.map((c) => c.tier) };
      }).filter((s) => s.total > 0),
      unexported: all.filter((c) => c.ratedBy !== null || c.flagged !== c.fileFlagged || c.undraftable !== c.fileUndraftable
        || c.locked !== c.fileLocked).length,
      flagged: all.filter((c) => c.flagged).length,
      undraftable: all.filter((c) => c.undraftable).length,
      locked: all.filter((c) => c.locked).length,
    };
  }, [r.byKey]);

  // Flag for package (YGO-47): a toggle on the current card, separate from its tier; it doesn't move on.
  const toggleFlag = () => {
    const c = r.current;
    if (!c) return;
    r.put({ ...c, flagged: !c.flagged });
    apiPut<RatedCard>(`${base}/cards/${c.passcode}/flag`, { flagged: !c.flagged })
      .then(r.put)
      .catch((e: Error) => {
        r.put(c);
        toast(`Couldn't flag ${c.name}: ${e.message}`, "bad");
      });
  };
  // Undraftable (YGO-51): never offered at all. A card a bundle holds can't be marked (take it out of its bundles first).
  const bundled = useMemo(() => new Set(view.data?.bundled ?? []), [view.data]);
  const lockedUndraftable = (c: RatedCard) => !c.undraftable && bundled.has(c.name);
  const toggleUndraftable = () => {
    const c = r.current;
    if (!c || lockedUndraftable(c)) return;
    r.put({ ...c, undraftable: !c.undraftable });
    apiPut<RatedCard>(`${base}/cards/${c.passcode}/undraftable`, { undraftable: !c.undraftable })
      .then(r.put)
      .catch((e: Error) => {
        r.put(c);
        toast(`Couldn't change ${c.name}: ${e.message}`, "bad");
      });
  };
  // Locked (YGO-54): not offered on its own until an unlock rule (made in the bundle workshop) is met.
  const toggleLocked = () => {
    const c = r.current;
    if (!c) return;
    r.put({ ...c, locked: !c.locked });
    apiPut<RatedCard>(`${base}/cards/${c.passcode}/locked`, { locked: !c.locked })
      .then(r.put)
      .catch((e: Error) => {
        r.put(c);
        toast(`Couldn't change ${c.name}: ${e.message}`, "bad");
      });
  };
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const key = e.key.toLowerCase();
      if (e.metaKey || e.ctrlKey || e.altKey || (key !== "f" && key !== "u" && key !== "l")) return;
      if (e.target instanceof HTMLElement && e.target.closest("input, textarea, select")) return;
      e.preventDefault();
      if (key === "f") toggleFlag();
      else if (key === "l") toggleLocked();
      else toggleUndraftable();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  if (!session) return <Loading />;
  if (!user?.admin) return <NotAdmin />;
  if (view.status === 404) return <section><h1>Card ratings</h1><p>There's no rating set called {set}.</p></section>;
  if (view.error) return <p className="bad">Couldn't load the ratings ({view.error})</p>;
  if (!r.byKey) return <Loading />;
  const current = r.current;

  return (
    <RatingFrame title="Card ratings" set={set} exportUrl={`/api${base}/export.csv`} unexported={stats.unexported}
                 exportPath={`backend/src/main/resources/gauntlet/ratings/${set}.csv`}
                 keysExtra={<> <kbd>F</kbd> flags the card for a package, <kbd>U</kbd> marks it undraftable and <kbd>L</kbd> locks it (it stays on screen).</>}
                 tiles={<>
                   {stats.byKind.map((s) => (
                     <StatTile key={s.kind} label={s.kind} value={`${s.reviewed} / ${s.total}`} sub="reviewed">
                       <ProgressBar done={s.reviewed} total={s.total} />
                       <TierMixBar tiers={s.tiers} />
                     </StatTile>
                   ))}
                   <StatTile label="Flagged" value={stats.flagged} sub="for package"
                             tip="Cards you've flagged as probably belonging with other cards (a bundle or package), to work out later." />
                   <StatTile label="Undraftable" value={stats.undraftable} sub="never offered"
                             tip="Cards the Gauntlet never offers, on their own or in a bundle. Tick 'Only undraftable' below to see them all." />
                   <StatTile label="Locked" value={stats.locked} sub="until unlocked"
                             tip="Cards not offered on their own until the player meets the card's unlock rule (made in the bundle workshop's Unlocks tab). Bundles still offer them." />
                 </>}
                 filters={<>
                   <ChipGroup label="Kind" options={KINDS.map((k) => ({ value: k, label: k }))} selected={kinds} onChange={setKinds} />
                   <ChipGroup label="Tier" options={TIERS.map((t) => ({ value: String(t), label: `${t} ${TIER_SHORT[t]}` }))}
                              selected={tiers} onChange={setTiers} />
                   <div className="ratings-filter-row">
                     <label><input type="checkbox" checked={onlyUnreviewed} onChange={(e) => setOnlyUnreviewed(e.target.checked)} /> Only cards not reviewed yet</label>
                     <label><input type="checkbox" checked={onlyFlagged} onChange={(e) => setOnlyFlagged(e.target.checked)} /> Only flagged for package</label>
                     <label><input type="checkbox" checked={hideUndraftable} disabled={onlyUndraftable} onChange={(e) => setHideUndraftable(e.target.checked)} /> Hide undraftable</label>
                     <label><input type="checkbox" checked={onlyUndraftable} onChange={(e) => setOnlyUndraftable(e.target.checked)} /> Only undraftable</label>
                     <label><input type="checkbox" checked={onlyLocked} onChange={(e) => setOnlyLocked(e.target.checked)} /> Only locked</label>
                     <input type="search" placeholder="Card name" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search by card name" />
                   </div>
                 </>}>
      {!current ? <QueueState queueLength={r.queue.length} onlyUnreviewed={onlyUnreviewed} onRestart={() => r.setPos(0)} what="cards" /> : (
        <div className="rate-layout">
          <CardImage passcode={current.passcode} size="full" alt={current.name} className={`offer-art rate-art${tierClass(current.tier)}`} />
          <div className="panel rate-main">
            <div className="muted small">{r.pos + 1} of {r.queue.length}</div>
            <h2 className="rate-name">{current.name}</h2>
            <div className="muted">{current.kind}{current.line && ` · ${current.line}`}</div>
            <p className="rate-text">{current.text}</p>
            <div className="muted small">
              Seed: {current.seed || "none"} · The file says tier {current.fileTier}{current.fileReviewed && " (reviewed)"}
              {current.ratedBy && <> · Rated {current.tier}{current.ratedBy !== user.displayName && ` by ${current.ratedBy}`}, not exported yet</>}
              {current.flagged !== current.fileFlagged && <> · Flag {current.flagged ? "added" : "removed"}, not exported yet</>}
              {current.undraftable !== current.fileUndraftable && <> · {current.undraftable ? "Marked" : "No longer"} undraftable, not exported yet</>}
              {current.locked !== current.fileLocked && <> · {current.locked ? "Locked" : "No longer locked"}, not exported yet</>}
            </div>
            <TierButtons tier={current.tier} reviewed={current.reviewed} onRate={r.rate} />
            <div className="rate-nav">
              <button className={`sm flag-button${current.flagged ? " on" : ""}`} aria-pressed={current.flagged} onClick={toggleFlag}
                      title="It probably belongs with other cards (a bundle or package); work out which later">
                {current.flagged ? "⚑ Flagged for package" : "⚐ Flag for package"} <kbd>F</kbd>
              </button>
              <button className={`sm undraftable-button${current.undraftable ? " on" : ""}`} aria-pressed={current.undraftable}
                      onClick={toggleUndraftable} disabled={lockedUndraftable(current)}
                      title={lockedUndraftable(current) ? "It's in a bundle, so it can't be undraftable; take it out of its bundles first"
                        : "The Gauntlet never offers it, on its own or in a bundle"}>
                {current.undraftable ? "⊘ Undraftable" : "⊘ Mark undraftable"} <kbd>U</kbd>
              </button>
              <button className={`sm lock-button${current.locked ? " on" : ""}`} aria-pressed={current.locked} onClick={toggleLocked}
                      title="Not offered on its own until the player meets its unlock rule (bundle workshop, Unlocks tab); bundles still offer it">
                {current.locked ? "Locked" : "Lock"} <kbd>L</kbd>
              </button>
              <button className="ghost sm" disabled={r.pos === 0} onClick={() => r.setPos(r.pos - 1)}>← Back</button>
              <button className="ghost sm" onClick={() => r.setPos(r.pos + 1)}>Skip →</button>
              {current.ratedBy && <button className="ghost sm" onClick={() => void r.clear()}>Undo my rating (back to the file's {current.fileTier})</button>}
            </div>
          </div>
          <RecentList recent={r.recent} byKey={r.byKey} queue={r.queue} nameOf={(c) => c.name} onJump={r.setPos} />
        </div>
      )}
    </RatingFrame>
  );
}

// ---- Bundles (YGO-47) -------------------------------------------------------------------------

export function BundleRatingsPage() {
  const { set = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const toast = useToast();
  const base = `/admin/bundle-ratings/${encodeURIComponent(set)}`;
  const view = useApi<BundleRatingSetView>(user?.admin ? base : null, user?.identity);

  const [tiers, setTiers] = useState<string[]>([]);
  const [onlyUnreviewed, setOnlyUnreviewed] = useState(true);
  const [search, setSearch] = useState("");
  const q = search.trim().toLowerCase();

  const r = useRatingQueue<RatedBundle>({
    items: view.data?.bundles ?? null,
    keyOf: (b) => b.name,
    nameOf: (b) => b.name,
    matches: (b) => (tiers.length === 0 || tiers.includes(String(b.tier))) && (!onlyUnreviewed || !b.reviewed)
      && (!q || b.name.toLowerCase().includes(q) || b.cards.some((c) => c.name.toLowerCase().includes(q))),
    filterKey: JSON.stringify([tiers, onlyUnreviewed, q]),
    save: (b, tier) => apiPut<RatedBundle>(`${base}/bundles`, { name: b.name, tier }),
    remove: (b) => apiDelete(`${base}/bundles?name=${encodeURIComponent(b.name)}`),
    cleared: (b) => ({ ...b, tier: b.fileTier ?? Math.round(b.seed), reviewed: b.fileReviewed, ratedBy: null, ratedAt: null }),
    userName: user?.displayName ?? "",
    onError: (m) => toast(m, "bad"),
    preload: (b) => b.cards.map((c) => cardImageUrl(c.passcode, "small")),
  });

  const stats = useMemo(() => {
    const all = r.byKey ? [...r.byKey.values()] : [];
    return { total: all.length, reviewed: all.filter((b) => b.reviewed).length, unexported: all.filter((b) => b.ratedBy !== null).length, tiers: all.map((b) => b.tier) };
  }, [r.byKey]);

  if (!session) return <Loading />;
  if (!user?.admin) return <NotAdmin />;
  if (view.status === 404) return <section><h1>Bundle ratings</h1><p>There's no bundle set called {set}.</p></section>;
  if (view.error) return <p className="bad">Couldn't load the bundles ({view.error})</p>;
  if (!r.byKey) return <Loading />;
  const current = r.current;
  const distinct = current ? current.cards.filter((c, i) => current.cards.findIndex((x) => x.passcode === c.passcode) === i) : [];

  return (
    <RatingFrame title="Bundle ratings" set={set} exportUrl={`/api${base}/export.csv`} unexported={stats.unexported}
                 exportPath={`backend/src/main/resources/gauntlet/bundle-ratings/${set}.csv`}
                 tiles={<StatTile label="Bundles" value={`${stats.reviewed} / ${stats.total}`} sub="reviewed"><ProgressBar done={stats.reviewed} total={stats.total} /><TierMixBar tiers={stats.tiers} /></StatTile>}
                 filters={<>
                   <ChipGroup label="Tier" options={TIERS.map((t) => ({ value: String(t), label: `${t} ${TIER_SHORT[t]}` }))}
                              selected={tiers} onChange={setTiers} />
                   <div className="ratings-filter-row">
                     <label><input type="checkbox" checked={onlyUnreviewed} onChange={(e) => setOnlyUnreviewed(e.target.checked)} /> Only bundles not reviewed yet</label>
                     <input type="search" placeholder="Bundle or card name" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search by bundle or card name" />
                   </div>
                 </>}>
      {!current ? <QueueState queueLength={r.queue.length} onlyUnreviewed={onlyUnreviewed} onRestart={() => r.setPos(0)} what="bundles" /> : (
        <div className="rate-layout bundle-rate-layout">
          <div className="bundle-rate-art">
            {current.cards.map((c, i) => (
              <CardImage key={i} passcode={c.passcode} size="small" alt={c.name} className={`bundle-rate-thumb${tierClass(c.tier)}`} />
            ))}
          </div>
          <div className={`panel rate-main bundle-frame${tierClass(current.tier)}`}>
            <div className="muted small">{r.pos + 1} of {r.queue.length} · {current.cards.length} cards, {current.cards.length} picks</div>
            <h2 className="rate-name">{current.name}</h2>
            {current.why && <p className="rate-text">{current.why}</p>}
            <div className="bundle-rate-cards">
              {distinct.map((c) => {
                const copies = current.cards.filter((x) => x.passcode === c.passcode).length;
                return (
                  <div key={c.passcode} className="small">
                    <span className={`tier-dot${tierClass(c.tier)}`} /> <strong>{c.name}</strong>{copies > 1 && ` ×${copies}`}
                    <span className="muted"> · {c.type}{c.tier !== null && ` · tier ${c.tier}`}</span>
                    <p className="rate-text">{c.text}</p>
                  </div>
                );
              })}
            </div>
            <div className="muted small">
              Cards' average: {current.seed.toFixed(1)} · {current.fileTier !== null
                ? <>The file says tier {current.fileTier}{current.fileReviewed && " (reviewed)"}</>
                : <>Not in the file yet (starts at the average, rounded)</>}
              {current.ratedBy && <> · Rated {current.tier}{current.ratedBy !== user.displayName && ` by ${current.ratedBy}`}, not exported yet</>}
            </div>
            <TierButtons tier={current.tier} reviewed={current.reviewed} onRate={r.rate} />
            <div className="rate-nav">
              <button className="ghost sm" disabled={r.pos === 0} onClick={() => r.setPos(r.pos - 1)}>← Back</button>
              <button className="ghost sm" onClick={() => r.setPos(r.pos + 1)}>Skip →</button>
              {current.ratedBy && <button className="ghost sm" onClick={() => void r.clear()}>Undo my rating</button>}
            </div>
          </div>
          <RecentList recent={r.recent} byKey={r.byKey} queue={r.queue} nameOf={(b) => b.name} onJump={r.setPos} />
        </div>
      )}
    </RatingFrame>
  );
}

