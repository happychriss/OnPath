// The activity picker (the app's ActivityPicker dialog): the six activities with the line under each, and for Hike the
// SAC level T1–T5 with its short description. Names come from the app's Activity enum (engine call "activities");
// the SAC texts are the app's (routes_sac_<n>_name / _text, ui/Screens.SacScale) in the page's language.
import { esc } from './html';
import type { Activity } from './engine/types';
import { activityIcon } from './icons';
import { t } from './i18n';

export interface ActivityRow { key: Activity; label: string; line: string; chip: string }

/**
 * The six names from the page's own texts (the app's strings, bundled at build), in the engine's order (Activity.entries):
 * shown until the engine's rows come – and for good when the engine does not load – so the page never shows a raw key.
 */
const OWN: [Activity, string, string, string][] = [
  ['BIKE_TOURING', 'activity_bike_touring', 'activity_bike_touring_line', 'activity_bike_touring_chip'],
  ['BIKE_TREKKING', 'activity_bike_trekking', 'activity_bike_trekking_line', 'activity_bike_trekking_chip'],
  ['EBIKE', 'activity_ebike', 'activity_ebike_line', 'activity_ebike_chip'],
  ['MTB', 'activity_mtb', 'activity_mtb_line', 'activity_mtb_chip'],
  ['EMTB', 'activity_emtb', 'activity_emtb_line', 'activity_emtb_chip'],
  ['HIKE', 'activity_hike', 'activity_hike_line', 'activity_hike_chip'],
];
const ownRows = (): ActivityRow[] => OWN.map(([key, label, line, chip]) => ({ key, label: t(label), line: t(line), chip: t(chip) }));

/** The drop-down's pace section (engine call paceChoices – the app's Settings → Pace, ui/PaceSettings.kt PaceSection). */
export interface PaceChoices {
  title: string; group: 'hike' | 'bike'; groupLabel: string; intro: string; selected: string;
  levels: { key: string; label: string; meaning: string }[];
  /** The „Wegwahl“ choices this activity offers, as bits of the routing value (core WayChoice.offered). */
  ways: number[];
}

/** Bits of a plan's routing value (core MarkedTrails + WayChoice): level 0…2, then these. */
export const NO_FERRIES = 4, NATURE = 8, LESS_ASPHALT = 16, MORE_ASPHALT = 32;
/** A routing value a code may carry (core MarkedTrails.isValid). */
export const isRouting = (v: number) => Number.isInteger(v) && v >= 0 && v < 64 && (v & 3) !== 3 && (v & 48) !== 48;

/**
 * „Markierten Wegen folgen“ (the app's Settings → Planen, core MarkedTrails, owner 2026-11-27): the level 0 Weniger ·
 * 1 Standard · 2 Mehr and where a pick goes (main.ts: engine + localStorage, the plan routes again).
 */
export interface TrailsHost {
  level(): number;
  pick(level: number): Promise<void>;
  /** „Fähren meiden“ of the open plan (the app's PlanRouteSlice.avoidsFerries), and its switch. */
  ferriesAvoided(): boolean;
  avoidFerries(on: boolean): Promise<void>;
  /** „Wegwahl“ of the open plan: the choice bits set, and a pick – [bit] on or off (0 with [clear] = Standard). */
  ways(): number;
  chooseWays(clear: number, set: number): Promise<void>;
}

/** Where the pace section gets its rows and where a pick goes (main.ts: engine + localStorage). */
export interface PaceHost {
  choices(a: Activity): Promise<PaceChoices>;
  pick(group: 'hike' | 'bike', level: string): Promise<void>;
}

const SAC_KEYS = [
  ['routes_sac_1_name', 'routes_sac_1_text', 'routes_sac_1_short'], ['routes_sac_2_name', 'routes_sac_2_text', 'routes_sac_2_short'],
  ['routes_sac_3_name', 'routes_sac_3_text', 'routes_sac_3_short'], ['routes_sac_4_name', 'routes_sac_4_text', 'routes_sac_4_short'],
  ['routes_sac_5_name', 'routes_sac_5_text', 'routes_sac_5_short'],
];
const SAC = SAC_KEYS.map(([n, d, s]) => [t(n), t(d), t(s)]);

/**
 * A drop-down anchored to the activity chip (owner 2026-10-28: no dialog, no Done): a click on an activity picks it and
 * closes; Hike carries its T1–T5 row in the same list – a T level picks Hike with that level and closes.
 */
export class ActivityPicker {
  private rows: ActivityRow[] = ownRows();
  private box: HTMLDivElement;
  private act: Activity = 'HIKE';
  private sac = 2;
  /** The group the switch shows: Wandern (true) or Rad (false) – opens on the current activity's group. */
  private hike = true;
  private anchor: HTMLElement | null = null;

  private pace: PaceChoices | null = null;

  constructor(private onPick: (a: Activity, sac: number) => void, private paceHost?: PaceHost, private trailsHost?: TrailsHost) {
    this.box = document.createElement('div');
    this.box.className = 'actmenu';
    this.box.id = 'activityMenu';
    this.box.setAttribute('role', 'menu');
    this.box.hidden = true;
    this.box.addEventListener('click', (e) => {
      e.stopPropagation();
      const t = e.target as HTMLElement;
      const pace = t.closest<HTMLElement>('[data-pace]')?.dataset.pace;
      if (pace && this.pace && this.paceHost) {
        // a setting, not a pick: the list stays open, the time in the sheet follows (main.ts)
        const group = this.pace.group;
        this.pace.selected = pace;
        this.drawPace();
        this.box.querySelector<HTMLElement>(`[data-pace="${pace}"]`)?.focus();
        this.paceHost.pick(group, pace).catch((err) => console.warn('pace not set', err));
        return;
      }
      const trails = t.closest<HTMLElement>('[data-trails]')?.dataset.trails;
      if (trails != null && this.trailsHost) {
        // a setting, not a pick: the list stays open, the plan routes again (main.ts)
        const l = Number(trails);
        this.drawTrails(l);
        this.box.querySelector<HTMLElement>(`[data-trails="${l}"]`)?.focus();
        this.trailsHost.pick(l).catch((err) => console.warn('marked trails not set', err));
        return;
      }
      if (t.closest('[data-ferries]') && this.trailsHost) {
        // a setting, not a pick: the list stays open, the plan routes again (main.ts)
        const on = !this.trailsHost.ferriesAvoided();
        this.drawTrails(undefined, on);
        this.box.querySelector<HTMLElement>('[data-ferries]')?.focus();
        this.trailsHost.avoidFerries(on).catch((err) => console.warn('avoid ferries not set', err));
        return;
      }
      const asphalt = t.closest<HTMLElement>('[data-asphalt]')?.dataset.asphalt;
      const nature = t.closest('[data-nature]') != null;
      if ((asphalt != null || nature) && this.trailsHost) {
        // a setting of the open plan, not a pick: the list stays open, the plan routes again (main.ts)
        const old = this.trailsHost.ways();
        const clear = nature ? NATURE : LESS_ASPHALT | MORE_ASPHALT, set = nature ? ~old & NATURE : Number(asphalt);
        this.drawTrails(undefined, undefined, (old & ~clear) | set);
        this.box.querySelector<HTMLElement>(nature ? '[data-nature]' : `[data-asphalt="${set}"]`)?.focus();
        this.trailsHost.chooseWays(clear, set).catch((err) => console.warn('way choice not set', err));
        return;
      }
      const g = t.closest<HTMLElement>('[data-group]')?.dataset.group;
      if (g) {
        // the switch only shows the other group (the app's GroupSwitch) – nothing is picked yet
        this.hike = g === 'hike';
        const pace = this.pace;
        this.draw();
        if (pace) { this.pace = pace; this.drawPace(); this.drawTrails(); }
        this.place();
        this.box.querySelector<HTMLElement>(`[data-group="${g}"]`)?.focus();
        return;
      }
      const s = t.closest<HTMLElement>('[data-sac]')?.dataset.sac;
      const a = t.closest<HTMLElement>('[data-act]')?.dataset.act as Activity | undefined;
      // ONE tap on a card chooses and closes (the app's variant C, owner 2026-11-05 / 2026-11-27): a T level = Hike with it
      if (s) this.pick('HIKE', Number(s));
      else if (a) this.pick(a, this.sac);
    });
    this.box.addEventListener('keydown', (e) => { if (e.key === 'Escape') { this.close(); this.anchor?.focus(); } });
    document.addEventListener('click', (e) => {
      if (!this.box.hidden && !this.box.contains(e.target as Node) && !this.anchor?.contains(e.target as Node)) this.close();
    });
  }

  setRows(rows: ActivityRow[]) { this.rows = rows; }
  row(a: Activity) { return this.rows.find((r) => r.key === a); }
  /** The six with their names (Meine Touren's activity filter and activity line). */
  allRows(): ActivityRow[] { return this.rows; }
  get isOpen() { return !this.box.hidden; }

  /** Opens under [anchor] (the chip); a second click on the chip closes it. */
  toggle(anchor: HTMLElement, a: Activity, sac: number) {
    if (this.isOpen) { this.close(); return; }
    this.anchor = anchor;
    this.act = a; this.sac = sac; this.hike = a === 'HIKE';
    this.draw();
    this.loadPace(a);
    document.body.append(this.box);
    this.box.hidden = false;
    this.place();
    this.follow();
    anchor.setAttribute('aria-expanded', 'true');
    this.box.querySelector<HTMLElement>('[aria-checked="true"]')?.focus();
  }

  /**
   * Under the chip; on a phone (sheet at the bottom) above it when there is more room there. The list never covers the
   * chip: when it is taller than the room on its side (the pace section arrives a moment later and makes it taller –
   * it pushed the list up over the chip on an 800 px window), it scrolls inside instead of moving.
   */
  private place() {
    const anchor = this.anchor;
    if (!anchor) return;
    const r = anchor.getBoundingClientRect(), gap = 6, edge = innerWidth <= 700 ? 12 : 8;
    this.box.style.maxHeight = '';
    const h = this.box.scrollHeight;
    const roomBelow = innerHeight - r.bottom - gap - edge, roomAbove = r.top - gap - edge;
    const below = h <= roomBelow || roomBelow >= roomAbove;
    const room = Math.max(0, below ? roomBelow : roomAbove);
    this.box.style.maxHeight = room + 'px';
    this.box.style.left = Math.max(edge, Math.min(r.left, innerWidth - this.box.offsetWidth - edge)) + 'px';
    this.box.style.top = (below ? r.bottom + gap : r.top - gap - Math.min(h, room)) + 'px';
  }

  /**
   * The chip can move while the list is open: a setting in the list re-routes, and the sheet above the chip grows or
   * shrinks (the „Fähren gemieden“ line comes and goes, the difficulty changes). The list follows the chip, so it never
   * lies over it (train 0050: the list covered the chip after „Fähren meiden“, the chip could not close it).
   */
  /** The newest follow loop: closed and opened again within one frame, the older loop ends (one loop at a time). */
  private followRun = 0;
  private follow() {
    let last = '';
    const run = ++this.followRun;
    const step = () => {
      if (run !== this.followRun || this.box.hidden || !this.anchor) return;
      const r = this.anchor.getBoundingClientRect();
      const now = `${r.left},${r.top},${r.bottom},${innerWidth},${innerHeight}`;
      if (last && now !== last) this.place();
      last = now;
      requestAnimationFrame(step);
    };
    requestAnimationFrame(step);
  }

  close() {
    this.box.hidden = true;
    this.anchor?.setAttribute('aria-expanded', 'false');
  }

  private pick(a: Activity, sac: number) { this.close(); this.onPick(a, sac); }

  /** The pace section of the current activity's group (Hiking, or Cycling · <bike>), from the engine. */
  private loadPace(a: Activity) {
    if (!this.paceHost) return;
    this.paceHost.choices(a).then((c) => {
      if (this.act !== a || this.box.hidden) return;
      this.pace = c;
      this.drawPace();
      this.drawTrails(); // now with the choices this activity offers
      this.place();
    }).catch((err) => console.warn('pace choices not loaded', err));
  }

  /** „Wegwahl“ under the pace (the app's Settings → Planen, same words): asphalt and nature where the activity offers them,
   *  „Wanderrouten folgen“ on foot / „Radrouten folgen“ on a bike (owner 2026-11-27), „Fähren meiden“. */
  private drawTrails(level = this.trailsHost?.level() ?? 1, ferries = this.trailsHost?.ferriesAvoided() ?? false, ways = this.trailsHost?.ways() ?? 0) {
    if (!this.trailsHost) return;
    let sec = this.box.querySelector<HTMLDivElement>('#trailsRow');
    if (!sec) { sec = document.createElement('div'); sec.id = 'trailsRow'; sec.className = 'pacerow'; this.box.insertBefore(sec, this.box.querySelector('.actdone')); }
    const words = ['settings_trails_less', 'settings_trails_standard', 'settings_trails_more'].map((k) => t(k));
    const seg = (title: string, data: string, rows: [number, string][], on: number) =>
      `<div class="seg" role="group" aria-label="${esc(title)}">${rows.map(([v, w]) =>
        `<button data-${data}="${v}" role="menuitemradio" aria-checked="${v === on}" class="${v === on ? 'on' : ''}">${esc(w)}</button>`).join('')}</div>`;
    const sw = (data: string, title: string, text: string, on: boolean) =>
      `<button data-${data} class="switchrow" role="menuitemcheckbox" aria-checked="${on}"><span>${esc(title)}${text ? `<span class="muted small">${esc(text)}</span>` : ''}</span><span class="switch${on ? ' on' : ''}" aria-hidden="true"></span></button>`;
    const offered = this.pace?.ways ?? [];
    const asphalt = ([[LESS_ASPHALT, words[0]], [0, words[1]], [MORE_ASPHALT, words[2]]] as [number, string][]).filter(([v]) => v === 0 || offered.includes(v));
    const picked = ways & (LESS_ASPHALT | MORE_ASPHALT);
    const title = t(this.act === 'HIKE' ? 'settings_trails_hike' : 'settings_trails_bike');
    sec.innerHTML = `<div class="groupname">${esc(t('settings_group_ways'))}</div>
      ${asphalt.length > 1 ? `<div class="wayhead"><b>${esc(t('settings_ways_asphalt'))}</b></div>
      ${seg(t('settings_ways_asphalt'), 'asphalt', asphalt, offered.includes(picked) ? picked : 0)}` : ''}
      ${offered.includes(NATURE) ? sw('nature', t('settings_ways_nature'), t('settings_ways_nature_text'), (ways & NATURE) !== 0) : ''}
      <div class="pacehead"><b>${esc(title)}</b></div>
      ${seg(title, 'trails', words.map((w, i) => [i, w]), level)}
      ${sw('ferries', t('route_avoid_ferries'), '', ferries)}`;
  }

  private drawPace() {
    let sec = this.box.querySelector<HTMLDivElement>('#paceRow');
    if (!this.pace) { sec?.remove(); return; }
    if (!sec) { sec = document.createElement('div'); sec.id = 'paceRow'; sec.className = 'pacerow'; this.box.insertBefore(sec, this.box.querySelector('#trailsRow') ?? this.box.querySelector('.actdone')); }
    const c = this.pace, on = c.levels.find((l) => l.key === c.selected) ?? c.levels[2];
    sec.innerHTML = `<div class="pacehead"><b>${esc(c.title)}</b> <span class="muted small">${esc(c.groupLabel)}</span></div>
      <div class="seg" role="group" aria-label="${esc(c.title + ' – ' + c.groupLabel)}">${c.levels.map((l) =>
        `<button data-pace="${l.key}" role="menuitemradio" aria-checked="${l.key === on.key}" class="${l.key === on.key ? 'on' : ''}" title="${esc(l.label + ' – ' + l.meaning)}">${esc(l.label)}</button>`).join('')}</div>
      <div class="muted small" id="paceMeaning">${esc(on.label)} · ${esc(on.meaning)}</div>`; // no intro (the app's PaceSection, owner 2026-11-27)
  }

  /**
   * The app's activity picker, variant C (owner 2026-11-27, ui/ActivityPicker.kt on feat/next-round-2): „Aktivität“, a
   * switch Rad | Wandern, under it only that group's cards – the five bikes (icon, name, one line) or the five hiking
   * levels (T badge, name, one short line, read before the click); the chosen card has a green edge on light green.
   * Pace and „Wanderrouten / Radrouten folgen“ stay below (the planner keeps them in the same list).
   */
  private draw() {
    this.pace = null;
    const hikeRow = this.row('HIKE');
    const half = (g: 'bike' | 'hike', label: string) => {
      const on = (g === 'hike') === this.hike;
      return `<button data-group="${g}" role="tab" aria-selected="${on}" class="${on ? 'on' : ''}">${activityIcon(g === 'hike' ? 'HIKE' : 'BIKE_TOURING')}<span>${esc(label)}</span></button>`;
    };
    const cards = this.hike
      ? [1, 2, 3, 4, 5].map((n) => {
        const [name, text, short] = SAC[n - 1];
        const sel = this.act === 'HIKE' && n === this.sac;
        return `<button data-sac="${n}" role="menuitemradio" aria-checked="${sel}" class="actcard${sel ? ' on' : ''}" title="T${n} · ${esc(name)} – ${esc(text)}" aria-label="${esc(t('routes_sac_button_desc', n, name))}">
          <span class="tbadge">T${n}</span><span class="txt"><b>${esc(name)}</b><span class="muted small">${esc(short)}</span></span></button>`;
      }).join('')
      : this.rows.filter((r) => r.key !== 'HIKE').map((r) => {
        const on = r.key === this.act;
        return `<button data-act="${r.key}" role="menuitemradio" aria-checked="${on}" class="actcard${on ? ' on' : ''}">
          ${activityIcon(r.key)}<span class="txt"><b>${esc(r.label)}</b><span class="muted small">${esc(r.line)}</span></span></button>`;
      }).join('');
    this.box.innerHTML = `<div class="acthead"><b>${esc(t('routes_activity_title'))}</b></div>
      <div class="actswitch" role="tablist">${half('bike', t('web_activity_group_bike'))}${half('hike', hikeRow?.label ?? 'Hike')}</div>
      <div class="actcards">${cards}</div>`;
    this.drawTrails();
  }
}

