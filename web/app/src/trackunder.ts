// The track a plan was made from (gpximport.ts, the one-entry GPX import): kept with the saved plan in this browser only
// (IndexedDB, by the plan's id) so it lies grey under the plan again when the plan is opened here. Never synced, never in
// the phone's mailbox, never counted as a tour. Deleting the plan leaves a stray entry – harmless, it is never listed.
import { problem } from './diag';
import { openStore, req } from './idb';

const DB = 'onpath-track-under';
const STORE = 'tracks';
const db = openStore(DB, STORE, (e) => problem('gpx', 'track under the plan: no IndexedDB – shown while the page is open', e));

/** Keeps [track] with the saved plan [id] (replaces what was kept for it). */
export async function keepUnder(id: string, track: object): Promise<void> {
  const d = await db();
  if (!d) return;
  try { await req(d.transaction(STORE, 'readwrite').objectStore(STORE).put(track, id)); }
  catch (e) { problem('gpx', 'track under the plan not kept', e); }
}

/** The track kept with the saved plan [id], or null. */
export async function readUnder<T>(id: string): Promise<T | null> {
  const d = await db();
  if (!d) return null;
  try { return (await req(d.transaction(STORE, 'readonly').objectStore(STORE).get(id)) as T | undefined) ?? null; }
  catch (e) { problem('gpx', 'track under the plan unreadable', e); return null; }
}
