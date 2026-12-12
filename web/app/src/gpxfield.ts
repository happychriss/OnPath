// The GPX track's field on the map (variant A, Chriss 2026-12-09 21:02 – planner only, the app shows no GPX track):
// while a track lies under the plan, a card at the map's top right holds the labelled switch „GPX-Track“ and the legend
// (the track, the plan, the stretches where the track differs from the plan – captain: no „(Datei)“, no „immer obenauf“,
// one sees that). Field B (Chriss 2026-12-10 22:27): a second switch „Geplanter Weg“ hides / shows the plan for good, a
// hint names the Space bar held for a short look (where there is a keyboard). On a phone it folds to a
// pill with the switch, under the search / tool card on the left – the undo pill keeps the right; nothing covers the card.
// gpximport.ts owns the track and its layers; this file only draws the field and reports the switch.

/** The colours of the track's lines (gpximport.ts paints them; the legend shows the same). */
export const TRACK_UNDER = '#4D4D4D';
export const TRACK_DEV = '#C62828';
export const PLAN_LINE = '#1E3FAE';

export interface GpxFieldTexts { title: string; plan: string; spaceHint: string; legendTrack: string; legendPlan: string; legendDev: string }

const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);
const swatch = (colour: string, width: number) =>
  `<svg width="28" height="10" aria-hidden="true"><line x1="2" y1="5" x2="26" y2="5" stroke="${colour}" stroke-width="${width}" stroke-linecap="round"/></svg>`;
const phone = () => matchMedia('(max-width: 700px)').matches;

/** The Space bar as a key cap in [hint] (its %1$s) – the hint string is the page's own text, the key name escaped. */
export function spaceHint(hint: string, key: string): string {
  return esc(hint).replace('%1$s', `<kbd>${esc(key)}</kbd>`);
}

/**
 * Shows the field for a track ([on] = the track is drawn); [toggled] gets the switch's new state. Calling it again
 * updates the switch; [removeGpxField] takes it away.
 */
export function showGpxField(texts: GpxFieldTexts, on: boolean, toggled: (on: boolean) => void,
  planOn = true, planToggled?: (on: boolean) => void, track = true) {
  const stage = document.getElementById('stage');
  if (!stage) return;
  let f = document.getElementById('gpxField');
  if (!f) {
    f = document.createElement('div');
    f.id = 'gpxField';
    f.className = 'gpxfield';
    f.innerHTML = `<div class="gfhead">${swatch(TRACK_UNDER, 5)}<span class="gftitle" id="gpxFieldTitle">${esc(texts.title)}</span>
        <button id="toggleTrack" class="gfswitch" role="switch" aria-labelledby="gpxFieldTitle"></button></div>
      <div class="gfhead gfplan">${swatch(PLAN_LINE, 5)}<span class="gftitle" id="gpxFieldPlan">${esc(texts.plan)}</span>
        <button id="toggleRoute" class="gfswitch" role="switch" aria-labelledby="gpxFieldPlan"></button></div>
      ${matchMedia('(pointer: fine)').matches ? `<div class="gfhint">${texts.spaceHint}</div>` : ''}
      <div class="gflegend">
        <div class="gfrow gftrack">${swatch(TRACK_UNDER, 6)}<span>${esc(texts.legendTrack)}</span></div>
        <div class="gfrow">${swatch(PLAN_LINE, 5)}<span>${esc(texts.legendPlan)}</span></div>
        <div class="gfrow gftrack">${swatch(TRACK_DEV, 4)}<span>${esc(texts.legendDev)}</span></div></div>`;
    stage.append(f);
    window.addEventListener('resize', place);
  }
  const sw = f.querySelector<HTMLButtonElement>('#toggleTrack')!;
  sw.setAttribute('aria-checked', String(on));
  sw.onclick = () => toggled(sw.getAttribute('aria-checked') !== 'true');
  f.classList.toggle('off', !on);
  f.classList.toggle('notrack', !track); // design/route-switch: only the route's switch while no GPX track lies under it
  f.querySelector('#gpxFieldPlan')!.textContent = texts.plan;
  const rs = f.querySelector<HTMLButtonElement>('#toggleRoute')!;
  rs.setAttribute('aria-checked', String(planOn));
  rs.onclick = () => planToggled?.(rs.getAttribute('aria-checked') !== 'true');
  place();
}

export function removeGpxField() {
  document.getElementById('gpxField')?.remove();
  window.removeEventListener('resize', place);
}

/** Phone: under the search / tool card (its height changes with the font size), never over it. */
function place() {
  const f = document.getElementById('gpxField'), bar = document.getElementById('topbar'), stage = document.getElementById('stage');
  if (!f) return;
  if (!phone() || !bar || !stage) { f.style.top = ''; return; }
  f.style.top = `${bar.getBoundingClientRect().bottom - stage.getBoundingClientRect().top + 16}px`;
}
