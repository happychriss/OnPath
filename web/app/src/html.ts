// HTML escaping for the page's template strings, shared by every module that builds markup.

/** Escapes `& < > "` – text and double-quoted attributes. */
export const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);

/** Like [esc], plus `'` (→ `&#39;`); the chip rows of My routes (routefilter, routesort) use this set. */
export const escWithApos = (s: string) =>
  s.replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]!);

/** A place's kind in its coloured disc: the map's pictogram (the app's KindSigns), or the kind's character when the map has none. */
export const kindSign = (k: { sign?: string; glyph: string }) => k.sign
  ? `<svg viewBox="0 0 15 15" aria-hidden="true"><path d="${esc(k.sign)}" fill="currentColor" fill-rule="evenodd"/></svg>` : esc(k.glyph);
