// poc/orange-ways: the planner with ?orange=1 – a plan, then a GPX dropped in as an orange way: the route takes it.
// Usage: node test/orange-poc.mjs <segmentsDir> <track.gpx[,more.gpx]> <lat,lon;lat,lon> [shot.png]   (proof of concept, not in CI)
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const [segments, gpx, ptsArg, shot] = process.argv.slice(2);
const pts = ptsArg.split(';').map((p) => p.split(',').map(Number));
// ORANGE_URL=http://localhost:5199/ = a running scripts/orange-preview.mjs instead of the test server
const { server, url } = process.env.ORANGE_URL ? { server: { close() {} }, url: process.env.ORANGE_URL }
  : await serve({ dist: path.resolve(here, '../dist'), segments: path.resolve(segments) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await (await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'de-DE', deviceScaleFactor: 2 })).newPage();
page.on('console', (m) => { if (/orange|error|Route #|leg/i.test(m.text())) console.log('  [page]', m.text().slice(0, 200)); });
const km = () => page.evaluate(() => { const p = window.__state.plan; return p ? p.legs.reduce((s, l) => s + (l.distanceM ?? 0), 0) || p.texts?.distance : null; });
const dist = () => page.evaluate(() => window.__state.plan?.texts?.distance ?? null);
try {
  await page.goto(url + 'index.html?lang=de&orange=1');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const code = await page.evaluate((p) => window.__engine.encode({ points: p, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: 'Orange-Versuch' }), pts);
  await page.goto(url + 'index.html?lang=de&orange=1#p=' + code);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__state.plan, null, { timeout: 60_000 });
  await page.waitForTimeout(1500);
  const before = await dist();
  console.log('without orange:', before);
  const routes = () => page.evaluate(() => window.__routesDone ?? 0);
  await page.locator('input[type=file][multiple]').setInputFiles(gpx.split(','));
  await page.waitForFunction((d) => window.__state.plan?.texts?.distance && window.__state.plan.texts.distance !== d && !window.__state.planning, before, { timeout: 60_000 });
  await page.waitForTimeout(2500);
  const after = await dist();
  const onRoute = await page.textContent('#orangeOnRoute');
  console.log('with orange:', after, '|', onRoute, JSON.stringify(await page.evaluate(() => window.__engine.lastPlanStats)));
  if (shot) await page.screenshot({ path: shot });
  // off again → the old route
  await page.evaluate(() => document.getElementById('orangeRoute').click());
  await page.waitForFunction((d) => window.__state.plan?.texts?.distance === d && !window.__state.planning, before, { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(800);
  console.log('orange off again:', await dist());
} finally { await browser.close(); server.close(); }
