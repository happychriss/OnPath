// The search of the trial (README.md): towns from memory, then the names of the areas the query may mean, all at once.
import { Names, queryWords, tokens } from "./names.js";

export const TOWNS_KEY = "towns.bin.gz";
const PEAKS_KEY = "peaks.bin.gz"; // peaks and huts, kept in memory like the towns
const KEPT = [TOWNS_KEY, PEAKS_KEY];
const SPACES = 3;        // towns a query may mean, searched side by side
const MARGIN_KM = 5;     // a street or restaurant may lie across the area's border
const PEAK_KM = 20;     // a peak or hut named with a town
const MAX_CELLS = 6;     // Workers open six connections at a time
const FAMOUS = { begun: 12, whole: 25 }; // how much more important (10 × log10 of the inhabitants) an approximate town must be
                                         // to stand beside results that match exactly: begun = they only begin like the query
const ROWS = 10;
// words that need not match: they join the others, or name a kind that the name itself may leave out
const JOIN = new Set("in im am an der die das den bei zu le la les de du des et il lo di del della al the of at".split(" "));
const KIND = new Set("restaurant gasthaus gasthof ristorante trattoria pizzeria cafe hotel museum musee museo hutte rifugio refuge bahnhof stazione gare".split(" "));

// words that many peaks share: with a town's name they do not mean a peak ("Cerro …" near Estrella for "Cerro de la Estrella")
const COMMON = new Set("monte mont mount montagne cerro pico pic puy puig punta pointe pizzo piz poggio cima cime col colle sasso croix croce dealul muntele varful vrh hora gora hoher kleiner grosser grosse kleine berg san santa santo sankt st saint sveti".split(" "));

const km = (aLat, aLon, bLat, bLon) => Math.hypot((aLat - bLat) * 111.3, (aLon - bLon) * 111.3 * Math.cos(((aLat + bLat) / 2) * Math.PI / 180));
const cellOf = (lat, lon) => {
  const r = lat * Math.PI / 180;
  return `${Math.floor((lon + 180) / 360 * 1024)}-${Math.floor((1 - Math.asinh(Math.tan(r)) / Math.PI) / 2 * 1024)}`;
};

/** The areas around a point, its own first. */
function cellsAround(lat, lon) {
  const dy = MARGIN_KM / 111.3, dx = dy / Math.cos(lat * Math.PI / 180), out = new Set();
  for (const a of [0, -1, 1]) for (const b of [0, -1, 1]) out.add(cellOf(lat + a * dy, lon + b * dx));
  return [...out];
}

/** Items of [names] whose words match the query words: item → { mask of matched words, cost }. */
function hits(names, words, last) {
  const found = new Map();
  words.forEach((q, bit) => {
    const best = new Map();
    for (const [w, cost] of names.match(q, bit === last, KIND.has(q))) {
      for (let k = names.postOff[w]; k < names.postOff[w + 1]; k++) {
        const i = names.post[k];
        if (!(best.get(i) <= cost)) best.set(i, cost);
      }
    }
    for (const [i, cost] of best) {
      const f = found.get(i);
      if (f) { f.mask |= 1 << bit; f.cost += cost; f.typos += cost && cost !== 0.5 ? 1 : 0; f.begun ||= cost === 0.5; } else found.set(i, { mask: 1 << bit, cost, typos: cost && cost !== 0.5 ? 1 : 0, begun: cost === 0.5 });
    }
  });
  return found;
}

const bits = (m) => { let n = 0; for (; m; m &= m - 1) n++; return n; };

/** Files of one request, each read once; every wait counts as a step (reads that run side by side are one step). */
export class Reader {
  constructor(store, memory) { this.store = store; this.memory = memory; this.reads = 0; this.bytes = 0; this.steps = []; }

  async names(key) {
    const kept = this.memory.get(key);
    if (kept !== undefined) return kept;
    this.reads++;
    const o = await this.store.get(key);
    let names = null;
    if (o) {
      this.bytes += o.size ?? 0;
      names = new Names(await new Response(o.body.pipeThrough(new DecompressionStream("gzip"))).arrayBuffer());
    }
    if (!KEPT.includes(key)) while (this.memory.size > 24) this.memory.delete([...this.memory.keys()].find((k) => !KEPT.includes(k)));
    this.memory.set(key, names);
    return names;
  }

  async part(key, offset, length) {
    this.reads++;
    const o = await this.store.get(key, { range: { offset, length } });
    if (!o) return "";
    this.bytes += length;
    return new Response(o.body).text();
  }

  async step(name, work) {
    const before = this.reads, t = Date.now(), r = await work();
    if (this.reads > before) this.steps.push({ name, reads: this.reads - before, ms: Date.now() - t });
    return r;
  }
}

/** The rows for [text]; [near]: the rough position. */
export async function search(text, near, reader) {
  const all = queryWords(text).slice(0, 12);
  // "Hauptstr. 5a" – the first number after a word is the house number, a number of four or more digits is a postcode
  const at = all.findIndex((t, i) => i > 0 && /^\d{1,3}[a-z]?$/.test(t));
  const number = at > 0 ? all[at] : null;
  const named = all.filter((t, i) => i !== at && !/^\d{4,}$/.test(t)), core = named.filter((t) => !JOIN.has(t));
  const words = core.length ? core : named;
  if (!words.length) return [];
  const last = words.length - 1, whole = (1 << words.length) - 1;
  // what has to match: every word but the kinds, unless there is nothing else
  const must = words.reduce((m, w, i) => (KIND.has(w) ? m : m | 1 << i), 0) || whole;
  // a short word is too short for typing mistakes ("Puy dde Gourdièges"): beside a longer one it may be missing, the row is then approximate
  const full = words.reduce((m, w, i) => (w.length < 4 && i < last ? m & ~(1 << i) : m), must) || must;
  const exact = (h, mask) => h.typos === 0 && (mask & must) === must;
  const [towns, peaks] = await reader.step("towns", () => Promise.all(KEPT.map((k) => reader.names(k))));
  if (!towns) throw new Error("the list of towns is missing");

  const rows = [], places = [];
  for (const [i, h] of hits(towns, words, last)) {
    const lat = towns.lat[i] / 1e5, lon = towns.lon[i] / 1e5, imp = towns.imp[i], own = tokens(towns.name(i).split(" / ")[0]).length;
    const away = 1.5 * Math.log10(1 + km(near.lat, near.lon, lat, lon) / 10);
    const matched = bits(h.mask), value = imp / 10 - 0.8 * away - 1.5 * h.cost + 2.2 * (matched - 1) - 0.6 * Math.max(0, own - matched);
    if ((h.mask & full) === full) rows.push({ names: towns, i, lat, lon, imp, value: value + 2, exact: exact(h, h.mask), begun: h.begun, town: true });
    // the town usually ends the query, or begins it ("Hilden Olive")
    if (words.length > 1 && h.mask !== whole) places.push({ lat, lon, mask: h.mask, value: value + (h.mask & (1 << last) ? 3 : 0) - (h.mask & 1 ? 1 : 0) });
  }
  places.sort((a, b) => b.value - a.value);
  const spaces = [];
  for (const p of places) {
    if (spaces.length === SPACES) break;
    if (!spaces.some((s) => s.mask === p.mask && km(s.lat, s.lon, p.lat, p.lon) < 5)) spaces.push(p);
  }
  const here = { lat: near.lat, lon: near.lon, mask: 0, value: 0 };
  const cells = new Map(); // area → the towns that led to it; every town's own area before any neighbour
  const lists = [...spaces, here].map((s) => [s, cellsAround(s.lat, s.lon)]);
  for (let k = 0; k < 4; k++) for (const [s, l] of lists) if (l[k] && (cells.has(l[k]) || cells.size < MAX_CELLS)) cells.set(l[k], [...(cells.get(l[k]) ?? []), s]);

  if (peaks) for (const [i, h] of hits(peaks, words, last)) {
    const lat = peaks.lat[i] / 1e5, lon = peaks.lon[i] / 1e5, imp = peaks.imp[i], own = tokens(peaks.name(i)).length;
    let mask = h.mask, near2 = 0;
    if ((mask & full) !== full) {
      if (words.every((w, b) => !(mask & 1 << b) || KIND.has(w) || COMMON.has(w))) continue;
      // "Zugspitze Grainau": the rest of the words is a town close by
      const s = spaces.find((s) => ((mask | s.mask) & full) === full && km(s.lat, s.lon, lat, lon) < PEAK_KM);
      if (!s) continue;
      mask |= s.mask; near2 = 1;
    }
    const away = 1.5 * Math.log10(1 + km(near.lat, near.lon, lat, lon) / 10);
    // found by another name only ("Watzmann" is also one of Hocheck's names): behind those that are called so
    const shown = tokens(peaks.name(i)).join(""), other = h.typos === 0 && !words.some((w, b) => h.mask & 1 << b && !COMMON.has(w) && shown.includes(w));
    rows.push({ names: peaks, i, lat, lon, imp, value: 2 + near2 - (other ? 1 : 0) + imp / 10 - 0.8 * away - 1.5 * h.cost + 2.2 * (bits(mask) - 1) - 0.6 * Math.max(0, own - bits(h.mask)), exact: exact(h, mask), begun: h.begun });
  }

  const loaded = await reader.step("areas", () => Promise.all([...cells].map(async ([c, from]) => [c, from, await reader.names(`cells/${c}.bin.gz`)])));
  for (const [c, from, names] of loaded) {
    if (!names) continue;
    const found = hits(names, words, last);
    for (const [i, h] of found) {
      const lat = names.lat[i] / 1e5, lon = names.lon[i] / 1e5;
      let best = null;
      for (const s of from) {
        if (((h.mask | s.mask) & full) !== full || !(h.mask & ~s.mask)) continue; // together they say the whole query, the item more than the town
        const dist = km(s.lat, s.lon, lat, lon);
        const v = names.imp[i] / 20 - 1.5 * h.cost + 1.2 * bits(h.mask) + Math.max(0, s.value) * 0.3 - (s.mask ? 0.12 * dist : 0.8 * Math.log10(1 + dist))
          - (number && names.kindOf(i) !== "street" ? 2 : 0); // with a house number a street is meant
        if (!best || v > best.value) best = { value: v, mask: h.mask | s.mask };
      }
      if (best) rows.push({ names, i, lat, lon, imp: names.imp[i], value: best.value, exact: exact(h, best.mask), begun: h.begun, cell: c });
    }
  }
  return finish(rows, number, reader);
}

/** Exact matches alone; without one the approximate ones; a far more important town always stays (README.md "Which rows"). */
async function finish(rows, number, reader) {
  rows.sort((a, b) => b.value - a.value);
  const exact = rows.filter((r) => r.exact);
  let shown = rows;
  if (exact.length) {
    const whole = exact.some((r) => !r.begun), known = Math.max(...exact.map((r) => r.imp));
    const famous = rows.filter((r) => !r.exact && r.town && r.imp >= known + (whole ? FAMOUS.whole : FAMOUS.begun)).slice(0, 2);
    shown = whole ? [...exact.slice(0, ROWS - famous.length), ...famous] : [...famous, ...exact];
  }
  const out = [], seen = [];
  for (const r of shown) {
    if (out.length === ROWS) break;
    r.name = r.names.name(r.i);
    r.kind = r.names.kindOf(r.i);
    if (seen.some((s) => s.name === r.name && km(s.lat, s.lon, r.lat, r.lon) < (r.kind === "street" ? 1.5 : 0.1))) continue;
    seen.push({ name: r.name, lat: r.lat, lon: r.lon });
    out.push(r);
  }
  if (number) {
    const streets = out.filter((r) => r.kind === "street" && r.names.houseLen[r.i]).slice(0, 3);
    await reader.step("house numbers", () => Promise.all(streets.map(async (r) => {
      const list = await reader.part(`cells/${r.cell}.houses`, r.names.houseOff[r.i], r.names.houseLen[r.i]);
      const line = list.split("\n").map((l) => l.split("\t")).find(([n]) => tokens(n).join("") === number);
      if (line) { r.number = line[0]; r.lat = line[1] / 1e5; r.lon = line[2] / 1e5; }
    })));
    // a street in several pieces: the piece that has the house first – never a house in another town before the right street
    for (let k = 1; k < out.length; k++) {
      const r = out[k], first = out.findIndex((o) => !o.number && o.kind === "street" && o.name === r.name && km(o.lat, o.lon, r.lat, r.lon) < 2);
      if (r.number && first >= 0 && first < k) out.splice(first, 0, ...out.splice(k, 1));
    }
  }
  return out.map((r) => ({ name: r.number ? `${r.name} ${r.number}` : r.name, kind: r.number ? "address" : r.town ? "place" : r.kind, area: r.names.areaOf(r.i), lat: r.lat, lon: r.lon, exact: r.exact }));
}
