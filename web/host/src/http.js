// What the host's JSON endpoints share (sync.js, live.js; maps.js its JSON answer): the answer itself, the token's
// SHA-256, a constant-time compare, and asking a per-IP rate limiter that lets the request through when it fails itself.

/** A JSON answer with [status] and [body], never cached; [extra] headers on top. */
export const json = (status, body, extra = {}) => new Response(JSON.stringify(body), {
  status, headers: { "content-type": "application/json", "cache-control": "no-store", ...extra },
});
/** An error answer {error}. */
export const fail = (status, error) => json(status, { error });

/** SHA-256 of [text] as 64 hex characters. */
export async function sha256(text) {
  const d = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
  return [...d].map((b) => b.toString(16).padStart(2, "0")).join("");
}
export function sameText(a, b) { // constant time for equal lengths
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}

/**
 * The rate limiter [limiter]'s answer for the key [key] gives (the daily salted hash of the IP, never the plain IP):
 * its success. The limiter (or the key) failing lets the request through – the endpoint's own limits still hold – and
 * says so in the log, prefixed [area].
 */
export async function rateAllows(limiter, key, area) {
  let success = true;
  try { ({ success } = await limiter.limit({ key: await key() })); } catch (e) {
    console.warn(`${area}: rate limiter failed (${String(e?.message ?? e).slice(0, 120)}) – request let through`);
  }
  return success;
}
