// Small geometry helpers shared by the page's modules: distance between two points, map tiles ↔ lon / lat, an empty
// GeoJSON layer. Distances the user reads in the profile stay with profile.ts's haversine.
import type { FeatureCollection } from 'geojson';

/** Straight distance in metres between two [lat, lon] points (flat-earth approximation: short distances, display only). */
export function metres(a: readonly [number, number], b: readonly [number, number]): number {
  const r = Math.PI / 180, x = (b[1] - a[1]) * r * Math.cos(((a[0] + b[0]) / 2) * r), y = (b[0] - a[0]) * r;
  return Math.sqrt(x * x + y * y) * 6371000;
}

/** The Web-Mercator tile column of [lon] at zoom [z]. */
export const tileX = (lon: number, z: number) => Math.floor(((lon + 180) / 360) * 2 ** z);
/** The Web-Mercator tile row of [lat] at zoom [z]. */
export const tileY = (lat: number, z: number) => {
  const r = (lat * Math.PI) / 180;
  return Math.floor(((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * 2 ** z);
};
/** The longitude of tile column edge [x] at zoom [z] (z = 0: [x] in 0..1 across the world). */
export const tileLon = (x: number, z: number) => (x / 2 ** z) * 360 - 180;
/** The latitude of tile row edge [y] at zoom [z] (z = 0: [y] in 0..1, y down). */
export const tileLat = (y: number, z: number) => (Math.atan(Math.sinh(Math.PI * (1 - (2 * y) / 2 ** z))) * 180) / Math.PI;

/** An empty GeoJSON layer (a source with nothing to draw). */
export const empty = (): FeatureCollection => ({ type: 'FeatureCollection', features: [] });
