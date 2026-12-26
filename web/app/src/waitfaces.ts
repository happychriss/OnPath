// The three faces of waiting (Chriss 2026-11-29, docs/team/items/2026-11-29-three-ways-of-waiting.md; F-PLAN-32): almost at
// once nothing, a few seconds the loop – ONE white pill with a spinner in the middle of the visible map, in the words of
// the box that would follow –, longer the box (the wait window, loadoverlay.ts; the round trips' box, suggest.ts). Never
// two signs at once. The app's WaitPillHost / WaitPill (ui/progress/WaitPill.kt, mirrored – web/parity.json) on the app's
// own rule and limits (WaitForm, WaitPillPlace – web-ready, asked through the engine: waitengine.ts). The page holds no
// number of its own: what shows and where the pill stands come from the engine.
import { waitForm, waitLimits, waitPillTop } from './waitengine';
import { FloatCard, blockTaps, cancelButton } from './floatcard';

/** One thing the user waits for on the map. */
export interface WaitSource {
  /** The words of its box (null = nothing to say yet: no pill). */
  text: () => string | null;
  /** Its box opens (the source draws it); none = the loop only (a hold measured on the paths, the app's holdMeasuring). */
  box?: () => void;
  /** The box is up (then nothing else shows). */
  boxShown?: () => boolean;
  /** The wait stands (offline, the server busy): its box comes after WaitForm.PAUSE_MS (WaitForm.of(…, paused = true) – the app's MapLoadModal). */
  paused?: () => boolean;
  /** A map the user waits for (the app's MapLoadUi.asked): its box at 1 s (WaitForm.MAP_MS), no pill before it. */
  map?: () => boolean;
}

/** Clear of the own position (its ring and arrow) – the app's DOT_GAP, 28 dp. */
const DOT_GAP = 28;
/** How often the page looks (a frame of the 0.4 s limit; the limits themselves are the engine's). */
const LOOK_MS = 100;

export class WaitFaces {
  private waits = new Map<string, { since: number; src: WaitSource; boxed: boolean }>();
  private order: string[] = [];
  private timer = 0;
  private el: HTMLElement | null = null;

  /**
   * [area]: the visible map (its middle x, top and bottom in viewport px); [dot]: the own position on screen (null =
   * none); [menu]: a menu stands on the map – no loop over it; [question]: a box or a question is open – nothing beside it.
   */
  constructor(private area: () => { x: number; top: number; bottom: number }, private dot: () => { x: number; y: number } | null,
    private menu: () => boolean, private question: () => boolean) {}

  /** [id] begins (a running one keeps its start: its clock is not set back). [since]: when it began (default now). */
  start(id: string, src: WaitSource, since = performance.now()) {
    const w = this.waits.get(id);
    if (w) { w.src = src; } else { this.waits.set(id, { since, src, boxed: false }); this.order.push(id); }
    if (!this.timer) this.timer = window.setInterval(() => this.look(), LOOK_MS);
    this.look();
  }

  /** [id] is over. */
  stop(id: string) {
    if (!this.waits.delete(id)) return;
    this.order = this.order.filter((o) => o !== id);
    this.look();
  }

  /** How long [id] has lasted (ms; −1 = not running) – for the tests. */
  waited(id: string) { const w = this.waits.get(id); return w ? performance.now() - w.since : -1; }

  /** The pill's words now ('' = no pill) – for the tests. */
  get pill() { return this.el && !this.el.hidden ? this.el.querySelector('.wptext')!.textContent ?? '' : ''; }

  private look() {
    if (!this.waits.size) { clearInterval(this.timer); this.timer = 0; this.hide(); return; }
    const now = performance.now();
    const lim = waitLimits();
    let words: string | null = null;
    let anyBox = false;
    for (const id of this.order) {
      const w = this.waits.get(id)!;
      const ms = now - w.since;
      // the box: from the app's BOX_MS (also over a menu – WaitForm.of), a paused wait (offline, the server busy) after PAUSE_MS
      if (!w.boxed && w.src.box) {
        const f = waitForm(ms, false, false, false, !!w.src.paused?.(), !!w.src.map?.());
        if (f === 'BOX') { w.boxed = true; w.src.box(); }
      }
      if (w.src.boxShown?.()) anyBox = true;
    }
    if (!anyBox) {
      // the loop: the app's WaitPillHost – its form short of the box (min(waited, BOX_MS − 1)), not over a menu, not
      // beside a question; the first wait that has words says them
      const menu = this.menu(), question = this.question();
      for (const id of this.order) {
        const w = this.waits.get(id)!;
        if (w.src.boxShown?.()) continue;
        const ms = lim ? Math.min(now - w.since, lim[1] - 1) : now - w.since;
        if (waitForm(ms, false, menu, question, false, !!w.src.map?.()) !== 'LOOP') continue;
        const tx = w.src.text();
        if (tx) { words = tx; break; }
      }
    }
    if (words) this.show(words); else this.hide();
  }

  private show(text: string) {
    let el = this.el;
    if (!el) {
      el = this.el = document.createElement('div');
      el.id = 'waitpill';
      el.className = 'waitpill';
      el.setAttribute('role', 'status');
      el.setAttribute('aria-live', 'polite');
      el.innerHTML = '<span class="wpspin" aria-hidden="true"></span><span class="wptext"></span>';
      document.body.append(el);
    }
    el.hidden = false;
    const t = el.querySelector('.wptext')!;
    if (t.textContent !== text) t.textContent = text;
    const a = this.area();
    const r = el.getBoundingClientRect();
    // the app's WaitPillPlace: the middle of the visible map, above (or below) the own position when it would cover it
    const top = waitPillTop(a.top, a.bottom, 2 * a.x, r.width, r.height, this.dot(), DOT_GAP);
    if (top < 0) { this.hide(); return; }
    el.style.left = `${Math.round(a.x)}px`;
    el.style.top = `${top}px`;
  }

  private hide() { if (this.el) this.el.hidden = true; }
}

/**
 * The round-trip search's box (the app's SuggestWaitWindow: from the faces' 5 s, „Rundtouren werden gesucht“, Cancel – owner
 * 2026-11-19 „könnte auch als Overlay kommen mit der Option Abbrechen“): the floating card (floatcard.ts) with ONE bar – the
 * routing data's bytes while they load (the app's line „Wegedaten werden geladen …“), else the calm running bar (the page
 * measures no phase of the search: no number) –, Cancel. Before it, from the search's start, the map takes no press (the
 * app's PressBlocker).
 */
export class SuggestWaitBox {
  private card: FloatCard | null = null;
  private block: HTMLElement | null = null;
  private title = '';
  private cancelText = '';

  constructor(private mapBox: () => HTMLElement) {}

  get shown() { return !!this.card; }

  /** The search begins: the map takes no press. */
  begin() {
    if (this.block) return;
    const b = this.block = document.createElement('div');
    b.className = 'suggestblock';
    blockTaps(b);
    this.mapBox().append(b);
  }

  /** The box opens (the faces' 5 s): [title], [cancel] = the search's Cancel. */
  open(title: string, cancelText: string, cancel: () => void) {
    if (this.card) return;
    this.title = title; this.cancelText = cancelText;
    this.card = new FloatCard('suggestwait', cancel);
    this.progress(null, null);
    this.card.open();
    this.card.modal(true);
  }

  /** What is measured: the routing data's share loaded (0..1; null = nothing measured – the running bar) and its line. */
  progress(fraction: number | null, line: string | null) {
    this.card?.set({ title: this.title, bar: { percent: 0, pieces: 1, filled: fraction ?? 0, running: fraction == null ? 0 : -1 },
      status: line ?? undefined, button: cancelButton(this.cancelText) });
  }

  /** The search is over (cards, failure, Cancel): box and the map's block go. */
  end() {
    this.card?.close(); this.card = null;
    this.block?.remove(); this.block = null;
  }
}
