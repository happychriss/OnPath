// One small IndexedDB store of the planner (code audit WD5, 2026-12-15): opened once, on first use, with one object store;
// its requests as promises. Robust first: no IndexedDB (private mode, a policy, an error) gives null – the caller keeps
// things for this page only – and [onFail] reports it (Problems). engine/legstore.ts uses only [req]: its opener is its own
// (two object stores, a blocked open = no store, its own messages to the worker's notes).

/** The opener of database [name] (version 1, object store [store]): opened at the first call, then the same one; null when it cannot open. */
export function openStore(name: string, store: string, onFail: (e: unknown) => void): () => Promise<IDBDatabase | null> {
  let dbp: Promise<IDBDatabase | null> | null = null;
  return () => (dbp ??= new Promise((res) => {
    try {
      const r = indexedDB.open(name, 1);
      r.onupgradeneeded = () => { r.result.createObjectStore(store); };
      r.onsuccess = () => res(r.result);
      r.onerror = () => { onFail(r.error); res(null); };
    } catch (e) { onFail(e); res(null); }
  }));
}

/** [r] as a promise: its result, or its error. */
export function req<T>(r: IDBRequest<T>): Promise<T> { return new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); }); }
