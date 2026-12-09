import { useEffect, useState } from "react";
import type { DraftState, PickTimer } from "../../api/client";

// The draft's clock, shared by the full view's banner and the draft room (YGO-138).

// How far the browser's clock is from the server's, per draft response: worked out the first time a response is seen,
// which is the render right after it arrives (SeasonDraftPage calls serverOffset on every render). Measuring at mount
// instead went wrong for views opened later on the same response (the full view after a while in the draft room): the
// response's serverTime was old by then, so "now" lagged, the reveal looked unfinished and the countdown was off.
const offsets = new WeakMap<DraftState, number>();
export function serverOffset(d: DraftState): number {
  let offset = offsets.get(d);
  if (offset === undefined) {
    offset = Date.parse(d.serverTime) - Date.now();
    offsets.set(d, offset);
  }
  return offset;
}

/** The server's "now" for this draft response, ticking every second. */
export function useServerNow(d: DraftState): number {
  const offset = serverOffset(d);
  const [now, setNow] = useState(() => Date.now() + offset);
  useEffect(() => {
    setNow(Date.now() + offset);
    const t = window.setInterval(() => setNow(Date.now() + offset), 1000);
    return () => window.clearInterval(t);
  }, [offset]);
  return now;
}

/** Whether the latest pick is still being revealed (YGO-138): nobody can pick until then. Flips back on its own. */
export function useRevealing(d: DraftState): boolean {
  const now = useServerNow(d);
  return !!d.revealUntil && Date.parse(d.revealUntil) > now;
}

// Time left on the pick, ticking every second. While the pick before is being revealed, the clock hasn't started: it
// shows the full time.
export function Countdown({ draft: d, timer, deadline }: { draft: DraftState; timer: PickTimer; deadline: string }) {
  const now = useServerNow(d);
  const left = Math.min(Date.parse(deadline) - now, timer.seconds * 1000);
  if (d.paused) {
    return (
      <div className="clock-time">
        <span className="clock-left small">Overnight</span>
        <span className="clock-caption">paused until {timer.pauseTo?.slice(0, 5)} ({d.timeZone.replaceAll("_", " ")})</span>
      </div>
    );
  }
  if (left <= 0) {
    return (
      <div className="clock-time overdue">
        <span className="clock-left">0:00</span>
        <span className="clock-caption">{timer.onExpiry === "WAIT" ? "time's up: waiting for the pick" : "time's up…"}</span>
      </div>
    );
  }
  return (
    <div className={`clock-time${left < 30_000 ? " overdue" : ""}`}>
      <span className="clock-left">{formatLeft(left)}</span>
      <span className="clock-caption">left to pick</span>
    </div>
  );
}

export function formatLeft(ms: number): string {
  const s = Math.ceil(ms / 1000);
  const d = Math.floor(s / 86400);
  const h = Math.floor((s % 86400) / 3600);
  const m = Math.floor((s % 3600) / 60);
  if (d > 0) return `${d}d ${h}h`;
  if (h > 0) return `${h}h ${m}m`;
  return `${m}:${String(s % 60).padStart(2, "0")}`;
}
