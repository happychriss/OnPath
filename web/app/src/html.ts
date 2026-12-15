// HTML escaping for the page's template strings, shared by every module that builds markup.

/** Escapes `& < > "` – text and double-quoted attributes. */
export const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);

/** Like [esc], plus `'` (→ `&#39;`); the chip rows of My routes (routefilter, routesort) use this set. */
export const escWithApos = (s: string) =>
  s.replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]!);
