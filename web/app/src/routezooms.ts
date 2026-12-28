// The planner shows the signed routes wider, and the local ones further out, than the app (owner 2026-11-20, Ulm /
// Langenau: "the green lines help planning"; a big screen is not a phone). Regional routes (net 2) start in both at the
// cells' first zoom (z10 – below it no tile has them: region packages carry net >= 3 only). The app's style
// (make_style.py route_tiers) starts every signed route at z12, as a 2 px line; here it is z11.5, a bit wider. Bikes and hiking alike; colours, the pink long-distance tier and the close-in bands stay the app's.
import type { StyleSpecification } from 'maplibre-gl';

export const REGIONAL_FROM = 10;
export const LOCAL_FROM = 11.5;
/** The overview line's width up to z12.5 (the app: regional 2.6 @ z10 … 2.4 @ z12; never narrower here); above, the layer's own stops (the band grows there). */
const LOW_STOPS = [10, 2.6, 12.5, 2.4];
const UNTIL = 12.5;
/** The lines' thin light edge (make_style.py line_halos): this much wider than its line (2 × route.line.halo.width). */
const HALO = /-halo-(bike|hike)view$/;
const HALO_PX = 1.6;

/** Regional tier: ends where the local tier starts. */
const REGIONAL = ['routes-bike-regional', 'routes-hike-regional'];
/** Local tier = every signed route (the merged band lines; hiking: the band, its grey "over" part and their tint copies). */
const LOCAL = ['routes-bike-low', 'routes-hike', 'routes-hike-over', 'routes-hike-tint', 'routes-hike-over-tint'];

/** [width] with its stops up to [UNTIL] replaced by [LOW_STOPS] (an interpolate expression; anything else → LOW_STOPS). */
function lowWidth(width: unknown, more = 0): unknown[] {
  const keep: unknown[] = [];
  if (Array.isArray(width) && width[0] === 'interpolate') {
    for (let i = 3; i + 1 < width.length; i += 2) if (typeof width[i] === 'number' && width[i] > UNTIL) keep.push(width[i], width[i + 1]);
  }
  return ['interpolate', ['linear'], ['zoom'], ...LOW_STOPS.map((v, i) => (i % 2 ? v + more : v)), ...keep];
}

export function plannerRouteZooms(s: StyleSpecification): StyleSpecification {
  for (const l of s.layers) {
    const id = l.id.replace(HALO, ''), regional = REGIONAL.includes(id);
    if (!regional && !LOCAL.includes(id)) continue;
    if (regional) { l.minzoom = REGIONAL_FROM; l.maxzoom = LOCAL_FROM; } else l.minzoom = LOCAL_FROM;
    const p = (l.paint ?? {}) as Record<string, unknown>;
    p['line-width'] = lowWidth(p['line-width'], id === l.id ? 0 : HALO_PX);
    (l as { paint?: unknown }).paint = p;
  }
  return s;
}
