// "My routes" and the Phone window (web planner phase 2, docs/design/web-sync.md; what they show: §14.6). Saved
// routes live in this browser in folders – one per paired phone, plus "Without phone" (owner order A-017) – and, after
// Save, on the phone, end-to-end encrypted through the mailbox. Conflict copies show as "… (copy)" / "… (Kopie)".
import { esc } from './html';
import qrcode from 'qrcode-generator';
import { NONE, pillState, refusedText, shownTitle, type BinnedRoute, type PlanSync, type SavedPlan, type SyncStatus } from './sync';
import { icon } from './icons';
import { t, tp, locale, distance } from './i18n';
import { problem } from './diag';
import { oldLength, planKey, trackKey, statsOf, statsText, type PlanStats } from './planstats';
import { fitShape, shapeOf, lineOnly, shapeSvg, type Seg } from './routeshape';
import { recentPlans, binnedPlans, afterSaved, toBin, restoreRecent, savedRestored, renameRecent, recentRow, daysLeft, zuletztReady, BIN_DAYS, type RecentPlan } from './recent';
import { sortRoutes, sortChipsHtml, sortChoice, searchNames, type SortText } from './routesort';
import { slice, slicesReady, numOf, type SaveAsk, type SaveWrite } from './slices';
import { filterSaved, keepActivity, favouritesPill, favChipHtml, actChipHtml, actMenuHtml, starHtml, activityLineHtml } from './routefilter';
import { thumbKey, type RouteThumbs } from './routethumbs';
import type { Activity } from './engine/types';
import type { ActivityRow } from './activity';
import { prefGet, prefSet } from './prefs';
import { floatDialog } from './floatcard';

export interface PlanHost {
  /** Meine Touren's map pictures (routethumbs.ts); none = every row keeps its drawn line. */
  thumbs?: RouteThumbs;
  /** The planning activity: the activity filter's preset each time Meine Touren opens (app 21dcc5f5 / 82167d11). */
  activity?(): Activity;
  /** The six activities with the app's names (chip / label) for the filter and the rows' activity line. */
  activityRows?(): ActivityRow[];
  /** The plan codes [saved] and [other] have exactly the same points (lat/lon – RouteRules.isUnsaved); none = never. */
  samePoints?(saved: string, other: string): Promise<boolean>;
  /** The current plan as a plan code + its title, or null when there is nothing to save. */
  current(): Promise<{ code: string; title: string | null } | null>;
  /** The saved plan the page shows now (to save a new version of it), or null. */
  openId(): string | null;
  /** Its stored plan code when it was opened / last saved here (sync/SaveRule: changed meanwhile → save as a copy). */
  openedCode(): string | null;
  /** One of the app's shared rules in the engine (route names, SaveRule – the worker's CALLS). */
  engineCall(fn: string, ...args: (string | number)[]): Promise<string>;
  /** A calm line where the user acted (the sheet's status line). */
  note(text: string): void;
  /** The folder the shown saved route belongs to (the open folder for a new route). */
  openFolder(): string;
  /** Shows [plan] from [folder] (a route, or a synced GPX track). */
  open(plan: SavedPlan, folder: string): void;
  /** A name proposal for a new saved plan ("Algund → Meran", the app's RouteNamer), "" when none fits. */
  suggestName(): Promise<string>;
  /** The plan link's title while the plan still has the link's points (the app's linkTitle), else null. */
  linkTitle(): string | null;
  /** The plan was saved as [p] in [folder] – the page shows "Saved as …". */
  saved(p: SavedPlan, folder: string): void;
  /** My routes → ⋮ → Export GPX: [p] from [folder] as a GPX file (a route is opened and planned first). */
  exportGpx(p: SavedPlan, folder: string): void;
  /** My routes → ⋮ → Share plan: [p]'s link and QR code (the sheet's Share dialog). */
  share(p: SavedPlan): void;
  /** Öffnen → GPX importieren: the file picker (gpximport.ts). */
  importGpx(): void;
  /** Meine Touren → Zuletzt → a click: that plan on the map (recent.ts). */
  openRecent(r: RecentPlan): void;
  /** The saved plan just made from Zuletzt (shown „✓ Gerade gespeichert“ once), null = none. */
  justSaved(): string | null;
  setJustSaved(id: string): void;
  /**
   * The plan on the map for Meine Touren (the app's LivePlan): null = an empty map. [savedId] / [savedFolder] = the saved
   * route it is, [recentId] = the Zuletzt entry it came from, [pointsKey] = its points (a Zuletzt plan with the same is
   * this plan), [unsaved] = it differs from its last save, [canSave] = two points at least; its numbers and line when routed.
   */
  live(): { title: string | null; points: number; savedId: string | null; savedFolder: string | null; recentId: string | null;
    pointsKey: string; unsaved: boolean; canSave: boolean; stats: PlanStats | null; segs: Seg[] | null } | null;
  /** Speichern of the plan on the map (the plan bar's Save). */
  saveLive(): Promise<void>;
  /** Zuletzt → ⋮ → GPX exportieren: the plan comes on the map, is planned, and its GPX is saved. */
  exportRecent(r: RecentPlan): void;
  /** A saved track → ⋮ → Als Plan übernehmen: the track on the map, then the plan from it. */
  planFrom(p: SavedPlan, folder: string): void;
  /**
   * A saved plan's line and numbers worked out quietly (main.ts quietLine – only on routing data already in this page,
   * nothing downloaded): 'kept' = its row has them now, 'later' = not here now, 'never' = no real route from it.
   */
  quietLine?(code: string): Promise<'kept' | 'later' | 'never'>;
  /** A track's line and numbers from the track itself (main.ts quietTrack): no routing, no data needed. */
  quietTrack?(p: SavedPlan): Promise<'kept' | 'later' | 'never'>;
}

let openDialog: HTMLDialogElement | null = null;
/** Line keys whose quiet line gave no real route on this page (a straight piece, a gap; a track without a line): not tried again until a reload. */
const quietNever = new Set<string>();
/** The pause between two quiet lines (the list stays answerable; the app's thumbnails wait 400 ms). */
const QUIET_PAUSE_MS = 300;

/**
 * A failed write in My routes (IndexedDB quota, a storage reset, Safari private mode – review 2026-11-01, web M11): one
 * red line at the top of the list where the user acted, the detail for the diagnostics. Never silent.
 */
function failLine(d: HTMLElement, text: string, e: unknown) {
  problem('sync', text, e, 'error');
  let el = d.querySelector<HTMLElement>('.failline');
  if (!el) {
    el = document.createElement('p');
    el.className = 'notice failline'; el.setAttribute('role', 'alert');
    d.querySelector('#planList')?.before(el);
  }
  el.textContent = '⚠ ' + text;
}

/**
 * Asks the browser to keep this page's storage (review 2026-11-01, web H5): without it Safari may clear routes kept
 * only here after 7 days without a visit, and other browsers under disk pressure. Firefox shows this as a question,
 * so it comes only on the first Save ever in this browser, and only while the storage is not kept yet – never on
 * opening, never again after an answer (owner 2026-12-13). Chrome decides silently.
 */
const PERSIST_KEY = 'onpath.persistAsked';
let persistAsked = false;
function askPersist() {
  if (persistAsked) return;
  persistAsked = true;
  if (prefGet(PERSIST_KEY)) return; // storage blocked: asked at most once on this page
  const st = navigator.storage;
  if (!st?.persist) return;
  const remember = () => { prefSet(PERSIST_KEY, '1'); };
  void (async () => {
    try {
      if (await st.persisted?.()) { remember(); return; }
      remember(); // before the question: „Blockieren“ without „Diese Entscheidung merken“ must not bring it back
      if (!(await st.persist())) problem('sync', 'the browser did not grant persistent storage (routes may be cleared by it)');
    } catch (e) { problem('sync', 'persistent storage not asked', e); }
  })();
}

/** On the floating card (floatcard.ts), which also takes it off the page. */
function dialog(cls: string, html: string): HTMLDialogElement {
  openDialog?.close();
  const d = document.createElement('dialog');
  d.className = 'share ' + cls;
  document.body.append(d);
  d.addEventListener('close', () => { if (openDialog === d) openDialog = null; });
  openDialog = d;
  floatDialog(d, html);
  return d;
}

/** A date as the app writes it in My routes (its common_date pattern: "30. Okt. 2026" / "30 Oct 2026"). */
/**
 * The short month as it reads inside a date, like the app's SimpleDateFormat "MMM" ("Okt." with its dot in German –
 * Intl's month alone gives the standalone "Okt"; owner 2026-10-31).
 */
export function shortMonth(d: Date): string {
  return new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'short', year: 'numeric' }).formatToParts(d).find((p) => p.type === 'month')?.value ?? '';
}

export function appDate(ms: number): string {
  const d = new Date(ms), month = shortMonth(d);
  return t('common_date').replace(/yyyy|MMM|d/g, (k) => (k === 'yyyy' ? String(d.getFullYear()) : k === 'MMM' ? month : String(d.getDate())));
}
const titleOf = (p: { title: string | null }) => shownTitle(p.title, t('web_route_default_name'));

/** "3 days ago" / "vor 3 Tagen", "2 min. ago" / "vor 2 Min." (Intl, the page's language); under a minute "just now". */
export function ago(ms: number, now = Date.now()): string {
  const s = Math.max(0, now - ms) / 1000;
  if (s < 60) return t('web_ago_now');
  const rtf = new Intl.RelativeTimeFormat(locale, { numeric: 'always', style: 'short' });
  if (s < 3600) return rtf.format(-Math.floor(s / 60), 'minute');
  if (s < 86400) return rtf.format(-Math.floor(s / 3600), 'hour');
  return rtf.format(-Math.floor(s / 86400), 'day');
}

/**
 * Green while the phone synced within this time, yellow after it (owner 2026-11-12, "like WhatsApp Web – yellow = just
 * pair again, done"). The app syncs only while it is open (start, coming back, every minute in My tours – never in the
 * background, PlanSync.kt), so a day or two without OnPath is normal; 3 days of silence on a phone that is used means
 * the pairing is likely gone there (field 2026-11-12: a reinstall keeps no pairing, web-sync.md) – the window
 * then says so in one sentence with one button, "Pair again".
 */
export const PHONE_FRESH_MS = 3 * 86_400_000;
/** "Nothing new from the phone" after a click on Sync now: the phone not seen for this long. */
const days = (seen: number, now: number) => Math.max(1, Math.floor((now - seen) / 86_400_000));

export interface PhoneState { kind: 'none' | 'fresh' | 'stale'; head: string; why: string }
/**
 * The phone in three states (header dot + tooltip, top of the Phone window): not paired (grey), paired and the phone
 * synced lately (green), paired but the phone has not synced for [PHONE_FRESH_MS] (amber). A host without appSeen (or
 * a pairing of two browsers): green with when this browser synced – no amber without knowing the phone's time.
 */
export function phoneState(s: SyncStatus, now = Date.now()): PhoneState {
  if (!s.paired) return { kind: 'none', head: t('web_pair_phone'), why: t('web_phone_why') };
  const who = s.phone ?? s.devices.map((d) => d.name).join(', ');
  if (!who) return { kind: 'stale', head: t('web_sync_paired') + ' · ' + t('web_sync_no_phone_yet'), why: t('web_phone_stale_why') };
  if (s.phoneSeen != null) {
    return now - s.phoneSeen <= PHONE_FRESH_MS
      ? { kind: 'fresh', head: t('web_phone_fresh', ago(s.phoneSeen, now)), why: t('web_sync_paired_with', who) }
      : { kind: 'stale', head: tp('web_phone_away_text', days(s.phoneSeen, now), days(s.phoneSeen, now)), why: '' };
  }
  return { kind: 'fresh', head: s.lastSync ? t('web_phone_browser_synced', ago(s.lastSync, now)) : t('web_sync_paired'), why: t('web_sync_paired_with', who) };
}

/**
 * The header's Phone button (§14.6): not paired "Pair phone"; paired the phone's name with the dot of [phoneState] and a
 * small second line – the state, not a time (Chriss 2026-12-06 19:08 „Zustand statt Knopf“): „Handy verbunden“, or „2 Touren
 * sind noch nicht auf dem Handy.“ while the phone has not fetched them ([SyncStatus.notOnPhone]); „last 3 days ago“ (amber)
 * when the phone was away long. The exact time stands in the Phone window.
 */
export function phonePill(s: SyncStatus, now = Date.now()): { kind: PhoneState['kind']; name: string; sub: string; state: string } {
  const kind = phoneState(s, now).kind;
  if (!s.paired) return { kind, name: t('web_pair_phone'), sub: '', state: '' };
  const name = s.phone ?? (s.devices.map((d) => d.name).join(', ') || t('web_folder_phone'));
  const seen = s.phoneSeen ?? s.lastSync;
  // „not connected for 3 days“ (amber) goes first; then when the sent tours reach the phone (Chriss 2026-12-13, variant A):
  // (a) „in about a minute“ with a quiet wait ring, (b) „next time OnPath opens“, (c) „✓ All tours on the phone“
  if (kind === 'stale' && seen != null) return { kind, name, sub: tp('web_phone_away', days(seen, now), days(seen, now)), state: 'away' };
  const state = pillState(s, now);
  const n = s.notOnPhone;
  const sub = state === 'waiting' ? tp('web_sync_not_on_phone', n, n) : state === 'soon' ? tp('web_pill_soon', n, n)
    : state === 'later' ? tp('web_pill_next_open', n, n) : t('web_pill_all_on_phone');
  return { kind, name, sub, state };
}

/** The app's RoutesTab.search (routesort.ts – the slice): every word of [query] is in the name; blank = everything. */
export const searchPlans = <T extends { title: string | null }>(plans: T[], query: string): T[] => searchNames(plans, query, titleOf);

/**
 * The app's RouteRowActions (owner 2026-11-07 09:40): every action in exactly one place. Zuletzt: Planen · Speichern ·
 * Löschen on the row, ⋮ only Umbenennen · GPX exportieren. The plan on the map: a tap goes back to it, Speichern on the
 * row when it can be saved, no ⋮. Gespeichert: the clean list – tile + name + facts + ›, every action in ⋮. A row tap (or
 * its tile) opens the plan at once – the planner has no large overview (owner 2026-11-13: „das brauchen wir im Browser
 * nicht, weil wir direkt in die Route springen“). „Los geht's“ is the phone's (no tour here).
 */
export type RowAction = 'plan' | 'save' | 'delete' | 'planFrom' | 'rename' | 'copy' | 'export' | 'share';
export interface RowSpec { inline: RowAction[]; menu: RowAction[]; chevron: boolean }
export function rowActions(section: 'live' | 'draft' | 'saved', kind: 'plan' | 'track', o: { liveMarked?: boolean; canSaveLive?: boolean; points?: number } = {}): RowSpec {
  if (section === 'live') return { inline: o.canSaveLive ? ['save'] : [], menu: [], chevron: false };
  if (section === 'draft') return { inline: ['plan', 'save', 'delete'], menu: ['rename', 'export'], chevron: false };
  const menu: RowAction[] = [];
  if (kind === 'plan' && !o.liveMarked) menu.push('plan');
  if (kind === 'track') menu.push('planFrom');
  menu.push('rename');
  if (kind === 'plan') menu.push('copy');
  menu.push('export');
  if (kind === 'plan' && (o.points ?? 2) >= 2) menu.push('share');
  menu.push('delete');
  return { inline: o.liveMarked && o.canSaveLive ? ['save'] : [], menu, chevron: !o.liveMarked };
}

/** The menu items' older class names (the smokes and screenshots address them). */
const MENU_CLASS: Record<RowAction, string> = { plan: 'planit', save: 'msave', delete: 'del', planFrom: 'planfrom', rename: 'rename', copy: 'copy', export: 'export', share: 'sharerow' };
/** The tile's size (the app's L1 map tile, ThumbRules.TILE_DP 84 dp; the drawn line inside 8 px less – RoutePreviewTile). */
const TILE = 84;
/**
 * A row's tile: its map picture when one is there ([pic], routethumbs.ts – the app's L1), else the route's shape on paper
 * (until the picture comes), else the kind's sign (no line known here – no picture either).
 */
function tileHtml(segs: Seg[] | null, kind: 'plan' | 'track', pale: boolean, pic: string | null): string {
  if (pic && segs) return `<span class="tileface pic">${picHtml(pic, pale)}</span>`;
  const s = segs ? fitShape(segs, TILE - 8, TILE - 8, 8) : null;
  const inner = s ? shapeSvg(s, TILE - 8, TILE - 8, { width: 3, dot: 3.5, pale })
    : `<span class="kindic${pale ? ' pale' : ''}">${icon(kind === 'track' ? 'fileOpen' : 'route', 24)}</span>`;
  return `<span class="tileface">${inner}</span>`;
}
/** The map picture (a draft's at 0.6, as the app). Decoration only: the row's own button names the route. */
const picHtml = (url: string, pale: boolean) => `<img class="thumb${pale ? ' pale' : ''}" src="${url}" alt="" width="${TILE}" height="${TILE}" draggable="false">`;

/** One thing in the list: a saved route / track, a Zuletzt plan or the plan on the map. */
interface Item {
  section: 'live' | 'draft' | 'saved';
  id: string; kind: 'plan' | 'track'; title: string; at: number;
  stats: PlanStats | null; segs: Seg[] | null; code: string | null;
  saved?: SavedPlan; recent?: RecentPlan;
  /** Its line's key in this browser (planKey / trackKey – the map picture's key); null = the plan on the map. */
  lineKey: string | null;
  /** The activity line (the app's ActivityLine): activity, T level, round trip; none for the plan on the map (as the app). */
  facts: { activity: string | null; sac: number; roundTrip: boolean; days?: number | null } | null;
}

/**
 * What holds while Meine Touren is open (app 82167d11, owner 2026-11-13 „Das ist wichtig“: it opens the same way every
 * time): the sort – „Neueste zuerst“ at each opening, a choice holds while it is open (no longer kept in this browser) –
 * and the activity filter, preset with the planning activity at each opening. The Favoriten pill is kept while the page
 * is open (the app: while it runs – routefilter.ts).
 */
let openSort: SortText = '';
let openAct: Activity | null = null;

/**
 * Meine Touren (the app's My routes, owner 2026-11-07): ZULETZT – exactly one row (owner 2026-11-12, recent.ts): the
 * plan on the map („In Bearbeitung“, + „Gespeichert“ when saved as it is), else the draft or the saved route worked on
 * last –, then GESPEICHERT; a Papierkorb (this browser's drafts and the saved routes deleted without a phone) behind its button. A row: the route's preview tile
 * (a tap on it opens the plan like the row), the name, „Plan · 30. Okt. 2026“, the facts (km · ↑ · time when this browser
 * knows them), on the right where it lies (🖥 this browser, 📱 the phone) and ⋮ / ›. Actions per [rowActions]. The app's search over everything and,
 * under it, its sort chips (routesort.ts): they order Gespeichert; Zuletzt is one row and stays as it is.
 * Bold = changed here and not on the phone yet. Follows the sync live.
 */
export async function myPlansDialog(sync: PlanSync, host: PlanHost, again = false) {
  // each opening the same way (app 82167d11): Neueste zuerst, the activity filter on the planning activity; [again] = the
  // list comes back by itself while it is open (a copy saved, a Zuletzt plan saved) – what was chosen holds
  // the sort is the app's slice's (RoutesState.open: Neueste zuerst at each opening; a choice holds while it is open)
  await Promise.all([zuletztReady(), slicesReady()]); // the page start's Zuletzt clean-up first, the slices there
  const sorted = slice<string>('routesOpen', !again);
  openSort = sorted ?? (again ? openSort : '');
  if (!again) openAct = host.activity?.() ?? null;
  const actRows = () => host.activityRows?.() ?? [];
  const d = dialog('plans mid', `
    <h2 id="plansTitle">${esc(t('routes_title'))}</h2>
    <label class="plansearch" hidden><span class="sic">${icon('search', 20)}</span><input id="planSearch" type="search" autocomplete="off"
      placeholder="${esc(t('routes_search_hint'))}" aria-label="${esc(t('routes_search_hint'))}"><button id="planSearchClear" class="iconbtn" hidden
      aria-label="${esc(t('search_clear_query'))}" title="${esc(t('search_clear_query'))}">${icon('close', 20)}</button></label>
    <div id="planSort" class="sortchips" role="group" hidden></div>
    <div id="actFilterMenu" class="menu actfilter" role="listbox" hidden></div>
    <ul id="planList" class="planlist" aria-labelledby="plansTitle"></ul>
    <div class="row spread"><span class="plansleft"><button id="plansImportGpx" class="textbtn">${icon('fileOpen', 18)}${esc(t('routes_import_gpx'))}</button><button id="plansBin" class="textbtn" hidden>${icon('delete', 18)}${esc(t('common_recycle_bin'))}</button><button id="binBack" class="textbtn" hidden>${esc(t('common_back'))}</button></span><button id="closePlans" class="out">${esc(t('common_close'))}</button></div>`);
  const $ = <T extends HTMLElement>(id: string) => d.querySelector<T>('#' + id)!;
  const closeMenus = () => d.querySelectorAll<HTMLElement>('.rowmenu').forEach((m) => { m.hidden = true; m.previousElementSibling?.setAttribute('aria-expanded', 'false'); });
  d.addEventListener('click', (e) => { if (!(e.target as HTMLElement).closest('.rowmenu, .more')) closeMenus(); });
  // the menu stays fixed: it goes when its row moves – only then. A redraw of the list (its scroll to 0 and back in one
  // task) or the browser scrolling the tapped ⋮ into view sends its scroll event a frame later, after the menu opened,
  // with the list where it was (sync-smoke 2026-11-14: the menu closed again at once)
  let menuScroll = 0;
  $('planList').addEventListener('scroll', () => { if (Math.abs($('planList').scrollTop - menuScroll) > 2) closeMenus(); });

  let query = '';
  const search = $<HTMLInputElement>('planSearch');
  search.addEventListener('input', () => { query = search.value; $('planSearchClear').hidden = !query; render(); });
  $('planSearchClear').onclick = (e) => { e.preventDefault(); search.value = ''; query = ''; $('planSearchClear').hidden = true; search.focus(); render(); };
  $('plansImportGpx').onclick = () => { d.close(); host.importGpx(); };
  // the chips (the app's former RouteSortChips with its leading „☆ Favoriten“ and the activity filter – Favourites.kt,
  // ActivityFilter.kt): a new order or filter starts at the top of the list; every choice filters at once
  const chips = $('planSort');
  const actMenu = $('actFilterMenu');
  const drawChips = () => {
    chips.innerHTML = favChipHtml(favouritesPill.get()) + actChipHtml(openAct, actRows()) + sortChipsHtml(openSort);
  };
  drawChips();
  // a chip's choice changes no route: the list is drawn again from what was read last, in the same task (never a moment of
  // the old rows or none – routes-smoke „× on the set filter“). Every change of the routes themselves reads anew (render);
  // a star sets its row's object in place, so the kept list has it too
  const toTop = () => {
    if (shown && !binMode && shown.folder === sync.open) { paint(shown); $('planList').scrollTop = 0; return; }
    void render().then(() => { $('planList').scrollTop = 0; });
  };
  const closeActMenu = () => { actMenu.hidden = true; chips.querySelector('.actchip')?.setAttribute('aria-expanded', 'false'); };
  chips.addEventListener('click', (e) => {
    const el = e.target as HTMLElement;
    // a set filter's ×: the filter goes (Favoriten off, the activity „Alle“)
    if (el.closest('.favclear')) { favouritesPill.set(false); drawChips(); chips.querySelector<HTMLButtonElement>('.favchip')?.focus(); toTop(); return; }
    if (el.closest('.actclear')) { closeActMenu(); openAct = null; drawChips(); chips.querySelector<HTMLButtonElement>('.actchip')?.focus(); toTop(); return; }
    if (el.closest('.favchip')) {
      favouritesPill.set(!favouritesPill.get());
      drawChips(); chips.querySelector<HTMLButtonElement>('.favchip')?.focus();
      toTop(); return;
    }
    const ac = el.closest<HTMLButtonElement>('.actchip');
    if (ac) {
      e.stopPropagation();
      if (!actMenu.hidden) { closeActMenu(); return; }
      closeMenus();
      actMenu.innerHTML = actMenuHtml(openAct, actRows());
      actMenu.hidden = false; ac.setAttribute('aria-expanded', 'true');
      // under its chip, fixed (the scrolling chip row never cuts it off), inside the window
      const r = ac.getBoundingClientRect(), w = actMenu.offsetWidth, h = actMenu.offsetHeight;
      actMenu.style.left = Math.max(8, Math.min(r.left, innerWidth - w - 8)) + 'px';
      actMenu.style.top = Math.max(8, Math.min(r.bottom + 4, innerHeight - h - 8)) + 'px';
      actMenu.querySelector<HTMLButtonElement>('[aria-selected="true"]')?.focus({ preventScroll: true });
      return;
    }
    const b = el.closest<HTMLButtonElement>('.sortchip[data-key]');
    if (!b) return;
    const tapped = slice<string>('routesTapSort', b.dataset.key!); // RouteSort.tap on the slice's sort
    if (tapped) openSort = tapped;
    drawChips(); chips.querySelector<HTMLButtonElement>(`[data-key="${sortChoice(openSort)?.key ?? b.dataset.key}"]`)?.focus();
    toTop();
  });
  actMenu.addEventListener('click', (e) => {
    e.stopPropagation();
    const b = (e.target as HTMLElement).closest<HTMLButtonElement>('.actpick');
    if (!b) return;
    openAct = b.dataset.act === 'ALL' ? null : (b.dataset.act as Activity);
    closeActMenu(); drawChips(); chips.querySelector<HTMLButtonElement>('.actchip')?.focus();
    toTop();
  });
  actMenu.addEventListener('keydown', (e) => { if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); closeActMenu(); chips.querySelector<HTMLButtonElement>('.actchip')?.focus(); } });
  d.addEventListener('click', (e) => { if (!actMenu.hidden && !(e.target as HTMLElement).closest('.actfilter, .actchip')) closeActMenu(); });
  let chipsPlaced = false;
  /** When the list opens the chosen chip is in view, with a bit of the chip before it showing (the app's PEEK_DP 40). */
  const placeChips = () => {
    if (chipsPlaced || chips.hidden) return;
    chipsPlaced = true;
    const on = chips.querySelector<HTMLElement>('.sortchip[data-key].on');
    if (on && on.dataset.key !== 'NEWEST' && on.previousElementSibling) chips.scrollLeft = Math.max(0, on.offsetLeft - chips.offsetLeft - 40);
  };
  const justSaved = host.justSaved();
  /** The first row's id at the last render: a route added on top is scrolled into view (the app's ListTop, 4cf68bd7). */
  let firstId: string | null = null;
  const reopen = () => { void myPlansDialog(sync, host, true); };
  const sectionHead = (text: string) => Object.assign(document.createElement('li'), { className: 'sectionhead', role: 'heading', textContent: text.toUpperCase() });
  const label: Record<RowAction, string> = {
    plan: t('routes_overview_plan'), save: t('common_save'), delete: t('common_delete'), planFrom: t('plan_from_track'),
    rename: t('common_rename'), copy: t('plan_save_as_copy'), export: t('common_export_gpx'), share: t('plan_share_plan'),
  };
  const ic: Record<RowAction, Parameters<typeof icon>[0]> = {
    plan: 'route', save: 'save', delete: 'delete', planFrom: 'edit', rename: 'edit', copy: 'copy', export: 'share', share: 'share',
  };
  /** A Zuletzt plan saved from its row: kept in the open folder, it leaves Zuletzt, „✓ Gerade gespeichert“ on it. */
  const saveRecent = async (r: RecentPlan) => {
    const into = sync.open;
    if (!(await roomForTour(sync, host, into))) return;
    let id: string;
    try { id = await sync.save(r.code, storedTitle(r.title), undefined, into); } catch (e) { failLine(d, t('web_save_failed'), e); return; }
    askPersist();
    afterSaved(id, r.id, r.points); // the draft goes for good (the saved route holds it) and the saved route takes the Zuletzt place
    host.setJustSaved(id);
    reopen();
  };
  const openItem = (it: Item) => {
    d.close();
    if (it.section === 'live') return;
    if (it.recent) host.openRecent(it.recent);
    else if (it.saved) { sync.seen(it.saved.id, sync.open); host.open(it.saved, sync.open); }
  };

  const tagHtml = (key: string, cls = '') => `<span class="tag${cls ? ' ' + cls : ''}">${esc(t(key))}</span>`;
  /** [o.tags] = the tags after the name (HTML), [o.mark] = „✓ Gerade gespeichert“ may show on it. */
  const row = (it: Item, spec: RowSpec, folder: string, paired: boolean, o: { tags: string; mark: boolean }): HTMLLIElement => {
    const li = document.createElement('li');
    li.className = 'tourrow ' + it.section; li.dataset.kind = it.kind;
    if (it.section === 'live') li.dataset.live = '1'; else li.dataset.id = it.id; // the plan on the map is no stored row
    const p = it.saved;
    let where = '';
    if (p) {
      const here = !paired || p.mine, phone = paired && p.onPhone;
      li.dataset.where = [here ? 'browser' : '', phone ? 'phone' : ''].filter(Boolean).join('+');
      if (paired && p.dirty) li.classList.add('waiting');
      const w = (cls: string, key: string, ic2: 'monitor' | 'phone') => `<span class="w ${cls}" role="img" title="${esc(t(key))}" aria-label="${esc(t(key))}">${icon(ic2, 18)}</span>`;
      where = `<span class="where">${here ? w('browser', 'web_where_browser', 'monitor') : ''}${phone ? w('phone', 'web_where_phone', 'phone') : ''}</span>`;
    }
    if (it.section === 'live') li.classList.add('current');
    const marked = !!p && o.mark && p.id === justSaved;
    if (marked) li.classList.add('justsaved');
    const tag = o.tags;
    const f = it.facts;
    // the map picture (routethumbs.ts): from memory at once, else the drawn line until it is made – never waited for
    const thumbKeyOf = it.lineKey && it.segs && !lineOnly(it.lineKey) ? thumbKey(it.lineKey, it.segs) : null;
    const pic = thumbKeyOf ? host.thumbs?.cached(thumbKeyOf) ?? null : null;
    // a round trip says so to the screen reader too (the app's ", Rundtour" in the row's label)
    // a multi-day tour (app 73e83067, its TourCard): „6 Tage · 564 km · …“ – N from the plan code's tour part; on the picture
    // the app's DaysBadge (owner 2026-11-27): a plan-blue pill „📅 8 Tage“ top-left. A tap opens the tour with its day table –
    // the planner's day pick (one click on a day = that day, its ›)
    const nDays = f?.days ?? 0;
    const tourDays = nDays > 0 ? tp('multiday_days_count', nDays, nDays) + (it.stats ? ' · ' : '') : '';
    const openLabel = t('routes_open_row', it.title) + (f?.roundTrip ? ', ' + t('plan_round_trip') : '');
    // the app's L1 row (21c0eac1): map tile, name, activity line („Wandern · T2 · ↻ Rundtour“), facts; ⋮ over the star
    const star = p && it.section === 'saved' ? starHtml(!!p.favourite, it.title) : '';
    li.innerHTML = `<div class="rowmain">
      <button class="tile" tabindex="-1" aria-hidden="true">${tileHtml(it.segs, it.kind, it.section === 'draft', pic)}${nDays > 0 ? `<span class="daysbadge">${esc(tp('multiday_days_count', nDays, nDays))}</span>` : ''}</button>
      <button class="open" title="${esc(openLabel)}" aria-label="${esc(openLabel)}"><span class="txt"><span class="nameline"><span class="name">${esc(it.title)}</span>${tag}</span>
        ${f ? activityLineHtml(f.activity, f.sac, f.roundTrip, actRows()) : ''}${it.stats || tourDays ? `<span class="stats">${esc(tourDays + (it.stats ? statsText(it.stats, it.kind === 'plan') : ''))}</span>` : ''}${marked ? `<span class="justsavedline">${esc(t('routes_just_saved'))}</span>` : ''}</span></button>
      ${where}
      <span class="rowside">${spec.menu.length ? `<button class="more iconbtn" aria-haspopup="menu" aria-expanded="false" aria-label="${esc(t('web_route_options'))}" title="${esc(t('web_route_options'))}">${icon('moreVert', 22)}</button>
        <div class="menu rowmenu" role="menu" hidden>${spec.menu.map((a) => `<button class="m-${a} ${MENU_CLASS[a]}${a === 'plan' ? ' planact' : ''}${a === 'delete' ? ' danger' : ''}" role="menuitem">${icon(ic[a], 20)}${esc(label[a])}</button>`).join('')}</div>` : ''}${star}</span>
    </div>${spec.inline.length ? `<div class="rowacts">${spec.inline.map((a) => `<button class="r-${a} ${a === 'plan' ? 'tonal' : a === 'delete' ? 'textbtn danger' : 'textbtn planact'}">${icon(ic[a], 18)}${esc(label[a])}</button>`).join('')}</div>` : ''}`;
    const q = <T extends HTMLElement>(sel: string) => li.querySelector<T>(sel);
    if (thumbKeyOf && !pic && host.thumbs && it.segs) {
      li.dataset.thumb = 'line';
      void host.thumbs.get(thumbKeyOf, it.segs).then((url) => {
        const face = q('.tileface');
        if (!url || !face || !li.isConnected) return;
        face.classList.add('pic'); face.innerHTML = picHtml(url, it.section === 'draft');
        li.dataset.thumb = 'map';
        const credit = li.parentElement?.querySelector<HTMLElement>('li.mapcredit');
        if (credit) credit.hidden = false;
      });
    } else if (pic) li.dataset.thumb = 'map';
    // ☆ on a saved row (FavouriteStar): one tap stars it or takes the star away – at once in the list, then stored and
    // synced like a rename (a star never makes a copy)
    const sb = q<HTMLButtonElement>('.favstar');
    if (sb && p) sb.onclick = async (e) => {
      e.stopPropagation();
      const on = !p.favourite;
      p.favourite = on;
      const fresh = document.createElement('span');
      fresh.innerHTML = starHtml(on, it.title); // at once; the stored state follows with the next render
      const nb = fresh.firstElementChild as HTMLElement;
      sb.className = nb.className; sb.innerHTML = nb.innerHTML;
      for (const a of ['aria-pressed', 'aria-label', 'title']) sb.setAttribute(a, nb.getAttribute(a)!);
      try { await sync.setFavourite(p.id, on, folder); } catch (err) { p.favourite = !on; await render(); failLine(d, t('web_favourite_failed'), err); return; }
      if (favouritesPill.get() && !on) await render(); // the pill on: a row that loses its star leaves the list
    };
    // a row tap – or its tile – opens the plan at once (owner 2026-11-13: „der Planer kann die Tour direkt öffnen“; no
    // large overview in the browser: „das brauchen wir im Browser nicht, weil wir direkt in die Route springen“)
    q('.open')!.onclick = () => openItem(it);
    q('.tile')!.onclick = () => openItem(it);
    const more = q<HTMLButtonElement>('.more');
    if (more) more.onclick = (e) => {
      e.stopPropagation();
      const m = q<HTMLElement>('.rowmenu')!, open = m.hidden;
      closeMenus();
      m.hidden = !open;
      more.setAttribute('aria-expanded', String(open));
      menuScroll = $('planList').scrollTop;
      if (!open) return;
      // fixed at its ⋮ (below it, or above when there is no room) – the scrolling list never cuts it off
      const r = more.getBoundingClientRect(), h = m.offsetHeight, w = m.offsetWidth;
      m.style.left = Math.max(8, r.right - w) + 'px';
      m.style.top = (r.bottom + 4 + h > innerHeight - 8 ? r.top - 4 - h : r.bottom + 4) + 'px';
      // no scroll: the list's scroll closes the menu (the taller L1 rows made the list scroll to the focused item)
      m.querySelector<HTMLButtonElement>('button')?.focus({ preventScroll: true });
    };
    const act = (a: RowAction, fn: () => void | Promise<void>) => {
      for (const b of li.querySelectorAll<HTMLButtonElement>(`.m-${a}, .r-${a}`)) b.onclick = (e) => { e.stopPropagation(); closeMenus(); void fn(); };
    };
    act('plan', () => openItem(it));
    act('save', async () => {
      if (it.section === 'draft' && it.recent) return saveRecent(it.recent);
      d.close(); await host.saveLive(); // the plan on the map (its own row, or the saved route it is)
    });
    act('delete', async () => {
      if (it.recent) { toBin(it.recent.id); render(); return; } // a draft: into the recycle bin, no question, as the app
      if (!p) return;
      // no question either way, as the app (owner 2026-11-06 / 2026-11-15): with a phone its recycle bin is the net (the
      // delete reaches it); without one this browser's recycle bin keeps it 30 days (Wiederherstellen brings it back)
      try { if (folder !== NONE) await sync.remove(p.id, folder); else await sync.toBin(p, folder); }
      catch (e) { await render(); failLine(d, t('web_delete_failed'), e); return; }
      await render(); $('closePlans').focus();
    });
    act('rename', async () => {
      const name = prompt(t('web_plans_new_name'), it.title);
      if (name == null || !name.trim()) return;
      if (it.recent) { renameRecent(it.recent.id, name.trim()); render(); return; }
      if (!p) return;
      const stored = storedTitle(name);
      try { await sync.rename(p.id, stored, folder); } catch (e) { failLine(d, t('web_rename_failed'), e); return; }
      if (p.id === host.openId()) host.saved({ ...p, title: stored }, folder); // "Saved as …" follows the new name
      render();
    });
    act('copy', async () => {
      if (!p) return;
      let failed: unknown = null;
      try { await copyRoute(sync, host, p, folder); } catch (e) { failed = e; } // the name dialog takes My routes' place …
      await myPlansDialog(sync, host, true); // … and My routes comes back, with the copy in it
      if (failed && openDialog) failLine(openDialog, t('web_copy_failed'), failed);
    });
    act('export', () => { d.close(); if (it.recent) host.exportRecent(it.recent); else if (p) host.exportGpx(p, folder); });
    act('share', () => { if (p) { d.close(); host.share(p); } });
    act('planFrom', () => { if (p) { d.close(); host.planFrom(p, folder); } });
    return li;
  };

  // Papierkorb (the app's RecycleBinScreen, My routes ⋮ → Papierkorb – here a button beside „GPX importieren“ while it
  // holds something): this browser's Zuletzt plans that another plan replaced, Löschen or the one-time clean-up sent
  // there, and the saved routes deleted while no phone is paired (owner 2026-11-15 – paired, the phone's bin keeps
  // them). Wiederherstellen: a draft comes back as the Zuletzt plan (the plan there goes in instead), a saved route as a
  // saved route again (same id, name, star – the app's copy name when another route has its name now). After
  // [BIN_DAYS] days a page start removes them, as the line at the top says. No „Jetzt löschen“ (owner 2026-11-15).
  let binMode = false;
  /** Bin rows as the app's RecycleBinScreen: name, „Plan · date · km“, „Gelöscht am … · noch N Tage“, Wiederherstellen. */
  type BinRow = { id: string; title: string; kind: 'plan' | 'track'; at: number; deletedAt: number; statsKey: string; restore: () => Promise<void> };
  const restoreSaved = async (e: BinnedRoute) => {
    const name = titleOf(e);
    try {
      const into = sync.open;
      const taken = (await sync.list(into)).map((x) => titleOf(x));
      // never two routes under one name: the app's copy naming („Name (2)“) when the name is taken meanwhile
      const title = taken.includes(name) ? storedTitle(await copyName(host, name, taken)) : e.title;
      if (!(await sync.restoreFromBin(e.id, title, into))) { problem('routes', `recycle bin: "${name}" could not be restored – it is gone`); return; }
      if (e.kind === 'plan' && host.samePoints) {
        // a draft with its points (planned again meanwhile) gives way – never a draft beside a saved route with them
        const twins: string[] = [];
        for (const r of recentPlans()) if (await host.samePoints(e.plan, r.code)) twins.push(r.id);
        savedRestored(e.id, twins);
      }
    } catch (err) { failLine(d, t('msg_tour_restore_failed', name), err); }
  };
  const renderBin = async () => {
    let saved: BinnedRoute[] = [];
    try { saved = await sync.binnedRoutes(); } catch (e) { problem('routes', 'the recycle bin\'s saved routes could not be read', e); }
    if (!binMode || !d.open) return; // Back or closed meanwhile (see render)
    const ul = $('planList'), now = Date.now();
    const list: BinRow[] = [
      ...binnedPlans().map((r): BinRow => ({ id: r.id, title: r.title, kind: 'plan', at: r.at, deletedAt: r.deletedAt!, statsKey: planKey(r.code),
        restore: async () => {
          if (!restoreRecent(r.id)) problem('routes', `recycle bin: "${r.title}" could not be restored – it is gone`);
          else console.info(`[Problems] TRACE routes: recycle bin → Zuletzt: "${r.title}"`);
        } })),
      ...saved.map((e): BinRow => ({ id: e.id, title: titleOf(e), kind: e.kind, at: e.at, deletedAt: e.deletedAt,
        statsKey: e.kind === 'track' ? trackKey(e.id) : planKey(e.plan), restore: () => restoreSaved(e) })),
    ].sort((a, b) => b.deletedAt - a.deletedAt);
    $('plansTitle').textContent = t('common_recycle_bin');
    search.closest<HTMLElement>('.plansearch')!.hidden = chips.hidden = true;
    $('plansImportGpx').hidden = $('plansBin').hidden = true;
    $('binBack').hidden = false;
    ul.innerHTML = '';
    ul.append(Object.assign(document.createElement('li'), { className: 'muted small binkeep', textContent: t('backup_bin_keep', BIN_DAYS) }));
    if (!list.length) ul.append(Object.assign(document.createElement('li'), { className: 'muted binempty', textContent: t('backup_bin_empty') }));
    for (const r of list) {
      const li = document.createElement('li');
      li.className = 'tourrow binrow'; li.dataset.id = r.id;
      const st = statsOf(r.statsKey), left = daysLeft(r.deletedAt, now);
      const sub = [t(r.kind === 'track' ? 'routes_kind_imported' : 'routes_kind_planned'), appDate(r.at), ...(st ? [distance(st.m)] : [])].join(' · ');
      const gone = t('backup_bin_deleted', appDate(r.deletedAt), left === 0 ? t('backup_bin_removed_next') : tp('backup_bin_days_left', left, left));
      li.innerHTML = `<div class="rowmain"><span class="txt"><span class="nameline"><span class="name">${esc(r.title)}</span></span>
        <span class="muted small sub">${esc(sub)}</span><span class="muted small binwhen">${esc(gone)}</span></span></div>
        <div class="rowacts"><button class="r-restore textbtn">${icon('restore', 18)}${esc(t('common_restore'))}</button></div>`;
      const b = li.querySelector<HTMLButtonElement>('.r-restore')!;
      b.onclick = async () => {
        b.disabled = true; // one restore per tap
        await r.restore();
        await renderBin();
      };
      ul.append(li);
    }
  };
  const showBin = (on: boolean) => {
    binMode = on;
    if (on) { void renderBin().then(() => d.querySelector<HTMLButtonElement>('#binBack')?.focus()); return; }
    $('plansTitle').textContent = t('routes_title');
    $('plansImportGpx').hidden = false; $('binBack').hidden = true;
    void render().then(() => d.querySelector<HTMLButtonElement>('#closePlans')?.focus());
  };
  $('plansBin').onclick = () => showBin(true);
  $('binBack').onclick = () => showBin(false);

  /** What the list is drawn from (the folder's routes, the bin's count, the recent draft's facts) – read from the engine. */
  type Shown = { folder: string; paired: boolean; all: SavedPlan[]; binnedSaved: number; facts: Map<string, Item['facts']> };
  const load = async (): Promise<Shown> => {
    const folder = sync.open, paired = sync.status.paired;
    const all = await sync.list(folder);
    let binnedSaved = 0;
    try { binnedSaved = (await sync.binnedRoutes()).length; } catch (e) { problem('routes', 'the recycle bin\'s saved routes could not be read', e); }
    const facts = new Map<string, Item['facts']>();
    const live = host.live();
    const rr = recentRow(live ? { savedId: live.savedId && all.some((p) => p.id === live.savedId) ? live.savedId : null, unsaved: live.unsaved } : null,
      recentPlans(), all.map((p) => p.id));
    if (rr && !rr.live && 'draft' in rr) facts.set(rr.draft.id, await sync.planFacts(rr.draft.code));
    return { folder, paired, all, binnedSaved, facts };
  };
  /** The list as last read from the engine: a chip's choice (a filter, its ×, the order) draws from it in the same task –
   *  never a moment of the old rows or none – and the fresh read follows. */
  let shown: Shown | null = null;
  // Rows without a line (a plan from the phone this browser never routed – Chriss 2026-12-13 „Warum sind die Bilder immer
  // leer?“): their line and numbers are worked out one after the other while the list is open, in the list's order, only
  // where the routing data is in this page already (host.quietLine) – a row then gets its picture and its numbers. Each
  // plan once per opening; a far-away one keeps its sign (no map loaded unasked). A track has its line in itself
  // (host.quietTrack): it gets line and numbers wherever it is – far away only no map picture (routeshape.ts lineOnly).
  type Quiet = { key: string; open: () => boolean; work: () => Promise<'kept' | 'later' | 'never'> };
  let quietQueue: Quiet[] = [];
  let quietRunning = false;
  const quietTried = new Set<string>();
  // automated browsers only with `window.__quietOn` (like the map pictures' __thumbsOn): the other smokes count on rows
  // that stay without numbers (their sort, their facts)
  const quietAllowed = !navigator.webdriver || !!(window as unknown as { __quietOn?: boolean }).__quietOn;
  const quietFill = (rows: SavedPlan[]) => {
    if (!quietAllowed) return;
    const { quietLine, quietTrack } = host;
    const jobs = rows.flatMap((p): Quiet[] => {
      const key = p.kind === 'track' ? trackKey(p.id) : planKey(p.plan);
      if (p.kind === 'track') return quietTrack && p.track ? [{ key, open: () => !shapeOf(key) || lineOnly(key), work: () => quietTrack(p) }] : [];
      return quietLine && p.plan ? [{ key, open: () => !shapeOf(key) || oldLength(key), work: () => quietLine(p.plan) }] : [];
    }).filter((j) => !quietTried.has(j.key) && !quietNever.has(j.key) && j.open());
    // the rows with nothing yet first, then the tracks that wait only for their map picture and the plans with an old length
    const last = (j: Quiet) => lineOnly(j.key) || (!!shapeOf(j.key) && oldLength(j.key));
    quietQueue = [...jobs.filter((j) => !last(j)), ...jobs.filter(last)];
    if (quietRunning || !quietQueue.length) return;
    quietRunning = true;
    $('planList').dataset.quiet = 'running';
    void (async () => {
      try {
        while (d.open && quietQueue.length) {
          const job = quietQueue.shift()!;
          if (quietTried.has(job.key) || !job.open()) continue;
          quietTried.add(job.key);
          let r: 'kept' | 'later' | 'never';
          try { r = await job.work(); } catch (e) { problem('plan', 'quiet line for My routes not worked out', e); r = 'never'; }
          if (r === 'never') quietNever.add(job.key);
          if (r === 'kept' && d.open) await render(); // its row with picture and numbers (it queues what is still open)
          if (quietQueue.length) await new Promise((res) => setTimeout(res, QUIET_PAUSE_MS));
        }
      } finally {
        quietRunning = false;
        if (d.open) $('planList').dataset.quiet = 'done';
      }
    })();
  };
  const render = async () => {
    if (binMode) { await renderBin(); return; }
    const data = await load();
    // the bin opened meanwhile, or the window closed: a closed one has no ids any more (floatDialog), nothing is drawn into it
    if (binMode || !d.open) return;
    shown = data;
    paint(data);
  };
  const paint = ({ folder, paired, all, binnedSaved, facts }: Shown) => {
    const live = host.live();
    // the plan on the map is that saved row whenever its id is in this folder's list (a pairing moves Without phone's
    // routes into the phone's folder with the same id – the page's savedFolder may still name the old one)
    const liveMarkedId = live && live.savedId && all.some((p) => p.id === live.savedId) ? live.savedId : null;
    // the numbers of a saved row: the plan on the map's own when it is that row, else what this browser kept (planstats)
    const statsFor = (p: SavedPlan) => (p.id === liveMarkedId && live?.stats) || statsOf(p.kind === 'track' ? trackKey(p.id) : planKey(p.plan));
    // the saved routes: searched, then only favourites / only the chosen activity (ActivityFilter.saved), in the chosen
    // order – every input read here, so every choice filters at once (the app's field bug de1afd21)
    const plans = sortRoutes(filterSaved(searchPlans(all, query), favouritesPill.get(), openAct), openSort, (p) => {
      const st = statsFor(p);
      return { at: p.updatedAt, id: p.id, m: st?.m ?? null, s: st?.s ?? null, up: st ? st.up : null };
    });
    // exactly one row under Zuletzt (app 2923a3e7 / 6f4b47d3, owner 2026-11-12, recent.ts recentRow = LivePlanRows): the plan
    // on the map, else the draft or the saved route worked on last – searched like every row
    const drafts = recentPlans();
    const rr = recentRow(live ? { savedId: liveMarkedId, unsaved: live.unsaved } : null, drafts, all.map((p) => p.id));
    const liveItem: Item | null = rr?.live && live && searchPlans([{ title: live.title ?? t('routes_live_name') }], query).length
      ? { section: 'live', id: 'live', kind: 'plan', title: live.title ?? t('routes_live_name'), at: Date.now(), stats: live.stats, segs: live.segs, code: null,
        lineKey: null, facts: null } // the app's live row has no activity line (its Tour carries none) and no picture (its line moves)
      : null;
    // Zuletzt (the plan worked on) shows whatever the filters (app 82167d11); only the search applies
    const recent = rr && !rr.live && 'draft' in rr ? searchPlans([rr.draft], query) : [];
    const draftFacts = facts;
    const placeSaved = rr && !rr.live && 'savedId' in rr ? searchPlans(all.filter((p) => p.id === rr.savedId), query) : [];
    const savedItem = (p: SavedPlan): Item => {
      const lineKey = p.kind === 'track' ? trackKey(p.id) : planKey(p.plan);
      return { section: 'saved', id: p.id, kind: p.kind === 'track' ? 'track' : 'plan', title: titleOf(p), at: p.updatedAt,
        stats: statsFor(p), segs: shapeOf(lineKey), code: p.plan ?? null, saved: p, lineKey,
        facts: { activity: p.activity ?? null, sac: p.sac ?? 0, roundTrip: !!p.roundTrip, days: p.days ?? null } };
    };
    // the recycle bin's way in (the app: My routes ⋮ → Papierkorb) – while it holds a plan
    $('plansBin').hidden = !binnedPlans().length && !binnedSaved;
    const ul = $('planList');
    // a row's ⋮ menu opened while this render waited for the list: keep it (the sync's next change renders again)
    if (ul.querySelector('.rowmenu:not([hidden])')) return;
    search.closest<HTMLElement>('.plansearch')!.hidden = chips.hidden = !all.length && !drafts.length;
    placeChips();
    const top = ul.scrollTop;
    // nothing to show: the app's words, in its order – the search, the Favoriten pill, the activity, the plain empty list
    const actChip = openAct ? actRows().find((r) => r.key === openAct)?.chip ?? openAct : '';
    const empty = (all.length || drafts.length) && query.trim() ? t('routes_search_none', query.trim())
      : favouritesPill.get() ? t('routes_fav_none')
      : openAct && all.length ? t('routes_act_none', actChip)
      : t('routes_empty_planned');
    // what the activity hides (the app's ActivityFilter.hidden + savedHeader, owner 2026-11-27 variant A): the header
    // says „GESPEICHERT · NUR WANDERN“ and „1 weitere mit Rad“ on the right – a click shows Alle
    const hiddenList = openAct ? filterSaved(searchPlans(all, query), favouritesPill.get(), null).filter((p) => !keepActivity(p.activity, openAct)) : [];
    const savedHead = () => {
      const li = sectionHead(t('routes_section_saved') + (hiddenList.length ? ' · ' + t('routes_only', actChip) : ''));
      if (hiddenList.length) {
        const acts = [...new Set(hiddenList.map((p) => p.activity ?? ''))];
        const one = acts.length === 1 && acts[0] ? actRows().find((r) => r.key === acts[0])?.chip ?? acts[0] : null;
        const n = hiddenList.length;
        const more = Object.assign(document.createElement('button'), { type: 'button', className: 'showall',
          textContent: one ? tp('routes_more_with', n, n, one) : tp('routes_more', n, n) });
        more.onclick = () => { openAct = null; drawChips(); toTop(); };
        li.append(more);
      }
      return li;
    };
    ul.innerHTML = plans.length || recent.length || liveItem || placeSaved.length ? '' : `<li class="muted emptyline">${esc(empty)}</li>`;
    // tours of earlier phones joined the list once (owner 2026-12-04, sync.ts joinHidden): one quiet line until ×
    const joined = sync.status.joined;
    if (joined) {
      const li = Object.assign(document.createElement('li'), { className: 'muted small joinedline' });
      li.append(Object.assign(document.createElement('span'), { textContent: tp('web_joined_line', joined.tours, joined.tours, joined.names)
        + (paired ? ' ' + tp('web_joined_paired', joined.tours) : '') }));
      const x = Object.assign(document.createElement('button'), { type: 'button', className: 'x', textContent: '×', title: t('web_hide') });
      x.setAttribute('aria-label', t('web_hide'));
      x.onclick = async () => { li.remove(); await sync.joinedSeen(); };
      li.append(x);
      ul.prepend(li);
    }
    if (recent.length || liveItem || placeSaved.length) {
      ul.append(sectionHead(t('routes_section_recent')));
      // the plan on the map: „In Bearbeitung“, and „Gespeichert“ beside it when it is a saved route as it is
      if (liveItem) ul.append(row(liveItem, rowActions('live', 'plan', { canSaveLive: live!.canSave && live!.unsaved }), folder, paired,
        { tags: tagHtml('routes_tag_live', 'live') + (rr?.live && rr.saved ? tagHtml('routes_section_saved', 'savedtag') : ''), mark: false }));
      for (const r of recent) {
        const it: Item = { section: 'draft', id: r.id, kind: 'plan', title: r.title, at: r.at, stats: statsOf(planKey(r.code)), segs: shapeOf(planKey(r.code)), code: r.code, recent: r,
          lineKey: planKey(r.code), facts: draftFacts.get(r.id) ?? null };
        ul.append(row(it, rowActions('draft', 'plan'), folder, paired, { tags: '', mark: false }));
      }
      // a saved route holding the place: its clean row with „Gespeichert“ – it is under Gespeichert too (the ✓ mark is left there)
      for (const p of placeSaved) {
        const it = savedItem(p);
        const li = row(it, rowActions('saved', it.kind), folder, paired, { tags: tagHtml('routes_section_saved', 'savedtag'), mark: false });
        li.dataset.zuletzt = '1';
        ul.append(li);
      }
    }
    // the header over the saved rows: with Zuletzt above, or whenever the activity hides some
    if ((plans.length && (recent.length || liveItem || placeSaved.length)) || hiddenList.length) ul.append(savedHead());
    for (const p of plans) {
      const it = savedItem(p);
      ul.append(row(it, rowActions('saved', it.kind), folder, paired, { tags: tagOf(p), mark: true }));
    }
    // the rows still without a line, in the order shown: worked out quietly (quietFill) – never the plan on the map
    quietFill([...placeSaved, ...plans].filter((p) => p.id !== liveMarkedId));
    // „Kartenbilder © OpenStreetMap“ at the end (the app's mapPicturesCredit, Chriss 2026-12-04): only while a row shows a map picture
    if (host.thumbs && ul.querySelector('li[data-id], li[data-live]')) {
      const credit = Object.assign(document.createElement('li'), { className: 'muted small mapcredit', textContent: t('routes_map_pictures_credit') });
      credit.hidden = !ul.querySelector('li[data-thumb="map"]');
      ul.append(credit);
    }
    // a route added on top is scrolled into view (the app's ListTop); otherwise the list stays where it was
    const first = ul.querySelector<HTMLElement>('li[data-id], li[data-live]')?.dataset.id ?? (ul.querySelector('li[data-live]') ? 'live' : null);
    if (firstId !== null && first !== firstId && top < 40) ul.scrollTop = 0; else ul.scrollTop = top;
    firstId = first;
    if (justSaved) ul.querySelector<HTMLElement>('li.justsaved')?.scrollIntoView({ block: 'nearest' });
    ul.dataset.renders = String((Number(ul.dataset.renders) || 0) + 1); // the list was drawn (the smokes wait for it)
  };
  const off = sync.onChange(() => { if (d.open && !d.querySelector('.rowmenu:not([hidden])')) render(); });
  d.addEventListener('close', () => { off(); host.thumbs?.forgetQueued(); });
  $('closePlans').onclick = () => d.close();
  await render();
}

/**
 * The Phone window – small (web-sync.md): the state with its dot and one sentence ([phoneState]); paired the counter
 * „N of 250 tours“ with a thin bar – over the limit no full bar but one fact line; not paired "Pair phone" (→ the pairing
 * dialog: QR code, the steps, the check number), paired "Sync now"; "How does it work?" opens the explanation and the
 * privacy line in place; small: "Pair another phone"; set apart under a thin line the small red "Unpair" (paired only) –
 * it opens its own window [unpairDialog] (owner 2026-12-06: the disconnect in its own window); "Close" at the bottom.
 * Silent for [PHONE_FRESH_MS] (yellow): one sentence and one button "Pair again" (unpair + the pairing dialog in one
 * step). Old phones' folders stay quietly (owner 2026-11-12, no lines). Follows the sync live; the "… ago" text moves on
 * every 30 s.
 */
export function phoneDialog(sync: PlanSync, page: string) {
  const d = dialog('phone', `
    <h2>${esc(t('web_phone_title'))}</h2>
    <div id="phoneState" class="phonestate">${icon('phone', 28)}<i class="pdot" aria-hidden="true"></i>
      <div><b id="phoneHead"></b><p id="phoneWhy" class="muted small"></p></div></div>
    <div id="phoneFill" class="phonefill" hidden><span class="filltext small"></span><span class="fillbar" aria-hidden="true"><i></i></span></div>
    <p id="phoneOver" class="fillover muted small" hidden>${esc(t('web_phone_fill_over'))}</p>
    <div id="phoneStatus" class="status" role="status"></div>
    <div class="row wrap" id="phoneRow"><button id="pairPhone" class="primary" hidden>${esc(t('web_pair_phone'))}</button><button id="pairAgain" class="primary" hidden>${esc(t('web_pair_again'))}</button></div>
    <button id="howToggle" class="textbtn quiet howtoggle" aria-expanded="false" aria-controls="howBox">${esc(t('web_phone_how_link'))}</button>
    <div id="howBox" class="howbox" hidden>
      <ul class="how"><li>${esc(t('web_phone_why'))}</li></ul>
      <p class="muted small privacy">${esc(t('web_phone_privacy'))} <a href="${esc(t('web_url_privacy'))}" target="_blank" rel="noopener">${esc(t('web_phone_more'))}</a></p>
    </div>
    <div id="phoneWinMore" class="phonemore"><button id="pairOther" class="textbtn quiet" hidden>${esc(t('web_pair_other'))}</button></div>
    <!-- Unpair away from "Sync now" (incident 2026-10-31: right beside it, one slip ended the pairing): a small red text
         button under a thin line, never the focused one; it opens its own window (owner 2026-12-06) -->
    <div class="unpairline" id="unpairLine" hidden><button id="unpair" class="textbtn danger" aria-haspopup="dialog">${esc(t('web_unpair'))}</button></div>
    <div class="floatrow closerow"><button id="closePhone" class="out">${esc(t('common_close'))}</button></div>`);
  const $ = <T extends HTMLElement>(id: string) => d.querySelector<T>('#' + id)!;
  let unpairWin: HTMLDialogElement | null = null;
  const render = () => {
    const s = sync.status, st = phoneState(s);
    $('phoneState').dataset.kind = st.kind;
    $('phoneHead').textContent = st.head;
    $('phoneWhy').textContent = st.why;
    $('phoneWhy').hidden = !st.why;
    const away = s.paired && st.kind === 'stale';
    $('phoneStatus').textContent = s.message || '';
    $('phoneStatus').classList.toggle('error', s.kind === 'error' && !!s.message);
    $('phoneStatus').classList.toggle('warning', s.kind === 'warning' && !!s.message);
    $('phoneStatus').classList.toggle('muted', !s.message || s.kind === 'info');
    // the tour limit (SyncLimits, owner 2026-11-07; 500 since 2026-12-06): „N von 500 Touren“, a thin bar, amber from 80 %; over the limit
    // the amber counter and one fact line instead of a full bar (owner 2026-12-06)
    $('phoneFill').hidden = !s.paired;
    const over = s.paired && s.tours >= s.maxTours;
    $('phoneOver').hidden = !over;
    if (s.paired) {
      const fill = $('phoneFill');
      // over the limit one amber line in the owner's words (2026-12-06 10:39) instead of „N von 500 Touren“
      fill.querySelector('.filltext')!.textContent = over ? t('web_phone_fill_cap', s.maxTours, s.tours) : t('web_phone_fill', s.tours, s.maxTours);
      fill.querySelector<HTMLElement>('.fillbar i')!.style.width = `${Math.min(100, (100 * s.tours) / s.maxTours)}%`;
      fill.querySelector<HTMLElement>('.fillbar')!.hidden = over;
      fill.dataset.kind = over ? 'full' : s.tours >= s.warnTours ? 'warn' : 'ok';
      fill.title = s.use ? t('web_phone_fill_use', s.use.items, s.use.maxItems) : '';
    }
    $('pairAgain').hidden = !away;
    $('unpairLine').hidden = !s.paired;
    $('pairPhone').hidden = s.paired;
    $('pairOther').hidden = !s.paired || away;
    $('phoneWinMore').hidden = !s.paired || away;
    if (!s.paired) unpairWin?.close(); // unpaired elsewhere (the phone, another tab): nothing left to disconnect
  };
  const off = sync.onChange(() => { if (d.open) render(); });
  const tick = window.setInterval(render, 30_000);
  d.addEventListener('close', () => { off(); clearInterval(tick); unpairWin?.close(); });
  $('howToggle').onclick = () => {
    const open = $('howBox').hidden;
    $('howBox').hidden = !open;
    $('howToggle').setAttribute('aria-expanded', String(open));
  };
  $('pairPhone').onclick = () => pairDialog(sync, page); // the pairing dialog takes this one's place
  $('pairOther').onclick = () => pairDialog(sync, page); // a new code; this phone's folder closes once the other phone answers
  // the phone silent for long (yellow): unpair and a new code in one step – the plans stay in this browser, and the same
  // phone paired again brings its folder back (owner 2026-11-12)
  $('pairAgain').onclick = async () => { await sync.pairAgain(); pairDialog(sync, page); };
  $('unpair').onclick = () => {
    if (unpairWin) return;
    unpairWin = unpairDialog(sync, d, () => {
      unpairWin = null;
      if (!d.open) return;
      render();
      // after a disconnect the first button of the unpaired window (Pair phone), as before; after Cancel back on "Unpair"
      (sync.status.paired ? $('unpair') : d.querySelector<HTMLButtonElement>('#phoneRow button:not([hidden])'))?.focus();
    });
  };
  $('closePhone').onclick = () => d.close();
  render();
  d.querySelector<HTMLButtonElement>('#phoneRow button:not([hidden])')?.focus();
  if (sync.status.paired) sync.syncNow(); // the phone's time fresh from the host
}

/**
 * „Disconnect phone“ – its own window over the Phone window (owner 2026-12-04 / 2026-12-06, replaces A-017 point 8): the
 * sync stops, everything stays on both sides; the checkbox (off) deletes this browser's lists too; with tours not on the
 * phone yet it says how many, a second tap goes. "Cancel" (and Esc) goes back to the Phone window, the checkbox off; the
 * Phone window waits behind, hidden, and shows the unpaired state after a disconnect. [done] runs once it closes.
 */
function unpairDialog(sync: PlanSync, phone: HTMLDialogElement, done: () => void): HTMLDialogElement {
  const u = document.createElement('dialog');
  u.className = 'share unpair mid';
  u.id = 'unpairDialog';
  u.setAttribute('aria-labelledby', 'unpairTitle');
  const html = `
    <h2 id="unpairTitle">${esc(t('web_unpair_title'))}</h2>
    <p class="utext">${esc(t('web_unpair_text'))}</p>
    <div class="wipegrid"><input type="checkbox" id="unpairWipe"><label for="unpairWipe">${esc(t('web_unpair_wipe'))}</label>
      <p class="muted small">${esc(t('web_unpair_wipe_hint'))}</p></div>
    <p id="unpairUnsent" class="status warning" hidden></p>
    <div class="floatrow"><button id="unpairCancel" class="out">${esc(t('common_cancel'))}</button><button id="unpairGo" class="del">${esc(t('web_unpair_go'))}</button></div>`;
  const $ = <T extends HTMLElement>(id: string) => u.querySelector<T>('#' + id)!;
  document.body.append(u);
  phone.classList.add('behind');
  floatDialog(u, html);
  u.addEventListener('close', () => { phone.classList.remove('behind'); done(); });
  let armed = false;
  $<HTMLInputElement>('unpairWipe').onchange = () => { armed = false; $('unpairUnsent').hidden = true; };
  $('unpairCancel').onclick = () => u.close(); // Esc closes it the same way (the dialog's own cancel)
  $('unpairGo').onclick = async () => {
    const wipe = $<HTMLInputElement>('unpairWipe').checked;
    if (wipe && !armed) {
      const n = await sync.unsent(sync.open);
      if (n > 0) { armed = true; $('unpairUnsent').textContent = tp('web_unpair_unsent', n, n); $('unpairUnsent').hidden = false; return; }
    }
    await sync.unpair(wipe);
    u.close();
  };
  $('unpairCancel').focus(); // never the red one first (incident 2026-10-31)
  return u;
}

/**
 * The phone's mark as the app's tag (ui/RouteTag, ui-style.md "Tags", web-sync.md): "New" / "Changed"
 * after the name – came from the phone, not opened here yet; gone when opened (sync.seen). Never cut: the name gives way.
 */
function tagOf(p: SavedPlan): string {
  if (!p.mark) return '';
  const word = t(p.mark === 'new' ? 'routes_tag_new' : 'routes_tag_changed');
  return `<span class="tag" data-mark="${p.mark}">${esc(word)}</span>`;
}

/** A name as stored: a copy keeps its marker (SyncMerge.storedTitle) – "… (Kopie)" typed back is " (copy)" in the item. */
function storedTitle(name: string): string {
  const label = t('web_copy_suffix').trim(), n = name.trim();
  return n.endsWith(label) ? n.slice(0, -label.length).trimEnd() + ' (copy)' : n;
}

/** The app's date name (AppViewModel.defaultName): msg_name_route + msg_name_date_pattern ("d MMM, HH:mm" / "d. MMM, HH:mm"). */
export function datedName(ms = Date.now()): string {
  const d = new Date(ms), month = shortMonth(d);
  const two = (n: number) => String(n).padStart(2, '0');
  const date = t('msg_name_date_pattern').replace(/yyyy|MMM|HH|mm|d/g, (k) =>
    k === 'yyyy' ? String(d.getFullYear()) : k === 'MMM' ? month : k === 'HH' ? two(d.getHours()) : k === 'mm' ? two(d.getMinutes()) : String(d.getDate()));
  return `${t('msg_name_route')} ${date}`;
}

/** The app's PlanNames.copyName (shared): "Name (2)", the next free number; a copy of "Name (2)" is "Name (3)". */
const copyName = (host: PlanHost, name: string, taken: string[]) => host.engineCall('planCopyName', name, taken.join('\n'));

/**
 * Save's name dialog's look (the app's SaveNameDialog, owner 2026-10-31 "Save always asks for the name"): title Save
 * route / Save as copy, the name field with [name] fully selected, Cancel · Save; Enter saves, Escape cancels. [later]
 * (the place proposal, arriving after the dialog opened) replaces the field until the user types. Resolves what the
 * field holds, or null on Cancel. What it asks and what Save decides are the app's SaveDialog ([askName]).
 */
type MaybeName = Promise<string | null>;
function nameDialog(kind: boolean | 'as', name: string, later?: MaybeName): MaybeName {
  return new Promise((resolve) => {
    const d = dialog('savename', `<h2>${esc(t(kind === 'as' ? 'web_save_as' : kind ? 'plan_save_as_copy' : 'plan_save_route'))}</h2>
      <label class="field"><span class="muted small">${esc(t('routes_name_label'))}</span><input id="saveTitle" maxlength="100" autocomplete="off"></label>
      <div class="floatrow"><button id="saveCancel" class="out">${esc(t('common_cancel'))}</button><button id="saveOk" class="plan">${esc(t('common_save'))}</button></div>`);
    const input = d.querySelector<HTMLInputElement>('#saveTitle')!;
    let typed = false, answer: string | null = null;
    const fill = (n: string) => { input.value = n; input.focus(); input.select(); };
    fill(name);
    input.addEventListener('input', () => { typed = true; });
    later?.then((n) => { if (n && !typed && d.open) fill(n); });
    const ok = () => { answer = input.value; d.close(); };
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); ok(); } });
    d.querySelector<HTMLButtonElement>('#saveOk')!.onclick = ok;
    d.querySelector<HTMLButtonElement>('#saveCancel')!.onclick = () => d.close();
    d.addEventListener('close', () => resolve(answer));
  });
}

/** How long the dialog waits for the place proposal of a new route's name (the app's NAME_WAIT_MS; the date name meanwhile). */
const NAME_WAIT_MS = 5_000;

// ---- Save's dialog = the app's SaveDialog slice (state/…/ui/routes/SaveDialog.kt, slices.ts): it opens the dialog
// (RouteRules.saveMode: overwrite the open saved route, else a new route under the date name; a copy "<name> (2)"),
// takes the place proposal (RouteRules.newRouteName), and decides on Save (SaveFlow.confirm: a blank name keeps the
// proposal / old name). Without the slice (the instance did not load) Save still works – a new route under the typed
// name, else the date name; never an overwrite – and the problem is reported.
const savedNum = (id: string | null | undefined) => (id ? numOf('s:' + id) : -1);
/** The dialog for a plan: [savedId] / [savedName] = the saved route it is (its name; "" none), [ids] = the folder's routes. */
function requestSave(savedId: string | null, savedName: string, ids: string[], dated: string, taken: string[], savedCode = '', nowCode = ''): SaveAsk {
  // [savedCode] / [nowCode]: the saved route's code and the plan's now – a day tour that became a multi-day tour, or back, is
  // a new route proposed as „<name> (2)“ (RouteRules.kindChanged), never written over the saved one
  return slice<SaveAsk>('saveRequest', savedNum(savedId), savedName, ids.map((i) => numOf('s:' + i)).join('\n'), dated, taken.join('\n'), savedCode, nowCode)
    ?? { no: -1, kind: 'NEW', name: dated, routeId: -1 };
}
/** The dialog for a copy of the route [id] named [name]. */
function requestCopy(name: string, id: string, taken: string[]): SaveAsk {
  return slice<SaveAsk>('saveRequestCopy', name, savedNum(id), taken.join('\n')) ?? { no: -1, kind: 'NEW', name, routeId: -1 };
}
/** The proposal [name] for the open dialog [ask] (null = none): the dialog's name now, null when it is not open any more. */
const propose = (ask: SaveAsk, name: string | null): string | null =>
  name && ask.no >= 0 ? slice<SaveAsk | null>('saveProposed', ask.no, name)?.name ?? null : null;
/** The place proposal for a new route's name, waited for [NAME_WAIT_MS] at most (the app's proposeName). */
const placeProposal = (host: PlanHost) =>
  Promise.race([host.suggestName().catch(() => ''), new Promise<string>((r) => setTimeout(() => r(''), NAME_WAIT_MS))]); // expected: comfort only – an empty name field (suggestName reports its own failure)
type Decided = Promise<SaveWrite | null>;
/** Shows [ask]; Save → what the slice decided ([linked] = the saved route the plan is linked to now), Cancel → null. */
async function askName(kind: boolean | 'as', ask: SaveAsk, linked: string | null, later?: ReturnType<typeof placeProposal>): Decided {
  const input = await nameDialog(kind, ask.name, later?.then((p) => propose(ask, p)));
  if (ask.no < 0) return input == null ? null : { write: ask.kind, routeId: ask.routeId, name: input.trim() || ask.name };
  if (input == null) { slice('saveCancel'); return null; }
  return slice<SaveWrite | null>('saveConfirm', input, savedNum(linked));
}

/**
 * Save – the header's Save, ⋯ → Save route – as the app does it since 2026-10-31 (RouteRules.saveMode, SaveSlice.request
 * / confirm): always the name dialog first. The shown route belongs to a saved route that still exists → that route's
 * name, and Save overwrites it – renamed when the name changed, still ONE route; else the proposal (the plan link's
 * title while unchanged, else the place proposal "Vellau → Leiteralm" – shown when it arrives – else "Route 31 Oct,
 * 10:12") and a new route, the open one from then on. Cancel saves nothing. [then] runs after a save (paired:
 * everything waiting goes to the phone).
 */
/**
 * Room for one more NEW tour in [folder] (the shared SyncLimits – owner 2026-11-07, 500 since 2026-12-06)? If not: Save turns
 * amber and the line says why („500 Touren auf dem Handy – lösche erst welche.“, the number from the limit), before any name is asked.
 */
async function roomForTour(sync: PlanSync, host: PlanHost, folder: string): Promise<boolean> {
  if (await sync.hasRoom(folder)) return true;
  sync.refuseTour();
  host.note(t('web_sync_tour_cap', sync.status.maxTours));
  return false;
}

export async function saveRoute(sync: PlanSync, host: PlanHost, then?: () => void) {
  if (saving) return; // one click, one route (owner 2026-10-28: saving made duplicates)
  saving = true;
  try {
    const cur = await host.current();
    await slicesReady(); // Save's dialog is the slice's (loaded with the page)
    if (!cur) { then?.(); return; }
    const id = host.openId(), folder = host.openFolder();
    const plans = (await sync.list(folder)).filter((p) => p.kind === 'plan');
    const existing = id ? plans.find((p) => p.id === id) : undefined;
    const taken = plans.map((p) => titleOf(p));
    // sync/SaveRule (review sync H3, shared): the stored route changed meanwhile (the phone's edit came in) – an
    // overwrite would lose that edit, so the work is saved as a copy; the other version stays
    if (existing && (await host.engineCall('saveKeepsOtherEdit', host.openedCode() ?? '', existing.plan)) === 'true') {
      if (!(await roomForTour(sync, host, folder))) return;
      const w = await askName(false, requestCopy(titleOf(existing), existing.id, taken), null);
      if (!w) return;
      const title = storedTitle(w.name);
      const newId = await sync.save(cur.code, title, undefined, folder);
      askPersist();
      host.saved({ id: newId, kind: 'plan', title, plan: cur.code, track: '', updatedAt: Date.now(), device: '', mine: true, dirty: true, onPhone: false }, folder);
      host.note(t('web_route_changed_elsewhere', w.name));
      then?.();
      return;
    }
    const link = host.linkTitle();
    const ask = requestSave(existing ? existing.id : null, existing ? titleOf(existing) : '', plans.map((p) => p.id), datedName(), taken,
      existing?.plan ?? '', cur.code);
    if (ask.kind !== 'OVERWRITE') {
      // NEW_ROUTE: room first; the link's title while unchanged at once, else the place proposal when it arrives
      if (!(await roomForTour(sync, host, sync.open))) { if (ask.no >= 0) slice('saveCancel'); return; }
      if (link && !ask.copy) ask.name = propose(ask, link) ?? ask.name;
    }
    const w = await askName(false, ask, existing ? existing.id : null, ask.kind === 'OVERWRITE' || link || ask.copy ? undefined : placeProposal(host));
    if (!w) return;
    if (w.write === 'OVERWRITE' && existing) { // a new version of the open saved route, renamed when the name changed
      const old = titleOf(existing), title = w.name === old ? existing.title : storedTitle(w.name);
      await sync.save(cur.code, title, existing.id, folder);
      askPersist();
      host.saved({ ...existing, title, plan: cur.code, updatedAt: Date.now(), mine: true }, folder);
    } else {
      const title = storedTitle(w.name);
      const into = sync.open;
      const newId = await sync.save(cur.code, title, undefined, into);
      askPersist();
      host.saved({ id: newId, kind: 'plan', title, plan: cur.code, track: '', updatedAt: Date.now(), device: '', mine: true, dirty: true, onPhone: false }, into);
    }
    then?.();
  } finally { saving = false; }
}
let saving = false;

/**
 * Speichern ▾ → Speichern unter (owner 2026-11-06, A): the shown route as a NEW saved plan – the name dialog with a free
 * name (the open plan's "<name> (2)", else the proposal); the new one is the open plan from then on, the old one stays.
 */
export async function saveRouteAs(sync: PlanSync, host: PlanHost, then?: () => void) {
  if (saving) return;
  saving = true;
  try {
    const cur = await host.current();
    if (!cur) return;
    await slicesReady();
    const folder = sync.open;
    if (!(await roomForTour(sync, host, folder))) return;
    const plans = (await sync.list(folder)).filter((p) => p.kind === 'plan');
    const taken = plans.map((p) => titleOf(p)), open = host.openId() ? plans.find((p) => p.id === host.openId()) : undefined;
    const link = host.linkTitle();
    // a copy's name for the open route, else a new route's (never an overwrite: no saved route given)
    const ask = open ? requestCopy(titleOf(open), open.id, taken) : requestSave(null, '', [], datedName(), taken);
    if (!open && link) ask.name = propose(ask, link) ?? ask.name;
    const w = await askName('as', ask, null, open || link ? undefined : placeProposal(host));
    if (!w) return;
    const title = storedTitle(w.name);
    const newId = await sync.save(cur.code, title, undefined, folder);
    askPersist();
    host.saved({ id: newId, kind: 'plan', title, plan: cur.code, track: '', updatedAt: Date.now(), device: '', mine: true, dirty: true, onPhone: false }, folder);
    then?.();
  } finally { saving = false; }
}

/**
 * My routes → ⋮ → Save as copy (planned routes; the app's requestCopyRoute, owner 2026-10-31 – was the plan sheet's ⋯):
 * the name dialog with "<name> (2)" (SaveDialog.requestCopy); Save stores a copy of the saved route – the shown plan
 * stays as it is.
 */
async function copyRoute(sync: PlanSync, host: PlanHost, p: SavedPlan, folder: string): Promise<boolean> {
  if (saving || p.kind !== 'plan') return false;
  saving = true;
  try {
    await slicesReady();
    if (!(await roomForTour(sync, host, folder))) return false;
    const taken = (await sync.list(folder)).filter((x) => x.kind === 'plan').map((x) => titleOf(x));
    const w = await askName(true, requestCopy(titleOf(p), p.id, taken), null);
    if (!w) return false;
    await sync.save(p.plan, storedTitle(w.name), undefined, folder);
    return true;
  } finally { saving = false; }
}

/**
 * Pair phone: always a new code (A-017 point 2), the QR code, the steps in the app and the check digits; once the
 * phone answered (its hello, or – already paired with another browser – its JOIN), "Paired with …".
 * Unpair lives in the Phone window only (owner 2026-10-30: not three "Unpair").
 */
export async function pairDialog(sync: PlanSync, page: string, then?: () => void) {
  const d = dialog('pair mid', `<h2>${esc(t('web_pair_phone'))}</h2><div id="pairBody"><p class="muted">${esc(t('web_pair_preparing'))}</p></div>
    <div id="pairStatus" class="status muted"></div>
    <div class="floatrow" id="pairButtons"><button id="closePair" class="out">${esc(t('common_close'))}</button></div>`);
  const $ = <T extends HTMLElement>(id: string) => d.querySelector<T>('#' + id)!;
  $('closePair').onclick = () => d.close();
  let poll = 0, shown = false;
  d.addEventListener('close', () => clearInterval(poll));
  if (then) d.addEventListener('close', () => { if (sync.status.paired) then(); }); // Aufs Handy: the plan follows the pairing

  const render = () => {
    const s = sync.status;
    if (!shown) return;
    // another phone answered while this browser holds the last phone's tours (case 6, owner 2026-12-04): ask first
    if (s.ask) {
      clearInterval(poll);
      if (!d.querySelector('#askOther')) {
        $('pairBody').innerHTML = `<p id="askOther">${esc(tp('web_pair_other_ask', s.ask.tours, s.ask.tours))}</p>`;
        $('pairStatus').textContent = '';
        $('pairButtons').innerHTML = `<button id="askNo" class="out">${esc(t('common_cancel'))}</button><button id="askYes" class="go">${esc(t('web_pair_other_yes'))}</button>`;
        $('askYes').onclick = async () => { await sync.answerOther(true); };
        $('askNo').onclick = async () => { await sync.answerOther(false); d.close(); };
      }
      return;
    }
    // the pairing refused: browser and phone together over the 250 (owner 2026-12-06) – the sentence, Close
    if (s.refused && !s.paired) {
      clearInterval(poll);
      $('pairBody').innerHTML = `<p id="pairRefused">${esc(refusedText(s.refused.over, s.maxTours))}</p>`;
      $('pairStatus').textContent = '';
      $('pairButtons').innerHTML = `<button id="closePair" class="out">${esc(t('common_close'))}</button>`;
      $('closePair').onclick = () => d.close();
      return;
    }
    if (d.querySelector('#askOther') && s.paired) {
      $('pairButtons').innerHTML = `<button id="closePair" class="go">${esc(t('common_ok'))}</button>`;
      $('closePair').onclick = () => d.close();
    }
    if (s.waiting) {
      $('pairStatus').textContent = s.message && s.kind !== 'info' ? s.message : t('web_pair_waiting');
      $('pairStatus').classList.toggle('error', s.kind === 'error' && !!s.message);
      return;
    }
    if (s.paired) {
      clearInterval(poll);
      $('pairStatus').textContent = '';
      // the app's sentence after pairing (sync_paired_plan) – what Save does from now on – until OK
      $('pairBody').innerHTML = `<p>${t('web_pair_done', `<b>${esc(s.phone ?? s.devices.map((x) => x.name).join(', '))}</b>`)}</p>
        <p class="paireddone">${esc(t('sync_paired_plan'))}</p>`;
      $('closePair').textContent = t('common_ok'); $('closePair').className = 'go';
    }
  };
  const off = sync.onChange(() => { if (d.open) render(); });
  d.addEventListener('close', () => off());

  const p = await sync.pairing(page);
  if (!d.open) return;
  if ('error' in p) { $('pairBody').innerHTML = `<p class="status error">${esc(p.error)}</p>`; return; }
  if ('paired' in p) { shown = true; render(); return; } // the code shown before was answered meanwhile: "Paired with …"
  const qr = qrcode(0, 'M');
  qr.addData(p.link, 'Byte');
  qr.make();
  $('pairBody').innerHTML = `
    <p class="pairnoapp">${esc(t('web_pair_no_app'))} <a id="pairTryApp" href="${esc(t('web_url_try'))}" target="_blank" rel="noopener">${esc(t('web_pair_try_app'))}</a></p>
    <div class="qr" role="img" aria-label="${esc(t('web_pair_qr'))}">${qr.createSvgTag({ scalable: true, margin: 2 })}</div>
    <p>${t('web_pair_how', `<b>${esc(pairMenuPath())}</b>`)}</p>
    <p class="check">${t('web_pair_check', `<b id="checkDigits">${esc(p.check)}</b>`)}</p>
    <p class="muted small">${esc(t('web_pair_privacy'))} <a href="${esc(t('web_url_privacy'))}" target="_blank" rel="noopener">${esc(t('web_phone_more'))}</a></p>
    <input id="pairLink" readonly aria-label="${esc(t('web_pair_link'))}" value="${esc(p.link)}">`;
  shown = true;
  render();
  // until the phone answered: look every 3 s (the app scans, then writes its hello or its JOIN into the mailbox)
  poll = window.setInterval(() => sync.syncNow(), 3000);
  sync.syncNow();
}

/** The app's way to the pairing scanner, in the app's own menu names (Chriss 2026-12-12): My tours > Planned > Connect browser. */
const pairMenuPath = () => [t('routes_title'), t('routes_tab_planned'), t('routes_browser_connect')].join(' > ');

/** An Android phone browser (a #pair= link there belongs in the app: the camera app / a chat opened it in the browser). */
export const isAndroidPhone = (ua = navigator.userAgent) => /Android/i.test(ua);

/**
 * „In OnPath öffnen“ for a link opened in an Android browser – a chain of tries so it opens BOTH the app 0.18.12 (its App
 * Link filter: plan.onpath.earth, path „/“ only) and newer apps (path „/p“ only, owner 2026-11-28 plan links under /p/):
 *   1. no `openapp` in the address: the intent on „/“ (0.18.12 – never worse for it); no app takes it → Chrome opens
 *      the fallback, this page with `openapp=p`;
 *   2. `openapp=p`: the same card, its intent on „/p/“; no app takes it → the fallback with `openapp=none`;
 *   3. `openapp=none`: neither filter took it – no button (it would do nothing), the in-app way stays.
 * An intent with a package that no activity of it resolves makes Chrome open S.browser_fallback_url (no Play Store).
 */
export type OpenAppStep = { intent: string | null };

export function openAppStep(href: string): OpenAppStep {
  const u = new URL(href);
  const step = u.searchParams.get('openapp');
  if (step === 'none') return { intent: null };
  const next = new URL(href);
  next.searchParams.set('openapp', step === 'p' ? 'none' : 'p');
  const path = step === 'p' ? '/p/' : '/';
  return { intent: `intent://plan.onpath.earth${path}${u.hash}#Intent;scheme=https;package=com.onpath.app;S.browser_fallback_url=${encodeURIComponent(next.href)};end` };
}

/**
 * A pairing link opened in a PHONE browser: do not join the browser – "Open in OnPath" and the way inside the app.
 * [plan]: a plan link (#p=) on a phone (owner/captain 2026-11-28) – the same card and chain, the plan stays open behind it;
 * at step 3 (no app) there is no card at all (the plan is simply shown in the browser) – returns null then.
 */
export function openInAppDialog(link: string, plan = false): HTMLDialogElement | null {
  const { intent } = openAppStep(link);
  if (plan && !intent) return null;
  const button = intent ? `<a class="openapp go" role="button" href="${esc(intent)}">${esc(t('web_openapp_title'))}</a>` : '';
  const close = plan ? `<button class="planappclose out">${esc(t('common_close'))}</button>` : '';
  const way = plan ? '' : `<p class="muted small">${t('web_openapp_way', `<b>${esc(pairMenuPath())}</b>`)}</p>`;
  const d = dialog(plan ? 'planapp' : 'pairapp', `<h2>${esc(t('web_openapp_title'))}</h2>
    <p>${esc(t('web_openapp_text'))}</p>
    ${way}
    ${button || close ? `<div class="floatrow">${close}${button}</div>` : ''}`);
  d.querySelector<HTMLButtonElement>('.planappclose')?.addEventListener('click', () => d.close());
  return d;
}

/** A pairing link opened in a browser (normally the phone app scans it): pair this browser instead? */
export function joinDialog(sync: PlanSync, link: string) {
  const d = dialog('join', `<h2>${esc(t('web_join_title'))}</h2>
    <p>${esc(t('web_join_text'))}</p>
    <p class="muted small">${esc(t('web_join_instead'))}</p>
    <div id="joinStatus" class="status"></div>
    <div class="floatrow"><button id="joinCancel" class="out">${esc(t('common_cancel'))}</button><button id="joinOk" class="go">${esc(t('web_join_ok'))}</button></div>`);
  d.querySelector<HTMLButtonElement>('#joinCancel')!.onclick = () => d.close();
  d.querySelector<HTMLButtonElement>('#joinOk')!.onclick = async () => {
    const err = await sync.join(link);
    const st = d.querySelector('#joinStatus')!;
    if (err) { st.textContent = err; st.classList.add('error'); return; }
    st.textContent = sync.status.paired ? t('web_join_paired', sync.status.check ?? '') : t('web_pair_waiting');
    d.querySelector<HTMLButtonElement>('#joinOk')!.remove();
    d.querySelector<HTMLButtonElement>('#joinCancel')!.textContent = t('common_close');
  };
}
