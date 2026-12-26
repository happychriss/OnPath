// Round-trip suggestions in the planner (docs/design/tour-suggestions.md "Stage 3 – the ready brief"): „Rundtour von
// hier“ under „Hier starten“ → the wish (sketch 5 B: activity as plain labels, time and ascent as one value each with
// − / + (owner 2026-12-13, variant A; the app's wish sheet the same), Vorlieben chips, Abbrechen · OK) → a wait card → the cards (sketch 4 A + the pills of sketch 7: badge, km · h · ↑,
// the text line, at most 2 green + 2 yellow pills) → „Im Plan öffnen“ = a normal plan (the planner's plan-from-track path,
// round trip). On the map only the chosen card's loop (owner 2026-11-17). The cards (sketch 8, owner 2026-11-18 „Ja, so
// bauen“): side by side in one row along the map's bottom edge, the side panel stays the plan; on a phone a low strip
// with one card in front and the next looking in – swiping to a card or clicking it shows its loop. The method runs in
// the engine worker (WebSuggest.kt). On for everyone since 2026-11-18 (owner); ?debug → „Tourvorschläge: an“ is the
// off-switch (this browser only).
import { empty } from './geo';
import { esc } from './html';
import type * as maplibregl from 'maplibre-gl';
import type { GeoJSONSource } from 'maplibre-gl';
import type { EngineClient } from './engine/client';
import type { Activity } from './engine/types';
import type { ActivityRow } from './activity';
import type { MenuItem } from './menus';
import { t, tp, number } from './i18n';
import { problem } from './diag';
import { expander } from './sgexpand';
import { SuggestWaitBox, type WaitFaces } from './waitfaces';
import './suggest.css';
import { prefGet, prefRemove, prefSet } from './prefs';

type LatLon = [number, number];

const KEY = 'onpath.suggestTest';
/** The switch (this browser only): on unless the ?debug setting turned it off ('0'; an old '1' = on). */
export function suggestOn(): boolean {
  return prefGet(KEY) !== '0'; // storage blocked: the default, on
}

/** ?debug: one small button that switches the feature on / off (reloads – the page sets it up at start). */
export function installSuggestSwitch(debug: boolean) {
  if (!debug) return;
  const b = document.createElement('button');
  b.id = 'suggestSwitch';
  b.type = 'button';
  b.className = 'suggestswitch';
  b.textContent = t(suggestOn() ? 'suggest_ui_test_on' : 'suggest_ui_test_off');
  b.onclick = () => {
    const failed = (e: unknown) => problem('suggest', 'test setting not stored', e);
    if (suggestOn()) prefSet(KEY, '0', failed); else prefRemove(KEY, failed);
    location.reload();
  };
  document.body.append(b);
}

export interface SuggestHost {
  map: maplibregl.Map;
  engine: EngineClient;
  /** the map store root (cells/f2/10/…) – where the cells' suggest files are */
  cells: string;
  activity(): { activity: Activity; sac: number };
  setActivity(a: Activity, sac: number): void;
  /**
   * the chosen loop as a plan (round trip) with its activity; false = not taken (the replace question was cancelled).
   * [quiet]: the plan shown is the suggestion taken before, untouched – replaced without the question (the app's take)
   */
  plan(points: LatLon[], title: string, how: { activity: Activity; sac: number; quiet: boolean }): Promise<boolean>;
  /**
   * What makes the plan this plan now – its own changes and its activity, compared as text (the app's
   * SuggestHost.planMark): Esc after „Übernehmen“ brings the cards back only while it is as just after the take.
   */
  planMark?(): string;
  fitPadding(): maplibregl.PaddingOptions;
  /** before the wish opens: menus closed, the plan empty or kept (the caller decides) */
  closeMenus(): void;
  /** a loop appeared on the map or went (the eye follows it – it can hide the loop, owner 2026-11-20) */
  loopChanged?(): void;
  /** The page's three faces of waiting (waitfaces.ts): the search's pill and box. */
  faces?: WaitFaces;
  /** The middle of the free map (the box's centre). */
  waitAt?(): { x: number; y: number };
}
/** The suggestion's map drawings – what the eye hides while held (main.ts peek). */
export const SUGGEST_LAYERS = ['suggest-loop-casing', 'suggest-loop', 'suggest-start'] as const;

interface Pill { t: string; c: string }
/** h = „etwa h Stunden“, km = „etwa km km“, up = „etwa up m“ – 0 = „egal“ each; a search needs h or km (owner 2026-12-13) */
interface Wish { activity: Activity; sac: number; h: number; km: number; up: number; ziel: Set<string>; at: LatLon; name?: string }
interface Card { id: number; name: string; badge: string | null; loopKm: number | null; km: number; hours: number; ascent: number;
  line: string; pills: Pill[]; coords: LatLon[] }
interface Answer { cards?: Card[]; notes?: string[]; mapUpdating?: boolean; hours?: [number, number]; ascent?: [number, number]; error?: string }

const ZIEL = ['gipfel', 'wasser', 'aussicht', 'einkehr', 'kultur'] as const;
/** the chips' words (literal keys: gen-strings takes only the keys written out) */
const ZIEL_TEXT: Record<(typeof ZIEL)[number], string> = { gipfel: 'suggest_ziel_gipfel', wasser: 'suggest_ziel_wasser',
  aussicht: 'suggest_ziel_aussicht', einkehr: 'suggest_ziel_einkehr', kultur: 'suggest_ziel_kultur' };
/**
 * The values' scales (the shared core's SuggestAbout – only the steps here, WebSuggestTest compares them; the span the
 * search uses around a value is the engine's, WebSuggest → SuggestAbout, as in the app): „egal“ (0) at the bottom of
 * each; time ½–8 h in ½ h, the first + „etwa 2 h“; length on foot 2–30 km in 1 km, the first + 8 km, on wheels 5–120 km in
 * 5 km, the first + 35 km (MTB / E-MTB 25 km); ascent 50–1500 m in 50 m.
 */
export const H_MIN = 0.5, H_MAX = 8, H_STEP = 0.5, UP_MAX = 1500, UP_STEP = 50, HOURS_START = 2;
/** Holding − / +: the first repeat after this long, then one step this often (the app's HOLD_FIRST_MS / HOLD_EVERY_MS). */
const HOLD_FIRST_MS = 400, HOLD_EVERY_MS = 120;
const isHike = (a: Activity) => a === 'HIKE';
/** The usual length, the first + on „egal“ (SuggestAbout.kmStart). */
export const kmStart = (a: Activity) => isHike(a) ? 8 : a === 'MTB' || a === 'EMTB' ? 25 : 35;
export const kmStep = (a: Activity) => isHike(a) ? 1 : 5;
export const kmMin = (a: Activity) => isHike(a) ? 2 : 5;
export const kmMax = (a: Activity) => isHike(a) ? 30 : 120;
/** One tap on a scale that starts at „egal“ (0): the first + jumps to [start], the first − one step below it, at [least] − rests (SuggestAbout.step). */
const step = (v: number, dir: number, start: number, by: number, least: number, most: number) =>
  v <= 0 ? (dir > 0 ? start : Math.max(least, start - by)) : v + dir * by < least ? least : Math.min(most, v + dir * by);
/** The ascent's „möglichst eben“ (SuggestAbout.FLAT): the first + on „egal“ goes here, the next to 50 m, − back to „egal“ (rests there); the engine limits the rest. */
export const FLAT = -1;
export const stepHours = (v: number, dir: number) => step(v, dir, HOURS_START, H_STEP, H_MIN, H_MAX);
export const stepKm = (v: number, dir: number, a: Activity) => step(v, dir, kmStart(a), kmStep(a), kmMin(a), kmMax(a));
export const stepAscent = (v: number, dir: number) =>
  v === 0 ? (dir > 0 ? FLAT : 0) : v < 0 ? (dir > 0 ? UP_STEP : 0) : v + dir * UP_STEP < UP_STEP ? FLAT : Math.min(UP_MAX, v + dir * UP_STEP);
/** The wished length when the activity changes: kept on the same scale (bike → MTB), else what is usual there (SuggestAbout.kmFor). */
export const kmFor = (km: number, from: Activity, to: Activity) => km <= 0 || isHike(from) === isHike(to) ? km : kmStart(to);
/** Enough for a search: a time or a length (SuggestAbout.valid – owner: „Länge oder Zeit festlegen“). */
export const sizeValid = (h: number, km: number) => h > 0 || km > 0;

const hm = (h: number) => `${Math.floor(h)}:${String(Math.round((h % 1) * 60) % 60).padStart(2, '0')}`;
const hText = (h: number) => (h % 1 === 0 ? String(h) : number(h, 1));

export function setupSuggest(host: SuggestHost) {
  const { map } = host;
  let panel: HTMLElement | null = null;
  let stripSize: ResizeObserver | null = null;
  let wish: Wish | null = null;
  let cards: Card[] = [];
  let chosen = -1;
  let run = 0;
  /** what the panel shows: the wish, the search's wait, the cards (or the failed line) – Esc's step back (back()) */
  let shows: 'wish' | 'wait' | 'cards' | null = null;
  /** the cards of the last „Übernehmen“ with the plan's mark just after it (the app's SuggestSlice kept) */
  let kept: { cards: Card[]; chosen: number; notes: string[]; wish: Wish; mark: string } | null = null;
  /** the cards came back over the taken plan: its mark – they close once the plan changes (planChanged) */
  let over: string | null = null;
  let notes: string[] = [];
  /** the planner's activities with their plain labels (the app's Activity.label – no icons, owner 2026-11-17) */
  let rows: ActivityRow[] = [];
  host.engine.call('activities').then((x) => { rows = JSON.parse(x) as ActivityRow[]; }).catch((e) => problem('suggest', 'activity names not loaded', e));

  function ensureLayer() {
    if (map.getSource('suggest-loop')) return;
    map.addSource('suggest-loop', { type: 'geojson', data: empty() });
    map.addLayer({ id: 'suggest-loop-casing', type: 'line', source: 'suggest-loop', filter: ['==', '$type', 'LineString'],
      layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': '#ffffff', 'line-width': 8 } });
    map.addLayer({ id: 'suggest-loop', type: 'line', source: 'suggest-loop', filter: ['==', '$type', 'LineString'],
      layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': '#335A85', 'line-width': 5 } });
    map.addLayer({ id: 'suggest-start', type: 'circle', source: 'suggest-loop', filter: ['==', '$type', 'Point'],
      paint: { 'circle-radius': 7, 'circle-color': '#245F46', 'circle-stroke-color': '#ffffff', 'circle-stroke-width': 3 } });
  }
  function drawMap(fit: boolean) {
    try {
      ensureLayer();
      const c = cards[chosen];
      const feats: GeoJSON.Feature[] = [];
      if (wish) feats.push({ type: 'Feature', properties: {}, geometry: { type: 'Point', coordinates: [wish.at[1], wish.at[0]] } });
      if (c) feats.push({ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: c.coords.map(([la, lo]) => [lo, la]) } });
      (map.getSource('suggest-loop') as GeoJSONSource).setData({ type: 'FeatureCollection', features: feats });
      if (fit && c && c.coords.length) {
        const lo = c.coords.map((p) => p[1]), la = c.coords.map((p) => p[0]);
        map.fitBounds([[Math.min(...lo), Math.min(...la)], [Math.max(...lo), Math.max(...la)]], { padding: padding(), maxZoom: 15, duration: 300 });
      }
    } catch (e) { problem('suggest', 'loop not drawn', e); }
    host.loopChanged?.();
  }

  /** The planner's fit padding, its bottom clear of the cards' strip (the loop above it, never under it). */
  function padding(): maplibregl.PaddingOptions {
    const p = { ...host.fitPadding() };
    const stage = map.getContainer().parentElement?.getBoundingClientRect();
    if (panel?.id === 'suggestStrip' && stage) {
      const r = panel.getBoundingClientRect();
      // at least 120 px of map stay between the paddings, or fitBounds does not move at all
      const room = Math.max(0, stage.height - (p.top ?? 0) - 120);
      p.bottom = Math.min(Math.max(p.bottom ?? 0, stage.bottom - r.top + 24), room);
    }
    return p;
  }

  /** The panel (in the sheet) or the strip (over the map) goes; the sheet is the plan again. */
  function unmount() {
    panel?.remove(); panel = null;
    document.getElementById('sheet')?.classList.remove('suggest');
    document.body.classList.remove('suggest-strip');
    stripSize?.disconnect(); stripSize = null;
  }

  /** The search's wait: the map takes no press; the faces bring the pill, then the box (Cancel = close). */
  const box = new SuggestWaitBox(() => map.getContainer(), () => host.waitAt?.() ?? { x: innerWidth / 2, y: innerHeight / 2 });
  function waiting(mine: number) {
    box.begin();
    host.faces?.start('suggest', {
      text: () => t('wait_title_suggest'),
      box: () => { if (mine === run) box.open(t('wait_title_suggest'), t('common_cancel'), () => close()); },
      boxShown: () => box.shown,
    });
  }
  function waited() { host.faces?.stop('suggest'); box.end(); }

  function close() {
    run++;
    waited();
    unmount();
    shows = null; kept = null; over = null;
    cards = []; chosen = -1; notes = [];
    (map.getSource('suggest-loop') as GeoJSONSource | undefined)?.setData(empty());
    host.loopChanged?.();
  }

  function mount(html: string): HTMLElement {
    const sheet = document.getElementById('sheet')!;
    unmount();
    const p = document.createElement('div');
    p.id = 'suggestPanel';
    p.innerHTML = html;
    const handle = document.getElementById('handle');
    if (handle?.parentElement === sheet) handle.after(p); else sheet.prepend(p); // under the sheet's grab handle
    sheet.classList.add('suggest');
    panel = p;
    return p;
  }

  const activityLabel = (a: Activity, sac: number) => {
    const row = rows.find((r) => r.key === a);
    return `${row?.label ?? a}${isHike(a) ? ' · T' + sac : ''}`;
  };
  const hoursText = (h: number) => h <= 0 ? t('suggest_ui_ascent_any') : t('suggest_ui_about_hours', hText(h));
  const kmText = (km: number) => km <= 0 ? t('suggest_ui_ascent_any') : t('suggest_ui_about_km', String(Math.round(km)));
  const upText = (up: number) => up < 0 ? t('suggest_ui_ascent_flat') : up === 0 ? t('suggest_ui_ascent_any') : t('suggest_ui_about_ascent', up);

  /** One value with − / + (owner 2026-12-13, variant A, 48 px buttons): a tap steps once, holding steps on. */
  const stepper = (id: string, less: string, more: string) =>
    `<div class="sgstep" id="${id}"><button type="button" class="sgpm" data-d="-1" aria-label="${esc(less)}">−</button>
      <output class="sgval" id="${id}Val" aria-live="polite"></output>
      <button type="button" class="sgpm" data-d="1" aria-label="${esc(more)}">+</button></div>`;

  function openWish(at: LatLon, name?: string) {
    host.closeMenus();
    const cur = host.activity();
    const keep = wish && wish.at[0] === at[0] && wish.at[1] === at[1] ? wish : null;
    // time, length and ascent all „egal“ at first (owner 2026-12-13); OK asks for a length or a time
    wish = keep ?? { activity: cur.activity, sac: cur.sac, h: 0, km: 0, up: 0, ziel: new Set(), at, name };
    const w = wish;
    const acts = rows.length ? rows : [{ key: w.activity, label: w.activity, line: '', chip: '' } as ActivityRow];
    const p = mount(`<div class="sghead"><b>${esc(t('suggest_ui_from_here'))}</b></div>
      <div class="sgrow"><span class="sglbl">${esc(t('suggest_ui_activity'))}</span><span class="sgfield">
        <select id="sgActivity" class="sgselect">${acts.map((r) => `<option value="${r.key}"${r.key === w.activity ? ' selected' : ''}>${esc(r.label)}</option>`).join('')}</select>
        <select id="sgSac" class="sgselect"${isHike(w.activity) ? '' : ' hidden'}>${[1, 2, 3, 4, 5].map((s) => `<option value="${s}"${s === w.sac ? ' selected' : ''}>T${s}</option>`).join('')}</select></span></div>
      <div class="sgrow"><span class="sglbl">${esc(t('suggest_ui_time'))}</span>${stepper('sgTime', t('suggest_ui_time_less'), t('suggest_ui_time_more'))}</div>
      <div class="sgrow"><span class="sglbl">${esc(t('suggest_ui_length'))}</span>${stepper('sgKm', t('suggest_ui_length_less'), t('suggest_ui_length_more'))}</div>
      <div class="sgmissing" id="sgMissing" role="status" aria-live="polite" hidden>⚠ ${esc(t('suggest_ui_size_missing'))}</div>
      <div class="sgrow"><span class="sglbl">${esc(t('suggest_ui_ascent'))}</span>${stepper('sgUp', t('suggest_ui_up_less'), t('suggest_ui_up_more'))}</div>
      <div class="sgrow top"><span class="sglbl">${esc(t('suggest_ui_prefs'))}</span><span class="sgchips">${ZIEL.map((z) =>
        `<button type="button" class="sgz${w.ziel.has(z) ? ' on' : ''}" data-z="${z}" aria-pressed="${w.ziel.has(z)}">${esc(t(ZIEL_TEXT[z]))}</button>`).join('')}</span></div>
      <div class="sgfoot"><button type="button" class="sgtext" id="sgCancel">${esc(t('common_cancel'))}</button>
        <button type="button" class="sgok" id="sgOk">${esc(t('common_ok'))}</button></div>`);
    shows = 'wish';
    const q = <T extends HTMLElement>(s: string) => p.querySelector<T>(s)!;
    const redraw: (() => void)[] = [];
    /** OK without a time or a length marks both rows red and says so (no search); a value set clears it (the app's sizeMissing). */
    const missing = (on: boolean) => {
      q<HTMLDivElement>('#sgMissing').hidden = !on;
      for (const id of ['sgTime', 'sgKm']) q<HTMLDivElement>('#' + id).classList.toggle('missing', on);
    };
    const wire = (id: string, get: () => number, set: (v: number) => void, step: (v: number, dir: number) => number, label: () => string) => {
      const box = q<HTMLDivElement>('#' + id), val = q<HTMLOutputElement>('#' + id + 'Val');
      const [less, more] = [...box.querySelectorAll<HTMLButtonElement>('.sgpm')];
      const held = new Map<HTMLButtonElement, boolean>();
      const stops = new Map<HTMLButtonElement, () => void>();
      const show = () => {
        val.textContent = label();
        for (const [b, dir] of [[less, -1], [more, 1]] as const) {
          b.disabled = step(get(), dir) === get();
          // held to the scale's end: the button rests under the finger and no click follows – the next tap is a tap again
          if (b.disabled) { stops.get(b)?.(); held.set(b, false); }
        }
      };
      for (const b of [less, more]) {
        const dir = Number(b.dataset.d);
        const go = () => { const v = step(get(), dir); if (v === get()) { stop(); return; } set(v); redraw.forEach((f) => f()); };
        // a tap steps on its click; a hold steps on after HOLD_FIRST_MS – its release is then no extra tap
        let first = 0, every = 0;
        const stop = () => { clearTimeout(first); clearInterval(every); first = every = 0; };
        stops.set(b, stop);
        b.addEventListener('pointerdown', (e) => {
          if (e.button !== 0) return;
          stop(); held.set(b, false);
          first = window.setTimeout(() => { held.set(b, true); go(); every = window.setInterval(go, HOLD_EVERY_MS); }, HOLD_FIRST_MS);
        });
        for (const ev of ['pointerup', 'pointerleave', 'pointercancel', 'blur'] as const) b.addEventListener(ev, stop);
        b.addEventListener('contextmenu', (e) => e.preventDefault()); // a long touch is a hold, no menu
        b.onclick = () => { if (held.get(b)) { held.set(b, false); return; } go(); };
      }
      redraw.push(show);
      show();
    };
    // time and length exclude each other: setting one makes the other „egal“, quietly (the app's SuggestWish.stepHours / stepKm)
    wire('sgTime', () => w.h, (v) => { w.h = v; if (v > 0) { w.km = 0; missing(false); } }, stepHours, () => hoursText(w.h));
    wire('sgKm', () => w.km, (v) => { w.km = v; if (v > 0) { w.h = 0; missing(false); } }, (v, d) => stepKm(v, d, w.activity), () => kmText(w.km));
    wire('sgUp', () => w.up, (v) => { w.up = v; }, stepAscent, () => upText(w.up));
    q<HTMLSelectElement>('#sgActivity').onchange = (e) => {
      const to = (e.target as HTMLSelectElement).value as Activity;
      w.km = kmFor(w.km, w.activity, to); // on foot ↔ on wheels: the usual length of the other scale
      w.activity = to;
      q<HTMLSelectElement>('#sgSac').hidden = !isHike(w.activity);
      redraw.forEach((f) => f());
    };
    q<HTMLSelectElement>('#sgSac').onchange = (e) => { w.sac = Number((e.target as HTMLSelectElement).value); };
    p.querySelectorAll<HTMLButtonElement>('.sgz').forEach((b) => b.onclick = () => {
      const z = b.dataset.z!;
      if (w.ziel.has(z)) w.ziel.delete(z); else w.ziel.add(z);
      b.classList.toggle('on', w.ziel.has(z)); b.setAttribute('aria-pressed', String(w.ziel.has(z)));
    });
    q<HTMLButtonElement>('#sgCancel').onclick = () => { close(); wish = null; };
    q<HTMLButtonElement>('#sgOk').onclick = () => {
      if (!sizeValid(w.h, w.km)) { missing(true); console.info('[Problems] TRACE suggest: OK without time or length: the sheet asks for one'); return; }
      void find();
    };
    drawMap(false);
  }

  /** „Wandern · T2 · etwa 2 h · ↑ etwa 400 m“ – the time or the length; „egal“ says nothing (the app's wishSummary). */
  const summary = () => wish ? [activityLabel(wish.activity, wish.sac), wish.km > 0 ? kmText(wish.km) : wish.h > 0 ? hoursText(wish.h) : null,
    wish.up !== 0 ? '↑ ' + upText(wish.up) : null].filter((x) => x != null).join(' · ') : '';

  async function find() {
    if (!wish) return;
    const w = wish;
    const mine = ++run;
    // the wait (the three faces, Chriss 2026-11-29 – the app's SuggestWaitWindow): the pill „Rundtouren werden gesucht“ after
    // 0.4 s, the box with Cancel from 5 s; the panel keeps the wish's summary – no spinner line of its own any more
    const p = mount(`<div class="sgsum muted small">${esc(summary())}</div>
      <div class="sgfoot"><button type="button" class="sgtext" id="sgCancel">${esc(t('common_cancel'))}</button></div>`);
    p.querySelector<HTMLButtonElement>('#sgCancel')!.onclick = () => { close(); };
    shows = 'wait';
    waiting(mine);
    const body = {
      // one value each; the engine makes the span around it (WebSuggest → SuggestAbout, the app's rule) – 0 = „egal“
      lat: w.at[0], lon: w.at[1], activity: w.activity, sac: w.sac, hours: w.h, km: w.km, ascent: w.up,
      ziel: ZIEL.filter((z) => w.ziel.has(z)),
    };
    let r: Answer;
    try {
      r = JSON.parse(await host.engine.suggest(body, host.cells, (pr) => {
        if (mine !== run || pr.phase !== 'download') return;
        if (pr.bytes > 0) box.progress(pr.done / pr.bytes, t('suggest_ui_loading_routing'));
      }));
    } catch (e) { problem('suggest', 'suggestions failed', e); r = { error: String(e) }; }
    if (mine !== run) return; // cancelled or a newer wish
    waited();
    if (r.error) { showError(); return; }
    cards = r.cards ?? [];
    notes = r.notes ?? [];
    chosen = cards.length ? 0 : -1;
    showCards(r);
    drawMap(true);
  }

  function showError() {
    const p = mount(`<div class="sghead"><b>${esc(t('suggest_ui_from_here'))}</b>
        <button type="button" class="iconbtn" id="sgClose" aria-label="${esc(t('common_close'))}">✕</button></div>
      <div class="sgnote">${esc(t('suggest_ui_failed'))}</div>
      <div class="sgfoot"><button type="button" class="sgtext" id="sgChange">${esc(t('suggest_ui_change'))}</button></div>`);
    shows = 'cards';
    p.querySelector<HTMLButtonElement>('#sgClose')!.onclick = () => close();
    p.querySelector<HTMLButtonElement>('#sgChange')!.onclick = () => wish && openWish(wish.at, wish.name);
  }

  /**
   * The cards (sketch 8): one row along the bottom of the map area – a small head „3 Rundtouren · Wunsch ändern · ✕“,
   * the cards side by side (scroll-snap), dots on a phone. Clicking a card, the arrow keys, or – where one card is in
   * front at a time (a phone) – swiping to it chooses it: its loop alone on the map, the camera above the strip.
   */
  function showCards(r: Answer) {
    unmount();
    shows = 'cards';
    const p = document.createElement('section');
    p.id = 'suggestStrip';
    p.setAttribute('aria-label', tp('suggest_ui_count', cards.length, cards.length));
    p.innerHTML = `<div class="sghead"><b>${esc(tp('suggest_ui_count', cards.length, cards.length))}</b>
        <span class="sgsum">${esc(summary())}</span><span class="sgsp"></span>
        <button type="button" class="sgtext" id="sgChange">${esc(t('suggest_ui_change'))}</button>
        <button type="button" class="iconbtn" id="sgClose" aria-label="${esc(t('common_close'))}">✕</button></div>
      ${(r.notes ?? []).map((n) => `<div class="sgnote">${esc(n)}</div>`).join('')}
      <div class="sgrowbox"><div class="sgcards" role="list"></div>
        <button type="button" class="sgnav" data-d="-1" aria-label="${esc(t('web_suggest_prev'))}" hidden>‹</button>
        <button type="button" class="sgnav" data-d="1" aria-label="${esc(t('web_suggest_next'))}" hidden>›</button></div>
      <div class="sgdots" aria-hidden="true">${cards.length > 1 ? cards.map(() => '<i></i>').join('') : ''}</div>`;
    map.getContainer().parentElement!.append(p);
    document.body.classList.add('suggest-strip');
    panel = p;
    // its height for the map's credits above it (--strip-h)
    stripSize = new ResizeObserver(() => document.body.style.setProperty('--strip-h', `${p.offsetHeight}px`));
    stripSize.observe(p);
    p.querySelector<HTMLButtonElement>('#sgClose')!.onclick = () => close();
    p.querySelector<HTMLButtonElement>('#sgChange')!.onclick = () => wish && openWish(wish.at, wish.name);
    const row = p.querySelector<HTMLDivElement>('.sgcards')!;
    const dots = [...p.querySelectorAll<HTMLElement>('.sgdots i')];
    const els: HTMLDivElement[] = [];
    const more = expander(() => els, { more: t('suggest_ui_more_mark'), less: t('suggest_ui_less'), moreLabel: t('suggest_ui_more') });
    const mark = () => {
      els.forEach((el, k) => { el.classList.toggle('on', k === chosen); el.setAttribute('aria-current', String(k === chosen)); });
      dots.forEach((el, k) => el.classList.toggle('on', k === chosen));
    };
    /** one card in front at a time (a phone): the row's scroll position is the choice */
    const oneAtATime = () => els.length > 0 && els[0].offsetWidth > row.clientWidth / 2;
    const front = (i: number, smooth = true) => {
      const el = els[i];
      if (!el) return;
      const pad = parseFloat(getComputedStyle(row).paddingLeft) || 0;
      const left = el.offsetLeft - els[0].offsetLeft, right = left + el.offsetWidth + 2 * pad;
      // wide: only when the card is not wholly in view; a phone: always to the front
      if (oneAtATime() || left < row.scrollLeft || right > row.scrollLeft + row.clientWidth)
        row.scrollTo({ left, behavior: smooth ? 'smooth' : 'auto' });
    };
    const pick = (i: number, scroll = true) => {
      if (i < 0 || i >= cards.length) return;
      if (scroll) front(i);
      if (chosen === i) return;
      chosen = i;
      if (more.open >= 0) more.set(-1); // another choice closes the open text
      mark();
      drawMap(true);
    };
    cards.forEach((c, i) => {
      const d = document.createElement('div');
      d.className = 'sgcard';
      d.setAttribute('role', 'listitem');
      d.tabIndex = 0;
      d.innerHTML = `<div class="sgtop"><span class="sgbadge ${c.badge ? 'signed' : 'own'}">${esc(c.badge ? t('suggest_ui_badge_signed', c.badge) : t('suggest_ui_badge_own'))}</span>
          <button type="button" class="sgtake">${esc(t('suggest_ui_take'))}</button></div>
        <div class="sgbody"><div class="sgname">${esc(c.name)}</div>
        <div class="sgstats">${esc(`${number(c.km, 1)} km · ${hm(c.hours)} h · ↑ ${c.ascent} m`)}${c.loopKm != null
          ? ` <span class="sgfrom">· ${esc(t('suggest_ui_on_loop', number(c.loopKm, 1)))}</span>` : ''}</div>
        <div class="sgline"><span class="sglt">${esc(c.line ?? '')}</span><button type="button" class="sgmore" hidden></button></div></div>
        ${c.pills.length ? `<div class="sgpills">${c.pills.map((x) => `<span class="sgpill ${x.c}">${esc(x.t)}</span>`).join('')}</div>` : ''}`;
      d.onclick = () => pick(i);
      // the chosen card's text block with a cut line: open / close it (F-PLAN-29); otherwise the click chooses the card
      d.querySelector<HTMLElement>('.sgbody')!.onclick = (e) => {
        if (chosen !== i || !d.classList.contains('cut')) return;
        e.stopPropagation();
        more.toggle(i);
      };
      d.querySelector<HTMLButtonElement>('.sgmore')!.onclick = (e) => {
        e.stopPropagation();
        if (chosen !== i) pick(i);
        more.toggle(i);
      };
      d.querySelector<HTMLButtonElement>('.sgtake')!.onclick = (e) => { e.stopPropagation(); void take(c, e.currentTarget as HTMLButtonElement); };
      row.append(d);
      els.push(d);
    });
    row.onkeydown = (e) => {
      if (e.target instanceof HTMLButtonElement) return;
      const here = els.indexOf((e.target as HTMLElement).closest('.sgcard') as HTMLDivElement);
      const i = e.key === 'ArrowRight' ? chosen + 1 : e.key === 'ArrowLeft' ? chosen - 1 : e.key === 'Enter' || e.key === ' ' ? here : -1;
      if (i < 0 || i >= cards.length) return;
      e.preventDefault();
      pick(i);
      els[i].focus({ preventScroll: true });
    };
    // a mouse (Chriss 2026-12-13, „wie kann ich die Rundtouren scrollen?“): the wheel over the row goes sideways, and the
    // round ‹ › at its ends (wide screens, suggest.css) show while cards lie that way – a card's width a click
    const navs = [...p.querySelectorAll<HTMLButtonElement>('.sgnav')];
    const navNow = () => {
      const end = row.scrollWidth - row.clientWidth;
      navs[0].hidden = row.scrollLeft <= 2;
      navs[1].hidden = row.scrollLeft >= end - 2;
    };
    for (const b of navs) b.onclick = () => {
      const step = (els[0]?.offsetWidth ?? row.clientWidth / 3) + 8;
      row.scrollBy({ left: Number(b.dataset.d) * step, behavior: 'smooth' });
    };
    row.addEventListener('wheel', (e) => {
      if (e.ctrlKey || Math.abs(e.deltaX) >= Math.abs(e.deltaY) || row.scrollWidth <= row.clientWidth) return; // sideways already, or a zoom
      e.preventDefault();
      row.scrollBy({ left: e.deltaY, behavior: 'smooth' });
    }, { passive: false });
    row.addEventListener('scroll', navNow, { passive: true });
    new ResizeObserver(navNow).observe(row);
    requestAnimationFrame(navNow);
    // a swipe: where the row comes to rest is the card in front (only where one card is in front at a time)
    let rest = 0;
    row.addEventListener('scroll', () => {
      clearTimeout(rest);
      rest = window.setTimeout(() => {
        if (!oneAtATime()) return;
        const step = els.length > 1 ? els[1].offsetLeft - els[0].offsetLeft : 1;
        const atEnd = row.scrollLeft > 0 && row.scrollLeft >= row.scrollWidth - row.clientWidth - 2;
        pick(atEnd ? els.length - 1 : Math.round(row.scrollLeft / step), false);
      }, 90);
    }, { passive: true });
    mark();
    front(chosen, false);
    // which lines are cut is known after layout – and again when the cards change width
    requestAnimationFrame(() => more.measure());
    new ResizeObserver(() => more.measure()).observe(row);
  }

  /** „Im Plan öffnen“: the loop as a normal plan – the planner's plan-from-track path (TrackToPlan), closed as a round trip. */
  async function take(c: Card, btn: HTMLButtonElement) {
    if (!wish) return;
    const w = wish;
    btn.disabled = true; btn.classList.add('busy'); btn.textContent = t('suggest_ui_taking');
    const mine = ++run;
    let pts: LatLon[] | undefined;
    try {
      const r = JSON.parse(await host.engine.planFromTrack(c.coords, w.activity, w.sac)) as { points?: LatLon[]; error?: string };
      pts = r.points;
    } catch (e) { problem('suggest', 'loop not turned into a plan', e); }
    if (mine !== run) return;
    if (!pts || pts.length < 2) { btn.disabled = false; btn.classList.remove('busy'); btn.textContent = t('suggest_ui_failed'); return; }
    // a round trip: it ends where it starts (the planner's round-trip toggle closes it the same way)
    const [a, b] = [pts[0], pts[pts.length - 1]];
    if (a[0] !== b[0] || a[1] !== b[1]) pts = [...pts, a];
    const k = { cards, chosen: Math.max(0, cards.indexOf(c)), notes, wish: w };
    // the cards came back over the suggestion taken before and it is untouched: this one replaces it without the question
    // (donald on plan-test 2026-12-13: „Plan speichern?“ came there, and its Abbrechen lost the cards)
    const quiet = over != null && !!host.planMark && host.planMark() === over;
    // the cards and the wish stay until the plan is taken – the question's Abbrechen keeps them (the plan's change
    // meanwhile closes nothing: [taking])
    taking = true;
    let taken = false;
    try { taken = await host.plan(pts, c.name, { activity: w.activity, sac: w.sac, quiet }); }
    finally { taking = false; }
    if (!taken) {
      if (mine === run) { btn.disabled = false; btn.classList.remove('busy'); btn.textContent = t('suggest_ui_take'); }
      return;
    }
    if (mine === run) close();
    if (wish === w) wish = null;
    // Esc in the plan brings these cards back while the plan is the one taken (owner 2026-12-13)
    if (host.planMark) kept = { ...k, mark: host.planMark() };
  }
  /** „Im Plan öffnen“ is setting the plan: its own change closes nothing ([planChanged]). */
  let taking = false;

  /**
   * Esc (owner Chriss 2026-12-13, „Zurück geht immer genau einen Schritt zurück“ – the app's Back, SuggestSlice.back):
   * on the cards (or the failed line) = „Wunsch ändern“, the wish with the values searched for; in the wish = all closes;
   * the search's wait takes no Esc (Cancel is its way out); in the plan just after „Übernehmen“, while the plan is the one
   * taken = the same cards again, no new search. true = Esc was used here.
   */
  function back(): boolean {
    if (shows === 'wish') { close(); wish = null; return true; }
    if (shows === 'wait') return true;
    if (shows === 'cards' && wish) { openWish(wish.at, wish.name); return true; }
    if (shows === 'cards') { close(); return true; }
    if (!kept || !host.planMark || kept.mark !== host.planMark()) return false;
    const k = kept;
    kept = null;
    wish = k.wish; cards = k.cards; notes = k.notes; chosen = k.chosen;
    showCards({ notes });
    over = k.mark;
    drawMap(true);
    console.info(`[Problems] TRACE suggest: Esc in the plan: the ${cards.length} cards again, no new search`);
    return true;
  }

  /** The plan changed (main.ts setPoints): a plan begun meanwhile gives the sheet back; over the taken plan only a change of it. */
  function planChanged(planned: boolean) {
    if (!panel || taking) return;
    if (over != null ? !host.planMark || host.planMark() !== over : planned) close();
  }

  /** „Rundtour ab hier“ – one row, the last of the route group wherever „Als Start“ is offered (owner 2026-11-26). */
  function menuRow(at: LatLon, name?: string): MenuItem {
    return { icon: 'loop', label: t('suggest_ui_from_here'), key: 'ROUND_TRIP_HERE', group: 'LOOP' /* its own thin line (owner 2026-11-27, MenuGroups.Group.LOOP) */, act: () => openWish([Number(at[0].toFixed(6)), Number(at[1].toFixed(6))], name) };
  }

  /** [items] with the row put right after row [afterIndex] (the last route row – owner 2026-11-26); unchanged when that row is not there. */
  function withRow(items: MenuItem[], afterIndex: number, at: LatLon, name?: string): MenuItem[] {
    if (afterIndex < 0 || afterIndex >= items.length) return items;
    return [...items.slice(0, afterIndex + 1), menuRow(at, name), ...items.slice(afterIndex + 1)];
  }

  return { menuRow, withRow, close, back, planChanged, active: () => panel != null, openWish, loopShown: () => !!cards[chosen] };
}

export type SuggestUi = ReturnType<typeof setupSuggest>;
