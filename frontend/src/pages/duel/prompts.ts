import { type Answer, type Board, type CardRef, LOCATION, type Prompt } from "../../api/duel";
import { cardKey, placeKey } from "./Field";

/** Something you can do with a card now: a button's label and the answer it sends. */
export interface Action {
  label: string;
  answer: Answer;
  card: CardRef;
}

/**
 * What the Main and Battle Phase prompts let you do, per card: clicking a card on the field or in your hand shows its
 * actions. The core numbers each action by kind and position in that kind's list (the duel service's AnswerCodec).
 */
export function cardActions(prompt: Prompt | null): Action[] {
  if (!prompt) return [];
  const out: Action[] = [];
  const add = (cards: CardRef[], label: string, action: number) =>
    cards.forEach((card, index) => out.push({ label, card, answer: { action, index } }));
  if (prompt.kind === "SelectIdleCmd") {
    add(prompt.summonable, "Normal Summon", 0);
    add(prompt.specialSummonable, "Special Summon", 1);
    add(prompt.repositionable, "Change position", 2);
    add(prompt.monsterSettable, "Set", 3);
    add(prompt.spellSettable, "Set", 4);
    prompt.activatable.forEach((a, index) =>
      out.push({ label: activateLabel(a.descriptionText), card: a.card, answer: { action: 5, index } }));
  } else if (prompt.kind === "SelectBattleCmd") {
    prompt.attackers.forEach((a, index) =>
      out.push({ label: a.canAttackDirectly ? "Attack (can attack directly)" : "Attack", card: a.card, answer: { action: 1, index } }));
    prompt.activatable.forEach((a, index) =>
      out.push({ label: activateLabel(a.descriptionText), card: a.card, answer: { action: 0, index } }));
  }
  return out;
}

function activateLabel(text?: string): string {
  return text ? `Activate: ${text}` : "Activate";
}

/** Cards on the field or in your hand: their actions are reached by clicking them; the rest get buttons in the panel. */
export function onBoard(c: CardRef): boolean {
  return c.location === LOCATION.HAND || c.location === LOCATION.MZONE || c.location === LOCATION.SZONE;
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
    if (local === 7 || local > 13) continue; // no zone; Pendulum Zones aren't shown
    const seat = bit < 16 ? prompt.player : 1 - prompt.player;
    out.add(local < 7 ? placeKey(seat, LOCATION.MZONE, local) : placeKey(seat, LOCATION.SZONE, local - 8));
  }
  return out;
}

/** A picked zone's key back into the answer's shape. */
export function zoneAnswer(key: string): { player: number; location: number; sequence: number } {
  const [player, location, sequence] = key.split(":").map(Number);
  return { player, location, sequence };
}

/** What the prompt asks, in a line: the panel's heading. */
export function promptTitle(prompt: Prompt, board: Board): string {
  switch (prompt.kind) {
    case "SelectIdleCmd":
      return board.phase === 0x100 ? "Main Phase 2: your move" : "Main Phase 1: your move";
    case "SelectBattleCmd":
      return "Battle Phase: attack or move on";
    case "SelectChain":
      return "Respond with a card?";
    case "SelectEffectYesNo":
      return "Use this effect?";
    case "SelectYesNo":
      return prompt.descriptionText ?? "Yes or no?";
    case "SelectOption":
      return "Choose one";
    case "SelectCard":
    case "SelectUnselectCard":
      return `Choose ${range(prompt.min, prompt.max)} card${prompt.max === 1 ? "" : "s"}`;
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
      return prompt.chain ? "Order these effects in the chain" : "Order these cards";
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

function range(min: number, max: number): string {
  return min === max ? `${min}` : `${min} to ${max}`;
}

export { cardKey };
