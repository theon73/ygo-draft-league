import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  apiDelete, apiGet, apiPost, apiPut, type UnlockCondition, type UnlockRule, type WorkshopBundle, type WorkshopBundleDef, type WorkshopCard, type WorkshopFlaggedCard,
  type WorkshopRule, type WorkshopSetView, type WorkshopSuggestion,
} from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import ChipGroup from "../../components/ChipGroup";
import { EmptyState, Loading, useConfirm, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import StatTile, { ProgressBar } from "../../components/StatTile";
import { useApi } from "../../hooks/useApi";
import { TierButtons } from "./RatingsPage";
import { TIER_SHORT, TierLegend, tierClass } from "./tiers";
import Select from "../../components/Select";
import { numberOptions } from "../../components/selectOptions";

// The bundle workshop (YGO-51, site admins): go through the cards flagged for a package on the card
// rating page and make bundles with them. A card's page lists every bundle it's in, each editable in
// place, with "New bundle with this card" at the bottom. Changes are stored as you save; Export writes
// them into the bundles YAML to commit.

const KINDS = ["Monster", "Spell", "Trap", "Extra Deck"];
/**
 * A bundle's size limits (GauntletBundles.MIN_CARDS / MAX_CARDS): at least 2 cards, at most 7 Main Deck cards. A
 * starter bundle has exactly 5 Main Deck cards. Extra Deck cards come free (YGO-52), as extras that don't count
 * towards either (YGO-65), up to the draft's Extra Deck limit.
 */
const MIN_CARDS = 2;
const MAX_CARDS = 7;
const EXTRA_DECK_MAX = 15;
const STARTER_CARDS = 5;

/** A card name that shows the card on hover (or tap), like the card pool; plain text when the catalog lacks it. */
export function Previewed({ id, children }: { id: number | null | undefined; children: string }) {
  return id ? <CardPreview cardId={id}>{children}</CardPreview> : <>{children}</>;
}

/**
 * The card-wide "only in bundles" flag: cards marked by any bundle, cards always marked (rituals), cards
 * in a saved bundle (whose flag changes at once, everywhere), and how to change it.
 */
export type Exclusive = { marked: Set<string>; always: Set<string>; saved: Set<string>; set: (card: string, on: boolean) => Promise<void> };

/** What's open on the right: a card's page (any card in the pool, by name), or nothing. */
type Focus = { card: string } | { starter: string | null; id?: number } | null;

export default function BundleWorkshopPage() {
  const { set = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const base = `/admin/bundle-workshop/${encodeURIComponent(set)}`;
  const view = useApi<WorkshopSetView>(user?.admin ? base : null, user?.identity);
  const toast = useToast();

  const [kinds, setKinds] = useState<string[]>([]);
  const [onlyTodo, setOnlyTodo] = useState(true);
  const [onlyFlagged, setOnlyFlagged] = useState(true);
  // Undraftable cards are decided: hidden unless asked for, flagged or not.
  const [hideUndraftable, setHideUndraftable] = useState(true);
  const [search, setSearch] = useState("");
  const [tab, setTab] = useState<"cards" | "starters" | "unlocks">("cards");
  const newStarter = useRef(1);
  const [focus, setFocus] = useState<Focus>(null);
  // Cards found by searching the whole pool (not only flagged ones), and every card the page has seen, by name.
  const [found, setFound] = useState<WorkshopCard[]>([]);
  const [seen, setSeen] = useState<Map<string, WorkshopCard>>(new Map());
  const q = search.trim().toLowerCase();

  const data = view.data;
  // Which bundles hold each card, so any card (flagged or not) can list them.
  const holders = useMemo(() => {
    const m = new Map<string, WorkshopBundle[]>();
    for (const b of data?.bundles ?? []) {
      for (const n of new Set(b.cards.map((c) => c.name))) m.set(n, [...(m.get(n) ?? []), b]);
    }
    return m;
  }, [data]);
  const flaggedByName = useMemo(() => new Map((data?.flagged ?? []).map((c) => [c.name, c])), [data]);
  const done = (c: WorkshopCard) => (holders.get(c.name)?.length ?? 0) > 0 || c.undraftable;

  // Searching the whole pool: 2 letters or more, after a short pause; stale answers are ignored.
  const latest = useRef("");
  useEffect(() => {
    latest.current = q;
    if (onlyFlagged || q.length < 2) { setFound([]); return; }
    const t = setTimeout(() => {
      apiGet<WorkshopCard[]>(`${base}/cards?q=${encodeURIComponent(q)}`)
        .then((r) => {
          if (latest.current !== q) return;
          setFound(r);
          setSeen((m) => { const next = new Map(m); r.forEach((c) => next.set(c.name, c)); return next; });
        })
        .catch(() => setFound([]));
    }, 200);
    return () => clearTimeout(t);
  }, [q, onlyFlagged, base]);

  const cardList: WorkshopCard[] = useMemo(() => {
    const from = onlyFlagged ? (data?.flagged ?? []).map(flaggedToCard) : found;
    return from.filter((c) => (kinds.length === 0 || kinds.includes(c.kind ?? "")) && (!onlyTodo || !done(c)) && (!hideUndraftable || !c.undraftable)
      && (!q || c.name.toLowerCase().includes(q)));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [data, found, onlyFlagged, kinds, onlyTodo, hideUndraftable, q, holders]);

  if (!session) return <Loading />;
  if (!user?.admin) return <section><h1>Bundle Workshop</h1><p>Only site admins can edit bundles.</p></section>;
  if (view.status === 404) return <section><h1>Bundle Workshop</h1><p>There's no bundle set called {set}.</p></section>;
  if (view.error) return <p className="bad">Couldn't load the workshop ({view.error})</p>;
  if (!data) return <Loading />;

  const todo = data.flagged.filter(isTodo).length;
  // Card details by name: flagged cards, every card in a bundle, and search results.
  const known = new Map<string, WorkshopCard>(seen);
  data.bundles.forEach((b) => b.cards.forEach((c) => c.passcode && known.set(c.name, c)));
  data.flagged.forEach((c) => known.set(c.name, flaggedToCard(c)));
  data.unlocks.forEach((r) => r.card.passcode && known.set(r.card.name, r.card));
  data.suggestions.forEach((x) => known.set(x.card.name, x.card));
  const focusedCard = focus && "card" in focus ? known.get(focus.card) ?? null : null;
  const starterFocus = focus && "starter" in focus ? focus : null;
  const focusedStarter = starterFocus?.starter ? data.bundles.find((b) => b.name === starterFocus.starter) ?? null : null;
  // The starter bundles tab: changed ones first, then the file's order; searchable by name, card or strategy.
  const starters = data.bundles.filter((b) => b.starter && (!q || b.name.toLowerCase().includes(q)
    || (b.strategy ?? "").toLowerCase().includes(q) || b.cards.some((c) => c.name.toLowerCase().includes(q))));
  const starterList = [...starters.filter((b) => b.source !== "FILE"), ...starters.filter((b) => b.source === "FILE")];
  const names = new Set(data.bundles.map((b) => b.name));
  // "Only in bundles" belongs to the card: ticked if any bundle marks it; changing it updates every bundle holding it.
  const exclusive: Exclusive = {
    marked: new Set(data.exclusiveCards), always: new Set(data.alwaysExclusive), saved: new Set(holders.keys()),
    set: async (card, on) => {
      try {
        await apiPut(`${base}/exclusive`, { card, exclusive: on });
        toast(`${card}: ${on ? "only in bundles" : "can come on its own"}, in every bundle`, "good");
        view.reload();
      } catch (e) {
        toast((e as Error).message, "bad");
      }
    },
  };

  // Undraftable lives on the card rating page; the workshop can set it too. A card in a bundle can't be undraftable.
  const undraftable = async (c: WorkshopCard, on: boolean) => {
    if (!c.passcode) return;
    try {
      await apiPut(`/admin/card-ratings/${encodeURIComponent(set)}/cards/${c.passcode}/undraftable`, { undraftable: on });
      toast(on ? `${c.name} is undraftable: never offered` : `${c.name} can be drafted again`, "good");
      setSeen((m) => new Map(m).set(c.name, { ...c, undraftable: on }));
      view.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  // Locked (YGO-54) lives on the card rating page (key L); the workshop sets it too, beside the card's unlock rule.
  const lock = async (c: WorkshopCard, on: boolean) => {
    if (!c.passcode) return;
    try {
      await apiPut(`/admin/card-ratings/${encodeURIComponent(set)}/cards/${c.passcode}/locked`, { locked: on });
      toast(on ? `${c.name} is locked until its rule is met` : `${c.name} is no longer locked`, "good");
      setSeen((m) => new Map(m).set(c.name, { ...c, locked: on }));
      view.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const rulesByCard = new Map(data.unlocks.map((r) => [r.rule.card, r]));
  const suggestionsByCard = new Map(data.suggestions.map((x) => [x.card.name, x]));
  const matchesQ = (name: string) => !q || name.toLowerCase().includes(q);
  const ruleList = [...data.unlocks.filter((r) => r.source !== "FILE"), ...data.unlocks.filter((r) => r.source === "FILE")]
    .filter((r) => matchesQ(r.rule.card) && (kinds.length === 0 || kinds.includes(r.card.kind ?? "")));
  const suggestionList = data.suggestions.filter((x) => matchesQ(x.card.name) && (kinds.length === 0 || kinds.includes(x.card.kind ?? "")));

  const unflag = async (c: WorkshopFlaggedCard) => {
    try {
      await apiPut(`/admin/card-ratings/${encodeURIComponent(set)}/cards/${c.passcode}/flag`, { flagged: false });
      toast(`${c.name} no longer flagged`, "good");
      setFocus(null);
      view.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  return (
    <section className="ratings workshop">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link> / <Link to="/gauntlets/ratings">Card ratings</Link></p>
      <div className="section-head page-head">
        <h1>Bundle workshop <span className="muted">{set}</span></h1>
        <a className="button" href={`/api${base}/export.yaml`} download>Export YAML{data.unexported > 0 && ` (${data.unexported} changed)`}</a>
        <a className="button" href={`/api${base}/unlocks/export.yaml`} download>Export unlocks{data.unexportedUnlocks > 0 && ` (${data.unexportedUnlocks} changed)`}</a>
        <InfoTip label="About exporting">
          Bundles save as you go, in this database only. To keep them, export the file, replace
          {" "}<code>backend/src/main/resources/gauntlet/bundles/{set}.yaml</code> with it and commit. Untouched entries and
          comments come out as they were. Bundle tiers are bundle ratings: export them from the
          {" "}<Link to={`/gauntlets/ratings/bundles/${set}`}>bundle rating page</Link> too. Unlock rules go
          to <code>backend/src/main/resources/gauntlet/unlocks/{set}.yaml</code> the same way; Locked marks are
          exported with the card ratings.
        </InfoTip>
      </div>
      <p className="muted lead">
        Cards you flagged for a package (key <kbd>F</kbd> on the card rating page) wait here until a bundle holds them. A card's
        page lists every bundle it's in; add another at the bottom. Each bundle has its own tier, comes up only in offers of that
        tier group, and at most once per deck. Starter bundles are the opening choice instead. There's no ban list: a deck holds up to 3 of any card.
        <InfoTip label="About the tiers"><TierLegend /></InfoTip>
      </p>
      <div className="stat-tiles">
        <StatTile label="Flagged" value={data.flagged.length} sub="cards">
          <ProgressBar done={data.flagged.length - todo} total={data.flagged.length} />
        </StatTile>
        <StatTile label="Still to do" value={todo} sub="in no bundle yet" />
        <StatTile label="Bundles" value={data.bundles.length}
                  sub={`${data.bundles.filter((b) => b.starter).length} starter · ${data.bundles.filter((b) => b.rating.reviewed).length} rated`} />
        <StatTile label="Not exported" value={data.unexported} sub="bundles changed" />
        <StatTile label="Unlock rules" value={data.unlocks.length} sub={`${data.suggestions.length} suggested`}
                  tip="Cards that get better, or come at all, once the deck holds what they need. Unlocks tab, on the left." />
      </div>

      <div className="workshop-layout">
        <aside className="panel workshop-queue">
          <div className="segmented" role="tablist">
            <button role="tab" aria-selected={tab === "cards"} className={tab === "cards" ? "on" : ""} onClick={() => setTab("cards")}>
              Cards <span className="muted small">{todo}</span>
            </button>
            <button role="tab" aria-selected={tab === "starters"} className={tab === "starters" ? "on" : ""} onClick={() => setTab("starters")}>
              Starters <span className="muted small">{data.bundles.filter((b) => b.starter).length}</span>
            </button>
            <button role="tab" aria-selected={tab === "unlocks"} className={tab === "unlocks" ? "on" : ""} onClick={() => setTab("unlocks")}>
              Unlocks <span className="muted small">{data.unlocks.length}</span>
            </button>
          </div>
          <input type="search" placeholder={tab === "starters" ? "Name, card or strategy" : "Card name"} value={search}
                 onChange={(e) => setSearch(e.target.value)} aria-label="Search" />
          {tab === "unlocks" ? (
            <>
              <ChipGroup label="Kind" options={KINDS.slice(0, 3).map((k) => ({ value: k, label: k }))} selected={kinds} onChange={setKinds} />
              <h4 className="workshop-list-head">Rules <span className="muted small">{ruleList.length}</span></h4>
              <ul className="workshop-list">
                {ruleList.map((r) => (
                  <li key={r.rule.card}>
                    <button className={`link${focusedCard?.name === r.rule.card ? " on" : ""}`} onClick={() => setFocus({ card: r.rule.card })}>
                      <span className={`tier-dot${tierClass(r.rule.tier ?? r.card.tier)}`} />
                      <span className="workshop-name"><Previewed id={r.card.cardId}>{r.rule.card}</Previewed></span>
                      <span className="muted small workshop-aside">{r.start}</span>
                      {r.source !== "FILE" && <span className="pill accent">{r.source === "NEW" ? "New" : "Edited"}</span>}
                      {r.problems.length > 0 && <span className="bad small" title={r.problems.join("\n")}>⚠</span>}
                    </button>
                  </li>
                ))}
                {ruleList.length === 0 && <li className="muted small">No rules match. Accept a suggestion below, or open any card's page.</li>}
              </ul>
              <h4 className="workshop-list-head">
                Suggested <span className="muted small">{suggestionList.length}</span>
                <InfoTip>Cards whose text names an archetype or another card, with no rule yet. Open one to accept (edit and save) or dismiss it.</InfoTip>
              </h4>
              <ul className="workshop-list">
                {suggestionList.map((x) => (
                  <li key={x.card.name}>
                    <button className={`link${focusedCard?.name === x.card.name ? " on" : ""}`} onClick={() => setFocus({ card: x.card.name })} title={x.why}>
                      <span className={`tier-dot${tierClass(x.card.tier)}`} />
                      <span className="workshop-name"><Previewed id={x.card.cardId}>{x.card.name}</Previewed></span>
                      <span className="muted small workshop-aside">{x.rule.archetype ? `${x.rule.atLeast} ${x.rule.archetype}` : x.rule.cards.join(", ")}</span>
                    </button>
                  </li>
                ))}
                {suggestionList.length === 0 && <li className="muted small">No suggestions match.</li>}
              </ul>
            </>
          ) : tab === "starters" ? (
            <>
              <button className="sm" onClick={() => setFocus({ starter: null, id: newStarter.current++ })}>New starter bundle</button>
              <ul className="workshop-list">
                {starterList.map((b, i) => (
                  <li key={b.name} className={i > 0 && b.source === "FILE" && starterList[i - 1].source !== "FILE" ? "after-changed" : undefined}>
                    <button className={`link${focusedStarter?.name === b.name ? " on" : ""}`} onClick={() => setFocus({ starter: b.name })}>
                      <span className={`tier-dot${tierClass(b.rating.tier)}`} /> <span className="workshop-name">{b.name}</span>
                      <span className="muted small">{b.strategy}</span>
                      {b.source !== "FILE" && <span className="pill accent">{b.source === "NEW" ? "New" : "Edited"}</span>}
                      {b.problems.length > 0 && <span className="bad small" title={b.problems.join("\n")}>⚠</span>}
                    </button>
                  </li>
                ))}
                {starterList.length === 0 && <li className="muted small">No starter bundles match.</li>}
              </ul>
            </>
          ) : (
          <>
              <ChipGroup label="Kind" options={KINDS.map((k) => ({ value: k, label: k }))} selected={kinds} onChange={setKinds} />
              <label className="check small"><input type="checkbox" checked={onlyFlagged} onChange={(e) => setOnlyFlagged(e.target.checked)} /> Only flagged cards</label>
              <label className="check small"><input type="checkbox" checked={onlyTodo} onChange={(e) => setOnlyTodo(e.target.checked)} /> Only cards in no bundle</label>
              <label className="check small"><input type="checkbox" checked={hideUndraftable} onChange={(e) => setHideUndraftable(e.target.checked)} /> Hide undraftable cards</label>
              <ul className="workshop-list">
                {cardList.map((c) => {
                  const n = holders.get(c.name)?.length ?? 0;
                  return (
                    <li key={c.name}>
                      <button className={`link${focusedCard?.name === c.name ? " on" : ""}`} onClick={() => setFocus({ card: c.name })}>
                        <span className={`tier-dot${tierClass(c.tier)}`} /> <span className="workshop-name"><Previewed id={c.cardId}>{c.name}</Previewed></span>
                        <span className="muted small">{c.kind}</span>
                        {n > 0 && <span className="pill" title={`In ${n} bundle${n === 1 ? "" : "s"}`}>{n}</span>}
                        {c.undraftable && <span className="bad small" title="Undraftable">⊘</span>}
                      </button>
                    </li>
                  );
                })}
                {cardList.length === 0 && (
                  <li className="muted small">
                    {!onlyFlagged && q.length < 2 ? "Type 2 letters or more to search every card in the pool."
                      : onlyTodo ? "Every card matching these filters is in a bundle." : "No cards match."}
                  </li>
                )}
              </ul>
            </>
          )}
        </aside>

        <div className="workshop-main">
          {focusedCard ? (
            <CardPage key={focusedCard.name} set={set} card={focusedCard} flagged={flaggedByName.get(focusedCard.name) ?? null}
                      bundles={holders.get(focusedCard.name) ?? []} known={known} names={names} exclusive={exclusive} strategies={data.strategies}
                      onOpenCard={(name) => setFocus({ card: name })} onChanged={() => view.reload()} onUnflag={(c) => void unflag(c)}
                      onUndraftable={(c, on) => void undraftable(c, on)} onLocked={(c, on) => void lock(c, on)}
                      rule={rulesByCard.get(focusedCard.name) ?? null} suggestion={suggestionsByCard.get(focusedCard.name) ?? null} />
          ) : starterFocus && (starterFocus.starter === null || focusedStarter) ? (
            <div className="workshop-bundles">
              {focusedStarter
                ? <BundleEditor key={editorKey(focusedStarter)} set={set} bundle={focusedStarter} known={known} names={names} exclusive={exclusive}
                                strategies={data.strategies} onOpenCard={(name) => { setTab("cards"); setFocus({ card: name }); }}
                                onSaved={(name) => { setFocus({ starter: name }); view.reload(); }}
                                onGone={() => { setFocus(null); view.reload(); }} onRated={() => view.reload()} />
                : <BundleEditor key={`new-starter-${starterFocus.id}`} set={set} bundle={null} seedStarter known={known} names={names} exclusive={exclusive}
                                strategies={data.strategies} onOpenCard={(name) => { setTab("cards"); setFocus({ card: name }); }}
                                onSaved={(name) => { setFocus({ starter: name }); view.reload(); }}
                                onGone={() => setFocus(null)} onRated={() => view.reload()} />}
            </div>
          ) : starterFocus ? (
            // Just saved: the list is reloading.
            <Loading />
          ) : (
            <EmptyState title="Pick a card">
              <p>Choose a card on the left to see the bundles it's in and add one, or a starter bundle from the Starter bundles tab.</p>
            </EmptyState>
          )}
        </div>
      </div>
    </section>
  );
}

/** A flagged card no bundle (starter or not) holds yet, and not marked undraftable. */
const isTodo = (c: WorkshopFlaggedCard) => c.bundles.length === 0 && !c.undraftable;

function flaggedToCard(c: WorkshopFlaggedCard): WorkshopCard {
  return { name: c.name, passcode: c.passcode, kind: c.kind, tier: c.tier, line: c.line, text: c.text, cardId: c.cardId, undraftable: c.undraftable, locked: c.locked };
}

/** An editor's identity: the bundle and what's saved in it, so it starts again from the server's copy after a save. */
const editorKey = (b: WorkshopBundle) => `${b.name}:${JSON.stringify([b.why, b.cards.map((c) => c.name), b.starter, b.strategy, b.lockedUntil])}`;

/**
 * A card's page: the card, then every bundle it's in, each editable in place, in two lists (bundles
 * offered mid-draft, and starter bundles for the opening choice), each with a new one at the bottom.
 */
function CardPage({ set, card, flagged, bundles, known, names, exclusive, strategies, onOpenCard, onChanged, onUnflag, onUndraftable, onLocked, rule, suggestion }: {
  set: string; card: WorkshopCard; flagged: WorkshopFlaggedCard | null; bundles: WorkshopBundle[]; known: Map<string, WorkshopCard>;
  names: Set<string>; exclusive: Exclusive; strategies: string[]; onOpenCard: (name: string) => void; onChanged: () => void; onUnflag: (c: WorkshopFlaggedCard) => void;
  onUndraftable: (c: WorkshopCard, on: boolean) => void; onLocked: (c: WorkshopCard, on: boolean) => void;
  rule: WorkshopRule | null; suggestion: WorkshopSuggestion | null;
}) {
  const drafts = useBundleDrafts();
  const addDraft = drafts.add;
  return (
    <>
      <div className="panel workshop-card">
        {card.passcode && <CardImage passcode={card.passcode} size="full" alt={card.name} className={`offer-art workshop-art${tierClass(card.tier)}`} />}
        <div>
          <h2 className="rate-name">{card.name}</h2>
          <div className="muted">
            {card.kind}{card.line && ` · ${card.line}`}{card.tier !== null && ` · tier ${card.tier}`}{flagged && " · flagged"}
            {card.undraftable && <> · <span className="bad">undraftable</span></>}
            {card.locked && <> · locked</>}
          </div>
          <p className="rate-text">{card.text}</p>
          <div className="form-actions start">
            <button className="primary" onClick={() => addDraft(false)} disabled={card.undraftable}
                    title={card.undraftable ? "It's undraftable, so it can't go in a bundle" : undefined}>New bundle with this card</button>
            <button className={`undraftable-button${card.undraftable ? " on" : ""}`} aria-pressed={card.undraftable}
                    disabled={!card.undraftable && bundles.length > 0} onClick={() => onUndraftable(card, !card.undraftable)}
                    title={!card.undraftable && bundles.length > 0 ? "It's in a bundle, so it can't be undraftable; take it out of its bundles first"
                      : "The Gauntlet never offers it, on its own or in a bundle"}>
              {card.undraftable ? "⊘ Undraftable" : "⊘ Mark undraftable"}
            </button>
            {card.kind !== EXTRA_DECK && (
              <button className={`lock-button${card.locked ? " on" : ""}`} aria-pressed={card.locked} onClick={() => onLocked(card, !card.locked)}
                      title="Not offered on its own until its unlock rule is met; bundles still offer it">
                {card.locked ? "Locked" : "Lock"}
              </button>
            )}
            {flagged && bundles.length === 0 && !card.undraftable && (
              <button className="ghost" onClick={() => onUnflag(flagged)} title="Clears its flag on the card rating page">Doesn't need a bundle</button>
            )}
          </div>
        </div>
      </div>
      <CardDecisions set={set} card={card} bundles={bundles} known={known} names={names} exclusive={exclusive} strategies={strategies}
                     onOpenCard={onOpenCard} onChanged={onChanged} rule={rule} suggestion={suggestion} drafts={drafts} />
    </>
  );
}

/** New bundles being written on a card's page (not saved yet), by a local id, and whether each starts as a starter bundle. */
export function useBundleDrafts() {
  const [list, setList] = useState<{ id: number; starter: boolean }[]>([]);
  const nextId = useRef(1);
  return {
    list,
    add: (starter: boolean) => setList((d) => [...d, { id: nextId.current++, starter }]),
    drop: (id: number) => setList((d) => d.filter((x) => x.id !== id)),
  };
}

/**
 * Everything decided about a card below its own panel (shared with the card review page, YGO-55): its
 * unlock rule, then every bundle it's in, each editable in place, in two lists (mid-draft and starter),
 * each with a new one at the bottom.
 */
export function CardDecisions({ set, card, bundles, known, names, exclusive, strategies, onOpenCard, onChanged, rule, suggestion, drafts }: {
  set: string; card: WorkshopCard; bundles: WorkshopBundle[]; known: Map<string, WorkshopCard>; names: Set<string>; exclusive: Exclusive;
  strategies: string[]; onOpenCard: (name: string) => void; onChanged: () => void; rule: WorkshopRule | null; suggestion: WorkshopSuggestion | null;
  drafts: ReturnType<typeof useBundleDrafts>;
}) {
  const addDraft = drafts.add, dropDraft = drafts.drop;
  // The ones you've changed first.
  const changedFirst = (list: WorkshopBundle[]) => [...list.filter((b) => b.source !== "FILE"), ...list.filter((b) => b.source === "FILE")];
  const lists = [
    { starter: false, title: "Bundles", none: "In no bundle yet.", add: "New bundle with this card" },
    { starter: true, title: "Starter bundles", none: "In no starter bundle.", add: "New starter bundle with this card" },
  ];
  return (
    <>
      {card.kind !== EXTRA_DECK && !card.undraftable && (
        <UnlockSection key={JSON.stringify(rule)} set={set} card={card} rule={rule} suggestion={suggestion}
                       onlyInBundles={exclusive.marked.has(card.name) || exclusive.always.has(card.name)} known={known}
                       bundleNames={[...names].sort()} onOpenCard={onOpenCard} onChanged={onChanged} />
      )}
      {lists.map((l) => {
        const mine = changedFirst(bundles.filter((b) => b.starter === l.starter));
        const newOnes = drafts.list.filter((d) => d.starter === l.starter);
        return (
          <section key={l.title} className="workshop-list-section">
            <h3 className="workshop-section">
              {l.title} <span className="muted small">{mine.length}</span>
              {l.starter && <InfoTip>Exactly {STARTER_CARDS} Main Deck cards (Extra Deck cards come free), offered only as one of the 3 choices at the start of a draft, with a strategy so the 3 are different plans.</InfoTip>}
            </h3>
            <div className="workshop-bundles">
              {mine.length === 0 && newOnes.length === 0 && <p className="muted small">{l.none}</p>}
              {mine.map((b) => (
                <BundleEditor key={editorKey(b)} set={set} bundle={b} known={known} names={names} exclusive={exclusive} strategies={strategies} current={card.name}
                              onOpenCard={onOpenCard} onSaved={onChanged} onGone={onChanged} onRated={onChanged} />
              ))}
              {newOnes.map((d) => (
                <BundleEditor key={`new-${d.id}`} set={set} bundle={null} seed={card.name} seedStarter={d.starter} known={known} names={names} exclusive={exclusive}
                              strategies={strategies} current={card.name} onOpenCard={onOpenCard}
                              onSaved={() => { dropDraft(d.id); onChanged(); }} onGone={() => dropDraft(d.id)} onRated={onChanged} />
              ))}
            </div>
            <div className="form-actions start"><button onClick={() => addDraft(l.starter)} disabled={card.undraftable}>{l.add}</button></div>
          </section>
        );
      })}
    </>
  );
}

function toDef(b: WorkshopBundle): WorkshopBundleDef {
  return { name: b.name, why: b.why, cards: b.cards.map((c) => c.name), exclusive: b.exclusive, starter: b.starter, strategy: b.strategy,
    lockedUntil: b.lockedUntil ?? null };
}

/** The card's name for a new bundle, numbered when it's taken ("Armed Dragon LV7 2"). */
function freeName(card: string, names: Set<string>): string {
  if (!names.has(card)) return card;
  let n = 2;
  while (names.has(`${card} ${n}`)) n++;
  return `${card} ${n}`;
}

const EXTRA_DECK = "Extra Deck";

function problemsOf(d: WorkshopBundleDef, names: Set<string>, original: string | null, known: Map<string, WorkshopCard>): string[] {
  const out: string[] = [];
  const main = d.cards.filter((n) => known.get(n)?.kind !== EXTRA_DECK).length;
  if (!d.name.trim()) out.push("It needs a name.");
  else if (d.name.trim() !== original && names.has(d.name.trim())) out.push(`There's already a bundle called "${d.name.trim()}".`);
  // Players read the why on every offer (YGO-71); the committed file is tested for one, so ask for it here rather than at export.
  if (!d.why.trim()) out.push(d.starter ? "It needs a why: what the deck does and what to look for later in the draft."
    : "It needs a why: one line on what the cards do together.");
  if (d.cards.length < MIN_CARDS) out.push(`It needs at least ${MIN_CARDS} cards (has ${d.cards.length}).`);
  if (main > MAX_CARDS) out.push(`It holds at most ${MAX_CARDS} Main Deck cards (has ${main}); Extra Deck cards don't count.`);
  if (d.cards.length - main > EXTRA_DECK_MAX) out.push(`It holds at most ${EXTRA_DECK_MAX} Extra Deck cards.`);
  if (d.cards.length > 0 && main === 0) out.push("It needs a Main Deck card: Extra Deck cards come free with one.");
  if (d.starter) {
    if (main !== STARTER_CARDS) out.push(`A starter bundle has exactly ${STARTER_CARDS} Main Deck cards (has ${main}).`);
    if (!d.strategy?.trim()) out.push("A starter bundle needs a strategy.");
    if (d.lockedUntil) out.push("A starter bundle can't be locked: nothing is held yet when it's offered.");
  }
  if (d.lockedUntil && !hasCondition(d.lockedUntil)) out.push("Locked until: add a card, a bundle or an archetype, or untick it.");
  return out;
}

/**
 * One bundle, edited in place: name, why, cards, its tier, and save / revert / delete. {@code bundle}
 * null is a new one starting with {@code seed}; {@code current} is the card whose page it's on (its
 * name isn't a link there).
 */
function BundleEditor({ set, bundle, seed, seedStarter, known, names, exclusive, strategies, current, onOpenCard, onSaved, onGone, onRated }: {
  set: string; bundle: WorkshopBundle | null; seed?: string; seedStarter?: boolean; known: Map<string, WorkshopCard>; names: Set<string>;
  exclusive: Exclusive;
  strategies: string[]; current?: string;
  onOpenCard: (name: string) => void; onSaved: (name: string) => void; onGone: () => void; onRated: () => void;
}) {
  const base = `/admin/bundle-workshop/${encodeURIComponent(set)}`;
  const toast = useToast();
  const confirm = useConfirm();
  const saved = bundle ? toDef(bundle) : null;
  const [draft, setDraft] = useState<WorkshopBundleDef>(saved ?? {
    name: seed ? freeName(seed, names) : "", why: "", cards: seed ? [seed] : [], exclusive: [], starter: !!seedStarter, strategy: null,
    lockedUntil: null,
  });
  const [busy, setBusy] = useState(false);
  const [cards, setCards] = useState(known);
  const learn = (c: WorkshopCard) => setCards((m) => (m.has(c.name) ? m : new Map(m).set(c.name, c)));

  // The card-wide "only in bundles" flag isn't part of the bundle's own edits (it changes at once, everywhere).
  const strip = (d: WorkshopBundleDef | null) => (d ? { ...d, exclusive: [] } : null);
  const dirty = JSON.stringify(strip(draft)) !== JSON.stringify(strip(saved));
  const max = MAX_CARDS;
  const extraCount = draft.cards.filter((n) => cards.get(n)?.kind === EXTRA_DECK).length;
  const mainCount = draft.cards.length - extraCount;
  const listId = `strategies-${set}`;
  const problems = problemsOf(draft, names, bundle?.name ?? null, cards);
  // A card already in a saved bundle changes everywhere at once; one only in this unsaved bundle is marked when it's saved.
  const isExclusive = (n: string) => exclusive.always.has(n) || exclusive.marked.has(n)
    || (!exclusive.saved.has(n) && draft.exclusive.includes(n));
  const toggleExclusive = (n: string) => {
    if (exclusive.saved.has(n)) void exclusive.set(n, !isExclusive(n));
    else setDraft({ ...draft, exclusive: draft.exclusive.includes(n) ? draft.exclusive.filter((x) => x !== n) : [...draft.exclusive, n] });
  };

  if (bundle?.grouped) {
    return (
      <div className="panel workshop-bundle">
        <h4>{bundle.name}</h4>
        <p className="muted small">Grouped with other bundles in the YAML, so it's edited there: {bundle.cards.map((c) => c.name).join(" + ")}.</p>
      </div>
    );
  }

  const save = async () => {
    setBusy(true);
    try {
      const body = { ...draft, name: draft.name.trim(), exclusive: draft.exclusive.filter((n) => draft.cards.includes(n)),
        strategy: draft.starter ? draft.strategy?.trim() || null : null };
      const res = await apiPut<WorkshopBundle>(`${base}/bundles`, { previous: bundle?.name ?? null, bundle: body });
      toast(`Saved ${res.name}`, "good");
      onSaved(res.name);
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  };
  const remove = async () => {
    if (!bundle) return onGone();
    if (!(await confirm({
      title: `Delete ${bundle.name}?`,
      message: bundle.inFile ? "It's removed from the bundles file when you next export (Revert brings it back until then)." : "It hasn't been exported, so it's gone for good.",
      confirmLabel: "Delete bundle", danger: true,
    }))) return;
    try {
      await apiDelete(`${base}/bundles?name=${encodeURIComponent(bundle.name)}`);
      toast(`Deleted ${bundle.name}`, "good");
      onGone();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const revert = async () => {
    if (!bundle) return;
    try {
      await apiPost(`${base}/bundles/revert?name=${encodeURIComponent(bundle.name)}`);
      toast(`${bundle.name} is back to the file's`, "good");
      onSaved(bundle.name);
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const rate = async (tier: number | null) => {
    if (!bundle) return;
    try {
      await apiPut(`${base}/ratings`, { bundle: bundle.name, tier });
      onRated();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  return (
    <div className={`panel workshop-bundle${tierClass(bundle && !dirty ? bundle.rating.tier : null)}`}>
      <div className="workshop-bundle-head">
        <input className="bundle-name" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} maxLength={80}
               placeholder="Bundle name" aria-label="Bundle name" />
        {!bundle && <span className="pill accent">Not saved</span>}
        {bundle && bundle.source !== "FILE" && <span className="pill accent">{bundle.source === "NEW" ? "New" : "Edited"}</span>}
      </div>
      <input className="bundle-why" value={draft.why} onChange={(e) => setDraft({ ...draft, why: e.target.value })}
             placeholder="Why, shown to players (e.g. Each one destroyed brings out the others from the Deck.)" aria-label="Why" />
      <div className="bundle-starter">
        <label className="check small">
          <input type="checkbox" checked={draft.starter} onChange={(e) => setDraft({ ...draft, starter: e.target.checked })} /> Starter bundle only
          <InfoTip>Offered only as one of the 3 choices at the start of a draft (exactly {STARTER_CARDS} Main Deck cards, plus any Extra Deck cards free), never mid-draft.</InfoTip>
        </label>
        {draft.starter && (
          <>
            {/* A text box with suggestions (datalist): pick a strategy already in use, or type a new one. */}
            <input className="bundle-strategy" list={listId} value={draft.strategy ?? ""} placeholder="Strategy (e.g. Archetype, or Other)"
                   aria-label="Strategy" onChange={(e) => setDraft({ ...draft, strategy: e.target.value || null })} />
            <datalist id={listId}>{strategies.map((st) => <option key={st} value={st} />)}</datalist>
          </>
        )}
      </div>
      {!draft.starter && (
        <div className="bundle-lock">
          <label className="check small">
            <input type="checkbox" checked={!!draft.lockedUntil}
                   onChange={(e) => setDraft({ ...draft, lockedUntil: e.target.checked ? { cards: [], bundles: [], archetype: null, atLeast: null, monsters: null, monstersAtLeast: null } : null })} />
            Locked until the deck has…
            <InfoTip>Not offered mid-draft until the deck being drafted meets any one of these (Exodia Necross + Contract with Exodia once you have an Exodia piece). Offered cards that would unlock it say so.</InfoTip>
          </label>
          {draft.lockedUntil && (
            <ConditionEditor set={set} value={draft.lockedUntil} onChange={(c) => setDraft({ ...draft, lockedUntil: c })}
                             known={cards} learn={learn} bundleNames={[...names].filter((n) => n !== bundle?.name).sort()} />
          )}
        </div>
      )}
      <CardList cards={draft.cards} known={cards} isExclusive={isExclusive} always={exclusive.always} current={current} onOpenCard={dirty ? undefined : onOpenCard}
                max={max} onToggleExclusive={toggleExclusive} onChange={(list) => setDraft({ ...draft, cards: list })} />
      <div className="muted small variant-count">
        {draft.starter ? <>{mainCount} of {STARTER_CARDS} Main Deck cards</> : <>{mainCount} Main Deck {mainCount === 1 ? "card" : "cards"} ({mainCount} {mainCount === 1 ? "pick" : "picks"})</>}
        {extraCount > 0 && <> · {extraCount} Extra Deck, free</>}
        {mainCount >= max && ` · ${max} Main Deck cards is the most a bundle holds (Extra Deck cards can still be added)`}
      </div>
      {<CardSearch set={set} onPick={(c) => { learn(c); setDraft({ ...draft, cards: [...draft.cards, c.name] }); }} />}
      {bundle && !dirty ? (
        <div className="workshop-rating">
          <TierButtons tier={bundle.rating.tier} reviewed={bundle.rating.reviewed} onRate={(t) => void rate(t)} />
          <span className="muted small">
            Cards' average {bundle.rating.seed.toFixed(1)}
            {bundle.rating.stored && <> · <button className="link small" onClick={() => void rate(null)}>clear rating</button></>}
          </span>
        </div>
      ) : <p className="muted small">{bundle ? "Save to rate it." : "Save the bundle to rate it."}</p>}
      {bundle && !dirty && bundle.problems.length > 0 && <ul className="workshop-problems">{bundle.problems.map((p) => <li key={p}>{p}</li>)}</ul>}
      {dirty && problems.length > 0 && <ul className="workshop-problems">{problems.map((p) => <li key={p}>{p}</li>)}</ul>}
      <div className="form-actions">
        <button className="ghost danger-text sm" onClick={() => void remove()}>{bundle ? "Delete" : "Discard"}</button>
        {bundle?.source === "EDITED" && <button className="ghost sm" onClick={() => void revert()} disabled={busy}>Revert to the file's</button>}
        {bundle && dirty && <button className="ghost sm" onClick={() => setDraft(saved!)}>Undo changes</button>}
        <button className="primary sm" disabled={busy || problems.length > 0 || !dirty} onClick={() => void save()}>Save</button>
      </div>
    </div>
  );
}

/** A bundle's cards, one row per card with copies, "only in bundles" and remove; names open the card's page. */
function CardList({ cards, known, isExclusive, always, current, onOpenCard, max, onToggleExclusive, onChange }: {
  cards: string[]; known: Map<string, WorkshopCard>; isExclusive: (name: string) => boolean; always: Set<string>; current?: string; onOpenCard?: (name: string) => void; max: number;
  onToggleExclusive: (name: string) => void; onChange: (cards: string[]) => void;
}) {
  const names = cards.filter((n, i) => cards.indexOf(n) === i);
  if (names.length === 0) return <p className="muted small">No cards yet. Search below to add some.</p>;
  const copies = (n: string) => cards.filter((x) => x === n).length;
  // The limit counts Main Deck cards; Extra Deck cards are extras up to the Extra Deck's own limit (YGO-65).
  const extra = (n: string) => known.get(n)?.kind === EXTRA_DECK;
  const full = (n: string) => extra(n) ? cards.filter(extra).length >= EXTRA_DECK_MAX : cards.filter((x) => !extra(x)).length >= max;
  const add = (n: string) => { const i = cards.lastIndexOf(n); onChange([...cards.slice(0, i + 1), n, ...cards.slice(i + 1)]); };
  const less = (n: string) => { const i = cards.lastIndexOf(n); onChange(cards.filter((_, j) => j !== i)); };
  return (
    <ul className="workshop-cards">
      {names.map((n) => {
        const c = known.get(n);
        return (
          <li key={n}>
            <span className={`tier-dot${tierClass(c?.tier)}`} />
            <span className="workshop-name">
              {onOpenCard && n !== current
                ? <button className="link card-link" onClick={() => onOpenCard(n)} title={`Open ${n}'s page`}><Previewed id={c?.cardId}>{n}</Previewed></button>
                : <Previewed id={c?.cardId}>{n}</Previewed>}
            </span>
            <span className="muted small">{c?.kind === EXTRA_DECK ? "Extra Deck · free" : c?.kind ?? ""}</span>
            <span className="copies">
              <button className="ghost sm" onClick={() => less(n)} aria-label={`One fewer ${n}`}>−</button>
              <span className="small">×{copies(n)}</span>
              <button className="ghost sm" onClick={() => add(n)} disabled={full(n)} aria-label={`One more ${n}`}
                      title={full(n) ? (extra(n) ? `At most ${EXTRA_DECK_MAX} Extra Deck cards` : `At most ${max} Main Deck cards here`) : undefined}>+</button>
            </span>
            <label className="check small" title={always.has(n) ? "Ritual cards only ever come in bundles"
              : "Never offered on its own while bundles are on. It's the card's setting: it changes in every bundle holding it."}>
              <input type="checkbox" checked={isExclusive(n)} disabled={always.has(n)} onChange={() => onToggleExclusive(n)} /> Only in bundles
            </label>
          </li>
        );
      })}
    </ul>
  );
}

// ---- Unlock rules (YGO-54) ---------------------------------------------------------------------

const emptyRule = (card: string): UnlockRule => ({ card, tier: null, cards: [], bundles: [], archetype: null, atLeast: null, monsters: null, monstersAtLeast: null });

/**
 * A card's unlock rule, on its page: its state before the rule, and the rule (any one condition unlocks it),
 * edited in place. With no rule, a suggested one (from its text) can be taken as a start, or dismissed.
 */
function UnlockSection({ set, card, rule, suggestion, onlyInBundles, known, bundleNames, onOpenCard, onChanged }: {
  set: string; card: WorkshopCard; rule: WorkshopRule | null; suggestion: WorkshopSuggestion | null; onlyInBundles: boolean;
  known: Map<string, WorkshopCard>; bundleNames: string[]; onOpenCard: (name: string) => void; onChanged: () => void;
}) {
  const base = `/admin/bundle-workshop/${encodeURIComponent(set)}`;
  const toast = useToast();
  const confirm = useConfirm();
  const saved = rule?.rule ?? null;
  const [draft, setDraft] = useState<UnlockRule | null>(saved);
  const [busy, setBusy] = useState(false);
  const [cards, setCards] = useState(known);
  const start = card.locked ? "Locked" : onlyInBundles ? "Only in bundles" : `Tier ${card.tier ?? "unrated"}`;
  const offeredAtTier = !card.locked && !onlyInBundles;
  const dirty = JSON.stringify(draft) !== JSON.stringify(saved);

  const problems: string[] = [];
  if (draft) {
    if (!hasCondition(draft)) problems.push("It needs a condition: a card, a bundle, an archetype or a kind of monster.");
    if (offeredAtTier && (draft.tier === null || (card.tier !== null && draft.tier <= card.tier))) {
      problems.push(`It's offered at tier ${card.tier}: lock it, or unlock it to a higher tier.`);
    }
  }

  const save = async () => {
    if (!draft) return;
    setBusy(true);
    try {
      await apiPut(`${base}/unlocks`, { ...draft, archetype: draft.archetype?.trim() || null });
      toast(`Saved ${card.name}'s unlock rule`, "good");
      onChanged();
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  };
  const remove = async () => {
    if (!rule) return setDraft(null);
    if (!(await confirm({
      title: `Delete ${card.name}'s unlock rule?`,
      message: rule.inFile ? "It's removed from the rules file when you next export." : "It hasn't been exported, so it's gone for good.",
      confirmLabel: "Delete rule", danger: true,
    }))) return;
    try {
      await apiDelete(`${base}/unlocks?card=${encodeURIComponent(card.name)}`);
      onChanged();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const revert = async () => {
    try {
      await apiPost(`${base}/unlocks/revert?card=${encodeURIComponent(card.name)}`);
      onChanged();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };
  const dismiss = async () => {
    try {
      await apiPut(`${base}/unlocks/dismissed`, { card: card.name, dismissed: true });
      toast(`Dismissed the suggestion for ${card.name}`, "good");
      onChanged();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  return (
    <section className="workshop-list-section">
      <h3 className="workshop-section">
        Unlock rule
        <InfoTip>
          Once the deck being drafted meets any one condition, the card changes for that player: a locked or only-in-bundles card
          is offered on its own (at the tier chosen here, or its own), and a card offered normally moves up to the tier chosen
          here (never down). At most one unlocked card comes per offer. Archetypes count Main Deck monsters whose name contains
          it, copies included; players see their progress once they have one.
        </InfoTip>
      </h3>
      {!draft ? (
        <div className="panel workshop-bundle">
          <p className="muted small">Starts as: <strong>{start}</strong>. No unlock rule.</p>
          {suggestion && <p className="small">Suggested: {describeRule(suggestion.rule)} <span className="muted">({suggestion.why})</span></p>}
          <div className="form-actions start">
            {suggestion ? (
              <>
                <button className="primary sm" onClick={() => setDraft(suggestion.rule)}>Use the suggestion</button>
                <button className="ghost sm" onClick={() => void dismiss()}>Dismiss suggestion</button>
              </>
            ) : <button className="sm" onClick={() => setDraft(emptyRule(card.name))}>Add an unlock rule</button>}
          </div>
        </div>
      ) : (
        <div className="panel workshop-bundle unlock-editor">
          <div className="workshop-bundle-head">
            <span className="muted small">Starts as <strong>{start}</strong>; once unlocked:</span>
            <Select value={draft.tier == null ? "" : String(draft.tier)} ariaLabel="Tier once unlocked"
                    onChange={(v) => setDraft({ ...draft, tier: v ? Number(v) : null })}
                    options={[
                      { value: "", label: offeredAtTier ? "choose a tier" : `own tier (${card.tier ?? "unrated"})` },
                      ...numberOptions([1, 2, 3, 4, 5, 6], (t) => `Tier ${t} ${TIER_SHORT[t]}`),
                    ]} />
            <label className="check small" title="Once the rule is met, the card comes in the next offer of its kind (whatever its tier), until it's been offered once">
              <input type="checkbox" checked={!!draft.guaranteed} onChange={(e) => setDraft({ ...draft, guaranteed: e.target.checked })} /> Guaranteed
            </label>
            {!rule && <span className="pill accent">Not saved</span>}
            {rule && rule.source !== "FILE" && <span className="pill accent">{rule.source === "NEW" ? "New" : "Edited"}</span>}
          </div>
          <div className="small unlock-label">Unlocked by any of:</div>
          <ConditionEditor set={set} value={draft} known={cards} learn={(c) => setCards((m) => new Map(m).set(c.name, c))} self={card.name}
                           bundleNames={bundleNames} onOpenCard={dirty ? undefined : onOpenCard}
                           onChange={(c) => setDraft({ ...draft, ...c })} />
          {rule && !dirty && rule.problems.length > 0 && <ul className="workshop-problems">{rule.problems.map((p) => <li key={p}>{p}</li>)}</ul>}
          {dirty && problems.length > 0 && <ul className="workshop-problems">{problems.map((p) => <li key={p}>{p}</li>)}</ul>}
          <div className="form-actions">
            <button className="ghost danger-text sm" onClick={() => void remove()}>{rule ? "Delete rule" : "Discard"}</button>
            {rule?.source === "EDITED" && <button className="ghost sm" onClick={() => void revert()}>Revert to the file's</button>}
            {rule && dirty && <button className="ghost sm" onClick={() => setDraft(saved)}>Undo changes</button>}
            <button className="primary sm" disabled={busy || problems.length > 0 || !dirty} onClick={() => void save()}>Save</button>
          </div>
        </div>
      )}
    </section>
  );
}

const hasCondition = (c: UnlockCondition) => c.cards.length > 0 || c.bundles.length > 0 || !!c.archetype?.trim() || !!c.monsters;

// What a "monsters" condition can count (YGO-62), as the backend's Unlocks.MonsterKinds has them.
const MONSTER_KINDS = ["Gemini", "Spirit", "Union", "Toon", "Flip", "Tuner", "Ritual", "Fusion"];
const MONSTER_TYPES = ["Aqua", "Beast", "Beast-Warrior", "Dinosaur", "Divine-Beast", "Dragon", "Fairy", "Fiend", "Fish", "Insect", "Machine",
  "Plant", "Psychic", "Pyro", "Reptile", "Rock", "Sea Serpent", "Spellcaster", "Thunder", "Warrior", "Winged Beast", "Zombie"];
const monstersText = (kind: string, n: number) =>
  n === 1 ? `${/^[AEIO]/i.test(kind) || kind === "LV" ? "an" : "a"} ${kind} monster` : `${n} ${kind} monsters`;

/**
 * Conditions, any one of which is enough (YGO-54): cards held, bundles taken, or at least N monsters of an
 * archetype. Shared by a card's unlock rule and a bundle's lock.
 */
function ConditionEditor({ set, value, onChange, known, learn, bundleNames, self, onOpenCard }: {
  set: string; value: UnlockCondition; onChange: (c: UnlockCondition) => void; known: Map<string, WorkshopCard>; learn: (c: WorkshopCard) => void;
  bundleNames: string[]; self?: string; onOpenCard?: (name: string) => void;
}) {
  const without = (list: string[], n: string) => list.filter((x) => x !== n);
  // Every condition field, the YGO-62 ones too: anything left out here would be dropped on save.
  const c: UnlockCondition = { cards: value.cards, bundles: value.bundles, archetype: value.archetype, atLeast: value.atLeast,
    monsters: value.monsters ?? null, monstersAtLeast: value.monstersAtLeast ?? null, differentNames: !!value.differentNames };
  return (
    <>
      <div className="unlock-row">
        <span className="muted small">Cards</span>
        {c.cards.map((n) => (
          <span key={n} className="chip-removable">
            {onOpenCard
              ? <button className="link card-link" onClick={() => onOpenCard(n)} title={`Open ${n}'s page`}><Previewed id={known.get(n)?.cardId}>{n}</Previewed></button>
              : <Previewed id={known.get(n)?.cardId}>{n}</Previewed>}
            <button className="ghost sm" aria-label={`Remove ${n}`} onClick={() => onChange({ ...c, cards: without(c.cards, n) })}>×</button>
          </span>
        ))}
        <CardSearch set={set} onPick={(card) => {
          learn(card);
          if (card.name !== self && !c.cards.includes(card.name)) onChange({ ...c, cards: [...c.cards, card.name] });
        }} />
      </div>
      <div className="unlock-row">
        <span className="muted small">Bundles</span>
        {c.bundles.map((b) => (
          <span key={b} className="chip-removable">{b}
            <button className="ghost sm" aria-label={`Remove ${b}`} onClick={() => onChange({ ...c, bundles: without(c.bundles, b) })}>×</button>
          </span>
        ))}
        <Select value="" ariaLabel="Add a bundle" placeholder="Add a bundle…" onChange={(v) => onChange({ ...c, bundles: [...c.bundles, v] })}
                options={bundleNames.filter((b) => !c.bundles.includes(b)).map((b) => ({ value: b, label: b }))} />
      </div>
      <div className="unlock-row">
        <span className="muted small">Archetype</span>
        <span className="small">at least</span>
        <input type="number" min={1} max={10} className="unlock-count" value={c.atLeast ?? 2} aria-label="How many monsters"
               onChange={(e) => onChange({ ...c, atLeast: Number(e.target.value) || null })} />
        <input value={c.archetype ?? ""} placeholder="e.g. Gladiator Beast" aria-label="Archetype" className="unlock-archetype"
               onChange={(e) => onChange({ ...c, archetype: e.target.value || null, atLeast: e.target.value ? c.atLeast ?? 2 : null })} />
        <span className="small">monsters</span>
        <label className="check small" title="Count each monster's name once, e.g. Rainbow Dragon's 7 different Crystal Beasts">
          <input type="checkbox" checked={!!c.differentNames} disabled={!c.archetype}
                 onChange={(e) => onChange({ ...c, differentNames: e.target.checked })} /> with different names
        </label>
      </div>
      <div className="unlock-row">
        <span className="muted small">Kind of monster</span>
        <span className="small">at least</span>
        <input type="number" min={1} max={10} className="unlock-count" value={c.monstersAtLeast ?? 1} aria-label="How many monsters of the kind"
               onChange={(e) => onChange({ ...c, monstersAtLeast: Number(e.target.value) || null })} />
        <Select value={c.monsters ?? ""} ariaLabel="Kind of monster"
                onChange={(v) => onChange({ ...c, monsters: v || null, monstersAtLeast: v ? c.monstersAtLeast ?? 1 : null })}
                options={[
                  { value: "", label: "none" },
                  ...MONSTER_KINDS.map((k) => ({ value: k, label: k, group: "Kind (either deck)" })),
                  { value: "LV", label: "LV", hint: "a level in the name" },
                  ...MONSTER_TYPES.map((t) => ({ value: t, label: t, group: "Type (Main Deck)" })),
                ]} />
        <span className="small">monsters</span>
      </div>
    </>
  );
}

/** A rule's conditions in a line: "Dark Magician, or 2 Gladiator Beast monsters". */
function describeRule(r: UnlockRule): string {
  const parts = [...r.cards, ...r.bundles.map((b) => `the ${b} bundle`)];
  if (r.archetype) parts.push(`${r.atLeast ?? 2} ${r.differentNames ? "different " : ""}${r.archetype} monsters`);
  if (r.monsters) parts.push(monstersText(r.monsters, r.monstersAtLeast ?? 1));
  return `${parts.join(", or ")}${r.tier ? ` → tier ${r.tier}` : ""}${r.guaranteed ? " (guaranteed)" : ""}`;
}

/** Find a card in the set's pool by name (2 letters or more) and add it. */
function CardSearch({ set, onPick }: { set: string; onPick: (c: WorkshopCard) => void }) {
  const [q, setQ] = useState("");
  const [results, setResults] = useState<WorkshopCard[]>([]);
  const latest = useRef("");
  useEffect(() => {
    const text = q.trim();
    latest.current = text;
    if (text.length < 2) { setResults([]); return; }
    // A short pause so typing doesn't send a request per letter; stale answers are ignored.
    const t = setTimeout(() => {
      apiGet<WorkshopCard[]>(`/admin/bundle-workshop/${encodeURIComponent(set)}/cards?q=${encodeURIComponent(text)}`)
        .then((r) => { if (latest.current === text) setResults(r); })
        .catch(() => setResults([]));
    }, 200);
    return () => clearTimeout(t);
  }, [q, set]);
  return (
    <div className="card-search">
      <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Add a card…" aria-label="Add a card" />
      {results.length > 0 && (
        <ul className="card-search-results">
          {results.map((c) => (
            <li key={c.name}>
              <button className="link" disabled={c.undraftable} title={c.undraftable ? "Undraftable: it can't go in a bundle" : undefined}
                      onClick={() => { onPick(c); setQ(""); setResults([]); }}>
                <span className={`tier-dot${tierClass(c.tier)}`} /> <Previewed id={c.cardId}>{c.name}</Previewed> <span className="muted small">{c.kind}</span>
                {c.undraftable && <span className="bad small">undraftable</span>}
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
