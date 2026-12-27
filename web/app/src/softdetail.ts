// The detailed map during a far flight (the app's FlightLook, map/SoftDetail.kt; owner): on the way only the
// overview – built areas would flash up one after the other –, at the end the detailed map comes in softly: a still
// picture of the map as it is lies over it, the detailed map is drawn below, then the picture fades out. Route, points
// and position are in both at the same place and never fade. Freshly built areas come in the same way ([softly]). Without the engine, the overview or animations
// the detailed map stays on all the way.
import type * as maplibregl from 'maplibre-gl';
import { problem } from './diag';
import { slice } from './slices';

interface Look { farM: number; below: number; fadeMs: number; waitMs: number; sources: string }
/** Above every zoom of the map. */
const NEVER = 24;

let away: { id: string; min: number; max: number }[] = [];
let endFlight: (() => void) | null = null;
let endPicture: (() => void) | null = null;
/** A picture lies there and waits for the map below: a further change needs none of its own. */
let covered = false;

const atOnce = (map: maplibregl.Map) => !!map.getTerrain() || matchMedia('(prefers-reduced-motion: reduce)').matches;

/** [change] puts freshly built areas on the map: they come in softly; at once while the map moves or nobody looks. */
export function softly(map: maplibregl.Map, change: () => void) {
  const look = slice<Look>('flightLook');
  if (covered || !look || document.hidden || map.isMoving() || away.length || atOnce(map)) { change(); return; }
  endPicture?.();
  comeIn(map, look, change);
}

/**
 * A flight to [to] is about to start (asked right before flyTo / fitBounds). The details go at the first drawn frame above the
 * zoom or after [aboveMs], when the flight's clock is there – whichever comes first (the app's FlightLook.StepBack).
 */
export function farFlight(map: maplibregl.Map, to: maplibregl.LngLat, aboveMs: number | null) {
  endPicture?.(); endFlight?.();
  const look = slice<Look>('flightLook');
  if (!look || map.getCenter().distanceTo(to) < look.farM || atOnce(map) || !map.getSource('overview')) { show(map); return; }
  let started = false;
  const start = () => { started = true; }; // the older move's end comes before it
  let clock = 0;
  const stepBack = () => { clearTimeout(clock); map.off('move', move); hide(map, look); };
  const move = () => { if (started && map.getZoom() < look.below) stepBack(); };
  if (aboveMs != null) clock = window.setTimeout(() => { if (started) stepBack(); }, aboveMs);
  const end = () => {
    if (!started) return;
    endFlight?.();
    const c = map.getCenter();
    // stopped on the way (a finger, another move): the details at once
    if (!away.length || c.distanceTo(to) > look.farM / 10) show(map); else comeIn(map, look, () => show(map));
  };
  endFlight = () => { endFlight = null; clearTimeout(clock); map.off('movestart', start); map.off('move', move); map.off('moveend', end); };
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

/** A still picture over the map, [change] below it, then the fade; [change] always runs, exactly once. */
function comeIn(map: maplibregl.Map, look: Look, change: () => void) {
  const gl = map.getCanvas(), at = map.getCenter();
  const pic = document.createElement('canvas');
  let timer = 0;
  let changed = false;
  const make = () => { if (!changed) { changed = true; change(); } };
  const end = () => {
    endPicture = null;
    covered = false;
    clearTimeout(timer);
    map.off('render', draw); map.off('idle', fade); map.off('move', moved); map.off('mousedown', end); map.off('touchstart', end); map.off('wheel', end);
    pic.remove();
    make();
  };
  const fade = () => {
    covered = false; fading = true;
    map.off('idle', fade);
    clearTimeout(timer);
    pic.style.transition = `opacity ${look.fadeMs}ms`;
    pic.style.opacity = '0';
    timer = window.setTimeout(end, look.fadeMs + 50);
  };
  // the page moves the map (room for the place's menu, nearer once the map is there): the picture goes along; it fades only when the map has come to rest
  // below it (idle) – faded while the page still zoomed, it was gone before the detailed map was there
  let from = map.project(at);
  let zoom = map.getZoom(), turn = map.getBearing();
  let fading = false;
  const moved = () => {
    const p = map.project(at), dz = map.getZoom() - zoom;
    pic.style.transformOrigin = `${from.x}px ${from.y}px`;
    pic.style.transform = `translate(${p.x - from.x}px, ${p.y - from.y}px) rotate(${turn - map.getBearing()}deg) scale(${2 ** dz})`;
    if (!fading) { clearTimeout(timer); timer = window.setTimeout(fade, look.waitMs); }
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
    from = map.project(at); zoom = map.getZoom(); turn = map.getBearing();
    pic.className = 'flightpicture';
    gl.after(pic); // under the points and pins, which are elements of their own
    covered = true;
    make();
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
