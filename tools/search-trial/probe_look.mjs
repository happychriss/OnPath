// The first rows of a few questions with their values (a measurement, not for main): node probe_look.mjs INDEX SRC QUESTIONS.tsv
import { open, readFile } from "node:fs/promises";
const [dir, src, list] = process.argv.slice(2), { search, Reader } = await import(src + "/search.js"), files = {};
const store = { async get(k, o) {
  if (!o?.range) { const b = await readFile(`${dir}/${k}`).catch(() => null); return b && { size: b.length, body: new Blob([b]).stream() }; }
  files[k] ??= await open(`${dir}/${k}`);
  const b = Buffer.alloc(o.range.length); await files[k].read(b, 0, b.length, o.range.offset);
  return { size: b.length, body: new Blob([b]).stream() };
} };
for (const l of (await readFile(list, "utf8")).trim().split("\n")) {
  const [q, lat, lon] = l.split("\t"), rows = await search(q, { lat: +lat, lon: +lon }, new Reader(store, new Map()));
  console.log(`LOOK ${dir} „${q}“`);
  for (const r of rows) console.log(`LOOK    ${r.exact ? "exact" : "     "} ${r.name} [${r.sub} ${r.area}] ${r.lat.toFixed(3)}, ${r.lon.toFixed(3)}`);
}
