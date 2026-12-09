import { useEffect, useRef, useState, type ReactNode } from "react";
import type { DraftQueueState, DraftSlot, DraftState, PickableSlot, QueuedCard } from "../../api/client";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import PlayerAvatar from "../../components/PlayerAvatar";
import { Sfx, type SoundName } from "../duel/sound";
import { Countdown, serverOffset, useRevealing } from "./DraftClock";

// The draft room (YGO-138): the calm, default view of a running draft, from Theo's mockup. Who's up next down the left, the
// clock and the pick on the clock across the top, a face-down "?" card in the middle, recent picks down the right, and
// your plan along the bottom. No panels or borders: the layout itself makes the columns.
//
// Each pick is revealed: the "?" card shakes, flips to the card, pops up large for a moment, shrinks back, then flies off
// to the right while a new "?" slides in from the left, and only then does the rest of the room (who's up, the lists)
// move on. The server holds the next pick and its timer for the same few seconds (DraftService "reveal"). Picks that land
// while the tab isn't visible aren't animated: the room simply shows the current state.

/** A card about to be drafted, from the pool browser or the plan. */
export interface PickCard { cardId: number; name: string; passcode: number; detail: string }

type Phase = "idle" | "shake" | "flip" | "show" | "shrink" | "out";

// When each phase starts, in ms, for a full 5-second reveal; a shorter remaining reveal scales them down.
const TIMELINE: [Phase, number][] = [["shake", 0], ["flip", 500], ["show", 1000], ["shrink", 3500], ["out", 3900], ["idle", 4650]];
const FULL = 5000;
/** Below this much reveal left, don't animate at all: just show the new state. */
const TOO_LATE = 1500;
/** The sound each phase starts with. */
const PHASE_SOUND: Partial<Record<Phase, SoundName>> = { shake: "rumble", flip: "shimmer", show: "reveal", out: "whoosh" };

// One sound player for the page, made in the browser (the duel's, YGO-117); on unless switched off, remembered per browser.
const SOUND_KEY = "draft.sound";
const sfx = new Sfx();
function useSound(): [boolean, (on: boolean) => void] {
  const [on, setOn] = useState(() => { try { return localStorage.getItem(SOUND_KEY) !== "off"; } catch { return true; } });
  sfx.volume = on ? 0.55 : 0;
  const set = (v: boolean) => {
    setOn(v);
    try { localStorage.setItem(SOUND_KEY, v ? "on" : "off"); } catch { /* private mode */ }
  };
  return [on, set];
}

function latestPick(d: DraftState): DraftSlot | undefined {
  return d.board.filter((s) => s.pick)
    .sort((a, b) => Date.parse(b.pick!.madeAt) - Date.parse(a.pick!.madeAt) || b.overallPick - a.overallPick)[0];
}

/**
 * The state the room shows, and the reveal in progress. While a reveal runs, the room keeps showing the state from before
 * the pick and swaps to the newest one as the card flies off.
 */
function useReveal(d: DraftState) {
  const [shown, setShown] = useState(d);
  const [phase, setPhase] = useState<Phase>("idle");
  const [card, setCard] = useState<DraftSlot | null>(null);
  const latest = useRef(d);
  latest.current = d;
  const running = useRef(false);
  const mounted = useRef(false);
  const timers = useRef<number[]>([]);
  useEffect(() => () => { timers.current.forEach((t) => window.clearTimeout(t)); }, []);

  useEffect(() => {
    const first = !mounted.current;
    mounted.current = true;
    if (running.current) return;   // the reveal under way swaps to the newest state when it's done
    const next = latestPick(d);
    const before = latestPick(shown);
    const isNew = !!next && (first || !before || next.overallPick !== before.overallPick || next.pick!.madeAt !== before.pick!.madeAt);
    const left = d.revealUntil ? Date.parse(d.revealUntil) - (Date.now() + serverOffset(d)) : 0;   // reveal time still to come
    if (!isNew || document.hidden || left < TOO_LATE) {
      setShown(d);
      return;
    }
    // Opening the room mid-reveal (say, right after drafting in the full view) plays what's left of it.
    running.current = true;
    setCard(next!);
    new Image().src = cardImageUrl(next!.pick!.passcode, "full");
    const k = Math.min(1, left / FULL);
    timers.current = TIMELINE.map(([p, at]) => window.setTimeout(() => {
      setPhase(p);
      const sound = PHASE_SOUND[p];
      if (sound) sfx.play(sound);
      if (p === "out") setShown(latest.current);
      if (p === "idle") {
        running.current = false;
        setCard(null);
        setShown(latest.current);
      }
    }, at * k));
  }, [d]);   // eslint-disable-line react-hooks/exhaustive-deps

  return { shown, phase, card };
}

export default function DraftRoom({ draft: d, plan, onDraft, picking, commish, onFullView }: {
  draft: DraftState; plan: DraftQueueState | null; onDraft: (c: PickCard, slot: PickableSlot) => void; picking: boolean;
  commish: ReactNode; onFullView: () => void;
}) {
  const { shown, phase, card } = useReveal(d);
  const revealing = useRevealing(d) || phase !== "idle";
  const c = shown.onTheClock;
  const seats = new Map(shown.seats.map((s) => [s.seat, s]));
  const mine = c != null && c.seat === shown.mySeat;
  const seat = c ? seats.get(c.seat) : undefined;
  const myOwed = shown.owed.filter((o) => o.seat === shown.mySeat);
  const [sound, setSound] = useSound();
  // A chime when it becomes your pick while you're watching.
  const wasMine = useRef(mine);
  useEffect(() => {
    if (mine && !wasMine.current && !document.hidden) sfx.play("yourTurn");
    wasMine.current = mine;
  }, [mine]);

  return (
    <div className="room">
      <div className="room-top">
        <span className="room-progress">
          {c ? <>Round {c.round} · pick {c.overallPick} of {shown.totalPicks}</> : "Draft complete"}
        </span>
        <span className="room-top-actions">
          <button className={`ghost room-sound${sound ? "" : " off"}`} onClick={() => { setSound(!sound); if (!sound) sfx.play("shimmer"); }}
                  aria-pressed={sound} title={sound ? "Sound on: click to mute" : "Sound off: click to turn on"}>
            <SpeakerIcon muted={!sound} />
          </button>
          <button className="room-full" onClick={onFullView}>
            <GridIcon /> Full draft view <span aria-hidden>→</span>
          </button>
        </span>
      </div>

      <div className="room-grid">
        <UpNext draft={shown} />

        <section className="room-center" aria-label="On the clock">
          <div className="room-head">
            {c && (
              <div className={`room-who${mine ? " mine" : ""}`}>
                <PlayerAvatar name={c.displayName} passcode={seat?.avatar} size="lg" />
                <div>
                  <span className="room-pickno">#{c.overallPick}{c.picksInTurn > 1 ? ` · ${c.pickInTurn} of ${c.picksInTurn}` : ""}</span>
                  <strong>{mine ? "You're up" : c.displayName}</strong>
                  {seat?.teamName && <span className="room-team">{seat.teamName}</span>}
                </div>
              </div>
            )}
            <div className={`room-clock${revealing ? " waiting" : ""}`}>
              {d.held ? <div className="clock-time"><span className="clock-left">❚❚</span><span className="clock-caption">paused</span></div>
                : d.timer && d.deadline ? <Countdown draft={d} timer={d.timer} deadline={d.deadline} />
                : <div className="clock-time"><span className="clock-left small">No timer</span></div>}
              {commish && <CommishMenu>{commish}</CommishMenu>}
            </div>
          </div>

          <RevealStage phase={phase} card={card} names={seats} />

          <p className="room-status" aria-live="polite">
            {phase !== "idle" && card ? <>{card.seat === shown.mySeat ? "You" : seats.get(card.seat)?.displayName} drafted <strong>{card.pick!.name}</strong></>
              : d.held ? <>Paused{d.heldBy ? ` by ${d.heldBy}` : ""}</>
              : mine ? <>Your pick. Draft from your plan below, or find a card in the <button className="link" onClick={onFullView}>full draft view</button>.</>
              : c ? <>Waiting for {c.displayName}…</> : null}
          </p>
          {myOwed.length > 0 && (
            <p className="room-owed">You owe {myOwed.length === 1 ? "a skipped pick" : `${myOwed.length} skipped picks`}: make {myOwed.length === 1 ? "it" : "them"} up from your plan or the full view.</p>
          )}
        </section>

        <RecentPicks draft={shown} />
      </div>

      {plan && <PlanStrip draft={d} plan={plan} onDraft={onDraft} disabled={picking || revealing} onFullView={onFullView} />}
    </div>
  );
}

// The card in the middle: a face-down "?" waiting for the pick, then the reveal of the pick just made.
function RevealStage({ phase, card, names }: { phase: Phase; card: DraftSlot | null; names: Map<number, DraftState["seats"][number]> }) {
  const active = phase !== "idle" && card;
  return (
    <div className={`reveal-stage phase-${phase}`}>
      <div className="reveal-backdrop" aria-hidden />
      <div className="reveal-slot">
        {active && (
          <div className="reveal-card picked" key={`pick-${card.overallPick}-${card.pick!.madeAt}`}>
            <div className="reveal-inner">
              <div className="reveal-face back"><CardBack /></div>
              <div className="reveal-face front"><CardImage passcode={card.pick!.passcode} size="full" alt={card.pick!.name} /></div>
            </div>
          </div>
        )}
        {(!active || phase === "out") && (
          <div className={`reveal-card waiting${phase === "out" ? " incoming" : ""}`} key={phase === "out" ? "incoming" : "waiting"}>
            <div className="reveal-face back"><CardBack /></div>
          </div>
        )}
      </div>
      {active && phase === "show" && (
        <p className="reveal-caption">
          <span>#{card.overallPick}</span> {card.pick!.name} <span>· {names.get(card.seat)?.displayName}</span>
        </p>
      )}
    </div>
  );
}

// A card back in the style of the game's (a dark vortex in a brown frame, an oval at its heart), made in CSS: no
// Konami artwork or logo.
function CardBack() {
  return (
    <span className="card-back-big" aria-label="The next pick">
      <span className="cb-vortex" aria-hidden />
      <span className="cb-oval"><span>?</span></span>
    </span>
  );
}

function UpNext({ draft: d }: { draft: DraftState }) {
  const current = d.onTheClock?.overallPick;
  const seats = new Map(d.seats.map((s) => [s.seat, s]));
  const next = current == null ? [] : d.board.filter((s) => s.overallPick > current && !s.pick && !s.skipped)
    .sort((a, b) => a.overallPick - b.overallPick).slice(0, 8);
  return (
    <section className="room-col room-upnext" aria-label="Up next">
      <h5>Up next</h5>
      {next.length === 0 ? <p className="room-empty">{current == null ? "" : "Last pick"}</p> : (
        <ol>
          {next.map((s, i) => {
            const seat = seats.get(s.seat);
            return (
              <li key={s.overallPick} className={s.seat === d.mySeat ? "mine" : undefined} style={{ opacity: Math.max(0.35, 1 - i * 0.09) }}>
                <span className="room-n">#{s.overallPick}</span>
                <PlayerAvatar name={seat?.displayName ?? "?"} passcode={seat?.avatar} size="xs" />
                <span className="room-name">{s.seat === d.mySeat ? "You" : seat?.displayName}</span>
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}

function RecentPicks({ draft: d }: { draft: DraftState }) {
  const names = new Map(d.seats.map((s) => [s.seat, s.displayName]));
  const picks = d.board.filter((s) => s.pick)
    .sort((a, b) => Date.parse(b.pick!.madeAt) - Date.parse(a.pick!.madeAt) || b.overallPick - a.overallPick).slice(0, 10);
  return (
    <section className="room-col room-recent" aria-label="Recent picks">
      <h5>Recent picks</h5>
      {picks.length === 0 ? <p className="room-empty">None yet</p> : (
        <ol>
          {picks.map((s, i) => (
            <li key={s.overallPick} style={{ opacity: Math.max(0.35, 1 - i * 0.08) }}>
              <span className="room-n">#{s.overallPick}</span>
              <CardPreview cardId={s.pick!.cardId}>
                <span className="room-card">
                  <CardImage passcode={s.pick!.passcode} size="small" alt="" className="room-thumb" />
                  <span className="room-text">
                    <span className="room-name">{s.pick!.name}</span>
                    <span className="room-by">{s.seat === d.mySeat ? "You" : names.get(s.seat)}{s.pick!.auto ? " · auto" : ""}</span>
                  </span>
                </span>
              </CardPreview>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

// Your plan along the bottom, as card art in order. On your pick, a card drafts it (after the usual confirm).
function PlanStrip({ draft: d, plan, onDraft, disabled, onFullView }: {
  draft: DraftState; plan: DraftQueueState; onDraft: (c: PickCard, slot: PickableSlot) => void; disabled: boolean; onFullView: () => void;
}) {
  const open = plan.cards.filter((c) => c.available);
  const gone = plan.cards.length - open.length;
  const mySlots = d.pickable.filter((p) => p.seat === d.mySeat);
  const slot = mySlots.find((p) => !p.makeup) ?? mySlots[0];
  const draftIt = (c: QueuedCard) => slot && onDraft({ cardId: c.cardId, name: c.name, passcode: c.passcode, detail: c.cardType }, slot);
  return (
    <section className={`room-plan${slot ? " can-pick" : ""}`} aria-label="Your draft plan">
      <div className="room-plan-head">
        <h5>Your plan</h5>
        <span className="room-plan-note">
          {slot ? (disabled ? "Revealing the last pick…" : "Tap a card to draft it") : open.length ? "The first card left is what an auto-pick takes" : ""}
          {gone > 0 && ` · ${gone} gone`}
        </span>
        <button className="link" onClick={onFullView}>Edit in the full view</button>
      </div>
      {open.length === 0 ? (
        <p className="room-empty">{plan.cards.length ? "Nothing left in your plan is still available." : "Your plan is empty: add cards in the full draft view."}</p>
      ) : (
        <ol className="room-plan-cards">
          {open.map((c, i) => (
            <li key={c.cardId}>
              {slot ? (
                <button className="room-plan-card" onClick={() => draftIt(c)} disabled={disabled} title={`Draft ${c.name}`}>
                  <CardImage passcode={c.passcode} size="small" alt="" />
                  <span className="room-plan-n">{i + 1}</span>
                </button>
              ) : (
                <CardPreview cardId={c.cardId}>
                  <span className="room-plan-card">
                    <CardImage passcode={c.passcode} size="small" alt="" />
                    <span className="room-plan-n">{i + 1}</span>
                  </span>
                </CardPreview>
              )}
              <span className="room-plan-name" title={c.name}>{c.name}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

// The commissioner's controls (pause, undo, timer) behind a ⋯ button beside the clock.
function CommishMenu({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => { if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false); };
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, [open]);
  return (
    <div className="room-menu" ref={ref}>
      <button className="ghost room-menu-btn" aria-expanded={open} aria-label="Commissioner controls" title="Commissioner controls" onClick={() => setOpen((o) => !o)}>⋯</button>
      {open && <div className="room-menu-pop">{children}</div>}
    </div>
  );
}

function SpeakerIcon({ muted }: { muted: boolean }) {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M4 9.5h3.5L12 5.5v13l-4.5-4H4z" fill="currentColor" stroke="none" />
      {muted ? <path d="M16 9.5l5 5M21 9.5l-5 5" /> : <><path d="M15.5 9a4 4 0 0 1 0 6" /><path d="M18 6.5a7.5 7.5 0 0 1 0 11" /></>}
    </svg>
  );
}

function GridIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 16 16" fill="currentColor" aria-hidden="true">
      <rect x="1" y="1" width="6" height="6" rx="1.2" /><rect x="9" y="1" width="6" height="6" rx="1.2" />
      <rect x="1" y="9" width="6" height="6" rx="1.2" /><rect x="9" y="9" width="6" height="6" rx="1.2" />
    </svg>
  );
}
