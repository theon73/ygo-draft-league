import { type ReactNode, useId } from "react";

// The designed sleeves and mats (YGO-279, docs/cosmetics.md): drawn here as SVG in the site's purples and gold, with the
// player's colour (`currentColor`: yours, or the opponent's on their side) as each one's highlight. Theo, 2026-12-27:
// the first set, flat gradient patterns in one colour, didn't use the purple and looked basic. Each is drawn for its
// shape: a sleeve (240 × 350, a frame and an emblem in the middle) or a mat (1600 × 450, the field's half).
//
// The backend's Cosmetics.DESIGNS lists the same names: add one in both places.

export const DESIGN_LABELS: Record<string, string> = {
  arena: "Arena", nebula: "Nebula", sigil: "Sigil", scales: "Scales",
  circuit: "Circuit", sunburst: "Sunburst", tide: "Night tide", royal: "Royal",
};

/** The palette: the Arena look's indigos and violets, its gold, and a pale lilac for light. */
const C = {
  deep: "#0b0627", night: "#170d45", royal: "#2a1a73", violet: "#4a30b0", grape: "#6545d6",
  lilac: "#8f72f7", haze: "#cdbfff", gold: "#ffd84a", amber: "#c9951c",
};

interface Ctx { w: number; h: number; m: number; wide: boolean; id: (name: string) => string }

/** A seeded random sequence: a design's stars and traces sit in the same places every time. */
function rng(seed: number) {
  let a = seed;
  return () => {
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const diamond = (cx: number, cy: number, r: number) => `M${cx} ${cy - r}L${cx + r} ${cy}L${cx} ${cy + r}L${cx - r} ${cy}Z`;
const sparkle = (cx: number, cy: number, s: number) => {
  const k = s * 0.22;
  return `M${cx} ${cy - s}L${cx + k} ${cy - k}L${cx + s} ${cy}L${cx + k} ${cy + k}L${cx} ${cy + s}L${cx - k} ${cy + k}L${cx - s} ${cy}L${cx - k} ${cy - k}Z`;
};
const polygon = (cx: number, cy: number, r: number, n: number, turn: number) =>
  Array.from({ length: n }, (_, i) => {
    const a = turn + (i * 2 * Math.PI) / n;
    return `${i ? "L" : "M"}${(cx + r * Math.cos(a)).toFixed(1)} ${(cy + r * Math.sin(a)).toFixed(1)}`;
  }).join("") + "Z";

/** The deep purple ground every design starts from: lighter in the middle. */
function Ground({ c, top = C.royal }: { c: Ctx; top?: string }) {
  return (
    <>
      <defs>
        <radialGradient id={c.id("ground")} cx="50%" cy="45%" r="75%">
          <stop offset="0" stopColor={top} />
          <stop offset="0.6" stopColor={C.night} />
          <stop offset="1" stopColor={C.deep} />
        </radialGradient>
      </defs>
      <rect width={c.w} height={c.h} fill={`url(#${c.id("ground")})`} />
    </>
  );
}

/** A soft light in the player's colour. */
function Glow({ c, cx, cy, r, strength = 0.55, name = "glow", color = "currentColor" }: {
  c: Ctx; cx: number; cy: number; r: number; strength?: number; name?: string; color?: string;
}) {
  return (
    <>
      <defs>
        <radialGradient id={c.id(name)}>
          <stop offset="0" stopColor={color} stopOpacity={strength} />
          <stop offset="1" stopColor={color} stopOpacity="0" />
        </radialGradient>
      </defs>
      <circle cx={cx} cy={cy} r={r} fill={`url(#${c.id(name)})`} />
    </>
  );
}

/** Dark edges, and the sleeve's or mat's border: a gold line and a line in the player's colour inside it. */
function Finish({ c }: { c: Ctx }) {
  const o = c.wide ? 16 : 11, i = c.wide ? 28 : 20, sw = c.wide ? 5 : 5;
  return (
    <>
      <defs>
        <radialGradient id={c.id("vignette")} cx="50%" cy="50%" r="72%">
          <stop offset="0.55" stopColor={C.deep} stopOpacity="0" />
          <stop offset="1" stopColor={C.deep} stopOpacity="0.75" />
        </radialGradient>
      </defs>
      <rect width={c.w} height={c.h} fill={`url(#${c.id("vignette")})`} />
      <rect x={o} y={o} width={c.w - 2 * o} height={c.h - 2 * o} rx={c.wide ? 26 : 14} fill="none" stroke={C.gold} strokeWidth={sw} strokeOpacity="0.85" />
      <rect x={i} y={i} width={c.w - 2 * i} height={c.h - 2 * i} rx={c.wide ? 18 : 8} fill="none" stroke="currentColor" strokeWidth={sw * 0.5} strokeOpacity="0.7" />
    </>
  );
}

// ---- the designs

/** The site's own mark, large: a diamond in diamonds over a violet lattice. */
function Arena({ c }: { c: Ctx }) {
  const t = c.wide ? 70 : 40;
  const emblem = (cx: number, cy: number, s: number) => (
    <g key={cx}>
      <path d={diamond(cx, cy, s)} fill={C.night} fillOpacity="0.9" stroke="currentColor" strokeWidth={s * 0.09} strokeLinejoin="round" />
      <path d={diamond(cx, cy, s * 0.7)} fill="none" stroke={C.gold} strokeWidth={s * 0.06} />
      <path d={diamond(cx, cy, s * 0.42)} fill="currentColor" />
      <path d={diamond(cx, cy, s * 0.16)} fill="#fff" fillOpacity="0.9" />
    </g>
  );
  return (
    <>
      <Ground c={c} top={C.violet} />
      <defs>
        <pattern id={c.id("lattice")} width={t} height={t} patternUnits="userSpaceOnUse">
          <path d={diamond(t / 2, t / 2, t / 2)} fill="none" stroke={C.lilac} strokeWidth={c.wide ? 3 : 2.5} strokeOpacity="0.4" />
          <circle cx={t / 2} cy={t / 2} r={c.wide ? 3.5 : 2.5} fill={C.haze} fillOpacity="0.5" />
        </pattern>
      </defs>
      <rect width={c.w} height={c.h} fill={`url(#${c.id("lattice")})`} />
      <Glow c={c} cx={c.w / 2} cy={c.h / 2} r={c.m * 0.75} />
      {emblem(c.w / 2, c.h / 2, c.m * 0.36)}
      {c.wide ? [0.13, 0.87].map((x) => emblem(c.w * x, c.h / 2, c.m * 0.2))
        : [[42, 42], [c.w - 42, 42], [42, c.h - 42], [c.w - 42, c.h - 42]].map(([x, y]) =>
          <path key={`${x}-${y}`} d={diamond(x, y, 9)} fill={C.gold} />)}
      <Finish c={c} />
    </>
  );
}

/** Deep space: violet and coloured clouds, stars, and a few gold sparkles. */
function Nebula({ c }: { c: Ctx }) {
  const clouds: [number, number, number, string, number][] = c.wide
    ? [[0.22, 0.4, 0.34, C.grape, 0.8], [0.6, 0.6, 0.3, "currentColor", 0.55], [0.85, 0.3, 0.24, C.violet, 0.9], [0.42, 0.15, 0.2, C.haze, 0.3], [0.05, 0.85, 0.2, "currentColor", 0.4]]
    : [[0.3, 0.3, 0.55, C.grape, 0.8], [0.72, 0.65, 0.5, "currentColor", 0.55], [0.35, 0.85, 0.4, C.violet, 0.9], [0.68, 0.18, 0.32, C.haze, 0.3]];
  const r = rng(c.wide ? 11 : 7);
  const stars = Array.from({ length: c.wide ? 240 : 70 }, () => ({ x: r() * c.w, y: r() * c.h, s: (0.8 + r() * 2.2) * (c.wide ? 1.3 : 1), o: 0.35 + r() * 0.65, gold: r() < 0.12 }));
  const sparkles = c.wide ? [[0.3, 0.3, 22], [0.7, 0.75, 18], [0.9, 0.2, 14], [0.12, 0.65, 16], [0.52, 0.42, 26]] : [[0.3, 0.25, 16], [0.7, 0.55, 22], [0.4, 0.78, 12]];
  return (
    <>
      <rect width={c.w} height={c.h} fill={C.deep} />
      {clouds.map(([x, y, rad, color, op], i) => (
        <Glow key={i} c={c} name={`cloud${i}`} cx={x * c.w} cy={y * c.h} r={rad * Math.max(c.w, c.h)} strength={op} color={color} />
      ))}
      {stars.map((s, i) => <circle key={i} cx={s.x} cy={s.y} r={s.s} fill={s.gold ? C.gold : "#fff"} fillOpacity={s.o} />)}
      {sparkles.map(([x, y, s], i) => <path key={i} d={sparkle(x * c.w, y * c.h, s)} fill={i % 2 ? C.gold : "#fff"} />)}
      <Finish c={c} />
    </>
  );
}

/** A summoning circle: rings, a six-pointed star and runes, glowing in the middle. */
function Sigil({ c }: { c: Ctx }) {
  const circle = (cx: number, cy: number, R: number, faint = false) => (
    <g key={cx} opacity={faint ? 0.55 : 1}>
      <circle cx={cx} cy={cy} r={R} fill="none" stroke="currentColor" strokeWidth={R * 0.035} />
      <circle cx={cx} cy={cy} r={R * 0.9} fill="none" stroke={C.haze} strokeWidth={R * 0.04} strokeDasharray={`${R * 0.03} ${R * 0.07}`} strokeOpacity="0.8" />
      <circle cx={cx} cy={cy} r={R * 0.8} fill="none" stroke={C.gold} strokeWidth={R * 0.022} />
      <path d={polygon(cx, cy, R * 0.8, 3, -Math.PI / 2)} fill="none" stroke={C.lilac} strokeWidth={R * 0.035} strokeLinejoin="round" />
      <path d={polygon(cx, cy, R * 0.8, 3, Math.PI / 2)} fill="none" stroke={C.lilac} strokeWidth={R * 0.035} strokeLinejoin="round" />
      <circle cx={cx} cy={cy} r={R * 0.4} fill="none" stroke="currentColor" strokeWidth={R * 0.025} strokeOpacity="0.8" />
      {Array.from({ length: 6 }, (_, i) => {
        const a = -Math.PI / 2 + (i * Math.PI) / 3;
        return <circle key={i} cx={cx + R * 0.8 * Math.cos(a)} cy={cy + R * 0.8 * Math.sin(a)} r={R * 0.055} fill={C.gold} />;
      })}
      <circle cx={cx} cy={cy} r={R * 0.16} fill="currentColor" />
      <circle cx={cx} cy={cy} r={R * 0.07} fill="#fff" />
    </g>
  );
  return (
    <>
      <Ground c={c} />
      <Glow c={c} cx={c.w / 2} cy={c.h / 2} r={c.m * 0.62} strength={0.6} />
      {c.wide && [0.14, 0.86].map((x) => circle(c.w * x, c.h / 2, c.m * 0.3, true))}
      {circle(c.w / 2, c.h / 2, c.m * 0.44)}
      <Finish c={c} />
    </>
  );
}

/** Overlapping scales, each lit along its rim in the player's colour. */
function Scales({ c }: { c: Ctx }) {
  const t = c.wide ? 64 : 36, r = t * 0.52;
  // Rows from the bottom up, so each row lies over the one under it and the scales point down.
  const rows: [number, number][] = [[0, t], [t, t], [t / 2, t / 2], [0, 0], [t, 0]];
  return (
    <>
      <defs>
        <linearGradient id={c.id("scale")} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0.35" stopColor={C.night} />
          <stop offset="0.75" stopColor={C.violet} />
          <stop offset="1" stopColor={C.lilac} />
        </linearGradient>
        <pattern id={c.id("scales")} width={t} height={t} patternUnits="userSpaceOnUse">
          {rows.map(([x, y]) => (
            <circle key={`${x}-${y}`} cx={x} cy={y} r={r} fill={`url(#${c.id("scale")})`} stroke="currentColor" strokeWidth={t * 0.05} strokeOpacity="0.85" />
          ))}
        </pattern>
      </defs>
      <rect width={c.w} height={c.h} fill={C.night} />
      <rect width={c.w} height={c.h} fill={`url(#${c.id("scales")})`} />
      <Glow c={c} cx={c.w / 2} cy={c.h * 0.45} r={c.m * 0.7} strength={0.35} name="sheen" color={C.haze} />
      <Finish c={c} />
    </>
  );
}

/** A circuit board: violet traces, some lit in the player's colour, around a gold-pinned chip. */
function Circuit({ c }: { c: Ctx }) {
  const r = rng(c.wide ? 23 : 5);
  const step = c.wide ? 36 : 22;
  const traces = Array.from({ length: c.wide ? 34 : 14 }, (_, i) => {
    const fromLeft = i % 2 === 0;
    const y = Math.round((0.06 + r() * 0.88) * c.h / step) * step;
    const run = (0.12 + r() * 0.25) * c.w, bend = (r() < 0.5 ? -1 : 1) * step * (1 + Math.floor(r() * 2));
    const end = run + Math.abs(bend) + (0.05 + r() * 0.12) * c.w;
    const sx = fromLeft ? 1 : -1, x0 = fromLeft ? 0 : c.w;
    const pts = [[x0, y], [x0 + sx * run, y], [x0 + sx * (run + Math.abs(bend)), y + bend], [x0 + sx * end, y + bend]];
    return { d: pts.map(([x, yy], k) => `${k ? "L" : "M"}${x.toFixed(1)} ${yy.toFixed(1)}`).join(""), end: pts[3], lit: r() < 0.35 };
  });
  const cs = c.m * 0.36, cx = c.w / 2, cy = c.h / 2, sw = c.wide ? 4 : 3.2;
  const pins = Array.from({ length: 5 }, (_, i) => -cs * 0.32 + (i * cs * 0.64) / 4);
  return (
    <>
      <Ground c={c} top={C.night} />
      <defs>
        <pattern id={c.id("grid")} width={step} height={step} patternUnits="userSpaceOnUse">
          <path d={`M${step} 0V${step}H0`} fill="none" stroke={C.violet} strokeWidth="1" strokeOpacity="0.35" />
        </pattern>
      </defs>
      <rect width={c.w} height={c.h} fill={`url(#${c.id("grid")})`} />
      {traces.map((t, i) => (
        <g key={i}>
          {t.lit && <path d={t.d} fill="none" stroke="currentColor" strokeWidth={sw * 3} strokeOpacity="0.2" strokeLinejoin="round" />}
          <path d={t.d} fill="none" stroke={t.lit ? "currentColor" : C.grape} strokeWidth={sw} strokeLinejoin="round" strokeLinecap="round" />
          <circle cx={t.end[0]} cy={t.end[1]} r={sw * 1.6} fill={C.deep} stroke={t.lit ? C.gold : C.lilac} strokeWidth={sw * 0.8} />
        </g>
      ))}
      <Glow c={c} cx={cx} cy={cy} r={cs * 1.4} strength={0.5} />
      {pins.map((p) => (
        <g key={p} stroke={C.gold} strokeWidth={sw * 0.9} strokeLinecap="round">
          <line x1={cx + p} y1={cy - cs / 2} x2={cx + p} y2={cy - cs / 2 - cs * 0.16} />
          <line x1={cx + p} y1={cy + cs / 2} x2={cx + p} y2={cy + cs / 2 + cs * 0.16} />
          <line x1={cx - cs / 2} y1={cy + p} x2={cx - cs / 2 - cs * 0.16} y2={cy + p} />
          <line x1={cx + cs / 2} y1={cy + p} x2={cx + cs / 2 + cs * 0.16} y2={cy + p} />
        </g>
      ))}
      <rect x={cx - cs / 2} y={cy - cs / 2} width={cs} height={cs} rx={cs * 0.1} fill={C.deep} stroke={C.lilac} strokeWidth={sw} />
      <path d={diamond(cx, cy, cs * 0.28)} fill="currentColor" stroke={C.gold} strokeWidth={sw * 0.7} />
      <Finish c={c} />
    </>
  );
}

/** Rays from a gold core, in alternating violets. */
function Sunburst({ c }: { c: Ctx }) {
  const n = 32, R = Math.hypot(c.w, c.h), cx = c.w / 2, cy = c.h / 2;
  const ray = (i: number) => {
    const a0 = (i * 2 * Math.PI) / n, a1 = ((i + 1) * 2 * Math.PI) / n;
    return `M${cx} ${cy}L${cx + R * Math.cos(a0)} ${cy + R * Math.sin(a0)}L${cx + R * Math.cos(a1)} ${cy + R * Math.sin(a1)}Z`;
  };
  return (
    <>
      <Ground c={c} top={C.grape} />
      {Array.from({ length: n }, (_, i) => <path key={i} d={ray(i)} fill={i % 2 ? C.violet : C.deep} fillOpacity={i % 2 ? 0.55 : 0.35} />)}
      <Glow c={c} cx={cx} cy={cy} r={c.m * 0.8} strength={0.65} />
      <circle cx={cx} cy={cy} r={c.m * 0.2} fill="none" stroke="currentColor" strokeWidth={c.m * 0.025} />
      <circle cx={cx} cy={cy} r={c.m * 0.25} fill="none" stroke={C.gold} strokeWidth={c.m * 0.01} strokeDasharray={`${c.m * 0.02} ${c.m * 0.025}`} />
      <circle cx={cx} cy={cy} r={c.m * 0.12} fill={C.gold} stroke={C.haze} strokeWidth={c.m * 0.012} />
      <path d={sparkle(cx, cy, c.m * 0.09)} fill="#fff" />
      <Finish c={c} />
    </>
  );
}

/** A crescent moon over layered waves, their crests in the player's colour. */
function Tide({ c }: { c: Ctx }) {
  const r = rng(c.wide ? 31 : 3);
  const stars = Array.from({ length: c.wide ? 70 : 24 }, () => ({ x: r() * c.w, y: r() * c.h * 0.45, s: (0.8 + r() * 1.8) * (c.wide ? 1.3 : 1), o: 0.4 + r() * 0.6 }));
  const L = c.wide ? 300 : 130;
  const fills = [C.grape, C.violet, C.royal, C.night, C.deep];
  const wave = (k: number) => {
    const base = c.h * ((c.wide ? 0.36 : 0.46) + k * (c.wide ? 0.14 : 0.115));
    const a = c.m * (0.035 + k * 0.012), phase = k * L * 0.37;
    let d = `M${-L - phase} ${base}`;
    for (let x = -L - phase; x < c.w + L; x += L) {
      d += `C${x + L * 0.25} ${base - a * 2} ${x + L * 0.25} ${base - a * 2} ${x + L * 0.5} ${base}`;
      d += `S${x + L * 0.75} ${base + a * 2} ${x + L} ${base}`;
    }
    return { crest: d, body: `${d}L${c.w + L} ${c.h + 10}L${-L - phase} ${c.h + 10}Z` };
  };
  const mx = c.w * (c.wide ? 0.74 : 0.68), my = c.h * (c.wide ? 0.24 : 0.22), mr = c.m * (c.wide ? 0.14 : 0.15);
  return (
    <>
      <defs>
        <linearGradient id={c.id("sky")} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor={C.night} />
          <stop offset="0.5" stopColor={C.royal} />
          <stop offset="1" stopColor={C.deep} />
        </linearGradient>
      </defs>
      <rect width={c.w} height={c.h} fill={`url(#${c.id("sky")})`} />
      {stars.map((s, i) => <circle key={i} cx={s.x} cy={s.y} r={s.s} fill="#fff" fillOpacity={s.o} />)}
      <Glow c={c} cx={mx} cy={my} r={mr * 3} strength={0.5} />
      <circle cx={mx} cy={my} r={mr} fill={C.haze} />
      <circle cx={mx + mr * 0.42} cy={my - mr * 0.18} r={mr * 0.86} fill={C.night} />
      {fills.map((f, k) => {
        const w = wave(k);
        return (
          <g key={k}>
            <path d={w.body} fill={f} />
            <path d={w.crest} fill="none" stroke={k === 0 ? C.gold : "currentColor"} strokeWidth={c.wide ? 4 : 3.2} strokeOpacity={k === 0 ? 0.7 : 0.85 - k * 0.12} />
          </g>
        );
      })}
      <Finish c={c} />
    </>
  );
}

/** A royal damask: violet diamonds, gold lines and four-leaf marks, with a gold medallion. */
function Royal({ c }: { c: Ctx }) {
  const t = c.wide ? 76 : 44;
  const medallion = (cx: number, cy: number, R: number) => (
    <g key={cx}>
      <circle cx={cx} cy={cy} r={R} fill={C.night} stroke={C.gold} strokeWidth={R * 0.08} />
      <circle cx={cx} cy={cy} r={R * 0.8} fill="none" stroke="currentColor" strokeWidth={R * 0.04} />
      <path d={polygon(cx, cy, R * 0.62, 4, 0)} fill={C.gold} />
      <path d={polygon(cx, cy, R * 0.62, 4, Math.PI / 4)} fill={C.gold} />
      <circle cx={cx} cy={cy} r={R * 0.3} fill="currentColor" />
      <circle cx={cx} cy={cy} r={R * 0.12} fill="#fff" fillOpacity="0.85" />
    </g>
  );
  return (
    <>
      <Ground c={c} top={C.violet} />
      <defs>
        <pattern id={c.id("damask")} width={t} height={t} patternUnits="userSpaceOnUse">
          <path d={diamond(t / 2, t / 2, t * 0.44)} fill={C.grape} fillOpacity="0.45" />
          <path d={`M0 0L${t} ${t}M${t} 0L0 ${t}`} stroke={C.gold} strokeWidth={c.wide ? 2 : 1.6} strokeOpacity="0.5" />
          {[[0, -1], [1, 0], [0, 1], [-1, 0]].map(([dx, dy]) => (
            <circle key={`${dx}${dy}`} cx={t / 2 + dx * t * 0.09} cy={t / 2 + dy * t * 0.09} r={t * 0.085} fill="currentColor" fillOpacity="0.85" />
          ))}
          <circle cx={0} cy={0} r={t * 0.06} fill={C.gold} />
          <circle cx={t} cy={0} r={t * 0.06} fill={C.gold} />
          <circle cx={0} cy={t} r={t * 0.06} fill={C.gold} />
          <circle cx={t} cy={t} r={t * 0.06} fill={C.gold} />
        </pattern>
      </defs>
      <rect width={c.w} height={c.h} fill={`url(#${c.id("damask")})`} />
      <Glow c={c} cx={c.w / 2} cy={c.h / 2} r={c.m * 0.6} strength={0.4} />
      {medallion(c.w / 2, c.h / 2, c.m * 0.24)}
      {c.wide && [0.12, 0.88].map((x) => medallion(c.w * x, c.h / 2, c.m * 0.14))}
      <Finish c={c} />
    </>
  );
}

const DRAW: Record<string, (props: { c: Ctx }) => ReactNode> = {
  arena: Arena, nebula: Nebula, sigil: Sigil, scales: Scales, circuit: Circuit, sunburst: Sunburst, tide: Tide, royal: Royal,
};

/** A design, filling its box (cut at the edges if the box's shape differs a little from the design's). */
export function DesignArt({ name, wide }: { name: string; wide: boolean }) {
  // Ids for the gradients and patterns, unique to this drawing (many of the same design are on screen at once).
  const uid = useId().replace(/[^a-zA-Z0-9]/g, "");
  const Draw = DRAW[name];
  if (!Draw) return null;
  const w = wide ? 1600 : 240, h = wide ? 450 : 350;
  const c: Ctx = { w, h, m: Math.min(w, h), wide, id: (n) => `${uid}-${n}` };
  return (
    <svg className="look-design-art" viewBox={`0 0 ${w} ${h}`} preserveAspectRatio="xMidYMid slice" aria-hidden="true">
      <Draw c={c} />
    </svg>
  );
}
