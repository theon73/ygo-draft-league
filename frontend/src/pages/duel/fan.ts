/**
 * Where a card sits in a fanned hand (YGO-239): turned a little more the further it is from the middle, and lower, as
 * cards held in a hand are. `turn` is in degrees (negative: to the left), `drop` in card widths.
 *
 * The turn between neighbours narrows as the hand grows, so the whole fan never opens past 28 degrees; the drop follows
 * the arc those turns make, and stops at 0.3 of a card's width, which is the room the hand's row keeps under its cards.
 */
export function fanOf(index: number, count: number): { turn: number; drop: number } {
  const fromMiddle = index - (count - 1) / 2;
  const step = count > 1 ? Math.min(MAX_STEP, MAX_SPREAD / (count - 1)) : 0;
  const round = (n: number) => Math.round(n * 1000) / 1000;
  return { turn: round(fromMiddle * step), drop: round(Math.min(MAX_DROP, fromMiddle * fromMiddle * step * ARC)) };
}

/** Degrees between two neighbours in a short hand. */
const MAX_STEP = 5;
/** Degrees from the first card to the last, however many there are. */
const MAX_SPREAD = 28;
/** The lowest a card sits, in card widths (the stylesheet's padding under the hand). */
const MAX_DROP = 0.3;
/** Card widths a card drops per degree of step and squared place from the middle: about a circle's arc. */
const ARC = 0.009;
