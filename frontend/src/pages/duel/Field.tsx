import type { MouseEvent, ReactNode } from "react";
import CardImage from "../../components/CardImage";
import { TokenFace, drawnAsToken } from "./TokenCard";
import { type Board, type BoardCard, type CardRef, LOCATION, type Side, counterLabel, isDefense, isFaceDown } from "../../api/duel";
import type { LinkBadge } from "./useBoardAnimations";

/** A place on the field, as prompts name it: whose (seat), which location, which zone. */
export function placeKey(controller: number, location: number, sequence: number): string {
  return `${controller}:${location}:${sequence}`;
}

export function cardKey(c: CardRef): string {
  return placeKey(c.controller, c.location & 0x7f, c.sequence);
}

export type Pile = "graveyard" | "banished" | "extra";

/**
 * How a card or pile is lit up now: it has actions (gold outline), it can be chained (flashing), it can be picked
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
  /** Between the two sides: what's asked and the phases (YGO-114). */
  middle: ReactNode;
  /** Chain links on the field, by the activating card's place key (YGO-115). */
  links?: Map<string, LinkBadge>;
  /** Cards tied to the one under the pointer (YGO-123): its equip or equipped monster, its continuing targets. */
  linked?: Set<string>;
  /** Cards the chain's links target, by card key: the link numbers (YGO-123). */
  targeted?: Map<string, number[]>;
}

/**
 * The field as you see it: the opponent's side at the top, turned towards you (their leftmost zone is on your right),
 * yours at the bottom, and your hand under it. Each side: five Monster Zones, five Spell & Trap Zones, the Field Zone
 * on the left, the Graveyard and banished cards on the right. The Extra Monster Zones (Master Rule 5) show between the
 * sides only when one is in use or can be picked; the bar in the middle says what's asked.
 */
export default function Field(props: Props) {
  const { board } = props;
  const me = board.seat, them = 1 - board.seat;
  const showExtraZones =
    [5, 6].some((i) => board.me.monsters[i] || board.opponent.monsters[i]) ||
    [5, 6].some((i) => props.pickableZones.has(placeKey(me, LOCATION.MZONE, i)) || props.pickableZones.has(placeKey(them, LOCATION.MZONE, i)));

  return (
    <div className="duel-field">
      {/* A revealed duel or a replay (YGO-151) sends the opponent's hand: face up, read on hover like yours. */}
      {board.opponent.hand.length > 0 ? (
        <div className="duel-hand duel-hand-theirs revealed" aria-label={`Opponent's hand: ${board.opponent.handCount} cards`} data-anchor={`hand:${them}`}>
          {board.opponent.hand.map((c) => <CardSlot key={c.sequence} card={c} {...props} />)}
        </div>
      ) : <HandBacks count={board.opponent.handCount} seat={them} />}
      <SideRows side={board.opponent} seat={them} mine={false} {...props} />
      {showExtraZones && (
        <div className="duel-row duel-extra-zones">
          {/* The Extra Monster Zones are shared: the left one is your 5 and their 6, the right one your 6 and their 5. */}
          {[5, 6].map((i) => {
            const mine = board.me.monsters[i];
            const theirs = board.opponent.monsters[11 - i];
            const seat = mine ? me : theirs ? them : me;
            const seq = mine || !theirs ? i : 11 - i;
            return <Zone key={i} card={mine ?? theirs} zone={placeKey(seat, LOCATION.MZONE, seq)} label="Extra" {...props} />;
          })}
        </div>
      )}
      {props.middle}
      <SideRows side={board.me} seat={me} mine {...props} />
      <div className="duel-hand" aria-label="Your hand" data-anchor={`hand:${me}`}>
        {board.me.hand.map((c) => (
          <CardSlot key={c.sequence} card={c} {...props} />
        ))}
        {board.me.hand.length === 0 && <span className="muted">No cards in hand</span>}
      </div>
    </div>
  );
}

function SideRows(props: Props & { side: Side; seat: number; mine: boolean }) {
  const { side, seat, mine } = props;
  // Zones run 0..4 left to right from their owner's seat. The opponent sits across the table, so their rows are
  // mirrored in CSS (.duel-side-theirs .duel-row): their zone 0, Field Zone and Graveyard all land on the other side.
  const order = [0, 1, 2, 3, 4];
  const monsters = (
    <div className="duel-row">
      {/* Your Extra Deck (YGO-123): only you see its cards. The opponent's count is in their life bar, its cards only when
          revealed (YGO-151). */}
      {mine || (side.extra ?? []).length > 0 ? (
        <PileButton label="Extra Deck" anchor={`pile:${seat}:extra`} cards={side.extra ?? []} back mark={props.marks.get(`pile:${seat}:extra`)}
          onClick={(e) => props.onPile(seat, "extra", e)} onHover={() => {}} />
      ) : <span className="duel-zone-spacer" />}
      {order.map((i) => (
        <Zone key={i} card={side.monsters[i]} zone={placeKey(seat, LOCATION.MZONE, i)} label="Monster" {...props} />
      ))}
      <PileButton label="Graveyard" anchor={`pile:${seat}:graveyard`} cards={side.graveyard} mark={props.marks.get(`pile:${seat}:graveyard`)}
        onClick={(e) => props.onPile(seat, "graveyard", e)} onHover={props.onHover} />
    </div>
  );
  const spells = (
    <div className="duel-row">
      <Zone card={side.spells[5]} zone={placeKey(seat, LOCATION.SZONE, 5)} label="Field" {...props} />
      {order.map((i) => (
        <Zone key={i} card={side.spells[i]} zone={placeKey(seat, LOCATION.SZONE, i)} label="Spell/Trap" {...props} />
      ))}
      <PileButton label="Banished" anchor={`pile:${seat}:banished`} cards={side.banished} mark={props.marks.get(`pile:${seat}:banished`)}
        onClick={(e) => props.onPile(seat, "banished", e)} onHover={props.onHover} />
    </div>
  );
  return (
    <div className={`duel-side ${mine ? "duel-side-mine" : "duel-side-theirs"}`}>
      {mine ? <>{monsters}{spells}</> : <>{spells}{monsters}</>}
    </div>
  );
}

function Zone(props: Props & { card: BoardCard | null | undefined; zone: string; label: string }) {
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
    />
  );
}

function CardSlot(props: Props & { card: BoardCard }) {
  const { card } = props;
  const mark = props.marks.get(cardKey(card));
  const onField = card.location === LOCATION.MZONE || card.location === LOCATION.SZONE;
  const defense = onField && card.monster !== false && card.location === LOCATION.MZONE && isDefense(card.position);
  const faceDown = onField && isFaceDown(card.position);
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
  return (
    <button
      type="button"
      className={`duel-card ${mark ?? ""} ${defense ? "defense" : ""} ${linked ? "linked" : ""}`}
      data-anchor={anchor}
      onClick={(e) => props.onCard(card, e)}
      onMouseEnter={() => props.onHover(card)}
      onFocus={() => props.onHover(card)}
      aria-label={label}
    >
      {faceDown ? <span className="duel-card-back" /> : <CardFace card={card} />}
      {card.location === LOCATION.MZONE && card.known && !faceDown && (
        <span className="duel-stats">
          <span className="duel-stat-atk">{card.attack}</span>/<span className="duel-stat-def">{card.defense}</span>
        </span>
      )}
      {link && <span className={`duel-link ${link.state}`} title={`Chain Link ${link.link}`}>{link.link}</span>}
      {targetedBy && (
        <span className="duel-targeted" title={`Targeted by Chain Link ${targetedBy.join(", ")}`}>
          ◎{targetedBy.join(",")}
        </span>
      )}
      {(total > 0 || turns > 0) && (
        <span className="duel-badges">
          {total > 0 && <span className="duel-counter" title={counters.map(counterLabel).join(", ")}>●{total}</span>}
          {turns > 0 && <span className="duel-turns" title={`Turn count: ${turns}`}>Turn {turns}</span>}
        </span>
      )}
    </button>
  );
}

/** A card's picture: its artwork, the back for a card you can't see, or a token drawn as a token card (YGO-146). */
export function CardFace({ card }: { card: CardRef & { known?: boolean; type?: number } }) {
  if (!card.code || card.known === false) return <span className="duel-card-back" aria-label="Face-down card" />;
  if (drawnAsToken(card)) return <span className="duel-card-face"><TokenFace card={card} /></span>;
  return (
    <span className="duel-card-face">
      <CardImage passcode={card.code} size="small" alt={card.name ?? "Card"} />
    </span>
  );
}

function HandBacks({ count, seat }: { count: number; seat: number }) {
  return (
    <div className="duel-hand duel-hand-theirs" aria-label={`Opponent's hand: ${count} cards`} data-anchor={`hand:${seat}`}>
      {Array.from({ length: count }, (_, i) => (
        <span key={i} className="duel-card-back small" />
      ))}
    </div>
  );
}

function PileButton({ label, anchor, cards, mark, onClick, onHover, back }: {
  label: string; anchor: string; cards: BoardCard[]; mark?: Mark; onClick: (e: MouseEvent) => void; onHover: (c: CardRef) => void;
  /** A face-down pile (your Extra Deck): its top shows as a card back, as does a card banished face-down (YGO-141). */
  back?: boolean;
}) {
  const top = cards[cards.length - 1];
  return (
    <button type="button" className={`duel-pile ${mark ?? ""}`} onClick={onClick} title={`${label}: ${cards.length}`} data-anchor={anchor}
      onMouseEnter={() => top && onHover(top)}>
      {top ? (back || isFaceDown(top.position) ? <span className="duel-card-back duel-pile-back" /> : <CardFace card={top} />)
        : <span className="duel-zone-empty-pile" />}
      <span className="duel-pile-label">{label} {cards.length}</span>
    </button>
  );
}
