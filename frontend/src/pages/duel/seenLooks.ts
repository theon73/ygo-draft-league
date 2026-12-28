import type { DuelLooks, LookView, SeatLooks } from "../../api/cosmetics";

// What a viewer sees of a duel's sleeves and mats (YGO-279): kept apart from looks.ts (which talks to the backend) so
// it can be tested without a browser (looks.test.ts).

export type OthersUploads = "show" | "standard";

/** An upload shown in place of the standard look, unless it's yours or you've hidden it. */
export function shown(look: LookView | null | undefined, own: boolean, others: OthersUploads, hidden: string[]): LookView | null {
  if (!look) return null;
  if (look.kind !== "upload" || own) return look;
  return others === "standard" || (look.key && hidden.includes(look.key)) ? null : look;
}

/**
 * Where this viewer sits: `player` the league app's number for them (the state's `player`: who the duel was made for,
 * 0 for a spectator), `seat` the engine's (the board's `seat`). They differ when player 1 goes first: the engine seats
 * whoever goes first at 0.
 */
export interface Seated { player: number; seat: number }

/**
 * Both seats' looks as this viewer sees them, by the engine's seat as the board draws them. The backend sends them by
 * the league app's player (`raw`).
 */
export function seenLooks(raw: DuelLooks, at: Seated, ownSeat: number | null, others: OthersUploads, hidden: string[]): [SeatLooks | null, SeatLooks | null] {
  const seat = (s: 0 | 1): SeatLooks | null => {
    const player = s === at.seat ? at.player : 1 - at.player;
    const l = raw[String(player) as "0" | "1"];
    if (!l) return null;
    const own = s === ownSeat;
    // Colours (YGO-280) aren't pictures: they always show.
    return { sleeve: shown(l.sleeve, own, others, hidden), mat: shown(l.mat, own, others, hidden),
      sleeveColour: l.sleeveColour ?? null, matColour: l.matColour ?? null };
  };
  return [seat(0), seat(1)];
}
