// The full suite's shared helpers (owner 2026-12-11: one command, no hands; a red step ends only its Ablauf; a short
// bericht.md, one line a step; logs in files, never in the report; texts from the strings, never copied into a test;
// places and times in suite-config.json; one red step again with --only Ablauf2:Schritt5).
// Used by every Ablauf file: steps(), strings(), waitState(), the report.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
export const repo = path.resolve(here, '../../../..');
export const config = JSON.parse(fs.readFileSync(path.join(here, '../suite-config.json'), 'utf8'));

/** Arguments: --only Ablauf2:Schritt5[,…]   --out <dir>   --steps 1-5 (a range of an Ablauf, e.g. before the phone part). */
export function args(argv = process.argv.slice(2)) {
  const a = { only: [], out: path.resolve(repo, config.out), steps: null };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--only') a.only = argv[++i].split(',');
    else if (argv[i] === '--out') a.out = path.resolve(argv[++i]);
    else if (argv[i] === '--steps') { const [f, t] = argv[++i].split('-').map(Number); a.steps = [f, t ?? f]; }
  }
  fs.mkdirSync(a.out, { recursive: true });
  waits.file = path.join(a.out, 'waits.jsonl');
  return a;
}

/**
 * The app's and the planner's texts in [lang] (the XML files the page is built from: strings/…/values(-xx), web/strings/…),
 * with the page's own rule for arguments (`%1$s`, `%1$d`). t(key, …args); a missing key throws – a renamed string is a red step.
 */
export function strings(lang = config.lang) {
  const dirs = [path.join(repo, 'strings/src/commonMain/composeResources'), path.join(repo, 'web/strings')];
  const map = new Map();
  for (const folder of ['values', lang === 'en' ? null : `values-${lang}`].filter(Boolean)) {
    for (const d of dirs) {
      const f = path.join(d, folder);
      if (!fs.existsSync(f)) continue;
      for (const x of fs.readdirSync(f).filter((n) => n.endsWith('.xml'))) {
        const xml = fs.readFileSync(path.join(f, x), 'utf8');
        for (const m of xml.matchAll(/<string name="([^"]+)"[^>]*>([\s\S]*?)<\/string>/g)) map.set(m[1], unxml(m[2]));
      }
    }
  }
  return (key, ...a) => {
    if (!map.has(key)) throw new Error(`string ${key} not found`);
    return map.get(key).replace(/%(\d)\$[sd]/g, (m, n) => (a[Number(n) - 1] != null ? String(a[Number(n) - 1]) : m));
  };
}
const unxml = (s) => s.replace(/\\'/g, "'").replace(/\\"/g, '"').replace(/\\n/g, '\n').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
  .replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&amp;/g, '&');

/**
 * Polls [fn] in the page until it is true (never a promise inside waitForFunction – smoke rule); on timeout throws with
 * what [state] says then, so a red line names what was seen.
 */
export async function waitState(page, fn, arg, ms, state) {
  const t0 = Date.now(), until = t0 + ms, at = waits.site();
  for (;;) {
    let ok = false;
    try { ok = await page.evaluate(fn, arg); } catch { /* expected: a navigation in between – asked again */ }
    if (ok) { waits.note(at, Date.now() - t0, ms, true); return; }
    if (Date.now() > until) {
      const seen = state ? await state().catch((e) => String(e)) : 'not reached';
      waits.note(at, Date.now() - t0, ms, false, seen);
      throw new Error(`waited ${Math.round(ms / 1000)} s – ${seen}`);
    }
    await page.waitForTimeout(500);
  }
}

/**
 * Like [waitState], for a wait that shows its progress (a map being built: minutes on the TEST server): red only when
 * [progress] (a string read in the page: the bar, the line) stays the same for [stallMs], or at the hard limit [ms]
 * (captain 2026-12-11, as the phone side's waitProgressing).
 */
export async function waitProgress(page, fn, progress, ms, stallMs, state) {
  const t0 = Date.now(), at = waits.site();
  let last = null, since = t0;
  for (;;) {
    let ok = false, p = null;
    try { ok = await page.evaluate(fn); p = await page.evaluate(progress); } catch { /* expected: a navigation in between – asked again */ }
    if (ok) { waits.note(at, Date.now() - t0, ms, true); return; }
    if (p !== last) { last = p; since = Date.now(); }
    const stalled = Date.now() - since > stallMs, over = Date.now() - t0 > ms;
    if (stalled || over) {
      const seen = `${state ? await state().catch((e) => String(e)) : ''} · ${stalled ? `${Math.round(stallMs / 1000)} s ohne Fortschritt` : `harte Grenze ${Math.round(ms / 60000)} min`}`;
      waits.note(at, Date.now() - t0, ms, false, seen);
      throw new Error(`waited ${Math.round((Date.now() - t0) / 1000)} s – ${seen}`);
    }
    await page.waitForTimeout(500);
  }
}

/**
 * Every wait's real duration (owner 2026-12-11: „messe aktuelle Werte und passe an“): one line a wait in
 * <out>/waits.jsonl – where it waits (file:line), how long it took, its limit, reached or not (and the state seen then).
 * The limits in suite-config.json are set from these: the longest measured × 2, at least 15 s (captain 2026-12-11).
 */
export const waits = {
  file: null,
  site() { const l = (new Error().stack ?? '').split('\n').slice(3).find((x) => !x.includes('/lib/steps.mjs')) ?? '';
    const m = /([\w.-]+\.mjs):(\d+)/.exec(l); return m ? `${m[1]}:${m[2]}` : '?'; },
  note(at, ms, limit, reached, seen) {
    if (!this.file) return;
    try { fs.appendFileSync(this.file, JSON.stringify({ at, ms, limit, reached, ...(seen ? { seen: String(seen).slice(0, 200) } : {}) }) + '\n'); }
    catch { /* expected: the out folder gone – the measurement only, never the run */ }
  },
};

/** A failed expectation: [expected] and what was [seen] – the report's sentence. */
export class Red extends Error {
  constructor(expected, seen) { super(`erwartet: ${expected} – gesehen: ${seen}`); }
}
export const expect = (ok, expected, seen) => { if (!ok) throw new Red(expected, typeof seen === 'string' ? seen : JSON.stringify(seen)); };

/**
 * Runs the named [list] of steps ({ n, name, run }) of [ablauf] in order: a red step ends this Ablauf (the rest „nicht
 * gelaufen“), the others go on. [page]() gives the page for the picture at a red step. Writes <out>/<ablauf>.json (read by
 * report.mjs into bericht.md) and the log <out>/<ablauf>.log. Returns true when every step that ran was green.
 */
export async function steps(ablauf, list, { a, page }) {
  fs.mkdirSync(a.out, { recursive: true });
  const log = fs.createWriteStream(path.join(a.out, `${ablauf}.log`), { flags: 'a' });
  const say = (s) => { log.write(`${new Date().toISOString()} ${s}\n`); console.log(s); };
  const file = path.join(a.out, `${ablauf}.json`);
  const results = fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8')) : {};
  const chosen = list.filter((s) => (!a.steps || (s.n >= a.steps[0] && s.n <= a.steps[1]))
    && (!a.only.length || a.only.includes(`${ablauf}:Schritt${s.n}`)));
  let broken = null;
  for (const s of chosen) {
    const key = `Schritt${s.n}`;
    if (broken) { results[key] = { name: s.name, state: 'nicht gelaufen', why: `nach Rot in Schritt ${broken}` }; continue; }
    const t0 = Date.now();
    say(`${ablauf} ${key} ${s.name} …`);
    try {
      await s.run({ say });
      results[key] = { name: s.name, state: 'grün', s: Math.round((Date.now() - t0) / 1000) };
      say(`${ablauf} ${key} grün`);
    } catch (e) {
      const shot = path.join(a.out, `${ablauf}-${key}.png`);
      await page()?.screenshot({ path: shot }).catch(() => {});
      results[key] = { name: s.name, state: 'rot', why: e instanceof Red ? e.message : `Fehler: ${e.message}`, shot: path.relative(a.out, shot) };
      say(`${ablauf} ${key} ROT – ${results[key].why}`);
      log.write(`${e.stack}\n`);
      broken = s.n;
    }
    fs.writeFileSync(file, JSON.stringify(results, null, 1));
  }
  fs.writeFileSync(file, JSON.stringify(results, null, 1));
  log.end();
  return !broken;
}

/** The hand-over with the phone part (donald's runner): <out>/handoff/<name>.json – written by one side, waited for by the other. */
export const handoff = {
  dir: (a) => path.join(a.out, 'handoff'),
  put(a, name, data) { fs.mkdirSync(this.dir(a), { recursive: true }); fs.writeFileSync(path.join(this.dir(a), `${name}.json`), JSON.stringify(data, null, 1)); },
  async wait(a, name, ms) {
    const f = path.join(this.dir(a), `${name}.json`), t0 = Date.now(), until = t0 + ms, at = `handoff:${name}`;
    while (!fs.existsSync(f)) {
      if (Date.now() > until) { waits.note(at, Date.now() - t0, ms, false, 'no file'); throw new Red(`die Handy-Seite meldet „${name}“`, `nach ${Math.round(ms / 60000)} min nichts`); }
      await new Promise((r) => setTimeout(r, 2000));
    }
    waits.note(at, Date.now() - t0, ms, true);
    return JSON.parse(fs.readFileSync(f, 'utf8'));
  },
};
