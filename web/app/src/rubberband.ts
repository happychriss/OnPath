import type * as maplibregl from 'maplibre-gl';
import type { FeatureCollection } from 'geojson';

/**
 * The rubber band while a plan point is dragged (the app's ui/PointDragLayer, Chriss 2026-12-13: „diese coole Linie, die
 * mitzieht“): from the point before and the point after to the dragged one, a white band with the route blue dashed on it.
 * Shown from the drag's start to its end; on the drop it goes and the route is worked out as before. 3D: markers do not
 * drag, so no band either.
 */
const SRC = 'drag-band';
const empty = (): FeatureCollection => ({ type: 'FeatureCollection', features: [] });

/**
 * The points the moved one is joined to (the app's PointDrag.neighbours over PlanPoints.movesWith): a round trip's start
 * moves its end too (main.ts drags both), so its neighbours are the second and the second to last point.
 */
export function bandNeighbours(count: number, index: number, roundTrip: boolean): number[] {
  if (index < 0 || index >= count) return [];
  const own = roundTrip && count >= 3 && (index === 0 || index === count - 1) ? [0, count - 1] : [index];
  const n = own.flatMap((i) => [i - 1, i + 1]).filter((i) => i >= 0 && i < count && !own.includes(i));
  return [...new Set(n)].sort((a, b) => a - b);
}

export class RubberBand {
  /** The neighbours the band is drawn to now ([lat, lon]); none = no band. */
  private from: [number, number][] = [];

  constructor(private map: maplibregl.Map, route: string) {
    map.addSource(SRC, { type: 'geojson', data: empty() });
    // the app: a white 6 dp line, the route blue 3 dp dashed 8 / 7 dp on it, round ends (dashes count in line widths here)
    map.addLayer({ id: 'drag-band-casing', type: 'line', source: SRC,
      layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#fff', 'line-width': 6 } });
    map.addLayer({ id: 'drag-band', type: 'line', source: SRC,
      layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': route, 'line-width': 3, 'line-dasharray': [8 / 3, 7 / 3] } });
    (window as unknown as { __dragBand: () => [number, number][] }).__dragBand = () => this.from; // for the browser tests
  }

  /** The dragged point is at [at] ([lon, lat]); [from] are its neighbours ([lat, lon], as the plan keeps them). */
  show(at: [number, number], from: [number, number][]) {
    const src = this.map.getSource(SRC) as maplibregl.GeoJSONSource | undefined;
    if (!src) return;
    this.from = from;
    src.setData({ type: 'FeatureCollection', features: from.map(([lat, lon]) => ({ type: 'Feature', properties: {},
      geometry: { type: 'LineString', coordinates: [[lon, lat], at] } })) });
  }

  clear() {
    this.from = [];
    (this.map.getSource(SRC) as maplibregl.GeoJSONSource | undefined)?.setData(empty());
  }
}
