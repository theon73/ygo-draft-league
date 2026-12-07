import { useCallback, useEffect, useRef, useState } from "react";
import { type Answer, type Declarable, type DuelState, type ServerMessage, duelApi } from "../../api/duel";

export type Connection = "connecting" | "open" | "reconnecting" | "closed";

/** How long each of the opponent's moves stays on screen during playback, at 100% speed. */
const STEP_MS = 550;

/**
 * A duel's socket (YGO-112). Asks the league app for a token, connects, and keeps the latest state. If the socket
 * drops (a closed laptop, a deploy), it reconnects with a fresh token after a short wait: the duel service replays the
 * duel from its log, so nothing is lost. An answer carries the state's `seq`, so a resent one can't apply twice.
 *
 * Playback: the service sends the opponent's moves as `steps` (your view after each one) before the state that waits
 * for you. They're shown one by one, STEP_MS apart at 100% `speed` (a percentage: 200 is twice as fast), then that
 * state; `skip` jumps to the end. Your prompt only appears
 * once playback is over, so you never answer a board you haven't seen.
 */
export function useDuelSocket(duelId: string, speed = 100) {
  const stepMs = useRef(STEP_MS);
  stepMs.current = STEP_MS * 100 / Math.max(10, speed);
  const [state, setState] = useState<DuelState | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [connection, setConnection] = useState<Connection>("connecting");
  const socket = useRef<WebSocket | null>(null);
  const stateRef = useRef<DuelState | null>(null); // the latest state received: answers use its seq
  const queue = useRef<DuelState[]>([]);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const [playing, setPlaying] = useState(false);
  const [declarable, setDeclarable] = useState<Declarable | null>(null);

  // Shows the next queued state now, then the one after it a step later, until the queue is empty.
  const playNext = useCallback(() => {
    const next = queue.current.shift();
    if (!next) {
      timer.current = null;
      setPlaying(false);
      return;
    }
    setState(next);
    if (queue.current.length) {
      setPlaying(true);
      timer.current = setTimeout(playNext, stepMs.current);
    } else {
      timer.current = null;
      setPlaying(false);
    }
  }, []);

  const enqueue = useCallback((states: DuelState[]) => {
    queue.current.push(...states);
    if (!timer.current) playNext();
  }, [playNext]);

  const skip = useCallback(() => {
    if (timer.current) clearTimeout(timer.current);
    timer.current = null;
    const last = queue.current[queue.current.length - 1];
    queue.current = [];
    if (last) setState(last);
    setPlaying(false);
  }, []);

  useEffect(() => {
    let stopped = false;
    let retries = 0;
    let timer: ReturnType<typeof setTimeout> | undefined; // the reconnect timer

    async function connect() {
      try {
        const { socketPath, token } = await duelApi.connection(duelId);
        if (stopped) return;
        const scheme = location.protocol === "https:" ? "wss" : "ws";
        const ws = new WebSocket(`${scheme}://${location.host}${socketPath}?token=${encodeURIComponent(token)}`);
        socket.current = ws;
        ws.onopen = () => {
          retries = 0;
          setConnection("open");
        };
        ws.onmessage = (e) => {
          const m = JSON.parse(e.data as string) as ServerMessage;
          if (m.type === "state") {
            stateRef.current = m;
            setError(null);
            enqueue([m]);
          } else if (m.type === "steps") {
            enqueue(m.steps);
          } else if (m.type === "declarable") {
            setDeclarable({ query: m.query, cards: m.cards });
          } else if (m.type === "error") {
            setError(m.message);
          }
        };
        ws.onclose = (e) => {
          if (socket.current === ws) socket.current = null;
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

    connect();
    return () => {
      stopped = true;
      clearTimeout(timer);
      socket.current?.close();
    };
  }, [duelId, enqueue]);

  const send = useCallback((message: Record<string, unknown>) => {
    const ws = socket.current;
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      setError("Not connected. Reconnecting…");
      return;
    }
    setError(null);
    ws.send(JSON.stringify(message));
  }, []);

  const answer = useCallback(
    (a: Answer) => {
      const s = stateRef.current;
      if (s) send({ type: "answer", seq: s.seq, answer: a });
    },
    [send],
  );

  const concede = useCallback(() => send({ type: "concede" }), [send]);
  /** For "declare a card name": the duel service answers with the allowed cards matching `query` (`declarable`). */
  const searchDeclarable = useCallback((query: string) => send({ type: "declarable", query }), [send]);

  return { state, error, connection, answer, concede, playing, skip, declarable, searchDeclarable, clearError: () => setError(null) };
}
