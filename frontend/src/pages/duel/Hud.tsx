import { type CSSProperties, type ReactNode, useEffect, useRef, useState } from "react";
import CardImage, { cardImageUrl } from "../../components/CardImage";
import PlayerAvatar from "../../components/PlayerAvatar";
import { anchors } from "./animations";

/**
 * A player as the duel screen shows them (YGO-240). `sub` is the line under the name: the deck a bot plays, or in a
 * league match the player's roster name (YGO-260). Never a person's deck: what someone brought is hidden until they
 * play it.
 */
export interface Player { name: string; sub?: string; avatar?: number | null }

/** Life Points a duel starts with; the bar is full at this many (or at the most a player has had, when that is more). */
const STARTING_LP = 8000;

/**
 * A player's panel (YGO-240): their picture, name, and Life Points with a bar. From tablet width up the two stand in the
 * board's left column, the opponent's at the top and yours at the bottom; on a phone each is a slim bar above and below
 * the field. The panel of the player whose turn it is is lit.
 *
 * A change to the Life Points shows here three ways (the number itself is drawn large over the field, `LifeChanges`):
 * the panel flashes red (or green for a gain), the number counts to its new value, and the bar keeps the lost part
 * lit for a moment before it drains, as a fighting game's health bar does.
 */
export function PlayerPanel({ player, mine, seat, lp, active, pops, countMs, extra }: {
  player: Player; mine: boolean; seat: number; lp: number; active: boolean;
  /** Under the name: the Report button for a player's uploaded sleeve or mat (YGO-279). */
  extra?: ReactNode;
  pops: { id: number; seat: number; change: number }[];
  /** How long the LP take to count to a new value; 0 jumps (a skip, or animations off). */
  countMs: number;
}) {
  const target = Math.max(0, lp);
  const shown = useCountTo(target, countMs);
  const most = useRef(STARTING_LP);
  most.current = Math.max(most.current, shown);
  // The bar's trail waits and then drains only when Life Points fall (and animations are on); a gain moves it at once.
  const last = useRef(target), falling = useRef(false);
  if (last.current !== target) {
    falling.current = target < last.current && countMs > 0;
    last.current = target;
  }
  const percent = (n: number) => `${Math.min(100, (n / most.current) * 100)}%`;
  const change = pops.find((p) => p.seat === seat);
  return (
    <div className={`duel-player ${mine ? "mine" : "theirs"} ${active ? "active" : ""}`}>
      <PlayerAvatar name={player.name} passcode={player.avatar} size="md" />
      <div className="duel-player-who">
        <span className="duel-player-name" title={player.name}>{player.name}</span>
        {player.sub && <span className="duel-player-sub" title={player.sub}>{player.sub}</span>}
        {extra}
      </div>
      <strong data-anchor={anchors.lp(seat)} className="duel-lp" aria-label={`${shown} Life Points`}>
        {shown} <small aria-hidden="true">LP</small>
      </strong>
      <span className="duel-lp-bar" aria-hidden="true">
        <span className={`duel-lp-trail ${falling.current ? "falling" : ""}`} style={{ width: percent(target) }} />
        <span className="duel-lp-fill" style={{ width: percent(shown) }} />
      </span>
      {/* Keyed by the change, so a second hit flashes again. */}
      {change && <span key={change.id} className={`duel-player-flash ${change.change < 0 ? "down" : "up"}`} aria-hidden="true" />}
    </div>
  );
}

/**
 * Life Points lost or gained (YGO-240), written large over the side of the field of the player they belong to: where
 * the attack lands, which is where a player is looking. Theo, 2026-12-23: beside the Life Points alone it was hard
 * to see when an attack hit. Each stays for as long as the animations keep it in `pops`.
 */
export function LifeChanges({ pops, seat }: { pops: { id: number; seat: number; change: number }[]; seat: number }) {
  return (
    <div className="duel-hits" aria-hidden="true">
      {pops.map((p) => (
        <span key={p.id} className={`duel-hit ${p.change < 0 ? "down" : "up"} ${p.seat === seat ? "mine" : "theirs"}`}>
          {p.change < 0 ? "−" : "+"}{Math.abs(p.change)}
        </span>
      ))}
    </div>
  );
}

/**
 * The turn (YGO-240), in the board's left column between the two players: its number and whose it is. `rail` is the
 * phases as a column under it, when the field's middle row holds Extra Monster Zones instead of them. Not on a phone,
 * where the top line says the turn.
 */
export function TurnMarker({ turn, whose, mine, rail }: { turn: number; whose: string; mine: boolean; rail?: ReactNode }) {
  return (
    <div className={`duel-turn-marker ${mine ? "mine" : "theirs"} ${rail ? "with-rail" : ""}`}>
      <div className="duel-turn-gem"><span>Turn</span><strong>{turn}</strong></div>
      <span className="duel-turn-whose">{whose}</span>
      {rail}
    </div>
  );
}

/** A number that counts to `target` over `ms` instead of jumping (the LP, YGO-115). */
function useCountTo(target: number, ms: number): number {
  const [value, setValue] = useState(target);
  const from = useRef(target);
  from.current = value;
  useEffect(() => {
    const start = from.current;
    if (start === target) return;
    if (ms <= 0) {
      setValue(target);
      return;
    }
    const t0 = performance.now();
    let frame = requestAnimationFrame(function tick(now) {
      const p = Math.min(1, (now - t0) / ms);
      const eased = 1 - (1 - p) ** 3;
      setValue(Math.round(start + (target - start) * eased));
      if (p < 1) frame = requestAnimationFrame(tick);
    });
    return () => cancelAnimationFrame(frame);
  }, [target, ms]);
  return value;
}

/**
 * An ace's intro (YGO-243): the first time a player summons their deck's ace in a duel, the board dims and a band in
 * that player's colour cuts across it with the card's artwork (in a slanted frame), its name and its ATK. Yours comes
 * in from the left, the opponent's from the right. It is one big button: a click skips it. `ms` is how long
 * it stays (the stylesheet's animations run on it); `art` false when card pictures are off.
 */
export function AceIntro({ ace, mine, owner, art, onSkip }: {
  ace: { code: number; name: string; atk: number | null; ms: number }; mine: boolean;
  /** "Your ace", "Alex's ace". */
  owner: string; art: boolean; onSkip: () => void;
}) {
  return (
    <button type="button" className={`duel-ace ${mine ? "mine" : "theirs"}`} onClick={onSkip}
      style={{ "--ace-ms": `${ace.ms}ms` } as CSSProperties} title="Click to skip"
      aria-label={`${owner}: ${ace.name}${ace.atk === null ? "" : `, ${ace.atk} ATK`}. Skip`}>
      <span className="duel-ace-band" aria-hidden="true">
        {/* --art: the same picture again, for the stylesheet to blur behind the whole one where the frame is wider. */}
        <span className="duel-ace-art" style={art ? { "--art": `url("${cardImageUrl(ace.code, "cover")}")` } as CSSProperties : undefined}>
          {art && <CardImage passcode={ace.code} size="cover" alt="" />}
        </span>
        <span className="duel-ace-text">
          <small>{owner}</small>
          <strong>{ace.name}</strong>
          {ace.atk !== null && <em>ATK <b>{ace.atk}</b></em>}
        </span>
      </span>
    </button>
  );
}
