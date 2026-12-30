// The search of the trial (README.md): the pieces of the index for the query's words, then the names of the areas it may mean, all at once.
import { Names, nearPieces, oneMistake, plain, queryWords, tokens, unpack, Where } from "./names.js";
import { landIn, landNamed } from "./lands.js";
import { alsoTown, KIND_WORDS, kindsOf, landscapeOf, landscapeSlip, onlyKind, says, sortOf } from "./kinds.js";

const PIECES = "pieces", CELLS = "cells"; // towns, peaks, huts, stations and well-known sights by the letters of their words; the names of each area
const LISTS = [PIECES, CELLS], MEMORY = 60e6; // bytes of names kept, of the 128 MB a worker has
const TOWNS = new Set(["city", "town", "village", "borough", "suburb", "quarter", "area"]);
const SPACES = 3;        // towns a query may mean, searched side by side
const MORE_SPACES = 12;  // further towns of the same name, when the first ones have nothing
const MARGIN_KM = 5;     // a street or restaurant may lie across the area's border
const PEAK_KM = 20;     // a peak or hut named with a town
const MAX_CELLS = 8;     // areas of one question (Workers open six connections at a time, the others wait briefly)
const FAMOUS = { begun: 12, whole: 25 }; // how much more important (10 × log10 of the inhabitants) an approximate town must be
                                         // to stand beside results that match exactly: begun = they only begin like the query
const GREAT = 60;        // a city of a million: no typing mistake hides a town more important than that
const FAR = { km: 3000, imp: 38 }; // a place of less than 6,000 people on another continent: hardly what somebody means who writes a name nearly right
const ROWS = 10;
const FAR_OFF = { km: 3000, imp: 43, reach: 100 }; // the app's FarOffPlaces.kt: 3,000 km, 20,000 people (10 · log10), 100 km
const NEAR_NAMED = 4; // "See Braies" is the lake of that name before the lakes near the village Braies
const AROUND_KM = 50, KNOWN_TOWN = 50; // a name without its town: how far it may be; a town of 100,000 is meant also from far away
const MOST_READS = 40; // of one question: what is only tried because nothing fits yet ends here (six are read side by side, about 40 ms each time)
const HOUSE_READS = 6; // pieces of streets whose house numbers are read, side by side
// words that need not match (the same list as JOIN in build_index.py): they join the others, or name a kind that the name itself may leave out
const JOIN = new Set("in im am an der die das den von vom bei zu zum zur le la les de du des et il lo di del della al the of at da do dos das el los las".split(" "));
const joins = (w) => [...JOIN].some((j) => j.length > 2 && oneMistake(w, j)); // "an derE rms"
// kinds of streets, often shortened or left out ("R Fogueteiros" for "Rua dos Fogueteiros")
const WAY = new Set("r rua av avenida ave avenue avda via viale v rue bd boulevard blvd bulevar calle c cl plaza pl place pc praca trg ulica ul ulice strada str piazza corso largo chemin ch route rte impasse travessa tv cesta iela gatve g odos leoforos street road rd drive dr lane ln court ct circle cir way boulevard parkway pkwy highway hwy terrace ter trail trl crescent cres close circuit cct parade pde esplanade square sq loop mews grove pasaje psje privada circuito".split(" "));
const SIGHTS = new Set(["castle", "museum", "attraction", "church", "hotel", "airport"]); // the well-known ones, in memory
export const KIND = new Set([...KIND_WORDS, ...WAY]); // words that need not match
const AND = new Set("und and e et y".split(" "));
const SMALL_PLACES = new Set("hamlet isolated_dwelling farm locality suburb neighbourhood quarter island region country".split(" "));
// what is called just so, to the letter, leads; a summit before the lift and the viewpoint of its name. Not stations and hamlets: a town may have the name
const PLACES = new Set("hamlet suburb neighbourhood quarter region country".split(" ")); // that may have such a word in their name: "Zell am See"
const KNOWN_ISLAND = 25; // its name is written in about eight languages
const LEADS = new Map([["region", 1.5], ["country", 1.5], ["island", 1.5], ["peak", 1.5], ["hill", 1.5], ["ridge", 1.5], ...["saddle", "spring", "waterfall", "hut", "bivouac", "castle", "viewpoint", "lift", "cave", "glacier", "valley", "ruins", "park", "ferry", "bus", "tram"].map((k) => [k, 0.75])]);
const COUNTRY = 3; // what a country gets when the question is its name
const REGION_KM = 150; // from the middle of a region to the town it is called after
const TWO_SCRIPTS = /(?<=[^\p{Script=Latin}\P{L}]) +(?=\p{Script=Latin})|(?<=\p{Script=Latin}) +(?=[^\p{Script=Latin}\P{L}])/u; // "鳳凰山 Lantau Peak"
// where to eat, sleep and shop: many have the same name, the near one is meant, not the one that is called so to the letter
const WIDE = new Set(["glacier", "ridge"]); // often drawn in several pieces
const UNDER_LAKE = new Set("lift bus tram ferry train restaurant cafe bar fast_food hotel guest_house hostel camping parking".split(" ")); // often have the name of a lake
const ALM = new Set("hut bivouac isolated_dwelling farm locality hamlet restaurant cafe bar hotel guest_house".split(" "));
const NEAR_ONES = new Set("restaurant cafe bar fast_food bakery shop bike_shop hotel guest_house hostel charging parking".split(" "));
const STOPS = new Set(["bus", "tram"]);
const LONG_KINDS = KIND_WORDS.filter((w) => w.length > 6 && !alsoTown(w));
const kindMeant = (w, common) => (w.length < 6 || KIND.has(w) || common.has(w) || w === "mountain" ? w : LONG_KINDS.find((k) => oneMistake(w, k)) ?? w); // "Bahnhfo"; many names have [common] words, they are no mistakes ("Mountain" is no "Fountain")
// "Hüte", "Biwk": as short as names that differ in one letter ("Butte"), so only tried when nothing is called as typed
const SHORT_KINDS = KIND_WORDS.filter((w) => w.length > 4 && w.length < 7 && !alsoTown(w)), shortKind = (w) => (w.length < 4 || w.length > 7 || KIND.has(w) ? w : SHORT_KINDS.find((k) => oneMistake(w, k)) ?? w);
/** "Marling S", "Pasing S-Bahn": the station of a town. */
const stations = (words) => words.flatMap((w, i) => (/^[su]$/.test(w) && words[i + 1] === "bahn" || w === "s" && i > 0 && i === words.length - 1 && words[i - 1].length > 2 ? "bahnhof" : w === "bahn" && /^[su]$/.test(words[i - 1]) ? [] : w));

// words that many peaks and sights share: with a town's name they do not mean a peak ("Cerro …" near Estrella for "Cerro de la Estrella")
const COMMON = new Set(("monte mont mount montagne cerro pico pic puy puig punta pointe pizzo piz poggio cima cime col colle sasso croix croce dealul muntele varful vrh hora gora hoher kleiner grosser grosse kleine berg san santa santo sankt st saint sveti "
  + "stadion stadium stade turm tower tour torre pont bridge brucke notre dame").split(" "));

const wrapped = (lon) => lon - 360 * Math.round(lon / 360); // the short way, also across the date line
const km = (aLat, aLon, bLat, bLon) => Math.hypot((aLat - bLat) * 111.3, wrapped(aLon - bLon) * 111.3 * Math.cos(((aLat + bLat) / 2) * Math.PI / 180));
const cellOf = (lat, lon) => {
  const r = lat * Math.PI / 180;
  return `${Math.floor((lon + 180) / 360 * 1024)}-${Math.floor((1 - Math.asinh(Math.tan(r)) / Math.PI) / 2 * 1024)}`;
};

const numberOf = (cell) => { const [x, y] = cell.split("-"); return x << 10 | parseInt(y) | (cell.endsWith("+") ? 1 << 20 : 0); };

/** The areas around a point, its own first. */
export function cellsAround(lat, lon) {
  const dy = MARGIN_KM / 111.3, dx = dy / Math.cos(lat * Math.PI / 180), out = new Set();
  for (const a of [0, -1, 1]) for (const b of [0, -1, 1]) out.add(cellOf(lat + a * dy, lon + b * dx));
  return [...out];
}

/** The areas a town may mean: its own, those in which it has streets, then its surroundings. */
function cellsOf(s) {
  const around = cellsAround(s.lat, s.lon), own = s.at === undefined || !s.names.cellOff ? [] : [...s.names.cellAt.subarray(s.names.cellOff[s.at], s.names.cellOff[s.at + 1])];
  return [...new Set([around[0], ...own.map((c) => `${c >> 10}-${c & 1023}`), ...around])];
}

/** How many words of [name] the query does not say; of a name in two languages the better half counts. */
const unsaid = (name, words) => Math.min(...name.split(/ [-/] /).map((n) => tokens(n).filter((t) => !words.includes(t) && !JOIN.has(t) && !KIND.has(t)).length));

/** Items whose words match the query words: item → { names, i, mask of matched words, cost }. [files]: the names files to look
 *  into for each word; an item stands in several pieces of the index and is known by its number there. */
function hits(files, words, last) {
  const found = new Map();
  words.forEach((q, bit) => {
    const best = new Map(); // item → [cost, its file, its place there]
    for (const names of files[bit]) for (const [w, cost] of names.match(q, bit === last, KIND.has(q))) {
      for (let k = names.postOff[w]; k < names.postOff[w + 1]; k++) {
        const i = names.post[k], id = names.id ? names.id[i] : i, b = best.get(id);
        if (!b) best.set(id, [cost, names, i]); else if (cost < b[0]) b[0] = cost;
      }
    }
    for (const [id, [cost, names, i]] of best) {
      const f = found.get(id), typo = cost && cost !== 0.5 ? 1 : 0;
      if (f) { f.mask |= 1 << bit; f.cost += cost; f.typos += typo; f.begun ||= cost === 0.5; } else found.set(id, { names, i, mask: 1 << bit, cost, typos: typo, begun: cost === 0.5 });
    }
  });
  return found;
}

/** Does the shown name say none of the words that led to it? */
function byOtherName(name, h, words) {
  const shown = tokens(name).join(""), all = words.every((w) => COMMON.has(w)); // the town of Burg is called so
  return h.typos === 0 && !words.some((w, b) => h.mask & 1 << b && (all || !COMMON.has(w)) && shown.includes(w));
}

const bits = (m) => { let n = 0; for (; m; m &= m - 1) n++; return n; };

const SLOW_MS = 300; // 9 of 10 waits for the storage are under 100 ms

/** [read], and once more when it is slow or fails: now and then the storage hangs for seconds while others get their answer. */
export async function twice(read, may = () => true, slow = SLOW_MS) {
  let timer;
  const again = new Promise((ok, no) => { timer = setTimeout(() => (may() ? read().then(ok, no) : no()), slow); });
  try { return await Promise.any([read(), again]); } catch (e) { throw e.errors?.[0] ?? e; } finally { clearTimeout(timer); }
}

/** Files of one request, each read once and kept in [memory], which lives longer; every wait counts as a step (reads that run side by side are one step). */
export class Reader {
  constructor(store, memory) { this.store = store; this.memory = memory; this.reads = 0; this.bytes = 0; this.steps = []; this.flight = new Map(); }

  /** The list of what lies where in the packs of [kind]. Asked for by several at once it is read once – within this request: a worker must
   *  not wait for what another request reads. */
  async where(kind) {
    const kept = this.memory.get(kind);
    if (kept) return kept;
    if (!this.flight.has(kind)) this.flight.set(kind, (async () => {
      this.reads++;
      const o = await this.store.get(`${kind}.dir.gz`);
      if (!o) throw new Error(`${kind}.dir.gz is missing`);
      this.bytes += o.size ?? 0;
      const list = new Where(await unpack(o.body.pipeThrough(new DecompressionStream("gzip"))));
      this.memory.set(kind, list);
      return list;
    })());
    return this.flight.get(kind);
  }

  /** A piece of the index (build_index.py "shards"); null: no word is so. */
  async piece(key) { return this.small(PIECES, key, key); }

  /** The piece with the words that are [q] or begin with it: big ones are cut by the next letter. */
  async pieceOf(q) {
    const list = await this.where(PIECES);
    for (let n = q.length; n > 0; n--) if (list.find("a" + q.slice(0, n)) >= 0) return this.piece("a" + q.slice(0, n));
    return null;
  }

  /** The names of an area; null: no names there. */
  async area(cell) { return this.small(CELLS, cell, numberOf(cell)); }

  async small(kind, key, sorted) {
    const list = await this.where(kind), i = list.find(sorted);
    if (i < 0) return null;
    const [pack, range] = list.range(list.place[i], 0, list.length[i]);
    return this.names(`${kind} ${key}`, `${kind}-${pack}.bin`, range);
  }

  async houses(cell, offset, length) {
    const list = await this.where(CELLS), [pack, range] = list.range(list.houses[list.find(numberOf(cell))], offset, length);
    this.reads++;
    const o = await this.store.get(`${CELLS}-${pack}.bin`, range);
    if (!o) return "";
    this.bytes += length;
    return new Response(o.body).text();
  }

  async names(key, file, range) {
    const kept = this.memory.get(key);
    if (kept !== undefined) { this.memory.delete(key); this.memory.set(key, kept); return kept; } // the one used last goes last
    if (!this.flight.has(key)) this.flight.set(key, this.fetch(key, file, range)); // two words may need the same piece
    return this.flight.get(key);
  }

  async fetch(key, file, range) {
    this.reads++;
    const o = await this.store.get(file, range);
    if (!o) return null;
    this.bytes += range.range.length;
    const names = new Names(await unpack(o.body.pipeThrough(new DecompressionStream("gzip"))));
    this.memory.set(key, names);
    let sum = 0;
    for (const v of this.memory.values()) sum += v.size ?? 0;
    for (const [k, v] of this.memory) if (sum > MEMORY && !LISTS.includes(k) && k !== key) { this.memory.delete(k); sum -= v.size; }
    return names;
  }

  async step(name, work) {
    const before = this.reads, t = Date.now(), r = await work();
    if (this.reads > before) this.steps.push({ name, reads: this.reads - before, ms: Date.now() - t });
    return r;
  }
}

/** The house number of a query and its other words, without the postcode: "Hauptstr. 5 a, 40721 Hilden", "12 Rue des Clefs". */
export function parts(asked) {
  // "中山路12巷5號": the house is the number before "number"
  const text = plain(asked), house = /(\d+)(?:[-之]\d+)?\s*[號号]/.exec(text), all = queryWords(house ? text.replace(/[號号]/g, " ") : text).slice(0, 12);
  let at = house ? all.lastIndexOf(house[1]) : all.findIndex((t, i) => /^\d{1,3}[a-z]?$/.test(t) && (i > 0 || all.length > 1));
  if (at < 0) { // four digits are a postcode, unless a comma or the end follows
    const m = /[^\d,]\s(\d{4})\s*(,|$)/.exec(text);
    at = m ? all.indexOf(m[1]) : -1;
  }
  // "12345 Main St, Denver": in America the house number has up to five digits, a postcode stands before a town instead
  if (at !== 0 && /^\s*\d{4,5}\s.*\b(street|st|road|rd|avenue|ave|drive|dr|lane|ln|court|ct|circle|cir|way|boulevard|blvd|parkway|pkwy|highway|hwy|place|pl|terrace|ter|trail|trl)\b/i.test(text)) at = 0;
  // of several numbers before the comma one is the house, the others belong to the street: "10458 147 St, Edmonton", "Straße des 17. Juni 135, Berlin"
  const street = text.split(",", 1)[0], cut = house ? all.length : text.includes(",") && !/\d\s*[-–/]\s*\d/.test(street) ? queryWords(street).length : 0;
  const several = [...all.keys()].filter((i) => i < cut && (/^\d{1,3}[a-z]?$/.test(all[i]) || i === 0 && /^\d{4,5}$/.test(all[i]) || i === cut - 1 && /^\d{4}$/.test(all[i])));
  if (several.length > 1 && !house) at = several[0] === 0 && !JOIN.has(all[1]) ? 0 : several.at(-1);
  const names = new Set(several.length > 1 ? several.filter((i) => i !== at && all[i].length < 5) : []);
  let number = at >= 0 ? all[at] : null, skip = at;
  if (number && /^[a-z]$/.test(all[at + 1] ?? "") && all.length > at + 1 && /\d\s?[a-z]\s*(,|$)/i.test(text)) { number += all[at + 1]; skip = at + 1; }
  const named = all.filter((t, i) => (at < 0 || i < at || i > skip) && (names.has(i) || !/^\d{4,}$/.test(t) && !(number && /^\d+[a-z]?$/.test(t))));
  return { number, named };
}

/** Where the house [number] stands in a street's list, relative to the street: { number, at }; "648/12": either number. Without the house
 *  itself, a line of numbers from one point to another ("12~30~2") tells about where. */
export function houseIn(list, number) {
  const lines = list.split("\n").map((l) => l.split("\t")), of = (l) => l && { number: l[0], at: [+l[1], +l[2]] };
  const own = lines.find(([n]) => !n.includes("~") && tokens(n).join("") === number) ?? lines.find(([n]) => !n.includes("~") && tokens(n).includes(number));
  if (own || !/^\d+$/.test(number)) return of(own);
  for (const [range, a, o, a2, o2] of lines) {
    const [from, to, step] = range.split("~").map(Number), k = (number - from) / (to - from);
    if (step && k >= 0 && k <= 1 && (number - from) % step === 0) return { number, at: [Math.round(+a + k * (a2 - a)), Math.round(+o + k * (o2 - o))] };
  }
  return undefined;
}

const CITY = 50; // 100,000 people: a town that is called like a kind ("Burg") and stands before the next one of the kind
const NEARBY_KM = 50; // who asks only for a kind means one near by
const reach = (r) => (r.imp >= 44 ? 9 : r.kind === "peak" || r.kind === "saddle" ? 2.5 : r.kind === "place" && r.imp >= 30 ? 5 : r.kind === "place" ? 3.5 : 2); // how far a place is still "at" a town or peak

/** The rows for [text]; [near]: the rough position. A question that is only the word for a kind means the next one, with or without a name. */
export async function search(text, near, reader) {
  const { common } = await reader.step("lists", () => reader.where(PIECES));
  const all = stations(queryWords(text)), typed = all.filter((w) => !JOIN.has(w) && (!AND.has(w) || all.length < 3)), words = typed.map((w) => shortKind(kindMeant(w, common))), kind = onlyKind(words);
  let [rows, next] = await Promise.all([named(text, near, reader), kind ? nextOnes(kind, words, near, reader) : []]);
  // "Sesellift" is the kind with a mistake, unless something is called just so
  if (!kind || words.some((w, i) => w !== typed[i] && rows.some((r) => tokens(r.name).includes(typed[i])))) {
    if (!kind) rows = await atTown(rows, words, near, reader);
    // "Eibseeseilbahn": none is called so, but there are some at the Eibsee
    if (!kind && !rows.some((r) => r.exact)) for (const other of otherways(words.join(" "))) {
      const there = await atTown(await named(other, near, reader), other.split(" "), near, reader);
      if (there.some((r) => r.exact)) { rows = there; break; }
    }
    return rows.map(({ imp, ...row }) => row);
  }
  const towns = rows.filter((r) => r.kind === "place" && r.exact && r.imp >= 15 && r.name.split(" / ").some((n) => tokens(n).join(" ") === words.join(" ")));
  const city = towns.filter((r) => r.imp >= CITY), here = (r) => km(near.lat, near.lon, r.lat, r.lon) < NEARBY_KM;
  if (!next.length) return [...city, ...rows.filter((r) => !city.includes(r) && here(r))].map(({ imp, ...row }) => row);
  return [...city, ...next.slice(0, 3), ...towns.filter((r) => r.imp < CITY && here(r)), ...next.slice(3)].slice(0, ROWS).map(({ imp, ...row }) => row);
}

/** "Café Les Houches", "Hütte Zugspitze": where none of that kind is called so, the ones at the town or peak of that name. */
async function atTown(rows, words, near, reader) {
  const kinds = kindsOf(words), sort = words.filter((w, b) => kinds[b]), kind = sort.length ? onlyKind(sort) : null;
  const rest = words.filter((w, b) => !kinds[b]).sort().join(" ");
  if (!kind || !rest || /\d/.test(rest)) return rows;
  const at = rows.find((r) => !r.number && (r.kind === "place" || r.kind === "peak" || r.kind === "saddle" || SMALL_PLACES.has(r.kind) || r.kind === "lake") && !kind.main.has(r.kind)
    && r.name.split(" / ").some((n) => tokens(n).filter((t) => !JOIN.has(t)).sort().join(" ") === rest));
  if (!at) return rows;
  const so = rows.filter((r) => r.exact && (kind.main.has(r.kind) || kind.named.has(r.kind)));
  if (at.imp < KNOWN_TOWN && so.some((r) => km(near.lat, near.lon, r.lat, r.lon) < NEARBY_KM || km(at.lat, at.lon, r.lat, r.lon) < reach(at))) return rows;
  const there = (await nextOnes(kind, sort, at, reader, reach(at))).filter((r) => !so.some((s) => s.name === r.name && km(s.lat, s.lon, r.lat, r.lon) < 0.2));
  return there.length ? [...so.slice(0, 3), ...there, ...rows.filter((r) => r === at)].slice(0, ROWS) : rows;
}

/** The nearest places of a kind; where the person's own area has none, in the eight around it. */
async function nextOnes({ main, named, narrow }, words, near, reader, within = Infinity) {
  const seen = new Set();
  const look = async (cells) => (await Promise.all(cells.filter((c) => !seen.has(c) && seen.add(c)).flatMap((c) => [[c, false], [`${c}+`, true]]).map(async ([c, goals]) => [await reader.area(c), goals]))).flatMap(([names, goals]) => {
    const some = [];
    for (let i = 0; names && i < names.head.items; i++) {
      const kind = main.has("airport") ? sortOf(names.kindOf(i), () => names.name(i)) : names.kindOf(i), right = main.has(kind);
      if (!right && !named.has(kind) && !(goals && narrow)) continue;
      const lat = names.lat[i] / 1e5, lon = names.lon[i] / 1e5, said = (narrow || !right) && words.some((w) => says(names.name(i), w));
      // what may be another sort ("Pizzeria" for a restaurant that does not say so) stands as if it were further away
      if (right || said) some.push({ kind, names, i, lat, lon, km: km(near.lat, near.lon, lat, lon) * (narrow && !said ? 1 + 15 * narrow : 1) + (narrow && !said ? 10 * narrow : 0) });
    }
    return some;
  });
  const own = cellsAround(near.lat, near.lon), [x, y] = own[0].split("-").map(Number);
  let found = await reader.step("areas", () => look(own));
  if (!found.length && within === Infinity) found = await reader.step("areas", () => look([-1, 0, 1].flatMap((a) => [-1, 0, 1].map((b) => `${x + a & 1023}-${y + b}`))));
  if (within < Infinity) found = found.filter((f) => km(near.lat, near.lon, f.lat, f.lon) <= within);
  found.sort((a, b) => a.km - b.km);
  const out = [];
  for (const { kind, names, i, lat, lon } of found) {
    if (out.length === ROWS) break;
    const row = { sub: kind, street: undefined, name: names.name(i), kind, area: names.areaOf(i), lat, lon, exact: true };
    if (!out.some((o) => o.kind === row.kind && (o.name === row.name || !row.name) && km(o.lat, o.lon, lat, lon) < 0.15)) out.push(row);
  }
  return out;
}

/** A name with a word for a kind that is called so by nobody, written otherwise: "Eibseeseilbahn" → "Eibsee Seilbahn", "Drei Zinnen Hütte" → "Dreizinnen Hütte". */
function otherways(text) {
  const words = queryWords(text).filter((w) => !JOIN.has(w)), kinds = kindsOf(words), out = [];
  words.forEach((w, i) => {
    const k = kinds[i] ? null : KIND_WORDS.filter((k) => k.length > 3 && w.endsWith(k) && w.length > k.length + 2).sort((a, b) => b.length - a.length)[0];
    if (k) out.push(words.toSpliced(i, 1, w.slice(0, -k.length), k).join(" "));
    if (kinds.some(Boolean) && !kinds[i] && i + 1 < words.length && !kinds[i + 1] && !/\d/.test(w + words[i + 1])) out.push(words.toSpliced(i, 2, w + words[i + 1]).join(" "));
  });
  return out.slice(0, 2);
}

/** Is [name], or one of the names it is made of, one of [texts] to the letter? */
const isCalled = (name, texts) => [name, ...name.split(" / "), ...name.split(TWO_SCRIPTS), ...name.split(/ [–-] /)].some((n) => texts.has(queryWords(n).join(" ")));

/**
 * The rule for a word like "Insel", "See", "Berg" beside a name, the same in the app (QueryMeaning.kt): of what is called just as typed, with or without that word (by one of
 * its names), first what is of the kind, or a town that has the word in its own name ("Zell am See"); then the others called so; then the rest. In each group the known and
 * near ones first.
 */
function byGroup(rows, land, near) {
  const texts = new Set([land.whole, ...land.without]), whole = new Set([land.whole]);
  const group = (r) => {
    const known = r.imp >= KNOWN_ISLAND, close = km(near.lat, near.lon, r.lat, r.lon) < AROUND_KM, right = land.is(r.kind);
    // of another name only the words are known, not whether they are all of it: "Lake Garda" is the Lago di Garda
    if (!r.exact || !isCalled(r.name, texts) && !(right && known && !r.beside)) return 6;
    const first = right || (r.kind === "place" || PLACES.has(r.kind)) && isCalled(r.name, whole);
    return (first ? 0 : 3) + (known && first || close ? 0 : 1);
  };
  const groups = new Map(rows.map((r) => [r, group(r)]));
  return { rows: rows.toSorted((a, b) => groups.get(a) - groups.get(b)), first: rows.some((r) => groups.get(r) < 3), group: (r) => groups.get(r) };
}

/** The rows of [text]; a word like "Insel" need not be in the name when no such island, and no town, is called as typed. */
async function meant(text, near, reader, country = null) {
  const rows = await find(text, near, reader, false, country), land = landscapeOf(text, JOIN);
  if (!land || queryWords(text).some((w) => WAY.has(w)) || parts(text).number || byGroup(rows, land, near).first) return rows;
  const found = (await find(text, near, reader, false, country, true)).filter((r) => r.exact && !rows.some((o) => o.exact && o.name === r.name && o.kind === r.kind && km(o.lat, o.lon, r.lat, r.lon) < 1));
  const all = byGroup([...found, ...rows], land, near);
  // what is only of the kind and has the name in it: not from another continent
  const some = all.rows.filter((r) => all.group(r) < 6 || !found.includes(r) || land.is(r.kind) && (r.imp >= KNOWN_ISLAND || km(near.lat, near.lon, r.lat, r.lon) < FAR.km));
  return (some.some((r) => r.exact) ? some.filter((r) => r.exact) : some).slice(0, ROWS);
}

async function named(text, near, reader) {
  let rows = await meant(text, near, reader);
  // "Insle Helgoland": only when nothing is called as typed, and when such an island is
  const slip = rows.some((r) => r.exact) || parts(text).number ? null : landscapeSlip(queryWords(text), JOIN);
  if (slip) {
    const other = await named(slip.text, near, reader);
    if (other[0]?.exact && slip.kinds.has(other[0].kind)) return other;
  }
  if (!rows.some((r) => r.exact)) {
    const all = queryWords(text), meant = all.map(shortKind);
    const other = all.length > 1 && meant.some((w, i) => w !== all[i]) ? await find(meant.join(" "), near, reader) : [];
    if (other.some((r) => r.exact)) rows = other;
  }
  rows = await inLand(text, rows, near, reader);
  if (!rows.some((r) => r.exact)) for (const other of otherways(text)) {
    const found = (await find(other, near, reader)).filter((r) => r.exact);
    if (found.length) { rows = [...found, ...rows].slice(0, ROWS); break; }
  }
  const comma = text.lastIndexOf(",");
  return (comma > 0 && rows.every((r) => r.part && r.kind === "place") ? await withoutTown(rows, text.slice(0, comma), near, reader) : rows)
    .map(({ part, beside, ...row }) => row);
}

/** "Santo Antao Kap Verden", "Bergen Niederlande": what is called so in the country that is named, before what fits the words by chance (a
 *  "Calle España" in Valencia). What says the country in its own name ("England Birmingham Mission") stays behind the town, and so does a street or a kind that was found
 *  ("Hotel Jamaica"). */
async function inLand(text, rows, near, reader) {
  const land = landIn(text), rest = land && queryWords(land.rest), exact = rows.filter((r) => r.exact);
  if (!rest || rest.every((w) => KIND.has(w))) return rows;
  if (exact.length && rest.some((w) => KIND.has(w))) return rows;
  const whole = [...rest, ...land.said.split(" ")], own = exact.filter((r) => whole.every((w) => tokens(r.name).includes(w)));
  const there = (await meant(land.rest, near, reader, land.codes)).filter((r) => !r.part && (r.exact || !exact.length));
  if (!there.length || own.length && there[0].kind !== "place") return rows;
  return [...there.slice(0, ROWS - Math.min(2, own.length)), ...own.slice(0, 2)];
}

/** Nothing has the name and the town: "Red Fish, Aruba", "Subway, Central District". What is called just so near the town that was
 *  understood, or near the person if none was, as approximate rows behind the best town. A street only without a town: most towns have a Main Street. */
async function withoutTown(rows, name, near, reader) {
  const town = rows.find((r) => r.imp >= KNOWN_TOWN || km(near.lat, near.lon, r.lat, r.lon) < 2 * AROUND_KM), from = town ?? near;
  const found = (await find(name, from, reader, true)).filter((r) => r.exact && r.kind !== "place" && !(town && (r.kind === "street" || r.kind === "address")) && km(from.lat, from.lon, r.lat, r.lon) < AROUND_KM);
  return [...rows.slice(0, 1), ...found.map((r) => ({ ...r, exact: false })), ...rows.slice(1)].slice(0, ROWS);
}

/** [strict]: only what is called just so near by – no mistakes, no further towns. [land]: only in the country with these codes. */
async function find(text, near, reader, strict = false, land = null, landscape = false) {
  const abroad = (names, i) => land && !land.includes(names.areaOf(i));
  const { number, named } = parts(text);
  let core = (number ? named : stations(named)).filter((t) => !JOIN.has(t));
  if (core.some((t) => t.length > 3)) core = core.filter((t) => t.length > 1); // "Viby J", "Jonavos m."
  // "Bahnhfo Hünfeld": a mistyped kind is the kind, not a name
  const { common } = await reader.step("lists", () => reader.where(PIECES));
  core = core.map((w) => kindMeant(w, common));
  const words = core.length ? core : named;
  if (!words.length) return [];
  const last = words.length - 1, whole = (1 << words.length) - 1;
  const kinds = kindsOf(words, landscape), isKind = (w, b) => Boolean(kinds[b]) || KIND.has(w);
  // what has to match: every word but the kinds, unless there is nothing else
  const must = words.reduce((m, w, i) => (isKind(w, i) ? m : m | 1 << i), 0) || whole;
  // a short word is too short for typing mistakes ("Puy dde Gourdièges"): beside a longer one it may be missing, the row is then approximate
  const long = words.filter((w, i) => w.length > 3 && must & 1 << i).length;
  const full = words.reduce((m, w, i) => ((w.length < 4 ? i < last || long > 1 : w.length === 4 && long > 1 && joins(w)) ? m & ~(1 << i) : m), must) || must;
  // a kind that the query names: rows of that kind have the word, whatever they are called. One of another kind that does not say it is not
  // meant ("Gasthof Sessellift" is no lift) and only stands in when nothing fits: [alien]
  const kindMask = (k) => kinds.reduce((m, a, b) => (a && (a.main.has(k) || a.named.has(k)) ? m | 1 << b : m), 0);
  const fit = (k, name, mask) => {
    let value = 0, n = 0, alien = false, right = 0; // right: the words that its kind fulfils
    kinds.forEach((a, b) => {
      if (!a) return;
      const said = Boolean(mask & 1 << b) || says(name, words[b]);
      n++;
      if (a.main.has(k)) { value += said ? 1.15 : 1 - 5 * a.narrow; right |= 1 << b; }
      else if (a.named.has(k)) value += said ? 0.9 : 0.3;
      else if (!said) { value -= 1.5; alien = true; }
    });
    return { value: n ? value / n : 0, alien, right };
  };
  const strayed = (h, lat, lon) => (h.typos && km(near.lat, near.lon, lat, lon) > FAR.km ? 1 : 0); // a similar name on another continent
  const exact = (h, mask) => h.typos === 0 && (mask & must) === must;
  // a word for a kind is not looked up beside others: thousands of names say "Hotel"; the names that the others find tell
  const dull = words.map((w, b) => isKind(w, b) && !alsoTown(w)), own = Promise.all(cellsOf({ lat: near.lat, lon: near.lon }).slice(0, 2).map((c) => reader.area(c)));
  own.catch(() => {}); // awaited below: the person's own surroundings are needed in any case, and wait for no word
  // nor is "San" beside "Francisco"; of "San José" the word that fewer names have is, and of what stands behind the comma, the town, one as well
  const behind = new Set(text.includes(",") ? queryWords(text.slice(text.lastIndexOf(",") + 1)) : []), from = words.findLastIndex((w) => !behind.has(w)) + 1;
  // the town as it stands behind the comma, whole and without a mistake, before towns that are only like a word of the street ("Juan José Morosoli, Rocha")
  const tail = words.reduce((m, w, b) => (b < from ? m : m | 1 << b), 0) & full, isTail = (h) => from > 0 && tail > 0 && !h.typos && !h.begun && (h.mask & tail) === tail;
  // the stops of Switzerland are written the other way round: "Bergün/Bravuogn, posta"; "81A Ranfurly Road, Epsom" is not in Ranfurly
  const front = from > 0 && !number && !words.some((w) => WAY.has(w)) ? full & ~tail : 0;
  const country = landNamed(text), asked = tokens(text).join(" "), same = (name) => [...name.split(" / "), ...name.split(TWO_SCRIPTS)].some((n) => tokens(n).join(" ") === asked); // to the letter: "Brandstadl I", "Kalthäusern, Dorf"
  const half = (name) => name.split(/ [–-] /).some((n) => tokens(n).join(" ") === asked); // "Pragser Wildsee - Lago di Braies": a little less than the whole name
  const rare = words.map((w, b) => (dull[b] || !(full & 1 << b) ? Infinity : common.get(w) ?? 0)), leastOf = (some) => some.reduce((m, v, b) => (v < (some[m] ?? Infinity) ? b : m), -1);
  const least = new Set([leastOf(rare), leastOf(rare.map((v, b) => (b < from ? Infinity : v)))]);
  words.forEach((w, b) => { if (!least.has(b) && common.has(w)) dull[b] = true; });
  const some = dull.includes(false) && words.some((w, b) => !dull[b] && full & 1 << b);
  const asks = (b) => !some || !dull[b], files = words.map(() => []), here = { lat: near.lat, lon: near.lon, mask: 0, value: 0 };
  const load = (keys) => Promise.all(words.map(async (w, b) => { files[b].push(...(await Promise.all(keys(w, b))).filter(Boolean)); }));
  await reader.step("words", () => Promise.all([load((w, b) => (asks(b) ? [reader.pieceOf(w)] : [])), own]));
  const mistakes = (w) => nearPieces(w, near).map((k) => reader.piece(k));
  // nothing is called so: perhaps a mistake in the first letters. Not when the town behind the comma is known: the other words are a name in
  // it, and the names of an area are compared with their mistakes anyway. Each word costs eight reads.
  const inTown = !strict && from > 0 && tail > 0 && matches().some((h) => isTail(h) && TOWNS.has(h.names.kindOf(h.i)));
  const open = words.map((w, b) => !strict && !inTown && asks(b) && !isKind(w, b)), known = words.map((w, b) => files[b].some((names) => names.match(w, b === last, true).size));
  await reader.step("mistakes", () => load((w, b) => (open[b] && !known[b] ? mistakes(w) : [])));
  const rows = await look();
  // no name is exactly that: perhaps the word that is another name was meant differently ("Coma" for "Cima")
  const sure = rows.some((r) => r.exact && (r.begun ? r.imp + FAMOUS.begun >= GREAT : !r.town && bits(full) > 1 || r.imp + FAMOUS.whole >= GREAT));
  if (sure || !words.some((w, b) => open[b] && known[b] && nearPieces(w, near).length)) return finish(rows, number, reader, near, text);
  let left = MOST_READS - reader.reads;
  await reader.step("mistakes", () => load((w, b) => (open[b] && known[b] && (left -= nearPieces(w, near).length) >= 0 ? mistakes(w) : [])));
  return finish(await look(), number, reader, near, text);

  function matches() {
    const found = [...hits(files, words, last).values()];
    // the pieces hold a common word also with the names that have it only among their other names
    const alias = dull.map((d, b) => new Set(some && d ? files.flat().flatMap((names) => [...names.match(words[b], b === last, true).keys()].flatMap((w) => [...names.post.subarray(names.postOff[w], names.postOff[w + 1])].map((i) => names.id[i]))) : []));
    if (some && dull.includes(true)) for (const h of found) {
      const said = tokens(h.names.name(h.i));
      dull.forEach((d, b) => { if (d && (alias[b].has(h.names.id[h.i]) || said.some((t) => t === words[b] || b === last && t.startsWith(words[b])))) h.mask |= 1 << b; });
    }
    return found;
  }

  async function look() {
    const found = matches();

    // with a house number a street is meant, unless the number belongs to the name
    const noStreet = (name) => (number && !tokens(name).includes(number) ? 5 : 0);
    const rows = [], places = [];
    for (const h of found) {
      const { names: towns, i } = h;
      const island = towns.kindOf(i) === "island"; // "Lola Washbar, Curaçao"
      if (!TOWNS.has(towns.kindOf(i)) && !island || abroad(towns, i)) continue;
      const lat = towns.lat[i] / 1e5, lon = towns.lon[i] / 1e5, imp = towns.imp[i], own = towns.wordsIn(i);
      const away = 1.5 * Math.log10(1 + km(near.lat, near.lon, lat, lon) / 10);
      const matched = bits(h.mask), value = imp / 10 - 0.8 * away - 1.5 * h.cost - strayed(h, lat, lon) + 2.2 * (matched - 1) - 0.6 * Math.max(0, own - matched);
      // a place that is called just so, above all near by, stands before bigger ones that only begin so ("Forest" before "Forest Hills")
      const said = kinds.some(Boolean) && !same(towns.name(i)) || h.begun || h.typos || (h.mask & full) !== full || unsaid(towns.name(i), words) ? 0 : km(near.lat, near.lon, lat, lon) < 50 ? 3 : 1;
      // "Brocken" is also one of Schierke's names
      const { value: sort, alien } = fit("town", towns.name(i), h.mask);
      if ((h.mask & full) === full && !island) rows.push({ names: towns, i, lat, lon, imp, value: value + 2 + sort - noStreet(towns.name(i)) - (byOtherName(towns.name(i), h, words) ? 2 : 0) + said, exact: exact(h, h.mask) && !alien, begun: h.begun, town: true });
      // the town usually ends the query, or begins it ("Hilden Olive")
      if (words.length > 1 && h.mask !== whole) places.push({ names: towns, at: i, imp, begun: h.begun, lat, lon, mask: h.mask, typos: h.typos, value: value + (h.mask & (1 << last) ? 3 : 0) - (h.mask & 1 ? 1 : 0) + (isTail(h) ? 4 : 0) });
    }
    places.sort((a, b) => b.value - a.value);
    const spaces = [], first = front && places.find((p) => (p.mask & front) === front && !p.typos && !p.begun); // it has its place beside many of the other name
    for (const p of first ? [...places.slice(0, SPACES - 1), first, ...places.slice(SPACES - 1)] : places) {
      if (spaces.length === SPACES) break;
      // "Pizzeria Francesco" is one that is called so, not any pizzeria in San Francesco
      if (!spaces.some((s) => s.mask === p.mask && km(s.lat, s.lon, p.lat, p.lon) < 5)) spaces.push({ ...p, unsaid: p.imp < KNOWN_TOWN && unsaid(p.names.name(p.at), words) > 0 });
    }
    // a town that is named beside words nobody knows: shown when nothing else matches
    for (const s of spaces) if (!s.typos && !s.begun && s.mask & must) rows.push({ names: s.names, i: s.at, lat: s.lat, lon: s.lon, imp: s.imp, value: s.value - 20, exact: false, begun: false, town: true, part: true });
    for (const h of found) {
      const { names: peaks, i } = h, kind = peaks.kindOf(i), station = kind === "train";
      if (TOWNS.has(kind) || abroad(peaks, i)) continue;
      const lat = peaks.lat[i] / 1e5, lon = peaks.lon[i] / 1e5, imp = peaks.imp[i];
      let mask = h.mask, near2 = 0, town = null;
      if ((mask & full) !== full) {
        if (words.every((w, b) => !(mask & 1 << b) || isKind(w, b) || COMMON.has(w))) continue;
        // "Zugspitze Grainau": the rest of the words is a town close by
        town = spaces.find((s) => ((mask | s.mask) & full) === full && km(s.lat, s.lon, lat, lon) < (station || SIGHTS.has(kind) ? MARGIN_KM : PEAK_KM));
        if (!town) continue;
        mask |= town.mask; near2 = station || SIGHTS.has(kind) ? -1 : 1; // "Hauptbahnhof Düsseldorf" is not the one of the next town
      }
      const away = 1.5 * Math.log10(1 + km(near.lat, near.lon, lat, lon) / 10);
      // found by another name only ("Watzmann" is also one of Hocheck's names): behind those that are called so
      const other = byOtherName(peaks.name(i), h, words);
      const stop = STOPS.has(kind) && !kinds.some(Boolean) ? 1.5 : 0; // the last one meant of what is called so
      // "Schweiz" is Switzerland, whatever language it writes its name in; the Vatican lies in the data of Italy
      const isCountry = kind === "country" && country && (peaks.areaOf(i) === country || country === "VA" && peaks.areaOf(i) === "IT") && exact(h, mask);
      const letter = !stop && LEADS.has(kind) && (kind !== "island" || imp >= KNOWN_ISLAND) && (same(peaks.name(i)) || isCountry || half(peaks.name(i)) && 0.5), own = letter ? 0 : peaks.wordsIn(i), { value: sort, alien, right } = fit(kind, peaks.name(i), h.mask);
      rows.push({ land: isCountry, beside: Boolean(town), names: peaks, i, lat, lon, imp, value: 2 + near2 - (landscape && town ? NEAR_NAMED : 0) + sort - stop - noStreet(peaks.name(i)) - (other && !isCountry ? 1 : 0) + imp / 10 - 0.8 * away - 1.5 * h.cost - strayed(h, lat, lon) + (isCountry ? COUNTRY : letter ? LEADS.get(kind) * letter * (words.length > 1 && (right || !kinds.some(Boolean)) ? 2 : 1) : 0) + 2.2 * (bits(mask | right) - 1) - 0.6 * Math.max(0, own - bits(h.mask)), exact: exact(h, mask) && !alien && !town?.typos, begun: h.begun || Boolean(town?.begun), lake: kind === "lake" && (same(peaks.name(i)) || half(peaks.name(i))) });
    }

    const areas = async (cells) => {
      const rows = [], loaded = await reader.step("areas", () => Promise.all([...cells].map(async ([c, from]) => [c, from, await reader.area(c)])));
      for (const [c, from, names] of loaded) {
        if (!names) continue;
        const inArea = names.head.areas.map((a) => { // the query's words that the town or district of a street says
          const t = tokens(a);
          return words.reduce((m, w, b) => (t.includes(w) ? m | 1 << b : m), 0);
        });
        for (const [i, h] of hits(words.map(() => [names]), words, last)) {
          if (!names.name(i)) continue; // it only has another name
          const lat = names.lat[i] / 1e5, lon = names.lon[i] / 1e5, kind = names.kindOf(i), own = h.mask | kindMask(kind), said = inArea[names.area[i]] & ~own;
          const { value: sort, alien, right } = fit(kind, names.name(i), h.mask), whole2 = (own & full) === full; // the name says it all: no town is meant, only the distance to the person counts
          let best = null;
          for (const s of whole2 ? [here] : from) {
            const mask = own | s.mask | said;
            const own2 = h.mask & ~s.mask & ~said, missing = full & ~mask;
            if (!own2 || (s.typos && !(own2 & must))) continue; // together they say the whole query, the item more than the town
            // one word that nobody knows may be missing beside a name that is said completely, of a longer question with its town two
            if (missing && (h.typos || h.begun || !(own2 & must) || bits(full) < 3 && !number || bits(missing) > (s.mask && !s.typos && bits(full) > 4 ? 2 : 1))) continue;
            const dist = km(s.lat, s.lon, lat, lon);
            const v = names.imp[i] / 20 - 1.5 * h.cost + 1.2 * bits(h.mask | right) + Math.max(0, s.value) * 0.3 - (!s.mask ? 0.8 * Math.log10(1 + dist) : (s.mask & said) === s.mask ? Math.min(1, 0.03 * dist) : 0.12 * dist)
              + (said ? 1 : 0) + sort - (s.unsaid && !(own2 & must) ? 5 : 0) - (kind === "street" ? 0 : noStreet(names.name(i)));
            if (!best || v > best.value) best = { value: v, mask, begun: Boolean(s.begun), similar: s.typos > 0 };
          }
          if (!best) continue;
          const extra = unsaid(names.name(i), words), part = (best.mask & full) !== full;
          if (part && extra) continue;
          // a name that the query says completely, close by, stands before famous names that only begin like it
          const complete = whole2 && (!extra || NEAR_ONES.has(kind)) && !h.begun && !h.typos ? (km(near.lat, near.lon, lat, lon) < 10 ? 3 : 1) : 0;
          rows.push({ names, i, lat, lon, imp: names.imp[i], value: best.value - 0.4 * Math.min(extra, 4) + complete + (LEADS.has(kind) && same(names.name(i)) ? (words.length > 1 && (right || !kinds.some(Boolean)) ? 3 : 0.3) : 0), exact: !part && !alien && exact(h, best.mask) && !best.similar, begun: h.begun || best.begun, cell: c, whole: whole2, part, mask: best.mask });
        }
      }
      return rows;
    };
    const cells = new Map(); // area → the towns that led to it; every town's own area before any neighbour
    // the person's own surroundings before towns that the query only resembles
    const lists = [...spaces.filter((s) => !s.typos), ...(land ? [] : [here]), ...spaces.filter((s) => s.typos)].map((s) => [s, cellsOf(s)]);
    for (let k = 0; k < 8; k++) for (const [s, l] of lists) if (l[k] && (cells.has(l[k]) || cells.size < MAX_CELLS)) cells.set(l[k], [...(cells.get(l[k]) ?? []), s]);
    rows.push(...await areas(cells));
    // "Greer Drive" is not yet the "Greer Road" that another Burlington has
    const ways = number ? words.reduce((m, w, b) => (WAY.has(w) && w.length > 3 ? m | 1 << b : m), 0) : 0; // shorter ones are written out on the map
    if (strict || rows.some((r) => r.exact && !STOPS.has(r.names.kindOf(r.i)) && (r.names.kindOf(r.i) !== "street" || (r.mask & ways) === ways))) return rows;
    // many towns are called so and none of those had it: the next ones, the more so when a journey is planned at home ("中興里" in Taiwan)
    const next = [];
    for (const p of places) {
      if (next.length === MORE_SPACES || reader.reads + 2 * next.length >= MOST_READS) break;
      if (!p.typos && !p.begun && spaces.some((s) => s.mask === p.mask) && ![...spaces, ...next].some((s) => km(s.lat, s.lon, p.lat, p.lon) < 5)) next.push(p);
    }
    const further = new Map();
    for (const p of next) for (const c of cellsOf(p).slice(0, 2)) if (!cells.has(c)) further.set(c, [...(further.get(c) ?? []), p]);
    return further.size ? [...rows, ...await areas(further)] : rows;
  }
}

/** An alp near by stands before the inn of the same name much further away. */
function nearOnes(rows, near) {
  const away = (r) => km(near.lat, near.lon, r.lat, r.lon), called = (r) => tokens(r.names.name(r.i)).join(" ");
  const some = rows.slice(0, 2 * ROWS).filter((r) => r.exact && ALM.has(r.names.kindOf(r.i)));
  for (const r of some) {
    if (away(r) > AROUND_KM) continue;
    const before = some.find((o) => rows.indexOf(o) < rows.indexOf(r) && away(o) > away(r) + 30 && called(o) === called(r));
    if (before) rows.splice(rows.indexOf(before), 0, ...rows.splice(rows.indexOf(r), 1));
  }
}

/** A lake that is called just so stands before the lifts, stops and houses that have its name, never before a town; one near the person stays before a far lake. */
function lakesFirst(rows, near) {
  const by = (r) => km(near.lat, near.lon, r.lat, r.lon) < AROUND_KM;
  for (const r of rows.filter((r) => r.lake && r.exact)) {
    const from = rows.indexOf(r);
    let to = from;
    while (to > 0 && !rows[to - 1].town && UNDER_LAKE.has(rows[to - 1].names.kindOf(rows[to - 1].i)) && (by(r) || !by(rows[to - 1]))) to--;
    rows.splice(to, 0, ...rows.splice(from, 1));
  }
}

/** [byGroup] before the list is cut: the island "Isola Bella" is not lost behind ten others of the name. */
function groupsFirst(rows, land, near) {
  const as = new Map(rows.map((r) => [{ name: r.names.name(r.i), kind: r.town ? "place" : r.names.kindOf(r.i), lat: r.lat, lon: r.lon, imp: r.imp, exact: r.exact, beside: r.beside }, r]));
  const all = byGroup([...as.keys()], land, near);
  if (all.first) rows.splice(0, rows.length, ...all.rows.map((r) => as.get(r)));
}

/** "Capri": a known island stands before the town on it that has its name, unless that one is as large as a town that is meant from far away. (An island's worth counts
 *  languages, a town's its people: the two say nothing about each other.) */
function islandsFirst(rows) {
  const called = (r) => new Set(r.names.name(r.i).split(" / ").map((n) => tokens(n).join(" ")));
  for (const r of rows.slice(0, 3 * ROWS).filter((r) => r.exact && !r.town && r.names.kindOf(r.i) === "island" && r.imp >= KNOWN_ISLAND)) {
    const at = rows.indexOf(r), town = rows.findIndex((o) => o.town && o.exact && o.imp < KNOWN_TOWN && km(o.lat, o.lon, r.lat, r.lon) < AROUND_KM && !called(o).isDisjointFrom(called(r)));
    if (town >= 0 && town < at) rows.splice(town, 0, ...rows.splice(at, 1));
  }
}

/** A small place on another continent stands behind what is in reach with every typed word ("ola" on Sal), as in the app (FarOffPlaces.kt, the same numbers). A little known
 *  island as well, unless the question says that an island is meant and not only has the word in its name ("Isola Bella"). */
function farOffLast(rows, land, near) {
  const away = (r) => km(near.lat, near.lon, r.lat, r.lon), last = rows.findLastIndex((r) => r.exact && !r.part && away(r) <= FAR_OFF.reach);
  if (last < 0) return;
  const small = (r) => {
    const kind = r.names.kindOf(r.i);
    if (!r.town && kind !== "hamlet" && kind !== "island" || kind === "city" || away(r) <= FAR_OFF.km) return false;
    return kind === "island" ? r.imp < KNOWN_ISLAND && !(land && isCalled(r.names.name(r.i), land.without)) : r.imp < FAR_OFF.imp;
  };
  const before = rows.slice(0, last + 1);
  rows.splice(0, last + 1, ...before.filter((r) => !small(r)), ...before.filter(small));
}

/** A region stands behind the towns of its name when one of them is the town it is called after, unless it is much better known than that town, and so does
 *  one that the map has a second time (emirate, district, outline): "Fujairah", "Najran", "Córdoba". */
function regionsBehind(rows) {
  const called = (r) => new Set([...r.names.name(r.i).split(" / "), ...r.names.name(r.i).split(TWO_SCRIPTS)].map((n) => tokens(n).join(" ")).filter(Boolean));
  const some = rows.slice(0, 3 * ROWS).filter((r) => r.exact && (r.town || r.names.kindOf(r.i) === "region")).map((r) => ({ r, called: called(r) }));
  const like = (a, b) => [...a.called].some((n) => b.called.has(n));
  const near = (a, b) => a.r.names.areaOf(a.r.i) === b.r.names.areaOf(b.r.i) && km(a.r.lat, a.r.lon, b.r.lat, b.r.lon) < REGION_KM && like(a, b);
  for (const a of some.filter((a) => !a.r.town)) {
    const at = rows.indexOf(a.r), own = some.some((b) => near(a, b) && (b.r.town ? b.r.imp >= a.r.imp : rows.indexOf(b.r) < at));
    const last = own ? Math.max(...some.filter((b) => b.r.town && like(a, b)).map((b) => rows.indexOf(b.r))) : -1;
    if (last > at) rows.splice(last, 0, ...rows.splice(at, 1));
  }
}

/** Exact matches alone; without one the approximate ones; a far more important town always stays (README.md "Which rows"). */
async function finish(rows, number, reader, near, text) {
  if (rows.some((r) => !r.part)) rows = rows.filter((r) => !r.part);
  rows.sort((a, b) => b.value - a.value);
  nearOnes(rows, near);
  lakesFirst(rows, near);
  regionsBehind(rows);
  islandsFirst(rows);
  const word = landscapeOf(text, JOIN);
  if (word) groupsFirst(rows, word, near);
  farOffLast(rows, word, near);
  // "Luxemburg", asked in the town itself: the country, and the town below it
  const land = rows.findIndex((r) => r.land);
  if (land > 0) rows.unshift(...rows.splice(land, 1));
  const exact = rows.filter((r) => r.exact);
  let shown = rows;
  if (exact.length) {
    const whole = exact.some((r) => !r.begun), known = Math.max(...exact.map((r) => r.imp));
    const famous = rows.filter((r) => !r.exact && r.town && r.imp >= known + (whole ? FAMOUS.whole : FAMOUS.begun)).slice(0, 2);
    const far = exact.every((r) => r.imp < FAR.imp && km(near.lat, near.lon, r.lat, r.lon) > FAR.km);
    const similar = rows.filter((r) => !r.exact).slice(0, ROWS / 2), first = whole ? 2 : 0;
    shown = far ? [...exact.slice(0, first), ...similar, ...exact.slice(first)] : whole ? [...exact.slice(0, ROWS - famous.length), ...famous] : [...famous, ...exact];
  }
  // a street comes in several pieces (at the borders of areas, towns and districts): the piece that has the house stands for all
  const twin = (a, b) => a.name === b.name && (a.kind === "street") === (b.kind === "street") && km(a.lat, a.lon, b.lat, b.lon) < (a.kind === "street" ? 1.5 : STOPS.has(a.kind) && STOPS.has(b.kind) ? 0.25 : WIDE.has(a.kind) && a.kind === b.kind ? 5 : 0.1);
  const out = [], pieces = [];
  for (const r of shown) {
    if (out.length === ROWS) break;
    r.name = r.names.name(r.i);
    r.kind = r.names.kindOf(r.i);
    const first = out.find((o) => twin(o, r));
    if (first?.kind === "viewpoint" && (r.kind === "peak" || r.kind === "hut")) first.kind = r.kind; // it is both
    if (!first) out.push(r);
    // a sight is in memory with its country and in its area with its town: the town says more
    else if (/^[A-Z]{2}$/.test(first.names.areaOf(first.i)) && !r.town) first.area ??= r.names.areaOf(r.i) || undefined;
    if (number && r.kind === "street" && r.names.houseLen?.[r.i] && pieces.length < HOUSE_READS) pieces.push([first ?? r, r]);
  }
  await reader.step("house numbers", () => Promise.all(pieces.map(async ([, r]) => {
    const list = await reader.houses(r.cell, r.names.houseOff[r.i], r.names.houseLen[r.i]);
    const found = houseIn(list, number);
    if (found) r.house = { number: found.number, lat: r.lat + found.at[0] / 1e5, lon: r.lon + found.at[1] / 1e5, area: r.names.areaOf(r.i) };
  })));
  for (const [row, r] of pieces) if (r.house && !row.number) Object.assign(row, r.house);
  // no town named: the streets that have the house first
  if (out.some((r) => r.number && r.whole)) out.sort((a, b) => Boolean(b.number && b.whole) - Boolean(a.number && a.whole));
  // a longer street has pieces further apart: the one with the house first – never a house in another town before the right street
  for (let k = 1; k < out.length; k++) {
    const r = out[k], first = out.findIndex((o) => !o.number && o.kind === "street" && o.name === r.name && km(o.lat, o.lon, r.lat, r.lon) < 3);
    if (r.number && first >= 0 && first < k) out.splice(first, 0, ...out.splice(k, 1));
  }
  return out.map((r) => ({ sub: r.kind, street: r.name, number: r.number, name: r.number ? `${r.name} ${r.number}` : r.name, kind: r.number ? "address" : r.town ? "place" : r.kind, area: r.area ?? r.names.areaOf(r.i), lat: r.lat, lon: r.lon, exact: r.exact, part: Boolean(r.part), beside: Boolean(r.beside), imp: r.imp }));
}
