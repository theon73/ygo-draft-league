import { type RefObject, useLayoutEffect, useRef, useState } from "react";
import type { DuelState } from "../../api/duel";
import { cardImageUrl } from "../../components/CardImage";
import { hasOwnCard, tokenElement } from "./TokenCard";
import { type Anchor, type Cue, type Look, plan } from "./animations";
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
  /** Victory / Defeat is on show: the result waits for it. */
  ending: boolean;
}

export interface Toss { id: number; player: number; coins: boolean; results: number[]; ms: number }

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
  const [ending, setEnding] = useState(false);

  useLayoutEffect(() => {
    running.current?.cancel();
    running.current = null;
    const prev = shown.current;
    shown.current = state;
    setToss(null);
    setEnding(false);
    if (!state) return;
    const p = plan(prev, state, scale);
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
      } else if (c.kind === "end") {
        r.later(c.at, () => setEnding(true));
        r.later(c.at + c.dur, () => setEnding(false), true);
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

  return { lp, pops, links, toss, ending };
}

/** Sounds and the screen shake (YGO-117): played on the animations' timeline, so they follow the speed too. */
export interface Extras {
  sfx: Sfx | null;
  /** The board shakes on a big hit. */
  shake: boolean;
}

/** Damage from this much up shakes the board (twice this, twice as hard). */
const SHAKE_DAMAGE = 2000;

/** When each cue sounds, and how hard: a card lands, an attack hits, LP change, a chain link, a coin spins. */
function soundsFor(cues: Cue[], state: DuelState): [number, SoundName, number][] {
  const out: [number, SoundName, number][] = [];
  for (const c of cues) {
    switch (c.kind) {
      case "move": {
        const landed = c.at + c.shake + c.dur;
        if (c.from.startsWith("deck:") && c.to.startsWith("hand:")) out.push([c.at, "draw", 1]);
        else if (c.land === "field") out.push([landed, c.flash ? "summon" : c.look.faceDown ? "set" : "land", 1]);
        else if (c.land === "pile") out.push([landed, "toGrave", 1]);
        break;
      }
      case "flip": out.push([c.at + c.dur / 2, "flip", 1]); break;
      case "resummon": out.push([c.at, "summon", 1]); break;
      case "turn": out.push([c.at, "turn", 1]); break;
      case "attack": out.push([c.at, "attack", 1], [c.at + c.dur * 0.5, "hit", 1]); break;
      case "lp": out.push([c.at, c.change < 0 ? "damage" : "gain", Math.max(0.6, Math.min(2, Math.abs(c.change) / 1500))]); break;
      case "chain": out.push([c.at, "chain", 1]); break;
      case "link": if (c.state === "negated") out.push([c.at, "negate", 1]); break;
      case "toss": out.push([c.at, c.coins ? "coin" : "dice", 1]); break;
      case "shuffle": out.push([c.at, "shuffle", 1]); break;
      case "end": {
        const r = state.result;
        if (r && r.winner !== null) out.push([c.at, r.winner === 0 ? "victory" : "defeat", 1]);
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

  constructor(private board: HTMLElement, private layer: HTMLElement, private images: boolean) {
    this.origin = board.getBoundingClientRect();
    this.glowRgb = getComputedStyle(board).getPropertyValue("--glow").trim() || "232, 198, 130";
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
    const at = (p: Point, extra = "") => `translate(${p.x - w / 2}px, ${p.y - h / 2}px)${extra}`;
    const fly = c.at + c.shake, landed = fly + c.dur;
    const total = landed;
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
    frames.push({ offset: o(fly), transform: at(from), opacity: 1, easing: "cubic-bezier(.3,.7,.4,1)" });
    const fit = slot ? ` scale(${slot.offsetWidth / (w || 1)})` : "";
    const end = c.land === "field" ? at(to) : slot ? at(to, fit) : at(to, " scale(0.6)");
    frames.push({ offset: 1, transform: end, opacity: c.land === "field" || slot ? 1 : 0.15 });
    const a = ghost.animate(frames, { duration: Math.max(1, total), fill: "forwards" });
    this.animations.push(a);
    a.onfinish = () => ghost.remove();

    if (c.land === "field") {
      const card = this.card(c.to);
      if (card) this.hideUntil(card, landed, () => {
        this.run(card, [{ transform: "scale(1.22)" }, { transform: "scale(0.96)", offset: 0.6 }, { transform: "scale(1)" }], { duration: 300, easing: "ease-out" });
        if (c.flash) this.run(card, [{ boxShadow: `0 0 0 0 rgba(${this.glowRgb},0.95)` }, { boxShadow: `0 0 28px 10px rgba(${this.glowRgb},0)` }], { duration: 700 });
      });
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
    const from = this.center(c.from), to = this.center(c.to);
    if (!el || !from || !to) return;
    const dx = (to.x - from.x) * 0.62, dy = (to.y - from.y) * 0.62;
    const isGhost = el.parentElement === this.layer;
    const base = isGhost ? getComputedTransform(el) : "";
    this.run(el, [
      { offset: 0, transform: `${base} translate(0, 0) scale(1)`, zIndex: 6 },
      { offset: 0.2, transform: `${base} translate(${-dx * 0.08}px, ${-dy * 0.08}px) scale(1.06)`, zIndex: 6, easing: "ease-in" },
      { offset: 0.5, transform: `${base} translate(${dx}px, ${dy}px) scale(1.12)`, zIndex: 6 },
      { offset: 0.62, transform: `${base} translate(${dx}px, ${dy}px) scale(1.12)`, zIndex: 6, easing: "ease-out" },
      { offset: 1, transform: `${base} translate(0, 0) scale(1)`, zIndex: 6 },
    ], { duration: c.dur, delay: c.at });
    // The target flinches when it's hit.
    const target = this.card(c.to) ?? this.find(c.to);
    if (target) this.run(target, [{ transform: "translateX(0)" }, { transform: "translateX(-4px)" }, { transform: "translateX(4px)" }, { transform: "translateX(0)" }],
      { duration: c.dur * 0.25, delay: c.at + c.dur * 0.5 });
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
