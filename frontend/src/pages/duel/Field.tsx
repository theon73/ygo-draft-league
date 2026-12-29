import { type CSSProperties, type MouseEvent, type ReactNode, useContext } from "react";
import CardImage from "../../components/CardImage";
import { TokenFace, drawnAsToken } from "./TokenCard";
import { type Board, type BoardCard, type CardRef, LOCATION, type Side, TYPE, counterLabel, isDefense, isFaceDown,
  scaleLabel } from "../../api/duel";
import type { LinkBadge } from "./useBoardAnimations";
import { anchors } from "./animations";
import { useReader } from "./CardReader";
import { fanOf } from "./fan";
import { backingFor, rgbTriple } from "../../components/ColourChoice";
import { CardBack, LookFill, LooksContext, backSeat } from "../../components/Look";

/** A place on the field, as prompts name it: whose (seat), which location, which zone. */
export function placeKey(controller: number, location: number, sequence: number): string {
  return `${controller}:${location}:${sequence}`;
}

export function cardKey(c: CardRef): string {
  return placeKey(c.controller, c.location & 0x7f, c.sequence);
}

/** "deck": a replay's Main Deck in order (YGO-154), opened from the life bar's deck count. */
export type Pile = "graveyard" | "banished" | "extra" | "deck";

/**
 * How a card or pile is lit up now: it has actions (lit outline), it can be chained (flashing), it can be picked
 * (outlined), it's picked, or it can be attacked.
 */
// "selectable", not "select": that is the Select drop-down's class (min-width 12rem), which widened pickable slots.
export type Mark = "action" | "chain" | "selectable" | "picked" | "target";

interface Props {
  board: Board;
  /** Cards and piles lit up now, by card key or pile key (prompts.pileKey). */
  marks: Map<string, Mark>;
  /** Empty zones you can pick now (SelectPlace). */
  pickableZones: Set<string>;
  /** Zones already picked in a multi-zone SelectPlace. */
  pickedZones: Set<string>;
  onCard: (card: BoardCard, e: MouseEvent) => void;
  /** The pointer is over a card (or a pile's top card): the side panel shows it. */
  onHover: (card: CardRef) => void;
  onZone: (key: string) => void;
  onPile: (seat: number, pile: Pile, e: MouseEvent) => void;
  /**
   * What's asked and whose turn (YGO-114): under your hand (YGO-225, player feedback: the buttons to confirm with sit by
   * your cards); it was above the opponent's side from YGO-154.
   */
  middle: ReactNode;
  /** The turn's phases: a column in the field's empty left edge, its bottom level with your Spell & Trap row's (YGO-154). */
  phases?: ReactNode;
  /** Chain links on the field, by the activating card's place key (YGO-115). */
  links?: Map<string, LinkBadge>;
  /** Cards tied to the one under the pointer (YGO-123): its equip or equipped monster, its continuing targets. */
  linked?: Set<string>;
  /** Cards the chain's links target, by card key: the link numbers (YGO-123). */
  targeted?: Map<string, number[]>;
  /** Face-down cards an effect just showed (YGO-183), by card key: they turn over for a moment, then back. */
  peeks?: Map<string, CardRef>;
  /**
   * The duel's rules preset (YGO-189), "MR1".."MR5" or "GOAT"; absent from duel services before it (MR5). Sets the zones:
   * Extra Monster Zones from Master Rule 4, and Master Rule 3's own Pendulum Zones.
   */
  ruleset?: string;
  /** A spectator's field (YGO-193): the bottom hand is hidden too, card backs like the top one's; names say whose it is. */
  spectator?: { bottom: string; top: string };
}

/** Master Rule 4 and 5 have Extra Monster Zones (YGO-189). */
export function hasExtraMonsterZones(ruleset?: string) {
  return !ruleset || ruleset === "MR4" || ruleset === "MR5";
}

/**
 * The field as you see it: the opponent's side at the top, turned towards you (their leftmost zone is on your right),
 * yours at the bottom, and your hand under it. Laid out like the modern mat (YGO-154, Theo): the Monster row has the
 * Field Zone on the left, then the Graveyard and the banished cards on the right; the Spell & Trap row has the Extra
 * Deck on the left and the Deck on the right. The two Extra Monster Zones sit between
 * the sides, over the 2nd and 4th Monster Zones; the bar under your hand says what's asked.
 */
export default function Field(props: Props) {
  const { board } = props;
  const me = board.seat, them = 1 - board.seat;
  const looks = useContext(LooksContext);

  // YGO-242: a light runs along the line between the sides each time the phase changes (its key restarts it), from
  // the turn player's end.
  const sweep = <span key={`${board.turn}:${board.phase}`} className={`duel-phase-sweep ${board.turnPlayer === board.seat ? "mine" : ""}`} aria-hidden="true" />;
  return (
    <div className="duel-field">
      {/* A revealed duel or a replay (YGO-151) sends the opponent's hand: face up, read on hover like yours. So does a hand an
          effect keeps public (YGO-183, Mind on Air), its hidden cards as backs. */}
      {board.opponent.hand.length > 0 ? (
        <div className="duel-hand duel-hand-theirs revealed" aria-label={`${props.spectator ? `${props.spectator.top}'s` : "Opponent's"} hand: ${board.opponent.handCount} cards`} data-anchor={`hand:${them}`}>
          {board.opponent.hand.map((c) => <CardSlot key={c.sequence} card={c} {...props} />)}
        </div>
      ) : <HandBacks count={board.opponent.handCount} seat={them} peeks={props.peeks} onHover={props.onHover}
            label={`${props.spectator ? `${props.spectator.top}'s` : "Opponent's"} hand`} />}
      {/* The mat (YGO-239): both sides and the row between them. It tilts away on a desktop; the hands stay upright. */}
      <div className="duel-mat">
      <SideRows side={board.opponent} seat={them} mine={false} {...props} />
      {hasExtraMonsterZones(props.ruleset) ? (
        <div className="duel-row duel-extra-zones">
          {sweep}
          {/* The Extra Monster Zones are shared: the left one is your 5 and their 6, the right one your 6 and their 5. Spacers
              keep them over your 2nd and 4th Monster Zones (an empty column and the Field Zone's come first). */}
          <span className="duel-zone-spacer" />
          <span className="duel-zone-spacer" />
          <span className="duel-zone-spacer" />
          {[5, 6].map((i) => {
            const mine = board.me.monsters[i];
            const theirs = board.opponent.monsters[11 - i];
            const seat = mine ? me : theirs ? them : me;
            const seq = mine || !theirs ? i : 11 - i;
            return (
              // YGO-239: an Extra Monster Zone is nobody's until a monster stands in it; then it takes its side's colour.
              <span key={i} className={`duel-extra-zone ${mine ? "mine" : theirs ? "theirs" : ""}`}
                    style={mine || theirs ? sideInk(looks.seats[seat]?.matColour ?? null) : undefined}>
                {i === 6 && <span className="duel-zone-spacer" />}
                <Zone card={mine ?? theirs} zone={placeKey(seat, LOCATION.MZONE, seq)} label="Extra Monster" caption={"Extra\nMonster\nZone"} short="EMZ" {...props} />
              </span>
            );
          })}
          <span className="duel-zone-spacer" />
          <span className="duel-zone-spacer" />
          <span className="duel-zone-spacer" />
        </div>
      ) : (
        // YGO-189: no Extra Monster Zones before Master Rule 4. The phases take the middle as a row, which frees your
        // side's corner for Master Rule 3's left Pendulum Zone.
        <div className="duel-row duel-middle-phases">{sweep}{props.phases}</div>
      )}
      <SideRows side={board.me} seat={me} mine {...props} />
      </div>
      {props.spectator && board.me.hand.length === 0 ? (
        // A spectator (YGO-193) sees neither hand: the bottom one is backs too, full-size like a player's own hand.
        <HandBacks count={board.me.handCount} seat={me} peeks={props.peeks} onHover={props.onHover} bottom
          label={`${props.spectator.bottom}'s hand`} />
      ) : (
        <div className="duel-hand" aria-label={props.spectator ? `${props.spectator.bottom}'s hand` : "Your hand"} data-anchor={`hand:${me}`}>
          {board.me.hand.map((c, i) => (
            <CardSlot key={c.sequence} card={c} fan={fanStyle(i, board.me.hand.length)} {...props} />
          ))}
          {board.me.hand.length === 0 && <span className="muted">No cards in hand</span>}
        </div>
      )}
      {props.middle}
    </div>
  );
}

function Banished(props: Props & { side: Side; seat: number }) {
  const { side, seat } = props;
  return (
    <PileButton seat={seat} label="Banished" anchor={`pile:${seat}:banished`} cards={side.banished} mark={props.marks.get(`pile:${seat}:banished`)}
      onClick={(e) => props.onPile(seat, "banished", e)} onHover={props.onHover} />
  );
}

function SideRows(props: Props & { side: Side; seat: number; mine: boolean }) {
  const { side, seat, mine } = props;
  const ink = useContext(LooksContext).seats[seat]?.matColour ?? null;
  // Banished is a column beyond the Graveyard (YGO-154, Theo); an empty column on the other edge matches it, so the two
  // sides' zones still line up once the opponent's rows are mirrored (9 columns).
  // Zones run 0..4 left to right from their owner's seat. The opponent sits across the table, so their rows are
  // mirrored in CSS (.duel-side-theirs .duel-row): their zone 0, Field Zone and Graveyard all land on the other side.
  const order = [0, 1, 2, 3, 4];
  const extraCards = side.extra ?? [];
  // Your Extra Deck (YGO-123), and the opponent's when revealed (YGO-151) or holding face-up cards (YGO-188: Pendulum
  // Monsters), open to their cards; otherwise just a count.
  const extraOpens = mine || extraCards.length > 0;
  // Master Rule 3's Pendulum Zones (YGO-189) are zones of their own (Spell & Trap 6 and 7), not the outer Spell & Trap
  // Zones: the left one beside the Field Zone, the right one beside the Deck, in the corners the modern mat leaves empty.
  const pendulumZones = props.ruleset === "MR3" || !!side.spells[6] || !!side.spells[7];
  const pendulum = (i: 6 | 7) => pendulumZones
    ? <Zone card={side.spells[i]} zone={placeKey(seat, LOCATION.SZONE, i)} label="Pendulum" caption={"Pendulum\nZone"} short="Pend" {...props} />
    : <span className="duel-zone-spacer" />;
  const monsters = (
    <div className="duel-row">
      {pendulum(6)}
      <Zone card={side.spells[5]} zone={placeKey(seat, LOCATION.SZONE, 5)} label="Field" caption={"Field\nZone"} short="Field" {...props} />
      {order.map((i) => (
        <Zone key={i} card={side.monsters[i]} zone={placeKey(seat, LOCATION.MZONE, i)} label="Monster" {...props} />
      ))}
      <PileButton seat={seat} label="Graveyard" anchor={`pile:${seat}:graveyard`} cards={side.graveyard} mark={props.marks.get(`pile:${seat}:graveyard`)}
        onClick={(e) => props.onPile(seat, "graveyard", e)} onHover={props.onHover} />
      <Banished {...props} />
    </div>
  );
  const spells = (
    <div className="duel-row">
      {/* Your side's empty corner holds the phases, growing upwards from this row's bottom (YGO-154). */}
      <span className="duel-zone-spacer duel-phase-cell">{mine && hasExtraMonsterZones(props.ruleset) && props.phases}</span>
      <PileButton seat={seat} label="Extra" anchor={anchors.extra(seat)} cards={extraCards} count={side.extraCount} back
        mark={props.marks.get(`pile:${seat}:extra`)} title={extraOpens ? undefined : "Extra Deck"}
        ring={mine && props.marks.get(`pile:${seat}:extra`) === "action"}
        onClick={extraOpens ? (e) => props.onPile(seat, "extra", e) : undefined} onHover={() => {}} />
      {order.map((i) => (
        <Zone key={i} card={side.spells[i]} zone={placeKey(seat, LOCATION.SZONE, i)} label="Spell/Trap" {...props} />
      ))}
      {/* The Deck (YGO-154): a count, and in a replay its cards in order; your own, live, what's left in it, sorted
          (YGO-305). Its top card when face-up (YGO-183, Convulsion of Nature), read on hover. */}
      <PileButton seat={seat} label="Deck" anchor={anchors.deck(seat)} cards={side.deckTop ? [side.deckTop] : []} count={side.deckCount}
        back={!side.deckTop} title={side.deck ? "Deck: see it in order" : side.deckCards ? "Deck: see what's left in it"
          : side.deckTop ? `Deck, ${side.deckTop.name ?? "top card"} on top` : "Deck"}
        onClick={side.deck || side.deckCards ? (e) => props.onPile(seat, "deck", e) : undefined}
        onHover={side.deckTop ? props.onHover : () => {}} />
      {pendulum(7)}
    </div>
  );
  return (
    <div className={`duel-side ${mine ? "duel-side-mine" : "duel-side-theirs"} ${ink ? "inked" : ""}`} style={sideInk(ink)}>
      <SideMat seat={seat} />
      {mine ? <>{monsters}{spells}</> : <>{spells}{monsters}</>}
    </div>
  );
}

/** A player's own colour for their half (YGO-280): its outlines, tints and labels, as the side's `--side`. */
function sideInk(ink: string | null): CSSProperties | undefined {
  return ink ? { "--side": rgbTriple(ink), "--side-backing": backingFor(ink) } as CSSProperties : undefined;
}

/**
 * A player's mat (YGO-279) under their half of the field: their upload, a card's art or a design, turned to face them
 * as a real one would (the opponent's is upside down to you). None: the plain field.
 */
function SideMat({ seat }: { seat: number }) {
  const looks = useContext(LooksContext);
  const mat = looks.seats[seat]?.mat;
  if (!mat) return null;
  return <LookFill look={mat} wide className={`duel-side-mat ${seat === looks.me ? "look-mine" : "look-theirs"}`} />;
}

function Zone(props: Props & { card: BoardCard | null | undefined; zone: string; label: string;
  /** Shown faintly in the zone while it's empty (YGO-154: the Field and Extra Monster Zones); "\n" breaks a line. */
  caption?: string;
  /** YGO-284: a phone's zone is too small for the caption at a size that can be read: this word instead (CSS picks). */
  short?: string }) {
  const { card, zone } = props;
  if (card) return <CardSlot {...props} card={card} />;
  const pickable = props.pickableZones.has(zone);
  const picked = props.pickedZones.has(zone);
  return (
    <button
      type="button"
      className={`duel-zone ${pickable ? "pickable" : ""} ${picked ? "picked" : ""}`}
      data-anchor={zone}
      disabled={!pickable}
      onClick={() => props.onZone(zone)}
      aria-label={pickable ? `Pick this ${props.label} Zone` : `Empty ${props.label} Zone`}
    >
      {props.caption && (
        <span className="duel-zone-caption" aria-hidden="true">
          {props.short ? <><span className="duel-caption-long">{props.caption}</span><span className="duel-caption-short">{props.short}</span></>
            : props.caption}
        </span>
      )}
    </button>
  );
}

/** A hand card's place in the fan (YGO-239), as the custom properties the stylesheet turns and lowers it by. */
function fanStyle(index: number, count: number): CSSProperties {
  const { turn, drop } = fanOf(index, count);
  return { "--fan-turn": `${turn}deg`, "--fan-drop": drop } as CSSProperties;
}

function CardSlot(props: Props & { card: BoardCard; fan?: CSSProperties }) {
  const { card } = props;
  const mark = props.marks.get(cardKey(card));
  const onField = card.location === LOCATION.MZONE || card.location === LOCATION.SZONE;
  const defense = onField && card.monster !== false && card.location === LOCATION.MZONE && isDefense(card.position);
  // An unknown card is a back too: the hidden rest of an opponent's hand that is partly public (YGO-183, Mind on Air).
  const faceDown = (onField && isFaceDown(card.position)) || !card.known;
  const peek = faceDown ? props.peeks?.get(cardKey(card)) : undefined;
  const reader = useReader();   // YGO-283: a finger held on the card opens it full screen
  // A face-down card is a card back for everyone, yours included: hover shows yours in the side panel.
  const label = faceDown ? (card.known ? `${card.name} (Set)` : "Face-down card") : card.known ? card.name : "Card";
  // The animations find cards on the field by place (not in your hand: its cards shift as it changes).
  const anchor = onField ? cardKey(card) : undefined;
  const link = anchor ? props.links?.get(anchor) : undefined;
  const linked = anchor ? props.linked?.has(anchor) : false;
  const targetedBy = anchor ? props.targeted?.get(anchor) : undefined;
  const counters = !faceDown ? card.counters ?? [] : [];
  const total = counters.reduce((n, c) => n + c.count, 0);
  const turns = !faceDown && card.turnCounter ? card.turnCounter : 0;
  // YGO-188: an Xyz Monster's materials, a Pendulum card's Scale while it is a Scale (in a Spell & Trap or Pendulum Zone).
  const materials = !faceDown && card.location === LOCATION.MZONE ? card.materials ?? [] : [];
  const scale = !faceDown && card.location === LOCATION.SZONE && (card.type & TYPE.PENDULUM) !== 0;
  return (
    <button
      type="button"
      className={`duel-card ${mark ?? ""} ${defense ? "defense" : ""} ${linked ? "linked" : ""}`}
      data-anchor={anchor}
      style={props.fan}
      onClick={(e) => props.onCard(card, e)}
      {...reader.hold(peek ?? card)}
      onMouseEnter={() => props.onHover(peek ?? card)}
      onFocus={() => props.onHover(peek ?? card)}
      aria-label={label}
    >
      {/* YGO-188: an Xyz Monster's materials, layered under it (up to 3 drawn; the list is top first, painted last). */}
      {materials.slice(0, 3).map((m, i) => ({ m, layer: i + 1 })).reverse().map(({ m, layer }) => (
        <span key={layer} className="duel-xyz-under" style={{ "--layer": layer } as CSSProperties} aria-hidden="true">
          <CardImage passcode={m.code} size="small" alt="" eager />
        </span>
      ))}
      {peek ? <Peek card={peek} seat={backSeat(card)} /> : faceDown ? <CardBack seat={backSeat(card)} /> : <CardFace card={card} />}
      {card.location === LOCATION.MZONE && card.known && !faceDown && (
        <span className="duel-stats">
          <span className="duel-stat-atk">{card.attack}</span><span className="duel-stat-sep">/</span><span className="duel-stat-def">{card.defense}</span>
        </span>
      )}
      {link && <span className={`duel-link ${link.state}`} title={`Chain Link ${link.link}`}>{link.link}</span>}
      {targetedBy && (
        <span className="duel-targeted" title={`Targeted by Chain Link ${targetedBy.join(", ")}`}>
          ◎{targetedBy.join(",")}
        </span>
      )}
      {(total > 0 || turns > 0 || scale) && (
        <span className="duel-badges">
          {total > 0 && <span className="duel-counter" title={counters.map(counterLabel).join(", ")}>●{total}</span>}
          {turns > 0 && <span className="duel-turns" title={`Turn count: ${turns}`}>Turn {turns}</span>}
          {scale && <span className="duel-scale" title={`Pendulum Scale ${scaleLabel(card)}`}>◂{scaleLabel(card)}▸</span>}
        </span>
      )}
    </button>
  );
}

/** Pile names shortened on a phone (YGO-236). */
const SHORT_PILE: Record<string, string> = { Graveyard: "GY", Banished: "Ban" };

/** A card's picture: its artwork, the back for a card you can't see, or a token drawn as a token card (YGO-146). */
export function CardFace({ card }: { card: CardRef & { known?: boolean; type?: number; owner?: number } }) {
  if (!card.code || card.known === false) return <CardBack seat={backSeat(card)} aria-label="Face-down card" />;
  if (drawnAsToken(card)) return <span className="duel-card-face"><TokenFace card={card} /></span>;
  return (
    <span className="duel-card-face">
      <CardImage passcode={card.code} size="small" alt={card.name ?? "Card"} eager />
    </span>
  );
}

function HandBacks({ count, seat, peeks, onHover, label = "Opponent's hand", bottom = false }: {
  count: number; seat: number; peeks?: Map<string, CardRef>; onHover: (c: CardRef) => void;
  label?: string;
  /** The bottom hand of a spectator's field (YGO-193): the size of a player's own hand. */
  bottom?: boolean;
}) {
  return (
    <div className={`duel-hand ${bottom ? "duel-hand-backs" : "duel-hand-theirs"}`} aria-label={`${label}: ${count} cards`} data-anchor={`hand:${seat}`}>
      {Array.from({ length: count }, (_, i) => {
        const peek = peeks?.get(placeKey(seat, LOCATION.HAND, i));
        return peek
          ? <span key={i} className="duel-hand-peek" onMouseEnter={() => onHover(peek)}><Peek card={peek} seat={seat} /></span>
          : <CardBack key={i} seat={seat} className={bottom ? "" : "small"} />;
      })}
    </div>
  );
}

/**
 * A face-down card an effect just showed (YGO-183: Mind Haxorz, Seal of the Ancients, a card drawn face-up): it turns
 * over to show its face, holds, and turns back, as a player shows a card at the table. The log keeps its name.
 */
function Peek({ card, seat }: { card: CardRef; seat: number }) {
  return (
    <span className="duel-peek" aria-label={`${card.name ?? "A card"}, shown for a moment`}>
      <span className="duel-peek-inner">
        <span className="duel-peek-side"><CardBack seat={seat} /></span>
        <span className="duel-peek-side duel-peek-face"><CardFace card={card} /></span>
      </span>
    </span>
  );
}

function PileButton({ seat, label, anchor, cards, count = cards.length, mark, onClick, onHover, back, title, ring }: {
  /** Whose pile: its card backs are in their sleeve (YGO-279). */
  seat: number;
  label: string; anchor: string; cards: BoardCard[]; mark?: Mark; onClick?: (e: MouseEvent) => void; onHover: (c: CardRef) => void;
  /** How many cards it holds, when its cards aren't all sent (a Deck, the opponent's Extra Deck). */
  count?: number;
  /**
   * A face-down pile (a Deck, an Extra Deck): a stack of card backs, deeper the more it holds (YGO-154). A card
   * banished face-down shows as a back too (YGO-141).
   */
  back?: boolean;
  title?: string;
  /** YGO-190: a summoning circle turning around it (the Extra Deck while something in it can be summoned). */
  ring?: boolean;
}) {
  const top = cards[cards.length - 1];
  const depth = count >= 20 ? 3 : count >= 6 ? 2 : count >= 2 ? 1 : 0;
  return (
    <button type="button" className={`duel-pile ${mark ?? ""} ${onClick ? "" : "still"}`} onClick={onClick} title={`${title ?? label}: ${count}`}
      data-anchor={anchor} onMouseEnter={() => top && onHover(top)} aria-disabled={!onClick || undefined}>
      {count === 0 ? <span className="duel-zone-empty-pile" />
        : back ? <CardBack seat={seat} className={`duel-pile-back duel-pile-stack depth-${depth}`} />
        : top && isFaceDown(top.position) ? <CardBack seat={backSeat(top)} className="duel-pile-back" />
        : top ? <CardFace card={top} /> : <span className="duel-zone-empty-pile" />}
      {/* YGO-236: a phone's zones are too narrow for "Graveyard 12": a short name there (CSS picks one). */}
      <span className="duel-pile-label">
        {SHORT_PILE[label] ? <><span className="duel-pile-long">{label}</span><span className="duel-pile-short">{SHORT_PILE[label]}</span></> : label} {count}
      </span>
      {ring && <SummonRing />}
    </button>
  );
}

/**
 * A summoning circle (YGO-190): two rings, a six-pointed star and runes-like ticks, turning slowly and glowing, drawn
 * around the Extra Deck while the engine offers a summon from it (an Xyz, Synchro or Fusion the board allows now).
 */
function SummonRing() {
  const ticks = Array.from({ length: 24 }, (_, i) => i * 15);
  return (
    <span className="duel-summon-ring" aria-hidden="true">
      <svg viewBox="-50 -50 100 100">
        <g className="duel-summon-ring-outer">
          <circle r="46" />
          <circle r="41" />
          {ticks.map((a) => <line key={a} x1="0" y1="-46" x2="0" y2={a % 45 === 0 ? -39 : -42.5} transform={`rotate(${a})`} />)}
        </g>
        <g className="duel-summon-ring-inner">
          <polygon points="0,-41 35.5,20.5 -35.5,20.5" />
          <polygon points="0,41 35.5,-20.5 -35.5,-20.5" />
          <circle r="20.5" />
        </g>
      </svg>
    </span>
  );
}
