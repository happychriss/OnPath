// PROOF OF CONCEPT „orange ways" (branch poc/orange-ways, owner idea 2026-12-05) – only with ?orange=1, not styled,
// German texts inline on purpose (nothing here goes to main as it is). GPX files dropped on the map (several at once)
// or picked with „GPX hinzufügen" become an orange layer; with „Über Orange routen" on, the same tracks go to the
// engine as extra ways (WebOrange.kt → BRouter's OnPathExtraWays hook, jars onpath2) and the plan is routed again.
// The route's parts that run on orange are drawn dark orange over the route line, with their length in the panel.
import type * as maplibregl from 'maplibre-gl';
import type { GeoJSONSource } from 'maplibre-gl';
import type { EngineClient } from './engine/client';
import type { Activity } from './engine/types';

type Pt = [number, number, number | null]; // lat, lon, ele

interface Host {
  map: maplibregl.Map;
  engine: EngineClient;
  activity(): { activity: Activity; sac: number };
  /** The plan is routed again (main.ts changed()). */
  replan(): void;
  status(msg: string, kind?: 'info' | 'error'): void;
}

interface OrangeTrack { name: string; pts: Pt[]; on: boolean }

const ORANGE = '#FF8C00';
const ON_ROUTE = '#C04A00';
const KEY = 'onpath.orange.tracks';

function metres(a: [number, number], b: [number, number]): number {
  const r = Math.PI / 180, x = (b[1] - a[1]) * r * Math.cos(((a[0] + b[0]) / 2) * r), y = (b[0] - a[0]) * r;
  return Math.sqrt(x * x + y * y) * 6371000;
}

/** Distance (m) from p to the segment a–b, all [lat, lon] (flat projection – fine for a few metres). */
function toSegment(p: [number, number], a: [number, number], b: [number, number]): number {
  const k = Math.cos(p[0] * Math.PI / 180) * 111320, m = 110540;
  const ax = (a[1] - p[1]) * k, ay = (a[0] - p[0]) * m, bx = (b[1] - p[1]) * k, by = (b[0] - p[0]) * m;
  const dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
  const t = l2 ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / l2)) : 0;
  const x = ax + t * dx, y = ay + t * dy;
  return Math.sqrt(x * x + y * y);
}

export function setupOrange(h: Host) {
  let tracks: OrangeTrack[] = [];
  let routeOn = true;
  let joinM = 15;
  let lastRoute: [number, number][][] = [];
  try { tracks = JSON.parse(localStorage.getItem(KEY) ?? '[]'); } catch { tracks = []; } // expected: nothing kept yet

  // ---- panel (plain, top left over the map) ----
  const panel = document.createElement('div');
  panel.id = 'orangePanel';
  panel.style.cssText = 'position:absolute;right:60px;top:110px;z-index:30;background:#fff;border:2px solid ' + ORANGE +
    ';border-radius:8px;padding:8px 10px;font:13px/1.35 system-ui,sans-serif;max-width:300px;box-shadow:0 2px 8px rgba(0,0,0,.25)';
  h.map.getContainer().append(panel);
  const input = document.createElement('input');
  input.type = 'file'; input.multiple = true; input.accept = '.gpx,application/gpx+xml,application/xml,text/xml'; input.hidden = true;
  document.body.append(input);
  input.onchange = () => { const fs = [...(input.files ?? [])]; input.value = ''; void addFiles(fs); };

  function draw() {
    const n = tracks.length, km = tracks.reduce((s, t) => s + length(t.pts), 0) / 1000;
    panel.innerHTML = `<b style="color:${ORANGE}">● Orange Wege (Versuch)</b><br>` +
      `<span>${n ? `${n} Track${n > 1 ? 's' : ''}, ${km.toFixed(1).replace('.', ',')} km` : 'GPX-Dateien auf die Karte ziehen (mehrere gehen)'}</span>` +
      `<div style="margin:6px 0;display:flex;gap:6px;flex-wrap:wrap">` +
      `<button id="orangeAdd">GPX hinzufügen</button>` + (n ? `<button id="orangeClear">Alle entfernen</button>` : '') + `</div>` +
      `<label style="display:block"><input type="checkbox" id="orangeRoute" ${routeOn ? 'checked' : ''}> Über Orange routen</label>` +
      `<label style="display:block">Anschluss an Wege bis <select id="orangeJoin">${[10, 15, 25, 40].map((m) => `<option ${m === joinM ? 'selected' : ''}>${m}</option>`).join('')}</select> m</label>` +
      `<div id="orangeOnRoute" style="margin-top:4px;color:${ON_ROUTE}"></div>` +
      (n ? `<details style="margin-top:4px"><summary>Tracks</summary>${tracks.map((t, i) =>
        `<div><label><input type="checkbox" data-i="${i}" ${t.on ? 'checked' : ''}> ${escape(t.name)}</label> <a href="#" data-del="${i}">✕</a></div>`).join('')}</details>` : '');
    (panel.querySelector('#orangeAdd') as HTMLButtonElement).onclick = () => input.click();
    const clear = panel.querySelector('#orangeClear') as HTMLButtonElement | null;
    if (clear) clear.onclick = () => { tracks = []; changed(); };
    (panel.querySelector('#orangeRoute') as HTMLInputElement).onchange = (e) => { routeOn = (e.target as HTMLInputElement).checked; void send(); };
    (panel.querySelector('#orangeJoin') as HTMLSelectElement).onchange = (e) => { joinM = Number((e.target as HTMLSelectElement).value); void send(); };
    panel.querySelectorAll<HTMLInputElement>('input[data-i]').forEach((c) => { c.onchange = () => { tracks[Number(c.dataset.i)].on = c.checked; changed(); }; });
    panel.querySelectorAll<HTMLAnchorElement>('a[data-del]').forEach((a) => { a.onclick = (e) => { e.preventDefault(); tracks.splice(Number(a.dataset.del), 1); changed(); }; });
    onRouteText();
  }
  const escape = (s: string) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]!));
  const length = (pts: Pt[]) => pts.reduce((s, p, i) => (i ? s + metres([pts[i - 1][0], pts[i - 1][1]], [p[0], p[1]]) : 0), 0);

  // ---- map layers ----
  const ensure = () => {
    if (h.map.getSource('orange-ways')) return true;
    try {
      h.map.addSource('orange-ways', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
      h.map.addSource('orange-on-route', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
      h.map.addLayer({ id: 'orange-ways-casing', type: 'line', source: 'orange-ways', layout: { 'line-join': 'round', 'line-cap': 'round' },
        paint: { 'line-color': '#fff', 'line-width': 7, 'line-opacity': 0.8 } });
      h.map.addLayer({ id: 'orange-ways', type: 'line', source: 'orange-ways', layout: { 'line-join': 'round', 'line-cap': 'round' },
        paint: { 'line-color': ORANGE, 'line-width': 4, 'line-opacity': ['case', ['get', 'on'], 0.95, 0.35] } });
      return true;
    } catch { return false; } // expected: style still loading – again on styledata
  };
  h.map.on('styledata', () => { if (ensure()) { paintTracks(); paintOnRoute(); } });
  /** The dark orange marks go above the route line (added late, so they lie over everything the page drew before). */
  const ensureTop = () => {
    if (h.map.getLayer('orange-on-route')) { h.map.moveLayer('orange-on-route'); return; }
    if (!h.map.getSource('orange-on-route')) return;
    h.map.addLayer({ id: 'orange-on-route', type: 'line', source: 'orange-on-route', layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ON_ROUTE, 'line-width': 5, 'line-dasharray': [1.5, 1] } });
  };

  function paintTracks() {
    if (!ensure()) return;
    (h.map.getSource('orange-ways') as GeoJSONSource).setData({ type: 'FeatureCollection', features: tracks.map((t) => ({
      type: 'Feature', properties: { on: t.on, name: t.name }, geometry: { type: 'LineString', coordinates: t.pts.map((p) => [p[1], p[0]]) } })) });
  }

  // ---- the route's parts on orange ----
  let onRouteM = 0;
  function onRoute(): [number, number][][] {
    const active = routeOn ? tracks.filter((t) => t.on) : [];
    if (!active.length || !lastRoute.length) return [];
    // grid of orange segments (~200 m cells) for a quick near test
    const cell = 0.002, grid = new Map<string, [[number, number], [number, number]][]>();
    for (const t of active) for (let i = 1; i < t.pts.length; i++) {
      const a: [number, number] = [t.pts[i - 1][0], t.pts[i - 1][1]], b: [number, number] = [t.pts[i][0], t.pts[i][1]];
      const ks = new Set([a, b].map((p) => `${Math.floor(p[0] / cell)},${Math.floor(p[1] / cell)}`));
      for (const k of ks) { const l = grid.get(k) ?? []; l.push([a, b]); grid.set(k, l); }
    }
    const near = (p: [number, number]) => {
      const cy = Math.floor(p[0] / cell), cx = Math.floor(p[1] / cell);
      for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++)
        for (const [a, b] of grid.get(`${cy + dy},${cx + dx}`) ?? []) if (toSegment(p, a, b) < 3) return true;
      return false;
    };
    const parts: [number, number][][] = [];
    onRouteM = 0;
    for (const line of lastRoute) {
      let cur: [number, number][] = [];
      for (let i = 0; i < line.length; i++) {
        const p = line[i];
        // a piece counts when both ends and its middle lie on orange (a road crossing an orange track does not)
        const ok = i > 0 && near(p) && near(line[i - 1]) && near([(p[0] + line[i - 1][0]) / 2, (p[1] + line[i - 1][1]) / 2]);
        if (ok) { if (!cur.length) cur.push(line[i - 1]); cur.push(p); onRouteM += metres(line[i - 1], p); }
        else if (cur.length) { parts.push(cur); cur = []; }
      }
      if (cur.length) parts.push(cur);
    }
    return parts;
  }
  function paintOnRoute() {
    if (!ensure()) return;
    ensureTop();
    const parts = onRoute();
    (h.map.getSource('orange-on-route') as GeoJSONSource).setData({ type: 'FeatureCollection', features: parts.map((c) => ({
      type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: c.map((p) => [p[1], p[0]]) } })) });
    onRouteText();
  }
  function onRouteText() {
    const el = panel.querySelector('#orangeOnRoute');
    if (el) el.textContent = lastRoute.length && routeOn && tracks.some((t) => t.on)
      ? (onRouteM > 0 ? `Route läuft ${(onRouteM / 1000).toFixed(2).replace('.', ',')} km auf Orange` : 'Route nutzt kein Orange') : '';
  }

  // ---- files ----
  async function addFiles(files: File[]) {
    const gpx = files.filter((f) => /\.gpx$/i.test(f.name) || /xml/.test(f.type));
    let added = 0;
    const { activity, sac } = h.activity();
    for (const f of gpx) {
      try {
        const t = JSON.parse(await h.engine.gpxRead(new Uint8Array(await f.arrayBuffer()), f.name, activity, sac)) as { error?: string; name: string; segments: Pt[][] };
        if (t.error) { h.status(`${f.name}: ${t.error}`, 'error'); continue; }
        for (const seg of t.segments) if (seg.length >= 2) { tracks.push({ name: t.name || f.name, pts: seg, on: true }); added++; }
      } catch (e) { h.status(`${f.name}: nicht lesbar`, 'error'); console.warn('[orange] GPX not read', e); }
    }
    if (!added) return;
    changed();
    const all = tracks.flatMap((t) => t.pts);
    const w = Math.min(...all.map((p) => p[1])), e = Math.max(...all.map((p) => p[1])), s = Math.min(...all.map((p) => p[0])), n = Math.max(...all.map((p) => p[0]));
    h.map.fitBounds([[w, s], [e, n]], { padding: 60, maxZoom: 15, duration: 0 });
    h.status(`${added} Track${added > 1 ? 's' : ''} als orange Wege geladen`);
  }

  function changed() {
    try { localStorage.setItem(KEY, JSON.stringify(tracks)); } catch (e) { console.warn('[orange] tracks not kept (storage full?)', e); }
    paintTracks();
    draw();
    void send();
  }

  /** The tracks (or none) to the engine, then the plan routed again. */
  async function send() {
    const active = routeOn ? tracks.filter((t) => t.on) : [];
    // the ends of a track join within 4× the radius (at least 60 m): a track that starts beside a road still connects
    const json = JSON.stringify({ tracks: active.map((t) => t.pts), joinM, endJoinM: Math.max(60, joinM * 4) });
    try {
      const r = JSON.parse(await h.engine.call('orangeSet', json));
      console.info('[orange] engine', r);
    } catch (e) { h.status('Orange Wege: Engine hat sie nicht genommen', 'error'); console.warn('[orange]', e); }
    draw();
    h.replan();
  }

  // dropped files: in this mode every .gpx goes to the orange layer (capture phase, before gpximport.ts sees it)
  const box = h.map.getContainer();
  box.addEventListener('drop', (e) => {
    if (!e.dataTransfer || ![...e.dataTransfer.types].includes('Files')) return;
    e.preventDefault(); e.stopImmediatePropagation();
    box.classList.remove('gpxdrop');
    void addFiles([...e.dataTransfer.files]);
  }, true);

  draw();
  if (ensure()) paintTracks();
  if (tracks.length) void send();

  return {
    /** The route as drawn (main.ts render): its parts on orange are marked. */
    routeDrawn(lines: [number, number][][]) { lastRoute = lines; paintOnRoute(); },
    /** A part of the plan's profile key: another set of orange tracks is another route. */
    key(): string { return routeOn ? tracks.filter((t) => t.on).length + ':' + joinM : 'off'; },
  };
}
