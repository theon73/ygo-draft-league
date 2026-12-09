/**
 * The duel's sound effects (YGO-117), made in the browser with the Web Audio API: no audio files, so nothing to
 * license or download. Each sound is a few oscillators and filtered noise bursts with short volume envelopes.
 *
 * Browsers only allow sound after the page has been clicked or tapped; the first click unlocks it (and every action
 * in a duel is a click, so in practice it's always unlocked by the time something happens).
 */
export type SoundName =
  | "draw" | "land" | "summon" | "set" | "flip" | "turn" | "toGrave" | "attack" | "hit" | "damage" | "gain"
  | "chain" | "negate" | "coin" | "dice" | "shuffle" | "yourTurn" | "theirTurn" | "victory" | "defeat"
  // The draft room's reveal (YGO-138): the card shakes, flips, lands big, flies off.
  | "rumble" | "shimmer" | "reveal" | "whoosh";

export class Sfx {
  private ctx: AudioContext | null = null;
  private master: GainNode | null = null;
  private noiseBuffer: AudioBuffer | null = null;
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
  play(name: SoundName, strength = 1) {
    if (this.volume <= 0) return;
    const ctx = this.context();
    if (!ctx || ctx.state !== "running" || !this.master) return;
    // Loudness is heard roughly as the square of the slider.
    this.master.gain.value = this.volume * this.volume * 0.9;
    const t = ctx.currentTime + 0.005;
    switch (name) {
      case "draw": return this.noise(t, 0.09, 2800, 6000, 0.25);
      case "land":
        this.tone(t, 0.14, "sine", 150, 60, 0.55);
        return this.noise(t, 0.04, 1800, 900, 0.2);
      case "set":
        this.tone(t, 0.1, "sine", 120, 70, 0.35);
        return this.noise(t, 0.03, 1500, 800, 0.12);
      case "summon":
        this.tone(t, 0.14, "sine", 150, 60, 0.5);
        [523, 659, 784, 1047].forEach((f, i) => this.tone(t + 0.04 + i * 0.05, 0.35, "triangle", f, f, 0.12));
        return;
      case "flip": return this.noise(t, 0.05, 3500, 2000, 0.25);
      case "turn": return this.tone(t, 0.12, "triangle", 330, 440, 0.15);
      case "toGrave":
        this.noise(t, 0.18, 1200, 300, 0.18);
        return this.tone(t, 0.2, "sine", 220, 110, 0.12);
      case "attack": return this.noise(t, 0.28, 600, 3200, 0.3 * strength);
      case "hit":
        this.tone(t, 0.22, "sine", 110, 45, 0.7 * strength);
        return this.noise(t, 0.08, 2500, 600, 0.35 * strength);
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
    this.master = this.ctx.createGain();
    this.master.connect(this.ctx.destination);
    // One second of white noise, reused by every noise burst.
    const buffer = this.ctx.createBuffer(1, this.ctx.sampleRate, this.ctx.sampleRate);
    const data = buffer.getChannelData(0);
    for (let i = 0; i < data.length; i++) data[i] = Math.random() * 2 - 1;
    this.noiseBuffer = buffer;
    return this.ctx;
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
    osc.connect(g).connect(this.master!);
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
    src.connect(filter).connect(g).connect(this.master!);
    src.start(t, Math.random() * 0.5);
    src.stop(t + dur + 0.02);
  }
}
