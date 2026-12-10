import type { Hand } from "../../api/duel";

/**
 * Rock, paper and scissors as drawn icons (YGO-148), in place of the hand emoji, which look different on every system
 * and clash with the dark theme. They're the objects rather than hands: a faceted stone, a folded sheet, open shears.
 * Line art in `currentColor` with a faint fill, so a button's colour (and its hover) carries into them.
 */
export default function RpsIcon({ hand, className = "rps-icon" }: { hand: Hand; className?: string }) {
  return (
    <svg className={className} viewBox="0 0 48 48" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2.4"
         strokeLinejoin="round" strokeLinecap="round">
      {hand === "ROCK" && (
        <>
          <path d="M8 31 L12 17 L24 9 L37 13 L42 27 L35 39 L17 40 Z" fill="currentColor" fillOpacity="0.16" />
          <path d="M12 17 L21 25 L24 9 M21 25 L37 13 M21 25 L17 40 M21 25 L42 27" strokeWidth="1.4" strokeOpacity="0.65" />
        </>
      )}
      {hand === "PAPER" && (
        <>
          <path d="M12 6 H29 L37 14 V42 H12 Z" fill="currentColor" fillOpacity="0.16" />
          <path d="M29 6 V14 H37" />
          <path d="M17 22 H32 M17 28 H32 M17 34 H27" strokeWidth="1.6" strokeOpacity="0.65" />
        </>
      )}
      {hand === "SCISSORS" && (
        <>
          <path d="M19.5 29 L34 5 L26.5 23.5 Z" fill="currentColor" fillOpacity="0.16" />
          <path d="M28.5 29 L14 5 L21.5 23.5 Z" fill="currentColor" fillOpacity="0.16" />
          <circle cx="15" cy="36" r="6" fill="currentColor" fillOpacity="0.16" />
          <circle cx="33" cy="36" r="6" fill="currentColor" fillOpacity="0.16" />
          <circle cx="24" cy="21.5" r="1.3" fill="currentColor" stroke="none" />
        </>
      )}
    </svg>
  );
}
