// The floating card (owner 2026-12-26, docs/design/ui-style.md): the planner's twin of the app's ui/common/FloatCard.kt + FloatLayer.kt –
// one look for every window that comes over the page by itself. From the top: the title with the one number that matters beside
// it, the bar, one status line, what else is to say, a question that folds out its answer, above the button what it does.
// On a computer it stands in the optical middle of the whole browser window and fades in there (owner 2026-12-26: „vom linken
// Bildschirmrand zum rechten, von oben und unten“); at phone width it comes from below like the app's: out of the sheet when
// one is there – the paper stays, its top edge glides to the new height – else it slides up. The sheet under it is only
// covered: it keeps its points, its scroll and its open row. No veil darkens the page while something loads.
import { t } from './i18n';

export interface FloatBar { percent: number; paused?: boolean; pieces?: number; filled?: number; /** the piece with the calm indeterminate bar (-1 = none) */ running?: number }
export interface FloatUi {
  title: string;
  /** A sign before the title only where something is wrong (svg). */
  sign?: string;
  /** The number beside the title („Noch ca. 7 Min.“). */
  time?: string;
  bar?: FloatBar;
  /** The status line: how much it is, else what runs now. */
  status?: string;
  text?: string;
  question?: string; answer?: string;
  /** Above the button: what it does. */
  hint?: string;
  /** Its one button; 'out' = the way out (grey), 'go' = on (green); null = none (its last moment). */
  button: { label: string; tone: 'go' | 'out' } | null;
  /** The way out beside „OK“ (a new map: „Abbrechen“ stops it). */
  stop?: string;
}

const MS = 250;
/** The part of the way in which the old content goes (the app's Floats.FADE). */
const FADE = 0.3;
const GLIDE = 'cubic-bezier(.4,0,.2,1)';
const phone = () => matchMedia('(max-width: 700px)').matches;
const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
const TAPS = ['pointerdown', 'mousedown', 'touchstart', 'click', 'dblclick', 'contextmenu', 'wheel'] as const;

/** The way in of a floating card [el] (its paper and its inside), or [back]. */
function move(el: HTMLElement, back: boolean): Animation {
  const go = { duration: MS, direction: back ? 'reverse' : 'normal', fill: 'both' } as const;
  const inside = el.querySelector<HTMLElement>('.wwin')!, paper = el.querySelector<HTMLElement>('.wwpaper')!;
  if (!phone() || el.classList.contains('mid')) return el.animate([{ opacity: 0 }, { opacity: 1 }], { ...go, easing: 'ease-out' });
  const at = el.getBoundingClientRect();
  const under = document.getElementById('sheet'), sheet = under?.getBoundingClientRect();
  if (!under || !sheet || sheet.height < 40 || sheet.top >= innerHeight - 20)
    return el.animate([{ transform: `translateY(${innerHeight - at.top}px)` }, { transform: 'none' }], { ...go, easing: GLIDE });
  // the sheet stands until the paper over it is opaque: the map never shines through, no edge of it stands above the card
  under.animate([{ opacity: 1 }, { opacity: 1, offset: FADE }, { opacity: 0, offset: FADE + 0.15 }, { opacity: 0 }], { ...go, fill: 'none' });
  const from = `${Math.round(sheet.top - at.top)}px`;
  // its content never shows above the paper that still grows
  const cut = `inset(${Math.max(0, Math.round(sheet.top - at.top))}px 0 0 0)`;
  paper.animate([{ top: from, opacity: 0 }, { top: from, opacity: 1, offset: FADE, easing: GLIDE }, { top: '0px', opacity: 1 }], go);
  return inside.animate([{ opacity: 0, clipPath: cut }, { opacity: 0, clipPath: cut, offset: FADE, easing: GLIDE }, { opacity: 1, clipPath: 'inset(0 0 0 0)' }], go);
}

/**
 * Shows the question [d] (`dialog.float`, its content [html]) on the floating card: the same surface, way and place as
 * [FloatCard], above the keyboard while one types. [d] with the class `mid` stands in the middle at phone width too: what cannot be
 * taken back (red button), and My tours, Share and the pairing's QR code (Chriss 2026-12-27: „wie vorher“). Closing it stays the dialog's own matter; it leaves the page by itself.
 */
export function floatDialog(d: HTMLDialogElement, html: string) {
  d.classList.add('float');
  d.innerHTML = `<div class="wwpaper"></div><div class="wwin">${html}</div>`;
  // the browser lays its keyboard over the page: the card stands on its edge
  const vv = window.visualViewport;
  const keyboard = () => d.style.setProperty('--kb', `${Math.max(0, Math.round(innerHeight - vv!.height - vv!.offsetTop))}px`);
  if (vv) { vv.addEventListener('resize', keyboard); vv.addEventListener('scroll', keyboard); keyboard(); }
  // the window before it goes for this one (plans.ts dialog), or waits behind it: the paper stands, nothing moves twice
  const swap = !!document.querySelector('dialog.float.behind') || [...document.querySelectorAll<HTMLDialogElement>('dialog.float:not(.going)')].some((o) => o !== d && !o.open);
  if (still() || swap) d.classList.add('still');
  d.showModal();
  if (phone() && !d.classList.contains('mid')) document.body.classList.add('floatover');
  // done, the way in lets go: its transform and clip would hold a fixed menu inside the card
  if (!still() && !swap) { const way = move(d, false); way.finished.then(() => way.cancel(), () => { /* expected: closed meanwhile */ }); }
  d.addEventListener('close', () => {
    vv?.removeEventListener('resize', keyboard); vv?.removeEventListener('scroll', keyboard);
    const covered = () => { if (!document.querySelector('dialog.float[open], .waitwin:not(.going)')) document.body.classList.remove('floatover'); };
    if (still() || document.querySelector('dialog.float[open]')) { covered(); d.remove(); return; }
    d.classList.add('going'); // no question any more: closed, takes nothing, only its picture goes
    d.setAttribute('aria-hidden', 'true');
    d.querySelectorAll('[id]').forEach((e) => e.removeAttribute('id'));
    const way = move(d, true);
    covered();
    way.finished.catch(() => { /* expected: cancelled by the browser – it goes all the same */ }).finally(() => d.remove());
  });
}

/** Takes every tap, drag and wheel on [el]: nothing under it gets one. */
export function blockTaps(el: HTMLElement) {
  el.setAttribute('aria-hidden', 'true');
  for (const ev of TAPS) el.addEventListener(ev, (e) => { e.preventDefault(); e.stopPropagation(); }, { passive: false });
}

export class FloatCard {
  readonly el: HTMLElement;
  private veil: HTMLElement | null = null;
  private q = <T extends HTMLElement = HTMLElement>(s: string) => this.el.querySelector<T>(s)!;

  constructor(id: string, onButton: () => void, onStop: () => void = () => {}) {
    const el = this.el = document.createElement('div');
    el.id = id;
    el.className = 'waitwin';
    el.setAttribute('role', 'status');
    el.setAttribute('aria-live', 'polite');
    el.innerHTML = '<div class="wwpaper"></div><div class="wwin"><div class="wwscroll">'
      + '<div class="wwhead"><span class="wwsign" hidden></span><span class="wwtitle"></span><span class="wwleft"></span></div>'
      + '<div class="wwbar" role="progressbar" aria-valuemin="0" aria-valuemax="100"><i></i></div>'
      + '<div class="wwsize"></div><div class="wwline"></div>'
      + '<button type="button" class="wwask" aria-expanded="false" hidden><span></span><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M7.41 8.59 12 13.17l4.59-4.58L18 10l-6 6-6-6z"/></svg></button>'
      + '<div class="wwnote" hidden></div></div><div class="wwhint"></div><div class="wwbtns"><button type="button" class="wwstop" hidden></button><button type="button" class="wwcancel"></button></div></div>';
    this.q('.wwcancel').onclick = onButton;
    this.q('.wwstop').onclick = onStop;
    this.q('.wwask').onclick = () => {
      const open = this.q('.wwask').getAttribute('aria-expanded') !== 'true';
      this.q('.wwask').setAttribute('aria-expanded', String(open));
      this.q('.wwnote').hidden = !open;
    };
  }

  /** What it says, updated in place (a click on its button never falls between two windows). */
  set(u: FloatUi) {
    const text = (s: string, v?: string) => { const e = this.q(s); if (e.textContent !== (v ?? '')) e.textContent = v ?? ''; };
    const sign = this.q('.wwsign');
    sign.hidden = !u.sign;
    if (u.sign && !sign.firstChild) sign.innerHTML = u.sign;
    text('.wwtitle', u.title); text('.wwleft', u.time); text('.wwsize', u.status); text('.wwline', u.text); text('.wwhint', u.hint);
    this.q('.wwask').hidden = !u.question;
    text('.wwask span', u.question); text('.wwnote', u.answer);
    if (!u.question) { this.q('.wwnote').hidden = true; this.q('.wwask').setAttribute('aria-expanded', 'false'); }
    this.bar(u.bar);
    const b = this.q<HTMLButtonElement>('.wwcancel');
    b.hidden = !u.button; this.q('.wwbtns').hidden = !u.button;
    if (u.button) { b.textContent = u.button.label; b.classList.toggle('go', u.button.tone === 'go'); }
    this.q('.wwstop').hidden = !u.stop;
    text('.wwstop', u.stop);
    this.el.classList.toggle('paused', !!u.bar?.paused);
  }

  /** No number beside it (VISION: never a made-up percent); a route in pieces, one per leg, the running one calm when nothing is measured. */
  private bar(b?: FloatBar) {
    const bar = this.q('.wwbar');
    bar.hidden = !b;
    if (!b) return;
    const pieces = b.pieces ?? 0;
    bar.classList.toggle('pieces', pieces > 0);
    if (pieces > 0) {
      bar.removeAttribute('aria-valuenow');
      if (bar.children.length !== pieces || !bar.firstElementChild?.classList.contains('pc')) bar.innerHTML = '<span class="pc"><i></i></span>'.repeat(pieces);
      [...bar.children].forEach((pc, i) => {
        const f = Math.max(0, Math.min(1, (b.filled ?? 0) - i));
        (pc.firstElementChild as HTMLElement).style.width = `${(f * 100).toFixed(1)}%`;
        pc.classList.toggle('run', i === (b.running ?? -1));
      });
      return;
    }
    if (!bar.querySelector(':scope > i')) bar.innerHTML = '<i></i>';
    bar.setAttribute('aria-valuenow', String(b.percent));
    bar.querySelector('i')!.style.width = `${b.percent}%`;
  }

  /** Comes up ([set] was called: its height is known). */
  open() {
    if (this.el.isConnected) return;
    document.body.append(this.el);
    if (phone()) document.body.classList.add('floatover'); // the sheet under it goes (style.css)
    if (still()) return;
    move(this.el, false);
  }


  /** While it is open [on]: nothing else on the page answers – taps, drags, wheel, keys; Escape does nothing, its button is the way out. */
  modal(on: boolean) {
    if (on === !!this.veil) return;
    if (on) {
      this.veil = document.createElement('div');
      this.veil.className = 'waitveil';
      blockTaps(this.veil);
      document.body.append(this.veil);
      document.addEventListener('keydown', this.keys, true);
    } else {
      this.veil!.remove(); this.veil = null;
      document.removeEventListener('keydown', this.keys, true);
    }
  }
  private keys = (e: KeyboardEvent) => {
    const at = e.target instanceof Element ? e.target : null;
    if (at && (this.el.contains(at) || at.closest('#msgcards, dialog[open]'))) return;
    e.preventDefault(); e.stopPropagation();
  };

  /** Goes: the page is free at once, the card fades (glides back into the sheet) behind it. */
  close() {
    this.modal(false);
    const el = this.el;
    if (!el.isConnected) return;
    if (still()) { document.body.classList.remove('floatover'); el.remove(); return; }
    const way = move(this.el, true);
    document.body.classList.remove('floatover'); // [move] still hides the sheet until the paper stands over it
    el.removeAttribute('id'); // it is no window any more
    el.setAttribute('aria-hidden', 'true');
    el.classList.add('going');
    way.finished.catch(() => { /* expected: cancelled by the browser – it goes all the same */ }).finally(() => el.remove());
  }
}

/** The button of a window whose loading goes on without it. */
export const okButton = () => ({ label: t('maps_to_background'), tone: 'go' as const });
/** The button that stops what runs. */
export const cancelButton = (label = t('common_cancel')) => ({ label, tone: 'out' as const });
