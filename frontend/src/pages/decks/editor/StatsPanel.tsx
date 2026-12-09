import { useEffect, useMemo, useState } from "react";
import type { DeckCard, DeckEntry } from "../../../api/decks";
import CardImage from "../../../components/CardImage";
import DeckBreakdown from "../../gauntlet/DeckBreakdown";
import CombosTab from "./CombosTab";
import { kind, sectionTotal, type DeckList } from "./deckState";
import {
  cardsByCopies, chanceOfAtLeastOne, copiesOf, kindCounts, levelCurve, monsterKind, percent, shuffled, tally, type Count,
} from "./stats";

// The Stats panel under the deck (YGO-134): what's in the deck (kinds, Level curve, Types and Attributes), a test hand,
// the odds of opening with a card, and your combos' odds (YGO-135, CombosTab). Everything reads the list on screen (the variant's, on a variant's tab), so it
// follows each edit. The open tab is remembered like the editor's other layout choices.

type Tab = "breakdown" | "hand" | "odds" | "combos";
const TAB_KEY = "deckEditor.statsTab";
const storedTab = (): Tab | null => {
  try {
    const t = localStorage.getItem(TAB_KEY);
    return t === "breakdown" || t === "hand" || t === "odds" || t === "combos" ? t : null;
  } catch { return null; }
};

export default function StatsPanel({ deckId, list, onShow }: { deckId: string; list: DeckList; onShow: (card: DeckCard, passcode: number, open: boolean) => void }) {
  const [tab, setTab] = useState<Tab | null>(storedTab);   // null: folded
  const choose = (t: Tab | null) => {
    setTab(t);
    try { if (t) localStorage.setItem(TAB_KEY, t); else localStorage.removeItem(TAB_KEY); } catch { /* private mode */ }
  };
  const tabs: [Tab, string][] = [["breakdown", "Breakdown"], ["hand", "Test hand"], ["odds", "Opening odds"], ["combos", "Combos"]];

  return (
    <section className="panel editor-stats" aria-label="Deck stats">
      <div className="stats-head">
        <h3>Stats</h3>
        <nav className="tabs small" aria-label="Stats">
          {tabs.map(([t, label]) => (
            <button key={t} type="button" className={tab === t ? "active" : ""} aria-pressed={tab === t} onClick={() => choose(tab === t ? null : t)}>{label}</button>
          ))}
        </nav>
        {tab && <button type="button" className="ghost sm stats-fold" onClick={() => choose(null)} title="Fold the stats away">Hide</button>}
      </div>
      {tab === "breakdown" && <Breakdown list={list} />}
      {tab === "hand" && <TestHand main={list.main} onShow={onShow} />}
      {tab === "odds" && <Odds main={list.main} onShow={onShow} />}
      {tab === "combos" && <CombosTab deckId={deckId} main={list.main} onShow={onShow} />}
    </section>
  );
}

// ---- Breakdown ------------------------------------------------------------------------------------------------------

const line = (counts: Count[]) => counts.map(([label, n]) => `${n} ${label}`).join(" · ");

function Breakdown({ list }: { list: DeckList }) {
  const main = kindCounts(list.main);
  const curve = levelCurve(list.main);
  const extra = tally(list.extra, monsterKind);
  const side = sectionTotal(list.side);
  const monsters = list.main.filter((e) => kind(e.card) === 0).flatMap((e) => Array.from({ length: e.copies }, () => e.card));
  const top = Math.max(1, ...curve.levels.map((l) => l.n));

  if (sectionTotal(list.main) + sectionTotal(list.extra) === 0) return <p className="muted small">Add cards to see what the deck is made of.</p>;
  return (
    <div className="stats-breakdown">
      <dl className="stats-kinds">
        <dt>Monsters <strong>{main.monsters}</strong></dt><dd className="muted">{line(main.monsterKinds) || "none"}</dd>
        <dt>Spells <strong>{main.spells}</strong></dt><dd className="muted">{line(main.spellKinds) || "none"}</dd>
        <dt>Traps <strong>{main.traps}</strong></dt><dd className="muted">{line(main.trapKinds) || "none"}</dd>
        {extra.length > 0 && <><dt>Extra Deck <strong>{sectionTotal(list.extra)}</strong></dt><dd className="muted">{line(extra)}</dd></>}
        {side > 0 && <><dt>Side Deck <strong>{side}</strong></dt><dd className="muted">not counted in these stats</dd></>}
      </dl>
      {curve.levels.length > 0 && (
        <figure className="level-curve">
          <figcaption>Main Deck monsters by Level</figcaption>
          <ol aria-label="Monsters per Level">
            {curve.levels.map((l) => (
              <li key={l.level} title={`Level ${l.level}: ${l.n} monster${l.n === 1 ? "" : "s"}`} className={l.level >= 7 ? "two" : l.level >= 5 ? "one" : undefined}>
                <span className="level-curve-n">{l.n || ""}</span>
                <span className="level-curve-bar" style={{ height: `${(l.n / top) * 100}%` }} />
                <span className="level-curve-level">{l.level}</span>
              </li>
            ))}
          </ol>
          <p className="muted small">
            No Tribute (Level 4 or lower): <strong>{curve.noTribute}</strong> · One Tribute (5-6): <strong>{curve.oneTribute}</strong> · Two (7+): <strong>{curve.twoTributes}</strong>
          </p>
        </figure>
      )}
      {monsters.length > 0 && <DeckBreakdown monsters={monsters} />}
    </div>
  );
}

// ---- Test hand ------------------------------------------------------------------------------------------------------

const HAND_KEY = "deckEditor.handSize";

function TestHand({ main, onShow }: { main: DeckEntry[]; onShow: (card: DeckCard, passcode: number, open: boolean) => void }) {
  const [size, setSize] = useState<5 | 6>(() => { try { return localStorage.getItem(HAND_KEY) === "6" ? 6 : 5; } catch { return 5; } });
  const [order, setOrder] = useState<DeckEntry[]>([]);
  const [drawn, setDrawn] = useState(0);
  // A new hand whenever the Main Deck changes: an old one could hold a card that's no longer in it.
  const signature = main.map((e) => `${e.card.cardId}:${e.passcode}x${e.copies}`).join(",");
  const deal = (n: number) => { setOrder(shuffled(copiesOf(main))); setDrawn(n); };
  useEffect(() => { deal(size); }, [signature]);   // eslint-disable-line react-hooks/exhaustive-deps
  const total = order.length;
  if (total === 0) return <p className="muted small">Add cards to the Main Deck to draw a test hand.</p>;
  const hand = order.slice(0, Math.min(drawn, total));
  const pickSize = (n: 5 | 6) => {
    setSize(n);
    try { localStorage.setItem(HAND_KEY, String(n)); } catch { /* private mode */ }
    deal(n);
  };

  return (
    <div className="test-hand">
      <div className="test-hand-controls">
        <span className="layout-toggle" role="group" aria-label="Opening hand">
          <button type="button" className={size === 5 ? "on" : ""} aria-pressed={size === 5} onClick={() => pickSize(5)} title="Going first">5 cards</button>
          <button type="button" className={size === 6 ? "on" : ""} aria-pressed={size === 6} onClick={() => pickSize(6)} title="Going second (5 and your first draw)">6 cards</button>
        </span>
        <button type="button" className="sm" onClick={() => deal(size)}>New hand</button>
        <button type="button" className="sm" disabled={drawn >= total} onClick={() => setDrawn((d) => d + 1)}>Draw a card</button>
        <span className="muted small">{total - hand.length} left in the deck</span>
      </div>
      <ul className="test-hand-cards">
        {hand.map((e, i) => (
          <li key={i} className={i >= size ? "drew" : undefined}>
            <button type="button" className="editor-card" onMouseEnter={() => onShow(e.card, e.passcode, false)} onClick={() => onShow(e.card, e.passcode, true)}
                    aria-label={`${e.card.name}${i >= size ? " (drawn)" : ""}`}>
              <CardImage passcode={e.passcode} size="small" alt="" />
            </button>
            <span className="deck-card-name" title={e.card.name}>{i >= size ? `Draw ${i - size + 1}: ` : ""}{e.card.name}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

// ---- Opening odds ---------------------------------------------------------------------------------------------------

const SEEN = [5, 6, 7, 8, 9, 10];
const seenLabel = (n: number) => n === 5 ? "5 (opening hand, going first)" : n === 6 ? "6 (going second, or after one draw)" : `${n} (after ${n - 5} draws)`;

function Odds({ main, onShow }: { main: DeckEntry[]; onShow: (card: DeckCard, passcode: number, open: boolean) => void }) {
  const [seen, setSeen] = useState(5);
  const [ticked, setTicked] = useState<Set<number>>(new Set());
  const rows = useMemo(() => cardsByCopies(main), [main]);
  const deck = sectionTotal(main);
  if (deck === 0) return <p className="muted small">Add cards to the Main Deck to see the odds of drawing them.</p>;
  const chosen = rows.filter((r) => ticked.has(r.card.cardId));
  const chosenCopies = chosen.reduce((s, r) => s + r.copies, 0);
  const toggle = (id: number) => setTicked((t) => { const n = new Set(t); if (n.has(id)) n.delete(id); else n.add(id); return n; });

  return (
    <div className="odds">
      <p className="small odds-head">
        <label>Chance of at least one in the first{" "}
          <select value={seen} onChange={(e) => setSeen(Number(e.target.value))}>
            {SEEN.map((n) => <option key={n} value={n}>{seenLabel(n)}</option>)}
          </select>
        </label>{" "}
        <span className="muted">cards of {deck}</span>
      </p>
      {chosen.length > 1 && (
        <p className="odds-any">
          At least one of the {chosen.length} ticked ({chosenCopies} cards): <strong>{percent(chanceOfAtLeastOne(deck, chosenCopies, seen))}</strong>
          <button type="button" className="link small" onClick={() => setTicked(new Set())}>Clear</button>
        </p>
      )}
      {chosen.length <= 1 && <p className="muted small">Tick several cards (say, every starter) for the chance of opening with any of them.</p>}
      <table className="odds-table small">
        <thead><tr><th aria-label="Tick" /><th>Card</th><th className="num">Copies</th><th className="num">Chance</th></tr></thead>
        <tbody>
          {rows.map((r) => {
            const p = chanceOfAtLeastOne(deck, r.copies, seen);
            return (
              <tr key={r.card.cardId} className={ticked.has(r.card.cardId) ? "on" : undefined} onMouseEnter={() => onShow(r.card, r.passcode, false)}>
                <td><input type="checkbox" checked={ticked.has(r.card.cardId)} onChange={() => toggle(r.card.cardId)} aria-label={`Count ${r.card.name}`} /></td>
                <td><button type="button" className="link" onClick={() => onShow(r.card, r.passcode, true)}>{r.card.name}</button></td>
                <td className="num">{r.copies}</td>
                <td className="num"><span className="odds-chance"><span className="odds-track" aria-hidden><span className="odds-fill" style={{ width: `${p * 100}%` }} /></span>{percent(p)}</span></td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
