import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import type { DraftSlot, DraftState, OnTheClock, PickableSlot } from "../../api/client";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import PlayerAvatar from "../../components/PlayerAvatar";
import { Sfx, type SoundName } from "../duel/sound";
import { Countdown, serverOffset, useRevealing } from "./DraftClock";
import Select from "../../components/Select";

// The draft workspace (YGO-177; the draft room of YGO-138 before it, from Theo's mockup). Who's up next down the left, the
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

/** Room (the pool, the pick in the middle) or Board (the whole board in their place), remembered per browser. */
type View = "room" | "board";
const VIEW_KEY = "draft.workspace";
const storedView = (): View => { try { return localStorage.getItem(VIEW_KEY) === "board" ? "board" : "room"; } catch { return "room"; } };

/**
 * The live draft as one workspace (YGO-177, from Theo's mock-up): the available cards on the left, the pick in the middle,
 * your plan and the recent picks on the right; Board swaps the pool and the middle for the whole board. It fits the window
 * from tablet width up (docs/ux-guidelines.md, workspaces) and stacks on a phone: one set of parts everywhere, so the two
 * can't drift apart.
 *
 * The middle shows the card you clicked, large, with Draft (on your pick) and Add to plan. Every draft goes through the
 * confirm dialog (usePick). A pick's reveal plays in the middle as before; the card you were looking at comes back after.
 */
export default function DraftWorkspace({ draft: d, pool, plan, board, selected, onClear, onDraft, onPlan, planned, picking, commish }: {
  draft: DraftState;
  pool: ReactNode; plan: ReactNode | null; board: ReactNode;
  selected: PickCard | null; onClear: () => void;
  onDraft: (c: PickCard, slot: PickableSlot) => void;
  onPlan: ((c: PickCard) => void) | null;   // null: you don't play in this draft
  planned: (cardId: number) => boolean;
  picking: boolean; commish: ReactNode;
}) {
  const { shown, phase, card } = useReveal(d);
  const revealing = useRevealing(d) || phase !== "idle";
  const c = shown.onTheClock;
  const seats = new Map(shown.seats.map((s) => [s.seat, s]));
  const mine = c != null && c.seat === shown.mySeat;
  const seat = c ? seats.get(c.seat) : undefined;
  const myOwed = shown.owed.filter((o) => o.seat === shown.mySeat);
  const [sound, setSound] = useSound();
  const [view, setViewState] = useState<View>(storedView);
  const setView = (v: View) => { setViewState(v); try { localStorage.setItem(VIEW_KEY, v); } catch { /* private mode */ } };
  // The slot a Draft fills: yours on the clock, a skipped one you owe, or (a commissioner) anyone's.
  const [chosen, setChosen] = useState<number | null>(null);
  const slot: PickableSlot | undefined = d.pickable.find((p) => p.overallPick === chosen)
    ?? d.pickable.find((p) => p.seat === d.mySeat && !p.makeup) ?? d.pickable.find((p) => p.seat === d.mySeat) ?? d.pickable[0];
  // A chime when it becomes your pick while you're watching.
  const wasMine = useRef(mine);
  useEffect(() => {
    if (mine && !wasMine.current && !document.hidden) sfx.play("yourTurn");
    wasMine.current = mine;
  }, [mine]);
  const showPick = selected && phase === "idle";

  return (
    <div className={`draft-workspace view-${view}`}>
      <div className="dw-bar">
        <span className="dw-status">
          {c ? <>Round {c.round} · Pick {c.overallPick} of {shown.totalPicks}</> : "Draft complete"}
          {" · "}{d.order === "SNAKE" ? "Snake" : "Linear"}{" · "}
          {d.held ? "Paused" : d.timer ? `${d.timer.seconds >= 60 ? `${Math.round(d.timer.seconds / 60)} min` : `${d.timer.seconds} sec`} a pick` : "No timer"}
          {" · "}{d.availableCards.toLocaleString()} left
        </span>
        <span className="layout-toggle dw-view" role="group" aria-label="Show">
          <button type="button" className={view === "room" ? "on" : ""} aria-pressed={view === "room"} onClick={() => setView("room")}
                  title="The available cards and the pick">Room</button>
          <button type="button" className={view === "board" ? "on" : ""} aria-pressed={view === "board"} onClick={() => setView("board")}
                  title="Every pick so far, by round and player">Board</button>
        </span>
        <button className={`ghost room-sound${sound ? "" : " off"}`} onClick={() => { setSound(!sound); if (!sound) sfx.play("shimmer"); }}
                aria-pressed={sound} title={sound ? "Sound on: click to mute" : "Sound off: click to turn on"}>
          <SpeakerIcon muted={!sound} />
        </button>
        {commish && <CommishMenu>{commish}</CommishMenu>}
      </div>

      <div className="dw-body">
        {view === "room" ? (
          <>
            <section className="dw-pool" aria-label="Available cards">{pool}</section>
            <section className="dw-center room-center" aria-label="On the clock">
              <div className="room-head">
                {c && (
                  <div className={`room-who${mine ? " mine" : ""}`}>
                    <PlayerAvatar name={c.displayName} passcode={seat?.avatar} size="lg" />
                    <div>
                      <span className="room-pickno">#{c.overallPick}{c.picksInTurn > 1 ? ` · ${c.pickInTurn} of ${c.picksInTurn}` : ""} · Round {c.round}</span>
                      <strong>{mine ? "You're up" : `${c.displayName} is up`}</strong>
                    </div>
                  </div>
                )}
                <div className={`room-clock${revealing ? " waiting" : ""}`}>
                  {d.held ? <div className="clock-time"><span className="clock-left">❚❚</span><span className="clock-caption">paused</span></div>
                    : d.timer && d.deadline ? <Countdown draft={d} timer={d.timer} deadline={d.deadline} />
                    : <div className="clock-time"><span className="clock-left small">No timer</span></div>}
                </div>
              </div>

              {showPick ? (
                <div className="dw-pick">
                  <button type="button" className="ghost sm dw-pick-close" onClick={onClear} aria-label="Put the card back" title="Put the card back">✕</button>
                  <CardImage passcode={selected.passcode} size="full" alt={selected.name} className="dw-pick-art" />
                  <strong className="dw-pick-name">{selected.name}</strong>
                  <span className="muted small dw-pick-detail">{selected.detail}</span>
                  {slot && d.pickable.length > 1 && (
                    <label className="inline-label small">Picking for{" "}
                      <Select className="sm" value={String(slot.overallPick)} onChange={(v) => setChosen(Number(v))}
                              options={d.pickable.map((p) => ({
                                value: String(p.overallPick), label: `#${p.overallPick} ${p.seat === d.mySeat ? "you" : p.displayName}`,
                                hint: p.makeup ? "skipped, make-up" : "on the clock",
                              }))} />
                    </label>
                  )}
                  <div className="dw-pick-actions">
                    {slot && (
                      <button className="primary" onClick={() => onDraft(selected, slot)} disabled={picking || revealing}
                              title={revealing ? "Revealing the last pick…" : undefined}>
                        Draft {selected.name}{slot.seat !== d.mySeat ? ` for ${slot.displayName}` : ""}
                      </button>
                    )}
                    {onPlan && (planned(selected.cardId)
                      ? <span className="muted small">In your plan</span>
                      : <button className={slot ? "" : "primary"} onClick={() => onPlan(selected)}>Add to plan</button>)}
                    {!slot && c && <span className="muted small">{c.displayName} is picking</span>}
                  </div>
                </div>
              ) : (
                <>
                  <RevealStage phase={phase} card={card} names={seats} clock={c} mySeat={shown.mySeat} />
                  <p className="room-status" aria-live="polite">
                    {phase !== "idle" && card ? <>{card.seat === shown.mySeat ? "You" : seats.get(card.seat)?.displayName} drafted <strong>{card.pick!.name}</strong></>
                      : d.held ? <>Paused{d.heldBy ? ` by ${d.heldBy}` : ""}</>
                      : mine ? <>Your pick: click a card in the pool or your plan to look at it, then draft it.</>
                      : c ? <>Waiting for {c.displayName}. Browse the pool and plan your next picks.</> : null}
                  </p>
                </>
              )}
              {myOwed.length > 0 && (
                <p className="room-owed">You owe {myOwed.length === 1 ? "a skipped pick" : `${myOwed.length} skipped picks`}: make {myOwed.length === 1 ? "it" : "them"} up from the pool or your plan.</p>
              )}
              <UpNext draft={shown} />
            </section>
          </>
        ) : (
          <section className="dw-board" aria-label="Draft board">{board}</section>
        )}
        <div className="dw-side">
          {plan && <section className="dw-plan" aria-label="Your draft plan">{plan}</section>}
          <RecentPicks draft={shown} />
        </div>
      </div>
    </div>
  );
}

// The card in the middle: face down, naming the pick on the clock and who's making it (YGO-259), then the reveal of the
// pick just made (its own number and drafter on the back as it turns).
function RevealStage({ phase, card, names, clock, mySeat }: {
  phase: Phase; card: DraftSlot | null; names: Map<number, DraftState["seats"][number]>; clock: OnTheClock | null; mySeat: number | null;
}) {
  const who = (seat: number) => (seat === mySeat ? "You" : names.get(seat)?.displayName);
  const active = phase !== "idle" && card;
  return (
    <div className={`reveal-stage phase-${phase}`}>
      <div className="reveal-backdrop" aria-hidden />
      <div className="reveal-slot">
        {active && (
          <div className="reveal-card picked" key={`pick-${card.overallPick}-${card.pick!.madeAt}`}>
            <div className="reveal-inner">
              <div className="reveal-face back"><CardBack pick={card.overallPick} who={who(card.seat)} mine={card.seat === mySeat} /></div>
              <div className="reveal-face front"><CardImage passcode={card.pick!.passcode} size="full" alt={card.pick!.name} /></div>
            </div>
          </div>
        )}
        {(!active || phase === "out") && (
          <div className={`reveal-card waiting${phase === "out" ? " incoming" : ""}`} key={phase === "out" ? "incoming" : "waiting"}>
            <div className="reveal-face back">{clock ? <CardBack pick={clock.overallPick} who={who(clock.seat)} mine={clock.seat === mySeat} /> : <CardBack />}</div>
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

/**
 * The face-down card (YGO-259, Theo's pick of the options: "on the clock, in foil"): the site's own card back (the
 * duel screen's pink and cyan diamond on violet) with a holo foil wash and a sheen that sweeps across while the pick
 * is waited for, and on a plate the pick's number and who makes it, underlined in cyan for you and pink for anyone else.
 * Drawn in the theme's colours; no Konami artwork or design. With no pick (the draft not running) it's the plain back.
 */
function CardBack({ pick, who, mine = false }: { pick?: number; who?: string; mine?: boolean }) {
  const id = useId().replace(/[^A-Za-z0-9_-]/g, "");
  const name = (who ?? "").toUpperCase();
  const long = name.length > 11;
  const diamond = (cx: number, cy: number, h: number) => (
    <>
      <path d={`M${cx} ${cy - h} L${cx + h} ${cy} L${cx} ${cy + h} L${cx - h} ${cy} Z`} className="pc-ring" strokeWidth={h * 0.2} />
      <path d={`M${cx} ${cy - h * 0.444} L${cx + h * 0.444} ${cy} L${cx} ${cy + h * 0.444} L${cx - h * 0.444} ${cy} Z`} className="pc-gem" />
    </>
  );
  return (
    <svg className="pick-card" viewBox="0 0 240 350" role="img" aria-label={pick === undefined ? "The next pick" : `Pick ${pick}${who ? `, ${who}` : ""}`}>
      <defs>
        <linearGradient id={`foil-${id}`} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" className="pc-stop-you" /><stop offset="0.35" className="pc-stop-opp" />
          <stop offset="0.65" className="pc-stop-gold" /><stop offset="1" className="pc-stop-you" />
        </linearGradient>
        <linearGradient id={`sheen-${id}`} x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="#fff" stopOpacity="0" /><stop offset="0.5" stopColor="#fff" stopOpacity="0.55" /><stop offset="1" stopColor="#fff" stopOpacity="0" />
        </linearGradient>
        <pattern id={`lattice-${id}`} width="22" height="22" patternUnits="userSpaceOnUse">
          <path d="M11 3 L19 11 L11 19 L3 11 Z" className="pc-lattice" />
        </pattern>
        <clipPath id={`clip-${id}`}><rect x="8" y="8" width="224" height="334" rx="10" /></clipPath>
      </defs>
      <rect x="4" y="4" width="232" height="342" rx="13" className="pc-frame" />
      <g clipPath={`url(#clip-${id})`}>
        <rect x="8" y="8" width="224" height="334" fill={`url(#foil-${id})`} opacity="0.28" />
        <rect x="14" y="14" width="212" height="322" rx="6" fill={`url(#lattice-${id})`} />
        <rect className="pc-sheen" x="-120" y="-40" width="90" height="440" fill={`url(#sheen-${id})`} />
      </g>
      {pick === undefined ? diamond(120, 175, 58) : (
        <>
          {diamond(120, 100, 40)}
          <rect x="42" y="164" width="156" height="164" rx="12" className="pc-plate" />
          <text x="120" y="194" textAnchor="middle" className="pc-label">PICK</text>
          <text x="120" y="256" textAnchor="middle" className="pc-number">{pick}</text>
          <rect x="64" y="280" width="112" height="3" rx="1.5" className={mine ? "pc-line you" : "pc-line opp"} />
          {who && <text x="120" y="310" textAnchor="middle" className="pc-name" {...(long ? { textLength: 140, lengthAdjust: "spacingAndGlyphs" } : {})}>{long ? `${name.slice(0, 16)}${name.length > 16 ? "…" : ""}` : name}</text>}
        </>
      )}
    </svg>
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
