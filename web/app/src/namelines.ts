// The hidden line a path's name stands on: the path smoothed and moved up, so the name is above the path, does not cover it, and
// its letters are even (Chriss 2026-12-27) – the app's map/NameLines.kt, mirrored (web/parity.json), so both maps look alike.
// Sizes are screen px at the zoom, so the lines are made again when it changes. A line that turns back east / west is cut there:
// "up" stays one side of each part. The top part is pure (test/namelines-check.mjs runs it in plain Node).
import type { Map as GlMap, GeoJSONSource } from 'maplibre-gl';

export const MIN_ZOOM = 13;
const SMOOTH = 10; // half the smoothing window
const STEP = 1; // the line is cut into steps of this length first, every KEEPth is kept
const KEEP = 5;
const STEEP = 0.3; // steeper than this a piece has no east / west of its own
const M_PER_DEG = 110_540, M_PER_DEG_LON = 111_320;
type Pos = number[]; // lon, lat

/** How far above the path: the letters grow with the zoom (11 at 13, 14 at 17). */
export const lift = (zoom: number): number => 11.5 + 0.75 * (Math.min(17, Math.max(13, zoom)) - 13);

export function lifted(line: Pos[], zoom: number): Pos[][] {
  if (line.length < 2) return [];
  const cos = Math.cos(line[0][1] * Math.PI / 180), k = M_PER_DEG_LON * cos;
  const px = 78_271.517 * cos / 2 ** zoom; // metres per px
  let x = [line[0][0] * k], y = [line[0][1] * M_PER_DEG];
  for (let i = 1; i < line.length; i++) {
    const ax = x[x.length - 1], ay = y[y.length - 1], bx = line[i][0] * k, by = line[i][1] * M_PER_DEG;
    const n = Math.max(1, Math.ceil(Math.hypot(bx - ax, by - ay) / (STEP * px)));
    for (let j = 1; j <= n; j++) { x.push(ax + (bx - ax) * j / n); y.push(ay + (by - ay) * j / n); }
  }
  const w = Math.round(SMOOTH / STEP);
  for (let r = 0; r < 2; r++) { x = mean(x, w); y = mean(y, w); }
  const keep = (_: number, i: number) => i % KEEP === 0 || i === x.length - 1;
  const up = lift(zoom) * px;
  return parts(x.filter(keep), y.filter(keep)).map(([qx, qy]) => {
    const last = qx.length - 1, side = qx[last] >= qx[0] ? 1 : -1;
    let ux: number[] = [], uy: number[] = [];
    for (let i = 0; i <= last; i++) {
      const a = Math.max(0, i - 1), b = Math.min(last, i + 1), dx = qx[b] - qx[a], dy = qy[b] - qy[a], d = Math.max(0.01, Math.hypot(dx, dy));
      ux.push(qx[i] - side * dy / d * up); uy.push(qy[i] + side * dx / d * up);
    }
    for (let r = 0; r < 2; r++) { ux = mean(ux, 2); uy = mean(uy, 2); }
    return ux.map((v, i) => [v / k, uy[i] / M_PER_DEG]);
  });
}

/** Moving mean over [w] values to both sides, fewer (and as many on each side) near the ends – those stay. */
function mean(v: number[], w: number): number[] {
  const sum = [0], base = v[0]; // small numbers: the running sum keeps its digits
  for (const a of v) sum.push(sum[sum.length - 1] + (a - base));
  return v.map((_, i) => { const h = Math.min(w, i, v.length - 1 - i); return base + (sum[i + h + 1] - sum[i - h]) / (2 * h + 1); });
}

function parts(x: number[], y: number[]): [number[], number[]][] {
  const out: [number[], number[]][] = [];
  let from = 0, dir = 0;
  const cut = (to: number) => { if (to - from >= 2) out.push([x.slice(from, to + 1), y.slice(from, to + 1)]); };
  for (let i = 1; i < x.length; i++) {
    const dx = x[i] - x[i - 1], s = Math.abs(dx) < STEEP * Math.abs(y[i] - y[i - 1]) ? 0 : dx > 0 ? 1 : -1;
    if (s && dir && s !== dir) { cut(i - 1); from = i - 1; }
    if (s) dir = s;
  }
  cut(x.length - 1);
  return out;
}

const SOURCE = 'trail-name-lines', UP = '-up', LAYERS = 'trail-name-'; // tools/style_trail_names.py

/** Keeps the lines for the map on screen: read from the loaded tiles when the map rests. From the first lines on the "-up" layers draw
 *  the names and the layers on the tiles are hidden; without lines those go on drawing them as before. */
export function keepNameLines(map: GlMap): void {
  let shown = '', hidden = false, failed = false;
  const update = () => {
    if (failed || map.getZoom() < MIN_ZOOM) return;
    try {
      const src = map.getSource(SOURCE) as GeoJSONSource | undefined;
      if (!src || !map.getSource('overlays')) return;
      const zoom = Math.round(map.getZoom() * 20) / 20; // as the app: 3 %, less than half a px
      const names = map.querySourceFeatures('overlays', { sourceLayer: 'trailnames', filter: ['==', ['get', 't'], 'n'] });
      if (!names.length) return; // tiles still loading, or no named path here: the lines of before stay
      // a copy of the properties: the tile's have no prototype, and the map's worker takes only plain objects
      const lines = new Map<string, { properties: Record<string, unknown>; line: Pos[] }>();
      for (const f of names) {
        const g = f.geometry, all = g.type === 'LineString' ? [g.coordinates] : g.type === 'MultiLineString' ? g.coordinates : [];
        for (const line of all) if (line.length > 1) lines.set(`${f.properties.name}|${line[0]}|${line[line.length - 1]}|${line.length}`, { properties: { ...f.properties }, line });
      }
      const key = `${zoom}\n${[...lines.keys()].sort().join('\n')}`;
      if (key === shown) return;
      shown = key;
      src.setData({ type: 'FeatureCollection', features: [...lines.values()].flatMap(({ properties, line }) =>
        lifted(line, zoom).map((coordinates) => ({ type: 'Feature' as const, properties, geometry: { type: 'LineString' as const, coordinates } }))) });
      if (hidden) return;
      hidden = true;
      for (const l of map.getStyle().layers) if (l.id.startsWith(LAYERS) && !l.id.endsWith(UP)) map.setLayoutProperty(l.id, 'visibility', 'none');
    } catch (e) {
      failed = true;
      console.warn('[map] path names stay on the path', e);
    }
  };
  map.on('idle', update);
  map.on('moveend', update);
}
