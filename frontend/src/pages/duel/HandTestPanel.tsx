import { useEffect, useState } from "react";
import { duelApi, type HandTestView } from "../../api/duel";
import CardImage from "../../components/CardImage";

// The duel page's Hand test tab (YGO-137): your opening hand's slots, filled from the deck's Main Deck, and going first
// (5 cards) or second (6). Deal starts the duel again with that hand; empty slots are drawn at random. The settings stay
// with the duel, so the top bar's New hand deals them again.

export default function HandTestPanel({ duelId, dealing, onDeal }: {
  duelId: string;
  dealing: boolean;
  onDeal: (hand: number[], second: boolean) => void;
}) {
  const [view, setView] = useState<HandTestView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [chosen, setChosen] = useState<number[]>([]);
  const [second, setSecond] = useState(false);
  useEffect(() => {
    let live = true;
    duelApi.handTest(duelId).then((v) => {
      if (!live) return;
      setView(v);
      setChosen(v.hand);
      setSecond(v.second);
    }, (e: Error) => live && setError(e.message));
    return () => { live = false; };
  }, [duelId]);

  if (error) return <p className="bad small">Couldn't load the hand test ({error}).</p>;
  if (!view) return <p className="muted small">Loading…</p>;
  const size = second ? 6 : 5;
  const byId = new Map(view.cards.map((c) => [c.cardId, c]));
  const used = (id: number) => chosen.filter((x) => x === id).length;
  const kept = chosen.slice(0, size);   // going first after choosing 6 drops the last
  const changed = JSON.stringify(kept) !== JSON.stringify(view.hand) || second !== view.second;

  return (
    <div className="hand-test-panel">
      <p className="muted small">
        Fill the slots from your deck and deal: empty slots are drawn at random. New hand, at the top, deals these settings again.
      </p>
      <span className="layout-toggle" role="group" aria-label="Turn order">
        <button type="button" className={second ? "" : "on"} aria-pressed={!second} onClick={() => setSecond(false)}>Going first · 5</button>
        <button type="button" className={second ? "on" : ""} aria-pressed={second} onClick={() => setSecond(true)}
                title="6 cards on turn 1 (no attacks on turn 1, as the engine counts it as the first turn)">Going second · 6</button>
      </span>
      <div className="hand-test-chosen" aria-label="Your opening hand">
        {Array.from({ length: size }, (_, i) => {
          const c = kept[i] !== undefined ? byId.get(kept[i]) : undefined;
          return c ? (
            <button key={i} type="button" className="hand-test-slot filled" title={`${c.name}: click to empty the slot`}
                    aria-label={`Take ${c.name} out of the hand`}
                    onClick={() => setChosen((x) => x.filter((_, j) => j !== i))}>
              <CardImage passcode={c.passcode} size="small" alt="" />
            </button>
          ) : <span key={i} className="hand-test-slot" title="Drawn at random">?</span>;
        })}
      </div>
      <div className="hand-test-deal">
        <button type="button" className="primary sm" disabled={dealing} onClick={() => onDeal(kept, second)}>
          {dealing ? "Dealing…" : kept.length ? "Deal this hand" : "Deal a random hand"}
        </button>
        {kept.length > 0 && <button type="button" className="ghost sm" onClick={() => setChosen([])}>Empty the slots</button>}
        {!changed && <span className="muted small">As dealt now</span>}
      </div>
      <ul className="hand-test-cards" aria-label={`${view.deck}: Main Deck`}>
        {view.cards.map((c) => {
          const n = used(c.cardId);
          const full = n >= c.copies || kept.length >= size;
          return (
            <li key={c.cardId}>
              <button type="button" disabled={full} onClick={() => setChosen((x) => [...x.slice(0, size), c.cardId])}
                      title={full ? (n >= c.copies ? "Every copy is in the hand" : "The hand is full") : `Put ${c.name} in the hand`}>
                <CardImage passcode={c.passcode} size="small" alt="" />
                <span className="deck-card-name">{c.name}</span>
                <span className="muted small">{n}/{c.copies}</span>
              </button>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
