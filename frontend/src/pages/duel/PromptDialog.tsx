import { type ReactNode, useEffect, useState } from "react";
import { CardBack, backSeat } from "../../components/Look";
import {
  ATTRIBUTES, type Answer, type Board, type CardRef, type Declarable, LOCATION_NAMES, POS, type Prompt, RACES,
} from "../../api/duel";
import CardImage from "../../components/CardImage";
import { CardFace } from "./Field";
import { Readable } from "./CardReader";
import { Click, click } from "./tapWord";
import { type PickSpec, shownOrder, togglePick } from "./prompts";

/**
 * A question over the board (YGO-114): yes/no, options, positions, declarations, and choosing cards that aren't on the
 * field (from a Graveyard or the Deck). It sits in the middle of the board without a backdrop, so the cards around it
 * can still be hovered; Hide folds it to a button when it covers something you want to see.
 *
 * `whenHidden` (YGO-237) is what stays beside that button while it's folded: an answer that needs nothing the dialog
 * shows ("Don't respond"), so saying no doesn't take opening it again first.
 */
export function Dialog({ title, children, hideable = true, whenHidden, tone }: {
  title: string; children: ReactNode; hideable?: boolean; whenHidden?: ReactNode;
  /** A result you won or lost (YGO-241): its heading in that colour. */
  tone?: "win" | "lose";
}) {
  const [hidden, setHidden] = useState(false);
  useEffect(() => setHidden(false), [title]);
  if (hidden) {
    return (
      <div className="duel-dialog-folded">
        <button type="button" className="primary" onClick={() => setHidden(false)}>
          Show: {title}
        </button>
        {whenHidden}
      </div>
    );
  }
  return (
    <section className={`duel-dialog ${tone ?? ""}`} role="dialog" aria-label={title} aria-live="polite">
      <header>
        <h2>{title}</h2>
        {hideable && <button type="button" className="link" onClick={() => setHidden(true)}>Hide</button>}
      </header>
      {children}
    </section>
  );
}

interface BodyProps {
  prompt: Prompt;
  board: Board;
  answer: (a: Answer) => void;
  onHover: (card: CardRef) => void;
  /** Card-name search for AnnounceCard, answered by the duel service with only the cards the prompt allows. */
  declarable: Declarable | null;
  searchDeclarable: (query: string) => void;
}

/** The controls for a prompt answered in a dialog; null for those answered on the board. */
export function DialogBody(props: BodyProps): ReactNode {
  const { prompt, answer } = props;
  switch (prompt.kind) {
    case "SelectEffectYesNo":
      // YGO-121: like the chain dialog, click the card to use it (or Use it, YGO-284). Its full text is in the side panel.
      return (
        <>
          <div className="duel-picker duel-chain-cards">
            <Readable card={prompt.card}>
              <button type="button" className="duel-pick" onMouseEnter={() => props.onHover(prompt.card)}
                onClick={() => answer({ yes: true })}>
                <CardFace card={prompt.card} />
                <small>{prompt.card.name}</small>
              </button>
            </Readable>
          </div>
          {prompt.descriptionText && <p className="duel-context">{prompt.descriptionText}</p>}
          {/* YGO-284: a button to say yes as well as the card (a phone's players looked for one). */}
          <div className="duel-buttons">
            <button type="button" className="primary" onClick={() => answer({ yes: true })}>Use it</button>
            <button type="button" className="ghost" onClick={() => answer({ yes: false })}>Don&apos;t use it</button>
          </div>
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
    case "SelectPosition":
      return <PositionPicker prompt={prompt} answer={answer} onHover={props.onHover} />;
    case "SelectCounter":
      return <CounterPicker prompt={prompt} answer={answer} />;
    case "SortCards":
      return <SortPicker prompt={prompt} answer={answer} onHover={props.onHover} />;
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
    default:
      return null;
  }
}

/** The card a SelectPosition prompt is about, for the side panel (it isn't anywhere you can point at yet). */
export function positionCard(prompt: Extract<Prompt, { kind: "SelectPosition" }>): CardRef | null {
  return prompt.code ? { code: prompt.code, name: prompt.name, controller: prompt.player, location: 0, sequence: 0, position: 0 } : null;
}

/**
 * The positions a monster can take, as the card itself in each one: upright for Attack, sideways for Defense, a card
 * back for face-down. Pointing at one shows the card in the side panel (YGO-224: Cyber Jar's monsters, which are
 * nowhere else on the screen while you choose).
 */
function PositionPicker({ prompt, answer, onHover }: {
  prompt: Extract<Prompt, { kind: "SelectPosition" }>; answer: (a: Answer) => void; onHover: (c: CardRef) => void;
}) {
  const card = positionCard(prompt);
  const options = ([
    [POS.FACEUP_ATTACK, "Attack", false, false],
    [POS.FACEUP_DEFENSE, "Defense", true, false],
    [POS.FACEDOWN_DEFENSE, "Set (face-down Defense)", true, true],
    [POS.FACEDOWN_ATTACK, "Face-down Attack", false, true],
  ] as const).filter(([bit]) => prompt.positions & bit);
  return (
    <div className="duel-positions">
      {options.map(([bit, label, sideways, faceDown]) => (
        <button key={bit} type="button" className="duel-position" onClick={() => answer({ position: bit })}
          onMouseEnter={() => card && onHover(card)} onFocus={() => card && onHover(card)}>
          <span className={`duel-position-card ${sideways ? "sideways" : ""}`}>
            {faceDown || !prompt.code ? <CardBack seat={card ? backSeat(card) : undefined} mine /> : <CardImage passcode={prompt.code} size="small" alt={prompt.name ?? "Card"} />}
          </span>
          <small>{label}</small>
        </button>
      ))}
    </div>
  );
}

function YesNo({ answer }: { answer: (a: Answer) => void }) {
  return (
    <div className="duel-buttons">
      <button type="button" className="primary" onClick={() => answer({ yes: true })}>Yes</button>
      <button type="button" className="ghost" onClick={() => answer({ yes: false })}>No</button>
    </div>
  );
}

// ---- choosing cards in a dialog

/** Cards to choose from that aren't all on the field: shown here, picked by clicking, then Confirm. */
export function CardPicker({ spec, picked, setPicked, board, answer, onHover }: {
  spec: PickSpec; picked: number[]; setPicked: (p: number[]) => void; board: Board; answer: (a: Answer) => void;
  onHover: (c: CardRef) => void;
}) {
  return (
    <>
      <div className="duel-picker">
        {shownOrder(spec.cards).map((i) => [spec.cards[i], i] as const).map(([c, i]) => (
          <Readable key={i} card={c}>
            <button type="button" className={`duel-pick ${picked.includes(i) ? "picked" : ""}`}
              onClick={() => setPicked(togglePick(picked, i, spec.max))} onMouseEnter={() => onHover(c)}>
              <CardFace card={c} />
              <small>{c.name ?? "Face-down card"}</small>
              <small className="muted">{where(c, board)}{spec.notes?.[i] ? ` · ${spec.notes[i]}` : ""}</small>
            </button>
          </Readable>
        ))}
      </div>
      {spec.status && <p className="muted">{spec.status(picked)}</p>}
      <div className="duel-buttons">
        <button type="button" className="primary" disabled={!spec.ok(picked)} onClick={() => answer({ cards: picked })}>Confirm</button>
        {spec.cancelable && <button type="button" className="ghost" onClick={() => answer({ cancel: true })}>Cancel</button>}
      </div>
    </>
  );
}

/** Pick one card at a time; picked ones can be taken back; finish when allowed. */
export function UnselectPicker({ prompt, board, answer, onHover }: {
  prompt: Extract<Prompt, { kind: "SelectUnselectCard" }>; board: Board; answer: (a: Answer) => void; onHover: (c: CardRef) => void;
}) {
  return (
    <>
      <div className="duel-picker">
        {shownOrder(prompt.select).map((i) => [prompt.select[i], i] as const).map(([c, i]) => (
          <Readable key={`s${i}`} card={c}>
            <button type="button" className="duel-pick" onClick={() => answer({ card: i })} onMouseEnter={() => onHover(c)}>
              <CardFace card={c} /><small>{c.name ?? "Face-down card"}</small><small className="muted">{where(c, board)}</small>
            </button>
          </Readable>
        ))}
        {prompt.unselect.map((c, i) => (
          <Readable key={`u${i}`} card={c}>
            <button type="button" className="duel-pick picked" title={`Picked: ${click} to take it back`}
              onClick={() => answer({ card: prompt.select.length + i })} onMouseEnter={() => onHover(c)}>
              <CardFace card={c} /><small>{c.name ?? "Face-down card"}</small><small className="muted">picked</small>
            </button>
          </Readable>
        ))}
      </div>
      {(prompt.finishable || prompt.cancelable) && (
        <div className="duel-buttons">
          <button type="button" onClick={() => answer({ finish: true })}>{prompt.finishable ? "Done" : "Cancel"}</button>
        </div>
      )}
    </>
  );
}

/**
 * Put cards in order by clicking them: the first clicked is 1. The core sorts this way only costs paid for an attack
 * (1 is paid first) and cards going back to the Deck (1 is drawn first). It wants each card's place: {@code order[i]}
 * for card i. Simultaneous mandatory effects aren't sorted here: they're chained one at a time (SelectChain).
 */
function SortPicker({ prompt, answer, onHover }: {
  prompt: Extract<Prompt, { kind: "SortCards" }>; answer: (a: Answer) => void; onHover: (c: CardRef) => void;
}) {
  const [sequence, setSequence] = useState<number[]>([]); // card indexes, in the order clicked
  useEffect(() => setSequence([]), [prompt]);
  const done = sequence.length === prompt.cards.length;
  const click = (i: number) => setSequence((s) => (s.includes(i) ? s.filter((x) => x !== i) : [...s, i]));
  return (
    <>
      <p className="muted">
        {prompt.chain
          ? `${Click} them in the order to apply them: 1 is applied first.`
          : `${Click} them in order: 1 is drawn first.`}
      </p>
      <div className="duel-picker">
        {prompt.cards.map((c, i) => {
          const place = sequence.indexOf(i);
          return (
            <Readable key={i} card={c}>
              <button type="button" className={`duel-pick ${place >= 0 ? "picked" : ""}`} onClick={() => click(i)}
                onMouseEnter={() => onHover(c)}>
                {place >= 0 && <span className="duel-sort-badge">{place + 1}</span>}
                <CardFace card={c} />
                <small>{c.name ?? "Card"}</small>
              </button>
            </Readable>
          );
        })}
      </div>
      <div className="duel-buttons">
        <button type="button" className="primary" disabled={!done}
          onClick={() => answer({ order: prompt.cards.map((_, i) => sequence.indexOf(i)) })}>Confirm</button>
        <button type="button" className="ghost" onClick={() => answer({ default: true })}>Keep the order shown</button>
      </div>
    </>
  );
}

function CounterPicker({ prompt, answer }: { prompt: Extract<Prompt, { kind: "SelectCounter" }>; answer: (a: Answer) => void }) {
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
      <div className="duel-buttons">
        <button type="button" disabled={chosen !== count} onClick={() => answer({ bits })}>Declare</button>
      </div>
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
      <div className="duel-buttons column duel-name-results">
        {results.map((c) => <button key={c.code} type="button" className="ghost" onClick={() => answer({ code: c.code })}>{c.name}</button>)}
        {q.trim().length >= 2 && declarable?.query === q && results.length === 0 && <p className="muted">No card that can be declared matches.</p>}
      </div>
    </>
  );
}

/** Where a card is, from your side: "your hand", "opponent's Graveyard". */
export function where(c: CardRef, board: Board): string {
  const whose = c.controller === board.seat ? "your" : "opponent's";
  if (c.location & 0x80) {   // YGO-300: an Xyz Monster's material, named by its monster's zone
    const xyz = (c.controller === board.seat ? board.me : board.opponent).monsters[c.sequence];
    return xyz?.name ? `material of ${whose} ${xyz.name}` : `${whose} Xyz material`;
  }
  return `${whose} ${LOCATION_NAMES[c.location & 0x7f] ?? "card"}`;
}
