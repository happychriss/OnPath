// Search like the app's (ui/search/SearchSession): offline on every keystroke – the app's index and ranking in the
// engine, over the map areas in view – and online (OnPath's own search) after 350 ms without typing for 3+
// letters, mixed in below the rows already shown. A pick sets the found place's pin and, once the map is there, opens
// the pin's own hold menu – the very rows a hold on that spot gives (the app's SearchFlow.pickSearchResult since
// 2026-11-13, owner "A mit Ausweich B"): above the pin, else under it, else the same rows as a card at the bottom
// (pinmenu.ts – the app's PinMenuPlace).
// The empty search (owner 2026-11-15, „Orte merken“ – the app's SearchScreen.recentSection, compact sketch): „⌂ Zuhause“,
// „★ Favoriten“ (five, then „Alle Favoriten ›“), „Zuletzt gesucht“ without the places shown above – one-line rows;
// a row is picked like a search hit (keptplaces.ts, the lists from the engine's WebKept = the app's SavedPlaces.start).
import { esc, kindSign } from './html';
import * as maplibregl from 'maplibre-gl';
import { ONLINE_TIMEOUT_MS, type EngineClient } from './engine/client';
import type { Hit } from './engine/types';
import { icon, type IconName } from './icons';
import { lang, t } from './i18n';
import { NO_PADDING, offsetTo, pointTarget } from './cardanchor';
import { holdMenu, placeRowGroup, type MenuItem } from './menus';
import { problem } from './diag';
import { flightMs } from './slices';
import { onlineCredit } from './onlinecredit';
import { starHtml } from './routefilter';
import type { KeptStore, SearchRecent } from './keptplaces';
import { HOME_ROW_SHOWN, shownMenuRows } from './pinmenu';
import { cardPan, decidePinMenu, pinRows, pinSizes, type PinMenuDecision } from './pinplace';

export type PlaceRole = 'SMART' | 'START' | 'DESTINATION' | 'REMOVE';

/** A held place's menu (main.ts placeRows – the app's PoiMenu): its head and rows (owner 2026-11-15: nothing behind „⋯ Mehr“). */
export interface PinRows { head: string; main: MenuItem[];
  /** „☆ Merken“ / „⌂ Als Zuhause festlegen“ (the app's PinMenuItems FAVOURITE, HOME) – empty when the place cannot be kept. */
  keep: MenuItem[];
  google: MenuItem;
  /** „Als Ziel“ from my position can be used now (the app's fromMeBlocked == null): it goes on top of an empty plan's rows. */
  fromMe?: boolean }

/**
 * A held place's rows in the app's order (PinMenuItems.of in the engine – the shared code decides it, owner 2026-11-26):
 * Route (the add rows, „Rundtour ab hier“ always last of them, a multi-day tour's „Als Übernachtung“ after them) · Ort (Merken, Google) · [cancel]: the found place's „Abbrechen“, not
 * red, each with its group so the menu draws a thin line between them. [adds] wraps an add row (the pin goes with an add).
 */
export function placeItems(rows: PinRows, cancel: MenuItem | null, adds: (m: MenuItem) => MenuItem = (m) => m): MenuItem[] {
  const byKey = new Map(rows.main.map((m) => [m.key ?? '', m] as const));
  const order = shownMenuRows(pinRows(rows.main.map((m) => m.key ?? ''), cancel != null, rows.keep.length > 0, rows.fromMe ?? false));
  const out: MenuItem[] = [];
  for (const r of order) {
    const add = byKey.get(r);
    const it = r === 'GOOGLE' ? rows.google : r === 'REMOVE_PIN' ? cancel : r === 'FAVOURITE' ? rows.keep[0] : r === 'HOME' ? rows.keep[1]
      : add ? adds(add) : null;
    if (it) out.push({ ...it, divider: false, group: placeRowGroup(r) });
  }
  return out;
}

/** The empty search's lists (the engine's keptStart – SavedPlaces.start): each row's subtitle is its grey part. */
interface StartLists { home: Hit | null; favourites: (Hit & { starred?: boolean })[]; more: number; recent: Hit[] }

/** A town of the town list says its country: the engine has no country names (TeaVM), so its code is written out here. */
const addressLine = (h: Hit): string => (h.id.startsWith('g:') && /^[A-Z]{2}$/.test(h.address ?? '')
  ? new Intl.DisplayNames([lang], { type: 'region' }).of(h.address!) : h.address) ?? '';

/** A row's second line: too long, its end is cut short first, then the kind and the town, never the distance (the app's SubtitleLine). */
const subLine = (h: Hit): string => h.parts?.length === 3
  ? `<span class="muted cutline">${h.parts.map((p) => `<span>${esc(p)}</span>`).join('')}</span>` : `<span class="muted">${esc(h.subtitle)}</span>`;

export interface SearchHost {
  map: maplibregl.Map;
  engine: EngineClient;
  /** Zuhause + favourites (keptplaces.ts) and „Zuletzt gesucht“. */
  kept: KeptStore;
  recent: SearchRecent;
  /** The map areas to search (cells in view, or the one map folder). */
  areas(): Promise<{ key: string; dir: string }[]>;
  points(): [number, number][];
  route(): [number, number][];
  /** The found place's menu: the rows a hold on it gives (the app's PinMenuItems), each add a place from the search. */
  pinMenu(hit: Hit): Promise<PinRows>;
  /** The bottom card opened or closed (the page makes room: on a phone it stands in for the plan sheet). */
  cardShown?(open: boolean): void;
  /** A result is shown on the map (the app's trigger T2: its map area is asked for – areas.ts). */
  placeShown?(lat: number, lon: number): void;
  /** A wait window stands over the map: the found place's menu comes after it. */
  waiting(): boolean;
  /** The map's own menu (a click on the map, a route point) closes: one menu at a time (the app's closeMapOverlays). */
  closeMapMenu(): void;
  /** The free map between the top bar and the plan sheet (phone) / the map's bottom (wide), map pixels: where the found
   *  place's menu may go (the app's PinMenuOverlay topPx / bottomPx). */
  /** The free map for the found place's pin and menu; [x] = the place's x (map pixels). */
  menuRoom(x: number): { top: number; bottom: number };
  /** The free room of the map (top bar, plan sheet or bottom card, controls) – main.ts fitPadding. */
  fitPadding(): maplibregl.PaddingOptions;
}

/**
 * What the page can do with the found place's menu: [close] it (a map click elsewhere; the pin stays), ask whether it is
 * open; [removePin] takes the pin away too (Escape).
 */
export interface PlaceCard { close(): void; isOpen(): boolean; removePin(): void;
  /** The pin of [hit] again, without its menu (the app's TakenPin: a Cancel took back the add of this place). */
  showPin(hit: Hit): void; hasPin(): boolean;
  /** The plan changed: the pin's dashed preview line follows. */
  planChanged(): void }

const phone = () => matchMedia('(max-width: 700px)').matches;

/** A category's sign (the app's SearchScreen Category.sign). */
const SIGN: Record<string, IconName> = { PLACES: 'place', SIGHTS: 'landscape', FOOD: 'restaurant', WATER: 'waterDrop', TRANSIT: 'train', PARKING: 'localParking', SLEEP: 'hotel' };

/** The first search waits this long for the town list; a later one comes with the next answer. */
const TOWNS_WAIT_MS = 1500;
/** The online search is asked once more, by itself: after a failure at once, or beside a first request without an answer (the app's SearchState.RETRY_MS / SLOW_MS). */
const RETRY_MS = 1000, SLOW_MS = 2500;
/** The found place's menu waits this long at most for the map there to be drawn (the app's MapReadyHold.MAX_MS). */
const DRAWN_MS = 8_000;
const DEBOUNCE_MS = 350; // the app's SearchState.DEBOUNCE_MS (shared; the keystroke timer needs it at once, so the page keeps the number)

/**
 * [box] holds the search pill and its results; [card] is the bottom card the found place's menu becomes where it fits
 * neither above nor under its pin (the app's PinMenuPlace B – on a phone in place of the plan sheet). The menu closes
 * after any action and on a map click elsewhere – the pin and its name chip stay; Escape is its „Abbrechen“: the pin goes.
 */
export function setupSearch(host: SearchHost, box: HTMLElement, card: HTMLElement): PlaceCard {
  box.innerHTML = `
    <div class="searchrow">${icon('search')}<span class="searchspin" aria-hidden="true"></span><input id="q" type="search" placeholder="${esc(t('search_placeholder'))}" autocomplete="off" aria-label="${esc(t('search_placeholder'))}">
      <button id="qclear" class="iconbtn" aria-label="${esc(t('search_clear_query'))}" hidden>${icon('close', 20)}</button></div>
    <div id="results" hidden></div>`;
  card.hidden = true;
  const q = box.querySelector<HTMLInputElement>('#q')!;
  const results = box.querySelector<HTMLDivElement>('#results')!;
  const clear = box.querySelector<HTMLButtonElement>('#qclear')!;
  let gen = 0;
  let timer: ReturnType<typeof setTimeout> | null = null;
  /**
   * The one waiting sign (owner 2026-12-06 09:49: „einfach nur den kreisel, für beide suchen“): the spinner where the
   * magnifier is while the map's search or the online search runs – no line about it; „nothing found“ only once both are done.
   */
  const row = box.querySelector<HTMLElement>('.searchrow')!;
  let busy = false;
  const spin = (on: boolean) => { busy = on; row.classList.toggle('busy', on); row.setAttribute('aria-busy', String(on)); };
  /** The found place's pin and its name chip (the app's CandidateMarker + MapOverlays PinChip): they outlive its menu. */
  let marker: maplibregl.Marker | null = null;
  let chip: maplibregl.Marker | null = null;
  let chipHit: Hit | null = null;
  /** The menu is about to open by itself or being built: the pin alone, the name is the menu's title (the app's SharedPlaceMenu.nameHeld). */
  let nameHeld = false;
  const showName = () => {
    const el = chip?.getElement();
    if (el) el.style.display = nameHeld || popup || !card.hidden ? 'none' : '';
  };
  const removePin = () => {
    closeMenu(false);
    marker?.remove(); marker = null; chip?.remove(); chip = null; chipHit = null; setJoin(host.map, null);
  };
  /** The chip picked (the app's SearchKinds.Category name), '' = none; the six chips with their labels from the engine. */
  let category = '';
  /** [name, label, kinds] – the kinds are the app's SearchKinds.Category.kinds. */
  let chips: [string, string, string[], string][] | null = null;
  const loadChips = async () => { chips ??= JSON.parse(await host.engine.call('searchCategories')) as [string, string, string[], string][]; return chips; };
  /** The app's chip row (Orte · Essen · Sehenswert · Wasser · Bahn · Parken): one scrolling row, a click picks / unpicks. */
  // since 2026-11-27 the app's row of round coloured signs (SearchScreen CategorySign – the map's POI colours, a word under
  // each; the chosen one with a green ring, the others paler): the same filter, the same order (SearchKinds.Category)
  const chipRow = () => `<div class="searchchips signs${category ? ' picked' : ''}" role="toolbar">${(chips ?? []).map(([k, label, , color]) =>
    `<button class="chip${k === category ? ' on' : ''}" data-cat="${k}" aria-pressed="${k === category}"><span class="disc" style="background:${color}">${icon(SIGN[k] ?? 'place', 22)}</span><span class="word">${esc(label)}</span></button>`).join('')}</div>`;
  /**
   * A chip tap shows at once, before the engine answers (owner's bug 2026-11-19 „München“ + „Orte“: a slow answer left
   * the chip looking dead): the chip lights up (the app's FilterChip selected = ui.category) and the rows on screen are
   * filtered by their kind; unpicked, they all show again. The engine's answer then replaces the list.
   */
  const showChip = () => {
    results.querySelector('.searchchips')?.classList.toggle('picked', !!category);
    results.querySelectorAll<HTMLButtonElement>('.searchchips .chip').forEach((c) => {
      const on = c.dataset.cat === category;
      c.classList.toggle('on', on); c.setAttribute('aria-pressed', String(on));
    });
    const kinds = chips?.find(([k]) => k === category)?.[2];
    results.querySelectorAll<HTMLElement>('.hit[data-kind]').forEach((r) => {
      r.style.display = kinds && !kinds.includes(r.dataset.kind!) ? 'none' : '';
    });
  };
  const wireChips = () => results.querySelectorAll<HTMLButtonElement>('.searchchips .chip').forEach((b) => {
    b.onclick = (e) => { e.stopPropagation(); category = category === b.dataset.cat ? '' : b.dataset.cat!; showChip(); run(); q.focus(); };
  });

  /** [note]: the line under the rows, as HTML. [nothing]: the end words when the list stays empty (default: nothing in the map areas in view). */
  let shownNote: string | null = null, shownNothing: string | undefined;
  const render = (hits: Hit[], note: string, nothing?: string) => {
    shownNote = note; shownNothing = nothing;
    results.hidden = false; results.removeAttribute('aria-busy');
    results.innerHTML = chipRow() + (hits.length ? hits.map((h, i) => `
      <button class="hit" data-i="${i}" data-kind="${esc(h.kind)}">
        <span class="glyph" style="background:${h.color}">${kindSign(h)}</span>
        <span class="txt"><b>${esc(h.title)}</b>${subLine(h)}
        ${h.address ? `<span class="muted small">${esc(addressLine(h))}</span>` : ''}</span>
      </button>`).join('') : busy ? '' : `<div class="muted pad">${esc(q.value.trim().length < 2 && !category ? t('web_search_type') : nothing ?? t('search_nothing_on_map'))}</div>`) +
      (note ? `<div class="muted small pad">${note}</div>` : '');
    results.querySelectorAll<HTMLButtonElement>('.hit').forEach((b) => { b.onclick = () => pickRow(hits[Number(b.dataset.i)]); });
    wireChips();
  };

  /** „Alle Favoriten ›“ was clicked: every favourite until the search is opened again (the app's showAllFavourites). */
  let allFavourites = false;
  /** The search opened again: the favourites tapped off go from the lists (the app's driver clears SearchUi.unstarred). */
  let opening = true;
  /** One compact row (the app's CompactRow): the sign, the name, the grey part beside it – cut first. */
  const compactRow = (k: string, sign: string, name: string, line: string) => `
      <button class="hit compact" data-k="${k}">${sign}<b>${esc(name)}</b><span class="muted">${esc(line)}</span></button>`;
  /** The empty search under the chips; nothing kept and nothing searched yet: the hint as before. */
  const renderStart = async (my: number) => {
    let s: StartLists = { home: null, favourites: [], more: 0, recent: [] };
    try {
      const k = host.kept.list(), c = host.map.getCenter();
      const fresh = opening; opening = false;
      s = JSON.parse(await host.engine.call('keptStart', k.home ?? '', k.favourites.join('\n'), host.recent.list().join('\n'),
        allFavourites, c.lat, c.lng, fresh)) as StartLists;
    } catch (e) { problem('search', 'Kept places: the empty search\'s lists not built – the hint only', e); }
    if (my !== gen) return;
    const rows: Hit[] = [];
    const add = (h: Hit) => { rows.push(h); return String(rows.length - 1); };
    let html = '';
    // the app's shownHome: no Zuhause row while HOME_ROW_SHOWN is off (the stored home stays)
    if (s.home && HOME_ROW_SHOWN) html += compactRow(add(s.home), `<span class="sign home">${icon('home')}</span>`, t('search_home'), s.home.subtitle) + '<div class="menudivider"></div>';
    if (s.favourites.length) {
      html += `<div class="smallhead"><span class="sign fav">${icon('star', 14)}</span><span role="heading" aria-level="3">${esc(t('search_favourites'))}</span></div>`;
      // the star on the right (owner 2026-11-28 15:10, the app's search like My routes): a click lets the place go, the
      // row stays with an empty star until the search opens again (the shared SearchState: starred / favouriteTapped),
      // a second click keeps it again; the star never picks the row
      html += s.favourites.map((h) => `<div class="favrow">${compactRow(add(h), `<span class="sign fav">${icon('star')}</span>`, h.title, h.subtitle)}${
        h.code ? starHtml(h.starred !== false, h.title).replace('class="favstar', `data-code="${esc(h.code)}" class="favstar`) : ''}</div>`).join('');
      if (s.more > 0) html += `<button class="textbtn allfavs">${esc(t('search_all_favourites'))}</button>`;
    }
    if (s.recent.length) {
      html += `<div class="smallhead"><span role="heading" aria-level="3">${esc(t('search_recent'))}</span>
        <button class="textbtn clearrecent">${esc(t('search_clear_recent'))}</button></div>`;
      // shared into OnPath (Google Maps → Share): the share sign instead of the clock (the app, owner 2026-11-02)
      html += s.recent.map((h) => compactRow(add(h), `<span class="sign"${h.shared ? ` title="${esc(t('search_recent_shared'))}"` : ''}>${icon(h.shared ? 'share' : 'history')}</span>`,
        h.title, h.subtitle)).join('');
    }
    results.hidden = false; results.removeAttribute('aria-busy');
    results.innerHTML = chipRow() + (html ? `<div class="startlists">${html}</div>` : `<div class="muted pad">${esc(t('web_search_type'))}</div>`);
    results.querySelectorAll<HTMLButtonElement>('.hit.compact').forEach((b) => { b.onclick = () => pickRow(rows[Number(b.dataset.k)]); });
    const again = () => { q.focus(); void renderStart(++gen); };
    results.querySelector<HTMLButtonElement>('.allfavs')?.addEventListener('click', (e) => { e.stopPropagation(); allFavourites = true; again(); });
    results.querySelectorAll<HTMLButtonElement>('.favrow .favstar').forEach((b) => {
      b.onclick = async (e) => {
        e.stopPropagation();
        const code = b.dataset.code!, keep = b.getAttribute('aria-pressed') !== 'true';
        // as the app's SearchHost: the row's star first (SearchState.favouriteTapped), then the kept places – their change
        // draws the lists again, where the row keeps its place with the new star
        try {
          await host.engine.call('keptStarTapped', code, keep);
          await (keep ? host.kept.keep(code) : host.kept.unkeep(code));
        } catch (err) { problem('search', 'Kept places: the star\'s change was not stored', err); }
      };
    });
    results.querySelector<HTMLButtonElement>('.clearrecent')?.addEventListener('click', (e) => { e.stopPropagation(); host.recent.clear(); again(); });
    wireChips();
  };
  /** A row picked (a hit or a kept place): it goes first under „Zuletzt gesucht“ (the app's SearchSession.remember). */
  const pickRow = (h: Hit) => { if (h.code) void host.recent.add(h.code, q.value); pick(h); };

  const run = async () => {
    const my = ++gen;
    const text = q.value;
    clear.hidden = !text;
    close();
    if (timer) clearTimeout(timer);
    await loadChips();
    // nothing typed, no chip: the next search starts afresh (the app's inactive search); the chips stay to pick from
    if (!text.trim() && !category) { spin(false); void host.engine.call('searchReset'); if (my === gen && document.activeElement === q) await renderStart(my); else results.hidden = true; return; }
    spin(true);
    // the engine is asked: the list on screen is busy until its answer (the chip already shows, showChip)
    if (!results.hidden) results.setAttribute('aria-busy', 'true');
    const c = host.map.getCenter();
    await host.engine.searchAreas(await host.areas());
    const towns = await Promise.race([host.engine.loadTowns(), new Promise<boolean>((ok) => setTimeout(() => ok(false), TOWNS_WAIT_MS))]);
    if (my !== gen) return;
    // the places picked before and the favourites are searched with the map's (SearchState.localHits)
    const k = host.kept.list();
    await host.engine.call('keptForSearch', k.home ?? '', k.favourites.join('\n'), host.recent.list().join('\n'));
    if (my !== gen) return;
    let offline = await host.engine.search(text, c.lat, c.lng, host.route(), category);
    if (my !== gen) return;
    // the town list came after its wait: the same text again, its towns join the rows on screen
    if (!towns) void host.engine.loadTowns().then(async (ok) => {
      if (!ok || my !== gen) return;
      const again = await host.engine.search(text, c.lat, c.lng, host.route(), category);
      if (my !== gen) return;
      offline = again;
      if (failed?.my === my) failed.offline = again;
      if (shownNote != null) render(again, shownNote, shownNothing);
    });
    const online = text.trim().length >= 3;
    if (!online) spin(false);
    render(offline, '');
    if (!online) return;
    timer = setTimeout(async () => {
      const mixed = await askOnline(my, text);
      if (my !== gen) return;
      if (!mixed) failed = { my, text, offline };
      done(my, offline, mixed);
    }, DEBOUNCE_MS);
  };

  /** The online search for [text], once more by itself when it failed at once or does not answer, the first answer counts (the app's SearchSession.askTwice); null = no answer. */
  const askOnline = async (my: number, text: string): Promise<Hit[] | null> => {
    const once = async () => {
      try {
        return await Promise.race([host.engine.searchOnlineFetch(text, category, () => submitted === my),
          // the request has its own 6 s; one second more for reading what did come
          new Promise<never>((_, no) => setTimeout(() => no(new Error(`no answer in ${ONLINE_TIMEOUT_MS / 1000} s`)), ONLINE_TIMEOUT_MS + 1000))]);
      } catch { return null; } // expected: offline or the search unreachable – the offline rows stay, with the line below
    };
    if (!await host.engine.onlineTurn(() => my === gen)) return null;
    const wait = (ms: number) => new Promise<'slow'>((ok) => setTimeout(() => ok('slow'), ms));
    const first = once(), early = await Promise.race([first, wait(SLOW_MS)]);
    if (my !== gen) return null;
    if (early !== 'slow') {
      if (early) return early;
      await wait(RETRY_MS);
    }
    if (!await host.engine.onlineTurn(() => my === gen)) return null;
    const second = once();
    return early === 'slow' ? await Promise.race([first.then((a) => a ?? second), second.then((a) => a ?? first)]) : second;
  };
  const done = (my: number, offline: Hit[], mixed: Hit[] | null) => { spin(false); if (mixed) answered = my; end(offline, mixed); };

  /**
   * The end (owner 2026-12-06 10:20, captain): online answered and nothing anywhere – one sentence for both; online failed
   * or ran into the 6 s: the map's hits stay, or the map's own „nothing found“, and under them the grey line that the
   * online search is not answering (captain 2026-12-09, the app's SearchUi.onlineDown).
   */
  const end = (offline: Hit[], mixed: Hit[] | null) => {
    const list = mixed ?? offline;
    render(list, mixed == null ? esc(t('search_online_down')) : list.some((h) => h.online) ? onlineCredit() : '', mixed ? t('search_nothing_anywhere') : undefined);
  };

  /** The search submitted last (Enter or a pasted text). */
  let submitted = -1;
  /** The search whose online answer is on screen: Enter ranks that list afresh once (SearchState.rankAfresh). */
  let answered = -1;
  /** The search the online search did not answer: Enter asks it again, one request at a time ([asking]). */
  let failed: { my: number; text: string; offline: Hit[] } | null = null;
  let asking = -1;
  /** Enter in the field or a pasted text: a submitted search (the app's SearchSession.submit). */
  const submit = async () => {
    if (q.value.trim().length < 3) return;
    const my = submitted = gen;
    if (answered === my) {
      const list = JSON.parse(await host.engine.call('searchSubmitted', q.value, category)) as Hit[];
      if (my === gen) end(list, list);
      return;
    }
    const f = failed;
    if (f?.my !== my || asking === my) return; // still asked: its answer is ranked afresh when it comes
    asking = my;
    spin(true);
    const mixed = await askOnline(my, f.text);
    if (asking === my) asking = -1;
    if (my === gen) done(my, f.offline, mixed);
  };

  let picked = 0;
  /** Counts the plan's changes: a menu's rows follow it. */
  let planGen = 0;
  /**
   * A pick: the pin and its name chip, the map flies there and – once it is there, drawn, no wait window
   * stands, and it was not moved by hand on the way (the app's SharedPlaceMenu) – the pin's menu opens by itself. [fly] false: the pin again where the map is, its menu
   * at once; [pinOnly]: only the pin and its chip (TakenPin) – the menu opens on a click as usual.
   */
  const pick = (h: Hit, fly = true, pinOnly = false) => {
    gen++; // a search still running (online results after 350 ms) must not open the list again over the menu
    spin(false);
    if (timer) clearTimeout(timer);
    results.hidden = true;
    removePin();
    const my = ++picked;
    const pinEl = candidateMarker();
    pinEl.addEventListener('click', (e) => { e.stopPropagation(); void openPinMenu(h); });
    marker = new maplibregl.Marker({ element: pinEl, anchor: 'bottom', offset: [0, TIP_MARGIN] }).setLngLat([h.lon, h.lat]).addTo(host.map);
    const chipEl = pinChip(h.title);
    chipEl.addEventListener('click', (e) => { e.stopPropagation(); void openPinMenu(h); });
    chip = new maplibregl.Marker({ element: chipEl, anchor: 'top', offset: [0, CHIP_GAP] }).setLngLat([h.lon, h.lat]).addTo(host.map);
    chipHit = h;
    nameHeld = !pinOnly; showName();
    void updateJoin();
    if (fly) host.placeShown?.(h.lat, h.lon);
    if (pinOnly) return;
    if (!fly) { void openPinMenu(h); return; }
    // the camera: the place in the free room (beside the sheet / above it), on a wide screen low enough for the menu
    // above it. Not keepFollow – this ends following my position (CLAUDE.md map camera). padding 0 resets one an earlier
    // move may have left behind.
    const map = host.map, c = map.getContainer(), w = c.clientWidth, hh = c.clientHeight;
    const [tx, mid] = pointTarget(host.fitPadding(), w, hh, 0, false);
    const room = host.menuRoom(tx);
    const ty = phone() ? mid : Math.max(room.top, Math.min(room.bottom - underTip(), room.top + pinSizes().gap + PIN_HEAD + MENU_ROOM));
    let byHand = false;
    const hand = () => { byHand = true; };
    const events = ['mousedown', 'touchstart', 'wheel'] as const;
    for (const e of events) map.on(e, hand);
    let since = 0, painted = false;
    let rows: Promise<PinRows> | undefined, rowsFor = -1, ready = false;
    const arrived = () => {
      const current = my === picked && !!marker, now = performance.now();
      if (!since) { map.once('render', () => { painted = true; }); map.triggerRepaint(); }
      if (!since || host.waiting()) since = now;
      if (current && !byHand && !popup && card.hidden) {
        // the rows first, so nothing is waited for between "the map is there" and the menu; a changed plan asks afresh
        if (rowsFor !== planGen) {
          rowsFor = planGen; ready = false;
          const asked = rows = host.pinMenu(h), done = () => { if (rows === asked) ready = true; };
          asked.then(done, done); // a failure is said in openPinMenu
        }
        // its map is still loading: the menu comes with it, never over an empty map. Before the first frame here the map
        // still has the tiles it left, all of them loaded
        if (host.waiting() || map.isMoving() || (!(painted && ready && map.areTilesLoaded()) && now - since < DRAWN_MS)) {
          setTimeout(arrived, 100);
          return;
        }
      }
      for (const e of events) map.off(e, hand);
      if (my !== picked || !marker) return; // a newer pick, a close or Cancel came first
      if (popup || !card.hidden) return; // the pin was clicked meanwhile: its menu is open
      if (byHand) { nameHeld = false; showName(); console.info('[search] found place: menu not opened – map moved by hand'); return; }
      void openPinMenu(h, rows);
    };
    const flyTo = (center: maplibregl.LngLatLike, zoom: number, offset?: [number, number]) =>
      map.flyTo({ center, zoom, ...(offset && { offset }), padding: NO_PADDING, duration: flightMs(map, center, zoom, 700) });
    // a park with its area (its extent): the whole park in the free room (captain – who looks for a park
    // wants to see it, not a corner at zoom 14); the pin at its point stays
    const ext = h.extent;
    const cam = ext && ext.every(Number.isFinite) && ext[2] > ext[0] && ext[3] > ext[1]
      ? map.cameraForBounds([[ext[0], ext[1]], [ext[2], ext[3]]], { padding: host.fitPadding(), maxZoom: 14 }) : undefined;
    if (cam?.center && cam.zoom != null) flyTo(cam.center, cam.zoom);
    else flyTo([h.lon, h.lat], Math.max(map.getZoom(), 14), offsetTo(tx, ty, w, hh));
    if (map.isMoving()) map.once('moveend', arrived); else arrived();
  };

  /** The open menu: a popup at the pin (above / under it) or the bottom card; [menuGen] drops a menu still being built. */
  let popup: maplibregl.Popup | null = null;
  let menuGen = 0;
  let menuAt: Hit | null = null;
  /** The pin's menu: its rows from the page ([asked]: already asked for), placed once per opened menu (pinmenu.ts – the app's PinMenuPlace). */
  const openPinMenu = async (h: Hit, asked?: Promise<PinRows>) => {
    closeMenu(false); host.closeMapMenu();
    const my = ++menuGen;
    nameHeld = true; showName();
    let rows: PinRows;
    try { rows = await (asked ?? host.pinMenu(h)); } catch (e) { if (my === menuGen) { nameHeld = false; showName(); } console.warn('[Problems] WARN search: the found place\'s menu not built', e); return; }
    if (my !== menuGen || chipHit !== h) return; // closed, another pick or the pin removed meanwhile
    host.closeMapMenu(); // one opened while the rows were asked for
    try { showMenu(h, rows, null); } finally { nameHeld = false; showName(); }
  };
  /** The rows in the app's order (PinMenuItems), then placed: [decided] keeps the place of a menu that is open already. */
  const showMenu = (h: Hit, rows: PinRows, decided: PinMenuDecision | null) => {
    // the pin goes, the plan and the map stay as they are (the app's cancelFoundPlace, Chriss)
    const cancel: MenuItem = { key: 'REMOVE_PIN', icon: 'close', label: t('common_cancel'), act: removePin };
    // an add takes the place: its pin goes (the app: the mark stays until the place is added)
    const adds = (m: MenuItem): MenuItem => ({ ...m, act: (b) => { removePin(); m.act(b); } });
    const items = placeItems(rows, cancel, adds);
    const map = host.map, c = map.getContainer();
    const at = map.project([h.lon, h.lat]);
    const { top, bottom } = host.menuRoom(at.x);
    const tip = at.y, head = tip - PIN_HEAD;
    menuAt = h;
    let decision: PinMenuDecision;
    if (decided?.kind === 'CARD') decision = decided;
    else {
      const p = pinPopup(holdMenu(rows.head, items, close), decided?.kind === 'BELOW' ? 'BELOW' : 'ABOVE', h);
      // the room under the tip for the name chip when the map moves (it shows again when the menu closes); where that
      // leaves no room above, the app's own TIP_ROOM – close() then moves the chip clear
      const mh = p.getElement().offsetHeight;
      decision = decided ?? [decidePinMenu(head, tip, mh, top, bottom, pinSizes().gap, underTip())].map((d) =>
        d.kind === 'ABOVE' ? d : decidePinMenu(head, tip, mh, top, bottom))[0];
      if (!decided) console.info(`[search] found place menu: ${decision.kind}${decision.panPx ? `, map moved ${decision.panPx} px` : ''} (menu ${p.getElement().offsetHeight} px, map ${Math.round(top)}..${Math.round(bottom)} px)`);
      if (decision.kind === 'ABOVE') { popup = p; if (decision.panPx) map.panBy([0, -decision.panPx], { duration: 300 }); return; }
      p.remove();
      if (decision.kind === 'BELOW') { popup = pinPopup(holdMenu(rows.head, items, close), 'BELOW', h); return; }
    }
    // B: the same rows as a card at the bottom, the name and address on top; the map moves up so the pin stays visible
    const addr = h.address ? `<span class="muted small addr">${esc(h.address)}</span>` : '';
    card.replaceChildren(holdMenu(rows.head.replace(/<\/span>$/, addr + '</span>'), items, close));
    card.classList.add('pinmenucard', 'opens');
    card.style.maxHeight = `${Math.max(120, c.clientHeight - top - 24)}px`; // a low window: it scrolls, never under the top bar
    const was = !card.hidden;
    card.hidden = false;
    if (!was) host.cardShown?.(true);
    if (decided) return;
    // the pin stays visible above the card (once) – the card's top counts where it lies under the pin (the app's card
    // spans the width; the planner's on a wide screen stands beside the plan sheet), else the free map's bottom
    const cb = card.getBoundingClientRect(), mb = c.getBoundingClientRect(), x = map.project([h.lon, h.lat]).x + mb.left;
    const under = x >= cb.left - PIN_HALF_W && x <= cb.right + PIN_HALF_W;
    const pan = cardPan(head, tip, under ? Math.min(cb.top - mb.top, bottom) : bottom, top, underTip());
    if (pan) map.panBy([0, -pan], { duration: 300 });
  };
  /** The menu as a popup above the pin's head (A) or under its tip; it moves with the map. */
  const pinPopup = (el: HTMLElement, kind: 'ABOVE' | 'BELOW', h: Hit) =>
    new maplibregl.Popup({ anchor: kind === 'ABOVE' ? 'bottom' : 'top', offset: kind === 'ABOVE' ? [0, -(PIN_HEAD + pinSizes().gap)] : [0, pinSizes().gap],
      closeButton: false, closeOnClick: false, maxWidth: '320px', className: 'holdpopup pinmenu opens' })
      .setDOMContent(el).setLngLat([h.lon, h.lat]).addTo(host.map);
  // the place leaves the visible map: its menu closes (the app's onGone)
  host.map.on('move', () => {
    if (!popup || !menuAt) return;
    const c = host.map.getContainer(), p = host.map.project([menuAt.lon, menuAt.lat]);
    if (p.x < 0 || p.y < 0 || p.x > c.clientWidth || p.y > c.clientHeight) close();
  });

  /** The pin's dashed preview line to where adding it would join the route (the app's candidateJoin). */
  const updateJoin = async () => {
    const h = chipHit;
    if (!h) return;
    const pv = await host.engine.placePreview(host.points(), h.lat, h.lon).catch(() => null); // expected: comfort only – no dashed line
    if (chipHit !== h) return;
    setJoin(host.map, pv?.join && pv.existing == null ? [[h.lon, h.lat], [pv.join[1], pv.join[0]]] : null);
  };

  /** Closes the menu (popup or bottom card); the pin and its name chip stay – the chip clear of the footer / sheet. */
  const close = () => closeMenu(true);
  /** [clear]: the map moves the shown chip clear (not when the pin goes or its menu opens again at once). */
  const closeMenu = (clear: boolean) => {
    menuGen++; // a menu still being built must not open afterwards
    const shown = popup != null || !card.hidden;
    popup?.remove(); popup = null; menuAt = null;
    const was = !card.hidden;
    card.hidden = true; card.replaceChildren(); card.classList.remove('pinmenucard', 'opens'); card.style.maxHeight = '';
    nameHeld = false; showName();
    if (was) host.cardShown?.(false);
    if (shown && clear) queueMicrotask(chipClear); // after the row's act: an add takes the pin away, nothing to move
  };
  /**
   * The name chip shows again under the pin: where it would lie under the footer (credits) or the sheet, the map moves
   * up just so far – never so far that the pin's head goes under the top bar (CI 2026-11-16: the taller menu with
   * Merken / Zuhause left the pin low on a phone, its chip under the credits).
   */
  const chipClear = () => {
    const h = chipHit, el = chip?.getElement();
    if (!h || !el || popup || !card.hidden) return; // the pin gone, or a menu open again
    const map = host.map, at = map.project([h.lon, h.lat]);
    if (at.x < 0 || at.y < 0 || at.x > map.getContainer().clientWidth || at.y > map.getContainer().clientHeight) return; // out of view
    const { top, bottom } = host.menuRoom(at.x);
    const chipBottom = at.y + CHIP_GAP + Math.max(CHIP_H, el.offsetHeight) + 4;
    const up = Math.min(chipBottom - bottom, at.y - PIN_HEAD - top);
    if (up < 1) return;
    console.info(`[search] found place: its name chip moved clear of the footer / sheet, map moved ${Math.round(up)} px`);
    map.panBy([0, up], { duration: 300 });
  };
  card.addEventListener('keydown', (e) => { if (e.key === 'Escape') removePin(); });

  // a pasted text is a submitted search (the app's SearchState.pasted); its input event follows the paste event
  let pasted = false;
  q.addEventListener('paste', () => { pasted = true; });
  q.addEventListener('input', () => { run(); if (pasted) { pasted = false; void submit(); } });
  // the chips and the kept places to start from; opened again (the list was closed): five favourites again
  q.addEventListener('focus', () => { host.closeMapMenu(); if (!q.value.trim() && !category) { if (results.hidden) { allFavourites = false; opening = true; } run(); } });
  // a place kept or let go (also in another tab) while the empty search shows: its lists follow
  host.kept.onChange(() => { if (!results.hidden && !q.value.trim() && !category) void renderStart(++gen); });
  q.addEventListener('keydown', (e) => { if (e.key === 'Escape') { q.value = ''; run(); } else if (e.key === 'Enter') void submit(); });
  clear.onclick = () => { q.value = ''; run(); q.focus(); };
  return { close, isOpen: () => popup != null || !card.hidden, removePin, planChanged: () => { planGen++; void updateJoin(); },
    showPin: (h: Hit) => { pick(h, false, true); }, hasPin: () => marker != null };
}

/** A wide screen's room kept above the place for its menu when the map flies there (a menu of 4–5 rows, its head 2 lines). */
const MENU_ROOM = 300;

/**
 * The found place's pin (the app's map/CandidateMarker, owner 2026-11-02 – replaces the dashed ring with "+"): a search
 * hit not yet in the route is a route-blue teardrop with a white outline and a white dot, its tip exactly on the place
 * (head 11, tip → head centre 34, outline 2, dot 4.2, a soft shadow 1.2 right / down). Its name is the chip under it.
 */
const ROUTE_BLUE = '#1E3FAE';
const HEAD = 11, TIP = 34, OUTLINE = 2, DOT = 4.2, SHADOW = 1.2;
/** From the bottom edge of the pin's box up to its tip (the app's TIP_MARGIN_DP). */
export const TIP_MARGIN = SHADOW + OUTLINE + 1;
const PIN_W = 2 * (HEAD + OUTLINE) + 2 * SHADOW + 2, PIN_H = TIP + HEAD + OUTLINE + TIP_MARGIN + 1;
function pinPath(x: number, y: number): string {
  const h = HEAD, l = TIP;
  return `M${x} ${y}C${x - 0.35 * h} ${y - 0.42 * l} ${x - h} ${y - 0.62 * l} ${x - h} ${y - l}`
    + `A${h} ${h} 0 0 1 ${x + h} ${y - l}C${x + h} ${y - 0.62 * l} ${x + 0.35 * h} ${y - 0.42 * l} ${x} ${y}Z`;
}
function candidateMarker(): HTMLElement {
  const el = document.createElement('div');
  el.className = 'candidate';
  const x = PIN_W / 2, y = PIN_H - TIP_MARGIN;
  el.innerHTML = `<svg width="${PIN_W}" height="${PIN_H}" viewBox="0 0 ${PIN_W} ${PIN_H}" aria-hidden="true">
    <path d="${pinPath(x + SHADOW, y + SHADOW)}" fill="#000" fill-opacity=".25"/>
    <path d="${pinPath(x, y)}" fill="${ROUTE_BLUE}" stroke="#fff" stroke-width="${OUTLINE * 2}" stroke-linejoin="round" paint-order="stroke"/>
    <circle cx="${x}" cy="${y - TIP}" r="${DOT}" fill="#fff"/></svg>`;
  return el;
}

/** The chip's name: longer than 20 characters ends in "…" (the app's PinChipRules.label). */
export function pinChipLabel(name: string): string {
  const n = name.trim();
  return n.length <= 20 ? n : n.slice(0, 19).trimEnd() + '…';
}
/** Gap from the tip to the chip's top. */
const CHIP_GAP = 6;
/** The chip's height and half its widest (its min-height / max-width, style.css .pinchip). */
const CHIP_H = 48;
export const PIN_CHIP_HALF_W = 120;
/**
 * Room kept under the pin's tip when the map moves it: the app's TIP_ROOM_DP, but at least the name chip under it – it
 * shows again when the menu closes and must not end up under the footer (credits) or the sheet.
 */
const underTip = () => Math.max(pinSizes().tipRoom, CHIP_GAP + CHIP_H + 4);
/** From the pin's tip up to the top of its head (the app's CandidateMarker.PIN_HEIGHT_DP). */
const PIN_HEAD = TIP + HEAD + OUTLINE;
/** Half the pin's width. */
const PIN_HALF_W = HEAD + OUTLINE;
/**
 * The found place's name under its pin, "Name ›" (the app's MapOverlays.PinChip – since 2026-11-13 the name only: the
 * pick opens the pin's menu itself, owner "A mit Ausweich B"): one ≥ 48 px button that opens the menu again after
 * Escape / a click elsewhere; hidden while the menu is open. Long names end in "…".
 */
function pinChip(name: string): HTMLElement {
  const d = document.createElement('button');
  d.className = 'pinchip';
  d.setAttribute('aria-label', t('plan_pin_chip_desc', name));
  d.innerHTML = `<b>${esc(pinChipLabel(name))}</b>${icon('chevronRight', 20)}`;
  return d;
}

/**
 * The candidate's preview line (the app's MapController join line): thin (2.5), dashed (2 / 2 line widths), route blue,
 * from the marker to where adding it would join the route; null removes it. Over the route (the route points are markers).
 */
const JOIN = 'candidate-join';
let joinLine: [number, number][] | null = null;
function setJoin(map: maplibregl.Map, line: [number, number][] | null) {
  joinLine = line;
  const data: GeoJSON.FeatureCollection = { type: 'FeatureCollection',
    features: line ? [{ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: line } }] : [] };
  const src = map.getSource(JOIN) as maplibregl.GeoJSONSource | undefined;
  if (src) { src.setData(data); return; }
  if (!line) return;
  // as soon as the style takes it (isStyleLoaded() is false while tiles load – the line was dropped then)
  try { map.addSource(JOIN, { type: 'geojson', data }); } catch { map.once('styledata', () => setJoin(map, joinLine)); return; } // expected: style not done loading – drawn once it is
  map.addLayer({ id: JOIN, type: 'line', source: JOIN, layout: { 'line-cap': 'round' },
    paint: { 'line-color': ROUTE_BLUE, 'line-width': 2.5, 'line-dasharray': [2, 2] } });
}

