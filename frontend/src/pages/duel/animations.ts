import { type BoardCard, type CardRef, type DuelEvent, type DuelState, LOCATION, MSG, REASON, declared, isDefense, isFaceDown } from "../../api/duel";
import { isToken } from "./TokenCard";
import { placeKey } from "./Field";

/**
 * The duel's animations, planned (YGO-115). A state carries what happened since you last answered (`board.recent`);
 * the events new since the state before become a timeline of cues: a card flying between two places, a flip, an
 * attack's lunge, an LP change, a chain link's badge. `useBoardAnimations` plays a plan on the board. Planning is pure
 * (no DOM), so the socket can ask how long a state's animations take before it shows the next one.
 *
 * Places on screen are anchors: the `data-anchor` of an element in the board. A zone's anchor is its place key; piles,
 * hands, decks and LP have their own.
 */
export type Anchor = string;

export const anchors = {
  zone: (controller: number, location: number, sequence: number) => placeKey(controller, location, sequence),
  pile: (seat: number, pile: "graveyard" | "banished") => `pile:${seat}:${pile}`,
  hand: (seat: number) => `hand:${seat}`,
  deck: (seat: number) => `deck:${seat}`,
  extra: (seat: number) => `extra:${seat}`,
  lp: (seat: number) => `lp:${seat}`,
};

/** Where a card is drawn on screen; null for a place the board doesn't show (a token's nowhere, Xyz material). */
export function anchorOf(c: CardRef): Anchor | null {
  switch (c.location & 0x7f) {
    case LOCATION.MZONE: case LOCATION.SZONE: return anchors.zone(c.controller, c.location & 0x7f, c.sequence);
    case LOCATION.HAND: return anchors.hand(c.controller);
    case LOCATION.GRAVE: return anchors.pile(c.controller, "graveyard");
    case LOCATION.REMOVED: return anchors.pile(c.controller, "banished");
    case LOCATION.DECK: return anchors.deck(c.controller);
    case LOCATION.EXTRA: return anchors.extra(c.controller);
    default: return null;
  }
}

function onField(c: CardRef): boolean {
  const loc = c.location & 0x7f;
  return (c.location & 0x80) === 0 && (loc === LOCATION.MZONE || loc === LOCATION.SZONE);
}

/** How a flying card looks: its face (code 0 is a back), and turned sideways in Defense Position. */
/** How a flying card looks. `token`: drawn as a token card (YGO-146). */
export interface Look { code: number; name?: string; faceDown: boolean; defense: boolean; token?: boolean; st?: SpellTrap;
  /** Whose card (YGO-279): a face-down one flies in its owner's sleeve. */
  seat?: number }
/** A Spell or a Trap, when one lands face-up or is turned face-up: it has a sound of its own (YGO-248). */
export type SpellTrap = "spell" | "trap";

/** One thing to animate. Times are milliseconds from the state's arrival, already scaled by the speed. */
export type Cue =
  /**
   * A card flies from one place to another. `hold`: it was on the field, so it stays drawn where it was until it
   * leaves (the board already shows it gone). `shake`: destroyed by battle. `land`: on the field (the card there is
   * hidden until it lands), into a pile (which bumps), or away (a deck: it fades). Into a hand, `slot` is its place
   * there (YGO-141): the card in that slot is hidden until it lands on it, as on the field. `leave` (YGO-242): how a
   * card left the field when it didn't just move: destroyed (it shatters where it stood) or Tributed (it dissolves
   * upwards); a light then travels to where it went.
   */
  | { kind: "move"; at: number; dur: number; from: Anchor; to: Anchor; look: Look; hold: boolean; shake: number;
      land: "field" | "pile" | "away"; flash: boolean; slot?: number; leave?: "destroy" | "tribute" }
  /** A card on the field turns over; `before` is how it looked. */
  | { kind: "flip"; at: number; dur: number; anchor: Anchor; before: Look; st?: SpellTrap }
  /** A card on the field turns between Attack and Defense Position. */
  | { kind: "turn"; at: number; dur: number; anchor: Anchor; wasDefense: boolean; defense: boolean }
  /** An attack: the attacker lunges at its target, a monster or the opponent's LP. */
  | { kind: "attack"; at: number; dur: number; from: Anchor; to: Anchor }
  | { kind: "lp"; at: number; dur: number; seat: number; change: number; lp: number }
  /** A chain link: activated on a card (a badge appears; `anchor` null when the card isn't on the field), resolving, negated, or done. */
  | { kind: "chain"; at: number; dur: number; link: number; anchor: Anchor | null }
  /** A card's effect acting without a chain link (YGO-254): the card lights up just before what it does. */
  | { kind: "cause"; at: number; dur: number; anchor: Anchor }
  | { kind: "link"; at: number; dur: number; link: number; state: "solving" | "negated" | "solved" }
  | { kind: "chainEnd"; at: number; dur: number }
  /**
   * YGO-255: what the opponent declared or chose for an effect (the Type an Ordeal of a Traveler's attacker calls),
   * shown over the board. Your own choices aren't: you just made them.
   */
  | { kind: "call"; at: number; dur: number; player: number; text: string; declared: boolean }
  /** YGO-255: a card picked at random from a hand lifts out of it and glows in the picker's colour. */
  | { kind: "pick"; at: number; dur: number; anchor: Anchor; slot: number; player: number }
  /** Coins tossed or dice rolled (YGO-116): shown over the board before the effect carries out. */
  | { kind: "toss"; at: number; dur: number; player: number; coins: boolean; results: number[] }
  /** A Deck shuffled: its count wiggles. */
  | { kind: "shuffle"; at: number; dur: number; anchor: Anchor }
  /** A monster already on the field is Normal Summoned again (a Gemini monster gaining its effect, YGO-141): it bursts. */
  | { kind: "resummon"; at: number; dur: number; anchor: Anchor }
  /** A monster's ATK or DEF changed: each glows green (up) or red (down); 0 is unchanged. */
  | { kind: "stat"; at: number; dur: number; anchor: Anchor; atk: number; def: number }
  /** The duel just ended: Victory / Defeat over the board before the result. */
  | { kind: "end"; at: number; dur: number }
  /** A player's ace is summoned for the first time (YGO-243): its intro crosses the board. `atk` null if unknown. */
  | { kind: "ace"; at: number; dur: number; seat: number; code: number; name: string; atk: number | null };

export interface Plan {
  cues: Cue[];
  /** When the last cue ends. */
  duration: number;
}

const EMPTY: Plan = { cues: [], duration: 0 };

/** How long each kind of cue takes at 100% speed. */
const MS = {
  move: 650, cause: 650, shake: 420, draw: 520, stagger: 160, flip: 600, turn: 500, attack: 800, lp: 900, lpGap: 700,
  chain: 650, solving: 500, negated: 700, solved: 200,
  /** A pause after a card lands or turns, so each action reads as its own beat. */
  beat: 250,
  /** Coins spin, then their results stay up to be read. */
  toss: 2200, call: 1800, pick: 900, shuffle: 500, stat: 1100, resummon: 900,
};
/** How long Victory / Defeat stays before the result (fixed, like the turn banner). */
export const END_MS = 2600;
/** How long an ace's intro stays (fixed, like the turn banner: it's read, not watched). */
export const ACE_MS = 2600;
/** How long the "Your turn" / "Opponent's turn" banner stays (its CSS animation): a new turn's actions wait for it. */
export const BANNER_MS = 1600;
/** Your own actions play a little faster: you know what you did. */
const MINE = 0.75;

/** The monster in a Monster Zone a card ref points at, on a state's board (null elsewhere, or if the zone is empty). */
function monsterAt(state: DuelState, ref: CardRef): BoardCard | null {
  if ((ref.location & 0x7f) !== LOCATION.MZONE) return null;
  const side = ref.controller === state.board.seat ? state.board.me : state.board.opponent;
  return side.monsters.find((c) => c?.sequence === ref.sequence) ?? null;
}

/** Whether the card in a Spell & Trap Zone a ref points at is a Spell or a Trap, on a state's board (else undefined). */
function spellTrapAt(state: DuelState, ref: CardRef): SpellTrap | undefined {
  if ((ref.location & 0x7f) !== LOCATION.SZONE) return undefined;
  const side = ref.controller === state.board.seat ? state.board.me : state.board.opponent;
  const c = side.spells.find((x) => x?.sequence === ref.sequence);
  return c?.trap ? "trap" : c?.spell ? "spell" : undefined;
}

/**
 * The events in `next` that weren't in `prev`. The list grows until you answer, then starts over: the new ones are
 * what's past the part already seen, or all of it if it started over.
 */
export function freshEvents(prev: DuelEvent[] | null, next: DuelEvent[]): DuelEvent[] {
  if (!prev) return next;
  const a = prev.map((e) => JSON.stringify(e));
  const continues = a.length <= next.length && a.every((s, i) => JSON.stringify(next[i]) === s);
  return continues ? next.slice(a.length) : next;
}

/**
 * The animations for going from `prev` (the state on screen) to `next`. `scale` stretches every duration: 2 at 50%
 * speed, 0.5 at 200%. Nothing animates on the first state (opening the page, or after a reconnect). `aces` false
 * leaves out the ace intros (the player's setting).
 */
export function plan(prev: DuelState | null, next: DuelState, scale: number, aces = true): Plan {
  if (!prev || prev === next || prev.duel !== next.duel) return EMPTY;
  const seat = next.board.seat;
  const events = freshEvents(prev.board.recent, next.board.recent);
  const cues: Cue[] = [];
  // The engine lets Life Points fall below 0 on the hit that ends the duel; here they stop at 0 (YGO-244).
  const lp = prev.board.lp.map((v) => Math.max(0, v));
  // A new turn's banner covers the board first: everything waits for it.
  let t = bannerWait(prev, next);
  let lastMove: { at: number; end: number } | null = null; // a run of moves overlaps (Dark Hole's five cards)
  // Each hand's size as the events play: a card drawn or added goes to its end, so its slot is the size before it.
  const hands = [0, 1].map((s) => (s === seat ? prev.board.me : prev.board.opponent).handCount);
  const toHand = (c: CardRef) => (c.location & 0x7f) === LOCATION.HAND;
  // Places a card moved onto in this batch: a summon there is that card arriving, not one already on the field.
  const arrived = new Set<Anchor>();

  for (const e of events) {
    const k = scale * (actor(e) === seat ? MINE : 1);
    if (e.kind !== "Move" && e.kind !== "Draw") lastMove = null;
    switch (e.kind) {
      case "Move": {
        const a = anchorOf(e.from), b = anchorOf(e.to);
        if (toHand(e.from)) hands[e.from.controller]--;
        const slot = toHand(e.to) ? hands[e.to.controller]++ : undefined;
        if (!a && !b) break;
        const from: Anchor = a ?? b!, to: Anchor = b ?? a!; // a token appears or vanishes in place
        if (from === to && !onField(e.to)) break; // shuffled within a hand or deck
        if (from === to && (e.from.location & 0x7f) === (e.to.location & 0x7f) && e.from.sequence === e.to.sequence) break;
        const fieldTo = onField(e.to), fieldFrom = onField(e.from);
        if (fieldTo) arrived.add(to);
        const land = fieldTo ? "field" : (e.to.location & 0x7f) === LOCATION.GRAVE || (e.to.location & 0x7f) === LOCATION.REMOVED ? "pile" : "away";
        const shown = fieldTo ? e.to : fieldFrom ? e.from : e.to;
        const look: Look = {
          code: e.to.code, name: e.to.name, seat: e.to.controller,
          // Set on the field, or banished face-down (Different Dimension Capsule, YGO-141): it flies as a card back.
          faceDown: !e.to.code || ((fieldTo || fieldFrom) && isFaceDown(shown.position))
            || ((e.to.location & 0x7f) === LOCATION.REMOVED && isFaceDown(e.to.position)),
          defense: (shown.location & 0x7f) === LOCATION.MZONE && isDefense(shown.position),
          // Events don't say a card is a token; the board does, where it lands (or where it was, as it vanishes).
          token: isToken(fieldTo ? monsterAt(next, e.to) : fieldFrom ? monsterAt(prev, e.from) : null),
        };
        if (fieldTo && !look.faceDown) { const st = spellTrapAt(next, e.to); if (st) look.st = st; }
        const battle = (e.reason & REASON.DESTROY) !== 0 && (e.reason & REASON.BATTLE) !== 0;
        const shake = battle && fieldFrom ? MS.shake * k : 0;
        const dur = MS.move * k;
        const at: number = lastMove ? Math.min(t, lastMove.at + MS.stagger * k) : t;
        const leave = !fieldFrom || fieldTo ? undefined
          : (e.reason & REASON.DESTROY) !== 0 ? "destroy" : (e.reason & REASON.RELEASE) !== 0 ? "tribute" : undefined;
        cues.push({
          kind: "move", at, dur, from, to, look, hold: fieldFrom, shake, land,
          flash: fieldTo && !look.faceDown && (e.reason & REASON.SPSUMMON) !== 0, slot, leave,
        });
        lastMove = { at, end: at + shake + dur };
        t = Math.max(t, at + shake + dur + (fieldTo ? MS.beat * k : 0));
        break;
      }
      case "Draw": {
        e.cards.forEach((c, i) => {
          const at = t + i * MS.stagger * k;
          cues.push({
            kind: "move", at, dur: MS.draw * k, from: anchors.deck(e.player), to: anchors.hand(e.player),
            look: { code: c.code, name: c.name, faceDown: !c.code, defense: false, seat: e.player }, hold: false, shake: 0, land: "away", flash: false,
            slot: hands[e.player]++,
          });
        });
        t += (MS.draw + Math.max(0, e.cards.length - 1) * MS.stagger) * k;
        break;
      }
      case "Summoning": {
        // A player's ace, summoned for the first time in the duel (YGO-243): its intro, once the card has landed.
        if (e.ace && aces && e.card.code) {
          const m = monsterAt(next, e.card);
          cues.push({ kind: "ace", at: t, dur: ACE_MS, seat: e.card.controller, code: e.card.code,
            name: e.card.name ?? m?.name ?? "", atk: m && m.code === e.card.code ? m.attack : null });
          t += ACE_MS + MS.beat * k;
          break;
        }
        // A Normal Summon of a monster that didn't move: a Gemini monster summoned again on the field.
        const anchor = anchorOf(e.card);
        if (e.type !== MSG.SUMMONING || !anchor || !onField(e.card) || arrived.has(anchor)) break;
        const dur = MS.resummon * k;
        cues.push({ kind: "resummon", at: t, dur, anchor });
        t += dur + MS.beat * k;
        break;
      }
      case "PosChange": {
        const anchor = anchorOf(e.card);
        if (!anchor || !onField(e.card)) break;
        const wasDown = isFaceDown(e.previousPosition), down = isFaceDown(e.card.position);
        const wasDefense = isDefense(e.previousPosition), defense = isDefense(e.card.position);
        const monster = (e.card.location & 0x7f) === LOCATION.MZONE;
        if (wasDown !== down) {
          const dur = MS.flip * k;
          const st = !down ? spellTrapAt(next, e.card) : undefined;
          cues.push({ kind: "flip", at: t, dur, anchor,
            before: { code: e.card.code, name: e.card.name, faceDown: wasDown, defense: monster && wasDefense, seat: e.card.controller }, ...(st ? { st } : {}) });
          t += dur + MS.beat * k;
        } else if (monster && wasDefense !== defense) {
          const dur = MS.turn * k;
          cues.push({ kind: "turn", at: t, dur, anchor, wasDefense, defense });
          t += dur + MS.beat * k;
        }
        break;
      }
      case "Attack": {
        const from = anchorOf(e.attacker);
        if (!from) break;
        const to = e.target ? anchorOf(e.target) : anchors.lp(1 - e.attacker.controller);
        if (!to) break;
        const dur = MS.attack * k;
        cues.push({ kind: "attack", at: t, dur, from, to });
        t += dur + MS.beat * k;
        break;
      }
      case "LifePoints": {
        const change = e.type === MSG.RECOVER ? e.amount : -e.amount;
        // LP stop at 0: a 6200 hit on 4100 LP counts down to 0, not -2100, and the one pop says -6200, overkill included.
        lp[e.player] = Math.max(0, lp[e.player] + change);
        cues.push({ kind: "lp", at: t, dur: MS.lp * k, seat: e.player, change, lp: lp[e.player] });
        t += MS.lpGap * k;
        break;
      }
      case "Cause": {
        const anchor = onField(e.by) ? anchorOf(e.by) : null;
        if (!anchor) break;
        const dur = MS.cause * k;
        cues.push({ kind: "cause", at: t, dur, anchor });
        t += dur * 0.7; // what it does starts as the light fades
        break;
      }
      case "Chaining": {
        const anchor = onField(e.card) ? anchorOf(e.card) : null;
        const dur = MS.chain * k;
        cues.push({ kind: "chain", at: t, dur, link: e.link, anchor });
        t += dur;
        break;
      }
      case "ChainLink": {
        const state = e.type === MSG.CHAIN_SOLVING ? "solving" : e.type === MSG.CHAIN_SOLVED ? "solved" : "negated";
        const dur = (state === "solving" ? MS.solving : state === "negated" ? MS.negated : MS.solved) * scale;
        cues.push({ kind: "link", at: t, dur, link: e.link, state });
        t += dur;
        break;
      }
      case "ChainEnd":
        cues.push({ kind: "chainEnd", at: t, dur: 0 });
        break;
      case "Toss": {
        const dur = MS.toss * scale;
        cues.push({ kind: "toss", at: t, dur, player: e.player, coins: e.type === MSG.TOSS_COIN, results: e.results });
        t += dur;
        break;
      }
      case "Hint":
      case "Chose": {
        if (e.player === seat) break;
        const dur = MS.call * scale;
        cues.push({ kind: "call", at: t, dur, player: e.player, text: declared(e), declared: e.kind === "Hint" });
        t += dur;
        break;
      }
      case "RandomPick": {
        // Each picked hand card, by its place in the hand as it is now: your own by name (the hand may have been
        // shuffled since), the opponent's by where it was.
        for (const c of e.cards) {
          if ((c.location & 0x7f) !== LOCATION.HAND) continue;
          const hand = c.controller === seat ? next.board.me.hand : null;
          const count = c.controller === seat ? next.board.me.hand.length : next.board.opponent.handCount;
          const byName = hand && c.code ? hand.findIndex((h) => h?.code === c.code) : -1;
          const slot = byName >= 0 ? byName : Math.min(c.sequence, count - 1);
          if (slot < 0) continue;
          cues.push({ kind: "pick", at: t, dur: MS.pick * scale, anchor: anchors.hand(c.controller), slot, player: e.player });
        }
        t += MS.pick * scale;
        break;
      }
      case "ShuffleDeck":
        cues.push({ kind: "shuffle", at: t, dur: MS.shuffle * k, anchor: anchors.deck(e.player) });
        t += MS.stagger * k;
        break;
      default:
        break;
    }
  }

  // LP set outright (a card that sets them, not damage): count to the new value at the end.
  for (const s of [0, 1]) {
    const target = Math.max(0, next.board.lp[s]); // below 0 is overkill the hit's own pop already showed (YGO-244)
    if (target !== lp[s]) {
      cues.push({ kind: "lp", at: t, dur: MS.lp * scale, seat: s, change: target - lp[s], lp: target });
      t += MS.lpGap * scale;
    }
  }
  // ATK/DEF that changed on a monster that stayed put (equips, field spells, effects): no event names them, so the
  // boards are compared, and they glow once everything else has played.
  let glowed = false;
  for (const side of ["me", "opponent"] as const) {
    next.board[side].monsters.forEach((c, i) => {
      const was = prev.board[side].monsters[i];
      if (!c || !was || !c.known || !was.known || c.code !== was.code || isFaceDown(c.position) || isFaceDown(was.position)) return;
      const atk = Math.sign(c.attack - was.attack), def = Math.sign(c.defense - was.defense);
      if (!atk && !def) return;
      cues.push({ kind: "stat", at: t, dur: MS.stat * scale, anchor: anchors.zone(c.controller, LOCATION.MZONE, c.sequence), atk, def });
      glowed = true;
    });
  }
  if (glowed) t += MS.stat * 0.5 * scale;
  if (prev.status === "ACTIVE" && next.status === "FINISHED") {
    cues.push({ kind: "end", at: t, dur: END_MS });
    t += END_MS;
  }
  const duration = cues.reduce((m, c) => Math.max(m, c.at + c.dur + (c.kind === "move" ? c.shake : 0)), t);
  return { cues, duration };
}

/** How long a state waits for the turn banner: it shows when the turn changes (not on the first state). */
export function bannerWait(prev: DuelState | null, next: DuelState): number {
  return prev && prev.duel === next.duel && prev.board.turn !== next.board.turn ? BANNER_MS : 0;
}

/** Whose action an event is, to play your own a little faster. */
function actor(e: DuelEvent): number | null {
  switch (e.kind) {
    case "Cause": return e.by.controller;
    case "Move": return e.from.controller;
    case "Draw": return e.player;
    case "PosChange": return e.card.controller;
    case "Attack": return e.attacker.controller;
    case "Chaining": return e.player;
    case "Summoning": return e.card.controller;
    case "ShuffleDeck": return e.player;
    default: return null;
  }
}

/** The speed slider (a percentage) as a factor on durations: 200% halves them. */
export function speedScale(speed: number): number {
  return 100 / Math.max(10, speed);
}

/** Whether the browser asks for less motion. */
export function prefersReducedMotion(): boolean {
  return typeof window !== "undefined" && window.matchMedia?.("(prefers-reduced-motion: reduce)").matches === true;
}
