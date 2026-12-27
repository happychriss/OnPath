// Elevation profile as an SVG. Distances and gradient classes come from the engine – the app's own
// profile data + RouteSummary.steepness (100 m window) – drawn like the phone's (ui/ElevationProfile,
// "Kräftiges Grün", Chriss 2026-12-26): the area in four steps of green by steepness, a dark green line on top.
// [mountProfile] adds the app's cursor (ElevationProfile: touch / slide → a line, "954 m · 3.2 km" and a dot on the map)
// plus the gradient there; the big profile below the map (owner 2026-11-05, terrain view A) is the same drawing, wider.
import type { PlanResult } from './engine/types';
import { t, number, distance } from './i18n';

export type Profile = NonNullable<PlanResult['profile']>;
/** The whole way in metres: the axis' end. The way may end without heights – the drawing stops at the last one (the app's ProfileData.total). */
export const wayLength = (p: Profile): number => Math.max(p.total ?? 0, p.dist[p.dist.length - 1] ?? 0) || 1;
/** The route's colour (OnPathColors.Route): a profile without steepness. */
export const ROUTE_COLOUR = '#1E3FAE';
/** The four steepness steps, one green (Chriss 2026-12-26, "Kräftiges Grün", no red): the profile's fill, the legend and
 *  the route on the map – OnPathColors.ProfileFlat, ProfileModerate, ProfileSteep, ProfileVerySteep. */
export const STEEP_COLOURS = ['#D3E5D5', '#A3CBAD', '#5A9C74', '#17492F']; // flat, moderate, steep, very steep
/** The gradient profile's line, and the route's edge on the map: the light steps keep a clear edge (OnPathColors.ProfileLine). */
export const PROFILE_LINE = '#17492F';

/** The app's ProfileFill.runs: each kept span takes the steepest step of its segments, equal neighbours are one stretch. */
export function fillRuns(keep: number[], steep: number[]): { cls: number; from: number; to: number }[] {
  const out: { cls: number; from: number; to: number }[] = [];
  for (let j = 0; j < keep.length - 1; j++) {
    let k = 0;
    for (let i = keep[j]; i < Math.min(keep[j + 1], steep.length); i++) if (steep[i] > k) k = steep[i];
    const last = out[out.length - 1];
    if (last && last.cls === k) last.to = j + 1; else out.push({ cls: k, from: j, to: j + 1 });
  }
  return out;
}

/** The app's columnIndices: per pixel column the first, lowest, highest and last point (a long route stays light). */
export function columnIndices(dist: number[], ele: number[], total: number, columns: number): number[] {
  const n = dist.length;
  if (n <= 4 * columns || total <= 0) return dist.map((_, i) => i);
  const col = (m: number) => Math.min(columns - 1, Math.max(0, Math.floor(m / total * columns)));
  const out: number[] = [];
  let i = 0;
  while (i < n) {
    const c = col(dist[i]);
    let lo = i, hi = i, j = i;
    while (j + 1 < n && col(dist[j + 1]) === c) { j++; if (ele[j] < ele[lo]) lo = j; if (ele[j] > ele[hi]) hi = j; }
    for (const k of [i, Math.min(lo, hi), Math.max(lo, hi), j]) if (!out.length || out[out.length - 1] < k) out.push(k);
    i = j + 1;
  }
  return out;
}

let gradIds = 0;

/** A plan point on the profile: metres from its start, the map's sign and colour. */
export interface ProfileMark { m: number; sign: string; colour: string }

/** The height of the line at [m] metres as a share of the drawing from its top – the same scale as [drawing]. */
function shareAt(p: Profile, m: number, H: number): number {
  const { dist: d, ele } = p;
  const lo = Math.min(...ele), hi = Math.max(...ele), range = Math.max(hi - lo, 20);
  let i = 0;
  while (i < d.length - 2 && d[i + 1] < m) i++;
  const f = d[i + 1] > d[i] ? Math.min(1, Math.max(0, (m - d[i]) / (d[i + 1] - d[i]))) : 0;
  const e = ele[i] + f * (ele[i + 1] - ele[i]);
  return (H - ((e - lo + range * 0.08) / (hi - lo + range * 0.16)) * (H - TOP)) / H;
}
const TOP = 3;

/**
 * The drawing, as the app's ElevationProfile: with [gradient] the area in the four steepness steps under a dark green
 * line, else the area in [colour] fading to nothing under a line in [colour].
 */
function drawing(p: Profile, W: number, H: number, colour: string, gradient: boolean): string {
  const { dist: d, ele, steep } = p;
  const total = wayLength(p);
  const lo = Math.min(...ele), hi = Math.max(...ele);
  const range = Math.max(hi - lo, 20), minE = lo - range * 0.08, maxE = hi + range * 0.08;
  const top = TOP, bottom = H;
  const x = (m: number) => (m / total) * W, y = (e: number) => bottom - ((e - minE) / (maxE - minE)) * (bottom - top);
  const f = (v: number) => v.toFixed(1);
  const keep = columnIndices(d, ele, total, Math.max(1, Math.round(W)));
  const pt = (i: number) => `${f(x(d[i]))},${f(y(ele[i]))}`;
  const line = `M${keep.map(pt).join(' L')}`;
  const stroke = (c: string, w: number) =>
    `<path class="pfline" d="${line}" fill="none" stroke="${c}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" vector-effect="non-scaling-stroke"/>`;
  if (!gradient) {
    const id = `pf${++gradIds}`;
    return `<defs><linearGradient id="${id}" x1="0" y1="${top}" x2="0" y2="${bottom}" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="${colour}" stop-opacity="0.3"/><stop offset="1" stop-color="${colour}" stop-opacity="0"/></linearGradient></defs>`
      + `<path class="pfarea" d="${line} L${f(x(d[d.length - 1]))},${bottom} L${f(x(d[0]))},${bottom} Z" fill="url(#${id})"/>${stroke(colour, 2)}`;
  }
  const areas = STEEP_COLOURS.map(() => '');
  for (const r of fillRuns(keep, p.fill ?? steep)) {
    areas[Math.min(r.cls, areas.length - 1)] += `M${f(x(d[keep[r.from]]))},${bottom} L${keep.slice(r.from, r.to + 1).map(pt).join(' L')} L${f(x(d[keep[r.to]]))},${bottom} Z`;
  }
  // a hair of the same colour round each stretch: two steps meet without a light seam
  return areas.map((path, k) => path && `<path class="pfsteep" d="${path}" fill="${STEEP_COLOURS[k]}" stroke="${STEEP_COLOURS[k]}" stroke-width="0.6" vector-effect="non-scaling-stroke"/>`).join('')
    + stroke(PROFILE_LINE, 2.5);
}

/**
 * The profile: heights above it ("300 – 578 m", [extra] beside them – the sheet's ⤢), the drawing, below it the
 * distance axis "0" … total at the right end (owner review 2026-11-05: the total sat in the middle).
 */
export function profileSvg(p: Profile, W = 300, H = 90, extra = '', inPlot = '', colour = ROUTE_COLOUR, gradient = true): string {
  const { dist: d, ele } = p;
  if (d.length < 2) return '';
  const total = wayLength(p);
  const lo = Math.min(...ele), hi = Math.max(...ele);
  // the app's ProfileAxis.labels (owner's Pixel 2026-11-06, "47 m" over "46 m"): heights that read the same → only the top
  const range = Math.round(lo) === Math.round(hi) ? `${Math.round(hi)} m` : `${Math.round(lo)} – ${Math.round(hi)} m`;
  return `<div class="profhead muted"><span>${range}</span>${extra}</div>
    <div class="profplot"><svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" role="img" aria-label="${t('plan_elevation_profile')}">${drawing(p, W, H, colour, gradient)}</svg>${inPlot}</div>
    <div class="axis muted"><span>0</span><span>${number(total / 1000, 1)} km</span></div>`;
}

/**
 * Metres climbed from the profile's start up to point [i] – the plan's climb with its 10 m filter, from the engine
 * (ProfileData.climbAlong; the app's ProfileScrub.ascentTo). Pixel 7 check 2026-12-05: every up was summed here.
 */
export function ascentTo(p: Profile, i: number): number {
  const up = p.up;
  if (!up || up.length === 0) return 0;
  return up[Math.min(Math.max(0, i), up.length - 1)];
}

/** The gradient in % around kept point [i] over about 100 m (the window RouteSummary.steepness uses). */
export function gradeAt(p: Profile, i: number): number {
  const { dist: d, ele } = p;
  let a = i, b = i;
  while (a > 0 && d[i] - d[a - 1] <= 50) a--;
  while (b < d.length - 1 && d[b + 1] - d[i] <= 50) b++;
  if (b === a) { if (b < d.length - 1) b++; else if (a > 0) a--; }
  const run = d[b] - d[a];
  return run > 0 ? ((ele[b] - ele[a]) / run) * 100 : 0;
}

/** The kept point nearest to [m] metres along the line. */
export function indexAt(p: Profile, m: number): number {
  const d = p.dist;
  let lo = 0, hi = d.length - 1;
  while (hi - lo > 1) { const mid = (lo + hi) >> 1; if (d[mid] <= m) lo = mid; else hi = mid; }
  return m - d[lo] <= d[hi] - m ? lo : hi;
}

export interface ProfileView {
  /** Show the cursor at [m] metres along the line (from the map), or hide it (null). Reports nothing back. */
  show(m: number | null): void;
  /** Shade the marked range [from, to] metres (or none). */
  range(r: [number, number] | null): void;
  /** The plan's points on the line, small, as on the map (the app's profileMarks – Chriss 2026-12-27). */
  marks(list: ProfileMark[]): void;
}

/**
 * Draws [p] into [host] with the app's cursor: pointer over / touch-drag → the line, "954 m · 3.2 km · 8 %" and
 * [onCursor] with the distance (the page puts the dot on the map there); leaving → [onCursor](null).
 */
export function mountProfile(host: HTMLElement, p: Profile, onCursor: (m: number | null) => void, size: { W: number; H: number } = { W: 300, H: 90 }, extra = '',
  onRange?: (r: [number, number] | null) => void): ProfileView {
  if (p.dist.length < 2) { host.innerHTML = ''; return { show: () => {}, range: () => {}, marks: () => {} }; }
  host.innerHTML = profileSvg(p, size.W, size.H, extra, '<div class="profrange" hidden></div><div class="profcursor" hidden></div><div class="proflabel" hidden></div>');
  const plot = host.querySelector<HTMLElement>('.profplot')!;
  const svg = plot.querySelector<SVGSVGElement>(':scope > svg')!;
  const line = plot.querySelector<HTMLElement>('.profcursor')!, label = plot.querySelector<HTMLElement>('.proflabel')!;
  const total = wayLength(p);
  const draw = (m: number | null) => {
    line.hidden = label.hidden = m == null;
    if (m == null) return;
    const i = indexAt(p, m);
    const f = Math.min(1, Math.max(0, p.dist[i] / total));
    line.style.left = `${(f * 100).toFixed(2)}%`;
    // "1,2 km · noch 3,4 km · ↑ 200 m · 8 %" (the app's ProfileScrub, owner 2026-11-26)
    label.textContent = `${distance(p.dist[i])} · ${t('profile_scrub_left', distance(Math.max(0, total - p.dist[i])))} · ↑ ${Math.round(ascentTo(p, i))} m · ${number(gradeAt(p, i), 0)} %`;
    // the label beside the line, on the side with room
    label.style.left = f < 0.6 ? `calc(${(f * 100).toFixed(2)}% + 6px)` : '';
    label.style.right = f < 0.6 ? '' : `calc(${((1 - f) * 100).toFixed(2)}% + 6px)`;
  };
  const at = (e: PointerEvent) => {
    const r = svg.getBoundingClientRect();
    if (r.width <= 0) return;
    const m = Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)) * total;
    const i = indexAt(p, m);
    draw(p.dist[i]);
    onCursor(p.dist[i]);
  };
  const off = () => { draw(null); onCursor(null); };
  // the marked range (big profile, owner 2026-11-06): press and drag (mouse), hold then drag (touch); a click clears
  const shade = plot.querySelector<HTMLElement>('.profrange')!;
  const paint = (r: [number, number] | null) => {
    shade.hidden = r == null;
    if (!r) return;
    const a = Math.min(r[0], r[1]) / total, b = Math.max(r[0], r[1]) / total;
    shade.style.left = `${(a * 100).toFixed(2)}%`; shade.style.width = `${((b - a) * 100).toFixed(2)}%`;
  };
  const mAt = (e: PointerEvent) => {
    const r = svg.getBoundingClientRect();
    return r.width > 0 ? Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)) * total : 0;
  };
  let press: { m: number; x: number; id: number; held: boolean; timer: number } | null = null;
  let marking = false;
  const startMark = () => { marking = true; svg.classList.add('marking'); };
  svg.addEventListener('pointermove', (e) => {
    if (press && onRange && e.pointerId === press.id) {
      if (!marking && e.pointerType === 'mouse' && Math.abs(e.clientX - press.x) > 4) startMark();
      if (!marking && e.pointerType !== 'mouse' && !press.held && Math.abs(e.clientX - press.x) > 8) { clearTimeout(press.timer); press = null; }
      if (marking && press) { paint([press.m, mAt(e)]); onRange([press.m, mAt(e)]); }
    }
    at(e);
  });
  svg.addEventListener('pointerdown', (e) => {
    at(e);
    if (e.pointerType !== 'mouse') svg.setPointerCapture(e.pointerId);
    if (!onRange || (e.pointerType === 'mouse' && e.button !== 0)) return;
    if (e.pointerType === 'mouse') svg.setPointerCapture(e.pointerId);
    const pr = { m: mAt(e), x: e.clientX, id: e.pointerId, held: false, timer: 0 };
    if (e.pointerType !== 'mouse') pr.timer = window.setTimeout(() => { pr.held = true; startMark(); }, 450);
    press = pr;
  });
  const end = (e: PointerEvent) => {
    if (press && e.pointerId === press.id) {
      clearTimeout(press.timer);
      if (marking) { const r: [number, number] = [press.m, mAt(e)]; paint(r); onRange?.(Math.abs(r[1] - r[0]) > 1 ? r : null); }
      else if (onRange && e.type === 'pointerup') { paint(null); onRange(null); } // a plain click clears the range
      press = null; marking = false; svg.classList.remove('marking');
    }
  };
  svg.addEventListener('pointerleave', (e) => { if (e.pointerType === 'mouse' && !press) off(); });
  svg.addEventListener('pointerup', (e) => { end(e); if (e.pointerType !== 'mouse') off(); });
  svg.addEventListener('pointercancel', () => { if (press) { clearTimeout(press.timer); press = null; marking = false; svg.classList.remove('marking'); } off(); });
    const marks = (list: ProfileMark[]) => {
    plot.querySelectorAll('.profmark').forEach((n) => n.remove());
    for (const k of list) {
      if (k.m < 0 || k.m > total + 1) continue;
      const n = document.createElement('span');
      n.className = 'profmark'; n.innerHTML = k.sign; n.setAttribute('aria-hidden', 'true');
      n.style.background = k.colour;
      n.style.left = `${(Math.min(1, k.m / total) * 100).toFixed(2)}%`;
      n.style.top = `${(shareAt(p, k.m, size.H) * 100).toFixed(2)}%`;
      line.before(n); // under the cursor and its label
    }
  };
  return { show: draw, range: paint, marks };
}

/** Route vertices [lat, lon] with their distance along the whole line (the app's Geo.cumulative, haversine). */
export interface Line { pts: [number, number][]; cum: number[]; /** metres from–to of the legs drawn straight (no way, not routed) */ straight?: [number, number][] }

export function lineOf(legs: { points: [number, number, number | null][]; straight?: boolean }[]): Line {
  const pts: [number, number][] = [], cum: number[] = [], straight: [number, number][] = [];
  for (const l of legs) {
    const from = cum.length ? cum[cum.length - 1] : 0;
    for (const [la, lo] of l.points) {
      const prev = pts[pts.length - 1];
      cum.push(prev ? cum[cum.length - 1] + haversine(prev, [la, lo]) : 0);
      pts.push([la, lo]);
    }
    if (l.straight && cum.length) straight.push([from, cum[cum.length - 1]]);
  }
  return { pts, cum, straight };
}

function haversine(a: [number, number], b: [number, number]): number {
  const R = 6371008.8, r = Math.PI / 180;
  const dLa = (b[0] - a[0]) * r, dLo = (b[1] - a[1]) * r;
  const h = Math.sin(dLa / 2) ** 2 + Math.cos(a[0] * r) * Math.cos(b[0] * r) * Math.sin(dLo / 2) ** 2;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
}

/** The point [m] metres along [line] (between its vertices), or null for an empty line. */
export function pointAt(line: Line, m: number): [number, number] | null {
  const { pts, cum } = line;
  if (!pts.length) return null;
  let lo = 0, hi = pts.length - 1;
  if (m <= 0) return pts[0];
  if (m >= cum[hi]) return pts[hi];
  while (hi - lo > 1) { const mid = (lo + hi) >> 1; if (cum[mid] <= m) lo = mid; else hi = mid; }
  const f = cum[hi] > cum[lo] ? (m - cum[lo]) / (cum[hi] - cum[lo]) : 0;
  return [pts[lo][0] + (pts[hi][0] - pts[lo][0]) * f, pts[lo][1] + (pts[hi][1] - pts[lo][1]) * f];
}

/**
 * The route cut into runs of one gradient class (the big profile's coloured line on the map): each vertex takes the
 * class of the profile piece its distance falls in.
 */
export function steepRuns(line: Line, p: Profile): { cls: number; coords: [number, number][] }[] {
  const runs: { cls: number; coords: [number, number][] }[] = [];
  let k = 0;
  line.pts.forEach(([la, lo], j) => {
    const m = line.cum[j];
    while (k < p.dist.length - 2 && p.dist[k + 1] <= m) k++;
    const cls = p.steep[k] ?? 0;
    const last = runs[runs.length - 1];
    if (last && last.cls === cls) last.coords.push([lo, la]);
    else {
      const start: [number, number][] = last ? [last.coords[last.coords.length - 1]] : [];
      runs.push({ cls, coords: [...start, [lo, la]] });
    }
  });
  return runs.filter((r) => r.coords.length > 1);
}

/** The piece of [line] between [a] and [b] metres along it, as GeoJSON [lon, lat] coordinates (the marked range on the map). */
export function lineBetween(line: Line, a: number, b: number): [number, number][] {
  const from = Math.min(a, b), to = Math.max(a, b);
  const s = pointAt(line, from), e = pointAt(line, to);
  if (!s || !e) return [];
  const out: [number, number][] = [[s[1], s[0]]];
  line.pts.forEach(([la, lo], j) => { if (line.cum[j] > from && line.cum[j] < to) out.push([lo, la]); });
  out.push([e[1], e[0]]);
  return out;
}

/**
 * [lineBetween] without the legs drawn straight: the routed pieces only (a marked day never draws a straight leg as a solid
 * route – it keeps its dashes, Chriss 2026-12-04 MV-MT „kein Weg gefunden“).
 */
export function routedBetween(line: Line, a: number, b: number): [number, number][][] {
  let runs: [number, number][] = [[Math.min(a, b), Math.max(a, b)]];
  for (const [s, e] of line.straight ?? []) runs = runs.flatMap(([f, t]) =>
    e <= f || s >= t ? [[f, t] as [number, number]] : [[f, s] as [number, number], [e, t] as [number, number]].filter(([x, y]) => y - x > 1));
  return runs.map(([f, t]) => lineBetween(line, f, t)).filter((c) => c.length >= 2);
}
