// The side panel on wide screens (owner 2026-11-28, proposal v2 „ok, so bauen“): the panel can be slid out like Google Maps' side panel – a tab „‹“ on its right edge, collapsed a
// tab „›“ at the left edge – so the map shows the whole tour. The search sits on top of the panel (Chriss 2026-12-13,
// D2: „da, wo die Route ist“), the tool pill alone in the middle of the map; slid out, the search is a pill top left.
// Phone width keeps the bottom sheet with its steps (sheetstep.ts): no side tab, the search stays in the top bar.
// The collapsed state is remembered in localStorage (a per-browser convenience, like the sheet's step).
import { icon } from './icons';
import { t } from './i18n';

const KEY = 'onpath.sheetHidden';
const phone = () => matchMedia('(max-width: 700px)').matches;
/** From this window width the search is its own pill in the map's middle (style.css body.pills-mid, the same number). */
export const PILLS_MIN = 1200;

export interface SheetPanel {
  /** Collapsed now (wide screens only). */
  readonly hidden: boolean;
  set(hidden: boolean): void;
  /** Puts the search where it belongs now (after a layout change: width, panel shown / hidden by another view). */
  place(): void;
}

/**
 * [sheet] the plan panel, [search] the search box (search.ts mounts into it), [bar] the top bar it comes from with its
 * separator [sep]; [changed] runs after the panel slid in or out (the map refits the whole tour into the freed room).
 */
export function setupSheetPanel(sheet: HTMLElement, search: HTMLElement, bar: HTMLElement, sep: HTMLElement, stage: HTMLElement,
  pill: HTMLElement, changed: () => void): SheetPanel {
  let hidden = false;
  try { hidden = localStorage.getItem(KEY) === '1'; } catch { /* expected: storage blocked – the panel shows */ }
  const tab = document.createElement('button');
  tab.id = 'sheetTab'; tab.className = 'sheettab'; tab.type = 'button';
  tab.setAttribute('aria-controls', 'sheet');
  stage.append(tab);

  function place() {
    const wide = !phone();
    document.body.classList.toggle('sheet-hidden', wide && hidden);
    tab.hidden = !wide;
    tab.innerHTML = icon(hidden ? 'chevronRight' : 'chevronLeft', 20);
    const label = t(hidden ? 'web_sheet_show' : 'web_sheet_hide');
    tab.title = label; tab.setAttribute('aria-label', label); tab.setAttribute('aria-expanded', String(!hidden));
    // a wide screen (Chriss 2026-12-13, D2): the search sits on top of the panel, where the route is built, a clear line
    // under it; the map's tool pill stays in the middle of the free map room (from PILLS_MIN). Slid out, the search is its
    // own pill at the top left beside the tab, the tool pill in the middle of the room right of it. The 3D view keeps its
    // one wide bar (its fly group needs the room), and so does a narrower window with the panel slid out. A phone: in the bar
    const three = document.body.classList.contains('three-d');
    const mid = wide && !three && matchMedia(`(min-width: ${PILLS_MIN}px)`).matches;
    const inPanel = wide && !hidden && getComputedStyle(sheet).display !== 'none';
    const inPill = mid && !inPanel;
    const home = inPanel ? sheet : inPill ? pill : bar;
    if (search.parentElement !== home) {
      if (home === sheet) sheet.prepend(search); else if (home === bar) bar.insertBefore(search, sep); else pill.append(search);
    }
    pill.hidden = !inPill;
    document.body.classList.toggle('pills-mid', mid);
    document.body.classList.toggle('search-in-sheet', inPanel);
  }
  function set(h: boolean) {
    if (h === hidden) return;
    hidden = h;
    try { localStorage.setItem(KEY, h ? '1' : '0'); } catch { /* expected: storage blocked – kept for this page only */ }
    place();
    changed();
  }
  tab.onclick = () => set(!hidden);
  addEventListener('resize', place);
  // another view hides the panel (the big profile, a place card on a phone): the search goes back to the bar meanwhile
  let placing = false;
  new MutationObserver(() => { if (placing) return; placing = true; try { place(); } finally { placing = false; } })
    .observe(document.body, { attributes: true, attributeFilter: ['class'] });
  place();
  return { get hidden() { return hidden; }, set, place };
}
