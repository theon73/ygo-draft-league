import type { ReactNode } from "react";
import CardImage from "../../components/CardImage";
import { type Board, type BoardCard, type CardRef, LOCATION, type Side, isDefense, isFaceDown } from "../../api/duel";

/** A place on the field, as prompts name it: whose (seat), which location, which zone. */
export function placeKey(controller: number, location: number, sequence: number): string {
  return `${controller}:${location}:${sequence}`;
}

export function cardKey(c: CardRef): string {
  return placeKey(c.controller, c.location, c.sequence);
}

export type Pile = "graveyard" | "banished";

interface Props {
  board: Board;
  /** Cards you can do something with now (gold outline). */
  actionable: Set<string>;
  /** Empty zones you can pick now (SelectPlace). */
  pickableZones: Set<string>;
  /** Zones already picked in a multi-zone SelectPlace. */
  pickedZones: Set<string>;
  focused: string | null;
  onCard: (card: BoardCard) => void;
  onZone: (key: string) => void;
  onPile: (seat: number, pile: Pile) => void;
}

/**
 * The field as you see it: the opponent's side at the top, turned towards you (their leftmost zone is on your right),
 * yours at the bottom, and your hand under it. Each side: five Monster Zones, five Spell & Trap Zones, the Field Zone
 * on the left, the Graveyard, banished cards, Deck and Extra Deck on the right. The Extra Monster Zones (Master Rule 5)
 * show between the sides only when one is in use or can be picked.
 */
export default function Field(props: Props) {
  const { board } = props;
  const me = board.seat, them = 1 - board.seat;
  const showExtraZones =
    [5, 6].some((i) => board.me.monsters[i] || board.opponent.monsters[i]) ||
    [5, 6].some((i) => props.pickableZones.has(placeKey(me, LOCATION.MZONE, i)) || props.pickableZones.has(placeKey(them, LOCATION.MZONE, i)));

  return (
    <div className="duel-field">
      <HandBacks count={board.opponent.handCount} />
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
      <SideRows side={board.me} seat={me} mine {...props} />
      <div className="duel-hand" aria-label="Your hand">
        {board.me.hand.map((c) => (
          <CardSlot key={c.sequence} card={c} mine {...props} />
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
      <span className="duel-zone-spacer" />
      {order.map((i) => (
        <Zone key={i} card={side.monsters[i]} zone={placeKey(seat, LOCATION.MZONE, i)} label="Monster" {...props} />
      ))}
      <PileButton label="Graveyard" cards={side.graveyard} onClick={() => props.onPile(seat, "graveyard")} />
    </div>
  );
  const spells = (
    <div className="duel-row">
      <Zone card={side.spells[5]} zone={placeKey(seat, LOCATION.SZONE, 5)} label="Field" {...props} />
      {order.map((i) => (
        <Zone key={i} card={side.spells[i]} zone={placeKey(seat, LOCATION.SZONE, i)} label="Spell/Trap" {...props} />
      ))}
      <PileButton label="Banished" cards={side.banished} onClick={() => props.onPile(seat, "banished")} />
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
  if (card) return <CardSlot {...props} card={card} mine={card.controller === props.board.seat} />;
  const pickable = props.pickableZones.has(zone);
  const picked = props.pickedZones.has(zone);
  return (
    <button
      type="button"
      className={`duel-zone ${pickable ? "pickable" : ""} ${picked ? "picked" : ""}`}
      disabled={!pickable}
      onClick={() => props.onZone(zone)}
      aria-label={pickable ? `Pick this ${props.label} Zone` : `Empty ${props.label} Zone`}
    />
  );
}

function CardSlot(props: Props & { card: BoardCard; mine: boolean }) {
  const { card } = props;
  const key = cardKey(card);
  const actionable = props.actionable.has(key);
  const focused = props.focused === key;
  const onField = card.location === LOCATION.MZONE || card.location === LOCATION.SZONE;
  const defense = onField && card.monster !== false && card.location === LOCATION.MZONE && isDefense(card.position);
  const faceDown = onField && isFaceDown(card.position);
  return (
    <button
      type="button"
      className={`duel-card ${actionable ? "actionable" : ""} ${focused ? "focused" : ""} ${defense ? "defense" : ""}`}
      onClick={() => props.onCard(card)}
      title={card.known ? card.name : "Face-down card"}
    >
      <CardFace card={card} faceDown={faceDown} />
      {card.location === LOCATION.MZONE && card.known && (
        <span className="duel-stats">{card.attack}/{card.defense}</span>
      )}
    </button>
  );
}

/** A card's picture: its artwork, or the back for a card you can't see. Your own face-down cards show dimmed. */
export function CardFace({ card, faceDown }: { card: CardRef & { known?: boolean }; faceDown?: boolean }) {
  if (!card.code || card.known === false) return <span className="duel-card-back" aria-label="Face-down card" />;
  return (
    <span className={`duel-card-face ${faceDown ? "set" : ""}`}>
      <CardImage passcode={card.code} size="small" alt={card.name ?? "Card"} />
    </span>
  );
}

function HandBacks({ count }: { count: number }) {
  return (
    <div className="duel-hand duel-hand-theirs" aria-label={`Opponent's hand: ${count} cards`}>
      {Array.from({ length: count }, (_, i) => (
        <span key={i} className="duel-card-back small" />
      ))}
    </div>
  );
}

function PileButton({ label, cards, onClick }: { label: string; cards: BoardCard[]; onClick: () => void }): ReactNode {
  const top = cards[cards.length - 1];
  return (
    <button type="button" className="duel-pile" onClick={onClick} title={`${label}: ${cards.length}`}>
      {top ? <CardFace card={top} /> : <span className="duel-zone-empty-pile" />}
      <span className="duel-pile-label">{label} {cards.length}</span>
    </button>
  );
}
