// Signs that stand close together in quiet surroundings are moved apart, so all of them show – the app's cells/PoiSpread,
// mirrored (web/parity.json): the lift and the inn at its top station, the spring and the hut. Where much stands around
// (a town) nothing changes: there the map hides by importance (tools/make_style.py POI_TIERS, PoiDensity).
//
// Per map zoom 13–16 (below, trains only; from 17 the places are far enough apart on the screen): signs whose boxes touch
// form a group; a group of at most MAX_GROUP signs with at most MAX_AROUND others near it is pushed apart along the
// direction the places really have to each other, by as little as makes them fit; the most important sign of the group
// (the style's order) stays exactly on its place, so nothing drawn before is lost. The shift goes into the features as
// whole icon pixels ("x13" / "y13" … "x16" / "y16"); the style moves only the icon ("icon-offset", make_style.py pois()),
// never the place. The collision stays on, so signs still never lie on each other. Pure, no imports
// (test/poispread-check.mjs runs it in plain Node).

export const MIN_ZOOM = 13;
export const MAX_ZOOM = 16;
/** Most signs in one group that is moved apart. */
export const MAX_GROUP = 4;
/** Most other signs near a group for the surroundings to count as quiet. */
export const MAX_AROUND = 3;
/** „Near“: icon pixels from a sign of the group, in x and in y. */
export const AROUND = 90;
/** Farthest a sign is moved, icon pixels in x and in y. */
export const MAX_SHIFT = 36;
/** Two places closer than this get extra room, so both also show on a turned map. */
const NEAR = 4;
/** Half a sign's collision box in icon pixels: 24 px badge, 1 screen px padding, rounding. */
const HALF = 13.6;
const HALF_TRAIN = 16.5;
/** The style's "icon-size" at the zooms 13–16. */
const SIZE = [0.78, 0.85, 0.92, 0.985];

/** The kinds counted here, most important first: the style's placement order (make_style.py POI_PRIO) without the kinds
 *  hidden by default (PoiKinds.defaultHidden – they are not on the map). */
export const ORDER = ['train', 'hut', 'bivouac', 'lift', 'ferry', 'shelter', 'restaurant', 'cafe', 'viewpoint', 'spring', 'waterfall', 'castle', 'via_ferrata',
  'water', 'bar', 'fast_food', 'camping', 'church', 'ruins', 'cave', 'museum', 'chapel', 'tram', 'bus', 'rescue'];

/** Lifts nobody on foot or by bike rides ("lift_kind"): the style draws no sign (PoiTiles.LIFTS_WITHOUT_SIGN), so they move no other aside. */
export const LIFTS_WITHOUT_SIGN = ['drag', 'carpet', 'goods'];

/** One sign: Web Mercator position (0..1), the first and the last zoom it is drawn at, a train station or not, its
 *  importance (lower = placed first). */
export interface SpreadPoint { mx: number; my: number; from: number; to: number; train: boolean; rank: number }

/** The sign of a POI as the style draws it, null for a kind that is not on the map by default; [dz] = the density
 *  limit's first zoom (0 = none). */
export function sign(mx: number, my: number, p: { kind: string; named: boolean; pr: number; dz: number; merged: boolean; detail: boolean }): SpreadPoint | null {
  const order = ORDER.indexOf(p.kind);
  if (order < 0) return null;
  const bus = p.kind === 'bus' || p.kind === 'tram'; // zoomed out one sign per stop name, from 16 every stop (make_style.py BUS_DETAIL_ZOOM)
  return { mx, my, from: Math.max(bus && p.detail ? MAX_ZOOM : MIN_ZOOM, p.dz), to: bus && p.merged ? MAX_ZOOM - 1 : 99, train: p.kind === 'train',
    rank: order * 2 * BAND + (p.named ? 0 : BAND) + BAND - 1 - Math.max(0, Math.min(BAND - 1, p.pr)) };
}
/** Above every "pr" (make_style.py POI_SORT_UNNAMED). */
const BAND = 50000;

/** Per zoom MIN_ZOOM..MAX_ZOOM: index → [x, y] shift, only for the signs that move. */
export function shifts(points: SpreadPoint[]): Map<number, [number, number]>[] {
  const out: Map<number, [number, number]>[] = [];
  for (let z = MIN_ZOOM; z <= MAX_ZOOM; z++) out.push(shiftsAt(points, z));
  return out;
}

function shiftsAt(points: SpreadPoint[], z: number): Map<number, [number, number]> {
  const out = new Map<number, [number, number]>();
  const scale = (512 * 2 ** z) / SIZE[z - MIN_ZOOM];
  const at: number[] = [], xs: number[] = [], ys: number[] = [];
  points.forEach((p, i) => { if (p.from <= z && z <= p.to) { at.push(i); xs.push(p.mx * scale); ys.push(p.my * scale); } });
  const half = at.map((i) => (points[i].train ? HALF_TRAIN : HALF));
  const grid = new Map<string, number[]>();
  at.forEach((_, k) => {
    const key = `${Math.floor(xs[k] / AROUND)}/${Math.floor(ys[k] / AROUND)}`;
    const g = grid.get(key);
    if (g) g.push(k); else grid.set(key, [k]);
  });
  /** The signs within [AROUND] of sign k in x and y, itself too, in input order. */
  const near = (k: number): number[] => {
    const cx = Math.floor(xs[k] / AROUND), cy = Math.floor(ys[k] / AROUND), r: number[] = [];
    for (let x = cx - 1; x <= cx + 1; x++) for (let y = cy - 1; y <= cy + 1; y++) {
      for (const o of grid.get(`${x}/${y}`) ?? []) if (Math.abs(xs[o] - xs[k]) <= AROUND && Math.abs(ys[o] - ys[k]) <= AROUND) r.push(o);
    }
    return r.sort((a, b) => a - b);
  };
  const seen = new Uint8Array(at.length);
  for (let k = 0; k < at.length; k++) {
    if (seen[k]) continue;
    const group = [k];
    const around = new Set<number>();
    seen[k] = 1;
    for (let q = 0; q < group.length; q++) {
      for (const o of near(group[q])) {
        around.add(o);
        const reach = half[o] + half[group[q]];
        if (!seen[o] && Math.abs(xs[o] - xs[group[q]]) < reach && Math.abs(ys[o] - ys[group[q]]) < reach) { seen[o] = 1; group.push(o); }
      }
    }
    if (group.length < 2 || group.length > MAX_GROUP || around.size - group.length > MAX_AROUND) continue;
    group.sort((a, b) => a - b);
    let first = 0; // the most important one, the earlier one of equals
    group.forEach((g, i) => { if (points[at[g]].rank < points[at[group[first]]].rank) first = i; });
    const moved = apart(group.map((g) => xs[g]), group.map((g) => ys[g]), group.map((g) => half[g]), first);
    if (!moved) continue;
    const others = [...around].filter((o) => !group.includes(o));
    const free = group.every((g, i) => others.every((o) =>
      Math.abs(xs[g] + moved[i][0] - xs[o]) >= half[g] + half[o] || Math.abs(ys[g] + moved[i][1] - ys[o]) >= half[g] + half[o]));
    if (!free) continue; // one of the others would be covered instead
    group.forEach((g, i) => { if (moved[i][0] !== 0 || moved[i][1] !== 0) out.set(at[g], moved[i]); });
  }
  return out;
}

/** The whole-pixel shifts that take the boxes off each other while [first] stays, null when they do not fit within MAX_SHIFT. */
function apart(x: number[], y: number[], half: number[], first: number): [number, number][] | null {
  const n = x.length, px = [...x], py = [...y];
  for (let round = 0; round < 60; round++) {
    let touched = false;
    for (let a = 0; a < n; a++) for (let b = a + 1; b < n; b++) {
      const near = Math.max(Math.abs(x[b] - x[a]), Math.abs(y[b] - y[a]));
      const want = half[a] + half[b] + 1.5 + 2 * Math.min(near, NEAR);
      const dx = px[b] - px[a], dy = py[b] - py[a];
      if (Math.abs(dx) >= want - 0.01 || Math.abs(dy) >= want - 0.01) continue;
      touched = true;
      if (Math.abs(dx) >= Math.abs(dy)) {
        const push = want - Math.abs(dx), s = dx >= 0 ? 1 : -1;
        if (a === first) px[b] += s * push; else if (b === first) px[a] -= s * push;
        else { px[a] -= (s * push) / 2; px[b] += (s * push) / 2; }
      } else {
        const push = want - Math.abs(dy), s = dy >= 0 ? 1 : -1;
        if (a === first) py[b] += s * push; else if (b === first) py[a] -= s * push;
        else { py[a] -= (s * push) / 2; py[b] += (s * push) / 2; }
      }
    }
    if (!touched) break;
  }
  const r: [number, number][] = [];
  for (let i = 0; i < n; i++) {
    const sx = Math.floor(px[i] - x[i] + 0.5), sy = Math.floor(py[i] - y[i] + 0.5);
    if (Math.abs(sx) > MAX_SHIFT || Math.abs(sy) > MAX_SHIFT) return null;
    r.push([sx, sy]);
  }
  for (let a = 0; a < n; a++) for (let b = a + 1; b < n; b++) {
    if (Math.abs(x[a] + r[a][0] - x[b] - r[b][0]) < half[a] + half[b] && Math.abs(y[a] + r[a][1] - y[b] - r[b][1]) < half[a] + half[b]) return null;
  }
  return r;
}

/** Where the map draws the icon of a POI with the feature properties [props], in screen px from its place at [zoom]: a
 *  click means the sign it sees. [0, 0] for a sign that stands on its place (the app's PoiSpread.onScreen). */
export function onScreen(zoom: number, props: Record<string, unknown> | null | undefined): [number, number] {
  const z = Math.floor(zoom);
  if (!props || z < MIN_ZOOM || z > MAX_ZOOM) return [0, 0];
  const size = zoom < 15 ? 0.78 + (zoom - 13) * 0.07 : 0.92 + (zoom - 15) * 0.065; // the style's "icon-size"
  return [(Number(props[`x${z}`]) || 0) * size, (Number(props[`y${z}`]) || 0) * size];
}

interface PoiFeature { geometry?: { type?: string; coordinates?: unknown } | null; properties?: Record<string, unknown> | null }

/** One cell's POIs (its pois.geojson), after applyDensity ("dz"): the shifts as properties, stale ones removed. Returns
 *  how many signs move at one zoom at least. Never throws on an odd feature (left as it is). */
export function applySpread(features: PoiFeature[]): number {
  const at: Record<string, unknown>[] = [];
  const points: SpreadPoint[] = [];
  for (const f of features) {
    const p = f.properties;
    if (!p || typeof p.kind !== 'string') continue;
    for (let z = MIN_ZOOM; z <= MAX_ZOOM; z++) { delete p[`x${z}`]; delete p[`y${z}`]; }
    if (p.kind === 'lift' && LIFTS_WITHOUT_SIGN.includes(String(p.lift_kind))) continue;
    let c: unknown = f.geometry?.coordinates;
    while (Array.isArray(c) && Array.isArray(c[0])) c = c[0]; // the first position, as GeoJsonMerge.firstPosition
    if (!Array.isArray(c) || typeof c[0] !== 'number' || typeof c[1] !== 'number') continue;
    const pr = Number(p.pr);
    const s = sign(mercX(c[0]), mercY(c[1]), { kind: p.kind, named: typeof p.name === 'string' && p.name.trim() !== '',
      pr: Number.isFinite(pr) ? Math.trunc(pr) : 0, dz: Number(p.dz) || 0, merged: 'merged' in p, detail: 'detail' in p });
    if (s) { points.push(s); at.push(p); }
  }
  const moved = new Set<number>();
  shifts(points).forEach((m, i) => {
    for (const [k, [x, y]] of m) { at[k][`x${MIN_ZOOM + i}`] = x; at[k][`y${MIN_ZOOM + i}`] = y; moved.add(k); }
  });
  return moved.size;
}

const mercX = (lon: number) => (lon + 180) / 360;
function mercY(lat: number): number {
  const r = (Math.max(-85.0511, Math.min(85.0511, lat)) * Math.PI) / 180;
  return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2;
}
