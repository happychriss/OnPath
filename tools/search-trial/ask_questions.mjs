// The hit rate of the search on question lists (questions.py, questions_overture.py):
//   node ask_questions.mjs INDEX_DIR QUESTIONS.tsv [show] [regions]
// Every group is counted twice: all questions, and those whose answer is in the index at all ("in the data": the right name,
// and for an address its house number, within the distance that counts as found). "show" prints the misses of the dev half;
// the test half is only ever counted. "regions" asks every second question a second way, to compare: the person's own region
// first (a block of 8 × 8 areas, packed as one file), then the regions of the towns that the query may mean.
// A list of plain lines (examples.txt) is not counted, its first rows are printed.
import { open, readFile } from "node:fs/promises";
import { join } from "node:path";
import { Names, queryWords, tokens, unpack } from "./src/names.js";
import { cellsAround, KIND, parts, Reader, search } from "./src/search.js";

const [dir, list, ...flags] = process.argv.slice(2), HILDEN = { lat: 51.17, lon: 6.93 };
const show = flags.includes("show"), regions = flags.includes("regions");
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
const FOUND_KM = { village: 3, town: 5, station: 1, address: 0.15, restaurant: 0.2, sight: 1, hotel: 0.5 }, WRONG_KM = 10, STREET_KM = 1;
const memory = new Map(), counts = new Map(), costs = new Map();
await search("x", HILDEN, new Reader(store, memory)); // the lists of what lies where into memory
const kept = [...memory].filter(([k]) => k.endsWith(".json.gz")), where = await memory.get("cells.json.gz");
const tables = await Promise.all(["towns", "peaks"].map(async (n) => new Names(await unpack((await store.get(`${n}.bin.gz`)).body.pipeThrough(new DecompressionStream("gzip"))))));
const km = (a, b) => Math.hypot((a.lat - b.lat) * 111.3, (a.lon - b.lon) * 111.3 * Math.cos(a.lat * Math.PI / 180));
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
  const poi = ["restaurant", "sight", "hotel"].includes(kind);
  if (kind !== "address" && kind !== "restaurant" && tables.some((names) => named(names, name, p, within).some((i) => kind !== "station" || names.kindOf(i) === "train"))) return true;
  if (kind !== "address" && !poi) return false;
  const { number, named: words } = parts(name), reader = new Reader(store, new Map(kept));
  for (const c of cellsAround(p.lat, p.lon)) {
    const names = await reader.area(c);
    if (!names) continue;
    if (poi) { if (named(names, name, p, within).length) return true; continue; }
    for (const i of named(names, words.join(" "), p, 5)) {
      if (!names.houseLen[i]) continue;
      const from = at(names, i), houses = (await reader.houses(c, names.houseOff[i], names.houseLen[i])).split("\n").map((l) => l.split("\t"));
      if (houses.some(([n, a, o]) => tokens(n).join("") === number && km(p, { lat: from.lat + a / 1e5, lon: from.lon + o / 1e5 }) < within)) return true;
    }
  }
  return false;
}

/** The areas of the region around a point that have a file. */
const region = new Map();
function regionOf(lat, lon) {
  const [x, y] = cellsAround(lat, lon)[0].split("-").map((v) => v >> 3), key = `${x}-${y}`;
  if (!region.has(key)) region.set(key, Array.from({ length: 64 }, (_, k) => `${x * 8 + (k & 7)}-${y * 8 + (k >> 3)}`).filter((c) => where[c]));
  return region.get(key);
}

const ways = [["", undefined], ...(regions ? [["own region first", regionOf]] : [])];
const questions = (await readFile(list, "utf8")).trim().split("\n").map((l) => l.split("\t"));
const plain = new Map(questions.filter((q) => q.length > 1 && !q[0].endsWith("mistake")).map((q) => [q[3] + q[4], q[2]])); // the last one has no town
let turn = 0;
for (const [group, half, text, ...n] of questions) {
  if (!half) {
    const rows = await search(group, HILDEN, new Reader(store, new Map(kept)));
    console.log(`${group} → ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}]`).join(" | ") || "nothing"}`);
    continue;
  }
  if (regions && Math.floor(turn++ / 5) % 2) continue;
  const [lat, lon, myLat, myLon] = n.map(Number), kind = group.split(",")[0], within = FOUND_KM[kind] ?? 2, p = { lat, lon };
  const right = plain.get(n[0] + n[1]), inData = await known(kind, right, p, within);
  const street = kind === "address" && tokens(parts(right).named.at(-1) ?? "").join("");
  for (const [from, near] of [["30 km away", { lat: myLat, lon: myLon }], ["from Hilden", HILDEN]]) {
    if (group.endsWith("no town") && near === HILDEN) continue; // nobody finds a street name in all of Europe
    for (const [way, regionsOf] of ways) {
      const reader = new Reader(store, new Map(kept)), t = performance.now(), rows = await search(text, near, reader, regionsOf);
      const areas = reader.steps.filter((s) => s.name === "areas"), cost = costs.get(way) ?? { waits: [], reads: [], kB: [], ms: [] };
      cost.ms.push(performance.now() - t);
      cost.waits.push(reader.steps.length);
      cost.reads.push(way ? areas.length + reader.steps.filter((s) => s.name !== "areas").reduce((m, s) => m + s.reads, 0) : reader.reads);
      cost.kB.push(reader.bytes / 1e3);
      costs.set(way, cost);
      const row = rows.findIndex((r) => km(r, p) < within && (kind !== "station" || r.kind === "train"));
      for (const set of inData ? ["all", "in the data"] : ["all"]) {
        const key = `${half.padEnd(5)}${set.padEnd(12)}${group.padEnd(24)}${from}  ${way}`, c = counts.get(key) ?? { n: 0, first: 0, three: 0, ten: 0, wrong: 0, street: 0 };
        c.n++; c.first += row === 0; c.three += row >= 0 && row < 3; c.ten += row >= 0;
        c.wrong += rows.length > 0 && km(rows[0], p) > WRONG_KM;
        c.street += Boolean(street) && rows.slice(0, 3).some((r) => km(r, p) < STREET_KM && tokens(r.name).join("").includes(street));
        counts.set(key, c);
      }
      if (show && half === "dev" && (row < 0 || row > 2)) console.log(`${group} · ${from}${way && " · " + way} · „${text}“${inData ? "" : " not in the data"} (${lat}, ${lon}) row ${row + 1 || "–"}: ${rows.slice(0, 3).map((r) => `${r.name} [${r.kind} ${r.area}] ${km(r, p).toFixed(1)} km`).join(" | ")}`);
    }
  }
}
const pct = (v, c) => `${Math.round(100 * v / c.n)} %`.padStart(5);
for (const [k, c] of [...counts].sort()) {
  console.log(`${k.padEnd(72)}${String(c.n).padStart(4)}  first ${pct(c.first, c)}  three ${pct(c.three, c)}  ten ${pct(c.ten, c)}  wrong area ${pct(c.wrong, c)}${k.includes("address") ? `  street or house in three ${pct(c.street, c)}` : ""}`);
}
for (const [way, cost] of costs) {
  const of = (name, digits = 0) => { const v = cost[name].sort((a, b) => a - b); return `${name} median ${v[v.length >> 1].toFixed(digits)}, 9 of 10 under ${v[Math.floor(v.length * 0.9)].toFixed(digits)}, most ${v.at(-1).toFixed(digits)}`; };
  console.log(`cost: ${way || "areas side by side"} (only the lists of what lies where in memory): ${of("waits")}; ${of("reads")}; ${of("kB")}; ${of("ms")}`);
}
