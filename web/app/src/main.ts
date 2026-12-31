// OnPath web planner (docs/design/web-planner.md). The page mirrors the phone's Plan screen in a web layout: a
// header line (logo, My routes, Import GPX, …; on the right Save and the Phone button), the search pill with the map toolbar beside it (eye,
// compass, locate, Map content), the plan sheet (activity chip, time,
// distance, climb + badge, profile, Points, one primary button) – a bottom sheet on a phone, a side panel on a wide
// screen. The app's own code decides and plans (compiled to Wasm, in a Web Worker): Planner + BRouter, RouteTimes,
// WaypointInsertion, PlanEdits, PlanPoints, PlanHistory (undo / redo), MapGestures (hold and point menus), PoiLinks
// (Google Maps link-out), GpxWriter. The map is the app's style + the same map files, drawn by maplibre-gl JS.
import { floatDialog } from './floatcard';
import { empty } from './geo';
import { esc } from './html';
import { linkPage } from './linkpage';
import * as maplibregl from 'maplibre-gl';
import type { StyleSpecification, GeoJSONSource, MapGeoJSONFeature } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { Protocol } from 'pmtiles';
import maplibreWorkerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import { EngineClient, encPoints as enc, decPoints as dec } from './engine/client';
import type { Activity, PlanResult, PointRow, SharedPlan, Hit } from './engine/types';
import { shareDialog } from './share';
import { RouteProfile, Terrain3D } from './terrainview';
import { FlyOver } from './flyover';
import { STEEP_COLOURS, type ProfileMark } from './profile';
import { PACKED, usePacked, packedGlyphs } from './packed';
import { Cells } from './cells';
import { PIN_CHIP_HALF_W, placeItems, setupSearch, type PinRows, type PlaceCard, type PlaceRole } from './search';
import { HOME_ROW_SHOWN } from './pinmenu';
import { emphasised } from './pinplace';
import { NO_PADDING, roomFor } from './cardanchor';
import { icon, activityIcon, needle, logo, type IconName } from './icons';
import { ActivityPicker, isRouting, LESS_ASPHALT, MORE_ASPHALT, NATURE, NO_FERRIES, type ActivityRow, type PaceChoices } from './activity';
import { RouteThumbs } from './routethumbs';
import { holdMenu, pointRowGroup, setRow, type MenuItem } from './menus';
import { keptStore, searchRecent, type KeptPlaces, type KeptRules } from './keptplaces';
import { Position } from './position';
import { PlanSync, shownTitle, type Draft, type SavedPlan } from './sync';
import { myPlansDialog, joinDialog, openInAppDialog, isAndroidPhone, saveRoute, saveRouteAs, phoneDialog, pairDialog, phonePill, appDate, datedName } from './plans';
import { keepPlan, binPlan, afterSaved, renameRecentIf, renameBinnedIf, startUp as zuletztStartUp, type RecentPlan, wipeRecent } from './recent';
import { fitsFirstRoute, flightMs, settleMs, slice, slicesReady } from './slices';
import { MapContentPanel } from './mapcontent';
import { sortable } from './sortable';
import { slowQuestion, longRouteOk, runHead, planAnyway, notRoutedTexts, setNotRouted, refuseTooLong, type Before, type Head } from './longroute';
import { post, dismiss, onShown } from './msgcard';
import { OneWait } from './onewait';
import { setupGpxImport } from './gpximport';
import { PLAN_LINE, TRACK_UNDER } from './trackcolours';
import { overviewStyle, styleOf, followCover, followPackages } from './overview';
import { PlanGapsLayer } from './plangaps';
import { RubberBand, bandNeighbours } from './rubberband';
import { MapNotices } from './mapnotice';
import { LoadOverlay, watchTiles, ENGINE_UNITS, LINK_UNITS, type PlanIn } from './loadoverlay';
import { WaitFaces } from './waitfaces';
import { loadWaitEngine, waitEngineReady, waitEstimate, loadMs as waitLoadMs, bgSign } from './waitengine';
import { MapAreas, type MapTexts } from './areas';
import { t, tp, lang, languages, switchLanguage, number } from './i18n';
import { appHint } from './apphint';
import { setupSheetSteps } from './sheetstep';
import { installDiag, addDiagSection, problem } from './diag';
import { watchVersion, BUILD } from './version';
import { keepStats, planKey, statsOf, trackKey, statsText } from './planstats';
import { keepShape, lineOnly } from './routeshape';
import { RouteReveal } from './routereveal';
import { poiFeatureAt } from './poipin';
import { onScreen } from './poispread';
import { keepNameLines } from './namelines';
import { installSuggestSwitch, setupSuggest, SUGGEST_LAYERS, suggestOn, type SuggestUi } from './suggest';
import { MultiDay, endPill, type DayPlan } from './multiday';
import { tourText, type Tour } from './tourtext';
/** A track's segments as [lat, lon] lists (Meine Touren's line). */
const trackSegs = (segs: [number, number, number | null][][]) => segs.map((g) => g.map(([la, lo]) => [la, lo] as [number, number]));
import { plannerRouteZooms } from './routezooms';
import { setupSheetPanel } from './sheetpanel';
import { oneTab, inactiveCover } from './onetab';
import './fonts/roboto.css';
import './style.css';
import robotoLicence from './fonts/roboto/OFL.txt?url';
// the licence texts of the open-source parts the bundle ships (MapLibre GL JS, PMTiles, qrcode-generator) – as the app shows its own licence texts
import thirdPartyLicences from './licences/third-party.txt?url';
import { prefGet, prefSet } from './prefs';

const ROUTE = '#1E3FAE';
/** A leg the router has no way for: the error red (style.css --error), dashed (captain 2026-12-11). */
const NO_WAY = '#C62828';
// the plan's points like the app since 2026-11-01 (owner, like Komoot – OnPathColors.PointStart / PointStop / PointGoal,
// MapController.POINT_*): dark green start, near-black stops, dark red goal, no white ring – apart from the blue route by hue
const COLORS = { start: '#245F46', via: '#262A2E', end: '#A32020' };
const base = new URL('./', location.href).href;
const params = new URLSearchParams(location.search);
/** ?debug: developer lines ("Planned in … ms · routing data …") in the sheet's status line (owner 2026-10-30: hidden otherwise). */
const DEBUG = params.has('debug');
// start view: ?at=lon,lat,zoom, else the view kept over the language switch's reload (i18n.switchLanguage), else Meran
const lastView = (() => {
  try { const v = sessionStorage.getItem('onpath.viewOnce'); sessionStorage.removeItem('onpath.viewOnce'); return v; }
  catch { return null; } // expected: storage blocked → the default view
})();
/**
 * The view the map was left at in this browser (owner 2026-12-06 09:48: „mit meran starten ist irgendwie seltsam“): kept on
 * every move (rounded, `onpath.view`), the start view of the next visit; never leaves this browser. Blocked storage or a
 * value that does not read: none (the default view).
 */
const VIEW_KEY = 'onpath.view';
const keptView = (() => {
  const v = prefGet(VIEW_KEY); // storage blocked: null → the default view
  const [lng, lat, zoom] = (v ?? '').split(',').map(Number);
  return v && Number.isFinite(lng) && Number.isFinite(lat) && Number.isFinite(zoom) && Math.abs(lat) <= 85 && Math.abs(lng) <= 180 && zoom >= 0 && zoom <= 22 ? v : null;
})();
const startAt = (params.get('at') ?? lastView ?? keptView ?? import.meta.env.VITE_START ?? '11.16,46.67,12').split(',').map(Number);
/**
 * A first visit (no place in the link, no kept view, no plan in the link): the planner host's rough place of this request
 * (`near`: Cloudflare's place from the IP address, rounded to about 10 km, nothing stored – owner 2026-12-06 09:48, „beim
 * ersten mal brauchen wir den ungefähren ort aus der internet-adresse“). Asked at once, waited for at most [NEAR_WAIT_MS]
 * while the style loads; no answer, another host, an error: the default view as before.
 */
const NEAR_WAIT_MS = 800;
type Near = { lon: number; lat: number; city: string | null };
/** Asked once per browser, ever (owner 2026-12-06 11:10: „diese meldung sollte nur einmal kommen!!“): set when /near is asked. */
const NEAR_ONCE_KEY = 'onpath.nearAsked';
const nearDone = (() => { try { return localStorage.getItem(NEAR_ONCE_KEY) === '1'; } catch { return true; } })(); // expected: storage blocked → never asked (it could not stay once); not prefGet: blocked must read as done
/** ?debug&near=lon,lat,Town – stands in for the host's answer (a test where the own place is built already); without ?debug nothing. */
const nearFake = ((): Near | null => {
  const v = DEBUG ? params.get('near') : null;
  const [lon, lat, ...town] = (v ?? '').split(',');
  return v && Number.isFinite(Number(lon)) && Number.isFinite(Number(lat)) ? { lon: Number(lon), lat: Number(lat), city: town.join(',').trim() || null } : null;
})();
const nearWanted = !nearDone && !(params.get('at') ?? lastView ?? keptView ?? import.meta.env.VITE_START) && !/[#&]p=/.test(location.hash);
if (nearWanted) prefSet(NEAR_ONCE_KEY, '1');
const nearAsk: Promise<Near | null> = !nearWanted ? Promise.resolve(null) : nearFake ? Promise.resolve(nearFake) : Promise.race([
    // a fixed sign „this is the page“ (the host answers only the page, not a bare fetcher) – no browser id: the privacy text names none
    fetch(base + 'near', { cache: 'no-store', headers: { 'x-onpath-page': '1' } })
      .then((r) => (r.status === 200 ? r.json() : null))
      .then((j: { lon?: number; lat?: number; city?: unknown } | null) => (j && Number.isFinite(j.lon) && Number.isFinite(j.lat)
        ? { lon: j.lon!, lat: j.lat!, city: typeof j.city === 'string' && j.city.trim() ? j.city.trim().slice(0, 64) : null } : null))
      .catch(() => null), // expected: no such endpoint (a local or static host), offline – the default view
    new Promise<null>((done) => setTimeout(() => done(null), NEAR_WAIT_MS)),
  ]);
/** The zoom a rough place opens at: the town and its surroundings. */
const NEAR_ZOOM = 10;

/** [kind]: the POI a pinned point was picked from (tap / search hit); not stored – the planner draws the plain point (owner 2026-11-20). */
/** [code] = the kept-place line of a place added from a menu or the search (its „Merken“ in the point menu, owner 2026-11-26). */
type Meta = { pinned: boolean; name?: string; kind?: string; code?: string };
type LatLon = [number, number];
const state = {
  points: [] as LatLon[],
  /** Per point: pinned to a POI / place (passed exactly) and its name – kept from a received plan. */
  meta: [] as Meta[],
  title: null as string | null,
  /** The saved plan (My plans) the page shows, so "Save" writes a new version of it. */
  savedId: null as string | null,
  /** The plan was opened from Meine Touren → Zuletzt (recent.ts) and still belongs to that entry. */
  recentId: null as string | null,
  /** Its name and plan code as saved (the sheet says "Saved as …", and whether the plan changed since). */
  savedTitle: null as string | null,
  savedCode: null as string | null,
  /** The folder the saved plan is in (A-017: one per phone + "none" = Without phone); null for a new route. */
  savedFolder: null as string | null,
  /** The saved route's stored code as opened / last saved here – not moved along by snapping (sync/SaveRule, review sync H3). */
  storedCode: null as string | null,
  /**
   * The plan link (#p=…) the plan on the map came from, while nobody changed it – the route snapping its points onto the ways
   * is no change (CI import-smoke 48755161883: the same link opened again kept the snapped plan as a second draft). Kept in
   * the folder's draft; any edit (commit) ends it.
   */
  linkCode: null as string | null,
  activity: (prefGet('onpath.activity') as Activity) ?? 'HIKE',
  sac: Number(prefGet('onpath.sac') ?? 2),
  plan: null as PlanResult | null,
  /** The open plan came from the phone, routed with another fingerprint (sync field 7, web-sync.md): one grey line. */
  planning: false,
  latest: 0,
  roundTrip: false,
  canUndo: false,
  canRedo: false,
  /** "Very long plan" was cancelled with nothing to take back: the points stay without a route (app: NotRouted.LONG). */
  notRouted: false,
  /** A multi-day tour (multiday.ts, docs/design/multi-day-tours.md): days, limits, night marks by point index; null = a normal plan. */
  tour: null as Tour | null,
};
/** The multi-day tour UI (multiday.ts) – set up once the sheet and the map exist; render() asks it. */
let multiDay: MultiDay | null = null;
/**
 * The tour beside the engine's undo / redo history (which keeps only the points): one snapshot per historyRecord, so
 * every tour action is one undo step like a point edit (multi-day tours §2: „each is one undo step“).
 */
const tourUndo: (Tour | null)[] = [], tourRedo: (Tour | null)[] = [];
/**
 * The saved route a step cut off, beside the history like the tour (null = the step cut nothing): a plan emptied – Neu planen,
 * Clear, its last point deleted, an Undo back to no point – is a new plan, never the saved one it shared a start with; the step
 * back brings the link back, the step forth cuts it again (the app's PlanDocument.cutLink, captain 2026-12-06 after donald's smoke on fb13da244).
 */
type SavedLink = { savedId: string | null; savedTitle: string | null; savedCode: string | null; savedFolder: string | null; storedCode: string | null; title: string | null };
const linkUndo: (SavedLink | null)[] = [], linkRedo: (SavedLink | null)[] = [];
const savedLinkNow = (): SavedLink => ({ savedId: state.savedId, savedTitle: state.savedTitle, savedCode: state.savedCode, savedFolder: state.savedFolder, storedCode: state.storedCode, title: state.title });
function setSavedLink(l: SavedLink) {
  state.savedId = l.savedId; state.savedTitle = l.savedTitle; state.savedCode = l.savedCode; state.savedFolder = l.savedFolder; state.storedCode = l.storedCode; state.title = l.title;
}
/** The route shown → the GPX track under it (gpximport.ts planShown; set once the import is set up – a plan can come first). */
let trackUnderPlan: (plan: PlanResult | null) => void = () => {};
/** The tour the next commit sets (a rule's result, a loaded plan, Neu); undefined = the marks follow the edit (R6). */
let nextTour: Tour | null | undefined;
/** Names and pins by point value, also for points only undo / redo can bring back (the app: PlanHistory.allPoints). */
const known = new Map<string, Meta>();
/** A pairing link (#pair=…) this page was opened with – taken out of the address at once (it holds the secret). */
const pairLink = /[#&]pair=/.test(location.hash) ? location.href : null;
if (pairLink) history.replaceState(null, '', location.href.split('#')[0]);

/**
 * The header (owner 2026-11-06, A – "everything I do with a plan belongs together"): left after the brand ONE plan bar
 * like a file menu – [+ Neu] [📂 Öffnen] [💾 Speichern ▾] [📱 Aufs Handy ▾]; right only Help, the app link and the
 * language. Phone width: the bar is one "Plan ▾" drop-down (the same buttons as rows, the ▾ entries spelled out, Help and
 * the app link at its end). `.wonly` = only in the wide bar, `.ponly` = only in the phone drop-down.
 */
const hb = (id: string, ic: IconName, label: string, cls = '', extra = '') =>
  `<button id="${id}" class="pb ${cls}" role="menuitem" title="${esc(label)}" ${extra}>${icon(ic, 20)}<span class="lbl">${esc(label)}</span></button>`;
const more = (id: string, menu: string, label: string) =>
  `<button id="${id}" class="pb splitmore wonly" aria-haspopup="menu" aria-expanded="false" aria-controls="${menu}" title="${esc(label)}" aria-label="${esc(label)}">${icon('dropDown', 20)}</button>`;
/** The website's pages for this language (web/strings: the app, privacy, legal notice) – calm links, new tab. */
const siteLink = (key: string, label: string, cls = '') =>
  `<a class="${cls}" href="${t(key)}" target="_blank" rel="noopener">${esc(label)}</a>`;

document.title = t('web_page_title');
// No WebGL2 (old browser, hardware acceleration off, some headless browsers): maplibre cannot draw and the page would
// stay blank without a word (owner 2026-10-30) – say so plainly and stop here.
if (!hasWebGl2()) {
  stopPage(t('web_no_webgl_title'), t('web_no_webgl_text'));
  console.warn('[map] no WebGL2 – the map cannot be drawn');
  await new Promise(() => {}); // expected: nothing else can run without a map
}
// The routing engine is TeaVM WasmGC (review 2026-11-01, web H2): Safari / iOS before 18.2, Chrome < 119, Firefox < 120
// cannot run it – a reload never helps, so say plainly that the browser is too old, before anything else loads.
if (!hasWasmGc()) {
  oldBrowserPage();
  await new Promise(() => {}); // expected: the planner cannot run without its engine
}
document.querySelector<HTMLDivElement>('#app')!.innerHTML = `
  <header id="header">
    <a class="brand" href="${t('web_url_app')}" target="_blank" rel="noopener" title="${esc(t('web_brand_title'))}">${logo(30)}<span class="wordmark">OnPath <span class="product">${esc(t('web_product'))}</span></span></a>
    <button id="menuBtn" class="pb planmenubtn" aria-haspopup="menu" aria-expanded="false" aria-controls="mainMenu">${icon('route', 20)}<span class="lbl">${esc(t('web_plan_menu'))}</span>${icon('dropDown', 20)}</button>
    <button id="phoneMini" class="iconbtn phonemini" aria-haspopup="dialog" hidden>${icon('phone', 22)}<i class="syncdot" aria-hidden="true"></i></button>
    <nav id="mainMenu" class="planbar" aria-label="${esc(t('web_plan_menu'))}">
      ${hb('newPlan', 'add', t('web_plan_new'), 'newbtn', 'disabled')}
      <button id="importGpx" class="pb wonly importbtn" role="menuitem" title="${esc(t('web_import_gpx_title'))}" aria-label="${esc(t('routes_import_gpx'))}">${icon('upload', 20)}<span class="lbl">GPX</span></button>
      ${hb('menuPlans', 'folder', t('routes_title'))}
      <button id="menuMultiDay" class="pb multidaybtn" role="menuitem" title="${esc(t('days_plan_tour'))}"><span class="ponly noic" aria-hidden="true"></span><span class="lbl wonly">${esc(t('web_multiday_word'))}</span><span class="lbl ponly">${esc(t('days_plan_tour'))}</span></button>
      <button id="menuPlanAsTour" class="pb ponly" role="menuitem" title="${esc(t('days_plan_as_tour'))}" disabled><span class="noic" aria-hidden="true"></span><span class="lbl">${esc(t('days_plan_as_tour'))}</span></button>
      ${hb('menuImportGpx', 'fileOpen', t('routes_import_gpx'), 'ponly')}
      <span class="split">${hb('menuSavePlan', 'save', t('common_save'), 'savebtn', 'data-state="empty" disabled')}${more('saveMore', 'saveMenu', t('web_save_more'))}</span>
      ${hb('menuSaveAs', 'edit', t('web_save_as'), 'ponly', 'disabled')}
      ${hb('menuExportGpx', 'download', t('common_export_gpx'), 'ponly', 'disabled')}
      ${hb('syncBadge', 'phone', t('web_to_phone'), 'phonebtn', 'aria-haspopup="dialog"').replace('<span class="lbl">' + esc(t('web_to_phone')) + '</span>',
        `<span class="lines"><span class="l1"><span class="lbl">${esc(t('web_to_phone'))}</span><i class="syncdot" aria-hidden="true" hidden></i></span><span class="sub" hidden></span></span>`)}
      ${hb('menuPhone', 'sync', t('web_phone_menu'), 'ponly')}
      <span class="sep ponly" aria-hidden="true"></span>
      ${hb('menuAboutP', 'help', t('web_nav_help'), 'ponly')}
      <a class="pb navlink ponly" role="menuitem" href="${t('web_url_try')}" target="_blank" rel="noopener">${icon('download', 20)}<span class="lbl">${esc(t('web_link_app'))}</span></a>
    </nav>
    <div id="saveMenu" class="menu headmenu" role="menu" hidden>
      <button id="saveAsItem" role="menuitem">${icon('edit', 20)}<span>${esc(t('web_save_as'))}</span></button>
      <button id="exportGpxItem" role="menuitem">${icon('download', 20)}<span>${esc(t('common_export_gpx'))}</span></button>
    </div>
    <span class="hint muted">${esc(t('web_header_hint'))}</span>
    <span id="headRight" class="headright">
      <span class="testpill testpill-head" aria-hidden="true" hidden>${esc(t('web_test_pill'))}</span>
      <button id="menuAbout" class="pb quietbtn" title="${esc(t('web_nav_help'))}">${icon('help', 20)}<span class="lbl">${esc(t('web_nav_help'))}</span></button>
      <span id="langSwitch" class="langswitch" role="group" aria-label="${esc(t('web_lang_switch'))}">${languages.map((l) =>
        `<button data-lang="${l}" lang="${l}" aria-pressed="${l === lang}" title="${esc(t('web_lang_name_' + l))}">${l.toUpperCase()}</button>`).join('')}</span>
    </span>
  </header>
  <div id="stage">
  <!-- the test planner's sign (Chriss 2026-12-12, as the app's TestPill: the word is the same in every language) -->
  <span class="testpill testpill-map" aria-hidden="true" hidden>${esc(t('web_test_pill'))}</span>
  <div id="map"></div>
  <!-- the pill row (Chriss 2026-12-11): on a wide screen the tool pill and the search pill side by side in the middle of the
       free map room; else it is no box of its own (display: contents) and the top bar stands where it always did -->
  <div id="pillrow" class="pillrow">
  <div id="topbar" class="topbar">
  <div id="searchbox"></div>
  <span class="barsep" aria-hidden="true"></span>
  <div id="toolbar" class="toolbar" role="toolbar" aria-label="${esc(t('web_map_tools'))}">
    <!-- the app's one order (MapFooter, owner 2026-11-26 Daumen-Karte): compass · locate · whole route · eye -->
    <button id="compass" class="tool"></button>
    <button id="locate" class="tool"></button>
    <button id="fitRoute" class="tool" aria-label="${esc(t('web_fit_route'))}" disabled>${icon('fitScreen')}</button>
    <button id="eye" class="tool" aria-label="${esc(t('plan_hold_hide_route'))}" title="${esc(t('plan_hold_hide_route'))}" disabled>${icon('eye')}</button>
    <button id="terrain3d" class="tool three" aria-pressed="false" disabled>${esc(t('web_terrain_3d'))}</button>
    <span class="sep"></span>
    <button id="mapContent" class="tool wide" aria-haspopup="dialog" title="${esc(t('web_map_content_title'))}">${icon('layers')}<span>${esc(t('web_map_content'))}</span>${icon('dropDown', 18)}</button>
  </div>
  <!-- undo / redo in their own pill under the bar's right end (the app's UndoPill, owner 2026-11-08: ↶ ↷ in the tool row read
       as „turn the map“) – two round buttons, shown only while something can be undone or redone, the other one greyed -->
  <div id="undoPill" class="undopill" role="group" hidden>
    <button id="undo" class="tool" aria-label="${esc(t('plan_undo'))}" title="${esc(t('web_undo_title'))}" disabled>${icon('undo')}</button>
    <button id="redo" class="tool" aria-label="${esc(t('plan_redo'))}" title="${esc(t('web_redo_title'))}" disabled>${icon('redo')}</button>
  </div>
  </div>
  <!-- a wide screen with the panel slid out: the search as its own pill at the top left (sheetpanel.ts, Chriss 2026-12-13) -->
  <div id="searchPill" class="searchpill" hidden></div>
  </div>
  <div id="placecard" class="placecard" hidden></div>
  <div id="mapnotes" class="mapnotes" hidden></div>
  <div id="threeDNote" class="threednote" hidden>${esc(t('web_terrain_view_only'))}<br><span class="turnhint">${
    esc(t(matchMedia('(pointer: coarse)').matches ? 'web_terrain_turn_touch' : 'web_terrain_turn_mouse'))}</span></div>
  <section id="bigProfile" class="bigprofile" aria-label="${esc(t('plan_elevation_profile'))}" hidden>
    <div class="bphead"><b>${esc(t('plan_elevation_profile'))}</b><span class="bplegend muted small">${
      ['< 5 %', '5–10 %', '10–15 %', '> 15 %'].map((l, i) => `<span><i style="background:${STEEP_COLOURS[i]}"></i>${esc(l)}</span>`).join('')}</span>
      <button class="iconbtn bpclose" aria-label="${esc(t('common_close'))}" title="${esc(t('common_close'))}">${icon('close', 20)}</button></div>
    <div class="bpplot"></div>
  </section>
  <div id="footer"><button id="credits" class="credit" aria-label="${esc(t('plan_map_credits'))}">© OpenStreetMap · OpenMapTiles</button>
    <span class="sitelinks">${siteLink('web_url_privacy', t('web_link_privacy'))}<span aria-hidden="true">·</span>${siteLink('web_url_legal', t('web_link_legal'))}</span></div>
  <section id="sheet" aria-label="${esc(t('web_plan_sheet'))}">
    <button id="handle" aria-label="${esc(t('plan_resize_panel'))}" title="${esc(t('plan_resize_panel'))}" aria-controls="sheet"><span></span></button>
    <!-- the facts first of all (owner 2026-11-07: „Routenlänge und Höhen ↑/↓ als oberstes – das ist immer das Wichtigste“):
         time · length · ↑ over ↓ in one row (Chriss 2026-12-26), then max and the difficulty -->
    <!-- the sheet in groups (Chriss 2026-12-10): the tour – its name with Share –, its numbers, how it is routed (difficulty,
         ferries avoided), then what changes it (activity, reverse, round trip) as quiet tonal pills; a fine line between -->
    <div class="planhead">
      <div id="summary"><span id="planName" class="planname" hidden></span><div class="headline"></div><div class="subline"></div>
        <div id="props" class="props" hidden><span id="diffBadge"></span>
          <div id="ferryLine" class="ferryline" hidden>${icon('boat', 18)}<b>${esc(t('web_ferries_avoided'))}</b>
            <button id="ferryOff" class="iconbtn" title="${esc(t('web_ferries_allow'))}" aria-label="${esc(t('web_ferries_allow'))}">${icon('close', 18)}</button></div></div></div>
      <button id="share" class="sharebtn pill" aria-label="${esc(t('web_share_needs_two'))}" title="${esc(t('web_share_needs_two'))}" disabled>${icon('share', 18)}<span>${esc(t('web_share'))}</span></button>
      <button id="sheetStep" class="iconbtn" aria-controls="sheet"></button>
    </div>
    <!-- a GPX track under the plan (field B, Chriss 2026-12-10): how much the plan follows it and the stretches away, under
         the difficulty across the sheet's width (gpximport.ts devList) -->
    <div id="gpxDevs" hidden></div>
    <div class="sheethead">
      <button id="activityChip" class="chip pill" aria-haspopup="menu" aria-expanded="false"></button>
      <!-- the app's PlanActions (owner 2026-10-31, no ⋯): icon + word; Save is the header's, GPX is in Share; „Als Mehrtagestour
           planen“ is the header's Mehrtagestour with a plan open (Chriss 2026-12-10) -->
      <span id="planActions" class="planactions" role="group" hidden>
        <!-- no ✕ Neu planen here (owner 2026-11-06): the plan bar's + Neu is the one way – a deliberate difference to the app -->
        <button id="reverse" class="textbtn pill">${icon('swap', 16)}${esc(t('plan_reverse'))}</button>
        <button id="roundTrip" class="textbtn pill">${icon('loop', 16)}${esc(t('plan_round_trip'))}</button>
      </span>
    </div>
    <!-- the empty plan (Chriss 2026-12-09): how to begin, and that a GPX file can be dropped on the map (gpximport.ts) -->
    <p id="emptyHint" class="emptyhint muted small">${esc(t('web_empty_plan_hint'))}</p>
    <div id="savedLine" class="savedline muted small" hidden></div>
    <div id="notice" class="notice" hidden></div>
    <div id="offmap" class="offmap" hidden></div>
    <button id="warning" class="notice warnline" aria-expanded="false" hidden></button>
    <ul id="spots" class="spots" hidden></ul>
    <!-- the points after facts, plan row and lines (owner 2026-11-07, the phone's order; Google Maps' list): handles, + Ziel hinzufügen -->
    <div id="pointsSection" hidden>
      <!-- the phone's full sheet hides the map's undo pill: the same ↶ ↷ at the „Punkte“ title (the app's UndoPill inSheet,
           owner 2026-11-18 answer 4) – shown with the title only while the map's pill steps back (body.undo-crowded) -->
      <div class="pointshead"><b>${esc(t('plan_points'))}</b><div id="sheetUndoPill" class="sheetundo" role="group" hidden>
        <button id="sheetUndo" class="tool" aria-label="${esc(t('plan_undo'))}" title="${esc(t('web_undo_title'))}" disabled>${icon('undo')}</button>
        <button id="sheetRedo" class="tool" aria-label="${esc(t('plan_redo'))}" title="${esc(t('web_redo_title'))}" disabled>${icon('redo')}</button></div></div>
      <ol id="points"></ol>
      <button id="addDest" class="adddest">${icon('add', 18)}<span>${esc(t('web_add_destination'))}</span></button>
    </div>
    <div id="profile"></div>
    <div id="infoline" class="infoline" hidden></div>
    <button id="changedLine" class="infoline changedline" hidden></button>
    <div id="breakdown" class="breakdown" hidden></div>
    <div id="status" class="status muted" role="status"></div>
    <div id="apphint"></div>
  </section>
  </div>`;

const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const phoneWidth = () => matchMedia('(max-width: 700px)').matches;
// one wait at a time (onewait.ts, owner 2026-11-13): every wait says whether it wants to show, one shows (body[data-wait])
const waits = new OneWait(document.body);
onShown((m) => waits.set('box', m?.id === 'routing'));
/** The sync once it exists (the header's Save is drawn before it). */
let syncRef: PlanSync | null = null;
/**
 * The shown route: empty (fewer than two points), save (new, or changed since it was saved), saved (and unchanged).
 * Declared before the first saveEntry call below: the dev server (unbundled ES module) keeps `let` in its temporal dead
 * zone, so a later declaration crashed `npm run dev` ("Cannot access 'saveState' before initialization", donald 2026-11-13).
 */
let saveState: 'empty' | 'save' | 'saved' = 'empty';
saveEntry('empty'); // the header's Save: greyed until a route exists (renderSaved keeps it current)
// the plan sheet's three steps (sheetstep.ts – the app's PlanSize): handle, chevron, a click on the summary; remembered
/** A shared link's first route is loading on a phone: the peek shows the link's name, the wait is the load overlay. */
let linkOpening = false;
const sheetSteps = setupSheetSteps($('sheet'), $('handle'), $<HTMLButtonElement>('sheetStep'), $('summary'), () => {}, () => state.points.length);
// wide screens: the search on top of the panel, the tool pill in the map's middle, the panel slides out with its tab (sheetpanel.ts, owner 2026-11-28, Chriss 2026-12-13);
// slid in or out, the map shows the whole tour in the room it has now
const sheetPanel = setupSheetPanel($('sheet'), $('searchbox'), $('topbar'), document.querySelector<HTMLElement>('#topbar .barsep')!, $('stage'),
  $('searchPill'), () => setTimeout(() => { console.info(`[map] side panel ${sheetPanel.hidden ? 'out' : 'in'}: the whole route in the room left`); if (state.points.length) fitRouteNow(); }, 300));
void sheetPanel;

// ---- map ----
maplibregl.setWorkerUrl(maplibreWorkerUrl); // the bundle moves maplibre's module worker; tell it where
const pmtiles = new Protocol();
maplibregl.addProtocol('pmtiles', pmtiles.tile);
// Map: the map server's cells (default), or one flat map folder (?map=folder, and the packed preview)
const useCells = params.get('map') !== 'folder' && import.meta.env.VITE_MAP !== 'folder';
const cells = new Cells(params.get('data') ?? base + 'data/');
const mapFolder = params.get('data') ?? base + 'map/'; // folder mode only
if (useCells) maplibregl.addProtocol('cell', cells.protocol);
installDiag(DEBUG); // the problem log, window.__diag(), ?debug → "Copy diagnostics" (diag.ts)
installSuggestSwitch(DEBUG); // ?debug → „Tourvorschläge: an / aus“: the off-switch of the round-trip suggestions (suggest.ts); off = nothing
watchVersion(); // a newer planner deployed while this tab is open: one box "New version of the planner" [Reload] (version.ts)
addDiagSection(() => `build: ${BUILD}`);
const baseStyle = await loadStyle();
const near = await nearAsk;
if (near) console.info('[map] first visit: opens near the rough place the host gave'); // never the place itself – no diagnostics, no screenshot carries it
/** The style's own sources and layers – what Meine Touren's map pictures draw (routethumbs.ts), never the page's additions. */
const baseIds = { sources: new Set(Object.keys(baseStyle.sources)), layers: new Set(baseStyle.layers.map((l) => l.id)) };
// the glide after a drag starts at the finger's speed (MapLibre's own starts at half of it) and lasts about as long as the
// app's (map/MapGlide.kt): 0.75 s and 340 px at 1500 px/s
const GLIDE = { linearity: 0.6, deceleration: 2000, maxSpeed: 2400 };
const map = new maplibregl.Map({
  // start view: ?at=lon,lat,zoom, else the build's VITE_START (preview), else Meran
  container: 'map', style: baseStyle, center: near ? [near.lon, near.lat] : [startAt[0], startAt[1]], zoom: near ? NEAR_ZOOM : startAt[2],
  attributionControl: false, maxPitch: 0, // like the app: turn yes, tilt no
  dragPan: GLIDE,
});
(window as unknown as { __viewText: () => string }).__viewText = () => { // read by i18n.switchLanguage before it reloads
  const c = map.getCenter();
  return `${c.lng.toFixed(5)},${c.lat.toFixed(5)},${map.getZoom().toFixed(2)}`;
};

(window as unknown as { __map: maplibregl.Map }).__map = map; // for the browser tests
// the scale bar sits in our footer, above the short credit (the app's MapFooter)
$('footer').prepend(new maplibregl.ScaleControl({ unit: 'metric', maxWidth: 90 }).onAdd(map));
map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'bottom-right'); // zoom ± (wide screens; the compass is in the toolbar)
if (useCells) map.on('moveend', () => cells.loadPois(map));
// the start view of the next visit (keptView): where the map is left, rounded to about 10 m
map.on('moveend', () => {
  const c = map.getCenter();
  prefSet(VIEW_KEY, `${c.lng.toFixed(4)},${c.lat.toFixed(4)},${map.getZoom().toFixed(2)}`); // storage blocked: the next visit opens on the default view
});
// the terrain view (terrainview.ts, owner 2026-11-05): the profile linked to the map, 3D on demand
const routeProfile = new RouteProfile(map, ROUTE, $('profile'), $('bigProfile'), (open, auto) => {
  document.body.classList.toggle('bigprofile-open', open);
  if (open && !auto) fitRoute(); // opened by hand: the whole route above the big profile
});
// wide screens: the profile lies along the map's bottom edge for good (owner 2026-11-07, A + B's profile); phone: on demand
const pinProfile = () => { routeProfile.pinned = !phoneWidth(); };
pinProfile();
matchMedia('(max-width: 700px)').addEventListener('change', pinProfile);
// the big profile's marked range: length · time · climb from the engine (the plan's own time model, WebPace.rangeStats)
routeProfile.rangeStats = async (a, b) => JSON.parse((await engine.call('rangeStats', enc(state.points), state.activity, state.sac, a, b)) || 'null');
const terrain3d = new Terrain3D(map, $<HTMLButtonElement>('terrain3d'), $('threeDNote'), () => markers.forEach((m) => m.setDraggable(!terrain3d.on)),
  () => { // 3D frames the route like the fit button (clear of the sheet and the big profile)
    const b = routeBounds();
    if (!b) return null;
    const p = map.getPadding();
    if (p.top || p.bottom || p.left || p.right) map.setPadding(NO_PADDING);
    const padding = fitPadding(), cam = map.cameraForBounds(b, { padding, maxZoom: 16 });
    return cam?.zoom != null ? { center: b.getCenter(), zoom: cam.zoom, padding } : null;
  });
new FlyOver(map, terrain3d, routeProfile, $('terrain3d')); // 3D: fly along the route (owner 2026-11-06, D)
(window as unknown as { __terrain: Terrain3D }).__terrain = terrain3d; // for the browser tests
(window as unknown as { __profile: RouteProfile }).__profile = routeProfile;
// in 3D a point's pin stands on the ground: placed again once the heights under it are loaded (before that it sat at 0 m)
map.on('idle', () => { if (terrain3d.on) markers.forEach((m) => m.setLngLat(m.getLngLat())); });
keepNameLines(map); // the path names above their paths, with even letters
if (useCells) followCover(map, cells.found); // the overview hides where the cells' detailed map is
if (useCells) cells.attach(map); // a failed cell file is tried again by reloading its source (cells.ts)
/** The app's Diagnostics line (routing/RoutingFingerprint + the loaded rd5 dates), refreshed after each plan. */
let routingLine = '-';
addDiagSection(() => `routing: ${routingLine}`);
addDiagSection(() => {
  const c = map.getCenter();
  return `map: ${c.lng.toFixed(3)},${c.lat.toFixed(3)} z${map.getZoom().toFixed(1)}, style loaded ${map.isStyleLoaded()}, tiles loaded ${map.areTilesLoaded()}` +
    (useCells ? '\n' + cells.diag() : '') + `\nmap strip: ${$('mapnotes').innerText.replace(/\n/g, ' | ') || '-'}`;
});
map.on('error', (e) => { problem('map', 'map error', e.error); console.error(e.error); }); // maplibre's own; logged as before
if (useCells) followPackages(map, cells.packages); // region packages (z7–9): the overview's labels left out there
/**
 * The plan points grow with the zoom like the app's map/PointMarkSize (owner 2026-11-27, variant 2): about 20 % over the
 * map's POI symbols (their icon-size curve by zoom, a 21 px disc at size 1), never under 20 px – out in the region view a
 * point no longer covers its neighbours. Only the picture; a click / drag keeps the marker's own box.
 */
const POI_SIZE: [number, number][] = [[12, 0.45], [12.9, 0.5], [13, 0.78], [15, 0.92], [17, 1.05]];
function pinPx(zoom: number): number {
  let s = POI_SIZE[0][1];
  for (let i = 0; i < POI_SIZE.length; i++) {
    const [z, v] = POI_SIZE[i];
    if (zoom >= z) s = v;
    else { if (i > 0) { const [z0, v0] = POI_SIZE[i - 1]; s = v0 + (v - v0) * (zoom - z0) / (z - z0); } break; }
  }
  return Math.round(Math.max(20, 1.2 * 21 * s));
}
const pinSize = () => map.getContainer().style.setProperty('--pin-px', `${pinPx(map.getZoom())}px`);
map.on('zoom', pinSize);
map.on('load', () => {
  pinSize();
  if (useCells) cells.loadPois(map);
  map.addSource('planned-route', { type: 'geojson', data: empty() });
  const routed = ['==', ['get', 'straight'], false] as maplibregl.FilterSpecification;
  const straight = ['==', ['get', 'straight'], true] as maplibregl.FilterSpecification;
  map.addLayer({ id: 'planned-route-casing', type: 'line', source: 'planned-route', filter: routed,
    layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': '#fff', 'line-width': 10 } });
  map.addLayer({ id: 'planned-route', type: 'line', source: 'planned-route', filter: routed,
    layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': ROUTE, 'line-width': 6 } });
  map.addLayer({ id: 'planned-straight', type: 'line', source: 'planned-route', filter: straight,
    // a leg the router said „no way“ for in the error red, a leg still waiting / not worked out blue (captain 2026-12-11:
    // „wartet“ and „geht nicht“ apart – Chriss' Papua New Guinea plan showed a failed goal like a leg being worked out)
    paint: { 'line-color': ['case', ['==', ['get', 'noWay'], true], NO_WAY, ROUTE], 'line-width': 4, 'line-dasharray': [1.5, 1.5] } });
  // direction of travel: small white chevrons along the routed legs (the app's MapController.addDirectionArrows)
  map.addImage('route-arrow', arrowImage(), { pixelRatio: 2 });
  map.addLayer({ id: 'planned-route-arrows', type: 'symbol', source: 'planned-route', filter: routed, layout: {
    'symbol-placement': 'line', 'symbol-spacing': ['interpolate', ['linear'], ['zoom'], 12, 60, 16, 90],
    'icon-image': 'route-arrow', 'icon-size': ['interpolate', ['linear'], ['zoom'], 12, 0.55, 16, 0.8],
    'icon-rotation-alignment': 'map', 'icon-keep-upright': false, 'icon-allow-overlap': true, 'icon-ignore-placement': true } });
  // the ferry crossings over the route and its arrows (the app's MapController SRC_FERRY, captain 2026-12-08): a white band
  // hides the route there, the ferry blue of the way bars (BreakdownRules "ferry") dashed on it
  map.addSource('planned-ferry', { type: 'geojson', data: empty() });
  map.addLayer({ id: 'planned-ferry-casing', type: 'line', source: 'planned-ferry',
    layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': '#fff', 'line-width': 10 } });
  map.addLayer({ id: 'planned-ferry', type: 'line', source: 'planned-ferry',
    layout: { 'line-join': 'round' }, paint: { 'line-color': '#2F86C9', 'line-width': 6, 'line-dasharray': [1.2, 0.8] } });
  routeProfile.addLayers();
  band = new RubberBand(map, ROUTE); // the line that follows a dragged point (rubberband.ts)
  terrain3d.render();
  applyMapContent();
  lookReady = true; applyActivityLook();
  render();
});

// The style the app ships, pointed at web URLs; sources whose file is not there are left out (no blank errors).
async function loadStyle(): Promise<StyleSpecification> {
  // cells: with the world overview below z10 when its files are deployed (overview.ts – the app's Overview.merge)
  const s: StyleSpecification = (useCells ? await overviewStyle(base, pmtiles) : null) ?? await styleOf(await fetch(base + 'style/onpath.json'));
  plannerRouteZooms(s); // routes further out than on the phone (routezooms.ts, owner 2026-11-20)
  if (useCells) {
    s.glyphs = PACKED ? packedGlyphs(base) : base + 'fonts/{fontstack}/{range}.pbf';
    s.sprite = base + 'sprites/onpath';
    return cells.style(s);
  }
  const data = mapFolder;
  const fix = (u: string) => u.replace('pmtiles://file://{DATA_DIR}/', 'pmtiles://' + data).replace('file://{DATA_DIR}/', data);
  s.glyphs = PACKED ? packedGlyphs(base) : base + 'fonts/{fontstack}/{range}.pbf';
  s.sprite = base + 'sprites/onpath';
  const missing = new Set<string>();
  await Promise.all(Object.entries(s.sources).map(async ([id, src]) => {
    const x = src as { url?: string; data?: unknown };
    if (typeof x.url === 'string') x.url = fix(x.url);
    if (typeof x.data === 'string') x.data = fix(x.data);
    const file = (x.url ?? (x.data as string)).replace('pmtiles://', '');
    const ok = PACKED && file.endsWith('.pmtiles') ? await usePacked(pmtiles, file)
      : await fetch(file, { method: 'HEAD' }).then((r) => r.ok).catch(() => false); // expected: offline – left out and named in the status line below
    if (!ok) missing.add(id);
  }));
  for (const id of missing) delete s.sources[id];
  s.layers = s.layers.filter((l) => !('source' in l) || !missing.has(l.source as string));
  if (missing.size) status(t('web_map_files_missing', [...missing].join(', ')));
  return s;
}

// ---- engine ----
const engine = new EngineClient();
const planGaps = new PlanGapsLayer(map); // points the route does not reach (plangaps.ts)
(window as unknown as { __engine: EngineClient }).__engine = engine; // for the browser tests (timings)
(window as unknown as { __state: typeof state }).__state = state; // for the browser tests (pace: the plan the sheet shows)
(window as unknown as { __shareDialog: typeof shareDialog }).__shareDialog = shareDialog; // share-smoke: a plan too big for a QR code
(window as unknown as { __render: () => void }).__render = () => render(); // for the browser tests (a state they set, drawn)
status(t('web_engine_loading'), 'busy');
/**
 * This browser's JS heap limit in MiB – Chromium only (performance.memory.jsHeapSizeLimit; the engine worker gets the same
 * limit): a plan whose routing data needs more is refused before its download (heapfit.ts – out of memory takes the whole
 * Chromium tab down). 0 = not told (Firefox, Safari).
 */
function heapLimitMb(): number {
  const m = (performance as unknown as { memory?: { jsHeapSizeLimit?: number } }).memory;
  return m?.jsHeapSizeLimit && m.jsHeapSizeLimit > 0 ? Math.floor(m.jsHeapSizeLimit / 1048576) : 0;
}
/** The engine, loaded with two more tries on a failed download (a network blip at start must not need a reload). */
async function configureEngine() {
  for (let i = 0; ; i++) {
    // ?slowRoute=ms: the tests' slow router (worker.ts hold – robust-smoke 9)
    const r = await engine.configure(base, params.get('segments') ?? base + 'segments/', PACKED, lang, Number(params.get('slowRoute') ?? 0) || 0,
      Number(params.get('slowDetour') ?? 0) || 0, heapLimitMb());
    if (r.ok || r.unsupported || i >= 2) return r;
    problem('engine', 'routing engine not loaded – trying again', r.error);
    await new Promise((res) => setTimeout(res, 3000 * (i + 1)));
  }
}
const ready = configureEngine().then((r) => {
  if (r.ok) {
    document.body.dataset.engine = 'ready'; // the browser tests wait for this (the timing line is ?debug only)
    status(DEBUG ? t('web_engine_ready', Math.round(r.stats?.engineLoadMs ?? 0)) : '');
  } else if (r.unsupported) {
    problem('engine', 'routing engine cannot run in this browser', r.error, 'error');
    oldBrowserPage();
  } else {
    problem('engine', 'routing engine not loaded', r.error, 'error'); // the detail goes to the diagnostics only
    status(t('web_engine_failed'), 'error');
  }
  return r.ok;
});
// the pace setting (the app's Settings → Pace, Prefs keys hikePaceLevel / bikePaceLevel) before the first plan
const pace = { hike: prefGet('onpath.hikePaceLevel') ?? 'AVERAGE', bike: prefGet('onpath.bikePaceLevel') ?? 'AVERAGE' };
// „Markierten Wegen folgen“ (the app's Settings → Planen, core MarkedTrails, owner 2026-11-27: 0 Weniger · 1 Standard ·
// 2 Mehr): kept in this browser (the app does not sync it), handed to the engine before the first plan. A plan brings its
// own (PlanCode tag 8, Chriss 2026-11-29 21:43): [trails] is the open plan's level, [deviceTrails] this browser's setting,
// which a new plan takes (an empty plan, a GPX, a track, a suggestion). An old code without the field routes with this
// browser's, and stays without one ([codeTrails] null) until the level is set here: filled in, it would come back changed.
// Nothing stored = Standard (Number(null) would be 0, „Weniger“).
const storedTrails = prefGet('onpath.markedTrails');
let deviceTrails = storedTrails === '0' || storedTrails === '2' ? Number(storedTrails) : 1;
let trails = deviceTrails;
/** The level the open plan's codes carry; null = none (an old plan's, not known). */
let codeTrails: number | null = deviceTrails;
/** The open plan's level [level] (its own), handed to the engine before the plan's route; null / unknown = this browser's –
 *  a [fresh] plan takes it as its own, an opened one's code stays without. */
function planTrails(level: number | null | undefined, fresh: boolean) {
  // its own routing value: a level 0…2, + 4 with „Fähren meiden“, + the „Wegwahl“ bits (core MarkedTrails, WayChoice)
  const own = level != null && isRouting(level) ? level : null;
  codeTrails = own ?? (fresh ? deviceTrails : null);
  const l = own ?? deviceTrails;
  if (l === trails) return;
  trails = l;
  engine.call('markedTrailsSet', l).catch((e) => problem('plan', 'the plan\'s marked-trails level not set', e));
}
/** The routing profile in one key: activity, T level, both pace levels, the marked-trails level. */
function profileKey() { return `${state.activity}|${state.sac}|${pace.hike}|${pace.bike}|${trails}`; }
const paceReady: Promise<void> = ready.then(async (ok) => {
  if (!ok) return;
  try {
    const r = JSON.parse(await engine.call('paceSet', pace.hike, pace.bike));
    pace.hike = r.hike; pace.bike = r.bike; // unknown names → the app's rule (Pace.of)
  } catch (e) { console.warn('pace not set – the default (Average) is used', e); }
  try { trails = Number(await engine.call('markedTrailsSet', trails)); } // a broken stored value → Standard (MarkedTrails.of)
  catch (e) { problem('plan', 'marked trails not set – Standard is used', e); }
  await costTell(Number(prefGet('onpath.routeFactor') ?? '0'));
});

/**
 * The browser's routing memory (RouteCost.capKm in the phone's MB) – owner 2026-11-29 12:32 „anfangen zu planen, wenn das
 * technisch möglich ist“: 0 = the engine's fixed upper limit (WebApi.BROWSER_CAP_KM) – Chromium checks the real need
 * against its heap before each plan (heapfit.ts), Firefox catches a crashed worker (client.ts failAll) and keeps the plan.
 * SAFARI (WebKit – every browser on iOS too) tells neither its heap nor deviceMemory and was not measured: it keeps the
 * cautious limit of before, a 4 GB device = 340 km straight a leg (290 phone MB). navigator.deviceMemory is not read any
 * more – Firefox has none either, and the page counted it as 4 GB = 340 km (Hilden → München refused, owner 2026-11-29).
 */
const SAFARI_MEMORY_MB = 290;
const routeMemoryMb = navigator.vendor === 'Apple Computer, Inc.' ? SAFARI_MEMORY_MB : 0;
let routeFactor = 0;
/** Tells the engine the browser's factor ([f] ≤ 0 = the engine's start value) and memory; keeps what it uses. */
async function costTell(f: number) {
  try { routeFactor = Number(await engine.call('costSet', f, routeMemoryMb)); }
  catch (e) { problem('routing', 'the browser\'s routing speed not set – the start value is used', e); }
}
/** After a plan: the factor the engine learned from its legs (RouteCost.factorAfter) is kept in this browser. */
async function costKeep() {
  try {
    const f = Number(await engine.call('costFactor'));
    if (!(f > 0) || Math.abs(f - routeFactor) < 0.01) return;
    console.info(`[routing] browser routing factor ${routeFactor.toFixed(2)} → ${f.toFixed(2)} (memory ${routeMemoryMb} MB)`);
    routeFactor = f;
    prefSet('onpath.routeFactor', f.toFixed(3));
    await costTell(f); // a fresh worker is told the learned one
  } catch (e) { problem('routing', 'the browser\'s routing speed not kept – it is learned again', e); }
}
ready.then(async (ok) => {
  if (ok) { await paceReady; openFromLink(); prefetchView(); }
  else overlay.remove('link'); // no engine: the link cannot be opened – its wait ends (the engine's error line says why)
});
// plan sync (docs/design/web-sync.md): My plans in this browser, paired with the phone through the mailbox
const sync = new PlanSync(engine, params.get('syncApi') ?? base + 'sync/v1/');
syncRef = sync;
// one active planner tab per browser (onetab.ts, Chriss 2026-12-09 „wie WhatsApp“): this tab takes over from an open one,
// which keeps its plan in the folder's draft first; nothing below writes before the take-over
const tab = oneTab({
  flush: flushDraft,
  stopped: () => {
    sync.pause();
    inactiveCover(t('web_tab_elsewhere'), t('web_tab_continue'), () => {
      // without its address the reloaded page takes over and opens the plan the other tab kept (never this tab's older one)
      history.replaceState(null, '', location.href.split('#')[0]);
      location.reload();
    });
  },
});
// Zuletzt at the start: the bin's old entries go, once the drafts beyond the one go to the bin (recent.ts – the app's
// RoutesState.trimDrafts, once the slices' instance is there; failures are reported there)
void tab.claimed.then(() => zuletztStartUp());
(window as unknown as { __sync: PlanSync }).__sync = sync; // for the browser tests
syncBadge(); // the header entry with its full tooltip at once – sync.init waits for the engine (CI race in sync-smoke)
const syncReady = ready.then(async (ok) => {
  if (!ok) return false;
  await tab.claimed;
  await sync.init();
  await keepHandedOver(); // a link in the address never overwrites the open plan kept from before (another tab or the last visit)
  // the saved routes in the recycle bin (deleted without a phone, owner 2026-11-15): older than 30 days → gone
  try { await sync.binStartUp(); } catch (e) { problem('routes', 'recycle bin: the start-up clean-up failed – tried again at the next start', e); }
  if (pairLink) { if (isAndroidPhone()) openInAppDialog(pairLink); else joinDialog(sync, pairLink); }
  syncBadge();
  sync.onChange(syncBadge);
  sync.onChange(() => saveEntry(saveState)); // dark while anything is to save or waits for the phone (§14.6)
  sync.onFolder((_from, to) => { folderSwitch = openDraft(to).catch((e) => problem('sync', 'the open route did not follow the folder switch', e, 'error')); });
  saveEntry(saveState);
  $('syncBadge').dataset.ready = '1'; // the sync runs (tests wait for this)
  return true;
});
addEventListener('hashchange', () => openFromLink());

// ---- waits on the map: position, map loading, map areas on demand (mapnotice.ts, areas.ts – web-planner.md) ----
const notices = new MapNotices($('mapnotes'), (busy) => waits.set('strip', busy));
/** The app's texts for the strip and the waits (WebMaps.kt); empty until the engine is there. */
const mapTexts: Promise<MapTexts> = ready.then(async (ok) => (ok ? JSON.parse(await engine.call('mapTexts')) as MapTexts : {}))
  .catch((e) => { console.warn('map texts not loaded', e); return {}; });
const areas = useCells ? new MapAreas(map, cells, params.get('mapsApi') ?? base + 'maps/v1/', mapTexts, notices) : null;
/**
 * A first visit at the rough place (near) where no detailed map is built yet (owner 2026-12-06 11:08: „du bist vermutlich in
 * der gegend von (xxss), karten laden?“): one question over the overview – „Karten laden“ asks for that one area (reason
 * near) and the wait window comes as for any new area; „Schließen“ leaves the overview, the question does not come back on
 * this visit. Nothing is asked before the tap, so a page loaded by a fetcher builds nothing. A built area: no question.
 * The place's name is shown, never logged.
 */
/** The first visit's question stands: the wait window keeps quiet meanwhile (loadoverlay.ts question – the overlay is
 *  made further down, so the state waits here until it is wired). */
let nearQuestionUp = false;
let questionHook: ((up: boolean, declined: boolean) => void) | null = null;
const nearQuestion = (up: boolean, declined = false) => { nearQuestionUp = up; questionHook?.(up, declined); };
if (near && areas) void (async () => {
  if (!(await areas.absentAt(near.lat, near.lon))) return; // built, or not known now: nothing to ask
  areas.quietRest(true);
  nearQuestion(true);
  post({ id: 'nearmaps', kind: 'frage', at: mapMiddle,
    title: t('web_near_welcome'), detail: near.city ? t('web_near_question', near.city) : t('web_near_question_plain'),
    buttons: [
      { label: t('common_close'), act: () => { dismiss('nearmaps'); areas.quietRest(false); nearQuestion(false, true); } },
      { label: t('web_near_load'), act: () => { dismiss('nearmaps'); areas.quietRest(false); void areas.wantNear(near.lat, near.lon); nearQuestion(false); } },
    ] });
})();
// a cell in view whose detailed map does not load (cells.ts): grey while it is tried again, red when it is left out –
// the overview stays visible there either way (never a blank map)
function showCellTrouble() {
  const s = useCells ? cells.baseTrouble(map) : null;
  const now = notices.get('cells');
  // one true statement (owner 2026-11-27): the host's 429 (per-IP limit, a minute) is a short pause (2026-12-02), no network is „offline“, the rest „not reachable“
  const want = s === 'broken' ? t('web_maps_cell_failed') : s === 'overloaded' ? tp('maps_err_pause', 1, 1)
    : s === 'busy' ? (navigator.onLine === false ? t('maps_offline_text') : t('maps_err_unreachable')) : null;
  // the map cannot be loaded: the wait for it ends (the window goes – never „loading map“ beside the red line)
  if (s === 'broken') { firstMap = false; overlay.fail('tiles'); }
  if ((now?.title ?? null) === want) return;
  notices.set('cells', want ? { kind: s === 'broken' ? 'error' : 'info', title: want } : null);
}
if (useCells) { cells.onChange = showCellTrouble; map.on('moveend', showCellTrouble); }
(window as unknown as { __areas: MapAreas | null }).__areas = areas; // for the browser tests
(window as unknown as { __t: (k: string) => string }).__t = (k) => t(k); // the page's words by key, for the browser tests
if (areas) {
  // a map sent to the background („OK“): one sign top right on the map (the app's MapBackground, F-PLAN-33)
  let last = '', lastNotice = false, behind = false, greenTimer = 0, look = '';
  const draw = (states: string, notice: boolean) => {
    last = states; lastNotice = notice;
    const s = states || behind ? bgSign(states, notice, performance.now(), behind) : null;
    look = s?.look ?? '';
    let el = document.getElementById('bgsign') as HTMLButtonElement | null;
    if (!s) { el?.remove(); return; }
    if (!el) {
      el = Object.assign(document.createElement('button'), { id: 'bgsign', type: 'button' });
      el.onclick = () => { if (el!.dataset.opens === '1') areas.reopen(); };
      document.body.append(el);
    }
    el.className = 'bgsign ' + s.look.toLowerCase();
    el.dataset.opens = s.opens ? '1' : '';
    el.innerHTML = (s.turning ? '<i class="sp"></i>' : s.look !== 'ORANGE' ? icon('check', 12) : '') + `<span>${esc(s.text)}</span>`;
    placeBgSign(el);
    clearTimeout(greenTimer);
    if (s.look === 'GREEN' && !s.turning) greenTimer = window.setTimeout(() => draw(last, notice), 10_100); // the app's GREEN_MS, then grey
  };
  areas.onBackground = draw;
  // grey = seen: it goes with the next touch of the map (the app's MapBackgroundState.touched, F-PLAN-33)
  const touched = () => { if (look === 'GREY') areas.backgroundSeen(); };
  for (const ev of ['pointerdown', 'wheel']) map.getContainer().addEventListener(ev, touched, { capture: true, passive: true });
  // routing data still loading behind a closed window counts as the map (MapBackground.withRouting): asked twice a second
  window.setInterval(() => {
    let b = false;
    try { b = overlay.routingBehind; } catch { /* expected: the wait window not set up yet (declared further down) */ }
    if (b !== behind) { behind = b; draw(last, lastNotice); }
  }, 500);
  addEventListener('resize', () => { const el = document.getElementById('bgsign'); if (el) placeBgSign(el); });
}
/** Top right on the map, under what stands there (the search card on a phone, the map's notes): never over them. */
function placeBgSign(el: HTMLElement) {
  const m = $('map').getBoundingClientRect();
  const over = [...document.querySelectorAll<HTMLElement>('#topbar, #searchPill, #mapnotes > *, #placecard, .testpill-map')]
    .filter((e) => !e.hidden && e.offsetParent !== null).map((e) => e.getBoundingClientRect())
    .filter((r) => r.width > 0 && r.right > m.right - 240 && r.top < m.top + 260);
  el.style.top = Math.max(m.top + 10, ...over.map((r) => r.bottom + 8)) + 'px';
  el.style.left = Math.max(m.left + 10, m.right - 10 - el.getBoundingClientRect().width) + 'px';
}
(window as unknown as { __notices: MapNotices }).__notices = notices; // for the browser tests
// The wait window (form A, loadoverlay.ts – owner 2026-11-13 / 2026-11-19 „ich muss warten“): while the map of a new
// place loads – its tiles, a map area the server prepares for the user's point, a link's or a plan's routing data – and
// while a route is calculated: ONE window over the map, one bar over all steps, at most 3 rows, Cancel. It is then the
// only wait: the strip's notes and the engine's status line step back (onewait.ts).
// When it comes: the three faces of waiting (waitfaces.ts, the app's WaitForm, Chriss 2026-11-29 – F-PLAN-32): nothing
// under 0.4 s, the white pill in the box's words up to 5 s, then the box; never two signs at once. Background loads (map
// areas along the route) show no sign on the map (nobody waits for them).
// on a computer the pill stands where its box will: in the middle of the browser window (owner 2026-12-26); at phone width over the free map
const faces = new WaitFaces(() => { if (!phoneWidth()) return { x: innerWidth / 2, top: 0, bottom: innerHeight };
  const m = mapMiddle(), st = $('stage').getBoundingClientRect(), bar = $('topbar').getBoundingClientRect(), sh = $('sheet').getBoundingClientRect();
  return { x: m.x, top: bar.bottom, bottom: Math.min(sh.top, st.bottom) }; },
() => { // the own position on screen (the pill never covers it – the app's WaitPillPlace)
  let fix: [number, number] | null | undefined;
  try { fix = position.fix as [number, number] | null; } catch { return null; } // expected: a wait of the page's first moments, before the position exists
  if (!fix) return null;
  const p = map.project([fix[1], fix[0]]), r = map.getContainer().getBoundingClientRect();
  return { x: r.left + p.x, y: r.top + p.y };
},
// a menu on the map: no pill over it (the app's PlaceMenusState.mapOverlayOpen; the search list: its searchOpen)
() => !!document.querySelector('.pointmenu') || !!(document.getElementById('results') && !document.getElementById('results')!.hidden),
// a question or a box is open: it goes first, nothing beside it (the app's topBoxShown / loadAsk / slowPlanAsk / longRouteAsk)
() => !!document.querySelector('#msgcards .msgcard, dialog[open]'));
/** The browser tests' `?waitMs=`: the wait window after exactly this long, no pill (waitMs=0: every wait at once); none = the faces. */
const TEST_BOX_MS = params.has('waitMs') ? Number(params.get('waitMs')) : null;
const overlay = new LoadOverlay(faces, TEST_BOX_MS, (on) => {
  document.body.dataset.loadover = on ? '1' : '';
  notices.cover(on);
  waits.set('load', on);
}, () => { areas?.handOver(); }, () => { areas?.stop(); });
// the window is due (its delay runs) while two other waits want to show: it comes at once and carries them
waits.loadDue = () => overlay.due;
waits.loadNow = () => overlay.showNow();
overlay.onDue = () => waits.decide();
// tiles alone bring the window up only for the page's first map (the app's „first map of your area“), once the map
// rests; later they stream in where the user looks and only join a window that is up for a place's map or a route –
// a window over the map's middle for every pan would stand between the user and the map
let firstMap = true;
map.once('idle', () => { firstMap = false; });
watchTiles(map, overlay, () => firstMap && !map.isMoving(), () => useCells && cells.baseTrouble(map) === 'broken');
overlay.job('engine', 0, ENGINE_UNITS, 'engine', false);
ready.then(() => overlay.finish('engine'), () => overlay.remove('engine'));
// the window's own engine (waitengine.ts): a second instance of the Wasm engine on this thread, from the start – the
// page's first map waits for it (the browser's HTTP cache serves the one download to both)
void loadWaitEngine(base, lang);
(window as unknown as { __wait: unknown }).__wait = { loadMs: () => waitLoadMs, ready: waitEngineReady, now: () => overlay.now, overlay: () => overlay, faces: () => faces, pill: () => faces.pill }; // for the browser tests
// a shared link: its routing data is not known before the engine read the link – a share of the bar until then
// … and its window is the route's from the start (one window, „Abbrechen“ – Chriss 2026-12-06 „Nur ein Fenster“)
if (/[#&?]p=/.test(location.href)) { overlay.job('link', 0, LINK_UNITS, 'routing'); overlay.linkOpening(); }
if (areas) {
  areas.onWait = (list, here) => overlay.areas(list, here);
  areas.onAsking = (on) => overlay.asking(on);
  areas.onAnswered = (on) => overlay.answered(on);
}
questionHook = (up, declined) => overlay.question(up, declined);
if (nearQuestionUp) overlay.question(true);
map.on('movestart', (e) => { if ((e as { originalEvent?: unknown }).originalEvent) lastMapTouch = performance.now(); }); // a pan / zoom by the user
// any press on the map counts as touched (the app's lastMapTouchMs): a point being set stops the first route's fit
map.on('mousedown', () => { lastMapTouch = performance.now(); });
map.on('touchstart', () => { lastMapTouch = performance.now(); });
// The routing data around the map view is fetched while the user looks at the map, so the first plan starts at once
// (docs/design/web-planner.md). Only from zoom 9: one 1° part is 2–10 MB.
let prefetchTimer = 0;
function prefetchView() {
  clearTimeout(prefetchTimer);
  prefetchTimer = window.setTimeout(() => {
    if (map.getZoom() < 9) return;
    const c = map.getCenter();
    engine.prefetch(c.lat, c.lng);
  }, 800);
}
map.on('moveend', () => { ready.then((ok) => { if (ok) prefetchView(); }); });

const key = ([lat, lon]: LatLon) => `${lat.toFixed(6)},${lon.toFixed(6)}`;
const namesText = () => state.meta.map((m, i) => (m.name ? `${i}\t${m.name.replace(/[\t\n]/g, ' ')}` : '')).filter(Boolean).join('\n');

// ---- plan changes: every change of the points is one undo step (the app's PlanHistory, in the engine) ----

/** Replaces the points (one undo step); names and pins follow their points by value. */
/**
 * The found place the last edit added (the app's TakenPin, field 2026-11-07 S10 – a far destination "forgotten"): its pin
 * went into the plan; when Cancel (long-route question or the wait) takes that add back, the pin comes back so the place
 * is never lost. [plan] = the points right after the add – only a Cancel of exactly that plan brings the pin back.
 */
let pinTaken: { hit: Hit; at: LatLon; plan: string | null } | null = null;
/** The points a plan holds (PlanCode.MAX_POINTS, asked from the engine once – overPlanLimit); 0 = not asked yet. */
let planMax = 0;
/** The next commit opens another plan (a link, a saved or recent plan): it starts with nothing to undo (owner 2026-11-13). */
let freshHistory = false;
/** The anchors of the plan the next fresh commit opens (the engine's text, detour-stitch.md). */
let nextAnchors: string | null = null;
/** The next commit is a plan from elsewhere (a GPX, a track, a suggestion): one undo step, without the old plan's anchors. */
let nextPlain = false;
/** The next [commit] begins a new plan at a far place: the old route's name and link stay with its Undo step. */
let nextNewPlan = false;
async function commit(points: LatLon[], meta?: Meta[]) {
  // a change that takes the plan past the points a tour holds (PlanCode.MAX_POINTS) is not taken – such a plan could be
  // neither saved nor kept nor shared (captain 2026-12-10, W12; Chriss 2026-12-08 „Speichern muss immer sauber gehen“):
  // the plan stays as it was, the line says why. „An die Route anhängen“ is the usual way there, a click another.
  if (!freshHistory && points.length > (planMax || 1000) && points.length > state.points.length) {
    nextCause = null; nextPlain = false; nextAnchors = null; nextTour = undefined; nextNewPlan = false;
    status(t('web_plan_points_not_taken', planMax || 1000), 'error');
    console.info(`[Problems] TRACE plan: a change to ${points.length} points not taken (at most ${planMax || 1000})`);
    return;
  }
  state.linkCode = null; // a change: the plan is no longer the link's as it came
  // the add of a found place (TakenPin): the first commit after it is that add's plan; any later commit drops it
  if (pinTaken) { if (pinTaken.plan == null) pinTaken.plan = enc(points); else pinTaken = null; }
  runCause = nextCause ?? 'edit'; nextCause = null;
  editBefore = runCause === 'edit' ? { points: state.points, names: state.meta.map((m) => m.name) } : null;
  // sent now with the points as they are (the worker keeps the order), not waited for: a long plan still running in the
  // one engine worker must not hold the page (Clear / Delete while planning answers at once, as in the app)
  const fresh = freshHistory; freshHistory = false;
  const arriving = nextAnchors; nextAnchors = null;
  const plain = nextPlain; nextPlain = false;
  if (plain || !points.length) planTrails(null, true); // a plan from elsewhere or an empty one is new: this browser's setting
  // a plan from elsewhere (a round trip taken, a track made a plan – loadShared does it for an opened plan): the old route's
  // numbers go with it at once, none until this one is routed (never someone else's number, the route-not-ready rule;
  // items/2026-12-06-planner-shows-the-previous-route-numbers-while-loading.md)
  const dropNumbers = plain && !!state.plan;
  if (dropNumbers) state.plan = null;
  if (fresh) engine.anchors = arriving ?? ''; else if (plain) engine.anchors = '';
  // both posted now, in this order: the plan's run head and route come behind them in the one worker
  const recorded = fresh ? Promise.all([engine.call('historyImport', '#'), engine.call('planArrive', enc(points), arriving ?? '')]).then(([, a]) => a)
    : engine.call(plain ? 'historyReplace' : 'historyRecord', enc(state.points), enc(points));
  // the tour beside the history: a fresh plan starts with none to undo; else the tour as it was is one undo step
  const tourBefore = state.tour, pointsBefore = state.points, metaBefore = state.meta;
  if (fresh) { tourUndo.length = 0; tourRedo.length = 0; } else { tourUndo.push(tourBefore); if (tourUndo.length > 100) tourUndo.shift(); tourRedo.length = 0; }
  // the plan emptied: no longer the saved route (SavedLink) – kept beside the step for its Undo
  // the same for a new plan begun at a far place: Save must not overwrite the old route
  const newPlan = nextNewPlan; nextNewPlan = false;
  const cut = (!points.length && pointsBefore.length && state.savedId) || (newPlan && (state.savedId || state.title)) ? savedLinkNow() : null;
  if (cut) { state.title = null; forgetSaved(); }
  if (fresh) { linkUndo.length = 0; linkRedo.length = 0; } else { linkUndo.push(cut); if (linkUndo.length > 100) linkUndo.shift(); linkRedo.length = 0; }
  const wantTour = nextTour; nextTour = undefined;
  // the plan's first route, or a place from the card (the app's routing/RouteFit.firstRoute / fitAfterPlace, shared):
  // the map shows it whole once it is there, unless the map was touched meanwhile (fitFirstRoute). Asked before the
  // plan: the one worker answers in order, so this is known when the route comes.
  const fromCard = placeFit; placeFit = false;
  // asked when the press that made this edit happened (pressInOrder): a press after it – even one made before this commit,
  // a fast click – is a touch after the ask and keeps the map where the user is working (its hold menu stays open)
  const asked = pressedAt ?? performance.now();
  const fit = (yes: string) => { if (yes === 'true') { fitNextRoute = true; fitAskedAt = asked; } };
  engine.call('routeFirst', state.points.length, points.length).then(fit, (e) => problem('plan', 'route fit rule not asked', e));
  if (fromCard) engine.call('routeFitAfterPlace', enc(state.points), enc(points)).then(fit, (e) => problem('plan', 'route fit rule not asked', e));
  setPoints(points, meta);
  if (dropNumbers) render();
  // a multi-day tour: night marks follow their points, a dragged night stays one (R6 – the engine's PlanDays.afterEdit)
  state.tour = wantTour !== undefined ? wantTour : tourBefore && !newPlan ? await followTour(pointsBefore, metaBefore, tourBefore, points) : null;
  await changed();
  await recorded;
}

/** PlanDays.afterEdit for an edit [before] → [after] of a multi-day tour: the tour with its marks moved along. */
async function followTour(before: LatLon[], meta: Meta[], tour: Tour, after: LatLon[]): Promise<Tour | null> {
  if (enc(before) === enc(after)) return tour;
  try {
    const names = meta.map((m, i) => (m.name ? `${i}\t${m.name.replace(/[\t\n]/g, ' ')}` : '')).filter(Boolean).join('\n');
    const r = await engine.call('daysRule', 'afterEdit', enc(before), state.activity, state.sac,
      meta.flatMap((m, i) => (m.pinned ? [i] : [])).join(','), names, tourText(tour), 0, 0, 0, enc(after));
    return r && r !== 'null' ? (JSON.parse(r) as DayPlan).tour ?? tour : tour;
  } catch (e) {
    problem('days', 'night marks not moved along with the edit', e);
    return tour;
  }
}

/** A multi-day rule's plan (multiday.ts) as one undo step: points, pins, names and the tour. */
async function applyDayPlan(p: DayPlan) {
  await queueEdit(async () => dayPlanCommit(p));
}

/** [applyDayPlan]'s commit, inside an edit already queued. */
function dayPlanCommit(p: DayPlan): { planned: Promise<void> } {
  const meta = p.points.map((q, i): Meta => ({ ...(known.get(key(q)) ?? { pinned: false }), pinned: p.pinned.includes(i), name: p.names[String(i)] }));
  nextTour = p.tour;
  return { planned: commit(p.points, meta) };
}

/** How near the line a dragged Übernachtung snaps onto it (screen pixels at the drop's zoom). */
const NIGHT_SNAP_PX = 24;

/**
 * A blue Übernachtung (plan point [i]) dropped at [to] (captain 2026-12-05, stage 1 – it does not change the route): on
 * its line between its two neighbours it goes onto the line and its two legs are cut again there, nothing routed
 * (WebDays moveNight) – one undo step like any drag. null = anything else (past a neighbour, beside the line, a detour
 * point there …): the caller drags it as before (routed). Hotels and plain points never come here; grey ends neither (R7).
 */
async function moveNight(i: number, to: maplibregl.LngLat): Promise<{ planned: Promise<void> } | null> {
  try {
    const metres = (NIGHT_SNAP_PX * 40075016.7 * Math.cos((to.lat * Math.PI) / 180)) / (512 * 2 ** map.getZoom());
    const r = await engine.call('daysRule', 'moveNight', enc(state.points), state.activity, state.sac,
      state.meta.flatMap((m, k) => (m.pinned ? [k] : [])).join(','), namesText(), tourText(state.tour), i, to.lat, to.lng, String(Math.round(metres)));
    return r && r !== 'null' ? dayPlanCommit(JSON.parse(r) as DayPlan) : null;
  } catch (e) {
    problem('days', 'a night was not moved along its route – dragged as any point', e);
    return null;
  }
}

/**
 * Counts the plan's own changes (every new point list, a level or „Fähren meiden“ switched) – never the router's snap
 * (adoptSnapped): Esc after a round trip's „Übernehmen“ brings its cards back only while it and the activity are as taken
 * (suggest.ts back, the app's PlanDocument.edits).
 */
let planEdits = 0;
function setPoints(points: LatLon[], meta?: Meta[]) {
  planEdits++;
  state.points = points;
  state.meta = meta ?? points.map((p) => ({ ...(known.get(key(p)) ?? { pinned: false }) }));
  state.points.forEach((p, i) => known.set(key(p), state.meta[i]));
  // a plan began meanwhile – or the taken plan the cards came back over changed: the round-trip panel gives the sheet back
  if (suggestUi?.active()) suggestUi.planChanged(points.length > 0);
}

/**
 * Point edits one after another (review 2026-11-01, web H4): each works out its new list from the points as the edits
 * before it left them – two clicks while the one engine worker is busy with a long plan no longer both insert into the
 * same old list (the second destination landing before the first), and a late edit never overwrites a drag. Only the
 * point list waits; the plan of each edit runs as before (a newer plan supersedes an older one). [make] returns the
 * started plan ({ planned }), or null when there is nothing to change.
 */
let editChain: Promise<void> = Promise.resolve();
function queueEdit(make: () => Promise<{ planned: Promise<void> } | null>): Promise<void> {
  let planned: Promise<void> = Promise.resolve();
  const run = editChain.then(async () => { planned = (await make())?.planned ?? planned; });
  editChain = run.catch((e) => problem('plan', 'a point edit failed', e, 'error'));
  return run.then(() => planned);
}

/** One of the app's plan edits (PlanEdits, in the engine). */
function applyEdit(op: 'reverse' | 'roundTrip' | 'startHere' | 'delete' | 'move', index = 0, to = 0) {
  closeMenu();
  return queueEdit(async () => ({ planned: commit(await engine.edit(op, state.points, index, to)) }));
}

function step(op: 'undo' | 'redo') {
  closeMenu();
  pinTaken = null; // the user's own Undo / Redo: a later Cancel brings no pin back (cancelLongRoute reads it first)
  return queueEdit(async () => stepTo(op, await engine.call('historyStep', op, enc(state.points))));
}

/**
 * The plan after an Undo / Redo [op] the engine took (PlanEditState.undoStep / redoStep – the user's own, or the one a
 * Cancel asked for): [t] = its points, 'null' = nothing to take back. The tour of that step comes with it.
 */
function stepTo(op: 'undo' | 'redo', t: string): { planned: Promise<void> } | null {
  runCause = op;
  if (t === 'null') return null;
  // the tour of that step (kept beside the history in commit)
  const from = op === 'undo' ? tourUndo : tourRedo, to = op === 'undo' ? tourRedo : tourUndo;
  if (from.length) { to.push(state.tour); state.tour = from.pop()!; }
  // a step that cut the saved route: Undo brings the link back, Redo cuts it again (SavedLink)
  // a mark toggles: cut now → the link comes back, linked to that route → it goes; an Undo / Redo that empties the plan cuts it
  // like an edit (the app's long run, seed 399: Undo back to no point, a new plan overwrote the saved one) and marks its
  // reverse step to bring it back
  const lFrom = op === 'undo' ? linkUndo : linkRedo, lTo = op === 'undo' ? linkRedo : linkUndo;
  const next = dec(t);
  let mark: SavedLink | null = lFrom.length ? lFrom.pop()! : null;
  if (mark && !state.savedId) setSavedLink(mark);
  else if (mark && state.savedId === mark.savedId) { state.title = null; forgetSaved(); }
  else if (!next.length && state.points.length && state.savedId) { mark = savedLinkNow(); state.title = null; forgetSaved(); }
  lTo.push(mark);
  setPoints(next);
  return { planned: changed() };
}

/**
 * Deletes plan point [i] – map menu Delete and the Points list ✕: the app's PlanPoints.deleteAt (in the engine), so a
 * round trip stays closed at the next point, as on the phone. Names and pins follow their points by value.
 */
async function deletePoint(i: number) {
  // a hotel's point of a multi-day tour: asked first – its hotel goes with it (multi-day tours §4 scenario N)
  if (multiDay?.nightOf(i) === 'HOTEL' && !(await multiDay.askRemoveHotel())) return;
  await applyEdit('delete', i);
}

// ---- markers ----
const markers: maplibregl.Marker[] = [];
let draggedAt = 0;
/** The rubber band of a dragged point (rubberband.ts); there once the map's style has loaded. */
let band: RubberBand | null = null;
/**
 * A drag let go off the map – over the side panel, a dialog or beside the window (captain 2026-12-13): MapLibre's marker
 * waits for the map's own mouseup, which never comes there, so the point stayed held and its band with it. The page's
 * mouseup ends the drag where the point last was on the map; a let-go on the map is ended by the map first, as ever.
 */
function letGoEnds(m: maplibregl.Marker) {
  const events = ['mouseup', 'touchend', 'touchcancel'];
  const up = () => {
    events.forEach((t) => window.removeEventListener(t, up, true));
    setTimeout(() => { // after the map's own mouseup: only a drag still held is ended here
      const mk = m as unknown as { _state?: string; _onUp?: () => void };
      if (mk._state !== 'active' && mk._state !== 'pending') return;
      if (typeof mk._onUp !== 'function') {
        console.warn('[Problems] WARN plan: a drag let go off the map could not be ended (MapLibre marker without _onUp)');
        band?.clear();
        return;
      }
      map.off('mouseup', mk._onUp); map.off('touchend', mk._onUp);
      mk._onUp();
    }, 0);
  };
  events.forEach((t) => window.addEventListener(t, up, true));
}
let hidden = false; // the eye is held
/** The GPX field's switch „Geplanter Weg“ (field B): off hides the plan like the held eye, until it is on again. */
let routeOff = false;

/** stopLabel of the app (ui/MapOverlays.stopLabel – an Android file, so mirrored: 4 lines). */
function stopLabel(i: number, count: number, name?: string | null) {
  return name?.trim() ? name : i === 0 ? t('plan_point_start') : i === count - 1 && count > 1 ? t('plan_point_destination') : t('plan_point_stop', i + 1);
}
/** A stop's sign: ↺ for a loop's start, a white flag for the goal (the app's GoalFlag, owner 2026-11-06 polish 7), else its number. */
const FLAG = '<svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path fill="#fff" d="M14.4 6 14 4H5v17h2v-7h5.6l.4 2h7V6z"/></svg>';
// a round trip's start is its goal too: the goal flag instead of „1“ (owner 2026-11-27, the app's look)
const stopSign = (i: number, count: number, loop: boolean) => (loop || (count > 1 && i === count - 1) ? FLAG : String(i + 1));
const stopColor = (i: number, count: number) => (i === 0 ? COLORS.start : i === count - 1 && count > 1 ? COLORS.end : COLORS.via);


/** Markers + the Points list (the app's PlanPoints rows: names, leg distances, a round trip shown once with ↺). */
async function drawPoints() {
  // no points: nothing to ask the engine (it may still be busy with a plan that was just cleared)
  const r = state.points.length ? await engine.rows(state.points, namesText()) : { roundTrip: false, rows: [] as PointRow[] };
  // which points move together on a drag (the app's PlanPoints.movesWith): a round trip's start and end, also behind stops
  const moves: number[][] = state.points.length ? JSON.parse(await engine.call('planMovesWith', enc(state.points))) : [];
  state.roundTrip = r.roundTrip;
  markers.splice(0).forEach((m) => m.remove());
  band?.clear(); // a marker taken away mid-drag ends no drag: its band goes with it
  const n = state.points.length, last = n - 1;
  state.points.forEach(([lat, lon], i) => {
    if (state.roundTrip && i === last) return; // the closing point sits on the start
    const color = state.roundTrip && i === 0 ? COLORS.end : stopColor(i, n), sign = stopSign(i, n, state.roundTrip && i === 0);
    // a night of a multi-day tour: its blue / green „Tag N“ pill (owner 2026-11-17 round 3 A, 2026-11-26) instead of the number
    const night = multiDay?.nightOf(i) ?? null;
    // a point on a POI (a station picked as a stop) is the plain numbered point too – the planner's look on a big screen
    // (owner 2026-11-20: „ein normaler Punkt reicht“; the app keeps the POI's symbol in a blue ring, MapController.poiMarker);
    // its name is in the title and the Points list, its details in its menu
    const el = document.createElement('div');
    if (night) { el.className = 'pin night'; el.innerHTML = endPill(night, multiDay?.nightDay(i) ?? null); el.dataset.plan = String(i); }
    else {
      el.className = 'pin';
      el.style.background = color;
      el.innerHTML = sign;
    }
    // a night says which day of how many ends there (owner 2026-11-20); multiday.ts sets it again once the days are there
    const nightLabel = night ? multiDay?.nightLabel(i) ?? null : null;
    el.title = t('web_marker_title', nightLabel ?? stopLabel(i, n, state.meta[i]?.name));
    if (nightLabel) el.setAttribute('aria-label', nightLabel);
    el.style.visibility = hidden || routeOff ? 'hidden' : '';
    const m = new maplibregl.Marker({ element: el, draggable: !terrain3d.on }).setLngLat([lon, lat]).addTo(map); // 3D: view only
    // while it is dragged, the rubber band joins it to its neighbours (the app's PointDragLayer); a loop's start: both ends'
    const joined = () => bandNeighbours(n, moves[i] ?? [i]).map((j) => state.points[j]).filter((q) => !!q);
    const follow = () => { const p = m.getLngLat(); band?.show([p.lng, p.lat], joined()); };
    m.on('dragstart', () => { follow(); letGoEnds(m); });
    m.on('drag', follow);
    // a dragged point is a new place: no longer pinned or named (as in the app); a loop's start moves its end too
    m.on('dragend', () => {
      draggedAt = Date.now();
      band?.clear();
      const p = m.getLngLat();
      const was = key([lat, lon]);
      queueEdit(async () => {
        // by value: an edit queued before this drag may have moved the point to another index
        const k = state.points[i] && key(state.points[i]) === was ? i : state.points.findIndex((q) => key(q) === was);
        if (k < 0) return null; // the point went meanwhile (undo, delete) – nothing to move
        // a blue Übernachtung along its route: cut again, not routed (moveNight); else the plain drag below
        if (night === 'OVERNIGHT' && multiDay?.nightOf(k) === 'OVERNIGHT') { const moved = await moveNight(k, p); if (moved) return moved; }
        // the points that move with it (the app's PlanPoints.relocate over movesWith): a round trip's start and its end are
        // one spot – also a loop behind stops on the way (captain 2026-12-14; before only a loop from point 1)
        const own: number[] = k === i && moves[i] ? moves[i] : JSON.parse(await engine.call('planMovesWith', enc(state.points)))[k] ?? [k];
        const pts = state.points.slice(), meta = state.meta.slice();
        for (const j of own) { pts[j] = [p.lat, p.lng]; meta[j] = { pinned: false }; }
        return { planned: commit(pts, meta) };
      });
    });
    el.addEventListener('click', (ev) => {
      ev.stopPropagation();
      if (Date.now() - draggedAt < 300) return; // the click that ends a drag
      pressInOrder(m.getLngLat(), i);
    });
    markers.push(m);
  });
  // the same points on the elevation profile (the app's profileMarks): stops first, start and goal on top; a night of a tour
  // is its moon / bed in the pill's colour; a round trip ends at the goal's flag. No line yet: the profile keeps its points
  const onLine = r.rows.filter((row) => row.atM != null);
  if (onLine.length) {
    const of = (row: PointRow): ProfileMark => {
      const night = multiDay?.nightOf(row.i) ?? null;
      return { m: row.atM!, sign: night ? icon(night === 'HOTEL' ? 'bed' : 'moon', 11) : stopSign(row.i, n, false),
        colour: night ? night === 'HOTEL' ? 'var(--go)' : 'var(--plan)' : stopColor(row.i, n) };
    };
    const rank = (row: PointRow) => (row.i === 0 ? 1 : row.i === last ? 2 : 0);
    const marks = [...onLine].sort((a, b) => rank(a) - rank(b)).map(of);
    if (r.roundTrip) marks.push({ m: routeProfile.routeLine.cum.at(-1) ?? 0, sign: FLAG, colour: COLORS.end });
    routeProfile.marks(marks);
  }
  // the row texts come from the app's PlanPoints.roleText / legText (shared, web review M15) – the page only renders them
  $('points').innerHTML = r.rows.map((row) => {
    const color = row.loop ? COLORS.end : stopColor(row.i, n);
    return `<li data-i="${row.i}">
      <button class="grip" title="${esc(t('web_grip_title'))}" aria-label="${esc(t('web_grip_move', row.name))}">${icon('drag', 20)}</button>
      <span class="num" style="background:${color}">${stopSign(row.i, n, row.loop)}</span>
      <span class="txt"><span>${esc(row.name)}</span>${row.roleText ? `<span class="muted small">${esc(row.roleText)}</span>` : ''}</span>
      ${row.legText ? `<span class="leg muted">${esc(row.legText)}</span>` : '<span class="leg"></span>'}
      <button class="del iconbtn" aria-label="${esc(t('web_delete_point', row.name))}">${icon('close', 20)}</button></li>`;
  }).join('');
  // "↻ Rundtour" is a switch (the app's PlanAction on=, owner 2026-11-06, onpath.private#40): filled with ✓ on a round
  // trip, a click takes the way back out; "⇅ Umkehren" grey when backwards is the same plan (A → B → A)
  const loop = $<HTMLButtonElement>('roundTrip');
  // not on a multi-day tour (owner 2026-11-27: „Rundtour können wir rausnehmen, das kann viel durcheinanderbringen“ –
  // München → Hilden turned into a way back of the same length); Umkehren stays
  // what cannot be used is not shown (owner 2026-11-27: „Was man nicht braucht, ist auch nicht sichtbar“ – was grey with
  // one point, Umkehren grey on A → B → A)
  loop.hidden = !!multiDay?.isTour || !(state.roundTrip || (n >= 2 && (r.canRoundTrip ?? true)));
  loop.classList.toggle('on', state.roundTrip);
  loop.setAttribute('aria-pressed', String(state.roundTrip));
  loop.title = state.roundTrip ? t('plan_round_trip_on_desc') : '';
  loop.innerHTML = `${icon(state.roundTrip ? 'check' : 'loop', 18)}${esc(t('plan_round_trip'))}`;
  $<HTMLButtonElement>('reverse').hidden = n < 2 || !(r.canReverse ?? true);
  $('planActions').classList.toggle('none', loop.hidden === true && $('reverse').hidden === true); // no empty row
  $('pointsSection').hidden = n === 0;
  $('emptyHint').hidden = n > 0;
  // the app's ThumbGoalRow (owner 2026-11-27 „ja passt“): with only the start set the search field asks for the goal
  { const q = $<HTMLInputElement>('q'); if (!multiDay?.isTour) { const w = t(n === 1 ? 'plan_search_goal' : 'search_placeholder'); q.placeholder = w; q.setAttribute('aria-label', w); } }
  sheetSteps.refresh(); // the phone's chevron says „3 Punkte“
  $('planActions').hidden = n === 0; // the app's RouteRules.canClear: something to close
  $<HTMLButtonElement>('newPlan').disabled = n === 0; // New plan: the same rule as ✕ Neu planen
  // Speichern ▾ → Save as / Export GPX: need a route (two points; GPX the planned line)
  for (const id of ['menuSaveAs', 'saveAsItem']) $<HTMLButtonElement>(id).disabled = n < 2;
  for (const id of ['menuExportGpx', 'exportGpxItem']) $<HTMLButtonElement>(id).disabled = n < 2 || !state.plan;
  $<HTMLButtonElement>('menuPlanAsTour').disabled = n < 2;
  // the header's Mehrtagestour with a plan open makes it the trip (Chriss 2026-12-10); its tooltip says which
  $('menuMultiDay').title = t(n >= 2 && !phoneWidth() ? 'days_plan_as_tour' : 'days_plan_tour');
}

// Points list: click = show on the map, ✕ = delete, drag ≡ = new order (PlanEdits.move; sortable.ts)
$('points').addEventListener('click', (e) => {
  const li = (e.target as HTMLElement).closest('li');
  if (!li || (e.target as HTMLElement).closest('.grip')) return;
  const i = Number(li.dataset.i);
  if ((e.target as HTMLElement).closest('.del')) { deletePoint(i); return; }
  const p = state.points[i];
  // phone: the sheet goes to the profile step so list and map are both visible (the app's showPointFromList)
  if (p && phoneWidth()) sheetSteps.set('small');
  if (p) map.easeTo({ center: [p[1], p[0]], zoom: Math.max(map.getZoom(), 14) });
});
sortable($('points'), (from, to) => applyEdit('move', from, to));

// ---- presses on the map: a click is the app's hold (MapGestures.decide, in the engine) ----
let menu: maplibregl.Popup | null = null;
/** Round-trip suggestions (suggest.ts) – on by default, null when the ?debug switch turned them off (set up at the end of this file). */
let suggestUi: SuggestUi | null = null;
let placeCard: PlaceCard = { close: () => {}, isOpen: () => false, removePin: () => {}, planChanged: () => {}, showPin: () => {}, hasPin: () => false }; // the search's place card (set up below)
function closeMenu() { menu?.remove(); menu = null; }
function openMenu(at: maplibregl.LngLat, items: MenuItem[], head: string) {
  closeMenu();
  const box = holdMenu(head, items, closeMenu);
  const make = (anchor?: maplibregl.PositionAnchor) => new maplibregl.Popup({ offset: MENU_OFFSET, anchor, closeButton: false, closeOnClick: false,
    maxWidth: '320px', className: 'holdpopup' }).setDOMContent(box).setLngLat(at).addTo(map);
  let m = make();
  // the whole menu in the free map (owner 2026-11-26: „Löschen“ under the big profile): below or above the point, whichever
  // fits between the top bar and the profile / sheet / footer – maplibre itself only knows the map's own edges
  {
    const s = map.project(at), w = map.getCanvas().clientWidth;
    let room = menuRoom(s.x);
    // a phone's strip of map between the search and a high sheet is lower than the menu: it opens over the search, whole
    // and readable, never under it (the app draws its menus over everything on the map too)
    const over = phoneWidth() && room.bottom - room.top < m.getElement().getBoundingClientRect().height + 8;
    if (over) room = { top: 0, bottom: $('stage').clientHeight };
    // a menu taller than the whole free map (a low window, three groups): it scrolls inside, so it is never cut
    const most = room.bottom - room.top - MENU_OFFSET - 8 - 48; // 48: the point keeps 24 px to the top bar, the tail its own
    if (most > 80 && m.getElement().getBoundingClientRect().height > most + MENU_OFFSET) {
      box.style.maxHeight = `${most}px`; box.style.overflowY = 'auto';
    }
    const r = m.getElement().getBoundingClientRect(); // with its tail
    const fit = menuAnchor(s.x, s.y, r.width, r.height, w, room, sheetEdge(s.y, r.height));
    if (fit.anchor !== anchorOf(m)) { m.remove(); m = make(fit.anchor); }
    m.getElement().classList.toggle('over', over);
    if (fit.panY) map.panBy([0, fit.panY], { duration: 200 });
  }
  m.on('close', () => { if (menu === m) menu = null; });
  menu = m;
}
const MENU_OFFSET = 18;
const anchorOf = (m: maplibregl.Popup) => /maplibregl-popup-anchor-([a-z-]+)/.exec(m.getElement().className)?.[1] as maplibregl.PositionAnchor | undefined;

/**
 * Where a point's menu [mw × mh] goes for a point at [px, py] (map pixels, map [w] wide): below it („top“ anchor) when it
 * fits above [room]'s bottom, else above it, else on the side with more room and the map moved by [panY] so it fits; to
 * the left / right edge when it would leave the map sideways – or slip under the side panel ([left]: its right edge).
 */
function menuAnchor(px: number, py: number, mw: number, mh: number, w: number, room: { top: number; bottom: number }, left = 0):
  { anchor: maplibregl.PositionAnchor; panY: number } {
  const air = 8, need = MENU_OFFSET + mh + air;
  const below = room.bottom - py, above = py - room.top;
  const v = below >= need ? 'top' : above >= need ? 'bottom' : below >= above ? 'top' : 'bottom';
  // neither fits: the map goes up (menu below) or down (menu above) just enough, never past the other side
  const panY = below >= need || above >= need ? 0 : v === 'top' ? Math.min(need - below, Math.max(0, above - 24)) : -Math.min(need - above, Math.max(0, below - 24));
  const h = px - mw / 2 < left + air ? '-left' : px + mw / 2 > w - air ? '-right' : '';
  return { anchor: (v + h) as maplibregl.PositionAnchor, panY: Math.round(panY) };
}

map.on('click', (e) => pressInOrder(e.lngLat, -1, e.point));
map.on('contextmenu', (e) => { e.preventDefault(); pressInOrder(e.lngLat, -1, e.point); }); // right-click / long press: the same

/**
 * Presses one after the other: each is decided on the plan and the menu as the press before it left them – its menu open,
 * its point in the plan (not yet routed). A fast double click gives what two slow clicks give: without this, a click
 * right after one on a POI was decided while that POI's menu was still being built (engine calls), so it added a point
 * and the POI's menu opened after it, with the old plan's rows (edit-smoke, 2026-11-17).
 */
let pressChain: Promise<void> = Promise.resolve();
/** When the press being decided now happened: its edit's route fit counts map touches from then (commit). */
let pressedAt: number | null = null;
function pressInOrder(at: maplibregl.LngLat, marker: number, pt?: maplibregl.Point) {
  const when = performance.now();
  pressChain = pressChain.then(async () => {
    pressedAt = when;
    try { await press(at, marker, pt); } finally { pressedAt = null; }
  }).catch((e) => problem('plan', 'a press on the map failed', e, 'error'));
}

// The pointing hand over what a click opens (owner 2026-10-30): a POI (its menu) and the route line (a point goes into
// that leg). Markers are DOM elements with their own cursor. One lookup per frame at most.
let hoverAt: maplibregl.Point | null = null;
map.on('mousemove', (e) => {
  const queued = hoverAt != null;
  hoverAt = e.point;
  if (queued) return;
  requestAnimationFrame(() => {
    const pt = hoverAt!; hoverAt = null;
    // in 3D nothing is clickable (view only), and a hit test there samples the terrain for every feature – the costliest
    // work of a pointer move in 3D (owner 2026-11-06: slow); skip it
    // a POI only through its symbol (poiAt – a bare name is no POI)
    const layers = map.isMoving() || terrain3d.on ? [] : map.getStyle().layers
      .filter((l) => l.id === 'planned-route' || l.id === 'planned-route-casing').map((l) => l.id);
    const hit = !map.isMoving() && !terrain3d.on && (poiAt(pt) != null
      || (layers.length > 0 && map.queryRenderedFeatures([[pt.x - 10, pt.y - 10], [pt.x + 10, pt.y + 10]], { layers }).length > 0));
    // on the route: the profile's cursor follows (terrain view A) – in 3D the pointer only shows, it does not plan
    const onRoute = routeProfile.hover(map.isMoving() ? null : pt);
    map.getCanvas().style.cursor = hit && !terrain3d.on ? 'pointer' : onRoute ? 'crosshair' : '';
  });
});
map.on('mouseout', () => { map.getCanvas().style.cursor = ''; routeProfile.hover(null); });

/**
 * The POI lookup (`poiAt`) reads MapLibre's last symbol placement. Right after the map moved (a pan, the search's own
 * move for the found place's menu) that placement still holds the old screen positions until the next one is done –
 * a few hundred ms, more on a slow GPU: a click on a POI drawn right there found nothing, or the POI that stood there
 * before the move (search-smoke, Gasthaus Egger, 2026-11-16). So a click waits until the placement is the one for this
 * camera (or the map is 'idle'), and then looks at the clicked place's spot as it is now. The app reads its POIs at the
 * camera's idle, too (PoiTap). The wait was 1 s at most: on a slow GPU (SwiftShader under load, frames > 1 s) the click
 * still read the old placement and a POI became a plain map click (search-smoke 1 in 4, 2026-11-17) – now 5 s at most,
 * ended by the first frame whose placement fits the camera.
 */
let mapSettled = false;
map.on('movestart', () => { mapSettled = false; });
map.on('idle', () => { mapSettled = true; });
/** MapLibre's committed symbol placement was made for the camera as it is now; null = not known (another MapLibre). */
function placedHere(): boolean | null {
  type Cam = { center?: { lng: number; lat: number }; zoom?: number; bearing?: number; pitch?: number };
  const t = (map as unknown as { style?: { placement?: { transform?: Cam } } }).style?.placement?.transform;
  if (!t?.center || t.zoom == null) return null;
  const c = map.getCenter(), near = (x: number, y: number) => Math.abs(x - y) < 1e-9;
  return !map.isMoving() && near(t.center.lng, c.lng) && near(t.center.lat, c.lat) && near(t.zoom, map.getZoom())
    && near(t.bearing ?? 0, map.getBearing()) && near(t.pitch ?? 0, map.getPitch());
}
async function settledPoint(at: maplibregl.LngLat): Promise<maplibregl.Point> {
  if (!mapSettled && placedHere() !== true) {
    await new Promise<void>((done) => {
      const fin = () => { clearTimeout(timer); map.off('idle', fin); map.off('render', frame); done(); };
      const frame = () => { if (placedHere() === true) fin(); };
      const timer = setTimeout(fin, 5000);
      map.on('idle', fin);
      map.on('render', frame);
      map.triggerRepaint(); // nothing left to draw: 'idle' comes with the next frame
    });
  }
  return map.project(at);
}

async function press(at: maplibregl.LngLat, marker: number, pt?: maplibregl.Point) {
  const results = document.getElementById('results');
  if (results && !results.hidden) { results.hidden = true; return; } // a click beside the search results only closes them
  if (placeCard.isOpen()) { // … and one beside the found place's menu closes it (nothing added)
    placeCard.close();
    // a click on a POI shows it at once – its menu in place of the closed one, no second click (the app ba904656, owner
    // 2026-11-15 on a hike: a tap on a POI works also with a menu open)
    if (terrain3d.on || !pt) return;
    pt = await settledPoint(at);
    const poi = markerNear(pt) < 0 ? poiForPress(pt) : null;
    if (poi) await poiMenu(poi);
    return;
  }
  if (terrain3d.on) { closeMenu(); return; } // 3D is for looking (the note on the map says so); planning is on the flat map
  // The click waits for the map (settledPoint, up to 5 s while it draws): the user waits from the click on, so the sign does
  // too – where the click will most likely set a point. What it turns out to be else (a POI, a menu) ends it.
  let wait = pt && !menu && marker < 0 && state.points.length > 0 && markerNear(pt) < 0 && !poiForPress(pt)
    && !position.onDot(pt, matchMedia('(pointer: coarse)').matches) ? measuringWait() : null;
  try {
    if (pt) pt = await settledPoint(at);
    if (marker < 0 && pt) marker = markerNear(pt);
    // a click on my position dot is my position's, never a POI's beside it (the app's MapGestures.decide, owner 2026-12-13)
    const onDot = marker < 0 && pt != null && position.onDot(pt, matchMedia('(pointer: coarse)').matches);
    const poi = pt && marker < 0 && !onDot ? poiForPress(pt) : null;
    const action = await engine.call('gesture', menu != null, marker, poi != null, state.points.length === 0, onDot);
    // each waits until its menu is open or its point is in the plan (pressInOrder); the route is not waited for
    if (action.startsWith('PointMenu:')) await pointMenu(Number(action.split(':')[1]));
    else if (action === 'PoiMenu' && poi) await poiMenu(poi);
    else if (action === 'FirstPointMenu') await firstPointMenu(at);
    // a multi-day tour: a click on its route asks „Als Übernachtung“ or „Als Stopp“ (multi-day tours §3.6, owner 2026-11-26)
    // – and opens the day of that stretch (map → day, owner 2026-11-27): a point added there belongs to that day
    else if (action === 'AddPoint' && multiDay?.isTour && pt && onRouteLine(pt)) { multiDay.openDayAt(at.lat, at.lng); multiDay.routeMenu(at); }
    else if (action === 'AddPoint') { const begun = wait; wait = null; void addPoint(at, begun); await editChain; }
    else if (action === 'CloseMenu') closeMenu();
  } finally { wait?.end(); }
}

/** The click at [pt] is on the planned route line (the pointing hand's rule, 10 px either side). */
function onRouteLine(pt: maplibregl.Point): boolean {
  const layers = ['planned-route', 'planned-route-casing'].filter((l) => map.getLayer(l));
  return layers.length > 0 && map.queryRenderedFeatures([[pt.x - 10, pt.y - 10], [pt.x + 10, pt.y + 10]], { layers }).length > 0;
}

/** The marker within reach of the click (the app: MapGestures.nearestMarker; 20 px for a mouse, 48 for a finger). */
function markerNear(pt: maplibregl.Point): number {
  const r = matchMedia('(pointer: coarse)').matches ? 48 : 20;
  let best = -1, bestD = r * r;
  state.points.forEach(([la, lo], i) => {
    if (state.roundTrip && i === state.points.length - 1) return;
    const s = map.project([lo, la]);
    const d = (s.x - pt.x) ** 2 + (s.y - pt.y) ** 2;
    if (d <= bestD) { bestD = d; best = i; }
  });
  return best;
}

/**
 * The style layers that draw a POI's symbol – the app's PoiHit.symbolLayer: every `poi-` layer except the text-only
 * `-name` ones. A name drawn without its symbol is no POI (owner 2026-11-15, Hilden: a bus stop's bare name read like a
 * street name and a hold on it opened the place menu; core feature C19).
 */
function poiSymbolLayers(): string[] {
  return map.getStyle().layers.map((l) => l.id).filter((id) => id.startsWith('poi-') && !id.endsWith('-name')); // POI_LAYER_PREFIX
}

/** The click box's half (px) and the app's PoiHit.ICON_HALF_DP: a POI is hit only through its icon, not its name. */
const CLICK_HALF_PX = 10, ICON_HALF_PX = 11;

/** Where the map draws a POI's sign: its place, moved in quiet surroundings (poispread.ts – the app's ShownPois.signAt). */
function poiSignAt(f: { geometry: GeoJSON.Geometry; properties: Record<string, unknown> | null }): { x: number; y: number } {
  const s = map.project((f.geometry as GeoJSON.Point).coordinates as [number, number]);
  const [dx, dy] = onScreen(map.getZoom(), f.properties);
  return { x: s.x + dx, y: s.y + dy };
}

/**
 * The POI under a click (the app's PoiHit.pick): one the map draws with its symbol whose icon the click's box touches –
 * the name beside an icon is no target of its own; the nearest POI point wins.
 */
function poiAt(pt: maplibregl.Point): MapGeoJSONFeature | null {
  const layers = poiSymbolLayers();
  if (!layers.length) return null;
  const f = map.queryRenderedFeatures([[pt.x - CLICK_HALF_PX, pt.y - CLICK_HALF_PX], [pt.x + CLICK_HALF_PX, pt.y + CLICK_HALF_PX]], { layers });
  const reach = CLICK_HALF_PX + ICON_HALF_PX;
  let best: MapGeoJSONFeature | null = null, bestD = Infinity;
  for (const x of f) {
    if (x.geometry.type !== 'Point') continue;
    const s = poiSignAt(x);
    if (Math.abs(s.x - pt.x) > reach || Math.abs(s.y - pt.y) > reach) continue;
    const d = (s.x - pt.x) ** 2 + (s.y - pt.y) ** 2;
    if (d < bestD) { bestD = d; best = x; }
  }
  return best;
}

/**
 * The POI under a click, also when MapLibre's symbol placement has not caught up with the screen: after a pan the placement
 * is redone in 2 ms steps per frame, on a slow phone for longer than a click waits (settledPoint), and the rendered query
 * then finds nothing (owner 2026-11-17: the click added a point instead of opening the POI). Then the POIs the source holds
 * near the click are read, as the app's PoiTap reads its list from the tiles: every symbol layer shown at this zoom asks
 * the source with its own filter (so a POI the style hides – density, tier, zoom – is no target), and the same rule picks
 * (the icon's box around the click, the nearest wins). Not used while the placement is the current one: a POI the placement
 * left out (no room) is not drawn, so not a target (PoiHit: only a drawn symbol).
 */
function poiAtPlacementFree(pt: maplibregl.Point): MapGeoJSONFeature | null {
  const src = map.getSource('pois');
  if (!src) return null;
  const reach = CLICK_HALF_PX + ICON_HALF_PX, z = map.getZoom();
  let best: MapGeoJSONFeature | null = null, bestD = Infinity;
  try {
    for (const l of map.getStyle().layers) {
      if (l.type !== 'symbol' || !l.id.startsWith('poi-') || l.id.endsWith('-name') || l.source !== 'pois') continue;
      if ((l.minzoom != null && z < l.minzoom) || (l.maxzoom != null && z >= l.maxzoom)) continue;
      const sourceLayer = src.type === 'vector' ? (l['source-layer'] ?? 'pois') : undefined;
      for (const x of map.querySourceFeatures('pois', { sourceLayer, filter: l.filter as maplibregl.FilterSpecification | undefined })) {
        if (x.geometry.type !== 'Point') continue;
        const s = poiSignAt(x);
        if (Math.abs(s.x - pt.x) > reach || Math.abs(s.y - pt.y) > reach) continue;
        const d = (s.x - pt.x) ** 2 + (s.y - pt.y) ** 2;
        if (d < bestD) { bestD = d; best = x as MapGeoJSONFeature; }
      }
    }
  } catch (e) { problem('map', 'POIs near a click not read from the source; the click found no POI', e); return null; }
  return best;
}

/** [poiAt] first; with a stale placement and nothing found, the source's POIs near the click. */
function poiForPress(pt: maplibregl.Point): MapGeoJSONFeature | null {
  return poiAt(pt) ?? (placedHere() !== true ? poiAtPlacementFree(pt) : null);
}

/** A hold's answer from the engine (WebApi.holdOnMap = the app's AppViewModel.holdOnMap). */
type HoldAnswer = { action: 'ADD'; index: number; why: string } | { action: 'ASK'; main: string[]; stop: number; why: string };

/**
 * The engine's answer for a click at [at] with the points as they are now; [lineSnapM] = 24 px on screen in metres. Off
 * the line the engine measures appending and inserting on the real paths for the plan's activity (owner 2026-11-17
 * „Always real paths“, at most ~1.5 s, straight lines on any failure) – in the worker, the page stays free.
 */
async function holdAnswer(at: maplibregl.LngLat, lineSnapM: number, straight = false): Promise<HoldAnswer> {
  // [straight]: no activity → the engine decides on the straight lines (WebApi.holdOnMap's „no activity“)
  holdsMeasuring++; holdGen++; // the detour check gives way (checkDetours)
  try {
    return JSON.parse(await engine.call('holdOnMap', enc(state.points), at.lat, at.lng, state.roundTrip, lineSnapM,
      straight ? '' : state.activity, state.sac)) as HoldAnswer;
  } finally {
    holdsMeasuring--;
    if (!holdsMeasuring) holdWaiters.splice(0).forEach((r) => r());
  }
}

/**
 * [holdAnswer] for the plan shown when it comes back (the app's PlaceAddSlice HoldTry, [umbau]'s finding 2026-11-20):
 * an answer measured for a plan no longer shown (points, activity, level or round trip changed meanwhile) is never applied –
 * the hold is decided again on the plan now shown, measured once more, after a second change on the straight lines; so a
 * click always ends in a point or the menu.
 */
async function holdAnswerNow(at: maplibregl.LngLat, lineSnapM: number): Promise<HoldAnswer> {
  const shown = () => [state.points, state.activity, state.sac, state.roundTrip] as const;
  for (const straight of [false, false, true]) {
    const before = shown();
    const a = await holdAnswer(at, lineSnapM, straight);
    const now = shown();
    if (straight || before.every((v, i) => v === now[i])) return a;
    console.info('[Problems] TRACE plan: Hold beside the plan: measured for a plan no longer shown – decided again on the plan now shown');
  }
  throw new Error('not reached');
}

/** 24 px on screen at [lat] in metres – the app's LINE_SNAP_DP („on the line“). */
function lineSnapAt(lat: number): number {
  return 24 * 40075016 * Math.cos((lat * Math.PI) / 180) / (512 * 2 ** map.getZoom());
}

/**
 * A held spot measured on the paths is a wait (the app's WaitPill text for vm.placeAdd.holdMeasuring: the route's words):
 * the pill after the faces' 0.4 s, no box (the ring at the spot is gone – Chriss 2026-11-29). The route run it leads to goes
 * on with the same wait, one pill from the click to the route (Chriss 2026-12-29, the app's OneWait.In.measuring): the run
 * takes [heldWait] over with its start ([planRun]); a question or an edit without a run ends it. Its clock starts with the
 * click ([pressedAt]), not when the map had settled for it ([press], [settledPoint]).
 */
let holdMeasures = 0;
let heldWait: { since: number; end: () => void } | null = null;
function measuringWait(): { since: number; end: () => void } {
  const id = `hold${++holdMeasures}`;
  const w = { since: pressedAt ?? performance.now(), end: () => { faces.stop(id); if (heldWait === w) heldWait = null; } };
  faces.start(id, { text: () => t('wait_title_route') }, w.since);
  return w;
}

/**
 * A click (the app's hold) on the empty map or the line – the app's holdOnMap (F-PLAN-15, owner 2026-11-17 21:40: „die
 * echte Routendifferenz … die kürzere gewinnt; nur fast gleich → fragen“): fewer than 2 points or on the line → where
 * WaypointInsertion puts it; else appending and inserting measured on the real paths (the pill meanwhile): the
 * clearly shorter at once (the new goal / a stop), within 20 % of each other the small menu „Als Stopp“ / „Als Ziel“
 * beside a ring at the spot (holdAddMenu). The next click waits for this one's answer (pressInOrder). [begun]: the wait
 * that already runs since the click ([press]); it is ended here.
 */
function addPoint(at: maplibregl.LngLat, begun: ReturnType<typeof measuringWait> | null = null) {
  // ~24 px on screen = "clicked on the line" (the phone uses 24 dp)
  const snap = lineSnapAt(at.lat);
  return queueEdit(async () => {
    const wait = begun ?? (state.points.length >= 2 && !state.roundTrip ? measuringWait() : null);
    let a: HoldAnswer;
    try { a = await holdAnswerNow(at, snap); } catch (e) { wait?.end(); throw e; }
    if (a.action === 'ASK') { wait?.end(); holdAddMenu(at, a, snap); return null; }
    const pts = state.points.slice(), meta = state.meta.slice();
    const i = Math.max(0, Math.min(a.index, pts.length));
    pts.splice(i, 0, [at.lat, at.lng]); meta.splice(i, 0, { pinned: false });
    heldWait = wait;
    return { planned: commit(pts, meta).finally(() => wait?.end()) };
  });
}

/** The ring at a held spot while its hold menu is open (the app's HOLD_RING_DP, px). */
const HOLD_RING_PX = 12;

/**
 * The hold menu at a held spot (the app's HoldAddOverlay + HoldAddMenu, owner 2026-11-15): a small ring marks the spot,
 * beside it only the two rows „Als Stopp“ / „Als Ziel“ (the likelier on top and tinted, the order from the shared code), no title – never over the spot
 * (MapGestures.placeBeside, in the engine). A click elsewhere / Escape adds nothing; the menu closes when the spot leaves
 * the map.
 */
function holdAddMenu(at: maplibregl.LngLat, a: { main: string[]; stop: number }, lineSnapM: number) {
  const p: LatLon = [at.lat, at.lng];
  // the rows in the engine's order – the shared code decides it (owner 2026-11-26 22:42: the likeliest on top and tinted)
  const strong = emphasised(a.main);
  const items = a.main.map((item): MenuItem => item === 'ADD_STOP'
    // „Als Stopp“ / „Als Ziel“: the app's holdAsStop / holdAsNewDestination on the points as they are then (PlaceAddState)
    ? { icon: 'addLocation', label: t('plan_add_as_stop'), key: item, strong: item === strong, act: () => {
      void queueEdit(() => placeEdit('holdStop', p, lineSnapM, { pinned: false }));
    } }
    : { icon: 'flag', label: t('plan_make_destination'), key: item, strong: item === strong, act: () => {
      void queueEdit(() => placeEdit('holdGoal', p, lineSnapM, { pinned: false }));
    } });
  closeMenu();
  const box = holdMenu('', items, closeMenu);
  box.classList.add('holdadd');
  const m = new maplibregl.Popup({ anchor: 'top-left', offset: [0, 0], closeButton: false, closeOnClick: false, maxWidth: '320px',
    className: 'holdpopup holdaddpopup' }).setDOMContent(box).setLngLat(at).addTo(map);
  const ring = document.createElement('div');
  ring.className = 'holdring';
  ring.style.width = ring.style.height = `${2 * HOLD_RING_PX}px`;
  const marker = new maplibregl.Marker({ element: ring }).setLngLat(at).addTo(map);
  const place = async () => {
    const s = map.project(at), c = map.getCanvas();
    const w = c.clientWidth, h = c.clientHeight;
    if (s.x < 0 || s.y < 0 || s.x > w || s.y > h) { if (menu === m) closeMenu(); return; } // MapGestures.anchorVisible
    const el = m.getElement().querySelector<HTMLElement>('.maplibregl-popup-content');
    if (!el) return;
    const r = el.getBoundingClientRect();
    const room = menuRoom(s.x);
    const ctl = document.querySelector('.maplibregl-ctrl-bottom-right .maplibregl-ctrl-group')?.getBoundingClientRect();
    const column = ctl && ctl.width > 0 ? Math.round(ctl.width + 16 + 8) : 0; // the zoom buttons at the right edge + their margin
    const margin = 12, gap = HOLD_RING_PX + 10;
    const xy = (await engine.call('placeBeside', s.x, s.y, Math.round(r.width), Math.round(r.height), margin, Math.round(room.top),
      w - margin, Math.floor(room.bottom), gap, column) as string).split(',').map(Number);
    if (menu === m) m.setOffset([xy[0] - s.x, xy[1] - s.y]);
  };
  let placing = false; // one placement at a time (a move sends many frames)
  const onMove = () => { if (placing) return; placing = true; void place().finally(() => { placing = false; }); };
  map.on('move', onMove);
  m.on('close', () => { map.off('move', onMove); marker.remove(); if (menu === m) menu = null; });
  menu = m;
  void place();
}

/**
 * The free map between the top bar and the plan sheet (phone) or the big profile / the map's bottom (wide), above the
 * footer (scale + credits) where it lies under [x] (map pixels; on a wide screen it stands in the corner beside the
 * sheet): the found place's pin and its name chip (search.ts) and the hold menu never go under it (the app's
 * PinMenuOverlay / HoldAddOverlay bottomPx = the bottom panel with its footer).
 */
/**
 * The side panel's right edge (map pixels) when a menu of [mh] at a point at map height [py] could reach into the panel's
 * height (planner only – the phone's sheet lies below the map, menuRoom): a short panel leaves map under it, and a menu
 * centred on a point just right of it went under the panel (CI run 49597815385: its first row covered); else 0.
 */
function sheetEdge(py: number, mh: number): number {
  const sh = $('sheet');
  if (phoneWidth() || !shownBox(sh)) return 0;
  const st = $('stage').getBoundingClientRect(), b = sh.getBoundingClientRect();
  const y = st.top + py;
  return y - mh - MENU_OFFSET < b.bottom && y + mh + MENU_OFFSET > b.top ? Math.max(0, b.right - st.left) : 0;
}
function menuRoom(x: number): { top: number; bottom: number } {
  const st = $('stage').getBoundingClientRect(), bar = $('topbar').getBoundingClientRect(), bp = $('bigProfile');
  const top = bar.height > 0 ? bar.bottom - st.top : 0;
  const under = phoneWidth() ? $('sheet').getBoundingClientRect().top : !shownBox(bp) ? st.bottom : bp.getBoundingClientRect().top;
  const foot = $('footer').getBoundingClientRect(), px = st.left + x;
  const footTop = foot.height > 0 && px >= foot.left - PIN_CHIP_HALF_W && px <= foot.right + PIN_CHIP_HALF_W ? foot.top - 4 : st.bottom;
  return { top, bottom: Math.max(top, Math.min(st.bottom, under, footTop) - st.top) };
}

/**
 * An add from a menu or the place card, decided by the app's PlaceAddState in the engine (WebApi.placeEdit) on the points as
 * they are now: [op] = holdStop / holdGoal (the hold menu), poiStop / poiGoal (a held place's rows), SMART / START /
 * DESTINATION (the place card). The plan it hands back is committed (one Undo step); the new point [at] gets [m], every
 * other point keeps its name and pin. Call inside queueEdit. Null = nothing changed (the place is a point already).
 */
async function placeEdit(op: string, at: LatLon, lineSnapM: number, m: Meta, title = '', kind = '') {
  const r = JSON.parse(await engine.call('placeEdit', op, enc(state.points), at[0], at[1], lineSnapM, title, kind)) as
    { points?: string | null; pointMenu?: number };
  if (r.pointMenu != null || !r.points) {
    // no commit: what the add's click set up for its commit (the pin's TakenPin, the fit after a place) is dropped
    placeFit = false;
    if (pinTaken?.plan == null) pinTaken = null;
    // the place is a stop already (the app's addPoiWith → openPointMenu „POI that is a stop“): its point menu
    if (r.pointMenu != null) {
      // found again by its place when the menu opens: an edit queued behind this one may have moved its index
      const k = key(state.points[r.pointMenu]);
      setTimeout(() => { const i = state.points.findIndex((q) => key(q) === k); if (i >= 0) void pointMenu(i); }, 0);
    }
    return null;
  }
  const was = new Map(state.points.map((q, i) => [key(q), state.meta[i]] as const));
  const after = dec(r.points).map((q): LatLon => (key(q) === key(at) && !was.has(key(at)) ? at : q));
  const meta = after.map((q): Meta => was.get(key(q)) ?? (key(q) === key(at) ? m : { ...(known.get(key(q)) ?? { pinned: false }) }));
  if (op === 'poiStart') nextNewPlan = true;
  return { planned: commit(after, meta) };
}

const position = new Position(map, () => { renderFabs(); locateNotice(); void updateLocateLabel(); });
/** Locate was clicked and its answer is not shown yet: the strip says why the map waits. */
let locating = false;
let locateTimer = 0;
function locateNotice() {
  if (!locating) return;
  clearTimeout(locateTimer);
  const close = { label: t('web_hide'), onClose: () => { locating = false; } };
  if (position.fix && (position.status === 'GOOD' || position.status === 'WEAK')) {
    locating = false;
    notices.set('locate', null);
    areas?.wantPoint(position.fix[0], position.fix[1], 'here'); // T3: the detailed map where you are
  } else if (position.status === 'NO_PERMISSION') {
    locating = false;
    notices.set('locate', { kind: 'error', title: t('web_locate_denied'), close });
  } else if (position.status === 'OFF') {
    locating = false;
    notices.set('locate', { kind: 'error', title: t('web_locate_off'), close });
  } else {
    notices.set('locate', { kind: 'busy', title: t('web_locate_finding'), close });
    // the browser shows its own "allow location?" question now: say where it is, so nobody waits for nothing
    navigator.permissions?.query({ name: 'geolocation' }).then((p) => {
      if (p.state === 'prompt' && locating && !position.fix)
        notices.set('locate', { kind: 'busy', title: t('web_locate_finding'), lines: [t('web_locate_allow')], close });
    }).catch(() => { /* expected: permissions API missing (older Safari) – the plain line stays */ });
    // still nothing after 20 s: say so (the browser keeps trying; a fix still moves the map there)
    locateTimer = window.setTimeout(() => { if (locating && !position.fix) notices.set('locate', { kind: 'busy', title: t('web_locate_still'), close }); }, 20_000);
  }
}

/**
 * „Als Ziel“ from my position is the likeliest row of an empty plan's menu (owner 2026-11-26 night, the app's
 * fromMeBlocked == null): only with a position the page has – a browser that has not been asked yet puts „Als Start“ on top.
 */
const fromMeNow = (goHere: MenuItem) => !goHere.disabled && position.fix != null;

/**
 * „Als Ziel“ from my position: the item, with „Start: dein Standort“ under it or the reason it cannot be used (the app's
 * MapGestures.fromMeBlocked) – owner 2026-11-26: the same line as the app (the browser asks for the position itself).
 */
async function goHereItem(onGo: () => void): Promise<MenuItem> {
  const blocked = position.status === 'UNKNOWN' ? '' : await engine.call('fromMeBlocked', position.status, position.fix != null);
  return { icon: 'gpsFixed', label: t('plan_go_here'), sub: blocked || undefined, key: 'GO_HERE', group: 'ROUTE',
    disabled: !!blocked, act: onGo };
}

/** From my position to [to] (first point = me, unpinned). */
async function fromMe(to: LatLon, toMeta: Meta) {
  status(t('web_locate_finding'), 'busy');
  const me = await position.once();
  if (!me) { status(t('web_position_unavailable'), 'error'); return; }
  status('');
  await commit([me, to], [{ pinned: false }, toMeta]);
}

/**
 * First press on an empty plan (ui/MapOverlays.FirstPointMenu, owner 2026-11-26): no title, „Als Start“ · „Als Ziel“
 * (↳ Start: dein Standort) · „Rundtour ab hier“.
 */
async function firstPointMenu(at: maplibregl.LngLat) {
  const p: LatLon = [at.lat, at.lng];
  const start: MenuItem = { icon: 'tripOrigin', label: t('plan_start_here'), key: 'START_HERE', group: 'ROUTE', act: () => commit([p], [{ pinned: false }]) };
  const goHere = await goHereItem(() => fromMe(p, { pinned: false }));
  // the likeliest on top (owner 2026-11-26 night): „Als Ziel“ from my position when it can, else „Als Start“
  const items: MenuItem[] = fromMeNow(goHere) ? [goHere, start] : [start, goHere];
  // „Rundtour ab hier“ last in the route group, only for the very first point (owner 2026-11-18 / 2026-11-26)
  openMenu(at, suggestUi && !state.points.length ? suggestUi.withRow(items, items.length - 1, p) : items, '');
}

/**
 * Point menu: number + name, then the app's entries for this point (MapGestures.pointMenu, in the engine). A point that
 * sits on a POI (the start, a stop or the goal) also shows the POI's details under its name – kind · elevation, as its
 * own menu would (the app ba904656, owner 2026-11-15 on a hike: a tap on a POI shows its details also when it is a route
 * point; the planner's click is the app's hold, so one click gives both).
 */
async function pointMenu(i: number) {
  // a night of a multi-day tour: its own menu (owner 2026-11-17 – Hotel hinterlegen / ändern / entfernen, Übernachtung entfernen)
  const nm = multiDay?.nightMenu(i);
  if (nm) { const [la, lo] = state.points[i]; openMenu(new maplibregl.LngLat(lo, la), nm.items, nm.head); return; }
  const n = state.points.length, name = state.meta[i]?.name;
  const [lat, lon] = state.points[i];
  const poi = state.meta[i]?.pinned ? poiFeatureAt(map, lat, lon) : null;
  const pr = poi?.properties ?? {};
  const info: { title: string; sub: string; color: string; code?: string } | null = poi
    ? JSON.parse(await engine.call('poiMenu', String(pr.kind ?? ''), nameTags(pr), pr.ele != null ? String(pr.ele) : '', lat, lon)) : null;
  // „Merken“ on a named route point (new, owner 2026-11-26): its own line when it came from a POI or the search, else the
  // app's Place.ofRoutePoint (name + spot – SavedPlaces matches a kept place by name and spot either way)
  const code = name?.trim() ? (state.meta[i]?.code || info?.code || await engine.call('routePointCode', name, lat, lon)) : undefined;
  const keep = code ? (await keepRows(code))[0] : undefined;
  const acts: string[] = JSON.parse(await engine.call('pointMenu', i, n, !!name?.trim(), state.roundTrip, enc(state.points), !!keep));
  // the rows in their groups (the app's MapGestures.pointMenu / pointGroup): Route · Ort · Entfernen
  const items: MenuItem[] = acts.flatMap((a): MenuItem[] => {
    const group = pointRowGroup(a);
    if (a === 'MAKE_START') return [{ icon: 'tripOrigin', label: t('plan_start_here'), sub: tp('plan_removes_points', i, i), group, act: () => applyEdit('startHere', i) }];
    // one row, no line under it (owner 2026-11-27, hint list 0b)
    if (a === 'LOOP_START') return [{ icon: 'tripOrigin', label: t('plan_start_finish_here'), group, act: () => applyEdit('startHere', i) }];
    if (a === 'KEEP') return keep ? [{ ...keep, divider: false, group }] : [];
    if (a === 'GOOGLE') return [{ icon: 'map', label: t('plan_open_google_maps'), leaves: true, group, act: () => google(name ?? '', lat, lon, '') }];
    return [{ icon: 'delete', label: t('common_delete'), danger: true, group, act: () => deletePoint(i) }];
  });
  // a multi-day tour: „Als Übernachtung“ first in the route group (owner 2026-11-18 / 2026-11-26) – this point becomes a
  // night (blue moon)
  const night = multiDay?.pointNightItem(i);
  if (night) items.unshift({ ...night, group: 'ROUTE' });
  const color = state.roundTrip && i === 0 ? COLORS.end : stopColor(i, n);
  const title = `<b>${esc(stopLabel(i, n, name))}</b>`;
  openMenu(new maplibregl.LngLat(lon, lat), items,
    `<span class="num" style="background:${color}">${stopSign(i, n, state.roundTrip && i === 0)}</span>` + (info
      ? `<span class="txt">${title}<span class="small poidetails" style="color:${info.color}">${esc(info.sub)}</span></span>` : title));
}

/** The name properties of a POI (local, per app language), for the engine to choose from. */
const nameTags = (p: Record<string, unknown>) => JSON.stringify(Object.fromEntries(Object.entries(p).filter(([k]) => k.startsWith('name'))));

/**
 * POI menu (ui/MapOverlays.PoiMenu): name, kind · elevation; Route – what adding it does (empty plan: Als Start · Als Ziel ·
 * Rundtour ab hier; one point: Als Ziel; 2+: Als Stopp and / or Als Ziel · Als Hotel), the order from the shared code
 * (PinMenuItems.of) – Ort: Merken · Google (owner 2026-11-26).
 */
async function poiMenu(f: MapGeoJSONFeature) {
  const [lon, lat] = (f.geometry as GeoJSON.Point).coordinates;
  const pr = f.properties ?? {};
  const info = JSON.parse(await engine.call('poiMenu', String(pr.kind ?? ''), nameTags(pr), pr.ele != null ? String(pr.ele) : '', lat, lon));
  if (!info) return;
  const hit = { title: info.title, name: pr.name ? info.title : null, kind: String(pr.kind ?? ''), lat, lon, code: info.code } as Hit;
  const r = await placeRows(hit, info, false);
  const at = new maplibregl.LngLat(lon, lat);
  openMenu(at, placeItems(r, null), r.head);
}

/**
 * The rows of a held place's menu (the app's PoiMenu + PinMenuItems): its head, the add entries (the app's PlaceAddMenu,
 * owner 2026-11-07 / 2026-11-15 / 2026-11-17: one line each, nothing behind „⋯ Mehr“; while planning only the matching row
 * in a clear case – „Als Stopp“ on the line or when inserting is clearly shorter on the paths, „Als Ziel“ when appending
 * is – and both, in the shared code's order with the likelier tinted, only when near equal: the rows a hold on the place gives, the app's
 * PlaceMenuMeasure) and Google. [pin] = the found place's pin (search.ts, owner 2026-11-13): an add is a place from the
 * search – the new route is fitted (fitAfterPlace) and a Cancel of the long-route question brings the pin back (TakenPin).
 */
async function placeRows(hit: Hit, info: { title: string; sub: string; color: string; google?: string }, pin: boolean):
  Promise<PinRows> {
  const { lat, lon } = hit;
  const pm = JSON.parse(await engine.call('placeMenu', enc(state.points), lat, lon, state.roundTrip, lineSnapAt(lat),
    state.activity, state.sac)) as { main: string[]; stop: number; keepOld?: boolean };
  const p: LatLon = [Number(lat.toFixed(6)), Number(lon.toFixed(6))];
  /** Before an add from the pin: TakenPin + fit the new route (the old place card's host.add). */
  const fromPin = () => { if (pin) { pinTaken = { hit, at: p, plan: null }; placeFit = true; } };
  const strong = emphasised(pm.main);
  const row = async (item: string): Promise<MenuItem> =>
    ({ ...(await row0(item)), key: item === 'SET_DESTINATION' ? 'ADD' : item, strong: item === strong });
  const row0 = async (item: string): Promise<MenuItem> => {
    if (item === 'START_HERE') return { icon: 'tripOrigin', label: t('plan_start_here'), act: () => { fromPin();
      // a plan is there: the place is too far from its last point to route (PlaceAddMenu.tooFar) – a new plan begins there
      void (state.points.length ? placeAddAs(hit, 'poiStart') : addPlace(hit, 'START', pin)); } };
    if (item === 'GO_HERE') return goHereItem(() => { fromPin(); void fromMe(p, { pinned: true, name: info.title, kind: hit.kind, code: hit.code }); });
    if (item === 'ADD_STOP') return { icon: 'addLocation', label: t('plan_add_as_stop'), act: () => { fromPin(); void placeAddAs(hit, 'poiStop'); } };
    if (item === 'NEW_DESTINATION') return { icon: 'flag', label: t('plan_make_destination'), act: () => { fromPin(); void placeAddAs(hit, 'poiGoal'); } };
    const pv = await engine.placePreview(state.points, lat, lon);
    const label = pv.label ?? t('search_card_set_destination');
    // the app's PoiMenu ADD row: the flag unless the one add makes it a stop (by the insertion's kind, not its words)
    const stop = pv.kind === 'VIA_ON_LINE' || pv.kind === 'VIA_BEST_FIT';
    return { icon: stop ? 'addLocation' : 'flag', label, act: () => { fromPin(); void addPlace(hit, 'SMART', pin); } };
  };
  const head = `<span class="txt"><b>${esc(info.title)}</b><span class="small" style="color:${info.color}">${esc(info.sub)}</span></span>`;
  const googleRow: MenuItem = { icon: 'map', label: t('plan_open_google_maps'), leaves: true,
    act: () => { if (info.google) window.open(info.google, '_blank', 'noopener'); else google(hit.name ?? '', lat, lon, hit.name ? '' : hit.title); } };
  const main = await Promise.all(pm.main.map(row));
  // a multi-day tour: „Als Übernachtung“ (owner 2026-11-26 22:56, replacing „Hotel für diese Tour“ and its „Welche
  // Nacht?“ box): the place goes in where a stop fits and becomes a night – a lodging with its hotel at once
  if (multiDay?.isTour && pm.main.some((m) => m !== 'START_HERE') && state.points.length >= 2)
    main.push({ icon: 'moon', label: t('days_overnight_here'), key: 'OVERNIGHT', act: () => { fromPin(); void multiDay?.placeNight(hit, pm.stop); } });
  // „Rundtour ab hier“ only while the plan is empty (owner 2026-11-18: only when setting the very first point); placeItems
  // puts it last in the route group (PinMenuItems.of)
  const goHere = main.find((m) => m.key === 'GO_HERE');
  return { head, main: suggestUi && !state.points.length ? suggestUi.withRow(main, main.length - 1, p, info.title) : main, keep: await keepRows(hit.code), google: googleRow,
    fromMe: goHere ? fromMeNow(goHere) : false };
}

// ---- kept places (owner 2026-11-15, „Orte merken“ – the app's b2504c3d, F-PLAN-14; keptplaces.ts) ----
const lines = (k: KeptPlaces) => [k.home ?? '', k.favourites.join('\n')] as const;
const keptRules: KeptRules = {
  apply: async (k, op, code) => JSON.parse(await engine.call('keptApply', ...lines(k), op, code)) as KeptPlaces,
  state: async (k, code) => JSON.parse(await engine.call('keptState', ...lines(k), code)) as { favourite: boolean; home: boolean },
  addRecent: async (recent, code, text) => (await engine.call('recentAdd', recent.join('\n'), code, text)).split('\n').filter((l) => l),
};
const kept = keptStore(keptRules);
sync.keptPlaces(kept); // synced with the paired phone (web-sync.md); not paired: this browser only
const recentSearch = searchRecent(keptRules);
// the unpair dialog's „Auch aus diesem Browser löschen“ (owner 2026-12-04): once the map is empty (the folder's draft is
// gone), Zuletzt with its bin and the recent searches go too
sync.onWipe(async () => { await folderSwitch; wipeRecent(); recentSearch.clear(); });
/** The app's OnPathColors.Favourite (My routes' star). */
const FAVOURITE = '#B07D00';

/**
 * A held place's kept-place rows (the app's PoiMenu FAVOURITE / HOME): after the route rows and a thin line, „☆ Merken“
 * (set: the gold „★ Gemerkt“, a click removes it) and „⌂ Als Zuhause festlegen“ (on the home place „Zuhause entfernen“ –
 * both off while HOME_ROW_SHOWN is, pinmenu.ts);
 * the menu stays open and shows the new state. None for a place without its line (nothing to keep).
 */
async function keepRows(code: string | undefined): Promise<MenuItem[]> {
  if (!code) return [];
  let st = { favourite: false, home: false };
  try { st = await kept.state(code); } catch (e) { problem('search', 'Kept places: state not read – shown as not kept', e); }
  const fav = (on: boolean) => (on ? { icon: 'star' as const, label: t('place_favourite_on'), iconColor: FAVOURITE }
    : { icon: 'starOutline' as const, label: t('place_favourite_add') });
  const home = (on: boolean) => ({ icon: 'home' as const, label: t(on ? 'place_home_remove' : 'place_home_set') });
  const rows: MenuItem[] = [
    { ...fav(st.favourite), key: 'FAVOURITE', divider: true, stay: true, act: (b) => {
      st.favourite = !st.favourite; setRow(b, fav(st.favourite));
      void (st.favourite ? kept.keep(code) : kept.unkeep(code));
    } },
    { ...home(st.home), key: 'HOME', stay: true, act: (b) => {
      st.home = !st.home; setRow(b, home(st.home));
      void (st.home ? kept.setHome(code) : kept.clearHome());
    } },
  ];
  // the app's shownMenuRows: no „Als Zuhause festlegen“ while HOME_ROW_SHOWN is off (owner 2026-11-19)
  return HOME_ROW_SHOWN ? rows : rows.filter((r) => r.key !== 'HOME');
}

/**
 * Place menu → „Als Stopp“ (poiStop: the app's addPoiAsStop – the best place on the route, never behind the goal) or „Als
 * Ziel“ (poiGoal: poiAsNewDestination – while planning the old goal stays as the last stop, owner 2026-11-14), pinned with
 * its name; „Als Start“ of a place too far to route (poiStart: poiAsNewStart – a new plan there). One Undo brings the plan
 * before back.
 */
async function placeAddAs(h: Hit, op: 'poiStop' | 'poiGoal' | 'poiStart') {
  const p: LatLon = [Number(h.lat.toFixed(6)), Number(h.lon.toFixed(6))];
  await queueEdit(() => placeEdit(op, p, 30, { pinned: true, name: h.title, kind: h.kind, code: h.code }, h.title ?? '', h.kind ?? ''));
}

/** "Open in Google Maps": the app's link (PoiLinks.googleMaps), in a new tab – Google content is never drawn here. */
async function google(name: string, lat: number, lon: number, label: string) {
  // The tab opens right in the click: a window.open after an await (the engine may still be busy with a route) loses
  // the click's permission and the browser blocks it silently (owner 2026-10-30: "Google geht nicht mehr").
  const tab = window.open('', '_blank');
  try {
    const url = await engine.call('googleMaps', name, lat, lon, label) as string;
    if (tab) { tab.opener = null; tab.location.href = url; } else window.open(url, '_blank', 'noopener');
  } catch (e) {
    tab?.close();
    console.warn('[google] link not made', e);
    status(t('web_google_failed'), 'error');
  }
}

// ---- shared links ----

/** A plan in the address (#p=…, from a QR code or a shared link) replaces the current one. */
let linkChecked = false; // until then the address may still hold a plan to open – do not overwrite it
async function openFromLink() {
  try { await openLink(); } catch (e) {
    problem('link', 'opening the plan link failed', e, 'error');
    status(t('msg_plan_link_unreadable'), 'error');
    overlay.fail('link'); // nothing came: no full bar beside the red line
  } finally { overlay.finish('link'); } // whatever happened to the link, its wait is over (also when it threw)
}
async function openLink() {
  const first = !linkChecked;
  linkChecked = true;
  if (!/[#&?]p=/.test(location.href)) { overlay.remove('link'); if (!draftsOn) restoreDraft(); return; }
  const shared = await engine.parse(location.href);
  if (!shared) { overlay.remove('link'); status(t('msg_plan_link_unreadable'), 'error'); return; }
  // a plan link on a phone: „In OnPath öffnen“ with the same chain as a pairing link (owner/captain 2026-11-28)
  if (first && isAndroidPhone()) openInAppDialog(location.href, true);
  if (shared.points.length < 2) overlay.remove('link'); // nothing to route: no routing data to wait for
  if (shared.points.map(key).join(';') === state.points.map(key).join(';') && shared.activity === state.activity && shared.sac === state.sac && await sameAnchors(shared)) { overlay.remove('link'); return; } // our own address update
  if (state.points.length) {
    const how = await askReplace();
    // Abbrechen: the plan stays, the address shows it again (the link is not opened)
    if (!how) { overlay.remove('link'); void rememberInAddress(); return; }
    await keepAsRecent('plan link opened', undefined, how === 'bin');
  }
  forgetSaved();
  // a shared plan opened in the browser: the one calm line about the app, in the sheet (never over the route – it is
  // there before the camera fits the plan beside the sheet)
  if (shared.points.length >= 2) appHint($('apphint'));
  // a phone (owner 2026-11-13): the person who got the link sees the route on the map first – the sheet peeks (facts
  // only, not remembered), the wait is the load overlay over the map, the route is fitted above the peek once it is there
  if (shared.points.length >= 2 && phoneWidth() && !(first && reloaded())) { linkOpening = true; sheetSteps.set('small', false); }
  // opened with its route in the address (a reload): which saved route it is comes from the draft after the plan loads –
  // until then Save says nothing about it (it showed dark „Speichern“ on an unchanged saved route for seconds)
  const fromDraft = !draftsOn;
  if (fromDraft) savedLinkPending = true;
  if (first && !reloaded() && shared.points.length) askLinkMaps(shared.points);
  try {
    await loadShared(shared);
    state.linkCode = /[#&?]p=([^&#]+)/.exec(location.href)?.[1] ?? null; // the plan is this link's until someone changes it
    overlay.finish('link'); // its plan ran (or was asked first / stopped): the link's share of the bar is done
    // the link's title is the name Save proposes while its points are unchanged (the app's linkTitle)
    linkTitle = shared.title ? { title: shared.title, at: enc(state.points) } : null;
    if (fromDraft) await restoreDraft(); // the page opened with its route in the address: which saved route it is
  } finally {
    if (fromDraft) { savedLinkPending = false; void renderSaved(); }
  }
}
/**
 * A shared plan link opened where no detailed map is built (captain 2026-12-09, owner 2026-12-06: nothing is built before a
 * tap – link previews and crawlers open such links): the plan over the overview and the first visit's question „Karten
 * laden?“. Until the tap no map area is asked for – neither the points' (T1) nor the line's (T4); „Karten laden“ asks for
 * the plan's areas, „Schließen“ leaves the overview (a point set later asks as always). Built at every point: no question.
 * Only the planner: the app opens links with its own rules.
 */
function askLinkMaps(points: LatLon[]) {
  if (!areas) return;
  const a = areas;
  a.hold(); // at once, before the plan's run can ask
  void (async () => {
    const absent = (await Promise.all(points.map(([la, lo]) => a.absentAt(la, lo)))).some(Boolean);
    if (!absent) { await a.release(true); return; }
    const answer = (send: boolean) => { dismiss('linkmaps'); a.quietRest(false); if (!send) overlay.question(false, true); void a.release(send); };
    a.quietRest(true);
    // one window at a time: the plan's own wait window first, then the question (the app's PlanTop.routeAsk); a
    // route the user starts meanwhile has its window as ever, the question comes back after it (style.css)
    await ready;
    const from = performance.now();
    while (document.getElementById('waitwin') || document.body.dataset.planning === '1' || (!state.plan && performance.now() - from < 1500)) await new Promise((r) => setTimeout(r, 150));
    const newcomer = !(lastView ?? keptView);
    post({ id: 'linkmaps', kind: 'frage', at: mapMiddle,
      title: newcomer ? t('web_near_welcome') : t('web_near_question_plain'), detail: newcomer ? t('web_near_question_plain') : undefined,
      buttons: [
        { label: t('common_close'), act: () => answer(false) },
        { label: t('web_near_load'), act: () => answer(true) },
      ] });
  })().catch((e) => { problem('map', 'the plan link\'s map question failed – its areas asked as before', e); void a.release(true); });
}
/** A reload's saved link is still coming from the draft ([restoreDraft]): Save keeps its state until it is known. */
let savedLinkPending = false;
/** The page was reloaded (its own plan in the address): the remembered step stays. */
function reloaded() {
  try { return (performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming | undefined)?.type === 'reload'; } catch { return false; } // expected: old browser – treat as a link
}
/** The link's first route is there (or failed / was replaced): the sheet's head shows the plan as usual again. */
function linkOpened() { linkOpening = false; }
/** The next commit comes from the place card: RouteFit.fitAfterPlace decides whether its route is fitted. */
let placeFit = false;
/** The next route is the plan's first: fit it whole (the app's fitNextRoute); when it was asked; the last map gesture. */
let fitNextRoute = false, fitAskedAt = 0, lastMapTouch = 0;
/** Last section the user asked to see (a spot of the list, the reach line's „Show“) – the app's lastPieceMs (the map slice). */
let lastPieceAt = 0;
/** A plan link's title and the points it was for (moved along when they are snapped) – the app's AppViewModel.linkTitle. */
let linkTitle: { title: string; at: string } | null = null;

/** Shows [shared] as the plan (from a link or from My plans). */
async function loadShared(shared: SharedPlan) {
  engine.dropPlans(); // another plan replaces the shown one – a long plan still routing must not hold it
  // its numbers go with it: until the opened plan is routed the sheet shows none (never another route's numbers – the
  // route-not-ready rule; the wait is the pill / the window)
  state.plan = null;
  render();
  // a GPX track shown gives way, as in the app (Chriss 2026-12-06): it stays in My tours, the opened route is alone on the map
  if (gpxImport.shown) gpxImport.close();
  state.title = shared.title;
  setActivity(shared.activity, shared.sac, false);
  planTrails(shared.trails, false); // before its route: the plan's own level, the same line on every device
  if (shared.points.length) {
    const b = new maplibregl.LngLatBounds();
    shared.points.forEach(([la, lo]) => b.extend([lo, la]));
    map.fitBounds(b, { padding: fitPadding(), maxZoom: 15, duration: 0 });
  }
  nextCause = 'other';
  freshHistory = true; // opening a plan is no edit: no undo back to the plan before it
  nextTour = shared.tour ?? null; // a multi-day tour comes with its days and nights
  nextAnchors = shared.anchors ?? null;
  await commit(shared.points, shared.points.map((_, i) => ({ pinned: shared.pinned.includes(i), name: shared.names[String(i)] })));
}

/** Room for the top bar, the sheet (side panel or bottom sheet) and the map controls when the camera fits a plan. */
/** A route point marker's radius of air beside every bar or button that borders the map (the app's FitPaddingRule.AIR_DP). */
const FIT_AIR = 16;
/** The map's top edge under the search box / tool bar: a stop's sign near the top is never cut (app 9e72c868). */
function topClear(fallback: number): number {
  const bar = $('topbar')?.getBoundingClientRect(), stage = $('stage').getBoundingClientRect();
  return bar && bar.height > 0 ? Math.max(fallback, bar.bottom - stage.top + FIT_AIR) : fallback;
}

function fitPadding(): maplibregl.PaddingOptions {
  const sheet = $('sheet').getBoundingClientRect();
  // the big elevation profile below the map (terrain view A): the route stays above it
  const bp = $('bigProfile'), bpH = !shownBox(bp) ? 0 : $('stage').getBoundingClientRect().bottom - bp.getBoundingClientRect().top;
  // the sheet as it is now (its step, or the track panel); the place card on a phone stands in for it
  if (phoneWidth()) {
    const card = document.body.classList.contains('card-open') ? $('placecard').getBoundingClientRect().height : 0;
    // never more than the screen allows: at least 120 px of map stay, or fitBounds refuses to move at all
    const mapH = $('stage').getBoundingClientRect().height;
    const top = topClear(130);
    // what the window takes: its height and the gap it floats above the edge
    const window = sheet.height > 0 ? $('stage').getBoundingClientRect().bottom - sheet.top : 0;
    return { top, bottom: Math.min(Math.max(window, card, bpH) + 30, Math.max(0, mapH - top - 120)), left: 40, right: 40 };
  }
  // wide: the room beside the side panel, or – when the panel is short (small step) – the larger room below it
  const stage = $('stage').getBoundingClientRect(), w = stage.width, h = stage.height;
  // the panel slid out (sheetpanel.ts): the whole map's room under the top bar
  if (sheet.width === 0) return { top: topClear(90), bottom: Math.max(50, bpH + 30), left: 60, right: 90 };
  // a low window with the big profile: at least 120 px of map stay here too, or the camera stays where it is
  const beside = { top: topClear(90), bottom: Math.max(50, Math.min(bpH + 30, h - topClear(90) - 120)), left: sheet.right - stage.left + 50, right: 90 };
  const below = { top: Math.max(sheet.bottom - stage.top + 40, topClear(90)), bottom: Math.max(50, bpH + 30), left: 40, right: 90 };
  const room = (p: typeof beside) => Math.max(0, w - p.left - p.right) * Math.max(0, h - p.top - p.bottom);
  return room(below) > room(beside) ? below : beside;
}

/** The open plan, as it routes now, runs through the same hidden via points as [shared] (the same points alone are not the same route). */
/** The open plan's detour points as a plan code of [plan]'s profile keeps them (the engine's anchorsCounting). */
async function anchorsCountingFor(plan: SharedPlan): Promise<string> {
  try {
    return await engine.call('anchorsCounting', enc(state.points), plan.activity, plan.sac);
  } catch (e) {
    problem('plan', 'the detour points of the saved route\'s profile not read – all of them compared', e);
    return engine.anchors;
  }
}
async function sameAnchors(shared: SharedPlan) {
  return (shared.anchors ?? '') === await engine.call('anchorsCounting', enc(shared.points), state.activity, state.sac);
}

/** The current plan in the app's format (for the QR code, the link and the address bar). */
function sharedPlan(): SharedPlan {
  const names: Record<string, string> = {};
  state.meta.forEach((m, i) => { if (m.name) names[String(i)] = m.name; });
  return { points: state.points, activity: state.activity, sac: state.sac,
    pinned: state.meta.flatMap((m, i) => (m.pinned ? [i] : [])), names, title: state.title, tour: state.tour, anchors: engine.anchors, trails: codeTrails, live: true };
}

/** Keeps the plan in the address bar (#p=…): a reload or a bookmark brings it back; nothing goes to a server. */
/**
 * More points than a plan holds, or a code too long to open again (many hotels with long links – PlanCode.tooLong): the
 * fact line (the app's plan_too_many_points / plan_too_long) and true – the caller saves, shares or keeps nothing (never
 * the first points alone, Chriss 2026-12-08; never a cut code).
 */
async function overPlanLimit(): Promise<boolean> {
  if (!planMax) planMax = Number(await engine.call('planMaxPoints').catch(() => '')) || 1000;
  if (state.points.length > planMax) {
    status(tp('plan_too_many_points', state.points.length - planMax, planMax, state.points.length - planMax), 'error');
    return true;
  }
  // expected: an engine that fails here fails the caller's own encode next, and that is reported there
  if (await engine.encode({ ...sharedPlan(), derived: true }).catch(() => null) !== '') return false;
  status(t('plan_too_long'), 'error');
  return true;
}
async function rememberInAddress() {
  if (!linkChecked) return;
  const page = location.href.split('#')[0];
  if (!state.points.length) { if (location.hash) history.replaceState(null, '', page); storeDraft(''); return; }
  const asked = location.href;
  if (!(await ready)) return;
  if (await overPlanLimit()) return; // no code for it: the address keeps the last plan that had one
  const code = await engine.encode(sharedPlan());
  // the address changed while the engine encoded (a plan link opened, the hash typed): that newer address wins – writing
  // the old plan over it would make its hashchange see "our own address update" and drop the link (CI 2026-11-06)
  if (location.href !== asked) return;
  history.replaceState(null, '', page + '#p=' + code);
  storeDraft(code);
}

// ---- the open route per folder (A-017 point 1): kept with its folder, back when the folder opens again ----
let draftsOn = false; // only once the sync knows the open folder (and the page restored the saved route's state)
let draftsDone: () => void = () => {};
/** The reloaded page knows again which saved route it shows (the header's Save waits for it – never a duplicate). */
const draftsRestored = new Promise<void>((r) => { draftsDone = () => { document.body.dataset.draft = 'done'; r(); }; }); // the tests: the plan from before is back (or there was none)
/** The open plan as the folder's draft keeps it. */
const openPlan = (code: string): Draft => ({ code, savedId: state.savedId, savedTitle: state.savedTitle, savedCode: state.savedCode, savedFolder: state.savedFolder,
  storedCode: state.storedCode, linkCode: state.linkCode, track: gpxImport.kept });
/** The GPX track under the draft's plan comes back with it (Chriss 2026-12-09: it stays until ✕ or another plan) – before the draft is written again. */
async function trackOfDraft(d: Draft) {
  const id = d.track === undefined ? d.savedId : d.track; // a draft from before: the track kept with its saved plan
  if (id) await trackBack(id, false);
}
/** The track kept as [id] under the open plan, compared with its route when that is there already. */
async function trackBack(id: string, fit = true) {
  await gpxImport.reopen(id, fit);
  if (state.plan) trackUnderPlan(state.plan);
}
function storeDraft(code: string) {
  if (!draftsOn || !syncRef || !tab.active()) return; // a tab that handed over writes nothing (onetab.ts)
  syncRef.setDraft(openPlan(code))
    .catch((e) => console.warn('[Problems] WARN sync: the open route was not kept for its folder', e));
}
/** Another tab takes over (onetab.ts): the open plan as it is now – unsaved changes too – into the folder's draft, awaited. */
async function flushDraft() {
  if (!draftsOn || !syncRef) return; // the draft was never restored here: this tab changed nothing to keep
  const code = state.points.length && !(await overPlanLimit()) ? await engine.encode(sharedPlan()) : '';
  if (state.points.length && !code) return; // no code for it: the draft keeps the last plan that had one
  await syncRef.setDraft(openPlan(code));
}
/**
 * The page opened with a plan in its address (a shared link, a QR code): the folder's open plan from before – handed over
 * by another tab, or left in the draft when the last tab was closed – is not shown here. Unsaved, it goes under Zuletzt
 * (never lost), as when a link replaces the plan in one tab; the link's plan then takes the draft. A reload of the own
 * address finds the same plan there and keeps nothing.
 */
async function keepHandedOver() {
  const link = /[#&?]p=([^&#]+)/.exec(location.href)?.[1];
  if (!link) return; // no link: restoreDraft opens the handed-over plan itself
  try {
    const d = await sync.draft();
    if (!d?.code || d.code === link || d.code === d.savedCode) return; // nothing, the same plan, or saved as it is
    // the plan from before is this link's plan as it came – only snapped onto its route, never changed: nothing to keep
    if (d.linkCode && d.linkCode === link) return;
    const handed = await engine.parse('p=' + d.code);
    if (!handed || handed.points.length < 2) return;
    await slicesReady();
    keepPlan({ code: d.code, title: handed.title ?? '', points: enc(handed.points) });
  } catch (e) { problem('tabs', 'the plan of the other tab could not be put under Zuletzt – it stays in the other tab\'s draft', e, 'error'); }
  finally { document.body.dataset.handed = 'done'; } // the tests: the plan from before is kept or left
}
/** The open route's swap to another folder ([openDraft]) under way – a Save waits for it (it changes which plan is open). */
let folderSwitch: Promise<void> = Promise.resolve();
/** Another folder opened (pairing, unpairing, the phone ended it): its own open route comes back, or an empty map. */
async function openDraft(folder: string) {
  draftsOn = false;
  const d = await sync.draft(folder);
  const shared = d?.code ? await engine.parse('p=' + d.code) : null;
  forgetSaved();
  // which saved route it is goes in before the plan loads (as plansHost.open does): loading routes it, which takes
  // seconds, and a Save meanwhile – the pairing's OK saves the open plan – saw "never saved" and asked for a name
  // again (sync-smoke scenario 1, CI 2026-11-13)
  if (shared && d) { state.savedId = d.savedId; state.savedTitle = d.savedTitle; state.savedCode = d.savedCode; state.savedFolder = d.savedFolder ?? null; state.storedCode = d.storedCode ?? null; }
  if (shared && d) { await loadShared(shared); state.linkCode = d.linkCode ?? null; await trackOfDraft(d); }
  else if (state.points.length) { state.title = null; await commit([], []); }
  draftsOn = true;
  render();
  rememberInAddress();
}
/**
 * At start. After a reload the address holds the route; its saved state (which saved route, which folder) comes from
 * the draft. Opened without a route in the address (bookmark, typed address, a tab the browser discarded) and nothing
 * on the map: the open route of this folder comes back, saved or not – like the app's "Plan restored at app start"
 * (review 2026-11-01, web H3: an unsaved route must not be lost).
 */
async function restoreDraft() {
  if (!(await syncReady)) return;
  const d = await sync.draft();
  const link = () => /[#&?]p=/.test(location.href);
  if (d?.code && !state.points.length) {
    const shared = link() ? null : await engine.parse('p=' + d.code);
    // a link opened while the plan from before was on its way back: the link's plan is shown, the other one goes under Zuletzt
    if (link() && !state.points.length) await keepHandedOver();
    else if (shared && shared.points.length && !state.points.length) {
      await loadShared(shared);
      state.savedId = d.savedId; state.savedTitle = d.savedTitle; state.savedCode = d.savedCode; state.savedFolder = d.savedFolder ?? null; state.storedCode = d.storedCode ?? null;
      state.linkCode = d.linkCode ?? null;
      await trackOfDraft(d);
      render();
    }
  } else if (d?.code && state.points.length && d.code === await engine.encode(sharedPlan())) {
    state.savedId = d.savedId; state.savedTitle = d.savedTitle; state.savedCode = d.savedCode; state.savedFolder = d.savedFolder ?? null; state.storedCode = d.storedCode ?? null;
    await trackOfDraft(d);
    render();
  }
  draftsOn = true;
  draftsDone();
  if (state.points.length) rememberInAddress(); // the route back in the address (a reload keeps it) and in the draft
}

// ---- planning ----
/** Planning or not – also for the page's tests (body[data-planning]); off takes the wait box away. */
function setPlanning(on: boolean, routed = false) {
  state.planning = on;
  document.body.dataset.planning = on ? '1' : '';
  // a run is a wait: the pill after 0.4 s, the box from 5 s (the faces, through the wait window's plan – loadoverlay.ts);
  // the run bar under the tool row and the faded route are gone (Chriss 2026-11-29, one sign)
  if (!on) { linkOpened(); overlay.finish('route'); overlay.plan(null, undefined, routed); } // [routed]: only a route that came ends the wait at 100 %
}
function mapMiddle() {
  const st = $('stage').getBoundingClientRect(), sh = $('sheet').getBoundingClientRect(), bar = $('topbar').getBoundingClientRect();
  if (phoneWidth()) return { x: st.left + st.width / 2, y: (bar.bottom + Math.min(sh.top, st.bottom)) / 2 };
  const left = Math.max(st.left, sh.right);
  return { x: (left + st.right) / 2, y: (bar.bottom + st.bottom) / 2 };
}
/**
 * Cancel of the wait (the app's cancelRouting → cancelRun(NotRouted.STOPPED)): the running plan is dropped (a long one
 * stops for real – client.ts dropPlans starts a fresh worker), then the app's PlanStatus.onCancel: undo the edit, put
 * the activity back, or keep the points with "Route not calculated – calculation stopped." + Calculate.
 */
async function cancelRouting() {
  if (!state.planning) return;
  problem('routing', 'route calculation cancelled by the user');
  setNotRouted(t('plan_not_routed_stopped'), t('plan_calculate'));
  engine.stopLoads(); // the loading stops too (owner 2026-11-27 „Laden stoppt auch“) – parts already stored stay
  await cancelLongRoute();
}
/** The points the shown plan was routed for (enc) – My routes keeps its numbers only for exactly these. */
let planFor = '';
/** The profile (activity, T level, pace, trails – profileKey) the shown plan was routed with. */
let planProfile = '';
/**
 * My routes' length and climb (planstats.ts, owner 2026-11-06): kept for [code] when the shown plan is routed for the
 * points shown now and is a real route (no straight pieces, no gaps, routing data there) – never a stale plan's numbers.
 */
function keepPlanStats(code: string) {
  const p = state.plan;
  if (!p || state.planning || p.error || p.failed || p.notice || p.gaps.gaps.length || planFor !== enc(state.points)) return;
  if (p.legs.some((l) => l.straight)) return;
  // a trip: the sums of its shown days, as its head and „Gesamt“ (PlannedNumbers.trip) – when its days are worked out
  const trip = multiDay?.tripNumbers() ?? null;
  keepStats(planKey(code), { m: p.distanceM, up: trip?.upM ?? p.ascentM, down: p.descentM, s: p.timeS, ...(trip ? { st: trip.timeS } : {}), lv: p.level, ln: 1 });
  keepShape(planKey(code), p.legs.map((l) => l.points.map(([la, lo]) => [la, lo] as [number, number])));
}
/**
 * Meine Touren's quiet line for a saved plan this browser never routed (a plan from the phone – Chriss 2026-12-13: its
 * row had neither picture nor numbers until it was opened once): routed in the background on routing data already in
 * this page, nothing downloaded (WebApi.planIdle), and its numbers and line kept as [keepPlanStats] keeps them – only a
 * real route (no straight piece, no gap, no notice). A plan with another marked-trails level than the engine's now
 * stays as it is (switching it would throw the open plan's legs away). A multi-day tour gets its length and climb, not
 * a time: its time is the sum of its days, worked out when it is opened. 'kept'; 'later' = its routing data is not here
 * (or another level) – tried again at the next opening of the list; 'never' = no real route from it on this page.
 */
async function quietLine(code: string): Promise<'kept' | 'later' | 'never'> {
  if (!(await ready)) return 'later';
  const shared = await engine.parse('p=' + code).catch(() => null);
  if (!shared || shared.points.length < 2) return 'never';
  const own = shared.trails != null && isRouting(shared.trails) ? shared.trails : deviceTrails;
  if (own !== trails) return 'later';
  const r = await engine.planIdle(shared.points, shared.activity, shared.sac, shared.pinned, shared.anchors ?? '');
  const p = r.ok ? (r.plan as (PlanResult & { missing?: boolean; slow?: number }) | undefined) : undefined;
  if (!p || p.missing) return 'later'; // dropped by the user's own plan, or the data is not here
  if (p.slow || p.failed || p.error || p.notice || p.gaps?.gaps.length || !p.legs?.length || p.legs.some((l) => l.straight)) return 'never';
  const tour = !!shared.tour;
  // numbers kept with the router's metres: only the length is put right, a trip's time and climb stay the sums of its days
  const old = statsOf(planKey(code));
  keepStats(planKey(code), old ? { ...old, m: p.distanceM, ln: 1 }
    : { m: p.distanceM, up: p.ascentM, down: p.descentM, ...(tour ? {} : { s: p.timeS }), lv: p.level, ln: 1 });
  keepShape(planKey(code), p.legs.map((l) => l.points.map(([la, lo]) => [la, lo] as [number, number])));
  return 'kept';
}
/**
 * Meine Touren's quiet line for a recorded track this browser never opened (Chriss 2026-12-13): a track brings its line
 * along, so its row gets line and numbers from the track itself – nothing routed, nothing downloaded, the very numbers of
 * the opened track. The map picture loads the map there, so a track outside the data in this page keeps the drawn line
 * ([lineOnly]) until it is opened, or the page has the data at a later opening of the list.
 */
async function quietTrack(p: SavedPlan): Promise<'kept' | 'later' | 'never'> {
  if (!(await ready)) return 'later';
  const tr = await sync.trackLine(p);
  if (!tr) return 'never';
  const k = trackKey(p.id);
  if (!tr.here && lineOnly(k)) return 'later'; // its row has the line already
  keepStats(k, { m: tr.m, up: tr.up, down: tr.down, s: tr.s });
  keepShape(k, tr.segments, !tr.here);
  return 'kept';
}
/** The plan before the point edit that is being planned now (the long-route question's "Far from your route"). */
let editBefore: Before | null = null;
/**
 * The newest [changed] run: an older run still waiting (its points drawn, the history, the long-route rule) stops when
 * a newer one started – it would plan the points as they are now, which may be fewer than two (a folder switch or Clear
 * while it waited: the engine's Planner throws „Failed requirement.“, sync-smoke 2026-11-17) or are planned by the newer
 * run anyway.
 */
let changeRun = 0;
async function changed() {
  const run = ++changeRun, stale = () => run !== changeRun;
  // a plan still running for the points before is dropped: the one worker must not hold the next calls behind it
  // (a long plan routes for minutes – client.ts dropPlans stops it, the app's cancelRun)
  engine.dropPlans();
  // the dropped run's late answer is ignored from now on (planRun), not only once the next run starts: it must never end
  // the newer run in the engine (review 2026-11-20)
  state.latest++;
  const before = editBefore; editBefore = null; dropSlow(); // a new edit answers the time-limit question
  placeCard.planChanged(); // the pin card's "+ Zur Route" / "Hierhin" follows the plan
  await drawPoints();
  if (stale()) return;
  const few = state.points.length < 2;
  // fewer than two points (Clear route, a point deleted): no route – shown at once; a plan still running in the engine
  // was dropped above (state.latest ignores its answer, as the app cancels it).
  if (few) { state.latest++; state.plan = null; setPlanning(false); planGaps.clear(); status(''); trackUnderPlan(null); }
  // T1 with a single point too (the app's CellTriggers.pointSet, owner 2026-12-09): the start's area is asked at once
  if (few) newPointsAsked();
  // Share (icon next to ⋯): always there (owner 2026-10-30), greyed until a start and a destination are set
  const sh = $<HTMLButtonElement>('share'), two = state.points.length >= 2, shw = two ? t('web_share') : t('web_share_needs_two');
  sh.disabled = !two; sh.title = shw; sh.setAttribute('aria-label', shw);
  rememberInAddress();
  state.notRouted = false;
  if (few) render();
  const h = JSON.parse(await engine.call('historyState'));
  if (stale()) return;
  state.canUndo = h.canUndo; state.canRedo = h.canRedo;
  if (few) {
    // the run in the engine learns there is nothing to route (RouteRun leaves Routing) – never left „routing“ there
    void runHead(engine, state.points, state.activity, state.sac, !!state.tour, sharedPlan().pinned, namesText());
    render(); return;
  }
  planGaps.clear(); // the last plan's gaps belong to other points
  // the app's run head (PlanRecalcState.begin + RouteRun, in the engine): route now, or the long-route question first –
  // nothing is routed or downloaded until it is answered; a multi-day tour is never asked (owner 2026-11-18)
  const multiDay = !!state.tour;
  let head = await runHead(engine, state.points, state.activity, state.sac, multiDay, sharedPlan().pinned, namesText());
  if (stale()) return;
  if (head.what === 'ASK') {
    heldWait?.end(); // the question goes first; the answer's run is a wait of its own
    const answer = await longRouteOk(engine, head, state.points, state.activity, before, stale, state.meta.map((m) => m?.name));
    if (stale()) return;
    // like the app's long-leg answer: „Abbrechen“ of a new far point (Chriss 2026-12-24) and „OK“ to a leg beyond the
    // browser's memory take the change back (the point is not set) and the map goes back to the plan
    if (answer === 'cancel') { await cancelLongRoute('LONG'); backToPlanCamera('very long plan cancelled'); return; }
    if (answer !== 'plan') { await startFresh(answer.fresh); return; }
    head = await runHead(engine, state.points, state.activity, state.sac, multiDay, sharedPlan().pinned, namesText()); // „Warten“: not asked again
    if (stale()) return;
  }
  waitEstimate(head.what === 'ROUTE' ? head.estimateS ?? -1 : -1); // the wait's „läuft seit 0:42 · etwa 1–2 min“ (the app's RouteEstimate)
  await planRun(routeHead(head));
}

/**
 * The run a head gives (its generation in the engine's RouteRun and its time-limit periods). Two or more points are always
 * routed: a head that does not say so (an engine that could not answer) routes with one period – never left waiting.
 */
function routeHead(head: Head, rounds = 1): { gen: number; rounds: number } {
  if (head.what === 'ROUTE') return head;
  problem('routing', `the run head said ${head.what} for ${state.points.length} points – routed anyway`);
  return { gen: -1, rounds };
}

/**
 * The time limit was reached (owner 2026-11-03, onpath.private#21 B, the app's slowPlanMessage / answerSlowPlan –
 * routing/SlowPlan): "Die Route ist lang, die Berechnung dauert. Weiter warten?" – Abbrechen · Weiter warten. A FRAGE,
 * it stays until answered; the points and the last line stay. Weiter warten = the run again with one more period (the
 * routed pieces come from the engine's cache), Abbrechen = like Cancel of the wait (PlanStatus.onCancel).
 */
let slowGone: (() => void) | null = null;
/** The question goes unanswered: a new edit or a new run answers it. */
const dropSlow = () => { slowGone?.(); slowGone = null; };
function askSlowPlan(rounds: number) {
  dropSlow();
  slowGone = slowQuestion((wait) => { slowGone = null; void slowAnswer(wait, rounds); });
}
async function slowAnswer(wait: boolean, rounds: number) {
  if (!wait) {
    problem('routing', `slow plan: cancel after ${rounds} period(s)`);
    engine.call('runSlowAnswer', false).catch((e) => problem('routing', 'the slow plan\'s answer not told to the engine', e));
    setNotRouted(t('plan_not_routed_stopped'), t('plan_calculate')); cancelLongRoute();
    return;
  }
  problem('routing', `slow plan: keep waiting after ${rounds} period(s)`);
  // the app's answerSlowPlan (RouteRun.SlowAnswer): the run again with one more period – the head knows how many
  const run = changeRun; // an edit meanwhile starts its own run: this one is not routed then
  try { await engine.call('runSlowAnswer', true); } catch (e) { problem('routing', 'the slow plan\'s answer not told to the engine', e); }
  const head = await runHead(engine, state.points, state.activity, state.sac, !!state.tour, sharedPlan().pinned, namesText());
  // never fewer periods than this answer asked for: an engine that missed the time limit (no end told, a run of an
  // earlier chain) would give one period again – „Weiter warten?“ at the same limit for ever (review 2026-11-20)
  const rr = routeHead(head, rounds + 1);
  if (run === changeRun) planRun({ ...rr, rounds: Math.max(rr.rounds, rounds + 1) });
}
(window as unknown as { __askSlowPlan: typeof askSlowPlan }).__askSlowPlan = askSlowPlan; // for the browser tests

/**
 * One plan run of the current points: the run [gen] of the engine's RouteRun (-1 = none) with [rounds] time-limit periods
 * (1, more after "Weiter warten"); its end is told back (runEnd: Idle again, or "Weiter warten?" open).
 */
async function planRun({ gen, rounds }: { gen: number; rounds: number }) {
  dropSlow();
  // a plan needs two points (the engine's Planner requires them): fewer is no route, never a request
  if (state.points.length < 2) {
    problem('plan', `plan run for ${state.points.length} point(s) – nothing to plan`);
    // the run [gen] ends here: the engine's RouteRun must not stay in Routing with nothing running
    if (gen >= 0) engine.call('runEnd', gen, 'failed', rounds, '').catch((e) => problem('routing', 'the run\'s end not told to the engine', e));
    return;
  }
  const id = ++state.latest;
  setPlanning(true);
  render();
  newPointsAsked();
  // the wait (owner 2026-11-02: "man guckt auf den Bildschirm und nichts passiert"; 2026-11-19 „Route berechnet ist auch
  // A“): the wait window (loadoverlay.ts) – after about a second for a route alone, at once with the map of a new place
  // (its routing data here): the routing data's bytes, then its legs and „prüfen“ as steps of ONE bar, and Cancel (the
  // app's cancelRouting); a fast route shows nothing (no flash)
  let run: PlanIn = { done: 0, total: 0, checking: false, join: null, names: namesText(), points: state.points.length, known: false };
  overlay.plan(run, () => { cancelRouting(); }, false, heldWait?.since);
  heldWait?.end(); // the run's own sign stands now, on the same clock
  const routedProfile = profileKey(); // the profile this run routes with (multiday.ts: a plan of the old profile is not the new route)
  const routed = state.points, routedNames = namesText(); // the run's named stops: the engine's chain keeps them in place as the plan does (runEnd)
  const r = await engine.plan(routed, state.activity, state.sac, sharedPlan().pinned, (pr) => {
    if (id !== state.latest) return;
    run = { ...run, known: true };
    if (pr.phase === 'download') {
      // the routing data: bytes received of the bytes needed (sizes from the files' index – worker.ts ensureParts)
      overlay.remove('link');
      overlay.job('route', pr.done, pr.bytes, 'routing');
      run = { ...run, join: 0 };
    } else {
      overlay.finish('route');
      // 'route': the data is written into the engine's files (the join step) until the router reports its first leg
      if (pr.phase === 'route') run = { ...run, join: run.join != null ? 0.5 : null };
      if (pr.phase === 'legs') run = { ...run, join: null, done: pr.done ?? 0, total: pr.total ?? 0, checking: (pr.total ?? 0) > 0 && (pr.done ?? 0) >= (pr.total ?? 0) };
    }
    if (id === state.latest && state.planning) overlay.plan(run);
  }, routedNames, rounds);
  if (id !== state.latest) return; // a newer request supersedes this one (or Cancel dropped it)
  if (gen >= 0) engine.call('runEnd', gen, r.ok && r.plan?.slow ? 'slow' : r.ok && r.plan && !r.plan.failed ? 'ok' : 'failed', r.plan?.slow ?? rounds, routedNames)
    .catch((e) => problem('routing', 'the run\'s end not told to the engine', e));
  setPlanning(false, r.ok && !!r.plan && !r.plan.failed && !r.plan.slow);
  void costKeep(); // what the legs taught about this browser's speed (RouteCost)
  if (r.ok && r.plan?.slow) { askSlowPlan(r.plan.slow); render(); return; }
  if (!r.ok && r.memory) {
    // Chromium: the routing data needs more than this browser's JS heap (heapfit.ts) – refused before its download with
    // the app's „Zu lange Route für die Berechnung“ / only OK, which takes the point back like a leg beyond the limit
    // (out of memory would take the whole tab down – never started)
    problem('routing', `plan refused: its routing data does not fit this browser's memory – ${routed.length} points ${enc(routed)}`, undefined, 'warn');
    await refuseTooLong({ title: t('nav_too_long_title'), text: t('nav_too_long_text'), cancel: t('common_ok') });
    if (id !== state.latest) return;
    await cancelLongRoute('LONG');
    backToPlanCamera('too much routing data');
    return;
  }
  if (!r.ok && !r.cancelled) {
    // the worker crashed (out of memory in Firefox) or gave no answer: a fresh worker runs already (client.ts failAll) –
    // the plan stays, the legs finished before stay routed, only the rest is dashed (owner 2026-11-29 12:52, „so he can go
    // on with a stop from there“), with the not-routed line and „Berechnen“
    problem('routing', 'plan request failed – the worker stopped', `${r.error} – ${routed.length} points ${enc(routed)}, ${state.activity} T${state.sac}, rounds ${rounds}`, 'error');
    setNotRouted(t('plan_not_routed_stopped'), t('plan_calculate'));
    state.notRouted = true; state.plan = null;
    status(t('web_plan_failed'), 'error'); render();
    const kept = engine.takeKeptGiven() ? await keptPlan(routed) : null;
    if (kept && id === state.latest && state.notRouted) {
      state.plan = kept; planFor = enc(routed); planProfile = routedProfile; planGaps.clear(); render();
    }
    return;
  }
  if (!r.ok || !r.plan || r.plan.failed) {
    // with what was asked (points, activity, rounds): the next failure tells which plan it was
    problem('routing', 'plan request failed', `${r.error ?? r.plan?.detail} – ${routed.length} points ${enc(routed)}, ${state.activity} T${state.sac}, rounds ${rounds}`, 'error'); // plain words for the user, the detail for the diagnostics
    status(t('web_plan_failed'), 'error'); render(); return;
  }
  state.plan = r.plan;
  // routing data not downloaded (offline a moment, server busy): straight line + the grey line; tried again by itself
  if (r.plan.notice === 'NOT_YET') setTimeout(retryMissingData, 20_000);
  // legs not worked out (an engine failure – never a „no route“): once more by itself as soon as the planner is free, then
  // only with „Erneut versuchen“ (the shared NotRoutedRetry decided „again“ / „ask“, captain 2026-12-04)
  // the one silent try (NotRoutedRetry „again“, owner 2026-12-05 09:36: „Entweder es hat geklappt oder nicht“): routed again at
  // once – the sheet shows the plan being worked out, no red line, no numbers; only a second failure says it („ask“)
  if (r.plan.retry === 'again') {
    const at = enc(state.points) + '|' + state.activity + state.sac;
    setTimeout(() => { if (!state.planning && enc(state.points) + '|' + state.activity + state.sac === at) changed(); }, 0);
  }
  if (r.plan.moved) await adoptSnapped(routed, r.plan.points);
  planFor = enc(state.points); // the points this plan belongs to (keepPlanStats)
  planProfile = routedProfile;
  planGaps.set(r.plan.gaps); // points the route does not reach or skips (the app's PlanGaps, in PlanResult)
  if (fitNextRoute) {
    fitNextRoute = false;
    const asked = fitAskedAt, plan = state.plan;
    // the app's WholeRoute.SETTLE_MS (slices.ts; 500 until its instance is there): a moment for the map; not when the
    // user moved it meanwhile, asked to see a section (like a touch) or the plan moved on (MapViewSlice.fitFirstRoute)
    setTimeout(() => {
      const touched = lastMapTouch > asked || lastPieceAt > asked;
      if (fitsFirstRoute(touched, state.plan === plan)) fitRoute();
      else console.info(`[map] route fit left out: ${touched ? 'the map was touched' : 'another plan'}`);
    }, settleMs());
  }
  drawPoints(); // leg distances along the new route line (the engine now has this plan)
  engine.call('routingInfo').then((l) => { routingLine = l; }, (e) => problem('routing', 'routing fingerprint line not read', e));
  const s = r.stats!;
  if (DEBUG) status(s.bytesFetched ? t('web_planned_in_data', Math.round(s.routeMs), number(s.bytesFetched / 1e6, 1), Math.round(s.fetchMs))
    : t('web_planned_in', Math.round(s.routeMs)));
  else status('');
  render();
  areas?.wantLine(r.plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo] as LatLon))); // T4: the map areas along the route
  trackUnderPlan(r.plan); // a track under the plan: its parts away from this route
  // after the route is on the map: it never waits for this – but Save does (settledForSave)
  // a gap's line waits for the detour check of this route (the app's PlanRecalcSlice.reachDetours since a92dc187b): it may
  // become „Umweg … notwendig, ② erst ab …“ – the line comes once, never „② erst ab T2“ first and then the other
  if (r.plan.gaps.gaps.length && detourMayFollow(r.plan)) { gapLineHeld = id; render(); }
  settling = checkDetours(id).then(() => settleLine(id)).catch((e) => problem('routing', 'Settling the plan\'s line failed – saved as shown', e, 'warn'));
}

/**
 * The plan of [points] from the legs routed already – the rest straight dashed (WebApi.planKept): after Abbrechen or a
 * crashed run the finished legs stay (owner 2026-11-29 12:52). Null when no leg is routed (then only the points stay).
 */
async function keptPlan(points: LatLon[]): Promise<PlanResult | null> {
  try {
    const r = await engine.planKept(points, state.activity, state.sac, sharedPlan().pinned, namesText());
    if (!r.ok || !r.plan || r.plan.failed || !r.plan.legs?.some((l) => !l.straight)) return null;
    return r.plan;
  } catch (e) { problem('routing', 'the legs routed so far not shown – only the points stay', e); return null; }
}

/** The settling of the plan shown (checkDetours → settleLine) – Save waits for it (owner 2026-11-28 „saved = shown“). */
let settling: Promise<void> = Promise.resolve();

/**
 * Save / Save as / to the phone store the route shown only after its settling has ended (owner 2026-11-28, item
 * saved-equals-followed §3: „die Route, die ich im Planer sehe, wenn ich auf Speichern drücke, ist die, die ich auf dem Handy
 * bekomme“): while a stitched plan's legs are routed on their own the line can still change. The Save button shows its normal
 * waiting state (disabled, busy) – no new text. A newer run's settling is waited for too; a failed one never blocks (it resolves).
 */
async function settledForSave() {
  const b = $<HTMLButtonElement>('menuSavePlan');
  const wasDisabled = b.disabled;
  b.disabled = true; b.setAttribute('aria-busy', 'true');
  try {
    for (let p = settling; ; p = settling) {
      await p;
      if (p === settling && !state.planning) break; // nothing newer started meanwhile
      if (state.planning) await new Promise((r) => setTimeout(r, 100)); // a run on its way ends with its own settling
    }
  } finally {
    b.removeAttribute('aria-busy'); b.disabled = wasDisabled;
  }
}

/**
 * The idle settling (detour-stitch.md, the app's PlanRecalcSlice.routeTaken): a plan with detour points has its legs routed on
 * their own so every device ends on the same line; then the line is shown again, quietly – no fit, no sheet, no notice, no undo step.
 * The engine does it one leg a call (WebApi.settleStep, like the detour check's detourAt) after the taken run, so Save, a menu or a
 * search waits one leg at most and the legs routed so far are kept; it gives way to a hold as the detour check does. An edit, Undo
 * or a new run replaces the worker still in it (client.ts endsSettle), and the plan is not touched. Only for the plan still shown.
 * A step stopped while the plan stayed (a fresh worker for another reason) is quiet and asked again – a fresh worker has no taken
 * run to settle, so it ends there and the next run settles. body[data-settle] = "<plan>:running|done|shown" (the tests).
 */
async function settleLine(id: number) {
  const points = enc(state.points);
  // a multi-day tour settles too: the app's PlanRecalcSlice.tourRuns skips only a tour that runs (touring, recording,
  // navigating) – the planner has none, its multi-day tour is a plan
  const same = () => id === state.latest && !state.planning && enc(state.points) === points;
  if (!same() || !engine.anchors) return; // no detour points: nothing to settle (the page's copy of the engine's)
  document.body.dataset.settle = `${id}:running`;
  try {
    for (;;) {
      await holdsOver(); // a hold measures first (the one worker): the settling goes on after it
      if (!same()) return;
      const text = await engine.call('settleStep', namesText());
      if (!same()) return; // an edit is on its way: its run settles anew
      if (text === 'more') continue;
      if (text === 'null') { document.body.dataset.settle = `${id}:done`; return; }
      const plan = JSON.parse(text);
      if (plan.cancelled) { console.info('[settle] a step was stopped with the plan as it is – asked again'); continue; }
      state.plan = plan;
      planGaps.set(state.plan!.gaps);
      document.body.dataset.settle = `${id}:shown`;
      render();
      return;
    }
  } catch (e) {
    // the engine itself did not answer (a crashed or hanging worker): the line stays as it is
    if (same()) problem('routing', 'Settling the plan\'s line failed – the line stays as it is', e, 'warn');
  }
}

/**
 * The detour hint (the app's PlanDetourCheck, owner 2026-11-21 / 2026-11-24 his words): after the route is shown, the engine
 * looks whether the hike's T level sends a plan point on a long detour – "② macht 4,2 km Umweg", or with a point only a harder
 * level reaches "Umweg 17,4 km notwendig, ② erst ab Wandern T2 erreichbar". In small steps of one router request each
 * (WebApi.detourStart / detourAt): the check stops when its plan is no longer the one shown, and an edit replaces a worker
 * still in a step (client.ts dropPlans – the app's detourCheck.stop()). A hold's measure pauses it; when the hold is over the
 * check starts again with a fresh budget (the app's holdMeasures → takePaused → checkDetours). Never beside a multi-day tour
 * (the app's multi-day overview) or a failed leg; a failed check gives no hint. The route stays. body[data-detour] =
 * "<plan>:done" when this plan's check is over (the tests).
 */
async function checkDetours(id: number) {
  const plan = state.plan;
  document.body.dataset.detour = `${id}:running`;
  const points = enc(state.points);
  const same = () => id === state.latest && state.plan === plan && !state.planning && enc(state.points) === points && !state.tour;
  try {
    if (!plan || plan.error || plan.failed || plan.notice || state.tour || state.activity !== 'HIKE') return;
    for (;;) {
      await holdsOver();
      if (!same()) return;
      const gen = holdGen;
      const idx = JSON.parse(await engine.call('detourStart')) as number[];
      let paused = false;
      for (const i of idx) {
        for (;;) {
          if (!same()) return;
          if (holdGen !== gen || holdsMeasuring) { paused = true; break; }
          if (await engine.call('detourAt', i) !== 'more') break;
        }
        if (paused) break;
      }
      if (paused) continue; // a hold measured meanwhile: the check again, from the start
      if (!same() || !idx.length) return;
      const g = JSON.parse(await engine.call('detourGaps', namesText()));
      if (g && same()) { planGaps.update(g); render(); }
      return;
    }
  } catch (e) {
    // a step of a dropped plan answers {cancelled} (a fresh worker): nothing to report – a newer plan is on its way
    if (same()) problem('routing', 'Detour check failed; the plan shows no detour hint', e);
  } finally {
    document.body.dataset.detour = `${id}:done`;
    if (gapLineHeld === id) { gapLineHeld = null; render(); }
  }
}
/** The plan whose gap line waits for its detour check (null = none): render shows no gap line meanwhile. */
let gapLineHeld: number | null = null;
/** [checkDetours] will look at this plan (its own first conditions). */
const detourMayFollow = (plan: NonNullable<typeof state.plan>) => !plan.error && !plan.failed && !plan.notice && !state.tour && state.activity === 'HIKE';

/** Holds measuring now (the app's holdMeasuring) and how many began: the detour check gives way to them. */
let holdsMeasuring = 0, holdGen = 0;
const holdWaiters: (() => void)[] = [];
async function holdsOver() { while (holdsMeasuring) await new Promise<void>((r) => holdWaiters.push(r)); }

/** The last plan lacked routing data (download failed): plan the same points once more – back online or after a moment. */
let dataRetryFor = '';
function retryMissingData() {
  if (state.plan?.notice !== 'NOT_YET' || state.planning || state.points.length < 2) return;
  const k = enc(state.points) + '|' + state.activity + state.sac;
  if (dataRetryFor === k) return; // once per plan; an edit or "online" tries again
  dataRetryFor = k;
  changed();
}
addEventListener('online', () => { dataRetryFor = ''; retryMissingData(); });

/**
 * The plan's snapped points (the app's PlanResult / snapToRoute – owner: no off-road guidance): free points moved onto
 * the way the router used replace the clicked ones in place – no undo step, no new plan (the route belongs to them);
 * names and pins stay by index, the undo snapshots get the same values (PlanHistory.replacePoints), a saved plan stays
 * saved (its baseline moves along, the app's setSaved).
 */
async function adoptSnapped(routed: LatLon[], snapped: LatLon[]) {
  if (snapped.length !== routed.length || state.points !== routed) return;
  const wasSaved = await samePointsAsSaved();
  const savedTrails = wasSaved && state.savedCode != null ? (await savedPoints(state.savedCode).plan)?.trails ?? null : null;
  // asked again after the engine answered: an edit queued behind this plan (a second quick click) may have set newer
  // points meanwhile – the old snapped list over them would drop that point (robust-smoke, CI 2026-11-03 / 11-05)
  if (state.points !== routed) return;
  state.points = snapped.map(([la, lo]) => [la, lo] as LatLon);
  state.points.forEach((p, i) => known.set(key(p), state.meta[i]));
  if (linkTitle && linkTitle.at === enc(routed)) linkTitle = { ...linkTitle, at: enc(state.points) };
  await engine.call('historySnap', enc(routed), enc(state.points));
  if (wasSaved) state.savedCode = await engine.encode({ ...sharedPlan(), trails: savedTrails }); // a level changed here is not saved yet
  rememberInAddress();
}

/**
 * "Start a new route here" (Far from your route): only the new point stays – one undo step with the edit that set it,
 * so ↶ brings the old route back (like Clear route, nothing more is said).
 */
async function startFresh(p: LatLon) {
  const m = state.meta[state.points.findIndex((q) => key(q) === key(p))] ?? { pinned: false };
  state.latest++; state.plan = null; setPlanning(false);
  state.title = null; forgetSaved();
  state.tour = null; // one point left: no tour
  setPoints([p], [m]);
  await changed();
}

/** Clear route (⋯ and the Points head; the app's RouteRules.canClear: from one point): no question – ↶ brings it back. */
function clearRoute() { closeMenus(); nextTour = null; if (!state.points.length) { state.title = null; forgetSaved(); } commit([], []); } // commit cuts the link (SavedLink)

/**
 * A plan the map does not show (owner 2026-10-30: a point left in Meran, the map in Hilden): when no point and no piece
 * of the route is in view and the nearest point is more than [OFF_MAP_M] away, the sheet says so with Show (= the
 * toolbar's "Show whole route", also for a single point).
 */
const OFF_MAP_M = 25_000;
function renderOffMap() {
  const el = $('offmap');
  let off = false;
  if (state.points.length) {
    const v = map.getBounds(), c = map.getCenter();
    const inView = (la: number, lo: number) => v.contains([lo, la]);
    const line = state.plan?.legs.flatMap((l) => l.points) ?? [];
    const near = Math.min(...state.points.map(([la, lo]) => c.distanceTo(new maplibregl.LngLat(lo, la))));
    off = near > OFF_MAP_M && !state.points.some(([la, lo]) => inView(la, lo)) && !line.some(([la, lo]) => inView(la, lo));
  }
  if (off === !el.hidden) return;
  el.hidden = !off;
  el.innerHTML = '';
  if (!off) return;
  const b = document.createElement('button');
  b.className = 'textbtn'; b.id = 'showPlan'; b.textContent = t('common_show');
  b.onclick = fitRoute;
  el.append(t('web_route_off_map'), ' · ', b);
}
map.on('moveend', renderOffMap);

/** T1: the map area of each point newly set (more than 3 new at once = a loaded plan → only T4, like the app). */
const askedPoints = new Set<string>();
function newPointsAsked() {
  const fresh = state.points.filter((p) => !askedPoints.has(key(p)));
  fresh.forEach((p) => askedPoints.add(key(p)));
  if (fresh.length <= 3) for (const p of fresh) areas?.wantPoint(p[0], p[1], 'planned');
}

/** What started this run (the app's PlanStatus.Cause): Cancel of the long-route question takes back only that. */
let runCause = 'other';
let nextCause: string | null = null;
let activityBefore: { a: Activity; sac: number } | null = null;
/**
 * Cancel of "This route is very long" ([why] LONG) / of the wait (STOPPED): the app's PlanEditState.cancelRun in the engine (WebPlanChain)
 * decides for the run's cause – the change undone / redone (the engine's history took that step), the activity put back,
 * or the points kept.
 */
async function cancelLongRoute(why: 'STOPPED' | 'LONG' = 'STOPPED') {
  engine.dropPlans(); // the running plan stops for real (client.ts) – planCancel below must not wait behind it
  overlay.finish('link'); // a link's plan stopped: nothing more to wait for
  state.latest++; // from now on the stopped run's reports are ignored (planRun) – not only after the answer below
  // what the run was, read at the click: an edit queued meanwhile must not change which step is taken back
  const cause = runCause, before = cause === 'activity' ? activityBefore : null, clicked = enc(state.points);
  let restore: { a: Activity; sac: number } | null = null;
  try {
    // in edit order (as the user's own Undo): the take-back runs after every edit queued before the click, and the
    // history step and the shown plan are one queued step – an Undo or a click meanwhile can't interleave with it
    await queueEdit(async () => {
      if (enc(state.points) !== clicked) {
        // a newer edit replaced the stopped run's plan (its own run is already under way): nothing to take back
        console.info('[Problems] TRACE plan: Cancel of a run whose plan was changed meanwhile – the points stay');
        return null;
      }
      let what = 'KEEP_POINTS', points: string | null = null;
      try {
        ({ what, points } = JSON.parse(await engine.call('planCancel', cause, clicked, before?.a ?? '', before?.sac ?? 0, why) as string) as
          { what: string; points: string | null });
      } catch (e) { // the shared cancelRun failed: the points stay, planning stops anyway
        problem('routing', 'Cancel of a run: the take-back failed – the points stay', e);
      }
      state.latest++; state.plan = null; setPlanning(false);
      const taken = pinTaken?.plan === enc(state.points) ? pinTaken : null; pinTaken = null;
      if (what === 'UNDO' || what === 'REDO') {
        closeMenu(); // an open point menu holds an index of the plan before the step
        const r = stepTo(what === 'UNDO' ? 'undo' : 'redo', points ?? 'null');
        // TakenPin.back: the place is no point of the plan any more and no other pin is shown
        if (taken && !placeCard.hasPin() &&
          !state.points.some(([la, lo]) => Math.abs(la - taken.at[0]) < 1e-6 && Math.abs(lo - taken.at[1]) < 1e-6)) placeCard.showPin(taken.hit);
        return r;
      }
      if (what === 'RESTORE_ACTIVITY' && before) { restore = before; return null; }
      state.notRouted = true;
      render();
      // Abbrechen keeps what is done (owner 2026-11-29 12:52): the legs routed before the stop stay, the rest dashed –
      // only when the stopped run had finished a leg (nothing else is asked of the fresh worker, no download)
      if (why === 'STOPPED' && engine.takeKeptGiven()) {
        const at = state.latest, kept = await keptPlan(state.points);
        if (kept && at === state.latest && enc(state.points) === clicked && state.notRouted) {
          state.plan = kept; planFor = clicked; planGaps.clear(); render();
        }
      }
      return null;
    });
  } catch (e) { // never left calculating
    problem('routing', 'Cancel of a run failed', e, 'error');
    state.latest++; state.plan = null; setPlanning(false); state.notRouted = true; render();
  }
  const back = restore as { a: Activity; sac: number } | null;
  if (back) setActivity(back.a, back.sac, true); // outside the queue: it queues its own run
}

const routeReveal = new RouteReveal((legs) => (map.getSource('planned-route') as GeoJSONSource | undefined)?.setData(legs.length ? {
  type: 'FeatureCollection',
  features: legs.map((l) => ({ type: 'Feature', properties: { straight: l.straight, noWay: !!l.noWay }, geometry: { type: 'LineString', coordinates: l.pts } })), // straight here = drawn red dashed (a direct leg too)
} : empty()));
/** A fact with its unit lighter than its number (the app's instrument text). */
const fact = (s: string) => esc(s).replace(/ (km|m|h|min)$/, ' <small>$1</small>');
/** The sheet's texts follow the app's PlanStatus.noRouteLine ("Hold" → "Click"; the web does not record). */
function render() {
  const p = state.points.length >= 2 ? state.plan : null;
  // a new route draws itself in 0.5 s (routereveal.ts, the app's RouteReveal); the same route again is drawn as it is
  // a leg taken as the direct line (DirectLegs) is drawn like a straight one: red dashed, not checked (Chriss 2026-12-05)
  routeReveal.draw(p, p ? p.legs.map((l) => ({ straight: l.straight || !!l.direct, noWay: !!l.noWay, pts: l.points.map(([la, lo]) => [lo, la] as [number, number]) })) : []);
  (map.getSource('planned-ferry') as GeoJSONSource | undefined)?.setData({ type: 'FeatureCollection', features: (p?.ferries ?? []).map((l) => ({
    type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: l.map(([la, lo]) => [lo, la]) } })) });
  const head = document.querySelector<HTMLDivElement>('#summary .headline')!;
  const sub = document.querySelector<HTMLDivElement>('#summary .subline')!;
  const notice = $('notice');
  sub.classList.toggle('muted', !p);
  head.classList.toggle('facts', !!p);
  queueMicrotask(renderProps); // after the badge below is written
  if (!p) {
    const n = state.points.length;
    const waiting = linkOpening && n >= 2 && !state.notRouted;
    head.innerHTML = `<span class="title">${esc(waiting && state.title ? state.title : n === 0 ? t('plan_hint_first_point_question') : t('plan_plan_a_route'))}</span>`; // the app's empty-plan title (PlanPanel EmptyPlanTitle)
    // no hint on an empty plan or with one point (owner 2026-11-27, hint list 1); while a plan runs the wait is the pill,
    // then the box on the map – no wait line in the sheet (Chriss 2026-11-29: one sign; the link's title stays above)
    sub.textContent = n < 2 ? '' : state.notRouted ? notRoutedTexts.line : '';
    // one point: which one, also in the small step where the Points list is hidden (owner 2026-10-30)
    if (n === 1) sub.prepend(Object.assign(document.createElement('span'), { className: 'onepoint',
      textContent: t('web_one_point', state.meta[0]?.name || t('plan_point_start')) }));
    if (state.notRouted && n >= 2) {
      const b = document.createElement('button');
      b.className = 'textbtn'; b.id = 'planAnyway'; b.textContent = notRoutedTexts.button;
      // the app's PlanRunSlice.planAnyway: after "very long" these points are not asked again; then the run
      b.onclick = async () => { await planAnyway(engine, state.points); changed(); };
      sub.append(b);
    }
    routeProfile.update(null, '');
    notice.hidden = true;
    $('infoline').hidden = true; $('breakdown').hidden = true; $('changedLine').hidden = true;
  } else {
    // the app's Format texts: "12.5 km", "↑ 842 m  ↓ 310 m  ·  max 954 m", "4 h 36 min" – length and ↑ ↓ big and first
    const [updown, ...rest] = p.texts.climb.split('·');
    // only a routed stretch has numbers (route-not-ready rule 2, captain 2026-12-04): a leg drawn straight (no way, not
    // routed) leaves length, climb, time and difficulty out – the notice names the leg; what stands there: Chriss' choice
    const straight = p.legs.some((l) => l.straight);
    // one row – time · length · ↑ over ↓ (Chriss 2026-12-26, the app's PlanFactsRow); the highest point one step up
    const [up, down] = updown.trim().split(/\s+(?=↓)/);
    const time = p.texts.time.replace(/^(\d+) h (\d+) min$/, (_, h: string, m: string) => `${h}:${m.padStart(2, '0')} h`); // the app's Format.durationShort
    head.innerHTML = straight ? '' : `<span class="big time" title="${esc(p.texts.time)}" aria-label="${esc(p.texts.time)}">${fact(time)}</span> <span class="big dist">${fact(p.texts.distance)}</span> `
      + `<span class="big updown"><span>${fact(up)}</span> ${down ? `<span>${fact(down)}</span>` : ''}</span>`;
    sub.innerHTML = straight || !rest.length ? '' : `<span class="muted max">${esc(rest.join('·').trim())}</span>`;
    // how it is routed, under the numbers (Chriss 2026-12-10): the difficulty; „Fähren gemieden“ by renderProps
    $('diffBadge').innerHTML = straight ? '' : `<span class="badge ${p.level ?? ''}" ${p.because ? `title="${esc(p.because)}"` : ''}>${esc(p.difficulty)}</span>`;
    // the app's ElevationProfile: "No elevation data" when ProfileData has none
    routeProfile.update(p, t('plan_no_elevation'));
    multiDay?.remark(); // the new profile starts unmarked: a selected day marks its part again (owner 2026-11-27)
    // one red line: an unreachable point (the app's PlanGaps, with Show) or a failed leg – PlanPanel's order
    // missing routing data is no error: the app's plain grey line (RoutingDataNotice) instead of the router's text
    const info = $('infoline');
    info.hidden = !p.notice;
    // grey text without a spinner (the app's InfoLine since the three faces of waiting, Chriss 2026-11-29)
    info.textContent = p.notice ? p.noticeText ?? '' : '';
    // way types and surfaces only for a route that is routed throughout (rule 2): a leg not worked out or without a way has
    // none, and percentages of the rest would read as the whole route's
    renderBreakdown(p.legs.some((l) => l.straight) ? undefined : p.breakdown);
    // "New route for MTB – check it" (the app's routeChangedNotice): until tapped – then the whole route shows – or the
    // next plan (an edit, another activity)
    const ch = $<HTMLButtonElement>('changedLine');
    ch.hidden = !p.changed || changedSeen === p;
    ch.textContent = p.changed ?? '';
    // the legs routed before a stop / crash (keptPlan): the not-routed line and its „Berechnen“ in place of the router's text
    const gapLine = gapLineHeld === state.latest ? null : planGaps.last.text;
    const red = state.notRouted ? notRoutedTexts.line : gapLine ?? (p.notice ? null : p.error) ?? p.directText ?? null;
    // a trip with a leg without a route: the days sheet's hint says it with its action (option 1) – one sign, not two
    const hinted = !!state.tour && p.legs.some((l) => l.straight);
    // during the one silent try the leg's sentence waits (it may still work out)
    notice.hidden = !red || hinted || p.retry === 'again';
    // a leg's own error (no way, not worked out, too long) and a point the route does not reach („② nicht erreichbar“) in
    // the error colour like the app's red line (Chriss 2026-12-05 „rot“; the gap since 2026-12-06, captain – the app's
    // ErrorLine carries both); only the line after the user's own stop stays amber
    notice.classList.toggle('error', !state.notRouted && !!red);
    notice.innerHTML = red ? `⚠ ${esc(red)}` : '';
    if (state.notRouted) {
      const b = document.createElement('button');
      b.className = 'textbtn'; b.id = 'planAnyway'; b.textContent = notRoutedTexts.button;
      b.onclick = async () => { await planAnyway(engine, state.points); changed(); };
      notice.append(' ', b);
    }
    // tried once more by itself and still not worked out: only now the user's „Erneut versuchen“ (NotRoutedRetry)
    if (!state.notRouted && p.retry === 'ask') {
      // a clear button (owner 2026-12-05: „Dazu ein deutlicher Knopf: Route erneut berechnen“): filled, not a text link
      const b = document.createElement('button');
      b.className = 'primary small'; b.id = 'planRetry'; b.textContent = t('plan_route_again');
      b.onclick = async () => {
        try { await engine.call('planRetryAsked'); } catch (e) { problem('routing', 'the retry count not told to the engine', e); }
        changed();
      };
      notice.append(' ', b);
    }
    if (gapLine) {
      const b = document.createElement('button');
      b.className = 'textbtn'; b.id = 'showGap'; b.textContent = t('common_show');
      b.onclick = () => { lastPieceAt = performance.now(); planGaps.show(fitPadding()); };
      notice.append(' ', b);
    }
  }
  // route warnings (the app's RouteWarnings): one amber ⚠ line, click → "On this route", click a row → the map shows it
  const w = $('warning'), spots = $('spots');
  w.hidden = !p?.warning;
  w.textContent = p?.warning ? `⚠ ${p.warning}` : '';
  if (!p?.warning) { spots.hidden = true; w.setAttribute('aria-expanded', 'false'); }
  spots.innerHTML = (p?.spots ?? []).map((s, i) => `<li><button data-spot="${i}"><b>${esc(s.title)}</b><span class="muted small">${esc(s.detail)}</span></button></li>`).join('');
  $('sheet').classList.toggle('busy', state.planning);
  renderOffMap();
  renderSaved();
  renderChip();
  renderFabs();
  multiDay?.render(); // a multi-day tour: the guide, the overview, the day ends on the map
}

/**
 * The app's RouteRules.isUnsaved: only the points count (their lat/lon) – a changed activity, T level, point name, pin
 * or title is no change (laptop 2026-11-15, as the app). Compared as codes of the saved plan with the one or the other
 * point list, so both go through the same rounding.
 */
const pointsOnly = (p: SharedPlan, points: SharedPlan['points']) => engine.encode({ ...p, points, title: null, pinned: [], names: {}, anchors: null, live: false });
/**
 * A saved plan's parsed code and its points-only code, kept per code (the same text always gives the same): the plan on
 * the map is compared with its own saved route at every edit, and with every saved route of the folder when it leaves
 * the map – one parse each, once. Bounded, the oldest first out.
 */
const savedPointsMemo = new Map<string, { plan: Promise<SharedPlan | null>; key: Promise<string | null> }>();
function savedPoints(code: string) {
  let m = savedPointsMemo.get(code);
  if (!m) {
    if (savedPointsMemo.size >= 600) savedPointsMemo.delete(savedPointsMemo.keys().next().value as string);
    const plan = engine.parse('p=' + code);
    m = { plan, key: plan.then((p) => (p ? pointsOnly(p, p.points) : null)) };
    savedPointsMemo.set(code, m);
  }
  return m;
}
/** [points] are exactly the saved plan [code]'s points (RouteRules.isUnsaved false against it) – lat/lon only. */
async function samePointsAs(code: string, points: SharedPlan['points']): Promise<boolean> {
  const m = savedPoints(code), saved = await m.plan;
  if (!saved || saved.points.length !== points.length) return false; // another number of points: another plan, no encode
  return (await pointsOnly(saved, points)) === (await m.key);
}
/** The plan on the map has the saved plan's points (RouteRules.isUnsaved false); false when nothing was saved. */
async function samePointsAsSaved(): Promise<boolean> {
  return state.savedCode != null && samePointsAs(state.savedCode, state.points);
}

/** "Saved as …" under the summary while the plan is a saved one (the app's sheet line after Save). */
/** The saved plan on the map changed since its Save – its points (RouteRules.isUnsaved), detour points, marked-trails level, days. */
async function savedPlanChanged(): Promise<boolean> {
  if (state.savedCode == null || !(await ready)) return false;
  if (!(await samePointsAsSaved())) return true;
  // a multi-day tour's days and nights are part of it (multi-day tours §1 #10: saved as every plan – so a change asks for Save)
  const saved = await savedPoints(state.savedCode).plan;
  // the detour points are saved with the route (the app's PlanDocument.unsaved: points alike, other detour points = not
  // saved): the saved code carries them, so the mark holds across a reload. Those of the saved
  // route's profile only, as the code keeps them (sameAnchors): detour points of another profile are not saved, never a change
  if ((saved?.anchors ?? '') !== (saved ? await anchorsCountingFor(saved) : engine.anchors)) return true;
  // its marked-trails level (PlanCode tag 8): saved with the plan, another one is another line on the phone
  if ((saved?.trails ?? null) !== codeTrails) return true;
  // another activity or (hiking) T level is another route too (the app's PlanRouteSlice.profile, Chriss 2026-12-02 21:55)
  if (saved && (saved.activity !== state.activity || (state.activity === 'HIKE' && saved.sac !== state.sac))) return true;
  return tourText(saved?.tour) !== tourText(state.tour);
}
/** The plan on the map differs from its saved version (or was never saved) – Meine Touren's „Speichern“ on its row. */
let planUnsaved = false;
async function renderSaved() {
  const line = $('savedLine');
  if (savedLinkPending && !state.savedId) return; // a reload: not known yet whether this is a saved route
  if (!state.savedId || state.points.length < 2) {
    line.hidden = true; planUnsaved = state.points.length >= 2;
    saveEntry(state.points.length >= 2 ? 'save' : 'empty'); return;
  }
  const changed = await savedPlanChanged();
  planUnsaved = changed;
  // a plain line (owner 2026-10-31): a new name comes with the next Save (its dialog) or My routes → ⋮ → Rename;
  // a saved plan without a name keeps its saved state, only the line has nothing to name
  line.hidden = !state.savedTitle;
  if (!line.hidden) line.innerHTML = `${icon('check', 16)}<span class="savedname">${t(changed ? 'web_saved_as_changed' : 'web_saved_as', `<b>${esc(shownTitle(state.savedTitle, ''))}</b>`)}</span>`;
  saveEntry(changed ? 'save' : 'saved');
  renderProps();
}
/**
 * Way types and surfaces – the app's RouteBreakdown (rules shared: routing/BreakdownRules): one line under its title
 * ("Cycleway 92 % · Asphalt 98 %"), a click opens the two thin bars with their legend (label · distance), again closes.
 */
let breakdownOpen = false;
function renderBreakdown(b: PlanResult['breakdown'] | undefined) {
  const el = $('breakdown');
  el.hidden = !b || !b.line;
  if (el.hidden || !b) { el.innerHTML = ''; return; }
  const bar = (title: string, parts: [string, string, string, number][]) => {
    const total = parts.reduce((s, p) => s + p[3], 0) || 1;
    return `<div class="bdtitle muted small">${esc(title)}</div><div class="bdbar">${parts.map((p) =>
      `<span style="flex:${Math.max(1, p[3])} 1 0;background:${p[2]}" title="${esc(p[1])}"></span>`).join('')}</div>
      <ul class="bdlegend">${parts.map((p) => `<li><i style="background:${p[2]}"></i>${esc(p[1])} ${esc(km(p[3], total))}</li>`).join('')}</ul>`;
  };
  el.innerHTML = `<button class="bdhead" aria-expanded="${breakdownOpen}"><span class="muted small">${esc(t('plan_way_types_surfaces'))}</span>
    <span class="bdline">${esc(b.line)}</span>${icon(breakdownOpen ? 'expandLess' : 'expandMore', 20)}</button>` +
    (breakdownOpen ? `<div class="bdbars">${bar(t('plan_way_types'), b.ways)}${bar(t('plan_surfaces'), b.surfaces)}</div>` : '');
  el.querySelector<HTMLButtonElement>('.bdhead')!.onclick = () => { breakdownOpen = !breakdownOpen; renderBreakdown(b); };
}
/** The plan whose "New route for …" line was tapped away. */
let changedSeen: PlanResult | null = null;
/** A legend distance: "1.2 km" / "350 m" in the page's language (the app's Format.distance for these lengths). */
const km = (m: number, _total: number) => (m >= 1000 ? `${number(m / 1000, 1)} km` : `${Math.round(m)} m`);

/**
 * Speichern in the plan bar (web-sync.md; owner 2026-11-06, A: always "Speichern" – paired it also sends, "Aufs
 * Handy" beside it says where): dark (the app green) while anything is to save – the shown route new or changed, or
 * (paired) the folder's unsent changes: renames, deletes, GPX imports, the routes waiting for the phone; light with ✓
 * "Gespeichert" when all is saved; greyed when there is nothing at all; amber when the mailbox is full (507, nothing lost).
 */
function saveEntry(st: 'empty' | 'save' | 'saved') {
  saveState = st;
  queueMicrotask(() => multiDay?.renderHead()); // the tour panel's „Geändert · nicht gespeichert“ / „Gespeichert“
  const b = $<HTMLButtonElement>('menuSavePlan');
  const s = syncRef?.status;
  const paired = !!s?.paired, waiting = paired && s!.pending > 0;
  const shown = paired && s!.full ? 'full' : st === 'save' || waiting ? 'dark' : st === 'saved' ? 'done' : 'empty';
  const label = shown === 'done' ? t('web_saved_short') : t('common_save');
  // paired (owner 2026-11-06): everything saved goes to the phone too – the Save button carries a small phone
  const tip = shown === 'full' ? s!.message : shown === 'dark' ? (paired ? t('web_save_also_phone', s!.phone ?? '') : t('web_save_title_local'))
    : shown === 'done' ? (paired ? t('web_saved_title_phone', s!.phone ?? '') : t('web_saved_title_here')) : t('web_share_needs_two');
  b.disabled = shown === 'empty';
  b.dataset.state = shown;
  b.classList.toggle('unsaved', shown === 'dark');
  b.title = tip;
  b.setAttribute('aria-label', label + ' – ' + tip);
  b.classList.toggle('tophone', paired);
  b.innerHTML = `<span class="saveic">${icon(shown === 'done' ? 'check' : 'save', 20)}${paired ? `<span class="savephone" aria-hidden="true">${icon('phone', 12)}</span>` : ''}</span><span class="lbl">${esc(label)}</span>`;
}
/**
 * A click on Save (the app's Save since 2026-10-31, "wie Word"; web-sync.md rule 5 now): the shown route new or
 * changed – or saved, with nothing waiting – is saved at once (plans.ts saveRoute: overwrite the open saved route, else
 * a new one under the proposed name), no field, no question; then, paired, everything waiting goes to the phone. Only
 * waiting changes and the route unchanged: the click sends them at once. A rename = a click on "Saved as …".
 */
async function headerSave() {
  if (!tab.active() || !(await syncReady)) return; // a tab that handed over saves nothing (onetab.ts)
  await draftsRestored;
  await folderSwitch; // never rejects (reported where it starts)
  await renderSaved();
  const paired = sync.status.paired, waiting = paired && sync.status.pending > 0;
  const send = () => { if (sync.status.paired) sync.sendAll(); };
  if (saveState === 'save' || (saveState === 'saved' && !waiting)) {
    // a failed write (quota, storage reset, private mode) is said, never silent (review 2026-11-01, web M11)
    if (await overPlanLimit()) return;
    try { await saveRoute(sync, plansHost, send); } catch (e) { problem('sync', 'route not saved', e, 'error'); status(t('web_save_failed'), 'error'); }
    return;
  }
  send();
}

// ---- activity (the app's picker as a drop-down at the chip: six activities, Hike with its T level) ----
const picker = new ActivityPicker((a, sac) => setActivity(a, sac, true), {
  choices: async (a) => { await paceReady; return JSON.parse(await engine.call('paceChoices', a)) as PaceChoices; },
  pick: setPace,
}, { level: () => trails & 3, pick: setTrails, ferriesAvoided: () => (trails & NO_FERRIES) !== 0, avoidFerries: (on) => setRouting((trails & ~NO_FERRIES) | (on ? NO_FERRIES : 0)),
  ways: () => trails & (NATURE | LESS_ASPHALT | MORE_ASPHALT), chooseWays: (clear, set) => setRouting((trails & ~clear) | set) });
/** The sheet's name row and „how it is routed“ (Chriss 2026-12-10): the tour's name, if it has one, beside Share; the
 *  difficulty (render) and „Fähren gemieden ✕“ – only while it is on, a setting that changes the route quietly must show. */
function renderProps() {
  const name = state.points.length >= 2 && state.plan ? (state.savedTitle || state.title || '') : '';
  const pn = $('planName');
  pn.hidden = !name; pn.textContent = name ? shownTitle(name, '') : '';
  if (!state.plan) $('diffBadge').innerHTML = '';
  const ferries = (trails & NO_FERRIES) !== 0;
  $('ferryLine').hidden = !ferries;
  $('props').hidden = !ferries && !$('diffBadge').innerHTML;
}
/** „Fähren meiden“ (Chriss 2026-12-08) and „Wegwahl“ (owner 2026-12-30): the open plan's own (off by default, not this
 *  browser's setting), the plan routes again. */
async function setRouting(value: number) {
  if (value === trails) return;
  planEdits++;
  codeTrails = value;
  trails = value;
  await paceReady;
  trails = Number(await engine.call('markedTrailsSet', value));
  renderProps();
  if (state.points.length >= 2) changed(); else await rememberInAddress();
}
/** „Markierten Wegen folgen“: remembered here, handed to the engine, the shown plan routed again with it. */
async function setTrails(picked: number) {
  deviceTrails = picked; // the setting for new plans, and the open plan's own from now on
  prefSet('onpath.markedTrails', String(picked));
  const level = (trails & ~3) | picked; // the plan's „Fähren meiden“ and „Wegwahl“ stay
  const before = codeTrails;
  codeTrails = level;
  if (level === trails) { if (before !== level && state.points.length) { await rememberInAddress(); await renderSaved(); } return; } // an old plan's level is known now
  planEdits++;
  trails = level;
  await paceReady;
  trails = Number(await engine.call('markedTrailsSet', level));
  if (state.points.length >= 2) changed(); // another level, another route (its legs were dropped in the engine)
}
/** A pace level for hiking or cycling: remembered here, handed to the engine, the shown plan's time again (no new route). */
async function setPace(group: 'hike' | 'bike', level: string) {
  pace[group] = level;
  prefSet(group === 'hike' ? 'onpath.hikePaceLevel' : 'onpath.bikePaceLevel', level);
  await paceReady;
  await engine.call('paceSet', pace.hike, pace.bike);
  if (!state.plan || state.planning) return; // a plan under way takes the new pace when it finishes
  const t = JSON.parse((await engine.call('planTime', enc(state.points), state.activity, state.sac)) || 'null') as { timeS: number; time: string } | null;
  if (!state.plan || state.planning) return;
  if (!t) { changed(); return; } // the engine's last plan is another one: plan again (same route, the new time)
  state.plan.timeS = t.timeS; state.plan.texts.time = t.time;
  render();
}
engine.call('activities').then((t) => { picker.setRows(JSON.parse(t) as ActivityRow[]); renderChip(); }).catch((e) => { problem('engine', 'activity names not loaded', e, 'error'); status(t('web_activities_failed'), 'error'); });
function renderChip() {
  const row = picker.row(state.activity);
  $('activityChip').innerHTML = `${activityIcon(state.activity, 20)}<span>${esc(row?.chip ?? state.activity)}` +
    `${state.activity === 'HIKE' ? ' · T' + state.sac : ''}</span>${icon('dropDown', 18)}`;
  $('activityChip').setAttribute('aria-label', t('web_activity_chip_desc', `${row?.label ?? state.activity}${state.activity === 'HIKE' ? ' T' + state.sac : ''}`));
}
function setActivity(a: Activity, sac: number, plan: boolean) {
  const same = a === state.activity && sac === state.sac;
  if (plan && !same) { runCause = 'activity'; activityBefore = { a: state.activity, sac: state.sac }; }
  state.activity = a; state.sac = sac;
  prefSet('onpath.activity', a); prefSet('onpath.sac', String(sac));
  renderChip();
  applyActivityLook();
  if (plan && !same) changed();
}
/**
 * The map look for the activity and T level – the app's map/ActivityLayers (MapController.setOverlay / setSacLimit):
 * the shipped style has the Hike look; bike activities get the bike map, their green / forbidden ways and the cycle
 * band, Hike the band filtered at its T level. Identical to the phone (owner 2026-10-31). A newer choice wins.
 */
let lookAsked = 0;
let lookReady = false; // the style's 'load' came (isStyleLoaded() is false while tiles load)
async function applyActivityLook() {
  if (!lookReady) return; // the load handler applies it
  const ask = ++lookAsked;
  const a = state.activity, sac = state.sac;
  try {
    const ids = map.getStyle().layers.map((l) => l.id).join(',');
    const j = JSON.parse(await engine.call('activityLayers', a, sac, ids)) as
      { visibility: Record<string, boolean>; filters: Record<string, unknown> };
    if (ask !== lookAsked) return;
    for (const [id, on] of Object.entries(j.visibility)) if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', on ? 'visible' : 'none');
    for (const [id, f] of Object.entries(j.filters)) if (map.getLayer(id)) map.setFilter(id, f as maplibregl.FilterSpecification);
    (window as unknown as { __look: string }).__look = `${a}/${sac}`; // for the browser tests
  } catch (e) { problem('map', `map look for ${a} T${sac} not applied`, e); }
}
// „Fähren gemieden ✕“: the ✕ allows ferries again, the plan routes anew; a click on the line never steps the sheet
$('ferryLine').onclick = (e) => e.stopPropagation();
$('gpxDevs').onclick = (e) => e.stopPropagation();
$('ferryOff').onclick = () => { void setRouting(trails & ~NO_FERRIES); };
$('activityChip').onclick = (e) => { e.stopPropagation(); closeMenus(); picker.toggle($('activityChip'), state.activity, state.sac); };

// ---- map toolbar (the app's MapControls: eye, compass, locate – always there, greyed when not possible; undo / redo their own pill) ----
function renderFabs() {
  const b = map.getBearing();
  const c = $('compass');
  c.innerHTML = needle(b);
  const what = Math.abs(b) > 1 ? t('web_compass_turned') : t('web_compass_north');
  c.title = what; c.setAttribute('aria-label', what);
  // the eye: the plan's line, or a round-trip suggestion's loop on the map (also with an empty plan, owner 2026-11-20)
  $<HTMLButtonElement>('eye').disabled = !(state.plan && state.points.length >= 2) && !suggestUi?.loopShown();
  if (routeOff) eyeLook();
  $<HTMLButtonElement>('undo').disabled = !state.canUndo;
  $<HTMLButtonElement>('redo').disabled = !state.canRedo;
  // the app's MapControlsEnabled.undoPill: the pill only while one of them can act (owner 2026-11-08)
  const undoPill = state.canUndo || state.canRedo;
  $('undoPill').hidden = !undoPill;
  $('sheetUndoPill').hidden = !undoPill; // the full points sheet's own pill (UndoPill inSheet)
  $<HTMLButtonElement>('sheetUndo').disabled = !state.canUndo;
  $<HTMLButtonElement>('sheetRedo').disabled = !state.canRedo;
  document.body.classList.toggle('undo-shown', undoPill);
  placeUndoPill();
  const l = $('locate');
  // Plan is quiet about GPS (the app's PlanGps, owner 2026-11-06 23:35): no colour dot; greyed without a position, still
  // clickable – it follows the position when one comes
  l.innerHTML = icon(position.following ? 'gpsFixed' : 'gpsNotFixed');
  l.classList.toggle('on', position.following);
  l.classList.toggle('greyed', !position.fix);
  const lw = position.status === 'OFF' ? t('web_locate_off_title') : position.status === 'NO_PERMISSION'
    ? t('web_locate_denied_title') : t('web_locate_title');
  l.title = lw; l.setAttribute('aria-label', lw);
  const far = l.dataset.far ?? ''; // off the map: the distance under the icon (updateLocateLabel)
  l.classList.toggle('far', !!far);
  if (far) {
    const d = document.createElement('span'); d.className = 'locdist'; d.textContent = far; l.append(d);
    const what = t('plan_locate_far_cd', far); l.title = what; l.setAttribute('aria-label', what);
  }
  const f = $<HTMLButtonElement>('fitRoute');
  f.disabled = !state.points.length; // one point is enough: the way back to it from my position (the app's MapControlsEnabled)
  f.title = f.disabled ? t('web_share_needs_two') : t('web_fit_route');
}
map.on('rotate', () => renderFabs());
// north up keeps following; in 3D only the direction turns – the view stays tilted (owner 2026-11-06)
$('compass').onclick = () => map.easeTo(terrain3d.on ? { bearing: 0 } : { bearing: 0, pitch: 0 }, { keepFollow: true });
$('undo').onclick = () => step('undo');
$('redo').onclick = () => step('redo');
$('sheetUndo').onclick = () => step('undo');
$('sheetRedo').onclick = () => step('redo');
// Locate always goes to my position, "Show whole route" to the plan (owner 2026-12-25). While my position is off the map
// (the app's LocateDistance): its distance under the icon („790 km“)
async function updateLocateLabel() {
  const f = position.fix, v = map.getBounds();
  const label = await engine.call('locateLabel', !!f, f?.[0] ?? 0, f?.[1] ?? 0, v.getSouth(), v.getWest(), v.getNorth(), v.getEast()).catch(() => ''); // expected: comfort only – the button without the distance
  const l = $('locate');
  if (label === (l.dataset.far ?? '')) return;
  l.dataset.far = label; // the label lives on the button: renderFabs draws it again after every redraw
  renderFabs();
}
map.on('moveend', () => { void updateLocateLabel(); });
$('locate').onclick = () => { locating = true; position.locate(); locateNotice(); };
/** "Show whole route" (owner 2026-10-30): the planned line, every point and a shown GPX track in the free map room
 *  (fitPadding: clear of the sheet in any step, the top bar, the place card and the controls). Not keepFollow – it
 *  ends position following, like every camera move made for the user (CLAUDE.md "Map camera"). */
function fitRoute() {
  const b = routeBounds();
  if (!b) return;
  // fitBounds adds the map's own padding to ours – a padding left by an older easeTo would shrink the room (§13 row 19)
  const p = map.getPadding();
  if (p.top || p.bottom || p.left || p.right) map.setPadding(NO_PADDING);
  // a plan of one point: the app's PlanCamera.ONE_POINT_ZOOM
  const one = state.points.length === 1 && !gpxImport.shown;
  const opt = { padding: fitPadding(), maxZoom: one ? 14 : 16 }, to = map.cameraForBounds(b, opt);
  map.fitBounds(b, { ...opt, duration: fitInstant ? 0 : to?.center && to.zoom != null ? flightMs(map, to.center, to.zoom, FIT_MS) : FIT_MS });
}
/** The panel slid in or out (sheetpanel.ts): the whole route at once – no animation another camera move could cut short. */
let fitInstant = false;
/** The app's time for a short fit (MapController.fitTo); a far one takes longer (flightMs, the app's MapFlight). */
const FIT_MS = 800;
function fitRouteNow() { fitInstant = true; try { fitRoute(); } finally { fitInstant = false; } }
/**
 * After Cancel at the very-long-route question and at too much routing data (the app's backToPlan, owner 2026-11-13):
 * the map goes back to the plan from before – the whole plan, or its one point at the one-place zoom; no point: it stays
 * (the app's LongRouteCancelCamera.after, run as it is – slices.ts). Only these move the map, not Stop, the slow
 * plan's Cancel or „Abbrechen“ in the found place's menu. Without the slices' instance the map stays (reported there).
 */
function backToPlanCamera(what: string) {
  const line = state.plan?.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo] as LatLon)) ?? [];
  const fit = slice<LatLon[] | null>('cancelCamera', enc(state.points), enc(line));
  console.info(`[map] ${what}: camera → ${fit ? `fit (${fit.length} points)` : 'stays'}`);
  if (!fit) return;
  const b = new maplibregl.LngLatBounds();
  fit.forEach(([la, lo]) => b.extend([lo, la]));
  const p = map.getPadding();
  if (p.top || p.bottom || p.left || p.right) map.setPadding(NO_PADDING);
  map.fitBounds(b, { padding: fitPadding(), maxZoom: 16 });
}
/** The plan's points, its route and a shown GPX track – what fitRoute and 3D frame; null without points. */
function routeBounds(): maplibregl.LngLatBounds | null {
  if (!state.points.length) return null;
  const b = new maplibregl.LngLatBounds();
  state.points.forEach(([la, lo]) => b.extend([lo, la]));
  state.plan?.legs.forEach((l) => l.points.forEach(([la, lo]) => b.extend([lo, la])));
  const track = gpxImport.shown;
  track?.segments.flat().forEach(([la, lo]) => b.extend([lo, la]));
  track?.waypoints.forEach((w) => b.extend([w.lon, w.lat]));
  return b;
}
$('fitRoute').onclick = fitRoute;
/** Eye: hold to hide the route and the markers, release shows them again (the app's EyeControl) – also a round-trip
 *  suggestion's loop and start dot, to see the path under it (owner 2026-11-20; the cards stay). */
function peek(on: boolean) {
  if (hidden === on) return;
  hidden = on;
  routeVisibility();
  eyeLook();
}
/** The eye's look: crossed while the route is hidden (held, or switched off by a click); „Route ausgeblendet“ beside it
 *  while switched off (captain 2026-12-12: no surprise where the plan went). */
function eyeLook() {
  const e = $('eye');
  e.innerHTML = icon(hidden || routeOff ? 'eyeOff' : 'eye');
  e.classList.toggle('on', hidden || routeOff);
  e.setAttribute('aria-pressed', String(routeOff));
  let n = document.getElementById('routeOffNote');
  if (!routeOff) { n?.remove(); return; }
  if (!n) { n = document.createElement('div'); n.id = 'routeOffNote'; n.className = 'eyenote'; n.textContent = t('web_route_hidden'); $('stage').append(n); }
  placeAtEye(n);
}
/** [el] under the eye, inside the stage (the tool card moves with the layout). */
function placeAtEye(el: HTMLElement) {
  const r = $('eye').getBoundingClientRect(), st = $('stage').getBoundingClientRect();
  el.style.left = `${Math.max(8, Math.min(r.left + r.width / 2 - st.left - el.offsetWidth / 2, st.width - el.offsetWidth - 8))}px`;
  el.style.top = `${r.bottom - st.top + 8}px`;
  el.style.setProperty('--arrow', `${r.left + r.width / 2 - st.left - parseFloat(el.style.left)}px`);
}
/** Chriss 2026-12-12 (V1): a click on the eye switches the route off / on; with a GPX track under the plan a small menu
 *  „Geplanter Weg / GPX-Track“ with ticks. Holding the eye or Space stays the short look under the line. */
function setRouteOn(on: boolean) { routeOff = !on; routeVisibility(); eyeLook(); }
function eyeClick() {
  if (gpxImport.shown && gpxImport.under) eyeMenu(); else setRouteOn(routeOff);
}
function eyeMenu(open = !document.getElementById('eyeMenu')) {
  document.getElementById('eyeMenu')?.remove();
  if (!open) return;
  const m = document.createElement('div');
  m.id = 'eyeMenu'; m.className = 'eyemenu'; m.setAttribute('role', 'menu');
  const row = (id: string, colour: string, label: string, on: boolean) => `<button id="${id}" role="menuitemcheckbox" aria-checked="${on}"><span class="tick">${on ? icon('check', 18) : ''}</span>`
    + `<svg width="22" height="10" aria-hidden="true"><line x1="2" y1="5" x2="20" y2="5" stroke="${colour}" stroke-width="5" stroke-linecap="round"/></svg><span>${esc(label)}</span></button>`;
  m.innerHTML = row('eyeRoute', PLAN_LINE, t('web_gpx_field_plan'), !routeOff) + row('eyeTrack', TRACK_UNDER, t('web_gpx_field_title'), gpxImport.trackOn());
  $('stage').append(m);
  placeAtEye(m);
  m.querySelector<HTMLButtonElement>('#eyeRoute')!.onclick = () => { setRouteOn(routeOff); eyeMenu(true); };
  m.querySelector<HTMLButtonElement>('#eyeTrack')!.onclick = () => { gpxImport.setTrack(!gpxImport.trackOn()); eyeMenu(true); };
}
/** After a GPX import the menu opens once by itself, so it is found (Chriss 2026-12-27) – when no window or question stands over the map any more; not
 *  once the user goes on with the plan. */
function eyeMenuOnce(track = gpxImport.shown, points = enc(state.points)) {
  if (!track || gpxImport.shown !== track || enc(state.points) !== points || !gpxImport.under || document.getElementById('eyeMenu')) return;
  if (document.getElementById('waitwin') || document.body.dataset.planning === '1' || document.querySelector('dialog[open]')) { setTimeout(() => eyeMenuOnce(track, points), 300); return; }
  eyeMenu(true);
}
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') document.getElementById('eyeMenu')?.remove(); });
document.addEventListener('pointerdown', (e) => { // a press beside the menu closes it
  const m = document.getElementById('eyeMenu');
  if (m && !m.contains(e.target as Node) && !(e.target as HTMLElement).closest?.('#eye')) m.remove();
});
/** The plan's line and points: hidden while the eye is held or the GPX field's switch is off. */
function routeVisibility() {
  const on = hidden || routeOff;
  // a marked day / range too: the path under it shows, the profile keeps the day marked (owner 2026-11-27)
  for (const id of ['planned-route-casing', 'planned-route', 'planned-straight', 'planned-route-arrows', 'planned-ferry-casing', 'planned-ferry', 'profile-range-glow', 'profile-range', ...SUGGEST_LAYERS]) if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', on ? 'none' : 'visible');
  markers.forEach((m) => { m.getElement().style.visibility = on ? 'hidden' : ''; });
}
const eye = $('eye');
let eyeDownAt = 0;
eye.addEventListener('pointerdown', (e) => { if ((eye as HTMLButtonElement).disabled) return; eyeDownAt = performance.now(); eye.setPointerCapture(e.pointerId); peek(true); });
// a short press is a click (on / off, or the menu); a long one was the look
eye.addEventListener('pointerup', () => { const short = eyeDownAt && performance.now() - eyeDownAt < 350; eyeDownAt = 0; peek(false); if (short) eyeClick(); });
for (const ev of ['pointerup', 'pointercancel', 'lostpointercapture']) eye.addEventListener(ev, () => peek(false));
eye.addEventListener('keydown', (e) => {
  if (e.key === 'Enter') { e.preventDefault(); eyeClick(); } else if (e.key === ' ') { e.preventDefault(); peek(true); }
});
eye.addEventListener('keyup', () => peek(false));
eye.addEventListener('contextmenu', (e) => e.preventDefault()); // a long press must not open the browser's menu
// Space held anywhere on the page = the eye held (owner 2026-11-01) – not while typing, not on a focused button
// (Space presses it) and not in a dialog; let go (or the tab loses focus) shows the route again
const spaceTarget = (e: KeyboardEvent) => e.key === ' ' && !e.ctrlKey && !e.metaKey && !e.altKey &&
  !(e.target as HTMLElement).closest('input, textarea, select, button, a, [contenteditable], dialog');
window.addEventListener('keydown', (e) => {
  if (!spaceTarget(e) || (eye as HTMLButtonElement).disabled) return;
  e.preventDefault(); peek(true);
});
window.addEventListener('keyup', (e) => { if (e.key === ' ') peek(false); });
// a button clicked with the mouse does not keep the focus (Chriss 2026-12-10: after a click on the „GPX-Track“ switch,
// Space pressed the switch again and hid the track instead of the route) – Space stays the eye; a button reached with
// Tab keeps it (e.detail is 0 for a keyboard click)
document.addEventListener('click', (e) => {
  if (e.detail > 0) (e.target as HTMLElement | null)?.closest?.('button')?.blur();
}, true);
window.addEventListener('blur', () => peek(false));
// the hint: the eye's tooltip names the key where there is a keyboard (a mouse – a phone has no Space to hold)
if (matchMedia('(pointer: fine)').matches) eye.title = t('web_eye_hotkey');
/**
 * Esc is one step back (owner 2026-12-13): an open menu, picker, place card or dialog closes first and that is the step;
 * else the round trip's own step (suggest.ts back: cards → the wish, the wish → closed, the plan just taken → its cards
 * again). Read in the capture phase – before the page's other Esc handlers close what was open. A slider in the wish is no typing.
 */
let escOther = false;
window.addEventListener('keydown', (e: KeyboardEvent) => {
  if (e.key !== 'Escape') return;
  escOther = menu != null || $('mainMenu').classList.contains('open') || !$('saveMenu').hidden || picker.isOpen || placeCard.isOpen()
    || !!document.querySelector('dialog[open], #eyeMenu, .pointmenu') || !!(e.target as HTMLElement).closest('input:not([type=range]), textarea');
}, true);
window.addEventListener('keydown', (e: KeyboardEvent) => {
  const typing = (e.target as HTMLElement).closest('input, textarea');
  if (e.key === 'Escape') {
    closeMenu(); closeMenus(); picker.close(); if (placeCard.isOpen()) placeCard.removePin(); // Escape = its „Abbrechen“ (the app's Back)
    if (!escOther && suggestUi?.back()) { e.preventDefault(); return; }
    if (!typing && !document.querySelector('dialog[open]')) multiDay?.unshow();
  }
  // single keys (owner 2026-11-01): / = search, F = whole route, ? = the list – not while typing or in a dialog
  if (!typing && !e.ctrlKey && !e.metaKey && !e.altKey && !document.querySelector('dialog[open]')) {
    if (e.key === '/') { e.preventDefault(); const q = document.getElementById('q') as HTMLInputElement | null; q?.focus(); q?.select(); return; }
    if ((e.key === 'f' || e.key === 'F') && !$<HTMLButtonElement>('fitRoute').disabled) { e.preventDefault(); fitRoute(); return; }
    if (e.key === '?') { e.preventDefault(); keysDialog(); return; }
  }
  if (typing || !(e.ctrlKey || e.metaKey)) return;
  const k = e.key.toLowerCase();
  if (k === 'z' && !e.shiftKey) { e.preventDefault(); step('undo'); }
  else if ((k === 'z' && e.shiftKey) || k === 'y') { e.preventDefault(); step('redo'); }
});

// ---- search (the app's search code in the engine, search.ts) ----
placeCard = setupSearch({
  map, engine, fitPadding,
  areas: async () => (useCells ? cells.searchAreas(map) : [{ key: 'map', dir: mapFolder }]),
  points: () => state.points,
  route: () => state.plan?.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo] as LatLon)) ?? [],
  // the found place's menu: the very rows a hold on it gives (owner 2026-11-13, PinMenuItems) – the head's kind line
  // from the app's PoiMenu when the place is a POI kind, else the search row's own
  kept, recent: recentSearch,
  pinMenu: async (h) => {
    const info = JSON.parse(await engine.call('poiMenu', h.kind, nameTags({ name: h.name ?? '' }), '', h.lat, h.lon)) as { sub: string; color: string } | null;
    return placeRows(h, { title: h.title, sub: info?.sub ?? h.subtitle, color: info?.color ?? h.color }, true);
  },
  waiting: () => overlay.shown,
  menuRoom, // the free map for the found place's pin and its menu (menuRoom above)
  cardShown: (open) => document.body.classList.toggle('card-open', open),
  closeMapMenu: closeMenu,
  placeShown: (lat, lon) => {
    lastPieceAt = performance.now(); // a found place asked to see: a route still coming does not take the map away from it
    areas?.wantPoint(lat, lon, 'searched'); // T2
  },
}, $('searchbox'), $('placecard'));
{ // the search list opens and closes at several places (search.ts, press): its own hidden mark says it
  const list = $('results'), look = () => overlay.searching(!list.hidden);
  new MutationObserver(look).observe(list, { attributes: true, attributeFilter: ['hidden'] }); look();
}

/**
 * The place card's actions, as the app's addPlace: a pinned stop named after the place (passed exactly). "Add to
 * route" goes where the card said (WaypointInsertion via AddPreview); a place already planned: "As start" = the point
 * menu's Start here, "As destination" moves it to the end, "Remove from route" deletes it.
 * [fit] (from the place card – a search hit, often far off the shown part): the new route is fitted once it is there,
 * like the first route (the app's WholeRoute.fitAfterPlace, A-019 add-on 2); a tap on the map never moves it.
 */
async function addPlace(h: Hit, role: PlaceRole, fit = false) {
  closeMenu();
  const p: LatLon = [Number(h.lat.toFixed(6)), Number(h.lon.toFixed(6))];
  const pv = await engine.placePreview(state.points, p[0], p[1]);
  placeFit = fit; // the edit's commit asks RouteFit.fitAfterPlace (the plan changed and has a route)
  if (role === 'REMOVE') { if (pv.existing != null) await deletePoint(pv.existing); return; }
  // the app's PlaceAddState.addPlace on the points as they are then: a planned place – „As start“ = Start here, „As
  // destination“ moves it to the end; else a pinned stop where the card said (WaypointInsertion), at the start or the end
  await queueEdit(() => placeEdit(role, p, 30, { pinned: true, name: h.title, kind: h.kind, code: h.code }, h.title ?? '', h.kind ?? ''));
}

// ---- menus, sheet, dialogs ----
function closeMenus() {
  $('mainMenu').classList.remove('open'); $('menuBtn').setAttribute('aria-expanded', 'false');
  $('saveMenu').hidden = true; $('saveMore').setAttribute('aria-expanded', 'false');
}
// Plan ▾ (phone width): the plan bar as a drop-down
$('menuBtn').onclick = (e) => {
  e.stopPropagation();
  const open = !$('mainMenu').classList.contains('open');
  closeMenus(); picker.close();
  $('mainMenu').classList.toggle('open', open); $('menuBtn').setAttribute('aria-expanded', String(open));
};
/** A split button's ▾ (wide): its menu under the button pair. */
function splitMenu(more: string, menu: string) {
  $(more).onclick = (e) => {
    e.stopPropagation();
    const open = $(menu).hidden;
    closeMenus(); picker.close();
    if (!open) return;
    const r = $(more).parentElement!.getBoundingClientRect(), m = $(menu);
    m.hidden = false;
    m.style.left = Math.max(8, Math.min(r.left, innerWidth - m.offsetWidth - 8)) + 'px';
    m.style.top = r.bottom + 6 + 'px';
    $(more).setAttribute('aria-expanded', 'true');
    m.querySelector<HTMLButtonElement>('button:not(:disabled)')?.focus();
  };
}
splitMenu('saveMore', 'saveMenu'); // Speichern ▾: Save as · Export GPX
/** What each entry of the plan bar / its menus does (one table: the wide bar, the phone drop-down, Speichern ▾). */
const ACTS: Record<string, () => void> = {
  newPlan: () => { newPlan(); },
  menuPlans: () => myPlansDialog(sync, plansHost),
  menuImportGpx: () => gpxImport.pick(), importGpx: () => gpxImport.pick(),
  menuSavePlan: () => { headerSave(); },
  menuSaveAs: () => { saveAs(); }, saveAsItem: () => { saveAs(); },
  menuExportGpx: () => { exportGpx(); }, exportGpxItem: () => { exportGpx(); },
  // multi-day tours (multiday.ts): the guide panel, or the open plan straight to the days box
  // wide: one button – a plan open (two points) becomes the trip, else a new one (Chriss 2026-12-10); Plan ▾ keeps both entries
  menuMultiDay: () => { if (!phoneWidth() && state.points.length >= 2 && !state.tour) void multiDay?.daysBox(); else multiDay?.openGuide(); },
  menuPlanAsTour: () => { void multiDay?.daysBox(); },
  syncBadge: () => { if (sync.status.paired) phoneWindow(); else toPhone(); },
  menuPhone: () => { phoneWindow(); },
  menuAbout: () => credits(), menuAboutP: () => credits(),
};
$('phoneMini').onclick = () => { closeMenus(); phoneWindow(); };
for (const box of ['mainMenu', 'saveMenu', 'headRight']) {
  $(box).addEventListener('click', (e) => {
    const b = (e.target as HTMLElement).closest('button');
    if (!b || b.id === 'saveMore' || !(b.id in ACTS)) return;
    e.stopPropagation(); closeMenus();
    ACTS[b.id]();
  });
}
document.addEventListener('click', (e) => { if (!(e.target as HTMLElement).closest('.menu, .planbar')) closeMenus(); });
document.addEventListener('keydown', (e) => {
  if (e.key !== 'Escape') return;
  if (!$('saveMenu').hidden) { closeMenus(); $('saveMore').focus(); } else if ($('mainMenu').classList.contains('open')) { closeMenus(); $('menuBtn').focus(); }
});

$('reverse').onclick = () => applyEdit('reverse');
// „+ Ziel hinzufügen“ (proposal A): the search, whose place card adds the place (Hinzufügen) – as Google Maps' „Add stop“
$('addDest').onclick = () => { const q = document.getElementById('q') as HTMLInputElement | null; q?.focus(); q?.select(); };
$('roundTrip').onclick = () => applyEdit('roundTrip');
/** The header's Neu and the multi-day guide's ✕: a changed plan asks first („Plan speichern?“), then the map is empty. */
async function newPlan() {
  const how = await askReplace();
  if (!how) return;
  engine.dropPlans(); // a long plan must not hold Neu
  await keepAsRecent('new plan', undefined, how === 'bin');
  clearRoute(); placeCard.removePin(); gpxImport.close();
}
/**
 * Before a changed plan is replaced – Neu, a GPX, a saved tour / a Zuletzt plan / a link opened, a round trip taken
 * (Chriss 2026-12-10 „wie bei Word“, the planner only – the phone asks nothing, parity.json): „Plan speichern?“ ·
 * Abbrechen · Verwerfen · Speichern. Changed = never saved or changed since its save, two points at least (Save's own
 * rule, read at once: renderSaved keeps planUnsaved current – no wait behind a long plan). 'keep' = go on, the plan as
 * ever (unsaved → Zuletzt; Speichern saved it first); 'bin' = Verwerfen: go on, the plan into the recycle bin; null =
 * Abbrechen, Escape or the Save dialog cancelled: nothing changes.
 */
/** The plan on the map is changed: replacing it asks first (askReplace). */
const replaceAsks = () => state.points.length >= 2 && (!state.savedId || planUnsaved);
// for the browser tests: a smoke that replaces the plan knows whether the question comes, and answers it (replaceask.mjs)
(window as unknown as { __replaceAsks: () => Promise<boolean> }).__replaceAsks = () => replaceAsksNow();
/**
 * [replaceAsks] with a saved route's state asked afresh: planUnsaved follows the plan a moment later (renderSaved asks the
 * engine, behind a route still being worked out) – a saved route reversed and replaced at once was taken as unchanged: no
 * question, and the reversed plan kept nowhere (restore-smoke (2), train run 49294251937).
 */
async function replaceAsksNow(): Promise<boolean> {
  if (replaceAsks()) return true;
  return state.points.length >= 2 && !!state.savedId && await savedPlanChanged();
}
async function askReplace(): Promise<'keep' | 'bin' | null> {
  if (!(await replaceAsksNow())) return 'keep';
  if (document.querySelector('dialog.replaceask[open]')) return null; // one question at a time
  closeMenus();
  const choice = await new Promise<'save' | 'bin' | null>((done) => {
    const d = document.createElement('dialog');
    d.className = 'share replaceask';
    const html = `<h2>${esc(t('web_replace_ask_title'))}</h2>
      <div class="floatrow"><button id="raCancel" class="out">${esc(t('common_cancel'))}</button><button id="raDiscard" class="out">${esc(t('web_replace_discard'))}</button><button class="plan" id="raSave">${esc(t('common_save'))}</button></div>`;
    document.body.append(d);
    floatDialog(d, html);
    let out: 'save' | 'bin' | null = null;
    d.querySelector<HTMLButtonElement>('#raCancel')!.onclick = () => d.close();
    d.querySelector<HTMLButtonElement>('#raDiscard')!.onclick = () => { out = 'bin'; d.close(); };
    d.querySelector<HTMLButtonElement>('#raSave')!.onclick = () => { out = 'save'; d.close(); };
    d.addEventListener('close', () => done(out));
    d.querySelector<HTMLButtonElement>('#raSave')!.focus();
  });
  if (choice !== 'save') return choice;
  await headerSave();
  await renderSaved();
  return state.savedId && !planUnsaved ? 'keep' : null; // the Save dialog cancelled or failed: nothing replaced
}
/**
 * The plan leaves the map (Neu, another plan / link / GPX opened): not saved as it is, it goes under Meine Touren →
 * Zuletzt – no question (the app's keepAsDraft, owner 2026-11-06). The name: the plan's own, else the Save dialog's
 * proposal (waited for in the background), else the date name.
 */
let keepsPending = 0;
document.body.dataset.keeping = '0';
let keepChain: Promise<unknown> = Promise.resolve();
/**
 * One keep at a time: a second keep waits for the first's awaits. With none pending it starts at once (the plan is read
 * before any await). [prof] = the plan's own activity / T level when the profile was switched before the plan left (a
 * track's import, the app's TrackToPlanState leavingProfile). A replacement asks nothing (owner 2026-11-29: „Deinen alten
 * Plan wiederherstellen?“ is gone): the keep alone decides where the old plan is.
 */
function keepAsRecent(why: string, prof?: { activity: typeof state.activity; sac: number }, bin = false): Promise<void> {
  const run = () => keepAsRecentNow(why, prof, bin);
  const p = keepsPending === 0 ? run() : keepChain.then(run);
  keepsPending++;
  document.body.dataset.keeping = String(keepsPending); // the tests: '0' = every keep is written
  const done = p.then(() => undefined, (e) => { problem('routes', 'Zuletzt: keeping the plan failed', e); });
  keepChain = done;
  void done.then(() => { keepsPending--; document.body.dataset.keeping = String(keepsPending); });
  return p;
}
/**
 * A track's import switched the activity before the track replaced the plan: the plan leaves with the profile it had before
 * (the app's TrackToPlanState leavingProfile) – for the Zuletzt draft. A chain of tracks keeps the first note.
 */
let profileSwitch: { from: { activity: typeof state.activity; sac: number }; to: { activity: typeof state.activity; sac: number }; points: string } | null = null;
function noteProfileSwitch(activity: typeof state.activity, sac: number) {
  const now = { activity: state.activity, sac: state.sac }, pts = enc(state.points);
  const keep = profileSwitch && profileSwitch.to.activity === now.activity && profileSwitch.to.sac === now.sac && profileSwitch.points === pts;
  profileSwitch = { from: keep ? profileSwitch!.from : now, to: { activity, sac }, points: pts };
}
function leavingProfile(): { activity: typeof state.activity; sac: number } | undefined {
  const w = profileSwitch;
  return w && w.to.activity === state.activity && w.to.sac === state.sac && w.points === enc(state.points) ? w.from : undefined;
}
async function keepAsRecentNow(why: string, prof?: { activity: typeof state.activity; sac: number }, bin = false) {
  const fromRecent = state.recentId;
  state.recentId = null;
  if (state.points.length < 2) return; // one point is no plan
  // the plan itself unsaved (never saved, or changed since) – not Save's dark state, which also counts routes waiting for the phone
  // (read at once, like Save's state was: renderSaved keeps planUnsaved current; no await before the plan is read)
  let savedId = state.savedId && !planUnsaved ? state.savedId : null;
  const savedFolder = state.savedFolder;
  const pts = enc(state.points), plan = { ...sharedPlan(), points: [...state.points], ...(prof ? { activity: prof.activity, sac: prof.sac } : {}) }, n = state.points.length;
  // its anchors as they count for these points, asked now: the worker answers behind every edit already sent, before any later one
  const anchorsKept = engine.anchors ? engine.call('anchorsCounting', pts, plan.activity, plan.sac).catch((e) => {
    problem('routes', 'Zuletzt: the detour points could not be read – the plan is kept without them', e); return ''; }) : Promise.resolve('');
  const own = state.title || plansHost.linkTitle();
  // no name of its own: the place name is asked for THIS plan, read now – the next plan is on the map by the time the
  // background proposal runs (field bug 2026-11-29: a link's plan kept under the name of the link that replaced it)
  const nameOf = own ? null : nameInput();
  // planUnsaved follows the plan a moment later (renderSaved asks the engine – behind a route still being worked out): an
  // edit replaced at once (a saved route reversed, then a link opened) was taken for the saved route as it is and kept
  // nowhere – the changed plan lost (restore-smoke (2), train run 49294251937). Asked afresh here, for the plan read above;
  // the plan gone from the map meanwhile counts as changed (kept, never lost)
  if (savedId && (enc(state.points) !== pts || await savedPlanChanged())) savedId = null;
  await slicesReady(); // the plan is read; the slice decides (loaded with the page – without it the plan is still kept)
  // what is kept is the app's RoutesState.keepDraft (recent.ts → the slice); this looks up what its store asks: the
  // saved route the plan is as it is – still there, in this browser's recycle bin, or gone (deleted here or on the
  // phone: then the plan is kept as a draft, never lost) – and a saved route with exactly its points
  let saved: 'there' | 'binned' | 'gone' | undefined;
  if (savedId) {
    let there = true;
    try {
      await syncReady;
      const folders = [...new Set([sync.open, savedFolder].filter((f): f is string => !!f))];
      const lists = await Promise.all(folders.map((f) => sync.list(f)));
      const at = lists.findIndex((l) => l.some((p) => p.id === savedId));
      there = at >= 0;
    } catch (e) { there = false; problem('routes', 'Zuletzt: the saved routes could not be read – the plan is kept as a draft too (never lost)', e); }
    let binned = false;
    if (!there) {
      try { binned = (await sync.binnedRoutes()).some((e) => e.id === savedId); }
      catch (e) { problem('routes', 'Zuletzt: the recycle bin could not be read – the plan is kept as a draft too (never lost)', e); }
    }
    saved = there ? 'there' : binned ? 'binned' : 'gone';
    // saved as it is: that saved route takes the Zuletzt place (the „Gespeichert“ tag); in the bin: nothing twice
    if (saved !== 'gone') { keepPlan({ code: '', title: '', points: pts, savedId, saved }); return; }
  }
  if (!(await ready)) return;
  // changed (or new) but exactly the points of a saved route of the open folder: that route takes the Zuletzt place –
  // never a twin draft beside it (RouteRules.isUnsaved: points only – the page compares them, the slice decides)
  plan.anchors = await anchorsKept; plan.live = false;
  const twin = await savedTwin(plan.points, plan.anchors, plan.tour);
  if (plan.points.length > (planMax || 1000)) return; // no code for it: not kept under Zuletzt (Save says why)
  const code = await engine.encode(plan);
  if (!code) return; // too long for a code: as above
  const dated = datedName();
  if (bin && twin) return; // Verwerfen on exactly a saved route's points: that route is the plan – nothing to bin
  // Verwerfen: the plan into the recycle bin (30 days), Zuletzt as it is; else the plan under Zuletzt
  const id = bin ? binPlan({ code, title: own || dated, points: pts })
    : keepPlan({ code, title: own || dated, points: pts, replaces: fromRecent, savedId, saved, twin: twin?.id ?? null });
  if (!id) {
    if (twin) console.info(`[Problems] TRACE routes: Zuletzt: the plan has the points of the saved route "${twin.title ?? ''}" – it takes the place, no draft`);
    return;
  }
  keepPlanStats(code); // Zuletzt's numbers and line (Meine Touren's preview) – the plan is still the routed one here
  console.info(`[Problems] TRACE plan: ${bin ? 'discarded into the recycle bin' : 'kept under Zuletzt'} (${why}), ${n} points`);
  if (!nameOf) return;
  void Promise.race([suggestName(nameOf), new Promise<string>((r) => setTimeout(() => r(''), 5_000))]).then((name) => {
    // the place name follows as a rename (app 21b4a7b1) – never over a rename, a save or a delete meanwhile
    // a discarded plan takes it in the bin, or under Zuletzt when it was restored meanwhile
    if (!name) return;
    if (bin && renameBinnedIf(id, dated, name)) console.info(`[Problems] TRACE plan: recycle bin "${dated}" → "${name}"`);
    else if (renameRecentIf(id, dated, name)) console.info(`[Problems] TRACE plan: Zuletzt "${dated}" → "${name}"`);
  }).catch((e) => problem('routes', 'no name for the plan under Zuletzt', e));
}
/**
 * The saved route of the open folder with exactly [points] (lat/lon, as [samePointsAs]), its detour points and its
 * multi-day tour [tour] (days, limits, nights – part of the plan as [savedPlanChanged] counts it, and RoutesState.keepDraft's
 * `days`: a 4-day plan on the points of a saved 3-day route is another plan, kept under Zuletzt), or null – the newest
 * when there are several. A failure reads as none: the plan is then kept as a draft (never lost).
 */
async function savedTwin(points: SharedPlan['points'], anchors: string, tour: Tour | null | undefined): Promise<SavedPlan | null> {
  try {
    if (!(await syncReady)) return null;
    for (const p of await sync.list(sync.open)) {
      if (p.kind !== 'plan' || !p.plan || !(await samePointsAs(p.plan, points))) continue;
      const saved = await savedPoints(p.plan).plan;
      // other hidden via points or other days / nights: another plan, kept
      if ((saved?.anchors ?? '') === anchors && tourText(saved?.tour) === tourText(tour)) return p;
    }
  } catch (e) { problem('routes', 'Zuletzt: the saved routes could not be compared – the plan is kept as a draft', e); }
  return null;
}
/** The saved plan just made from a Zuletzt entry: Meine Touren shows „✓ Gerade gespeichert“ on it. */
let justSavedFromRecent: string | null = null;
function forgetSaved() { state.savedId = null; state.savedTitle = null; state.savedCode = null; state.savedFolder = null; state.storedCode = null; }
/**
 * Meine Touren's map pictures (routethumbs.ts, the app's My routes L1): drawn on the map's style as it is now (the cells'
 * current tile addresses, the activity's look), without what the page adds (the plan, POIs, the profile).
 */
const routeThumbs = new RouteThumbs(() => {
  let s: StyleSpecification | undefined;
  try { s = map.getStyle(); } catch { return null; } // expected: the style is still being read – tried again with the next list
  if (!s?.layers?.length) return null;
  s.layers = s.layers.filter((l) => baseIds.layers.has(l.id));
  for (const k of Object.keys(s.sources)) if (!baseIds.sources.has(k)) delete s.sources[k];
  return s;
});
(window as unknown as { __thumbs: RouteThumbs }).__thumbs = routeThumbs; // for the browser tests
const plansHost = {
  thumbs: routeThumbs,
  /** The planning activity (the activity filter's preset each time Meine Touren opens) and the six with their names. */
  activity: () => state.activity,
  activityRows: () => picker.allRows(),
  samePoints: async (saved: string, other: string) => {
    const o = await savedPoints(other).plan;
    return !!o && samePointsAs(saved, o.points);
  },
  current: async () => {
    if (state.points.length < 2 || !(await ready)) return null;
    if (await overPlanLimit()) return null; // no code for it: nothing saved, the line says why
    await settledForSave(); // saved = shown (owner 2026-11-28): never in the middle of the settling
    if (state.points.length < 2) return null;
    // the tests: what the saved code was made from (the settle state and the line at that moment)
    (window as unknown as { __savedFrom?: unknown }).__savedFrom = { settle: document.body.dataset.settle ?? '',
      line: state.plan ? state.plan.distanceM + '/' + state.plan.legs.map((l) => l.points.length).join(',') : '' };
    return { code: await engine.encode({ ...sharedPlan(), derived: true }), title: state.title };
  },
  linkTitle: () => (linkTitle && linkTitle.at === enc(state.points) ? linkTitle.title : null),
  openId: () => state.savedId,
  openedCode: () => state.storedCode,
  note: (text: string) => status(text),
  engineCall: (fn: string, ...args: (string | number)[]) => engine.call(fn, ...args),
  openFolder: () => (state.savedId && state.savedFolder) || sync.open,
  quietLine,
  quietTrack,
  open: async (p: SavedPlan, folder: string) => {
    if (p.kind === 'track') {
      const before = gpxImport.shown;
      await gpxImport.showGpx(await sync.trackGpx(p), shownTitle(p.title, t('web_route_default_name')));
      const tr = gpxImport.shown; // a new one = this track read fine (an unreadable one leaves the old one shown)
      if (tr && tr !== before) { keepStats(trackKey(p.id), { m: tr.distanceM, up: tr.ascentM, down: tr.descentM, s: tr.durationS }); keepShape(trackKey(p.id), trackSegs(tr.segments)); }
      return;
    }
    const shared = await engine.parse('p=' + p.plan);
    if (!shared) { status(t('web_plan_unreadable'), 'error'); return; }
    // the multi-day guide's „Noch etwas anhängen“ → „Gespeicherte Route öffnen“: appended behind the route, not opened
    if (multiDay?.takeAppend()) { await appendRoute(shared.points); return; }
    if (shared.points.map(key).join(';') !== state.points.map(key).join(';') || !(await sameAnchors(shared))) {
      const how = await askReplace();
      if (!how) return;
      await keepAsRecent('another plan opened', undefined, how === 'bin');
    }
    state.recentId = null;
    state.savedId = p.id; state.savedTitle = p.title; state.savedCode = p.plan; state.savedFolder = folder; state.storedCode = p.plan;
    // the same points with other anchors are another route: opened, not only renamed
    // (its own profile comes with it: activity, T level, level – another one routes the plan again, Chriss 2026-12-02 21:55)
    const sameProfile = shared.activity === state.activity && (shared.activity !== 'HIKE' || shared.sac === state.sac)
      && (shared.trails ?? null) === codeTrails;
    if (state.points.length && shared.points.map(key).join(';') === state.points.map(key).join(';') && await sameAnchors(shared) && sameProfile) {
      state.title = p.title; render(); rememberInAddress(); keepPlanStats(p.plan); return;
    }
    await loadShared({ ...shared, title: p.title });
    await trackBack(p.id); // the track it was made from, kept here
    rememberInAddress();
    keepPlanStats(p.plan); // routed by now (loadShared waits for the plan) – My routes shows its numbers from now on
  },
  saved: (p: SavedPlan, folder: string) => {
    if (state.recentId) justSavedFromRecent = p.id;
    // saved: the saved route takes the Zuletzt place – the draft it came from and any with its points go (the app's afterSaved)
    afterSaved(p.id, state.recentId, state.points.length >= 2 ? enc(state.points) : null);
    state.recentId = null;
    state.savedId = p.id; state.savedTitle = p.title; state.savedCode = p.plan; state.title = p.title; state.savedFolder = folder; state.storedCode = p.plan;
    void gpxImport.saved(p.id); // a track under the plan stays with it, in this browser only
    keepPlanStats(p.plan);
    rememberInAddress();
    render(); // the sheet says "Saved as …" – no message (the app's saveRoute)
  },
  suggestName,
  /** Meine Touren → Zuletzt → a click: the plan comes back, still belonging to its entry (saving it moves it). */
  openRecent: async (r: RecentPlan) => {
    const shared = await engine.parse('p=' + r.code);
    if (!shared) { status(t('web_plan_unreadable'), 'error'); return; }
    if (shared.points.map(key).join(';') !== state.points.map(key).join(';') || !(await sameAnchors(shared))) {
      const how = await askReplace();
      if (!how) return;
      await keepAsRecent('a plan from Zuletzt opened', undefined, how === 'bin');
    }
    forgetSaved();
    await loadShared({ ...shared, title: r.title });
    state.recentId = r.id;
    rememberInAddress();
    keepPlanStats(r.code);
  },
  /** „✓ Gerade gespeichert“: the plan just saved from Zuletzt (its id), shown once in Meine Touren. */
  justSaved: () => { const id = justSavedFromRecent; justSavedFromRecent = null; return id; },
  setJustSaved: (id: string) => { justSavedFromRecent = id; },
  importGpx: () => gpxImport.pick(),
  live: () => {
    if (!state.points.length) return null;
    const trip = multiDay?.tripNumbers() ?? null; // a trip: the sums of its shown days, as „Gesamt“
    const p = state.plan, routed = !!p && !state.planning && planFor === enc(state.points) && !p.error && !p.failed;
    return {
      title: state.title || null, points: state.points.length, savedId: state.savedId, savedFolder: state.savedFolder,
      recentId: state.recentId, pointsKey: enc(state.points), unsaved: state.savedId ? planUnsaved : state.points.length >= 2, canSave: state.points.length >= 2,
      stats: routed ? { m: p!.distanceM, up: trip?.upM ?? p!.ascentM, down: p!.descentM, s: p!.timeS, ...(trip ? { st: trip.timeS } : {}) } : null,
      segs: routed ? p!.legs.map((l) => l.points.map(([la, lo]) => [la, lo] as [number, number])) : null,
    };
  },
  saveLive: () => headerSave(),
  exportRecent: async (r: RecentPlan) => {
    await plansHost.openRecent(r);
    const end = Date.now() + 60_000;
    while ((state.planning || !state.plan) && Date.now() < end) await new Promise((res) => setTimeout(res, 200));
    await exportGpx();
  },
  planFrom: async (p: SavedPlan, folder: string) => {
    await plansHost.open(p, folder);
    document.getElementById('planFromTrack')?.click(); // the track panel's „Als Plan übernehmen“
  },
  share: async (p: SavedPlan) => {
    // the stored code carries the name it was saved with; a later rename is the name now
    const shared = await engine.parse('p=' + p.plan);
    if (!shared) { status(t('web_plan_unreadable'), 'error'); return; }
    const title = shownTitle(p.title, '') || null;
    shareDialog(linkPage() + '#p=' + await engine.encode({ ...shared, title, derived: true }), title,
      shared.points.length, Number(await engine.call('shareQrMax')), appHint);
  },
  exportGpx: async (p: SavedPlan, folder: string) => {
    if (p.kind === 'track') { download(await sync.trackGpx(p), gpxName(shownTitle(p.title, t('web_route_default_name')), p.updatedAt)); return; }
    await plansHost.open(p, folder);
    // the route is planned first (the GPX holds the planned line, as the sheet's ⋯ → Export GPX)
    const end = Date.now() + 60_000;
    while ((state.planning || !state.plan) && Date.now() < end) await new Promise((r) => setTimeout(r, 200));
    await exportGpx();
  },
};
/** A GPX file name as the app's GpxWriter.fileName ("Meran 2000 _ Ifinger Hütte.gpx"); no name → the date. */
function gpxName(title: string, ms: number): string {
  return (title.replace(/[^A-Za-z0-9äöüÄÖÜß _.-]/g, '_').trim().slice(0, 60) || appDate(ms).replace(/[^A-Za-z0-9äöüÄÖÜß _.-]/g, '_')) + '.gpx';
}
function download(text: string, file: string) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([text], { type: 'application/gpx+xml' }));
  a.download = file;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 10_000);
}
/** The shown plan as GPX (the app's PlanGpx in the engine: the line, the route points as <wpt>, "<name> - plan.gpx"). */
async function exportGpx() {
  const r = JSON.parse(await engine.call('gpx', state.title ?? '', state.activity, state.sac, enc(state.points), namesText(), sharedPlan().pinned.join(',')));
  if (r) download(r.gpx, r.file);
}
/**
 * What the name proposal reads of the plan on the map, taken at once: its points, its line, its stop names and the search
 * areas in view (asked now – the map may show another plan later).
 */
interface NameInput { points: LatLon[]; line: LatLon[]; meta: Meta[]; areas: Promise<{ key: string; dir: string }[]> }
function nameInput(): NameInput {
  const areas = useCells ? cells.searchAreas(map) : Promise.resolve([{ key: 'map', dir: mapFolder }]);
  areas.catch(() => {}); // expected: a failure is reported where it is awaited (suggestName); unused when nothing is named
  return { points: [...state.points], line: (state.plan?.legs.flatMap((l) => l.points) as LatLon[] | undefined) ?? [...state.points], meta: [...state.meta], areas };
}
/**
 * The app's name proposal (AppViewModel.suggestName → RouteNamer): stop names from places, else the map's places.
 * [from] = the plan to name, read earlier ([nameInput]); default the plan on the map now.
 */
async function suggestName(from?: NameInput): Promise<string> {
  if ((from?.points ?? state.points).length < 2) return '';
  try {
    const { points, line, meta, areas } = from ?? nameInput();
    await engine.searchAreas(await areas);
    const step = Math.max(1, Math.ceil(line.length / 400)); // thinned: ends kept, enough for "via" landmarks
    const thin = line.filter((_, i) => i % step === 0 || i === line.length - 1);
    const pinnedName = (i: number) => (meta[i]?.pinned && meta[i]?.name) || '';
    const via = points.slice(1, -1).map((_, k) => pinnedName(k + 1)).filter(Boolean);
    const names = [pinnedName(0), pinnedName(points.length - 1), ...via].map((n) => n.replace(/\t/g, ' ')).join('\t');
    return await engine.call('routeName', enc(thin), names);
  } catch (e) {
    problem('routes', 'no name proposed', e);
    status(t('web_no_name'));
    return '';
  }
}
/** "📱 Aufs Handy" in the plan bar (owner 2026-11-06, A): not paired that label – a click pairs, then the plan goes over.
 *  Paired (owner 2026-11-06: Save sends anyway) it is no second Save but the phone's status, big enough to see (owner
 *  2026-11-07: "wichtiges Symbol, soll zeigen, wann zuletzt synchronisiert"): "📱 Pixel 8 🟢" and below it "synced 2 min.
 *  ago" (amber dot + "last seen 3 days ago" when the phone was away for a day – phoneState); a click opens the Phone
 *  window. Narrower headers drop the second line, then the name (icon + dot stay). Follows sync.onChange; "… ago" moves
 *  every 30 s. */
function syncBadge() {
  const b = $('syncBadge'), s = sync.status, pill = phonePill(s);
  const dot = b.querySelector<HTMLElement>('.syncdot')!;
  dot.hidden = !s.paired;
  dot.dataset.kind = pill.kind;
  b.classList.toggle('paired', s.paired);
  b.dataset.kind = pill.kind;
  const sub = b.querySelector<HTMLElement>('.sub')!;
  sub.textContent = s.paired ? pill.sub : '';
  sub.dataset.state = s.paired ? pill.state : ''; // the wait ring (soon) and the ✓ (done) – style.css
  sub.hidden = !s.paired || !pill.sub;
  b.querySelector<HTMLElement>('.lbl')!.textContent = s.paired ? pill.name : t('web_to_phone');
  b.title = s.paired ? [pill.name, pill.sub, s.message].filter(Boolean).join(' · ') : t('web_to_phone_pair') + ' – ' + t('web_phone_why');
  b.setAttribute('aria-label', s.paired ? t('web_phone_title') + ' – ' + b.title : t('web_to_phone') + ' – ' + b.title);
  // phone width: the plan bar is behind Plan ▾ – the paired phone's status stays in the header (📱 + dot, the same title)
  const mini = $('phoneMini');
  mini.hidden = !s.paired;
  mini.title = b.title; mini.setAttribute('aria-label', t('web_phone_title') + ' – ' + b.title);
  mini.querySelector<HTMLElement>('.syncdot')!.dataset.kind = pill.kind;
  // ⟳ beside it (Chriss 2026-12-06 19:08): the same round as the former „Jetzt abgleichen“ – it reads at once; the pill's
  // state is the answer (no „alles ist auf dem neuesten Stand“: the browser cannot know what waits on the phone)
  $('menuPhone').hidden = s.paired;
}
window.setInterval(() => syncBadge(), 30_000);
/**
 * Aufs Handy, not paired → the pairing window (QR code); once paired and closed, the open plan goes to the phone (Save
 * – its name dialog for a new plan – then everything waiting is sent). Paired → the same as Save (save + send).
 */
async function toPhone() {
  if (!(await syncReady)) return; // the engine did not start – the status line says so
  if (sync.status.paired) { await headerSave(); return; }
  pairDialog(sync, location.href, () => { if (sync.status.paired) afterPairing(); });
}
/**
 * OK after a pairing from "To phone": the open plan follows the pairing. Saved and unchanged, it never asks for a name
 * – the pairing moved it into the phone's folder as waiting and its first round may already have sent it (then OK
 * found nothing waiting, and Save of a saved plan asked for its name: sync-smoke scenario 1, CI 2026-11-13); OK sends
 * what still waits. New or changed: Save as always (its name dialog for a new plan), then send.
 */
async function afterPairing() {
  await draftsRestored;
  await folderSwitch; // the pairing's swap of the open route into the phone's folder
  await renderSaved();
  if (saveState === 'saved') { if (sync.status.paired) sync.sendAll(); return; }
  await headerSave();
}
/** Aufs Handy ▾ / the drop-down's Phone entry: the Phone window (state, Sync now, pair another, Unpair). */
async function phoneWindow() {
  if (!(await syncReady)) return;
  phoneDialog(sync, location.href);
}
/** Speichern ▾ → Speichern unter: the shown route as a NEW saved plan under a name (the open one stays as it was). */
async function saveAs() {
  if (!(await syncReady) || state.points.length < 2) return;
  await draftsRestored;
  try { await saveRouteAs(sync, plansHost, () => { if (sync.status.paired) sync.sendAll(); }); }
  catch (e) { problem('sync', 'route not saved as', e, 'error'); status(t('web_save_failed'), 'error'); }
}
const share = async () => {
  closeMenus();
  if (state.points.length < 2) { status(t('plan_err_set_start_dest')); return; }
  // Export GPX of the shown plan lives here since the sheet has no ⋯ (owner 2026-10-31); it needs the planned line
  if (await overPlanLimit()) return;
  const plan = sharedPlan();
  shareDialog(linkPage() + '#p=' + await engine.encode({ ...plan, derived: true }), state.title, plan.points.length,
    Number(await engine.call('shareQrMax')), appHint, state.plan ? exportGpx : undefined);
};
$('share').onclick = share;
// Map content (toolbar): the app's POI and map settings in one large panel, applied live (mapcontent.ts)
const mapContent = new MapContentPanel(map, engine, (t) => status(t, 'error'));
function applyMapContent() { mapContent.apply(); }
$('mapContent').onclick = () => { closeMenus(); picker.close(); mapContent.open(); };
// ☰ → Import GPX and a .gpx dropped on the map (gpximport.ts: the app's GpxParser, SportType, TrackToPlan)
/** „Verwerfen“ answered before a track replaces the plan: its keep goes to the recycle bin. */
let gpxDiscard = false;
const gpxImport = setupGpxImport({
  map, engine, status, fitPadding,
  routeShown: (on) => setRouteOn(on),
  trackShown: () => { if (document.getElementById('eyeMenu')) eyeMenu(gpxImport.shown != null && gpxImport.under); },
  compareReady: () => { setTimeout(() => eyeMenuOnce(), 300); }, // the sheet has risen, the tool bar stands
  trackTakenAway: () => { void rememberInAddress(); }, // a reload does not bring it back
  propsChanged: () => renderProps(),
  activity: () => ({ activity: state.activity, sac: state.sac }),
  setActivity: (a, sac) => { noteProfileSwitch(a, sac); setActivity(a, sac, true); },
  plan: async (points, title, names, pinned) => {
    state.title = title; forgetSaved();
    linkTitle = { title, at: enc(points) }; // Save proposes the file's name while the points are unchanged
    nextTour = null; // a new route from a track: a normal plan until the days are set
    nextPlain = true;
    await commit(points, names ? points.map((_, i) => ({ pinned: !!pinned?.[i], name: names[i] ?? undefined })) : undefined);
  },
  // „Plan speichern?“ before a track replaces a changed plan (the planner only – the app asks nothing); Verwerfen is noted
  // for the keep that follows the fit
  mayReplacePlan: async () => { const how = await askReplace(); gpxDiscard = how === 'bin'; return !!how; },
  // the app's TrackToPlanState decides on the plan's points whether it goes under Zuletzt (keepAsDraft), after the fit
  points: () => state.points.slice(),
  keepAsDraft: async () => { const bin = gpxDiscard; gpxDiscard = false; await keepAsRecent('replaced by a track\'s plan', leavingProfile(), bin); },
  // multi-day tours (stage 3): trim handles while the guide is open; „An die Route anhängen“ once it has a route
  tourMode: () => multiDay?.gpxMode() ?? 'off',
  append: async (points) => { await appendRoute(points); },
  loadAlong: (line) => {
    areas?.wantLine(line);
    const w = window as unknown as { __areasAsked?: string[] }; (w.__areasAsked ??= []).push('track'); // for the browser tests
  },
});
trackUnderPlan = gpxImport.planShown;
(window as unknown as { __gpx: typeof gpxImport }).__gpx = gpxImport; // for the browser tests

/** „An die Route anhängen“ (multi-day tours §3.3): [points] behind the last point – turned round when their end is nearer (TrackToPlan.append). One undo step. */
async function appendRoute(points: LatLon[]) {
  await queueEdit(async () => {
    const joined = dec(await engine.call('trackAppend', enc(state.points), enc(points)));
    return joined.length > state.points.length ? { planned: commit(joined) } : null;
  });
}

// the multi-day tour UI (multiday.ts): guide, days box, overview, day ends, night menus, hotel dialog
multiDay = new MultiDay({
  daysShown: () => {
    const code = state.savedCode; // the saved trip's row says the sums of its days, known only now
    if (code) void savedPlanChanged().then((changed) => { if (!changed && state.savedCode === code) keepPlanStats(code); });
  },
  map, engine,
  points: () => state.points,
  pinned: () => state.meta.flatMap((m, i) => (m.pinned ? [i] : [])),
  namesText,
  activity: () => state.activity,
  sac: () => state.sac,
  title: () => state.title,
  setTitle: (title) => { state.title = title; rememberInAddress(); },
  tour: () => state.tour,
  // the shown plan only when it is the route of these points AND this profile: right after an activity change the old
  // route is still on screen – the days must not follow the limits on it (multiday-smoke „back on foot“, 2026-11-28)
  // during the one silent try („again“) the plan counts as being worked out: the days box shows no red hint meanwhile
  routedPlan: () => (state.points.length >= 2 && state.plan && !state.planning && state.plan.retry !== 'again' && planFor === enc(state.points) && planProfile === profileKey() ? state.plan : null),
  // the hint for a leg without a route (option 1): after a stop „Berechnen“ (the user's own cancel – nothing restarts by
  // itself); legs not worked out, tried once more already: „Erneut versuchen“ (NotRoutedRetry); else nothing to press
  activityLabel: () => picker.row(state.activity)?.label ?? state.activity,
  gapAction: () => state.notRouted ? { label: notRoutedTexts.button, text: notRoutedTexts.line, run: () => { void planAnyway(engine, state.points).then(() => changed()); } }
    : state.plan?.retry === 'ask' ? { label: t('plan_route_again'), run: () => {
      void engine.call('planRetryAsked').catch((e) => problem('routing', 'the retry count not told to the engine', e)).then(() => changed());
    } } : null,
  apply: applyDayPlan,
  profile: () => profileKey(),
  status,
  pickGpx: () => gpxImport.pick(),
  openSaved: () => { void myPlansDialog(sync, plansHost); },
  clearRoute: () => { void newPlan(); }, // the guide's ✕: as Neu – the plan goes under Zuletzt, one undo step
  suggestName,
  searchAreas: async () => { await engine.searchAreas(await (useCells ? cells.searchAreas(map) : Promise.resolve([{ key: 'map', dir: mapFolder }]))); },
  markRange: (r) => routeProfile.markRange(r),
  fitAll: () => fitRouteNow(),
  fitPadding,
  openMenu,
  addPoint: (at) => { void addPoint(at); },
  saveState: () => ({ everSaved: !!state.savedId, unsaved: planUnsaved || !state.savedId,
    canSave: !$<HTMLButtonElement>('menuSavePlan').disabled && saveState !== 'saved' }),
  save: () => { headerSave(); },
  wholeTrip: () => {
    const p = state.points.length >= 2 ? state.plan : null;
    // a leg drawn straight (no way found, not routed) has no real numbers: no totals then, never the straight line counted
    // (Chriss 2026-12-04 MV-MT: „Tag 1 … ↑ 0 m“ – the notice says which leg)
    if (!p || p.legs.some((l) => l.straight)) return null;
    // „672,4 km · 35 h 05 · ↑ 1.808 m · ↓ 1.321 m“: the app's Format texts of the whole plan (the sketch's row)
    const updown = p.texts.climb.split('·')[0].trim().replace(/\s+(↓)/, ' · $1');
    return `${p.texts.distance} · ${p.texts.time} · ${updown}`;
  },
  dayProfile: (r) => routeProfile.dayProfile(r),
}, $('sheet'));
render();
(window as unknown as { __planStats: unknown }).__planStats = { keepStats, planKey, trackKey, keepShape, statsText }; // for the browser tests (sort-smoke, routes-smoke)
$('credits').onclick = () => credits();
$('changedLine').onclick = () => { changedSeen = state.plan; $('changedLine').hidden = true; fitRoute(); }; // the app's tapRouteChangedLine
$('warning').onclick = () => { const sp = $('spots'); sp.hidden = !sp.hidden; $('warning').setAttribute('aria-expanded', String(!sp.hidden)); };
$('spots').addEventListener('click', (e) => {
  const i = (e.target as HTMLElement).closest<HTMLElement>('[data-spot]')?.dataset.spot;
  const s = i != null ? state.plan?.spots[Number(i)] : null;
  if (!s || !s.line.length) return;
  lastPieceAt = performance.now(); // a section asked to see: the first route's fit does not come after it
  if (s.zoom != null) { const [la, lo] = s.line[Math.floor(s.line.length / 2)]; map.easeTo({ center: [lo, la], zoom: s.zoom, ...roomFor(map, fitPadding()) }); return; }
  const b = new maplibregl.LngLatBounds();
  s.line.forEach(([la, lo]) => b.extend([lo, la]));
  map.fitBounds(b, { padding: fitPadding(), maxZoom: 17 });
});

/** Full credits (the app's Settings → About, MAP_CREDITS); the map shows "© OpenStreetMap · OpenMapTiles" (the app's MAP_CREDIT). */
/** "?" (and Help → Keyboard shortcuts): every key the page knows, one dialog. */
function keysDialog() {
  if (document.querySelector('dialog.keys[open]')) return;
  const d = document.createElement('dialog');
  d.className = 'share keys';
  const mod = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘' : t('web_key_ctrl');
  const row = (keys: string[], what: string) => `<tr><td>${keys.map((k) => `<kbd>${esc(k)}</kbd>`).join(' ')}</td><td>${esc(what)}</td></tr>`;
  const html = `<h2>${esc(t('web_keys_title'))}</h2><table class="keystable">
    ${row([t('web_key_space')], t('web_keys_hide'))}
    ${row(['/'], t('web_keys_search'))}
    ${row(['F'], t('web_fit_route'))}
    ${row([mod + ' Z'], t('plan_undo'))}
    ${row([mod + ' ⇧ Z', mod + ' Y'], t('plan_redo'))}
    ${row(['Esc'], t('web_keys_close'))}
    ${row(['+', '−', '← ↑ → ↓'], t('web_keys_map'))}
    ${row(['?'], t('web_keys_this'))}</table>
    <div class="floatrow"><button class="go" id="closeKeys">${esc(t('common_close'))}</button></div>`;
  document.body.append(d);
  floatDialog(d, html);
  d.querySelector<HTMLButtonElement>('#closeKeys')!.onclick = () => d.close();
}

/**
 * The app's About links (ui/AboutLinks.kt OnPathLinks, app ca5f0f7b, owner 2026-11-08): the website's pages in the page's
 * language (German under /de/ with German slugs, English at the root), mail and the source – the app's words.
 */
function aboutLinks(): [string, string][] {
  const site = 'https://onpath.earth', de = lang === 'de';
  return [
    ['settings_link_help', de ? `${site}/de/hilfe/` : `${site}/help/`],
    ['settings_link_website', de ? `${site}/de/` : `${site}/`],
    ['settings_link_contact', 'mailto:info@onpath.earth'],
    ['settings_link_privacy', de ? `${site}/de/datenschutz/` : `${site}/privacy/`],
    ['settings_link_legal', de ? `${site}/de/impressum/` : `${site}/legal/`],
    ['settings_link_source', 'https://github.com/happychriss/OnPath'],
  ];
}

function credits() {
  const d = document.createElement('dialog');
  d.className = 'share credit';
  // the pages the map data's licences ask to link to (the app's MAP_CREDITS, state MapCredits.kt)
  const links: Record<string, string> = { settings_credit_osm: 'https://www.openstreetmap.org/copyright', settings_credit_omt: 'https://openmaptiles.org/',
    settings_credit_osm_how: 'https://github.com/happychriss/OnPath/blob/main/DATA-LICENSE.md' };
  const li = (k: string) => links[k] ? `<li><a href="${links[k]}" target="_blank" rel="noopener">${esc(t(k))}</a></li>` : `<li>${esc(t(k))}</li>`;
  const html = `<h2>${esc(t('web_about_title'))}</h2>
    <p class="muted">${esc(t('web_about_text'))}</p>
    <b>${esc(t('web_about_how'))}</b><ul class="credits">${['web_about_how_1', 'web_about_how_2', 'web_about_how_3', 'web_about_how_4'].map(li).join('')}</ul>
    <b>${esc(t('settings_about_credits'))}</b><ul class="credits">${['settings_credit_osm', 'settings_credit_osm_how', 'settings_credit_omt', 'settings_credit_terrain', 'settings_credit_terrain_sources',
      'settings_credit_ne', 'settings_credit_brouter', 'settings_credit_icons', 'web_credit_maplibre'].map(li).join('')}
      <li><a href="https://www.geonames.org" target="_blank" rel="noopener">${esc(t('settings_credit_geonames'))}</a></li>
      <li>${esc(t('web_credit_font'))} <a href="${robotoLicence}" target="_blank" rel="noopener">SIL Open Font License 1.1</a></li></ul>
    ${matchMedia('(pointer: fine)').matches ? `<p class="small"><button class="textbtn" id="openKeys">${esc(t('web_keys_title'))}</button> <span class="muted">(<kbd>?</kbd>)</span></p>` : ''}
    <b>${esc(t('settings_links'))}</b><ul class="credits aboutlinks">${aboutLinks().map(([k, href]) =>
      `<li><a href="${href}" target="_blank" rel="noopener">${esc(t(k))}</a></li>`).join('')}
      <li><a href="${thirdPartyLicences}" target="_blank" rel="noopener">${esc(t('settings_licences'))}</a></li></ul>
    <p class="muted small">${esc(t('settings_about_licence'))}</p>
    <div class="floatrow"><button class="go" id="closeCredits">${esc(t('common_close'))}</button></div>`;
  document.body.append(d);
  floatDialog(d, html);
  d.querySelector<HTMLButtonElement>('#closeCredits')!.onclick = () => d.close();
  d.querySelector<HTMLButtonElement>('#openKeys')?.addEventListener('click', () => { d.close(); keysDialog(); });
}

// the language switch (i18n.ts): remembered, the page reloads in that language (the plan stays in the address)
$('langSwitch').addEventListener('click', (e) => {
  const l = (e.target as HTMLElement).closest<HTMLElement>('[data-lang]')?.dataset.lang as typeof lang | undefined;
  if (l && l !== lang) switchLanguage(l);
});

// phone layout: the map controls and the footer sit above the sheet
/** Phone: the bottom sheet pulled up past the undo pill hides the pill (the app's column steps back in the points step). */
function placeUndoPill() {
  const bar = $('topbar').getBoundingClientRect(), sheet = $('sheet').getBoundingClientRect();
  const crowded = matchMedia('(max-width: 700px)').matches && sheet.height > 0 && sheet.top < bar.bottom + 16 + 52 + 8;
  document.body.classList.toggle('undo-crowded', crowded);
  // the pills in the middle (Chriss 2026-12-11, variant A): the undo pill left of the tool pill when there is room between
  // the panel (or its tab) and the tool pill – else under the tool pill's right end as before. It is placed from the tool
  // pill's box, so the row never moves when it comes or goes
  const tab = document.querySelector('.sheettab')?.getBoundingClientRect();
  // the panel slid out (Chriss 2026-12-13, D2): the search pill at the top left counts as the panel's end
  const sp = $('searchPill'), spr = sp.hidden ? null : sp.getBoundingClientRect();
  const panelEnd = Math.max(sheet.width > 0 ? sheet.right : 0, tab && tab.width > 0 ? tab.right : 0, spr && spr.width > 0 ? spr.right : 0);
  const left = document.body.classList.contains('pills-mid') && bar.left - panelEnd >= ($('undoPill').offsetWidth || 80) + 16 + 8; // the pill, its 16 px gap, 8 px air
  document.body.classList.toggle('undo-left', left);
}
new ResizeObserver(() => {
  document.documentElement.style.setProperty('--sheet-h', $('sheet').offsetHeight + 'px');
  placeUndoPill();
}).observe($('sheet'));
addEventListener('resize', placeUndoPill);
// the panel slid in or out, the search pill moved in (sheetpanel.ts sets the body's classes): the room beside the tool pill changed
new MutationObserver(() => requestAnimationFrame(placeUndoPill)).observe(document.body, { attributes: true, attributeFilter: ['class'] });
$('sheet').addEventListener('transitionend', placeUndoPill);
changed();

// ---- round-trip suggestions (suggest.ts, docs/design/tour-suggestions.md stage 3) – on unless the ?debug switch turned them off ----
if (suggestOn()) {
  try {
    suggestUi = setupSuggest({
      map, engine, cells: params.get('data') ?? base + 'data/',
      activity: () => ({ activity: state.activity, sac: state.sac }),
      setActivity: (a, sac) => { noteProfileSwitch(a, sac); setActivity(a, sac, false); },
      // the plan it replaces goes under Zuletzt first, with its own activity (the app's suggest take → TrackToPlanState)
      plan: async (points, title, take) => {
        // the suggestion taken before, untouched: replaced without the question and not kept under Zuletzt (nothing of the user's)
        const how = take.quiet ? null : await askReplace();
        if (!take.quiet && !how) return false;
        // the loop's activity only once it is taken (Abbrechen leaves the plan's own as it was)
        if (take.activity !== state.activity || take.sac !== state.sac) { noteProfileSwitch(take.activity, take.sac); setActivity(take.activity, take.sac, false); }
        if (how) await keepAsRecent('replaced by a round trip', leavingProfile(), how === 'bin');
        state.title = title; forgetSaved(); nextPlain = true;
        // done once the plan is set (commit sets it before its first wait), not once it is routed: Esc right after the take,
        // while the route is still worked out, brings the cards back (suggest.ts kept – CI 2026-12-13, a slow route)
        commit(points).catch((e) => problem('suggest', 'the taken loop not planned', e)); return true; },
      planMark: () => `${planEdits}|${state.activity}|${state.sac}`,
      fitPadding,
      closeMenus: () => { closeMenu(); closeMenus(); },
      loopChanged: () => renderFabs(),
      faces,
    });
    document.body.dataset.suggest = 'on';
  } catch (e) { problem('suggest', 'round-trip suggestions not set up', e); }
}

/** The sheet's status line; 'busy' = a wait the user started (its words only – no spinner since the three faces of waiting, 2026-11-29). */
function status(t: string, kind: 'info' | 'error' | 'busy' = 'info') {
  const s = $('status');
  s.textContent = t;
  s.classList.toggle('error', kind === 'error');
  s.classList.toggle('busy', kind === 'busy' && t !== '');
  waits.set('status', kind === 'busy' && t !== '');
}
/** [e] takes room on the page now – not hidden, and not set aside by a style (the big profile under the round-trip cards, suggest.css). */
function shownBox(e: HTMLElement) { return !e.hidden && e.getClientRects().length > 0; }

/**
 * White chevron ">" pointing along the line (the app's MapController.arrowBitmap: 16 px, drawn at 2× here). Built from its
 * pixels – a stroke of width 0.16 s with round caps along (0.32, 0.2) → (0.72, 0.5) → (0.32, 0.8), its edge smoothed over a
 * pixel – never drawn on a canvas and read back: getImageData waits for the GPU canvas and held the page 0.4 s (2.3 s on
 * a busy machine) at the map's load, right after a first visit's „Load maps“ (onboarding-smoke B1b, 2026-12-13).
 */
function arrowImage(): ImageData {
  const s = 32, half = s * 0.08, data = new Uint8ClampedArray(s * s * 4);
  const segs: [number, number, number, number][] = [[s * 0.32, s * 0.2, s * 0.72, s * 0.5], [s * 0.72, s * 0.5, s * 0.32, s * 0.8]];
  const dist = (px: number, py: number, [ax, ay, bx, by]: [number, number, number, number]) => {
    const dx = bx - ax, dy = by - ay, k = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)));
    return Math.hypot(px - (ax + k * dx), py - (ay + k * dy));
  };
  for (let y = 0; y < s; y++) for (let x = 0; x < s; x++) {
    const d = Math.min(...segs.map((g) => dist(x + 0.5, y + 0.5, g)));
    const a = Math.max(0, Math.min(1, half + 0.5 - d));
    if (a > 0) data.set([255, 255, 255, Math.round(a * 255)], (y * s + x) * 4);
  }
  return new ImageData(data, s, s);
}

/** One full-page message instead of the planner (no WebGL2, browser too old) – never a blank page. */
function stopPage(title: string, text: string) {
  document.querySelector<HTMLDivElement>('#app')!.innerHTML = `<main class="nowebgl" role="alert"><div>${logo(40)}
    <h1>${esc(title)}</h1><p>${esc(text)}</p></div></main>`;
}
function oldBrowserPage() {
  stopPage(t('web_old_browser_title'), t('web_old_browser_text'));
  document.body.dataset.engine = 'unsupported';
  console.warn('[engine] this browser cannot run the routing engine (WebAssembly GC missing)');
}

/**
 * Can this browser run the routing engine? A tiny module with one GC struct type (as wasm-feature-detect's "gc"):
 * WebAssembly.validate is false without WasmGC. Wasm exceptions etc. are caught later by the engine's CompileError.
 */
function hasWasmGc(): boolean {
  try {
    return typeof WebAssembly === 'object' && WebAssembly.validate(new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0]));
  } catch { return false; } // expected: no WebAssembly at all → too old
}

/** Can this browser draw the map? maplibre-gl needs WebGL2. */
function hasWebGl2(): boolean {
  try { return !!document.createElement('canvas').getContext('webgl2'); } catch { return false; } // expected: blocked → no
}

// The test planner (plan-test.onpath.earth, Chriss 2026-12-12 „oben rechts ist ok“): a small orange „Test“ – never on
// plan.onpath.earth or plan-release. ?testpill=1 shows it anywhere (pictures, smokes), ?testpill=0 hides it (website shots).
{
  const q = new URLSearchParams(location.search).get('testpill');
  const on = q === '1' || (q !== '0' && location.hostname === 'plan-test.onpath.earth');
  document.body.classList.toggle('testsite', on);
  document.querySelectorAll<HTMLElement>('.testpill').forEach((e) => { e.hidden = !on; });
}
