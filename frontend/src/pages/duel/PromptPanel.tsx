import { useEffect, useState } from "react";
import {
  ATTRIBUTES, type Answer, type Board, type BoardCard, type CardRef, type Declarable, LOCATION_NAMES, POS, type Prompt, RACES,
} from "../../api/duel";
import { CardFace } from "./Field";
import { type Action, onBoard, promptTitle } from "./prompts";

interface Props {
  prompt: Prompt;
  board: Board;
  answer: (a: Answer) => void;
  /** The card you clicked, and what the prompt lets you do with it. */
  focused: BoardCard | null;
  focusedActions: Action[];
  /** Actions on cards that aren't on the field or in your hand (a Graveyard effect): buttons here. */
  otherActions: Action[];
  pickedZones: string[];
  confirmZones: () => void;
  onInspect: (card: CardRef) => void;
  /** Card-name search for AnnounceCard, answered by the duel service with only the cards the prompt allows. */
  declarable: Declarable | null;
  searchDeclarable: (query: string) => void;
}

/** The prompt waiting for you, in the side panel: what it asks and the controls to answer it. */
export default function PromptPanel(props: Props) {
  const { prompt, board } = props;
  return (
    <section className="duel-prompt" aria-live="polite">
      <h2>{promptTitle(prompt, board)}</h2>
      <PromptBody {...props} />
    </section>
  );
}

function PromptBody(props: Props) {
  const { prompt, answer } = props;
  switch (prompt.kind) {
    case "SelectIdleCmd":
    case "SelectBattleCmd":
      return <Commands {...props} />;
    case "SelectChain":
      return (
        <>
          <ChainContext board={props.board} />
          <div className="duel-choices">
            {prompt.chains.map((c, i) => (
              <button key={i} type="button" className="duel-choice" onClick={() => answer({ index: i })}>
                <CardFace card={c.card} />
                <span>{c.card.name ?? "Card"}{c.descriptionText && <small>{c.descriptionText}</small>}</span>
              </button>
            ))}
          </div>
          {!prompt.forced && (
            <button type="button" className="ghost" onClick={() => answer({ pass: true })}>Don&apos;t respond</button>
          )}
        </>
      );
    case "SelectEffectYesNo":
      return (
        <>
          <div className="duel-choice static"><CardFace card={prompt.card} /><span>{prompt.card.name}{prompt.descriptionText && <small>{prompt.descriptionText}</small>}</span></div>
          <YesNo answer={answer} />
        </>
      );
    case "SelectYesNo":
      return <YesNo answer={answer} />;
    case "SelectOption":
      return (
        <div className="duel-buttons column">
          {prompt.options.map((_, i) => (
            <button key={i} type="button" onClick={() => answer({ index: i })}>{prompt.optionTexts[i] ?? `Option ${i + 1}`}</button>
          ))}
        </div>
      );
    case "SelectCard":
      return <CardPicker cards={prompt.cards} min={prompt.min} max={prompt.max} cancelable={prompt.cancelable} {...props} />;
    case "SelectTribute":
      // Tributes are counted by value, not cards: some monsters count as two. `min` is the value needed.
      return <CardPicker cards={prompt.cards.map((c) => c.card)} min={1} max={prompt.max} cancelable={prompt.cancelable}
        weights={prompt.cards.map((c) => c.releaseParam)} minTotal={prompt.min}
        notes={prompt.cards.map((c) => (c.releaseParam > 1 ? `counts as ${c.releaseParam}` : ""))} {...props} />;
    case "SelectSum": {
      const must = prompt.mustSelect.map((c) => c.param);
      const params = prompt.cards.map((c) => c.param);
      return (
        <CardPicker cards={prompt.cards.map((c) => c.card)} min={prompt.atLeast ? 1 : prompt.min} max={prompt.atLeast ? prompt.cards.length : prompt.max}
          cancelable={false} notes={prompt.cards.map((c) => `Level ${sumValue(c.param)}`)}
          valid={(picked) => sumOk([...must, ...picked.map((i) => params[i])], prompt.target, prompt.atLeast)}
          status={(picked) => `Total ${sumRange([...must, ...picked.map((i) => params[i])])} of ${prompt.target}${prompt.atLeast ? " or more" : ""}`}
          {...props} />
      );
    }
    case "SelectUnselectCard":
      return <UnselectPicker {...props} prompt={prompt} />;
    case "SelectPlace":
      return (
        <>
          <p className="muted">Click a highlighted zone on the field.</p>
          {prompt.count > 1 && (
            <button type="button" disabled={props.pickedZones.length !== prompt.count} onClick={props.confirmZones}>
              Confirm {props.pickedZones.length}/{prompt.count}
            </button>
          )}
        </>
      );
    case "SelectPosition":
      return (
        <div className="duel-buttons">
          {([[POS.FACEUP_ATTACK, "Attack"], [POS.FACEUP_DEFENSE, "Defense"], [POS.FACEDOWN_DEFENSE, "Set (face-down Defense)"],
             [POS.FACEDOWN_ATTACK, "Face-down Attack"]] as const)
            .filter(([bit]) => prompt.positions & bit)
            .map(([bit, label]) => <button key={bit} type="button" onClick={() => answer({ position: bit })}>{label}</button>)}
        </div>
      );
    case "SelectCounter":
      return <CounterPicker {...props} prompt={prompt} />;
    case "SortCards":
      return (
        <>
          <ol className="duel-sort">{prompt.cards.map((c, i) => <li key={i}>{c.name ?? "Card"}</li>)}</ol>
          <button type="button" onClick={() => answer({ default: true })}>Keep this order</button>
        </>
      );
    case "AnnounceRace":
      return <BitPicker options={RACES} available={prompt.available} count={prompt.count} answer={answer} />;
    case "AnnounceAttribute":
      return <BitPicker options={ATTRIBUTES} available={prompt.available} count={prompt.count} answer={answer} />;
    case "AnnounceCard":
      return <CardNamePicker answer={answer} declarable={props.declarable} search={props.searchDeclarable} />;
    case "AnnounceNumber":
      return (
        <div className="duel-buttons">
          {prompt.options.map((n, i) => <button key={i} type="button" onClick={() => answer({ index: i })}>{n}</button>)}
        </div>
      );
    case "RockPaperScissors":
      return (
        <div className="duel-buttons">
          {["Rock", "Paper", "Scissors"].map((label, i) => (
            <button key={label} type="button" onClick={() => answer({ choice: i + 1 })}>{label}</button>
          ))}
        </div>
      );
  }
}

// ---- Main and Battle Phase

function Commands(props: Props) {
  const { prompt, answer, focused, focusedActions, otherActions } = props;
  if (prompt.kind !== "SelectIdleCmd" && prompt.kind !== "SelectBattleCmd") return null;
  return (
    <>
      {focused ? (
        <div className="duel-focused-actions">
          <strong>{focused.name ?? "Face-down card"}</strong>
          {focusedActions.length > 0 ? (
            <div className="duel-buttons column">
              {focusedActions.map((a, i) => <button key={i} type="button" onClick={() => answer(a.answer)}>{a.label}</button>)}
            </div>
          ) : (
            <p className="muted">Nothing to do with this card right now.</p>
          )}
        </div>
      ) : (
        <p className="muted">Click a card with a gold outline to see what it can do.</p>
      )}
      {otherActions.length > 0 && (
        <div className="duel-other-actions">
          <h3>From elsewhere</h3>
          {otherActions.map((a, i) => (
            <button key={i} type="button" className="duel-choice" onClick={() => answer(a.answer)}>
              <CardFace card={a.card} />
              <span>{a.card.name}<small>{a.label} · {where(a.card, props.board)}</small></span>
            </button>
          ))}
        </div>
      )}
      <div className="duel-buttons duel-phase-buttons">
        {prompt.kind === "SelectIdleCmd" && prompt.canBattle && (
          <button type="button" onClick={() => answer({ action: 6 })}>Battle Phase</button>
        )}
        {prompt.kind === "SelectBattleCmd" && prompt.canMain2 && (
          <button type="button" onClick={() => answer({ action: 2 })}>Main Phase 2</button>
        )}
        {prompt.canEnd && (
          <button type="button" className="ghost" onClick={() => answer({ action: prompt.kind === "SelectIdleCmd" ? 7 : 3 })}>
            End turn
          </button>
        )}
      </div>
    </>
  );
}

/** What the opponent just did, so "respond?" has a reason: the chain so far, or the last event. */
function ChainContext({ board }: { board: Board }) {
  const last = board.chain[board.chain.length - 1];
  if (last) {
    const who = last.player === board.seat ? "You" : "Your opponent";
    return <p className="duel-context">{who} activated <strong>{last.name ?? "a card"}</strong>{last.descriptionText ? `: ${last.descriptionText}` : ""}</p>;
  }
  return null;
}

function YesNo({ answer }: { answer: (a: Answer) => void }) {
  return (
    <div className="duel-buttons">
      <button type="button" onClick={() => answer({ yes: true })}>Yes</button>
      <button type="button" className="ghost" onClick={() => answer({ yes: false })}>No</button>
    </div>
  );
}

// ---- choosing cards

function CardPicker(props: Props & {
  cards: CardRef[]; min: number; max: number; cancelable: boolean; notes?: string[]; weights?: number[]; minTotal?: number;
  /** An extra check on the picks (a sum that must add up), and a line about them. */
  valid?: (picked: number[]) => boolean;
  status?: (picked: number[]) => string;
}) {
  const { cards, min, max, answer, weights, minTotal, valid, status } = props;
  const [picked, setPicked] = useState<number[]>([]);
  useEffect(() => setPicked([]), [props.prompt]);
  const toggle = (i: number) =>
    setPicked((p) => (p.includes(i) ? p.filter((x) => x !== i) : max === 1 ? [i] : p.length < max ? [...p, i] : p));
  const total = weights ? picked.reduce((sum, i) => sum + weights[i], 0) : picked.length;
  const ok = picked.length >= Math.max(min, 1) && picked.length <= max && (minTotal === undefined || total >= minTotal)
    && (!valid || valid(picked));
  return (
    <>
      <div className="duel-picker">
        {cards.map((c, i) => (
          <button key={i} type="button" className={`duel-pick ${picked.includes(i) ? "picked" : ""}`}
            onClick={() => toggle(i)} onMouseEnter={() => props.onInspect(c)}>
            <CardFace card={c} />
            <small>{c.name ?? "Face-down card"}</small>
            <small className="muted">{where(c, props.board)}{props.notes?.[i] ? ` · ${props.notes[i]}` : ""}</small>
          </button>
        ))}
      </div>
      {status && <p className="muted">{status(picked)}</p>}
      <div className="duel-buttons">
        <button type="button" className="primary" disabled={!ok} onClick={() => answer({ cards: picked })}>Confirm</button>
        {props.cancelable && <button type="button" className="ghost" onClick={() => answer({ cancel: true })}>Cancel</button>}
      </div>
    </>
  );
}

/** Pick one card at a time; picked ones can be taken back; finish when allowed. */
function UnselectPicker(props: Props & { prompt: Extract<Prompt, { kind: "SelectUnselectCard" }> }) {
  const { prompt, answer } = props;
  return (
    <>
      <div className="duel-picker">
        {prompt.select.map((c, i) => (
          <button key={`s${i}`} type="button" className="duel-pick" onClick={() => answer({ card: i })} onMouseEnter={() => props.onInspect(c)}>
            <CardFace card={c} /><small>{c.name ?? "Face-down card"}</small><small className="muted">{where(c, props.board)}</small>
          </button>
        ))}
        {prompt.unselect.map((c, i) => (
          <button key={`u${i}`} type="button" className="duel-pick picked" title="Picked: click to take it back"
            onClick={() => answer({ card: prompt.select.length + i })}>
            <CardFace card={c} /><small>{c.name ?? "Face-down card"}</small><small className="muted">picked</small>
          </button>
        ))}
      </div>
      {(prompt.finishable || prompt.cancelable) && (
        <button type="button" onClick={() => answer({ finish: true })}>{prompt.finishable ? "Done" : "Cancel"}</button>
      )}
    </>
  );
}

function CounterPicker(props: Props & { prompt: Extract<Prompt, { kind: "SelectCounter" }> }) {
  const { prompt, answer } = props;
  const [take, setTake] = useState<number[]>(() => prompt.cards.map(() => 0));
  const total = take.reduce((a, b) => a + b, 0);
  return (
    <>
      {prompt.cards.map((c, i) => (
        <label key={i} className="duel-counter">
          {c.card.name ?? "Card"} ({c.counters})
          <input type="number" min={0} max={c.counters} value={take[i]}
            onChange={(e) => setTake((t) => t.map((x, j) => (j === i ? Math.max(0, Math.min(c.counters, Number(e.target.value))) : x)))} />
        </label>
      ))}
      <button type="button" disabled={total !== prompt.count} onClick={() => answer({ take })}>Remove {total}/{prompt.count}</button>
    </>
  );
}

function BitPicker({ options, available, count, answer }: { options: [number, string][]; available: number; count: number; answer: (a: Answer) => void }) {
  const [bits, setBits] = useState(0);
  const chosen = options.filter(([b]) => bits & b).length;
  return (
    <>
      <div className="duel-buttons wrap">
        {options.filter(([b]) => available & b).map(([b, name]) => (
          <button key={b} type="button" className={bits & b ? "primary" : "ghost"} aria-pressed={(bits & b) !== 0}
            onClick={() => setBits((x) => (x & b ? x & ~b : chosen < count ? x | b : x))}>{name}</button>
        ))}
      </div>
      <button type="button" disabled={chosen !== count} onClick={() => answer({ bits })}>Declare</button>
    </>
  );
}

function CardNamePicker({ answer, declarable, search }: {
  answer: (a: Answer) => void; declarable: Declarable | null; search: (q: string) => void;
}) {
  const [q, setQ] = useState("");
  useEffect(() => {
    if (q.trim().length < 2) return;
    const t = setTimeout(() => search(q), 250);
    return () => clearTimeout(t);
  }, [q, search]);
  const results = declarable && declarable.query === q ? declarable.cards : [];
  return (
    <>
      <input type="search" placeholder="Search a card name" value={q} onChange={(e) => setQ(e.target.value)} autoFocus />
      <p className="muted">Only names this effect allows are listed.</p>
      <div className="duel-buttons column">
        {results.map((c) => <button key={c.code} type="button" className="ghost" onClick={() => answer({ code: c.code })}>{c.name}</button>)}
        {q.trim().length >= 2 && declarable?.query === q && results.length === 0 && <p className="muted">No card that can be declared matches.</p>}
      </div>
    </>
  );
}

// ---- helpers

/** Where a card is, from your side: "your hand", "opponent's Graveyard". */
export function where(c: CardRef, board: Board): string {
  const whose = c.controller === board.seat ? "your" : "opponent's";
  return `${whose} ${LOCATION_NAMES[c.location] ?? "card"}`;
}

/**
 * Whether picked values add up as a sum selection needs (the core's select_sum checks, also in the duel service's Sums):
 * exactly {@code target}, each card counting as either of its values; or, when {@code atLeast}, reaching it with no card
 * to spare.
 */
function sumOk(params: number[], target: number, atLeast: boolean): boolean {
  if (params.length === 0) return false;
  if (!atLeast) {
    const reach = (i: number, left: number): boolean => {
      if (i === params.length) return left === 0;
      const a = params[i] & 0xffff, b = params[i] >>> 16;
      return (left >= a && reach(i + 1, left - a)) || (b > 0 && left >= b && reach(i + 1, left - b));
    };
    return reach(0, target);
  }
  let sum = 0, most = 0, smallest = Infinity;
  for (const p of params) {
    const a = p & 0xffff, b = p >>> 16;
    const low = b && b < a ? b : a;
    sum += low;
    most += Math.max(a, b);
    smallest = Math.min(smallest, low);
  }
  return most >= target && sum - smallest < target;
}

/** The total picked values can make: one number, or a range when a card counts two ways. */
function sumRange(params: number[]): string {
  let low = 0, high = 0;
  for (const p of params) {
    const a = p & 0xffff, b = p >>> 16;
    low += b ? Math.min(a, b) : a;
    high += b ? Math.max(a, b) : a;
  }
  return low === high ? `${low}` : `${low}–${high}`;
}

/** A sum selection's value: a Level, or two possible ones. */
function sumValue(param: number): string {
  const a = param & 0xffff, b = param >>> 16;
  return b ? `${a} or ${b}` : `${a}`;
}

export { onBoard };
