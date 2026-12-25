// The hit rate of the search on a question list (questions.py): node ask_questions.mjs INDEX_DIR QUESTIONS.tsv [show]
// Every group is counted twice: all questions, and those whose place is in the index at all ("in the data": the right name
// within the distance that counts as found). "show" prints the misses of the dev half; the test half is only ever counted.
// A list of plain lines (examples.txt) is not counted, its first rows are printed.
import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { queryWords } from "./src/names.js";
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
/** Does the index hold a place with every word of [name] near [p]? */
function known(name, p, within) {
  for (const names of [memory.get("towns.bin.gz"), memory.get("peaks.bin.gz")]) {
    let left = null;
    for (const q of queryWords(name).filter((w) => w.length > 2)) {
      const items = new Set();
      for (const w of names?.match(q, false, true).keys() ?? []) for (let k = names.postOff[w]; k < names.postOff[w + 1]; k++) items.add(names.post[k]);
      left = left ? left.intersection(items) : items;
    }
    for (const i of left ?? []) if (km(p, { lat: names.lat[i] / 1e5, lon: names.lon[i] / 1e5 }) < within) return true;
  }
  return false;
}
await search("x", HILDEN, new Reader(store, memory)); // the towns and peaks into memory
let right = "";
for (const line of (await readFile(list, "utf8")).trim().split("\n")) {
  if (!line.includes("\t")) {
    const rows = await search(line, HILDEN, new Reader(store, memory));
    console.log(`${line} → ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}]`).join(" | ") || "nothing"}`);
    continue;
  }
  const [group, half, text, ...n] = line.split("\t"), [lat, lon, myLat, myLon] = n.map(Number);
  const within = group.startsWith("village") ? 3 : 2;
  if (!group.endsWith("mistake")) right = text; // its line with a mistake comes next
  const inData = known(right, { lat, lon }, within);
  for (const [from, near] of [["30 km away", { lat: myLat, lon: myLon }], ["from Hilden", HILDEN]]) {
    const t = performance.now(), rows = await search(text, near, new Reader(store, memory));
    took.push(performance.now() - t);
    const at = rows.findIndex((r) => km(r, { lat, lon }) < within);
    for (const set of inData ? ["all", "in the data"] : ["all"]) {
      const key = `${half.padEnd(5)} ${set.padEnd(12)} ${group.padEnd(22)} ${from}`, c = counts.get(key) ?? { n: 0, first: 0, three: 0, ten: 0 };
      counts.set(key, { n: c.n + 1, first: c.first + (at === 0), three: c.three + (at >= 0 && at < 3), ten: c.ten + (at >= 0) });
    }
    if (show && half === "dev" && (at < 0 || at > 2)) console.log(`${group} · ${from} · „${text}“${inData ? "" : " not in the data"} (${lat}, ${lon}) row ${at + 1 || "–"}: ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}]`).join(" | ")}`);
  }
}
for (const [k, c] of [...counts].sort()) console.log(k.padEnd(54), String(c.n).padStart(4), ...["first", "three", "ten"].map((p) => `${p} ${Math.round(100 * c[p] / c.n)} %`));
if (took.length) took.sort((a, b) => a - b);
if (took.length) console.log(`time per question here: median ${took[took.length >> 1].toFixed(0)} ms, 9 of 10 under ${took[Math.floor(took.length * 0.9)].toFixed(0)} ms`);
