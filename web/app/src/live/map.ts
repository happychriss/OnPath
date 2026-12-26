// The viewer page's map (docs/design/live-tracking.md): the planner's map loading as it is (cells.ts, overview.ts –
// the same style, map areas and world overview), plus three things of its own: the planned route, the way so far and
// the last place. It follows the last place until the user moves the map; then "Zur Position" brings it back.
import * as maplibregl from 'maplibre-gl';
import type { StyleSpecification, GeoJSONSource } from 'maplibre-gl';
import maplibreWorkerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import { Protocol } from 'pmtiles';
import { Cells } from '../cells';
import { overviewStyle, styleOf, followCover, followPackages } from '../overview';
import type { Chunk } from './engine';

// The app's map colours 1:1 (owner 2026-11-29: „wie aus einem Guss“ – ui/Theme OnPathColors, map/MapController):
const ROUTE = '#1E3FAE'; // the planned route (OnPathColors.Route, ROUTE_COLOR)
const WAY = '#EF6C00';   // the way really walked = the app's recording orange (OnPathColors.Rec, REC_COLOR)
const FLAG = '<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="#fff" d="M7 21V4h9l-1.6 3.5L16 11H9v10z"/></svg>';
type Line = [number, number][]; // [lon, lat]

const lines = (segs: Line[]) => ({ type: 'Feature' as const, properties: {},
  geometry: { type: 'MultiLineString' as const, coordinates: segs.filter((s) => s.length >= 2) } });

/** The chunks' points as lines, one per segment (a pause or a GPS gap starts a new one – never a straight jump). */
export function waySegments(chunks: Chunk[]): Line[] {
  const out: Line[] = [];
  let seg = -1;
  for (const c of chunks) for (const p of c.points) {
    if (p[0] !== seg || !out.length) { out.push([]); seg = p[0]; }
    out[out.length - 1].push([p[2], p[1]]);
  }
  return out;
}

export class LiveMap {
  readonly map: maplibregl.Map;
  private ready = false;
  private pending: (() => void) | null = null;
  private marker: maplibregl.Marker;
  private dot = document.createElement('div');
  /** The plan's start and goal as in the app (PointStart green circle, PointGoal dark red with a flag). */
  private start = new maplibregl.Marker({ element: Object.assign(document.createElement('div'), { className: 'livept start' }) });
  private goal = new maplibregl.Marker({ element: Object.assign(document.createElement('div'), { className: 'livept goal', innerHTML: FLAG }) });
  private following = true;
  private last: [number, number] | null = null;
  /** What the first view was fitted to: nothing yet (the map stays hidden, the box says "waiting for the first place"),
   *  the planned route only (no fix yet), or the place (the way so far and the plan around it). */
  private fitted: 'none' | 'route' | 'place' = 'none';

  private constructor(style: StyleSpecification, private box: HTMLElement, private back: HTMLButtonElement, cells: Cells | null) {
    // No fixed start place (field report 2026-11-26: a tour just started showed a far-away area until the first fix):
    // the map stays hidden until it has the tour's route or place to show ([showView]); the camera here never shows.
    this.map = new maplibregl.Map({ container: box, style, center: [10, 50], zoom: 3, attributionControl: false, maxPitch: 0 });
    this.dot.className = 'livedot';
    this.marker = new maplibregl.Marker({ element: this.dot });
    if (cells) { followCover(this.map, cells.found); cells.attach(this.map); followPackages(this.map, cells.packages); }
    this.map.on('error', () => { /* expected: a place without map data answers 404 – the way is drawn all the same */ });
    // the tour's own lines need only the style, not its sprite, glyphs or tiles: they go on at 'style.load', not 'load'
    // ('load' waits for every resource – a stalled sprite request kept the relatives' page without plan and way, CI
    // 46157651532; live-smoke „a stalled sprite“)
    this.map.on('style.load', () => {
      if (this.ready) return;
      const m = this.map;
      for (const id of ['live-route', 'live-way']) m.addSource(id, { type: 'geojson', data: lines([]) });
      const round = { 'line-join': 'round', 'line-cap': 'round' } as const;
      m.addLayer({ id: 'live-route-casing', type: 'line', source: 'live-route', layout: round, paint: { 'line-color': '#fff', 'line-width': 6, 'line-opacity': 0.8 } });
      m.addLayer({ id: 'live-route', type: 'line', source: 'live-route', layout: round, paint: { 'line-color': ROUTE, 'line-width': 4, 'line-opacity': 0.85 } });
      m.addLayer({ id: 'live-way-casing', type: 'line', source: 'live-way', layout: round, paint: { 'line-color': '#fff', 'line-width': 9 } });
      m.addLayer({ id: 'live-way', type: 'line', source: 'live-way', layout: round, paint: { 'line-color': WAY, 'line-width': 5 } });
      this.ready = true;
      this.pending?.(); this.pending = null;
    });
    // the user moved the map: stop following; the button brings the last place back
    const own = (e: { originalEvent?: unknown }) => { if (e.originalEvent && this.following) { this.following = false; this.back.hidden = !this.last; } };
    this.map.on('dragstart', own); this.map.on('zoomstart', own);
    back.addEventListener('click', () => {
      this.following = true; back.hidden = true;
      if (this.last) this.map.easeTo({ center: this.last, zoom: Math.max(this.map.getZoom(), 14) });
    });
    (window as unknown as { __map: maplibregl.Map }).__map = this.map; // for the browser tests
  }

  /** The map with the planner's style; [base] = the site's root. Never throws for missing map files. */
  static async create(base: string, box: HTMLElement, back: HTMLButtonElement): Promise<LiveMap> {
    maplibregl.setWorkerUrl(maplibreWorkerUrl);
    const pmtiles = new Protocol();
    maplibregl.addProtocol('pmtiles', pmtiles.tile);
    const cells = new Cells(new URLSearchParams(location.search).get('data') ?? base + 'data/');
    maplibregl.addProtocol('cell', cells.protocol);
    const s: StyleSpecification = (await overviewStyle(base, pmtiles)) ?? await styleOf(await fetch(base + 'style/onpath.json'));
    s.glyphs = base + 'fonts/{fontstack}/{range}.pbf';
    s.sprite = base + 'sprites/onpath';
    return new LiveMap(cells.style(s), box, back, cells);
  }

  /** Draws the tour: [route] as [lat, lon] pairs, the chunks that count, the last place and its look. */
  show(route: [number, number][], chunks: Chunk[], last: { lat: number; lon: number } | null, look: 'live' | 'quiet' | 'ended') {
    const draw = () => {
      const way = waySegments(chunks);
      (this.map.getSource('live-route') as GeoJSONSource).setData(lines([route.map(([la, lo]) => [lo, la] as [number, number])]));
      (this.map.getSource('live-way') as GeoJSONSource).setData(lines(way));
      this.dot.dataset.look = look;
      if (route.length >= 2) {
        this.start.setLngLat([route[0][1], route[0][0]]).addTo(this.map);
        this.goal.setLngLat([route[route.length - 1][1], route[route.length - 1][0]]).addTo(this.map);
      } else { this.start.remove(); this.goal.remove(); }
      const end = way.length ? way[way.length - 1][way[way.length - 1].length - 1] : null;
      const at: [number, number] | null = last ? [last.lon, last.lat] : end;
      if (at) this.marker.setLngLat(at).addTo(this.map); else this.marker.remove();
      const moved = !!at && (!this.last || at[0] !== this.last[0] || at[1] !== this.last[1]);
      this.last = at;
      this.stats = { way: way.map((s) => s.length), route: route.length, view: this.fitted };
      if (at && this.fitted !== 'place') { // the first place: the whole way so far (and the plan) in view
        this.fitted = 'place';
        const b = new maplibregl.LngLatBounds(at, at);
        for (const s of way) for (const p of s) b.extend(p);
        for (const [la, lo] of route) b.extend([lo, la]);
        this.fit(b);
      } else if (!at && this.fitted === 'none' && route.length) { // no fix yet (the phone just started): the plan in view
        this.fitted = 'route';
        const [la0, lo0] = route[0];
        const b = new maplibregl.LngLatBounds([lo0, la0], [lo0, la0]);
        for (const [la, lo] of route) b.extend([lo, la]);
        this.fit(b);
      } else if (at && moved && this.following) this.map.easeTo({ center: at });
      this.stats.view = this.fitted;
    };
    if (this.ready) draw(); else this.pending = draw;
  }

  /** The first view of the tour, then the map is shown (until then the box says "waiting for the first place"). */
  private fit(b: maplibregl.LngLatBounds) {
    this.map.fitBounds(b, { padding: 48, maxZoom: 15, animate: false });
    this.box.parentElement!.dataset.view = this.fitted;
  }

  /** Nothing of the tour stays on the map (sharing stopped). */
  clear() { this.show([], [], null, 'ended'); this.stats = { way: [], route: 0, view: this.fitted }; }

  /** What is drawn – for the browser tests. */
  stats: { way: number[]; route: number; view: 'none' | 'route' | 'place' } = { way: [], route: 0, view: 'none' };
}
