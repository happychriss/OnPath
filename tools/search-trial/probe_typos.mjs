// Towns with a made-up typing mistake, asked with two searches (a measurement, not for main):
//   node probe_typos.mjs OLD_INDEX OLD_SRC NEW_INDEX NEW_SRC COUNT – prints what only one of them finds in the first three rows.
import { open, readFile } from "node:fs/promises";
const [oldDir, oldSrc, newDir, newSrc, count] = process.argv.slice(2);
const store = (dir) => { const files = {}, whole = {}; return { async get(k, o) {
  if (!o?.range) { whole[k] ??= readFile(`${dir}/${k}`).catch(() => null); const b = await whole[k]; return b && { size: b.length, body: new Blob([b]).stream() }; }
  files[k] ??= await open(`${dir}/${k}`);
  const b = Buffer.alloc(o.range.length); await files[k].read(b, 0, b.length, o.range.offset);
  return { size: b.length, body: new Blob([b]).stream() };
} }; };
const { Names, unpack } = await import(newSrc + "/names.js");
const towns = new Names(await unpack(new Blob([await readFile(`${newDir}/towns.bin.gz`)]).stream().pipeThrough(new DecompressionStream("gzip"))));
let seed = 11; const rnd = (n) => (seed = (seed * 1103515245 + 12345) % 2147483648) % n;
const big = []; for (let i = 0; i < towns.head.items; i++) if (["city", "town"].includes(towns.kindOf(i)) && towns.name(i).length > 3 && /\p{sc=Latin}/u.test(towns.name(i))) big.push(i);
const km = (a, b, c, d) => Math.hypot((a - c) * 111.3, (b - d) * 111.3 * Math.cos(a * Math.PI / 180));
const sides = [];
for (const [dir, src] of [[oldDir, oldSrc], [newDir, newSrc]]) { const m = await import(src + "/search.js"), s = store(dir), kept = new Map(); await m.search("x", { lat: 51, lon: 7 }, new m.Reader(s, kept)); sides.push({ ...m, s, kept: [...kept].filter(([k]) => !k.startsWith("cell ") && !k.startsWith("piece ")) }); }
const sum = [0, 0];
for (let n = 0; n < +count; n++) {
  const i = big[rnd(big.length)], halves = towns.name(i).split(" / "), name = halves[rnd(halves.length)], p = rnd(name.length - 1), how = ["swap", "drop", "twice", "wrong"][rnd(4)], at = how === "swap" ? p : rnd(name.length);
  const q = { swap: name.slice(0, p) + name[p + 1] + name[p] + name.slice(p + 2), drop: name.slice(0, at) + name.slice(at + 1), twice: name.slice(0, at) + name[at] + name.slice(at), wrong: name.slice(0, at) + "abcdefghijklmnopqrstuvwxyz"[rnd(26)] + name.slice(at + 1) }[how];
  const lat = towns.lat[i] / 1e5, lon = towns.lon[i] / 1e5, near = { lat: lat + 0.2, lon: lon + 0.25 }, seen = [];
  for (const [k, side] of sides.entries()) {
    const rows = await side.search(q, near, new side.Reader(side.s, new Map(side.kept))), row = rows.findIndex((r) => km(lat, lon, r.lat, r.lon) < 5);
    sum[k] += row >= 0 && row < 3; seen.push([row + 1, rows.slice(0, 4).map((r) => `${r.exact ? "=" : "~"}${r.name} [${r.sub}]`).join(" | ")]);
  }
  const ok = seen.map(([r]) => r > 0 && r < 4);
  if (ok[0] !== ok[1]) console.log(`TYPO ${ok[0] ? "only before" : "only now"} ${how} ${name} (${towns.imp[i]}) „${q}“ before ${seen[0][0]}: ${seen[0][1]} · now ${seen[1][0]}: ${seen[1][1]}`);
}
console.log(`TYPO of ${count}: before ${sum[0]}, now ${sum[1]}`);
