// The small settings this browser keeps in localStorage (code audit WD6, 2026-12-15): one read, one write, one JSON read,
// one remove – each never throws. Storage blocked (private mode, a policy) or full: a read gives null, a write is lost.
// [onFail] is for the places that report it (Problems); without it the failure is expected and silent, as each caller's
// comment says. Not for recent.ts / keptplaces.ts / sync.ts: their error handling is their own.

/** The text kept under [key]; null when there is none or storage is blocked. */
export function prefGet(key: string, onFail?: (e: unknown) => void): string | null {
  try { return localStorage.getItem(key); } catch (e) { onFail?.(e); return null; } // expected: storage blocked – reported by [onFail] where the caller asks
}

/** Keeps [value] under [key]; false when storage is blocked or full (then it lasts for this page only). */
export function prefSet(key: string, value: string, onFail?: (e: unknown) => void): boolean {
  try { localStorage.setItem(key, value); return true; } catch (e) { onFail?.(e); return false; } // expected: storage blocked or full – reported by [onFail] where the caller asks
}

/** Removes [key]; false when storage is blocked. */
export function prefRemove(key: string, onFail?: (e: unknown) => void): boolean {
  try { localStorage.removeItem(key); return true; } catch (e) { onFail?.(e); return false; } // expected: storage blocked – reported by [onFail] where the caller asks
}

/** The JSON value kept under [key]; null when there is none, storage is blocked or the text does not parse (an old value). */
export function prefJson(key: string): any {
  try { return JSON.parse(localStorage.getItem(key) ?? 'null'); } catch { return null; } // expected: storage blocked or an unreadable old value – the caller's default
}
