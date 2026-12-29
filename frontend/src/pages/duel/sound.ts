import { MADE_LEVEL } from "./levels";
import { RECORDED } from "./recordings";

/**
 * The duel's sound effects (YGO-117). Most are recordings (YGO-248, recordings.ts: files in public/sounds/, fetched
 * once the page is first clicked); the rest, and any recording not loaded yet, are made in the browser with the Web
 * Audio API: a few oscillators and filtered noise bursts with short volume envelopes.
 *
 * Browsers only allow sound after the page has been clicked or tapped; the first click unlocks it (and every action
 * in a duel is a click, so in practice it's always unlocked by the time something happens).
 */
export type SoundName =
  | "draw" | "land" | "summon" | "set" | "flip" | "turn" | "toGrave" | "attack" | "hit" | "damage" | "gain"
  | "chain" | "negate" | "coin" | "dice" | "shuffle" | "yourTurn" | "theirTurn" | "victory" | "defeat"
  // YGO-242: a destroyed card breaking, a Tributed one burning away, the turn moving to its next phase.
  | "shatter" | "tribute" | "phase"
  // YGO-243: a player's ace arrives.
  | "ace"
  // The draft room's reveal (YGO-138): the card shakes, flips, lands big, flies off.
  | "rumble" | "shimmer" | "reveal" | "whoosh"
  // YGO-248: a Spell or a Trap activated (landing face-up, or a Set one turned face-up). Made, they are land and flip.
  | "spell" | "trap";

/** The two kinds of sound, each with its own volume under the master one (YGO-248): tunes, and everything else. */
export type SoundGroup = "tunes" | "cards";
const TUNES: ReadonlySet<SoundName> = new Set<SoundName>(["yourTurn", "theirTurn", "ace", "victory", "defeat"]);
export const groupOf = (name: SoundName): SoundGroup => (TUNES.has(name) ? "tunes" : "cards");
/** Where each group's volume is kept (percent of the master volume, 100 by default), shared by the duel and the draft. */
export const GROUP_KEYS: Record<SoundGroup, string> = { tunes: "sound.tunes", cards: "sound.cards" };
export function storedGroupVolume(group: SoundGroup): number {
  try {
    const v = localStorage.getItem(GROUP_KEYS[group]);
    return v !== null && Number(v) >= 0 && Number(v) <= 100 ? Number(v) : 100;
  } catch { return 100; }
}

export class Sfx {
  private ctx: AudioContext | null = null;
  private master: GainNode | null = null;
  /** Each group's volume, between the sounds and the master volume. */
  private buses: Record<SoundGroup, GainNode> | null = null;
  /** Where the sound being played goes: its group's bus. */
  private out: GainNode | null = null;
  private noiseBuffer: AudioBuffer | null = null;
  /** The recordings decoded so far, by sound. */
  private recorded = new Map<SoundName, AudioBuffer>();
  /** 0 (off) to 1. */
  volume = 0.5;

  constructor() {
    if (typeof window === "undefined") return;
    const unlock = () => {
      this.context()?.resume().catch(() => {});
    };
    window.addEventListener("pointerdown", unlock, { passive: true });
    window.addEventListener("keydown", unlock);
  }

  /** Plays a sound now. `strength` (about 0.5 to 2) makes damage and hits bigger. */
  play(name: SoundName, strength = 1): void {
    if (this.volume <= 0) return;
    const ctx = this.context();
    if (!ctx || ctx.state !== "running" || !this.master) return;
    // Loudness is heard roughly as the square of the slider.
    this.master.gain.value = this.volume * this.volume * 0.9;
    // A group's slider is heard as the square of it too; read each time, so the draft room follows the duel's settings.
    const group = groupOf(name), g = storedGroupVolume(group) / 100;
    if (g <= 0) return;
    this.buses![group].gain.value = g * g;
    this.out = this.buses![group];
    const t = ctx.currentTime + 0.005;
    const rec = this.recorded.get(name), level = RECORDED[name]?.gain;
    // A recording grows more gently with the size of the blow than a made sound: a big hit is louder, not jarring.
    if (rec && level) return this.sample(t, rec, level * Math.sqrt(strength));
    // A made sound's level against the others (YGO-304, levels.ts).
    const made = MADE_LEVEL[name];
    if (made !== undefined && made !== 1) {
      const g = ctx.createGain();
      g.gain.value = made;
      g.connect(this.out);
      this.out = g;
    }
    switch (name) {
      case "spell": return this.play("land", strength);
      case "trap": return this.play("flip", strength);
      case "draw": return this.noise(t, 0.09, 2800, 6000, 0.25);
      case "land":
        // A card coming down hard (YGO-242): a low thud under the slap.
        this.tone(t, 0.24, "sine", 140, 42, 0.7);
        this.tone(t, 0.3, "triangle", 72, 38, 0.3);
        return this.noise(t, 0.07, 1500, 320, 0.3);
      case "set":
        this.tone(t, 0.1, "sine", 120, 70, 0.35);
        return this.noise(t, 0.03, 1500, 800, 0.12);
      case "summon":
        // A Special Summon: the thud, light rushing up, and a bright chord over it.
        this.tone(t, 0.3, "sine", 130, 40, 0.75);
        this.tone(t, 0.4, "triangle", 66, 36, 0.3);
        this.noise(t, 0.4, 350, 5200, 0.2);
        [523, 659, 784, 1047, 1319].forEach((f, i) => this.tone(t + 0.04 + i * 0.045, 0.5, "triangle", f, f, 0.11));
        return;
      case "ace":
        // An ace arrives: its band sweeps in, a deep hit as it stops, and a slow rising chord held over it.
        this.noise(t, 0.3, 500, 4200, 0.22);
        this.tone(t + 0.26, 0.5, "sine", 110, 38, 0.7);
        this.tone(t + 0.26, 0.6, "triangle", 55, 34, 0.25);
        [196, 294, 392, 494, 587, 784].forEach((f, i) => this.tone(t + 0.3 + i * 0.07, 1.1, "triangle", f, f, 0.1));
        return this.noise(t + 0.3, 0.9, 6000, 1500, 0.06);
      case "flip": return this.noise(t, 0.05, 3500, 2000, 0.25);
      case "turn": return this.tone(t, 0.12, "triangle", 330, 440, 0.15);
      case "toGrave":
        this.noise(t, 0.18, 1200, 300, 0.18);
        return this.tone(t, 0.2, "sine", 220, 110, 0.12);
      case "attack": return this.noise(t, 0.28, 600, 3200, 0.3 * strength);
      case "hit":
        // The blow: a deep punch, a crack on top of it, and its rumble dying away.
        this.tone(t, 0.3, "sine", 120, 36, 0.8 * strength);
        this.noise(t, 0.05, 4200, 1800, 0.4 * strength);
        this.noise(t, 0.16, 1400, 260, 0.3 * strength);
        return this.tone(t + 0.02, 0.35, "triangle", 60, 34, 0.25 * strength);
      case "shatter":
        // Breaking: a thump, then bright fragments scattering, and two falling pings.
        this.tone(t, 0.2, "sine", 150, 50, 0.45);
        for (let i = 0; i < 7; i++) this.noise(t + i * 0.035 + Math.random() * 0.02, 0.05 + Math.random() * 0.05, 4000 + Math.random() * 3500, 2500, 0.2);
        this.tone(t + 0.02, 0.3, "sine", 2300, 1100, 0.06);
        return this.tone(t + 0.09, 0.35, "sine", 1700, 800, 0.05);
      case "tribute":
        // Burning away to light: a rising rush with soft notes climbing over it.
        this.noise(t, 0.5, 700, 6500, 0.26);
        [392, 523, 784, 1047].forEach((f, i) => this.tone(t + 0.05 + i * 0.07, 0.45, "sine", f, f * 1.01, 0.13));
        return;
      case "phase":
        this.tone(t, 0.09, "triangle", 660, 880, 0.07);
        return this.noise(t, 0.12, 2500, 6000, 0.05);
      case "damage": {
        const s = Math.min(2, strength);
        this.tone(t, 0.3 + 0.15 * s, "sawtooth", 180, 60, 0.18 * s);
        return this.tone(t, 0.35, "sine", 90, 40, 0.5 * s);
      }
      case "gain":
        [523, 784].forEach((f, i) => this.tone(t + i * 0.08, 0.4, "sine", f, f, 0.2));
        return;
      case "chain":
        this.tone(t, 0.6, "sine", 880, 880, 0.18);
        return this.tone(t, 0.6, "sine", 1320, 1320, 0.08);
      case "negate":
        this.tone(t, 0.35, "square", 300, 120, 0.12);
        return this.noise(t, 0.2, 900, 300, 0.15);
      case "coin":
        [2100, 2400, 2100, 2600].forEach((f, i) => this.tone(t + i * 0.07, 0.12, "sine", f, f, 0.1));
        return;
      case "dice":
        for (let i = 0; i < 6; i++) this.noise(t + i * 0.06 + Math.random() * 0.02, 0.03, 2500, 1500, 0.22);
        return;
      case "shuffle":
        for (let i = 0; i < 5; i++) this.noise(t + i * 0.05, 0.04, 3000, 4500, 0.12);
        return;
      case "yourTurn":
        this.tone(t, 0.25, "triangle", 392, 392, 0.2);
        return this.tone(t + 0.15, 0.4, "triangle", 587, 587, 0.2);
      case "theirTurn":
        this.tone(t, 0.25, "triangle", 392, 392, 0.18);
        return this.tone(t + 0.15, 0.4, "triangle", 294, 294, 0.18);
      case "victory":
        [523, 659, 784, 1047].forEach((f, i) => this.tone(t + i * 0.14, i === 3 ? 0.9 : 0.25, "triangle", f, f, 0.22));
        return;
      case "rumble":
        this.tone(t, 0.55, "sine", 62, 44, 0.4);
        for (let i = 0; i < 6; i++) this.noise(t + i * 0.08, 0.09, 420, 160, 0.16);
        return;
      case "shimmer":
        this.noise(t, 0.16, 1800, 7000, 0.22);
        [1047, 1319, 1568, 2093].forEach((f, i) => this.tone(t + 0.04 + i * 0.035, 0.45, "sine", f, f, 0.05));
        return;
      case "reveal":
        // A deep hit with a bright chord over it: the card arriving with weight.
        this.tone(t, 0.7, "sine", 120, 38, 0.85);
        this.noise(t, 0.3, 1400, 160, 0.4);
        this.tone(t, 0.9, "sawtooth", 65, 60, 0.07);
        [262, 330, 392, 523, 659].forEach((f, i) => this.tone(t + 0.03 + i * 0.012, 1.4, "triangle", f, f, 0.1));
        return;
      case "whoosh":
        this.noise(t, 0.6, 260, 4200, 0.32);
        return this.tone(t, 0.5, "sine", 180, 420, 0.06);
      case "defeat":
        [392, 330, 262, 196].forEach((f, i) => this.tone(t + i * 0.18, i === 3 ? 1 : 0.3, "triangle", f, f, 0.2));
        return;
    }
  }

  private context(): AudioContext | null {
    if (this.ctx) return this.ctx;
    const Ctor = window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!Ctor) return null;
    this.ctx = new Ctor();
    this.wire(this.ctx);
    this.load(this.ctx);
    return this.ctx;
  }

  /** Fetches and decodes the recordings; each one is used as soon as it's ready (until then the made sound plays). */
  private load(ctx: AudioContext) {
    for (const [name, r] of Object.entries(RECORDED) as [SoundName, { file: string }][]) {
      fetch(`/sounds/${r.file}`)
        .then((res) => (res.ok ? res.arrayBuffer() : Promise.reject(new Error(res.statusText))))
        .then((b) => ctx.decodeAudioData(b))
        .then((buf) => this.recorded.set(name, buf))
        .catch(() => { /* keeps the made sound */ });
    }
  }

  /** A recording, at `gain`, into the volume and the soft ceiling like the made sounds. */
  private sample(t: number, buffer: AudioBuffer, gain: number) {
    const ctx = this.ctx!, src = ctx.createBufferSource(), g = ctx.createGain();
    src.buffer = buffer;
    g.gain.value = gain;
    src.connect(g).connect(this.out!);
    src.start(t);
  }

  /** The output chain and the noise, built on a context. */
  private wire(ctx: BaseAudioContext) {
    this.master = ctx.createGain();
    // A soft ceiling after the volume (YGO-242): several loud sounds at once (a hit, its damage, a card breaking)
    // used to clip and crackle at high volume. Up to 0.6 of full scale nothing changes (so every sound is exactly
    // as loud as before at ordinary volumes); above that the peaks are rounded off towards 1 and never pass it.
    // The curve covers inputs up to twice full scale, so the signal is halved going in.
    const half = ctx.createGain();
    half.gain.value = 0.5;
    const ceiling = ctx.createWaveShaper();
    const curve = new Float32Array(2049);
    for (let i = 0; i < curve.length; i++) {
      const x = (i / (curve.length - 1)) * 4 - 2, a = Math.abs(x);
      curve[i] = Math.sign(x) * (a <= 0.6 ? a : 0.6 + 0.4 * Math.tanh((a - 0.6) / 0.4));
    }
    ceiling.curve = curve;
    this.master.connect(half).connect(ceiling).connect(ctx.destination);
    const bus = () => { const b = ctx.createGain(); b.connect(this.master!); return b; };
    this.buses = { tunes: bus(), cards: bus() };
    // One second of white noise, reused by every noise burst.
    const buffer = ctx.createBuffer(1, ctx.sampleRate, ctx.sampleRate);
    const data = buffer.getChannelData(0);
    for (let i = 0; i < data.length; i++) data[i] = Math.random() * 2 - 1;
    this.noiseBuffer = buffer;
  }

  /** A tone gliding from `from` to `to` Hz, with a quick attack and an exponential fade over `dur` seconds. */
  private tone(t: number, dur: number, type: OscillatorType, from: number, to: number, gain: number) {
    const ctx = this.ctx!, osc = ctx.createOscillator(), g = ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(from, t);
    if (to !== from) osc.frequency.exponentialRampToValueAtTime(Math.max(1, to), t + dur);
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(Math.max(0.0002, gain), t + 0.008);
    g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    osc.connect(g).connect(this.out!);
    osc.start(t);
    osc.stop(t + dur + 0.02);
  }

  /** A burst of noise through a band-pass filter sweeping from `from` to `to` Hz. */
  private noise(t: number, dur: number, from: number, to: number, gain: number) {
    const ctx = this.ctx!, src = ctx.createBufferSource(), filter = ctx.createBiquadFilter(), g = ctx.createGain();
    src.buffer = this.noiseBuffer;
    filter.type = "bandpass";
    filter.Q.value = 1.2;
    filter.frequency.setValueAtTime(from, t);
    filter.frequency.exponentialRampToValueAtTime(Math.max(1, to), t + dur);
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(Math.max(0.0002, gain), t + 0.005);
    g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    src.connect(filter).connect(g).connect(this.out!);
    src.start(t, Math.random() * 0.5);
    src.stop(t + dur + 0.02);
  }
}
