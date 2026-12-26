// One names file of the search trial (format: build_index.py): typed views on the unpacked bytes, nothing is copied.

import { LETTERS } from "./letters.js";

const dec = new TextDecoder();
const VIEW = { id: Uint32Array, lat: Int32Array, lon: Int32Array, nameOff: Uint32Array, postOff: Uint32Array, post: Uint32Array, houseOff: Uint32Array, houseLen: Uint32Array, area: Uint16Array, letters: Uint32Array, cellOff: Uint32Array, cellAt: Uint32Array,
  cells: Uint32Array, place: Uint32Array, length: Uint32Array, houses: Uint32Array };

// Greek and Cyrillic letter by letter, the same table as LATIN in build_index.py
const table = (from, to) => [...from].map((c, i) => [c, to.split(" ")[i]]);
const LATIN = new Map([...table("αβγδεζηθικλμνξοπρσςτυφχψω", "a v g d e z i th i k l m n x o p r s s t y f ch ps o"),
  ...table("абвгґдеєжзиіїйклмнопрстуфхцчшщъыэюяђјљњћџѓќѕ", "a b v g g d e ye zh z i i i i k l m n o p r s t u f kh ts ch sh sht a y e yu ya dj j lj nj c dz g k dz"),
  ...table("әғқңөұүһҳҷҙҫҡ", "a g k n o u u h h j z s k"),
  ...table("əɛɔɓɗƙŋħŧ", "e e o b d k n h t"), ["ь", ""]]);
const latin = (s) => (/[\u0127-\u029f\u0370-\u052f]/.test(s) ? [...s.replaceAll("ου", "ou")].map((c) => LATIN.get(c) ?? c).join("") : s);

const HAN = /[\u3005-\u3007\u3040-\u30ff\u3400-\u9fff\uac00-\ud7af\u1100-\u11ff]+/g;
/** Chinese, Japanese and Korean have no spaces: every two neighbouring letters are a word, as pairs in build_index.py. */
const pairs = (s) => { const r = [...s].map((c) => c.charCodeAt(0).toString(16).padStart(4, "0")); return r.length > 1 ? ` ${r.slice(1).map((c, i) => "0z" + r[i] + c).join(" ")} ` : ` 0z${r[0]} `; };

// Arabic, Hebrew, Armenian, Georgian, the scripts of India and South-East Asia, Ethiopic … (letters.js): a word begins with "0y", so that it is never
// taken for one in Latin letters. Thai and Khmer write without spaces: what stands together is one word, found from its beginning on.
const OTHER = new Map(Object.entries(LETTERS).flatMap(([from, to]) => to.split(" ").map((l, i) => [parseInt(from, 16) + i, l === "-" ? "" : l]).filter(([, l]) => l !== "_")));
const FRONT = "ال บ้าน อำเภอ จังหวัด ตำบล เขต แขวง เทศบาล เมือง ບ້ານ ເມືອງ ແຂວງ ភូមិ ស្រុក ខេត្ត ក្រុង ឃុំ".split(" "); // the Arabic article; village, district, province, town in Thai, Lao and Khmer: often left out
function others(s) {
  if (!/[\u0530-\u139f\u1780-\u17ff\u2d30-\u2d7f]/.test(s)) return s;
  let out = "", run = "";
  const close = () => {
    for (let f; (f = FRONT.find((f) => run.startsWith(f) && run.length > f.length + 2));) run = run.slice(f.length);
    const word = [...run].map((c) => OTHER.get(c.codePointAt(0)) ?? "").join("");
    if (word) out += ` 0y${word} `;
    run = "";
  };
  for (const c of s) {
    if (OTHER.has(c.codePointAt(0)) || run && /\p{M}/u.test(c)) run += c;
    else { if (run) close(); out += c; }
  }
  if (run) close();
  return out;
}

/** "６１" and "٦١" as 61, "Ａ" as A – as plain in build_index.py. */
const ZEROS = [0x660, 0x6f0, 0x966, 0x9e6, 0xa66, 0xae6, 0xb66, 0xbe6, 0xc66, 0xce6, 0xd66, 0xe50, 0xed0, 0xf20, 0x1040, 0x17e0];
export const plain = (s) => s.replace(/[\uff01-\uff5e]/g, (c) => String.fromCharCode(c.charCodeAt(0) - 0xfee0))
  .replace(/[\u0660-\u17e9]/g, (c) => { const n = c.charCodeAt(0), zero = ZEROS.find((z) => n >= z && n < z + 10); return zero ? String(n - zero) : c; });

const LONGEST = 31; // letters of a word that the index keeps
/** Lower case, no accents, words apart – as SearchText.normalize in the app, and the letters of Iceland, Croatia, Turkey and France. */
export function tokens(s) {
  return latin(others(plain(s).toLowerCase().replaceAll("ß", "ss").replaceAll("æ", "ae").replaceAll("ø", "o").replaceAll("ł", "l")
    .replaceAll("ð", "d").replaceAll("đ", "d").replaceAll("þ", "th").replaceAll("œ", "oe").replaceAll("ı", "i")
    .normalize("NFD")).replace(/\p{M}+/gu, "").replace(/['’`´ʻʼʿʾ]/g, "")).replace(HAN, pairs).split(/[^\p{L}\p{N}]+/u).filter(Boolean).map((t) => t.slice(0, LONGEST));
}

const SHORT = /^(.*)str$/, WRITTEN_OUT = { hbf: "hauptbahnhof", bhf: "bahnhof", bf: "bahnhof" };
/** The words of a query, "Mittelstr." and "Hbf" written out. */
export const queryWords = (s) => tokens(s).map((t) => WRITTEN_OUT[t] ?? t.replace(SHORT, "$1strasse"));

/** Typing mistakes allowed for a word of this length. */
export const allowed = (n) => (n < 4 ? 0 : n < 8 ? 1 : 2);

/** A left-out letter ("Bozn") weighs less than a wrong, extra or swapped one. */
const LEFT_OUT = 0.6;

/** Which letters a word has, one bit each (a digit shares bit 26) – as letters_of in build_index.py. */
const lettersOf = (code) => code.reduce((m, c) => m | 1 << (c >= 97 ? c - 97 : 26), 0);
const over = (m, max) => { let n = 0; for (; m; m &= m - 1) if (++n > max) return true; return false; };

const padded = (length) => length + ((4 - (length % 4)) % 4);

/** A names file from its stream into one buffer of the right size, which its first line tells: the big ones fit into a
 *  worker's memory once, not twice. The stream fills the buffer itself, in one read (readAtLeast): Cloudflare's streams come in small
 *  pieces, and taking each one here made the start take seconds. */
export async function unpack(stream) {
  let reader;
  try { reader = stream.getReader({ mode: "byob" }); } catch { // expected: Node's streams cannot do that
    return new Response(stream).arrayBuffer();
  }
  /** Fills [buffer] from [at] on, until it is full or the stream ends; a read hands the buffer back as a new one. */
  const fill = async (buffer, at) => {
    if (at === buffer.byteLength) return [buffer, at];
    const { value } = await reader.readAtLeast(buffer.byteLength - at, new Uint8Array(buffer, at));
    return [value.buffer, at + value.byteLength];
  };
  let start = new ArrayBuffer(65536), at = 0, end = 0;
  for (;;) { // the first line names the sections; a big area's list of towns can be long
    [start, at] = await fill(start, at);
    end = new Uint8Array(start, 0, at).indexOf(10) + 1;
    if (end || at < start.byteLength) break;
    const more = new Uint8Array(start.byteLength * 2);
    more.set(new Uint8Array(start));
    start = more.buffer;
  }
  if (!end) throw new Error("a names file is cut off");
  const all = new Uint8Array(JSON.parse(dec.decode(new Uint8Array(start, 0, end))).sections.reduce((n, [, length]) => n + padded(length), end));
  if (at > all.length) throw new Error("a names file is longer than it says");
  all.set(new Uint8Array(start, 0, at));
  const [buffer, filled] = await fill(all.buffer, at);
  if (filled < buffer.byteLength) throw new Error("a names file is cut off");
  return buffer;
}

/** A header line and the sections it names, each a view on the bytes. */
class Sections {
  constructor(buffer) {
    const bytes = new Uint8Array(buffer);
    this.size = bytes.length;
    const end = bytes.indexOf(10) + 1;
    this.head = JSON.parse(dec.decode(bytes.subarray(0, end)));
    let at = end;
    for (const [name, length] of this.head.sections) {
      const V = VIEW[name] ?? Uint8Array;
      this[name] = new V(buffer, at, length / V.BYTES_PER_ELEMENT);
      at += padded(length);
    }
  }
}

/** Where the small files are in the packs (write_list in build_index.py), by their sorted keys: the pieces' letters or the areas' numbers. */
export class Where extends Sections {
  constructor(buffer) {
    super(buffer);
    this.sorted = this.cells ?? dec.decode(this.keys).split(" ");
    this.common = new Map(Object.entries(this.head.common ?? {})); // words of so many names that their own pieces are big
  }

  /** The number of [key], or -1. */
  find(key) {
    let a = 0, b = this.sorted.length;
    while (a < b) { const m = (a + b) >> 1; if (this.sorted[m] < key) a = m + 1; else b = m; }
    return this.sorted[a] === key ? a : -1;
  }

  /** [length] bytes that begin [offset] behind a place: the number of the pack and the range in it. */
  range(place, offset, length) {
    const at = place * 4, pack = this.head.starts.findLastIndex((s) => s <= at);
    return [pack, { range: { offset: at - this.head.starts[pack] + offset, length } }];
  }
}

export class Names extends Sections {
  constructor(buffer) {
    super(buffer);
    this.groups = [];
    let first = 0, offset = 0;
    for (const [length, count] of this.head.groups) {
      this.groups.push({ length, count, first, offset });
      first += count;
      offset += length * count;
    }
  }

  name(i) { return dec.decode(this.names.subarray(this.nameOff[i], this.nameOff[i + 1])); }
  /** How many words the name has, of a name in two languages its first half; counted once, for the lists in memory. */
  wordsIn(i) {
    this.counted ??= new Uint8Array(this.head.items);
    return this.counted[i] ||= Math.min(255, tokens(this.name(i).split(" / ")[0]).length);
  }

  kindOf(i) { return this.head.kinds[this.kind[i]]; }
  areaOf(i) { return this.head.areas[this.area[i]]; }

  /**
   * Every word that matches [q]: word number → cost (0 the word itself, 0.5 q begins the word, above that typing mistakes:
   * one each, a swap of two letters is one, LEFT_OUT for a left-out letter). One pass over all words, no index lookups. [prefix]: q may be the beginning of a word; [strict]:
   * no typing mistakes.
   */
  match(q, prefix, strict = false) {
    const out = new Map();
    if (!/^[a-z0-9]{1,31}$/.test(q)) return out;
    const n = q.length, other = q.startsWith("0y") ? 2 : 0, max = strict || /\d/.test(q.slice(other)) ? 0 : allowed(n - other), code = Uint8Array.from(q, (c) => c.charCodeAt(0)), W = this.words, L = this.letters, have = lettersOf(code);
    for (const g of this.groups) {
      if (g.length < n - max) continue;
      if (g.length > n + max && !prefix) break;
      for (let w = 0, o = g.offset; w < g.count; w++, o += g.length) {
        let same = 0;
        const least = Math.min(n, g.length);
        while (same < least && W[o + same] === code[same]) same++;
        if (same === n && (g.length === n || prefix)) out.set(g.first + w, g.length === n ? 0 : 0.5);
        else if (max && g.length <= n + max && (W[o] === 48) === (code[0] === 48) && n - same + g.length - same > 0
          && !over(have & ~L[g.first + w], max) && !over(L[g.first + w] & ~have, max)) { // a mistake changes at most one letter each way
          const d = distance(code, W, o, g.length, same, max);
          if (d <= max) out.set(g.first + w, d === g.length - n ? d * LEFT_OUT : d); // as many mistakes as letters missing: all left out
        }
      }
    }
    return out;
  }
}

/** The part of the world, as zone_of in build_index.py. */
const zoneOf = (lat, lon) => (lon < -30 ? (lat > 15 ? "n" : "s") : lon < 60 ? (lat > 34 ? "e" : "a") : lat > 45 ? "r" : lon < 92 ? "i" : lat > 21 ? "c" : "o");

/** The pieces of the index (near_keys in build_index.py) that hold [q] when there is a mistake in it – wrong, left out, one too many or
 *  swapped, also in its first letters: of all places in the parts of the world around [near], and of the important ones everywhere. */
export function nearPieces(q, near) {
  if (!allowed(q.length) || !/^[a-z]+$/.test(q)) return [];
  const [a, b, c, d] = q, zones = new Set();
  for (const y of [-1.5, 1.5]) for (const x of [-1.5, 1.5]) zones.add(zoneOf(near.lat + y, near.lon + x));
  return [...new Set(["x" + a + b, "x" + b + c, "x" + b + a, "b" + a + c, "b" + a + b, "b" + a + d, "c" + b + c, "c" + a + b])].flatMap((k) => [...zones].map((z) => k + z));
}

/** Is [a] the word [b] with one typing mistake? */
export function oneMistake(a, b) {
  if (Math.abs(a.length - b.length) > 1 || a === b) return false;
  const code = (s) => Uint8Array.from(s, (c) => c.charCodeAt(0));
  return a.length < 32 && distance(code(a), code(b), 0, b.length, 0, 1) === 1;
}

const rows = [new Uint8Array(40), new Uint8Array(40), new Uint8Array(40)];

/** Optimal string alignment distance of [a] and the word at [o], both past their [same] equal first letters; max + 1 when over [max]. */
function distance(a, W, o, length, same, max) {
  const n = a.length - same, m = length - same;
  if (Math.abs(n - m) > max) return max + 1;
  let [p2, p1, cur] = rows;
  for (let j = 0; j <= m; j++) p1[j] = j;
  for (let i = 1; i <= n; i++) {
    cur[0] = i;
    let low = i;
    const c = a[same + i - 1];
    for (let j = 1; j <= m; j++) {
      const t = W[o + same + j - 1];
      let v = Math.min(p1[j] + 1, cur[j - 1] + 1, p1[j - 1] + (c === t ? 0 : 1));
      if (i > 1 && j > 1 && c === W[o + same + j - 2] && a[same + i - 2] === t) v = Math.min(v, p2[j - 2] + 1);
      cur[j] = v;
      if (v < low) low = v;
    }
    if (low > max) return max + 1;
    [p2, p1, cur] = [p1, cur, p2];
  }
  return p1[m];
}
