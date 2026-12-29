import { useCallback, useEffect, useRef, useState } from "react";
import { type BroughtDeck, type DuelState, duelApi } from "../../api/duel";

/** How long each step stays on screen while playing, at 100% speed (as the live playback). */
const STEP_MS = 550;

export interface ReplayControls {
  turn: number;
  turns: number;
  /** The step on screen within the turn, from 0, and how many the turn has. */
  step: number;
  steps: number;
  paused: boolean;
  loading: boolean;
  /** On the last step of the last turn. */
  atEnd: boolean;
  jumps: number;
  play: () => void;
  pause: () => void;
  next: () => void;
  previous: () => void;
  goToTurn: (turn: number) => void;
}

/**
 * A finished duel's replay (YGO-125), from your seat: the duel service rebuilds it from its saved moves and sends one turn
 * at a time, as the views you had after each move. Shaped like `useDuelSocket` so the duel screen shows it unchanged:
 * there's never a prompt, and answering does nothing. Playing shows the steps one by one, STEP_MS apart at 100% `speed`,
 * each held while its animations run (`holdFor`), and goes on into the next turn; a jump (another turn, a step back)
 * shows its step at once, without animations. `enabled` false: nothing is fetched (the page is showing a live duel).
 */
export function useDuelReplay(duelId: string, enabled: boolean, speed = 100,
  holdFor?: (shown: DuelState | null, next: DuelState) => number) {
  const stepMs = useRef(STEP_MS);
  stepMs.current = (STEP_MS * 100) / Math.max(10, speed);
  const hold = useRef(holdFor);
  hold.current = holdFor;

  const [turn, setTurn] = useState(1);
  const [turns, setTurns] = useState(0);
  const [steps, setSteps] = useState<DuelState[]>([]);
  /** The turn `steps` belong to: until a new turn's steps arrive, they're still the last turn's. */
  const [loadedTurn, setLoadedTurn] = useState(0);
  const [index, setIndex] = useState(0);
  const [instant, setInstant] = useState(true);
  const [paused, setPaused] = useState(true);
  const [loading, setLoading] = useState(false);
  const [animating, setAnimating] = useState(false);
  /** Counts jumps (another turn, a step back): the page's log starts over at each. */
  const [jumps, setJumps] = useState(0);
  const [error, setError] = useState<string | null>(null);
  /** Both decks as brought, and their cards' names (YGO-154): the same in every turn. */
  const [decks, setDecks] = useState<{ me: BroughtDeck; opponent?: BroughtDeck } | null>(null);
  /** YGO-291: why the opponent's unseen cards are hidden (the match or the Gauntlet isn't over), if they are. */
  const [sealed, setSealed] = useState<"match" | "gauntlet" | null>(null);
  const [names, setNames] = useState<Record<string, string>>({});
  /** Where a turn's steps should start once loaded: its first step, or its last (stepping back into it). */
  const startAt = useRef<"first" | "last">("first");

  useEffect(() => {
    if (!enabled) return;
    let live = true;
    setLoading(true);
    duelApi.replay(duelId, turn)
      .then((r) => {
        if (!live) return;
        setTurns(r.turns);
        setSteps(r.steps);
        if (r.decks) setDecks(r.decks);
        setSealed(r.sealed ?? null);
        if (r.names) setNames((n) => ({ ...n, ...r.names }));
        setLoadedTurn(r.turn);
        setIndex(startAt.current === "last" ? Math.max(0, r.steps.length - 1) : 0);
        startAt.current = "first";
        setError(null);
      })
      .catch((e: Error) => live && setError(e.message))
      .finally(() => live && setLoading(false));
    return () => {
      live = false;
    };
  }, [duelId, turn, enabled]);

  // Theo's replay stopped at the start of the last turn: right after moving on to it, `steps` were still the previous
  // turn's, at their last step, which read as the end. Only the loaded turn's steps count.
  const ready = loadedTurn === turn && !loading;
  const atEnd = ready && turn >= turns && index >= steps.length - 1;

  // Playing: the next step after this one's time (and its animations), into the next turn at a turn's end.
  useEffect(() => {
    if (!enabled || paused || !ready || steps.length === 0) return;
    if (atEnd) {
      setPaused(true);
      return;
    }
    // As the live playback: a step stays at least STEP_MS, and until its own animations are done.
    const own = instant ? 0 : hold.current?.(index > 0 ? steps[index - 1] : null, steps[index]) ?? 0;
    const wait = Math.max(stepMs.current, own);
    const t = setTimeout(() => {
      setInstant(false);
      if (index + 1 < steps.length) setIndex(index + 1);
      else setTurn((x) => x + 1);
    }, wait);
    return () => clearTimeout(t);
  }, [enabled, paused, ready, steps, index, atEnd, instant]);

  // The step on screen holds for its animations: the page keeps its dialogs away meanwhile.
  useEffect(() => {
    if (instant || !enabled) {
      setAnimating(false);
      return;
    }
    const prev = index > 0 ? steps[index - 1] : null;
    const cur = steps[index];
    if (!cur) return;
    const wait = hold.current?.(prev, cur) ?? 0;
    setAnimating(wait > 0);
    if (wait <= 0) return;
    const t = setTimeout(() => setAnimating(false), wait);
    return () => clearTimeout(t);
  }, [index, steps, instant, enabled]);

  const goToTurn = useCallback((t: number) => {
    setInstant(true);
    setJumps((j) => j + 1);
    startAt.current = "first";
    setTurn(Math.max(1, Math.min(t, turns || 1)));
  }, [turns]);

  const next = useCallback(() => {
    setPaused(true);
    setInstant(false);
    if (index + 1 < steps.length) setIndex(index + 1);
    else if (turn < turns) setTurn(turn + 1);
  }, [index, steps.length, turn, turns]);

  const previous = useCallback(() => {
    setPaused(true);
    setInstant(true);
    setJumps((j) => j + 1);
    if (index > 0) setIndex(index - 1);
    else if (turn > 1) {
      startAt.current = "last";
      setTurn(turn - 1);
    }
  }, [index, turn]);

  const play = useCallback(() => {
    if (atEnd) {
      // From the start again.
      setInstant(true);
      setJumps((j) => j + 1);
      setIndex(0);
      startAt.current = "first";
      setTurn(1);
    }
    setPaused(false);
  }, [atEnd]);

  const controls: ReplayControls = {
    turn, turns, step: index, steps: steps.length, paused, loading: loading || !ready, atEnd, jumps,
    play, pause: () => setPaused(true), next, previous, goToTurn,
  };
  const noop = () => {};
  return {
    state: enabled ? steps[index] ?? null : null,
    instant,
    error,
    connection: "open" as const,
    answer: noop,
    concede: noop,
    claim: noop,
    playing: false,
    animating,
    skip: noop,
    cut: noop,   // a replay keeps its own pace: an intro skipped with a click just goes away
    declarable: null,
    searchDeclarable: noop,
    clearError: () => setError(null),
    controls,
    decks,
    sealed,
    names,
  };
}
