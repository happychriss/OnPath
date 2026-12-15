// The GPX import's test set in the browser (captain 2026-12-09: the JVM tool and the planner gave different numbers –
// both ways are measured from now on): each *.gpx in GPX_DIR (default <repo>/external-docs/gpx – the owner's private
// sample tours, git-ignored, read only; only file names and numbers are printed) is imported in the real planner
// (Neu ▾ → GPX importieren) and measured as tools/routing/jvm-test/GpxImportCheck.kt does:
//   points · plan km · follows % (track within 40 m) · longest stretch beside the track (m) · straight legs · seconds
// Usage: node test/gpx-import-check.mjs <segmentsDir> [gpxDir]   (one browser at a time)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { replacing } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const dir = path.resolve(process.argv[3] ?? path.join(here, '../../../external-docs/gpx'));
const files = fs.existsSync(dir) ? fs.readdirSync(dir).filter((f) => f.toLowerCase().endsWith('.gpx')).sort() : [];
if (!files.length) { console.log(`no *.gpx in ${dir} – nothing to check`); process.exit(0); }
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
console.log('tour\tkm\tpoints\tplan_km\tfollows%\tmax_off_m\tstraight\tseconds');
for (const f of files) {
  const page = await (await browser.newContext({ viewport: { width: 1400, height: 900 }, locale: 'de-DE' })).newPage();
  const lines = [];
  page.on('console', (m) => lines.push(m.text()));
  await page.goto(url + 'index.html');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await page.waitForSelector('#importGpx'); // its own button since Chriss 2026-12-09
  const [fc] = await Promise.all([page.waitForEvent('filechooser'), page.click('#importGpx')]);
  const t0 = Date.now();
  await replacing(page, () => fc.setFiles(path.join(dir, f)));
  let ready = null;
  for (const until = Date.now() + 30 * 60_000; Date.now() < until && !ready;) {
    await page.waitForTimeout(1000);
    ready = lines.find((l) => /Route #\d+ for \d+ points ready/.test(l) && lines.some((x) => /Track → plan/.test(x))) ?? null;
  }
  const secs = Math.round((Date.now() - t0) / 1000);
  await page.waitForTimeout(3000);
  // measured in the page: the shown track against the shown plan's line, every 25 m along the track
  const m = await page.evaluate(() => {
    const plan = window.__state?.plan;
    const track = (window.__gpx.shown?.segments ?? []).flat();
    const line = (plan?.legs ?? []).flatMap((l) => l.points);
    const R = 6371000, rad = Math.PI / 180;
    const xy = (p, lat0) => [p[1] * rad * Math.cos(lat0 * rad) * R, p[0] * rad * R];
    const lat0 = track[0]?.[0] ?? 0;
    const L = line.map((p) => xy(p, lat0));
    const cell = 200, grid = new Map();
    const key = (x, y) => `${Math.floor(x / cell)},${Math.floor(y / cell)}`;
    for (let i = 0; i + 1 < L.length; i++) for (const q of [L[i], L[i + 1]]) { const k = key(q[0], q[1]); (grid.get(k) ?? grid.set(k, []).get(k)).push(i); }
    const segDist = (p, a, b) => { const dx = b[0] - a[0], dy = b[1] - a[1], l2 = dx * dx + dy * dy; const t = l2 ? Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / l2)) : 0; return Math.hypot(a[0] + t * dx - p[0], a[1] + t * dy - p[1]); };
    const near = (p) => { const cx = Math.floor(p[0] / cell), cy = Math.floor(p[1] / cell);
      for (let dx = -1; dx <= 1; dx++) for (let dy = -1; dy <= 1; dy++) for (const i of grid.get(`${cx + dx},${cy + dy}`) ?? []) if (segDist(p, L[i], L[i + 1]) <= 40) return true; return false; };
    // the track every 25 m
    const T = track.map((p) => xy(p, lat0));
    const S = [T[0]]; let acc = 0;
    for (let i = 1; i < T.length; i++) { acc += Math.hypot(T[i][0] - T[i - 1][0], T[i][1] - T[i - 1][1]); if (acc >= 25) { S.push(T[i]); acc = 0; } }
    let inM = 0, all = 0, off = 0, maxOff = 0, prev = near(S[0]);
    for (let i = 1; i < S.length; i++) {
      const d = Math.hypot(S[i][0] - S[i - 1][0], S[i][1] - S[i - 1][1]); all += d;
      const n = near(S[i]);
      if (n && prev) inM += d;
      if (!n) { off += d; maxOff = Math.max(maxOff, off); } else off = 0;
      prev = n;
    }
    let lineM = 0; for (let i = 1; i < L.length; i++) lineM += Math.hypot(L[i][0] - L[i - 1][0], L[i][1] - L[i - 1][1]);
    return { trackKm: all / 1000, planKm: lineM / 1000, follows: all ? 100 * inM / all : 0, maxOff };
  });
  const pts = await page.evaluate(async () => { try { return (await window.__engine.parse(location.hash.slice(1)))?.points?.length ?? 0; } catch { return 0; } });
  const straight = Number((/(\d+) straight legs/.exec(ready ?? '') ?? [])[1] ?? NaN);
  if (process.env.WHY) { const c = {}; for (const l of lines) { const k = l.replace(/[0-9.,]+/g, '#').slice(0, 90); c[k] = (c[k] ?? 0) + 1; } console.log('  CONSOLE', JSON.stringify(Object.entries(c).sort((a, b) => b[1] - a[1]).slice(0, 12))); }
  if (process.env.WHY) console.log('  TRACEPLAN', lines.filter((l) => /Track → plan/.test(l)).join(' | ').slice(0, 300));
  if (process.env.WHY) console.log('  straight legs:', JSON.stringify(await page.evaluate(() => (window.__state?.plan?.legs ?? []).map((l, i) => [i, l.straight, l.direct, l.points.length]).filter((x) => x[1]))));
  console.log(`${f}\t${m.trackKm.toFixed(1)}\t${pts}\t${m.planKm.toFixed(1)}\t${m.follows.toFixed(1)}\t${Math.round(m.maxOff)}\t${straight}\t${ready ? secs : 'timeout'}`);
  await page.context().close();
}
await browser.close();
server.close();
