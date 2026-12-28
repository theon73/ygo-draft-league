import { type RefObject, useLayoutEffect, useRef, useState } from "react";
import { cracks, dist, fracture, type Pt } from "./fracture";
import type { DuelState } from "../../api/duel";
import { cardImageUrl } from "../../components/CardImage";
import { hasOwnCard, tokenElement } from "./TokenCard";
import { type Anchor, type Cue, type Look, anchors, plan } from "./animations";
import type { Sfx, SoundName } from "./sound";

/** A chain link's badge on the card that activated it, while it's on the chain. */
export interface LinkBadge { link: number; state: "active" | "solving" | "negated" }

export interface Animated {
  /** The LP shown, by seat, while an animation counts them; null shows the board's. */
  lp: (number | null)[];
  /** The "−1800" floating up by a player's LP. */
  pops: { id: number; seat: number; change: number }[];
  /** Chain badges by anchor (the activating card's zone). */
  links: Map<Anchor, LinkBadge>;
  /** Coins or dice on show over the board (YGO-116); `ms` is how long they're up. */
  toss: Toss | null;
  /** What the opponent declared or chose for an effect, on show over the board (YGO-255). */
  call: Call | null;
  /** Victory / Defeat is on show: the result waits for it. */
  ending: boolean;
  /** An ace's intro is on show (YGO-243); `dismissAce` takes it down early (a click). */
  ace: AceShown | null;
  dismissAce: () => void;
}

/** An ace on show: whose (by seat), which card, its ATK if the board says, and how long it stays. */
export interface AceShown { id: number; seat: number; code: number; name: string; atk: number | null; ms: number }

export interface Toss { id: number; player: number; coins: boolean; results: number[]; ms: number }
export interface Call { id: number; player: number; text: string; declared: boolean; ms: number }

/**
 * Plays each new state's animations on the board (YGO-115): `board` is the board's element, `layer` an empty element
 * over it for the flying cards. Runs in a layout effect, before the new state is painted, so a card that's about to
 * fly in is hidden before it's ever seen in its new place.
 *
 * Cards fly as "ghosts": copies drawn in the layer, moved with the browser's Web Animations API (`element.animate`),
 * so React's board always shows the final state and is never touched beyond a hidden card or a short transform. A new
 * state cancels whatever is still running. `instant` (a skip) or `enabled` false apply the end result at once: the
 * badges and LP, no motion.
 */
export function useBoardAnimations(board: RefObject<HTMLElement | null>, layer: RefObject<HTMLElement | null>,
  state: DuelState | null, instant: boolean, scale: number, enabled: boolean, images: boolean,
  extras: Extras): Animated {
  const more = useRef(extras);
  more.current = extras;
  const [lp, setLp] = useState<(number | null)[]>([null, null]);
  const [pops, setPops] = useState<Animated["pops"]>([]);
  const [links, setLinks] = useState<Map<Anchor, LinkBadge>>(new Map());
  const shown = useRef<DuelState | null>(null);
  const running = useRef<Running | null>(null);
  const popId = useRef(0);
  const [toss, setToss] = useState<Toss | null>(null);
  const [call, setCall] = useState<Call | null>(null);
  const [ending, setEnding] = useState(false);
  const [ace, setAce] = useState<AceShown | null>(null);

  useLayoutEffect(() => {
    running.current?.cancel();
    running.current = null;
    const prev = shown.current;
    shown.current = state;
    setToss(null);
    setCall(null);
    setEnding(false);
    setAce(null);
    if (!state) return;
    const p = plan(prev, state, scale, more.current.aces);
    const chainOver = state.board.chain.length === 0;
    if (!enabled || instant || !board.current || !layer.current || p.cues.length === 0) {
      setLinks((m) => (chainOver ? (m.size ? new Map() : m) : applyLinks(m, p.cues)));
      setLp([null, null]);
      return;
    }
    const r = new Running(board.current, layer.current, images);
    running.current = r;
    setLp(prev ? [...prev.board.lp] : [null, null]);
    // Moves first: a monster destroyed after its attack lunges as its ghost, which must exist by then.
    const ordered = [...p.cues.filter((c) => c.kind === "move"), ...p.cues.filter((c) => c.kind !== "move")];
    const { sfx, shake } = more.current;
    for (const [at, name, strength] of soundsFor(p.cues, state)) r.later(at, () => sfx?.play(name, strength));
    for (const c of ordered) {
      if (c.kind === "lp" && shake && c.change <= -SHAKE_DAMAGE) r.shake(c.at, Math.min(2, -c.change / SHAKE_DAMAGE));
      if (c.kind === "lp") {
        r.later(c.at, () => {
          setLp((cur) => cur.map((v, s) => (s === c.seat ? c.lp : v)));
          const id = popId.current++;
          // One at a time per player: a second change replaces the first rather than overlapping it.
          setPops((ps) => [...ps.filter((x) => x.seat !== c.seat), { id, seat: c.seat, change: c.change }]);
          setTimeout(() => setPops((ps) => ps.filter((x) => x.id !== id)), 1900 * Math.max(0.5, scale));
        });
      } else if (c.kind === "chain" || c.kind === "link" || c.kind === "chainEnd") {
        r.later(c.at, () => setLinks((m) => applyLinks(m, [c])), true);
        if (c.kind === "chain" && c.anchor) r.glow(c.anchor, c.at, c.dur);
      } else if (c.kind === "toss") {
        const id = popId.current++;
        r.later(c.at, () => setToss({ id, player: c.player, coins: c.coins, results: c.results, ms: c.dur }));
        r.later(c.at + c.dur, () => setToss((x) => (x?.id === id ? null : x)), true);
      } else if (c.kind === "call") {
        const id = popId.current++;
        r.later(c.at, () => setCall({ id, player: c.player, text: c.text, declared: c.declared, ms: c.dur }));
        r.later(c.at + c.dur, () => setCall((x) => (x?.id === id ? null : x)), true);
      } else if (c.kind === "end") {
        r.later(c.at, () => setEnding(true));
        r.later(c.at + c.dur, () => setEnding(false), true);
      } else if (c.kind === "ace") {
        const id = popId.current++;
        // Its picture starts loading now, while the card is still on its way: the intro is short.
        if (images) new Image().src = cardImageUrl(c.code, "cover");
        r.later(c.at, () => setAce({ id, seat: c.seat, code: c.code, name: c.name, atk: c.atk, ms: c.dur }));
        r.later(c.at + c.dur, () => setAce((x) => (x?.id === id ? null : x)), true);
      } else {
        r.play(c);
      }
    }
    r.later(p.duration, () => {
      setLp([null, null]);
      if (chainOver) setLinks((m) => (m.size ? new Map() : m));
    }, true);
    // Only a new state (or a skip) starts animations; the speed and switches shape the next one.
  }, [state, instant]);

  // Leaving the page: stop everything.
  useLayoutEffect(() => () => running.current?.cancel(), []);

  return { lp, pops, links, toss, call, ending, ace, dismissAce: () => setAce(null) };
}

/** Sounds and the screen shake (YGO-117): played on the animations' timeline, so they follow the speed too. */
export interface Extras {
  sfx: Sfx | null;
  /** The board shakes on a big hit. */
  shake: boolean;
  /** Ace intros play (YGO-243). */
  aces: boolean;
}

/** Damage from this much up shakes the board (twice this, twice as hard). */
const SHAKE_DAMAGE = 2000;
/** An attack's beats, as parts of its duration (YGO-242): the attacker pulls back until WIND_UP, strikes at STRIKE. */
const WIND_UP = 0.24, STRIKE = 0.46;
/** How far across the gap a lunge carries the attacker: short of a monster, almost to the player on a direct attack. */
const REACH = 0.62, REACH_DIRECT = 0.86;

/** When each cue sounds, and how hard: a card lands, an attack hits, LP change, a chain link, a coin spins. */
export function soundsFor(cues: Cue[], state: DuelState): [number, SoundName, number][] {
  const out: [number, SoundName, number][] = [];
  for (const c of cues) {
    switch (c.kind) {
      case "move": {
        const landed = c.at + c.shake + c.dur;
        if (c.from.startsWith("deck:") && c.to.startsWith("hand:")) out.push([c.at, "draw", 1]);
        else if (c.land === "field") out.push([landed, c.flash ? "summon" : c.look.faceDown ? "set" : c.look.st ?? "land", 1]);
        else if (c.leave === "destroy") out.push([c.at + c.shake, "shatter", 1]);
        else if (c.leave === "tribute") out.push([c.at, "tribute", 1]);
        else if (c.land === "pile") out.push([landed, "toGrave", 1]);
        break;
      }
      case "flip": out.push([c.at + c.dur / 2, c.st ?? "flip", 1]); break;
      case "resummon": out.push([c.at, "summon", 1]); break;
      case "turn": out.push([c.at, "turn", 1]); break;
      case "attack": out.push([c.at + c.dur * WIND_UP, "attack", 1], [c.at + c.dur * STRIKE, "hit", 1]); break;
      case "lp": out.push([c.at, c.change < 0 ? "damage" : "gain", Math.max(0.6, Math.min(2, Math.abs(c.change) / 1500))]); break;
      case "chain": out.push([c.at, "chain", 1]); break;
      case "cause": out.push([c.at, "chain", 0.7]); break;
      case "link": if (c.state === "negated") out.push([c.at, "negate", 1]); break;
      case "toss": out.push([c.at, c.coins ? "coin" : "dice", 1]); break;
      case "call": out.push([c.at, "chain", 0.6]); break;
      case "pick": out.push([c.at, "draw", 0.8]); break;
      case "ace": out.push([c.at, "ace", 1]); break;
      case "shuffle": out.push([c.at, "shuffle", 1]); break;
      case "end": {
        const r = state.result;
        // The winner is the spec's player; yours is state.player (YGO-265: player 1, a person's second seat, heard
        // victory when they conceded).
        if (r && r.winner !== null) out.push([c.at, r.winner === (state.player ?? 0) ? "victory" : "defeat", 1]);
        break;
      }
      default: break;
    }
  }
  return out;
}

/** The badges after these cues: a link appears on its card, pulses, is struck through, and goes when resolved. */
function applyLinks(m: Map<Anchor, LinkBadge>, cues: Cue[]): Map<Anchor, LinkBadge> {
  let out = m;
  const edit = () => (out === m ? (out = new Map(m)) : out);
  for (const c of cues) {
    if (c.kind === "chain" && c.anchor) edit().set(c.anchor, { link: c.link, state: "active" });
    else if (c.kind === "link") {
      for (const [a, b] of out) {
        if (b.link !== c.link) continue;
        if (c.state === "solved") edit().delete(a);
        else edit().set(a, { link: b.link, state: c.state === "solving" ? (b.state === "negated" ? "negated" : "solving") : "negated" });
      }
    } else if (c.kind === "chainEnd" && out.size) out = new Map();
  }
  return out;
}

/** One state's animations in flight: its timers, animations, ghosts and hidden cards, all undone by `cancel`. */
class Running {
  /** Pending callbacks; `keep` ones (chain badges) still run if the animations are cut short, so the badges stay right. */
  private timers = new Map<ReturnType<typeof setTimeout>, { f: () => void; keep: boolean }>();
  private animations: Animation[] = [];
  private ghosts: HTMLElement[] = [];
  /** Cards hidden until a ghost lands on them, with when the last one lands. */
  private hidden = new Map<HTMLElement, number>();
  private readonly origin: DOMRect;
  /** The theme's glow colour (YGO-239), "r, g, b": a summon's flash and a card's glow are drawn in it. */
  private readonly glowRgb: string;
  /** How much a ring on the floor is squashed (YGO-242): the mat is tilted away on a desktop and flat on a phone. */
  private readonly floor: number;

  constructor(private board: HTMLElement, private layer: HTMLElement, private images: boolean) {
    this.origin = board.getBoundingClientRect();
    this.glowRgb = getComputedStyle(board).getPropertyValue("--glow").trim() || "232, 198, 130";
    const mat = board.querySelector(".duel-mat");
    this.floor = mat && getComputedStyle(mat).transform !== "none" ? 0.55 : 1;
  }

  later(ms: number, f: () => void, keep = false) {
    const id = setTimeout(() => {
      this.timers.delete(id);
      f();
    }, ms);
    this.timers.set(id, { f, keep });
  }

  cancel() {
    for (const [id, { f, keep }] of this.timers) {
      clearTimeout(id);
      if (keep) f();
    }
    this.animations.forEach((a) => a.cancel());
    this.ghosts.forEach((g) => g.remove());
    for (const el of this.hidden.keys()) el.style.visibility = "";
    this.timers.clear();
    this.animations = [];
    this.ghosts = [];
    this.hidden.clear();
  }

  play(c: Cue) {
    switch (c.kind) {
      case "move": return this.move(c);
      case "flip": return this.flip(c);
      case "turn": return this.turn(c);
      case "attack": return this.attack(c);
      case "shuffle": {
        const deck = this.find(c.anchor);
        if (deck) this.run(deck, [0, -6, 6, -5, 4, -2, 0].map((x) => ({ transform: `translateX(${x}px) rotate(${x / 2}deg)` })),
          { duration: c.dur, delay: c.at });
        return;
      }
      case "stat": return this.stat(c);
      case "pick": {
        // Picked at random from a hand (YGO-255): the card rises out of it, glowing in the picker's colour, and drops back.
        const card = this.handSlot(c.anchor, c.slot);
        if (!card) return;
        // In the picker's colour (their side's), lifting towards the field: up out of the bottom hand, down out of the top.
        const rgb = this.sideRgb(anchors.deck(c.player));
        const lift = (card.closest(".duel-hand-theirs") ? 1 : -1) * Math.round(card.offsetHeight * 0.25);
        // `transform`, not `translate`: the fan places your hand's cards with `translate` and `rotate` (fan.ts).
        this.run(card, [
          { transform: "translateY(0)", boxShadow: `0 0 0 0 rgba(${rgb},0)`, zIndex: 6 },
          { transform: `translateY(${lift}px)`, boxShadow: `0 0 22px 8px rgba(${rgb},0.95)`, zIndex: 6, offset: 0.3 },
          { transform: `translateY(${lift}px)`, boxShadow: `0 0 18px 6px rgba(${rgb},0.7)`, zIndex: 6, offset: 0.75 },
          { transform: "translateY(0)", boxShadow: `0 0 0 0 rgba(${rgb},0)`, zIndex: 6 },
        ], { duration: c.dur, delay: c.at, easing: "ease-in-out" });
        return;
      }
      case "cause": {
        // A card's effect acting on its own (YGO-254, Meltiel as a Counter Trap resolves): it swells and glows in its
        // player's colour, with a ring, so what follows has a source.
        const card = this.card(c.anchor), at = this.center(c.anchor);
        if (!card || !at) return;
        const rgb = this.sideRgb(c.anchor);
        this.run(card, [
          { transform: "scale(1)", boxShadow: `0 0 0 0 rgba(${rgb},0)`, zIndex: 6 },
          { transform: "scale(1.18)", boxShadow: `0 0 24px 9px rgba(${rgb},0.95)`, zIndex: 6, offset: 0.3 },
          { transform: "scale(1.04)", boxShadow: `0 0 30px 12px rgba(${rgb},0.5)`, zIndex: 6, offset: 0.7 },
          { transform: "scale(1)", boxShadow: `0 0 0 0 rgba(${rgb},0)`, zIndex: 6 },
        ], { duration: c.dur, delay: c.at, easing: "ease-out" });
        this.ring(at, this.span(c.anchor) * 2.2, c.at, c.dur * 0.8, rgb, 0.85);
        return;
      }
      case "resummon": {
        // The monster swells and a gold ring bursts from it, as a Special Summon lands (the card is already there).
        const card = this.card(c.anchor);
        if (!card) return;
        this.run(card, [
          { transform: "scale(1)", boxShadow: `0 0 0 0 rgba(${this.glowRgb},0.95)`, zIndex: 6 },
          { transform: "scale(1.25)", boxShadow: `0 0 22px 8px rgba(${this.glowRgb},0.9)`, zIndex: 6, offset: 0.35 },
          { transform: "scale(0.97)", boxShadow: `0 0 34px 14px rgba(${this.glowRgb},0)`, zIndex: 6, offset: 0.7 },
          { transform: "scale(1)", boxShadow: `0 0 0 0 rgba(${this.glowRgb},0)`, zIndex: 6 },
        ], { duration: c.dur, delay: c.at, easing: "ease-out" });
        return;
      }
      default: return;
    }
  }

  // ---- the cues

  private move(c: Extract<Cue, { kind: "move" }>) {
    // Into a hand: onto the card's own slot, which stays hidden until it lands (YGO-141: the drawn card was already
    // showing while it flew in). A slot no longer there (the card left the hand again) falls back to the hand's middle.
    const slot = c.slot === undefined ? null : this.handSlot(c.to, c.slot);
    const from = this.center(c.from), to = slot ? this.centerOf(slot) : this.center(c.to);
    if (!from || !to) return;
    const ghost = this.ghost(c.look, c.hold ? c.from : null);
    const { w, h } = size(ghost);
    // Which way round it is (YGO-254: the opponent's cards are upside down), where it starts and where it lands.
    const turnFrom = this.turnAt(c.from), turnTo = c.leave ? turnFrom : this.turnAt(c.to);
    const at = (p: Point, extra = "") => `translate(${p.x - w / 2}px, ${p.y - h / 2}px)${extra}`;
    const fly = c.at + c.shake, landed = fly + c.dur;
    // A card that's destroyed or Tributed (YGO-242) never flies: its ghost stands until then, and what replaces it
    // (shards, a rising glow) takes over, so the ghost's own animation ends there.
    const total = c.leave === "destroy" ? fly : landed;
    const o = (ms: number) => (total ? Math.min(1, ms / total) : 1);
    const shown = c.hold ? 1 : 0;
    const frames: Keyframe[] = [
      { offset: 0, transform: at(from), opacity: shown },
      { offset: o(c.at), transform: at(from), opacity: shown },
    ];
    if (c.shake) {
      const step = c.shake / 5;
      frames.push({ offset: o(c.at), transform: at(from), opacity: 1 });
      [-5, 5, -4, 3].forEach((dx, i) => frames.push({ offset: o(c.at + step * (i + 1)), transform: at({ x: from.x + dx, y: from.y }), opacity: 1 }));
    }
    const rgb = this.sideRgb(c.from);
    if (c.leave === "destroy") {
      frames.push({ offset: 1, transform: at(from), opacity: 1 });
      this.shatter(c.look, turnFrom, from, w, h, fly, c.dur, rgb, c.shake ? this.hitFrom(c.from) : 0);
      this.mote(from, to, fly, c.dur, rgb);
    } else if (c.leave === "tribute") {
      // It lifts off the field and burns away to light.
      frames.push({ offset: o(fly), transform: at(from), opacity: 1, filter: "brightness(1)", easing: "ease-in" });
      frames.push({ offset: 1, transform: at({ x: from.x, y: from.y - h * 0.55 }, " scale(1.08)"), opacity: 0, filter: "brightness(3)" });
      this.rise(from, w, h, fly, c.dur, rgb);
      this.mote(from, to, fly + c.dur * 0.3, c.dur * 0.7, rgb);
    } else if (c.land === "field" && !c.look.faceDown) {
      // Onto the field face-up: it lifts towards you on the way and comes down hard.
      const mid = { x: from.x + (to.x - from.x) * 0.6, y: from.y + (to.y - from.y) * 0.6 };
      frames.push({ offset: o(fly), transform: at(from, " scale(1)"), opacity: 1, easing: "cubic-bezier(.2,.7,.4,1)" });
      frames.push({ offset: o(fly + c.dur * 0.62), transform: at(mid, " scale(1.3)"), opacity: 1, easing: "cubic-bezier(.6,0,.9,.5)" });
      frames.push({ offset: 1, transform: at(to, " scale(1)"), opacity: 1 });
    } else {
      frames.push({ offset: o(fly), transform: at(from), opacity: 1, easing: "cubic-bezier(.3,.7,.4,1)" });
      const fit = slot ? ` scale(${slot.offsetWidth / (w || 1)})` : "";
      const end = c.land === "field" ? at(to) : slot ? at(to, fit) : at(to, " scale(0.6)");
      frames.push({ offset: 1, transform: end, opacity: c.land === "field" || slot ? 1 : 0.15 });
    }
    const a = ghost.animate(frames, { duration: Math.max(1, total), fill: "forwards" });
    this.animations.push(a);
    a.onfinish = () => ghost.remove();
    const look = ghost.firstElementChild as HTMLElement | null;
    if (look && turnFrom === turnTo) look.style.rotate = `${turnFrom}deg`;
    else if (look) {
      // Across the table (into or out of the opponent's side, or a monster changing sides): it turns round as it flies.
      this.animations.push(look.animate([
        { offset: 0, rotate: `${turnFrom}deg` },
        { offset: o(fly), rotate: `${turnFrom}deg`, easing: "ease-in-out" },
        { offset: 1, rotate: `${turnTo}deg` },
      ], { duration: Math.max(1, total), fill: "forwards" }));
    }

    if (c.land === "field") {
      const card = this.card(c.to);
      if (card) this.hideUntil(card, landed, () => {
        this.run(card, [{ transform: "scale(1.2)" }, { transform: "scale(0.93)", offset: 0.5 }, { transform: "scale(1)" }], { duration: 320, easing: "ease-out" });
        if (c.flash) this.run(card, [{ boxShadow: `0 0 0 0 rgba(${this.glowRgb},0.95)` }, { boxShadow: `0 0 28px 10px rgba(${this.glowRgb},0)` }], { duration: 700 });
      });
      // What it lands with: a Set card a faint ripple, a face-up one a ring across the floor, a Special Summon a
      // pillar of light and a wider ring, each in its player's colour.
      const landRgb = this.sideRgb(c.to), span = this.span(c.to);
      // (Their lengths are parts of the flight's, so they follow the Speed setting.)
      this.ring(to, span * (c.flash ? 3.2 : c.look.faceDown ? 1.5 : 2.5), landed, c.dur * (c.flash ? 0.95 : 0.7), landRgb, c.look.faceDown ? 0.45 : 1);
      if (c.flash) {
        this.ring(to, span * 2.1, landed + c.dur * 0.17, c.dur * 0.8, landRgb, 0.7);
        this.beam(to, span, landed - c.dur * 0.1, c.dur * 0.95, landRgb);
      }
    } else if (slot) {
      this.hideUntil(slot, landed, () => {
        this.run(slot, [{ transform: "translateY(-6px)" }, { transform: "translateY(0)" }], { duration: 180, easing: "ease-out" });
      });
    } else if (c.land === "pile") {
      this.later(landed, () => {
        const pile = this.find(c.to);
        if (pile) this.run(pile, [{ transform: "scale(1)" }, { transform: "scale(1.09)" }, { transform: "scale(1)" }], { duration: 200 });
      });
    }
  }

  private flip(c: Extract<Cue, { kind: "flip" }>) {
    const card = this.card(c.anchor);
    const center = this.center(c.anchor);
    if (!card || !center) return;
    const half = c.dur / 2;
    // The old side (a ghost where the card is) turns away, then the card itself turns in.
    const ghost = this.ghost(c.before, null);
    const turned = ghost.firstElementChild as HTMLElement | null;
    if (turned) turned.style.rotate = `${this.turnAt(c.anchor)}deg`;
    const { w, h } = size(ghost);
    const base = `translate(${center.x - w / 2}px, ${center.y - h / 2}px) perspective(500px)`;
    const o = (ms: number) => ms / (c.at + half || 1);
    const ga = ghost.animate([
      { offset: 0, transform: `${base} rotateY(0deg)`, opacity: 1 },
      { offset: o(c.at), transform: `${base} rotateY(0deg)`, opacity: 1, easing: "ease-in" },
      { offset: 1, transform: `${base} rotateY(90deg)`, opacity: 1 },
    ], { duration: Math.max(1, c.at + half), fill: "forwards" });
    ga.onfinish = () => ghost.remove();
    this.animations.push(ga);
    this.run(card, [{ transform: "perspective(500px) rotateY(-90deg)" }, { transform: "perspective(500px) rotateY(0deg)" }],
      { duration: half, delay: c.at + half, fill: "backwards", easing: "ease-out" });
  }

  private turn(c: Extract<Cue, { kind: "turn" }>) {
    const face = this.card(c.anchor)?.querySelector<HTMLElement>(".duel-card-face, .duel-card-back");
    if (!face) return;
    const deg = (d: boolean) => `rotate(${d ? 90 : 0}deg)`;
    this.run(face, [{ transform: deg(c.wasDefense) }, { transform: deg(c.defense) }],
      { duration: c.dur, delay: c.at, fill: "backwards", easing: "ease-in-out" });
  }

  private attack(c: Extract<Cue, { kind: "attack" }>) {
    // A monster that's gone from the board (destroyed in this same batch) lunges as its ghost.
    const el = this.layer.querySelector<HTMLElement>(`[data-ghost="${CSS.escape(c.from)}"]`) ?? this.card(c.from);
    const from = this.center(c.from);
    // A direct attack (YGO-242) charges across the field at the player: straight ahead, as far as their hand. (Its
    // target is their Life Points, which the Arena shows in the board's left column, not across the field.)
    const direct = c.to.startsWith("lp:");
    const hand = direct ? this.center(`hand:${c.to.slice(3)}`) : null;
    const to = direct && from && hand ? { x: from.x + (hand.x - from.x) * 0.3, y: hand.y } : this.center(c.to);
    if (!el || !from || !to) return;
    const reach = direct && hand ? REACH_DIRECT : REACH;
    const dx = (to.x - from.x) * reach, dy = (to.y - from.y) * reach;
    const isGhost = el.parentElement === this.layer;
    const base = isGhost ? getComputedTransform(el) : "";
    // It pulls back, strikes fast, holds on the hit, and returns.
    this.run(el, [
      { offset: 0, transform: `${base} translate(0, 0) scale(1)`, zIndex: 6, easing: "ease-out" },
      { offset: WIND_UP, transform: `${base} translate(${-dx * 0.12}px, ${-dy * 0.12}px) scale(1.1)`, zIndex: 6, easing: "cubic-bezier(.7,0,.9,.4)" },
      { offset: STRIKE, transform: `${base} translate(${dx}px, ${dy}px) scale(1.16)`, zIndex: 6 },
      { offset: STRIKE + 0.14, transform: `${base} translate(${dx * 0.97}px, ${dy * 0.97}px) scale(1.12)`, zIndex: 6, easing: "ease-in-out" },
      { offset: 1, transform: `${base} translate(0, 0) scale(1)`, zIndex: 6 },
    ], { duration: c.dur, delay: c.at });
    // Where it lands: a flash, a slash and sparks in the attacker's colour, and the monster hit is knocked back.
    const hitAt = c.at + c.dur * STRIKE, rgb = this.sideRgb(c.from), span = this.span(c.from);
    const hit = direct ? { x: from.x + dx, y: from.y + dy } : to;
    this.impact(hit, span, hitAt, c.dur * 0.4, rgb, Math.atan2(dy, dx));
    const target = this.card(c.to) ?? (direct ? null : this.find(c.to));
    if (target) {
      const len = Math.hypot(dx, dy) || 1, kx = (dx / len) * 9, ky = (dy / len) * 9;
      this.run(target, [{ transform: "translate(0, 0)" }, { transform: `translate(${kx}px, ${ky}px) rotate(${kx > 0 ? 3 : -3}deg)`, offset: 0.25 },
        { transform: `translate(${-kx * 0.4}px, ${-ky * 0.4}px)`, offset: 0.6 }, { transform: "translate(0, 0)" }],
        { duration: c.dur * 0.32, delay: hitAt, easing: "ease-out" });
    }
  }

  private stat(c: Extract<Cue, { kind: "stat" }>) {
    const card = this.card(c.anchor);
    if (!card) return;
    const glow = (el: Element | null, dir: number) => {
      if (!el || !dir) return;
      const color = dir > 0 ? "#7cc49a" : "#e57373";
      this.run(el as HTMLElement, [
        { color, textShadow: `0 0 8px ${color}`, transform: "scale(1)" },
        { color, textShadow: `0 0 12px ${color}`, transform: "scale(1.35)", offset: 0.25 },
        { color, textShadow: `0 0 8px ${color}`, transform: "scale(1)", offset: 0.6 },
        { color: "inherit", textShadow: "none", transform: "scale(1)" },
      ], { duration: c.dur, delay: c.at });
    };
    glow(card.querySelector(".duel-stat-atk"), c.atk);
    glow(card.querySelector(".duel-stat-def"), c.def);
  }

  /** The whole board jolts (a big hit). `strength` 1 to 2. */
  shake(at: number, strength: number) {
    const d = 7 * strength;
    this.run(this.board, [0, -d, d, -d * 0.7, d * 0.6, -d * 0.3, 0].map((x, i) => ({
      transform: `translate(${x}px, ${i % 2 ? d * 0.3 : -d * 0.2}px)`,
    })), { duration: 380, delay: at, easing: "ease-out" });
  }

  glow(anchor: Anchor, at: number, dur: number) {
    const card = this.card(anchor);
    if (!card) return;
    this.run(card, [
      { boxShadow: `0 0 0 0 rgba(${this.glowRgb},0)` },
      { boxShadow: `0 0 18px 6px rgba(${this.glowRgb},0.9)`, offset: 0.4 },
      { boxShadow: `0 0 0 0 rgba(${this.glowRgb},0)` },
    ], { duration: dur, delay: at });
  }

  // ---- effects drawn in the layer (YGO-242): each is a few small elements, animated once and removed

  /** A ring spreading across the floor from `p` to `size` wide. */
  private ring(p: Point, size: number, at: number, dur: number, rgb: string, strength = 1) {
    const el = this.bit("duel-fx-ring", p, size, size, rgb);
    this.once(el, [
      { transform: `scale(0.25, ${0.25 * this.floor})`, opacity: 0.95 * strength },
      { transform: `scale(1, ${this.floor})`, opacity: 0 },
    ], { duration: dur, delay: at, easing: "cubic-bezier(.1,.7,.3,1)" });
  }

  /** A pillar of light standing on `p` (a Special Summon). */
  private beam(p: Point, span: number, at: number, dur: number, rgb: string) {
    const height = span * 3.4;
    const el = this.bit("duel-fx-beam", { x: p.x, y: p.y + span * 0.25 - height / 2 }, span * 0.95, height, rgb);
    this.once(el, [
      { transform: "scale(0.15, 0.4)", opacity: 0 },
      { transform: "scale(1, 1)", opacity: 0.95, offset: 0.25 },
      { transform: "scale(0.75, 1.04)", opacity: 0.7, offset: 0.6 },
      { transform: "scale(0.1, 1.08)", opacity: 0 },
    ], { duration: dur, delay: at, easing: "ease-out" });
  }

  /** An attack landing at `p`: a flash, a slash across the attack's line, and sparks thrown on past it. */
  private impact(p: Point, span: number, at: number, dur: number, rgb: string, angle: number) {
    const flash = this.bit("duel-fx-burst", p, span * 1.7, span * 1.7, rgb);
    this.once(flash, [{ transform: "scale(0.2)", opacity: 1 }, { transform: "scale(1)", opacity: 0 }], { duration: dur, delay: at, easing: "ease-out" });
    const slash = this.bit("duel-fx-slash", p, span * 2.1, span * 0.2, rgb);
    const turn = `rotate(${angle + Math.PI / 2 - 0.5}rad)`;
    this.once(slash, [
      { transform: `${turn} scale(0, 1)`, opacity: 1 },
      { transform: `${turn} scale(1, 1)`, opacity: 1, offset: 0.3 },
      { transform: `${turn} scale(1.1, 0.1)`, opacity: 0 },
    ], { duration: dur * 1.1, delay: at, easing: "ease-out" });
    for (let i = 0; i < 8; i++) {
      const a = angle + (i - 3.5) * 0.36 + (Math.random() - 0.5) * 0.2, far = span * (0.9 + Math.random() * 0.8);
      const spark = this.bit("duel-fx-spark", p, span * 0.32, 3, rgb);
      this.once(spark, [
        { transform: `rotate(${a}rad) translateX(${span * 0.2}px) scaleX(1)`, opacity: 1 },
        { transform: `rotate(${a}rad) translateX(${far}px) scaleX(0.2)`, opacity: 0 },
      ], { duration: dur * (1 + Math.random() * 0.5), delay: at, easing: "cubic-bezier(.1,.6,.3,1)" });
    }
  }

  /**
   * A destroyed card breaks where it stood (YGO-251). It cracks from the point it was struck (in battle, the edge facing
   * the attacker; by an effect, near its middle), then comes apart: small splinters near that point fly fast and far,
   * large slabs at the far edge drop heavily a moment later, every piece tumbling as it falls, with chips and dust.
   * `hit`: where the blow came from on screen, -1 above, 1 below, 0 not by battle.
   */
  private shatter(look: Look, turn: number, p: Point, w: number, h: number, at: number, dur: number, rgb: string, hit: number) {
    const face = !look.faceDown && look.code && this.images && !(look.token && !hasOwnCard(look.code))
      ? `url("${cardImageUrl(look.code, "small")}")` : null;
    // The card's own (upright) coordinates to the screen's, from its middle: one in Defense Position lies on its side,
    // and the opponent's are upside down (YGO-254).
    const base = (look.defense ? 90 : 0) + turn;
    const cos = Math.round(Math.cos((base * Math.PI) / 180)), sin = Math.round(Math.sin((base * Math.PI) / 180));
    const screen = (q: Pt) => {
      const ox = q.x - w / 2, oy = q.y - h / 2;
      return { x: ox * cos - oy * sin, y: ox * sin + oy * cos };
    };
    const upright = (sx: number, sy: number): Pt => ({ x: sx * cos + sy * sin + w / 2, y: -sx * sin + sy * cos + h / 2 });
    const sh = look.defense ? w : h, sw = look.defense ? h : w; // its size on screen
    const impact = hit
      ? upright((Math.random() - 0.5) * sw * 0.5, hit * sh * 0.4)
      : upright((Math.random() - 0.5) * sw * 0.3, (Math.random() - 0.5) * sh * 0.3);
    const pieces = fracture(w, h, impact, 16);
    const crack = dur * 0.2; // the pause, cracked but still whole
    const imp = screen(impact), at0 = { x: p.x + imp.x, y: p.y + imp.y };

    const flash = this.bit("duel-fx-burst", at0, w * 1.2, w * 1.2, rgb);
    this.once(flash, [{ transform: "scale(0.2)", opacity: 0.95 }, { transform: "scale(1)", opacity: 0 }], { duration: dur * 0.4, delay: at, easing: "ease-out" });

    // The cracks, running out from the impact across the still-whole card.
    const svgNs = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(svgNs, "svg");
    svg.setAttribute("viewBox", `0 0 ${w} ${h}`);
    svg.setAttribute("class", "duel-fx-cracks");
    svg.style.cssText = `position:absolute;left:${p.x - w / 2}px;top:${p.y - h / 2}px;width:${w}px;height:${h}px;opacity:0;--fx-rgb:${rgb};`
      + `transform:rotate(${base}deg);z-index:2`;
    for (const [a, b] of cracks(pieces, w, h)) {
      const line = document.createElementNS(svgNs, "line");
      const [s, e] = dist(a, impact) <= dist(b, impact) ? [a, b] : [b, a], len = dist(s, e);
      line.setAttribute("x1", String(s.x)); line.setAttribute("y1", String(s.y));
      line.setAttribute("x2", String(e.x)); line.setAttribute("y2", String(e.y));
      line.style.strokeDasharray = String(len);
      line.style.strokeDashoffset = String(len);
      svg.append(line);
      const reach = dist(s, impact) / Math.hypot(w, h);
      this.animations.push(line.animate([{ strokeDashoffset: len }, { strokeDashoffset: 0 }],
        { duration: crack * 0.5, delay: at + reach * crack * 0.9, fill: "forwards", easing: "ease-out" }));
    }
    this.layer.append(svg);
    this.ghosts.push(svg as unknown as HTMLElement);
    const cracked = svg.animate([{ opacity: 1 }, { opacity: 1, offset: 0.75 }, { opacity: 0 }], { duration: crack * 1.25, delay: at });
    cracked.onfinish = () => svg.remove();
    this.animations.push(cracked);

    for (const piece of pieces) {
      const el = this.bit(`duel-fx-shard${face ? "" : " back"}`, p, w, h, rgb);
      el.style.clipPath = `polygon(${piece.poly.map((q) => `${q.x.toFixed(2)}px ${q.y.toFixed(2)}px`).join(", ")})`;
      if (face) el.style.backgroundImage = face;
      // From the impact out through the piece's middle, on screen; pushed on away from the attacker in battle.
      const m = screen(piece.c), dx = m.x - imp.x, dy = m.y - imp.y, len = Math.hypot(dx, dy) || 1;
      const small = 1 - Math.min(1, piece.share * 8); // 1 for a splinter, 0 for a slab
      const near = 1 - piece.d;
      const throwN = Math.max(w, h) * (0.15 + 1.2 * near * near + 0.5 * small) * (0.8 + Math.random() * 0.4);
      const tx = (dx / len) * throwN + (Math.random() - 0.5) * w * 0.2;
      const ty = (dy / len) * throwN - hit * sh * 0.35 * near;
      const fall = h * (0.5 + 0.5 * (1 - small)); // slabs drop more than they fly
      const spin = (Math.random() - 0.5) * (80 + 420 * small);
      const tumble = (Math.random() - 0.5) * (90 + 120 * small);
      const ax = (Math.random() - 0.5).toFixed(2), ay = (Math.random() - 0.5).toFixed(2);
      const cx = m.x, cy = m.y; // it turns about its own middle
      const pose = (x: number, y: number, r: number, t: number, s: number) =>
        `perspective(500px) translate(${x}px, ${y}px) translate(${cx}px, ${cy}px) rotate3d(${ax}, ${ay}, 1, ${t}deg) rotate(${r}deg) `
        + `scale(${s}) translate(${-cx}px, ${-cy}px) rotate(${base}deg)`;
      const gap = 1.2 + 1.5 * near; // how far it shifts on the crack: the card no longer quite fits together
      const start = at + crack + piece.d * dur * 0.14;
      const life = dur * (0.95 + 0.35 * small) * (0.9 + Math.random() * 0.2);
      this.once(el, [
        { transform: pose(0, 0, 0, 0, 1), opacity: 1, filter: "brightness(1)" },
        { transform: pose((dx / len) * gap, (dy / len) * gap, 0, 0, 1), opacity: 1, filter: "brightness(1.15)", offset: crack / (start - at + life) },
        { transform: pose((dx / len) * gap, (dy / len) * gap, 0, 0, 1), opacity: 1, filter: "brightness(1.15)", offset: (start - at) / (start - at + life),
          easing: "cubic-bezier(.15,.65,.35,1)" },
        { transform: pose(tx * 0.7, ty * 0.7 + fall * 0.15, spin * 0.5, tumble * 0.5, 0.97), opacity: 1, filter: "brightness(1.6)",
          offset: (start - at + life * 0.4) / (start - at + life), easing: "ease-in" },
        { transform: pose(tx, ty + fall, spin, tumble, 0.8), opacity: 0, filter: "brightness(0.7)" },
      ], { duration: start - at + life, delay: at });
    }

    // Chips: specks of the card, the fastest things out of the impact.
    for (let i = 0; i < 12; i++) {
      const d = 2 + Math.random() * 3, el = this.bit("duel-fx-chip", at0, d, d * (0.6 + Math.random()), rgb);
      const a = hit ? Math.atan2(-hit, 0) + (Math.random() - 0.5) * 2.6 : Math.random() * Math.PI * 2;
      const r = Math.max(w, h) * (0.8 + Math.random() * 1.2);
      this.once(el, [
        { transform: "translate(0, 0) rotate(0deg)", opacity: 1 },
        { transform: `translate(${Math.cos(a) * r}px, ${Math.sin(a) * r + h * 0.4}px) rotate(${Math.random() * 720}deg)`, opacity: 0 },
      ], { duration: dur * (0.6 + Math.random() * 0.4), delay: at + crack, easing: "cubic-bezier(.1,.7,.4,1)" });
    }
    // Dust: a soft cloud where it stood, spreading and settling.
    for (let i = 0; i < 3; i++) {
      const el = this.bit("duel-fx-dust", { x: p.x + (Math.random() - 0.5) * sw * 0.5, y: p.y + sh * (0.1 + Math.random() * 0.25) }, sw * 0.9, sw * 0.6, rgb);
      this.once(el, [
        { transform: "scale(0.4)", opacity: 0 },
        { transform: "scale(1)", opacity: 0.55, offset: 0.3 },
        { transform: `translate(${(Math.random() - 0.5) * w * 0.6}px, ${-h * 0.15}px) scale(1.7)`, opacity: 0 },
      ], { duration: dur * 1.4, delay: at + crack + i * dur * 0.06, easing: "ease-out" });
    }
  }

  /** Where a blow came from on screen for a card destroyed by battle: from above on your side, from below on theirs. */
  private hitFrom(anchor: Anchor): number {
    return this.find(anchor)?.closest(".duel-side-mine") ? -1 : 1;
  }

  /** A Tributed card's light: sparks rising off where it stood. */
  private rise(p: Point, w: number, h: number, at: number, dur: number, rgb: string) {
    for (let i = 0; i < 9; i++) {
      const x = p.x + (Math.random() - 0.5) * w, y = p.y + (Math.random() - 0.3) * h * 0.8, d = 3 + Math.random() * 4;
      const el = this.bit("duel-fx-mote", { x, y }, d, d, rgb);
      const up = h * (0.7 + Math.random() * 0.8), sway = (Math.random() - 0.5) * w * 0.5;
      this.once(el, [
        { transform: "translate(0, 0) scale(0.4)", opacity: 0 },
        { transform: `translate(${sway * 0.4}px, ${-up * 0.3}px) scale(1)`, opacity: 1, offset: 0.25 },
        { transform: `translate(${sway}px, ${-up}px) scale(0.3)`, opacity: 0 },
      ], { duration: dur * (0.8 + Math.random() * 0.5), delay: at + Math.random() * dur * 0.3, easing: "ease-out" });
    }
  }

  /** What's left of a card that broke or burnt away: a light that travels to where the card went. */
  private mote(from: Point, to: Point, at: number, dur: number, rgb: string) {
    const el = this.bit("duel-fx-mote", from, 9, 9, rgb);
    this.once(el, [
      { transform: "translate(0, 0) scale(0.4)", opacity: 0 },
      { transform: `translate(${(to.x - from.x) * 0.12}px, ${(to.y - from.y) * 0.12}px) scale(1.2)`, opacity: 1, offset: 0.2, easing: "ease-in" },
      { transform: `translate(${to.x - from.x}px, ${to.y - from.y}px) scale(0.7)`, opacity: 0.5 },
    ], { duration: Math.max(1, dur), delay: at });
  }

  /** One element of an effect, centred on `p`, in a player's colour; unseen until it's animated. */
  private bit(cls: string, p: Point, w: number, h: number, rgb: string): HTMLElement {
    const el = document.createElement("div");
    el.className = `duel-fx-bit ${cls}`;
    el.style.cssText = `left:${p.x - w / 2}px;top:${p.y - h / 2}px;width:${w}px;height:${h}px;opacity:0;--fx-rgb:${rgb}`;
    this.layer.append(el);
    this.ghosts.push(el);
    return el;
  }

  /** Plays an effect's element once and removes it. */
  private once(el: HTMLElement, frames: Keyframe[], options: KeyframeAnimationOptions) {
    const a = el.animate(frames, options);
    a.onfinish = () => el.remove();
    this.animations.push(a);
  }

  /** The colour of the player an anchor belongs to ("r, g, b"): its side of the field sets `--side` (YGO-239). */
  /** How far a card at an anchor is turned (YGO-254): 180 on the opponent's side of the field, else 0 (CSS's --turn). */
  private turnAt(anchor: Anchor): number {
    const el = this.find(anchor);
    return el ? parseFloat(getComputedStyle(el).getPropertyValue("--turn")) || 0 : 0;
  }

  private sideRgb(anchor: Anchor): string {
    const el = this.find(anchor);
    return (el && getComputedStyle(el).getPropertyValue("--side").trim()) || this.glowRgb;
  }

  /** A zone's width on screen at an anchor: what the effects there are sized by. */
  private span(anchor: Anchor): number {
    const el = this.find(anchor);
    const zone = el?.closest<HTMLElement>(".duel-zone") ?? el;
    return Math.max(36, Math.min(140, zone?.getBoundingClientRect().width ?? 64));
  }

  // ---- helpers

  private run(el: HTMLElement, frames: Keyframe[], options: KeyframeAnimationOptions) {
    this.animations.push(el.animate(frames, options));
  }

  /** The board's element at an anchor (the card in a zone, or a pile, hand, deck or LP). */
  private find(anchor: Anchor): HTMLElement | null {
    return this.board.querySelector<HTMLElement>(`[data-anchor="${CSS.escape(anchor)}"]`);
  }

  /** The card in a zone, if there's one now (not the empty zone). */
  private card(anchor: Anchor): HTMLElement | null {
    const el = this.find(anchor);
    return el?.classList.contains("duel-card") ? el : null;
  }

  /** The card in a hand's `slot` (yours, or a card back in your opponent's), if the hand has that many. */
  private handSlot(hand: Anchor, slot: number): HTMLElement | null {
    const cards = this.find(hand)?.querySelectorAll<HTMLElement>(":scope > .duel-card, :scope > .duel-card-back");
    return cards?.[slot] ?? null;
  }

  /** An anchor's centre, in the board's coordinates (the layer's: it scrolls with the board). */
  private center(anchor: Anchor): Point | null {
    const el = this.find(anchor);
    return el ? this.centerOf(el) : null;
  }

  private centerOf(el: HTMLElement): Point {
    const r = el.getBoundingClientRect();
    return {
      x: r.left + r.width / 2 - this.origin.left - this.board.clientLeft + this.board.scrollLeft,
      y: r.top + r.height / 2 - this.origin.top - this.board.clientTop + this.board.scrollTop,
    };
  }

  private hideUntil(el: HTMLElement, ms: number, then: () => void) {
    const until = Math.max(this.hidden.get(el) ?? 0, ms);
    this.hidden.set(el, until);
    el.style.visibility = "hidden";
    this.later(ms, () => {
      if (this.hidden.get(el) !== until || ms < until) return;
      el.style.visibility = "";
      this.hidden.delete(el);
      then();
    });
  }

  /** A flying copy of a card in the layer, at the top left until animated. `holdAt`: it stands in for a card that left. */
  private ghost(look: Look, holdAt: Anchor | null): HTMLElement {
    const g = document.createElement("div");
    g.className = `duel-ghost${look.defense ? " defense" : ""}`;
    if (holdAt) g.dataset.ghost = holdAt;
    if (look.faceDown || !look.code) {
      const back = document.createElement("span");
      back.className = "duel-card-back";
      // YGO-279: in its owner's sleeve, copied from one of their backs on the board (their Deck has one while it holds cards).
      const sleeved = look.seat === undefined ? null
        : this.board.querySelector<HTMLElement>(`.duel-card-back[data-seat="${look.seat}"]`);
      if (sleeved) {
        back.classList.add(...[...sleeved.classList].filter((c) => c === "sleeved" || c.startsWith("look-")));
        back.innerHTML = sleeved.innerHTML;
        // YGO-280: the player's border colour too.
        const edge = sleeved.style.getPropertyValue("--card-back-edge");
        if (edge) back.style.setProperty("--card-back-edge", edge);
      }
      g.append(back);
    } else if (this.images && look.token && !hasOwnCard(look.code)) {
      g.append(tokenElement(look.code, look.name));
    } else if (this.images) {
      const img = document.createElement("img");
      img.src = cardImageUrl(look.code, "small");
      img.alt = "";
      img.className = "duel-ghost-face";
      g.append(img);
    } else {
      const name = document.createElement("span");
      name.className = "duel-ghost-name";
      name.textContent = look.name ?? "Card";
      g.append(name);
    }
    g.style.opacity = "0";
    this.layer.append(g);
    this.ghosts.push(g);
    return g;
  }
}

interface Point { x: number; y: number }

function size(el: HTMLElement): { w: number; h: number } {
  return { w: el.offsetWidth, h: el.offsetHeight };
}

/** A ghost's current transform (its place), so a lunge can add to it. */
function getComputedTransform(el: HTMLElement): string {
  const t = getComputedStyle(el).transform;
  return t && t !== "none" ? t : "";
}
