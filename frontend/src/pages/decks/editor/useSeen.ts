import { useState } from "react";

// How many cards seen the Odds and Combos tabs show (YGO-258): one choice for both, remembered in the browser.

const KEY = "deckEditor.seen";
const read = (): number => {
  try { const n = Number(localStorage.getItem(KEY)); return n >= 5 && n <= 10 ? n : 5; } catch { return 5; }
};

export function useSeen(): [number, (n: number) => void] {
  const [seen, setSeen] = useState(read);
  return [seen, (n) => { setSeen(n); try { localStorage.setItem(KEY, String(n)); } catch { /* private mode */ } }];
}

export const seenLabel = (n: number) => n === 5 ? "5 (opening hand, going first)" : n === 6 ? "6 (going second, or after one draw)" : `${n} (after ${n - 5} draws)`;
