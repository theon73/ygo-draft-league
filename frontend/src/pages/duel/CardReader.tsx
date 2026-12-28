import { type PointerEvent, type ReactNode, createContext, useCallback, useContext, useEffect, useMemo, useRef } from "react";
import type { CardRef } from "../../api/duel";

/**
 * Reading a card on a phone (YGO-283). The card panel is far below the board there, and covered by a choice sheet, so
 * a card can be read where it is: press and hold any card, or tap the Read strip under a card in a sheet, and it opens
 * full screen over everything (the reader). With a mouse, hovering shows the card in the panel as before.
 */
export interface Reader {
  /** Opens the reader on a card (one whose face you know; a face-down card has nothing to read). */
  read: (card: CardRef) => void;
  /** Handlers that open the reader when a finger stays on the element; spread them on it. */
  hold: (card: CardRef) => HoldHandlers;
}

export interface HoldHandlers {
  onPointerDown: (e: PointerEvent) => void;
  onPointerMove: (e: PointerEvent) => void;
  onPointerUp: () => void;
  onPointerCancel: () => void;
  onPointerLeave: () => void;
}

const HOLD_MS = 450;
/** A finger that moves this far (px) is scrolling, not holding. */
const SLOP = 10;

const none: HoldHandlers = { onPointerDown: () => {}, onPointerMove: () => {}, onPointerUp: () => {}, onPointerCancel: () => {}, onPointerLeave: () => {} };
export const ReaderContext = createContext<Reader>({ read: () => {}, hold: () => none });

export function useReader(): Reader {
  return useContext(ReaderContext);
}

/** The reader's context for a duel page: `open` shows a card full screen. */
export function useReaderValue(open: (card: CardRef) => void): Reader {
  const timer = useRef<number | null>(null);
  const start = useRef<{ x: number; y: number } | null>(null);
  const stop = useCallback(() => {
    if (timer.current !== null) window.clearTimeout(timer.current);
    timer.current = null;
    start.current = null;
  }, []);
  useEffect(() => stop, [stop]);
  return useMemo<Reader>(() => ({
    read: (card) => { if (card.code) open(card); },
    hold: (card) => card.code ? {
      onPointerDown: (e) => {
        if (e.pointerType !== "touch") return;   // a mouse hovers to read
        stop();
        start.current = { x: e.clientX, y: e.clientY };
        timer.current = window.setTimeout(() => {
          timer.current = null;
          swallowNextClick();
          navigator.vibrate?.(10);
          open(card);
        }, HOLD_MS);
      },
      onPointerMove: (e) => {
        const s = start.current;
        if (s && Math.hypot(e.clientX - s.x, e.clientY - s.y) > SLOP) stop();
      },
      onPointerUp: stop,
      onPointerCancel: stop,
      onPointerLeave: stop,
    } : none,
  }), [open, stop]);
}

/** The finger lifting after a hold would "click" the card (and open its menu): that one click is dropped. */
function swallowNextClick() {
  const drop = (e: Event) => {
    e.preventDefault();
    e.stopPropagation();
    window.removeEventListener("click", drop, true);
  };
  window.addEventListener("click", drop, true);
  // A finger that lifts outside the card sends no click: forget it after a moment.
  window.setTimeout(() => window.removeEventListener("click", drop, true), 800);
}

/**
 * A card in a choice sheet, with a Read strip under it on touch screens (the stylesheet hides it where there's a mouse).
 * Holding the card opens the reader too.
 */
export function Readable({ card, children }: { card: CardRef; children: ReactNode }) {
  const reader = useReader();
  if (!card.code) return <>{children}</>;
  return (
    <div className="duel-pick-wrap" {...reader.hold(card)}>
      {children}
      <button type="button" className="duel-pick-read" onClick={() => reader.read(card)}
        aria-label={`Read ${card.name ?? "the card"}`}>Read</button>
    </div>
  );
}

/** The reader: one card full screen, over the board and any sheet. Closes on its button, Escape or a tap outside it. */
export function CardReader({ onClose, children }: { onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    ref.current?.querySelector<HTMLButtonElement>(".duel-reader-close")?.focus({ preventScroll: true });
    const key = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    document.addEventListener("keydown", key);
    return () => document.removeEventListener("keydown", key);
  }, [onClose]);
  return (
    <div className="duel-reader-layer" onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div ref={ref} className="duel-reader" role="dialog" aria-modal="true" aria-label="Card">
        {children}
        <button type="button" className="duel-reader-close" onClick={onClose}>Close</button>
      </div>
    </div>
  );
}
