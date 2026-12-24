import type { CardDetail } from "../../api/client";

/**
 * The card panel's facts (YGO-241): the colour of a card's frame for its type chip, its other chips (Attribute, Type,
 * Level…) and its ATK and DEF tiles. Free of React so it can be tested.
 */
export type Frame = "effect" | "normal" | "spell" | "trap" | "fusion" | "ritual" | "synchro" | "xyz" | "link" | "token";

/** A card type's frame: an Extra Deck or Ritual frame wins over Effect ("Synchro Tuner Monster", "Pendulum Effect Fusion Monster"). */
export function frameOf(cardType: string): Frame {
  const t = cardType.toLowerCase();
  if (t.includes("spell")) return "spell";
  if (t.includes("trap")) return "trap";
  if (t.includes("token")) return "token";
  if (t.includes("link")) return "link";
  if (t.includes("xyz")) return "xyz";
  if (t.includes("synchro")) return "synchro";
  if (t.includes("fusion")) return "fusion";
  if (t.includes("ritual")) return "ritual";
  if (t.includes("normal")) return "normal";
  return "effect";
}

type Facts = Pick<CardDetail, "cardType" | "attribute" | "race" | "level" | "rank" | "linkRating" | "pendulumScale" | "atk" | "def">;

/** The chips after the card type: Attribute, Type (a Spell's or Trap's kind), Rank / LINK / Level, Pendulum Scale. */
export function chipsOf(card: Facts): string[] {
  const out: string[] = [];
  if (card.attribute) out.push(card.attribute);
  if (card.race) out.push(card.race);
  if (card.rank) out.push(`Rank ${card.rank}`);
  else if (card.linkRating) out.push(`LINK-${card.linkRating}`);
  else if (card.level) out.push(`Level ${card.level}`);
  if (card.pendulumScale !== null && card.pendulumScale !== undefined) out.push(`Scale ${card.pendulumScale}`);
  return out;
}

export interface Stat {
  label: "ATK" | "DEF";
  /** What the tile shows: the monster's value now when it is face-up on the field, else the printed one ("?" when the card prints none). */
  value: string;
  /** Set when the value now differs from the printed one: which way, and the printed value to show beside it. */
  change?: "up" | "down";
  printed?: number;
}

/**
 * A monster's ATK and DEF tiles (a Link Monster has no DEF; a Spell or Trap has neither). `live` is the monster on
 * the field, face-up: its values now replace the printed ones.
 */
export function statsOf(card: Facts, live?: { attack: number; defense: number } | null): Stat[] {
  const frame = frameOf(card.cardType);
  if (frame === "spell" || frame === "trap") return [];
  const tile = (label: Stat["label"], printed: number | null, now: number | undefined): Stat => {
    if (now === undefined) return { label, value: printed === null ? "?" : String(printed) };
    if (printed === null || now === printed) return { label, value: String(now) };
    return { label, value: String(now), change: now > printed ? "up" : "down", printed };
  };
  const out = [tile("ATK", card.atk, live?.attack)];
  if (!card.linkRating) out.push(tile("DEF", card.def, live?.defense));
  return out;
}
