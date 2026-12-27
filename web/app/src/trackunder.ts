// The track a plan was made from (gpximport.ts, the one-entry GPX import): kept with the saved plan in this browser only
// (IndexedDB, by the plan's id) so it lies grey under the plan again when the plan is opened here. Never synced, never in
// the phone's mailbox, never counted as a tour. A plan not saved yet has its track under a key of its own ([openKey]), which
// the folder's draft names: a reload brings both back. Deleting the plan leaves a stray entry – harmless, it is never listed.
import { problem } from './diag';
import { openStore, req } from './idb';

const DB = 'onpath-track-under';
const STORE = 'tracks';
const db = openStore(DB, STORE, (e) => problem('gpx', 'track under the plan: no IndexedDB – shown while the page is open', e));

const OPEN = 'open:';
/** So many tracks of plans never saved are kept (one per folder's draft is needed), the oldest go. */
const OPEN_KEPT = 5;
/** A key for the track of a plan that is not saved yet; in the order of their time. */
export const openKey = () => OPEN + String(Date.now()).padStart(15, '0');

/** Keeps [track] with the saved plan [id] (replaces what was kept for it). */
export async function keepUnder(id: string, track: object): Promise<void> {
  const d = await db();
  if (!d) return;
  try {
    const s = d.transaction(STORE, 'readwrite').objectStore(STORE);
    await req(s.put(track, id));
    if (!id.startsWith(OPEN)) return;
    const open = (await req(s.getAllKeys())).map(String).filter((k) => k.startsWith(OPEN)).sort();
    for (const k of open.slice(0, -OPEN_KEPT)) await req(s.delete(k));
  }
  catch (e) { problem('gpx', 'track under the plan not kept', e); }
}

/** The track kept with the saved plan [id], or null. */
export async function readUnder<T>(id: string): Promise<T | null> {
  const d = await db();
  if (!d) return null;
  try { return (await req(d.transaction(STORE, 'readonly').objectStore(STORE).get(id)) as T | undefined) ?? null; }
  catch (e) { problem('gpx', 'track under the plan unreadable', e); return null; }
}
