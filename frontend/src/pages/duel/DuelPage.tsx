import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { apiGet, type CardDetail } from "../../api/client";
import { type Board, type BoardCard, type CardRef, type DuelEvent, type DuelState, LOCATION, phaseName } from "../../api/duel";
import CardImage from "../../components/CardImage";
import Field, { cardKey, type Pile } from "./Field";
import PromptPanel, { where } from "./PromptPanel";
import { cardActions, onBoard, pickableZones, zoneAnswer } from "./prompts";
import { useDuelSocket } from "./useDuelSocket";

/**
 * The duel screen (YGO-112): the field, your prompt, the card you're looking at, and what just happened. Everything
 * comes from the duel service's `state` messages; answering sends the prompt's answer and the next state follows.
 */
export default function DuelPage() {
  const { duelId = "" } = useParams();
  const { state, error, connection, answer, concede, playing, skip, declarable, searchDeclarable, clearError } = useDuelSocket(duelId);
  const [focusedKey, setFocusedKey] = useState<string | null>(null);
  const [inspected, setInspected] = useState<CardRef | null>(null);
  const [pile, setPile] = useState<{ seat: number; pile: Pile } | null>(null);
  const [pickedZones, setPickedZones] = useState<string[]>([]);
  const log = useEventLog(state);

  const prompt = state?.prompt ?? null;
  const board = state?.board ?? null;

  // A new prompt starts fresh: no card focused, no zones picked.
  useEffect(() => {
    setFocusedKey(null);
    setPickedZones([]);
  }, [state?.seq, prompt?.kind]);

  // Nothing to chain: answer "no" at once, as EDOPro does, instead of asking about every moment of the duel.
  useEffect(() => {
    if (prompt?.kind === "SelectChain" && prompt.chains.length === 0 && !prompt.forced) answer({ pass: true });
  }, [prompt, answer]);

  const actions = useMemo(() => cardActions(prompt), [prompt]);
  const actionable = useMemo(() => new Set(actions.filter((a) => onBoard(a.card)).map((a) => cardKey(a.card))), [actions]);
  const zones = useMemo(() => pickableZones(prompt), [prompt]);

  if (!state || !board) {
    return (
      <div className="duel-page">
        <p className="muted">{connection === "reconnecting" ? "Can't reach the duel. Retrying…" : "Connecting to the duel…"}</p>
        {error && <p className="bad">{error}</p>}
      </div>
    );
  }

  const focused = focusedKey ? findCard(board, focusedKey) : null;
  const focusedActions = focused ? actions.filter((a) => cardKey(a.card) === focusedKey) : [];
  const otherActions = actions.filter((a) => !onBoard(a.card));

  function onCard(card: BoardCard) {
    setFocusedKey(cardKey(card));
    if (card.known) setInspected(card);
  }

  function onZone(key: string) {
    if (prompt?.kind !== "SelectPlace") return;
    if (prompt.count === 1) {
      answer({ zones: [zoneAnswer(key)] });
      return;
    }
    setPickedZones((z) => (z.includes(key) ? z.filter((x) => x !== key) : z.length < prompt.count ? [...z, key] : z));
  }

  const myTurn = board.turnPlayer === board.seat;
  const finished = state.status !== "ACTIVE";

  return (
    <div className="duel-page">
      <div className="duel-topline">
        <Link to="/duels">← Duels</Link>
        <span className="duel-turn">
          Turn {board.turn} · {myTurn ? "your turn" : "opponent's turn"} · {phaseName(board.phase)}
        </span>
        {connection === "reconnecting" && <span className="duel-badge warn">Reconnecting…</span>}
        {playing && <button type="button" className="sm ghost duel-skip" onClick={skip}>Skip ▸▸</button>}
        {!finished && (
          <button type="button" className="link duel-concede"
            onClick={() => window.confirm("Concede this duel? It counts as a loss.") && concede()}>
            Concede
          </button>
        )}
      </div>

      <div className="duel-layout">
        <div className="duel-board">
          <LifeBar label="Opponent" lp={board.lp[1 - board.seat]} active={!myTurn} deck={board.opponent.deckCount} extra={board.opponent.extraCount} />
          <Field board={board} actionable={actionable} pickableZones={zones} pickedZones={new Set(pickedZones)}
            focused={focusedKey} onCard={onCard} onZone={onZone} onPile={(seat, p) => setPile({ seat, pile: p })} />
          <LifeBar label="You" lp={board.lp[board.seat]} active={myTurn} deck={board.me.deckCount} extra={board.me.extraCount} />
        </div>

        <aside className="duel-side-panel">
          {finished ? (
            <ResultPanel state={state} />
          ) : playing ? (
            <section className="duel-prompt"><h2>{myTurn ? "Your opponent responds" : "Opponent's move"}</h2><p className="muted">Watching their moves…</p></section>
          ) : prompt ? (
            <PromptPanel prompt={prompt} board={board} answer={answer} focused={focused} focusedActions={focusedActions}
              otherActions={otherActions} pickedZones={pickedZones}
              confirmZones={() => answer({ zones: pickedZones.map(zoneAnswer) })} onInspect={setInspected}
              declarable={declarable} searchDeclarable={searchDeclarable} />
          ) : (
            <section className="duel-prompt"><h2>Opponent's move</h2><p className="muted">Waiting for your opponent…</p></section>
          )}
          {error && (
            <p className="bad duel-error" role="alert">{error} <button type="button" className="link" onClick={clearError}>OK</button></p>
          )}
          {pile && <PileView board={board} {...pile} onClose={() => setPile(null)} onInspect={setInspected} />}
          <CardDetailPanel card={inspected} />
          <EventLog entries={log} />
        </aside>
      </div>
    </div>
  );
}

function LifeBar({ label, lp, active, deck, extra }: { label: string; lp: number; active: boolean; deck: number; extra: number }) {
  return (
    <div className={`duel-lifebar ${active ? "active" : ""}`}>
      <span>{label}</span>
      <small className="duel-counts">Deck {deck} · Extra Deck {extra}</small>
      <strong>{Math.max(0, lp)} LP</strong>
    </div>
  );
}

function ResultPanel({ state }: { state: DuelState }) {
  const r = state.result;
  if (state.status === "VOID") {
    return <section className="duel-prompt"><h2>This duel can't go on</h2><p>The duel engine changed since it started, so it can't be resumed.</p></section>;
  }
  const you = 0; // you are always player 0 of your duels
  const heading = !r ? "Duel over" : r.winner === null ? "Draw" : r.winner === you ? "You win!" : "You lose";
  const how: Record<string, string> = {
    LP: "Life Points ran out", DECK_OUT: "couldn't draw", CARD_EFFECT: "a card's own win condition", DRAW: "a draw",
    CONCEDED: r?.winner === you ? "your opponent conceded" : "you conceded",
  };
  return (
    <section className="duel-prompt duel-result">
      <h2>{heading}</h2>
      {r && <p className="muted">{how[r.reason]} · {r.turns} turns</p>}
      <Link to="/duels" className="button">Back to duels</Link>
    </section>
  );
}

/** The card you clicked or hovered: its picture and text, from the card catalog. */
function CardDetailPanel({ card }: { card: CardRef | null }) {
  const [detail, setDetail] = useState<CardDetail | null>(null);
  const code = card?.code ?? 0;
  useEffect(() => {
    if (!code) return;
    let live = true;
    cachedDetail(code).then((d) => live && setDetail(d)).catch(() => live && setDetail(null));
    return () => {
      live = false;
    };
  }, [code]);
  if (!card || !code) return null;
  return (
    <section className="duel-card-detail">
      <CardImage passcode={code} size="full" alt={card.name ?? "Card"} />
      <div>
        <h3>{detail?.name ?? card.name}</h3>
        {detail && (
          <>
            <p className="muted">
              {detail.cardType}{detail.attribute ? ` · ${detail.attribute}` : ""}{detail.race ? ` · ${detail.race}` : ""}
              {detail.level ? ` · Level ${detail.level}` : ""}{detail.atk !== null ? ` · ATK ${detail.atk} / DEF ${detail.def ?? "?"}` : ""}
            </p>
            <p className="duel-card-text">{detail.description}</p>
          </>
        )}
      </div>
    </section>
  );
}

const details = new Map<number, Promise<CardDetail>>();
function cachedDetail(passcode: number): Promise<CardDetail> {
  let p = details.get(passcode);
  if (!p) {
    p = apiGet<CardDetail>(`/explore/cards/by-passcode/${passcode}`);
    p.catch(() => details.delete(passcode));
    details.set(passcode, p);
  }
  return p;
}

function PileView({ board, seat, pile, onClose, onInspect }: {
  board: Board; seat: number; pile: Pile; onClose: () => void; onInspect: (c: CardRef) => void;
}) {
  const side = seat === board.seat ? board.me : board.opponent;
  const cards = pile === "graveyard" ? side.graveyard : side.banished;
  const title = `${seat === board.seat ? "Your" : "Opponent's"} ${pile === "graveyard" ? "Graveyard" : "banished cards"}`;
  return (
    <section className="duel-pile-view">
      <h3>{title} ({cards.length}) <button type="button" className="link" onClick={onClose}>Close</button></h3>
      {cards.length === 0 ? <p className="muted">Empty.</p> : (
        <ul>
          {[...cards].reverse().map((c, i) => (
            <li key={i}><button type="button" className="link" onClick={() => onInspect(c)}>{c.known ? c.name : "Face-down card"}</button></li>
          ))}
        </ul>
      )}
    </section>
  );
}

// ---- what happened

interface LogEntry {
  id: number;
  text: string;
  mine: boolean;
}

/**
 * The duel so far, as lines: turns, summons, activations and attacks. Each state carries the events since you last
 * answered (`board.recent`), a list that grows until you answer; only what's new since the last state is added.
 */
function useEventLog(state: DuelState | null): LogEntry[] {
  const [entries, setEntries] = useState<LogEntry[]>([]);
  const last = useRef<string[]>([]);
  const nextId = useRef(0);
  useEffect(() => {
    if (!state) return;
    const recent = state.board.recent.map((e) => JSON.stringify(e));
    const prev = last.current;
    // The list grows until you answer, then starts over: new entries are what's past the part already shown.
    const continues = prev.length <= recent.length && prev.every((r, i) => recent[i] === r);
    const fresh = continues ? state.board.recent.slice(prev.length) : state.board.recent;
    last.current = recent;
    const lines = fresh.map((e) => describe(e, state.board)).filter((x): x is Omit<LogEntry, "id"> => x !== null);
    if (lines.length) setEntries((es) => [...lines.map((l) => ({ ...l, id: nextId.current++ })).reverse(), ...es].slice(0, 80));
  }, [state]);
  return entries;
}

function describe(e: DuelEvent, board: Board): Omit<LogEntry, "id"> | null {
  const who = (seat: number) => (seat === board.seat ? "You" : "Opponent");
  switch (e.kind) {
    case "NewTurn":
      return { text: `${who(e.player) === "You" ? "Your" : "Opponent's"} turn`, mine: e.player === board.seat };
    case "Summoning": {
      const how = e.type === 62 ? "Special Summoned" : e.type === 64 ? "Flip Summoned" : "summoned";
      return { text: `${who(e.card.controller)} ${how} ${e.card.name ?? "a face-down monster"}`, mine: e.card.controller === board.seat };
    }
    case "Chaining":
      return {
        text: `${who(e.player)} activated ${e.card.name ?? "a card"}${e.descriptionText ? `: ${e.descriptionText}` : ""}`,
        mine: e.player === board.seat,
      };
    case "Attack": {
      const attacker = findCard(board, cardKey(e.attacker));
      const target = e.target ? findCard(board, cardKey(e.target)) : null;
      const name = (c: BoardCard | null) => (c?.known ? c.name : "a monster");
      return {
        text: `${who(e.attacker.controller)} attacked ${e.target ? `${name(target)}` : "directly"} with ${name(attacker)}`,
        mine: e.attacker.controller === board.seat,
      };
    }
    default:
      return null;
  }
}

function EventLog({ entries }: { entries: LogEntry[] }) {
  if (!entries.length) return null;
  return (
    <section className="duel-log">
      <h3>What happened</h3>
      <ol>{entries.map((e) => <li key={e.id} className={e.mine ? "mine" : ""}>{e.text}</li>)}</ol>
    </section>
  );
}

function findCard(board: Board, key: string): BoardCard | null {
  const [controller, location, sequence] = key.split(":").map(Number);
  const side = controller === board.seat ? board.me : board.opponent;
  const list = location === LOCATION.MZONE ? side.monsters : location === LOCATION.SZONE ? side.spells
    : location === LOCATION.HAND ? side.hand : location === LOCATION.GRAVE ? side.graveyard
    : location === LOCATION.REMOVED ? side.banished : [];
  return list.find((c) => c && c.sequence === sequence) ?? null;
}

export { where };
