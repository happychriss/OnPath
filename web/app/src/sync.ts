// Plan sync, phase 2 (docs/design/web-sync.md): the browser's "My routes" and the pairing with the phone. The app's own
// Kotlin decides everything about the data (com.onpath.app.sync, in the engine): pairing code, keys, encryption, the
// item format, the conflict rule (newer wins, the older stays as a copy). This file only stores the ledger texts
// (IndexedDB) and talks to the mailbox (/sync/v1/, same host – encrypted blobs only).
//
// One list (owner 2026-12-04, docs/team/items/2026-12-04-planner-pairing-model.md – replaces A-017's folders per phone): the
// tours of the last phone stay open and visible after Unpair (it only stops the sync); pairing the same phone again
// goes on with them; another phone takes them along after a question. "Without phone" is only the list of a browser
// never paired. Earlier hidden folders join the list once (joinHidden). Phone → browser comes by
// itself (pull on load, when the tab is visible again, online, every 30 s); browser → phone with Save (push) – and once
// right after a pairing (owner field 2026-11-12: "erst Speichern drücken ist keine gute Idee"): everything waiting in
// the folder that opened goes up at once, retried every tick until it is there (offline loses nothing).
// Routes planned while no phone was paired belong to the next phone that is paired (§14.6 rule 2): they join its folder
// and go up with that first round.
import { linkPage } from './linkpage';
import type { EngineClient } from './engine/client';
import { t, tp, locale } from './i18n';
import { BIN_DAYS } from './recent';
import { problem } from './diag';
import type { KeptPlaces, KeptSync } from './keptplaces';

export interface SavedPlan {
  id: string; kind: 'plan' | 'track'; title: string | null; plan: string; track: string; updatedAt: number; device: string; mine: boolean;
  /** Not in the mailbox in this version yet (what Save sends) / a version of it is in the mailbox (§14.6: 🖥 📱, bold). */
  dirty: boolean; onPhone: boolean;
  /** From the phone since the last look (A-017 rule 11) – kept as data, no longer shown (§14.6). */
  mark?: 'new' | 'changed';
  /** Sync fields 7 / 8 (web-sync.md): who saved it routed with this fingerprint / these rd5 days; null = unknown. */
  routing?: string | null; routingData?: string | null;
  /** A plan from the phone routed with another fingerprint than this page's: the sheet's grey line when opened. */
  /** Starred in Meine Touren (sync field 9, web-sync.md; not said = false) – the same star as on the phone. */
  favourite?: boolean;
  /** The row's activity line (WebSync.factsFields): the activity (the app's enum name, null = unreadable), its T level. */
  activity?: string | null; sac?: number;
  /** „↻ Rundtour“ (the app's RoundTrip: a plan's points end at its start; a track: a guess from its line). */
  roundTrip?: boolean;
  /** A multi-day tour's N (its plan code's tour part; the row's „6 Tage · …“); null = a normal plan or a track. */
  days?: number | null;
}
/**
 * A saved route in this browser's recycle bin (deleted while no phone was paired, owner, or deleted by the paired
 * phone, captain): the whole item, so
 * Wiederherstellen brings it back as it was. [at] = when it was saved last, [folder] = where it was.
 */
export interface BinnedRoute {
  id: string; kind: 'plan' | 'track'; title: string | null; plan: string; track: string; favourite: boolean;
  routing: string | null; routingData: string | null; at: number; deletedAt: number; folder: string;
}
/** A safety cap on the saved routes in the bin (the oldest beyond it go, reported); the days do it before. */
const BIN_CAP = 400;
export interface Device { name: string; updatedAt: number }
export interface FolderInfo { key: string; name: string }
export interface SyncStatus {
  paired: boolean; check: string | null; devices: Device[];
  /** The user's changes in the open folder not on the phone yet (routes, tracks, deletes) – what Save sends. */
  pending: number; lastSync: number | null;
  /** When the phone app last used the mailbox (the host's appSeen, to the minute); null = not known / not yet. */
  phoneSeen: number | null;
  /** How far the phone app has read the mailbox (the host's appRev: the revision; exact); null = not known / not yet. */
  phoneRev: number | null;
  /**
   * Tours of the open folder the phone has not fetched yet (Chriss 2026-12-06 19:08 „Zustand statt Knopf“): waiting in this
   * browser (not sent), or put in the mailbox after the phone's last visit (the server's time of our write ≥ its appSeen,
   * the minute the phone was last there). Without the host's appSeen: only the unsent ones.
   */
  notOnPhone: number;
  /** Of [notOnPhone]: saved here but not sent yet (they go with Save) – the rest went up and waits for the phone to read it. */
  unsent: number;
  /** The server's clock minus this browser's (its last answer's Date header) – [phoneSeen] is on the server's clock. */
  serverOffset: number;
  /** The open folder: its key ("none" = Without phone) and its shown name ("Pixel 8", "Without phone"). */
  folder: FolderInfo;
  /** The paired phone's shown name (the open folder), null when not paired. */
  phone: string | null;
  /** The other phones' folders kept in this browser (closed) – each can be removed from here (A-017 rule 16). */
  closed: FolderInfo[];
  /** A new pairing waits for the phone (its code is shown). */
  waiting: boolean;
  /** The mailbox refused the last Save as full (507), or a NEW tour beyond [maxTours]: amber hint beside Save, nothing lost. */
  full: boolean;
  /** Live tours (saved plans + imported tracks) of the open phone folder – the phone window's „N von 500 Touren“. */
  tours: number;
  /** Tours of phone + browser and the amber mark (the shared SyncLimits: 500 / 400). */
  maxTours: number; warnTours: number;
  /** The mailbox's use as the host saw it on the last pull (all items incl. deleted ones, bytes, its safety cap); null = not known. */
  use: { items: number; bytes: number; maxItems: number } | null;
  /** A plain-language line about the last sync (empty when all is well). */
  message: string; kind: 'info' | 'warning' | 'error';
  /** Another phone answered while this browser holds tours of the last one (case 6): [answerOther] decides; null = none. */
  ask: { tours: number; name: string } | null;
  /** Tours of earlier phones that joined the list once (joinHidden): the one quiet line in Meine Touren; null = none. */
  joined: { tours: number; names: string } | null;
  /**
   * The last pairing was refused: browser and phone together hold more than [maxTours] (owner 2026-12-06 09:40, „250 touren
   * sind hart und gelten für beide zusammen“). [over] = how many tours must go – only when the number is certain (the phone's
   * mailbox read whole, JOIN), null when the phone may still be uploading (a first pairing); null = nothing refused.
   */
  refused: { over: number | null } | null;
}
/** The open route's unsaved state, kept per folder (A-017 point 1): it comes back with its folder. */
export interface Draft { code: string; savedId: string | null; savedTitle: string | null; savedCode: string | null; savedFolder?: string | null;
  /** The saved route's stored plan code when it was opened / last saved here (sync/SaveRule, review sync H3). */
  storedCode?: string | null;
  /** The plan link this plan came from while nobody changed it (main.ts state.linkCode): the same link again keeps nothing. */
  linkCode?: string | null;
  /** The GPX track under this plan (its key in trackunder.ts); null = none, missing = a draft from before 2026-12-27. */
  track?: string | null }

/** The folder for planning without a phone (A-017 rule 1). */
export const NONE = 'none';
const EVERY_MS = 30_000;
/** The phone was here this recently (its appSeen, the minute, on the server's clock): a tour sent comes „in about a minute“. */
export const PHONE_NEAR_MS = 120_000;
/** While a tour comes „in about a minute“ (pill state soon) the browser asks this often, for at most [SOON_FOR_MS]. */
const SOON_EVERY_MS = 15_000;
const SOON_FOR_MS = 180_000;
/** A first pairing waiting for the phone's tours decides on what it read when none came for this long (captain 2026-12-06). */
const STALL_MS = 120_000;
/**
 * A first pairing opened before all the phone's tours were read (its hello came first, the tours a moment later – Chriss's
 * first install 2026-12-13: the browser showed only its own route for a minute): a round every [FOLLOW_MS] until the
 * hello's number came and the phone has fetched what this browser sent, at most [STALL_MS].
 */
const FOLLOW_MS = 3_000;
/**
 * … after [FOLLOW_QUICK_MS] only every [FOLLOW_SLOW_MS]: a phone that stays away costs about 20 rounds per pairing, then the
 * 30 s tick (Chriss 2026-12-13: „wir wollen ja nicht Millionen von Requests machen“). The app does the same (SyncDriver).
 */
const FOLLOW_QUICK_MS = 30_000, FOLLOW_SLOW_MS = 10_000;
/** Store key: the pairing that just opened a folder still has to send what waits there (owner 2026-11-12). */
const SEND_AFTER_PAIR = 'sendAfterPair';
const TIMEOUT_MS = 15_000;
/** Device roles in a hello (web-sync.md). */
const ROLE_PHONE = 1, ROLE_BROWSER = 2;

interface Folder { key: string; name: string | null; mailbox: string | null; pairedAt: number; seen: number | null }
/** Another phone answered a pairing while the list holds the last phone's tours (case 6): kept until [answerOther]. */
interface Ask { key: string; pair: string; mailbox: string; name: string | null; ledger: string | null; transitional: string | null; tours: number; who: string }
interface Dir { open: string; list: Folder[] }
/** A pairing waiting for the phone; [phone] = its hello once seen while its tours still come up (a later page lacks it). */
interface Pending { pair: string; ledger: string; phone?: Hello; seen?: number; grewAt?: number; rounds?: number }
interface Hello { device: string; name: string | null; role: number | null; tours: number | null; deleted: boolean; updatedAt: number }

/** Key–value store: IndexedDB, or memory when the browser blocks it (private window) – the page still works. */
class Store {
  private db: Promise<IDBDatabase | null>;
  private mem = new Map<string, string>();
  persistent = true;

  constructor() {
    this.db = new Promise((resolve) => {
      try {
        const r = indexedDB.open('onpath', 1);
        r.onupgradeneeded = () => r.result.createObjectStore('kv');
        r.onsuccess = () => resolve(r.result);
        r.onerror = () => { this.persistent = false; resolve(null); };
      } catch { this.persistent = false; resolve(null); } // expected: IndexedDB blocked (privacy settings, old browser)
    });
  }

  async get(k: string): Promise<string | null> {
    const db = await this.db;
    if (!db) return this.mem.get(k) ?? null;
    return new Promise((resolve) => {
      const r = db.transaction('kv').objectStore('kv').get(k);
      r.onsuccess = () => resolve(typeof r.result === 'string' ? r.result : null);
      r.onerror = () => resolve(this.mem.get(k) ?? null);
    });
  }

  async set(k: string, v: string | null): Promise<void> {
    if (v == null) this.mem.delete(k); else this.mem.set(k, v);
    const db = await this.db;
    if (!db) return;
    await new Promise<void>((resolve, reject) => {
      const t = db.transaction('kv', 'readwrite');
      if (v == null) t.objectStore('kv').delete(k); else t.objectStore('kv').put(v, k);
      t.oncomplete = () => resolve();
      t.onerror = () => reject(t.error ?? new Error('storage write failed'));
      // a full storage takes the write and then only aborts the transaction (Chromium: QuotaExceededError, no error event)
      t.onabort = () => reject(t.error ?? new Error('storage write aborted'));
    });
  }
}

class Gone extends Error {}
class Full extends Error {}
/**
 * The server is busy, not refusing (SyncRound.busy: 429 rate limit, 5xx except 507): a quiet retry after
 * [retryAfterS] (0 = the back-off decides) – no red line (field bug 2026-11-12).
 */
class Busy extends Error { constructor(readonly status: number, readonly retryAfterS: number) { super(`server busy (${status})`); } }
/** A NEW tour beyond the limit (SyncLimits.MAX_TOURS) – refused before anything is stored. */
export class TourCap extends Error {}

/** The host's cap on new mailboxes per network and day (web/host/src/sync.js, web-sync.md): 429 code "new-mailbox-cap". */
async function capped(r: Response): Promise<boolean> {
  if (r.status !== 429) return false;
  const body = await r.clone().json().catch(() => ({})) as { code?: string }; // expected: the plain rate limit has no JSON code
  return body.code === 'new-mailbox-cap';
}

/** A conflict copy's title in the page's language: SyncMerge's " (copy)" is shown as " (Kopie)" in German (display only). */
export function shownTitle(title: string | null, fallback: string): string {
  if (!title) return fallback;
  return title.endsWith(' (copy)') ? title.slice(0, -' (copy)'.length) + ' ' + t('web_copy_suffix') : title;
}

export class PlanSync {
  private store = new Store();
  private chain: Promise<unknown> = Promise.resolve();
  private timer = 0;
  /**
   * Pacing and back-off (field bug 2026-11-12, web-sync.md – the same numbers as the app, from the engine's
   * SyncRound): at most [Pace.writes] PUTs a round, the rest in the next round [Pace.batchMs] later; after a busy
   * answer (429 / 5xx) nothing is asked before [busyUntil]. Public for the browser tests (shorter times).
   */
  pace: Pace = { writes: 30, batchMs: 60_000, retryMs: 30_000, maxRetryMs: 600_000 };
  private busyUntil = 0;
  private busyCount = 0;
  /** No next batch before this (ms) – an earlier tick / tab-back round sends only the hello. */
  private batchAt = 0;
  private laterTimer = 0;
  /** The round the timer runs sends everything waiting (Save / after pairing). */
  private laterAll = false;
  private listeners = new Set<() => void>();
  private folderListeners = new Set<(from: string, to: string) => void>();
  private wipeListeners = new Set<() => void | Promise<void>>();
  /** The unpair dialog's „Auch aus diesem Browser löschen“ ran: the page empties what it keeps itself (recent searches). */
  onWipe(f: () => void | Promise<void>) { this.wipeListeners.add(f); return () => this.wipeListeners.delete(f); }
  private dir: Dir = { open: NONE, list: [] };
  status: SyncStatus = { paired: false, check: null, devices: [], pending: 0, lastSync: null, phoneSeen: null, phoneRev: null, notOnPhone: 0, unsent: 0, serverOffset: 0,
    folder: { key: NONE, name: '' }, phone: null, closed: [], waiting: false, full: false, message: '', kind: 'info', ask: null, joined: null, refused: null,
    // until the engine's limits() came (the shared SyncLimits, the one place for the number – 500 since 2026-12-06)
    tours: 0, maxTours: 500, warnTours: 400, use: null };
  /** [status.full] came from the tour cap (not a 507): it goes again as soon as there is room. */
  private tourCapped = false;
  /** Just paired ([FOLLOW_MS]): the tours the phone's hello announced (0 = not said), and until when both ways are followed; null = not. */
  private expect: { device: string; tours: number; until: number } | null = null;
  /** This round's [followPhone] set its own next round (sooner than [soonPace]'s). */
  private followed = false;
  /** Since when the pill says a tour comes „in about a minute“ ([soonPace]); null = not in that state. */
  private soonSince: number | null = null;

  /**
   * The other tabs of this browser (incident 2026-10-31: a tab kept the folders it read at its start – paired in one
   * tab, the other still wrote into Without phone; unpaired in one, the other wrote back). Every finished change of the
   * pairing, the folders or the saved routes is announced; a tab that hears it reads them again.
   */
  private channel: BroadcastChannel | null = typeof BroadcastChannel === 'function' ? new BroadcastChannel('onpath-sync') : null;

  constructor(private engine: EngineClient, private api: string) {
    this.channel?.addEventListener('message', () => { void this.reload(); });
  }

  /** Another tab changed something: the folders as they are now, the status, the open folder's draft if it changed. */
  private async reload() {
    try {
      const from = this.dir.open;
      await this.locked(async () => undefined, false); // re-reads the folders inside the lock (locked())
      this.status.phoneSeen = from === this.dir.open ? this.status.phoneSeen : null;
      this.status.phoneRev = from === this.dir.open ? this.status.phoneRev : null;
      await this.refresh();
      if (from !== this.dir.open) for (const l of this.folderListeners) l(from, this.dir.open);
    } catch (e) { console.warn('[Problems] WARN sync: a change from another tab was not read', e); }
  }

  /** Called after every change (list, pairing, sync status). */
  onChange(f: () => void) { this.listeners.add(f); return () => this.listeners.delete(f); }
  private changed() { for (const f of this.listeners) f(); }
  /** Called when another folder opens (pairing, unpairing, the phone ended it) – the page swaps the open route's draft. */
  onFolder(f: (from: string, to: string) => void) { this.folderListeners.add(f); return () => this.folderListeners.delete(f); }

  async init() {
    const lim = JSON.parse(await this.call('syncLimits')) as { max: number; warn: number } & Partial<Pace>;
    this.status.maxTours = lim.max; this.status.warnTours = lim.warn;
    for (const k of ['writes', 'batchMs', 'retryMs', 'maxRetryMs'] as const) if (typeof lim[k] === 'number' && lim[k]! > 0) this.pace[k] = lim[k]!;
    if (!(await this.store.get('device'))) await this.store.set('device', await this.call('syncNewDevice', rand(8)));
    await this.migrate();
    this.dir = await this.readDir();
    // paired from before §14.6 (a Without phone list beside the phone's folder): those routes join it as waiting now
    if (this.dir.open !== NONE) { const key = this.dir.open; await this.locked(() => this.adoptNone(key, false)); }
    await this.locked(() => this.joinHidden()); // the per-phone folders of before 2026-12-04 join the list once
    await this.refresh();
    if (!this.store.persistent) this.say(t('web_sync_not_kept'), 'warning');
    const tick = () => { if (document.visibilityState === 'visible') this.syncNow(); };
    this.timer = window.setInterval(tick, EVERY_MS);
    addEventListener('online', tick);
    document.addEventListener('visibilitychange', tick);
    this.syncNow();
  }

  /** The open folder's key ("none" = Without phone). */
  get open(): string { return this.dir.open; }

  /** Saved routes and tracks of [folder] (default: the open one), newest first, with the phone's marks. */
  async list(folder = this.dir.open): Promise<SavedPlan[]> {
    const items = JSON.parse(await this.call('syncList', await this.ledgerOf(folder), await this.device())) as SavedPlan[];
    const marks = await this.marks(folder);
    for (const p of items) if (marks[p.id]) p.mark = marks[p.id];
    return items;
  }

  /** How many routes and tracks [folder] holds. */
  async count(folder: string): Promise<number> { return (await this.list(folder)).length; }

  /**
   * True = one more NEW tour may go into [folder]: a phone's folder keeps [SyncStatus.maxTours] (the shared SyncLimits,
   * owner 2026-11-07); Without phone has no limit (its tours join the phone at pairing). Changes to existing tours always work.
   */
  async hasRoom(folder = this.dir.open): Promise<boolean> {
    return folder === NONE || (await this.count(folder)) < this.status.maxTours;
  }

  /** A NEW tour was refused: Save turns amber with the line why (like a full mailbox), nothing is stored. */
  refuseTour(): TourCap {
    this.tourCapped = true;
    this.status.full = true;
    const m = t('web_sync_tour_cap', this.status.maxTours);
    this.say(m, 'warning');
    return new TourCap(m);
  }

  /**
   * Saves [plan] (a plan code) as a new plan, or as a new version of [id], in [folder]. Returns the plan's id. Never sends.
   * A NEW plan into a phone's full folder throws [TourCap] (the page checks [hasRoom] first).
   */
  async save(plan: string, title: string | null, id?: string, folder = this.dir.open): Promise<string> {
    if (!id && !(await this.hasRoom(folder))) throw this.refuseTour();
    const key = await this.locked(async () => {
      const k = id ?? await this.call('syncNewId', rand(16));
      // the page's Save: with this engine's routing fingerprint and rd5 dates (sync fields 7 / 8, web-sync.md)
      await this.setLedgerOf(folder, await this.call('syncSaveRouted', await this.ledgerOf(folder), k, plan, title ?? '', Date.now(), await this.device()));
      return k;
    });
    await this.refresh();
    return key;
  }

  /** Keeps a track in the open folder as a phone sends one (tests: sort-smoke); the planner itself keeps no tracks. Its id, or null. */
  async saveTrack(segments: [number, number, number | null][][], marks: { lat: number; lon: number; name: string | null }[],
    activity: string, sac: number, title: string): Promise<string | null> {
    const segs = segments.map((s) => s.map(([la, lo, e]) => `${la},${lo}` + (e == null ? '' : `,${e}`)).join(';')).join('|');
    const wpts = marks.map((m) => `${m.lat} ${m.lon} ${(m.name ?? '').replace(/\s+/g, ' ')}`).join('\n');
    const track = await this.call('syncTrackFit', segs, wpts, activity, sac);
    if (!track) return null;
    const folder = this.dir.open;
    if (!(await this.hasRoom(folder))) throw this.refuseTour();
    const key = await this.locked(async () => {
      const k = await this.call('syncNewId', rand(16));
      await this.setLedgerOf(folder, await this.call('syncSaveTrack', await this.ledgerOf(folder), k, track, title, Date.now(), await this.device()));
      return k;
    });
    await this.refresh();
    return key;
  }

  /** A synced track as GPX text (to show it like an imported file). */
  trackGpx(p: SavedPlan): Promise<string> { return this.call('syncTrackGpx', p.track, p.title ?? ''); }

  /** A synced track's own line and numbers (WebSync.trackLine), null = none in it. */
  async trackLine(p: SavedPlan): Promise<{ m: number; up: number; down: number; s: number; here: boolean; segments: [number, number][][] } | null> {
    const j = await this.call('syncTrackLine', p.track);
    return j ? JSON.parse(j) : null;
  }

  async rename(id: string, title: string, folder = this.dir.open) {
    await this.locked(async () => {
      await this.setLedgerOf(folder, await this.call('syncRename', await this.ledgerOf(folder), id, title, Date.now(), await this.device()));
    });
    await this.refresh();
  }

  /**
   * The star on a saved route / track (owner 2026-11-13, the shared SyncLedger.setFavourite): an edit like [rename] –
   * stored at once, it goes to the phone with the next Save; a star never makes a copy (a star-only version, field 10).
   */
  async setFavourite(id: string, on: boolean, folder = this.dir.open) {
    await this.locked(async () => {
      await this.setLedgerOf(folder, await this.call('syncSetFavourite', await this.ledgerOf(folder), id, on ? 1 : 0, Date.now(), await this.device()));
    });
    await this.refresh();
  }

  /** A Zuletzt draft's activity line (its plan code alone – no sync item): {activity, sac, roundTrip, days}. */
  async planFacts(code: string): Promise<{ activity: string | null; sac: number; roundTrip: boolean; days: number | null }> {
    try { return JSON.parse(await this.call('syncPlanFacts', code)); } catch (e) {
      problem('routes', 'a Zuletzt plan\'s activity could not be read – its row shows none', e);
      return { activity: null, sac: 0, roundTrip: false, days: null };
    }
  }

  async remove(id: string, folder = this.dir.open) {
    await this.locked(async () => {
      await this.setLedgerOf(folder, await this.call('syncDelete', await this.ledgerOf(folder), id, Date.now(), await this.device()));
      await this.unmark(folder, id);
    });
    await this.refresh();
  }

  /**
   * Löschen on a saved route while no phone is paired (owner 2026-11-15): into this browser's recycle bin – no question,
   * kept [BIN_DAYS] days (the app's RoutesState.toBin; paired, the phone's bin keeps it – [remove]). The whole item is
   * written to the bin first, then the route leaves the folder: a failure in between leaves it in both, never in none.
   */
  async toBin(p: SavedPlan, folder = this.dir.open, now = Date.now()) {
    await this.locked(async () => {
      const bin = await this.readBin();
      await this.writeBin([this.binned(p, folder, now), ...bin.filter((x) => x.id !== p.id)]);
      await this.setLedgerOf(folder, await this.call('syncDelete', await this.ledgerOf(folder), p.id, now, await this.device()));
      await this.unmark(folder, p.id);
    });
    console.info(`[Problems] TRACE routes: "${p.title ?? ''}" → recycle bin (no phone paired)`);
    await this.refresh();
  }

  /**
   * The saved routes in this browser's recycle bin, newest deletion first; those older than [BIN_DAYS] days are removed
   * here (the app removes them at its start – [binStartUp]).
   */
  async binnedRoutes(): Promise<BinnedRoute[]> {
    return (await this.readBin()).sort((a, b) => b.deletedAt - a.deletedAt);
  }

  /** At the page start: bin entries older than [BIN_DAYS] days go (the app's RecycleBin at its start). Returns how many. */
  async binStartUp(now = Date.now()): Promise<number> {
    return this.locked(async () => {
      const bin = await this.readBin(), keep = bin.filter((e) => now - e.deletedAt < BIN_DAYS * 86_400_000);
      if (keep.length !== bin.length) {
        await this.writeBin(keep);
        console.info(`[Problems] TRACE routes: recycle bin: ${bin.length - keep.length} saved route(s) older than ${BIN_DAYS} days removed`);
      }
      return bin.length - keep.length;
    }, false);
  }

  /**
   * Papierkorb → Wiederherstellen of a saved route: back as a saved route in the open folder – the same id (its numbers
   * and map picture follow), its name, its star. [title] = the name to restore under (the page gives the app's copy
   * name when another route has the name now). False when it is no longer in the bin. A new route into a phone's full
   * folder throws [TourCap] and it stays in the bin.
   */
  async restoreFromBin(id: string, title: string | null, folder = this.dir.open): Promise<boolean> {
    const e = (await this.readBin()).find((x) => x.id === id);
    if (!e) return false;
    if (!(await this.hasRoom(folder))) throw this.refuseTour();
    await this.locked(async () => {
      const dev = await this.device(), now = Date.now();
      let ledger = await this.ledgerOf(folder);
      ledger = e.kind === 'track'
        ? await this.call('syncSaveTrack', ledger, e.id, e.track, title ?? '', now, dev)
        : await this.call('syncSave', ledger, e.id, e.plan, title ?? '', now, dev, e.routing ?? '', e.routingData ?? '');
      if (e.favourite) ledger = await this.call('syncSetFavourite', ledger, e.id, 1, now, dev);
      await this.setLedgerOf(folder, ledger);
      await this.writeBin((await this.readBin()).filter((x) => x.id !== id)); // only once it is back
    });
    console.info(`[Problems] TRACE routes: recycle bin → saved: "${title ?? ''}"`);
    await this.refresh();
    return true;
  }

  private async readBin(): Promise<BinnedRoute[]> {
    try {
      const v = JSON.parse((await this.store.get('bin')) ?? '[]');
      return Array.isArray(v) ? v.filter((x) => x && typeof x.id === 'string' && typeof x.deletedAt === 'number') : [];
    } catch (e) { problem('routes', 'the recycle bin could not be read – shown empty', e); return []; }
  }
  private async writeBin(list: BinnedRoute[]) {
    let keep = list;
    if (keep.length > BIN_CAP) {
      keep = [...keep].sort((a, b) => b.deletedAt - a.deletedAt).slice(0, BIN_CAP);
      problem('routes', `recycle bin full – ${list.length - BIN_CAP} oldest route(s) removed`);
    }
    await this.store.set('bin', JSON.stringify(keep));
  }

  /** The route was opened: its "New from the phone" / "Changed on the phone" mark goes (A-017 rule 11). */
  async seen(id: string, folder = this.dir.open) {
    if (!(await this.marks(folder))[id]) return;
    await this.unmark(folder, id);
    this.changed();
  }

  /** The open route's unsaved state in [folder] (default: the open one). */
  async draft(folder = this.dir.open): Promise<Draft | null> {
    try { return JSON.parse((await this.store.get(`fach:${folder}:draft`)) ?? 'null') as Draft | null; }
    catch { return null; } // expected: a damaged draft – the route in the address bar stays
  }
  async setDraft(d: Draft | null, folder = this.dir.open) { await this.store.set(`fach:${folder}:draft`, d ? JSON.stringify(d) : null); }

  /**
   * Pair phone: always a new code (A-017 point 2 – never another phone's), its mailbox claimed; the open folder stays
   * open until the phone answered (then its folder opens). The pairing link (QR code) and check digits.
   */
  async pairing(page: string): Promise<{ link: string; check: string } | { error: string } | { paired: true }> {
    // the phone may already have answered the code shown before (a slow first pass, an impatient second click – review
    // 2026-11-01, sync M7): look first, and finish that pairing instead of ending the mailbox the phone uses now
    if (await this.pending()) {
      const before = this.dir.open;
      await this.syncNow();
      if (!(await this.pending()) && this.dir.open !== before && this.status.paired) return { paired: true };
    }
    this.status.refused = null;
    const pair = await this.call('syncPairNew', rand(32));
    const k = await this.keys(pair);
    try {
      const r = await this.fetch(k.mailbox, { method: 'POST' }, k.token);
      if (await capped(r)) return { error: t('web_sync_pair_cap') };
      if (!r.ok) return { error: t('web_sync_pair_refused', r.status) };
    } catch {
      return { error: t('web_sync_pair_offline') }; // expected: offline
    }
    const old = await this.pending();
    await this.store.set('pending', JSON.stringify({ pair, ledger: '' } satisfies Pending));
    if (old) this.endMailbox(old.pair); // the code shown before is never used now
    await this.refresh();
    return { link: linkPage(page) + '#pair=' + pair, check: k.check }; // the own path /p/ (owner 2026-11-28)
  }

  /** Joins the pairing in [text] (a #pair= link opened in this browser); the phone's hello then opens its folder. */
  async join(text: string): Promise<string | null> {
    const pair = await this.call('syncPairParse', text);
    if (!pair) return t('web_sync_not_a_code');
    if ((await this.store.get('pair')) === pair) return null;
    await this.store.set('pending', JSON.stringify({ pair, ledger: '' } satisfies Pending));
    await this.refresh();
    await this.syncNow();
    return null;
  }

  /**
   * Unpair in the browser (owner 2026-12-04): it only stops the sync – the code is forgotten here, this browser's hello is
   * written as deleted (so the phone stops naming it); every tour stays here, visible. [wipe] (the dialog's „Auch aus
   * diesem Browser löschen“, shared computers): afterwards every tour, track, favourite, home and recent search goes from
   * this browser only – the phone keeps them (the page asks first when [unsent] finds some).
   */
  async unpair(wipe = false): Promise<void> {
    const pair = await this.store.get('pair');
    if (!pair) { if (wipe) await this.wipe(); return; }
    const name = this.status.phone ?? '';
    await this.locked(async () => {
      const dev = await this.device();
      const hello = await this.call('syncHelloId', dev);
      await this.setLedger(await this.call('syncDelete', await this.ledger(), hello, Date.now(), dev));
      try { await this.push(await this.keys(pair), pair, hello, 1); }
      catch (e) { console.warn('[Problems] INFO sync: unpaired offline – the phone still names this browser', e); } // expected: offline
      await this.dropPair();
    });
    if (wipe) await this.wipe();
    await this.refresh();
    this.say(wipe ? this.wipedLine(name) : t('web_sync_unpaired', name), 'info');
  }

  /** The line after Unpair with „Auch aus diesem Browser löschen“; without a phone name: „auf dem Handy“ / „on the phone“. */
  wipedLine(name: string | null): string { return t('web_sync_unpaired_wiped', name?.trim() ? name : t('web_sync_the_phone')); }

  /** Everything of this browser's lists goes (the unpair dialog's checkbox): tours, tracks, drafts, kept places, recent searches. */
  private async wipe() {
    await this.locked(async () => {
      for (const f of [...this.dir.list.map((x) => x.key), NONE]) for (const s of ['ledger', 'marks', 'draft', 'places']) await this.store.set(`fach:${f}:${s}`, null);
      this.dir = { open: NONE, list: [] };
      await this.writeDir();
      await this.store.set(SEND_AFTER_PAIR, null);
      await this.store.set('bin', null); // the saved tours' recycle bin
    });
    // favourites and home: emptied through the store's own merge (the phone keeps its own); recent searches: the page's hook
    try { await this.places?.merge(async () => ({ home: null, favourites: [] })); }
    catch (e) { problem('sync', 'unpair: the kept places were not emptied', e); }
    for (const l of this.folderListeners) l(NONE, NONE); // the page empties the map first (its draft is gone)
    for (const l of this.wipeListeners) await l();
    await this.refresh();
  }

  /**
   * "Pair again" (the phone silent for long, owner 2026-11-12): unpair, and remember the folder that closes – when the
   * next pairing answers with ANOTHER device id (a reinstalled phone: no backup of its device id), that folder's tours
   * come along into the new one and go up with the pairing's first round (robust first: never hide a tour). The same
   * phone brings its own folder back as before; older closed folders are never touched.
   */
  async pairAgain(): Promise<void> {
    await this.unpair(); // the tours stay open; another phone that answers takes them along after the question (case 6)
  }

  /**
   * Routes and tracks of [folder] saved here but never sent to its phone (dirty in its ledger) – Remove asks first
   * when there are any (owner 2026-11-02, changes A-017 rule 16: they exist nowhere else).
   */
  async unsent(folder: string): Promise<number> { return (await this.list(folder)).filter((p) => p.dirty).length; }

  /**
   * "Remove routes of ‹phone› from this browser" (A-017 rule 16): only the local copy of a closed folder goes. The page
   * asks first when [unsent] finds routes not on the phone (plans.ts removeLines).
   */
  async removeFolder(key: string) {
    if (key === NONE || key === this.dir.open) return;
    await this.locked(async () => {
      for (const s of ['ledger', 'marks', 'draft', 'places']) await this.store.set(`fach:${key}:${s}`, null);
      this.dir.list = this.dir.list.filter((f) => f.key !== key);
      await this.writeDir();
    });
    await this.refresh();
  }

  /** Pull now: what the phone changed comes in (and a waiting pairing is looked at). Never throws – see [status]. */
  syncNow(): Promise<void> { return this.sync(false); }

  /** Another planner tab took over (onetab.ts): no round, no timer from now on – that tab syncs. */
  pause() { this.paused = true; this.stop(); }
  private paused = false;

  /** Save → the phone (A-017 rule 6): everything unsaved in the open folder goes to the mailbox. Never throws. */
  sendAll(): Promise<void> { return this.sync(true); }

  private sync(all: boolean): Promise<void> {
    if (this.paused) return Promise.resolve();
    // the server said busy: nothing goes out before its time (the tick, Sync now, the tab coming back all wait) – the
    // round at [busyUntil] runs by itself and remembers a Save meanwhile (field bug 2026-11-12: the open tab kept the
    // household's IP over the limit)
    const wait = this.busyUntil - Date.now();
    if (wait > 0) { this.later(wait, all); return Promise.resolve(); }
    return this.locked(async () => {
      try {
        const p = await this.pending();
        if (p) await this.pendingRound(p);
        const pair = await this.store.get('pair');
        if (!pair) return;
        // right after a pairing (openFolder) the round sends everything waiting, as Save does; the mark goes only once
        // nothing waits any more – offline / a full mailbox keeps it, so the next tick tries again (nothing lost)
        const afterPair = (await this.store.get(SEND_AFTER_PAIR)) === '1';
        const before = afterPair ? await this.unsent(this.dir.open) : 0;
        // pacing: a batch went up less than [pace.batchMs] ago – this round reads and sends only the hello; the timer
        // ([later]) brings the next batch
        const early = Date.now() < this.batchAt;
        const full = await this.round(pair, (all || afterPair) && !early, !early);
        if (full) { this.batchAt = Date.now() + this.pace.batchMs; this.later(this.pace.batchMs, all || afterPair); }
        else if (early && (all || afterPair)) this.later(this.batchAt - Date.now(), true);
        this.busyCount = 0;
        if (afterPair && !early) {
          // done when nothing waits; also when a good round moved nothing (e.g. the tour cap) – Save is still there
          const left = this.dir.open === NONE ? 0 : await this.unsent(this.dir.open);
          if (left === 0 || left >= before) await this.store.set(SEND_AFTER_PAIR, null);
          if (left > 0 && left < before) console.warn(`[Problems] INFO sync: after pairing: ${left} still to send – the next batch goes on`);
        }
        // the phone unpaired itself – its hello came back deleted (the app's guard, b585cbc): the folder closes as when
        // the phone ended the mailbox; its routes stay here, the header says "Pair phone"
        if (this.dir.open !== NONE && (await this.call('syncPhoneGone', await this.ledger(), this.dir.open)) === 'true') {
          await this.dropPair();
          this.say(t('web_sync_gone'), 'info');
          return;
        }
        this.followed = false;
        await this.followPhone();
        this.status.lastSync = Date.now();
        if (!this.tourCapped) this.status.full = false; // a 507 cleared by a good round; the tour cap clears in refresh()
        await this.refresh(); // the pairing / folders as this round left them (also another tab's change)
        // a good round clears the line – not the tour cap's while it holds (Save stays amber with its reason; train 2026-12-08)
        if (this.tourCapped) this.say(t('web_sync_tour_cap', this.status.maxTours), 'warning'); else this.say('', 'info');
        this.soonPace();
      } catch (e) {
        if (e instanceof Gone) {
          await this.dropPair();
          this.say(t('web_sync_gone'), 'info');
        } else if (e instanceof Full) {
          this.status.full = true;
          this.say(t('web_sync_full_hint'), 'warning');
        } else if (e instanceof Busy) {
          // quiet: no line for the user, the next round after the server's retry-after or the doubling back-off
          this.busyCount++;
          const p = this.pace;
          const ms = Math.min(e.retryAfterS > 0 ? e.retryAfterS * 1000 : p.retryMs * 2 ** Math.min(this.busyCount - 1, 10), p.maxRetryMs);
          this.busyUntil = Date.now() + ms;
          this.later(ms, all);
          console.warn(`[Problems] INFO sync: server busy (${e.status}) – next try in ${Math.round(ms / 1000)} s, nothing lost`);
        } else if (e instanceof TypeError || (e as Error).name === 'TimeoutError' || !navigator.onLine) {
          this.say(t('web_sync_offline'), 'info'); // expected: no network
        } else {
          this.say(t('web_sync_failed'), 'error'); // plain words; the detail goes to the diagnostics
          problem('sync', 'sync round failed', e);
        }
      }
    }).then(() => this.refresh());
  }

  /**
   * One round with the open folder's mailbox: hello, the kept places exported, pull + merge, push (only the hello and
   * the kept places unless [all] – Save; the places only when [places] – not in an early round of the pacing), the
   * round's place changes imported. At most [Pace.writes] PUTs (the hello first); true = that batch was used up, more
   * may wait (the next round [later]).
   */
  private async round(pair: string, all: boolean, places = true): Promise<boolean> {
    const k = await this.keys(pair);
    const device = await this.device();
    await this.setLedger(await this.call('syncHelloAs', await this.ledger(), device, deviceName(), Date.now(), ROLE_BROWSER));
    const hello = await this.call('syncHelloId', device);
    const seen = await this.exportPlaces();
    let budget = this.pace.writes, full = false;
    for (let attempt = 0; attempt < 4; attempt++) {
      await this.pull(k, pair);
      if (this.dir.open === NONE) return false; // the folder was closed meanwhile (cannot happen inside the lock – safety)
      // kept places are no route (web-sync.md): they go with the next round, not only with Save
      const only = all ? '' : [hello, ...(places ? await this.placeIds(true) : [])].join(',');
      const { conflict, sent } = await this.push(k, pair, only, budget);
      budget -= sent;
      if (budget <= 0) { full = JSON.parse(await this.call('syncState', await this.ledger())).pending > 0; break; }
      if (!conflict) break;
    }
    await this.importPlaces(seen);
    return full;
  }

  // ---- kept places (Zuhause + Favoriten) ⇄ the open folder's ledger (owner 2026-11-15, web-sync.md) ----

  private places: KeptSync | null = null;
  /** The sync's own import is being stored: its change event starts no round. */
  private placesMerging = false;
  private placesTimer = 0;
  private placesSkipSaid = false;
  /** ms from a kept place changed here to the round that sends it (public for the browser tests). */
  placesDelayMs = 1500;

  /**
   * The browser's kept places (keptplaces.ts) take part in the sync from now on: exported before each round of a paired
   * folder, the round's changes merged in after it; a change here starts a round soon (no Save – they are no route).
   * Not paired: they stay in this browser only.
   */
  keptPlaces(k: KeptSync & { onChange(fn: () => void): () => void }) {
    this.places = k;
    k.onChange(() => {
      if (this.placesMerging || this.dir.open === NONE) return;
      clearTimeout(this.placesTimer);
      this.placesTimer = window.setTimeout(() => { void this.syncNow(); }, this.placesDelayMs);
    });
  }

  /** The open folder's place items whose change from the phone is not in this browser's places yet (kept over a reload). */
  private async waitingPlaces(folder = this.dir.open): Promise<string[]> {
    try { const v = JSON.parse((await this.store.get(`fach:${folder}:places`)) ?? '[]'); return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : []; }
    catch (e) { problem('sync', 'kept places: the waiting list was unreadable – started again', e); return []; }
  }
  private setWaitingPlaces(ids: string[], folder = this.dir.open) {
    return this.store.set(`fach:${folder}:places`, ids.length ? JSON.stringify([...new Set(ids)]) : null);
  }

  /** The place items of the open folder's ledger ([dirty]: only those still to send). */
  private async placeIds(dirty = false): Promise<string[]> {
    const items = JSON.parse(await this.call('syncPlaceItems', await this.ledger())) as { id: string; dirty: boolean }[];
    return items.filter((i) => !dirty || i.dirty).map((i) => i.id);
  }

  /** A pull changed the ledger from [before] to [after]: its changed place items wait for the import (stored first). */
  private async notePlaces(before: string, after: string) {
    const ids = (await this.call('syncPlacesChanged', before, after)).split(',').filter(Boolean);
    if (ids.length) await this.setWaitingPlaces([...(await this.waitingPlaces()), ...ids]);
  }

  /**
   * Before the round: this browser's kept places → the ledger. A leftover from an earlier round comes in first (else the
   * export would take the missing place for a delete), a store to restore takes the folder's places back first. **Never
   * from a store that could not be read** – its "nothing kept" would delete every place on the phone: the places stay
   * out of the round. Returns what was kept at the export (null = left out).
   */
  private async exportPlaces(): Promise<KeptPlaces | null> {
    const k = this.places;
    if (!k) return null;
    if ((await this.waitingPlaces()).length) {
      await this.importPlaces(null);
      if ((await this.waitingPlaces()).length) return null;
    }
    if (k.needsRestore()) {
      await this.restorePlaces();
      if (k.needsRestore()) return null;
    }
    const kept = k.forExport();
    if (!kept) {
      if (!this.placesSkipSaid) problem('sync', 'kept places: this browser\'s store could not be read – not sent to the phone (nothing deleted there)');
      this.placesSkipSaid = true;
      return null;
    }
    const ledger = await this.ledger();
    const next = await this.call('syncPlacesExport', ledger, kept.home ?? '', kept.favourites.join('\n'), Date.now(), await this.device(), '');
    if (next !== ledger) { await this.setLedger(next); console.info('[Problems] TRACE sync: kept places changed here – they go to the phone'); }
    return kept;
  }

  /** The place items [ids] into the kept places; [seen] = what was kept at the export (null = not known). True = stored. */
  private async mergePlaces(ids: string[], seen: KeptPlaces | null, restored = false): Promise<boolean> {
    const k = this.places;
    if (!k) return false;
    const ledger = await this.ledger();
    this.placesMerging = true;
    try {
      return await k.merge(async (cur) => JSON.parse(await this.call('syncPlacesImport', ledger, ids.join(','), cur.home ?? '',
        cur.favourites.join('\n'), seen?.home ?? '', seen?.favourites.join('\n') ?? '', seen ? 1 : 0)) as KeptPlaces, restored);
    } catch (e) {
      problem('sync', 'kept places from the phone could not be stored – tried again next round', e, 'error');
      return false;
    } finally { this.placesMerging = false; }
  }

  /** After the round: the waiting place items into the kept places; done only once stored. */
  private async importPlaces(seen: KeptPlaces | null) {
    const ids = await this.waitingPlaces();
    if (!ids.length || !this.places) return;
    if (await this.mergePlaces(ids, seen)) {
      await this.setWaitingPlaces((await this.waitingPlaces()).filter((x) => !ids.includes(x)));
      console.info(`[Problems] TRACE sync: ${ids.length} kept place change(s) from the phone`);
    }
  }

  /** The store had to start again (unreadable): every place of the open folder comes back from the ledger first. */
  private async restorePlaces() {
    const ids = await this.placeIds();
    if (await this.mergePlaces(ids, null, true)) problem('sync', `kept places: restored from the phone's folder (${ids.length} item(s))`);
  }

  /**
   * After a pairing ([expect]): another round in [FOLLOW_MS] while fewer of the phone's tours are here than its hello said,
   * or while the phone has not fetched all of ours (the host's appRev – 2026-12-13: the pill „not on the phone yet“ stayed
   * until the minute's tick although the phone had them), at most until [STALL_MS] (a tour deleted meanwhile, a track the
   * server refuses, the phone away: never without end). Inside the lock, after a good round.
   */
  private async followPhone() {
    const x = this.expect;
    if (!x) return;
    const open = x.device === this.dir.open;
    const here = open ? (await this.list()).filter((p) => p.device === x.device).length : x.tours;
    const done = !open || (here >= x.tours && (await this.waitCounts(await this.ledger())).notOnPhone === 0);
    const left = x.until - Date.now();
    if (done || left <= 0) { this.expect = null; return; }
    this.followed = true;
    this.later(left > STALL_MS - FOLLOW_QUICK_MS ? FOLLOW_MS : FOLLOW_SLOW_MS, false);
  }

  /**
   * The pill says a tour comes „in about a minute“ (Chriss 2026-12-13, variant A): a round every [SOON_EVERY_MS] so its ✓
   * comes soon after the phone read it – at most [SOON_FOR_MS], then the normal tick. After a good round.
   */
  private soonPace() {
    if (pillState(this.status) !== 'soon') { this.soonSince = null; return; }
    this.soonSince ??= Date.now();
    if (Date.now() - this.soonSince < SOON_FOR_MS && !this.followed) this.later(SOON_EVERY_MS, false);
  }

  /** A round by itself in [ms] (the next batch, the end of a back-off); [all] = it sends everything waiting. */
  private later(ms: number, all: boolean) {
    this.laterAll ||= all;
    clearTimeout(this.laterTimer);
    this.laterTimer = window.setTimeout(() => {
      this.laterTimer = 0;
      const a = this.laterAll;
      this.laterAll = false;
      void this.sync(a);
    }, Math.max(0, ms));
  }

  /** Reads the open folder's mailbox from where it stood; the phone's hello names the folder, its changes get marks. */
  private async pull(k: Keys, pair: string) {
    let restarted = false;
    for (let page = 0; page < 50; page++) {
      const before = JSON.parse(await this.call('syncState', await this.ledger())).since as number;
      const body = await this.read(k, before);
      // the mailbox lost its history (review sync M4, the app's SyncRound): claimed again although this browser had read
      // from it, or a revision below the one read up to → start over from 0, every live item to send again (nothing dropped)
      if (!restarted && before > 0 && (body.claimed || body.rev < before)) {
        restarted = true;
        await this.setLedger(await this.call('syncRestart', await this.ledger()));
        problem('sync', 'the mailbox had lost its history – read from the start, everything sent again');
        page = -1; continue;
      }
      if (body.appSeen !== undefined) this.status.phoneSeen = body.appSeen; // an older host has no appSeen: keep what we know
      if (body.appRev !== undefined) this.status.phoneRev = body.appRev; // likewise appRev (the minute rule then)
      const lines = body.items.map((i) => `${i.id} ${i.rev} ${i.blob}`).join('\n');
      const peek = JSON.parse(await this.call('syncPeek', pair, lines)) as { hellos: Hello[] };
      await this.namePhone(peek.hellos);
      const was = before > 0 ? new Map((await this.list()).map((p) => [p.id, p.updatedAt])) : null;
      const pre = await this.ledger();
      const out = await this.call('syncApply', pre, pair, lines, body.rev);
      const cut = out.lastIndexOf('#bad ');
      await this.notePlaces(pre, out.slice(0, cut)); // first: a stop in between never leaves a place unimported
      await this.binPhoneDeletes(pre, out.slice(0, cut)); // likewise first: in the bin before it leaves the folder
      await this.setLedger(out.slice(0, cut));
      const bad = Number(out.slice(cut + 5));
      if (bad > 0) this.say(t('web_sync_unreadable', bad), 'warning');
      if (was) await this.markPhoneChanges(was);
      if (!body.more) break;
    }
  }

  /**
   * What the phone deleted goes into this browser's recycle bin, never away for good (captain);
   * what the phone brings back leaves the bin. A second item of a tour that is still there
   * (a reinstalled phone's duplicate) is no loss and does not go in.
   */
  private async binPhoneDeletes(before: string, after: string, now = Date.now()) {
    const dev = await this.device();
    const had = JSON.parse(await this.call('syncList', before, dev)) as SavedPlan[];
    const live = JSON.parse(await this.call('syncList', after, dev)) as SavedPlan[];
    const ids = new Set(live.map((p) => p.id));
    const gone = had.filter((p) => !ids.has(p.id) && !live.some((l) => l.kind === p.kind && l.title === p.title && l.plan === p.plan && l.track === p.track));
    const bin = await this.readBin(), goneIds = new Set(gone.map((p) => p.id));
    const keep = bin.filter((e) => !ids.has(e.id) && !goneIds.has(e.id));
    if (!gone.length && keep.length === bin.length) return;
    await this.writeBin([...gone.map((p) => this.binned(p, this.dir.open, now)), ...keep]);
    if (gone.length) console.info(`[Problems] TRACE routes: ${gone.length} saved route(s) deleted on the phone → recycle bin`);
  }

  private binned(p: SavedPlan, folder: string, now: number): BinnedRoute {
    return { id: p.id, kind: p.kind, title: p.title, plan: p.plan, track: p.track, favourite: !!p.favourite,
      routing: p.routing ?? null, routingData: p.routingData ?? null, at: p.updatedAt, deletedAt: now, folder };
  }

  /** Pushes the open folder's changes ([only] = one item id, "" = all); 409 = someone wrote first → read again. */
  private async push(k: Keys, pair: string, only: string, max: number): Promise<{ conflict: boolean; sent: number }> {
    const lines = (await this.call('syncOutboxOf', await this.ledger(), pair, rand(12 * Math.max(1, max)), only)).split('\n').filter(Boolean);
    let conflict = false;
    for (const line of lines) {
      const [id, base, blob, sent] = line.split(' ');
      const r = await this.fetch(`${k.mailbox}/${id}`, {
        method: 'PUT', body: fromB64url(blob) as BufferSource,
        headers: { 'x-onpath-base': base, 'content-type': 'application/octet-stream' },
      }, k.token);
      if (r.status === 409) { conflict = true; continue; }
      // one item too large for the server (a limit change – the app's SyncRound tooLarge): it stays, the others go on
      if (r.status === 413) { problem('sync', `item ${id} refused as too large – it stays and is tried again`, null, 'error'); continue; }
      if (!r.ok) await this.refused(r);
      const { rev } = await r.json() as { rev: number };
      await this.setLedger(await this.call('syncAcked', await this.ledger(), sent, rev));
      // when the mailbox took it, on the server's clock (its Date header – the same clock as the phone's appSeen), and
      // its revision there (the phone has it once its appRev reached it)
      await this.wroteAt(id, Date.parse(r.headers.get('date') ?? '') || Date.now(), rev);
    }
    return { conflict, sent: lines.length };
  }

  /**
   * A pairing that waits for the phone (its code was shown or opened here). The phone answers in one of two ways
   * (web-sync.md): an already paired phone writes a JOIN with its own code → adopt it, delete this transitional
   * mailbox, open the phone's folder and read its mailbox from the start; an unpaired phone writes its hello → this
   * mailbox is the phone's from now on. Meanwhile this browser's hello goes in (the phone shows "Paired with …").
   */
  private async pendingRound(p: Pending) {
    const k = await this.keys(p.pair);
    const device = await this.device();
    let ledger = await this.call('syncHelloAs', p.ledger, device, deviceName(), Date.now(), ROLE_BROWSER);
    let body;
    try {
      body = await this.read(k, JSON.parse(await this.call('syncState', ledger)).since as number);
    } catch (e) {
      if (e instanceof Gone) { await this.store.set('pending', null); return; } // ended or taken: the code is dead
      throw e;
    }
    const lines = body.items.map((i) => `${i.id} ${i.rev} ${i.blob}`).join('\n');
    const peek = JSON.parse(await this.call('syncPeek', p.pair, lines)) as { join: { device: string; code: string } | null; hellos: Hello[] };
    const out = await this.call('syncApply', ledger, p.pair, lines, body.rev);
    ledger = out.slice(0, out.lastIndexOf('#bad '));
    if (peek.join) {
      const to = await this.keys(peek.join.code);
      await this.store.set('pending', null);
      // over [maxTours] together: the phone's mailbox read whole – the number is certain
      const theirs = await this.readWhole(to, peek.join.code);
      const n = await this.together(theirs);
      if (n > this.status.maxTours) {
        await this.refusePairing(peek.join.code, theirs, n - this.status.maxTours);
        this.endMailbox(p.pair); // the transitional mailbox (A-017 point 3)
        return;
      }
      if (await this.askFirst({ key: peek.join.device, pair: peek.join.code, mailbox: to.mailbox, name: null, ledger: null, transitional: p.pair })) return;
      this.endMailbox(p.pair); // the transitional mailbox (A-017 point 3)
      await this.openFolder(peek.join.device, peek.join.code, to.mailbox, null, null);
      return;
    }
    const phone = phoneHello(peek.hellos, device) ?? p.phone ?? null;
    if (phone) {
      // over [maxTours] together (owner 2026-12-06): the phone uploads its tours in batches – what is read is at least what
      // it holds, so a refusal on it is certain at once. Its hello's count (field 14): browser + count ≤ [maxTours] pairs at
      // once, else wait until all came up and count exactly (twins once). Without the count (an older app, the handshake
      // during a recording) what is read is never certain: wait until nothing more came for [STALL_MS] (CI run 49577177510).
      const n = await this.together(ledger);
      const read = await this.phoneTours(ledger);
      // the tours stopped coming before the hello's number (deleted on the phone after its hello was stored, a track the
      // server refuses for good – captain 2026-12-06: never wait without end): after [STALL_MS] and 2 rounds without a new
      // one, decide on what is read
      const grew = p.seen == null || read > p.seen;
      const grewAt = grew ? Date.now() : p.grewAt ?? Date.now();
      const rounds = grew ? 0 : (p.rounds ?? 0) + 1;
      const stalled = !grew && rounds >= 2 && Date.now() - grewAt >= STALL_MS;
      const all = (phone.tours != null && read >= phone.tours) || stalled;
      if (n > this.status.maxTours) {
        await this.store.set('pending', null);
        await this.refusePairing(p.pair, ledger, phone.tours != null && read >= phone.tours ? n - this.status.maxTours : null);
        return;
      }
      if (!all && (phone.tours == null || (await this.list(this.dir.open)).length + phone.tours > this.status.maxTours)) {
        // more to come: wait
        await this.store.set('pending', JSON.stringify({ pair: p.pair, ledger, phone, seen: read, grewAt, rounds } satisfies Pending));
        return;
      }
      await this.store.set('pending', null);
      if (await this.askFirst({ key: phone.device, pair: p.pair, mailbox: k.mailbox, name: phone.name, ledger, transitional: null })) return;
      await this.openFolder(phone.device, p.pair, k.mailbox, phone.name, ledger);
      // its tours may still be coming up: the rounds follow until they are here ([followPhone])
      if (this.expect && read < (phone.tours ?? 0)) this.expect.tours = phone.tours!;
      return;
    }
    // still waiting: send our hello only
    const lines2 = (await this.call('syncOutboxOf', ledger, p.pair, rand(12 * 4), await this.call('syncHelloId', device))).split('\n').filter(Boolean);
    for (const line of lines2) {
      const [id, base, blob, sent] = line.split(' ');
      const r = await this.fetch(`${k.mailbox}/${id}`, { method: 'PUT', body: fromB64url(blob) as BufferSource,
        headers: { 'x-onpath-base': base, 'content-type': 'application/octet-stream' } }, k.token);
      if (r.ok) ledger = await this.call('syncAcked', ledger, sent, (await r.json() as { rev: number }).rev);
    }
    await this.store.set('pending', JSON.stringify({ pair: p.pair, ledger } satisfies Pending));
  }

  /**
   * The tours this browser's list and a phone's [phoneLedger] hold together (SyncLimits: live tours, no tombstones, no copy
   * history): twins once – the same item id (a phone paired here before) or the same name and plan (the phone's
   * PlanSyncPass.twin joins those into one tour).
   */
  private async together(phoneLedger: string): Promise<number> {
    const mine = await this.list(this.dir.open);
    const theirs = JSON.parse(await this.call('syncList', phoneLedger, await this.device())) as SavedPlan[];
    const ids = new Set(mine.map((x) => x.id));
    const same = new Set(mine.map((x) => `${x.kind}\n${x.title}\n${x.plan || x.track}`));
    return mine.length + theirs.filter((x) => !ids.has(x.id) && !same.has(`${x.kind}\n${x.title}\n${x.plan || x.track}`)).length;
  }

  /** How many live tours of the phone [phoneLedger] holds (a first pairing's mailbox: only the phone's). */
  private async phoneTours(phoneLedger: string): Promise<number> {
    return (JSON.parse(await this.call('syncList', phoneLedger, await this.device())) as SavedPlan[]).length;
  }

  /** The whole mailbox [k] (every page from the start) applied to an empty ledger: what the phone holds there. */
  private async readWhole(k: Keys, pair: string): Promise<string> {
    let ledger = '';
    for (let since = 0, pages = 0; pages < 50; pages++) {
      const body = await this.read(k, since);
      const out = await this.call('syncApply', ledger, pair, body.items.map((i) => `${i.id} ${i.rev} ${i.blob}`).join('\n'), body.rev);
      ledger = out.slice(0, out.lastIndexOf('#bad '));
      if (!body.more || !body.items.length) break;
      since = body.rev;
    }
    return ledger;
  }

  /**
   * The pairing is refused (over [maxTours] together): this browser's hello goes into [pair]'s mailbox as deleted, so the phone
   * does not show this browser as connected (as case 6's „No“); nothing is merged, nothing sent, both keep their tours. The
   * pairing window and the phone window say why ([SyncStatus.refused]).
   */
  private async refusePairing(pair: string, ledger: string, over: number | null) {
    await this.deletedHello(pair, ledger);
    this.status.refused = { over };
    problem('sync', `pairing refused: over ${this.status.maxTours} tours together${over != null ? ` (${over} too many)` : ''}`, null, 'warn');
    this.say(refusedText(over, this.status.maxTours), 'warning');
  }

  /** This browser's hello as deleted in [pair]'s mailbox ([ledger] = what this browser holds of that mailbox): the phone does not show it. */
  private async deletedHello(pair: string, ledger: string) {
    try {
      const dev = await this.device();
      const hello = await this.call('syncHelloId', dev);
      const led = await this.call('syncDelete', await this.call('syncHelloAs', ledger, dev, deviceName(), Date.now(), ROLE_BROWSER), hello, Date.now() + 1, dev);
      const k = await this.keys(pair);
      for (const line of (await this.call('syncOutboxOf', led, pair, rand(12 * 4), hello)).split('\n').filter(Boolean)) {
        const [id, base, blob] = line.split(' ');
        await this.fetch(`${k.mailbox}/${id}`, { method: 'PUT', body: fromB64url(blob) as BufferSource,
          headers: { 'x-onpath-base': base, 'content-type': 'application/octet-stream' } }, k.token);
      }
    } catch (e) { problem('sync', 'a phone not taken: its mailbox did not get the deleted hello (offline?)', e); }
  }

  /**
   * Case 6 (owner 2026-12-04): another phone than the last one answered and this browser holds that phone's tours – the
   * question first ([SyncStatus.ask], [answerOther]); true = asked, nothing opens yet. The same phone, a first pairing or
   * an empty list: no question (case 2).
   */
  private async askFirst(a: Omit<Ask, 'tours' | 'who'>): Promise<boolean> {
    const last = this.dir.open;
    if (last === NONE || last === a.key) return false;
    const tours = await this.count(last);
    if (!tours) return false;
    const f = this.dir.list.find((x) => x.key === last);
    await this.store.set('ask', JSON.stringify({ ...a, tours, who: f ? this.folderName(f) : '' } satisfies Ask));
    return true;
  }

  /**
   * Opens the folder of phone [key] with pairing [pair] (A-017 rule 2/4): an existing folder comes back with its unsaved
   * changes and marks, read again from the start (since = 0; from a new mailbox only the unsaved changes stay, the rest
   * comes back from the phone); a new one starts with [ledger] or empty. The folder open before closes (no DELETE).
   */
  private async openFolder(key: string, pair: string, mailbox: string, name: string | null, ledger: string | null) {
    const from = this.dir.open;
    const f = this.dir.list.find((x) => x.key === key);
    // kept places (web-sync.md): one list per browser, not per folder – the folder forgets its place items and reads
    // the mailbox from the start; the first round exports this browser's places and takes the phone's (same lines meet
    // as one item, no old tombstone of a closed folder deletes what is kept here)
    if (f) {
      await this.setLedgerOf(key, await this.call('syncPlacesForget', await this.call('syncRebase', await this.ledgerOf(key), f.mailbox === mailbox ? 1 : 0)));
      f.mailbox = mailbox; f.pairedAt = Date.now();
      if (name) f.name = name;
    } else {
      this.dir.list.push({ key, name, mailbox, pairedAt: Date.now(), seen: null });
      await this.setLedgerOf(key, ledger ? await this.call('syncPlacesForget', await this.call('syncRebase', ledger, 1)) : '');
    }
    await this.setWaitingPlaces([], key);
    this.dir.open = key;
    await this.store.set('pair', pair);
    await this.writeDir();
    await this.adoptNone(key, true);
    // another phone (or a reinstalled one: a new device id) after the question (case 6): the last phone's tours come along
    // as waiting and go up with the first round – no hidden folder stays behind (owner 2026-12-04)
    if (from !== NONE && from !== key && this.dir.list.some((x) => x.key === from)) {
      await this.adopt(from, key, true);
      await this.dropFolder(from);
    }
    await this.store.set('carry', null); // (the old "Pair again" mark – no longer used)
    // the first round of this pairing sends everything waiting (owner 2026-11-12) – [sync] runs it, a failed one retries
    await this.store.set(SEND_AFTER_PAIR, '1');
    this.status.phoneSeen = null; this.status.phoneRev = null;
    // the next rounds follow soon, not only with the 30 s tick ([followPhone])
    this.expect = { device: key, tours: 0, until: Date.now() + STALL_MS };
    await this.refresh();
    if (from !== key) for (const l of this.folderListeners) l(from, key);
  }

  /** A folder whose tours moved on: its store keys and its entry go. Inside the lock. */
  private async dropFolder(key: string) {
    for (const x of ['ledger', 'marks', 'draft', 'places']) await this.store.set(`fach:${key}:${x}`, null);
    this.dir.list = this.dir.list.filter((x) => x.key !== key);
    await this.writeDir();
  }

  /**
   * Hidden folders of earlier phones (the per-phone folders before 2026-12-04) join the open list once – never deleted
   * silently, never sent by themselves: they come as waiting, so a paired browser sends them with the next Save. Unpaired
   * with Without phone open: the newest phone folder opens again instead (its ledger, tombstones and all), the others join
   * it. The one quiet line says it ([SyncStatus.joined]). Inside the lock.
   */
  private async joinHidden() {
    const hidden = this.dir.list.filter((x) => x.key !== this.dir.open && x.key !== NONE);
    if (!hidden.length) return;
    if (this.dir.open === NONE && !(await this.store.get('pair'))) {
      const newest = [...hidden].sort((a, b) => b.pairedAt - a.pairedAt)[0];
      this.dir.open = newest.key;
      await this.writeDir();
      await this.adoptNone(newest.key, true);
      hidden.splice(hidden.indexOf(newest), 1);
    }
    let tours = 0;
    const names: string[] = [];
    for (const f of hidden) {
      const n = await this.count(f.key);
      if (n) { tours += n; names.push(f.name ?? t('web_folder_phone')); }
      await this.adopt(f.key, this.dir.open, false);
      await this.dropFolder(f.key);
    }
    if (tours) await this.store.set('joined', JSON.stringify({ tours, names: [...new Set(names)].join(', ') }));
    problem('sync', `one list: ${hidden.length} hidden folder(s) joined the open list (${tours} tours)`, null, 'warn');
  }

  /** The one quiet line about [joinHidden] was shown: it goes. */
  async joinedSeen() { await this.store.set('joined', null); this.status.joined = null; this.changed(); }

  /**
   * Case 6's question answered: [yes] = this browser's tours go to the other phone too (the pairing opens and takes them
   * along); no = the pairing is not taken – this browser's hello is written as deleted in that mailbox, so the phone does
   * not show it as connected; everything here stays as it was.
   */
  async answerOther(yes: boolean) {
    const raw = await this.store.get('ask');
    if (!raw) return;
    const a = JSON.parse(raw) as Ask;
    await this.locked(async () => {
      await this.store.set('ask', null);
      if (yes) {
        if (a.transitional) this.endMailbox(a.transitional);
        await this.openFolder(a.key, a.pair, a.mailbox, a.name, a.ledger);
        return;
      }
      await this.deletedHello(a.pair, a.ledger ?? '');
      if (a.transitional) this.endMailbox(a.transitional);
    });
    await this.refresh();
    if (yes) await this.syncNow(); // the pairing's first round sends what waits at once (as after any pairing)
  }

  /**
   * §14.6 rule 2: the routes and tracks of Without phone join the folder [key] as waiting (same id, unsent – Save sends
   * them; never uploaded by themselves), Without phone is emptied. [takeDraft] (a pairing): the route open in Without
   * phone stays open – it becomes the folder's open route. Called inside the lock.
   */
  private async adoptNone(key: string, takeDraft: boolean) { await this.adopt(NONE, key, takeDraft); }

  /** The tours of folder [from] join folder [key] as waiting (unsent); [from] is emptied – [adoptNone], [pairAgain]. */
  private async adopt(from: string, key: string, takeDraft: boolean) {
    if (key === NONE || key === from) return;
    const src = await this.ledgerOf(from);
    const items = JSON.parse(await this.call('syncList', src, await this.device())) as SavedPlan[];
    if (items.length) {
      // moving is not an edit (owner 2026-11-12, after the „Bad Honnef“ field bug): the shared SyncLedger.take keeps
      // each tour's time and device – never stamped newer – and a tour already here with other content stays; the
      // moved one comes as a copy. (It used to save them again: an old version then replaced the phone's tour.)
      await this.setLedgerOf(key, await this.call('syncTake', await this.ledgerOf(key), src));
      for (const x of ['ledger', 'marks']) await this.store.set(`fach:${from}:${x}`, null);
    }
    const moved = (d: Draft): Draft => ({ ...d, savedFolder: d.savedFolder === from ? key : d.savedFolder ?? null });
    const old = await this.draft(from);
    const own = await this.draft(key);
    if (takeDraft && old?.code && !own?.code) {
      await this.setDraft(moved(old), key);
      await this.setDraft(null, from);
    } else if (own?.savedFolder === from) await this.setDraft(moved(own), key);
  }

  /** The sync stops (Unpair, or the phone ended the pairing): the code goes, the tours stay open and visible (owner 2026-12-04). */
  private async dropPair() {
    await this.store.set('pair', null);
    await this.store.set(SEND_AFTER_PAIR, null);
    this.status.phoneSeen = null; this.status.phoneRev = null;
    await this.refresh();
  }

  /** The phone's hello in the open folder's mailbox gives the folder its name (and its key after an old store's move). */
  private async namePhone(hellos: Hello[]) {
    const f = this.dir.list.find((x) => x.key === this.dir.open);
    if (!f) return;
    const phone = phoneHello(hellos, await this.device());
    if (!phone) return;
    if (f.key.startsWith('mb:') && !this.dir.list.some((x) => x.key === phone.device)) {
      // a store from before the folders (paired, the phone not known yet): the folder takes the phone's device id
      for (const s of ['ledger', 'marks', 'draft']) {
        await this.store.set(`fach:${phone.device}:${s}`, await this.store.get(`fach:${f.key}:${s}`));
        await this.store.set(`fach:${f.key}:${s}`, null);
      }
      f.key = phone.device; this.dir.open = phone.device;
    }
    if (phone.device === f.key && phone.name && phone.name !== f.name) f.name = phone.name;
    await this.writeDir();
  }

  /**
   * Marks routes that came in from the phone's mailbox since [was] (id → updatedAt before this page was read): the
   * phone's own changes and those another browser saved to the phone (A-017 scenario "Laptop + Desktop": "the other
   * sees it as New from the phone") – everything not changed last by this browser.
   */
  private async markPhoneChanges(was: Map<string, number>) {
    const folder = this.dir.open;
    const marks = await this.marks(folder);
    let n = 0;
    for (const p of await this.list(folder)) {
      if (p.mine) continue;
      const before = was.get(p.id);
      if (before === p.updatedAt) continue;
      marks[p.id] = before === undefined ? 'new' : (marks[p.id] === 'new' ? 'new' : 'changed');
      n++;
    }
    if (n) await this.store.set(`fach:${folder}:marks`, JSON.stringify(marks));
  }

  private async marks(folder: string): Promise<Record<string, 'new' | 'changed'>> {
    try { return JSON.parse((await this.store.get(`fach:${folder}:marks`)) ?? '{}'); }
    catch { return {}; } // expected: damaged marks – they only decorate the list
  }
  private async unmark(folder: string, id: string) {
    const m = await this.marks(folder);
    if (!m[id]) return;
    delete m[id];
    await this.store.set(`fach:${folder}:marks`, JSON.stringify(m));
  }

  /** GET one page since [since]; 404 = not claimed yet (or expired after a year): any key holder may claim it. */
  private async read(k: Keys, since: number) {
    let r = await this.fetch(`${k.mailbox}?since=${since}`, {}, k.token);
    let claimed = false;
    if (r.status === 404) {
      const c = await this.fetch(k.mailbox, { method: 'POST' }, k.token);
      if (!c.ok) await this.refused(c);
      claimed = true;
      r = await this.fetch(`${k.mailbox}?since=${since}`, {}, k.token);
    }
    if (!r.ok) await this.refused(r);
    const date = Date.parse(r.headers.get('date') ?? '');
    if (date) this.status.serverOffset = date - Date.now();
    const body = await r.json() as { rev: number; more: boolean; items: { id: string; rev: number; blob: string }[]; appSeen?: number | null;
      appRev?: number | null;
      use?: { items: number; bytes: number; maxItems: number } };
    if (body.use) this.status.use = body.use; // the host's count (incl. deleted ones) – a hint beside the tours
    return { ...body, claimed };
  }

  /** DELETE a mailbox only this browser used (a transitional or never-scanned one) – best effort, in the background. */
  private endMailbox(pair: string) {
    this.keys(pair).then((k) => this.fetch(k.mailbox, { method: 'DELETE' }, k.token))
      .catch((e) => console.warn('[Problems] INFO sync: a transitional mailbox was not deleted (it expires by itself)', e)); // expected: offline
  }

  private async refused(r: Response): Promise<never> {
    if (r.status === 410 || r.status === 403) throw new Gone(t('web_sync_gone'));
    if (await capped(r)) throw new Error(t('web_sync_pair_cap'));
    if (r.status === 507) throw new Full(t('web_sync_full_hint'));
    // 429 (the household's IP over the limit) and 5xx (the host under load): busy – a quiet retry (SyncRound.busy)
    if (r.status === 429 || (r.status >= 500 && r.status <= 599)) {
      const after = Number(r.headers.get('retry-after') ?? 0);
      throw new Busy(r.status, Number.isFinite(after) && after > 0 ? Math.min(after, 86_400) : 0);
    }
    throw new Error(t('web_sync_answered', r.status));
  }

  /** The server's time and revision of our last write of each item of the open folder ([SyncStatus.notOnPhone]). */
  private async wroteAt(id: string, at: number, rev: number) {
    for (const [key, v] of [[`fach:${this.dir.open}:wrote`, at], [`fach:${this.dir.open}:wroteRev`, rev]] as const) {
      const all = JSON.parse((await this.store.get(key)) ?? '{}') as Record<string, number>;
      all[id] = v;
      await this.store.set(key, JSON.stringify(all));
    }
  }

  /** [SyncStatus.notOnPhone] for the open folder's live tours in [ledger]. */
  private async waitCounts(ledger: string): Promise<{ notOnPhone: number; unsent: number }> {
    const list = JSON.parse(await this.call('syncList', ledger, await this.device())) as SavedPlan[];
    const wrote = JSON.parse((await this.store.get(`fach:${this.dir.open}:wrote`)) ?? '{}') as Record<string, number>;
    const wroteRev = JSON.parse((await this.store.get(`fach:${this.dir.open}:wroteRev`)) ?? '{}') as Record<string, number>;
    const seen = this.status.phoneSeen, read = this.status.phoneRev;
    // exact when the host says how far the phone read (appRev) and the revision of our write is known; else the minute
    // rule (an older host, a write from before): the phone's visit counts from the minute after our write
    const fetched = (id: string) => read != null && wroteRev[id] != null ? wroteRev[id] <= read
      : !(seen != null && wrote[id] != null && wrote[id] >= seen);
    return { notOnPhone: list.filter((p) => p.dirty || !fetched(p.id)).length, unsent: list.filter((p) => p.dirty).length };
  }

  private async refresh() {
    // the folders as they are now – another tab may have paired or unpaired (backlog: re-read in refresh() too)
    this.dir = await this.readDir();
    const pair = await this.store.get('pair');
    const ledger = await this.ledger();
    const st = JSON.parse(await this.call('syncState', ledger));
    const f = this.dir.list.find((x) => x.key === this.dir.open);
    this.status.paired = !!pair && this.dir.open !== NONE;
    this.status.check = this.status.paired ? (await this.keys(pair!)).check : null;
    this.status.folder = { key: this.dir.open, name: f ? this.folderName(f) : t('web_folder_none') };
    this.status.phone = this.status.paired && f ? this.folderName(f) : null;
    const others = this.status.paired ? JSON.parse(await this.call('syncDevices', ledger, await this.device())) as (Device & { device: string })[] : [];
    const phone = others.find((d) => d.device === this.dir.open);
    this.status.devices = this.status.paired ? (f?.name ? [{ name: f.name, updatedAt: phone?.updatedAt ?? 0 }] : others) : [];
    this.status.pending = this.status.paired ? st.unsaved : 0;
    this.status.closed = this.dir.list.filter((x) => x.key !== this.dir.open).map((x) => ({ key: x.key, name: this.folderName(x) }));
    this.status.waiting = !!(await this.store.get('pending'));
    this.status.tours = this.status.paired ? await this.count(this.dir.open) : 0;
    const waits = this.status.paired ? await this.waitCounts(ledger) : { notOnPhone: 0, unsent: 0 };
    this.status.notOnPhone = waits.notOnPhone; this.status.unsent = waits.unsent;
    if (this.tourCapped && this.status.tours < this.status.maxTours) { // a tour was deleted (here or on the phone): room again
      this.tourCapped = false; this.status.full = false;
      if (this.status.message === t('web_sync_tour_cap', this.status.maxTours)) { this.status.message = ''; this.status.kind = 'info'; }
    }
    if (f && this.status.phoneSeen != null) f.seen = this.status.phoneSeen;
    const ask = await this.store.get('ask');
    this.status.ask = ask ? (({ tours, who }) => ({ tours, name: who }))(JSON.parse(ask) as Ask) : null;
    const joined = await this.store.get('joined');
    this.status.joined = joined ? JSON.parse(joined) as { tours: number; names: string } : null;
    this.changed();
  }

  /** "Pixel 8"; two phones with the same name: "Pixel 8 · paired 30 Oct" (A-017 point 9). */
  private folderName(f: Folder): string {
    const name = f.name ?? t('web_folder_phone');
    const same = this.dir.list.filter((x) => (x.name ?? t('web_folder_phone')) === name).length > 1;
    return same ? t('web_folder_paired_on', name, new Date(f.pairedAt).toLocaleDateString(locale, { day: 'numeric', month: 'short' })) : name;
  }

  private say(message: string, kind: SyncStatus['kind']) { this.status.message = message; this.status.kind = kind; this.changed(); }

  /**
   * One change at a time across this browser's tabs (Web Locks; one chain per tab where the browser lacks them). Inside
   * the lock the folders are read again first – another tab may have paired or unpaired – and a finished change is
   * announced to the other tabs ([announce] false: a plain re-read).
   */
  private locked<T>(f: () => Promise<T>, announce = true): Promise<T> {
    const locks = (navigator as Navigator & { locks?: LockManager }).locks;
    const body = async () => { this.dir = await this.readDir(); const r = await f(); if (announce) this.channel?.postMessage('changed'); return r; };
    const run = locks ? () => locks.request('onpath-plans', body) as Promise<T> : body;
    const p = this.chain.then(run, run);
    this.chain = p.catch(() => undefined); // expected: the caller sees the error; the chain goes on
    return p;
  }

  /**
   * Once: the store from before the folders (keys "ledger", "pair") moves into folders (A-017 point 1) – paired: the
   * phone's folder (key = the other device's hello, else the mailbox until the phone says hello), else Without phone.
   */
  private async migrate() {
    if (await this.store.get('folders')) return;
    const old = (await this.store.get('ledger')) ?? '';
    const pair = await this.store.get('pair');
    const dir: Dir = { open: NONE, list: [] };
    if (pair) {
      const k = await this.keys(pair);
      const devs = JSON.parse(await this.call('syncDevices', old, await this.device())) as (Device & { device: string })[];
      const key = devs[0]?.device ?? 'mb:' + k.mailbox;
      await this.store.set(`fach:${key}:ledger`, old);
      dir.open = key;
      dir.list.push({ key, name: devs[0]?.name || null, mailbox: k.mailbox, pairedAt: Date.now(), seen: null });
    } else {
      await this.store.set(`fach:${NONE}:ledger`, old);
    }
    await this.store.set('folders', JSON.stringify(dir));
    await this.store.set('ledger', null);
  }

  private async readDir(): Promise<Dir> {
    try {
      const d = JSON.parse((await this.store.get('folders')) ?? '') as Dir;
      if (d && typeof d.open === 'string' && Array.isArray(d.list)) return d;
    } catch (e) { console.warn('[Problems] WARN sync: the folder list was unreadable – Without phone opens', e); }
    return { open: NONE, list: [] };
  }
  private writeDir() { return this.store.set('folders', JSON.stringify(this.dir)); }
  private async pending(): Promise<Pending | null> {
    try { return JSON.parse((await this.store.get('pending')) ?? 'null') as Pending | null; }
    catch { return null; } // expected: damaged – a new Pair phone makes a new one
  }

  private ledgerOf = async (folder: string) => (await this.store.get(`fach:${folder}:ledger`)) ?? '';
  private setLedgerOf = (folder: string, t: string) => this.store.set(`fach:${folder}:ledger`, t);
  private ledger = () => this.ledgerOf(this.dir.open);
  private setLedger = (t: string) => this.setLedgerOf(this.dir.open, t);
  private device = async () => (await this.store.get('device')) ?? '';
  private async keys(pair: string): Promise<Keys> {
    return JSON.parse(await this.call('syncKeys', pair));
  }
  private call(fn: string, ...args: (string | number)[]) { return this.engine.call(fn, ...args); }

  private fetch(path: string, init: RequestInit, token: string) {
    return fetch(this.api + path, {
      ...init, cache: 'no-store', signal: AbortSignal.timeout(TIMEOUT_MS),
      // x-onpath-client: the host tells the phone's requests from ours ("phone last synced", web-sync.md)
      headers: { ...(init.headers as Record<string, string> ?? {}), authorization: 'Bearer ' + token, 'x-onpath-client': 'web' },
    });
  }

  stop() { clearInterval(this.timer); clearTimeout(this.laterTimer); }
}

interface Keys { mailbox: string; token: string; check: string }
/** Pacing (SyncRound, web-sync.md): PUTs per round, ms to the next batch, back-off start and cap (ms). */
interface Pace { writes: number; batchMs: number; retryMs: number; maxRetryMs: number }

/** The refusal's sentence (owner 2026-12-06 09:42/09:47): with the number of tours to delete when it is certain, else without. */
export function refusedText(over: number | null, max: number): string {
  return over == null ? t('web_pair_over_cap_plain', max) : tp('web_pair_over_cap', over, over, max);
}

/** The phone's hello among [hellos]: role 1, else (an app from before the role) one that is not a browser and not us. */
function phoneHello(hellos: Hello[], me: string): Hello | null {
  const live = hellos.filter((h) => !h.deleted && h.device !== me);
  return live.find((h) => h.role === ROLE_PHONE) ?? live.find((h) => h.role == null) ?? null;
}

/** "Firefox on Linux" – what the phone shows as the paired browser (encrypted, never seen by the server). */
export function deviceName(ua = navigator.userAgent): string {
  const browser = /Edg\//.test(ua) ? 'Edge' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome'
    : /Safari\//.test(ua) ? 'Safari' : t('web_device_browser');
  const os = /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iOS' : /Windows/.test(ua) ? 'Windows'
    : /Mac OS X/.test(ua) ? 'macOS' : /Linux/.test(ua) ? 'Linux' : '';
  return os ? t('web_device_name', browser, os) : browser;
}

function rand(n: number): string {
  const b = new Uint8Array(n);
  crypto.getRandomValues(b);
  return toB64url(b);
}
function toB64url(b: Uint8Array): string {
  let s = '';
  for (const x of b) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function fromB64url(s: string): Uint8Array {
  const bin = atob(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/**
 * The pill's state of the tours this browser sent (Chriss 2026-12-13, variant A): 'waiting' = some saved here, not sent
 * yet (they go with Save); 'soon' = sent, the phone was here within [PHONE_NEAR_MS] – it fetches once a minute while open;
 * 'later' = sent, the phone away – they come when OnPath opens; 'done' = the phone read every one (its appRev).
 */
export function pillState(s: SyncStatus, now = Date.now()): 'waiting' | 'soon' | 'later' | 'done' {
  if (s.unsent > 0) return 'waiting';
  if (s.notOnPhone === 0) return 'done';
  return s.phoneSeen != null && now + s.serverOffset - s.phoneSeen <= PHONE_NEAR_MS ? 'soon' : 'later';
}
