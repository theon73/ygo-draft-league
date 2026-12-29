import { type Answer, type Board, type CardRef, LOCATION, type Prompt, TYPE } from "../../api/duel";
import { cardKey, placeKey } from "./Field";

/** Something you can do with a card now: a menu item's label and the answer it sends. */
export interface Action {
  label: string;
  answer: Answer;
  card: CardRef;
  /** An attack: the answer is followed by a target to pick (YGO-114: the screen titles that pick). */
  attack?: boolean;
}

/**
 * What the Main and Battle Phase prompts and a "respond?" prompt let you do, per card: clicking the card opens a menu
 * of its actions. The core numbers each action by kind and position in that kind's list (the duel service's
 * AnswerCodec); a chain is answered with the effect's index.
 */
export function cardActions(prompt: Prompt | null): Action[] {
  if (!prompt) return [];
  const out: Action[] = [];
  const add = (cards: CardRef[], label: string, action: number) =>
    cards.forEach((card, index) => out.push({ label, card, answer: { action, index } }));
  if (prompt.kind === "SelectIdleCmd") {
    add(prompt.summonable, "Normal Summon", 0);
    // A card in a Pendulum Zone offered as a Special Summon is the Pendulum Summon (YGO-188): the core puts it on a Scale.
    prompt.specialSummonable.forEach((card, index) => out.push({
      label: card.location === LOCATION.SZONE ? "Pendulum Summon" : "Special Summon", card, answer: { action: 1, index } }));
    // YGO-225 (player feedback): a card's Activate before its Set.
    prompt.activatable.forEach((a, index) =>
      out.push({ label: activateLabel(a.descriptionText), card: a.card, answer: { action: 5, index } }));
    add(prompt.repositionable, "Change position", 2);
    add(prompt.monsterSettable, "Set", 3);
    add(prompt.spellSettable, "Set", 4);
  } else if (prompt.kind === "SelectBattleCmd") {
    prompt.attackers.forEach((a, index) =>
      out.push({ label: "Attack", card: a.card, answer: { action: 1, index }, attack: true }));
    prompt.activatable.forEach((a, index) =>
      out.push({ label: activateLabel(a.descriptionText), card: a.card, answer: { action: 0, index } }));
  } else if (prompt.kind === "SelectChain") {
    prompt.chains.forEach((a, index) => out.push({ label: activateLabel(a.descriptionText), card: a.card, answer: { index } }));
  }
  return numberAlike(out);
}

/**
 * YGO-265: a card whose script gives an effect no text is offered as a bare "Activate"; with two such effects
 * (or two alike texts) its menu held two identical items. Alike labels on one card are numbered in the core's order,
 * which follows the card's own effects.
 */
function numberAlike(actions: Action[]): Action[] {
  const count = new Map<string, number>();
  const key = (a: Action) => `${cardKey(a.card)}|${a.label}`;
  for (const a of actions) if (a.label.startsWith("Activate")) count.set(key(a), (count.get(key(a)) ?? 0) + 1);
  const seen = new Map<string, number>();
  return actions.map((a) => {
    const k = key(a);
    if ((count.get(k) ?? 0) < 2) return a;
    const n = (seen.get(k) ?? 0) + 1;
    seen.set(k, n);
    return { ...a, label: `${a.label} (${n} of ${count.get(k)})` };
  });
}

function activateLabel(text?: string): string {
  return text ? `Activate: ${text}` : "Activate";
}

/**
 * YGO-225: choosing Set can be taken back. The core asks for the zone only after the Set is sent, and has no way back
 * from there, so the zone is chosen first, here: your empty Main Monster Zones for a monster, your empty Spell & Trap
 * Zones for a Spell or Trap. Null when there's nothing to choose (a Field Spell goes to the Field Zone), or the action
 * isn't a Set.
 */
export function setZones(a: Action, board: Board): Set<string> | null {
  const kind = "action" in a.answer ? a.answer.action : null;
  if (kind !== 3 && kind !== 4) return null;
  const card = board.me.hand.find((c) => cardKey(c) === cardKey(a.card)) ?? a.card;
  if (kind === 4 && ((card.type ?? 0) & TYPE.FIELD) !== 0) return null;
  const zones = kind === 3 ? board.me.monsters.slice(0, 5) : board.me.spells.slice(0, 5);
  const out = new Set<string>();
  zones.forEach((c, seq) => { if (!c) out.add(placeKey(board.seat, kind === 3 ? LOCATION.MZONE : LOCATION.SZONE, seq)); });
  return out.size > 0 ? out : null;
}

/** Where a card shows on the screen: as itself on the field or in your hand, in a pile (yours: the Extra Deck too), or nowhere. */
export type Spot = { kind: "board" } | { kind: "pile"; key: string } | { kind: "none" };

export function spotOf(c: CardRef, board: Board): Spot {
  // YGO-300: an Xyz Monster's material (the overlay bit) is named by its monster's zone, so on the board every material
  // of one monster was the monster itself: clicking picked the first one again (Utopia the Lightning's "detach 2" never
  // reached 2). Materials are picked from the list instead, which tells them apart.
  if (c.location & 0x80) return { kind: "none" };
  const location = c.location & 0x7f;
  if (location === LOCATION.MZONE || location === LOCATION.SZONE) return { kind: "board" };
  if (location === LOCATION.HAND && c.controller === board.seat) return { kind: "board" };
  if (location === LOCATION.GRAVE) return { kind: "pile", key: pileKey(c.controller, "graveyard") };
  if (location === LOCATION.REMOVED) return { kind: "pile", key: pileKey(c.controller, "banished") };
  if (location === LOCATION.EXTRA && c.controller === board.seat) return { kind: "pile", key: pileKey(c.controller, "extra") };
  return { kind: "none" };
}

export function pileKey(seat: number, pile: "graveyard" | "banished" | "extra"): string {
  return `pile:${seat}:${pile}`;
}

/**
 * The zones a SelectPlace prompt allows, as field keys. {@code blockedZones} has a bit per zone that can't be picked:
 * bits 0-6 the asking player's Monster Zones, 8-15 their Spell & Trap Zones, and the same plus 16 for the opponent's.
 */
export function pickableZones(prompt: Prompt | null): Set<string> {
  const out = new Set<string>();
  if (!prompt || prompt.kind !== "SelectPlace") return out;
  for (let bit = 0; bit < 32; bit++) {
    if (prompt.blockedZones & (1 << bit)) continue;
    const local = bit % 16;
    if (local === 7) continue; // no zone (14 and 15: Master Rule 3's Pendulum Zones, YGO-189)
    const seat = bit < 16 ? prompt.player : 1 - prompt.player;
    out.add(local < 7 ? placeKey(seat, LOCATION.MZONE, local) : placeKey(seat, LOCATION.SZONE, local - 8));
  }
  return out;
}

/** A picked zone's key back into the answer's shape. */
/**
 * The zone "Leftmost free" picks (YGO-284, a phone's shortcut for a zone prompt): yours before the opponent's, a Main
 * Monster or Spell & Trap Zone (sequence 0 to 4, numbered left to right on your side) before an Extra Monster or
 * Pendulum Zone, then the lowest number. Null when none can be picked.
 */
export function leftmostZone(zones: Iterable<string>, seat: number): string | null {
  const rank = (key: string) => {
    const { player, sequence } = zoneAnswer(key);
    return (player === seat ? 0 : 100) + (sequence <= 4 ? 0 : 10) + sequence;
  };
  let best: string | null = null;
  for (const key of zones) if (best === null || rank(key) < rank(best)) best = key;
  return best;
}

export function zoneAnswer(key: string): { player: number; location: number; sequence: number } {
  const [player, location, sequence] = key.split(":").map(Number);
  return { player, location, sequence };
}

// ---- choosing cards

/**
 * A "choose cards" prompt, whichever kind: the cards, how many, and when the picks are complete. The same picks work
 * on the field (the cards light up where they are) or in a dialog (cards from a Graveyard or the Deck).
 */
export interface PickSpec {
  cards: CardRef[];
  min: number;
  max: number;
  cancelable: boolean;
  /** A line under each card: "counts as 2", "Level 4". */
  notes?: string[];
  /** Whether these picks can be confirmed. */
  ok: (picked: number[]) => boolean;
  /** A line about the picks so far, when there's more to it than a count. */
  status?: (picked: number[]) => string;
}

export function pickSpec(prompt: Prompt | null): PickSpec | null {
  if (!prompt) return null;
  switch (prompt.kind) {
    case "SelectCard": {
      const { min, max } = prompt;
      return { cards: prompt.cards, min, max, cancelable: prompt.cancelable,
        ok: (p) => p.length >= Math.max(min, 1) && p.length <= max };
    }
    case "SelectTribute": {
      // Tributes are counted by value, not cards: some monsters count as two. `min` is the value needed.
      const weights = prompt.cards.map((c) => c.releaseParam);
      const total = (p: number[]) => p.reduce((sum, i) => sum + weights[i], 0);
      const { min, max } = prompt;
      return {
        cards: prompt.cards.map((c) => c.card), min: 1, max, cancelable: prompt.cancelable,
        notes: weights.map((w) => (w > 1 ? `counts as ${w}` : "")),
        ok: (p) => p.length >= 1 && p.length <= max && total(p) >= min,
        status: weights.some((w) => w > 1) ? (p) => `Tributes ${total(p)} of ${min}` : undefined,
      };
    }
    case "SelectSum": {
      const must = prompt.mustSelect.map((c) => c.param);
      const params = prompt.cards.map((c) => c.param);
      const { target, atLeast } = prompt;
      return {
        cards: prompt.cards.map((c) => c.card),
        min: atLeast ? 1 : prompt.min, max: atLeast ? prompt.cards.length : prompt.max, cancelable: false,
        notes: params.map((p) => `Level ${sumValue(p)}`),
        ok: (p) => sumOk([...must, ...p.map((i) => params[i])], target, atLeast),
        status: (p) => `Total ${sumRange([...must, ...p.map((i) => params[i])])} of ${target}${atLeast ? " or more" : ""}`,
      };
    }
    default:
      return null;
  }
}

/** Adds or removes a pick, keeping at most {@code max}; with one to pick, a new pick replaces the old. */
export function togglePick(picked: number[], i: number, max: number): number[] {
  if (picked.includes(i)) return picked.filter((x) => x !== i);
  if (max === 1) return [i];
  return picked.length < max ? [...picked, i] : picked;
}

// ---- words

/**
 * The core's own strings for the yes/no questions it asks most (EDOPro's strings.conf `!system`); BabelCDB only has
 * the cards' strings, so the duel service can't label these.
 */
const SYSTEM_QUESTIONS: Record<number, string> = {
  30: "Continue the attack?",
  31: "Attack directly?",
};

/** What the prompt asks, in a line. */
export function promptTitle(prompt: Prompt, board: Board, attacking = false): string {
  switch (prompt.kind) {
    case "SelectIdleCmd":
      return board.phase === 0x100 ? "Main Phase 2: your move" : "Main Phase 1: your move";
    case "SelectBattleCmd":
      return "Battle Phase: attack or move on";
    case "SelectChain":
      return prompt.forced ? "Choose the next effect to chain" : "Respond with a card?";
    case "SelectEffectYesNo":
      return "Use this card's effect?";
    case "SelectYesNo":
      return prompt.descriptionText ?? SYSTEM_QUESTIONS[prompt.description] ?? "Yes or no?";
    case "SelectOption":
      return "Choose one";
    case "SelectCard":
      if (attacking) return "Choose the monster to attack";
      if (handLimitDiscard(prompt, board)) return `Discard down to 6 cards: choose ${range(prompt.min, prompt.max)}`;
      return choose(prompt.min, prompt.max, prompt.selectHint);
    case "SelectUnselectCard":
      return choose(prompt.min, prompt.max, prompt.selectHint);
    case "SelectTribute":
      return `Choose ${prompt.min === prompt.max ? prompt.min : `${prompt.min} to ${prompt.max}`} monster${prompt.max === 1 ? "" : "s"} to Tribute`;
    case "SelectSum":
      return `Choose cards adding up to ${prompt.target}${prompt.atLeast ? " or more" : ""}`;
    case "SelectPlace":
      return prompt.disableField
        ? `Choose ${prompt.count} zone${prompt.count === 1 ? "" : "s"} to disable`
        : `Choose a zone${prompt.count > 1 ? ` (${prompt.count})` : ""}`;
    case "SelectPosition":
      return `Choose a position${prompt.name ? ` for ${prompt.name}` : ""}`;
    case "SelectCounter":
      return `Remove ${prompt.count} counter${prompt.count === 1 ? "" : "s"}`;
    case "SortCards":
      return prompt.chain ? "Order these effects" : "Order these cards";
    case "AnnounceRace":
      return `Declare ${prompt.count} Monster Type${prompt.count === 1 ? "" : "s"}`;
    case "AnnounceAttribute":
      return `Declare ${prompt.count} Attribute${prompt.count === 1 ? "" : "s"}`;
    case "AnnounceCard":
      return "Declare a card name";
    case "AnnounceNumber":
      return "Declare a number";
    case "RockPaperScissors":
      return "Rock, paper, scissors";
  }
}

/**
 * The End Phase discard for the hand size limit: the core doesn't say why it asks (its hint isn't passed on), but in
 * your End Phase, with more than 6 cards in hand and every choice from your hand, that's what it is.
 */
function handLimitDiscard(prompt: Extract<Prompt, { kind: "SelectCard" }>, board: Board): boolean {
  return board.phase === 0x200 && board.turnPlayer === board.seat && board.me.hand.length > 6
    && prompt.cards.every((c) => c.location === LOCATION.HAND && c.controller === board.seat);
}

/**
 * What a card pick is for, from the hint its script gives just before it (YGO-121; the scripts' HINTMSG_* numbers,
 * worded here since the engine sends only the number): "to discard", "to Special Summon"...
 */
const PICK_PURPOSE: Record<number, string> = {
  500: "to Tribute", 501: "to discard", 502: "to destroy", 503: "to banish", 504: "to send to the Graveyard",
  505: "to return to the hand", 506: "to add to your hand", 507: "to return to the Deck", 508: "to Normal Summon",
  509: "to Special Summon", 510: "to Set", 513: "to attach as material", 518: "to equip", 519: "to detach", 520: "to take control of", 521: "to destroy instead",
  526: "to reveal", 527: "to place on the field", 528: "to change the position of", 531: "to Tribute",
  549: "to attack", 550: "whose effect to use", 551: "to target", 562: "whose Attribute to use", 563: "whose Type to use",
  564: "to name", 575: "to negate",
};
/** Hints that say what kind of card to pick rather than what for: "Choose 1 face-up card". */
const PICK_KIND: Record<number, string> = { 514: "face-up ", 515: "face-down ", 529: "of your ", 530: "of your opponent's " };

/** "Choose 1 card", worded by the pick's hint when it has one: "Choose 1 card to discard", "Choose 1 face-up card". */
function choose(min: number, max: number, hint?: number): string {
  const cards = `card${max === 1 ? "" : "s"}`;
  const purpose = hint !== undefined ? PICK_PURPOSE[hint] : undefined;
  const kind = hint !== undefined ? PICK_KIND[hint] : undefined;
  if (kind?.startsWith("of")) return `Choose ${range(min, max)} ${kind}${cards}`;
  return `Choose ${range(min, max)} ${kind ?? ""}${cards}${purpose ? ` ${purpose}` : ""}`;
}

function range(min: number, max: number): string {
  return min === max ? `${min}` : `${min} to ${max}`;
}

// ---- sums (Ritual Levels)

/**
 * Whether picked values add up as a sum selection needs (the core's select_sum checks, also in the duel service's Sums):
 * exactly {@code target}, each card counting as either of its values; or, when {@code atLeast}, reaching it with no card
 * to spare.
 */
function sumOk(params: number[], target: number, atLeast: boolean): boolean {
  if (params.length === 0) return false;
  if (!atLeast) {
    const reach = (i: number, left: number): boolean => {
      if (i === params.length) return left === 0;
      const a = params[i] & 0xffff, b = params[i] >>> 16;
      return (left >= a && reach(i + 1, left - a)) || (b > 0 && left >= b && reach(i + 1, left - b));
    };
    return reach(0, target);
  }
  let sum = 0, most = 0, smallest = Infinity;
  for (const p of params) {
    const a = p & 0xffff, b = p >>> 16;
    const low = b && b < a ? b : a;
    sum += low;
    most += Math.max(a, b);
    smallest = Math.min(smallest, low);
  }
  return most >= target && sum - smallest < target;
}

/** The total picked values can make: one number, or a range when a card counts two ways. */
function sumRange(params: number[]): string {
  let low = 0, high = 0;
  for (const p of params) {
    const a = p & 0xffff, b = p >>> 16;
    low += b ? Math.min(a, b) : a;
    high += b ? Math.max(a, b) : a;
  }
  return low === high ? `${low}` : `${low}–${high}`;
}

/** A sum selection's value: a Level, or two possible ones. */
function sumValue(param: number): string {
  const a = param & 0xffff, b = param >>> 16;
  return b ? `${a} or ${b}` : `${a}`;
}

export { cardKey };

// ---- the order choices are shown in

/** Monsters, then Spells, then Traps; a card of unknown kind last. */
function kindRank(c: CardRef): number {
  const t = c.type ?? 0;
  return t & TYPE.MONSTER ? 0 : t & TYPE.SPELL ? 1 : t & TYPE.TRAP ? 2 : 3;
}

/**
 * The order to show a choice's cards in, as indices into {@code cards} (YGO-201). The engine lists a Deck search in the
 * Deck's own order: its starting shuffle, which looks like a leak and is hard to scan. Cards from the Deck are shown
 * sorted instead: monsters, then Spells, then Traps, each by name, so copies sit together. Cards from anywhere else
 * keep the engine's order and come first (a search of "your hand or Deck" shows the hand's cards, then the Deck's).
 */
export function shownOrder(cards: CardRef[]): number[] {
  const indices = cards.map((_, i) => i);
  const fromDeck = (i: number) => cards[i].location === LOCATION.DECK;
  const deck = indices.filter(fromDeck).sort((a, b) => {
    const x = cards[a], y = cards[b];
    return kindRank(x) - kindRank(y) || (x.name ?? "").localeCompare(y.name ?? "") || a - b;
  });
  return [...indices.filter((i) => !fromDeck(i)), ...deck];
}

/**
 * The phases you can move to now (YGO-240), by short name, each with the answer that goes there: the Battle Phase from
 * a Main Phase, Main Phase 2 from the Battle Phase, and the End Phase (ending your turn) from either. Null: not now.
 * The phase track's buttons and the screen's two big buttons both come from this.
 */
export function phaseMoves(prompt: Prompt | null): { BP: Answer | null; M2: Answer | null; EP: Answer | null } {
  const idle = prompt?.kind === "SelectIdleCmd" ? prompt : null;
  const battle = prompt?.kind === "SelectBattleCmd" ? prompt : null;
  return {
    BP: idle?.canBattle ? { action: 6 } : null,
    M2: battle?.canMain2 ? { action: 2 } : null,
    EP: idle?.canEnd ? { action: 7 } : battle?.canEnd ? { action: 3 } : null,
  };
}

/**
 * Which of `prompt`'s phase moves `answer` is (YGO-302: the button you pressed shows it's on its way while the
 * opponent thinks), or null for any other answer.
 */
export function phaseMoveOf(prompt: Prompt | null, answer: Answer | null): "BP" | "M2" | "EP" | null {
  if (!answer) return null;
  const go = phaseMoves(prompt);
  const sent = JSON.stringify(answer);
  for (const k of ["BP", "M2", "EP"] as const) {
    const move = go[k];
    if (move && JSON.stringify(move) === sent) return k;
  }
  return null;
}
