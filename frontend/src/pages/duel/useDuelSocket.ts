import { useCallback, useEffect, useRef, useState } from "react";
import { type Answer, type Declarable, type DuelState, type ServerMessage, duelApi } from "../../api/duel";

export type Connection = "connecting" | "open" | "reconnecting" | "closed";

/** How long each of the opponent's moves stays on screen during playback, at 100% speed. */
const STEP_MS = 550;

const NOT_CONNECTED = "Not connected. Reconnecting…";
/** The duel service's reply to an answer to a state that has moved on (DuelSessions.answer). */
const STALE_ANSWER = "that answer is out of date";

/**
 * How long an answer waits for the duel service's reply before the screen says so (YGO-302). A person's duel and the
 * normal bot reply within it; the hard bot plays its whole turn out first, which takes seconds.
 */
export const THINKING_MS = 600;

/** Which "respond?" the duel service asks you (YGO-235). */
export type ServerRespond = "auto" | "every" | "never";

/**
 * A duel's socket (YGO-112). Asks the league app for a token, connects, and keeps the latest state. If the socket
 * drops (a closed laptop, a deploy), it reconnects with a fresh token after a short wait: the duel service replays the
 * duel from its log, so nothing is lost. An answer carries the state's `seq`, so a resent one can't apply twice.
 *
 * Playback: the service sends the opponent's moves as `steps` (your view after each one) before the state that waits
 * for you. They're shown one by one, STEP_MS apart at 100% `speed` (a percentage: 200 is twice as fast), then that
 * state; `skip` jumps to the end. A state whose animations take longer (YGO-115: `holdFor`, given the state on screen
 * and the next) is held until they're done, your own included: `animating` is true meanwhile. Your prompt only appears
 * once playback and animations are over, so you never answer a board you haven't seen.
 *
 * `respond` (YGO-148, YGO-235): which "respond?" the duel service asks you: `auto` (those a card fits), `every` (your
 * Always or Bluff setting) or `never`. Sent on the socket's address when connecting, so it holds from the first prompt,
 * and again when it changes.
 *
 * `sent` (YGO-302): an answer has gone and the service hasn't replied yet. The service plays the bot's moves before it
 * replies, so with the hard bot this lasts while it thinks. `thinking`: the same, once it has lasted THINKING_MS.
 */
export function useDuelSocket(duelId: string, speed = 100, holdFor?: (shown: DuelState | null, next: DuelState) => number,
  enabled = true, respond: ServerRespond = "auto", connector?: () => Promise<{ socketPath: string; token: string }>) {
  // Where the token comes from: your own seat's, or a spectator's (YGO-193: the match's watch call).
  const getConnection = useRef(connector ?? (() => duelApi.connection(duelId)));
  getConnection.current = connector ?? (() => duelApi.connection(duelId));
  const respondRef = useRef(respond);
  respondRef.current = respond;
  const stepMs = useRef(STEP_MS);
  stepMs.current = STEP_MS * 100 / Math.max(10, speed);
  const hold = useRef(holdFor);
  hold.current = holdFor;
  /** The state on screen, and whether it came from a skip (shown at once, no animations). */
  const [shown, setShown] = useState<{ state: DuelState | null; instant: boolean }>({ state: null, instant: false });
  const onScreen = useRef<DuelState | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [connection, setConnection] = useState<Connection>("connecting");
  const socket = useRef<WebSocket | null>(null);
  const stateRef = useRef<DuelState | null>(null); // the latest state received: answers use its seq
  const queue = useRef<DuelState[]>([]);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const [playing, setPlaying] = useState(false);
  const [animating, setAnimating] = useState(false);
  const [declarable, setDeclarable] = useState<Declarable | null>(null);
  const [sent, setSent] = useState(false);
  const [thinking, setThinking] = useState(false);
  const thinkingTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  /** The service has replied (or the socket closed): the answer sent is no longer waiting. */
  const replied = useCallback(() => {
    if (thinkingTimer.current) clearTimeout(thinkingTimer.current);
    thinkingTimer.current = null;
    setSent(false);
    setThinking(false);
  }, []);

  // Shows the next queued state now, then the one after it once its step (and its animations) are over.
  const playNext = useCallback(() => {
    const next = queue.current.shift();
    if (!next) {
      timer.current = null;
      setPlaying(false);
      setAnimating(false);
      return;
    }
    const wait = hold.current?.(onScreen.current, next) ?? 0;
    onScreen.current = next;
    setShown({ state: next, instant: false });
    const more = queue.current.length > 0;
    const delay = more ? Math.max(stepMs.current, wait) : wait;
    setPlaying(more);
    setAnimating(wait > 0);
    timer.current = delay > 0 ? setTimeout(playNext, delay) : null;
    if (!timer.current) setAnimating(false);
  }, []);

  const enqueue = useCallback((states: DuelState[]) => {
    queue.current.push(...states);
    if (!timer.current) playNext();
  }, [playNext]);

  const skip = useCallback(() => {
    if (timer.current) clearTimeout(timer.current);
    timer.current = null;
    const last = queue.current[queue.current.length - 1] ?? onScreen.current;
    queue.current = [];
    onScreen.current = last;
    if (last) setShown({ state: last, instant: true });
    setPlaying(false);
    setAnimating(false);
  }, []);

  // Stops waiting for the animations of the state on screen (YGO-243: an ace's intro, skipped with a click): the next
  // queued state shows now, or your prompt if none is queued. Unlike `skip`, the states after it still play.
  const cut = useCallback(() => {
    if (!timer.current) return;
    clearTimeout(timer.current);
    timer.current = null;
    playNext();
  }, [playNext]);

  useEffect(() => {
    if (!enabled) return;   // a replay (YGO-125): no socket
    let stopped = false;
    let retries = 0;
    let timer: ReturnType<typeof setTimeout> | undefined; // the reconnect timer

    async function connect() {
      try {
        const { socketPath, token } = await getConnection.current();
        if (stopped) return;
        const scheme = location.protocol === "https:" ? "wss" : "ws";
        const how = respondRef.current === "auto" ? "" : `&respond=${respondRef.current}`;
        const ws = new WebSocket(`${scheme}://${location.host}${socketPath}?token=${encodeURIComponent(token)}${how}`);
        socket.current = ws;
        ws.onopen = () => {
          retries = 0;
          setConnection("open");
        };
        ws.onmessage = (e) => {
          const m = JSON.parse(e.data as string) as ServerMessage;
          if (m.type !== "declarable") replied();
          if (m.type === "state") {
            stateRef.current = m;
            // A new state clears "not connected", but not what the service said: an error it sends before closing
            // (YGO-118: the duel went back to its last saved move) must still be readable after the reconnect. Your
            // next answer, or OK, clears it.
            setError((e) => (e === NOT_CONNECTED ? null : e));
            enqueue([m]);
          } else if (m.type === "steps") {
            enqueue(m.steps);
          } else if (m.type === "declarable") {
            setDeclarable({ query: m.query, cards: m.cards });
          } else if (m.type === "error") {
            // A refused stale answer needs nothing from you: the fresh state comes right after it (YGO-183).
            if (m.message !== STALE_ANSWER) setError(m.message);
          }
        };
        ws.onclose = (e) => {
          if (socket.current === ws) socket.current = null;
          replied();   // a reconnect brings the state afresh
          if (stopped) return;
          // 1008: the service refused us (a void duel, a bad token): retrying won't help after a few tries.
          if (stateRef.current?.status === "FINISHED" || (e.code === 1008 && retries >= 3)) {
            setConnection("closed");
            return;
          }
          retry();
        };
      } catch {
        if (!stopped) retry();
      }
    }

    function retry() {
      setConnection("reconnecting");
      const wait = Math.min(15000, 1000 * 2 ** retries++);
      timer = setTimeout(connect, wait);
    }

    // Leaving the page for another site can keep it frozen in the browser's back/forward cache, and the browser goes on
    // answering the duel service's pings for it: you'd never count as gone (YGO-148). Close the socket when the page
    // is hidden that way; coming back reconnects (the retry's timer was frozen with the page and fires then).
    const hide = (e: PageTransitionEvent) => { if (e.persisted) socket.current?.close(); };
    window.addEventListener("pagehide", hide);
    connect();
    return () => {
      stopped = true;
      clearTimeout(timer);
      if (thinkingTimer.current) clearTimeout(thinkingTimer.current);
      window.removeEventListener("pagehide", hide);
      socket.current?.close();
    };
  }, [duelId, enqueue, enabled, replied]);

  const send = useCallback((message: Record<string, unknown>): boolean => {
    const ws = socket.current;
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      setError(NOT_CONNECTED);
      return false;
    }
    setError(null);
    ws.send(JSON.stringify(message));
    return true;
  }, []);

  // The state last answered: one answer per state (YGO-121). Two parts of the page can answer the same prompt in one
  // moment (a button and the auto-pass it switches on); the second would be refused as out of date. A refused answer
  // brings a fresh state, which can be answered again.
  const answeredState = useRef<DuelState | null>(null);
  const answer = useCallback(
    (a: Answer) => {
      const s = stateRef.current;
      if (!s || answeredState.current === s) return;
      answeredState.current = s;
      if (!send({ type: "answer", seq: s.seq, answer: a })) return;
      setSent(true);
      if (thinkingTimer.current) clearTimeout(thinkingTimer.current);
      thinkingTimer.current = setTimeout(() => setThinking(true), THINKING_MS);
    },
    [send],
  );

  const concede = useCallback(() => { send({ type: "concede" }); }, [send]);
  /** Claims the win over an opponent who has been away long enough (YGO-148). */
  const claim = useCallback(() => { send({ type: "claim" }); }, [send]);

  // A changed respond setting goes to the service at once (a reconnect sends it on the address).
  // `every` too, for a duel service from before YGO-235 (it reads only that).
  const sentRespond = useRef(respond);
  useEffect(() => {
    if (sentRespond.current === respond) return;
    sentRespond.current = respond;
    const ws = socket.current;
    if (ws && ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify({ type: "respond", mode: respond, every: respond === "every" }));
  }, [respond]);
  /** For "declare a card name": the duel service answers with the allowed cards matching `query` (`declarable`). */
  const searchDeclarable = useCallback((query: string) => { send({ type: "declarable", query }); }, [send]);

  return { state: shown.state, instant: shown.instant, error, connection, answer, concede, claim, playing, animating, skip, cut, declarable, searchDeclarable, sent, thinking, clearError: () => setError(null) };
}
