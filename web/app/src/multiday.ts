// Multi-day tours in the planner (docs/design/multi-day-tours.md, stages 2 + 3; owner 2026-11-17, sketches round 2 + 3):
// the guide panel (☰ → Mehrtagestour planen: 1 · Route, 2 · Tage), the days box, the overview in the plan sheet, the
// day-end symbols on the map (grey dashed moon = night not decided, blue moon = Übernachtung, green bed = Hotel), the
// night menus and the hotel dialog. Every rule is the engine's (WebDays.kt → the app's shared PlanDays); this file only
// shows what the engine says and hands each change to the page as one undo step (host.apply).
import { floatDialog } from './floatcard';
import { metres } from './geo';
import { esc } from './html';
import { onlineCredit } from './onlinecredit';
import * as maplibregl from 'maplibre-gl';
import { encPoints as enc, type EngineClient } from './engine/client';
import type { Activity, Hit, PlanResult } from './engine/types';
import type { MenuItem } from './menus';
import { icon } from './icons';
import { t, tp, locale, whole } from './i18n';
import { tourText, type Tour } from './tourtext';
import { lineOf, wayLength } from './profile';
import './multiday.css';

type LatLon = [number, number];

/** A rule's answer (WebDays.rule): the whole plan, one undo step. */
export interface DayPlan {
  points: LatLon[]; pinned: number[]; names: Record<string, string>; tour: Tour | null;
  /** R1 with no grey proposal left: N + 1 (said in one line). */
  dayAdded: boolean;
  /** The plan point the rule was about (a new night), −1 = none. */
  index: number;
}

type EndKind = 'PROPOSAL' | 'OVERNIGHT' | 'HOTEL';
/** WebDays' DayTable.Cells: km · Σ km · ↑ m · time with units; the exceeded values of a day over its limits. */
interface Cells { km: string; sum: string | null; up: string; time: string; overTime: boolean; overAscent: boolean }
/** WebDays.view. */
interface DaysView {
  routed: boolean; days: number; canRemove: boolean; suggested: number | null; suggestedText: string | null; countText: string;
  totals: string; perDay: string; limits: string | null; totalM: number;
  /** The trip's time and ascent as shown: the sums of the shown days (My routes' row). */
  tripTimeS?: number; tripUpM?: number;
  /** The head „Gesamte Reise“ from the same line as the days and „Gesamt“ (captain 2026-12-05: one number). */
  whole?: string;
  rows: { n: number; day: string; places: string | null; stats: string; fromM: number; toM: number; kind: EndKind | null; plan: number | null; over: boolean;
    /** The day table's cells (the shared DayTable, owner 2026-11-27). */
    cells: Cells; overLine: string | null; km: string; up: string; down: string; time: string;
    /** The plan points of this day (the open day's list). */
    points: number[] }[];
  total: Cells; totalLabel: string;
  ends: { night: number; kind: EndKind; lat: number; lon: number; plan: number | null; alongM: number; name: string }[];
}

export interface DaysHost {
  /** The trip's days are worked out for the shown route (main.ts keeps the saved row's sums of them). */
  daysShown?(): void;
  map: maplibregl.Map;
  engine: EngineClient;
  points(): LatLon[];
  pinned(): number[];
  namesText(): string;
  activity(): Activity;
  sac(): number;
  /** What makes the route's times: activity, T level, pace, marked trails – one string (a change re-splits the days). */
  profile(): string;
  title(): string | null;
  setTitle(title: string | null): void;
  tour(): Tour | null;
  /** The shown plan when it is routed for the points as they are now (else null). */
  routedPlan(): PlanResult | null;
  /** A leg without a route: „Erneut versuchen“ (legs not worked out, tried by itself once) – or „Berechnen“ after a stop. */
  gapAction(): { label: string; run: () => void; text?: string } | null;
  /** The activity's name as the picker shows it („Fahrrad“). */
  activityLabel(): string;
  /** One undo step: the plan a rule made. */
  apply(p: DayPlan): Promise<void>;
  status(text: string, kind?: 'info' | 'error'): void;
  pickGpx(): void;
  openSaved(): void;
  clearRoute(): void;
  suggestName(): Promise<string>;
  searchAreas(): Promise<void>;
  markRange(r: [number, number] | null): void;
  /** The map shows the whole route again (a shown day let go). */
  fitAll?(): void;
  fitPadding(): maplibregl.PaddingOptions;
  openMenu(at: maplibregl.LngLat, items: MenuItem[], head: string): void;
  /** „Als Stopp“ at a spot on the route – the page's normal add. */
  addPoint(at: maplibregl.LngLat): void;
  /** The plan's save state for the panel's head: never saved / saved / changed since; Save possible. */
  saveState(): { everSaved: boolean; unsaved: boolean; canSave: boolean };
  /** The header's Save (the same path, its name dialog the first time). */
  save(): void;
  /** „672,4 km · 35 h 05 · ↑ 1.808 m · ↓ 1.321 m“ of the whole plan, or null without a route. */
  wholeTrip(): string | null;
  /** The sheet's small profile: only the range [r] metres (an open day), or the whole route (null). */
  dayProfile(r: [number, number] | null): void;
}

const clean = (s: string | null | undefined) => (s ?? '').replace(/[\t\n]/g, ' ').trim();

/** A day end's symbol (owner 2026-11-17, round 3 A): grey dashed moon, blue moon, green bed. */
export function endSymbol(kind: EndKind, size = 26): string {
  const cls = kind === 'PROPOSAL' ? 'grey' : kind === 'OVERNIGHT' ? 'blue' : 'green';
  return `<span class="daysym ${cls}" style="width:${size}px;height:${size}px">${icon(kind === 'HOTEL' ? 'bed' : 'moon', Math.round(size * 0.62))}</span>`;
}

/**
 * A night's marker on the map (owner 2026-11-26, „Variante 1 · Tag N“): a pill with the symbol and „Tag N“ (N = the day
 * that ends there) – undecided = an opaque white pill with a dark moon outline (the light-grey dashed circle was barely
 * visible), Übernachtung = blue with a white moon, Hotel = green with a white bed. [day] null = not worked out yet: the
 * symbol alone (nightTitles sets the day once the view is there).
 */
export function endPill(kind: EndKind, day: number | null): string {
  const cls = kind === 'PROPOSAL' ? 'open' : kind === 'OVERNIGHT' ? 'blue' : 'green';
  return `<span class="daypill ${cls}">${icon(kind === 'HOTEL' ? 'bed' : 'moon', 15)}<span class="daytxt">${day ? esc(t('multiday_day_n', day)) : ''}</span></span>`;
}

export class MultiDay {
  /** The guide panel is open (☰ → Mehrtagestour planen) – step 1 until „Weiter: Tage festlegen“. */
  guideOpen = false;
  /** „Gespeicherte Route öffnen“ under „Noch etwas anhängen“: the next saved route opened is appended. */
  private appendSaved = false;
  private view: DaysView | null = null;
  /** The shown trip's sums of its shown days (My routes' row, planstats.ts), or null: no trip, or its days not worked out for the shown route. */
  tripNumbers(): { timeS: number; upM: number } | null {
    const v = this.view;
    if (!v?.routed || this.viewPlan !== this.h.routedPlan() || !(Number(v.tripTimeS) > 0)) return null;
    return { timeS: v.tripTimeS!, upM: v.tripUpM ?? 0 };
  }
  /** The routed plan [view] was worked out for: the head takes the view's „whole“ only for that plan (never a stale one). */
  private viewPlan: unknown = null;
  private viewFor = '';
  private viewAsk = 0;
  private proposals: maplibregl.Marker[] = [];
  /** The day row picked: that day highlighted on the map and in the profiles. */
  private selected: number | null = null;
  /** The selected day is open for editing (the day view), not only shown on the map (owner 2026-11-29: tap shows, pencil opens). */
  private opened = false;
  private box: HTMLElement;
  private guide: HTMLElement;
  /** The panel's head with a tour (owner's sketch 2026-11-27): title + Speichern, the save state, „Gesamte Reise“. */
  private head0: HTMLElement;
  /** „Höhenprofil · gesamte Reise“ / „Höhenprofil · Tag N“ over the sheet's profile. */
  private profTitle: HTMLElement;

  constructor(private h: DaysHost, private sheet: HTMLElement) {
    this.box = document.createElement('div');
    this.box.id = 'tourOverview'; this.box.className = 'touroverview'; this.box.hidden = true;
    (sheet.querySelector('#savedLine') ?? sheet.firstElementChild)!.after(this.box);
    this.head0 = document.createElement('div');
    this.head0.id = 'tourHead'; this.head0.className = 'tourhead'; this.head0.hidden = true;
    (sheet.querySelector('.sheethead') ?? this.box).before(this.head0);
    this.profTitle = document.createElement('div');
    this.profTitle.id = 'profTitle'; this.profTitle.className = 'proftitle'; this.profTitle.hidden = true;
    sheet.querySelector('#profile')?.before(this.profTitle);
    this.guide = document.createElement('div');
    this.guide.id = 'tourGuide'; this.guide.className = 'tourguide'; this.guide.hidden = true;
    (sheet.querySelector('#handle') ?? sheet.firstElementChild)?.after(this.guide); // under the grab handle
    // the day borders in both profiles, again whenever a profile is drawn anew
    const watch = (el: Element | null) => { if (el) new MutationObserver(() => this.borders()).observe(el, { childList: true }); };
    watch(document.getElementById('profile'));
    watch(document.querySelector('#bigProfile .bpplot'));
    // the Points list is drawn anew on every plan change: an open day keeps only its rows
    const pts = document.getElementById('points');
    if (pts) new MutationObserver(() => this.pointsForDay()).observe(pts, { childList: true });
    (window as unknown as { __days: unknown }).__days = this; // for the browser tests
  }

  get isTour(): boolean { return !!this.h.tour(); }
  /** What a GPX track loaded now is for (gpximport.ts tourMode): the first route, or one to append. */
  gpxMode(): 'off' | 'first' | 'append' { return !this.guideOpen ? 'off' : this.h.points().length >= 2 ? 'append' : 'first'; }
  /** My routes opened a saved route: append it instead of opening it (once). */
  takeAppend(): boolean { const a = this.appendSaved && this.guideOpen && this.h.points().length >= 2; this.appendSaved = false; return a; }
  get lastView(): DaysView | null { return this.view; }
  /** The profile the shown days were worked out for (activity, T level, pace, marked trails); '' = none yet. */
  private profileSeen = '';

  // ---- engine calls ----

  private async rule(op: string, n = 0, lat = 0, lon = 0, text = '', tour: Tour | null = this.h.tour()): Promise<DayPlan | null> {
    const r = await this.h.engine.call('daysRule', op, enc(this.h.points()), this.h.activity(), this.h.sac(), this.h.pinned().join(','),
      this.h.namesText(), tourText(tour), n, lat, lon, text);
    return r && r !== 'null' ? JSON.parse(r) as DayPlan : null;
  }

  private async days(tour: Tour | null = this.h.tour()): Promise<DaysView | null> {
    const r = await this.h.engine.call('daysView', enc(this.h.points()), this.h.activity(), this.h.sac(), this.h.pinned().join(','),
      this.h.namesText(), tourText(tour ?? { days: 1, limits: { timeMin: null, ascentM: null }, nights: {}, description: null }));
    const v = JSON.parse(r) as DaysView;
    return v.routed ? v : null;
  }

  /** A rule's plan as one undo step; a day added by R1 is said in one line. */
  private async take(p: DayPlan | null, notPossible?: string) {
    if (!p) { if (notPossible) this.h.status(notPossible); return; }
    await this.h.apply(p);
    if (p.dayAdded) this.h.status(t('days_day_added'));
  }

  // ---- the way in: the guide panel ----

  openGuide() { this.guideOpen = true; this.render(); }
  closeGuide() { this.guideOpen = false; this.appendSaved = false; this.render(); }

  private renderGuide() {
    const g = this.guide;
    g.hidden = !this.guideOpen;
    this.sheet.classList.toggle('guide', this.guideOpen);
    if (!this.guideOpen) { g.innerHTML = ''; return; }
    const pts = this.h.points(), has = pts.length >= 2, plan = this.h.routedPlan();
    const way = (id: string, ic: 'fileOpen' | 'folder', label: string, line: string) =>
      `<button class="tgway" id="${id}">${icon(ic, 20)}<span class="txt"><b>${esc(label)}</b>${line ? `<span class="muted small">${esc(line)}</span>` : ''}</span></button>`;
    const ways = way(has ? 'tgGpxMore' : 'tgGpx', 'fileOpen', t('days_load_gpx'), t('days_load_gpx_line')) +
      way(has ? 'tgSavedMore' : 'tgSaved', 'folder', t('days_open_saved'), ''); // „Aus Meine Touren.“ gone (owner 2026-11-27, hint list 15)
    g.innerHTML = `<div class="tghead"><b>${esc(t('days_plan_tour'))}</b>
        <button class="iconbtn" id="tgClose" aria-label="${esc(t('common_close'))}" title="${esc(t('common_close'))}">${icon('close', 20)}</button></div>
      <div class="tgstep"><span class="tgnum ${has ? 'done' : ''}">${has ? icon('check', 16) : '1'}</span><b>${esc(t('days_step_route'))}</b></div>
      <div class="tgbody">${has ? `<div class="tgroute"><span class="txt"><b>${esc(this.h.title() || t('web_route_default_name'))}</b>
          <span class="muted small">${esc(plan ? (plan.legs.some((l) => l.straight) ? '' : plan.texts.distance) : t('plan_calculating'))}</span></span>
          <button class="iconbtn" id="tgDrop" aria-label="${esc(t('common_remove'))}" title="${esc(t('common_remove'))}">${icon('close', 18)}</button></div>
        <div class="muted small tgmore">${esc(t('days_append_more'))}</div>` : ''}${ways}</div>
      <div class="tgstep"><span class="tgnum ${has ? '' : 'off'}">2</span><b>${esc(t('days_step_days'))}</b></div>
      <button class="primary tgnext" id="tgNext" ${has && plan ? '' : 'disabled'}>${esc(t('days_next_days'))}</button>`;
    const on = (id: string, f: () => void) => { const b = g.querySelector<HTMLButtonElement>('#' + id); if (b) b.onclick = f; };
    on('tgClose', () => this.closeGuide());
    on('tgGpx', () => this.h.pickGpx()); on('tgGpxMore', () => this.h.pickGpx());
    on('tgSaved', () => { this.appendSaved = false; this.h.openSaved(); });
    on('tgSavedMore', () => { this.appendSaved = true; this.h.openSaved(); });
    on('tgDrop', () => this.h.clearRoute());
    on('tgNext', () => { void this.daysBox(); });
  }

  // ---- the days box ----

  /** „Weiter: Tage festlegen“ / „Als Mehrtagestour planen“ / the overview's name or limits: one box, everything under each other. */
  async daysBox(focus?: 'days' | 'hours' | 'ascent') {
    if (document.querySelector('dialog.daysbox[open]')) return;
    if (!this.h.routedPlan()) { this.h.status(t('plan_calculating')); return; }
    const now = this.h.tour();
    const d = document.createElement('dialog');
    d.className = 'share daysbox';
    const lim = now?.limits ?? { timeMin: null, ascentM: null };
    const html = `<h2>${esc(t('days_box_title'))}</h2>
      <label class="dbrow"><span class="dblabel">${esc(t('days_name'))}</span><input id="dbName" maxlength="100" autocomplete="off"></label>
      <div class="dbrow limits"><span class="dblabel">${esc(t('days_max_per_day'))}</span><span class="dblimits">
        <label><input id="dbHours" type="number" inputmode="decimal" min="1" max="24" step="0.5" value="${lim.timeMin ? lim.timeMin / 60 : ''}"> ${esc(t('days_limit_hours'))}</label>
        <label><input id="dbAscent" type="number" inputmode="numeric" min="100" max="20000" step="100" value="${lim.ascentM ?? ''}"> ${esc(t('days_limit_ascent'))}</label></span></div>
      <div class="dbrow"><span class="dblabel">${esc(t('days_days'))}</span><span class="stepper">
        <button id="dbMinus" class="iconbtn" aria-label="${esc(t('days_fewer'))}" title="${esc(t('days_fewer'))}">−</button><b id="dbN"></b>
        <button id="dbPlus" class="iconbtn" aria-label="${esc(t('days_more'))}" title="${esc(t('days_more'))}">+</button></span></div>
      <div class="muted small" id="dbFewer" hidden>${esc(t('days_remove_first'))}</div>
      <div class="muted small" id="dbSuggest"></div>
      <div class="dbper" id="dbPer"></div>
      <div class="floatrow"><button id="dbBack" class="out">${esc(t('common_back'))}</button><button class="plan" id="dbDone">${esc(t('common_done'))}</button></div>`;
    document.body.append(d);
    floatDialog(d, html);
    const $ = <T extends HTMLElement>(id: string) => d.querySelector<T>('#' + id)!;
    const name = $<HTMLInputElement>('dbName');
    name.value = this.h.title() ?? '';
    if (!name.value) void this.h.suggestName().then((n) => { if (!name.value) name.value = n; });
    const nights = Object.keys(now?.nights ?? {}).length;
    let n = now?.days ?? 2;
    const limits = () => {
      const h = Number($<HTMLInputElement>('dbHours').value), a = Number($<HTMLInputElement>('dbAscent').value);
      return { timeMin: h > 0 ? Math.round(Math.min(24, h) * 60) : null, ascentM: a > 0 ? Math.round(Math.min(20000, a)) : null };
    };
    const tourOf = (): Tour => ({ days: n, limits: limits(), nights: now?.nights ?? {}, description: now?.description ?? null });
    let ask = 0;
    const show = async (fromLimits: boolean) => {
      const my = ++ask;
      if (fromLimits) {
        const v0 = await this.days(tourOf());
        if (my !== ask) return;
        if (v0?.suggested) n = Math.max(v0.suggested, nights + 1);
      }
      n = Math.max(1, nights + 1, Math.min(99, n));
      $('dbN').textContent = tp('days_count', n, n);
      $<HTMLButtonElement>('dbMinus').disabled = n <= Math.max(1, nights + 1);
      $('dbFewer').hidden = !(nights > 0 && n <= nights + 1); // why fewer days are not possible (R5)
      const v = await this.days(tourOf());
      if (my !== ask || !v) return;
      $('dbSuggest').textContent = v.suggestedText ?? '';
      $('dbPer').textContent = v.perDay;
    };
    $<HTMLButtonElement>('dbMinus').onclick = () => { n--; void show(false); };
    $<HTMLButtonElement>('dbPlus').onclick = () => { n++; void show(false); };
    for (const id of ['dbHours', 'dbAscent']) $<HTMLInputElement>(id).oninput = () => { void show(true); };
    $<HTMLButtonElement>('dbBack').onclick = () => d.close();
    $<HTMLButtonElement>('dbDone').onclick = async () => {
      const tour = tourOf();
      const p = await this.rule('start', n, 0, 0, '', tour);
      d.close();
      if (!p) return;
      this.h.setTitle(name.value.trim() || null);
      this.guideOpen = false; this.appendSaved = false;
      await this.take(p);
    };
    if (focus) $(focus === 'days' ? 'dbPlus' : focus === 'hours' ? 'dbHours' : 'dbAscent').focus();
    await show(false);
  }

  // ---- the overview, the map symbols, the profile borders ----

  /** After every change of the plan or its route (main.ts render): guide, overview, symbols. */
  render() {
    this.renderGuide();
    const tour = this.h.tour(), plan = this.h.routedPlan();
    if (!tour || !plan) { this.box.hidden = true; this.clearSymbols(); this.view = null; this.viewFor = ''; this.borders(); if (!tour) { this.select(null); this.profileSeen = ''; } return; }
    // the activity, T level, pace or marked trails changed (the new route is there): with day limits the number of days
    // follows them (owner 2026-11-27: Hilden → München on foot 40 days, on the bike still 40 – PlanDays.followLimits)
    const profile = this.h.profile();
    if (this.profileSeen && profile !== this.profileSeen) {
      this.profileSeen = profile;
      void this.rule('followLimits').then((p) => (p ? this.take(p) : undefined), (e) => console.warn('[Problems] WARN days: the days did not follow the limits', e));
    }
    this.profileSeen = profile;
    const key = enc(this.h.points()) + '|' + tourText(tour) + '|' + profile + '|' + this.h.namesText() + '|' + plan.distanceM;
    if (key === this.viewFor && this.view) { this.box.hidden = false; return; }
    const my = ++this.viewAsk;
    // the day ends are named after the places nearby (the planner's place index of the map areas along the route)
    void this.h.searchAreas().catch((e) => console.warn('[Problems] WARN days: no place names for the day ends', e)).then(() => this.days()).then((v) => {
      if (my !== this.viewAsk) return;
      this.view = v; this.viewFor = v ? key : ''; this.viewPlan = plan;
      this.overview(); this.symbols(); this.borders(); this.nightTitles();
      if (v) this.h.daysShown?.();
    }, (e) => console.warn('[Problems] WARN days: the days were not worked out', e));
  }

  private overview() {
    const v = this.view, tour = this.h.tour();
    this.box.hidden = !v || !tour;
    this.layout(!!(v && tour));
    if (!v || !tour) { if (!tour && this.selected != null) this.select(null); this.pointsForDay(); return; }
    this.renderHead();
    this.profileHead(this.selected != null ? v.rows[this.selected - 1] ?? null : null);
    if (this.selected != null && this.selected > v.rows.length) this.select(null);
    // the tour's settings as chips under its name (owner 2026-11-27, variant 2 – replacing the − N Tage + stepper and the
    // grey limits line): each chip opens the days box at its field; no limit set → a dashed „+ Tageslimit“
    const lim = tour.limits ?? { timeMin: null, ascentM: null };
    const num = (x: number) => x.toLocaleString(locale, { maximumFractionDigits: 1 });
    const chip = (id: string, text: string, cls = '') => `<button class="tochip${cls}" id="${id}">${text}</button>`;
    this.box.innerHTML = `<div class="tochips"><span class="tolabel">${esc(t('days_planning'))}</span>${chip('toDays', `${esc(v.countText)} ${icon('edit', 14)}`)}${
        lim.timeMin ? chip('toHours', esc(t('days_chip_hours', num(lim.timeMin / 60)))) : ''}${
        lim.ascentM ? chip('toAscent', esc(t('days_chip_ascent', whole(lim.ascentM)))) : ''}${
        !lim.timeMin && !lim.ascentM ? chip('toLimit', esc(t('web_days_chip_add_limit')), ' add') : ''}</div>
      ${this.gap(v) ?? (this.opened && this.selected != null && v.rows[this.selected - 1] ? this.dayHtml(v, v.rows[this.selected - 1]) : this.tableHtml(v))}`;
    const ga = this.box.querySelector<HTMLButtonElement>('#toGapAct');
    if (ga) ga.onclick = () => this.h.gapAction()?.run();
    const b = (id: string) => this.box.querySelector<HTMLButtonElement>('#' + id);
    b('toDays')!.onclick = () => { void this.daysBox('days'); };
    for (const [id, f] of [['toHours', 'hours'], ['toAscent', 'ascent'], ['toLimit', 'hours']] as const) {
      const c = b(id); if (c) c.onclick = () => { void this.daysBox(f); };
    }
    this.box.querySelectorAll<HTMLButtonElement>('.today').forEach((row) => {
      // a tap on a day row SHOWS that day (owner 2026-11-29): its part marked on the map and in the profile, the list stays;
      // the same row again shows the whole trip
      row.onclick = () => { this.showDay(Number(row.dataset.day)); };
      // a mouse click does not leave the focus on the row: the space bar (the map's keys) must not click it again and
      // drop the day (owner 2026-11-27 – the day stays marked); the keyboard still reaches the rows with Tab
      row.onmousedown = (e) => e.preventDefault();
    });
    // the pencil in front of a day OPENS it for editing (the day view)
    this.box.querySelectorAll<HTMLButtonElement>('.dayedit').forEach((pen) => {
      pen.onclick = () => { this.openDay(Number(pen.dataset.day), true); };
      pen.onmousedown = (e) => e.preventDefault();
    });
    const all = b('toAll'); if (all) { all.onclick = () => this.openDay(null); all.onmousedown = (e) => e.preventDefault(); }
    const step = (id: string, d: number) => {
      const x = b(id); if (!x) return;
      x.onclick = () => { if (this.selected != null) this.openDay(this.selected + d, true); };
      x.onmousedown = (e) => e.preventDefault();
    };
    step('toPrev', -1); step('toNext', 1);
    // the rows may have new distances: the selected day marks its part again
    this.remark();
    this.pointsForDay();
  }

  /**
   * The panel with a tour (owner's sketch 2026-11-27, „Alle Tage“ / „Einzeltag“): the head (title + Speichern, save
   * state, „Gesamte Reise“) on top, then activity · Teilen · Umkehren in one row, „Planung“ + chips, the table or the
   * open day with its points right under it, then the warnings, „Höhenprofil · …“ and the way types. Without a tour the
   * sheet is as before (its summary, the Umkehren / Rundtour row, the saved line).
   */
  private layout(on: boolean) {
    if (document.body.classList.contains('tourpanel') === on) return;
    document.body.classList.toggle('tourpanel', on);
    this.head0.hidden = !on;
    const rev = document.getElementById('reverse'), share = document.getElementById('share'), step = document.getElementById('sheetStep');
    const actions = document.getElementById('planActions'), pts = document.getElementById('pointsSection');
    const prof = document.getElementById('profile');
    if (on) {
      // the activity row of the owner's sketch: chip · Teilen · Umkehren · chevron (the plain plan has Teilen by its name)
      const chip = document.getElementById('activityChip');
      if (chip && share && rev && step) { chip.after(share); share.after(rev); rev.after(step); }
      if (pts) this.box.after(pts);
    } else {
      if (rev && actions) actions.prepend(rev);
      const head = document.querySelector('#sheet .planhead');
      if (head && share && step) head.append(share, step);
      if (pts && prof) this.profTitle.before(pts);
      this.profTitle.hidden = true;
      this.h.dayProfile(null);
    }
  }

  /** „Höhenprofil · gesamte Reise“ / „Höhenprofil · Tag N“ and the sheet's profile: the whole trip or the open day only. */
  private profileHead(r: DaysView['rows'][number] | null) {
    const tourOn = document.body.classList.contains('tourpanel');
    this.profTitle.hidden = !tourOn;
    if (!tourOn) return;
    this.profTitle.textContent = r ? t('days_profile_day', r.day) : t('days_profile_whole_trip');
    this.h.dayProfile(r ? [r.fromM, r.toM] : null);
  }

  /** The head's save state and numbers again (main.ts after every Save / change: renderSaved). */
  renderHead() {
    if (this.head0.hidden) return;
    const st = this.h.saveState();
    const state = !st.everSaved ? t('days_not_saved') : st.unsaved ? t('days_changed') : t('web_saved_short');
    // the days' own sum when the trip has its days (the same numbers as „Gesamt“), else the plan's
    const plain = this.h.wholeTrip();
    const whole = plain == null ? null
      : (this.view?.routed && this.view.whole && this.viewPlan === this.h.routedPlan() ? this.view.whole : plain);
    this.head0.innerHTML = `<div class="thtop"><button class="toname" id="toName" title="${esc(t('days_box_title'))}">${esc(this.h.title() || t('days_multi_day_tour'))}</button>
        <button class="tosave" id="toSave" ${st.canSave ? '' : 'disabled'}>${icon('save', 18)}<span>${esc(t('common_save'))}</span></button></div>
      <div class="thstate muted small" id="toState">${esc(state)}</div>
      ${whole ? `<div class="thwhole"><b>${esc(t('days_whole_trip'))}</b><span>${esc(whole)}</span></div>` : ''}`;
    this.head0.querySelector<HTMLButtonElement>('#toName')!.onclick = () => { void this.daysBox(); };
    this.head0.querySelector<HTMLButtonElement>('#toSave')!.onclick = () => this.h.save();
  }

  /**
   * The table of days (owner 2026-11-27, `docs/design/img/profilauswahl/mehrtage-tabelle.png`): per day „Tag N“ with the
   * grey „von → nach“ under it, then km · Σ km · ↑ m · time in aligned columns (units behind the numbers), the night's
   * symbol (owner 2026-11-29: a pencil in front opens the day, no › – a tap on the row only shows it); a day over its limits in warn yellow with only the exceeded values bold; a total row. No points here.
   */
  private tableHtml(v: DaysView): string {
    const cells = (c: Cells) => `<span class="ck">${esc(c.km)}</span><span class="cs">${esc(c.sum ?? '')}</span>` +
      `<span class="cu${c.overAscent ? ' over' : ''}">${esc(c.up)}</span><span class="ct${c.overTime ? ' over' : ''}">${esc(c.time)}</span>`;
    return `<ol class="todays">${v.rows.map((r) => `<li><button class="dayedit" data-day="${r.n}" aria-label="${esc(t('routes_open_row', r.day))}" title="${esc(t('routes_open_row', r.day))}">${icon('edit', 18)}</button><button class="today${r.over ? ' over' : ''}${r.n === this.selected ? ' sel' : ''}" data-day="${r.n}" aria-pressed="${r.n === this.selected}" aria-label="${esc(r.day)}${r.places ? ' · ' + esc(r.places) : ''}">
          <span class="txt"><b class="dn">${esc(r.day)}</b>${r.places ? `<span class="dpl muted small">${esc(r.places)}</span>` : ''}</span>
          ${cells(r.cells)}
          ${r.kind ? endSymbol(r.kind, 22) : `<span class="daysym goal">${icon('flag', 14)}</span>`}</button></li>`).join('')}</ol>
      <div class="todtotal"><b class="dn">${esc(v.totalLabel)}</b>${cells(v.total)}<span></span></div>`;
  }

  /**
   * A stretch without a route (option 1, captain 2026-12-04 night decision; Chriss' MV-MT „Tag 1 … ↑ 0 m“): only a routed
   * stretch has numbers (route-not-ready rule 2) – while a leg has none, the sheet shows this hint in place of the day table:
   * which day, which leg, and what helps (a point onto a way for „no way“; for a leg not worked out the planner tries again
   * by itself, then „Erneut versuchen“). The dotted line stays on the map. Null = every leg routed (the table). Texts = proposals.
   */
  gap(v: DaysView): string | null {
    const plan = this.h.routedPlan();
    if (!plan || !plan.legs.some((l) => l.straight)) return null;
    const leg = plan.legs.findIndex((l) => l.straight);
    const [s, e] = lineOf(plan.legs).straight?.[0] ?? [0, 0];
    const row = v.rows.find((r) => e > r.fromM + 1 && s < r.toM - 1) ?? v.rows[0];
    const noWay = !!plan.error && plan.error.includes(t('plan_leg_no_path'));
    const act = this.h.gapAction();
    const text = noWay ? t('days_gap_noway', leg + 1, leg + 2, this.h.activityLabel())
      : act?.text ?? t('days_gap_failed', leg + 1, leg + 2);
    // a leg's own error (no way, not worked out) in the error colour like the app (Chriss 2026-12-05 „rot“); after the
    // user's own stop (the action carries its own text) amber
    return `<div class="togap${act?.text ? '' : ' error'}" role="alert"><b>⚠ ${esc(t('days_gap_title', row?.n ?? 1))}</b>${text ? `<span>${esc(text)}</span>` : ''}${
      // after the user's own stop „Berechnen“ stays the text button it was; „Route erneut berechnen“ is the clear, filled one
      act ? `<button class="${act.text ? 'textbtn' : 'primary small'}" id="toGapAct">${esc(act.label)}</button>` : ''}</div>`;
  }

  /**
   * One day open (owner 2026-11-27, `mehrtage-tag-geoeffnet.png`): a large „‹ Alle Tage“, ‹ 2/3 ›, the day's numbers, the
   * fact line when it is over its limits, „Ort zu Tag N hinzufügen“; the day's points show in the Points list below.
   */
  private dayHtml(v: DaysView, r: DaysView['rows'][number]): string {
    const n = v.rows.length;
    // back where the eye goes (owner 2026-11-28, the platform's back with the parent's name): „‹ Alle Tage“ full width on
    // top, under it „Tag N von M“ with round ‹ ›
    return `<button class="dvall" id="toAll">${icon('chevronLeft', 20)}<span>${esc(t('multiday_all_days'))}</span></button>
      <div class="dvhead"><b class="dvtitle">${esc(t('web_day_of', r.n, n))}</b>
        <span class="dvnav"><button class="iconbtn" id="toPrev" ${r.n <= 1 ? 'disabled' : ''} aria-label="${esc(t('multiday_day_n', Math.max(1, r.n - 1)))}">${icon('chevronLeft', 20)}</button>
        <button class="iconbtn" id="toNext" ${r.n >= n ? 'disabled' : ''} aria-label="${esc(t('multiday_day_n', Math.min(n, r.n + 1)))}">${icon('chevronRight', 20)}</button></span></div>
      <div class="dayview" data-day="${r.n}">${r.places ? `<span class="dpl muted small">${esc(r.places)}</span>` : ''}
        <div class="dvstats"><b>${esc(r.km)} · ${esc(r.time)}</b><span class="dvsep"></span><span>${esc(r.up)} · ${esc(r.down)}</span></div>
        ${r.overLine ? `<div class="dvover" id="toOver">${icon('clock', 16)}<span>${esc(r.time)} · ${esc(r.overLine)}</span></div>` : ''}</div>`;
  }

  /** Day [n] open (null = the table again): its part marked, the box shows the day, the Points list only its points. */
  openDay(n: number | null, fit = false) {
    const max = this.view?.rows.length ?? 0;
    const k = n == null || max === 0 ? null : Math.max(1, Math.min(max, n));
    this.opened = k != null;
    this.select(k, fit);
    this.overview();
  }

  /**
   * Day [n] shown in the list (owner 2026-11-29 „auf den Tag draufklicke … den Streckenausschnitt sehen, aber noch nicht in
   * den Tag“): the map shows its stretch, the other days pale, the row marked; the plan does not change. The shown day
   * again (or Escape, [unshow]) = the whole trip.
   */
  showDay(n: number) {
    if (this.opened) { this.openDay(n, true); return; }
    if (n === this.selected) { this.unshow(); return; }
    this.select(n, true);
  }

  /** The whole trip again in the list (a second tap, Escape); false = nothing was shown. */
  unshow(): boolean {
    if (this.opened || this.selected == null) return false;
    this.select(null);
    this.h.fitAll?.();
    return true;
  }

  /**
   * The Points list with the tour (owner 2026-11-27): the table shows no points; an open day shows only its own –
   * body.tourtable hides the list, `.offday` the other days' rows (again after every redraw of the list).
   */
  private pointsForDay() {
    const v = this.view, tour = this.h.tour();
    const day = v && tour && this.opened && this.selected != null ? v.rows[this.selected - 1] : null;
    document.body.classList.toggle('tourtable', !!(v && tour) && !day);
    // one search field (owner 2026-11-29 „eines reicht“): while a day is open the page's search is worded for it – a place
    // found there goes where it fits on the route (into this day when it lies along it)
    const q = document.getElementById('q') as HTMLInputElement | null;
    // (without a tour the page words it itself – main.ts: „Ziel suchen“ with only a start)
    if (q && v && tour) { const w = day && this.selected != null ? t('days_add_to_day', this.selected) : t('search_placeholder'); q.placeholder = w; q.setAttribute('aria-label', w); }
    const keep = new Set(day?.points ?? []);
    document.querySelectorAll<HTMLElement>('#points > li').forEach((li) => li.classList.toggle('offday', !!day && !keep.has(Number(li.dataset.i))));
  }

  /** A click on the route of a multi-day tour (map → day, owner 2026-11-27): that day opens. */
  openDayAt(lat: number, lon: number) {
    const plan = this.h.routedPlan(), v = this.view;
    if (!plan || !v) return;
    let along = 0, best = Infinity, at = 0, prev: [number, number] | null = null;
    for (const leg of plan.legs) for (const [la, lo] of leg.points) {
      if (prev) along += metres(prev, [la, lo]);
      prev = [la, lo];
      const d = metres([la, lo], [lat, lon]);
      if (d < best) { best = d; at = along; }
    }
    const r = v.rows.find((x) => at >= x.fromM - 1 && at <= x.toM + 1);
    // owner 2026-11-29: showing, not opening – an open day follows the click to the other day
    if (r && r.n !== this.selected) { if (this.opened) this.openDay(r.n); else this.select(r.n); }
  }

  /** A selected day marks its part again (a new profile starts unmarked – main.ts after routeProfile.update). */
  remark() { if (this.selected != null) this.select(this.selected); }

  /** Day [n] highlighted on the map and in the profiles ([fit]: the map shows it), or none. */
  select(n: number | null, fit = false) {
    this.selected = n;
    if (n == null) this.opened = false;
    const r = n != null ? this.view?.rows[n - 1] : null;
    this.h.markRange(r ? [r.fromM, r.toM] : null);
    // the sheet's profile: the whole trip with the day borders, an open day only its own part (owner's sketch 2026-11-27)
    this.profileHead(r ?? null);
    this.box.querySelectorAll<HTMLButtonElement>('.today').forEach((row) => {
      const on = Number(row.dataset.day) === n; row.classList.toggle('sel', on); row.setAttribute('aria-pressed', String(on));
    });
    const plan = this.h.routedPlan();
    if (!r || !fit || !plan) return;
    // the day's part of the line in view (display only: the distances as the profile counts them)
    const b = new maplibregl.LngLatBounds();
    let along = 0, prev: [number, number] | null = null;
    for (const leg of plan.legs) for (const [la, lo] of leg.points) {
      if (prev) along += metres(prev, [la, lo]);
      prev = [la, lo];
      if (along >= r.fromM - 1 && along <= r.toM + 1) b.extend([lo, la]);
    }
    if (!b.isEmpty()) this.h.map.fitBounds(b, { padding: this.h.fitPadding(), maxZoom: 14 });
  }

  /** The grey proposals on the map (blue / green ends are the plan's own points – main.ts draws them with nightLook). */
  private symbols() {
    this.clearSymbols();
    for (const e of this.view?.ends ?? []) {
      if (e.kind !== 'PROPOSAL') continue;
      const el = document.createElement('div');
      el.className = 'dayend proposal';
      el.innerHTML = endPill('PROPOSAL', e.night);
      // which day of how many ends here (owner 2026-11-20): a grey one left between two blue moons is the day count's
      // – „Ende Tag 2 von 4“ says so; the click (a phone: the tap) shows it in the menu's head too
      const label = `${this.endOfDay(e.night)} · ${t('days_open_night')}`;
      el.title = label; el.setAttribute('aria-label', label); el.dataset.night = String(e.night);
      const m = new maplibregl.Marker({ element: el, draggable: true }).setLngLat([e.lon, e.lat]).addTo(this.h.map);
      let dragged = 0;
      // R7 (owner 2026-11-17: „Wird dort blau“): dropped = an Übernachtung there
      m.on('dragend', async () => { dragged = Date.now(); const q = m.getLngLat(); await this.take(await this.rule('addNight', 0, q.lat, q.lng)); });
      el.addEventListener('click', (ev) => {
        ev.stopPropagation();
        if (Date.now() - dragged < 300) return;
        // a grey night (owner 2026-11-26): „Als Übernachtung“ · „Hotel hinterlegen“, nothing to remove – „Ein Tag weniger“
        // went (owner 2026-11-20: „eigentlich sollte der jetzt ja weg sein“; the overview's „−“ does it)
        this.h.openMenu(new maplibregl.LngLat(e.lon, e.lat), [
          { icon: 'moon', label: t('days_overnight_here'), group: 'ROUTE', act: async () => this.take(await this.rule('addNight', 0, e.lat, e.lon)) },
          { icon: 'bed', label: t('days_set_hotel'), group: 'ROUTE', act: () => { void this.hotelDialog(e.night, -1, [e.lat, e.lon]); } },
        ], this.head('PROPOSAL', t('days_night_n', e.night), `${this.endOfDay(e.night)} · ${t('days_open_night')}`));
      });
      this.proposals.push(m);
    }
  }

  /** „Ende Tag n von N“ – the day that ends at night [night] (night k ends day k). */
  private endOfDay(night: number): string { return t('web_days_end_of_day', night, this.view?.days ?? night + 1); }

  /** A night menu's head: the symbol, [title] and a small line under it. */
  private head(kind: EndKind, title: string, line: string): string {
    return `${endSymbol(kind, 22)}<span class="txt"><b>${esc(title)}</b><span class="muted small">${esc(line)}</span></span>`;
  }

  /**
   * What a plan point's night says on the map (title, aria-label – main.ts draws the blue moon / green bed): „Ende Tag 2
   * von 4 · Übernachtung“ / „… · Hotel: name“; null when it is no night or the days are not worked out yet.
   */
  nightLabel(i: number): string | null {
    const kind = this.nightOf(i), night = this.nightNo(i);
    if (!kind || !night) return null;
    const hotel = this.h.tour()?.nights[String(i)]?.hotel;
    return `${this.endOfDay(night)} · ${kind === 'HOTEL' ? t('days_hotel') + (hotel?.name ? `: ${hotel.name}` : '') : t('days_overnight')}`;
  }

  /** The night points' labels once the days are worked out (the points are drawn before the view is there). */
  private nightTitles() {
    document.querySelectorAll<HTMLElement>('.pin.night[data-plan]').forEach((el) => {
      const i = Number(el.dataset.plan), label = this.nightLabel(i), night = this.nightNo(i);
      // „Tag N“ in the pill once the days are worked out
      const txt = el.querySelector<HTMLElement>('.daytxt');
      if (txt && night) txt.textContent = t('multiday_day_n', night);
      if (!label) return;
      el.title = t('web_marker_title', label); el.setAttribute('aria-label', label);
    });
  }

  private clearSymbols() { this.proposals.splice(0).forEach((m) => m.remove()); }

  /** Thin lines at the day ends in the sheet's and the big profile. */
  private borders() {
    const v = this.view, prof = this.h.routedPlan()?.profile;
    const total = prof && prof.dist.length ? wayLength(prof) : 0;
    for (const plot of document.querySelectorAll<HTMLElement>('#profile .profplot, #bigProfile .profplot')) {
      // a day's own profile (0 … its km) has no other days' borders
      const dayOnly = !!plot.closest('#profile[data-day]');
      const want = !dayOnly && v && this.h.tour() && total > 0 ? v.ends.map((e) => `${((e.alongM / total) * 100).toFixed(2)}`).join(',') : '';
      if ((plot.dataset.days ?? '') === want) continue;
      plot.dataset.days = want;
      plot.querySelectorAll('.dayborder').forEach((x) => x.remove());
      if (want) for (const e of v!.ends) {
        const i = document.createElement('i');
        i.className = 'dayborder ' + e.kind.toLowerCase();
        i.style.left = `${((e.alongM / total) * 100).toFixed(2)}%`;
        plot.append(i);
      }
    }
  }

  // ---- the night menus ----

  /** A plan point's night mark, if any (main.ts draws it as the moon / bed). */
  nightOf(i: number): EndKind | null {
    const n = this.h.tour()?.nights[String(i)];
    return n ? (n.hotel ? 'HOTEL' : 'OVERNIGHT') : null;
  }

  /** The day that ends at plan point [i]'s night (its „Tag N“), null when not worked out yet. */
  nightDay(i: number): number | null { return this.nightNo(i) || null; }

  /** The night number of plan point [i] (its day end), from the last view. */
  private nightNo(i: number): number { return this.view?.ends.find((e) => e.plan === i)?.night ?? 0; }

  /**
   * The menu of a blue moon / green bed (owner 2026-11-17, groups 2026-11-26): blue „Hotel hinterlegen“ | „Übernachtung
   * entfernen“ (red); green „Hotel ändern“ | „Hotel entfernen“ (the bed, not red – the night stays) · „Übernachtung
   * entfernen“ (red).
   */
  nightMenu(i: number): { items: MenuItem[]; head: string } | null {
    const kind = this.nightOf(i);
    if (!kind) return null;
    const night = this.nightNo(i), hotel = this.h.tour()?.nights[String(i)]?.hotel;
    const pt = this.h.points()[i];
    const items: MenuItem[] = kind === 'HOTEL' ? [
      { icon: 'bed', label: t('days_change_hotel'), group: 'ROUTE', act: () => { void this.hotelDialog(night, i, pt); } },
      { icon: 'bed', label: t('days_remove_hotel'), group: 'REMOVE', act: async () => this.take(await this.rule('removeHotel', i)) },
      { icon: 'delete', label: t('days_remove_overnight'), danger: true, group: 'REMOVE', act: async () => this.take(await this.rule('removeNight', i)) },
    ] : [
      { icon: 'bed', label: t('days_set_hotel'), group: 'ROUTE', act: () => { void this.hotelDialog(night, i, pt); } },
      { icon: 'delete', label: t('days_remove_overnight'), danger: true, group: 'REMOVE', act: async () => this.take(await this.rule('removeNight', i)) },
    ];
    const title = hotel?.name || (night ? t('days_night_n', night) : t(kind === 'HOTEL' ? 'days_hotel' : 'days_overnight'));
    const line = night ? `${this.endOfDay(night)} · ${t(kind === 'HOTEL' ? 'days_hotel' : 'days_overnight')}` : '';
    return { items, head: line ? this.head(kind, title, line) : `${endSymbol(kind, 22)}<b>${esc(title)}</b>` };
  }

  /** ✕ on a hotel's point (scenario N: „with a hotel it asks first“): true = remove it. */
  askRemoveHotel(): Promise<boolean> {
    return new Promise((done) => {
      const d = document.createElement('dialog');
      d.className = 'share hotelgone';
      const html = `<h2>${esc(t('days_remove_hotel_ask'))}</h2>
        <div class="floatrow"><button id="rhCancel" class="out">${esc(t('common_cancel'))}</button><button class="del" id="rhOk">${esc(t('common_remove'))}</button></div>`;
      document.body.append(d);
      floatDialog(d, html);
      let yes = false;
      d.querySelector<HTMLButtonElement>('#rhCancel')!.onclick = () => d.close();
      d.querySelector<HTMLButtonElement>('#rhOk')!.onclick = () => { yes = true; d.close(); };
      d.addEventListener('close', () => done(yes));
    });
  }

  /**
   * „Als Übernachtung“ as the first row of a normal plan point's menu in a multi-day tour (owner 2026-11-18): R1 on
   * that point – one undo step, the grey proposals spread anew. Never on the start or the last point (no marks there);
   * a point with a night has its night menu instead. Null = not offered.
   */
  pointNightItem(i: number): MenuItem | null {
    const n = this.h.points().length;
    if (!this.isTour || i <= 0 || i >= n - 1 || this.nightOf(i)) return null;
    return { icon: 'moon', label: t('days_overnight_here'), group: 'ROUTE', act: async () => this.take(await this.rule('addNightAt', i)) };
  }

  /** A click on the route of a multi-day tour: no title, „Als Übernachtung“ · „Als Stopp“ (the normal add – owner 2026-11-26). */
  routeMenu(at: maplibregl.LngLat) {
    this.h.openMenu(at, [
      { icon: 'moon', label: t('days_overnight_here'), group: 'ROUTE', act: async () => this.take(await this.rule('addNight', 0, at.lat, at.lng)) },
      { icon: 'addLocation', label: t('plan_add_as_stop'), group: 'ROUTE', act: () => this.h.addPoint(at) },
    ], '');
  }

  /**
   * „Als Übernachtung“ in a found place's / POI's menu (owner 2026-11-26 22:56): the place goes into the plan where a stop
   * fits ([stop] – the engine's placeMenu) and becomes a night; a lodging (core PoiKinds.isLodging on the hit's kind, in the engine) is that night's hotel at once
   * (the green bed), anything else a blue moon. One undo step.
   */
  async placeNight(hit: Hit, stop: number) {
    const text = [clean(hit.name ?? hit.title), clean(hit.address), '', clean(hit.kind)].join('\t'); // the engine: PoiKinds.isLodging
    await this.take(await this.rule('placeNight', stop, hit.lat, hit.lon, text));
  }

  private async setHotel(index: number, end: LatLon, lat: number, lon: number, name: string | null, address: string | null, link: string | null) {
    await this.take(await this.rule('setHotel', index, lat, lon, [clean(name), clean(address), clean(link), end[0].toFixed(6), end[1].toFixed(6)].join('\t')));
  }

  /**
   * „Hotel hinterlegen“ / „Hotel ändern“ for night [night] (plan point [index], −1 = a grey proposal at [end]): search
   * the hotel, or paste a Google Maps / Booking link or an address (the engine reads it like a shared place).
   */
  async hotelDialog(night: number, index: number, end: LatLon) {
    const d = document.createElement('dialog');
    d.className = 'share hoteldlg';
    const html = `<h2>${esc(t('days_hotel_title', night))}</h2>
      <input id="hotelQ" type="search" autocomplete="off" placeholder="${esc(t('days_hotel_hint'))}" aria-label="${esc(t('days_hotel_hint'))}">
      <ul class="hotelres" id="hotelRes"></ul><div class="muted small" id="hotelNote"></div>
      <div class="floatrow"><button id="hotelCancel" class="out">${esc(t('common_cancel'))}</button></div>`;
    document.body.append(d);
    floatDialog(d, html);
    const q = d.querySelector<HTMLInputElement>('#hotelQ')!, list = d.querySelector<HTMLUListElement>('#hotelRes')!, note = d.querySelector<HTMLElement>('#hotelNote')!;
    d.querySelector<HTMLButtonElement>('#hotelCancel')!.onclick = () => d.close();
    type Row = { title: string; sub: string; lat: number; lon: number; name: string | null; address: string | null; link: string | null };
    const show = (rows: Row[], msg: string) => {
      list.innerHTML = rows.map((r, k) => `<li><button data-k="${k}"><b>${esc(r.title)}</b><span class="muted small">${esc(r.sub)}</span></button></li>`).join('');
      note.innerHTML = msg;
      list.querySelectorAll<HTMLButtonElement>('button').forEach((b) => {
        b.onclick = async () => { const r = rows[Number(b.dataset.k)]; d.close(); await this.setHotel(index, end, r.lat, r.lon, r.name, r.address, r.link); };
      });
    };
    let gen = 0, timer = 0;
    const run = async () => {
      const my = ++gen, text = q.value.trim();
      if (!text) { show([], ''); return; }
      const read = JSON.parse(await this.h.engine.call('hotelText', text)) as
        { lat: number | null; lon: number | null; name: string | null; address: string | null; link: string | null; search: string | null } | null;
      if (my !== gen) return;
      if (read && read.lat != null && read.lon != null) {
        show([{ title: read.name ?? read.address ?? text, sub: read.address ?? '', lat: read.lat, lon: read.lon, name: read.name, address: read.address, link: read.link }], '');
        return;
      }
      const s = read?.search ?? text;
      const rowOf = (h: Hit): Row => ({ title: h.title, sub: h.subtitle, lat: h.lat, lon: h.lon, name: h.name ?? h.title, address: h.address ?? (h.subtitle || null), link: read?.link ?? null });
      await this.h.searchAreas();
      await Promise.race([this.h.engine.loadTowns(), new Promise((ok) => setTimeout(ok, 1500))]);
      if (my !== gen) return;
      const offline = await this.h.engine.search(s, end[0], end[1], [], '');
      if (my !== gen) return;
      show(offline.slice(0, 8).map(rowOf), s.length >= 3 ? esc(t('search_searching_online')) : offline.length ? '' : esc(t('days_hotel_none')));
      if (s.length < 3) return;
      let mixed: Hit[] | null = null;
      try {
        if (!await this.h.engine.onlineTurn(() => my === gen)) return;
        mixed = await this.h.engine.searchOnlineFetch(s);
      } catch { /* expected: offline or the online search unreachable – the offline rows stay */ }
      if (my !== gen) return;
      const all = mixed ?? offline;
      show(all.slice(0, 8).map(rowOf), all.length ? (all.some((h) => h.online) ? onlineCredit() : '') : esc(t('days_hotel_none')));
    };
    q.oninput = () => { clearTimeout(timer); timer = window.setTimeout(() => { void run(); }, 300); };
    d.addEventListener('close', () => { gen++; clearTimeout(timer); });
    q.focus();
  }
}
