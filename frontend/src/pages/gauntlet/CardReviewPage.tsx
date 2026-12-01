import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  apiPut, type RatedCard, type RatingSetView, type ReviewQueueCard, type WorkshopBundle, type WorkshopCard, type WorkshopSetView,
} from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import ChipGroup from "../../components/ChipGroup";
import { EmptyState, Loading, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import StatTile, { ProgressBar } from "../../components/StatTile";
import { useApi } from "../../hooks/useApi";
import { CardDecisions, type Exclusive, Previewed, useBundleDrafts } from "./BundleWorkshopPage";
import { TierButtons } from "./RatingsPage";
import { TierLegend, tierClass } from "./tiers";

// The card review page (YGO-55, site admins): every card in a rating set, one at a time, with every decision
// about it on one screen: its tier, how it's offered (only in bundles, locked, undraftable), its bundles and its
// unlock rule. Related cards come together (an archetype and its support, cards that name each other, cards a
// bundle holds), so a group is settled in one go. "Done" marks a card as fully addressed and moves on.
//
// Edits go through the rating page's and the bundle workshop's endpoints, so the three pages always agree.

const KINDS = ["Monster", "Spell", "Trap", "Extra Deck"];
const EXTRA_DECK = "Extra Deck";

type Mark = "flagged" | "undraftable" | "locked" | "done";
const MARK_PATH: Record<Mark, string> = { flagged: "flag", undraftable: "undraftable", locked: "locked", done: "done" };

export default function CardReviewPage() {
  const { set = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const toast = useToast();
  const enc = encodeURIComponent(set);
  const ratingsBase = `/admin/card-ratings/${enc}`;
  const workshopBase = `/admin/bundle-workshop/${enc}`;
  const ratings = useApi<RatingSetView>(user?.admin ? ratingsBase : null, user?.identity);
  const workshop = useApi<WorkshopSetView>(user?.admin ? workshopBase : null, user?.identity);
  const order = useApi<ReviewQueueCard[]>(user?.admin ? `/admin/card-review/${enc}/order` : null, user?.identity);

  // Cards by passcode, changed in place as you edit (saves are optimistic: a failed one puts the card back).
  const [cards, setCards] = useState<Map<number, RatedCard> | null>(null);
  useEffect(() => {
    if (ratings.data) setCards(new Map(ratings.data.cards.map((c) => [c.passcode, c])));
  }, [ratings.data]);
  const put = (c: RatedCard) => setCards((m) => (m ? new Map(m).set(c.passcode, c) : m));

  const [onlyNotDone, setOnlyNotDone] = useState(true);
  const [onlyFlagged, setOnlyFlagged] = useState(false);
  const [onlySuggested, setOnlySuggested] = useState(false);
  const [kinds, setKinds] = useState<string[]>([]);
  const [search, setSearch] = useState("");
  const q = search.trim().toLowerCase();

  const data = workshop.data;
  // Which bundles hold each card, its rule and its suggestion, by card name.
  const holders = useMemo(() => {
    const m = new Map<string, WorkshopBundle[]>();
    for (const b of data?.bundles ?? []) for (const n of new Set(b.cards.map((c) => c.name))) m.set(n, [...(m.get(n) ?? []), b]);
    return m;
  }, [data]);
  const rules = useMemo(() => new Map((data?.unlocks ?? []).map((r) => [r.rule.card, r])), [data]);
  const suggestions = useMemo(() => new Map((data?.suggestions ?? []).map((x) => [x.card.name, x])), [data]);
  const byPasscode = useMemo(() => new Map((order.data ?? []).map((e, i) => [e.passcode, { ...e, index: i }])), [order.data]);

  // Every card in the pool as the workshop's editors want it (names, kinds, tiers, previews).
  const known = useMemo(() => {
    const m = new Map<string, WorkshopCard>();
    for (const c of cards?.values() ?? []) m.set(c.name, toWorkshopCard(c, byPasscode.get(c.passcode)?.cardId ?? null));
    return m;
  }, [cards, byPasscode]);

  // The queue is a snapshot taken when the filters change, so a card you've just marked done stays (Back works).
  const [queue, setQueue] = useState<number[]>([]);
  const [pos, setPos] = useState(0);
  const loaded = !!cards && !!order.data && !!data;
  const matches = (c: RatedCard) => {
    const group = byPasscode.get(c.passcode)?.group ?? "";
    return (!onlyNotDone || !c.done) && (!onlyFlagged || c.flagged) && (!onlySuggested || suggestions.has(c.name))
      && (kinds.length === 0 || kinds.includes(c.kind)) && (!q || c.name.toLowerCase().includes(q) || group.toLowerCase().includes(q));
  };
  const matchesRef = useRef(matches);
  matchesRef.current = matches;
  const filterKey = JSON.stringify([onlyNotDone, onlyFlagged, onlySuggested, kinds, q]);
  useEffect(() => {
    if (!loaded) return;
    setQueue(order.data!.map((e) => e.passcode).filter((p) => { const c = cards!.get(p); return !!c && matchesRef.current(c); }));
    setPos(0);
  }, [loaded, filterKey]);   // eslint-disable-line react-hooks/exhaustive-deps

  const current = cards && pos < queue.length ? cards.get(queue[pos]) ?? null : null;
  const entry = current ? byPasscode.get(current.passcode) : undefined;

  // Warm the next cards' art.
  useEffect(() => {
    for (const p of queue.slice(pos + 1, pos + 4)) new Image().src = cardImageUrl(p, "full");
  }, [queue, pos]);

  // The current card's group: the run of cards around it in queue order with the same label.
  const group = useMemo(() => {
    if (!entry?.group || !order.data) return [];
    let a = entry.index, b = entry.index;
    while (a > 0 && order.data[a - 1].group === entry.group) a--;
    while (b < order.data.length - 1 && order.data[b + 1].group === entry.group) b++;
    return order.data.slice(a, b + 1);
  }, [entry, order.data]);

  const jumpTo = (passcode: number | undefined, name: string) => {
    const at = passcode === undefined ? -1 : queue.indexOf(passcode);
    if (at >= 0) setPos(at);
    else toast(`${name} isn't in the current filters`, "bad");
  };
  const passcodeOf = (name: string) => known.get(name)?.passcode ?? undefined;

  const rate = (tier: number) => {
    const c = current;
    if (!c) return;
    put({ ...c, tier, reviewed: true, ratedBy: user?.displayName ?? "", ratedAt: new Date().toISOString() });
    apiPut<RatedCard>(`${ratingsBase}/cards/${c.passcode}`, { tier }).then(put).catch((e: Error) => {
      put(c);
      toast(`Couldn't rate ${c.name}: ${e.message}`, "bad");
    });
  };
  const toggle = (mark: Mark, value?: boolean) => {
    const c = current;
    if (!c) return Promise.resolve();
    const next = value ?? !c[mark];
    put({ ...c, [mark]: next });
    return apiPut<RatedCard>(`${ratingsBase}/cards/${c.passcode}/${MARK_PATH[mark]}`, { [mark]: next })
      .then((saved) => {
        put(saved);
        if (mark === "locked" || mark === "undraftable") workshop.reload();   // rules show the card's state
      })
      .catch((e: Error) => {
        put(c);
        toast(`Couldn't change ${c.name}: ${e.message}`, "bad");
      });
  };
  const done = () => {
    if (!current) return;
    if (!current.done) void toggle("done", true);
    setPos((p) => Math.min(queue.length, p + 1));
  };

  // "Only in bundles" belongs to the card and lives in its bundles: it needs a bundle, and rituals and Extra Deck cards always are.
  const exclusive: Exclusive | null = data ? {
    marked: new Set(data.exclusiveCards), always: new Set(data.alwaysExclusive), saved: new Set(holders.keys()),
    set: async (card, on) => {
      try {
        await apiPut(`${workshopBase}/exclusive`, { card, exclusive: on });
        workshop.reload();
      } catch (e) {
        toast((e as Error).message, "bad");
      }
    },
  } : null;
  const inBundles = current ? (holders.get(current.name)?.length ?? 0) > 0 : false;
  const always = !!current && !!exclusive?.always.has(current.name);
  const bundlesOnly = !!current && (always || !!exclusive?.marked.has(current.name));
  const toggleBundlesOnly = () => {
    if (!current || !exclusive || always || !inBundles) return;
    void exclusive.set(current.name, !bundlesOnly);
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey || !current) return;
      const t = e.target instanceof HTMLElement ? e.target : null;
      if (t?.closest("input, textarea, select, [contenteditable]")) return;
      const key = e.key.toLowerCase();
      const n = Number(e.key);
      if (n >= 1 && n <= 6) rate(n);
      else if (key === "f") void toggle("flagged");
      else if (key === "l" && current.kind !== EXTRA_DECK) void toggle("locked");
      else if (key === "u" && (current.undraftable || !inBundles)) void toggle("undraftable");
      else if (key === "b") toggleBundlesOnly();
      else if (e.key === "Enter" && !t?.closest("button, a")) done();
      else if (e.key === "ArrowLeft") setPos((p) => Math.max(0, p - 1));
      else if (e.key === "ArrowRight") setPos((p) => Math.min(queue.length, p + 1));
      else return;
      e.preventDefault();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  if (!session) return <Loading />;
  if (!user?.admin) return <section><h1>Card review</h1><p>Only site admins can review cards.</p></section>;
  if (ratings.status === 404) return <section><h1>Card review</h1><p>There's no rating set called {set}.</p></section>;
  const error = ratings.error ?? workshop.error ?? order.error;
  if (error) return <p className="bad">Couldn't load the review ({error})</p>;
  if (!cards || !data || !order.data || !exclusive) return <Loading />;

  const all = [...cards.values()];
  const doneCount = all.filter((c) => c.done).length;
  const ratingChanges = all.filter((c) => c.ratedBy !== null || c.flagged !== c.fileFlagged || c.undraftable !== c.fileUndraftable
    || c.locked !== c.fileLocked || c.done !== c.fileDone).length;
  const unexported = ratingChanges + data.unexported + data.unexportedUnlocks;
  const groups = new Set(order.data.filter((e) => e.group).map((e) => e.group)).size;
  const card = current ? toWorkshopCard(current, entry?.cardId ?? null) : null;
  const names = new Set(data.bundles.map((b) => b.name));

  return (
    <section className="ratings review">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link> / <Link to="/gauntlets/ratings">Card ratings</Link></p>
      <div className="section-head page-head">
        <h1>Card review <span className="muted">{set}</span></h1>
        <a className="button" href={`/api/admin/card-review/${enc}/export.zip`} download>Export changes{unexported > 0 && ` (${unexported})`}</a>
        <InfoTip label="About exporting">
          Everything saves as you go, in this database only. Export downloads one zip with the three files a review
          changes (card ratings, bundles, unlock rules) at their paths. Unzip it over <code>backend/src/main/resources</code>
          {" "}(<code>unzip -o {set}-review.zip -d backend/src/main/resources</code>) and commit. {ratingChanges} card
          {ratingChanges === 1 ? "" : "s"}, {data.unexported} bundle{data.unexported === 1 ? "" : "s"} and {data.unexportedUnlocks} unlock
          change{data.unexportedUnlocks === 1 ? "" : "s"} aren't exported yet.
        </InfoTip>
      </div>
      <p className="muted lead">
        Every card, related ones together. <kbd>1</kbd>–<kbd>6</kbd> set the tier, <kbd>B</kbd> only in bundles, <kbd>L</kbd> locked,
        {" "}<kbd>U</kbd> undraftable, <kbd>F</kbd> flag; bundles and the unlock rule are below the card. <kbd>Enter</kbd> marks it
        done and moves on; <kbd>←</kbd> <kbd>→</kbd> go back and skip.
        <InfoTip label="About the tiers"><TierLegend /></InfoTip>
      </p>
      <div className="stat-tiles">
        <StatTile label="Done" value={`${doneCount} / ${all.length}`} sub="cards"><ProgressBar done={doneCount} total={all.length} /></StatTile>
        <StatTile label="Groups" value={groups} sub="of related cards" tip="Cards that share an archetype, name each other, or share a bundle come together, groups first." />
        <StatTile label="Suggested rules" value={data.suggestions.length} sub="still open" />
        <StatTile label="Not exported" value={unexported} sub="changes" />
      </div>
      <div className="panel ratings-filters">
        <ChipGroup label="Kind" options={KINDS.map((k) => ({ value: k, label: k }))} selected={kinds} onChange={setKinds} />
        <div className="ratings-filter-row">
          <label><input type="checkbox" checked={onlyNotDone} onChange={(e) => setOnlyNotDone(e.target.checked)} /> Only cards not done</label>
          <label><input type="checkbox" checked={onlySuggested} onChange={(e) => setOnlySuggested(e.target.checked)} /> Only with a suggested rule</label>
          <label><input type="checkbox" checked={onlyFlagged} onChange={(e) => setOnlyFlagged(e.target.checked)} /> Only flagged for package</label>
          <input type="search" placeholder="Card or group name" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search by card or group" />
        </div>
      </div>

      {!current || !card ? (
        queue.length === 0
          ? <EmptyState title="No cards match"><p>{onlyNotDone ? "Every card matching these filters is done." : "Try different filters."}</p></EmptyState>
          : <EmptyState title="That's all of them" actions={<button onClick={() => setPos(0)}>Back to the first</button>}>
              <p>You've been through all {queue.length} cards matching these filters.</p>
            </EmptyState>
      ) : (
        <>
          {group.length > 0 && (
            <div className="panel review-group">
              <div className="review-group-head">
                <strong>{entry!.group}</strong>
                <span className="muted small">{group.findIndex((g) => g.passcode === current.passcode) + 1} of {group.length} related ·
                  {" "}{group.filter((g) => cards.get(g.passcode)?.done).length} done</span>
              </div>
              <ul className="review-group-cards">
                {group.map((g) => {
                  const c = cards.get(g.passcode);
                  if (!c) return null;
                  return (
                    <li key={g.passcode}>
                      <button className={`link${g.passcode === current.passcode ? " on" : ""}`} onClick={() => jumpTo(g.passcode, c.name)}>
                        <span className={`tier-dot${tierClass(c.tier)}`} /> <Previewed id={g.cardId}>{c.name}</Previewed>
                        {c.done && <span className="good small" aria-label="done"> ✓</span>}
                      </button>
                    </li>
                  );
                })}
              </ul>
            </div>
          )}
          <div className="review-layout">
            <CardImage passcode={current.passcode} size="full" alt={current.name} className={`offer-art rate-art${tierClass(current.tier)}`} />
            <div className="panel rate-main">
              <div className="muted small">{pos + 1} of {queue.length}{current.done && <span className="good"> · done</span>}</div>
              <h2 className="rate-name">{current.name}</h2>
              <div className="muted">{current.kind}{current.line && ` · ${current.line}`}</div>
              <p className="rate-text">{current.text}</p>
              <div className="muted small">
                {current.undraftable ? "Undraftable: never offered" : current.locked ? "Locked: offered on its own only once its unlock rule is met"
                  : bundlesOnly ? "Only in bundles" : "Offered on its own"}
                {inBundles && ` · in ${holders.get(current.name)!.length} bundle${holders.get(current.name)!.length === 1 ? "" : "s"}`}
                {rules.has(current.name) && " · has an unlock rule"}
                {suggestions.has(current.name) && " · rule suggested below"}
              </div>
              <TierButtons tier={current.tier} reviewed={current.reviewed} onRate={rate} />
              <div className="rate-nav">
                <button className={`sm bundles-button${bundlesOnly ? " on" : ""}`} aria-pressed={bundlesOnly} onClick={toggleBundlesOnly}
                        disabled={always || !inBundles}
                        title={always ? "Rituals and Extra Deck cards always come only in bundles"
                          : !inBundles ? "Only in bundles needs a bundle: add one below first"
                          : "Never offered on its own while bundles are on; changes in every bundle holding it"}>
                  Only in bundles <kbd>B</kbd>
                </button>
                {current.kind !== EXTRA_DECK && (
                  <button className={`sm lock-button${current.locked ? " on" : ""}`} aria-pressed={current.locked} onClick={() => void toggle("locked")}
                          title="Not offered on its own until its unlock rule (below) is met; bundles still offer it">
                    {current.locked ? "Locked" : "Lock"} <kbd>L</kbd>
                  </button>
                )}
                <button className={`sm undraftable-button${current.undraftable ? " on" : ""}`} aria-pressed={current.undraftable}
                        onClick={() => void toggle("undraftable")} disabled={!current.undraftable && inBundles}
                        title={!current.undraftable && inBundles ? "It's in a bundle, so it can't be undraftable; take it out of its bundles first"
                          : "The Gauntlet never offers it, on its own or in a bundle"}>
                  ⊘ Undraftable <kbd>U</kbd>
                </button>
                <button className={`sm flag-button${current.flagged ? " on" : ""}`} aria-pressed={current.flagged} onClick={() => void toggle("flagged")}
                        title="It probably belongs with other cards; work out which later">
                  {current.flagged ? "⚑ Flagged" : "⚐ Flag"} <kbd>F</kbd>
                </button>
              </div>
              <div className="rate-nav review-done">
                <button className="primary" onClick={done}>{current.done ? "Next" : "Done, next"} <kbd>Enter</kbd></button>
                {current.done && <button className="ghost sm" onClick={() => void toggle("done", false)}>Not done</button>}
                <button className="ghost sm" disabled={pos === 0} onClick={() => setPos(pos - 1)}>← Back</button>
                <button className="ghost sm" onClick={() => setPos(pos + 1)}>Skip →</button>
              </div>
            </div>
          </div>
          <Decisions key={current.passcode} set={set} card={card} bundles={holders.get(current.name) ?? []} known={known} names={names}
                     exclusive={exclusive} strategies={data.strategies} rule={rules.get(current.name) ?? null}
                     suggestion={suggestions.get(current.name) ?? null} onChanged={() => workshop.reload()}
                     onOpenCard={(name) => jumpTo(passcodeOf(name), name)} />
        </>
      )}
    </section>
  );
}

/** The workshop's editors for one card; keyed by card, so unsaved new bundles don't follow you to the next one. */
function Decisions(props: Omit<Parameters<typeof CardDecisions>[0], "drafts">) {
  const drafts = useBundleDrafts();
  return <div className="review-decisions"><CardDecisions {...props} drafts={drafts} /></div>;
}

function toWorkshopCard(c: RatedCard, cardId: number | null): WorkshopCard {
  return { name: c.name, passcode: c.passcode, kind: c.kind, tier: c.tier, line: c.line, text: c.text, cardId, undraftable: c.undraftable, locked: c.locked };
}
