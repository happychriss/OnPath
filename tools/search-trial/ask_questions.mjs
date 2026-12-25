// The hit rate of the search on a question list (questions.py): node ask_questions.mjs INDEX_DIR QUESTIONS.tsv [show]
// "show" prints the misses of the dev half; the test half is only ever counted.
import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { Reader, search } from "./src/search.js";

const [dir, list, show] = process.argv.slice(2), HILDEN = { lat: 51.17, lon: 6.93 };
const store = {
  async get(key, o) {
    let b;
    try { b = await readFile(join(dir, key)); } catch { return null; } // expected: most areas have no file in the trial
    if (o?.range) b = b.subarray(o.range.offset, o.range.offset + o.range.length);
    return { size: b.length, body: new Blob([b]).stream() };
  },
};
const memory = new Map(), counts = new Map(), took = [];
const km = (a, b) => Math.hypot((a.lat - b.lat) * 111.3, (a.lon - b.lon) * 111.3 * Math.cos(a.lat * Math.PI / 180));
for (const line of (await readFile(list, "utf8")).trim().split("\n")) {
  const [group, half, text, ...n] = line.split("\t"), [lat, lon, myLat, myLon] = n.map(Number);
  for (const [from, near] of [["30 km away", { lat: myLat, lon: myLon }], ["from Hilden", HILDEN]]) {
    const t = performance.now(), rows = await search(text, near, new Reader(store, memory));
    took.push(performance.now() - t);
    const at = rows.findIndex((r) => km(r, { lat, lon }) < (group.startsWith("village") ? 3 : 2));
    const key = `${group.padEnd(22)} ${half.padEnd(5)} ${from}`, c = counts.get(key) ?? { n: 0, first: 0, three: 0, ten: 0 };
    counts.set(key, { n: c.n + 1, first: c.first + (at === 0), three: c.three + (at >= 0 && at < 3), ten: c.ten + (at >= 0) });
    if (show && half === "dev" && (at < 0 || at > 2)) console.log(`${group} · ${from} · „${text}“ (${lat}, ${lon}) row ${at + 1 || "–"}: ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}]`).join(" | ")}`);
  }
}
for (const [k, c] of [...counts].sort()) console.log(k.padEnd(42), String(c.n).padStart(4), ...["first", "three", "ten"].map((p) => `${p} ${Math.round(100 * c[p] / c.n)} %`));
took.sort((a, b) => a - b);
console.log(`time per question here: median ${took[took.length >> 1].toFixed(0)} ms, 9 of 10 under ${took[Math.floor(took.length * 0.9)].toFixed(0)} ms`);
