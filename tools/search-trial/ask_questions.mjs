// The hit rate of the search on question lists (questions.py, questions_overture.py):
//   node ask_questions.mjs INDEX_DIR QUESTIONS.tsv [show] [near | far]
// Every group is counted twice: all questions, and those whose answer is in the index at all ("in the data": the right name,
// and for an address its house number, within the distance that counts as found). "show" prints the misses of the dev half;
// the test half is only ever counted. "near": asked only from about 30 km away, not also from far away; "far": only from far away.
// A list of plain lines (examples.txt) is not counted, its first rows are printed; "… @ 46.67,11.16" is asked from there, the others from Hilden.
import { open, readFile } from "node:fs/promises";
import { join } from "node:path";
import { Names, queryWords, tokens, unpack } from "./src/names.js";
import { cellsAround, houseIn, KIND, parts, Reader, search } from "./src/search.js";

const [dir, list, ...flags] = process.argv.slice(2), HILDEN = { lat: 51.17, lon: 6.93 };
const show = flags.includes("show");
const files = new Map();
const store = {
  async get(key, o) {
    if (!o?.range) { const b = await readFile(join(dir, key)); return { size: b.length, body: new Blob([b]).stream() }; }
    if (!files.has(key)) files.set(key, open(join(dir, key)));
    const { offset, length } = o.range, b = Buffer.alloc(length);
    await (await files.get(key)).read(b, 0, length, offset);
    return { size: length, body: new Blob([b]).stream() };
  },
};
const FOUND_KM = { region: 150, country: 400, village: 3, town: 5, station: 1, address: 0.15, restaurant: 0.2, sight: 1, hotel: 0.5, known: 5, island: 60, namesake: 8, "namesake peak": 3, "namesake street": 1.5, lift: 1, bus: 0.5, ferry: 0.5, hut: 1, bivouac: 1, alp: 1, viewpoint: 1, spring: 1, cave: 1, park: 10, valley: 10 }, WRONG_KM = 10, STREET_KM = 1;
// these are found only when the row is one: the inn "Sessellift" beside the lift is not
const STOPS = ["train", "lift", "bus", "tram", "ferry"], IS = { station: ["train"], lift: STOPS, bus: STOPS, ferry: STOPS, region: ["region", "country", "island"], country: ["country", "island"] };
const memory = new Map(), counts = new Map(), cost = { waits: [], reads: [], kB: [], ms: [] };
await search("x", HILDEN, new Reader(store, memory)); // the lists of what lies where into memory
const kept = [...memory].filter(([k]) => ["pieces", "cells"].includes(k));
const tables = await Promise.all(["towns", "peaks"].map(async (n) => new Names(await unpack((await store.get(`${n}.bin.gz`)).body.pipeThrough(new DecompressionStream("gzip"))))));
const km = (a, b) => Math.hypot((a.lat - b.lat) * 111.3, (a.lon - b.lon - 360 * Math.round((a.lon - b.lon) / 360)) * 111.3 * Math.cos(a.lat * Math.PI / 180));
const at = (names, i) => ({ lat: names.lat[i] / 1e5, lon: names.lon[i] / 1e5 });

/** The items of [names] with every word of [name], within [within] km of [p]; a word for the kind need not be there. */
function named(names, name, p, within) {
  let left = null;
  const words = queryWords(name).filter((w) => w.length > 2), core = words.filter((w) => !KIND.has(w));
  for (const q of core.length ? core : words) {
    const items = new Set();
    for (const w of names?.match(q, false, true).keys() ?? []) for (let k = names.postOff[w]; k < names.postOff[w + 1]; k++) items.add(names.post[k]);
    left = left ? left.intersection(items) : items;
  }
  return [...left ?? []].filter((i) => km(p, at(names, i)) < within);
}

/** Does the index hold the right answer near [p]? */
async function known(kind, name, p, within) {
  const poi = !["village", "town", "peak", "station", "address", "known"].includes(kind);
  if (kind !== "address" && kind !== "restaurant" && tables.some((names) => named(names, name, p, within).some((i) => IS[kind]?.includes(names.kindOf(i)) ?? true))) return true;
  if (kind !== "address" && !poi) return false;
  const { number, named: words } = parts(name), reader = new Reader(store, new Map(kept));
  for (const c of cellsAround(p.lat, p.lon)) {
    const names = await reader.area(c);
    if (!names) continue;
    if (poi) { if (named(names, name, p, within).some((i) => IS[kind]?.includes(names.kindOf(i)) ?? true)) return true; continue; }
    for (const i of named(names, words.join(" "), p, 5)) {
      if (!names.houseLen[i]) continue;
      const from = at(names, i), house = houseIn(await reader.houses(c, names.houseOff[i], names.houseLen[i]), number);
      if (house && km(p, { lat: from.lat + house.at[0] / 1e5, lon: from.lon + house.at[1] / 1e5 }) < within) return true;
    }
  }
  return false;
}

const questions = (await readFile(list, "utf8")).trim().split("\n").map((l) => l.split("\t"));
const plain = new Map(questions.filter((q) => q.length > 1 && !q[0].endsWith("mistake")).map((q) => [q[3] + q[4], q[2]])); // the last one has no town
for (const [group, half, text, ...n] of questions) {
  if (!half) {
    const [q, at] = group.split(" @ "), [lat, lon] = at?.split(",").map(Number) ?? []; // "Sessellift @ 46.67,11.16": asked from there
    const rows = await search(q, at ? { lat, lon } : HILDEN, new Reader(store, new Map(kept)));
    console.log(`${group} → ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}]`).join(" | ") || "nothing"}`);
    continue;
  }
  const [lat, lon, myLat, myLon] = n.map(Number), kind = group.split(",")[0], within = FOUND_KM[kind] ?? 2, p = { lat, lon };
  const right = plain.get(n[0] + n[1]), inData = await known(kind, right, p, within);
  const street = kind === "address" && tokens(parts(right).named.at(-1) ?? "").join("");
  for (const [from, near] of [["30 km away", { lat: myLat, lon: myLon }], ["from Hilden", HILDEN]]) {
    if ((group.endsWith("no town") || flags.includes("near")) && near === HILDEN) continue; // nobody finds a street name in all of Europe
    if (flags.includes("far") && near !== HILDEN) continue;
    const reader = new Reader(store, new Map(kept)), t = performance.now(), rows = await search(text, near, reader);
    cost.ms.push(performance.now() - t);
    cost.waits.push(reader.steps.length);
    cost.reads.push(reader.reads);
    cost.kB.push(reader.bytes / 1e3);
    const row = rows.findIndex((r) => km(r, p) < within && (IS[kind]?.includes(r.kind) ?? true));
    for (const set of inData ? ["all", "in the data"] : ["all"]) {
      const key = `${half.padEnd(5)}${set.padEnd(12)}${group.padEnd(24)}${from}`, c = counts.get(key) ?? { n: 0, first: 0, three: 0, ten: 0, wrong: 0, street: 0 };
      c.n++; c.first += row === 0; c.three += row >= 0 && row < 3; c.ten += row >= 0;
      c.wrong += rows.length > 0 && km(rows[0], p) > WRONG_KM;
      c.street += Boolean(street) && rows.slice(0, 3).some((r) => km(r, p) < STREET_KM && tokens(r.name).join("").includes(street));
      counts.set(key, c);
    }
    if (show && half === "dev" && (row < 0 || row > 2)) console.log(`${group} · ${from} · „${text}“${inData ? "" : " not in the data"} (${lat}, ${lon}) row ${row + 1 || "–"}: ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}] ${km(r, p).toFixed(1)} km`).join(" | ")}`);
  }
}
const pct = (v, c) => `${Math.round(100 * v / c.n)} %`.padStart(5);
for (const [k, c] of [...counts].sort()) {
  console.log(`${k.padEnd(72)}${String(c.n).padStart(4)}  first ${pct(c.first, c)}  three ${pct(c.three, c)}  ten ${pct(c.ten, c)}  wrong area ${pct(c.wrong, c)}${k.includes("address") ? `  street or house in three ${pct(c.street, c)}` : ""}`);
}
const of = (name, digits = 0) => { const v = cost[name].sort((a, b) => a - b); return v.length ? `${name} median ${v[v.length >> 1].toFixed(digits)}, 9 of 10 under ${v[Math.floor(v.length * 0.9)].toFixed(digits)}, most ${v.at(-1).toFixed(digits)}` : name; };
if (counts.size) console.log(`cost (only the lists of what lies where in memory): ${of("waits")}; ${of("reads")}; ${of("kB")}; ${of("ms")}`);
