// One active planner tab per browser (Chriss 2026-12-09: „wie WhatsApp, nur ein aktiver Tab“). The tabs of a browser share
// its storage (saved tours, the pairing, the open route kept for its folder, Zuletzt); two working tabs overwrote each
// other's open route. Now the newest tab takes over: it asks the active tab to hand over (BroadcastChannel), that tab
// keeps its open plan first (the folder's draft – [host.flush]), stops writing anything (no sync, no Save, no pairing –
// [host.stopped]) and lets go of the Web Lock; the new tab gets the lock and only then reads the draft. A tab that does not
// answer in [HAND_OVER_MS] (frozen in the background) loses the lock by force – its draft is current anyway (every change
// stores it). „Hier weiterarbeiten“ in the old tab reloads it without its address, so it takes over the same way.
// The undo history deliberately stays with its tab and is not handed over: the plan itself goes over whole (every point,
// unsaved changes included), so no point is lost – only the steps back to earlier versions start fresh in the new tab.
// Without BroadcastChannel or Web Locks (old browsers) every tab stays active, as before.
import { problem } from './diag';

const LOCK = 'onpath-planner-active';
const HAND_OVER_MS = 5_000;

export interface OneTabHost {
  /** Keep the open plan (with its unsaved changes) where the next tab reads it. */
  flush(): Promise<void>;
  /** This tab is not the active one any more: write nothing from now on, show the line. */
  stopped(): void;
}

export interface OneTab {
  /** Resolves once this tab is the active one; [tookOver] = another tab was active and handed over. */
  claimed: Promise<{ tookOver: boolean }>;
  active(): boolean;
}

export function oneTab(host: OneTabHost): OneTab {
  const locks = (navigator as Navigator & { locks?: LockManager }).locks;
  if (typeof BroadcastChannel !== 'function' || !locks?.request) return { claimed: Promise.resolve({ tookOver: false }), active: () => true };
  const channel = new BroadcastChannel('onpath-tab');
  let active = true, losing = false;
  let release: (() => void) | null = null;

  async function lose(flush: boolean) {
    if (!active || losing) return;
    losing = true;
    if (flush) { try { await host.flush(); } catch (e) { problem('tabs', 'the open plan was not kept before another tab took over', e, 'error'); } }
    active = false;
    try { host.stopped(); } catch (e) { problem('tabs', 'this tab did not stop cleanly after another tab took over', e, 'error'); }
    const r = release; release = null; r?.();
  }

  /** Holds the lock until [lose]; rejects when [signal] aborted the wait. A stolen lock: this tab stops at once. */
  const hold = (opts: LockOptions) => new Promise<void>((granted, failed) => {
    let got = false;
    locks.request(LOCK, opts, () => { got = true; granted(); return new Promise<void>((r) => { release = r; }); })
      .catch((e: unknown) => {
        if (!got) { failed(e); return; } // never had it: our own wait given up (the steal follows), or no lock at all
        release = null; void lose(false); // held and stolen by a newer tab that waited too long for us
      });
  });

  channel.addEventListener('message', (e: MessageEvent) => {
    if ((e.data as { t?: string } | null)?.t === 'claim' && active && release) void lose(true);
  });

  const claimed = (async () => {
    let held = false;
    try { held = !!(await locks.query()).held?.some((l) => l.name === LOCK); } catch { held = false; } // expected: query not offered – just wait for the lock
    channel.postMessage({ t: 'claim' });
    const wait = new AbortController();
    const timer = setTimeout(() => wait.abort(), HAND_OVER_MS);
    try {
      await hold({ signal: wait.signal });
    } catch (e) {
      if (!wait.signal.aborted) { problem('tabs', 'the planner tab could not become the active one – it works as before', e); return { tookOver: held }; }
      problem('tabs', 'the other planner tab did not hand over in time – it was stopped');
      try { await hold({ steal: true }); } catch (e2) { problem('tabs', 'taking over from the other tab failed – this tab works as before', e2, 'error'); }
    } finally { clearTimeout(timer); }
    return { tookOver: held };
  })();

  return { claimed, active: () => active };
}

/** The line over the dimmed page of a tab that is not active any more, with „Hier weiterarbeiten“. */
export function inactiveCover(text: string, button: string, onContinue: () => void) {
  if (document.getElementById('tabCover')) return;
  for (const d of document.querySelectorAll<HTMLDialogElement>('dialog[open]')) d.close();
  const cover = document.createElement('div');
  cover.id = 'tabCover';
  cover.className = 'tabcover';
  cover.setAttribute('role', 'alertdialog');
  cover.setAttribute('aria-modal', 'true');
  const box = document.createElement('div');
  box.className = 'tabbox';
  const p = document.createElement('p');
  p.textContent = text;
  const b = document.createElement('button');
  b.className = 'primary';
  b.id = 'tabContinue';
  b.textContent = button;
  b.onclick = onContinue;
  box.append(p, b);
  cover.append(box);
  document.body.append(cover);
  document.body.dataset.tab = 'inactive';
  b.focus();
}
