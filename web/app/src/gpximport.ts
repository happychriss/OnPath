// GPX import (docs/design/web-planner.md). Neu ▾ / ☰ / My routes → "Import GPX" or a .gpx file dropped on the map:
// the engine reads it with the app's GpxParser, Komoot's <trk><type> sets the activity and T level (SportType, said in
// one grey line). A file is one way into a plan: the track is drawn dark grey, the map areas along it are asked for, and
// the plan is made from it at once (TrackToPlan: few route points, our router, the current activity; one undo step). The
// track stays grey under the plan – where it is more than DEVIATION_M from the plan it is drawn in the GPX colour, and
// one line says how much the plan follows it. Save keeps the plan (never the track as a tour); the track is the plan's
// companion in this browser only (trackunder.ts), never sent. Cancel, a multi-day tour (trim first) and a synced track
// opened from My routes show the track panel with "Plan a route from it" instead.
import { floatDialog } from './floatcard';
import { empty, metres } from './geo';
import { esc } from './html';
import type * as maplibregl from 'maplibre-gl';
import type { GeoJSONSource } from 'maplibre-gl';
import type { EngineClient } from './engine/client';
import type { Activity, PlanResult } from './engine/types';
import { profileSvg } from './profile';
import './gpximport.css';
import { elapsed } from './msgcard';
import { t, tp, distance, number } from './i18n';
import { keepUnder, openKey, readUnder } from './trackunder';
import { TRACK_UNDER, TRACK_DEV } from './trackcolours';
import * as maplibre from 'maplibre-gl';

const text = t; // inside panel() the track is called t

type LatLon = [number, number];

export interface GpxHost {
  map: maplibregl.Map;
  engine: EngineClient;
  activity(): { activity: Activity; sac: number };
  /** Like the app's selectActivity(userChange = false): the plan (if any) is planned again for it. */
  setActivity(a: Activity, sac: number): void;
  /** The track's route points become the plan (one undo step); [names] = point index → name (a plan GPX's <wpt>). */
  /** [pinned] per point: passed exactly (an exported plan's <type>pinned</type>, PlanGpx.pinnedOf). */
  plan(points: LatLon[], title: string, names?: (string | null)[], pinned?: boolean[]): Promise<void>;
  /**
   * Before the track replaces the plan: a changed plan asks „Plan speichern?“ first (Chriss 2026-12-10, the planner only –
   * the app asks nothing); false = Abbrechen, nothing changes (a dropped or picked file is not imported).
   */
  mayReplacePlan?(): Promise<boolean>;
  /** The plan's points now (the app's TrackToPlanState decides on them whether the replaced plan goes under Zuletzt). */
  points?(): LatLon[];
  /** The plan that the track replaces goes under Zuletzt (the app's SaveState.keepAsDraft, asked by TrackToPlanState). */
  keepAsDraft?(): Promise<void>;
  status(msg: string, kind?: 'info' | 'error'): void;
  /**
   * Multi-day tours (docs/design/multi-day-tours.md, stage 3): 'first' = the guide's step 1 has no route yet,
   * 'append' = it has one ("Noch etwas anhängen"); both show the trim handles. Missing / 'off' = the track panel as ever.
   */
  tourMode?(): 'off' | 'first' | 'append';
  /** "An die Route anhängen": the trimmed track's route points go behind the plan's last point (one undo step). */
  append?(points: LatLon[], title: string): Promise<void>;
  /** The map areas along the track (areas.ts wantLine: the same wait and limits as a route's). */
  loadAlong?(line: LatLon[]): void;
  fitPadding(): maplibregl.PaddingOptions;
  /** The field's switch „Geplanter Weg“ (field B): false hides the plan's line and points until it is on again. */
  routeShown?(on: boolean): void;
  /** The track came, went or was switched on / off (main.ts: the eye's menu). */
  trackShown?(): void;
  /** A file just imported lies under its routed plan – once per import, never for a track that comes back (main.ts opens the eye's menu). */
  compareReady?(): void;
  /** The track under the plan was taken away with ✕ (main.ts notes it in the folder's draft). */
  trackTakenAway?(): void;
  /** The deviation list in the sheet (#gpxDevs) changed – the sheet's „how it is routed“ group shows / hides with it. */
  propsChanged?(): void;
}

export interface Track {
  name: string; activity: Activity; sac: number; switch: boolean; note: string | null; skippedNote: string | null;
  distanceM: number; ascentM: number; descentM: number; durationS: number;
  texts: { distance: string; duration: string; climb: string; plan: string; close: string };
  segments: [number, number, number | null][][];
  waypoints: { lat: number; lon: number; name: string | null }[];
  /** An exported OnPath plan (the app's PlanGpx.stopsOf): its <wpt> are the route points; null = a track to fit. */
  stops: { lat: number; lon: number; name: string | null; pinned?: boolean }[] | null;
  profile: PlanResult['profile'];
  error?: string;
}

/** The app's GPX colour (OnPathColors.Gpx). */
const GPX = '#8E24AA';
/** A track under the plan made from it (its colour: trackcolours.ts). */
const UNDER = TRACK_UNDER;
/** The track's stretches away from the plan: red, solid (Chriss 2026-12-09 – purple is the map's hiking routes). */
const DEV = TRACK_DEV;
/** The track's band under the plan (px): its grey shows beside the plan's 10 px white edge. */
const UNDER_W = 14;
/** The route counts as following the track within this (TrackToPlan.DEVIATION_M). */
const DEVIATION_M = 40;
/** The part of a track outside the trim handles (multi-day tours §3.2: "der Rest wird grau"). */
const TRIM_OUT = '#B8BDB5';
/** The trim handles never come closer than this along the track. */
const TRIM_MIN_M = 200;

/**
 * A test "within DEVIATION_M of [route]" for many points: the route's pieces in a grid of DEVIATION_M cells (local
 * metres), each point looks only at its own and the eight cells around it.
 */
function nearLine(route: LatLon[]): (p: LatLon) => boolean {
  const r = Math.PI / 180, kx = Math.cos(route[0][0] * r) * 6371000 * r, ky = 6371000 * r;
  const xy = (p: LatLon): [number, number] => [p[1] * kx, p[0] * ky];
  const cells = new Map<string, number[]>();
  const pts = route.map(xy);
  const at = (x: number, y: number) => `${Math.floor(x / DEVIATION_M)},${Math.floor(y / DEVIATION_M)}`;
  for (let i = 1; i < pts.length; i++) {
    const [ax, ay] = pts[i - 1], [bx, by] = pts[i];
    const n = Math.max(1, Math.ceil(Math.hypot(bx - ax, by - ay) / DEVIATION_M));
    const seen = new Set<string>();
    for (let s = 0; s <= n; s++) {
      const c = at(ax + ((bx - ax) * s) / n, ay + ((by - ay) * s) / n);
      if (seen.has(c)) continue;
      seen.add(c);
      const l = cells.get(c); if (l) l.push(i); else cells.set(c, [i]);
    }
  }
  const segDist = (x: number, y: number, i: number) => {
    const [ax, ay] = pts[i - 1], [bx, by] = pts[i];
    const dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
    const f = len > 0 ? Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len)) : 0;
    return Math.hypot(x - ax - f * dx, y - ay - f * dy);
  };
  return (p) => {
    const [x, y] = xy(p);
    const cx = Math.floor(x / DEVIATION_M), cy = Math.floor(y / DEVIATION_M);
    for (let i = -1; i <= 1; i++) for (let j = -1; j <= 1; j++) {
      for (const k of cells.get(`${cx + i},${cy + j}`) ?? []) if (segDist(x, y, k) <= DEVIATION_M) return true;
    }
    return false;
  };
}

/** The distance in metres from [p] to the nearest piece of [route] (a short list of points: the stretches of the list). */
function fromLine(route: LatLon[], p: LatLon): number {
  const r = Math.PI / 180, kx = Math.cos(p[0] * r) * 6371000 * r, ky = 6371000 * r;
  const x = p[1] * kx, y = p[0] * ky;
  let best = Infinity;
  for (let i = 1; i < route.length; i++) {
    const ax = route[i - 1][1] * kx, ay = route[i - 1][0] * ky, bx = route[i][1] * kx, by = route[i][0] * ky;
    const dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
    const f = len > 0 ? Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len)) : 0;
    best = Math.min(best, Math.hypot(x - ax - f * dx, y - ay - f * dy));
  }
  return best;
}

/**
 * A row of the deviation list: a stretch of the track away from the plan – where it starts along the track, how long, how far
 * at most, its points – or ([detour]) an extra way of the plan where the track itself is followed ([pts] = the plan's points).
 * [look] = the track there and a little round it, for the reason; [why] = its code once asked ('' = none in the data).
 */
interface Stretch { atM: number; lengthM: number; awayM: number; pts: LatLon[]; detour?: boolean; look: LatLon[]; why?: string }
/** An extra way of the plan gets a row from this length on (a turning loop at a junction is none). */
const DETOUR_MIN_M = 150;
/** The track looked at for a reason: so far before and behind the stretch (the closed bit often begins before the plan is 40 m off). */
const LOOK_M = 100;
/** The reasons the engine names (routing/TrackReasons.Reason) → their words. */
const WHY: Record<string, (hike: boolean) => string> = {
  CONSTRUCTION: () => t('web_gpx_why_construction'), BLOCKED: () => t('web_gpx_why_blocked'),
  FORBIDDEN: (hike) => t(hike ? 'web_gpx_why_no_foot' : 'web_gpx_why_no_bike'), PRIVATE: () => t('web_gpx_why_private'),
  ONEWAY: () => t('web_gpx_why_oneway'), HARD: () => t('web_gpx_why_hard'), NO_WAY: () => t('web_gpx_why_no_way'),
};
/** Shorter stretches stay red on the map but get no row (GPS noise at a bend). */
const STRETCH_MIN_M = 50;
/** Rows shown before „Alle N anzeigen“. */
const ROWS_SHOWN = 5;

/** Points as the engine reads them. */
const enc = (p: LatLon[]) => p.map(([la, lo]) => `${la.toFixed(6)},${lo.toFixed(6)}`).join(';');

export function setupGpxImport(h: GpxHost) {
  let shown: Track | null = null;
  /** The shown track lies under a plan made from it (the one-entry import): no panel, the bar above the plan. */
  let under = false;
  /** Per track point (segments flattened): more than DEVIATION_M from the shown plan; null = no plan to compare. */
  let devs: boolean[] | null = null;
  /** Tracks read from a file now (not a synced track opened again): only these stay under the plan made from them. */
  const fresh = new WeakSet<Track>();
  /** A plan GPX's notes (activity from the file, skipped parts), said while its own plan is shown ([at] = its points). */
  let noteOnPlan: { text: string; at: LatLon[] | null } | null = null;
  /** The trim of the shown track (multi-day tours): [from, to] metres along its points, and its handles. */
  let trim: { from: number; to: number; cum: number[]; pts: LatLon[]; marks: maplibre.Marker[] } | null = null;
  const input = document.createElement('input');
  input.type = 'file';
  input.accept = '.gpx,application/gpx+xml,application/xml,text/xml';
  input.hidden = true;
  input.id = 'gpxFile';
  document.body.append(input);
  input.onchange = () => { const f = input.files?.[0]; input.value = ''; if (f) importFile(f); };

  // a .gpx file dropped on the map
  const box = h.map.getContainer();
  const hasFiles = (e: DragEvent) => !!e.dataTransfer && [...e.dataTransfer.types].includes('Files');
  box.addEventListener('dragover', (e) => { if (!hasFiles(e)) return; e.preventDefault(); e.dataTransfer!.dropEffect = 'copy'; box.classList.add('gpxdrop'); });
  box.addEventListener('dragleave', () => box.classList.remove('gpxdrop'));
  box.addEventListener('drop', (e) => {
    box.classList.remove('gpxdrop');
    if (!hasFiles(e)) return;
    e.preventDefault();
    const f = [...e.dataTransfer!.files].find((x) => /\.gpx$/i.test(x.name)) ?? e.dataTransfer!.files[0];
    if (f) importFile(f);
  });

  // the layers go in as soon as the style can take them – also when 'load' fired before this ran (isStyleLoaded() is
  // false while tiles load, so waiting for 'load' alone could wait forever)
  const ensureLayers = () => {
    if (h.map.getSource('gpx-track')) return true;
    try { addLayers(); return true; } catch { return false; } // expected: style not done loading yet – retried on styledata
  };
  h.map.on('styledata', ensureLayers);
  const addLayers = () => {
    h.map.addSource('gpx-track', { type: 'geojson', data: empty() });
    // under the plan's line when that is there already (a track under a plan)
    const below = h.map.getLayer('planned-route-casing') ? 'planned-route-casing' : undefined;
    // under a plan the track is a grey band a little wider than the plan's line with its white edge (10 px): a seam on
    // each side, finer than before (16 px – Chriss 2026-12-09 „etwas feiner, aber durchgezogen, nie gestrichelt“); the
    // stretches away from the plan red and solid (variant A)
    h.map.addLayer({ id: 'gpx-track-casing', type: 'line', source: 'gpx-track', filter: ['==', '$type', 'LineString'],
      layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': '#fff', 'line-width': ['match', ['get', 'c'], 'under', UNDER_W + 3, 'dev', 9, 8] } }, below);
    h.map.addLayer({ id: 'gpx-track', type: 'line', source: 'gpx-track', filter: ['==', '$type', 'LineString'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ['match', ['get', 'c'], 'out', TRIM_OUT, 'under', UNDER, 'dev', DEV, GPX], 'line-width': ['match', ['get', 'c'], 'under', UNDER_W, 'dev', 5, 4] } }, below);
    h.map.addLayer({ id: 'gpx-waypoints', type: 'circle', source: 'gpx-track', filter: ['==', '$type', 'Point'],
      paint: { 'circle-radius': 5, 'circle-color': '#fff', 'circle-stroke-color': GPX, 'circle-stroke-width': 3 } }, below);
  };
  ensureLayers();

  /** Why an import made no plan: its panel says so beside „Plan a route from it“ until the next try – the status line is covered there. */
  let failed: string | null = null;

  async function importFile(f: File, keep = true) {
    h.status(t('web_gpx_importing', f.name));
    let track: Track;
    try {
      const { activity, sac } = h.activity();
      track = JSON.parse(await h.engine.gpxRead(new Uint8Array(await f.arrayBuffer()), f.name, activity, sac)) as Track;
    } catch (e) {
      h.status(t('web_gpx_unreadable'), 'error');
      console.warn('GPX import failed', e);
      return;
    }
    if (track.error) { h.status(track.error, 'error'); return; }
    const pts = line(track);
    // one way in: a fresh file becomes the plan at once – not a synced track opened again, not while a multi-day tour
    // trims it first, not a file without a line
    const becomesPlan = keep && (h.tourMode?.() ?? 'off') === 'off' && (pts.length >= 2 || !!track.stops);
    // a changed plan asks first – Abbrechen: nothing imported, nothing switched
    if (becomesPlan && !(await (h.mayReplacePlan?.() ?? Promise.resolve(true)))) { h.status(''); return; }
    // like the app: the activity is chosen before the track is shown
    if (track.switch) h.setActivity(track.activity, track.sac);
    h.status(keep ? t('web_gpx_imported', track.name) : '');
    if (keep) fresh.add(track);
    if (!becomesPlan) { show(track); return; }
    if (track.stops) { // an OnPath plan GPX: its own points, nothing to lie under it
      close(); shown = track;
      // no track bar: the file's notes go to the status line once its route is shown (planShown)
      const text = [track.note, track.skippedNote].filter(Boolean).join(' ');
      noteOnPlan = text ? { text, at: null } : null;
      if (!(await asPlan(track, undefined, true))) { noteOnPlan = null; if (shown === track) show(track); }
      return;
    }
    show(track, true);
    imported = track;
    h.loadAlong?.(pts);
    if (!(await asPlan(track, undefined, true)) && shown === track) { under = false; drawTrack(track); panel(track); } // cancelled / failed: the panel
  }

  /** The track's points in order (segments joined). */
  const line = (tr: Track): LatLon[] => tr.segments.flat().map(([la, lo]) => [la, lo] as LatLon);

  /** [keptId]: the track comes back from this browser (else a track under a plan is kept from now on); [fit]: the camera shows it whole. */
  function show(t: Track, asUnder = false, keptId: string | null = null, fit = true) {
    shown = t;
    under = asUnder; devs = null; hidden = false;
    keptAs = keptId;
    if (under && !keptAs) { keptAs = openKey(); void keepUnder(keptAs, t); }
    setVisible(true);
    // a page that just opened: the style is not there yet – the lines follow, the rest stands
    if (!ensureLayers()) h.map.once('idle', () => { if (shown === t && ensureLayers()) { drawTrack(t); setVisible(!hidden); } });
    startTrim(t);
    drawTrack(t);
    const pts: LatLon[] = [...t.segments.flat().map(([la, lo]) => [la, lo] as LatLon), ...t.waypoints.map((w) => [w.lat, w.lon] as LatLon)];
    if (fit && pts.length) {
      const w = Math.min(...pts.map((p) => p[1])), e = Math.max(...pts.map((p) => p[1]));
      const s = Math.min(...pts.map((p) => p[0])), n = Math.max(...pts.map((p) => p[0]));
      h.map.fitBounds([[w, s], [e, n]], { padding: h.fitPadding(), maxZoom: 15, duration: 0 });
    }
    if (asUnder) bar(t); else panel(t);
  }

  /**
   * The track on the map: in the GPX colour; with a trim the parts before the start and after the end handle grey; under
   * a plan dark grey, its parts away from the plan in the GPX colour.
   */
  function drawTrack(t: Track) {
    const src = h.map.getSource('gpx-track') as GeoJSONSource | undefined;
    const feats: GeoJSON.Feature[] = [];
    let along = 0, prev: LatLon | null = null, k = -1;
    for (const seg of t.segments) {
      if (seg.length < 2) { if (seg.length) { k++; const q: LatLon = [seg[0][0], seg[0][1]]; if (prev) along += metres(prev, q); prev = q; } continue; }
      // split where the class changes ([out before | in | out after], away from the plan or not); the jump between
      // segments counts as the engine counts it
      let part: number[][] = [], c: string | null = null;
      const flush = () => { if (part.length >= 2) feats.push({ type: 'Feature', properties: { c }, geometry: { type: 'LineString', coordinates: part } }); };
      for (const [la, lo] of seg) {
        k++;
        const q: LatLon = [la, lo];
        if (prev) along += metres(prev, q);
        prev = q;
        const o = trim && (along < trim.from || along > trim.to) ? 'out' : !under ? 'in' : devs?.[k] ? 'dev' : 'under';
        if (c !== null && o !== c) { part.push([lo, la]); flush(); part = [part[part.length - 1]]; }
        else part.push([lo, la]);
        c = o;
      }
      flush();
    }
    for (const w of t.waypoints) feats.push({ type: 'Feature', properties: { name: w.name }, geometry: { type: 'Point', coordinates: [w.lon, w.lat] } });
    src?.setData({ type: 'FeatureCollection', features: feats });
  }

  /** The point [m] metres along the trimmed track. */
  function posAt(m: number): LatLon {
    const tr = trim!; const c = tr.cum;
    const i = c.findIndex((x) => x >= m);
    if (i <= 0) return tr.pts[i < 0 ? tr.pts.length - 1 : 0];
    const f = (m - c[i - 1]) / Math.max(1e-9, c[i] - c[i - 1]), a = tr.pts[i - 1], b = tr.pts[i];
    return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f];
  }

  /** The two handles (start / end) on a track shown for a multi-day tour – a plain import has none. */
  function startTrim(t: Track) {
    stopTrim();
    const mode = h.tourMode?.() ?? 'off';
    const pts = t.segments.flat().map(([la, lo]) => [la, lo] as LatLon);
    if (mode === 'off' || pts.length < 2 || t.stops) return;
    const cum = [0];
    for (let i = 1; i < pts.length; i++) cum.push(cum[i - 1] + metres(pts[i - 1], pts[i]));
    const total = cum[cum.length - 1];
    if (total < 3 * TRIM_MIN_M) return;
    const tr = { from: 0, to: total, cum, pts, marks: [] as maplibre.Marker[] };
    trim = tr;
    for (const which of ['from', 'to'] as const) {
      const el = document.createElement('div');
      el.className = 'trimhandle ' + which;
      el.innerHTML = `<span>${esc(text(which === 'from' ? 'days_trim_start' : 'days_trim_end'))}</span>`;
      el.title = text('days_trim_hint');
      const p = posAt(tr[which]);
      const mk = new maplibre.Marker({ element: el, draggable: true, anchor: 'bottom' }).setLngLat([p[1], p[0]]).addTo(h.map);
      mk.on('drag', () => { const q = mk.getLngLat(); setTrim(which, nearestM(q.lat, q.lng), false); });
      mk.on('dragend', () => setTrim(which, trim ? trim[which] : 0, true));
      tr.marks.push(mk);
    }
  }

  function stopTrim() { trim?.marks.forEach((m) => m.remove()); trim = null; }

  /** Metres along the track of its point nearest [lat] / [lon]. */
  function nearestM(lat: number, lon: number): number {
    const tr = trim!; let best = 0, bd = Infinity;
    for (let i = 0; i < tr.pts.length; i++) { const d = metres(tr.pts[i], [lat, lon]); if (d < bd) { bd = d; best = i; } }
    return tr.cum[best];
  }

  /** A handle moved to [m] (from the map or the profile): clamped, the line and the profile follow; [settle] puts the marker on the track. */
  function setTrim(which: 'from' | 'to', m: number, settle: boolean) {
    if (!trim || !shown) return;
    const total = trim.cum[trim.cum.length - 1];
    trim[which] = which === 'from' ? Math.max(0, Math.min(m, trim.to - TRIM_MIN_M)) : Math.min(total, Math.max(m, trim.from + TRIM_MIN_M));
    drawTrack(shown);
    paintTrim();
    if (settle) { const p = posAt(trim[which]); trim.marks[which === 'from' ? 0 : 1]?.setLngLat([p[1], p[0]]); }
    (window as unknown as { __trim: unknown }).__trim = { from: trim.from, to: trim.to, total }; // for the browser tests
  }

  /** The handles and grey parts in the panel's profile, and the line naming the part. */
  function paintTrim() {
    const panel = document.getElementById('trackPanel');
    if (!trim || !panel) return;
    const total = trim.cum[trim.cum.length - 1] || 1;
    const a = (trim.from / total) * 100, b = (trim.to / total) * 100;
    const plot = panel.querySelector<HTMLElement>('.trackprofile .profplot');
    if (plot?.querySelector('.trimbar')) {
      plot.querySelector<HTMLElement>('.trimout.a')!.style.width = `${a}%`;
      const after = plot.querySelector<HTMLElement>('.trimout.b')!; after.style.left = `${b}%`; after.style.width = `${100 - b}%`;
      plot.querySelector<HTMLElement>('.trimbar.from')!.style.left = `${a}%`;
      plot.querySelector<HTMLElement>('.trimbar.to')!.style.left = `${b}%`;
    }
    const line = panel.querySelector<HTMLElement>('#trimLine');
    if (line) line.textContent = `${text('days_trim_start')} ${distance(trim.from)} · ${text('days_trim_end')} ${distance(trim.to)}`;
  }

  /** The profile's two bars: dragged like the handles on the map (pointer events, mouse and touch). */
  function profileHandles(panel: HTMLElement) {
    const plot = panel.querySelector<HTMLElement>('.trackprofile .profplot');
    if (!trim || !plot) { paintTrim(); return; }
    plot.insertAdjacentHTML('beforeend', '<i class="trimout a"></i><i class="trimout b"></i>' +
      `<button class="trimbar from" aria-label="${esc(text('days_trim_start'))}"></button><button class="trimbar to" aria-label="${esc(text('days_trim_end'))}"></button>`);
    for (const which of ['from', 'to'] as const) {
      const bar = plot.querySelector<HTMLButtonElement>('.trimbar.' + which)!;
      bar.addEventListener('pointerdown', (e) => {
        e.preventDefault(); e.stopPropagation();
        bar.setPointerCapture(e.pointerId);
        const move = (ev: PointerEvent) => {
          const r = plot.getBoundingClientRect();
          if (!trim || r.width <= 0) return;
          setTrim(which, Math.min(1, Math.max(0, (ev.clientX - r.left) / r.width)) * trim.cum[trim.cum.length - 1], true);
        };
        const up = () => { bar.removeEventListener('pointermove', move); bar.removeEventListener('pointerup', up); bar.removeEventListener('pointercancel', up); };
        bar.addEventListener('pointermove', move); bar.addEventListener('pointerup', up); bar.addEventListener('pointercancel', up);
      });
    }
    paintTrim();
  }

  /** The track to plan: the part between the handles (the engine's TrackToPlan.cut), else all of it. */
  async function trimmed(track: LatLon[]): Promise<LatLon[]> {
    if (!trim) return track;
    const total = trim.cum[trim.cum.length - 1];
    if (trim.from <= 1 && trim.to >= total - 1) return track;
    const cut = await h.engine.call('trackCut', enc(track), trim.from, trim.to);
    return cut ? cut.split(';').map((q) => q.split(',').map(Number) as LatLon) : track;
  }

  function close() {
    stopTrim();
    shown = null; under = false; devs = null; keptAs = null;
    devList(null);
    if (!routeOn) setRoute(true);
    (h.map.getSource('gpx-track') as GeoJSONSource | undefined)?.setData(empty());
    document.getElementById('trackPanel')?.remove();
    document.getElementById('trackUnder')?.remove();
    document.getElementById('sheet')?.classList.remove('track');
    setVisible(true);
    h.trackShown?.();
  }

  // ---- the track under its plan ----
  let hidden = false;
  /** The field's switch „Geplanter Weg“: off = the plan hidden (main.ts routeShown). */
  let routeOn = true;
  /** The deviation list shows all rows (after „Alle N anzeigen“, until the next plan). */
  let devsAll = false;
  /** The key this track under a plan is kept with in this browser (trackunder.ts): the saved plan's id, before a save its own. */
  let keptAs: string | null = null;
  /** The track just imported, until its plan is routed ([GpxHost.compareReady]). */
  let imported: Track | null = null;
  function setVisible(on: boolean) {
    hidden = !on;
    for (const id of ['gpx-track-casing', 'gpx-track', 'gpx-waypoints']) if (h.map.getLayer(id)) h.map.setLayoutProperty(id, 'visibility', on ? 'visible' : 'none');
    field();
  }

  // Chriss 2026-12-12 (V1): no field on the map any more – the eye's menu (main.ts) switches the plan and the track;
  // main.ts is told when the track comes, goes or is switched
  function field() { h.trackShown?.(); }

  function setRoute(on: boolean) {
    routeOn = on;
    h.routeShown?.(on);
    field();
  }

  /** The bar above the plan: the track's name and file notes, how much the plan follows it, hide / remove. */
  function bar(t: Track) {
    const sheet = document.getElementById('sheet');
    if (!sheet) return;
    document.getElementById('trackPanel')?.remove();
    sheet.classList.remove('track');
    document.getElementById('trackUnder')?.remove();
    const b = document.createElement('div');
    b.id = 'trackUnder';
    b.innerHTML = `<div class="underhead"><i class="underswatch" aria-hidden="true"></i><span class="undername">${esc(t.name)}</span>
        <button class="iconbtn" id="closeTrack" aria-label="${esc(text('web_gpx_track_close'))}" title="${esc(text('web_gpx_track_close'))}">
          <svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"/></svg></button></div>
      ${t.note ? `<div class="infoline">${esc(t.note)}</div>` : ''}
      ${t.skippedNote ? `<div class="infoline">${esc(t.skippedNote)}</div>` : ''}`;
    sheet.prepend(b);
    b.querySelector<HTMLButtonElement>('#closeTrack')!.onclick = () => { close(); h.trackTakenAway?.(); };
    field();
  }

  /**
   * The plan on the map changed (main.ts, each route shown; null = no route): the track's parts away from it and the
   * line "Der Plan folgt dem Track auf 87 %. An 2 Stellen kennt die Karte den Weg nicht." follow it.
   */
  function planShown(plan: Pick<PlanResult, 'legs' | 'points'> | Pick<PlanResult, 'legs'> | null) {
    // a re-run of the same plan clears the status line: said again while the points are the file's (an edit ends it)
    if (plan && noteOnPlan?.at) {
      const pts = (plan as Partial<PlanResult>).points ?? [], at = noteOnPlan.at;
      if (pts.length === at.length && pts.every((q, i) => metres(q, at[i]) < 100)) h.status(noteOnPlan.text); else noteOnPlan = null;
    }
    if (!shown || !under) return;
    const pts = shown.segments.flat().map(([la, lo]) => [la, lo] as LatLon);
    const route = plan ? plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo] as LatLon)) : [];
    if (route.length < 2) {
      devs = null; drawTrack(shown);
      devList(null);
      return;
    }
    const near = nearLine(route);
    devs = pts.map((p) => !near(p));
    drawTrack(shown);
    if (imported === shown) h.compareReady?.();
    imported = null;
    // the share like TrackToPlan's follows: along the track, every STEP metres
    let inM = 0, all = 0;
    for (let i = 1; i < pts.length; i++) { const d = metres(pts[i - 1], pts[i]); all += d; if (!devs[i] && !devs[i - 1]) inM += d; }
    const pct = all > 0 ? Math.floor((100 * inM) / all) : 100;
    const unknown = plan!.legs.filter((l) => l.straight && !l.direct).length;
    // the stretches away from the plan: along the track, longest first
    const stretches: Stretch[] = [];
    const cum = [0];
    for (let i = 1; i < pts.length; i++) cum.push(cum[i - 1] + metres(pts[i - 1], pts[i]));
    let at = 0, cur: Stretch | null = null;
    for (let i = 0; i < pts.length; i++) {
      const d = i > 0 ? metres(pts[i - 1], pts[i]) : 0;
      at += d;
      if (devs[i]) {
        if (!cur) { cur = { atM: at, lengthM: 0, awayM: 0, pts: i > 0 ? [pts[i - 1]] : [], look: [] }; stretches.push(cur); }
        else cur.lengthM += d;
        cur.pts.push(pts[i]);
      } else if (cur) { cur.lengthM += d; cur.pts.push(pts[i]); cur = null; }
    }
    const listed = stretches.filter((x) => x.lengthM >= STRETCH_MIN_M);
    for (const x of listed) x.look = lookAt(pts, cum, x.atM, x.atM + x.lengthM);
    listed.push(...detours(route, pts, cum, listed));
    listed.sort((a, b) => b.lengthM - a.lengthM);
    for (const x of listed) {
      if (x.detour) continue; // measured already
      const step = Math.max(1, Math.floor(x.pts.length / 60)); // a long stretch: every few points are enough for „bis M m“
      for (let i = 0; i < x.pts.length; i += step) x.awayM = Math.max(x.awayM, fromLine(route, x.pts[i]));
    }
    devsAll = devsAll && lastListed === listed.length;
    lastListed = listed.length;
    whyRun++;
    devList({ pct, unknown, listed });
    (window as unknown as { __under: unknown }).__under = { pct, unknown, dev: devs.filter(Boolean).length }; // for the browser tests
  }

  /** The track from [from] to [to] metres along it and LOOK_M on either side. */
  function lookAt(pts: LatLon[], cum: number[], from: number, to: number): LatLon[] {
    const a = cum.findIndex((m) => m >= from - LOOK_M), b = cum.findIndex((m) => m > to + LOOK_M);
    return pts.slice(Math.max(0, a - 1), b < 0 ? pts.length : b + 1);
  }

  /**
   * The plan's extra ways that no stretch of the track shows (Chriss 2026-12-27): the plan leaves the track and is back at
   * nearly the same place – round a building site, a street against its direction. Those beside a listed stretch belong to it.
   */
  function detours(route: LatLon[], pts: LatLon[], cum: number[], listed: Stretch[]): Stretch[] {
    const near = nearLine(pts), out: Stretch[] = [];
    let run: LatLon[] = [];
    /** where along the track the place [p] lies, nearest to [m] metres when it passes there more than once */
    const along = (p: LatLon, m: number) => {
      let best = 0, bd = Infinity;
      for (let i = 0; i < pts.length; i++) { const d = metres(pts[i], p) + Math.abs(cum[i] - m) * 0.01; if (d < bd) { bd = d; best = i; } }
      return cum[best];
    };
    let planM = 0;
    const end = (back: LatLon | null) => {
      if (run.length > 1) {
        if (back) run.push(back);
        let length = 0;
        for (let i = 1; i < run.length; i++) length += metres(run[i - 1], run[i]);
        if (length >= DETOUR_MIN_M) {
          const a = along(run[0], planM), b = along(run[run.length - 1], planM), from = Math.min(a, b), to = Math.max(a, b);
          const extra = length - (to - from), last = out[out.length - 1];
          let away = 0;
          const step = Math.max(1, Math.floor(run.length / 60));
          for (let i = 0; i < run.length; i += step) away = Math.max(away, fromLine(pts, run[i]));
          if (listed.some((x) => from <= x.atM + x.lengthM + DETOUR_MIN_M && to >= x.atM - DETOUR_MIN_M)) { /* its stretch has a row */ }
          else if (last && from - last.atM < 2 * DETOUR_MIN_M) { // twice round the same place: one row
            last.lengthM += extra; last.awayM = Math.max(last.awayM, away); last.pts.push(...run); last.look = lookAt(pts, cum, Math.min(last.atM, from), to);
          } else if (extra >= DETOUR_MIN_M) out.push({ atM: from, lengthM: extra, awayM: away, pts: [...run], detour: true, look: lookAt(pts, cum, from, to) });
        }
      }
      run = [];
    };
    for (let i = 0; i < route.length; i++) {
      if (i > 0) planM += metres(route[i - 1], route[i]);
      if (near(route[i])) { end(route[i]); continue; }
      if (!run.length && i > 0) run.push(route[i - 1]);
      run.push(route[i]);
    }
    end(null);
    return out;
  }

  let whyRun = 0;
  /** The reason of the rows on show, read from the routing data under the track (TrackReasons.kt); a row without one says none. */
  async function askWhy(rows: Stretch[], again: () => void) {
    const open = rows.filter((x) => x.why === undefined && x.look.length > 1);
    if (!open.length) return;
    const run = whyRun, { activity, sac } = h.activity();
    try {
      const said = JSON.parse(await h.engine.call('trackReasons', open.map((x) => enc(x.look)).join('|'), activity, sac)) as string[];
      if (run !== whyRun) return; // another plan by now
      open.forEach((x, i) => { x.why = said[i] ?? ''; });
      if (said.some(Boolean)) again();
    } catch (e) { console.warn('GPX deviations: no reasons', e); }
  }

  let lastListed = -1;
  /**
   * The sheet's deviation list (#gpxDevs, under the difficulty – no heading): „Der geplante Weg folgt dem Track auf 87 %.“
   * (+ the places the map does not know) „7 Abweichungen:“, then a row per stretch „km 6,8 · 1,2 km abseits · bis 400 m
   * entfernt“ (or „km 6,8 · 1,2 km Umweg · …“) and the reason under it where the data has one, the longest first, five and „Alle 7 anzeigen“; a click brings the stretch onto the map. null = none.
   */
  function devList(d: { pct: number; unknown: number; listed: Stretch[] } | null) {
    const box = document.getElementById('gpxDevs');
    if (!box) return;
    if (!d) { box.hidden = true; box.innerHTML = ''; h.propsChanged?.(); return; }
    const { pct, unknown, listed } = d;
    const rows = devsAll ? listed : listed.slice(0, ROWS_SHOWN);
    box.innerHTML = `<div class="followrow${pct < 100 || unknown > 0 ? ' dev' : ''}"><span id="underFollow">${esc(t('web_gpx_follows', pct) + (unknown ? ' ' + tp('web_gpx_unknown_ways', unknown, unknown) : ''))}</span>${listed.length ? ` <span id="devCount">${esc(tp('web_gpx_devs', listed.length, listed.length))}</span>` : ''}</div>
      ${rows.length ? `<ul>${rows.map((x, i) => `<li><button class="devrow" data-i="${i}">${esc(t(x.detour ? 'web_gpx_detour_row' : 'web_gpx_dev_row', number(x.atM / 1000, 1), distance(x.lengthM), distance(x.awayM)))}${x.why && WHY[x.why] ? `<span class="why">${esc(WHY[x.why](h.activity().activity === 'HIKE'))}</span>` : ''}</button></li>`).join('')}
        ${listed.length > rows.length ? `<li><button class="devall">${esc(t('web_gpx_devs_all', listed.length))}</button></li>` : ''}</ul>` : ''}`;
    box.hidden = false;
    box.querySelectorAll<HTMLButtonElement>('.devrow').forEach((b) => {
      b.onclick = (e) => {
        e.stopPropagation();
        const x = rows[Number(b.dataset.i)];
        const bb = new maplibre.LngLatBounds();
        x.pts.forEach(([la, lo]) => bb.extend([lo, la]));
        h.map.fitBounds(bb, { padding: h.fitPadding(), maxZoom: 16 });
      };
    });
    const all = box.querySelector<HTMLButtonElement>('.devall');
    if (all) all.onclick = (e) => { e.stopPropagation(); devsAll = true; devList(d); };
    h.propsChanged?.();
    void askWhy(rows, () => devList(d));
  }

  /** Keeps the track with the saved plan [id] in this browser (only a track under a plan; once per plan). */
  async function saved(id: string) {
    if (!shown || !under || keptAs === id) return;
    keptAs = id;
    await keepUnder(id, shown);
  }

  /** A plan opened here again (a saved one, or the open one after a reload): its track comes back grey under it when one is kept as [id]. */
  async function reopen(id: string, fit = true) {
    const tr = await readUnder<Track>(id);
    if (tr) show(tr, true, id, fit);
  }

  /** The app's TrackPanel: name + Close, distance and time, climb, the grey lines, the profile, the two ways on. */
  function panel(t: Track) {
    const sheet = document.getElementById('sheet');
    if (!sheet) return;
    document.getElementById('trackPanel')?.remove();
    document.getElementById('trackUnder')?.remove();
    const p = document.createElement('div');
    p.id = 'trackPanel';
    const track = t.segments.flat().map(([la, lo]) => [la, lo] as LatLon);
    // a track without a line (the app's TrackLine.has: < 2 points or < 20 m – field bug 2026-11-06): one quiet line
    // instead of the profile, and nothing to make a plan of
    const line = track.length >= 2 && t.distanceM >= 20;
    p.innerHTML = `<div class="trackhead"><span class="trackname">${esc(t.name)}</span>
        <button class="iconbtn" id="closeTrack" aria-label="${esc(t.texts.close)}" title="${esc(t.texts.close)}">
          <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"/></svg></button></div>
      <div class="headline"><span class="big">${esc(t.texts.distance)}</span><span class="dist">${esc(t.texts.duration)}</span></div>
      <div class="muted">${esc(t.texts.climb)}</div>
      ${t.note ? `<div class="infoline">${esc(t.note)}</div>` : ''}
      ${t.skippedNote ? `<div class="infoline">${esc(t.skippedNote)}</div>` : ''}
      <div class="trackprofile">${!line ? `<div class="infoline">${esc(text('plan_no_track_recorded'))}</div>` : t.profile ? profileSvg(t.profile, undefined, undefined, '', '', GPX, false) : `<div class="muted small noele">${esc(text('plan_no_elevation'))}</div>`}</div>
      ${trim ? `<div class="muted small" id="trimLine"></div>` : ''}
      <div class="trackerror" id="trackError" role="alert"${failed ? '' : ' hidden'}>${esc(failed ?? '')}</div>
      ${line && trim && h.tourMode?.() === 'append' ? `<button class="primary" id="appendTrack">${esc(text('days_append_to_route'))}</button>` : ''}
      ${(line || t.stops) ? `<button class="primary" id="planFromTrack"><svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"/></svg>${esc(t.texts.plan)}</button>` : ''}`;
    failed = null;
    sheet.prepend(p);
    sheet.classList.add('track');
    p.querySelector<HTMLButtonElement>('#closeTrack')!.onclick = close;
    profileHandles(p);
    const planBtn = p.querySelector<HTMLButtonElement>('#planFromTrack');
    const appendBtn = p.querySelector<HTMLButtonElement>('#appendTrack');
    /** TrackToPlan on the trimmed track with the busy box (progress, Cancel stops it); null = cancelled / failed (said). */
    async function fit(btn: HTMLButtonElement): Promise<LatLon[] | null> {
      btn.disabled = true; btn.classList.add('busy');
      const err = p.querySelector<HTMLDivElement>('#trackError')!;
      err.hidden = true;
      const { activity, sac } = h.activity();
      let cancelled = false;
      const box = busyBox(() => { cancelled = true; h.engine.dropPlans(); });
      let r: { points?: LatLon[]; error?: string; cancelled?: boolean };
      try {
        r = JSON.parse(await h.engine.planFromTrack(await trimmed(track), activity, sac, (pr) => { if ('text' in pr && pr.text) box.progress(pr.text); }));
      } catch (e) { r = { error: text('plan_from_track_failed') }; console.warn(e); }
      box.close();
      btn.disabled = false; btn.classList.remove('busy');
      if (cancelled || r.cancelled || shown !== t) return null;
      if (!r.points || r.points.length < 2) { err.textContent = r.error ?? ''; err.hidden = false; return null; }
      return r.points;
    }
    if (appendBtn) appendBtn.onclick = async () => {
      if (appendBtn.disabled) return;
      const pts = await fit(appendBtn);
      if (pts) { close(); await h.append?.(pts, t.name); }
    };
    if (planBtn) planBtn.onclick = async () => {
      if (planBtn.disabled) return;
      await asPlan(t, { btn: planBtn, err: p.querySelector<HTMLDivElement>('#trackError')! });
    };
  }

  /**
   * The app's RoutesSlice.planFromShown → TrackToPlanState (WebTrackToPlan in the worker): a plan GPX (exported by
   * OnPath) comes back exactly with its names and pins, any other track is re-traced; the replaced plan goes under
   * Zuletzt when the state says so (keepAsDraft). A fit shows the app's PlanFromTrackDialog: a modal box with Cancel
   * over everything – Cancel stops the engine's run (client.ts dropPlans starts a fresh worker). [ui] = the panel's
   * button and error line; without it an error waits for the panel the import opens then ([failed]). The track (a fresh file or a synced one from My
   * routes; not a multi-day trim, not a plan GPX) stays under the plan until „Hide track“ or another plan (Chriss
   * 2026-12-09). False = cancelled / failed.
   */
  async function asPlan(t: Track, ui?: { btn: HTMLButtonElement; err: HTMLDivElement }, asked = false): Promise<boolean> {
    // the track panel's „Als Plan nutzen“: a changed plan asks first ([asked]: the import asked already)
    if (!asked && !(await (h.mayReplacePlan?.() ?? Promise.resolve(true)))) return false;
    const track = line(t);
    const isPlan = !!t.stops;
    if (ui) { ui.btn.disabled = true; ui.btn.classList.add('busy'); ui.err.hidden = true; }
    const { activity, sac } = h.activity();
    let cancelled = false;
    // a plan GPX is no fit: no box (it comes back at once)
    const box = isPlan ? null : busyBox(() => { cancelled = true; h.engine.dropPlans(); });
    let r: { points?: LatLon[]; names?: (string | null)[]; pinned?: boolean[]; keepDraft?: boolean; error?: string; cancelled?: boolean };
    try {
      // the whole file for a plan GPX (its <wpt> sit on the whole line), else the trimmed track (multi-day trim handles)
      const segments = isPlan ? t.segments.map((s) => s.map(([la, lo]) => [la, lo] as LatLon)) : [await trimmed(track)];
      r = JSON.parse(await h.engine.planFromTrack(segments[0], activity, sac, (pr) => { if ('text' in pr && pr.text) box?.progress(pr.text); },
        { plan: h.points?.() ?? [], segments, waypoints: t.waypoints, isPlan }));
    } catch (e) { r = { error: text('plan_from_track_failed') }; console.warn(e); }
    box?.close();
    if (ui) { ui.btn.disabled = false; ui.btn.classList.remove('busy'); }
    if (cancelled || r.cancelled || shown !== t) return false;
    if (!r.points || r.points.length < 2) {
      if (ui) { ui.err.textContent = r.error ?? ''; ui.err.hidden = false; } else failed = r.error ?? text('plan_from_track_failed');
      return false;
    }
    if (r.keepDraft) await h.keepAsDraft?.();
    // the track stays under the plan (a fresh file or a synced track, outside a multi-day tour); else it gives way
    const stays = !isPlan && !trim;
    if (stays) { if (!under) show(t, true); } else close();
    // names / pins only when the state brought some (a plan GPX); a fitted track is plain points
    if (noteOnPlan && isPlan) noteOnPlan.at = r.points;
    const any = !!(r.names?.some((n) => n != null) || r.pinned?.some((x) => x));
    await h.plan(r.points, t.name, any ? r.names : undefined, any ? r.pinned : undefined);
    return true;
  }

  /** ☰ → Import GPX (main.ts NAV entry): the file picker. */
  const pick = () => input.click();
  /** A synced track from My routes (GPX text from the engine), shown like an imported file – not kept again. */
  const showGpx = (text: string, name: string) => importFile(new File([text], name + '.gpx'), false);
  return { importFile, pick, close, showGpx, planShown, saved, reopen, trackOn: () => !hidden, setTrack: setVisible, get shown() { return shown; }, get under() { return under; }, get kept() { return under ? keptAs : null; } };
}

/** The import bar between two reports: at most so many percent on, and how fast it gets there (ms). */
const AHEAD = 3, AHEAD_MS = 6000;

/**
 * The modal "Planning a route from the tour…" box (the app's PlanFromTrackDialog): the wait windows' bar with the share done –
 * no percentage, never back (captain 2026-12-28) –, small under it the time since it started, the one number (planner only,
 * Chriss 2026-11-18: the clock shows it is alive – the bar may stand for a while), and Cancel.
 */
function busyBox(onCancel: () => void): HTMLDialogElement & { progress(text: string): void } {
  const d = document.createElement('dialog');
  d.className = 'share trackbusy';
  const html = `<h2>${esc(text('plan_from_track_busy_title'))}</h2>
    <div class="wwbar" role="progressbar" aria-label="${esc(text('plan_from_track_busy_title'))}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="0"><i style="width:0%"></i></div>
    <p class="busyclock muted small" aria-hidden="true"></p>
    <p>${esc(text('plan_from_track_busy_text'))}</p>
    <div class="floatrow"><button id="cancelTrackPlan" class="out">${esc(text('common_cancel'))}</button></div>`;
  document.body.append(d);
  floatDialog(d, html);
  d.addEventListener('cancel', (e) => e.preventDefault()); // Escape does not dismiss it (the app: no outside dismiss)
  d.querySelector<HTMLButtonElement>('#cancelTrackPlan')!.onclick = () => { onCancel(); d.close(); };
  const t0 = performance.now();
  const tick = () => { const c = d.querySelector('.busyclock'); if (c) c.textContent = elapsed(performance.now() - t0); };
  const clock = setInterval(tick, 1000);
  tick();
  let done = 0, shown = 0, at = t0;
  const draw = (w: number) => {
    if (!(w > shown)) return; // never back
    shown = Math.min(100, w);
    const bar = d.querySelector<HTMLElement>('.wwbar');
    if (bar) { bar.setAttribute('aria-valuenow', String(Math.floor(shown))); bar.querySelector<HTMLElement>('i')!.style.width = `${shown.toFixed(1)}%`; }
  };
  // one long leg (the first, a gap's) reports nothing until it is routed: the bar goes on a little, slower and slower,
  // at most [AHEAD] beyond what is done and never to the end – a worker that hangs does not fill it
  const ahead = setInterval(() => draw(done + Math.min(AHEAD, (100 - done) / 10) * (1 - Math.exp((at - performance.now()) / AHEAD_MS))), 250);
  d.addEventListener('close', () => { clearInterval(clock); clearInterval(ahead); });
  return Object.assign(d, { progress: (s: string) => { // "37.2 %" (WebTrackToPlan): a tenth, so a slow line moves it too
    const now = parseFloat(s);
    if (!(now > done)) return;
    done = Math.min(100, now); at = performance.now();
    draw(done);
  } });
}
