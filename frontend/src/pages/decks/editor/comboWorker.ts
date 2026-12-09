import type { Combo, DrawMark, LevelCost } from "../../../api/decks";
import { simulateAll, type ComboOdds, type SimCard } from "./combos";

// The Combos tab's simulation, off the page's main thread (YGO-135): 100,000 shuffles take from a few hundredths of a
// second to a few seconds, and the editor stays responsive meanwhile. Each request carries an id; the answer echoes it,
// so the tab can drop answers to requests it has since replaced.

export interface ComboRequest {
  id: number; main: SimCard[]; combos: Combo[]; draws: DrawMark[]; normalSummons: number[]; levelCosts: LevelCost[];
  groups: number[][];   // "any of" groups, as indices into `combos`
}
export interface ComboAnswer { id: number; odds: ComboOdds[]; groups: ComboOdds[] }

// `self` is typed as a window in this project's DOM-typed build; in a worker it's the worker's own scope.
const scope = self as unknown as { onmessage: ((e: MessageEvent<ComboRequest>) => void) | null; postMessage: (m: ComboAnswer) => void };

scope.onmessage = (e) => {
  const { id, main, combos, draws, normalSummons, levelCosts, groups } = e.data;
  const r = simulateAll(main, combos, groups, draws, normalSummons, levelCosts);
  scope.postMessage({ id, odds: r.combos, groups: r.groups });
};
