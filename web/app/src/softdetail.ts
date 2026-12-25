// The detailed map during a far flight (the app's FlightLook, map/SoftDetail.kt; owner 2026-12-25): on the way only the
// overview – built areas would flash up one after the other –, at the end the detailed map comes in softly: a still
// picture of the map as it is lies over it, the detailed map is drawn below, then the picture fades out. Route, points
// and position are in both at the same place and never fade. Without the engine, the overview or animations: as before.
import type * as maplibregl from 'maplibre-gl';
import { problem } from './diag';
import { slice } from './slices';

interface Look { farM: number; below: number; fadeMs: number; waitMs: number; sources: string }
/** Above every zoom of the map. */
const NEVER = 24;

let away: { id: string; min: number; max: number }[] = [];
let endFlight: (() => void) | null = null;
let endPicture: (() => void) | null = null;

/** A flight to [to] is about to start (asked right before flyTo / fitBounds). */
export function farFlight(map: maplibregl.Map, to: maplibregl.LngLat) {
  endPicture?.(); endFlight?.();
  const look = slice<Look>('flightLook');
  if (!look || map.getCenter().distanceTo(to) < look.farM || map.getTerrain() || !map.getSource('overview')
    || matchMedia('(prefers-reduced-motion: reduce)').matches) { show(map); return; }
  let started = false;
  const start = () => { started = true; }; // the older move's end comes before it
  const move = () => { if (started && map.getZoom() < look.below) { map.off('move', move); hide(map, look); } };
  const end = () => {
    if (!started) return;
    endFlight?.();
    const c = map.getCenter();
    // stopped on the way (a finger, another move): the details at once
    if (!away.length || c.distanceTo(to) > look.farM / 10) show(map); else comeIn(map, look);
  };
  endFlight = () => { endFlight = null; map.off('movestart', start); map.off('move', move); map.off('moveend', end); };
  map.on('movestart', start); map.on('move', move); map.on('moveend', end);
}

function hide(map: maplibregl.Map, look: Look) {
  if (away.length) return;
  const sources = new Set(look.sources.split(' '));
  try {
    for (const l of map.getStyle().layers) {
      if (!('source' in l) || !sources.has(l.source as string)) continue;
      away.push({ id: l.id, min: l.minzoom ?? 0, max: l.maxzoom ?? NEVER });
      map.setLayerZoomRange(l.id, NEVER, NEVER); // not the visibility: the activity look and the map content own it
    }
  } catch (e) { problem('map', 'detailed map not left out of the flight', e); show(map); }
}

function show(map: maplibregl.Map) {
  const back = away;
  away = [];
  for (const l of back) {
    try { if (map.getLayer(l.id)) map.setLayerZoomRange(l.id, l.min, l.max); } catch (e) { problem('map', `layer ${l.id} not back after the flight`, e); }
  }
}

function comeIn(map: maplibregl.Map, look: Look) {
  const gl = map.getCanvas(), at = map.getCenter();
  const pic = document.createElement('canvas');
  let timer = 0;
  const end = () => {
    endPicture = null;
    clearTimeout(timer);
    map.off('render', draw); map.off('idle', fade); map.off('move', moved); map.off('mousedown', end); map.off('touchstart', end); map.off('wheel', end);
    pic.remove();
    show(map);
  };
  const fade = () => {
    map.off('idle', fade);
    clearTimeout(timer);
    pic.style.transition = `opacity ${look.fadeMs}ms`;
    pic.style.opacity = '0';
    timer = window.setTimeout(end, look.fadeMs + 50);
  };
  // the page pans a little (room for the place's menu): the picture goes along; another zoom: it no longer fits
  let from = map.project(at);
  const zoom = map.getZoom();
  const moved = () => {
    if (Math.abs(map.getZoom() - zoom) > 0.01) { end(); return; }
    const p = map.project(at);
    pic.style.transform = `translate(${p.x - from.x}px, ${p.y - from.y}px)`;
  };
  // the picture can only be read while the map draws
  const draw = () => {
    if (map.isMoving()) return; // the page still pans (the place's menu opens)
    map.off('render', draw);
    clearTimeout(timer);
    try {
      pic.width = gl.width; pic.height = gl.height;
      pic.getContext('2d')!.drawImage(gl, 0, 0);
    } catch (e) { problem('map', 'detailed map comes in at once, no picture of the flight\'s end', e); end(); return; }
    from = map.project(at);
    pic.className = 'flightpicture';
    gl.after(pic); // under the points and pins, which are elements of their own
    show(map);
    map.on('idle', fade); map.on('move', moved);
    timer = window.setTimeout(fade, look.waitMs);
  };
  endPicture = end;
  map.on('mousedown', end); map.on('touchstart', end); map.on('wheel', end);
  timer = window.setTimeout(() => {
    map.on('render', draw); map.triggerRepaint();
    timer = window.setTimeout(end, 1000); // never without the details
  }, 100);
}
