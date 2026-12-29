/**
 * The sound levels' measurement (YGO-304), run in a browser by run.mjs: each duel sound played by the real Sfx, at the
 * default volume, into an OfflineAudioContext; its loudness (levels.ts) set against its tier's. `window.levels()`
 * answers the rows.
 */
import { HELD, MADE_LEVEL, RAISE_AT_MOST_DB, TIER, TIER_LOUDNESS } from "../../src/pages/duel/levels";
import { RECORDED } from "../../src/pages/duel/recordings";
import { Sfx, type SoundName } from "../../src/pages/duel/sound";

const RATE = 48000;
/** The slider's default (50). */
const VOLUME = 0.5;

export interface Row {
  sound: SoundName; tier: string; source: "recording" | "made"; loudness: number; target: number;
  /** dB to the target, and as far as the limits allow. */
  wanted: number; change: number; limit: string;
  /** The level now and the one that makes `change` (a recording's gain, or a made sound's MADE_LEVEL). */
  level: number; suggested: number;
}

/** The sound rendered alone, as one channel of samples. */
async function render(name: SoundName, buffer: AudioBuffer | null): Promise<Float32Array> {
  const ctx = new OfflineAudioContext(1, RATE * 5, RATE);
  Object.defineProperty(ctx, "state", { get: () => "running" });   // Sfx plays only into a running context
  const sfx = new Sfx();
  // Its insides, from outside: the context, output chain and recordings are private to the page's code.
  const inside = sfx as unknown as { ctx: BaseAudioContext; wire(c: BaseAudioContext): void; recorded: Map<SoundName, AudioBuffer> };
  inside.ctx = ctx;
  inside.wire(ctx);
  if (buffer) inside.recorded.set(name, buffer);
  sfx.volume = VOLUME;
  sfx.play(name);
  return (await ctx.startRendering()).getChannelData(0);
}

/** One biquad stage over `x` (direct form I). */
function biquad(x: Float32Array, [b0, b1, b2]: number[], [a1, a2]: number[]): Float32Array {
  const y = new Float32Array(x.length);
  let x1 = 0, x2 = 0, y1 = 0, y2 = 0;
  for (let i = 0; i < x.length; i++) {
    const v = x[i], o = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
    x2 = x1; x1 = v; y2 = y1; y1 = o; y[i] = o;
  }
  return y;
}

/** The loudest 100 ms of `x`, K-weighted (ITU-R BS.1770's filters at 48 kHz), in LUFS. */
export function loudness(x: Float32Array): number {
  const shelf = biquad(x, [1.53512485958697, -2.69169618940638, 1.19839281085285], [-1.69065929318241, 0.73248077421585]);
  const y = biquad(shelf, [1, -2, 1], [-1.99004745483398, 0.99007225036621]);
  const win = RATE / 10, hop = RATE / 100;
  const sums = new Float64Array(y.length + 1);
  for (let i = 0; i < y.length; i++) sums[i + 1] = sums[i] + y[i] * y[i];
  let best = 0;
  for (let i = 0; i + win <= y.length; i += hop) best = Math.max(best, (sums[i + win] - sums[i]) / win);
  return -0.691 + 10 * Math.log10(best + 1e-20);
}

async function levels(): Promise<Row[]> {
  const decoder = new OfflineAudioContext(1, RATE, RATE);
  const rows: Row[] = [];
  for (const [sound, tier] of Object.entries(TIER) as [SoundName, keyof typeof TIER_LOUDNESS][]) {
    const rec = RECORDED[sound];
    const buffer = rec ? await decoder.decodeAudioData(await (await fetch(`/sounds/${rec.file}`)).arrayBuffer()) : null;
    const l = loudness(await render(sound, buffer));
    const target = TIER_LOUDNESS[tier], wanted = target - l;
    const held = HELD[sound] !== undefined && wanted > 0, capped = !held && wanted > RAISE_AT_MOST_DB;
    const change = held ? 0 : Math.min(wanted, RAISE_AT_MOST_DB);
    const level = rec ? rec.gain : MADE_LEVEL[sound] ?? 1;
    rows.push({ sound, tier, source: rec ? "recording" : "made", loudness: l, target, wanted, change,
      limit: held ? `held: ${HELD[sound]}` : capped ? `capped (wants ${wanted.toFixed(1)} dB)` : "", level, suggested: level * 10 ** (change / 20) });
  }
  return rows;
}

Object.assign(window, { levels, levelsReady: true });
