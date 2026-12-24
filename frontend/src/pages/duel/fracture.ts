/**
 * How a destroyed card breaks (YGO-251): into pieces of uneven size around the point it was struck, small splinters
 * near it and large slabs at the far edge, like glass. Each piece is a Voronoi cell of points scattered densely around
 * the impact: the card's rectangle cut by the line halfway between its point and every other one.
 */

export type Pt = { x: number; y: number };
export type Piece = {
  /** Its outline, in the card's own coordinates (0..w, 0..h, upright). */
  poly: Pt[];
  /** Its middle (centroid). */
  c: Pt;
  /** Its share of the card's area, 0..1. */
  share: number;
  /** How far its middle is from the impact, 0 (at it) to 1 (the farthest corner). */
  d: number;
};

/** Breaks a w x h card struck at `impact` into about `n` pieces. `rand` is there for tests. */
export function fracture(w: number, h: number, impact: Pt, n: number, rand: () => number = Math.random): Piece[] {
  const far = Math.max(...[{ x: 0, y: 0 }, { x: w, y: 0 }, { x: 0, y: h }, { x: w, y: h }].map((p) => dist(p, impact)));
  const seeds: Pt[] = [];
  for (let tries = 0; seeds.length < n && tries < n * 40; tries++) {
    // Dense near the impact (the power pulls the radius in), thin towards the edges.
    const r = far * Math.pow(rand(), 1.7), a = rand() * Math.PI * 2;
    const p = { x: impact.x + Math.cos(a) * r, y: impact.y + Math.sin(a) * r };
    if (p.x <= 0 || p.y <= 0 || p.x >= w || p.y >= h) continue;
    if (seeds.some((s) => dist(s, p) < Math.min(w, h) * 0.05)) continue;
    seeds.push(p);
  }
  const rect: Pt[] = [{ x: 0, y: 0 }, { x: w, y: 0 }, { x: w, y: h }, { x: 0, y: h }];
  const pieces: Piece[] = [];
  for (const s of seeds) {
    let poly = rect;
    for (const o of seeds) if (o !== s && poly.length) poly = clip(poly, s, o);
    if (poly.length < 3) continue;
    const { c, area } = centroid(poly);
    if (area <= 0) continue;
    pieces.push({ poly, c, share: area / (w * h), d: Math.min(1, dist(c, impact) / far) });
  }
  return pieces;
}

/** The part of `poly` nearer to `s` than to `o` (Sutherland-Hodgman against one half-plane). */
function clip(poly: Pt[], s: Pt, o: Pt): Pt[] {
  const m = { x: (s.x + o.x) / 2, y: (s.y + o.y) / 2 }, n = { x: o.x - s.x, y: o.y - s.y };
  const side = (p: Pt) => (p.x - m.x) * n.x + (p.y - m.y) * n.y; // <= 0: on s's side
  const out: Pt[] = [];
  for (let i = 0; i < poly.length; i++) {
    const a = poly[i], b = poly[(i + 1) % poly.length], sa = side(a), sb = side(b);
    if (sa <= 0) out.push(a);
    if ((sa <= 0) !== (sb <= 0)) {
      const t = sa / (sa - sb);
      out.push({ x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t });
    }
  }
  return out;
}

function centroid(poly: Pt[]): { c: Pt; area: number } {
  let a = 0, cx = 0, cy = 0;
  for (let i = 0; i < poly.length; i++) {
    const p = poly[i], q = poly[(i + 1) % poly.length], k = p.x * q.y - q.x * p.y;
    a += k; cx += (p.x + q.x) * k; cy += (p.y + q.y) * k;
  }
  a /= 2;
  return a ? { c: { x: cx / (6 * a), y: cy / (6 * a) }, area: Math.abs(a) } : { c: poly[0], area: 0 };
}

/** Every crack: each edge two pieces share (not the card's own border), once. */
export function cracks(pieces: Piece[], w: number, h: number): [Pt, Pt][] {
  const onBorder = (a: Pt, b: Pt) => {
    const e = 0.01 * Math.min(w, h);
    return (Math.abs(a.x - b.x) < e && (Math.abs(a.x) < e || Math.abs(a.x - w) < e))
      || (Math.abs(a.y - b.y) < e && (Math.abs(a.y) < e || Math.abs(a.y - h) < e));
  };
  const seen = new Set<string>(), out: [Pt, Pt][] = [];
  const key = (p: Pt) => `${Math.round(p.x * 10)},${Math.round(p.y * 10)}`;
  for (const { poly } of pieces) {
    for (let i = 0; i < poly.length; i++) {
      const a = poly[i], b = poly[(i + 1) % poly.length];
      if (dist(a, b) < 0.5 || onBorder(a, b)) continue;
      const k = [key(a), key(b)].sort().join("|");
      if (seen.has(k)) continue;
      seen.add(k);
      out.push([a, b]);
    }
  }
  return out;
}

export const dist = (a: Pt, b: Pt) => Math.hypot(a.x - b.x, a.y - b.y);
