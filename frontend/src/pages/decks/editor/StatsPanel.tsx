import { useMemo, useState } from "react";
import type { DeckCard, DeckEntry } from "../../../api/decks";
import DeckBreakdown from "../../gauntlet/DeckBreakdown";
import CombosTab from "./CombosTab";
import { kind, sectionTotal, type DeckList } from "./deckState";
import {
  cardsByCopies, chanceOfAtLeastOne, kindCounts, levelCurve, monsterKind, percent, tally, type Count,
} from "./stats";
import Select from "../../../components/Select";
import { numberOptions } from "../../../components/selectOptions";
import { seenLabel, useSeen } from "./useSeen";

// The Stats panel under the deck (YGO-134): what's in the deck (kinds, Level curve, Types and Attributes),
// the odds of opening with a card, and your combos' odds (YGO-135, CombosTab). Everything reads the list on screen (the variant's, on a variant's tab), so it
// follows each edit. The open tab is remembered like the editor's other layout choices. (The Test hand tab went in YGO-138:
// hand-test duels, YGO-137, do it with the real game.)

type Tab = "breakdown" | "odds" | "combos";
const TAB_KEY = "deckEditor.statsTab";
const storedTab = (): Tab | null => {
  try {
    const t = localStorage.getItem(TAB_KEY);
    return t === "breakdown" || t === "odds" || t === "combos" ? t : null;
  } catch { return null; }
};

/**
 * `inPanel` (YGO-258): the Stats tab of the editor's right-hand panel, where it's never folded and the panel's tabs
 * stand for its heading. Otherwise (a narrower window, or that panel folded away) it sits under the deck.
 */
export default function StatsPanel({ deckId, list, readOnly = false, inPanel = false, onShow }: {
  deckId: string; list: DeckList; readOnly?: boolean; inPanel?: boolean; onShow: (card: DeckCard, passcode: number, open: boolean) => void;
}) {
  const [stored, setTab] = useState<Tab | null>(storedTab);   // null: folded
  const tab = inPanel ? stored ?? "breakdown" : stored;
  const choose = (t: Tab | null) => {
    setTab(t);
    try { if (t) localStorage.setItem(TAB_KEY, t); else localStorage.removeItem(TAB_KEY); } catch { /* private mode */ }
  };
  const tabs: [Tab, string][] = [["breakdown", "Breakdown"], ["odds", inPanel ? "Odds" : "Opening odds"], ["combos", "Combos"]];

  return (
    <section className={inPanel ? "editor-stats in-panel" : "panel editor-stats"} aria-label="Deck stats">
      <div className="stats-head">
        {!inPanel && <h3>Stats</h3>}
        <nav className="tabs small" aria-label="Stats">
          {tabs.map(([t, label]) => (
            <button key={t} type="button" className={tab === t ? "active" : ""} aria-pressed={tab === t} onClick={() => choose(tab === t && !inPanel ? null : t)}>{label}</button>
          ))}
        </nav>
        {tab && !inPanel && <button type="button" className="ghost sm stats-fold" onClick={() => choose(null)} title="Fold the stats away">Hide</button>}
      </div>
      {tab === "breakdown" && <Breakdown list={list} />}
      {tab === "odds" && <Odds main={list.main} onShow={onShow} />}
      {tab === "combos" && <CombosTab deckId={deckId} main={list.main} readOnly={readOnly} compact={inPanel || window.matchMedia("(max-width: 760px)").matches} onShow={onShow} />}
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

// ---- Opening odds ---------------------------------------------------------------------------------------------------

const SEEN = [5, 6, 7, 8, 9, 10];

function Odds({ main, onShow }: { main: DeckEntry[]; onShow: (card: DeckCard, passcode: number, open: boolean) => void }) {
  const [seen, setSeen] = useSeen();   // shared with the Combos tab (YGO-258)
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
          <Select className="compact sm" value={String(seen)} onChange={(v) => setSeen(Number(v))} options={numberOptions(SEEN, seenLabel)} />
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
        <thead><tr><th aria-label="Tick" /><th>Card</th><th className="num" title="Copies">#</th><th className="num">Chance</th></tr></thead>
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
