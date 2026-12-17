import { useEffect, useMemo, useState, type ReactNode } from "react";
import { Link, Navigate, useParams, useSearchParams } from "react-router-dom";
import {
  apiDelete, apiPut, type BundlePassRow, type BundleRatingSetSummary, type BundleRatingSetView, type ClaudePass, type PassFeedback,
  type GauntletStatsView, type RatedBundle, type RatedCard, type RatingSetSummary, type RatingSetView, type Verdict,
} from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import ChipGroup from "../../components/ChipGroup";
import { EmptyState, Loading, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import StatTile, { ProgressBar } from "../../components/StatTile";
import { useApi } from "../../hooks/useApi";
import { TIER_SHORT, TierLegend, TierMixBar, tierClass } from "./tiers";
import { useRatingQueue } from "./useRatingQueue";
import { DEFAULT_ODDS, offerOdds, pct } from "./offerOdds";
import { PassDecisionPanel } from "./ClaudePassPanel";
import Select from "../../components/Select";
import PickShare from "./PickShare";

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
  const set = cards.data[0]?.name ?? "";
  return (
    <section>
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link></p>
      <h1>Card Ratings</h1>
      <div className="ratings-home">
      <RatingsGuide set={set} />
      <div className="ratings-home-links">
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
      <h3>Core pool <InfoTip>A smaller pool for simpler drafts, built by hand from an empty list. Go through the cards and press C on each one that belongs; nothing draws from it yet.</InfoTip></h3>
      <ul className="gauntlet-list">
        {cards.data.map((s) => (
          <li key={s.name} className="panel">
            <Link to={`/gauntlets/ratings/${s.name}?core=out`} className="gauntlet-name">{s.name}</Link>
            <div className="muted small">{s.core} {s.core === 1 ? "card" : "cards"} in the core pool · <Link to={`/gauntlets/ratings/${s.name}?core=in`}>see them</Link></div>
          </li>
        ))}
      </ul>
      <h3>Card review <InfoTip>Every card, one at a time, related cards together: its tier, how it's offered, its bundles and its unlock rule on one screen, then Done.</InfoTip></h3>
      <ul className="gauntlet-list">
        {cards.data.map((s) => (
          <li key={s.name} className="panel">
            <Link to={`/gauntlets/ratings/review/${s.name}`} className="gauntlet-name">{s.name}</Link>
            <div className="muted small">{s.done} of {s.cards} cards done</div>
            <ProgressBar done={s.done} total={s.cards} />
          </li>
        ))}
      </ul>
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
      </div>
      </div>
    </section>
  );
}

/**
 * How to go about rating a pool (Theo, 2026-12-01): which tool is for what, and the order to work in so later
 * decisions don't undo earlier ones. Shown on the left of the rating sets page.
 */
function RatingsGuide({ set }: { set: string }) {
  const tools: [string, string, string][] = [
    ["Tier", "How strong the card is in a typical deck. Rate power only; its tier group then decides how often it's offered.", "Mirror Force 6, Sangan 4–5"],
    ["Synergy weighting", "Better with related cards, but fine alone or with generic support. The default for archetypes; no per-card work.", "Most Amazoness, HERO, Gravekeeper's cards"],
    ["Only in bundles", "Dead without specific partners, so it should come with them.", "Rituals; Exodia Necross + Contract with Exodia"],
    ["Lock + unlock rule", "Near-useless alone and would clutter offers, but doesn't belong in a bundle. Rare.", "Defensive Tactics until 2 Gladiator Beasts"],
    ["Tier-raise rule", "One named card makes it clearly stronger. Rare, and never above tier 3.", "Thousand Knives 1 → 3 with Dark Magician"],
    ["Undraftable", "Nobody should ever spend a pick on it.", "Flame Ghost"],
  ];
  return (
    <aside className="panel ratings-guide">
      <h2>How to rate a pool</h2>
      <p className="muted small">If a card is playable without its partners, leave it to synergy weighting. Locks and rules are for the cases where it isn't.</p>

      <h3>Which tool for what</h3>
      <dl className="guide-tools">
        {tools.map(([tool, when, example]) => (
          <div key={tool}>
            <dt>{tool}</dt>
            <dd>{when} <span className="muted">e.g. {example}</span></dd>
          </div>
        ))}
      </dl>

      <h3>Order of work</h3>
      <ol className="guide-steps">
        <li>
          <strong>Re-rate tiers 3–6 by power</strong> on the <Link to={`/gauntlets/ratings/${set}`}>rating page</Link>: first everything at
          {" "}4–6 (still mostly the old ban list), then tier 3 for cards to move up. Decide roughly how many Elite, Premium and Broken
          cards you want per kind first. These groups are small, so each of their cards is offered far more often than a tier 3 card.
        </li>
        <li><strong>Tune the default offer odds</strong> (filler / playable / strong / top, the guaranteed top offer, the Elite / Premium / Broken weights) to the new tier sizes.</li>
        <li>
          <strong>Synergy weighting: settled</strong> (YGO-59). It's on by default at ×3, from archetypes, named cards and Type support, not
          Attributes. Write unlock rules with that in mind: archetype cards already come up more once you hold some, so a rule should
          mean the card got better, not just "show it more".
        </li>
        <li>
          <strong>Card review pass</strong> on the <Link to={`/gauntlets/ratings/review/${set}`}>card review page</Link>, group by group:
          only in bundles, undraftable, bundles, and the occasional lock or rule. Most cards are just Enter. Dismiss archetype
          suggestions unless the card is dead without them; revisit locks and rules already made against the table above.
        </li>
        <li><strong>Watch real drafts.</strong> Cards taken far more or less often than their tier suggests are candidates to re-rate.</li>
      </ol>

      <h3>Keep in mind</h3>
      <ul className="guide-notes">
        <li>Offers are per kind: tier sizes matter separately for monsters, spells and traps (one Elite trap shows up in about 1 in 5 top trap offers).</li>
        <li>The deck score is the average tier, so raising many cards inflates scores.</li>
        <li>Bundles have tiers too, and only come in offers of their tier group.</li>
        <li>At most one unlocked card comes per offer.</li>
        <li>Everything lives in this database until exported: export after each session (the card review page exports all three files in one zip).</li>
      </ul>
    </aside>
  );
}

function NotAdmin() {
  return <section><h1>Card Ratings</h1><p>Only site admins can rate cards.</p></section>;
}

/**
 * How the card is picked in Gauntlet drafts (YGO-219): its pick rate, the rate its tier would have had in the same
 * offers (mostly beside its tier-mates), and its share, flagged when far off. Nothing until it's been offered.
 */
function DraftPicks({ card, minOffers }: { card: GauntletStatsView["cards"][number] | undefined; minOffers: number }) {
  if (!card || card.rates.offered === 0) return null;
  const v = card.pickVsTier;
  return (
    <div className="muted small draft-picks">
      In drafts: taken {card.rates.picked} of {card.rates.offered} times offered
      {v ? <> ({Math.round(card.rates.picked / card.rates.offered * 100)}%; its tier there would be {Math.round(v.expectedPickRate * 100)}%) · <PickShare v={v} />
        {v.flag && <> · {v.flag === "above" ? "taken far more than its tier-mates" : "taken far less than its tier-mates"}</>}</>
        : <> · a verdict after {minOffers} offers</>}
    </div>
  );
}

/** The page frame both rating pages share: header with export, the key help, progress tiles, filters, the item and recent list. */
function RatingFrame({ title, set, exportUrl, exportPath, unexported, tiles, below, filters, keysExtra, actions, children }: {
  title: string; set: string; exportUrl: string; exportPath: string; unexported: number; tiles: ReactNode; below?: ReactNode; filters: ReactNode;
  keysExtra?: ReactNode; /** Buttons beside the title (YGO-64: the bundle page's review switch). */ actions?: ReactNode; children: ReactNode;
}) {
  return (
    <section className="ratings">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link> / <Link to="/gauntlets/ratings">Card ratings</Link></p>
      <div className="section-head page-head">
        <h1>{title} <span className="muted">{set}</span></h1>
        {actions}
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
      {below}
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
  // ?core=out (from the ratings home's Core pool link, YGO-85): every card not in the core pool yet, reviewed or not.
  const [startParams] = useSearchParams();
  const startCore = startParams.get("core");

  const [kinds, setKinds] = useState<string[]>([]);
  const [tiers, setTiers] = useState<string[]>([]);
  const [onlyUnreviewed, setOnlyUnreviewed] = useState(startCore === null);
  const [onlyFlagged, setOnlyFlagged] = useState(false);
  const [onlyUndraftable, setOnlyUndraftable] = useState(false);
  const [onlyLocked, setOnlyLocked] = useState(false);
  // YGO-219: how each card is picked in Gauntlet drafts against its tier, from the stats (every Gauntlet, every pool).
  const drafts = useApi<GauntletStatsView>(user?.admin ? "/gauntlet-stats?preset=all" : null, `${user?.identity}-all`);
  const picks = useMemo(() => new Map((drafts.data?.cards ?? []).filter((c) => c.passcode !== null).map((c) => [c.passcode!, c])),
    [drafts.data]);
  const [offTier, setOffTier] = useState(false);
  // Core pool (YGO-85): "in" shows only core cards, "out" only the rest (to go through the list and add to it).
  const [core, setCore] = useState<"any" | "in" | "out">(startCore === "in" || startCore === "out" ? startCore : "any");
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
      && (!onlyLocked || c.locked) && (core === "any" || c.core === (core === "in")) && (!q || c.name.toLowerCase().includes(q))
      && (!offTier || !!picks.get(c.passcode)?.pickVsTier?.flag),
    filterKey: JSON.stringify([kinds, tiers, onlyUnreviewed, onlyFlagged, onlyUndraftable, hideUndraftable, onlyLocked, core, q, offTier,
      offTier && picks.size]),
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
        || c.locked !== c.fileLocked || c.core !== c.fileCore).length,
      flagged: all.filter((c) => c.flagged).length,
      undraftable: all.filter((c) => c.undraftable).length,
      locked: all.filter((c) => c.locked).length,
      core: all.filter((c) => c.core).length,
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
  const onlyInBundles = useMemo(() => new Set(view.data?.onlyInBundles ?? []), [view.data]);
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
  // Core pool (YGO-85): a smaller pool for simpler drafts, flagged by hand. The card stays on screen.
  const toggleCore = () => {
    const c = r.current;
    if (!c) return;
    r.put({ ...c, core: !c.core });
    apiPut<RatedCard>(`${base}/cards/${c.passcode}/core`, { core: !c.core })
      .then(r.put)
      .catch((e: Error) => {
        r.put(c);
        toast(`Couldn't change ${c.name}: ${e.message}`, "bad");
      });
  };
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const key = e.key.toLowerCase();
      if (e.metaKey || e.ctrlKey || e.altKey || (key !== "f" && key !== "u" && key !== "l" && key !== "c")) return;
      if (e.target instanceof HTMLElement && e.target.closest("input, textarea, select")) return;
      e.preventDefault();
      if (key === "f") toggleFlag();
      else if (key === "l") toggleLocked();
      else if (key === "c") toggleCore();
      else toggleUndraftable();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  if (!session) return <Loading />;
  if (!user?.admin) return <NotAdmin />;
  if (view.status === 404) return <section><h1>Card Ratings</h1><p>There's no rating set called {set}.</p></section>;
  if (view.error) return <p className="bad">Couldn't load the ratings ({view.error})</p>;
  if (!r.byKey) return <Loading />;
  const current = r.current;

  return (
    <RatingFrame title="Card ratings" set={set} exportUrl={`/api${base}/export.csv`} unexported={stats.unexported}
                 exportPath={`backend/src/main/resources/gauntlet/ratings/${set}.csv`}
                 below={<OddsPanel cards={r.byKey} onlyInBundles={onlyInBundles} />}
                 keysExtra={<> <kbd>F</kbd> flags the card for a package, <kbd>U</kbd> marks it undraftable, <kbd>L</kbd> locks it and <kbd>C</kbd> puts it in the core pool (it stays on screen).</>}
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
                   <StatTile label="Core pool" value={stats.core} sub="cards in it"
                             tip="A smaller pool for simpler drafts, built by hand from an empty list: press C on a card to add or remove it. Nothing draws from it yet. To go through every card, untick 'Only cards not reviewed yet' and choose Core: not in it." />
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
                     <label title="Taken in Gauntlet drafts far more or less often than its tier would be in the same offers">
                       <input type="checkbox" checked={offTier} onChange={(e) => setOffTier(e.target.checked)} /> Only picked off their tier</label>
                     <label>Core pool{" "}
                       <Select className="compact sm" value={core} onChange={(v) => setCore(v as "any" | "in" | "out")} options={[
                         { value: "any", label: "any" }, { value: "in", label: "in it" }, { value: "out", label: "not in it" },
                       ]} />
                     </label>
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
              {current.core !== current.fileCore && <> · {current.core ? "Added to" : "Taken out of"} the core pool, not exported yet</>}
            </div>
            <DraftPicks card={picks.get(current.passcode)} minOffers={drafts.data?.minOffers ?? 20} />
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
              <button className={`sm core-button${current.core ? " on" : ""}`} aria-pressed={current.core} onClick={toggleCore}
                      title="In the core pool: a smaller pool for simpler drafts (nothing draws from it yet)">
                {current.core ? "★ In core pool" : "☆ Core pool"} <kbd>C</kbd>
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

/**
 * Offer odds (YGO-55): for each kind and tier, how many cards can come loose and how often one of them is offered,
 * under the default power-tier settings. Updates as you rate, so you can see what moving a card does.
 */
function OddsPanel({ cards, onlyInBundles }: { cards: Map<string, RatedCard>; onlyInBundles: Set<string> }) {
  const kinds = ["Monster", "Spell", "Trap"];
  const odds = useMemo(() => {
    const counts: Record<string, Record<number, number>> = { Monster: {}, Spell: {}, Trap: {} };
    for (const c of cards.values()) {
      if (!counts[c.kind] || c.undraftable || c.locked || onlyInBundles.has(c.name)) continue;
      counts[c.kind][c.tier] = (counts[c.kind][c.tier] ?? 0) + 1;
    }
    return offerOdds(counts);
  }, [cards, onlyInBundles]);
  const d = DEFAULT_ODDS;
  return (
    <details className="panel odds-panel" open>
      <summary>
        <strong>Offer odds</strong> <span className="muted small">how often one card of each tier comes up, by kind</span>
        <InfoTip label="About the odds">
          With the default power tiers: offers are {d.filler}% filler, {d.playable}% playable, {d.strong}% strong and {d.top}% top
          (tiers 4–6), plus a top offer for certain every {d.topEvery} picks, {d.topTimes} times a draft. A card's chance is its group's chance shared among the group's cards, so
          a small group's cards come up often. Inside a top offer, tiers 4–6 are one pool and each card is weighted
          {" "}{d.weights.join(" / ")} by tier: a Premium card is half as likely as an Elite one and a Broken card a third, whatever the
          tiers' sizes. "Per draft" is the
          chance it's offered at least once in a 40-card draft ({d.offers.Monster} monster, {d.offers.Spell} spell and {d.offers.Trap} trap
          offers). Only cards that can come on their own count: not only-in-bundles, locked or undraftable ones. Approximate: it leaves
          out bundles, the opening package, synergy weighting and unlocked cards.
        </InfoTip>
      </summary>
      <div className="odds-table-wrap">
        <table className="odds-table">
          <thead>
            <tr><th>Tier</th>{kinds.map((k) => <th key={k}>{k}s</th>)}</tr>
          </thead>
          <tbody>
            {[6, 5, 4, 3, 2, 1].map((t) => (
              <tr key={t}>
                <th><span className={`tier-dot${tierClass(t)}`} /> {t} {TIER_SHORT[t]}</th>
                {kinds.map((k) => {
                  const o = odds[k][t];
                  return (
                    <td key={k} className={o.perDraft >= 0.5 ? "odds-high" : undefined}>
                      <span className="odds-cards">{o.cards} {o.cards === 1 ? "card" : "cards"}</span>
                      {o.cards > 0 && <span className="odds-values">{pct(o.perOffer)} an offer · {pct(o.perDraft)} a draft</span>}
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </details>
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

  // Review mode (YGO-64): every bundle, Claude's new ones first, with Claude's note and a verdict on each.
  const [params, setParams] = useSearchParams();
  const passMode = params.get("pass") === "1";
  const pass = useApi<ClaudePass<BundlePassRow>>(user?.admin && passMode ? `${base}/claude-pass` : null, user?.identity);
  const [verdicts, setVerdicts] = useState<Record<string, PassFeedback>>({});
  useEffect(() => {
    if (pass.data) setVerdicts(pass.data.feedback);
  }, [pass.data]);
  const notes = useMemo(() => new Map((pass.data?.rows ?? []).map((row, i) => [row.bundle, { row, i }])), [pass.data]);
  const [sources, setSources] = useState<string[]>([]);
  const [onlyNoVerdict, setOnlyNoVerdict] = useState(true);
  const sourceGroup = (s: string) => s.startsWith("Claude (new") ? "new" : s.startsWith("Claude") ? "draft" : "yours";
  const items = useMemo(() => {
    const all = view.data?.bundles ?? null;
    if (!all || !passMode) return all;
    if (!pass.data) return null;
    const at = (b: RatedBundle) => notes.get(b.name)?.i ?? Number.MAX_SAFE_INTEGER;
    return [...all].sort((a, b) => at(a) - at(b));
  }, [view.data, passMode, pass.data, notes]);
  // The queue follows the items' order, but the hook rebuilds it in the render where the filters change, before its
  // own copy of the items has caught up: bump the filter key one render after the items change instead.
  const [itemsVersion, setItemsVersion] = useState(0);
  useEffect(() => setItemsVersion((v) => v + 1), [items]);
  const saveFeedback = (name: string, verdict: Verdict | null, note: string | null) => {
    const before = verdicts[name];
    setVerdicts((v) => ({ ...v, [name]: { verdict, note, at: new Date().toISOString() } }));
    apiPut<Record<string, PassFeedback>>(`${base}/claude-pass/feedback`, { key: name, verdict, note }).then(setVerdicts).catch((e: Error) => {
      setVerdicts((v) => {
        const next = { ...v };
        if (before) next[name] = before; else delete next[name];
        return next;
      });
      toast(`Couldn't save your verdict on ${name}: ${e.message}`, "bad");
    });
  };

  const r = useRatingQueue<RatedBundle>({
    items,
    keyOf: (b) => b.name,
    nameOf: (b) => b.name,
    matches: (b) => (tiers.length === 0 || tiers.includes(String(b.tier)))
      && (passMode
        ? (sources.length === 0 || sources.includes(sourceGroup(notes.get(b.name)?.row.source ?? ""))) && (!onlyNoVerdict || !verdicts[b.name]?.verdict)
        : !onlyUnreviewed || !b.reviewed)
      && (!q || b.name.toLowerCase().includes(q) || b.cards.some((c) => c.name.toLowerCase().includes(q))),
    filterKey: JSON.stringify([passMode, tiers, onlyUnreviewed, sources, onlyNoVerdict, q, itemsVersion]),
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

  const passRows = pass.data?.rows ?? [];
  const passCount = (pred: (x: BundlePassRow) => boolean) => passRows.filter(pred).length;

  if (!session) return <Loading />;
  if (!user?.admin) return <NotAdmin />;
  if (view.status === 404) return <section><h1>Bundle ratings</h1><p>There's no bundle set called {set}.</p></section>;
  if (view.error) return <p className="bad">Couldn't load the bundles ({view.error})</p>;
  if (!r.byKey) return <Loading />;
  const current = r.current;
  const distinct = current ? current.cards.filter((c, i) => current.cards.findIndex((x) => x.passcode === c.passcode) === i) : [];

  return (
    <RatingFrame title={passMode ? "Review bundles" : "Bundle ratings"} set={set} exportUrl={`/api${base}/export.csv`} unexported={stats.unexported}
                 exportPath={`backend/src/main/resources/gauntlet/bundle-ratings/${set}.csv`}
                 actions={<button className={passMode ? "" : "ghost"} onClick={() => setParams(passMode ? {} : { pass: "1" })}>
                   {passMode ? "Back to ratings" : "Review bundles"}</button>}
                 tiles={passMode && pass.data ? <>
                   <StatTile label="Reviewed" value={`${passCount((x) => !!verdicts[x.bundle]?.verdict)} / ${passRows.length}`} sub="bundles">
                     <ProgressBar done={passCount((x) => !!verdicts[x.bundle]?.verdict)} total={passRows.length} />
                   </StatTile>
                   <StatTile label="Agreed" value={passCount((x) => verdicts[x.bundle]?.verdict === "agree")} sub="tier confirmed" />
                   <StatTile label="Disagreed" value={passCount((x) => verdicts[x.bundle]?.verdict === "disagree")} sub="for Claude to fix" />
                   <StatTile label="Questions" value={passCount((x) => verdicts[x.bundle]?.verdict === "question")} sub="for Claude to answer" />
                 </> : <StatTile label="Bundles" value={`${stats.reviewed} / ${stats.total}`} sub="reviewed"><ProgressBar done={stats.reviewed} total={stats.total} /><TierMixBar tiers={stats.tiers} /></StatTile>}
                 filters={<>
                   <ChipGroup label="Tier" options={TIERS.map((t) => ({ value: String(t), label: `${t} ${TIER_SHORT[t]}` }))}
                              selected={tiers} onChange={setTiers} />
                   {passMode && <ChipGroup label="Made by" options={[
                     { value: "new", label: `Claude, new (${passCount((x) => sourceGroup(x.source) === "new")})` },
                     { value: "draft", label: `Claude, earlier (${passCount((x) => sourceGroup(x.source) === "draft")})` },
                     { value: "yours", label: `You (${passCount((x) => sourceGroup(x.source) === "yours")})` },
                   ]} selected={sources} onChange={setSources} />}
                   <div className="ratings-filter-row">
                     {passMode
                       ? <label><input type="checkbox" checked={onlyNoVerdict} onChange={(e) => setOnlyNoVerdict(e.target.checked)} /> Only bundles without a verdict</label>
                       : <label><input type="checkbox" checked={onlyUnreviewed} onChange={(e) => setOnlyUnreviewed(e.target.checked)} /> Only bundles not reviewed yet</label>}
                     <input type="search" placeholder="Bundle or card name" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search by bundle or card name" />
                   </div>
                   {passMode && <p className="muted small">
                     Every bundle, Claude's new ones first. <kbd>A</kbd> agree confirms the bundle at its tier and moves on; <kbd>D</kbd> disagree
                     and <kbd>Q</kbd> question stay, with a note for Claude. <kbd>1</kbd>–<kbd>6</kbd> still set the tier. To change a bundle's cards,
                     use "Edit its cards". Verdicts save to <code>backend/data/review-feedback/{set}-bundles.json</code> for Claude to read back.
                   </p>}
                 </>}>
      {passMode && pass.error ? <p className="bad">Couldn't load Claude's bundle notes ({pass.error})</p>
        : !current ? <QueueState queueLength={r.queue.length} onlyUnreviewed={passMode ? onlyNoVerdict : onlyUnreviewed} onRestart={() => r.setPos(0)} what="bundles" /> : (
        <>
        {passMode && (() => {
          const note = notes.get(current.name)?.row;
          const isNew = sourceGroup(note?.source ?? "") === "new";
          const verdictOn = (v: Verdict) => {
            saveFeedback(current.name, v, verdicts[current.name]?.note ?? null);
            if (v === "agree") r.rate(current.tier);
          };
          return (
            <PassDecisionPanel key={`pass-${current.name}`} title={isNew ? "Claude's proposal" : "Claude's notes"}
                               confidence={note?.confidence ?? "?"} badges={[note?.source ?? "not in the review file"]}
                               call={<><strong>{isNew ? `Proposed tier ${note?.tier}` : `Tier ${current.tier}`}</strong>{note?.notes && <> · {note.notes}</>}</>}
                               reason={note?.reason ?? ""}
                               extra={<p className="small"><Link to={`/gauntlets/ratings/review/${encodeURIComponent(set)}?q=${encodeURIComponent(current.cards[0]?.name ?? "")}`}>
                                 Edit its cards</Link> <span className="muted">(card review, on its first card: {current.cards[0]?.name})</span></p>}
                               agreeTitle="Confirms the bundle at its current tier and moves on" feedback={verdicts[current.name]} onVerdict={verdictOn}
                               onNote={(n) => saveFeedback(current.name, verdicts[current.name]?.verdict ?? null, n)} />
          );
        })()}
        <div className="rate-layout bundle-rate-layout">
          <div className="bundle-rate-art">
            {current.cards.map((c, i) => (
              <CardPreview key={i} cardId={c.cardId}>
                <CardImage passcode={c.passcode} size="small" alt={c.name} className={`bundle-rate-thumb${tierClass(c.tier)}`} />
              </CardPreview>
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
                    <span className={`tier-dot${tierClass(c.tier)}`} /> <strong><CardPreview cardId={c.cardId}>{c.name}</CardPreview></strong>{copies > 1 && ` ×${copies}`}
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
        </>
      )}
    </RatingFrame>
  );
}

